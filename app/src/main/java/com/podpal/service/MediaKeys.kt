package com.podpal.service

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent

/** Sends media key events so the phone's own music player reacts to ear detection. */
object MediaKeys {

    private fun send(context: Context, keyCode: Int) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    fun pause(context: Context) = send(context, KeyEvent.KEYCODE_MEDIA_PAUSE)

    fun play(context: Context) = send(context, KeyEvent.KEYCODE_MEDIA_PLAY)

    fun isPlaying(context: Context): Boolean =
        context.getSystemService(AudioManager::class.java)?.isMusicActive == true
}
