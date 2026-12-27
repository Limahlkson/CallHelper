package com.example.callhelper

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.*
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** No Compose rule here: UI automation would switch off the accessibility service being tested. */
class InCallTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = ins.targetContext
    private fun open() = ins.startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    private fun log(s: String) = Log.i("CallHelperTest", s)
    private fun waitFor(what: String, ms: Long, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) { if (System.currentTimeMillis() > end) fail("timed out: $what"); Thread.sleep(200) }
    }

    /** Real spoken German audio -> our recogniser -> text. */
    @Test fun a_recognisesSpokenGerman() {
        val ready = CountDownLatch(1); val tts = TextToSpeech(ctx) { ready.countDown() }
        assertTrue(ready.await(30, TimeUnit.SECONDS)); tts.language = Locale.GERMANY
        val ear = Ear(ctx)
        runBlocking { ear.prepare(ENGLISH); ear.prepare(GERMAN) }
        val heard = listOf("Für wie viele Personen möchten Sie reservieren?", "Leider sind wir heute Abend ausgebucht.", "Wie ist Ihr Name, bitte?").map { line ->
            val f = File(ctx.cacheDir, "t.wav"); val done = CountDownLatch(1)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) = done.countDown()
                @Deprecated("") override fun onError(id: String?) = done.countDown()
            })
            tts.synthesizeToFile(line, Bundle(), f, "x"); assertTrue(done.await(60, TimeUnit.SECONDS))
            val b = f.readBytes(); val h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            val rate = h.getInt(24)
            val pcm = ShortArray((b.size - 44) / 2) { h.getShort(44 + it * 2) }
            // Phone lines only carry 300-3400 Hz, roughly 8 kHz audio: test that quality, not studio quality.
            val step = rate / 8000
            val phone = ShortArray(pcm.size / step) { i -> (0 until step).map { pcm[i * step + it].toInt() }.average().toInt().toShort() }
            val up = ShortArray(phone.size * 2) { phone[it / 2] }
            ear.feed(up + ShortArray(16000), ENGLISH, GERMAN).joinToString(" ") { it.theirs.text }.also { log("SPEECH '$line' -> '$it' (rate $rate)") }
        }
        assertTrue(heard[0].contains("personen")); assertTrue(heard[1].contains("ausgebucht")); assertTrue(heard[2].contains("name"))
        ear.close(); tts.shutdown()
    }

    /** ci/test.sh starts a phone call before this and switches the accessibility service on while it runs. */
    @SuppressLint("MissingPermission")
    @Test fun b_hearsDuringCallOnThisPhone() {
        val a = open(); val vm = a.vm
        assertTrue("no live call", vm.inCall())
        waitFor("ready", 120_000) { !vm.preparing }

        // Without the service: muted by Android, and the app asks to be set up.
        if (!CallEarService.on) {
            val size = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 4)
            rec.startRecording(); Thread.sleep(1500)
            log("INCALL service=off micSilenced=${rec.activeRecordingConfiguration?.isClientSilenced}")
            rec.stop(); rec.release()
            a.runOnUiThread { vm.listen() }
            waitFor("setup dialog", 5000) { vm.askSetup }
            a.runOnUiThread { vm.askSetup = false }
        }
        log("WAITING_FOR_SERVICE")
        waitFor("accessibility service", 60_000) { CallEarService.on }
        a.runOnUiThread { vm.listen() }
        waitFor("listening", 120_000) { vm.info.startsWith("Listening to the call") }
        Thread.sleep(3000)
        log("INCALL service=on mode=${(ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).mode} micSilenced=${vm.lastSilenced} peak=${vm.lastPeak} status='${vm.status}'")
        assertFalse("still muted", vm.lastSilenced)
        a.runOnUiThread { vm.say("Hello, I would like to book a table."); vm.onHeard("für wie viele personen möchten sie reservieren") }
        Thread.sleep(3000)
        a.runOnUiThread { vm.say("Just for two people, please.") }; Thread.sleep(5000)
        log("SCREENSHOT_NOW"); Thread.sleep(4000)
        a.runOnUiThread { vm.stopListening() }
        assertTrue(vm.inCall())
    }
}
