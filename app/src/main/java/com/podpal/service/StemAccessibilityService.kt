package com.podpal.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.podpal.core.AapClient
import com.podpal.data.Prefs

/**
 * Intercepts AirPods stem triple-press (KEYCODE_MEDIA_PREVIOUS) or hardware
 * voice-assist keys so they wake Google Assistant / Gemini instead of
 * restarting the current song.
 */
class StemAccessibilityService : AccessibilityService() {

    private var lastTriggerAt = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val prefs = Prefs(this)
        if (!prefs.stemAssistant) return false

        val isVoiceKey = event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST ||
            event.keyCode == KeyEvent.KEYCODE_ASSIST
        val isTriplePress = prefs.stemTriggerType == AapClient.STEM_TRIPLE &&
            event.keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS &&
            PodMonitorService.state.value != null

        if (!isVoiceKey && !isTriplePress) return false

        if (event.action == KeyEvent.ACTION_DOWN) {
            val now = System.currentTimeMillis()
            if (now - lastTriggerAt > 800L) {
                lastTriggerAt = now
                wakeAssistant()
            }
        }
        // Consume both DOWN and UP so the media player does not restart/skip the song.
        return true
    }

    private fun wakeAssistant() {
        val candidates = listOf(
            Intent(Intent.ACTION_VOICE_COMMAND),
            Intent(Intent.ACTION_ASSIST),
        )
        for (intent in candidates) {
            try {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
    }
}
