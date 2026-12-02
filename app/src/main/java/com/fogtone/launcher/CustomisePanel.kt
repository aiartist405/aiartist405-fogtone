package com.fogtone.launcher

import android.content.SharedPreferences
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * The "Customise" sheet. Every change is saved straight away and shown live on the
 * home screen behind it. [onChange] is called with true when icons must be re-rendered.
 */
class CustomisePanel(
    private val act: HomeActivity,
    private val prefs: SharedPreferences,
    private val onChange: (icons: Boolean) -> Unit
) {
    companion object {
        private const val GOLD = 0xFFF3D4A4.toInt()
        private const val CREAM = 0xFFF3E6CF.toInt()
        private const val DIM = 0x99F3E6CF.toInt()
        private val TABS = listOf("Presets", "Date", "Day", "Month", "Time", "Layout", "Dock", "Dock 2", "Screens", "Lock screen", "Gold buttons", "Motion", "All apps", "Icons", "My apps", "Wallpaper")
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    }

    val view: LinearLayout = LinearLayout(act)
    private val body = LinearLayout(act)
    private val scroll = ScrollView(act)
    private val tabViews = ArrayList<TextView>()
    var atTop = false
        private set
    private var currentTab = "Presets"

    init {
        view.orientation = LinearLayout.VERTICAL
        view.isClickable = true
        view.isFocusable = true
        view.elevation = dp(16).toFloat()

        // Header
        val header = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(14), dp(10), dp(4))
        }
        header.addView(TextView(act).apply {
            text = "Customise"
            textSize = 19f
            setTextColor(GOLD)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        header.addView(headerButton("⇅") { atTop = !atTop; act.placePanel() })
        header.addView(headerButton("Reset") {
            Look.reset(prefs)
            onChange(true)
            showTab(currentTab)
        })
        header.addView(headerButton("Done") { act.closeCustomise() })
        view.addView(header)

        // Tabs
        val tabRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(6), dp(16), dp(10))
        }
        for (t in TABS) {
            val tv = chipView(t, null)
            tv.setOnClickListener { showTab(t) }
            tabRow.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
            tabViews.add(tv)
        }
        view.addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabRow)
        })

        // Body
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(20), 0, dp(20), dp(24))
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(body, ViewGroup.LayoutParams(MATCH, WRAP))
        view.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        showTab("Presets")
    }

    fun updateBackground() {
        val r = dp(26).toFloat()
        view.background = GradientDrawable().apply {
            setColor(0xF2141210.toInt())
            cornerRadii = if (atTop) floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
            else floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
    }

    // ------------------------------------------------------------ tabs

    fun showTab(t: String) {
        currentTab = t
        tabViews.forEach { styleChip(it, it.text == t) }
        body.removeAllViews()
        when (t) {
            "Presets" -> presets()
            "Date" -> {
                fontChips("Font", "date_font")
                weightSlider("Boldness", "date_weight", "date_font")
                slider("Size", "date_size", 40, 170, suffix = "sp")
                colourChips("Colour", "date_color")
                toggle("Leading zero (01 instead of 1)", "date_zero")
            }
            "Day" -> {
                val now = java.util.Date()
                val loc = java.util.Locale.getDefault()
                toggle("Show day of the week", "day_show")
                chips("Style", "day_format", listOf("short_title", "short_upper", "short_lower", "full_title", "full_upper", "full_lower")
                    .map { it to dayName(now, loc, it) })
                chips("Position", "day_pos", listOf("above" to "Above the date", "between" to "Between date and time", "below" to "Below the time"))
                fontChips("Font", "day_font")
                weightSlider("Boldness", "day_weight", "day_font")
                slider("Size", "day_size", 10, 90, suffix = "sp")
                colourChips("Colour", "day_color")
                slider("Spacing", "day_gap", -30, 60, suffix = "dp")
            }
            "Month" -> {
                val now = java.util.Date()
                val loc = java.util.Locale.getDefault()
                chips("Style", "month_format", listOf("full_lower", "full_title", "full_upper", "short_lower", "short_title", "short_upper")
                    .map { it to monthName(now, loc, it) })
                fontChips("Font", "month_font")
                slider("Size", "month_size", 18, 110, suffix = "sp")
                colourChips("Colour", "month_color")
                slider("Tilt", "month_tilt", -25, 25, suffix = "°")
                slider("Move left / right", "month_dx", -140, 80, suffix = "dp")
                slider("Move up / down", "month_dy", -40, 120, suffix = "dp")
            }
            "Time" -> {
                fontChips("Font", "time_font")
                weightSlider("Boldness", "time_weight", "time_font")
                slider("Size", "time_size", 14, 110, suffix = "sp")
                colourChips("Colour", "time_color")
                chips("Format", "time_format", listOf("phone" to "Follow phone", "12" to "12-hour", "24" to "24-hour"))
                toggle("Show am / pm (12-hour)", "time_ampm")
                slider("Space below date", "time_gap", -40, 80, suffix = "dp")
            }
            "Layout" -> {
                chips("Clock position", "clock_align", listOf("left" to "Left", "center" to "Centre", "right" to "Right"))
                slider("Clock height from top", "clock_top", 0, 70, suffix = "%")
                slider("Move clock left / right", "clock_dx", -200, 200, suffix = "dp")
                toggle("Show bottom label", "label_show")
                action("Edit label text") { act.editLabel() }
                label("Touch effects (tap empty space)")
                toggle("Gold ripple rings", "touch_ripple")
                toggle("Water ripple on wallpaper (Android 13+)", "touch_water")
                toggle("Light vibration", "touch_haptic")
                label("News screen")
                toggle("Big photo stories", "news_big")
            }
            "Dock" -> {
                chips("Dock position", "dock_align", listOf("left" to "Left", "center" to "Centre", "right" to "Right"))
                chips("Arrangement", "dock_layout", listOf("4x2" to "4 × 2", "2x4" to "2 × 4", "4x1" to "4 × 1", "3x2" to "3 × 2 (bigger)", "3x1" to "3 × 1 (biggest)"))
                slider("Move up", "dock_raise", 0, 450, suffix = "dp")
                slider("Move left / right", "dock_dx", -200, 200, suffix = "dp")
                slider("Button size", "dock_size", 34, 120, suffix = "dp")
                slider("Spacing", "dock_gap", 1, 18, suffix = "dp")
                chips("Glass panel", "dock_glass", listOf("off" to "Off", "glass" to "Frosted glass", "gold" to "Glass, gold rim"))
                slider("Glass transparency", "dock_glass_clear", 0, 100, suffix = "%")
                slider("Glass padding (both docks)", "dock_glass_pad", 2, 20, suffix = "dp")
                note("Long-press a dock icon to change the app in it. The icon size inside each button is under Icons. Big buttons shrink to fit your screen if needed. 3 × 2 and 3 × 1 show the first 6 or 3 dock apps.")
            }
            "Dock 2" -> {
                toggle("Show second dock", "dock2_show")
                chips("Where", "dock2_place", listOf("below" to "Below main dock", "above" to "Above main dock"))
                chips("Line up", "dock2_align", listOf("spread" to "Across the bottom", "left" to "Left", "center" to "Centre", "right" to "Right"))
                chips("Arrangement", "dock2_layout", listOf("3x1" to "3 × 1", "4x1" to "4 × 1", "5x1" to "5 × 1", "6x1" to "6 × 1", "4x2" to "4 × 2"))
                slider("Button size", "dock2_size", 34, 120, suffix = "dp")
                slider("Spacing", "dock2_gap", 1, 18, suffix = "dp")
                chips("Glass panel", "dock2_glass", listOf("off" to "Off", "glass" to "Frosted glass", "gold" to "Glass, gold rim"))
                slider("Glass transparency", "dock2_glass_clear", 0, 100, suffix = "%")
                chips("Icon backgrounds", "dock2_tiles", listOf("theme" to "Same as other icons", "none" to "No background") + Buttons.STYLES.filter { it.first != "none" })
                slider("Move up", "dock2_raise", 0, 450, suffix = "dp")
                slider("Move left / right", "dock2_dx", -200, 200, suffix = "dp")
                note("Tap a + slot to add an app. Long-press an icon to change or remove it. Each dock moves on its own: moving this one never moves the main dock. When it sits below, the main dock starts just above it.")
            }
            "Screens" -> {
                val ws = act.widgetScreensRef()
                chips("Swiping up on home opens", "swipe_up", listOf("widgets" to "Widget screens", "apps" to "All apps"))
                chips("Frame for all widgets", "widget_frame", GoldFrames.STYLES)
                slider("Frame thickness", "frame_thick", 4, 18, suffix = "dp")
                note("Give one widget its own frame: press and hold it, then Frame.")
                for ((id, name) in ws.list().reversed()) {
                    label(name)
                    note(ws.describe(id))
                    buttonRow(listOf(
                        "Show" to { ws.show(id) },
                        "+ Widget" to { ws.addWidget(id) },
                        "Background" to { ws.backgroundMenu(id) },
                        "Darkness" to { ws.dimMenu(id) },
                        "Rename" to { ws.rename(id) },
                        "Move up" to { ws.move(id, 1) },
                        "Move down" to { ws.move(id, -1) },
                        "Remove" to { ws.remove(id) }
                    ))
                }
                action("+ Add a screen") { ws.addScreen() }
                note("Swipe up from home for the first screen and keep swiping up for the next. Swipe left or right on any of them for today's news or my apps. Press and hold an empty space on a screen for quick options, or a widget to resize or remove it. The top of this list is the highest screen.")
            }
            "Lock screen" -> {
                action("Set as my lock screen") { act.setLockWallpaper() }
                note(act.lockStatus())
                chips("Picture", "lock_mode", listOf("scene" to "Weather scene", "photo" to "My photo + weather", "cutout" to "Me in front of the weather"))
                action(if (WallpaperStore.hasCustom(act, LockScene.PHOTO_SLOT)) "Change my photo" else "Choose my photo") { act.pickLockPhoto() }
                if (Look.s(prefs, "lock_mode") == "cutout") action("Cut me out of the photo again") { act.redoCutout() }
                action("Town for the weather: " + Look.s(prefs, "lock_place")) { act.editLockPlace() }
                toggle("Show temperature and weather", "lock_text")
                slider("Rain and snow", "lock_strength", 30, 160, suffix = "%")
                chips("Try a look (Auto = real weather)", "lock_force", listOf("auto" to "Auto", "clear" to "Clear", "partly" to "Some cloud", "cloudy" to "Cloudy", "drizzle" to "Drizzle", "rain" to "Rain", "storm" to "Storm", "snow" to "Snow", "fog" to "Fog"))
                chips("Time of day", "lock_time", listOf("auto" to "Auto", "day" to "Day", "night" to "Night"))
                note("Everything is painted in black and your metal finish, so it always matches your theme. The cut-out happens on your phone; your photo isn't uploaded anywhere. Android puts its own clock and notifications on top.")
            }
            "Motion" -> {
                toggle("Bring the wallpaper to life", "motion_on")
                toggle("Clouds drift across the sky", "motion_clouds")
                toggle("Leaves and bushes sway", "motion_leaves")
                toggle("Gold glistens", "motion_gold")
                toggle("Light glints across widgets", "motion_shine")
                slider("Strength", "motion_strength", 10, 100, suffix = "%")
                slider("Speed", "motion_speed", 30, 250, suffix = "%")
                note(if (LivingWallpaper.SUPPORTED)
                    "Fogtone looks at your photo and only moves the sky, the leaves and the gold, so people stay still. It pauses when the screen is off. Works on the home screen and widget screens."
                else "The moving wallpaper needs Android 13 or newer, so only the widget glint works on this phone.")
            }
            "Gold buttons" -> {
                val on = GoldNavService.isEnabled(act)
                note(if (on) "Gold Back, Home and Recents buttons are on, over every app."
                else "Swap the phone's grey Back, Home and Recents buttons for brushed-gold ones, over every app.")
                if (!on) {
                    action("1. Turn on Fogtone gold buttons") {
                        try { act.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {}
                    }
                    note("In the list, tap Fogtone gold buttons and switch it on. If Android says it's a restricted setting: open Settings → Apps → Fogtone → ⋮ (top right) → Allow restricted settings, then try again.")
                }
                action("2. Hide the phone's own buttons (gesture navigation)") {
                    try { act.startActivity(android.content.Intent("android.settings.GESTURE_SETTINGS")) } catch (_: Exception) {
                        try { act.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) } catch (_: Exception) {}
                    }
                }
                note("Choose System navigation → Gesture navigation. The grey buttons disappear and only the gold ones show.")
                toggle("Show the gold buttons", "gnav_show")
                slider("Strip darkness (0 = fully see-through)", "gnav_bg", 0, 100, suffix = "%")
                slider("Button size", "gnav_size", 14, 36, suffix = "dp")
                slider("Bar height", "gnav_height", 36, 72, suffix = "dp")
                slider("How far apart", "gnav_spread", 30, 100, suffix = "%")
                slider("Raise the buttons", "gnav_lift", 0, 40, suffix = "dp")
                toggle("Gold glow", "gnav_glow")
                toggle("Step aside when the keyboard is open", "gnav_kb_hide")
                note("The strip lets taps through to the app underneath: only the three buttons take taps. Hold Home for your assistant. The gold follows your icon finish (Icons tab).")
            }
            "All apps" -> {
                toggle("Show the all apps button", "apps_btn_show")
                chips("Style", "apps_btn_style", listOf("pill" to "Black & gold pill", "glass" to "Frosted glass", "circle" to "Round icon", "text" to "Just the word"))
                action("Change the button text") { act.editAppsButtonText() }
                slider("Size", "apps_btn_size", 70, 160, suffix = "%")
                action("Put it back above the dock") { act.resetAppsButton() }
                note("Press and hold the button, then drag it anywhere on the home screen. Tap it to see all your apps.")
                toggle("Also show the old bottom label", "label_show")
            }
            "My apps" -> {
                chips("Page title font (my apps & today's news)", "apps_title_font", listOf("month" to "Same as month") + Fonts.ALL.map { it.id to it.name }, fonts = true)
                slider("Page title size", "apps_title_size", 20, 72, suffix = "sp")
                colourChips("Page title colour", "apps_title_color")
                fontChips("Section heading font", "apps_head_font")
                weightSlider("Heading boldness", "apps_head_weight", "apps_head_font")
                slider("Heading size", "apps_head_size", 12, 36, suffix = "sp")
                colourChips("Heading colour", "apps_head_color")
                fontChips("App name font", "apps_label_font")
                slider("App name size", "apps_label_size", 9, 20, suffix = "sp")
                colourChips("App name colour", "apps_label_color")
                note("The heading font is also used for + Section, Auto-sort and + Add apps.")
            }
            "Icons" -> {
                chips("Metal finish", "icon_finish", Finish.OPTIONS, icons = true)
                chips("Button", "button_style", Buttons.STYLES)
                chips("Shape", "button_shape", Buttons.SHAPES)
                slider("Icon size inside button", "icon_scale", 35, 90, suffix = "%")
            }
            "Wallpaper" -> {
                label("Home screen")
                action("Choose home photo") { act.pickWallpaper("home") }
                action("Use the default misty forest") { act.resetWallpaper("home") }
                label("News screen (swipe right)")
                action("Choose news photo") { act.pickWallpaper("news") }
                action("Same as home") { act.resetWallpaper("news") }
                label("My apps screen (swipe left)")
                action("Choose my-apps photo") { act.pickWallpaper("apps") }
                action("Same as home") { act.resetWallpaper("apps") }
                label("Look for all screens")
                chips("Colour grade", "tone_style", WallpaperStore.TONE_STYLES)
                slider("Grade strength", "tone", 0, 100, suffix = "%")
                action("Apply to lock screen & system wallpaper") { act.applySystemWallpaper() }
            }
        }
        scroll.scrollTo(0, 0)
    }

    private fun presets() {
        note("Tap a preset to change several settings at once. You can fine-tune everything in the other tabs.")
        for (p in Look.PRESETS) {
            val box = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = chipBg(false)
                setOnClickListener {
                    Look.applyPreset(prefs, p)
                    onChange(true)
                }
            }
            box.addView(TextView(act).apply {
                text = p.name
                textSize = 16f
                setTextColor(GOLD)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            box.addView(TextView(act).apply {
                text = p.about
                textSize = 13f
                setTextColor(DIM)
            })
            body.addView(box, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
        }
    }

    // ------------------------------------------------------------ widgets

    private fun label(text: String) {
        body.addView(TextView(act).apply {
            this.text = text
            textSize = 13f
            setTextColor(DIM)
            setPadding(0, dp(14), 0, dp(6))
        })
    }

    private fun note(text: String) {
        body.addView(TextView(act).apply {
            this.text = text
            textSize = 13f
            setTextColor(DIM)
            setPadding(0, dp(10), 0, dp(2))
        })
    }

    private fun fontChips(title: String, key: String) {
        chips(title, key, Fonts.ALL.map { it.id to it.name }, fonts = true)
    }

    private fun colourChips(title: String, key: String) {
        chips(title, key, TextColors.OPTIONS)
    }

    private fun chips(
        title: String,
        key: String,
        options: List<Pair<String, String>>,
        fonts: Boolean = false,
        icons: Boolean = false
    ) {
        label(title)
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        val views = ArrayList<Pair<String, TextView>>()
        val current = Look.s(prefs, key)
        for ((id, name) in options) {
            val tv = chipView(name, if (fonts) Fonts.get(act, id, 400) else null)
            if (fonts) tv.textSize = 17f
            styleChip(tv, id == current)
            tv.setOnClickListener {
                prefs.edit().putString(key, id).apply()
                views.forEach { (vid, v) -> styleChip(v, vid == id) }
                onChange(icons)
                // Weight slider depends on the font; refresh the tab so it updates.
                if (fonts) showTabKeepingScroll()
            }
            row.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
            views.add(id to tv)
        }
        val hs = HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
        body.addView(hs)
        // Bring the selected chip into view.
        val sel = views.firstOrNull { it.first == current }?.second
        if (sel != null) hs.post { hs.scrollTo(maxOf(0, sel.left - dp(40)), 0) }
    }

    /** Redraws the open tab (e.g. after a screen is added or renamed). */
    fun refresh() = showTabKeepingScroll()

    private fun buttonRow(items: List<Pair<String, () -> Unit>>) {
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
        for ((t, f) in items) {
            val tv = chipView(t, null)
            styleChip(tv, false)
            tv.setOnClickListener { f() }
            row.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        }
        body.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(row) })
    }

    private fun showTabKeepingScroll() {
        val y = scroll.scrollY
        showTab(currentTab)
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun weightSlider(title: String, key: String, fontKey: String) {
        val f = Fonts.option(Look.s(prefs, fontKey))
        if (!f.hasWeights) {
            label("$title: this font has one fixed weight")
            return
        }
        slider(title, key, 100, 900, step = 100) { "${Fonts.weightName(it)} ($it)" }
    }

    private fun slider(
        title: String,
        key: String,
        lo: Int,
        hi: Int,
        step: Int = 1,
        suffix: String = "",
        format: ((Int) -> String)? = null
    ) {
        val fmt: (Int) -> String = format ?: { "$it$suffix" }
        val start = Look.i(prefs, key)
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, 0)
        }
        head.addView(TextView(act).apply {
            text = title
            textSize = 13f
            setTextColor(DIM)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        val value = TextView(act).apply {
            text = fmt(start)
            textSize = 13f
            setTextColor(GOLD)
        }
        head.addView(value)
        body.addView(head)

        val bar = SeekBar(act)
        bar.max = (hi - lo) / step
        bar.progress = ((start - lo) / step).coerceIn(0, bar.max)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val v = lo + progress * step
                value.text = fmt(v)
                prefs.edit().putInt(key, v).apply()
                onChange(false)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        body.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
    }

    private fun toggle(title: String, key: String) {
        val sw = Switch(act).apply {
            text = title
            textSize = 14f
            setTextColor(CREAM)
            isChecked = Look.b(prefs, key)
            setPadding(0, dp(12), 0, dp(4))
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(key, checked).apply()
                onChange(false)
            }
        }
        body.addView(sw, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun action(title: String, onClick: () -> Unit) {
        val tv = TextView(act).apply {
            text = title
            textSize = 15f
            setTextColor(GOLD)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(13), dp(16), dp(13))
            background = chipBg(false)
            setOnClickListener { onClick() }
        }
        body.addView(tv, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
    }

    private fun headerButton(text: String, onClick: () -> Unit): TextView = TextView(act).apply {
        this.text = text
        textSize = 15f
        setTextColor(GOLD)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setOnClickListener { onClick() }
    }

    private fun chipView(text: String, tf: Typeface?): TextView = TextView(act).apply {
        this.text = text
        textSize = 14f
        isSingleLine = true
        if (tf != null) typeface = tf
        setPadding(dp(14), dp(8), dp(14), dp(8))
        setTextColor(CREAM)
        background = chipBg(false)
    }

    private fun styleChip(tv: TextView, selected: Boolean) {
        tv.background = chipBg(selected)
        tv.setTextColor(if (selected) GOLD else CREAM)
    }

    private fun chipBg(selected: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(18).toFloat()
        setColor(if (selected) 0xFF3A2F1C.toInt() else 0x14FFFFFF)
        setStroke(dp(1), if (selected) GOLD else 0x33FFFFFF)
    }

    private fun dp(v: Int): Int = (v * act.resources.displayMetrics.density).roundToInt()
}
