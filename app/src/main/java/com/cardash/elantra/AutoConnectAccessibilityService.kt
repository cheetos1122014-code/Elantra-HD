package com.cardash.elantra

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AutoConnectAccessibilityService : AccessibilityService() {

    companion object {
        var instance: AutoConnectAccessibilityService? = null
    }

    private var lastClickTime = 0L
    private var pickMapsUntil = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    fun triggerSplitScreenAndPickMaps(): Boolean {
        pickMapsUntil = SystemClock.uptimeMillis() + 3500L
        return try {
            performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
        } catch (_: Exception) {
            false
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val now = SystemClock.uptimeMillis()
        val root = rootInActiveWindow ?: return

        // If we just triggered Split-Screen, auto-tap "Maps" / "خرائط" in the launcher/recents picker
        if (now < pickMapsUntil && !pkg.contains("cardash") && !pkg.contains("maps")) {
            val mapLabels = listOf("Maps", "Google Maps", "خرائط Google", "خرائط")
            for (lbl in mapLabels) {
                val nodes = root.findAccessibilityNodeInfosByText(lbl)
                if (!nodes.isNullOrEmpty()) {
                    for (n in nodes) {
                        if (clickNodeOrParent(n)) {
                            pickMapsUntil = 0L
                            lastClickTime = now
                            return
                        }
                    }
                }
            }
        }

        if (!pkg.contains("systemui") && !pkg.contains("android") && !pkg.contains("settings") && !pkg.contains("link")) {
            return
        }
        if (now - lastClickTime < 1200L) return

        val targets = listOf(
            "Start now", "البدء الآن", "بدء الآن",
            "Transfer files", "File Transfer", "Transferring files", "نقل الملفات"
        )
        for (label in targets) {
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
