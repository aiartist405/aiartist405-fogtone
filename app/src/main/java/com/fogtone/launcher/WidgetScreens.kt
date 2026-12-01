package com.fogtone.launcher

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHost
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.ColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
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
import kotlin.math.roundToInt

/**
 * Widget screens stacked above home. Swipe up from home for the first one, keep swiping up for
 * the next, swipe down to go back. Each screen has its own widgets, name and background.
 */
@SuppressLint("ViewConstructor")
class WidgetScreens(
    private val act: HomeActivity,
    private val prefs: SharedPreferences,
    private val host: AppWidgetHost
) : FrameLayout(act) {

    companion object {
        private const val GOLD = 0xFFF3D4A4.toInt()
        private const val CREAM = 0xFFF3E6CF.toInt()
        private const val DIM = 0x99F3E6CF.toInt()
        val BACKGROUNDS = listOf("home" to "Same as home", "blur" to "Blurred home", "photo" to "Choose a photo…", "black" to "Plain black")
        val DIMS = listOf(0 to "None", 1 to "Light", 2 to "Medium", 3 to "Strong")
    }

    private inner class Page(val id: String) {
        val root = FrameLayout(act)
        val bg = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val shade = View(act)
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; overScrollMode = OVER_SCROLL_NEVER }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        val title = TextView(act).apply { includeFontPadding = false; maxLines = 1 }
        val hint = TextView(act)
        val nav = TextView(act)
        val dots = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        val area = WidgetArea(act, prefs, host, "widgets_w_$id", null)
    }

    private val pages = ArrayList<Page>()
    var current = -1
        private set
    val isOpen get() = current >= 0
    private var titleFont: Typeface = Typeface.SERIF
    private var tone: ColorFilter? = null
    private var homeBmp: Bitmap? = null
    private var insetTop = 0
    private var insetBottom = 0
    private val slop = ViewConfiguration.get(act).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var handled = false
    private var animating = false

    /** Told when screens open or close (for the status bar). */
    var onOpenChanged: ((Boolean) -> Unit)? = null

    init {
        visibility = View.GONE
        isClickable = true
        elevation = dp(10).toFloat()
        setBackgroundColor(0xFF000000.toInt())
        build()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    // ------------------------------------------------------------ saved list

    private fun ids(): MutableList<String> {
        val l = (prefs.getString("wscreens", "") ?: "").split(",").filter { it.isNotBlank() }.toMutableList()
        if (l.isEmpty()) {
            l.add("1")
            prefs.edit().putString("wscreens", "1").apply()
        }
        return l
    }

    private fun saveIds(l: List<String>) = prefs.edit().putString("wscreens", l.joinToString(",")).apply()

    private fun name(id: String, i: Int) = prefs.getString("wscr_name_$id", null) ?: if (i == 0) "widgets" else "widgets ${i + 1}"

    val areas: List<WidgetArea> get() = pages.map { it.area }

    // ------------------------------------------------------------ building

    private fun build() {
        removeAllViews()
        pages.clear()
        val list = ids()
        list.forEachIndexed { i, id ->
            val p = Page(id)
            p.root.addView(p.bg, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            p.root.addView(p.shade, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            p.scroll.addView(p.col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            p.root.addView(p.scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            p.root.addView(p.dots, LayoutParams(dp(14), LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(4) })

            // Header: name + menu
            val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            p.title.text = name(id, i)
            p.title.setOnClickListener { rename(p) }
            head.addView(p.title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            head.addView(pill("⋯") { menu(p) })
            p.col.addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
            p.nav.textSize = 11f
            p.nav.setTextColor(DIM)
            p.nav.setPadding(dp(4), 0, 0, dp(14))
            p.col.addView(p.nav)

            // Widgets
            p.col.addView(p.area.stack, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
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
            p.col.addView(p.hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

            // Spacer, then the tool row at the bottom
            p.col.addView(View(act), LinearLayout.LayoutParams(1, 0, 1f))
            val tools = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            tools.addView(pill("+ Widget") { p.area.pick() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            tools.addView(pill("Background") { backgroundMenu(p) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8); marginEnd = dp(8) })
            tools.addView(pill("+ Screen") { addScreen() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            p.col.addView(tools, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })

            p.area.onChanged = { p.hint.visibility = if (p.area.count == 0) View.VISIBLE else View.GONE }
            p.area.rebuild()
            p.root.visibility = View.GONE
            addView(p.root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            pages.add(p)
        }
        pages.forEachIndexed { i, p -> decorate(p, i) }
        applyInsets()
        applyLookAll()
        applyBackgrounds()
        if (current >= pages.size) current = pages.size - 1
        if (current >= 0) pages[current].root.visibility = View.VISIBLE
    }

    private fun decorate(p: Page, i: Int) {
        val n = pages.size
        p.nav.text = when {
            n == 1 -> "Swipe down for home"
            i == n - 1 -> "Swipe down for ${name(pages[i - 1].id, i - 1)}"
            else -> "Swipe up for ${name(pages[i + 1].id, i + 1)}  ·  down to go back"
        }
        p.dots.removeAllViews()
        if (n > 1) for (k in n - 1 downTo 0) {
            // Top dot = highest screen, so the dots match the direction you swipe.
            p.dots.addView(View(act).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (k == i) GOLD else 0x66FFFFFF) }
            }, LinearLayout.LayoutParams(dp(6), dp(6)).apply { topMargin = dp(4); bottomMargin = dp(4) })
        }
    }

    private fun pill(t: String, onClick: () -> Unit) = TextView(act).apply {
        text = t
        textSize = 14f
        setTextColor(GOLD)
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(16), dp(11), dp(16), dp(11))
        background = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(0x99100E0C.toInt())
            setStroke(dp(1), 0x77F3D4A4)
        }
        setOnClickListener { onClick() }
    }

    // ------------------------------------------------------------ look

    fun setInsets(top: Int, bottom: Int) {
        insetTop = top; insetBottom = bottom
        applyInsets()
    }

    private fun applyInsets() {
        for (p in pages) p.col.setPadding(dp(16), insetTop + dp(26), dp(22), insetBottom + dp(22))
    }

    fun applyLook(monthFont: Typeface, toneFilter: ColorFilter?) {
        titleFont = pageTitleFont(act, prefs, monthFont)
        tone = toneFilter
        applyLookAll()
        applyBackgrounds()
    }

    private fun applyLookAll() {
        for (p in pages) {
            p.title.typeface = titleFont
            p.title.textSize = Look.i(prefs, "apps_title_size").toFloat()
            paintText(p.title, Look.s(prefs, "apps_title_color"))
        }
    }

    fun setHomeWallpaper(bmp: Bitmap?) {
        homeBmp = bmp
        applyBackgrounds()
    }

    /** Re-reads every screen's background (after a new photo is chosen). */
    fun applyBackgrounds() {
        for (p in pages) {
            val mode = prefs.getString("wscr_bg_${p.id}", "blur") ?: "blur"
            val photo = if (mode == "photo") WallpaperStore.loadSlot(act, "wscr_${p.id}") else null
            when {
                mode == "black" -> p.bg.setImageDrawable(null)
                photo != null -> p.bg.setImageBitmap(photo)
                else -> p.bg.setImageBitmap(homeBmp)
            }
            p.bg.colorFilter = tone
            if (Build.VERSION.SDK_INT >= 31) {
                p.bg.setRenderEffect(if (mode == "blur") RenderEffect.createBlurEffect(dp(28).toFloat(), dp(28).toFloat(), Shader.TileMode.CLAMP) else null)
            }
            val dim = prefs.getInt("wscr_dim_${p.id}", if (mode == "blur") 2 else 1)
            val a = when (dim) { 0 -> 0x00; 1 -> 0x40; 2 -> 0x80; else -> 0xB8 }
            p.shade.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf((a shl 24) or 0x0B0907, ((a * 0.7f).toInt() shl 24) or 0x0B0907, (minOf(255, a + 0x30) shl 24) or 0x0B0907))
        }
    }

    // ------------------------------------------------------------ moving between screens

    fun open() {
        if (pages.isEmpty() || animating) return
        current = 0
        visibility = View.VISIBLE
        pages.forEachIndexed { i, p -> p.root.visibility = if (i == 0) View.VISIBLE else View.GONE; p.root.translationY = 0f; p.root.alpha = 1f }
        pages[0].scroll.scrollTo(0, 0)
        translationY = height.toFloat().takeIf { it > 0 } ?: resources.displayMetrics.heightPixels.toFloat()
        animating = true
        animate().cancel()
        animate().translationY(0f).setDuration(300).setInterpolator(DecelerateInterpolator(2f)).withEndAction { animating = false }.start()
        onOpenChanged?.invoke(true)
    }

    fun close(animate: Boolean = true) {
        if (!isOpen) return
        current = -1
        onOpenChanged?.invoke(false)
        animate().cancel()
        if (!animate) { visibility = View.GONE; translationY = 0f; animating = false; return }
        animating = true
        animate().translationY(height.toFloat()).setDuration(240).setInterpolator(DecelerateInterpolator())
            .withEndAction { visibility = View.GONE; translationY = 0f; animating = false }.start()
    }

    private fun go(to: Int) {
        if (animating || to == current) return
        if (to < 0) { close(); return }
        if (to >= pages.size) return
        val from = pages[current]
        val next = pages[to]
        val up = to > current
        val h = height.toFloat()
        next.root.visibility = View.VISIBLE
        next.scroll.scrollTo(0, if (up) 0 else next.scroll.getChildAt(0).height)
        next.root.translationY = if (up) h else -h * 0.35f
        next.root.alpha = if (up) 1f else 0.4f
        next.root.bringToFront()
        if (!up) { from.root.bringToFront() }
        animating = true
        from.root.animate().translationY(if (up) -h * 0.35f else h).alpha(if (up) 0.4f else 1f).setDuration(280)
            .setInterpolator(DecelerateInterpolator(2f)).start()
        next.root.animate().translationY(0f).alpha(1f).setDuration(280).setInterpolator(DecelerateInterpolator(2f))
            .withEndAction {
                from.root.visibility = View.GONE
                from.root.translationY = 0f
                from.root.alpha = 1f
                animating = false
            }.start()
        current = to
    }

    fun handleBack(): Boolean {
        if (!isOpen) return false
        go(current - 1)
        return true
    }

    /** Swipe up past the bottom for the next screen; swipe down past the top to go back. */
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!isOpen) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; handled = false }
            MotionEvent.ACTION_MOVE -> {
                if (handled || animating) return handled
                val dy = ev.y - downY
                val dx = ev.x - downX
                if (abs(dy) > dp(64) && abs(dy) > abs(dx) * 1.5f) {
                    val sc = pages[current].scroll
                    if (dy < 0 && !sc.canScrollVertically(1) && current < pages.size - 1) {
                        handled = true; go(current + 1); return true
                    }
                    if (dy > 0 && !sc.canScrollVertically(-1)) {
                        handled = true; go(current - 1); return true
                    }
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean = true

    // ------------------------------------------------------------ menus

    private fun menu(p: Page) {
        val i = pages.indexOf(p)
        val items = mutableListOf("Add a widget", "Background", "Darkness", "Rename", "Add a new screen")
        if (i > 0) items.add("Move down (closer to home)")
        if (i < pages.size - 1) items.add("Move up")
        items.add("Remove this screen")
        act.dialog().setTitle(name(p.id, i))
            .setItems(items.toTypedArray()) { _, w ->
                when (items[w]) {
                    "Add a widget" -> p.area.pick()
                    "Background" -> backgroundMenu(p)
                    "Darkness" -> dimMenu(p)
                    "Rename" -> rename(p)
                    "Add a new screen" -> addScreen()
                    "Move down (closer to home)" -> move(p, -1)
                    "Move up" -> move(p, 1)
                    "Remove this screen" -> remove(p)
                }
            }.show()
    }

    private fun backgroundMenu(p: Page) {
        val cur = prefs.getString("wscr_bg_${p.id}", "blur")
        act.dialog().setTitle("Background")
            .setSingleChoiceItems(BACKGROUNDS.map { it.second }.toTypedArray(), BACKGROUNDS.indexOfFirst { it.first == cur }) { d, w ->
                d.dismiss()
                val mode = BACKGROUNDS[w].first
                prefs.edit().putString("wscr_bg_${p.id}", mode).apply()
                if (mode == "photo") act.pickWallpaper("wscr_${p.id}") else applyBackgrounds()
            }.show()
    }

    private fun dimMenu(p: Page) {
        val mode = prefs.getString("wscr_bg_${p.id}", "blur")
        val cur = prefs.getInt("wscr_dim_${p.id}", if (mode == "blur") 2 else 1)
        act.dialog().setTitle("Darken the background")
            .setSingleChoiceItems(DIMS.map { it.second }.toTypedArray(), cur) { d, w ->
                d.dismiss()
                prefs.edit().putInt("wscr_dim_${p.id}", DIMS[w].first).apply()
                applyBackgrounds()
            }.show()
    }

    private fun rename(p: Page) {
        val i = pages.indexOf(p)
        val input = EditText(act).apply {
            setText(name(p.id, i))
            setSelection(text.length)
            setTextColor(CREAM)
        }
        act.dialog().setTitle("Screen name")
            .setView(FrameLayout(act).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(input) })
            .setPositiveButton("Save") { _, _ ->
                val t = input.text.toString().trim()
                prefs.edit().apply { if (t.isEmpty()) remove("wscr_name_${p.id}") else putString("wscr_name_${p.id}", t) }.apply()
                p.title.text = name(p.id, i)
                pages.forEachIndexed { k, q -> decorate(q, k) }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun addScreen() {
        val l = ids()
        val id = java.lang.Long.toString(System.currentTimeMillis(), 36)
        l.add(id)
        saveIds(l)
        val was = current
        build()
        if (was >= 0) {
            current = was
            pages.forEachIndexed { i, p -> p.root.visibility = if (i == was) View.VISIBLE else View.GONE }
            go(pages.size - 1)
        }
        act.toastText("New screen added at the top: keep swiping up to reach it")
    }

    private fun move(p: Page, d: Int) {
        val l = ids()
        val i = l.indexOf(p.id)
        val j = i + d
        if (i < 0 || j < 0 || j >= l.size) return
        l.add(j, l.removeAt(i))
        saveIds(l)
        current = j
        build()
    }

    private fun remove(p: Page) {
        val i = pages.indexOf(p)
        act.dialog().setTitle("Remove ${name(p.id, i)}?")
            .setMessage(if (pages.size == 1) "Its widgets will be removed. Swiping up will show a fresh, empty screen." else "Its widgets will be removed too. Your apps aren't affected.")
            .setPositiveButton("Remove") { _, _ ->
                p.area.removeAll()
                WallpaperStore.clear(act, "wscr_${p.id}")
                prefs.edit().remove("wscr_name_${p.id}").remove("wscr_bg_${p.id}").remove("wscr_dim_${p.id}").apply()
                saveIds(ids().filter { it != p.id })
                current = maxOf(0, i - 1).coerceAtMost(ids().size - 1)
                build()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
