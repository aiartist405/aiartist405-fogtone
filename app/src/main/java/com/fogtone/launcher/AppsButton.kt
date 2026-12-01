package com.fogtone.launcher

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The "all apps" button. Tap opens every app; press and hold, then drag, to move it anywhere.
 * Position is saved as a share of the screen (‰), so it survives rotation and font changes.
 * By default it sits centred just above the dock.
 */
@SuppressLint("ViewConstructor")
class AppsButton(
    private val act: HomeActivity,
    private val prefs: SharedPreferences,
    private val onOpen: () -> Unit
) : LinearLayout(act) {

    private val icon = ImageView(act).apply { setImageResource(R.drawable.ic_layers) }
    private val label = TextView(act).apply {
        includeFontPadding = false
        letterSpacing = 0.06f
        maxLines = 1
    }
    private val slop = ViewConfiguration.get(act).scaledTouchSlop
    private var moving = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0f
    private var startY = 0f
    private var pressed = false
    /** Where the button goes when it hasn't been moved: (x centre, y top) in px. */
    var autoSpot: (() -> Pair<Int, Int>)? = null

    private val holdToMove = Runnable {
        moving = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        animate().scaleX(1.12f).scaleY(1.12f).setDuration(120).start()
        act.toastText("Drag to move it, then let go")
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        addView(icon)
        addView(label)
        elevation = dp(6).toFloat()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    /** Re-applies style, size and text from the settings. */
    fun applyLook(titleFont: Typeface) {
        visibility = if (Look.b(prefs, "apps_btn_show")) View.VISIBLE else View.GONE
        val scale = Look.i(prefs, "apps_btn_size") / 100f
        val style = Look.s(prefs, "apps_btn_style")
        val finish = Look.s(prefs, "icon_finish")
        val gold = when (finish) {
            "silver" -> 0xFFE6E8EB.toInt()
            "rose" -> 0xFFF1C4B2.toInt()
            else -> 0xFFF3D4A4.toInt()
        }
        icon.setColorFilter(gold)
        label.text = prefs.getString("apps_btn_text", null)?.takeIf { it.isNotBlank() } ?: "all apps"
        label.setTextColor(gold)
        val iconPx = (dp(20) * scale).roundToInt()
        icon.layoutParams = LayoutParams(iconPx, iconPx)
        label.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = if (style == "text" || style == "circle") 0 else (dp(8) * scale).roundToInt()
        }
        icon.visibility = if (style == "text") View.GONE else View.VISIBLE
        label.visibility = if (style == "circle") View.GONE else View.VISIBLE
        val bg = GradientDrawable()
        when (style) {
            "circle" -> {
                val s = (dp(54) * scale).roundToInt()
                bg.shape = GradientDrawable.OVAL
                bg.setColor(0xCC14120F.toInt())
                bg.setStroke(dp(1), (gold and 0x00FFFFFF) or 0x88000000.toInt())
                layoutParams = FrameLayout.LayoutParams(s, s)
                setPadding(0, 0, 0, 0)
            }
            "text" -> {
                bg.setColor(0)
                label.typeface = titleFont
                label.textSize = 30f * scale
                label.letterSpacing = 0f
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
                setPadding(dp(10), dp(4), dp(10), dp(4))
            }
            "glass" -> {
                bg.cornerRadius = dp(28).toFloat()
                bg.colors = intArrayOf(0x40FFFFFF, 0x14FFFFFF)
                bg.orientation = GradientDrawable.Orientation.TOP_BOTTOM
                bg.setStroke(dp(1), 0x55FFFFFF)
                label.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                label.textSize = 14f * scale
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
                setPadding((dp(20) * scale).roundToInt(), (dp(11) * scale).roundToInt(), (dp(22) * scale).roundToInt(), (dp(11) * scale).roundToInt())
            }
            else -> { // "pill": black and gold
                bg.cornerRadius = dp(28).toFloat()
                bg.setColor(0xD914120F.toInt())
                bg.setStroke(dp(1), (gold and 0x00FFFFFF) or 0x99000000.toInt())
                label.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                label.textSize = 14f * scale
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
                setPadding((dp(20) * scale).roundToInt(), (dp(11) * scale).roundToInt(), (dp(22) * scale).roundToInt(), (dp(11) * scale).roundToInt())
            }
        }
        background = bg
        post { place() }
    }

    /** Puts the button at its saved spot, or the automatic one above the dock. */
    fun place() {
        val parent = parent as? View ?: return
        if (parent.width == 0 || width == 0) { post { place() }; return }
        val px = prefs.getInt("apps_btn_px", -1)
        val py = prefs.getInt("apps_btn_py", -1)
        if (px >= 0 && py >= 0) {
            x = (parent.width * px / 1000f - width / 2f).coerceIn(0f, (parent.width - width).toFloat())
            y = (parent.height * py / 1000f - height / 2f).coerceIn(0f, (parent.height - height).toFloat())
        } else {
            val (cx, top) = autoSpot?.invoke() ?: (parent.width / 2 to parent.height - dp(220))
            x = (cx - width / 2f).coerceIn(0f, (parent.width - width).toFloat())
            y = (top - height - dp(12)).toFloat().coerceIn(0f, (parent.height - height).toFloat())
        }
    }

    fun resetPosition() {
        prefs.edit().remove("apps_btn_px").remove("apps_btn_py").apply()
        place()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = true
                moving = false
                downRawX = ev.rawX; downRawY = ev.rawY
                startX = x; startY = y
                animate().alpha(0.75f).setDuration(80).start()
                postDelayed(holdToMove, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (moving) {
                    val p = parent as View
                    x = (startX + dx).coerceIn(0f, (p.width - width).toFloat())
                    y = (startY + dy).coerceIn(0f, (p.height - height).toFloat())
                } else if (abs(dx) > slop || abs(dy) > slop) {
                    removeCallbacks(holdToMove)
                    pressed = false
                    animate().alpha(1f).setDuration(80).start()
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(holdToMove)
                animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(120).start()
                if (moving) {
                    val p = parent as View
                    prefs.edit()
                        .putInt("apps_btn_px", ((x + width / 2f) * 1000 / p.width).roundToInt())
                        .putInt("apps_btn_py", ((y + height / 2f) * 1000 / p.height).roundToInt())
                        .apply()
                } else if (pressed) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onOpen()
                }
                moving = false
                pressed = false
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(holdToMove)
                animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(120).start()
                if (moving) place()
                moving = false
                pressed = false
            }
        }
        return true
    }
}
