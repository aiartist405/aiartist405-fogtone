package com.fogtone.launcher

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.ImageView
import kotlin.math.min

/** Brushed-gold back (triangle), home (circle) and recents (square) shapes, in the VPN button's metal. */
object GoldNavArt {
    enum class Kind { BACK, BACK_DOWN, HOME, RECENTS }

    fun draw(ctx: Context, kind: Kind, sizePx: Int, finish: String, glow: Boolean, pressed: Boolean = false): Bitmap {
        val pad = sizePx * 0.35f
        val full = (sizePx + pad * 2).toInt()
        val b = Bitmap.createBitmap(full, full, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val pal = LockScene.palette(finish) // deep, mid, light
        val cx = full / 2f
        val s = sizePx.toFloat()
        val shape = Path()
        when (kind) {
            Kind.BACK, Kind.BACK_DOWN -> {
                // Rounded triangle pointing left (or down when the keyboard is open).
                val h = s * 0.92f
                val w = s * 0.80f
                val pts = if (kind == Kind.BACK) floatArrayOf(cx - w / 2, cx, cx + w / 2, cx - h / 2, cx + w / 2, cx + h / 2)
                else floatArrayOf(cx, cx + w / 2, cx - h / 2, cx - w / 2, cx + h / 2, cx - w / 2)
                roundedPoly(shape, pts, s * 0.12f)
            }
            Kind.HOME -> shape.addCircle(cx, cx, s * 0.46f, Path.Direction.CW)
            else -> shape.addRoundRect(RectF(cx - s * 0.42f, cx - s * 0.42f, cx + s * 0.42f, cx + s * 0.42f), s * 0.14f, s * 0.14f, Path.Direction.CW)
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Soft glow and shadow.
        if (glow || pressed) {
            p.color = LockScene.alpha(pal[2], if (pressed) 0.85f else 0.45f)
            p.maskFilter = BlurMaskFilter(s * (if (pressed) 0.32f else 0.22f), BlurMaskFilter.Blur.NORMAL)
            c.drawPath(shape, p)
        }
        p.color = 0x99000000.toInt()
        p.maskFilter = BlurMaskFilter(s * 0.06f, BlurMaskFilter.Blur.NORMAL)
        c.save(); c.translate(0f, s * 0.05f); c.drawPath(shape, p); c.restore()
        p.maskFilter = null
        p.color = Color.BLACK

        // Metal body: light from the top-left, then fine brushed lines across it.
        c.save()
        c.clipPath(shape)
        val bright = if (pressed) 1.12f else 1f
        p.shader = LinearGradient(cx - s / 2, cx - s / 2, cx + s / 2, cx + s / 2,
            intArrayOf(lift(pal[2], bright), pal[1], pal[0], pal[1], lift(pal[2], bright)),
            floatArrayOf(0f, 0.35f, 0.55f, 0.78f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, full.toFloat(), full.toFloat(), p)
        p.shader = null
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = s * 0.012f }
        val rnd = java.util.Random(kind.ordinal * 31L + 7)
        var y = cx - s
        while (y < cx + s) {
            line.color = if (rnd.nextBoolean()) LockScene.alpha(Color.WHITE, 0.05f + rnd.nextFloat() * 0.10f)
            else LockScene.alpha(Color.BLACK, 0.05f + rnd.nextFloat() * 0.09f)
            c.drawLine(0f, y, full.toFloat(), y + s * 0.08f, line)
            y += s * (0.018f + rnd.nextFloat() * 0.022f)
        }
        // Top sheen and bottom shade for a bevelled feel.
        p.shader = LinearGradient(0f, cx - s / 2, 0f, cx + s / 2, intArrayOf(0x55FFFFFF, 0x00FFFFFF, 0x00000000, 0x44000000),
            floatArrayOf(0f, 0.4f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, full.toFloat(), full.toFloat(), p)
        p.shader = null
        c.restore()

        // Crisp rim: light top edge, dark outline.
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = s * 0.035f; color = 0x77000000 }
        c.drawPath(shape, rim)
        rim.strokeWidth = s * 0.02f
        rim.shader = LinearGradient(0f, cx - s / 2, 0f, cx + s / 2, intArrayOf(LockScene.alpha(Color.WHITE, 0.75f), 0x00FFFFFF), floatArrayOf(0f, 0.5f), Shader.TileMode.CLAMP)
        c.drawPath(shape, rim)
        return b
    }

    private fun lift(col: Int, f: Float): Int {
        if (f == 1f) return col
        val r = min(255, (Color.red(col) * f).toInt()); val g = min(255, (Color.green(col) * f).toInt()); val bl = min(255, (Color.blue(col) * f).toInt())
        return Color.argb(Color.alpha(col), r, g, bl)
    }

    /** Polygon with rounded corners (quadratic curves at each vertex). */
    private fun roundedPoly(path: Path, pts: FloatArray, r: Float) {
        val n = pts.size / 2
        fun px(i: Int) = pts[(i % n) * 2]
        fun py(i: Int) = pts[(i % n) * 2 + 1]
        for (i in 0 until n) {
            val x0 = px(i + n - 1); val y0 = py(i + n - 1)
            val x1 = px(i); val y1 = py(i)
            val x2 = px(i + 1); val y2 = py(i + 1)
            val d0 = Math.hypot((x0 - x1).toDouble(), (y0 - y1).toDouble()).toFloat()
            val d2 = Math.hypot((x2 - x1).toDouble(), (y2 - y1).toDouble()).toFloat()
            val ax = x1 + (x0 - x1) * r / d0; val ay = y1 + (y0 - y1) * r / d0
            val bx = x1 + (x2 - x1) * r / d2; val by = y1 + (y2 - y1) * r / d2
            if (i == 0) path.moveTo(ax, ay) else path.lineTo(ax, ay)
            path.quadTo(x1, y1, bx, by)
        }
        path.close()
    }
}

/**
 * Fogtone's gold navigation bar, drawn over every app. Uses Android's accessibility
 * overlay so Back, Home and Recents work everywhere. With the phone on gesture
 * navigation, these are the only buttons you see.
 *
 * The see-through strip ignores touches (taps pass to the app underneath);
 * only the three buttons themselves take taps.
 */
class GoldNavService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    companion object {
        fun isEnabled(ctx: Context): Boolean {
            val want = ComponentName(ctx, GoldNavService::class.java).flattenToString()
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { it.equals(want, true) }
        }
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: SharedPreferences
    private val views = ArrayList<View>()
    private var backBtn: ImageView? = null
    private var keyboardUp = false
    private val ui = Handler(Looper.getMainLooper())

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onServiceConnected() {
        super.onServiceConnected()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = getSharedPreferences(AppRepo.PREFS, MODE_PRIVATE)
        prefs.registerOnSharedPreferenceChangeListener(this)
        serviceInfo = serviceInfo.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            notificationTimeout = 80
        }
        build()
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        if (key == null || key.startsWith("gnav_") || key == "icon_finish") ui.post { build() }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ui.post { build() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val up = try {
            windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        } catch (e: Exception) { false }
        if (up != keyboardUp) {
            keyboardUp = up
            ui.post { build() }
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        clear()
        try { prefs.unregisterOnSharedPreferenceChangeListener(this) } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun clear() {
        for (v in views) try { wm.removeView(v) } catch (_: Exception) {}
        views.clear()
        backBtn = null
    }

    private fun build() {
        clear()
        if (!::prefs.isInitialized || !Look.b(prefs, "gnav_show")) return
        // With the keyboard open the bar steps aside (the keyboard has its own hide button),
        // unless you've chosen to keep it, in which case Back turns to point down.
        if (keyboardUp && Look.b(prefs, "gnav_kb_hide")) return

        val finish = Look.s(prefs, "icon_finish")
        val glow = Look.b(prefs, "gnav_glow")
        val icon = dp(Look.i(prefs, "gnav_size"))
        val height = dp(Look.i(prefs, "gnav_height"))
        val bgAlpha = Look.i(prefs, "gnav_bg").coerceIn(0, 100) / 100f
        val spread = Look.i(prefs, "gnav_spread").coerceIn(20, 100) / 100f
        val lift = dp(Look.i(prefs, "gnav_lift"))
        val screenW = resources.displayMetrics.widthPixels

        // 1) The strip: tinted, see-through, and never takes a touch.
        if (bgAlpha > 0f) {
            val strip = View(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(
                    LockScene.alpha(0xFF0B0A08.toInt(), bgAlpha),
                    LockScene.alpha(0xFF0B0A08.toInt(), bgAlpha * 0.75f)
                ))
            }
            add(strip, WindowManager.LayoutParams.MATCH_PARENT, height + lift, 0, 0, touchable = false)
            // Hairline of gold along its top.
            val rule = View(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x00E9C46A,
                    LockScene.alpha(0xFFE9C46A.toInt(), 0.45f * bgAlpha.coerceAtLeast(0.4f)), 0x00E9C46A))
            }
            add(rule, WindowManager.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1), 0, height + lift - 1, touchable = false)
        }

        // 2) The three buttons, each in its own small window so the gaps stay tappable for the app below.
        val kinds = listOf(if (keyboardUp) GoldNavArt.Kind.BACK_DOWN else GoldNavArt.Kind.BACK, GoldNavArt.Kind.HOME, GoldNavArt.Kind.RECENTS)
        val actions = listOf(GLOBAL_ACTION_BACK, GLOBAL_ACTION_HOME, GLOBAL_ACTION_RECENTS)
        val slot = height // square touch target, as tall as the bar
        val span = screenW * spread
        for (i in 0 until 3) {
            val centreX = screenW / 2f + (i - 1) * span / 3f
            val normal = GoldNavArt.draw(this, kinds[i], icon, finish, glow)
            val pressed = GoldNavArt.draw(this, kinds[i], icon, finish, glow, pressed = true)
            val btn = ImageView(this).apply {
                setImageBitmap(normal)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                contentDescription = listOf("Back", "Home", "Recent apps")[i]
                setOnTouchListener { v, e ->
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { (v as ImageView).setImageBitmap(pressed); v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(70).start() }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { (v as ImageView).setImageBitmap(normal); v.animate().scaleX(1f).scaleY(1f).setDuration(120).start() }
                    }
                    false
                }
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    performGlobalAction(actions[i])
                }
                if (i == 1) setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    // Hold Home: the phone's assistant, as with the normal home button.
                    try { startActivity(android.content.Intent(android.content.Intent.ACTION_VOICE_COMMAND).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                    true
                }
            }
            if (i == 0) backBtn = btn
            add(btn, slot + dp(20), slot, (centreX - (slot + dp(20)) / 2f).toInt(), lift, touchable = true)
        }
    }

    private fun add(v: View, w: Int, h: Int, x: Int, yFromBottom: Int, touchable: Boolean) {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val lp = WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            this.x = if (w == WindowManager.LayoutParams.MATCH_PARENT) 0 else x
            y = yFromBottom
            if (android.os.Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (android.os.Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
            title = "Fogtone gold nav"
        }
        try { wm.addView(v, lp); views += v } catch (_: Exception) {}
    }
}
