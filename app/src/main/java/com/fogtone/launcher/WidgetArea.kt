package com.fogtone.launcher

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Outline
import android.os.Bundle
import android.util.SizeF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Home-screen widgets: a stack of widgets placed under the clock or just above the docks.
 * Long-press a widget for Size / Move / Remove. Saved as "id:sizeIndex,id:sizeIndex" in prefs.
 */
class WidgetArea(
    private val act: HomeActivity,
    private val prefs: SharedPreferences,
    private val host: AppWidgetHost,
    /** "widgets" for the home screen, "widgets_scr_<id>" for an extra screen. */
    private val KEY: String,
    /** Home screen only: the column the stack sits in (under the clock or above the docks). */
    private val content: LinearLayout?,
    /** Called after the stack changes, e.g. to show an "add a widget" hint on an empty screen. */
    var onChanged: (() -> Unit)? = null,
    /** Full-screen layer for widgets you've dragged to a spot of your own. */
    var freeLayer: FrameLayout? = null
) {
    private val freeFrames = ArrayList<View>()
    companion object {
        const val HOST_ID = 2611
        const val REQ_BIND = 51
        const val REQ_CONFIG = 52
        private const val KEY_PLACE = "widgets_place"
        /** Old saved sizes (before free resizing) → height in dp. */
        private val OLD_SIZES = listOf(96, 180, 270, 360)
    }

    /** One saved widget: id, width in ‰ of the row, height in dp. */
    private data class Item(val id: Int, var w: Int, var h: Int, var frame: String = "default", var tint: String = "off", var fx: Int = -1, var fy: Int = -1)

    /** Recolour another app's widget so it matches the theme (it's a filter over the whole widget). */
    private val TINTS = listOf("off" to "Original colours", "gold" to "Black & gold", "gold_bold" to "Black & gold, high contrast", "silver" to "Black & silver", "dim" to "Darker",
        "card" to "Fogtone card (matches my widgets)",
        "power" to "Gold power button (for VPN and other on/off widgets)",
        "power_black" to "Black power button")

    private fun tintFilter(id: String): android.graphics.ColorMatrixColorFilter? {
        val lr = 0.2126f; val lg = 0.7152f; val lb = 0.0722f
        fun duo(r: Float, g: Float, b: Float, contrast: Float, offset: Float): android.graphics.ColorMatrixColorFilter {
            val o = offset * 255f
            return android.graphics.ColorMatrixColorFilter(floatArrayOf(
                r * lr * contrast, r * lg * contrast, r * lb * contrast, 0f, r * o,
                g * lr * contrast, g * lg * contrast, g * lb * contrast, 0f, g * o,
                b * lr * contrast, b * lg * contrast, b * lb * contrast, 0f, b * o,
                0f, 0f, 0f, 1f, 0f
            ))
        }
        val gold = when (Look.s(prefs, "icon_finish")) {
            "rose" -> floatArrayOf(1f, 0.8f, 0.72f)
            "silver" -> floatArrayOf(0.95f, 0.96f, 0.98f)
            "champagne" -> floatArrayOf(1f, 0.93f, 0.8f)
            "bronze" -> floatArrayOf(1f, 0.74f, 0.48f)
            else -> floatArrayOf(1f, 0.86f, 0.56f)
        }
        return when (id) {
            "gold" -> duo(gold[0], gold[1], gold[2], 1.3f, -0.06f)
            "gold_bold" -> duo(gold[0], gold[1], gold[2], 1.75f, -0.28f)
            "silver" -> duo(0.95f, 0.96f, 0.98f, 1.2f, -0.05f)
            "dim" -> android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setScale(0.7f, 0.7f, 0.7f, 1f) })
            // Black becomes the warm near-black of the Fogtone cards; text and gold stay as they are.
            "card" -> android.graphics.ColorMatrixColorFilter(floatArrayOf(
                0.92f, 0f, 0f, 0f, 22f,
                0f, 0.92f, 0f, 0f, 20f,
                0f, 0f, 0.92f, 0f, 15f,
                0f, 0f, 0f, 1f, 0f
            ))
            else -> null
        }
    }

    private fun tintDialog(id: Int) {
        val list = saved()
        val pos = list.indexOfFirst { it.id == id }
        if (pos < 0) return
        act.dialog().setTitle("Widget colours")
            .setSingleChoiceItems(TINTS.map { it.second }.toTypedArray(), TINTS.indexOfFirst { it.first == list[pos].tint }.coerceAtLeast(0)) { d, which ->
                d.dismiss()
                // "orig" = you chose original colours on purpose (so the Claude widget's automatic card stays off).
                list[pos].tint = TINTS[which].first.let { if (it == "off") "orig" else it }
                save(list)
                rebuild()
            }.show()
    }

    /** Lays widgets out left to right, wrapping into rows, like a phone's widget grid. */
    inner class FlowStack(ctx: Context) : ViewGroup(ctx) {
        val gap = dp(10)
        inner class LP(var wPermille: Int, var hPx: Int) : ViewGroup.LayoutParams(0, hPx)

        override fun onMeasure(wSpec: Int, hSpec: Int) {
            val width = MeasureSpec.getSize(wSpec)
            var x = 0
            var rowH = 0
            var total = 0
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                val lp = c.layoutParams as? LP ?: continue
                val cw = (((width + gap) * lp.wPermille / 1000f) - gap).roundToInt().coerceIn(dp(40), width)
                c.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(lp.hPx, MeasureSpec.EXACTLY))
                if (x > 0 && x + cw > width + 2) { total += rowH + gap; x = 0; rowH = 0 }
                x += cw + gap
                rowH = maxOf(rowH, lp.hPx)
            }
            total += rowH
            setMeasuredDimension(width, total)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val width = r - l
            var x = 0
            var y = 0
            var rowH = 0
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                val cw = c.measuredWidth
                if (x > 0 && x + cw > width + 2) { y += rowH + gap; x = 0; rowH = 0 }
                c.layout(x, y, x + cw, y + c.measuredHeight)
                x += cw + gap
                rowH = maxOf(rowH, c.measuredHeight)
            }
        }
    }

    private val mgr = AppWidgetManager.getInstance(act)
    val stack = FlowStack(act).apply { clipChildren = false }
    private var pendingId = -1
    private var pendingH = 180

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).roundToInt()

    /**
     * A widget frame. It spots a long-press itself (widgets swallow touches) and then takes over
     * the touch. In resize mode it shows gold handles: drag the right edge for width, the bottom
     * edge for height, or the corner for both. Tap the middle of the widget to finish.
     */
    private inner class Frame(ctx: Context, val widgetId: Int, val hv: AppWidgetHostView) : FrameLayout(ctx) {
        var stealing = false
        var free = false
        private var held = false
        private var dragging = false
        private var lastRawX = 0f
        private var lastRawY = 0f
        var resizing = false
            private set
        private var downX = 0f
        private var downY = 0f
        private var dragW = false
        private var dragH = false
        private var startW = 0
        private var startH = 0
        private var moved = false
        private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
        private val overlay = ResizeOverlay(ctx)
        // Press and hold: lift the widget. Drag to move it anywhere; let go without moving for the menu.
        private val longPress = Runnable {
            stealing = true
            held = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            animate().scaleX(1.04f).scaleY(1.04f).setDuration(120).start()
            parent?.requestDisallowInterceptTouchEvent(true)
        }

        fun startResize() {
            resizing = true
            stealing = true
            if (overlay.parent == null) addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            overlay.visibility = View.VISIBLE
            overlay.invalidate()
            act.toastText("Drag the gold handles to resize. Tap the widget when you're done")
        }

        fun endResize() {
            if (!resizing) return
            resizing = false
            stealing = false
            overlay.visibility = View.GONE
            val list = saved()
            list.firstOrNull { it.id == widgetId }?.let {
                val lp = layoutParams
                if (lp is FlowStack.LP) {
                    it.w = lp.wPermille
                    it.h = (lp.hPx / act.resources.displayMetrics.density).roundToInt()
                } else {
                    val lw = (parent as? View)?.width ?: 1
                    it.w = ((width + stack.gap) * 1000f / (lw - dp(28) + stack.gap)).roundToInt().coerceIn(200, 1000)
                    it.h = (height / act.resources.displayMetrics.density).roundToInt()
                }
            }
            save(list)
            tellSize(hv, widgetId, hv.width.takeIf { it > 0 } ?: width, hv.height.takeIf { it > 0 } ?: height)
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (resizing) return resizeTouch(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stealing = false; held = false; dragging = false
                    downX = ev.rawX; downY = ev.rawY
                    lastRawX = ev.rawX; lastRawY = ev.rawY
                    postDelayed(longPress, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (held) {
                        if (!dragging && (kotlin.math.abs(ev.rawX - downX) > slop || kotlin.math.abs(ev.rawY - downY) > slop)) dragging = true
                        if (dragging) {
                            translationX += ev.rawX - lastRawX
                            translationY += ev.rawY - lastRawY
                            elevation = dp(12).toFloat()
                        }
                        lastRawX = ev.rawX; lastRawY = ev.rawY
                        return true
                    }
                    if (kotlin.math.abs(ev.rawX - downX) > slop || kotlin.math.abs(ev.rawY - downY) > slop) removeCallbacks(longPress)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPress)
                    if (held) {
                        held = false
                        animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                        elevation = 0f
                        parent?.requestDisallowInterceptTouchEvent(false)
                        if (dragging) { dragging = false; dropAt(this) }
                        else if (ev.actionMasked == MotionEvent.ACTION_UP) menu(widgetId)
                        return true
                    }
                }
            }
            if (held) return true
            super.dispatchTouchEvent(ev)
            return true
        }

        private fun resizeTouch(ev: MotionEvent): Boolean {
            val lp = layoutParams
            val band = dp(36)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    downX = ev.rawX; downY = ev.rawY
                    dragW = ev.x > width - band
                    dragH = ev.y > height - band
                    startW = width
                    startH = height
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop) moved = true
                    val row = (parent as View).width
                    val gap = stack.gap
                    if (dragW && row > 0) {
                        // Snap to twelfths of the row: quarters, thirds, halves and everything between.
                        val want = (startW + dx).coerceIn(row / 4f - gap, row.toFloat())
                        val twelfths = ((want + gap) * 12f / (row + gap)).roundToInt().coerceIn(3, 12)
                        val p = (twelfths * 1000 / 12f).roundToInt()
                        if (lp is FlowStack.LP) {
                            if (p != lp.wPermille) { lp.wPermille = p; requestLayout(); performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
                        } else {
                            val px = ((row - dp(28) + gap) * p / 1000f - gap).roundToInt()
                            if (px != lp.width) { lp.width = px; layoutParams = lp; performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
                        }
                    }
                    if (dragH) {
                        val step = dp(10)
                        val hp = (((startH + dy) / step).roundToInt() * step).coerceIn(dp(60), dp(720))
                        if (lp is FlowStack.LP) { if (hp != lp.hPx) { lp.hPx = hp; lp.height = hp; requestLayout() } }
                        else if (hp != lp.height) { lp.height = hp; layoutParams = lp }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (!moved && !dragW && !dragH) endResize() else tellSize(hv, widgetId, hv.width.takeIf { it > 0 } ?: width, hv.height.takeIf { it > 0 } ?: height)
                }
                MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
            }
            return true
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = stealing
        override fun onTouchEvent(ev: MotionEvent): Boolean = true
    }

    /** Gold outline and handles shown while resizing. */
    private inner class ResizeOverlay(ctx: Context) : View(ctx) {
        private val line = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            color = 0xFFF3D4A4.toInt()
        }
        private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF3D4A4.toInt() }
        private val dim = android.graphics.Paint().apply { color = 0x33000000 }
        override fun onDraw(c: android.graphics.Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val i = dp(2).toFloat()
            c.drawRect(0f, 0f, w, h, dim)
            c.drawRoundRect(i, i, w - i, h - i, dp(20).toFloat(), dp(20).toFloat(), line)
            val r = dp(4).toFloat()
            // Right edge handle, bottom edge handle, corner dot.
            c.drawRoundRect(w - dp(9), h / 2 - dp(18), w - dp(3), h / 2 + dp(18), r, r, fill)
            c.drawRoundRect(w / 2 - dp(18), h - dp(9), w / 2 + dp(18), h - dp(3), r, r, fill)
            c.drawCircle(w - dp(12), h - dp(12), dp(7).toFloat(), fill)
        }
    }

    // ------------------------------------------------------------ saved list

    private fun saved(): MutableList<Item> =
        (prefs.getString(KEY, "") ?: "").split(",").filter { it.contains(":") }.mapNotNull {
            val parts = it.split(":")
            val id = parts[0].toIntOrNull() ?: return@mapNotNull null
            if (parts.size >= 3) Item(id, (parts[1].toIntOrNull() ?: 1000).coerceIn(200, 1000), (parts[2].toIntOrNull() ?: 180).coerceIn(50, 800), parts.getOrNull(3) ?: "default", parts.getOrNull(4) ?: "off",
                parts.getOrNull(5)?.toIntOrNull() ?: -1, parts.getOrNull(6)?.toIntOrNull() ?: -1)
            else Item(id, 1000, OLD_SIZES[(parts.getOrNull(1)?.toIntOrNull() ?: 1).coerceIn(0, OLD_SIZES.size - 1)])
        }.toMutableList()

    private fun save(list: List<Item>) =
        prefs.edit().putString(KEY, list.joinToString(",") { "${it.id}:${it.w}:${it.h}:${it.frame}:${it.tint}:${it.fx}:${it.fy}" }).apply()

    // ------------------------------------------------------------ lifecycle

    val count: Int get() = saved().size

    /** Removes every widget in this area (when its screen is deleted). */
    fun removeAll() {
        for (it in saved()) try { host.deleteAppWidgetId(it.id) } catch (e: Exception) { }
        prefs.edit().remove(KEY).apply()
        stack.removeAllViews()
    }

    /** Puts the stack under the clock ("top") or just above the docks ("bottom") and builds it. */
    fun place() {
        val content = content ?: return rebuild()
        (stack.parent as? ViewGroup)?.removeView(stack)
        val top = (prefs.getString(KEY_PLACE, "top") ?: "top") == "top"
        // content = [clockBlock, spacer, bottomArea]
        val index = if (top) 1 else content.childCount - 1
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = -dp(24)
            topMargin = if (top) dp(18) else 0
            bottomMargin = if (top) 0 else dp(12)
        }
        content.addView(stack, index, lp)
        rebuild()
    }

    fun rebuild() {
        stack.removeAllViews()
        freeFrames.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        freeFrames.clear()
        val list = saved()
        val alive = list.filter { mgr.getAppWidgetInfo(it.id) != null }
        if (alive.size != list.size) save(alive)
        for (item in alive) {
            val id = item.id
            val info = mgr.getAppWidgetInfo(id) ?: continue
            val hv: AppWidgetHostView = try {
                host.createView(act.applicationContext, id, info)
            } catch (e: Exception) {
                continue
            }
            hv.setAppWidget(id, info)
            // Android adds default padding around widgets; remove it so frames sit tight on the widget.
            hv.setPadding(0, 0, 0, 0)
            val frame = Frame(act, id, hv)
            // Claude's widget gets the Fogtone card look automatically.
            val tint = if (item.tint == "off" && (info.provider.packageName.contains("claude", true) || info.provider.packageName.contains("anthropic", true) ||
                    (try { info.loadLabel(act.packageManager) } catch (e: Exception) { "" }).contains("claude", true))) "card" else item.tint
            // The widget sits in a rounded window, inset to leave room for its gold frame (if any).
            val style = frameStyle(item)
            val thick = Look.i(prefs, "frame_thick").toFloat()
            val ins = GoldFrames.insets(style, thick).map { (it * act.resources.displayMetrics.density).roundToInt() }
            val density = act.resources.displayMetrics.density
            val window = FrameLayout(act).apply {
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        val fw = (view.parent as? View)?.width ?: view.width
                        val fh = (view.parent as? View)?.height ?: view.height
                        outline.setRoundRect(0, 0, view.width, view.height, GoldFrames.windowRadius(style, fw.toFloat(), fh.toFloat(), density, thick))
                    }
                }
            }
            window.addView(hv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            if (tint == "card") {
                // Fogtone card: same corner shape, warm near-black and thin gold edge as the other widgets.
                window.background = android.graphics.drawable.GradientDrawable().apply { setColor(0xFF16140F.toInt()); cornerRadius = dp(22).toFloat() }
                window.outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, dp(22).toFloat()) }
                }
                window.addView(View(act).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(0); cornerRadius = dp(22).toFloat(); setStroke(dp(1), 0x66F3D58B)
                    }
                }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            if (item.tint.startsWith("power")) {
                // Hide the app's own design and show the gold button; a tap presses the app's real button.
                hv.alpha = 0f
                window.clipToOutline = false
                window.addView(PowerSkin(act, prefs, hv, black = item.tint == "power_black"), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            } else {
                tintFilter(tint)?.let { f -> hv.setLayerType(View.LAYER_TYPE_HARDWARE, android.graphics.Paint().apply { colorFilter = f }) }
                window.addView(WidgetShine(act, prefs), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            frame.addView(window, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                setMargins(dp(ins[0]), dp(ins[1]), dp(ins[2]), dp(ins[3]))
            })
            if (style != "none") frame.addView(FrameDecor(act, prefs).apply { this.style = style },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val layer = freeLayer
            if (item.fx >= 0 && layer != null) {
                // A widget you've placed yourself: same size, at its own spot on the screen.
                frame.free = true
                layer.addView(frame, FrameLayout.LayoutParams(1, dp(item.h)))
                freeFrames.add(frame)
                fun place() {
                    val lw = layer.width; val lh = layer.height
                    if (lw == 0 || lh == 0) { layer.post { place() }; return }
                    // The gold button is only as wide as the button itself, so it can go anywhere.
                    val cw = if (item.tint.startsWith("power")) (dp(item.h) * 0.88f).roundToInt()
                    else (((lw - dp(28) + stack.gap) * item.w / 1000f) - stack.gap).roundToInt().coerceAtLeast(dp(40))
                    (frame.layoutParams as FrameLayout.LayoutParams).width = cw
                    frame.layoutParams = frame.layoutParams
                    frame.translationX = (lw * item.fx / 1000f).coerceIn(0f, (lw - cw).toFloat().coerceAtLeast(0f))
                    frame.translationY = (lh * item.fy / 1000f).coerceIn(0f, (lh - dp(item.h)).toFloat().coerceAtLeast(0f))
                }
                place()
            } else {
                stack.addView(frame, stack.LP(item.w, dp(item.h)))
            }
            frame.post { tellSize(hv, id, hv.width, hv.height) }
        }
        onChanged?.invoke()
    }

    private fun tellSize(hv: AppWidgetHostView, id: Int, wPx: Int, hPx: Int) {
        if (wPx <= 0 || hPx <= 0) return
        val d = act.resources.displayMetrics.density
        val w = (wPx / d).roundToInt()
        val h = (hPx / d).roundToInt()
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                hv.updateAppWidgetSize(Bundle(), listOf(SizeF(w.toFloat(), h.toFloat())))
            } else {
                @Suppress("DEPRECATION")
                hv.updateAppWidgetSize(Bundle(), w, h, w, h)
            }
        } catch (e: Exception) { }
    }

    // ------------------------------------------------------------ touch

    /** Returns the widget frame under a screen point, if any. */
    /** A widget was dragged: remember where it was let go, on the full-screen layer. */
    private fun dropAt(f: Frame) {
        val layer = freeLayer ?: run { f.translationX = 0f; f.translationY = 0f; return }
        val fl = IntArray(2); val ll = IntArray(2)
        f.getLocationInWindow(fl); layer.getLocationInWindow(ll)
        // getLocationInWindow includes the drag translation and the lift scale; undo the scale's offset.
        var x = fl[0] - ll[0] + f.width * (f.scaleX - 1f) / 2f
        val dropped = saved().firstOrNull { it.id == f.widgetId }
        if (dropped?.tint?.startsWith("power") == true) {
            // The button is drawn in the middle of the widget; place the narrow button where it was seen.
            val bw = dp(dropped.h) * 0.88f
            x += (f.width - bw) / 2f
        }
        val y = fl[1] - ll[1] + f.height * (f.scaleY - 1f) / 2f
        val list = saved()
        val item = list.firstOrNull { it.id == f.widgetId } ?: return
        item.fx = (x * 1000f / layer.width).roundToInt().coerceIn(0, 1000)
        item.fy = (y * 1000f / layer.height).roundToInt().coerceIn(0, 1000)
        save(list)
        rebuild()
    }

    /** Finishes any resize in progress (e.g. when leaving the screen). */
    fun endResize() {
        for (i in 0 until stack.childCount) (stack.getChildAt(i) as? Frame)?.endResize()
        freeFrames.forEach { (it as? Frame)?.endResize() }
    }

    private fun frameAt(rawX: Float, rawY: Float): Frame? {
        val loc = IntArray(2)
        val all = (0 until stack.childCount).map { stack.getChildAt(it) } + freeFrames
        for (v in all) {
            val f = v as? Frame ?: continue
            if (f.parent == null || !f.isShown) continue
            f.getLocationOnScreen(loc)
            if (rawX >= loc[0] && rawX <= loc[0] + f.width && rawY >= loc[1] && rawY <= loc[1] + f.height) return f
        }
        return null
    }

    fun isOnWidget(rawX: Float, rawY: Float) = frameAt(rawX, rawY) != null

    private fun menu(id: Int) {
        val list = saved()
        val pos = list.indexOfFirst { it.id == id }
        if (pos < 0) return
        val label = mgr.getAppWidgetInfo(id)?.loadLabel(act.packageManager) ?: "Widget"
        val top = (prefs.getString(KEY_PLACE, "top") ?: "top") == "top"
        val items = mutableListOf("Resize", "Quick sizes…", "Frame…", "Colours…")
        if (list[pos].fx >= 0) items.add("Put back in line with the others")
        if (pos > 0) items.add("Move earlier")
        if (pos < list.size - 1) items.add("Move later")
        if (content != null) items.add(if (top) "Show widgets above the docks" else "Show widgets under the clock")
        if (mgr.getAppWidgetInfo(id)?.configure != null) items.add("Widget settings")
        items.add("Add another widget…")
        items.add("Remove")
        act.dialog().setTitle(label)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    "Resize" -> frameFor(id)?.startResize()
                    "Put back in line with the others" -> { list[pos].fx = -1; list[pos].fy = -1; save(list); rebuild() }
                    "Quick sizes…" -> sizeDialog(id)
                    "Frame…" -> frameDialog(id)
                    "Colours…" -> tintDialog(id)
                    "Move earlier" -> { list.add(pos - 1, list.removeAt(pos)); save(list); rebuild() }
                    "Move later" -> { list.add(pos + 1, list.removeAt(pos)); save(list); rebuild() }
                    "Show widgets above the docks" -> { prefs.edit().putString(KEY_PLACE, "bottom").apply(); place() }
                    "Show widgets under the clock" -> { prefs.edit().putString(KEY_PLACE, "top").apply(); place() }
                    "Widget settings" -> configure(id, reconfigure = true)
                    "Add another widget…" -> pick()
                    "Remove" -> {
                        list.removeAt(pos); save(list)
                        try { host.deleteAppWidgetId(id) } catch (e: Exception) { }
                        rebuild()
                    }
                }
            }.show()
    }

    private fun frameStyle(item: Item): String =
        if (item.tint.startsWith("power")) "none" // the gold button stands on its own
        else GoldFrames.normalise(if (item.frame == "default") Look.s(prefs, "widget_frame") else item.frame)

    private fun frameDialog(id: Int) {
        val list = saved()
        val pos = list.indexOfFirst { it.id == id }
        if (pos < 0) return
        val names = listOf("Same as all widgets (Customise → Screens)") + GoldFrames.STYLES.map { it.second }
        val ids = listOf("default") + GoldFrames.STYLES.map { it.first }
        act.dialog().setTitle("Frame")
            .setSingleChoiceItems(names.toTypedArray(), ids.indexOf(GoldFrames.normalise(list[pos].frame)).coerceAtLeast(0)) { d, which ->
                d.dismiss()
                list[pos].frame = ids[which]
                save(list)
                rebuild()
            }.show()
    }

    private fun frameFor(id: Int): Frame? {
        for (i in 0 until stack.childCount) (stack.getChildAt(i) as? Frame)?.let { if (it.widgetId == id) return it }
        freeFrames.forEach { (it as? Frame)?.let { f -> if (f.widgetId == id) return f } }
        return null
    }

    private val PRESETS = listOf(
        Triple("Full width · small", 1000, 100), Triple("Full width · medium", 1000, 180), Triple("Full width · large", 1000, 300),
        Triple("Half width · small", 500, 100), Triple("Half width · square", 500, 170), Triple("Half width · tall", 500, 300),
        Triple("Third · square", 333, 110), Triple("Two thirds · medium", 667, 180)
    )

    private fun sizeDialog(id: Int) {
        val list = saved()
        val pos = list.indexOfFirst { it.id == id }
        if (pos < 0) return
        act.dialog().setTitle("Widget size")
            .setItems(PRESETS.map { it.first }.toTypedArray()) { _, which ->
                list[pos].w = PRESETS[which].second
                list[pos].h = PRESETS[which].third
                save(list)
                rebuild()
            }.show()
    }

    // ------------------------------------------------------------ adding

    /** Lists every widget on the phone, grouped by app, Fogtone-styled. */
    fun pick() {
        pendingTint = "off"
        val pm = act.packageManager
        val providers = mgr.installedProviders
            .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
            .map { p ->
                val app = try { pm.getApplicationLabel(pm.getApplicationInfo(p.provider.packageName, 0)).toString() } catch (e: Exception) { p.provider.packageName }
                Triple(app, p.loadLabel(pm) ?: "Widget", p)
            }
            .sortedWith(compareBy({ if (it.third.provider.packageName.startsWith("com.ironlog") || it.third.provider.packageName.startsWith("com.rotation") || it.third.provider.packageName == act.packageName) 0 else 1 }, { it.first.lowercase() }, { it.second.lowercase() }))
        if (providers.isEmpty()) {
            act.toastText("No widgets found on this phone")
            return
        }
        val adapter = object : BaseAdapter() {
            override fun getCount() = providers.size
            override fun getItem(p: Int) = providers[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, convert: View?, parent: ViewGroup?): View {
                val (app, label, info) = providers[p]
                return LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(10), dp(20), dp(10))
                    addView(ImageView(act).apply {
                        try { setImageDrawable(pm.getApplicationIcon(info.provider.packageName)) } catch (e: Exception) { }
                    }, LinearLayout.LayoutParams(dp(36), dp(36)))
                    addView(LinearLayout(act).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(16), 0, 0, 0)
                        addView(TextView(act).apply { text = label; textSize = 16f })
                        addView(TextView(act).apply { text = app; textSize = 12f; alpha = 0.6f })
                    })
                }
            }
        }
        act.dialog().setTitle("Add a widget")
            .setAdapter(adapter) { _, which -> add(providers[which].third) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** A sensible starting height from the widget's own minimum. */
    private fun defaultHeight(info: AppWidgetProviderInfo): Int {
        val h = (info.minHeight / act.resources.displayMetrics.density).roundToInt()
        return (((h + 20) / 10) * 10).coerceIn(90, 400)
    }

    private fun add(info: AppWidgetProviderInfo) {
        val id = host.allocateAppWidgetId()
        pendingId = id
        pendingH = defaultHeight(info)
        val ok = try { mgr.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) } catch (e: Exception) { false }
        if (ok) {
            configure(id, reconfigure = false)
        } else {
            // Android asks you once per app: "Allow Fogtone to create widgets and access their data?"
            val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            try {
                act.startActivityForResult(i, REQ_BIND)
            } catch (e: Exception) {
                host.deleteAppWidgetId(id)
                act.toastText("This phone didn't allow the widget")
            }
        }
    }

    private fun configure(id: Int, reconfigure: Boolean) {
        val info = mgr.getAppWidgetInfo(id)
        if (info?.configure != null) {
            pendingId = id
            try {
                host.startAppWidgetConfigureActivityForResult(act, id, 0, REQ_CONFIG, null)
                if (reconfigure) pendingId = -1
                return
            } catch (e: Exception) {
                if (reconfigure) return
            }
        }
        if (!reconfigure) finishAdd(id)
    }

    /** Tint for the next widget added (e.g. the black power button). */
    private var pendingTint = "off"

    /** Adds Proton VPN's small widget straight away as a power button (black or gold). */
    fun addVpnButton(tint: String) {
        val providers = mgr.installedProviders.filter { it.provider.packageName == Vpn.PKG }
        val info = providers.minByOrNull { it.minWidth * it.minHeight }
        if (info == null) { act.toastText("Proton VPN isn't installed"); return }
        pendingTint = tint
        add(info)
    }

    private fun finishAdd(id: Int) {
        val list = saved()
        if (list.none { it.id == id }) list.add(Item(id, 1000, pendingH, tint = pendingTint).apply {
            if (pendingTint.startsWith("power")) { frame = "none"; h = 130; fx = 700; fy = 300 }
        })
        pendingTint = "off"
        save(list)
        pendingId = -1
        rebuild()
    }

    /** Called from HomeActivity.onActivityResult. Returns true if it was ours. */
    fun onResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId) ?: pendingId
        if (requestCode != REQ_BIND && requestCode != REQ_CONFIG) return false
        if (pendingId == -1 && saved().none { it.id == id }) return false
        when (requestCode) {
            REQ_BIND -> {
                if (resultCode == Activity.RESULT_OK && id != -1) configure(id, reconfigure = false)
                else if (id != -1) { host.deleteAppWidgetId(id); pendingId = -1 }
                return true
            }
            REQ_CONFIG -> {
                if (id == -1) return true
                if (resultCode == Activity.RESULT_OK || saved().any { it.id == id }) finishAdd(id)
                else { host.deleteAppWidgetId(id); pendingId = -1 }
                return true
            }
        }
        return false
    }

    /** Adds a specific widget by component, e.g. from a "Add widget" shortcut. */
    fun addByComponent(cn: ComponentName) {
        val info = mgr.installedProviders.firstOrNull { it.provider == cn } ?: return pick()
        add(info)
    }
}

