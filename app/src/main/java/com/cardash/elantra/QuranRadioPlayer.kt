package com.cardash.elantra

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper

object QuranRadioPlayer {
    private const val STREAM_URL = "https://stream.radiojar.com/8s5u5tpdtwzuv"
    private var player: MediaPlayer? = null
    @Volatile var isPlaying: Boolean = false
        private set
    @Volatile var isLoading: Boolean = false
        private set

    fun toggle(onStateChanged: () -> Unit) {
        if (isPlaying || isLoading) {
            stop()
            onStateChanged()
        } else {
            start(onStateChanged)
        }
    }

    fun start(onStateChanged: () -> Unit) {
        stop()
        isLoading = true
        onStateChanged()
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            mp.setDataSource(STREAM_URL)
            mp.setOnPreparedListener {
                isLoading = false
                isPlaying = true
                it.start()
                Handler(Looper.getMainLooper()).post { onStateChanged() }
            }
            mp.setOnErrorListener { _, _, _ ->
                isLoading = false
                isPlaying = false
                Handler(Looper.getMainLooper()).post { onStateChanged() }
                true
            }
            mp.prepareAsync()
        } catch (_: Exception) {
            isLoading = false
            isPlaying = false
            onStateChanged()
        }
    }

    fun stop() {
        isLoading = false
        isPlaying = false
        try {
            player?.stop()
        } catch (_: Exception) {}
        try {
            player?.release()
        } catch (_: Exception) {}
        player = null
    }
}
