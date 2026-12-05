package com.fogtone.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.ComponentName
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateFormat
import android.util.DisplayMetrics
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.webkit.WebView
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

class HomeActivity : Activity() {

    companion object {
        private const val REQ_PICK = 41
        private const val REQ_ROLE = 42
        private const val REQ_LOCK = 43
        private const val REQ_MEDIA = 44
        private const val KEY_LABEL = "label"
        private const val KEY_ASKED_HOME = "asked_home"
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var repo: AppRepo

    private lateinit var root: FrameLayout
    private lateinit var wallpaperView: ImageView
    private lateinit var bgLayer: FrameLayout
    private lateinit var bgNews: ImageView
    private lateinit var bgApps: ImageView
    private lateinit var scrim: View
    private lateinit var pager: PagerLayout
    private lateinit var pageDots: LinearLayout
    private lateinit var newsPage: NewsPage
    private lateinit var sectionsPage: SectionsPage
    private lateinit var asdaShop: AsdaShop
    private lateinit var rippleOverlay: RippleOverlay
    private lateinit var water: WaterRipple
    private var pendingSlot = "home"
    private lateinit var content: LinearLayout
    private lateinit var clockBlock: LinearLayout
    private lateinit var dateText: TextView
    private lateinit var monthText: TextView
    private lateinit var timeText: TextView
    private lateinit var dayText: TextView
    private lateinit var drawerButton: View
    private lateinit var labelText: TextView
    private lateinit var dock: GridLayout
    private lateinit var dock2: GridLayout
    private lateinit var widgets: WidgetArea
    private lateinit var widgetHost: android.appwidget.AppWidgetHost
    private lateinit var appsLayer: FrameLayout
    private lateinit var appsButton: AppsButton
    private lateinit var widgetScreens: WidgetScreens
    /** Swipe diagonally down-left on home to reach it; swipe up to come back. */
    private lateinit var cornerScreen: WidgetScreens
    private lateinit var homeIcons: ScreenIcons
    private lateinit var living: LivingWallpaper
    private var isResumedNow = false
    private var lastFrameSig: String? = null
    /** Small blurred copy of the wallpaper for the glass docks. */
    private var blurredWall: android.graphics.Bitmap? = null
    private lateinit var drawer: LinearLayout
    private lateinit var search: EditText
    private lateinit var grid: GridView

    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private var apps: List<AppEntry> = emptyList()
    private var dockSlots: Array<AppEntry?> = arrayOfNulls(AppRepo.DOCK_SIZE)
    private var dock2Slots: Array<AppEntry?> = arrayOfNulls(AppRepo.DOCK2_SIZE)
    private val drawerAdapter = AppGridAdapter()
    private var drawerOpen = false
    private var panel: CustomisePanel? = null
    private var wallpaperBitmap: Bitmap? = null
    private var clockRegistered = false
    private var insetTop = 0
    private var insetBottom = 0
    private var insetIme = 0
    private val iconPx by lazy { dp(64) }

    private val clockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateClock()
        }
    }

    private fun str(k: String) = Look.s(prefs, k)
    private fun int(k: String) = Look.i(prefs, k)
    private fun bool(k: String) = Look.b(prefs, k)

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        setupWindow()
        setContentView(R.layout.activity_home)

        prefs = getSharedPreferences(AppRepo.PREFS, MODE_PRIVATE)
        repo = AppRepo(this, prefs)

        root = findViewById(R.id.root)
        wallpaperView = findViewById(R.id.wallpaper)
        bgLayer = findViewById(R.id.bgLayer)
        bgNews = findViewById(R.id.bgNews)
        bgApps = findViewById(R.id.bgApps)
        scrim = findViewById(R.id.scrim)
        pager = findViewById(R.id.pager)
        pageDots = findViewById(R.id.pageDots)
        content = findViewById(R.id.content)
        clockBlock = findViewById(R.id.clockBlock)
        dateText = findViewById(R.id.dateText)
        monthText = findViewById(R.id.monthText)
        timeText = findViewById(R.id.timeText)
        dayText = TextView(this).apply {
            includeFontPadding = false
            letterSpacing = 0.04f
        }
        clockBlock.addView(dayText, 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        drawerButton = findViewById(R.id.drawerButton)
        labelText = findViewById(R.id.labelText)
        dock = findViewById(R.id.dock)
        dock2 = GridLayout(this).apply { clipChildren = false }
        (dock.parent as FrameLayout).addView(
            dock2,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        )
        drawer = findViewById(R.id.drawer)
        search = findViewById(R.id.search)
        grid = findViewById(R.id.grid)

        labelText.text = prefs.getString(KEY_LABEL, getString(R.string.default_label))
        widgetHost = android.appwidget.AppWidgetHost(this, WidgetArea.HOST_ID)
        widgets = WidgetArea(this, prefs, widgetHost, "widgets", content)
        widgets.place()
        if (!prefs.getBoolean("migr_appsbtn", false)) {
            // The new all-apps button takes over from the old bottom label (it can be turned back on in Customise).
            prefs.edit().putBoolean("migr_appsbtn", true).putBoolean("label_show", false).apply()
        }

        // Side pages
        newsPage = NewsPage(this, prefs, findViewById(R.id.newsPage))
        sectionsPage = SectionsPage(this, prefs, findViewById(R.id.appsPage))
        // Swipe left past My apps: the full Asda shop.
        asdaShop = AsdaShop(this)
        pager.addView(asdaShop.view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        pager.ownsTouch = { x, y, dx -> pager.current == 3 && asdaShop.ownsTouch(x, y, dx) }

        // Moving clouds / leaves / gold on the home wallpaper.
        living = LivingWallpaper(wallpaperView, wallpaperView, prefs)
        wallpaperView.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) living.invalidateMask()
        }

        // Keep the Proton VPN button showing the right state.
        try {
            getSystemService(android.net.ConnectivityManager::class.java).registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(n: android.net.Network, caps: android.net.NetworkCapabilities) { Vpn.refresh(applicationContext) }
                override fun onLost(n: android.net.Network) {
                    Vpn.refresh(applicationContext)
                }
            })
        } catch (e: Exception) { }

        // All-apps button: lives on the home screen and slides with it.
        appsLayer = FrameLayout(this)
        root.addView(appsLayer, root.indexOfChild(pager) + 1, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        appsButton = AppsButton(this, prefs) { openDrawer() }
        appsButton.autoSpot = { dockSpot() }
        appsLayer.addView(appsButton)
        homeIcons = ScreenIcons(this, prefs, "home")
        appsLayer.addView(homeIcons, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Widgets you drag to your own spot on home live on this full-screen layer (it slides with home).
        widgets.freeLayer = appsLayer
        widgets.rebuild()

        // Widget screens: swipe up from home.
        widgetScreens = WidgetScreens(this, prefs, widgetHost, pager)
        var wasOpen = false
        widgetScreens.onOffset = { off, h ->
            // Home slides up in step with the widget screen rising in.
            val t = -minOf(off, h.toFloat())
            content.translationY = t
            appsLayer.translationY = t
            pageDots.alpha = 1f - (off / h).coerceIn(0f, 1f)
            val open = off > h / 2f
            if (open != wasOpen) { wasOpen = open; updateStatusBar() }
            // No need to animate the home wallpaper while a widget screen fully covers it.
            if (::living.isInitialized) { if (off >= h - 1 || !isResumedNow) living.stop() else living.start() }
        }
        widgetScreens.onListChanged = { panel?.let { if (it.view.visibility == View.VISIBLE) it.refresh() } }
        root.addView(widgetScreens, root.indexOfChild(drawer), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        cornerScreen = WidgetScreens(this, prefs, widgetHost, pager, corner = true)
        var cornerWasOpen = false
        cornerScreen.onOffset = { off, h ->
            // Home slides away to the bottom left as the corner screen comes in from the top right.
            val k = (off / h).coerceIn(0f, 1f)
            content.translationX = -k * root.width
            content.translationY = k * h
            appsLayer.translationY = k * h
            pageDots.alpha = 1f - k
            val open = off > h / 2f
            if (open != cornerWasOpen) { cornerWasOpen = open; updateStatusBar() }
            if (::living.isInitialized) { if (off >= h - 1 || !isResumedNow) living.stop() else living.start() }
        }
        root.addView(cornerScreen, root.indexOfChild(drawer), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Touch ripple sits above the wallpaper, below the pages.
        rippleOverlay = RippleOverlay(this)
        root.addView(
            rippleOverlay, 1,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        water = WaterRipple(bgLayer)

        setupPager()

        // Metallic text needs its gradient re-sized whenever the text changes size.
        for (tv in listOf(dateText, monthText, timeText, dayText)) {
            tv.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> shadeText(v as TextView) }
        }

        drawerButton.setOnClickListener { openDrawer() }
        drawerButton.setOnLongClickListener { showSettings(); true }
        clockBlock.setOnClickListener { safeStart(Intent(AlarmClock.ACTION_SHOW_ALARMS)) }
        clockBlock.setOnLongClickListener { openCustomise(); true }

        setupInsets()
        setupGestures()
        setupDrawer()
        applyLook(icons = false)
        loadWallpaper()
        ui.post { showCrashReport() }
    }

    override fun onResume() {
        super.onResume()
        if (!clockRegistered) {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_LOCALE_CHANGED)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(clockReceiver, f, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(clockReceiver, f)
            }
            clockRegistered = true
        }
        updateClock()
        reloadApps()
        maybeAskDefaultHome()
        isResumedNow = true
        if (TrainTimes.hasWidgets(this)) TrainTimes.refresh(this)
        living.start()
        widgetScreens.setMotionAllowed(true)
        cornerScreen.setMotionAllowed(true)
    }

    override fun onPause() {
        super.onPause()
        isResumedNow = false
        living.stop()
        widgetScreens.setMotionAllowed(false)
        cornerScreen.setMotionAllowed(false)
        if (clockRegistered) {
            unregisterReceiver(clockReceiver)
            clockRegistered = false
        }
    }

    override fun onStart() {
        super.onStart()
        try { widgetHost.startListening() } catch (e: Exception) { }
        try { WebView(this).let { it.resumeTimers(); it.destroy() } } catch (_: Exception) {}
        if (inPrivate) privateSpace?.resume()
    }

    override fun onStop() {
        super.onStop()
        try { widgetHost.stopListening() } catch (e: Exception) { }
        // Out of sight: web pages (Reddit, browsers, Asda) stop using the connection,
        // so the app you've opened gets all of it.
        privateSpace?.pause()
        try { WebView(this).let { it.pauseTimers(); it.destroy() } } catch (_: Exception) {}
        closeDrawer(animate = false)
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home always brings you back to the main screens.
        if (inPrivate) leavePrivate()
        // Pressing Home while already home closes whatever is open.
        newsPage.closeReader(animate = false)
        if (drawerOpen) closeDrawer()
        else { widgetScreens.close(); cornerScreen.close() }
        if (panel?.view?.visibility == View.VISIBLE) closeCustomise()
        if (pager.current != 1) pager.setPage(1, true)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (inPrivate) { privateSpace?.handleBack(); return }
        // A home screen never closes itself; Back only closes overlays.
        when {
            newsPage.handleBack() -> Unit
            pager.current == 3 && asdaShop.handleBack() -> Unit
            drawerOpen -> closeDrawer()
            widgetScreens.handleBack() -> Unit
            cornerScreen.handleBack() -> Unit
            panel?.view?.visibility == View.VISIBLE -> closeCustomise()
            pager.current != 1 -> pager.setPage(1, true)
        }
    }

    // ---------------------------------------------------------------- look

    /** Applies every customisable setting to the screen. */
    private fun applyLook(icons: Boolean) {
        // Date
        dateText.typeface = Fonts.get(this, str("date_font"), int("date_weight"))
        dateText.textSize = int("date_size").toFloat()
        setTextColour(dateText, str("date_color"))

        // Month
        monthText.typeface = Fonts.get(this, str("month_font"), 400)
        monthText.textSize = int("month_size").toFloat()
        monthText.rotation = int("month_tilt").toFloat()
        setTextColour(monthText, str("month_color"))
        // Re-set the params (not just edit them) so Android re-reads start/end margins.
        val mlp = monthText.layoutParams as LinearLayout.LayoutParams
        mlp.marginStart = dp(int("month_dx"))
        mlp.leftMargin = mlp.marginStart
        mlp.topMargin = dp(int("month_dy"))
        monthText.layoutParams = mlp

        // Time
        timeText.typeface = Fonts.get(this, str("time_font"), int("time_weight"))
        timeText.textSize = int("time_size").toFloat()
        setTextColour(timeText, str("time_color"))
        val tlp = timeText.layoutParams as LinearLayout.LayoutParams
        tlp.topMargin = dp(int("time_gap"))
        timeText.layoutParams = tlp

        // Day of the week
        dayText.visibility = if (bool("day_show")) View.VISIBLE else View.GONE
        dayText.typeface = Fonts.get(this, str("day_font"), int("day_weight"))
        dayText.textSize = int("day_size").toFloat()
        setTextColour(dayText, str("day_color"))
        val dayIndex = when (str("day_pos")) {
            "between" -> 1
            "below" -> 2
            else -> 0
        }
        if (clockBlock.indexOfChild(dayText) != dayIndex) {
            clockBlock.removeView(dayText)
            clockBlock.addView(dayText, minOf(dayIndex, clockBlock.childCount))
        }
        val dlp = dayText.layoutParams as LinearLayout.LayoutParams
        dlp.marginStart = dp(4)
        dlp.leftMargin = dlp.marginStart
        dlp.topMargin = if (dayIndex == 0) 0 else dp(int("day_gap"))
        dlp.bottomMargin = if (dayIndex == 0) dp(int("day_gap")) else 0
        dayText.layoutParams = dlp

        // Clock position
        val g = when (str("clock_align")) {
            "center" -> Gravity.CENTER_HORIZONTAL
            "right" -> Gravity.END
            else -> Gravity.START
        }
        val clp = clockBlock.layoutParams as LinearLayout.LayoutParams
        clp.gravity = g
        clockBlock.layoutParams = clp
        clockBlock.gravity = g
        clockBlock.translationX = dp(int("clock_dx")).toFloat()

        // Wallpaper grade
        val style = str("tone_style")
        scrim.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, WallpaperStore.scrim(style))
        val tone = WallpaperStore.toneFilter(style, int("tone") / 100f)
        wallpaperView.colorFilter = tone
        bgNews.colorFilter = tone
        bgApps.colorFilter = tone
        updateStatusBar()

        // Side pages use the month font for their titles
        val titleFont = Fonts.get(this, str("month_font"), 400)
        newsPage.applyLook(titleFont)
        sectionsPage.applyLook(
            titleFont,
            (listOf(str("button_style"), str("button_shape"), str("icon_finish"), int("icon_scale").toString()) +
                listOf("apps_title_font", "apps_title_color", "apps_head_font", "apps_head_color", "apps_label_font", "apps_label_color").map { str(it) } +
                listOf("apps_title_size", "apps_head_size", "apps_head_weight", "apps_label_size").map { int(it).toString() }).joinToString("|")
        )
        rippleOverlay.color = when (str("icon_finish")) {
            "silver" -> 0xFFE6E8EB.toInt()
            "rose" -> 0xFFF1C4B2.toInt()
            else -> 0xFFF3D4A4.toInt()
        }

        appsButton.applyLook(titleFont)
        widgetScreens.applyLook(tone)
        cornerScreen.applyLook(tone)
        // Frames depend on the chosen frame and metal finish: redraw widgets when either changes.
        val frameSig = str("widget_frame") + "|" + str("icon_finish") + "|" + int("frame_thick")
        if (frameSig != lastFrameSig) {
            if (lastFrameSig != null) { widgets.rebuild(); widgetScreens.rebuildWidgets(); cornerScreen.rebuildWidgets() }
            lastFrameSig = frameSig
        }
        if (::living.isInitialized && isResumedNow) {
            living.start()
            widgetScreens.updateMotion()
            cornerScreen.updateMotion()
        }

        // Label + dock placement
        applyDockGlass()
        layoutBottom()
        updatePaddings()
        updateClock()

        if (icons) {
            IconStyler.clear()
            reloadApps()
        } else {
            buildDock()
            buildDock2()
            drawerAdapter.notifyDataSetChanged()
        }
    }

    private fun setTextColour(tv: TextView, id: String) {
        tv.tag = id
        val solid = TextColors.SOLID[id]
        if (solid != null) {
            tv.paint.shader = null
            tv.setTextColor(solid)
        } else {
            tv.setTextColor(Color.WHITE)
        }
        shadeText(tv)
    }

    private fun shadeText(tv: TextView) {
        val id = tv.tag as? String ?: return
        if (Finish.isFinish(id) && tv.width > 0 && tv.height > 0) {
            tv.paint.shader = Finish.shader(id, 0f, 0f, tv.width.toFloat(), tv.height.toFloat())
        } else if (!Finish.isFinish(id)) {
            tv.paint.shader = null
        }
        tv.invalidate()
    }

    private fun layoutBottom() {
        val align = str("dock_align")
        val showLabel = bool("label_show")
        drawerButton.visibility = if (showLabel) View.VISIBLE else View.GONE

        val dockLp = dock.layoutParams as FrameLayout.LayoutParams
        val labelLp = drawerButton.layoutParams as FrameLayout.LayoutParams
        when (align) {
            "left" -> {
                dockLp.gravity = Gravity.BOTTOM or Gravity.START
                labelLp.gravity = Gravity.BOTTOM or Gravity.END
                dockLp.bottomMargin = 0
            }
            "center" -> {
                dockLp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                labelLp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                dockLp.bottomMargin = if (showLabel) dp(46) else 0
            }
            else -> {
                dockLp.gravity = Gravity.BOTTOM or Gravity.END
                labelLp.gravity = Gravity.BOTTOM or Gravity.START
                dockLp.bottomMargin = 0
            }
        }
        // Main dock (and its label) move on their own.
        val raise1 = dp(int("dock_raise"))
        dockLp.bottomMargin += raise1
        labelLp.bottomMargin = dp(6) + raise1
        dock.translationX = dp(int("dock_dx")).toFloat()
        dock2.translationX = dp(int("dock2_dx")).toFloat()

        // Second dock: below the main dock (main dock starts above it) or above it. Its own "Move up" never moves the main dock.
        val d2lp = dock2.layoutParams as FrameLayout.LayoutParams
        // Dock 2 can use the full screen width (the home column has side padding), with 14dp each side.
        d2lp.marginStart = -content.paddingStart + dp(14)
        d2lp.marginEnd = -content.paddingEnd + dp(14)
        d2lp.gravity = Gravity.BOTTOM or when (str("dock2_align")) {
            "left" -> Gravity.START
            "right" -> Gravity.END
            else -> Gravity.CENTER_HORIZONTAL
        }
        if (bool("dock2_show")) {
            val raise2 = dp(int("dock2_raise"))
            val base1 = if (align == "center" && showLabel) dp(46) else 0
            if (str("dock2_place") == "above") {
                d2lp.bottomMargin = base1 + gridHeight(1) + glassPad(1) + dp(4) + raise2
            } else {
                d2lp.bottomMargin = raise2
                val lift = gridHeight(2) + glassPad(2) + dp(4)
                dockLp.bottomMargin += lift
                labelLp.bottomMargin += lift
            }
        }
        dock.requestLayout()
        dock2.requestLayout()
        drawerButton.requestLayout()
        if (::appsButton.isInitialized) dock.post { appsButton.place() }
    }

    /** Centre-x and top of the docks, for the all-apps button's automatic spot. */
    private fun dockSpot(): Pair<Int, Int> {
        val rl = IntArray(2).also { root.getLocationInWindow(it) }
        var top = Int.MAX_VALUE
        for (d in listOf(dock, dock2)) {
            if (d.visibility != View.VISIBLE || d.height == 0 || d.childCount == 0) continue
            val l = IntArray(2).also { d.getLocationInWindow(it) }
            top = minOf(top, l[1] - rl[1])
        }
        if (top == Int.MAX_VALUE) top = root.height - insetBottom - dp(120)
        return root.width / 2 to top
    }

    fun resetAppsButton() = appsButton.resetPosition()

    fun widgetScreensRef(): WidgetScreens = widgetScreens

    fun editAppsButtonText() {
        val input = EditText(this).apply {
            setText(prefs.getString("apps_btn_text", null) ?: "all apps")
            setSelection(text.length)
            setTextColor(0xFFF3E6CF.toInt())
        }
        dialog().setTitle("Button text")
            .setView(FrameLayout(this).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(input) })
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString("apps_btn_text", input.text.toString().trim()).apply()
                applyLook(icons = false)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Columns, rows and slot count for dock 1 or dock 2. */
    private fun gridShape(which: Int): Triple<Int, Int, Int> =
        if (which == 1) when (str("dock_layout")) {
            "2x4" -> Triple(2, 4, 8)
            "4x1" -> Triple(4, 1, 4)
            "3x2" -> Triple(3, 2, 6)
            "3x1" -> Triple(3, 1, 3)
            else -> Triple(4, 2, 8)
        } else when (str("dock2_layout")) {
            "3x1" -> Triple(3, 1, 3)
            "5x1" -> Triple(5, 1, 5)
            "6x1" -> Triple(6, 1, 6)
            "4x2" -> Triple(4, 2, 8)
            else -> Triple(4, 1, 4)
        }

    /** Button size and margin in px, shrunk to fit the screen; dock 2 can spread across the full width. */
    private fun gridMetrics(which: Int): Pair<Int, Int> {
        val cols = gridShape(which).first
        var margin = dp(int(if (which == 1) "dock_gap" else "dock2_gap"))
        // Room across the screen, less the glass panel's padding so a full row (even 6 icons) fits inside it.
        val avail = resources.displayMetrics.widthPixels - dp(28) - glassPad(which)
        val size = minOf(dp(int(if (which == 1) "dock_size" else "dock2_size")), avail / cols - 2 * margin)
        if (which == 2 && str("dock2_align") == "spread") margin = maxOf(margin, (avail - cols * size) / (cols * 2))
        return size to margin
    }

    private fun gridHeight(which: Int): Int {
        val (size, margin) = gridMetrics(which)
        return gridShape(which).second * (size + 2 * margin)
    }

    private fun updatePaddings() {
        val h = resources.displayMetrics.heightPixels
        content.setPadding(
            content.paddingLeft,
            insetTop + (h * int("clock_top") / 100f).toInt(),
            content.paddingRight,
            insetBottom + dp(22)
        )
        drawer.setPadding(dp(16), insetTop + dp(12), dp(16), maxOf(insetBottom, insetIme))
        widgetScreens.setInsets(insetTop, insetBottom)
        if (::cornerScreen.isInitialized) cornerScreen.setInsets(insetTop, insetBottom)
        if (inPrivate) privateSpace?.setInsets(insetTop, insetBottom)
        appsButton.place()
        newsPage.setInsets(insetTop, insetBottom)
        sectionsPage.setInsets(insetTop, insetBottom)
        if (::asdaShop.isInitialized) asdaShop.setInsets(insetTop, insetBottom)
        (pageDots.layoutParams as FrameLayout.LayoutParams).bottomMargin = insetBottom + dp(6)
        pageDots.requestLayout()
        placePanel()
    }

    // ---------------------------------------------------------------- customise panel

    fun openCustomise(tab: String? = null) {
        closeDrawer(animate = false)
        val p = panel ?: CustomisePanel(this, prefs) { icons -> applyLook(icons) }.also {
            panel = it
            root.addView(it.view)
        }
        placePanel()
        if (tab != null) p.showTab(tab)
        p.view.visibility = View.VISIBLE
        p.view.alpha = 0f
        p.view.translationY = (if (p.atTop) -dp(80) else dp(80)).toFloat()
        p.view.animate().alpha(1f).translationY(0f).setDuration(220)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    fun closeCustomise() {
        val p = panel ?: return
        hideKeyboard()
        p.view.animate().alpha(0f).translationY((if (p.atTop) -dp(80) else dp(80)).toFloat())
            .setDuration(180).withEndAction { p.view.visibility = View.GONE }.start()
    }

    fun placePanel() {
        val p = panel ?: return
        val h = (resources.displayMetrics.heightPixels * 0.5f).toInt()
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, h,
            if (p.atTop) Gravity.TOP else Gravity.BOTTOM
        )
        p.view.layoutParams = lp
        p.view.setPadding(0, if (p.atTop) insetTop else 0, 0, if (p.atTop) 0 else insetBottom)
        p.updateBackground()
    }

    // ---------------------------------------------------------------- window / insets

    @Suppress("DEPRECATION")
    private fun setupWindow() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
        }
    }

    @Suppress("DEPRECATION")
    private fun setLightStatusBar(light: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.setSystemBarsAppearance(
                if (light) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            )
        } else {
            val v = window.decorView
            val flag = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            v.systemUiVisibility = if (light) v.systemUiVisibility or flag else v.systemUiVisibility and flag.inv()
        }
    }

    @Suppress("DEPRECATION")
    private fun setupInsets() {
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                insetTop = bars.top
                insetBottom = bars.bottom
                insetIme = insets.getInsets(WindowInsets.Type.ime()).bottom
            } else {
                insetTop = insets.systemWindowInsetTop
                insetBottom = insets.systemWindowInsetBottom
                insetIme = 0
            }
            updatePaddings()
            insets
        }
    }

    // ---------------------------------------------------------------- clock

    private fun updateClock() {
        val now = Calendar.getInstance().time
        val loc = Locale.getDefault()
        dateText.text = SimpleDateFormat(if (bool("date_zero")) "dd" else "d", loc).format(now)
        monthText.text = monthName(now, loc, str("month_format"))
        dayText.text = dayName(now, loc, str("day_format"))
        val use24 = when (str("time_format")) {
            "24" -> true
            "12" -> false
            else -> DateFormat.is24HourFormat(this)
        }
        val pattern = when {
            use24 -> "HH:mm"
            bool("time_ampm") -> "h:mm a"
            else -> "h:mm"
        }
        timeText.text = SimpleDateFormat(pattern, loc).format(now).lowercase(loc)
    }

    // ---------------------------------------------------------------- crash report

    private fun showCrashReport() {
        val report = CrashLog.take(this) ?: return
        dialog().setTitle("Fogtone closed unexpectedly")
            .setMessage(
                "Sorry about that. Tap Copy and paste the details to whoever is fixing the app.\n\n" +
                        report.take(1200)
            )
            .setPositiveButton("Copy details") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("Fogtone crash", report))
                toast("Copied")
            }
            .setNegativeButton("Dismiss", null)
            .show()
    }

    // ---------------------------------------------------------------- wallpaper

    private fun loadWallpaper() {
        val (w, h) = screenSize()
        io.execute {
            val bmp = WallpaperStore.load(this, w, h)
            val news = WallpaperStore.loadSlot(this, "news")
            val appsBg = WallpaperStore.loadSlot(this, "apps")
            ui.post {
                wallpaperBitmap = bmp
                wallpaperView.setImageBitmap(bmp)
                io.execute {
                    val b = try { GlassPanel.blur(bmp) } catch (e: Throwable) { null }
                    ui.post { blurredWall = b; applyDockGlass() }
                }
                living.invalidateMask()
                widgetScreens.setHomeWallpaper(bmp)
                cornerScreen.setHomeWallpaper(bmp)
                bgNews.setImageBitmap(news ?: bmp)
                bgApps.setImageBitmap(appsBg ?: bmp)
            }
        }
    }

    fun resetWallpaper(slot: String = "home") {
        WallpaperStore.clear(this, slot)
        loadWallpaper()
    }

    fun pickWallpaper(slot: String = "home") {
        pendingSlot = slot
        val fallback = Intent(Intent.ACTION_GET_CONTENT)
            .setType("image/*")
            .addCategory(Intent.CATEGORY_OPENABLE)
        val modern = if (Build.VERSION.SDK_INT >= 33) {
            Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
        } else null
        try {
            startActivityForResult(modern ?: fallback, REQ_PICK)
        } catch (e: ActivityNotFoundException) {
            try {
                startActivityForResult(fallback, REQ_PICK)
            } catch (e2: Exception) {
                toast("No photo picker found")
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if ((listOf(widgets) + widgetScreens.areas + cornerScreen.areas + (privateSpace?.areas ?: emptyList())).any { it.onResult(requestCode, resultCode, data) }) return
        if (requestCode == REQ_MEDIA) {
            val cb = mediaCallback; mediaCallback = null
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null && cb != null) {
                val type = contentResolver.getType(uri) ?: ""
                cb(uri, type.startsWith("video"))
            }
            return
        }
        if (requestCode == REQ_LOCK && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val (w, h) = screenSize()
            toast("Saving your lock-screen photo…")
            io.execute {
                val ok = WallpaperStore.importPhoto(this, uri, (maxOf(w, h) * 1.2f).toInt(), LockScene.PHOTO_SLOT)
                ui.post {
                    if (!ok) { toast("Couldn't read that photo"); return@post }
                    if (str("lock_mode") == "scene") prefs.edit().putString("lock_mode", "cutout").apply()
                    redoCutout()
                    panel?.refresh()
                }
            }
            return
        }
        if (requestCode == REQ_PICK && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val (w, h) = screenSize()
            toast("Applying photo…")
            io.execute {
                val ok = WallpaperStore.importPhoto(this, uri, (maxOf(w, h) * 1.2f).toInt(), pendingSlot)
                ui.post {
                    if (!ok) toast("Couldn't read that photo")
                    else if (pendingSlot.startsWith("ps_")) privateSpace?.applyBackgrounds()
                    else loadWallpaper()
                }
            }
        }
    }

    // ---------------------------------------------------------------- weather lock screen

    fun setLockWallpaper() {
        val i = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, LockWallpaperService::class.java))
        try {
            startActivity(i)
            toast("Tap Set wallpaper, then choose Lock screen (or both)")
        } catch (e: Exception) {
            try { startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)); toast("Pick “Fogtone weather”") } catch (e2: Exception) { toast("This phone didn't open the wallpaper picker") }
        }
    }

    fun pickLockPhoto() {
        val fallback = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        val modern = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*") else null
        try { startActivityForResult(modern ?: fallback, REQ_LOCK) } catch (e: ActivityNotFoundException) {
            try { startActivityForResult(fallback, REQ_LOCK) } catch (e2: Exception) { toast("No photo picker found") }
        }
    }

    fun redoCutout() {
        if (!WallpaperStore.hasCustom(this, LockScene.PHOTO_SLOT)) { pickLockPhoto(); return }
        toast("Cutting you out of the photo…")
        LockCutout.run(this) { ok ->
            toast(if (ok) "Done: you're in front of the weather now" else "Couldn't find a person in that photo. Try a clearer one.")
            // Nudge the lock screen to redraw.
            prefs.edit().putLong("lock_cut_time", System.currentTimeMillis()).apply()
        }
    }

    fun editLockPlace() {
        val input = EditText(this).apply {
            setText(str("lock_place"))
            setSelection(text.length)
            setTextColor(0xFFF3E6CF.toInt())
            hint = "e.g. Dewsbury"
        }
        dialog().setTitle("Town for the weather")
            .setView(FrameLayout(this).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(input) })
            .setPositiveButton("Save") { _, _ ->
                val t = input.text.toString().trim()
                if (t.isNotEmpty()) prefs.edit().putString("lock_place", t).apply()
                io.execute {
                    val now = Weather.fetch(prefs)
                    ui.post {
                        toast(if (now != null) "${now.place}: ${now.tempText}, ${now.label}" else "Couldn't find the weather for that place")
                        panel?.refresh()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun lockStatus(): String {
        val wx = Weather.cached(prefs)
        if (wx == null) {
            if (Weather.isStale(prefs)) io.execute { if (Weather.fetch(prefs) != null) ui.post { panel?.refresh() } }
            return "Checking the weather for ${str("lock_place")}…"
        }
        val mins = ((System.currentTimeMillis() - wx.time) / 60000).toInt()
        val ago = if (mins < 1) "just now" else if (mins < 60) "$mins min ago" else "${mins / 60} h ago"
        return "Now in ${wx.place}: ${wx.tempText}, ${wx.label} (checked $ago)"
    }

    fun applySystemWallpaper() {
        val src = wallpaperBitmap ?: return
        val (w, h) = screenSize()
        val style = str("tone_style")
        val tone = int("tone") / 100f
        toast("Setting wallpaper…")
        io.execute {
            val ok = try {
                val out = WallpaperStore.renderStyled(src, w, h, style, tone)
                WallpaperManager.getInstance(this).setBitmap(
                    out, null, true, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
                )
                true
            } catch (e: Exception) {
                false
            }
            ui.post { toast(if (ok) "Lock screen & system wallpaper updated" else "Couldn't set wallpaper") }
        }
    }

    // ---------------------------------------------------------------- apps & dock

    private fun reloadApps() {
        val finish = str("icon_finish")
        io.execute {
            val list = repo.loadApps()
            val slots = repo.dock(list)
            val slots2 = repo.dock2(list)
            list.forEach { iconFor(it) }
            ui.post {
                apps = list
                dockSlots = slots
                dock2Slots = slots2
                buildDock()
                buildDock2()
                layoutBottom()
                filter(search.text.toString())
                sectionsPage.setApps(list)
                renderAllIcons()
            }
        }
    }

    fun iconFor(e: AppEntry): Bitmap = iconFor(e, iconPx)

    /** px: render size (bigger for big dock buttons). Uses the app's chosen icon style. */
    fun iconFor(e: AppEntry, px: Int): Bitmap {
        val choice = prefs.getString("icon_mode_" + e.key, "auto") ?: "auto"
        val sym = SYMBOLS.firstOrNull { "sym:" + it.first == choice }
        return if (sym != null) {
            IconStyler.styled(e.key, px, str("icon_finish"), "symbol:" + sym.first) { getDrawable(sym.third)!! }
        } else {
            IconStyler.styled(e.key, px, str("icon_finish"), choice) { repo.icon(e) }
        }
    }

    /** Fogtone's own gold symbols, for apps whose icon doesn't suit the theme. */
    private val SYMBOLS = listOf(
        Triple("camera", "Camera", R.drawable.sym_camera), Triple("photo", "Photos", R.drawable.sym_photo),
        Triple("bag", "Shopping bag", R.drawable.sym_bag), Triple("cart", "Shopping cart", R.drawable.sym_cart),
        Triple("play", "Play", R.drawable.sym_play), Triple("video", "Video", R.drawable.sym_video),
        Triple("music", "Music", R.drawable.sym_music), Triple("mail", "Mail", R.drawable.sym_mail),
        Triple("chat", "Chat", R.drawable.sym_chat), Triple("pin", "Map pin", R.drawable.sym_pin),
        Triple("wallet", "Wallet", R.drawable.sym_wallet), Triple("globe", "Globe", R.drawable.sym_globe),
        Triple("star", "Star", R.drawable.sym_star), Triple("heart", "Heart", R.drawable.sym_heart),
        Triple("book", "Book", R.drawable.sym_book), Triple("game", "Game", R.drawable.sym_game)
    )

    /** Long-press menu → Change icon. */
    fun iconStyleDialog(e: AppEntry) {
        val names = arrayOf("Automatic", "Cut out the background", "Original shape", "Use a gold symbol…")
        dialog().setTitle("Icon for ${e.label}")
            .setItems(names) { _, which ->
                when (which) {
                    0 -> setIconChoice(e, "auto")
                    1 -> setIconChoice(e, "cutout")
                    2 -> setIconChoice(e, "original")
                    3 -> symbolPicker(e)
                }
            }.show()
    }

    private fun symbolPicker(e: AppEntry) {
        val finish = str("icon_finish")
        val adapter = object : BaseAdapter() {
            override fun getCount() = SYMBOLS.size
            override fun getItem(p: Int) = SYMBOLS[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, convert: View?, parent: ViewGroup?): View {
                val (id, name, res) = SYMBOLS[p]
                return LinearLayout(this@HomeActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(10), dp(20), dp(10))
                    addView(ImageView(this@HomeActivity).apply {
                        setImageBitmap(IconStyler.styled("symbol-preview-$id", dp(36), finish, "symbol:$id") { getDrawable(res)!! })
                    }, LinearLayout.LayoutParams(dp(36), dp(36)))
                    addView(TextView(this@HomeActivity).apply {
                        text = name
                        textSize = 16f
                        setPadding(dp(16), 0, 0, 0)
                    })
                }
            }
        }
        dialog().setTitle("Gold symbol for ${e.label}")
            .setAdapter(adapter) { _, which -> setIconChoice(e, "sym:" + SYMBOLS[which].first) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun setIconChoice(e: AppEntry, choice: String) {
        prefs.edit().putString("icon_mode_" + e.key, choice).apply()
        IconStyler.clear()
        reloadApps()
    }

    fun styleButton(frame: View, icon: View, sizePx: Int) {
        val style = str("button_style")
        frame.background = Buttons.background(style, str("button_shape"), sizePx, maxOf(1, dp(1)))
        frame.elevation = if (style == "black" || style == "smoke") dp(6).toFloat() else 0f
        val iconSize = (sizePx * int("icon_scale") / 100f).toInt()
        val lp = icon.layoutParams as FrameLayout.LayoutParams
        lp.width = iconSize
        lp.height = iconSize
        lp.gravity = Gravity.CENTER
        icon.layoutParams = lp
    }

    /** Frosted glass behind the dock icons (each dock has its own setting). */
    private fun applyDockGlass() {
        val tone = wallpaperView.colorFilter
        for ((grid, key) in listOf(dock to "dock_glass", dock2 to "dock2_glass")) {
            val mode = str(key)
            if (mode == "off") {
                grid.background = null
                grid.setPadding(0, 0, 0, 0)
                grid.elevation = 0f
            } else {
                val pad = dp(int("dock_glass_pad"))
                grid.setPadding(pad, pad, pad, pad)
                val (size, _) = gridMetrics(if (grid === dock) 1 else 2)
                val radius = minOf(dp(34).toFloat(), (size + 2f * pad) * 0.42f)
                val clear = int(if (grid === dock) "dock_glass_clear" else "dock2_glass_clear") / 100f
                grid.background = GlassPanel(grid, wallpaperView, { blurredWall }, radius, if (mode == "gold") "metal" else "white", str("icon_finish"), tone, clear)
                grid.elevation = dp(4).toFloat()
            }
        }
    }

    /** Extra height a glass panel adds around a dock. */
    private fun glassPad(which: Int): Int = if (str(if (which == 1) "dock_glass" else "dock2_glass") == "off") 0 else 2 * dp(int("dock_glass_pad"))

    private fun buildDock() {
        dock.removeAllViews()
        val (cols, rows, count) = gridShape(1)
        dock.rowCount = rows
        dock.columnCount = cols
        val (size, margin) = gridMetrics(1)
        val iconSize = (size * int("icon_scale") / 100f).toInt().coerceAtLeast(dp(12))
        for (i in 0 until count) {
            val e = dockSlots[i]
            val btn = FrameLayout(this)
            val iv = ImageView(this)
            btn.addView(iv, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
            styleButton(btn, iv, size)
            if (e != null) {
                iv.setImageBitmap(iconFor(e, maxOf(iconPx, iconSize)))
            } else {
                iv.setImageResource(R.drawable.ic_plus)
                iv.alpha = 0.35f
            }
            btn.contentDescription = e?.label ?: "Empty dock slot"
            btn.setOnClickListener { v -> if (e != null) launch(e, v) else pickAppForSlot(i) }
            btn.setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                editSlot(i)
                true
            }
            val lp = GridLayout.LayoutParams(GridLayout.spec(i / cols), GridLayout.spec(i % cols))
            lp.width = size
            lp.height = size
            lp.setMargins(margin, margin, margin, margin)
            dock.addView(btn, lp)
        }
    }

    private fun buildDock2() {
        dock2.removeAllViews()
        if (!bool("dock2_show")) {
            dock2.visibility = View.GONE
            return
        }
        dock2.visibility = View.VISIBLE
        val (cols, rows, count) = gridShape(2)
        val (size, margin) = gridMetrics(2)
        dock2.rowCount = rows
        dock2.columnCount = cols
        val iconSize = (size * int("icon_scale") / 100f).toInt().coerceAtLeast(dp(12))
        for (i in 0 until count) {
            val e = dock2Slots[i]
            val btn = FrameLayout(this)
            val iv = ImageView(this)
            btn.addView(iv, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
            styleButton(btn, iv, size)
            if (e != null) {
                iv.setImageBitmap(iconFor(e, maxOf(iconPx, iconSize)))
            } else {
                iv.setImageResource(R.drawable.ic_plus)
                iv.alpha = 0.35f
            }
            // Dock 2 can have its own icon backgrounds (or none).
            val tiles = str("dock2_tiles")
            if (tiles != "theme") {
                btn.background = if (tiles == "none") null else Buttons.background(tiles, str("button_shape"), size, maxOf(1, dp(1)))
                btn.elevation = if (tiles == "black" || tiles == "smoke") dp(6).toFloat() else 0f
            }
            btn.contentDescription = e?.label ?: "Empty slot in second dock"
            btn.setOnClickListener { v -> if (e != null) launch(e, v) else pickAppForSlot2(i) }
            btn.setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                editSlot2(i)
                true
            }
            val lp = GridLayout.LayoutParams(GridLayout.spec(i / cols), GridLayout.spec(i % cols))
            lp.width = size
            lp.height = size
            lp.setMargins(margin, margin, margin, margin)
            dock2.addView(btn, lp)
        }
    }

    private fun setSlot2(i: Int, e: AppEntry?) {
        repo.setDock2(i, e)
        dock2Slots[i] = e
        buildDock2()
    }

    private fun editSlot2(i: Int) {
        val e = dock2Slots[i] ?: return pickAppForSlot2(i)
        dialog().setTitle(e.label)
            .setItems(arrayOf("Replace with another app", "Remove from second dock", "Change icon", "App info")) { _, which ->
                when (which) {
                    0 -> pickAppForSlot2(i)
                    1 -> setSlot2(i, null)
                    2 -> iconStyleDialog(e)
                    3 -> appInfo(e)
                }
            }.show()
    }

    private fun pickAppForSlot2(i: Int) {
        if (apps.isEmpty()) return
        val list = apps
        dialog().setTitle("Choose an app")
            .setAdapter(AppRowAdapter(list)) { _, which -> setSlot2(i, list[which]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun launch(e: AppEntry, from: View?) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(e.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val opts = from?.let {
            ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle()
        }
        if (e.isShortcut) {
            val bounds = from?.let {
                val loc = IntArray(2)
                it.getLocationOnScreen(loc)
                Rect(loc[0], loc[1], loc[0] + it.width, loc[1] + it.height)
            }
            if (!repo.launchShortcut(e, bounds, opts)) toast("Couldn't open ${e.label}")
            return
        }
        try {
            startActivity(intent, opts)
        } catch (ex: Exception) {
            toast("Couldn't open ${e.label}")
        }
    }

    private fun setSlot(i: Int, e: AppEntry?) {
        repo.setDock(i, e)
        dockSlots[i] = e
        buildDock()
    }

    private fun editSlot(i: Int) {
        val e = dockSlots[i] ?: return pickAppForSlot(i)
        dialog().setTitle(e.label)
            .setItems(arrayOf("Replace with another app", "Remove from dock", "Change icon", "App info")) { _, which ->
                when (which) {
                    0 -> pickAppForSlot(i)
                    1 -> setSlot(i, null)
                    2 -> iconStyleDialog(e)
                    3 -> appInfo(e)
                }
            }.show()
    }

    private fun pickAppForSlot(i: Int) {
        if (apps.isEmpty()) return
        val list = apps
        dialog().setTitle("Choose an app")
            .setAdapter(AppRowAdapter(list)) { _, which -> setSlot(i, list[which]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun appOptions(e: AppEntry) {
        if (e.isShortcut) {
            dialog().setTitle(e.label)
                .setItems(arrayOf("Add to a screen…", "Add to dock", "Change icon", "Remove")) { _, which ->
                    when (which) {
                        0 -> addToScreenDialog(e)
                        1 -> chooseSlotFor(e)
                        2 -> iconStyleDialog(e)
                        3 -> io.execute {
                            repo.removeShortcut(e)
                            ui.post { reloadApps() }
                        }
                    }
                }.show()
            return
        }
        dialog().setTitle(e.label)
            .setItems(arrayOf("Add to a screen…", "Add to dock", "Change icon", "App info", "Uninstall")) { _, which ->
                when (which) {
                    0 -> addToScreenDialog(e)
                    1 -> chooseSlotFor(e)
                    2 -> iconStyleDialog(e)
                    3 -> appInfo(e)
                    4 -> safeStart(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", e.component.packageName, null)))
                }
            }.show()
    }

    // ---------------------------------------------------------------- app icons on screens

    fun homeIconPx(): Int = iconPx
    fun appByKey(key: String): AppEntry? = apps.firstOrNull { it.key == key }

    private fun allIconLayers(): List<ScreenIcons> =
        listOf(homeIcons) + widgetScreens.iconLayers + cornerScreen.iconLayers

    private fun renderAllIcons() = allIconLayers().forEach { it.render() }

    /** Pick a screen (home, each widget screen, the corner screen) and put the app's icon there. */
    fun addToScreenDialog(e: AppEntry) {
        val names = mutableListOf("Home")
        val layers = mutableListOf<() -> Unit>({ addIconTo(homeIcons, e) { goHomeScreen() } })
        widgetScreens.list().forEachIndexed { i, (_, name) ->
            names += name
            layers += { widgetScreens.iconsAt(i)?.let { l -> addIconTo(l, e) { goHomeScreen(); widgetScreens.showIndex(i) } } }
        }
        names += cornerScreen.name("corner")
        layers += { cornerScreen.iconsAt(0)?.let { l -> addIconTo(l, e) { goHomeScreen(); cornerScreen.openFirst() } } }
        dialog().setTitle("Put ${e.label} on…")
            .setItems(names.toTypedArray()) { _, w -> layers[w]() }
            .show()
    }

    private fun addIconTo(layer: ScreenIcons, e: AppEntry, show: () -> Unit) {
        val (x, y) = layer.freeSpot()
        layer.add(e.key, x, y)
        show()
        toast("Hold the icon to move it. Push it to the top or bottom edge to take it to another screen.")
    }

    private fun goHomeScreen() {
        if (drawerOpen) closeDrawer(animate = false)
        if (panel?.view?.visibility == View.VISIBLE) closeCustomise()
        widgetScreens.close(animate = false)
        cornerScreen.close(animate = false)
        if (pager.current != 1) pager.setPage(1, false)
    }

    /** The icon layer of the screen on show right now (null on news, my apps, Asda or with a panel open). */
    private fun visibleIconLayer(): ScreenIcons? {
        if (!::homeIcons.isInitialized || inPrivate || pager.current != 1 || drawerOpen) return null
        if (panel?.view?.visibility == View.VISIBLE) return null
        return when {
            cornerScreen.isOpen -> cornerScreen.currentIcons()
            widgetScreens.isOpen -> widgetScreens.currentIcons()
            else -> homeIcons
        }
    }

    // Touch state for icons: every touch passes through here first.
    private var icLayer: ScreenIcons? = null
    private var icIndex = -1
    private var icDown: MotionEvent? = null
    private var icPass = false
    private var icDrag = false
    private var icMoved = false
    private var icGhost: ImageView? = null
    private var icGrabX = 0f
    private var icGrabY = 0f
    private var icEdge = 0
    private var icEdgeSince = 0L
    private var icLastSwitch = 0L
    private val icLong = Runnable { startIconDrag() }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (inPrivate) return super.dispatchTouchEvent(ev)
        tripleTap(ev)
        if (icDrag) { iconDragTouch(ev); return true }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                clearIconTouch()
                val l = visibleIconLayer()
                val i = l?.iconAt(ev.rawX, ev.rawY) ?: -1
                if (l != null && i >= 0) {
                    icLayer = l; icIndex = i; icDown = MotionEvent.obtain(ev); icPass = false
                    l.viewAt(i)?.animate()?.scaleX(0.92f)?.scaleY(0.92f)?.setDuration(90)?.start()
                    ui.postDelayed(icLong, ViewConfiguration.getLongPressTimeout().toLong())
                    return true // held back until we know if it's a tap, a hold or a swipe
                }
            }
        }
        val l = icLayer
        if (l != null && !icPass) {
            val d = icDown!!
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (Math.hypot((ev.rawX - d.rawX).toDouble(), (ev.rawY - d.rawY).toDouble()) > ViewConfiguration.get(this).scaledTouchSlop) {
                        // It's a swipe: hand it on as if the icon weren't there.
                        ui.removeCallbacks(icLong)
                        l.viewAt(icIndex)?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(90)?.start()
                        icPass = true
                        super.dispatchTouchEvent(d)
                        return super.dispatchTouchEvent(ev)
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    ui.removeCallbacks(icLong)
                    val v = l.viewAt(icIndex)
                    v?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(90)?.start()
                    l.spots.getOrNull(icIndex)?.let { s -> appByKey(s.key)?.let { launch(it, v) } }
                    clearIconTouch()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> { l.viewAt(icIndex)?.animate()?.scaleX(1f)?.scaleY(1f)?.start(); clearIconTouch(); return true }
            }
        }
        val r = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) clearIconTouch()
        return r
    }

    private fun clearIconTouch() {
        ui.removeCallbacks(icLong)
        icDown?.recycle(); icDown = null
        icLayer = null; icIndex = -1; icPass = false
    }

    private fun startIconDrag() {
        val l = icLayer ?: return
        val v = l.viewAt(icIndex) ?: return
        val d = icDown ?: return
        root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        icDrag = true; icMoved = false; icEdge = 0
        pager.blockHorizontal = true
        val at = IntArray(2); v.getLocationOnScreen(at)
        val rt = IntArray(2); root.getLocationOnScreen(rt)
        icGrabX = d.rawX - at[0]; icGrabY = d.rawY - at[1]
        val g = ImageView(this).apply {
            setImageDrawable(v.drawable)
            elevation = dp(14).toFloat()
            translationX = (at[0] - rt[0]).toFloat(); translationY = (at[1] - rt[1]).toFloat()
        }
        root.addView(g, FrameLayout.LayoutParams(v.width, v.height))
        g.animate().scaleX(1.18f).scaleY(1.18f).setDuration(140).start()
        icGhost = g
        v.visibility = View.INVISIBLE
    }

    private fun iconDragTouch(ev: MotionEvent) {
        val g = icGhost ?: return
        val d = icDown
        val rt = IntArray(2); root.getLocationOnScreen(rt)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (d != null && Math.hypot((ev.rawX - d.rawX).toDouble(), (ev.rawY - d.rawY).toDouble()) > dp(12)) icMoved = true
                g.translationX = ev.rawX - icGrabX - rt[0]
                g.translationY = ev.rawY - icGrabY - rt[1]
                edgeCheck(ev.rawX, ev.rawY)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dropIcon(ev.rawX, ev.rawY)
        }
    }

    /** Hold an icon at the top or bottom edge to carry it to the next screen that way. */
    private fun edgeCheck(rx: Float, ry: Float) {
        val h = root.height
        val edge = when {
            ry < insetTop + dp(56) -> -1           // top
            ry > h - insetBottom - dp(72) -> 1     // bottom
            else -> 0
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (edge != icEdge) { icEdge = edge; icEdgeSince = now; return }
        if (edge == 0 || now - icEdgeSince < 450 || now - icLastSwitch < 900) return
        icLastSwitch = now; icEdgeSince = now
        val cornerZone = rx > root.width * 0.7f
        when {
            cornerScreen.isOpen -> if (edge == 1) cornerScreen.close() else return
            widgetScreens.isOpen -> {
                val i = widgetScreens.currentIndex()
                if (edge == -1) { if (i + 1 < widgetScreens.pageCount) widgetScreens.showIndex(i + 1) else return }
                else { if (i > 0) widgetScreens.showIndex(i - 1) else widgetScreens.close() }
            }
            else -> if (edge == -1) { if (cornerZone) cornerScreen.openFirst() else widgetScreens.openFirst() } else return
        }
        root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun dropIcon(rx: Float, ry: Float) {
        val from = icLayer
        val idx = icIndex
        val g = icGhost
        icDrag = false
        pager.blockHorizontal = false
        icGhost = null
        if (from == null || g == null) { g?.let { root.removeView(it) }; clearIconTouch(); return }
        val src = from.viewAt(idx)
        if (!icMoved) {
            // Held without moving: options for this icon.
            root.removeView(g)
            src?.visibility = View.VISIBLE; src?.scaleX = 1f; src?.scaleY = 1f
            val key = from.spots.getOrNull(idx)?.key
            clearIconTouch()
            val e = key?.let { appByKey(it) }
            dialog().setTitle(e?.label ?: "App")
                .setItems(arrayOf("Remove from this screen", "App info")) { _, w ->
                    when (w) {
                        0 -> from.removeAt(idx)
                        1 -> e?.let { appInfo(it) }
                    }
                }.show()
            return
        }
        // Wait for any screen change to settle, then drop where the icon's centre is.
        val cx = rx - icGrabX + g.width / 2f
        val cy = ry - icGrabY + g.height / 2f
        clearIconTouch()
        root.postDelayed({
            val target = visibleIconLayer() ?: from
            val (x, y) = target.toSpot(cx, cy)
            if (target === from) {
                from.moveTo(idx, x, y)
                src?.visibility = View.VISIBLE; src?.scaleX = 1f; src?.scaleY = 1f
            } else {
                val s = from.removeAt(idx)
                if (s != null) target.add(s.key, x, y)
            }
            g.animate().alpha(0f).setDuration(120).withEndAction { root.removeView(g) }.start()
        }, if (widgetScreens.isAnimating() || cornerScreen.isAnimating()) 320L else 0L)
    }

    // ---------------------------------------------------------------- the other screens

    private var privateSpace: PrivateSpace? = null
    var inPrivate = false
        private set
    private var tapDownAt = 0L
    private var tapDownX = 0f
    private var tapDownY = 0f
    private var tapCount = 0
    private var lastTapUp = 0L
    private var firstTapX = 0f
    private var firstTapY = 0f

    /** Three quick taps on a blank part of a main screen. */
    private fun tripleTap(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { tapDownAt = ev.eventTime; tapDownX = ev.rawX; tapDownY = ev.rawY }
            MotionEvent.ACTION_POINTER_DOWN -> tapCount = 0
            MotionEvent.ACTION_UP -> {
                val quick = ev.eventTime - tapDownAt < 260
                val still = Math.hypot((ev.rawX - tapDownX).toDouble(), (ev.rawY - tapDownY).toDouble()) < ViewConfiguration.get(this).scaledTouchSlop
                val layer = visibleIconLayer()
                val blank = layer != null && layer.iconAt(ev.rawX, ev.rawY) < 0 &&
                    (listOf(widgets) + widgetScreens.areas + cornerScreen.areas).none { it.isOnWidget(ev.rawX, ev.rawY) }
                if (!quick || !still || !blank) { tapCount = 0; return }
                val near = Math.hypot((ev.rawX - firstTapX).toDouble(), (ev.rawY - firstTapY).toDouble()) < dp(70)
                if (tapCount > 0 && ev.eventTime - lastTapUp < 380 && near) tapCount++
                else { tapCount = 1; firstTapX = ev.rawX; firstTapY = ev.rawY }
                lastTapUp = ev.eventTime
                if (tapCount >= 3) { tapCount = 0; ui.post { enterPrivate() } }
            }
            MotionEvent.ACTION_CANCEL -> tapCount = 0
        }
    }

    private fun enterPrivate() {
        if (inPrivate) return
        inPrivate = true
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) // no screenshots or app-switcher preview
        val ps = privateSpace ?: PrivateSpace(this, prefs, widgetHost).also {
            privateSpace = it
            root.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        ps.bringToFront()
        ps.setInsets(insetTop, insetBottom)
        ps.open()
        root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        setLightStatusBar(false)
        // The VPN is always on in here.
    }

    fun leavePrivate() {
        if (!inPrivate) return
        inPrivate = false
        privateSpace?.close()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        updateStatusBar()
    }

    fun appKeysFor(pkgs: List<String>): List<String> =
        pkgs.mapNotNull { pk -> apps.firstOrNull { it.component.packageName == pk }?.key }

    fun allApps(): List<AppEntry> = apps.sortedBy { it.label.lowercase() }

    private fun chooseSlotFor(e: AppEntry) {
        val main = List(AppRepo.DOCK_SIZE) { i -> "Dock · Slot ${i + 1}  ·  ${dockSlots[i]?.label ?: "empty"}" }
        val second = if (bool("dock2_show")) List(gridShape(2).third) { i -> "Dock 2 · Slot ${i + 1}  ·  ${dock2Slots[i]?.label ?: "empty"}" } else emptyList()
        dialog().setTitle("Put ${e.label} in…")
            .setItems((main + second).toTypedArray()) { _, which ->
                if (which < AppRepo.DOCK_SIZE) setSlot(which, e) else setSlot2(which - AppRepo.DOCK_SIZE, e)
            }
            .show()
    }

    fun appInfo(e: AppEntry) {
        safeStart(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", e.component.packageName, null))
        )
    }

    // ---------------------------------------------------------------- drawer

    private fun setupDrawer() {
        grid.adapter = drawerAdapter
        grid.setOnItemClickListener { _, view, position, _ -> launch(drawerAdapter.items[position], view) }
        grid.setOnItemLongClickListener { _, view, position, _ ->
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            appOptions(drawerAdapter.items[position])
            true
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                filter(s?.toString().orEmpty())
            }
        })
        search.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                drawerAdapter.items.firstOrNull()?.let { launch(it, null) }
                true
            } else false
        }
        findViewById<View>(R.id.drawerClose).setOnClickListener { closeDrawer() }
    }

    private fun filter(q: String) {
        val t = q.trim()
        drawerAdapter.items = if (t.isEmpty()) apps else apps.filter { it.label.contains(t, ignoreCase = true) }
        drawerAdapter.notifyDataSetChanged()
    }

    private fun openDrawer() {
        if (drawerOpen) return
        if (panel?.view?.visibility == View.VISIBLE) closeCustomise()
        drawerOpen = true
        filter("")
        grid.setSelection(0)
        drawer.animate().cancel()
        drawer.visibility = View.VISIBLE
        drawer.alpha = 0f
        drawer.translationY = dp(60).toFloat()
        drawer.animate().alpha(1f).translationY(0f).setDuration(220)
            .setInterpolator(DecelerateInterpolator()).start()
        setLightStatusBar(false)
    }

    private fun closeDrawer(animate: Boolean = true) {
        if (!drawerOpen) return
        drawerOpen = false
        hideKeyboard()
        updateStatusBar()
        drawer.animate().cancel()
        if (!animate) {
            drawer.visibility = View.GONE
            search.setText("")
            return
        }
        drawer.animate().alpha(0f).translationY(dp(60).toFloat()).setDuration(180)
            .withEndAction {
                drawer.visibility = View.GONE
                search.setText("")
            }.start()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(root.windowToken, 0)
        search.clearFocus()
    }

    // ---------------------------------------------------------------- gestures

    private fun setupGestures() {
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapUp(e: MotionEvent): Boolean = true

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                val start = e1 ?: return false
                if (widgets.isOnWidget(start.rawX, start.rawY)) return false
                if (cornerDrag) return true
                val dy = e2.y - start.y
                if (abs(velocityY) < abs(velocityX)) return false
                if (dy < -dp(60)) {
                    if (homeDrag) return true
                    if (str("swipe_up") == "apps") openDrawer() else widgetScreens.openFirst()
                    return true
                }
                if (dy > dp(60)) {
                    expandNotifications(); return true
                }
                return false
            }

            override fun onLongPress(e: MotionEvent) {
                if (widgets.isOnWidget(e.rawX, e.rawY)) return
                root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showSettings()
            }
        })
        pager.extraTouch = { ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) touchFeedback(ev.x, ev.y)
            if (pager.current == 1) {
                homeSwipe(ev)
                detector.onTouchEvent(ev)
            }
        }
    }

    // Dragging up on home pulls the widget screens up with your finger.
    private var homeDrag = false
    private var hdX = 0f
    private var hdY = 0f
    private var hdOnWidget = false
    private var hdVelocity: VelocityTracker? = null
    private var cornerDrag = false

    private fun homeSwipe(ev: MotionEvent) {
        if (str("swipe_up") == "apps") return
        val vt = hdVelocity ?: VelocityTracker.obtain().also { hdVelocity = it }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                vt.clear()
                homeDrag = false
                hdX = ev.x; hdY = ev.y
                hdOnWidget = widgets.isOnWidget(ev.rawX, ev.rawY)
                vt.addMovement(ev)
            }
            MotionEvent.ACTION_MOVE -> {
                vt.addMovement(ev)
                val dy = ev.y - hdY
                val dx = ev.x - hdX
                val slopD = ViewConfiguration.get(this).scaledTouchSlop * 1.5f
                // Diagonal: down and to the left together → the corner screen.
                if (!homeDrag && !cornerDrag && !hdOnWidget && dy > slopD && -dx > slopD && -dx >= dy * 0.6f && -dx <= dy * 1.25f) {
                    cornerDrag = true
                    pager.blockHorizontal = true
                    hdX = ev.x; hdY = ev.y
                    cornerScreen.beginDrag()
                }
                if (cornerDrag) {
                    // Progress along the diagonal.
                    cornerScreen.dragTo(((ev.y - hdY) + (hdX - ev.x)) * 0.9f)
                    return
                }
                if (!homeDrag && !hdOnWidget && dy < -ViewConfiguration.get(this).scaledTouchSlop * 1.5f && abs(dy) > abs(ev.x - hdX)) {
                    homeDrag = true
                    pager.blockHorizontal = true
                    hdY = ev.y
                    widgetScreens.beginDrag()
                }
                if (homeDrag) widgetScreens.dragTo(hdY - ev.y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt.addMovement(ev)
                if (homeDrag) {
                    vt.computeCurrentVelocity(1000)
                    widgetScreens.release(if (ev.actionMasked == MotionEvent.ACTION_UP) vt.yVelocity else 0f)
                }
                if (cornerDrag) {
                    vt.computeCurrentVelocity(1000)
                    cornerScreen.releaseOpen(if (ev.actionMasked == MotionEvent.ACTION_UP) (vt.yVelocity - vt.xVelocity) / 2f else 0f)
                }
                pager.blockHorizontal = false
                // Let the fling check above see that this was a drag, then clear it.
                ui.post { homeDrag = false; cornerDrag = false }
            }
        }
    }

    private fun setupPager() {
        val dotSize = dp(6)
        for (i in 0 until 4) {
            val dot = View(this)
            dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
            pageDots.addView(dot, LinearLayout.LayoutParams(dotSize, dotSize).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            })
        }
        updateDots(1)
        pager.onScrollPos = { pos ->
            bgNews.alpha = (1f - pos).coerceIn(0f, 1f)
            bgApps.alpha = (pos - 1f).coerceIn(0f, 1f)
            // No page dots on the Asda shop (they'd sit over its trolley button).
            pageDots.visibility = if (pos > 2.4f) View.INVISIBLE else View.VISIBLE
            if (::appsLayer.isInitialized) appsLayer.translationX = -(pos - 1f) * root.width
            if (::cornerScreen.isInitialized && cornerScreen.isOpen) {
                // Swiping sideways from the corner screen: it slides away like home would.
                cornerScreen.translationX = -(pos - 1f) * root.width
                if (abs(pos - 1f) > 0.995f) cornerScreen.close(animate = false)
            }
            if (::widgetScreens.isInitialized && widgetScreens.isOpen) {
                // Swiping sideways from a widget screen: it slides away like home would.
                widgetScreens.translationX = -(pos - 1f) * root.width
                if (abs(pos - 1f) > 0.995f) widgetScreens.close(animate = false) // News / my apps reached: back is home.
            }
        }
        pager.onPageChanged = { page ->
            updateDots(page)
            updateStatusBar()
            if (page == 0) newsPage.onShown() else newsPage.onHidden()
            if (page == 3) asdaShop.onShown() else asdaShop.hideKeyboard()
            if (page != 1 && drawerOpen) closeDrawer(animate = false)
        }
    }

    private fun updateDots(page: Int) {
        for (i in 0 until pageDots.childCount) {
            val bg = pageDots.getChildAt(i).background as? GradientDrawable ?: continue
            bg.setColor(if (i == page) 0xFFF3D4A4.toInt() else 0x66FFFFFF)
        }
    }

    /** While an app is being dragged on My apps, the pages don't swipe. */
    fun setPagerLocked(locked: Boolean) { pager.blockHorizontal = locked }

    private fun updateStatusBar() {
        if (inPrivate) { setLightStatusBar(false); return }
        val onHome = !::pager.isInitialized || pager.current == 1
        val screensOpen = (::widgetScreens.isInitialized && widgetScreens.offset > root.height / 2f) ||
            (::cornerScreen.isInitialized && cornerScreen.offset > root.height / 2f)
        // Status bar icons: dark on today's news and my apps, white on the widget screens and the app list,
        // and on home they follow the wallpaper style.
        val onShop = ::pager.isInitialized && pager.current == 3
        val dark = when {
            screensOpen || drawerOpen || onShop -> false
            !onHome -> true
            else -> WallpaperStore.lightTop(str("tone_style"))
        }
        setLightStatusBar(dark)
    }

    private fun touchFeedback(x: Float, y: Float) {
        if (bool("touch_ripple")) rippleOverlay.ripple(x, y)
        if (bool("touch_water")) water.ripple(x, y)
        if (bool("touch_haptic")) {
            val c = if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.KEYBOARD_TAP else HapticFeedbackConstants.VIRTUAL_KEY
            pager.performHapticFeedback(c)
        }
    }

    fun pullDownShade() = expandNotifications()

    private fun expandNotifications() {
        try {
            val sb = getSystemService("statusbar") ?: return
            sb.javaClass.getMethod("expandNotificationsPanel").invoke(sb)
        } catch (e: Exception) {
            // Not available on this phone; ignore.
        }
    }

    // ---------------------------------------------------------------- settings

    private fun showSettings() {
        val items = arrayOf(
            "Customise look (fonts, sizes, dock, icons)…",
            "Add a widget…",
            "Widget screens…",
            if (bool("motion_on")) "Turn wallpaper animation off" else "Turn wallpaper animation on",
            "Choose wallpaper photo",
            "Reset dock apps to defaults",
            "Set Fogtone as default home app"
        )
        dialog().setTitle("Fogtone")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> openCustomise()
                    1 -> widgets.pick()
                    2 -> widgetScreens.openFirst()
                    3 -> {
                        prefs.edit().putBoolean("motion_on", !bool("motion_on")).apply()
                        applyLook(icons = false)
                        toast(if (bool("motion_on")) "Animation on (Customise → Motion for more)" else "Animation off")
                    }
                    4 -> pickWallpaper()
                    5 -> { repo.resetDock(); reloadApps() }
                    6 -> openHomeSettings()
                }
            }.show()
    }

    fun editLabel() {
        val input = EditText(this).apply {
            setText(labelText.text)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(0xFFF3E6CF.toInt())
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input)
        }
        dialog().setTitle("Bottom label")
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val t = input.text.toString().trim()
                prefs.edit().putString(KEY_LABEL, t).apply()
                labelText.text = t
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun isDefaultHome(): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val ri = packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)
        return ri?.activityInfo?.packageName == packageName
    }

    private fun maybeAskDefaultHome() {
        if (prefs.getBoolean(KEY_ASKED_HOME, false) || isDefaultHome()) return
        prefs.edit().putBoolean(KEY_ASKED_HOME, true).apply()
        dialog().setTitle("Make this your home screen?")
            .setMessage(
                "Fogtone works as your phone's home screen.\n\n" +
                        "• Swipe up (or tap the bottom label) for all apps\n" +
                        "• Long-press the clock, or empty space, to customise\n" +
                        "• Long-press a dock icon to change it"
            )
            .setPositiveButton("Set as home") { _, _ -> openHomeSettings() }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun openHomeSettings() {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                try {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_ROLE)
                    return
                } catch (e: Exception) {
                    // fall through to settings screen
                }
            }
        }
        if (!safeStart(Intent(Settings.ACTION_HOME_SETTINGS))) safeStart(Intent(Settings.ACTION_SETTINGS))
    }

    // ---------------------------------------------------------------- helpers

    fun dialog(): AlertDialog.Builder = AlertDialog.Builder(this, R.style.Theme_Fogtone_Dialog)

    private fun safeStart(i: Intent): Boolean = try {
        startActivity(i)
        true
    } catch (e: Exception) {
        false
    }

    fun toastText(msg: String) = toast(msg)

    private var mediaCallback: ((Uri, Boolean) -> Unit)? = null

    /** Pick a photo or video from the phone. */
    fun pickMedia(cb: (Uri, Boolean) -> Unit) {
        mediaCallback = cb
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
        try { startActivityForResult(i, REQ_MEDIA) } catch (e: Exception) { mediaCallback = null; toast("No photo picker found") }
    }

    fun hideKeyboard(v: View) {
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    @Suppress("DEPRECATION")
    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = windowManager.currentWindowMetrics.bounds
            Pair(b.width(), b.height())
        } else {
            val dm = DisplayMetrics()
            windowManager.defaultDisplay.getRealMetrics(dm)
            Pair(dm.widthPixels, dm.heightPixels)
        }
    }

    private inner class AppGridAdapter : BaseAdapter() {
        var items: List<AppEntry> = emptyList()
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_app, parent, false)
            val e = items[position]
            val icon = v.findViewById<ImageView>(R.id.icon)
            styleButton(v.findViewById(R.id.iconFrame), icon, dp(54))
            icon.setImageBitmap(iconFor(e))
            v.findViewById<TextView>(R.id.label).text = e.label
            return v
        }
    }

    private inner class AppRowAdapter(private val list: List<AppEntry>) : BaseAdapter() {
        override fun getCount(): Int = list.size
        override fun getItem(position: Int): Any = list[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_app_row, parent, false)
            val e = list[position]
            val icon = v.findViewById<ImageView>(R.id.icon)
            styleButton(v.findViewById(R.id.iconFrame), icon, dp(38))
            icon.setImageBitmap(iconFor(e))
            v.findViewById<TextView>(R.id.label).text = e.label
            return v
        }
    }
}

