package com.fogtone.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Thick, bevelled 3D gold frames that sit right on a widget's edge. The rim is drawn as a
 * rounded "tube": many thin rings shaded dark → bright → dark across its width, lit from the
 * top-left, with a gloss line and a soft shadow. The widget inside is tucked under the rim.
 */
object GoldFrames {
    val STYLES = listOf(
        "none" to "No frame",
        "luxe" to "Luxe gold",
        "bezel" to "Double bezel",
        "capsule" to "Capsule",
        "tab" to "Crest tab",
        "hud" to "Cut corners",
        "royal" to "Royal"
    )
    private val OLD = mapOf("classic" to "luxe", "rail" to "bezel", "arch" to "tab", "medallion" to "capsule")
    fun normalise(s: String) = OLD[s] ?: s

    /** Room outside the rim (dp) for ornaments and shadow: left, top, right, bottom. */
    private fun outside(style: String): FloatArray = when (style) {
        "tab" -> floatArrayOf(2f, 13f, 2f, 8f)
        "hud" -> floatArrayOf(6f, 6f, 6f, 6f)
        "royal" -> floatArrayOf(7f, 13f, 7f, 9f)
        else -> floatArrayOf(2f, 2f, 2f, 3f)
    }

    /** How far the widget sits in from each edge (dp): its edge is hidden under the rim, so no gap. */
    fun insets(style: String, thick: Float): FloatArray {
        val s = normalise(style)
        if (s == "none") return floatArrayOf(0f, 0f, 0f, 0f)
        val o = outside(s)
        val k = thick * if (s == "bezel") 0.95f else 0.6f
        return floatArrayOf(o[0] + k, o[1] + k, o[2] + k, o[3] + k)
    }

    /** Rim corner radius (dp). */
    private fun radius(style: String, wDp: Float, hDp: Float): Float = when (style) {
        "capsule" -> min(wDp, hDp) / 2f
        "hud" -> 0f
        "royal" -> 14f
        else -> 26f
    }

    /** Corner rounding (px) for the widget window so its corners tuck under the rim. */
    fun windowRadius(styleIn: String, w: Float, h: Float, d: Float, thick: Float): Float {
        val s = normalise(styleIn)
        if (s == "none") return 22f * d
        if (s == "hud") return 6f * d
        val r = radius(s, w / d, h / d)
        val ins = insets(s, thick)
        // The window is concentric with the rim's outer edge.
        return max(4f, r - (ins[0] - outside(s)[0])) * d
    }

    // --------------------------------------------------------------- metal

    private class Metal(val profile: IntArray, val pos: FloatArray)
    private val POS = floatArrayOf(0f, 0.12f, 0.3f, 0.42f, 0.58f, 0.8f, 1f)

    private fun metal(finish: String): Metal = when (finish) {
        "silver" -> Metal(intArrayOf(0xFF2A2C30.toInt(), 0xFF6E737A.toInt(), 0xFFE6E9EE.toInt(), 0xFFFFFFFF.toInt(), 0xFFB9BEC5.toInt(), 0xFF7C828A.toInt(), 0xFF202226.toInt()), POS)
        "rose" -> Metal(intArrayOf(0xFF3A1E16.toInt(), 0xFF8A5040.toInt(), 0xFFF8D4C4.toInt(), 0xFFFFF0E8.toInt(), 0xFFD49A84.toInt(), 0xFF9C604C.toInt(), 0xFF2C160F.toInt()), POS)
        else -> Metal(intArrayOf(0xFF3D2A0A.toInt(), 0xFF8A6420.toInt(), 0xFFF7E3A1.toInt(), 0xFFFFF6D8.toInt(), 0xFFD9AE52.toInt(), 0xFF9C7226.toInt(), 0xFF2E1F07.toInt()), POS)
    }

