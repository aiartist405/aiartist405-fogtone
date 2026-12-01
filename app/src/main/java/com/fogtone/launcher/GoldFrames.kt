package com.fogtone.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

/**
 * Ornate gold frames for widgets, drawn in code so they stay sharp at any size:
 * Classic, Royal (crest and corner flourishes), Rail (bars with end caps), Arch and Medallion.
 */
object GoldFrames {
    val STYLES = listOf(
        "none" to "No frame",
        "classic" to "Classic gold",
        "royal" to "Royal crest",
        "rail" to "Gold rails",
        "arch" to "Arch",
        "medallion" to "Medallion"
    )

    /** Space (dp) the frame needs around the widget: left, top, right, bottom. */
    fun insets(style: String): IntArray = when (style) {
        "classic" -> intArrayOf(9, 9, 9, 9)
        "royal" -> intArrayOf(17, 22, 17, 18)
        "rail" -> intArrayOf(10, 16, 10, 16)
        "arch" -> intArrayOf(12, 38, 12, 12)
        "medallion" -> intArrayOf(14, 16, 14, 16)
        else -> intArrayOf(0, 0, 0, 0)
    }

    /** Corner rounding (dp) for the widget inside the frame. */
    fun innerRadius(style: String): Float = when (style) {
        "classic" -> 16f
        "royal", "rail" -> 8f
        "arch" -> 10f
        "medallion" -> 26f
        else -> 22f
    }

    private fun gold(w: Float, h: Float, finish: String): Shader {
        val stops = when (finish) {
            "silver" -> intArrayOf(0xFF6E737A.toInt(), 0xFFF4F6F8.toInt(), 0xFF9AA0A8.toInt(), 0xFFFFFFFF.toInt(), 0xFF7C828A.toInt(), 0xFFD9DDE2.toInt())
            "rose" -> intArrayOf(0xFF7A4434.toInt(), 0xFFFBDCCF.toInt(), 0xFFC98A72.toInt(), 0xFFFFEEE6.toInt(), 0xFF8A5040.toInt(), 0xFFE9B3A0.toInt())
            else -> intArrayOf(0xFF6B4A14.toInt(), 0xFFF7E3A1.toInt(), 0xFFC9962F.toInt(), 0xFFFFF1BF.toInt(), 0xFF8A6420.toInt(), 0xFFE9C46A.toInt())
        }
        return LinearGradient(0f, 0f, w, h, stops, floatArrayOf(0f, 0.22f, 0.45f, 0.62f, 0.82f, 1f), Shader.TileMode.MIRROR)
    }

