package com.fogtone.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.WallpaperManager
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
import android.graphics.Typeface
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
import android.view.View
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
import android.widget.SeekBar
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
        private const val KEY_TONE = "tone"
        private const val KEY_LABEL = "label"
        private const val KEY_ASKED_HOME = "asked_home"
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var repo: AppRepo

    private lateinit var root: FrameLayout
    private lateinit var wallpaperView: ImageView
    private lateinit var content: LinearLayout
    private lateinit var dateText: TextView
    private lateinit var monthText: TextView
    private lateinit var timeText: TextView
    private lateinit var labelText: TextView
    private lateinit var dock: GridLayout
    private lateinit var drawer: LinearLayout
    private lateinit var search: EditText
    private lateinit var grid: GridView

    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private var apps: List<AppEntry> = emptyList()
    private var dockSlots: Array<AppEntry?> = arrayOfNulls(AppRepo.DOCK_SIZE)
    private val drawerAdapter = AppGridAdapter()
    private var drawerOpen = false
    private var wallpaperBitmap: Bitmap? = null
    private var clockRegistered = false
    private val iconPx by lazy { dp(40) }

    private val clockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateClock()
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupWindow()
        setContentView(R.layout.activity_home)

        prefs = getSharedPreferences(AppRepo.PREFS, MODE_PRIVATE)
        repo = AppRepo(this, prefs)

        root = findViewById(R.id.root)
        wallpaperView = findViewById(R.id.wallpaper)
        content = findViewById(R.id.content)
        dateText = findViewById(R.id.dateText)
        monthText = findViewById(R.id.monthText)
        timeText = findViewById(R.id.timeText)
        labelText = findViewById(R.id.labelText)
        dock = findViewById(R.id.dock)
        drawer = findViewById(R.id.drawer)
        search = findViewById(R.id.search)
        grid = findViewById(R.id.grid)

        dateText.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        monthText.typeface = Typeface.create("cursive", Typeface.NORMAL)
        timeText.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)

        findViewById<View>(R.id.scrim).background =
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, WallpaperStore.SCRIM_COLORS)

        labelText.text = prefs.getString(KEY_LABEL, getString(R.string.default_label))

        val drawerButton = findViewById<View>(R.id.drawerButton)
        drawerButton.setOnClickListener { openDrawer() }
        drawerButton.setOnLongClickListener { showSettings(); true }
        findViewById<View>(R.id.clockBlock).setOnClickListener {
            safeStart(Intent(AlarmClock.ACTION_SHOW_ALARMS))
        }

        setupInsets()
        setupGestures()
        setupDrawer()
        applyTone()
        loadWallpaper()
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
    }

    override fun onPause() {
        super.onPause()
        if (clockRegistered) {
            unregisterReceiver(clockReceiver)
            clockRegistered = false
        }
    }

    override fun onStop() {
        super.onStop()
        closeDrawer(animate = false)
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home while already home closes the drawer.
        if (drawerOpen) closeDrawer()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // A home screen never closes itself; Back only closes the drawer.
        if (drawerOpen) closeDrawer()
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
        val baseL = content.paddingLeft
        val baseR = content.paddingRight
        root.setOnApplyWindowInsetsListener { _, insets ->
            val top: Int
            val bottom: Int
            val ime: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                top = bars.top
                bottom = bars.bottom
                ime = insets.getInsets(WindowInsets.Type.ime()).bottom
            } else {
                top = insets.systemWindowInsetTop
                bottom = insets.systemWindowInsetBottom
                ime = 0
            }
            val h = resources.displayMetrics.heightPixels
            content.setPadding(baseL, top + (h * 0.09f).toInt(), baseR, bottom + dp(22))
            drawer.setPadding(dp(16), top + dp(12), dp(16), maxOf(bottom, ime))
            insets
        }
    }

    // ---------------------------------------------------------------- clock

    private fun updateClock() {
        val now = Calendar.getInstance().time
        val loc = Locale.getDefault()
        dateText.text = SimpleDateFormat("dd", loc).format(now)
        monthText.text = SimpleDateFormat("LLLL", loc).format(now).lowercase(loc)
        val pattern = if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a"
        timeText.text = SimpleDateFormat(pattern, loc).format(now).lowercase(loc)
    }

    // ---------------------------------------------------------------- wallpaper

    private fun loadWallpaper() {
        val (w, h) = screenSize()
        io.execute {
            val bmp = WallpaperStore.load(this, w, h)
            ui.post {
                wallpaperBitmap = bmp
                wallpaperView.setImageBitmap(bmp)
            }
        }
    }

    private fun applyTone(percent: Int = prefs.getInt(KEY_TONE, 100)) {
        wallpaperView.colorFilter = WallpaperStore.toneFilter(percent / 100f)
    }

    private fun pickWallpaper() {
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
        if (requestCode == REQ_PICK && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val (w, h) = screenSize()
            toast("Applying photo…")
            io.execute {
                val ok = WallpaperStore.importPhoto(this, uri, (maxOf(w, h) * 1.2f).toInt())
                ui.post { if (ok) loadWallpaper() else toast("Couldn't read that photo") }
            }
        }
    }

    private fun applySystemWallpaper() {
        val src = wallpaperBitmap ?: return
        val (w, h) = screenSize()
        val tone = prefs.getInt(KEY_TONE, 100) / 100f
        toast("Setting wallpaper…")
        io.execute {
            val ok = try {
                val out = WallpaperStore.renderStyled(src, w, h, tone)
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
        io.execute {
            val list = repo.loadApps()
            val slots = repo.dock(list)
            list.forEach { iconFor(it) } // pre-render gold icons off the main thread
            ui.post {
                apps = list
                dockSlots = slots
                buildDock()
                filter(search.text.toString())
            }
        }
    }

    private fun iconFor(e: AppEntry): Bitmap = IconStyler.styled(e.key, iconPx) { repo.icon(e) }

    private fun buildDock() {
        dock.removeAllViews()
        val size = dp(46)
        val margin = dp(5)
        for (i in 0 until AppRepo.DOCK_SIZE) {
            val e = dockSlots[i]
            val btn = FrameLayout(this)
            btn.setBackgroundResource(R.drawable.dock_button)
            btn.elevation = dp(6).toFloat()
            val iv = ImageView(this)
            if (e != null) {
                iv.setImageBitmap(iconFor(e))
            } else {
                iv.setImageResource(R.drawable.ic_plus)
                iv.alpha = 0.35f
            }
            btn.addView(iv, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            btn.contentDescription = e?.label ?: "Empty dock slot"
            btn.setOnClickListener { v -> if (e != null) launch(e, v) else pickAppForSlot(i) }
            btn.setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                editSlot(i)
                true
            }
            val lp = GridLayout.LayoutParams(GridLayout.spec(i / 4), GridLayout.spec(i % 4))
            lp.width = size
            lp.height = size
            lp.setMargins(margin, margin, margin, margin)
            dock.addView(btn, lp)
        }
    }

    private fun launch(e: AppEntry, from: View?) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(e.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val opts = from?.let {
            ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle()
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
            .setItems(arrayOf("Replace with another app", "Remove from dock", "App info")) { _, which ->
                when (which) {
                    0 -> pickAppForSlot(i)
                    1 -> setSlot(i, null)
                    2 -> appInfo(e)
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
        dialog().setTitle(e.label)
            .setItems(arrayOf("Add to dock", "App info", "Uninstall")) { _, which ->
                when (which) {
                    0 -> chooseSlotFor(e)
                    1 -> appInfo(e)
                    2 -> safeStart(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", e.component.packageName, null)))
                }
            }.show()
    }

    private fun chooseSlotFor(e: AppEntry) {
        val names = Array(AppRepo.DOCK_SIZE) { i ->
            val row = if (i < 4) "Top" else "Bottom"
            "$row row, ${i % 4 + 1}  ·  ${dockSlots[i]?.label ?: "empty"}"
        }
        dialog().setTitle("Put ${e.label} in…")
            .setItems(names) { _, which -> setSlot(which, e) }
            .show()
    }

    private fun appInfo(e: AppEntry) {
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
        setLightStatusBar(true)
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
        imm?.hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    // ---------------------------------------------------------------- gestures

    private fun setupGestures() {
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                val start = e1 ?: return false
                val dy = e2.y - start.y
                if (abs(velocityY) < abs(velocityX)) return false
                if (dy < -dp(60)) {
                    openDrawer(); return true
                }
                if (dy > dp(60)) {
                    expandNotifications(); return true
                }
                return false
            }

            override fun onLongPress(e: MotionEvent) {
                root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showSettings()
            }
        })
        root.setOnTouchListener { _, ev ->
            detector.onTouchEvent(ev)
            true
        }
    }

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
            "Choose wallpaper photo",
            "Colour tone strength",
            "Use the default misty forest",
            "Apply look to lock screen & system wallpaper",
            "Edit bottom-left label",
            "Reset dock to defaults",
            "Set Fogtone as default home app"
        )
        dialog().setTitle("Fogtone")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> pickWallpaper()
                    1 -> toneDialog()
                    2 -> { WallpaperStore.clear(this); loadWallpaper() }
                    3 -> applySystemWallpaper()
                    4 -> editLabel()
                    5 -> { repo.resetDock(); reloadApps() }
                    6 -> openHomeSettings()
                }
            }.show()
    }

    private fun toneDialog() {
        val start = prefs.getInt(KEY_TONE, 100)
        val value = TextView(this).apply {
            setTextColor(IconStyler.GLYPH)
            text = "$start%"
            setPadding(0, 0, 0, dp(8))
        }
        val bar = SeekBar(this).apply {
            max = 100
            progress = start
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), 0)
            addView(TextView(this@HomeActivity).apply {
                setTextColor(0xCCF3E6CF.toInt())
                text = "0% = your photo's own colours, 100% = full misty sepia"
                setPadding(0, 0, 0, dp(12))
            })
            addView(value)
            addView(bar)
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                value.text = "$progress%"
                applyTone(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        dialog().setTitle("Colour tone strength")
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.edit().putInt(KEY_TONE, bar.progress).apply()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> applyTone() }
            .setOnCancelListener { applyTone() }
            .show()
    }

    private fun editLabel() {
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
        dialog().setTitle("Bottom-left label")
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
                        "• Swipe up (or tap the bottom-left label) for all apps\n" +
                        "• Long-press empty space for settings & wallpaper\n" +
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

    private fun dialog() = AlertDialog.Builder(this, R.style.Theme_Fogtone_Dialog)

    private fun safeStart(i: Intent): Boolean = try {
        startActivity(i)
        true
    } catch (e: Exception) {
        false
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
            v.findViewById<ImageView>(R.id.icon).setImageBitmap(iconFor(e))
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
            v.findViewById<ImageView>(R.id.icon).setImageBitmap(iconFor(e))
            v.findViewById<TextView>(R.id.label).text = e.label
            return v
        }
    }
}
