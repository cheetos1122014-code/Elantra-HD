package com.cardash.elantra

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), LocationListener {

    private lateinit var rootContainer: FrameLayout
    private lateinit var viewPager: ViewPager2
    private lateinit var tvClock: TextView
    private lateinit var tvGpsStatus: TextView
    private lateinit var tvPageLabel: TextView
    private lateinit var btnTheme: Button
    private lateinit var btnDayNight: Button

    private var isNightMode = false
    private var currentThemeIndex = 2 // 0 = Minimal, 1 = Sporty, 2 = Cards

    private var currentSpeedKmh = 0
    private var tripMeters = 0.0
    private var lastLocation: Location? = null
    private var currentTrack = TrackInfo("Anghami", "Tap ▶ to Play", "Anghami ready", false, null)

    private lateinit var locationManager: LocationManager
    private val handler = Handler(Looper.getMainLooper())
    private var pagerAdapter: DashPagerAdapter? = null
    private var osmMapView: MapView? = null
    private var carMarker: Marker? = null
    private var followCar = true

    private val ticker = object : Runnable {
        override fun run() {
            tvClock.text = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
            currentTrack = MediaNotificationListener.fetchCurrentTrack(this@MainActivity)
            pagerAdapter?.refreshData()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().userAgentValue = packageName
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        enableFullScreen()

        val prefs = getSharedPreferences("cardash_prefs", Context.MODE_PRIVATE)
        isNightMode = prefs.getBoolean("night_mode", false)
        currentThemeIndex = prefs.getInt("theme_idx", 2)

        rootContainer = findViewById(R.id.rootContainer)
        viewPager = findViewById(R.id.viewPager)
        tvClock = findViewById(R.id.tvClock)
        tvGpsStatus = findViewById(R.id.tvGpsStatus)
        tvPageLabel = findViewById(R.id.tvPageLabel)
        btnTheme = findViewById(R.id.btnTheme)
        btnDayNight = findViewById(R.id.btnDayNight)

        pagerAdapter = DashPagerAdapter()
        viewPager.adapter = pagerAdapter
        viewPager.offscreenPageLimit = 3

        viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                val labels = listOf("Dashboard", "Anghami", "Map + Dash", "Google Maps")
                tvPageLabel.text = labels.getOrElse(position) { "Dashboard" }
                if (position == 3) {
                    openGoogleMaps()
                }
            }
        })

        btnTheme.setOnClickListener {
            currentThemeIndex = (currentThemeIndex + 1) % 3
            prefs.edit().putInt("theme_idx", currentThemeIndex).apply()
            applyGlobalTheme()
            pagerAdapter?.refreshTheme()
        }

        btnDayNight.setOnClickListener {
            isNightMode = !isNightMode
            prefs.edit().putBoolean("night_mode", isNightMode).apply()
            applyGlobalTheme()
            pagerAdapter?.refreshTheme()
        }

        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        checkAndRequestPermissions()
        applyGlobalTheme()
        handler.post(ticker)
    }

    override fun onResume() {
        super.onResume()
        enableFullScreen()
        osmMapView?.onResume()
        startLocationUpdates()
        // Hide floating bubble while inside Elantra HD itself
        stopService(Intent(this, FloatingOverlayService::class.java))
    }

    override fun onPause() {
        super.onPause()
        osmMapView?.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(ticker)
        locationManager.removeUpdates(this)
        stopService(Intent(this, FloatingOverlayService::class.java))
    }

    private fun showFloatingBubble() {
        if (Settings.canDrawOverlays(this)) {
            startService(Intent(this, FloatingOverlayService::class.java))
        }
    }

    private fun enableFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun checkAndRequestPermissions() {
        val needed = mutableListOf<String>()
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 101)
        } else {
            startLocationUpdates()
        }

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Enable 'Display over other apps' for the floating button", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        val enabledListeners = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        if (!enabledListeners.contains(packageName)) {
            Toast.makeText(this, "Enable Notification Access for Anghami", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun startLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            try {
                // Grab last known location immediately so map centers on user's area right away
                val last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                if (last != null && lastLocation == null) {
                    lastLocation = last
                    updateMapMarker(last)
                }
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, this)
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 10f, this)
            } catch (_: Exception) {}
        }
    }

    private fun updateMapMarker(location: Location) {
        val geo = GeoPoint(location.latitude, location.longitude)
        osmMapView?.let { map ->
            if (carMarker == null) {
                carMarker = Marker(map).apply {
                    position = geo
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                }
                map.overlays.add(carMarker)
            } else {
                carMarker?.position = geo
            }
            if (followCar) {
                map.controller.animateTo(geo)
            }
            map.invalidate()
        }
    }

    override fun onLocationChanged(location: Location) {
        if (location.provider == LocationManager.GPS_PROVIDER) {
            tvGpsStatus.text = "GPS Connected"
            val speedKmh = (location.speed * 3.6f).toInt()
            currentSpeedKmh = if (speedKmh < 2) 0 else speedKmh

            lastLocation?.let { prev ->
                if (prev.provider == LocationManager.GPS_PROVIDER) {
                    val dist = prev.distanceTo(location).toDouble()
                    if (dist in 3.0..200.0 && location.speed > 0.5f) {
                        tripMeters += dist
                    }
                }
            }
        }
        lastLocation = location
        updateMapMarker(location)
        pagerAdapter?.refreshData()
    }

    override fun onProviderDisabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) tvGpsStatus.text = "GPS Off"
    }

    private fun openGoogleMaps() {
        showFloatingBubble()
        if (!AppHelper.launchApp(this, AppHelper.mapsPackage(this))) {
            Toast.makeText(this, "Google Maps not installed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openDidi() {
        showFloatingBubble()
        if (!AppHelper.launchApp(this, AppHelper.didiPackage(this))) {
            Toast.makeText(this, "DiDi not installed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openAnghami() {
        showFloatingBubble()
        if (!AppHelper.launchApp(this, AppHelper.anghamiPackage(this))) {
            Toast.makeText(this, "Anghami not installed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun palette(): ThemeColors {
        return if (!isNightMode) {
            when (currentThemeIndex) {
                0 -> ThemeColors(
                    bg = Color.parseColor("#FFFFFF"),
                    card = Color.parseColor("#F1F5F9"),
                    cardBorder = Color.parseColor("#CBD5E1"),
                    textPrimary = Color.parseColor("#000000"),
                    textSecondary = Color.parseColor("#334155"),
                    accent = Color.parseColor("#0F172A"),
                    accentText = Color.parseColor("#FFFFFF"),
                    btnSecondary = Color.parseColor("#E2E8F0"),
                    gaugeSecondary = Color.parseColor("#EA580C"),
                    cornerRadius = 14f
                )
                1 -> ThemeColors(
                    bg = Color.parseColor("#F8FAFC"),
                    card = Color.parseColor("#E2E8F0"),
                    cardBorder = Color.parseColor("#0284C7"),
                    textPrimary = Color.parseColor("#000000"),
                    textSecondary = Color.parseColor("#1E293B"),
                    accent = Color.parseColor("#0284C7"),
                    accentText = Color.parseColor("#FFFFFF"),
                    btnSecondary = Color.parseColor("#CBD5E1"),
                    gaugeSecondary = Color.parseColor("#EA580C"),
                    cornerRadius = 22f
                )
                else -> ThemeColors(
                    bg = Color.parseColor("#F1F5F9"),
                    card = Color.parseColor("#FFFFFF"),
                    cardBorder = Color.parseColor("#E2E8F0"),
                    textPrimary = Color.parseColor("#0F172A"),
                    textSecondary = Color.parseColor("#475569"),
                    accent = Color.parseColor("#0284C7"),
                    accentText = Color.parseColor("#FFFFFF"),
                    btnSecondary = Color.parseColor("#E2E8F0"),
                    gaugeSecondary = Color.parseColor("#F97316"),
                    cornerRadius = 26f
                )
            }
        } else {
            when (currentThemeIndex) {
                0 -> ThemeColors(
                    bg = Color.parseColor("#000000"),
                    card = Color.parseColor("#111111"),
                    cardBorder = Color.parseColor("#333333"),
                    textPrimary = Color.parseColor("#FFFFFF"),
                    textSecondary = Color.parseColor("#CBD5E1"),
                    accent = Color.parseColor("#2563EB"),
                    accentText = Color.parseColor("#FFFFFF"),
                    btnSecondary = Color.parseColor("#262626"),
                    gaugeSecondary = Color.parseColor("#FF9100"),
                    cornerRadius = 14f
                )
                1 -> ThemeColors(
                    bg = Color.parseColor("#050A14"),
                    card = Color.parseColor("#0B1324"),
                    cardBorder = Color.parseColor("#00E5FF"),
                    textPrimary = Color.parseColor("#FFFFFF"),
                    textSecondary = Color.parseColor("#94A3B8"),
                    accent = Color.parseColor("#00B4D8"),
                    accentText = Color.parseColor("#000000"),
                    btnSecondary = Color.parseColor("#162238"),
                    gaugeSecondary = Color.parseColor("#FF9100"),
                    cornerRadius = 22f
                )
                else -> ThemeColors(
                    bg = Color.parseColor("#0F172A"),
                    card = Color.parseColor("#1E293B"),
                    cardBorder = Color.parseColor("#334155"),
                    textPrimary = Color.parseColor("#FFFFFF"),
                    textSecondary = Color.parseColor("#94A3B8"),
                    accent = Color.parseColor("#0284C7"),
                    accentText = Color.parseColor("#FFFFFF"),
                    btnSecondary = Color.parseColor("#334155"),
                    gaugeSecondary = Color.parseColor("#F97316"),
                    cornerRadius = 26f
                )
            }
        }
    }

    private fun applyGlobalTheme() {
        val c = palette()
        rootContainer.setBackgroundColor(c.bg)
        tvClock.setTextColor(c.textPrimary)
        tvPageLabel.setTextColor(c.textSecondary)
        val themeNames = listOf("Minimal", "Sporty", "Cards")
        btnTheme.text = themeNames[currentThemeIndex]
        btnTheme.backgroundTintList = ColorStateList.valueOf(c.btnSecondary)
        btnTheme.setTextColor(c.textPrimary)
        btnDayNight.text = if (isNightMode) "🌙 Night" else "☀️ Day"
        btnDayNight.backgroundTintList = ColorStateList.valueOf(c.btnSecondary)
        btnDayNight.setTextColor(c.textPrimary)

        osmMapView?.let { map ->
            if (isNightMode) {
                val inv = ColorMatrix(floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                ))
                map.overlayManager.tilesOverlay.setColorFilter(ColorMatrixColorFilter(inv))
            } else {
                map.overlayManager.tilesOverlay.setColorFilter(null)
            }
        }
    }

    private fun makeCardBg(color: Int, radiusDp: Float, strokeColor: Int? = null): GradientDrawable {
        val density = resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(color)
            if (strokeColor != null) {
                setStroke((1.5f * density).toInt(), strokeColor)
            }
        }
    }

    data class ThemeColors(
        val bg: Int,
        val card: Int,
        val cardBorder: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val accent: Int,
        val accentText: Int,
        val btnSecondary: Int,
        val gaugeSecondary: Int,
        val cornerRadius: Float
    )

    inner class DashPagerAdapter : RecyclerView.Adapter<DashPagerAdapter.PageHolder>() {
        private val holders = mutableMapOf<Int, View>()

        inner class PageHolder(view: View) : RecyclerView.ViewHolder(view)

        override fun getItemCount(): Int = 4

        override fun getItemViewType(position: Int): Int = position

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val inflater = LayoutInflater.from(parent.context)
            val layout = when (viewType) {
                0 -> R.layout.page_dashboard
                1 -> R.layout.page_music
                2 -> R.layout.page_split_map
                else -> R.layout.page_gmaps_launch
            }
            val v = inflater.inflate(layout, parent, false)
            holders[viewType] = v
            setupPage(viewType, v)
            return PageHolder(v)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            refreshTheme()
            refreshData()
        }

        private fun setupPage(pos: Int, v: View) {
            val mapsPkg = AppHelper.mapsPackage(this@MainActivity)
            val didiPkg = AppHelper.didiPackage(this@MainActivity)
            val angPkg = AppHelper.anghamiPackage(this@MainActivity)

            when (pos) {
                0 -> {
                    v.findViewById<Button>(R.id.btnResetTrip).setOnClickListener { tripMeters = 0.0; refreshData() }
                    v.findViewById<Button>(R.id.btnPrev).setOnClickListener { MediaNotificationListener.prev(this@MainActivity) }
                    v.findViewById<Button>(R.id.btnPlayPause).setOnClickListener { MediaNotificationListener.togglePlayPause(this@MainActivity) }
                    v.findViewById<Button>(R.id.btnNext).setOnClickListener { MediaNotificationListener.next(this@MainActivity) }

                    AppHelper.getAppIcon(this@MainActivity, mapsPkg)?.let { v.findViewById<ImageView>(R.id.ivMapsIcon).setImageDrawable(it) }
                    AppHelper.getAppIcon(this@MainActivity, didiPkg)?.let { v.findViewById<ImageView>(R.id.ivDidiIcon).setImageDrawable(it) }
                    AppHelper.getAppIcon(this@MainActivity, angPkg)?.let { v.findViewById<ImageView>(R.id.ivAnghamiIcon).setImageDrawable(it) }

                    v.findViewById<LinearLayout>(R.id.btnOpenMaps).setOnClickListener { openGoogleMaps() }
                    v.findViewById<LinearLayout>(R.id.btnOpenDidi).setOnClickListener { openDidi() }
                    v.findViewById<LinearLayout>(R.id.btnOpenAnghamiDash).setOnClickListener { openAnghami() }
                }
                1 -> {
                    v.findViewById<Button>(R.id.btnBigPrev).setOnClickListener { MediaNotificationListener.prev(this@MainActivity) }
                    v.findViewById<Button>(R.id.btnBigPlayPause).setOnClickListener { MediaNotificationListener.togglePlayPause(this@MainActivity) }
                    v.findViewById<Button>(R.id.btnBigNext).setOnClickListener { MediaNotificationListener.next(this@MainActivity) }
                    v.findViewById<Button>(R.id.btnLaunchAnghami).setOnClickListener { openAnghami() }
                }
                2 -> {
                    val map = v.findViewById<MapView>(R.id.osmMap)
                    osmMapView = map
                    map.setTileSource(TileSourceFactory.MAPNIK)
                    map.setMultiTouchControls(true)
                    map.controller.setZoom(16.5)
                    val startPt = lastLocation?.let { GeoPoint(it.latitude, it.longitude) } ?: GeoPoint(30.0131, 31.2089)
                    map.controller.setCenter(startPt)
                    lastLocation?.let { updateMapMarker(it) }

                    v.findViewById<Button>(R.id.btnCenterMap).setOnClickListener {
                        followCar = true
                        lastLocation?.let { loc -> map.controller.animateTo(GeoPoint(loc.latitude, loc.longitude)) }
                    }
                    v.findViewById<Button>(R.id.btnSplitReset).setOnClickListener { tripMeters = 0.0; refreshData() }
                    v.findViewById<Button>(R.id.btnSplitPrev).setOnClickListener { MediaNotificationListener.prev(this@MainActivity) }
                    v.findViewById<Button>(R.id.btnSplitPlay).setOnClickListener { MediaNotificationListener.togglePlayPause(this@MainActivity) }
                    v.findViewById<Button>(R.id.btnSplitNext).setOnClickListener { MediaNotificationListener.next(this@MainActivity) }

                    AppHelper.getAppIcon(this@MainActivity, mapsPkg)?.let { v.findViewById<ImageView>(R.id.ivSplitMaps).setImageDrawable(it) }
                    AppHelper.getAppIcon(this@MainActivity, didiPkg)?.let { v.findViewById<ImageView>(R.id.ivSplitDidi).setImageDrawable(it) }
                    AppHelper.getAppIcon(this@MainActivity, angPkg)?.let { v.findViewById<ImageView>(R.id.ivSplitAnghami).setImageDrawable(it) }

                    v.findViewById<LinearLayout>(R.id.btnSplitMaps).setOnClickListener { openGoogleMaps() }
                    v.findViewById<LinearLayout>(R.id.btnSplitDidi).setOnClickListener { openDidi() }
                    v.findViewById<LinearLayout>(R.id.btnSplitAnghami).setOnClickListener { openAnghami() }
                }
                3 -> {
                    v.findViewById<Button>(R.id.btnLaunchGmapsNow).setOnClickListener { openGoogleMaps() }
                    v.findViewById<Button>(R.id.btnLaunchDidiFromMaps).setOnClickListener { openDidi() }
                }
            }
        }

        fun refreshData() {
            val tripKm = String.format(Locale.US, "%.1f km", tripMeters / 1000.0)
            holders[0]?.let { v ->
                v.findViewById<TextView>(R.id.tvSpeed).text = currentSpeedKmh.toString()
                v.findViewById<SportyGaugeView>(R.id.sportyGauge).speed = currentSpeedKmh
                v.findViewById<TextView>(R.id.tvTrip).text = tripKm
                v.findViewById<TextView>(R.id.tvMediaApp).text = currentTrack.appName
                v.findViewById<TextView>(R.id.tvTrackTitle).text = currentTrack.title
                v.findViewById<TextView>(R.id.tvTrackArtist).text = currentTrack.artist
                v.findViewById<Button>(R.id.btnPlayPause).text = if (currentTrack.isPlaying) "⏸" else "▶"
                currentTrack.albumArt?.let { v.findViewById<ImageView>(R.id.ivAlbumArt).setImageBitmap(it) }
            }
            holders[1]?.let { v ->
                v.findViewById<TextView>(R.id.tvBigMediaApp).text = currentTrack.appName
                v.findViewById<TextView>(R.id.tvBigTitle).text = currentTrack.title
                v.findViewById<TextView>(R.id.tvBigArtist).text = currentTrack.artist
                v.findViewById<Button>(R.id.btnBigPlayPause).text = if (currentTrack.isPlaying) "⏸" else "▶"
                currentTrack.albumArt?.let { v.findViewById<ImageView>(R.id.ivBigArt).setImageBitmap(it) }
            }
            holders[2]?.let { v ->
                v.findViewById<TextView>(R.id.tvSplitSpeed).text = currentSpeedKmh.toString()
                v.findViewById<TextView>(R.id.tvSplitTrip).text = tripKm
                v.findViewById<TextView>(R.id.tvSplitTrack).text = "${currentTrack.appName}: ${currentTrack.title}"
                v.findViewById<Button>(R.id.btnSplitPlay).text = if (currentTrack.isPlaying) "⏸" else "▶"
            }
        }

        fun refreshTheme() {
            val c = palette()
            val stroke = if (currentThemeIndex == 1) c.cardBorder else null
            holders[0]?.let { v ->
                v.findViewById<LinearLayout>(R.id.cardSpeed).background = makeCardBg(c.card, c.cornerRadius, stroke)
                v.findViewById<LinearLayout>(R.id.cardMusic).background = makeCardBg(c.card, c.cornerRadius, stroke)

                val gauge = v.findViewById<SportyGaugeView>(R.id.sportyGauge)
                val speedTv = v.findViewById<TextView>(R.id.tvSpeed)
                if (currentThemeIndex == 0) {
                    // Minimal: no circular gauge, giant bold speed number
                    gauge.visibility = View.INVISIBLE
                    speedTv.textSize = 84f
                } else {
                    gauge.visibility = View.VISIBLE
                    gauge.primaryColor = c.accent
                    gauge.secondaryColor = c.gaugeSecondary
                    gauge.trackColor = c.btnSecondary
                    gauge.invalidate()
                    speedTv.textSize = 60f
                }

                speedTv.setTextColor(c.textPrimary)
                v.findViewById<TextView>(R.id.tvSpeedUnit).setTextColor(c.textSecondary)
                v.findViewById<TextView>(R.id.tvTrip).setTextColor(c.textPrimary)
                v.findViewById<TextView>(R.id.tvTrackTitle).setTextColor(c.textPrimary)
                v.findViewById<TextView>(R.id.tvTrackArtist).setTextColor(c.textSecondary)
                v.findViewById<Button>(R.id.btnPrev).apply { backgroundTintList = ColorStateList.valueOf(c.btnSecondary); setTextColor(c.textPrimary) }
                v.findViewById<Button>(R.id.btnNext).apply { backgroundTintList = ColorStateList.valueOf(c.btnSecondary); setTextColor(c.textPrimary) }
                v.findViewById<Button>(R.id.btnPlayPause).apply { backgroundTintList = ColorStateList.valueOf(c.accent); setTextColor(c.accentText) }
                v.findViewById<Button>(R.id.btnResetTrip).apply { backgroundTintList = ColorStateList.valueOf(c.btnSecondary); setTextColor(c.textPrimary) }

                val btnRadius = if (currentThemeIndex == 2) 28f else c.cornerRadius
                v.findViewById<LinearLayout>(R.id.btnOpenMaps).background = makeCardBg(c.card, btnRadius, stroke)
                v.findViewById<LinearLayout>(R.id.btnOpenDidi).background = makeCardBg(c.card, btnRadius, stroke)
                v.findViewById<LinearLayout>(R.id.btnOpenAnghamiDash).background = makeCardBg(c.card, btnRadius, stroke)
                v.findViewById<TextView>(R.id.tvMapsLabel).setTextColor(c.textPrimary)
                v.findViewById<TextView>(R.id.tvDidiLabel).setTextColor(c.textPrimary)
                v.findViewById<TextView>(R.id.tvAnghamiLabel).setTextColor(c.textPrimary)
            }
            holders[1]?.let { v ->
                v.findViewById<TextView>(R.id.tvBigTitle).setTextColor(c.textPrimary)
                v.findViewById<TextView>(R.id.tvBigArtist).setTextColor(c.textSecondary)
                v.findViewById<Button>(R.id.btnBigPrev).apply { backgroundTintList = ColorStateList.valueOf(c.btnSecondary); setTextColor(c.textPrimary) }
                v.findViewById<Button>(R.id.btnBigNext).apply { backgroundTintList = ColorStateList.valueOf(c.btnSecondary); setTextColor(c.textPrimary) }
                v.findViewById<Button>(R.id.btnLaunchAnghami).apply { backgroundTintList = ColorStateList.valueOf(c.btnSecondary); setTextColor(c.textPrimary) }
            }
            holders[2]?.let { v ->
                v.findViewById<LinearLayout>(R.id.splitSpeedCard).background = makeCardBg(c.card, c.cornerRadius, stroke)
                v.findViewById<LinearLayout>(R.id.splitMusicCard).background = makeCardBg(c.card, c.cornerRadius, stroke)
                v.findViewById<FrameLayout>(R.id.mapCard).background = makeCardBg(c.card, c.cornerRadius, stroke)
                v.findViewById<TextView>(R.id.tvSplitSpeed).setTextColor(c.textPrimary)
                v.findViewById<TextView>(R.id.tvSplitSpeedUnit).setTextColor(c.textSecondary)
                v.findViewById<TextView>(R.id.tvSplitTrip).setTextColor(c.textPrimary)
                v.findViewById<TextView>(R.id.tvSplitTrack).setTextColor(c.textPrimary)
                v.findViewById<Button>(R.id.btnSplitPrev).apply { backgroundTintList = ColorStateList.valueOf(c.btnSecondary); setTextColor(c.textPrimary) }
                v.findViewById<Button>(R.id.btnSplitNext).apply { backgroundTintList = ColorStateList.valueOf(c.btnSecondary); setTextColor(c.textPrimary) }
                v.findViewById<Button>(R.id.btnSplitPlay).apply { backgroundTintList = ColorStateList.valueOf(c.accent); setTextColor(c.accentText) }
                v.findViewById<Button>(R.id.btnSplitReset).apply { backgroundTintList = ColorStateList.valueOf(c.btnSecondary); setTextColor(c.textPrimary) }

                val btnRadius = if (currentThemeIndex == 2) 28f else c.cornerRadius
                v.findViewById<LinearLayout>(R.id.btnSplitMaps).background = makeCardBg(c.card, btnRadius, stroke)
                v.findViewById<LinearLayout>(R.id.btnSplitDidi).background = makeCardBg(c.card, btnRadius, stroke)
                v.findViewById<LinearLayout>(R.id.btnSplitAnghami).background = makeCardBg(c.card, btnRadius, stroke)
                v.findViewById<TextView>(R.id.tvSplitMapsLabel).setTextColor(c.textPrimary)
                v.findViewById<TextView>(R.id.tvSplitDidiLabel).setTextColor(c.textPrimary)
                v.findViewById<TextView>(R.id.tvSplitAnghamiLabel).setTextColor(c.textPrimary)
            }
            holders[3]?.let { v ->
                v.findViewById<TextView>(R.id.tvGmapsLaunchHint).setTextColor(c.textPrimary)
            }
        }
    }
}
