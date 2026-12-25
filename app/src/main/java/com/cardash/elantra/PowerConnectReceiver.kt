package com.cardash.elantra

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock

class PowerConnectReceiver : BroadcastReceiver() {

    companion object {
        private val handler = Handler(Looper.getMainLooper())
        private var hiLinkTask: Runnable? = null
        private var returnMainTask: Runnable? = null
        private var lastConnectMs = 0L

        private fun cancelPending() {
            hiLinkTask?.let { handler.removeCallbacks(it) }
            returnMainTask?.let { handler.removeCallbacks(it) }
            hiLinkTask = null
            returnMainTask = null
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return

        // When power drops (engine cranking / car turned off), cancel the aborted timer immediately
        if (action == Intent.ACTION_POWER_DISCONNECTED) {
            cancelPending()
            lastConnectMs = 0L
            return
        }

        if (action != Intent.ACTION_POWER_CONNECTED) return

        val now = SystemClock.uptimeMillis()
        // Tiny 1.5s debounce only for physical contact bounce
        if (now - lastConnectMs < 1500L) return
        lastConnectMs = now

        // Clean slate: cancel any previous sequence before starting the new one
        cancelPending()

        val appCtx = context.applicationContext

        // 1. Keep screen awake while the car stereo boots up (20s)
        try {
            val pm = appCtx.getSystemService(Context.POWER_SERVICE) as PowerManager
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "ElantraHD:PowerWake"
            )
            wl.acquire(35000L)
        } catch (_: Exception) {}

        // 2. Wake & dismiss swipe lock immediately via MainActivity
        try {
            val wakeMain = Intent(appCtx, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
                putExtra("wake_from_power", true)
            }
            appCtx.startActivity(wakeMain)
        } catch (_: Exception) {}

        // 3. Wait 8.5s so the MP5 head unit finishes booting after engine start
        val hiRunnable = Runnable {
            try {
                val hiPkg = AppHelper.hiLinkPackage(appCtx)
                if (hiPkg != null) {
                    val hiIntent = appCtx.packageManager.getLaunchIntentForPackage(hiPkg)
                    if (hiIntent != null) {
                        hiIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                        appCtx.startActivity(hiIntent)
                    }
                }
            } catch (_: Exception) {}
        }
        hiLinkTask = hiRunnable
        handler.postDelayed(hiRunnable, 16000L)

        // 4. Give Hi-Link 6.5s (total 15s) to finish video stream / Start now before switching back to Elantra HD
        val mainRunnable = Runnable {
            try {
                val mainIntent = Intent(appCtx, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    )
                    putExtra("wake_from_power", true)
                }
                appCtx.startActivity(mainIntent)
            } catch (_: Exception) {}
        }
        returnMainTask = mainRunnable
        handler.postDelayed(mainRunnable, 24000L)
    }
}
