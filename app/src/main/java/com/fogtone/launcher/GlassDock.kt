package com.fogtone.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import kotlin.math.max

/**
 * Frosted glass behind a dock: a blurred copy of the exact bit of wallpaper behind it,
 * a soft white tint, a bright top edge and a thin rim (white or the metal finish).
 */
class GlassPanel(
    private val host: View,
    private val wallpaper: ImageView,
    private val blurred: () -> Bitmap?,
    private val radiusPx: Float,
    private val rim: String,
    private val finish: String,
    private val tone: ColorFilter?,
    /** 0 = solid frosted glass, 1 = almost completely see-through. */
    private val clear: Float = 0.2f
) : Drawable() {
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val loc = IntArray(2)
    private val wloc = IntArray(2)

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val d = host.resources.displayMetrics.density
        val rect = RectF(b)
        val path = Path().apply { addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW) }
        c.save()
        c.clipPath(path)
        // The wallpaper behind, blurred and lined up with the real one on screen.
        val bmp = blurred()
        if (bmp != null && wallpaper.drawable != null) {
            host.getLocationInWindow(loc)
            wallpaper.getLocationInWindow(wloc)
            val m = Matrix(wallpaper.imageMatrix)
            val src = wallpaper.drawable.intrinsicWidth.toFloat()
            val scale = if (bmp.width > 0) src / bmp.width else 1f
            m.preScale(scale, scale)
            m.postTranslate((wloc[0] - loc[0]).toFloat() - host.translationX * 0f, (wloc[1] - loc[1]).toFloat())
            bmpPaint.colorFilter = tone
            bmpPaint.alpha = ((1f - clear * 0.92f) * 255).toInt().coerceIn(0, 255)
            c.drawBitmap(bmp, m, bmpPaint)
        } else {
            tint.shader = null
            tint.color = LockScene.alpha(0xFF101010.toInt(), 0.4f * (1f - clear))
            c.drawRect(rect, tint)
        }
        val k = 1f - clear * 0.8f
        // Frost: lighter at the top, a little darker at the bottom for depth.
        tint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, intArrayOf(LockScene.alpha(-1, 0.25f * k), LockScene.alpha(-1, 0.1f * k), LockScene.alpha(0xFF000000.toInt(), 0.15f * k)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(rect, tint)
        // Glossy sheen across the upper half.
        tint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.6f, intArrayOf(LockScene.alpha(-1, 0.2f * k), 0x00FFFFFF, LockScene.alpha(-1, 0.08f * k)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.5f, tint)
        c.restore()

        // Rim: bright along the top, fading down the sides.
        edge.strokeWidth = max(1f, 1.1f * d)
        val inset = edge.strokeWidth / 2
        val r2 = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        edge.shader = if (rim == "metal") Finish.shader(finish, r2.left, r2.top, r2.right, r2.bottom)
        else LinearGradient(0f, r2.top, 0f, r2.bottom, intArrayOf(0xB3FFFFFF.toInt(), 0x33FFFFFF, 0x59FFFFFF), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(r2, radiusPx - inset, radiusPx - inset, edge)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** A small, softly blurred copy of the wallpaper (cheap to draw, looks like frosted glass). */
        fun blur(src: Bitmap): Bitmap {
            val w = max(8, src.width / 12)
            val h = max(8, src.height / 12)
            val small = Bitmap.createScaledBitmap(src, w, h, true)
            val px = IntArray(w * h)
            small.getPixels(px, 0, w, 0, 0, w, h)
            repeat(3) { boxBlur(px, w, h, 2) }
            val out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            if (small != src) small.recycle()
            return out
        }

        private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
            val tmp = IntArray(px.size)
            for (y in 0 until h) for (x in 0 until w) {
                var a = 0; var rr = 0; var g = 0; var b = 0; var n = 0
                for (k in -r..r) {
                    val xx = (x + k).coerceIn(0, w - 1)
                    val p = px[y * w + xx]
                    a += p ushr 24; rr += (p shr 16) and 255; g += (p shr 8) and 255; b += p and 255; n++
                }
                tmp[y * w + x] = ((a / n) shl 24) or ((rr / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
            for (y in 0 until h) for (x in 0 until w) {
                var a = 0; var rr = 0; var g = 0; var b = 0; var n = 0
                for (k in -r..r) {
                    val yy = (y + k).coerceIn(0, h - 1)
                    val p = tmp[yy * w + x]
                    a += p ushr 24; rr += (p shr 16) and 255; g += (p shr 8) and 255; b += p and 255; n++
                }
                px[y * w + x] = ((a / n) shl 24) or ((rr / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
    }
}
