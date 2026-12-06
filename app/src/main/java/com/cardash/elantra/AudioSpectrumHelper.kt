package com.cardash.elantra

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.core.app.ActivityCompat
import kotlin.math.hypot
import kotlin.math.min

class AudioSpectrumHelper(
    private val context: Context,
    private val onBands: (IntArray) -> Unit
) {
    private var visualizer: Visualizer? = null
    private val smoothed = FloatArray(24)

    fun start() {
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        if (visualizer != null) return
        try {
            val v = Visualizer(0)
            val range = Visualizer.getCaptureSizeRange()
            v.captureSize = range[0].coerceAtLeast(128).coerceAtMost(range[1])
            val maxRate = Visualizer.getMaxCaptureRate()
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vis: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}

                override fun onFftDataCapture(vis: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                    if (fft == null || fft.size < 4) return
                    val out = IntArray(24)
                    val bins = fft.size / 2
                    val usable = min(bins - 1, 48)
                    val step = (usable / 24f).coerceAtLeast(1f)
                    for (i in 0 until 24) {
                        val idx = (1 + (i * step).toInt()).coerceIn(1, bins - 1)
                        val re = fft[idx * 2].toFloat()
                        val im = fft[idx * 2 + 1].toFloat()
                        val mag = hypot(re, im)
                        val norm = ((mag / 48f) * 100f).coerceIn(0f, 100f)
                        smoothed[i] = smoothed[i] * 0.45f + norm * 0.55f
                        out[i] = smoothed[i].toInt()
                    }
                    onBands(out)
                }
            }, (maxRate / 2).coerceAtLeast(10000), false, true)
            v.enabled = true
            visualizer = v
        } catch (_: Exception) {
            stop()
        }
    }

    fun stop() {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (_: Exception) {}
        visualizer = null
    }
}
