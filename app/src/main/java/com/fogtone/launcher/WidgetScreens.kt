package com.fogtone.launcher

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.appwidget.AppWidgetHost
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.ColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Widget screens stacked above home, moved like pages: drag up from home and the home screen
 * slides up with your finger as the first widget screen rises in. Keep swiping up for the next
 * one, down to go back. Swipe sideways on any of them for today's news or my apps.
 *
 * Position is one number, [offset]: 0 = home, 1 × height = first widget screen, and so on.
 */
@SuppressLint("ViewConstructor")
class WidgetScreens(
    private val act: HomeActivity,
    private val prefs: SharedPreferences,
    private val host: AppWidgetHost,
    private val pager: PagerLayout,
    /** The corner screen: one screen that slides in diagonally from the top right of home. */
    val corner: Boolean = false
) : FrameLayout(act) {

    companion object {
        private const val GOLD = 0xFFF3D4A4.toInt()
        private const val CREAM = 0xFFF3E6CF.toInt()
        val BACKGROUNDS = listOf("home" to "Same as home", "blur" to "Blurred home", "photo" to "Your own photo", "black" to "Plain black")
        val DIMS = listOf(0 to "None", 1 to "Light", 2 to "Medium", 3 to "Strong")
    }

    private inner class Page(val id: String) {
        val root = FrameLayout(act)
        /** Background (photo + shade). It doesn't slide: it fades in over home, like the side pages. */
        val bgHolder = FrameLayout(act)
        val bgWrap = FrameLayout(act)
        val bg = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val living = LivingWallpaper(bg, bgWrap, prefs)
        val shade = View(act)
        val rings = RippleOverlay(act)
        val water = WaterRipple(bg)
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; overScrollMode = OVER_SCROLL_NEVER }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        val hint = TextView(act)
        val dots = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        val area = WidgetArea(act, prefs, host, "widgets_w_$id", null)
        /** App icons placed anywhere on this screen. */
        val icons = ScreenIcons(act, prefs, if (corner) "corner" else "w_$id")
    }

    private val pages = ArrayList<Page>()
    private var tone: ColorFilter? = null
    private var homeBmp: Bitmap? = null
    private var insetTop = 0
    private var insetBottom = 0
    private val slop = ViewConfiguration.get(act).scaledTouchSlop
    private var anim: ValueAnimator? = null

    /** 0 = home, h = first widget screen, 2h = second… */
    var offset = 0f
        private set
    val isOpen get() = offset > 0.5f

    /** Called whenever the position changes, so home can slide up in step. */
    var onOffset: ((Float, Int) -> Unit)? = null
    /** Called when screens are added, removed, renamed or re-ordered. */
    var onListChanged: (() -> Unit)? = null

    init {
        visibility = View.GONE
        isClickable = true
        clipChildren = true
        build()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
    private val h: Int get() = if (height > 0) height else resources.displayMetrics.heightPixels
    private val w: Int get() = if (width > 0) width else resources.displayMetrics.widthPixels

    // ------------------------------------------------------------ saved list

    private fun ids(): MutableList<String> {
        if (corner) return mutableListOf("corner")
        val l = (prefs.getString("wscreens", "") ?: "").split(",").filter { it.isNotBlank() }.toMutableList()
        if (l.isEmpty()) {
            l.add("1")
            prefs.edit().putString("wscreens", "1").apply()
        }
        return l
    }

    private fun saveIds(l: List<String>) = prefs.edit().putString("wscreens", l.joinToString(",")).apply()

    fun name(id: String): String {
        if (corner) return prefs.getString("wscr_name_$id", null) ?: "Corner screen"
        val i = ids().indexOf(id)
        return prefs.getString("wscr_name_$id", null) ?: if (i <= 0) "Screen 1" else "Screen ${i + 1}"
    }

    /** (id, name) from the one nearest home upwards. */
    fun list(): List<Pair<String, String>> = ids().map { it to name(it) }

    fun describe(id: String): String {
        val m = prefs.getString("wscr_bg_$id", "blur")
        val n = pages.firstOrNull { it.id == id }?.area?.count ?: 0
        return (BACKGROUNDS.firstOrNull { it.first == m }?.second ?: "") + " · " + (if (n == 1) "1 widget" else "$n widgets")
    }

    val areas: List<WidgetArea> get() = pages.map { it.area }

    // ------------------------------------------------------------ building

    private fun build() {
        for (p in pages) p.living.stop()
        removeAllViews()
        pages.clear()
        for (id in ids()) {
            val p = Page(id)
            p.bgWrap.addView(p.bg, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            p.bgHolder.addView(p.bgWrap, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            p.bgHolder.addView(p.shade, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            p.root.addView(p.rings, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            p.scroll.addView(p.col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            p.root.addView(p.scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            p.root.addView(p.dots, LayoutParams(dp(14), LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(4) })

            p.col.addView(p.area.stack, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            // Only shown while a screen is empty.
            p.hint.apply {
                text = "+  Add a widget"
                textSize = 15f
                setTextColor(GOLD)
                gravity = Gravity.CENTER
                setPadding(dp(18), dp(22), dp(18), dp(22))
                background = GradientDrawable().apply {
                    cornerRadius = dp(22).toFloat()
                    setColor(0x33000000)
                    setStroke(dp(1), 0x66F3D4A4, dp(6).toFloat(), dp(5).toFloat())
                }
                setOnClickListener { p.area.pick() }
            }
            p.col.addView(p.hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            p.area.onChanged = {
                p.hint.visibility = if (p.area.count == 0) View.VISIBLE else View.GONE
                onListChanged?.invoke()
            }
            p.area.freeLayer = p.root
            p.area.rebuild()
            p.root.addView(p.icons, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            p.icons.render()
            pages.add(p)
        }
        // All backgrounds first (lowest screen at the bottom), then the sliding content on top.
        for (p in pages) addView(p.bgHolder, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        for (p in pages) addView(p.root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pages.forEachIndexed { i, p -> decorate(p, i) }
        applyInsets()
        applyBackgrounds()
        setOffset(offset)
    }

    private fun decorate(p: Page, i: Int) {
        val n = pages.size
        p.dots.removeAllViews()
        if (n > 1) for (k in n - 1 downTo 0) {
            // Top dot = highest screen, matching the direction you swipe.
            p.dots.addView(View(act).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (k == i) GOLD else 0x66FFFFFF) }
            }, LinearLayout.LayoutParams(dp(6), dp(6)).apply { topMargin = dp(4); bottomMargin = dp(4) })
        }
    }

    // ------------------------------------------------------------ look

    fun setInsets(top: Int, bottom: Int) {
        insetTop = top; insetBottom = bottom
        applyInsets()
    }

    private fun applyInsets() {
        for (p in pages) p.col.setPadding(dp(16), insetTop + dp(24), dp(22), insetBottom + dp(24))
    }

    fun applyLook(toneFilter: ColorFilter?) {
        tone = toneFilter
        val c = when (Look.s(prefs, "icon_finish")) {
            "silver" -> 0xFFE6E8EB.toInt()
            "rose" -> 0xFFF1C4B2.toInt()
            else -> 0xFFF3D4A4.toInt()
        }
        for (p in pages) p.rings.color = c
        applyBackgrounds()
    }

    fun setHomeWallpaper(bmp: Bitmap?) {
        homeBmp = bmp
        applyBackgrounds()
    }

    fun applyBackgrounds() {
        for (p in pages) {
            val m = prefs.getString("wscr_bg_${p.id}", "blur") ?: "blur"
            val photo = if (m == "photo") WallpaperStore.loadSlot(act, "wscr_${p.id}") else null
            when {
                m == "black" -> p.bg.setImageDrawable(null)
                photo != null -> p.bg.setImageBitmap(photo)
                else -> p.bg.setImageBitmap(homeBmp)
            }
            p.bgHolder.setBackgroundColor(0xFF000000.toInt())
            p.bg.colorFilter = tone
            if (Build.VERSION.SDK_INT >= 31) {
                p.bg.setRenderEffect(if (m == "blur") RenderEffect.createBlurEffect(dp(28).toFloat(), dp(28).toFloat(), Shader.TileMode.CLAMP) else null)
            }
            val dim = prefs.getInt("wscr_dim_${p.id}", if (m == "blur") 2 else 1)
            val a = when (dim) { 0 -> 0x00; 1 -> 0x40; 2 -> 0x80; else -> 0xB8 }
            p.living.invalidateMask()
            p.shade.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf((a shl 24) or 0x0B0907, ((a * 0.7f).toInt() shl 24) or 0x0B0907, (minOf(255, a + 0x30) shl 24) or 0x0B0907))
        }
    }

    // ------------------------------------------------------------ position

    private fun setOffset(o: Float) {
        offset = o.coerceIn(0f, pages.size * h.toFloat())
        visibility = if (offset > 0.5f) View.VISIBLE else View.GONE
        pages.forEachIndexed { i, p ->
            if (corner) {
                // Comes in from the top right, heading to the bottom left.
                val k = 1f - offset / h
                p.root.translationY = -k * h
                p.root.translationX = k * w
            } else p.root.translationY = (i + 1) * h - offset
            // Fades in as you swipe towards it; hidden once the screen above has fully faded in.
            val a = ((offset - i * h) / h).coerceIn(0f, 1f)
            val above = if (i + 1 < pages.size) ((offset - (i + 1) * h) / h).coerceIn(0f, 1f) else 0f
            p.bgHolder.alpha = a
            p.bgHolder.visibility = if (a > 0f && above < 1f) View.VISIBLE else View.INVISIBLE
        }
        if (offset <= 0.5f) translationX = 0f
        updateMotion()
        onOffset?.invoke(offset, h)
    }

    private var motionAllowed = false

    /** Only screens that are on show animate; everything pauses when Fogtone is in the background. */
    fun setMotionAllowed(on: Boolean) {
        motionAllowed = on
        updateMotion()
    }

    fun rebuildWidgets() = pages.forEach { it.area.rebuild() }

    fun updateMotion() {
        pages.forEach { p ->
            val showing = motionAllowed && visibility == View.VISIBLE && p.bgHolder.visibility == View.VISIBLE
            if (showing) p.living.start() else p.living.stop()
        }
    }

    private fun animateTo(page: Int) {
        val target = page.coerceIn(0, pages.size) * h.toFloat()
        anim?.cancel()
        if (abs(target - offset) < 1f) { setOffset(target); return }
        if (page >= 1 && offset < target) pages[page - 1].scroll.scrollTo(0, 0)
        anim = ValueAnimator.ofFloat(offset, target).apply {
            duration = 300
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { setOffset(it.animatedValue as Float) }
            start()
        }
    }

    private var dragStart = 0f

    /** Called by home when the finger starts moving up on the home screen. */
    fun beginDrag() {
        anim?.cancel()
        dragStart = offset
        pages.firstOrNull()?.scroll?.scrollTo(0, 0)
    }

    /** dyUp: how far the finger has moved up since the drag began (px). */
    fun dragTo(dyUp: Float) = setOffset(dragStart + dyUp)

    /** vy: finger speed in px/s, negative = moving up. */
    fun release(vy: Float) {
        val cur = offset / h
        val page = when {
            vy < -800f -> floor(cur).toInt() + 1
            vy > 800f -> ceil(cur).toInt() - 1
            else -> cur.roundToInt()
        }
        animateTo(page)
    }

    fun openFirst() = animateTo(1)

    // ── app icons on these screens
    val pageCount get() = pages.size
    fun currentIndex(): Int = (offset / h).roundToInt() - 1
    fun showIndex(i: Int) = animateTo(i + 1)
    fun currentIcons(): ScreenIcons? = currentPage()?.icons
    fun iconsAt(i: Int): ScreenIcons? = pages.getOrNull(i)?.icons
    val iconLayers: List<ScreenIcons> get() = pages.map { it.icons }
    fun renderIcons() = pages.forEach { it.icons.render() }
    fun isAnimating() = anim?.isRunning == true

    /** Corner screen: v = finger speed in the opening direction (px/s). */
    fun releaseOpen(v: Float) {
        val cur = offset / h
        animateTo(when { v > 800f -> 1; v < -800f -> 0; else -> cur.roundToInt() })
    }

    fun close(animate: Boolean = true) {
        if (animate) animateTo(0) else { anim?.cancel(); setOffset(0f) }
    }

    fun show(id: String) {
        val i = ids().indexOf(id)
        if (i >= 0) animateTo(i + 1)
    }

    fun handleBack(): Boolean {
        if (!isOpen) return false
        animateTo((offset / h).roundToInt() - 1)
        return true
    }

    // ------------------------------------------------------------ touch

    private enum class Mode { NONE, VERT, HORZ, SHADE }
    private var mode = Mode.NONE
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var velocity: VelocityTracker? = null
    private var pressX = 0f
    private var pressY = 0f
    private val longPress = Runnable {
        if (mode == Mode.NONE) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            quickMenu()
        }
    }

    /** Same touch effects as home: gold rings, water ripple and a light tap. */
    private fun touchFeedback(x: Float, y: Float) {
        val p = currentPage() ?: return
        if (Look.b(prefs, "touch_ripple")) p.rings.ripple(x, y)
        // The water effect would replace the blur, so it's only used on sharp backgrounds.
        val m = prefs.getString("wscr_bg_${p.id}", "blur")
        if (Look.b(prefs, "touch_water") && m != "blur" && m != "black") p.water.ripple(x, y)
        if (Look.b(prefs, "touch_haptic")) {
            performHapticFeedback(if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.KEYBOARD_TAP else HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    private fun currentPage(): Page? = pages.getOrNull((offset / h).roundToInt() - 1)

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val vt = velocity ?: VelocityTracker.obtain().also { velocity = it }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                vt.clear()
                pressX = ev.rawX; pressY = ev.rawY
                val onWidget = currentPage()?.area?.isOnWidget(ev.rawX, ev.rawY) == true
                if (!onWidget) {
                    touchFeedback(ev.x, ev.y)
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            MotionEvent.ACTION_MOVE -> if (abs(ev.rawX - pressX) > slop || abs(ev.rawY - pressY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        vt.addMovement(ev)
        return super.dispatchTouchEvent(ev)
    }

    /** Once the finger has moved far enough, decides whether this is a page swipe. */
    private fun detect(ev: MotionEvent): Boolean {
        val dx = ev.x - downX
        val dy = ev.y - downY
        if (corner && abs(dy) > slop * 1.5f && abs(dy) > abs(dx)) {
            val sc = currentPage()?.scroll
            if (dy < 0 && (sc == null || !sc.canScrollVertically(1))) {
                // Swipe up: back to home.
                mode = Mode.VERT; anim?.cancel(); dragStart = offset; downY = ev.y
                return true
            }
            if (dy > 0 && (sc == null || !sc.canScrollVertically(-1))) {
                // Swipe down: the phone's quick menu, as on home.
                mode = Mode.SHADE
                act.pullDownShade()
                return true
            }
            return false
        }
        if (abs(dy) > slop * 1.5f && abs(dy) > abs(dx)) {
            val sc = currentPage()?.scroll
            if (sc == null || (dy < 0 && !sc.canScrollVertically(1)) || (dy > 0 && !sc.canScrollVertically(-1))) {
                mode = Mode.VERT
                anim?.cancel()
                dragStart = offset
                downY = ev.y
                return true
            }
        } else if (abs(dx) > slop * 1.5f && abs(dx) > abs(dy) * 1.3f) {
            mode = Mode.HORZ
            lastX = ev.x
            return true
        }
        return false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; mode = Mode.NONE
                if (anim?.isRunning == true) { anim?.cancel(); mode = Mode.VERT; dragStart = offset; return true }
            }
            MotionEvent.ACTION_MOVE -> if (mode == Mode.NONE) return detect(ev)
        }
        return mode != Mode.NONE
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (mode != Mode.VERT) { downX = ev.x; downY = ev.y; mode = Mode.NONE } }
            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.NONE) detect(ev)
                when (mode) {
                    Mode.VERT -> setOffset(if (corner) dragStart + (ev.y - downY) * 1.2f else dragStart - (ev.y - downY))
                    Mode.HORZ -> { pager.dragBy(lastX - ev.x); lastX = ev.x }
                    Mode.NONE, Mode.SHADE -> {}
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val vt = velocity
                vt?.computeCurrentVelocity(1000)
                when (mode) {
                    Mode.VERT -> if (corner) releaseOpen(-(vt?.yVelocity ?: 0f) * -1f) else release(vt?.yVelocity ?: 0f)
                    Mode.HORZ -> pager.release(vt?.xVelocity ?: 0f)
                    Mode.NONE, Mode.SHADE -> {}
                }
                mode = Mode.NONE
            }
        }
        return true
    }

    private fun quickMenu() {
        val p = currentPage() ?: return
        if (corner) {
            act.dialog().setTitle(name(p.id))
                .setItems(arrayOf("Add a widget", "Background…", "Darken the background…", "Rename…")) { _, w ->
                    when (w) {
                        0 -> p.area.pick()
                        1 -> backgroundMenu(p.id)
                        2 -> dimMenu(p.id)
                        3 -> rename(p.id)
                    }
                }.show()
            return
        }
        val items = arrayOf("Add a widget", "Screen settings…", "Add a new screen")
        act.dialog().setTitle(name(p.id))
            .setItems(items) { _, w ->
                when (w) {
                    0 -> p.area.pick()
                    1 -> act.openCustomise("Screens")
                    2 -> addScreen()
                }
            }.show()
    }

    // ------------------------------------------------------------ settings (Customise → Screens)

    private fun page(id: String) = pages.firstOrNull { it.id == id }

    fun addWidget(id: String) {
        val p = page(id) ?: return
        show(id)
        p.area.pick()
    }

    fun backgroundMenu(id: String) {
        val cur = prefs.getString("wscr_bg_$id", "blur")
        act.dialog().setTitle("Background for ${name(id)}")
            .setSingleChoiceItems(BACKGROUNDS.map { it.second }.toTypedArray(), BACKGROUNDS.indexOfFirst { it.first == cur }) { d, w ->
                d.dismiss()
                val m = BACKGROUNDS[w].first
                prefs.edit().putString("wscr_bg_$id", m).apply()
                if (m == "photo") act.pickWallpaper("wscr_$id") else applyBackgrounds()
                onListChanged?.invoke()
            }.show()
    }

    fun dimMenu(id: String) {
        val m = prefs.getString("wscr_bg_$id", "blur")
        val cur = prefs.getInt("wscr_dim_$id", if (m == "blur") 2 else 1)
        act.dialog().setTitle("Darken the background")
            .setSingleChoiceItems(DIMS.map { it.second }.toTypedArray(), cur) { d, w ->
                d.dismiss()
                prefs.edit().putInt("wscr_dim_$id", DIMS[w].first).apply()
                applyBackgrounds()
            }.show()
    }

    fun rename(id: String) {
        val input = EditText(act).apply {
            setText(name(id))
            setSelection(text.length)
            setTextColor(CREAM)
        }
        act.dialog().setTitle("Screen name")
            .setView(FrameLayout(act).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(input) })
            .setPositiveButton("Save") { _, _ ->
                val t = input.text.toString().trim()
                prefs.edit().apply { if (t.isEmpty()) remove("wscr_name_$id") else putString("wscr_name_$id", t) }.apply()
                onListChanged?.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun addScreen() {
        val l = ids()
        l.add(java.lang.Long.toString(System.currentTimeMillis(), 36))
        saveIds(l)
        build()
        onListChanged?.invoke()
        act.toastText("Screen added at the top: keep swiping up to reach it")
    }

    fun move(id: String, d: Int) {
        val l = ids()
        val i = l.indexOf(id)
        val j = i + d
        if (i < 0 || j < 0 || j >= l.size) return
        l.add(j, l.removeAt(i))
        saveIds(l)
        build()
        onListChanged?.invoke()
    }

    fun remove(id: String) {
        act.dialog().setTitle("Remove ${name(id)}?")
            .setMessage(if (pages.size == 1) "Its widgets will be removed. Swiping up will show a fresh, empty screen." else "Its widgets will be removed too. Your apps aren't affected.")
            .setPositiveButton("Remove") { _, _ ->
                page(id)?.area?.removeAll()
                WallpaperStore.clear(act, "wscr_$id")
                prefs.edit().remove("wscr_name_$id").remove("wscr_bg_$id").remove("wscr_dim_$id").apply()
                saveIds(ids().filter { it != id })
                build()
                onListChanged?.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
