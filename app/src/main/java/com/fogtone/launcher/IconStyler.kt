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
    fun styled(key: String, size: Int, finish: String, loader: () -> Drawable): Bitmap {
        val cacheKey = "$key@$size@$finish"
        cache[cacheKey]?.let { return it }
        val bmp = try {
            render(loader().mutate(), size, finish)
        } catch (e: Throwable) {
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        }
        cache[cacheKey] = bmp
        return bmp
    }

    fun clear() = cache.clear()

    private fun render(d: Drawable, size: Int, finish: String): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        var drawn = false

        if (d is AdaptiveIconDrawable) {
            val mono: Drawable? = if (Build.VERSION.SDK_INT >= 33) d.monochrome else null
            val layer: Drawable? = mono ?: d.foreground
            if (layer != null) {
                // Adaptive layers are 108dp with the visible area in the middle 72dp.
                val pad = size / 4
                layer.setBounds(-pad, -pad, size + pad, size + pad)
                layer.colorFilter = if (mono != null) {
                    PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
                } else {
                    shadeGlyph
                }
                layer.draw(canvas)
                drawn = true
            }
        }
        if (!drawn) {
            d.setBounds(0, 0, size, size)
            d.colorFilter = shadeFull
            d.draw(canvas)
        }

        val metal = Paint(Paint.ANTI_ALIAS_FLAG)
        metal.shader = Finish.shader(finish, 0f, 0f, size.toFloat(), size.toFloat())
        metal.xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), metal)
        return out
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
