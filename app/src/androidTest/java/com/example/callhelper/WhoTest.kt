package com.example.callhelper

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.SpeakerModel
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.math.sqrt
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class WhoTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun measure() {
        val ready = CountDownLatch(1); val tts = TextToSpeech(ctx) { ready.countDown() }; ready.await(30, TimeUnit.SECONDS)
        val ear = Ear(ctx); runBlocking { ear.fetch(ENGLISH); ear.fetch(GERMAN) }
        fun model(l: Lang) = Model(File(ctx.filesDir, "speech/${SPEECH_MODELS.getValue(l.ml).first}").path)
        val en = model(ENGLISH); val de = model(GERMAN)
        val lines = mapOf(
            "en" to listOf("Hello, I would like to book a table.", "For four people, please.", "At seven o'clock.", "Yes.", "No, thank you.", "My name is Smith.", "Do you have anything later?", "Okay, that is perfect.", "Can you repeat that please?", "I have a nut allergy.", "Tomorrow evening would be better for us.", "Thank you, goodbye.", "Do you speak English?", "How much does it cost?", "Eight thirty is fine."),
            "de" to listOf("Restaurant Adler, guten Abend.", "Für wie viele Personen?", "Um wie viel Uhr?", "Ja.", "Nein, leider nicht.", "Auf welchen Namen?", "Leider sind wir heute Abend ausgebucht.", "Einen Moment bitte.", "Ich kann Ihnen um halb neun etwas anbieten.", "Und Ihre Telefonnummer?", "Okay, das habe ich notiert.", "Vielen Dank, auf Wiederhören.", "Drinnen oder draußen?", "Wie kann ich Ihnen helfen?", "Der Tisch ist für zwei Stunden reserviert."))
        val rnd = Random(1)
        val sd = File(ctx.filesDir, "spk"); ZipInputStream(URL("https://alphacephei.com/vosk/models/vosk-model-spk-0.4.zip").openStream().buffered()).use { z -> while (true) { val e = z.nextEntry ?: break; val o = File(sd, e.name.substringAfter('/')); if (e.isDirectory) o.mkdirs() else { o.parentFile?.mkdirs(); o.outputStream().use { z.copyTo(it) } } } }
        val spk = SpeakerModel(sd.path)
        fun vec(x: ShortArray): Pair<DoubleArray, Int>? = Recognizer(en, 16000f).use { r -> r.setSpeakerModel(spk)
            var best: Pair<DoubleArray, Int>? = null
            fun take(s: String) { val o = JSONObject(s); val a = o.optJSONArray("spk") ?: return; val n = o.optInt("spk_frames"); if (best == null || n > best!!.second) best = DoubleArray(a.length()) { a.getDouble(it) } to n }
            for (i in x.indices step 1600) { val c = x.copyOfRange(i, minOf(i + 1600, x.size)); if (r.acceptWaveForm(c, c.size)) take(r.result) }; take(r.finalResult); best }
        fun cos(a: DoubleArray, b: DoubleArray) = a.indices.sumOf { a[it] * b[it] } / sqrt(a.sumOf { it * it } * b.sumOf { it * it })
        fun synth(line: String, wide: Boolean): ShortArray? {
            val f = File(ctx.cacheDir, "w.wav"); val done = CountDownLatch(1)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() { override fun onStart(i: String?) {}; override fun onDone(i: String?) = done.countDown(); @Deprecated("") override fun onError(i: String?) = done.countDown() })
            tts.synthesizeToFile(line, Bundle(), f, "x"); done.await(30, TimeUnit.SECONDS)
            val b = f.readBytes(); if (b.size < 1000) return null; val h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            val rate = h.getInt(24); val pcm = ShortArray((b.size - 44) / 2) { h.getShort(44 + it * 2) }; val step = rate / 8000
            val nar = ShortArray(pcm.size / step) { i -> (0 until step).map { pcm[i * step + it].toInt() }.average().toInt().toShort() }
            val body = if (!wide) ShortArray(nar.size * 2) { nar[it / 2] } else ShortArray((pcm.size.toLong() * 16000 / rate).toInt()) { pcm[(it.toLong() * rate / 16000).toInt()] }
            return ShortArray(body.size + 24000) { i -> ((if (i in 8000 until 8000 + body.size) body[i - 8000] * 0.5 else 0.0) + rnd.nextGaussian() * 60).toInt().coerceIn(-32768, 32767).toShort() }
        }
        val train = listOf("Hello, this is my normal voice when I am on the phone.", "I would like to book a table for tomorrow evening, please.", "Could you tell me what time you open and how much it costs?")
        val all = (tts.voices ?: emptySet()); Log.i("WHO", "de voices ${all.filter { it.locale.language.startsWith("de") }.map { it.name + it.features }}")
        val ens = all.filter { it.locale.language == "en" && !it.isNetworkConnectionRequired && "notInstalled" !in it.features }.sortedBy { it.name }.let { v -> listOf(v[0], v[v.size / 4], v[v.size / 2], v[v.size * 3 / 4], v.last()).distinct() }
        val enrolled = ens.map { v -> tts.voice = v; val vs = train.mapNotNull { synth(it, true)?.let(::vec)?.first }; DoubleArray(vs[0].size) { i -> vs.sumOf { a -> a[i] / sqrt(a.sumOf { x -> x * x }) } } }
        Log.i("WHO", "enrolled ${ens.map { it.name }} pairwise ${enrolled.map { a -> enrolled.map { b -> "%.2f".format(Locale.US, cos(a, b)) } }}")
        for (v in ens) { tts.voice = v; for (l in lines.getValue("en")) { val r = synth(l, true)?.let(::vec); Log.i("WHO", "S;en;${ens.indexOf(v)};$l;${r?.second};${enrolled.map { e -> r?.let { "%.2f".format(Locale.US, cos(e, it.first)) } }}") } }
        tts.language = Locale.GERMANY; for (wide in listOf(false, true)) for (l in lines.getValue("de")) { val r = synth(l, wide)?.let(::vec); Log.i("WHO", "S;de;$wide;$l;${r?.second};${enrolled.map { e -> r?.let { "%.2f".format(Locale.US, cos(e, it.first)) } }}") }
        if (true) return
        for ((lang, list) in lines) {
            val voices = (tts.voices ?: emptySet()).filter { it.locale.language == lang && !it.isNetworkConnectionRequired && "notInstalled" !in it.features }.sortedBy { it.name }.let { v -> if (v.size <= 3) v else listOf(v[0], v[v.size / 2], v.last()) }
            Log.i("WHO", "voices $lang ${voices.map { it.name }}")
            for (v in voices.ifEmpty { listOf(null) }) { if (v != null) tts.voice = v else tts.language = Locale(lang)
                for (line in list) {
                    val f = File(ctx.cacheDir, "w.wav"); val done = CountDownLatch(1)
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() { override fun onStart(i: String?) {}; override fun onDone(i: String?) = done.countDown(); @Deprecated("") override fun onError(i: String?) = done.countDown() })
                    tts.synthesizeToFile(line, Bundle(), f, "x"); done.await(30, TimeUnit.SECONDS)
                    val b = f.readBytes(); if (b.size < 1000) continue; val h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
                    val rate = h.getInt(24); val pcm = ShortArray((b.size - 44) / 2) { h.getShort(44 + it * 2) }
                    // theirs: phone line + speaker; mine: wide band. both: noise and silence around
                    val step = rate / 8000
                    val nar = ShortArray(pcm.size / step) { i -> (0 until step).map { pcm[i * step + it].toInt() }.average().toInt().toShort() }
                    val body = if (lang == "de") ShortArray(nar.size * 2) { nar[it / 2] } else ShortArray((pcm.size.toLong() * 16000 / rate).toInt()) { pcm[(it.toLong() * rate / 16000).toInt()] }
                    val x = ShortArray(body.size + 24000) { i -> ((if (i in 8000 until 8000 + body.size) body[i - 8000] * 0.5 else 0.0) + rnd.nextGaussian() * 60).toInt().coerceIn(-32768, 32767).toShort() }
                    fun run(m: Model): String = Recognizer(m, 16000f).use { r ->
                        r.setWords(true); val t = StringBuilder(); val c = mutableListOf<Double>(); var dur = 0.0
                        fun take(s: String) { val o = JSONObject(s); t.append(o.optString("text")).append(' '); o.optJSONArray("result")?.let { a -> for (i in 0 until a.length()) { val w = a.getJSONObject(i); c += w.getDouble("conf"); dur += w.getDouble("end") - w.getDouble("start") } } }
                        for (i in x.indices step 1600) { val s = x.copyOfRange(i, minOf(i + 1600, x.size)); if (r.acceptWaveForm(s, s.size)) take(r.result) }
                        take(r.finalResult); "%.3f|%.3f|%d|%.2f|%s".format(Locale.US, if (c.isEmpty()) 0.0 else c.average(), c.minOrNull() ?: 0.0, c.size, dur, t.trim())
                    }
                    Log.i("WHO", "R;$lang;${v?.name};$line;EN ${run(en)};DE ${run(de)}")
                }
            }
        }
    }
}