/**
 * Shows another app's on/off widget (e.g. Proton VPN's Connect) as Fogtone's gold power button.
 * The app's widget is still there underneath, invisible; a tap presses its real button, so the app
 * does the connecting itself without opening.
 */
class PowerSkin(ctx: Context, private val prefs: SharedPreferences, private val hv: AppWidgetHostView, private val black: Boolean = false) : View(ctx) {
    companion object {
        private val live = java.util.Collections.newSetFromMap(java.util.WeakHashMap<PowerSkin, Boolean>())
        /** Redraw every gold button (the VPN went on or off). */
        fun refreshAll() = live.toList().forEach { it.post { it.invalidate() } }

        private var lastPress = 0L

        /** Off, then on again: Proton's Quick Connect picks the fastest server. */
        fun reconnect(ctx: Context, done: (Boolean) -> Unit) {
            val skin = live.firstOrNull { it.isAttachedToWindow } ?: run { done(false); return }
            val h = android.os.Handler(android.os.Looper.getMainLooper())
            lastPress = android.os.SystemClock.uptimeMillis() + 30_000 // keep "always on" from stepping in meanwhile
            if (Vpn.isOn(ctx)) skin.pressRealButton()
            var tries = 0
            fun waitOff() {
                if (!Vpn.isOn(ctx) || tries++ > 20) {
                    h.postDelayed({
                        skin.pressRealButton()
                        lastPress = android.os.SystemClock.uptimeMillis()
                        var t2 = 0
                        fun waitOn() { if (Vpn.isOn(ctx)) done(true) else if (t2++ > 30) done(false) else h.postDelayed({ waitOn() }, 500) }
                        waitOn()
                    }, 700)
                } else h.postDelayed({ waitOff() }, 400)
            }
            h.postDelayed({ waitOff() }, 600)
        }
        /** Turns the VPN on if it's off, using any power button that's set up. Never turns it off. */
        fun ensureOn(ctx: Context): Boolean {
            if (Vpn.isOn(ctx)) return true
            val now = android.os.SystemClock.uptimeMillis()
            // One press, then leave it alone for a full minute: a slow connection must never be
            // interrupted by a second press (that cancels it and starts the whole thing again).
            if (now - lastPress < 60_000) return false
            val skin = live.firstOrNull { it.isAttachedToWindow } ?: return false
            if (skin.busyConnecting()) return false
            lastPress = now
            skin.post { if (!Vpn.isOn(ctx) && !skin.busyConnecting()) skin.pressRealButton() }
            return true
        }
    }

    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    private val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
        letterSpacing = 0.14f
        setShadowLayer(6f, 0f, 1f, 0xCC000000.toInt())
    }
    private var cache: android.graphics.Bitmap? = null
    private var cacheOn: Boolean? = null

    init {
        isClickable = true
        contentDescription = "VPN on or off"
        setOnClickListener {
            performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            pressRealButton()
            for (d in longArrayOf(1200, 3500, 7000)) postDelayed({ invalidate(); Vpn.refresh(context.applicationContext) }, d)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); live.add(this) }
    override fun onDetachedFromWindow() { live.remove(this); super.onDetachedFromWindow() }

    /** Finds the app's connect / disconnect button inside its widget and clicks it. */
    /** Proton's widget says it's in the middle of connecting. */
    fun busyConnecting(): Boolean {
        val sb = StringBuilder()
        fun walk(x: View) {
            if (x is TextView) sb.append(x.text).append(' ')
            x.contentDescription?.let { sb.append(it).append(' ') }
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(hv)
        val t = sb.toString().lowercase()
        return t.contains("connecting") && !t.contains("disconnecting")
    }

    private fun pressRealButton() {
        val found = ArrayList<Pair<View, Int>>()
        fun textOf(v: View): String {
            val sb = StringBuilder()
            fun walk(x: View) {
                if (x is TextView) sb.append(x.text).append(' ')
                x.contentDescription?.let { sb.append(it).append(' ') }
                if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
            }
            walk(v)
            return sb.toString().lowercase()
        }
        fun scan(v: View, depth: Int) {
            if (v !== hv && v.isClickable && v.hasOnClickListeners()) {
                val t = textOf(v)
                val score = when {
                    t.contains("disconnect") || t.contains("connect") -> 100
                    t.contains("quick") || t.contains("on") || t.contains("off") -> 50
                    else -> 10
                } + depth // deeper = more specific button
                found.add(v to score)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) scan(v.getChildAt(i), depth + 1)
        }
        scan(hv, 0)
        val target = found.maxByOrNull { it.second }?.first
        if (target != null) target.performClick() else hv.performClick()
    }

    override fun onDraw(c: android.graphics.Canvas) {
        val on = Vpn.isOn(context)
        if (cache == null || cacheOn != on) {
            cache = Vpn.button(context, on, Look.s(prefs, "icon_finish"), black)
            cacheOn = on
        }
        val b = cache ?: return
        val d = resources.displayMetrics.density
        val labelH = 16f * d
        val side = kotlin.math.min(width.toFloat(), height - labelH)
        if (side <= 0) return
        val left = (width - side) / 2f
        c.drawBitmap(b, null, android.graphics.RectF(left, 0f, left + side, side), paint)
        text.textSize = 10f * d
        text.color = if (black) (if (on) 0xFFFFFFFF.toInt() else 0x99BFBFBF.toInt()) else if (on) 0xFFF7E3A8.toInt() else 0xB3E9C46A.toInt()
        c.drawText(if (on) "VPN ON" else "VPN OFF", width / 2f, side + labelH - 3f * d, text)
    }
}
