package com.cardash.elantra

import android.accessibilityservice.AccessibilityService
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AutoConnectAccessibilityService : AccessibilityService() {

    companion object {
        var instance: AutoConnectAccessibilityService? = null

        @Volatile
        var currentForegroundPackage: String = ""

        private val pubgPackages = setOf(
            "com.tencent.ig",
            "com.pubg.krmobile",
            "com.vng.pubgmobile",
            "com.rekoo.pubgm",
            "com.pubg.imobile",
            "com.tencent.iglite",
            "com.pubg.newstate"
        )

        fun isPubgForeground(): Boolean {
            val livePkg = try {
                instance?.rootInActiveWindow?.packageName?.toString()
            } catch (_: Exception) {
                null
            }
            val pkg = (livePkg ?: currentForegroundPackage).lowercase()
            if (pkg.isBlank()) return false
            return pkg in pubgPackages || pkg.contains("pubg") || pkg.contains("tencent.ig")
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastClickTime = 0L
    private var pickElantraUntil = 0L
    private var powerReceiver: PowerConnectReceiver? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        if (powerReceiver == null) {
            powerReceiver = PowerConnectReceiver()
            try {
                val pf = IntentFilter().apply {
                    addAction(Intent.ACTION_POWER_CONNECTED)
                    addAction(Intent.ACTION_POWER_DISCONNECTED)
                    addAction("android.hardware.usb.action.USB_STATE")
                    addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                    addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                    addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                }
                registerReceiver(powerReceiver, pf)
            } catch (_: Exception) {}
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        try {
            powerReceiver?.let { unregisterReceiver(it) }
        } catch (_: Exception) {}
        powerReceiver = null
        return super.onUnbind(intent)
    }

    fun startSplitWithMapsOnRight() {
        pickElantraUntil = 0L
        handler.postDelayed({
            pickElantraUntil = SystemClock.uptimeMillis() + 6000L
            try {
                performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            } catch (_: Exception) {}
        }, 800L)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (!pkg.contains("systemui") && !pkg.contains("inputmethod") && !pkg.contains("keyboard")) {
            currentForegroundPackage = pkg
        }

        val now = SystemClock.uptimeMillis()
        val root = rootInActiveWindow ?: return

        // Maps is in Split-Screen on the RIGHT; auto-tap "Elantra HD" in the LEFT picker
        if (now < pickElantraUntil && !pkg.contains("cardash") && !pkg.contains("maps")) {
            val nodes = root.findAccessibilityNodeInfosByText("Elantra HD")
            if (!nodes.isNullOrEmpty()) {
                for (n in nodes) {
                    if (clickNodeOrParent(n)) {
                        pickElantraUntil = 0L
                        lastClickTime = now
                        return
                    }
                }
            }
        }

        if (!pkg.contains("systemui") && !pkg.contains("android") && !pkg.contains("settings") && !pkg.contains("link")) {
            return
        }
        if (now - lastClickTime < 1200L) return

        val startNowLabels = listOf("Start now", "البدء الآن", "بدء الآن")
        for (label in startNowLabels) {
            val nodes = root.findAccessibilityNodeInfosByText(label)
            if (!nodes.isNullOrEmpty()) {
                for (n in nodes) {
                    if (clickNodeOrParent(n)) {
                        lastClickTime = now
                        PowerConnectReceiver.onHiLinkHandshakeConfirmed(applicationContext)
                        return
                    }
                }
            }
        }

        val usbTransferLabels = listOf(
            "Transfer files", "File Transfer", "Transferring files", "نقل الملفات"
        )
        for (label in usbTransferLabels) {
            val nodes = root.findAccessibilityNodeInfosByText(label)
            if (!nodes.isNullOrEmpty()) {
                for (n in nodes) {
                    if (clickNodeOrParent(n)) {
                        lastClickTime = now
                        return
                    }
                }
            }
        }
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo?): Boolean {
        var cur = node
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur.isClickable) {
                return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            cur = cur.parent
            depth++
        }
        return false
    }

    override fun onInterrupt() {}
}