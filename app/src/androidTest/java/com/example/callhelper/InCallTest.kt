package com.example.callhelper

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.util.Log
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Run by ci/test.sh while the emulator has a live phone call. */
class InCallTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @SuppressLint("MissingPermission")
    @Test fun microphoneDuringCall() {
        val audio = rule.activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val size = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 4)
        rec.startRecording(); Thread.sleep(1500)
        Log.i("CallHelperTest", "INCALL mode=${audio.mode} (2=in call) micSilenced=${rec.activeRecordingConfiguration?.isClientSilenced}")
        rec.stop(); rec.release()
        assumeTrue("no live call", audio.mode == AudioManager.MODE_IN_CALL)
        rule.onNodeWithTag("listen").performClick()
        rule.waitUntil(5000) { rule.activity.vm.status.isNotBlank() }
        Log.i("CallHelperTest", "INCALL app says: ${rule.activity.vm.status}")
        assertTrue(rule.activity.vm.status.contains("on a call"))
    }
}
