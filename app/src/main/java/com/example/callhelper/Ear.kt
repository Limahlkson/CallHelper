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
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.math.abs

/** Offline speech recognition inside our own process. Audio is only held in memory, never saved. */
class Ear(context: Context) {
    interface Listener {
        fun onPartial(text: String)
        fun onHeard(text: String)
        /** About 10 times a second. [silenced] means Android is feeding us silence. */
        fun onLevel(peak: Int, silenced: Boolean)
        fun onFailed(reason: String)
    }

    private val root = File(context.filesDir, "speech")
    private val lock = Mutex()
    /** The two most recently used languages stay in memory, so switching between talking and listening is quick. */
    private val models = LinkedHashMap<String, Model>()
    private var current: Model? = null
    private var session: Session? = null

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

    fun start(listener: Listener) {
        stop()
        session = Session(current ?: return listener.onFailed("speech model missing"), listener).also { it.start() }
    }

    fun stop() { session?.let { it.running = false; it.join(1500) }; session = null }

    fun close() { stop(); models.values.forEach { it.close() }; models.clear(); current = null }

    /** For tests: recognise ready-made audio with the loaded model. */
    internal fun recognise(pcm: ShortArray, rate: Int): String = Recognizer(current, rate.toFloat()).use { r ->
        val parts = mutableListOf<String>()
        pcm.toList().chunked(rate / 10).forEach { c ->
            if (r.acceptWaveForm(c.toShortArray(), c.size)) parts += JSONObject(r.result).optString("text")
        }
        parts += JSONObject(r.finalResult).optString("text")
        parts.filter { it.isNotBlank() }.joinToString(" ")
    }

    private inner class Session(private val m: Model, private val out: Listener) : Thread("ear") {
        @Volatile var running = true
        fun uses(other: Model?) = m === other

        @SuppressLint("MissingPermission")
        override fun run() {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            var rec: AudioRecord? = null
            try {
                rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE))
                rec.startRecording()
                if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) return out.onFailed("the microphone is busy")
                Recognizer(m, RATE.toFloat()).use { r ->
                    val buf = ShortArray(RATE / 10)
                    var wasMuted = false; var lastPartial = ""
                    while (running) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n <= 0) { if (n < 0) return out.onFailed("the microphone stopped"); continue }
                        var peak = 0
                        for (i in 0 until n) peak = maxOf(peak, abs(buf[i].toInt()))
                        val silenced = Build.VERSION.SDK_INT >= 29 && rec.activeRecordingConfiguration?.isClientSilenced == true
                        out.onLevel(peak, silenced)
                        if (muted) { wasMuted = true; continue }
                        if (wasMuted) { r.reset(); wasMuted = false }
                        if (r.acceptWaveForm(buf, n)) {
                            val t = JSONObject(r.result).optString("text"); lastPartial = ""
                            out.onPartial("")
                            if (t.isNotBlank()) out.onHeard(t)
                        } else {
                            val p = JSONObject(r.partialResult).optString("partial")
                            if (p != lastPartial) { lastPartial = p; out.onPartial(p) }
                        }
                    }
                    val t = JSONObject(r.finalResult).optString("text")
                    if (t.isNotBlank() && !muted) out.onHeard(t)
                }
            } catch (e: Exception) {
                out.onFailed(e.message ?: "unknown microphone error")
            } finally {
                runCatching { rec?.stop() }; rec?.release()
            }
        }
    }

    private companion object { const val RATE = 16000 }
}

/** True when [heard] is mostly the sentence the user was just asked to read out ([said]). */
fun isOwnVoice(heard: String, said: String?): Boolean {
    fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
    val h = words(heard); val s = words(said ?: return false).toSet()
    return h.size >= 2 && h.count { it in s } >= h.size * 0.7
}
