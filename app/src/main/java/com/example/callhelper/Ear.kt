package com.example.callhelper

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.SpeakerModel
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.math.abs

/** Offline speech recognition inside our own process. Audio is only held in memory, never saved. */
class Ear(context: Context) {
    interface Listener {
        fun onPartial(text: String) {}
        fun onTurn(turn: Turn) {}
        /** About 10 times a second. [silenced] means Android is feeding us silence. */
        fun onLevel(peak: Int, silenced: Boolean)
        fun onFailed(reason: String) {}
    }

    private val root = File(context.filesDir, "speech")
    private val lock = Mutex()
    /** The two most recently used languages stay in memory, so switching between talking and listening is quick. */
    private val models = LinkedHashMap<String, Model>()
    private var current: Model? = null
    private var session: Session? = null
    private var voices: SpeakerModel? = null

    /** True while the app itself is talking, so it does not transcribe its own voice. */
    @Volatile var muted = false

    fun hasModel(lang: Lang) = lang.ml in SPEECH_MODELS
    fun isDownloaded(lang: Lang) = SPEECH_MODELS[lang.ml]?.let { File(root, "${it.first}/.ok").exists() } == true
    /** Nothing more to fetch for this language. */
    fun ready(lang: Lang) = !hasModel(lang) || isDownloaded(lang)

    suspend fun fetch(lang: Lang, onProgress: (Int) -> Unit = {}) = lock.withLock {
        withContext(Dispatchers.IO) { if (!isDownloaded(lang)) SPEECH_MODELS.getValue(lang.ml).first.let { download(it, File(root, it), onProgress) } }
    }

    suspend fun prepare(lang: Lang, onProgress: (Int) -> Unit = {}) {
        fetch(lang, onProgress)
        lock.withLock {
            withContext(Dispatchers.IO) {
                val m = models.remove(lang.ml) ?: Model(File(root, SPEECH_MODELS.getValue(lang.ml).first).path)
                models[lang.ml] = m // newest last
                current = m
                while (models.size > 2) { val old = models.keys.first(); if (session?.uses(models[old]) == true) break; models.remove(old)?.close() }
            }
        }
    }

    /** The part that tells voices apart (13 MB). */
    fun voicesDownloaded() = File(root, "$VOICES/.ok").exists()
    suspend fun prepareVoices(onProgress: (Int) -> Unit = {}) = lock.withLock {
        withContext(Dispatchers.IO) {
            val dir = File(root, VOICES)
            if (!File(dir, ".ok").exists()) download(VOICES, dir, onProgress)
            if (voices == null) voices = SpeakerModel(dir.path)
        }
    }

    suspend fun delete(lang: Lang) = lock.withLock {
        withContext(Dispatchers.IO) {
            models.remove(lang.ml)?.let { if (current === it) current = null; it.close() }
            SPEECH_MODELS[lang.ml]?.let { File(root, it.first).deleteRecursively() }
        }
    }

