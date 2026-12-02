package com.fogtone.launcher

import android.content.SharedPreferences
import android.graphics.Rect
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * App icons placed anywhere on one screen (home, a widget screen or the corner screen).
 * Icons only, no names. Positions are saved as the icon's centre, in thousandths of the screen.
 *
 * The icons don't take touches themselves: HomeActivity looks at every touch first, so a
 * swipe that starts on an icon still swipes, a tap opens the app and a hold picks it up.
 */
class ScreenIcons(private val act: HomeActivity, private val prefs: SharedPreferences, val screenKey: String) : FrameLayout(act) {

    class Spot(val key: String, var x: Int, var y: Int)

    private val prefKey = "sicons_$screenKey"
    val spots = ArrayList<Spot>()
    private val views = ArrayList<ImageView>()

    init {
        isClickable = false
        isFocusable = false
        clipChildren = false
        load()
    }

    private fun load() {
        spots.clear()
        try {
            val a = JSONArray(prefs.getString(prefKey, "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                spots += Spot(o.getString("k"), o.getInt("x"), o.getInt("y"))
            }
        } catch (_: Exception) {}
    }

    private fun save() {
        val a = JSONArray()
        for (s in spots) a.put(JSONObject().put("k", s.key).put("x", s.x).put("y", s.y))
        prefs.edit().putString(prefKey, a.toString()).apply()
    }

    private val size get() = act.homeIconPx()

    fun render() {
        removeAllViews()
        views.clear()
        for (s in spots) {
            val e = act.appByKey(s.key)
            val v = ImageView(act).apply {
                isClickable = false
                if (e != null) setImageBitmap(act.iconFor(e, size)) else { setImageResource(R.drawable.ic_plus); alpha = 0.3f }
                contentDescription = e?.label
            }
            addView(v, LayoutParams(size, size))
            views += v
        }
        position()
    }

    private fun position() {
        val w = width.takeIf { it > 0 } ?: return
        val h = height.takeIf { it > 0 } ?: return
        spots.forEachIndexed { i, s ->
            val v = views.getOrNull(i) ?: return@forEachIndexed
            v.translationX = (w * s.x / 1000f - size / 2f).coerceIn(0f, (w - size).toFloat())
            v.translationY = (h * s.y / 1000f - size / 2f).coerceIn(0f, (h - size).toFloat())
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        post { position() }
    }

    /** Index of the icon under this screen point, or -1. */
    fun iconAt(rawX: Float, rawY: Float): Int {
        if (!isShown) return -1
        val r = Rect()
        for (i in views.indices.reversed()) {
            val v = views[i]
            if (v.visibility != View.VISIBLE) continue
            if (v.getGlobalVisibleRect(r)) {
                r.inset(-size / 8, -size / 8)
                if (r.contains(rawX.toInt(), rawY.toInt())) return i
            }
        }
        return -1
    }

    fun viewAt(i: Int): ImageView? = views.getOrNull(i)

    /** Screen point (raw) → this screen's thousandths. */
    fun toSpot(rawX: Float, rawY: Float): Pair<Int, Int> {
        val at = IntArray(2); getLocationOnScreen(at)
        val w = width.coerceAtLeast(1); val h = height.coerceAtLeast(1)
        return ((rawX - at[0]) * 1000f / w).roundToInt().coerceIn(0, 1000) to ((rawY - at[1]) * 1000f / h).roundToInt().coerceIn(0, 1000)
    }

    fun add(key: String, x: Int, y: Int) { spots += Spot(key, x, y); save(); render() }
    fun moveTo(i: Int, x: Int, y: Int) { spots.getOrNull(i)?.let { it.x = x; it.y = y }; save(); position() }
    fun removeAt(i: Int): Spot? { val s = spots.getOrNull(i) ?: return null; spots.removeAt(i); save(); render(); return s }

    /** A free spot for a new icon: the first place on a loose grid that isn't taken. */
    fun freeSpot(): Pair<Int, Int> {
        val cols = listOf(140, 380, 620, 860)
        for (row in listOf(420, 520, 620, 320, 720, 220)) for (c in cols) {
            if (spots.none { kotlin.math.abs(it.x - c) < 120 && kotlin.math.abs(it.y - row) < 60 }) return c to row
        }
        return 500 to 500
    }
}
