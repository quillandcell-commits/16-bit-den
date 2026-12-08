package com.quillandcell.bitden.emu

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * Android audio focus: phone calls, alarms and other media apps pause the game cleanly.
 * "Ducking" (e.g. a navigation prompt) is left to the system, which lowers our volume itself.
 */
class AudioFocusController(context: Context, private val onChange: (Event, active: Boolean) -> Unit) {
    enum class Event { TRANSIENT_LOSS, PERMANENT_LOSS }

    private val audioManager = context.getSystemService(AudioManager::class.java)

    private val listener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> onChange(Event.PERMANENT_LOSS, true)
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onChange(Event.TRANSIENT_LOSS, true)
            AudioManager.AUDIOFOCUS_GAIN -> onChange(Event.TRANSIENT_LOSS, false)
            else -> Unit // AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: the system ducks us automatically
        }
    }

    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setOnAudioFocusChangeListener(listener)
        .setWillPauseWhenDucked(false)
        .build()

    /** True if we may play now. */
    fun request(): Boolean = audioManager?.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    fun abandon() {
        audioManager?.abandonAudioFocusRequest(request)
    }
}
