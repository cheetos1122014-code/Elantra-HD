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
        private var lastTriggerMs = 0L
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_POWER_CONNECTED) return
        val now = SystemClock.uptimeMillis()
        // Ignore duplicate power spikes during engine cranking
        if (now - lastTriggerMs < 16000L) return
        lastTriggerMs = now

        val appCtx = context.applicationContext

        // 1. Keep screen awake while the car stereo boots up (18s)
        try {
            val pm = appCtx.getSystemService(Context.POWER_SERVICE) as PowerManager
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "ElantraHD:PowerWake"
            )
            wl.acquire(18000L)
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

        val handler = Handler(Looper.getMainLooper())

        // 3. Wait 8s so the MP5 head unit finishes booting before Hi-Link starts handshaking
        handler.postDelayed({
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
        }, 8000L)

        // 4. Give Hi-Link 6.5s (total 14.5s) to finish video stream / Start now before switching back to Elantra HD
        handler.postDelayed({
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
        }, 14500L)
    }
}
