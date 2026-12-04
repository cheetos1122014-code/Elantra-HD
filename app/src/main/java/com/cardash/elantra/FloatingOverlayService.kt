package com.cardash.elantra

import android.app.Service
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
            x = 18
            y = 110
        }

        floatingView?.setOnTouchListener(object : View.OnTouchListener {
            private var initX = 0
            private var initY = 0
            private var touchX = 0f
            private var touchY = 0f
            private var moved = false

            override fun onTouch(v: View?, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initX = params.x
                        initY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        moved = false
                        return false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchX).toInt()
                        val dy = (event.rawY - touchY).toInt()
                        if (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6) moved = true
                        params.x = initX + dx
                        params.y = initY + dy
                        windowManager?.updateViewLayout(floatingView, params)
                        return moved
                    }
                }
                return false
            }
        })

        floatingView?.findViewById<ImageButton>(R.id.fltHome)?.setOnClickListener {
            val i = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            startActivity(i)
        }

        val mapsBtn = floatingView?.findViewById<ImageButton>(R.id.fltMaps)
        AppHelper.getAppIcon(this, AppHelper.mapsPackage(this))?.let { mapsBtn?.setImageDrawable(it) }
        mapsBtn?.setOnClickListener { AppHelper.launchApp(this, AppHelper.mapsPackage(this)) }

        val didiBtn = floatingView?.findViewById<ImageButton>(R.id.fltDidi)
        AppHelper.getAppIcon(this, AppHelper.didiPackage(this))?.let { didiBtn?.setImageDrawable(it) }
        didiBtn?.setOnClickListener { AppHelper.launchApp(this, AppHelper.didiPackage(this)) }

        val angBtn = floatingView?.findViewById<ImageButton>(R.id.fltAnghami)
        AppHelper.getAppIcon(this, AppHelper.anghamiPackage(this))?.let { angBtn?.setImageDrawable(it) }
        angBtn?.setOnClickListener { AppHelper.launchApp(this, AppHelper.anghamiPackage(this)) }

        windowManager?.addView(floatingView, params)
    }

    override fun onDestroy() {
        super.onDestroy()
        floatingView?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) {}
        }
    }
}