    private fun download(name: String, dir: File, onProgress: (Int) -> Unit) {
        dir.deleteRecursively()
        val conn = (URL("https://alphacephei.com/vosk/models/$name.zip").openConnection() as HttpURLConnection)
            .apply { connectTimeout = 15000; readTimeout = 30000 }
        if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
        val total = conn.contentLengthLong
        var read = 0L; var shown = -1
        val counting = object : java.io.FilterInputStream(conn.inputStream) {
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
                if (it > 0 && total > 0) {
                    read += it
                    val pct = (read * 100 / total).toInt()
                    if (pct != shown) { shown = pct; onProgress(pct) }
                }
            }
        }
        ZipInputStream(counting.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val out = File(dir, e.name.substringAfter('/')) // the folder inside is not always named like the file
                if (!out.canonicalPath.startsWith(dir.canonicalPath)) throw IOException("Unexpected file in download")
                if (e.isDirectory) out.mkdirs() else { out.parentFile?.mkdirs(); out.outputStream().use { zip.copyTo(it) } }
            }
        }
        File(dir, ".ok").createNewFile()
    }

    /** Listens in [mine] and, when given, [theirs] at the same time. Both must be prepared. */
    fun start(mine: Lang, theirs: Lang?, listener: Listener) {
        stop()
        val used = listOfNotNull(mine, theirs).map { models[it.ml] ?: return listener.onFailed("speech model missing") }
        session = Session(used, voices, listener).also { it.start() }
    }

    fun stop() { session?.let { it.running = false; it.join(1500) }; session = null }

    fun close() { stop(); models.values.forEach { it.close() }; models.clear(); current = null; voices?.close(); voices = null }

    /** For tests: runs ready-made 16 kHz audio through exactly what a live session does. */
    internal fun feed(pcm: ShortArray, mine: Lang, theirs: Lang): List<Turn> {
        val turns = mutableListOf<Turn>()
        Listening(listOf(models.getValue(mine.ml), models.getValue(theirs.ml)), voices, object : Listener {
            override fun onTurn(turn: Turn) { turns += turn }
            override fun onLevel(peak: Int, silenced: Boolean) {}
        }).use { l ->
            for (i in pcm.indices step STEP) { val c = pcm.copyOfRange(i, minOf(i + STEP, pcm.size)); l.accept(c, c.size) }
            l.finish()
        }
        return turns
    }

    /** One or two recognisers fed with the same sound, cut into turns at the pauses. */
    private class Listening(models: List<Model>, voices: SpeakerModel?, private val out: Listener) : AutoCloseable {
        private val recs = models.mapIndexed { i, m -> Recognizer(m, RATE.toFloat()).apply { setWords(true); if (i == 0 && voices != null) setSpeakerModel(voices) } }
        private val got = recs.map { Got() }
        private var lastPartial = ""
        private var floor = 200.0; private var quiet = 0; private var talked = false

        private class Got {
            val text = StringBuilder(); var conf = 0.0; var words = 0; var voice: DoubleArray? = null; var frames = 0
            fun add(json: String) {
                val o = JSONObject(json)
                val t = o.optString("text"); if (t.isNotBlank()) text.append(' ').append(t)
                o.optJSONArray("result")?.let { a -> for (i in 0 until a.length()) { conf += a.getJSONObject(i).optDouble("conf", 0.0); words++ } }
                val v = o.optJSONArray("spk"); val n = o.optInt("spk_frames")
                if (v != null && n > frames) { voice = DoubleArray(v.length()) { v.getDouble(it) }; frames = n }
            }
            fun side() = Side(text.toString().trim(), if (words == 0) 0.0 else conf / words)
            fun clear() { text.clear(); conf = 0.0; words = 0; voice = null; frames = 0 }
        }

        fun accept(buf: ShortArray, n: Int) {
            var peak = 0
            for (i in 0 until n) peak = maxOf(peak, abs(buf[i].toInt()))
            // Follow the background noise, so that "quiet" means quiet in this room.
            floor = if (peak < floor) floor * 0.7 + peak * 0.3 else floor * 1.01
            if (peak > maxOf(floor * 3, 300.0)) { quiet = 0; talked = true } else quiet++
            var ended = false
            recs.forEachIndexed { i, r -> if (r.acceptWaveForm(buf, n)) { got[i].add(r.result); ended = true } }
            // The recogniser for the wrong language sometimes sees an end in mid-sentence: only believe it in a pause.
            val pause = quiet >= 4 || !talked
            if (pause && (ended || quiet == 9) && (ended || got.any { it.words > 0 } || lastPartial.isNotBlank())) return finish()
            val p = recs.map { JSONObject(it.partialResult).optString("partial") }.firstOrNull { it.isNotBlank() }.orEmpty()
            if (p != lastPartial) { lastPartial = p; out.onPartial(p) }
        }

        fun finish() {
            recs.forEachIndexed { i, r -> got[i].add(r.finalResult) }
            val turn = Turn(got[0].side(), got.getOrNull(1)?.side() ?: Side("", 0.0), got[0].voice, got[0].frames)
            got.forEach { it.clear() }; talked = false; lastPartial = ""
            out.onPartial("")
            if (!Who.isNoise(turn)) out.onTurn(turn)
        }

        fun reset() { recs.forEach { it.reset() }; got.forEach { it.clear() }; talked = false; lastPartial = "" }
        override fun close() { recs.forEach { it.close() } }
    }

    private inner class Session(private val used: List<Model>, private val voices: SpeakerModel?, private val out: Listener) : Thread("ear") {
        @Volatile var running = true
        fun uses(other: Model?) = used.any { it === other }

        @SuppressLint("MissingPermission")
        override fun run() {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            var rec: AudioRecord? = null
            try {
                rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE * 4))
                rec.startRecording()
                if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) return out.onFailed("the microphone is busy")
                Listening(used, voices, out).use { l ->
                    val buf = ShortArray(STEP)
                    var wasMuted = false
                    while (running) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n <= 0) { if (n < 0) return out.onFailed("the microphone stopped"); continue }
                        var peak = 0
                        for (i in 0 until n) peak = maxOf(peak, abs(buf[i].toInt()))
                        val silenced = Build.VERSION.SDK_INT >= 29 && rec.activeRecordingConfiguration?.isClientSilenced == true
                        out.onLevel(peak, silenced)
                        if (muted) { if (!wasMuted) l.finish(); wasMuted = true; continue }
                        if (wasMuted) { l.reset(); wasMuted = false }
                        l.accept(buf, n)
                    }
                    if (!muted) l.finish()
                }
            } catch (e: Exception) {
                out.onFailed(e.message ?: "unknown microphone error")
            } finally {
                runCatching { rec?.stop() }; rec?.release()
            }
        }
    }

    private companion object { const val RATE = 16000; const val STEP = 1600; const val VOICES = "vosk-model-spk-0.4" }
}

/** True when [heard] is mostly the sentence the user was just asked to read out ([said]). */
fun isOwnVoice(heard: String, said: String?): Boolean {
    fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
    val h = words(heard); val s = words(said ?: return false).toSet()
    return h.size >= 2 && h.count { it in s } >= h.size * 0.7
}
