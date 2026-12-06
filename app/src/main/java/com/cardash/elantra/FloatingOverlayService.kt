package com.cardash.elantra

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Outline
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.abs

class FloatingOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var floatingView: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        val prefs = getSharedPreferences("cardash_prefs", Context.MODE_PRIVATE)
        val sizeDp = prefs.getInt("flt_size_dp", 44).coerceIn(28, 112)
        val alphaPct = prefs.getInt("flt_alpha", 88).coerceIn(25, 100)
        val showHome = prefs.getBoolean("flt_show_home", true)
        val showMaps = prefs.getBoolean("flt_show_maps", true)
        val showDidi = prefs.getBoolean("flt_show_didi", true)
        val showAng = prefs.getBoolean("flt_show_anghami", true)
        val extraPkgs = (prefs.getString("flt_extra_pkgs", "") ?: "")
            .split(",").map { it.trim() }.filter { it.isNotEmpty() }

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_pill)
            val padH = (10 * density).toInt()
            val padV = (7 * density).toInt()
            setPadding(padH, padV, padH, padV)
            alpha = alphaPct / 100f
        }
        floatingView = container

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("flt_x", 18)
            y = prefs.getInt("flt_y", 110)
        }

        fun attachDragAndClick(view: View, onClick: (() -> Unit)? = null) {
            var initX = 0
            var initY = 0
            var touchX = 0f
            var touchY = 0f
            var moved = false

            view.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initX = params.x
                        initY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchX).toInt()
                        val dy = (event.rawY - touchY).toInt()
                        if (abs(dx) > 8 || abs(dy) > 8) moved = true
                        if (moved) {
                            params.x = initX + dx
                            params.y = initY + dy
                            try { windowManager?.updateViewLayout(floatingView, params) } catch (_: Exception) {}
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (moved) {
                            prefs.edit().putInt("flt_x", params.x).putInt("flt_y", params.y).apply()
                        } else {
                            onClick?.invoke()
                        }
                        true
                    }
                    else -> false
                }
            }
        }

        attachDragAndClick(container, null)

        val px = (sizeDp * density).toInt()
        val gap = (10 * density).toInt()
        val cornerPx = 8 * density
        var first = true

        fun addIconView(drawableRes: Int? = null, pkg: String? = null, onClick: () -> Unit) {
            val iv = ImageView(this).apply {
                setPadding(0, 0, 0, 0)
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                scaleType = ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, outline: Outline) {
                        outline.setRoundRect(0, 0, v.width, v.height, cornerPx)
                    }
                }
                val lp = LinearLayout.LayoutParams(px, px)
                if (!first) lp.marginStart = gap
                layoutParams = lp
                first = false
                if (pkg != null) {
                    val ico = AppHelper.getAppIcon(this@FloatingOverlayService, pkg)
                    if (ico != null) setImageDrawable(ico)
                    else if (drawableRes != null) setImageResource(drawableRes)
                } else if (drawableRes != null) {
                    setImageResource(drawableRes)
                }
            }
            attachDragAndClick(iv, onClick)
            container.addView(iv)
        }

        if (showHome) {
            addIconView(R.mipmap.ic_launcher, null) {
                val i = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
                startActivity(i)
            }
        }
        if (showMaps) {
            val pkg = AppHelper.mapsPackage(this)
            addIconView(android.R.drawable.ic_dialog_map, pkg) { AppHelper.launchApp(this, pkg) }
        }
        if (showDidi) {
            val pkg = AppHelper.didiPackage(this)
            addIconView(android.R.drawable.ic_menu_directions, pkg) { AppHelper.launchApp(this, pkg) }
        }
        if (showAng) {
            val pkg = AppHelper.anghamiPackage(this)
            addIconView(android.R.drawable.ic_media_play, pkg) { AppHelper.launchApp(this, pkg) }
        }
        for (extra in extraPkgs) {
            addIconView(android.R.drawable.sym_def_app_icon, extra) { AppHelper.launchApp(this, extra) }
        }

        if (container.childCount == 0) {
            addIconView(R.mipmap.ic_launcher, null) {
                val i = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
                startActivity(i)
            }
        }

        windowManager?.addView(floatingView, params)
    }

    override fun onDestroy() {
        super.onDestroy()
        floatingView?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) {}
        }
    }
}
