package com.example.callhelper

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Does nothing by itself. Android mutes the microphone for ordinary apps during a phone call, but not
 * for an app whose accessibility service the user has switched on. It receives no events and cannot
 * read the screen (see res/xml/call_ear.xml).
 */
class CallEarService : AccessibilityService() {
    override fun onServiceConnected() { on = true }
    override fun onUnbind(intent: Intent?): Boolean { on = false; return super.onUnbind(intent) }
    override fun onDestroy() { on = false; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    companion object { var on by mutableStateOf(false); private set }
}
