package com.math.game.quizz.ui

import android.media.AudioManager
import android.media.ToneGenerator

/** Short system tones; no audio files needed. */
class Sounds {
    private val tone: ToneGenerator? by lazy { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 40) }.getOrNull() }

    fun correct() = play(ToneGenerator.TONE_PROP_BEEP, 60)
    fun wrong() = play(ToneGenerator.TONE_PROP_NACK, 140)
    fun finish() = play(ToneGenerator.TONE_PROP_ACK, 200)

    private fun play(type: Int, ms: Int) {
        runCatching { tone?.startTone(type, ms) }
    }
}
