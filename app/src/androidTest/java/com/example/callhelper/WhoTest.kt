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
