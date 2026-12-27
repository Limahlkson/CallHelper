package com.example.callhelper

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Android mutes the microphone for ordinary apps during a phone call, but not for an app whose
 * accessibility service the user has switched on. It also lets the app come back to the front once a
 * call has started. It receives no events and cannot read the screen (see res/xml/call_ear.xml).
 */
class CallEarService : AccessibilityService() {
    override fun onServiceConnected() {
        on = true; current = this
        if (returnWhenOn) { returnWhenOn = false; bringAppToFront() }
    }
    override fun onUnbind(intent: Intent?): Boolean { off(); return super.onUnbind(intent) }
    override fun onDestroy() { off(); super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    private fun off() { on = false; if (current === this) current = null }

    companion object {
        var on by mutableStateOf(false); private set
        private var current: CallEarService? = null
        /** Set when the setup helper sends the user to Accessibility, so they come straight back. */
        var returnWhenOn = false

        fun bringAppToFront() {
            val s = current ?: return
            s.startActivity(Intent(s, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
    }
}
