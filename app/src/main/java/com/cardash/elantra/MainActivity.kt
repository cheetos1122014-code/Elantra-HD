package com.cardash.elantra

import android.Manifest
import android.app.AlertDialog
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONArray
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import android.graphics.Outline
import android.view.ViewOutlineProvider
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), LocationListener {

    private lateinit var rootContainer: LinearLayout
    private lateinit var mapContainer: FrameLayout
    private lateinit var osmMap: MapView
    private lateinit var topBarWeb: WebView
    private lateinit var webView: WebView

    private var isNightMode = true
    private var currentThemeIndex = 1 // 0=Minimal, 1=Sporty, 2=Cards
    private var currentPage = 0

    private var currentSpeedKmh = 0
    private var tripMeters = 0.0
    private var lastLocation: Location? = null
    private var gpsLabel = "GPS..."
    private var carMarker: Marker? = null
    private var followCar = true
    private var firstGpsSkipped = false
    private var lastGpsTimeMs = 0L
    private var spectrumHelper: AudioSpectrumHelper? = null
    private var topReady = false
    private var webReady = false

    private lateinit var locationManager: LocationManager
    private val handler = Handler(Looper.getMainLooper())

    private val ticker = object : Runnable {
        override fun run() {
            if (lastGpsTimeMs > 0L && android.os.SystemClock.elapsedRealtime() - lastGpsTimeMs > 3500L) {
                currentSpeedKmh = 0
                gpsLabel = "GPS..."
            }
            pushStateToWeb()
            handler.postDelayed(this, 1000)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")

    private fun wakeAndUnlock() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
                val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                km.requestDismissKeyguard(this, null)
            } else {
                @Suppress("DEPRECATION")
                window.addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                )
            }
        } catch (_: Exception) {}
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent?.getBooleanExtra("wake_from_power", false) == true) {
            wakeAndUnlock()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().userAgentValue = packageName
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        wakeAndUnlock()
        setContentView(R.layout.activity_main)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        window.statusBarColor = android.graphics.Color.parseColor("#050811")
        window.navigationBarColor = android.graphics.Color.parseColor("#050811")
        enableFullScreen()

        val prefs = getSharedPreferences("cardash_prefs", Context.MODE_PRIVATE)
        isNightMode = prefs.getBoolean("night_mode", true)
        currentThemeIndex = prefs.getInt("theme_idx", 1)
        currentPage = prefs.getInt("last_page", 0)

        rootContainer = findViewById(R.id.rootContainer)
        mapContainer = findViewById(R.id.mapContainer)
        osmMap = findViewById(R.id.osmMap)
        topBarWeb = findViewById(R.id.topBarWeb)
        webView = findViewById(R.id.webView)
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { v, insets ->
            if (isInMultiWindowMode) {
                val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                v.setPadding(0, sys.top, 0, sys.bottom)
            } else {
                v.setPadding(0, 0, 0, 0)
            }
            insets
        }

        osmMap.setMultiTouchControls(true)
        osmMap.controller.setZoom(17.5)
        osmMap.controller.setCenter(GeoPoint(30.0131, 31.2089))
        osmMap.clipToOutline = true
        osmMap.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, 18f * resources.displayMetrics.density)
            }
        }
        applyThemeColors()

        findViewById<Button>(R.id.btnZoomIn).setOnClickListener { osmMap.controller.zoomIn() }
        findViewById<Button>(R.id.btnZoomOut).setOnClickListener { osmMap.controller.zoomOut() }
        findViewById<Button>(R.id.btnCenterMap).setOnClickListener {
            followCar = true
            lastLocation?.let { osmMap.controller.animateTo(GeoPoint(it.latitude, it.longitude)) }
        }

        val bridge = WebBridge()

        topBarWeb.settings.apply {
            javaScriptEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        topBarWeb.addJavascriptInterface(bridge, "Android")
        topBarWeb.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                topReady = true
                pushStateToWeb()
            }
        }
        topBarWeb.loadUrl("file:///android_asset/topbar.html")

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        webView.addJavascriptInterface(bridge, "Android")
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                webReady = true
                webView.evaluateJavascript("applyTheme($currentThemeIndex, $isNightMode)", null)
                webView.evaluateJavascript("showPage($currentPage)", null)
                val mapsIco = drawableToBase64(AppHelper.getAppIcon(this@MainActivity, AppHelper.mapsPackage(this@MainActivity)))
                val didiIco = drawableToBase64(AppHelper.getAppIcon(this@MainActivity, AppHelper.didiPackage(this@MainActivity)))
                val angIco = drawableToBase64(AppHelper.getAppIcon(this@MainActivity, AppHelper.anghamiPackage(this@MainActivity)))
                webView.evaluateJavascript(
                    "setAppIcons(${JSONObject.quote(mapsIco)}, ${JSONObject.quote(didiIco)}, ${JSONObject.quote(angIco)})",
                    null
                )
                pushPlaylistsToWeb()
                pushStateToWeb()
            }
        }
        webView.loadUrl("file:///android_asset/dash.html")

        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        checkAndRequestPermissions()
        handler.post(ticker)
    }

    override fun onResume() {
        super.onResume()
        currentPage = getSharedPreferences("cardash_prefs", Context.MODE_PRIVATE).getInt("last_page", currentPage)
        updateWindowModeUI(isInMultiWindowMode)
        if (webReady) webView.evaluateJavascript("showPage($currentPage)", null)
        osmMap.onResume()
        startLocationUpdates()
        startSpectrum()
        // Hide floating bubble while inside Elantra HD
        stopService(Intent(this, FloatingOverlayService::class.java))
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        updateWindowModeUI(isInMultiWindowMode)
    }

    private fun updateWindowModeUI(inSplit: Boolean) {
        if (inSplit) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.statusBarColor = android.graphics.Color.parseColor("#050811")
            window.navigationBarColor = android.graphics.Color.parseColor("#050811")
            ViewCompat.requestApplyInsets(rootContainer)
            if (currentPage == 2) {
                mapContainer.visibility = View.GONE
                if (webReady) webView.evaluateJavascript("showPage(2)", null)
            }
        } else {
            enableFullScreen()
            if (currentPage == 2) mapContainer.visibility = View.VISIBLE
        }
        pushStateToWeb()
        val tbParams = topBarWeb.layoutParams
        val dp = if (inSplit) 32 else 44
        tbParams.height = (dp * resources.displayMetrics.density).toInt()
        topBarWeb.layoutParams = tbParams
    }

    override fun onPause() {
        super.onPause()
        osmMap.onPause()
        spectrumHelper?.stop()
        // Show compact floating bubble whenever user leaves Elantra HD (Home, Maps, DiDi, Anghami)
        if (Settings.canDrawOverlays(this)) {
            startService(Intent(this, FloatingOverlayService::class.java))
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(ticker)
        locationManager.removeUpdates(this)
        QuranRadioPlayer.stop()
        spectrumHelper?.stop()
        stopService(Intent(this, FloatingOverlayService::class.java))
    }

    private fun applyThemeColors() {
        val bgHex = if (isNightMode) {
            when (currentThemeIndex) { 0 -> "#000000"; 1 -> "#050811"; else -> "#0F172A" }
        } else {
            when (currentThemeIndex) { 0 -> "#FFFFFF"; 1 -> "#F8FAFC"; else -> "#E2E8F0" }
        }
        rootContainer.setBackgroundColor(Color.parseColor(bgHex))
        osmMap.setTileSource(TileSourceFactory.MAPNIK)
        if (isNightMode) {
            val inv = ColorMatrix(floatArrayOf(
                -0.85f, 0f, 0f, 0f, 220f,
                0f, -0.82f, 0f, 0f, 225f,
                0f, 0f, -0.75f, 0f, 235f,
                0f, 0f, 0f, 1f, 0f
            ))
            osmMap.overlayManager.tilesOverlay.setColorFilter(ColorMatrixColorFilter(inv))
        } else {
            osmMap.overlayManager.tilesOverlay.setColorFilter(null)
        }
    }


    private fun getPlaylistsJson(): String {
        val prefs = getSharedPreferences("cardash_prefs", Context.MODE_PRIVATE)
        val saved = prefs.getString("anghami_playlists", null)
        if (!saved.isNullOrEmpty()) return saved
        val defaults = JSONArray().apply {
            put(JSONObject().put("name", "music").put("url", "https://open.anghami.com/4t3n9vcLB8b"))
            put(JSONObject().put("name", "test").put("url", "https://open.anghami.com/OrZFOieLB8b"))
            put(JSONObject().put("name", "ALX").put("url", "https://open.anghami.com/JSbdUsfLB8b"))
            put(JSONObject().put("name", "90's").put("url", "https://open.anghami.com/IkruWfhLB8b"))
        }
        return defaults.toString()
    }

    private fun pushPlaylistsToWeb() {
        if (!webReady) return
        val json = getPlaylistsJson()
        webView.evaluateJavascript("renderPlaylists(${JSONObject.quote(json)})", null)
    }

    private fun pushStateToWeb() {
        val clock = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
        if (topReady) {
            topBarWeb.evaluateJavascript(
                "syncTop($currentPage, $currentThemeIndex, $isNightMode, ${JSONObject.quote(clock)}, ${JSONObject.quote(gpsLabel)})",
                null
            )
        }
        if (webReady) {
            val trip = String.format(Locale.US, "%.1f km", tripMeters / 1000.0)
            val track = MediaNotificationListener.fetchCurrentTrack(this)
            val artB64 = bitmapToBase64(track.albumArt)
            val qState = when {
                QuranRadioPlayer.isPlaying -> 2
                QuranRadioPlayer.isLoading -> 1
                else -> 0
            }
            val js = "updateState($currentSpeedKmh, ${JSONObject.quote(trip)}, " +
                "${JSONObject.quote(track.title)}, ${JSONObject.quote(track.artist)}, " +
                "${track.isPlaying}, ${JSONObject.quote(artB64)}, $qState)"
            webView.evaluateJavascript(js, null)
        }
    }

    private fun bitmapToBase64(bmp: Bitmap?): String {
        if (bmp == null) return ""
        val scaled = Bitmap.createScaledBitmap(bmp, 160, 160, true)
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
        return "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    private fun drawableToBase64(d: Drawable?): String {
        if (d == null) return ""
        val bmp = if (d is BitmapDrawable && d.bitmap != null) {
            d.bitmap
        } else {
            val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            d.setBounds(0, 0, c.width, c.height)
            d.draw(c)
            b
        }
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 90, baos)
        return "data:image/png;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    private fun enableFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun checkAndRequestPermissions() {
        val perms = mutableListOf<String>()
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (perms.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 101)
        } else {
            startLocationUpdates()
            startSpectrum()
        }
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        val listeners = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        if (!listeners.contains(packageName)) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }



    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        startLocationUpdates()
        startSpectrum()
    }

    private fun startSpectrum() {
        if (spectrumHelper == null) {
            spectrumHelper = AudioSpectrumHelper(this) { bands ->
                runOnUiThread {
                    if (webReady) {
                        val csv = bands.joinToString(",")
                        webView.evaluateJavascript("updateSpectrum([$csv])", null)
                    }
                }
            }
        }
        spectrumHelper?.start()
    }

    private fun startLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            try {
                val last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                if (last != null && lastLocation == null) {
                    lastLocation = last
                    updateMapMarker(last)
                }
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 10f, this)
            } catch (_: Exception) {}
        }
    }

    private fun updateMapMarker(location: Location) {
        val geo = GeoPoint(location.latitude, location.longitude)
        if (carMarker == null) {
            carMarker = Marker(osmMap).apply {
                position = geo
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            }
            osmMap.overlays.add(carMarker)
        } else {
            carMarker?.position = geo
        }
        if (followCar) {
            osmMap.controller.animateTo(geo)
        }
        osmMap.invalidate()
    }

    override fun onLocationChanged(location: Location) {
        if (location.provider == LocationManager.GPS_PROVIDER) {
            lastGpsTimeMs = android.os.SystemClock.elapsedRealtime()
            val accurate = !location.hasAccuracy() || location.accuracy <= 40f
            gpsLabel = if (accurate) "GPS Connected" else "GPS Weak..."
            if (!firstGpsSkipped) {
                firstGpsSkipped = true
                lastLocation = location
                updateMapMarker(location)
                return
            }
            if (accurate) {
                val speedKmh = if (location.hasSpeed()) (location.speed * 3.6f).toInt() else 0
                currentSpeedKmh = if (speedKmh < 2) 0 else speedKmh
                lastLocation?.let { prev ->
                    val prevAcc = !prev.hasAccuracy() || prev.accuracy <= 40f
                    if (prev.provider == LocationManager.GPS_PROVIDER && prevAcc) {
                        val dist = prev.distanceTo(location).toDouble()
                        if (dist in 5.0..150.0 && (!location.hasSpeed() || location.speed >= 0.5f)) {
                            tripMeters += dist
                        }
                    }
                }
            } else {
                currentSpeedKmh = 0
            }
        }
        lastLocation = location
        updateMapMarker(location)
    }

    override fun onProviderDisabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) gpsLabel = "GPS Off"
    }


    private fun refreshLiveFloatingPreview() {
        if (Settings.canDrawOverlays(this)) {
            stopService(Intent(this, FloatingOverlayService::class.java))
            startService(Intent(this, FloatingOverlayService::class.java))
        }
    }

    private fun showFloatingSettingsDialog() {
        val prefs = getSharedPreferences("cardash_prefs", Context.MODE_PRIVATE)
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 24, 44, 16)
        }
        scroll.addView(root)

        val sizeLabel = TextView(this).apply {
            val cur = prefs.getInt("flt_size_dp", 44).coerceIn(28, 112)
            text = "Floating Icon Size: ${cur}dp"
            textSize = 15f
        }
        val sizeBar = SeekBar(this).apply {
            max = 84 // 28..112 (56dp is near middle)
            progress = (prefs.getInt("flt_size_dp", 44) - 28).coerceIn(0, 84)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + 28
                    sizeLabel.text = "Floating Icon Size: ${v}dp"
                    if (fromUser) {
                        prefs.edit().putInt("flt_size_dp", v).apply()
                        refreshLiveFloatingPreview()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(sizeLabel)
        root.addView(sizeBar)

        val alphaLabel = TextView(this).apply {
            val cur = prefs.getInt("flt_alpha", 88)
            text = "Floating Opacity: $cur%"
            textSize = 15f
            setPadding(0, 18, 0, 0)
        }
        val alphaBar = SeekBar(this).apply {
            max = 75 // 25..100
            progress = (prefs.getInt("flt_alpha", 88) - 25).coerceIn(0, 75)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + 25
                    alphaLabel.text = "Floating Opacity: $v%"
                    if (fromUser) {
                        prefs.edit().putInt("flt_alpha", v).apply()
                        refreshLiveFloatingPreview()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(alphaLabel)
        root.addView(alphaBar)

        val cbHome = CheckBox(this).apply {
            text = "Show Home Icon"; isChecked = prefs.getBoolean("flt_show_home", true)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("flt_show_home", checked).apply(); refreshLiveFloatingPreview() }
        }
        val cbMaps = CheckBox(this).apply {
            text = "Show Google Maps"; isChecked = prefs.getBoolean("flt_show_maps", true)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("flt_show_maps", checked).apply(); refreshLiveFloatingPreview() }
        }
        val cbDidi = CheckBox(this).apply {
            text = "Show DiDi"; isChecked = prefs.getBoolean("flt_show_didi", true)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("flt_show_didi", checked).apply(); refreshLiveFloatingPreview() }
        }
        val cbAng = CheckBox(this).apply {
            text = "Show Anghami"; isChecked = prefs.getBoolean("flt_show_anghami", true)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("flt_show_anghami", checked).apply(); refreshLiveFloatingPreview() }
        }
        root.addView(cbHome); root.addView(cbMaps); root.addView(cbDidi); root.addView(cbAng)

        val btnAddApp = Button(this).apply {
            text = "+ Add / Remove Extra App on Floating Bar"
            isAllCaps = false
            setOnClickListener { showExtraAppsPicker() }
        }
        val btnAutoConnect = Button(this).apply {
            text = "⚡ Enable Auto-Tap (Start now / Transfer files)"
            isAllCaps = false
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Enable 'Elantra HD Auto-Connect'", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        root.addView(btnAddApp)
        root.addView(btnAutoConnect)

        // Show live preview immediately while editing
        refreshLiveFloatingPreview()

        val dlg = AlertDialog.Builder(this)
            .setTitle("Elantra HD Settings")
            .setView(scroll)
            .setPositiveButton("Done") { _, _ ->
                stopService(Intent(this, FloatingOverlayService::class.java))
                Toast.makeText(this, "Settings Saved!", Toast.LENGTH_SHORT).show()
            }
            .create()

        dlg.setOnDismissListener {
            stopService(Intent(this, FloatingOverlayService::class.java))
        }
        dlg.show()
    }

    private fun showExtraAppsPicker() {
        val prefs = getSharedPreferences("cardash_prefs", Context.MODE_PRIVATE)
        val pm = packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        val apps = pm.queryIntentActivities(mainIntent, 0)
            .sortedBy { it.loadLabel(pm).toString().lowercase(Locale.ROOT) }
        val labels = apps.map { it.loadLabel(pm).toString() }.toTypedArray()
        val pkgs = apps.map { it.activityInfo.packageName }
        val selected = (prefs.getString("flt_extra_pkgs", "") ?: "")
            .split(",").map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
        val checked = BooleanArray(pkgs.size) { i -> selected.contains(pkgs[i]) }

        AlertDialog.Builder(this)
            .setTitle("Extra Floating Bar Apps")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                if (isChecked) selected.add(pkgs[which]) else selected.remove(pkgs[which])
            }
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString("flt_extra_pkgs", selected.joinToString(",")).apply()
                refreshLiveFloatingPreview()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    inner class WebBridge {
        @JavascriptInterface
        fun setPage(page: Int) {
            runOnUiThread {
                currentPage = page
                getSharedPreferences("cardash_prefs", Context.MODE_PRIVATE).edit()
                    .putInt("last_page", page).apply()
                if (page == 2) {
                    if (isInMultiWindowMode) {
                        mapContainer.visibility = View.GONE
                    } else {
                        val acc = AutoConnectAccessibilityService.instance
                        val mapsPkg = AppHelper.mapsPackage(this@MainActivity)
                        if (acc != null && mapsPkg != null) {
                            val launch = packageManager.getLaunchIntentForPackage(mapsPkg)
                            if (launch != null) {
                                mapContainer.visibility = View.GONE
                                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                acc.startSplitWithMapsOnRight()
                                startActivity(launch)
                            }
                        } else {
                            mapContainer.visibility = View.VISIBLE
                            if (acc == null) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "فعّل Elantra HD Auto-Connect من Accessibility لفتح Google Maps تلقائياً",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                } else {
                    mapContainer.visibility = View.GONE
                }
                if (webReady) webView.evaluateJavascript("showPage($page)", null)
                pushStateToWeb()
            }
        }

        @JavascriptInterface
        fun nextTheme() {
            runOnUiThread {
                currentThemeIndex = (currentThemeIndex + 1) % 3
                getSharedPreferences("cardash_prefs", Context.MODE_PRIVATE).edit()
                    .putInt("theme_idx", currentThemeIndex).apply()
                applyThemeColors()
                if (webReady) webView.evaluateJavascript("applyTheme($currentThemeIndex, $isNightMode)", null)
                webView.evaluateJavascript("showPage($currentPage)", null)
                pushStateToWeb()
            }
        }

        @JavascriptInterface
        fun toggleDayNight() {
            runOnUiThread {
                isNightMode = !isNightMode
                getSharedPreferences("cardash_prefs", Context.MODE_PRIVATE).edit()
                    .putBoolean("night_mode", isNightMode).apply()
                applyThemeColors()
                if (webReady) webView.evaluateJavascript("applyTheme($currentThemeIndex, $isNightMode)", null)
                webView.evaluateJavascript("showPage($currentPage)", null)
                pushStateToWeb()
            }
        }

        @JavascriptInterface
        fun resetTrip() {
            runOnUiThread {
                tripMeters = 0.0
                pushStateToWeb()
            }
        }

        @JavascriptInterface
        fun playPause() {
            runOnUiThread {
                MediaNotificationListener.togglePlayPause(this@MainActivity)
                handler.postDelayed({ pushStateToWeb() }, 350)
            }
        }

        @JavascriptInterface
        fun next() {
            runOnUiThread {
                MediaNotificationListener.next(this@MainActivity)
                handler.postDelayed({ pushStateToWeb() }, 350)
            }
        }

        @JavascriptInterface
        fun prev() {
            runOnUiThread {
                MediaNotificationListener.prev(this@MainActivity)
                handler.postDelayed({ pushStateToWeb() }, 350)
            }
        }


        @JavascriptInterface
        fun seekForward() {
            runOnUiThread {
                MediaNotificationListener.seekBy(this@MainActivity, 8000L)
            }
        }

        @JavascriptInterface
        fun seekBackward() {
            runOnUiThread {
                MediaNotificationListener.seekBy(this@MainActivity, -8000L)
            }
        }

        @JavascriptInterface
        fun openMaps() {
            runOnUiThread {
                if (!AppHelper.launchApp(this@MainActivity, AppHelper.mapsPackage(this@MainActivity))) {
                    Toast.makeText(this@MainActivity, "Google Maps not installed", Toast.LENGTH_SHORT).show()
                }
            }
        }


        @JavascriptInterface
        fun openWhatsApp() {
            runOnUiThread {
                if (!AppHelper.launchApp(this@MainActivity, AppHelper.whatsappPackage(this@MainActivity))) {
                    Toast.makeText(this@MainActivity, "WhatsApp not installed", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun openDidi() {
            runOnUiThread {
                if (!AppHelper.launchApp(this@MainActivity, AppHelper.didiPackage(this@MainActivity))) {
                    Toast.makeText(this@MainActivity, "DiDi not installed", Toast.LENGTH_SHORT).show()
                }
            }
        }


        @JavascriptInterface
        fun openPlaylist(url: String) {
            runOnUiThread {
                try {
                    val angPkg = AppHelper.anghamiPackage(this@MainActivity)
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (angPkg != null) setPackage(angPkg)
                    }
                    startActivity(intent)
                } catch (_: Exception) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Could not open playlist", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        @JavascriptInterface
        fun promptAddPlaylist() {
            runOnUiThread {
                val layout = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(48, 24, 48, 12)
                }
                val etName = EditText(this@MainActivity).apply { hint = "Playlist Name (e.g. Chill)" }
                val etUrl = EditText(this@MainActivity).apply { hint = "https://open.anghami.com/..." }
                layout.addView(etName)
                layout.addView(etUrl)

                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Add Anghami Playlist")
                    .setView(layout)
                    .setPositiveButton("Save") { _, _ ->
                        val name = etName.text.toString().trim()
                        val url = etUrl.text.toString().trim()
                        if (name.isNotEmpty() && url.isNotEmpty()) {
                            val arr = JSONArray(getPlaylistsJson())
                            arr.put(JSONObject().put("name", name).put("url", url))
                            getSharedPreferences("cardash_prefs", Context.MODE_PRIVATE).edit()
                                .putString("anghami_playlists", arr.toString()).apply()
                            pushPlaylistsToWeb()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }



        @JavascriptInterface
        fun openSettings() {
            runOnUiThread { showFloatingSettingsDialog() }
        }

        @JavascriptInterface
        fun toggleQuranRadio() {
            runOnUiThread {
                QuranRadioPlayer.toggle(this@MainActivity) { pushStateToWeb() }
            }
        }

        @JavascriptInterface
        fun openAnghami() {
            runOnUiThread {
                if (!AppHelper.launchApp(this@MainActivity, AppHelper.anghamiPackage(this@MainActivity))) {
                    Toast.makeText(this@MainActivity, "Anghami not installed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
