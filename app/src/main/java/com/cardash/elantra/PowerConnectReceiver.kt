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
        if (now - lastTriggerMs < 8000L) return
        lastTriggerMs = now

        val appCtx = context.applicationContext

        // 1. Acquire wake lock immediately so screen turns on
        try {
            val pm = appCtx.getSystemService(Context.POWER_SERVICE) as PowerManager
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "ElantraHD:PowerWake"
            )
            wl.acquire(7000L)
        } catch (_: Exception) {}

        // 2. Launch MainActivity right away so showWhenLocked/turnScreenOn/requestDismissKeyguard clears the swipe lock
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

        // 3. After 900ms, open Hi-Link to handshake with P-Link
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
        }, 900L)

        // 4. After 3.6s, bring Elantra HD cleanly back to the foreground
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
        }, 3600L)
    }
}
