package com.cardash.elantra

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper

object QuranRadioPlayer {
    // Exclusively Cairo 98.2 FM Holy Quran Radio stream endpoints
    private val STREAMS = listOf(
        "https://stream.radiojar.com/8s5u5tpdtwzuv",
        "https://n0e.radiojar.com/8s5u5tpdtwzuv",
        "http://n05.radiojar.com/8s5u5tpdtwzuv",
        "http://n12.radiojar.com/8s5u5tpdtwzuv",
        "http://stream.radiojar.com/8s5u5tpdtwzuv"
    )
    private var player: MediaPlayer? = null
    private var streamIdx = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private var timeoutRunnable: Runnable? = null

    @Volatile var isPlaying: Boolean = false
        private set
    @Volatile var isLoading: Boolean = false
        private set

    fun toggle(context: Context, onStateChanged: () -> Unit) {
        if (isPlaying || isLoading) {
            stop()
            onStateChanged()
        } else {
            streamIdx = 0
            start(context.applicationContext, onStateChanged)
        }
    }

    private fun start(context: Context, onStateChanged: () -> Unit) {
        releaseOnly()
        if (streamIdx >= STREAMS.size) {
            isLoading = false
            isPlaying = false
            onStateChanged()
            return
        }
        isLoading = true
        onStateChanged()

        val url = STREAMS[streamIdx]
        val mp = MediaPlayer()
        player = mp

        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        val tr = Runnable {
            if (isLoading && !isPlaying) {
                streamIdx++
                start(context, onStateChanged)
            }
        }
        timeoutRunnable = tr
        mainHandler.postDelayed(tr, 10000)

        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            val headers = mapOf("User-Agent" to "Mozilla/5.0 (Android) CarDash/1.0")
            mp.setDataSource(context, Uri.parse(url), headers)
            mp.setOnPreparedListener {
                timeoutRunnable?.let { r -> mainHandler.removeCallbacks(r) }
                isLoading = false
                isPlaying = true
                it.start()
                mainHandler.post { onStateChanged() }
            }
            mp.setOnErrorListener { _, _, _ ->
                timeoutRunnable?.let { r -> mainHandler.removeCallbacks(r) }
                if (isLoading) {
                    streamIdx++
                    mainHandler.post { start(context, onStateChanged) }
                } else {
                    isLoading = false
                    isPlaying = false
                    mainHandler.post { onStateChanged() }
                }
                true
            }
            mp.prepareAsync()
        } catch (_: Exception) {
            timeoutRunnable?.let { r -> mainHandler.removeCallbacks(r) }
            streamIdx++
            start(context, onStateChanged)
        }
    }

    private fun releaseOnly() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    fun stop() {
        isLoading = false
        isPlaying = false
        releaseOnly()
    }
}
