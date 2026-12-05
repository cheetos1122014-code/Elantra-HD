package com.cardash.elantra

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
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
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        floatingView = LayoutInflater.from(this).inflate(R.layout.floating_bubble, null)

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

        floatingView?.let { root ->
            attachDragAndClick(root, null)

            val homeBtn = root.findViewById<ImageButton>(R.id.fltHome)
            attachDragAndClick(homeBtn) {
                val i = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
                startActivity(i)
            }

            val mapsBtn = root.findViewById<ImageButton>(R.id.fltMaps)
            AppHelper.getAppIcon(this, AppHelper.mapsPackage(this))?.let { mapsBtn.setImageDrawable(it) }
            attachDragAndClick(mapsBtn) { AppHelper.launchApp(this, AppHelper.mapsPackage(this)) }

            val didiBtn = root.findViewById<ImageButton>(R.id.fltDidi)
            AppHelper.getAppIcon(this, AppHelper.didiPackage(this))?.let { didiBtn.setImageDrawable(it) }
            attachDragAndClick(didiBtn) { AppHelper.launchApp(this, AppHelper.didiPackage(this)) }

            val angBtn = root.findViewById<ImageButton>(R.id.fltAnghami)
            AppHelper.getAppIcon(this, AppHelper.anghamiPackage(this))?.let { angBtn.setImageDrawable(it) }
            attachDragAndClick(angBtn) { AppHelper.launchApp(this, AppHelper.anghamiPackage(this)) }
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
