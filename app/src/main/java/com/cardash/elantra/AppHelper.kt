package com.cardash.elantra

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable

object AppHelper {

    fun findPackage(context: Context, candidates: List<String>, keywords: List<String>): String? {
        val pm = context.packageManager
        for (pkg in candidates) {
            if (pm.getLaunchIntentForPackage(pkg) != null) return pkg
        }
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(mainIntent, 0)
        for (ri in apps) {
            val pkg = ri.activityInfo.packageName
            val label = ri.loadLabel(pm).toString()
            if (keywords.any { kw ->
                    pkg.contains(kw, ignoreCase = true) || label.contains(kw, ignoreCase = true)
                }) {
                return pkg
            }
        }
        return null
    }

    fun getAppIcon(context: Context, pkg: String?): Drawable? {
        if (pkg == null) return null
        return try {
            context.packageManager.getApplicationIcon(pkg)
        } catch (_: Exception) {
            null
        }
    }

    fun launchApp(context: Context, pkg: String?): Boolean {
        if (pkg == null) return false
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (context is android.app.Activity && context.isInMultiWindowMode) {
            intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        }
        context.startActivity(intent)
        return true
    }

    fun didiPackage(context: Context): String? = findPackage(
        context,
        listOf("com.didiglobal.passenger", "com.didi.global.driver", "com.didiglobal.driver", "com.sdu.didi.gsui"),
        listOf("didi", "conductor")
    )

    fun mapsPackage(context: Context): String? = findPackage(
        context,
        listOf("com.google.android.apps.maps"),
        listOf("apps.maps")
    )


    fun whatsappPackage(context: Context): String? = findPackage(
        context,
        listOf("com.whatsapp", "com.whatsapp.w4b"),
        listOf("whatsapp")
    )


    fun hiLinkPackage(context: Context): String? = findPackage(
        context,
        listOf("com.hilink.app", "com.huawei.hilink", "net.easyconn", "com.carbit.carlink", "com.suding.speedplay"),
        listOf("hi-link", "hilink", "p-link", "plink", "phonelink", "mirrorlink", "autolink", "easyconn")
    )

    fun anghamiPackage(context: Context): String? = findPackage(
        context,
        listOf("com.anghami"),
        listOf("anghami")
    )
}
