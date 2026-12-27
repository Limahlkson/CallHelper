package com.example.callhelper

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Real sound through the real recognisers: whole phone calls between an English and a German speaker. */
class WhoIsSpeakingTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val rnd = Random(1)
    private lateinit var tts: TextToSpeech

    /** The user is close to the microphone; the other person comes over a phone line and the phone's own speaker. */
    private fun sound(line: String, phoneLine: Boolean): ShortArray {
        val f = File(ctx.cacheDir, "w.wav"); val done = CountDownLatch(1)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = done.countDown()
            @Deprecated("") override fun onError(id: String?) = done.countDown()
        })
        tts.synthesizeToFile(line, Bundle(), f, "x"); done.await(60, TimeUnit.SECONDS)
        val b = f.readBytes(); val h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); val rate = h.getInt(24)
        val pcm = ShortArray((b.size - 44) / 2) { h.getShort(44 + it * 2) }; val step = rate / 8000
        val body = if (phoneLine) ShortArray(pcm.size / step * 2) { i -> (0 until step).map { pcm[i / 2 * step + it].toInt() }.average().toInt().toShort() }
        else ShortArray((pcm.size.toLong() * 16000 / rate).toInt()) { pcm[(it.toLong() * rate / 16000).toInt()] }
        return ShortArray(body.size + 24000) { i -> ((if (i in 8000 until 8000 + body.size) body[i - 8000] * 0.5 else 0.0) + rnd.nextGaussian() * 60).toInt().coerceIn(-32768, 32767).toShort() }
    }

    @Test fun tellsTheTwoApart() {
        val ready = CountDownLatch(1); tts = TextToSpeech(ctx) { ready.countDown() }; assertTrue(ready.await(30, TimeUnit.SECONDS))
        val ear = Ear(ctx); runBlocking { ear.prepare(ENGLISH); ear.prepare(GERMAN); ear.prepareVoices() }
        val translator = OfflineTranslator()
        val call = listOf(
            "de" to "Restaurant Adler, guten Abend.", "en" to "Hello, I would like to book a table.", "de" to "Für wie viele Personen?", "en" to "For four people, please.",
            "de" to "Um wie viel Uhr?", "en" to "At seven o'clock.", "de" to "Leider sind wir heute Abend ausgebucht.", "en" to "Do you have anything later?",
            "de" to "Ich kann Ihnen um halb neun etwas anbieten.", "en" to "Okay, that is perfect.", "de" to "Auf welchen Namen?", "en" to "My name is Smith.",
            "de" to "Und Ihre Telefonnummer?", "en" to "Can you repeat that please?", "de" to "Ja.", "en" to "Yes.", "de" to "Okay, das habe ich notiert.", "en" to "Thank you, goodbye.",
        )
        val english = tts.voices.filter { it.locale.language == "en" && !it.isNetworkConnectionRequired && "notInstalled" !in it.features }.sortedBy { it.name }
        var right = 0; var total = 0; var rightUntrained = 0
        for (v in listOf(english[english.size / 2], english.last())) {
            tts.voice = v
            var sum: DoubleArray? = null
            for (l in listOf("Hello, this is my normal voice when I am on the phone.", "I would like to book a table for tomorrow evening, please.", "Could you tell me what time you open and how much it costs?"))
                ear.feed(sound(l, false), ENGLISH, GERMAN).mapNotNull { it.voice }.forEach { sum = Who.sum(sum, Who.unit(it)) }
            for (trained in listOf(true, false)) {
                val who = Who(if (trained) sum else null); var first = true; var last: Boolean? = null
                for ((lang, line) in call) {
                    if (lang == "en") tts.voice = v else tts.language = Locale.GERMANY
                    val turns = ear.feed(sound(line, lang == "de"), ENGLISH, GERMAN)
                    for (t in turns) {
                        val inEnglish = runBlocking { translator.translate(t.theirs.text, GERMAN, ENGLISH) }
                        val clue = Who.clue(t, inEnglish, first, last, emptyList()); val s = who.score(t, clue)
                        who.learnThem(t, s); first = false; last = s > 0
                        val ok = (s > 0) == (lang == "en")
                        if (trained) { total++; if (ok) right++ } else if (ok) rightUntrained++
                        Log.i("CallHelperTest", "WHO ${if (ok) "ok " else "BAD"} trained=$trained '$line' score=%.2f language=%.2f voice=%.2f clue=%.2f heard='${if (s > 0) t.mine.text else t.theirs.text}' parts=${turns.size}".format(Locale.US, s, who.language(t), who.voice(t), clue))
                    }
                    if (turns.isEmpty()) Log.i("CallHelperTest", "WHO nothing heard for '$line'")
                }
            }
        }
        Log.i("CallHelperTest", "WHO RESULT trained $right of $total, untrained $rightUntrained")
        ear.close(); translator.close(); tts.shutdown()
        assertTrue("$right of $total", right >= total * 0.9)
    }
}