    private fun lerpColor(a: Int, b: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * u).toInt(),
            (Color.red(a) + (Color.red(b) - Color.red(a)) * u).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * u).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * u).toInt()
        )
    }

    private fun sample(m: Metal, p: Float): Int {
        for (i in 1 until m.pos.size) if (p <= m.pos[i]) {
            return lerpColor(m.profile[i - 1], m.profile[i], (p - m.pos[i - 1]) / (m.pos[i] - m.pos[i - 1]))
        }
        return m.profile.last()
    }

    private fun shade(c: Int, f: Float): Int {
        fun ch(v: Int) = if (f >= 1f) (v + (255 - v) * (f - 1f)).toInt().coerceIn(0, 255) else (v * f).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(c), ch(Color.red(c)), ch(Color.green(c)), ch(Color.blue(c)))
    }

    /** Light from the top-left: brighter there, darker bottom-right. */
    private fun lit(c: Int, w: Float, h: Float): Shader =
        LinearGradient(0f, 0f, w, h, intArrayOf(shade(c, 1.22f), c, shade(c, 0.6f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)

    // --------------------------------------------------------------- drawing

    fun draw(c: Canvas, styleIn: String, w: Float, h: Float, d: Float, finish: String, thickDp: Float) {
        val style = normalise(styleIn)
        if (style == "none") return
        val m = metal(finish)
        val t = thickDp * d
        val o = outside(style).map { it * d }
        val rDp = radius(style, w / d, h / d)

        // Rim outline at a given distance in from the rim's outer edge.
        fun shape(inset: Float): Path {
            val rect = RectF(o[0] + inset, o[1] + inset, w - o[2] - inset, h - o[3] - inset)
            return if (style == "hud") {
                val k = max(4f * d, 16f * d - inset * 0.6f)
                Path().apply {
                    moveTo(rect.left + k, rect.top); lineTo(rect.right - k, rect.top); lineTo(rect.right, rect.top + k)
                    lineTo(rect.right, rect.bottom - k); lineTo(rect.right - k, rect.bottom); lineTo(rect.left + k, rect.bottom)
                    lineTo(rect.left, rect.bottom - k); lineTo(rect.left, rect.top + k); close()
                }
            } else {
                val r = max(1f, min(rDp * d - inset, min(rect.width(), rect.height()) / 2f))
                Path().apply { addRoundRect(rect, r, r, Path.Direction.CW) }
            }
        }

        // Soft drop shadow under the rim.
        val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = t; color = 0x8C000000.toInt()
            maskFilter = BlurMaskFilter(4f * d, BlurMaskFilter.Blur.NORMAL)
        }
        c.save(); c.translate(0f, 2.2f * d); c.drawPath(shape(t / 2), sh); c.restore()

        ornamentsBehind(c, style, w, h, d, t, o, m)

        // The tube: thin rings shaded across the rim's width.
        val n = max(8, (t / d * 1.4f).toInt())
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
        for (i in 0 until n) {
            val p = (i + 0.5f) / n
            ring.strokeWidth = t / n + 0.8f
            ring.shader = lit(sample(m, p), w, h)
            c.drawPath(shape(p * t), ring)
        }
        // Gloss line along the brightest part, strongest at the top-left.
        val gloss = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = max(1f, t * 0.12f)
            shader = LinearGradient(0f, 0f, w * 0.8f, h * 0.8f, intArrayOf(0xE6FFFFFF.toInt(), 0x40FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.35f, 0.7f), Shader.TileMode.CLAMP)
        }
        c.drawPath(shape(t * 0.36f), gloss)
        // Crisp dark edges inside and out, so the rim reads as raised.
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.9f * d; color = 0x99000000.toInt() }
        c.drawPath(shape(0.3f * d), edge)
        c.drawPath(shape(t - 0.3f * d), edge)

        if (style == "bezel") {
            // Inner groove and a fine second gold line, like a set stone.
            val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f * d; color = 0xB3000000.toInt() }
            c.drawPath(shape(t + 1.2f * d), groove)
            val fine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f * d; shader = lit(sample(m, 0.4f), w, h) }
            c.drawPath(shape(t + 3f * d), fine)
        }

        ornamentsFront(c, style, w, h, d, t, o, m)
    }

    private fun goldFill(m: Metal, top: Float, bottom: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        shader = LinearGradient(0f, top, 0f, bottom, intArrayOf(sample(m, 0.1f), sample(m, 0.38f), sample(m, 0.6f), sample(m, 0.95f)), floatArrayOf(0f, 0.35f, 0.65f, 1f), Shader.TileMode.CLAMP)
    }

    private fun outline(d: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0xB3000000.toInt(); strokeJoin = Paint.Join.ROUND }

    private fun diamond(cx: Float, cy: Float, r: Float) = Path().apply {
        moveTo(cx, cy - r); lineTo(cx + r * 0.75f, cy); lineTo(cx, cy + r); lineTo(cx - r * 0.75f, cy); close()
    }

    private fun jewel(c: Canvas, m: Metal, d: Float, cx: Float, cy: Float, r: Float) {
        val p = diamond(cx, cy, r)
        c.drawPath(p, goldFill(m, cy - r, cy + r)); c.drawPath(p, outline(d))
    }

    private fun ornamentsBehind(c: Canvas, style: String, w: Float, h: Float, d: Float, t: Float, o: List<Float>, m: Metal) {
        when (style) {
            "tab" -> {
                // A raised crest plate on top and a small one below, joined to the rim.
                val y = o[1] + t * 0.5f
                val top = Path().apply {
                    moveTo(w * 0.30f, y); cubicTo(w * 0.34f, y, w * 0.35f, 1.5f * d, w * 0.39f, 1.5f * d)
                    lineTo(w * 0.61f, 1.5f * d); cubicTo(w * 0.65f, 1.5f * d, w * 0.66f, y, w * 0.70f, y); close()
                }
                c.drawPath(top, goldFill(m, 0f, o[1] + t)); c.drawPath(top, outline(d))
                val by = h - o[3] - t * 0.5f
                val bot = Path().apply {
                    moveTo(w * 0.40f, by); cubicTo(w * 0.43f, by, w * 0.44f, h - 1.5f * d, w * 0.46f, h - 1.5f * d)
                    lineTo(w * 0.54f, h - 1.5f * d); cubicTo(w * 0.56f, h - 1.5f * d, w * 0.57f, by, w * 0.60f, by); close()
                }
                c.drawPath(bot, goldFill(m, by - t, h)); c.drawPath(bot, outline(d))
            }
            "hud" -> {
                // Offset accent bars, like a game frame.
                val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = t * 0.55f; strokeCap = Paint.Cap.SQUARE; shader = lit(sample(m, 0.45f), w, h) }
                val y1 = o[1] - 2.5f * d
                c.drawLine(w * 0.14f, y1, w * 0.42f, y1, bar)
                val y2 = h - o[3] + 2.5f * d
                c.drawLine(w * 0.58f, y2, w * 0.86f, y2, bar)
                val x1 = o[0] - 2.5f * d
                c.drawLine(x1, h * 0.62f, x1, h * 0.84f, bar)
                val x2 = w - o[2] + 2.5f * d
                c.drawLine(x2, h * 0.16f, x2, h * 0.38f, bar)
            }
        }
    }

    private fun ornamentsFront(c: Canvas, style: String, w: Float, h: Float, d: Float, t: Float, o: List<Float>, m: Metal) {
        when (style) {
            "tab" -> jewel(c, m, d, w / 2, (o[1] + t * 0.5f) * 0.55f, 4f * d)
            "hud" -> {
                jewel(c, m, d, o[0] + 8 * d, o[1] + 8 * d, 3.4f * d)
                jewel(c, m, d, w - o[2] - 8 * d, h - o[3] - 8 * d, 3.4f * d)
            }
            "royal" -> {
                // Corner spikes and studs, tight to the rim.
                val hx = t * 0.5f
                val corners = listOf(
                    floatArrayOf(o[0] + hx, o[1] + hx, -1f, -1f), floatArrayOf(w - o[2] - hx, o[1] + hx, 1f, -1f),
                    floatArrayOf(o[0] + hx, h - o[3] - hx, -1f, 1f), floatArrayOf(w - o[2] - hx, h - o[3] - hx, 1f, 1f)
                )
                for ((cx, cy, sx, sy) in corners) {
                    val spike = Path().apply {
                        moveTo(cx - sx * 6f * d, cy + sy * 1f * d)
                        lineTo(cx + sx * 8f * d, cy + sy * 8f * d)
                        lineTo(cx + sx * 1f * d, cy - sy * 6f * d)
                        close()
                    }
                    c.drawPath(spike, goldFill(m, cy - 8 * d, cy + 8 * d)); c.drawPath(spike, outline(d))
                    jewel(c, m, d, cx, cy, 4f * d)
                }
                val cx = w / 2
                val ty = o[1] + hx
                val crown = Path().apply {
                    moveTo(cx - 26 * d, ty); cubicTo(cx - 18 * d, ty - 1 * d, cx - 15 * d, ty - 8 * d, cx - 19 * d, ty - 11 * d)
                    cubicTo(cx - 10 * d, ty - 10 * d, cx - 7 * d, ty - 5 * d, cx - 5 * d, ty - 3 * d)
                    lineTo(cx, ty - 12 * d); lineTo(cx + 5 * d, ty - 3 * d)
                    cubicTo(cx + 7 * d, ty - 5 * d, cx + 10 * d, ty - 10 * d, cx + 19 * d, ty - 11 * d)
                    cubicTo(cx + 15 * d, ty - 8 * d, cx + 18 * d, ty - 1 * d, cx + 26 * d, ty); close()
                }
                c.drawPath(crown, goldFill(m, ty - 12 * d, ty)); c.drawPath(crown, outline(d))
                jewel(c, m, d, cx, ty, 4.2f * d)
                jewel(c, m, d, cx, h - o[3] - hx + 3 * d, 4.5f * d)
            }
        }
    }
}

/** Draws a gold frame over a widget. */
class FrameDecor(ctx: Context, private val prefs: SharedPreferences) : View(ctx) {
    var style = "none"
        set(v) { field = v; invalidate() }

    init {
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        // The soft shadow needs this on older Android versions.
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(c: Canvas) {
        GoldFrames.draw(c, style, width.toFloat(), height.toFloat(), resources.displayMetrics.density,
            Look.s(prefs, "icon_finish"), Look.i(prefs, "frame_thick").toFloat())
    }
}
