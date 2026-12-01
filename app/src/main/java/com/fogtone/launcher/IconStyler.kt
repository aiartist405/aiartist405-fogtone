package com.fogtone.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import java.util.concurrent.ConcurrentHashMap

/**
 * Turns any app icon into a polished-metal glyph (gold, rose gold, silver...).
 *
 * Step 1 draws the icon's shape in white/grey:
 *  - Android 13+ "themed icon" layer -> solid white silhouette (cleanest result)
 *  - other adaptive icons -> foreground layer in light greys (keeps inner detail)
 *  - old-style icons -> whole icon in greys
 * Step 2 multiplies a diagonal brushed-metal gradient over it, so the glyph looks like
 * polished metal while transparent areas stay transparent.
 */
object IconStyler {

    private val cache = ConcurrentHashMap<String, Bitmap>()

    private val shadeGlyph = grey(0.62f, 1.0f, 1.4f)
    private val shadeFull = grey(0.30f, 1.0f, 1.1f)

    /**
     * Synchronized: app icons (especially vector "themed" icons) share internal state and
     * crash if two threads draw them at once. Only one icon is rendered at a time.
     */
    @Synchronized
    fun styled(key: String, size: Int, finish: String, mode: String = "auto", loader: () -> Drawable): Bitmap {
        val cacheKey = "$key@$size@$finish@$mode"
        cache[cacheKey]?.let { return it }
        val bmp = try {
            render(loader().mutate(), size, finish, mode)
        } catch (e: Throwable) {
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        }
        cache[cacheKey] = bmp
        return bmp
    }

    fun clear() = cache.clear()

    /**
     * mode: "auto"     themed layer if the app has one; boxy pictures (solid square backgrounds like
     *                  AliExpress or Temu) get their background cut out; otherwise shaded as before
     *       "cutout"   always cut the background out
     *       "original" the old behaviour (whole shape shaded)
     *       "symbol"   the drawable is one of Fogtone's own gold symbols
     */
    private fun render(d: Drawable, size: Int, finish: String, mode: String): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        var drawn = false

        if (mode.startsWith("symbol")) {
            val pad = (size * 0.12f).toInt()
            d.setBounds(pad, pad, size - pad, size - pad)
            d.colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            d.draw(canvas)
            drawn = true
        } else if (d is AdaptiveIconDrawable) {
            val mono: Drawable? = if (Build.VERSION.SDK_INT >= 33 && mode == "auto") d.monochrome else null
            if (mono != null) {
                val pad = size / 4
                mono.setBounds(-pad, -pad, size + pad, size + pad)
                mono.colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
                mono.draw(canvas)
                drawn = true
            } else {
                val layer = d.foreground
                if (layer != null) {
                    // Adaptive layers are 108dp with the visible area in the middle 72dp.
                    val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                    val pad = size / 4
                    layer.setBounds(-pad, -pad, size + pad, size + pad)
                    layer.draw(Canvas(raw))
                    drawn = finishRaw(raw, canvas, mode, shadeGlyph)
                }
            }
        }
        if (!drawn) {
            val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, size, size)
            d.draw(Canvas(raw))
            finishRaw(raw, canvas, mode, shadeFull)
        }

        val metal = Paint(Paint.ANTI_ALIAS_FLAG)
        metal.shader = Finish.shader(finish, 0f, 0f, size.toFloat(), size.toFloat())
        metal.xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), metal)
        return out
    }

    /** Draws a raw colour icon onto [canvas] either shaded grey (old style) or with its background cut out. */
    private fun finishRaw(raw: Bitmap, canvas: Canvas, mode: String, shade: ColorMatrixColorFilter): Boolean {
        val wantCut = mode == "cutout" || (mode == "auto" && coverage(raw) > 0.62f)
        if (wantCut) {
            val cut = cutout(raw)
            if (cut != null) {
                canvas.drawBitmap(cut, 0f, 0f, null)
                return true
            }
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.colorFilter = shade
        canvas.drawBitmap(raw, 0f, 0f, p)
        return true
    }

    /** Share of the icon area that is solid (a square or round "tile" covers most of it). */
    private fun coverage(b: Bitmap): Float {
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        var solid = 0
        for (c in px) if ((c ushr 24) > 200) solid++
        return solid.toFloat() / px.size
    }

    /**
     * Finds the tile's background colour from its outer ring and keeps only what differs from it
     * (the logo), as a light silhouette. Returns null if almost nothing is left (single-colour icon).
     */
    private fun cutout(b: Bitmap): Bitmap? {
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)

        // Background = average colour of solid pixels near the edge of the solid area.
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        for (y in 0 until h) for (x in 0 until w) if ((px[y * w + x] ushr 24) > 200) {
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
        }
        if (maxX < 0) return null
        val bandX = maxOf(2, (maxX - minX) / 9)
        val bandY = maxOf(2, (maxY - minY) / 9)
        var r = 0L; var g = 0L; var bl = 0L; var n = 0L
        for (y in minY..maxY) for (x in minX..maxX) {
            val inBand = x - minX < bandX || maxX - x < bandX || y - minY < bandY || maxY - y < bandY
            if (!inBand) continue
            val c = px[y * w + x]
            if ((c ushr 24) <= 200) continue
            r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; bl += c and 0xFF; n++
        }
        if (n == 0L) return null
        val br = (r / n).toInt(); val bg = (g / n).toInt(); val bb = (bl / n).toInt()

        val out = IntArray(w * h)
        var kept = 0
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a == 0) continue
            val cr = (c shr 16) and 0xFF; val cg = (c shr 8) and 0xFF; val cb = c and 0xFF
            val diff = maxOf(kotlin.math.abs(cr - br), kotlin.math.abs(cg - bg), kotlin.math.abs(cb - bb))
            val k = ((diff - 30) / 80f).coerceIn(0f, 1f)
            if (k <= 0f) continue
            val lum = (0.299f * cr + 0.587f * cg + 0.114f * cb) / 255f
            val v = (255 * (0.72f + 0.28f * lum)).toInt().coerceIn(0, 255)
            val alpha = (a * k).toInt()
            if (alpha > 40) kept++
            out[i] = (alpha shl 24) or (v shl 16) or (v shl 8) or v
        }
        if (kept < px.size * 0.03f) return null
        val res = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        res.setPixels(out, 0, w, 0, 0, w, h)
        return res
    }

    /** Greyscale with brightness squeezed into [lo, hi] so the metal stays bright. */
    private fun grey(lo: Float, hi: Float, gain: Float): ColorMatrixColorFilter {
        val span = (hi - lo) * gain
        val m = FloatArray(20)
        for (row in 0..2) {
            m[row * 5] = span * 0.299f
            m[row * 5 + 1] = span * 0.587f
            m[row * 5 + 2] = span * 0.114f
            m[row * 5 + 4] = lo * 255f
        }
        m[18] = 1f
        return ColorMatrixColorFilter(ColorMatrix(m))
    }
}
