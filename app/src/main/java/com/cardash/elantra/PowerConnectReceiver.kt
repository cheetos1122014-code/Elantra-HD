package com.cardash.elantra

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock

class PowerConnectReceiver : BroadcastReceiver() {

    companion object {
        private const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"
        private const val CAR_KIT_BT_NAME = "CAR-KIT"
        private const val DEBOUNCE_MS = 600L
        private const val BT_DEBOUNCE_MS = 6000L
        private const val RECENT_CONFIRM_GUARD_MS = 5000L
        private const val WAKE_LOCK_MS = 45000L
        private const val MIN_USB_WAIT_MS = 5000L
        private const val FALLBACK_LAUNCH_MS = 16000L
        private const val RETRY_INTERVAL_MS = 7000L
        private const val MAX_HILINK_ATTEMPTS = 2
        private const val POST_CONFIRM_RETURN_MS = 2500L
        private const val SAFETY_RETURN_CAP_MS = 10000L

        private val handler = Handler(Looper.getMainLooper())
        private val pendingRunnables = mutableListOf<Runnable>()
        private var lastConnectMs = 0L
        private var lastCarKitConnectMs = 0L
        private var lastConfirmedMs = 0L
        private var sequenceStartMs = 0L
        private var isSequenceActive = false
        private var hiLinkAttempts = 0
        private var handshakeConfirmed = false
        private var isUsbDataConnected = false

        private fun schedule(delayMs: Long, block: () -> Unit): Runnable {
            val r = object : Runnable {
                override fun run() {
                    pendingRunnables.remove(this)
                    block()
                }
            }
            pendingRunnables.add(r)
            handler.postDelayed(r, delayMs)
            return r
        }

        private fun clearRunnables() {
            for (r in pendingRunnables) {
                handler.removeCallbacks(r)
            }
            pendingRunnables.clear()
        }

        private fun cancelPending() {
            clearRunnables()
            isSequenceActive = false
            hiLinkAttempts = 0
            handshakeConfirmed = false
        }

        private fun isPowerPlugged(appCtx: Context): Boolean {
            return try {
                val batteryIntent = appCtx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
                plugged != 0
            } catch (_: Exception) {
                false
            }
        }

        private fun bringMainToFront(appCtx: Context) {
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

        private fun launchHiLinkAttempt(appCtx: Context) {
            if (!isSequenceActive || handshakeConfirmed || hiLinkAttempts >= MAX_HILINK_ATTEMPTS) {
                return
            }
            if (AutoConnectAccessibilityService.isPubgForeground()) {
                cancelPending()
                return
            }
            hiLinkAttempts++

            var launched = false
            try {
                val hiPkg = AppHelper.hiLinkPackage(appCtx)
                if (hiPkg != null) {
                    val hiIntent = appCtx.packageManager.getLaunchIntentForPackage(hiPkg)
                    if (hiIntent != null) {
                        hiIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                        appCtx.startActivity(hiIntent)
                        launched = true
                    }
                }
            } catch (_: Exception) {}

            if (!launched) {
                // Hi-Link not installed or unavailable; stay on Elantra HD
                cancelPending()
                return
            }

            if (hiLinkAttempts < MAX_HILINK_ATTEMPTS) {
                schedule(RETRY_INTERVAL_MS) {
                    launchHiLinkAttempt(appCtx)
                }
            } else {
                schedule(SAFETY_RETURN_CAP_MS) {
                    if (isSequenceActive && !handshakeConfirmed) {
                        bringMainToFront(appCtx)
                        cancelPending()
                    }
                }
            }
        }

        private fun startSequence(appCtx: Context, preferFastUsb: Boolean = false) {
            if (AutoConnectAccessibilityService.isPubgForeground()) {
                cancelPending()
                return
            }

            val now = SystemClock.uptimeMillis()
            cancelPending()
            isSequenceActive = true
            sequenceStartMs = now

            // 1. Keep screen awake while the car stereo boots up & negotiates USB
            try {
                val pm = appCtx.getSystemService(Context.POWER_SERVICE) as PowerManager
                @Suppress("DEPRECATION")
                val wl = pm.newWakeLock(
                    PowerManager.FULL_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                    "ElantraHD:PowerWake"
                )
                wl.acquire(WAKE_LOCK_MS)
            } catch (_: Exception) {}

            // 2. Wake & dismiss swipe lock immediately via MainActivity
            bringMainToFront(appCtx)

            // Check sticky USB_STATE in case USB data is already up (e.g., warm start)
            try {
                val stickyUsb = appCtx.registerReceiver(null, IntentFilter(ACTION_USB_STATE))
                val usbConnected = stickyUsb?.getBooleanExtra("connected", false) == true
                val usbConfigured = stickyUsb?.getBooleanExtra("configured", false) == true
                isUsbDataConnected = usbConnected || usbConfigured
            } catch (_: Exception) {}

            // 3. Smart launch: if USB data is already active (or CAR-KIT just connected), launch after 5s floor; otherwise 16s fallback
            val initialDelay = if (preferFastUsb || isUsbDataConnected) MIN_USB_WAIT_MS else FALLBACK_LAUNCH_MS
            schedule(initialDelay) {
                launchHiLinkAttempt(appCtx)
            }
        }

        fun onUsbStateChanged(context: Context, connected: Boolean, configured: Boolean) {
            val wasUsb = isUsbDataConnected
            val activeUsb = connected || configured
            isUsbDataConnected = activeUsb
            if (!activeUsb) return

            val appCtx = context.applicationContext
            if (AutoConnectAccessibilityService.isPubgForeground()) {
                cancelPending()
                return
            }

            val now = SystemClock.uptimeMillis()

            // If USB data just came back up after a drop (starter crank / stereo reboot)
            // and the previous sequence already tried or finished, restart cleanly
            if (!wasUsb && isPowerPlugged(appCtx) && (!isSequenceActive || hiLinkAttempts > 0)) {
                if (now - lastConfirmedMs >= RECENT_CONFIRM_GUARD_MS) {
                    startSequence(appCtx, preferFastUsb = true)
                }
                return
            }

            if (!isSequenceActive || handshakeConfirmed || hiLinkAttempts > 0) return

            val elapsed = now - sequenceStartMs
            val waitMore = (MIN_USB_WAIT_MS - elapsed).coerceAtLeast(0L)

            // Replace the 16s blind fallback with an immediate/short-floor launch now that USB data is up
            clearRunnables()
            schedule(waitMore) {
                launchHiLinkAttempt(appCtx)
            }
        }

        fun onCarKitConnected(context: Context) {
            val appCtx = context.applicationContext
            if (!isPowerPlugged(appCtx)) return
            if (AutoConnectAccessibilityService.isPubgForeground()) {
                cancelPending()
                return
            }

            val now = SystemClock.uptimeMillis()
            if (now - lastCarKitConnectMs < BT_DEBOUNCE_MS) return
            lastCarKitConnectMs = now

            if (now - lastConfirmedMs < RECENT_CONFIRM_GUARD_MS) return

            // If sequence is not active OR already tried/failed (e.g. stereo was on Radio), trigger fresh HiLink sequence
            if (!isSequenceActive || (!handshakeConfirmed && hiLinkAttempts > 0)) {
                startSequence(appCtx, preferFastUsb = true)
            }
        }

        fun onHiLinkHandshakeConfirmed(context: Context) {
            if (!isSequenceActive || handshakeConfirmed) return
            handshakeConfirmed = true
            lastConfirmedMs = SystemClock.uptimeMillis()
            clearRunnables()
            val appCtx = context.applicationContext
            schedule(POST_CONFIRM_RETURN_MS) {
                bringMainToFront(appCtx)
                cancelPending()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return

        if (action == ACTION_USB_STATE) {
            val connected = intent.getBooleanExtra("connected", false)
            val configured = intent.getBooleanExtra("configured", false)
            onUsbStateChanged(context, connected, configured)
            return
        }

        // Bluetooth CAR-KIT trigger (for old stereo booting on Radio then switching to Bluetooth)
        if (action == BluetoothDevice.ACTION_ACL_CONNECTED ||
            action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED ||
            action == BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED
        ) {
            if (action != BluetoothDevice.ACTION_ACL_CONNECTED) {
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                if (state != BluetoothProfile.STATE_CONNECTED) return
            }
            @Suppress("DEPRECATION")
            val device: BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            val name = try {
                device?.name
            } catch (_: SecurityException) {
                null
            }
            if (name != null && name.contains(CAR_KIT_BT_NAME, ignoreCase = true)) {
                onCarKitConnected(context)
            }
            return
        }

        // When power drops (engine cranking / car turned off), cancel the aborted timer immediately
        if (action == Intent.ACTION_POWER_DISCONNECTED) {
            cancelPending()
            lastConnectMs = 0L
            isUsbDataConnected = false
            return
        }

        if (action != Intent.ACTION_POWER_CONNECTED) return

        // Do not interrupt PUBG Mobile when plugging in the charger
        if (AutoConnectAccessibilityService.isPubgForeground()) {
            cancelPending()
            return
        }

        val now = SystemClock.uptimeMillis()
        // Tiny 0.6s debounce only for physical contact bounce, fast enough to recover from starter cranking
        if (now - lastConnectMs < DEBOUNCE_MS) return
        lastConnectMs = now

        startSequence(context.applicationContext, preferFastUsb = false)
    }
}