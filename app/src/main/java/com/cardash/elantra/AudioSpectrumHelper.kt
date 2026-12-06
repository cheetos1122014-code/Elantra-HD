package com.cardash.elantra

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.core.app.ActivityCompat
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow

class AudioSpectrumHelper(
    private val context: Context,
    private val onBands: (IntArray) -> Unit
) {
    private var visualizer: Visualizer? = null
    private val smoothed = FloatArray(32)
    private var peakFloor = 24f

    fun start() {
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        if (visualizer != null) return
        try {
            val v = Visualizer(0)
            val range = Visualizer.getCaptureSizeRange()
            v.captureSize = range[1].coerceAtMost(512).coerceAtLeast(range[0])
            val maxRate = Visualizer.getMaxCaptureRate()
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vis: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}

                override fun onFftDataCapture(vis: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                    if (fft == null || fft.size < 8) return
                    val out = IntArray(32)
                    val bins = fft.size / 2
                    val usable = min(bins - 1, 96)
                    var frameMax = 0f
                    val rawDb = FloatArray(32)

                    for (i in 0 until 32) {
                        // Log-spaced frequency bins so bass, vocals, and highs each get dedicated bars
                        val t0 = (i / 32.0).pow(1.45)
                        val t1 = ((i + 1) / 32.0).pow(1.45)
                        val startBin = (1 + (t0 * usable).toInt()).coerceIn(1, bins - 1)
                        val endBin = (1 + (t1 * usable).toInt()).coerceIn(startBin, bins - 1)

                        var maxMag = 0f
                        for (b in startBin..endBin) {
                            val re = fft[b * 2].toFloat()
                            val im = fft[b * 2 + 1].toFloat()
                            val mag = hypot(re, im)
                            if (mag > maxMag) maxMag = mag
                        }
                        if (maxMag > frameMax) frameMax = maxMag
                        // dB scale: quiet acoustic ~8-15dB, strong beats ~32-44dB
                        val db = (20.0 * log10(maxMag.toDouble() + 1.0)).toFloat()
                        rawDb[i] = db
                    }

                    // If Visualizer returns dead silence (0s), report zeros so UI doesn't fake peaks on silence
                    if (frameMax < 0.8f) {
                        for (i in 0 until 32) {
                            smoothed[i] *= 0.65f
                            out[i] = smoothed[i].toInt()
                        }
                        onBands(out)
                        return
                    }

                    // Adaptive ceiling so quiet songs stay low & gentle while loud drops hit 100%
                    peakFloor = (peakFloor * 0.985f).coerceAtLeast(22f)
                    val frameMaxDb = rawDb.maxOrNull() ?: 0f
                    if (frameMaxDb > peakFloor) peakFloor = frameMaxDb

                    for (i in 0 until 32) {
                        val normalized = ((rawDb[i] - 5f) / (peakFloor - 5f).coerceAtLeast(16f)).coerceIn(0f, 1f)
                        val contrasted = normalized.toDouble().pow(1.55).toFloat() * 100f
                        // Fast attack, smooth decay
                        val alpha = if (contrasted > smoothed[i]) 0.72f else 0.32f
                        smoothed[i] = smoothed[i] * (1f - alpha) + contrasted * alpha
                        out[i] = smoothed[i].toInt().coerceIn(0, 100)
                    }
                    onBands(out)
                }
            }, (maxRate * 3 / 4).coerceAtLeast(15000), false, true)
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