    fun draw(c: Canvas, style: String, w: Float, h: Float, d: Float, finish: String) {
        if (style == "none") return
        val metal = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = gold(w * 0.7f, h * 0.7f, finish); style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
        val metalFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = gold(w * 0.7f, h * 0.7f, finish); style = Paint.Style.FILL }
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt(); style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
        val shadowFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt(); style = Paint.Style.FILL }
        val hi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x70FFF6DA; style = Paint.Style.STROKE; strokeWidth = 0.8f * d; strokeJoin = Paint.Join.ROUND }

        fun stroke(p: Path, width: Float) {
            shadow.strokeWidth = width + 1.6f * d
            c.save(); c.translate(0f, 1.2f * d); c.drawPath(p, shadow); c.restore()
            metal.strokeWidth = width
            c.drawPath(p, metal)
            c.save(); c.translate(-0.4f * d, -0.5f * d); c.drawPath(p, hi); c.restore()
        }
        fun fill(p: Path) {
            c.save(); c.translate(0f, 1.2f * d); c.drawPath(p, shadowFill); c.restore()
            c.drawPath(p, metalFill)
            c.drawPath(p, hi)
        }
        fun diamond(cx: Float, cy: Float, r: Float) = Path().apply {
            moveTo(cx, cy - r); lineTo(cx + r * 0.75f, cy); lineTo(cx, cy + r); lineTo(cx - r * 0.75f, cy); close()
        }
        fun chamfer(l: Float, t: Float, r: Float, b: Float, k: Float) = Path().apply {
            moveTo(l + k, t); lineTo(r - k, t); lineTo(r, t + k); lineTo(r, b - k); lineTo(r - k, b); lineTo(l + k, b); lineTo(l, b - k); lineTo(l, t + k); close()
        }

        when (style) {
            "classic" -> {
                val o = 2.5f * d
                stroke(Path().apply { addRoundRect(RectF(o, o, w - o, h - o), 20 * d, 20 * d, Path.Direction.CW) }, 3f * d)
                val i = 6.5f * d
                stroke(Path().apply { addRoundRect(RectF(i, i, w - i, h - i), 16 * d, 16 * d, Path.Direction.CW) }, 1f * d)
                for ((x, y) in listOf(14f * d to 4f * d, w - 14f * d to 4f * d, 14f * d to h - 4f * d, w - 14f * d to h - 4f * d)) fill(diamond(x, y, 3.5f * d))
            }
            "royal" -> {
                val l = 9f * d; val t = 14f * d; val r = w - 9f * d; val b = h - 10f * d
                stroke(chamfer(l, t, r, b, 14f * d), 3.4f * d)
                stroke(chamfer(l + 5 * d, t + 5 * d, r - 5 * d, b - 5 * d, 11f * d), 1.1f * d)
                // Corner flourishes: a spike pointing out with two curls.
                for ((cx, cy, sx, sy) in listOf(
                    floatArrayOf(l, t, -1f, -1f), floatArrayOf(r, t, 1f, -1f), floatArrayOf(l, b, -1f, 1f), floatArrayOf(r, b, 1f, 1f)
                )) {
                    val spike = Path().apply {
                        moveTo(cx - sx * 1f * d, cy + sy * 9f * d)
                        lineTo(cx + sx * 7f * d, cy + sy * 7f * d)
                        lineTo(cx + sx * 9f * d, cy - sy * 1f * d)
                        lineTo(cx - sx * 2f * d, cy - sy * 2f * d)
                        close()
                    }
                    fill(spike)
                    stroke(Path().apply {
                        moveTo(cx + 16f * d * -sx, cy); cubicTo(cx + 22f * d * -sx, cy - sy * 7f * d, cx + 28f * d * -sx, cy + sy * 3f * d, cx + 23f * d * -sx, cy + sy * 4f * d)
                        moveTo(cx, cy + sy * -16f * d); cubicTo(cx - sx * 7f * d, cy + sy * -22f * d, cx + sx * 3f * d, cy + sy * -28f * d, cx + sx * 4f * d, cy + sy * -23f * d)
                    }, 1.3f * d)
                }
                // Top crest: two horns and a centre jewel.
                val cx = w / 2
                val crest = Path().apply {
                    moveTo(cx - 34 * d, t); cubicTo(cx - 22 * d, t - 2 * d, cx - 16 * d, t - 10 * d, cx - 22 * d, t - 12 * d)
                    cubicTo(cx - 12 * d, t - 11 * d, cx - 8 * d, t - 5 * d, cx - 6 * d, t - 2 * d)
                    lineTo(cx, t - 11 * d); lineTo(cx + 6 * d, t - 2 * d)
                    cubicTo(cx + 8 * d, t - 5 * d, cx + 12 * d, t - 11 * d, cx + 22 * d, t - 12 * d)
                    cubicTo(cx + 16 * d, t - 10 * d, cx + 22 * d, t - 2 * d, cx + 34 * d, t)
                    close()
                }
                fill(crest)
                fill(diamond(cx, t + 1 * d, 4.5f * d))
                // Bottom pendant.
                fill(Path().apply { moveTo(cx - 12 * d, b); quadTo(cx, b + 2 * d, cx, b + 7 * d); quadTo(cx, b + 2 * d, cx + 12 * d, b); close() })
                fill(diamond(cx, b + 5 * d, 2.8f * d))
            }
            "rail" -> {
                val t = 7f * d; val b = h - 7f * d
                for (y in listOf(t, b)) {
                    stroke(Path().apply { moveTo(18 * d, y - 2.5f * d); lineTo(w - 18 * d, y - 2.5f * d) }, 2.6f * d)
                    stroke(Path().apply { moveTo(18 * d, y + 2.5f * d); lineTo(w - 18 * d, y + 2.5f * d) }, 1f * d)
                }
                stroke(Path().apply { moveTo(4.5f * d, t + 9 * d); lineTo(4.5f * d, b - 9 * d); moveTo(w - 4.5f * d, t + 9 * d); lineTo(w - 4.5f * d, b - 9 * d) }, 1.4f * d)
                // End caps: square block with a jewel and a little scroll outward.
                for (x in listOf(10f * d, w - 10f * d)) for (y in listOf(t, b)) {
                    val s = 7f * d
                    stroke(Path().apply { addRoundRect(RectF(x - s, y - s, x + s, y + s), 2 * d, 2 * d, Path.Direction.CW) }, 2f * d)
                    fill(diamond(x, y, 3.6f * d))
                }
                // Centre cartouche on the top rail.
                val cx = w / 2
                fill(Path().apply {
                    moveTo(cx - 18 * d, t); quadTo(cx - 10 * d, t - 6 * d, cx, t - 7 * d); quadTo(cx + 10 * d, t - 6 * d, cx + 18 * d, t)
                    quadTo(cx + 10 * d, t + 6 * d, cx, t + 7 * d); quadTo(cx - 10 * d, t + 6 * d, cx - 18 * d, t); close()
                })
                fill(diamond(cx, t, 3.2f * d))
            }
            "arch" -> {
                val l = 4f * d; val r = w - 4f * d; val b = h - 4f * d
                val shoulder = 26f * d; val peak = 6f * d
                val cx = w / 2
                val p = Path().apply {
                    moveTo(l, b - 14 * d); lineTo(l, shoulder + 6 * d)
                    cubicTo(l, shoulder - 6 * d, cx - (cx - l) * 0.45f, shoulder - 4 * d, cx, peak)
                    cubicTo(cx + (r - cx) * 0.45f, shoulder - 4 * d, r, shoulder - 6 * d, r, shoulder + 6 * d)
                    lineTo(r, b - 14 * d); quadTo(r, b, r - 14 * d, b); lineTo(l + 14 * d, b); quadTo(l, b, l, b - 14 * d); close()
                }
                stroke(p, 3.2f * d)
                val i = 5f * d
                stroke(Path().apply {
                    moveTo(l + i, b - 14 * d); lineTo(l + i, shoulder + 8 * d)
                    cubicTo(l + i, shoulder - 2 * d, cx - (cx - l) * 0.45f, shoulder, cx, peak + 7 * d)
                    cubicTo(cx + (r - cx) * 0.45f, shoulder, r - i, shoulder - 2 * d, r - i, shoulder + 8 * d)
                    lineTo(r - i, b - 14 * d)
                }, 1f * d)
                // Finial on top.
                fill(Path().apply { moveTo(cx, 0f); quadTo(cx + 5 * d, 4 * d, cx, peak + 4 * d); quadTo(cx - 5 * d, 4 * d, cx, 0f); close() })
                fill(diamond(l + 2 * d, shoulder + 14 * d, 3.5f * d)); fill(diamond(r - 2 * d, shoulder + 14 * d, 3.5f * d))
            }
            "medallion" -> {
                val rect = RectF(6 * d, 8 * d, w - 6 * d, h - 8 * d)
                val rad = minOf(rect.width(), rect.height()) / 2.6f
                stroke(Path().apply { addRoundRect(rect, rad, rad, Path.Direction.CW) }, 3.4f * d)
                val ir = RectF(rect.left + 5 * d, rect.top + 5 * d, rect.right - 5 * d, rect.bottom - 5 * d)
                stroke(Path().apply { addRoundRect(ir, rad - 5 * d, rad - 5 * d, Path.Direction.CW) }, 1f * d)
                val cx = w / 2; val cy = h / 2
                // Points north, south, east and west.
                fill(Path().apply { moveTo(cx - 8 * d, rect.top + 1 * d); lineTo(cx, 0f); lineTo(cx + 8 * d, rect.top + 1 * d); close() })
                fill(Path().apply { moveTo(cx - 8 * d, rect.bottom - 1 * d); lineTo(cx, h); lineTo(cx + 8 * d, rect.bottom - 1 * d); close() })
                fill(Path().apply { moveTo(rect.left + 1 * d, cy - 8 * d); lineTo(0f, cy); lineTo(rect.left + 1 * d, cy + 8 * d); close() })
                fill(Path().apply { moveTo(rect.right - 1 * d, cy - 8 * d); lineTo(w, cy); lineTo(rect.right - 1 * d, cy + 8 * d); close() })
            }
        }
    }
}

/** Draws a gold frame over a widget. */
class FrameDecor(ctx: Context) : View(ctx) {
    var style = "none"
        set(v) { field = v; invalidate() }
    var finish = "gold"
        set(v) { field = v; invalidate() }

    init {
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(c: Canvas) {
        GoldFrames.draw(c, style, width.toFloat(), height.toFloat(), resources.displayMetrics.density, finish)
    }
}