/** Month in the chosen style: december / December / DECEMBER / dec / Dec / DEC. */
fun dayName(date: java.util.Date, loc: Locale, format: String): String {
    val full = SimpleDateFormat("EEEE", loc).format(date)
    val short = SimpleDateFormat("EEE", loc).format(date).trimEnd('.')
    fun title(x: String) = x.lowercase(loc).replaceFirstChar { it.titlecase(loc) }
    return when (format) {
        "short_title" -> title(short)
        "short_upper" -> short.uppercase(loc)
        "short_lower" -> short.lowercase(loc)
        "full_upper" -> full.uppercase(loc)
        "full_lower" -> full.lowercase(loc)
        else -> title(full)
    }
}

fun monthName(date: java.util.Date, loc: Locale, format: String): String {
    val full = SimpleDateFormat("LLLL", loc).format(date)
    val short = SimpleDateFormat("LLL", loc).format(date).trimEnd('.')
    fun title(x: String) = x.lowercase(loc).replaceFirstChar { it.titlecase(loc) }
    return when (format) {
        "full_title" -> title(full)
        "full_upper" -> full.uppercase(loc)
        "short_lower" -> short.lowercase(loc)
        "short_title" -> title(short)
        "short_upper" -> short.uppercase(loc)
        else -> full.lowercase(loc)
    }
}
