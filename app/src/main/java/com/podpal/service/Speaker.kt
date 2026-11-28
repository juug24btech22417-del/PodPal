package com.podpal.service

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Speaks short battery readouts. Speech is routed through the media stream, so
 * when the AirPods are connected you hear it in your ears.
 */
class Speaker(context: Context) {

    private val appContext = context.applicationContext
    private var engine: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null

    private fun warmUp() {
        if (engine != null) return
        engine = TextToSpeech(appContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (!ready) return@TextToSpeech
            engine?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            engine?.setLanguage(Locale.getDefault())
            pending?.let { say(it) }
            pending = null
        }
    }

    fun say(text: String) {
        if (engine == null) warmUp()
        if (!ready) {
            pending = text
            return
        }
        engine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
    }

    fun shutdown() {
        engine?.stop()
        engine?.shutdown()
        engine = null
        ready = false
        pending = null
    }

    private companion object {
        const val UTTERANCE_ID = "podpal"
    }
}
