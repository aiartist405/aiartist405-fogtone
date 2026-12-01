package com.fogtone.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import java.util.concurrent.ConcurrentHashMap

/**
 * Turns any app icon into a warm gold glyph that sits on the dark rounded buttons.
 *
 * 1. Android 13+ "themed icon" layer (monochrome) -> tinted solid gold. Best result.
 * 2. Adaptive icon without monochrome -> foreground layer only, recoloured in gold tones.
 * 3. Old-style icon -> whole icon recoloured in a dark-to-gold duotone.
 */
object IconStyler {

    val GLYPH: Int = 0xFFF3D4A4.toInt()

    private val cache = ConcurrentHashMap<String, Bitmap>()

    private val glyphDuotone = duotone(0xFFB08C5E.toInt(), 0xFFF6DCB0.toInt(), 1.3f)
    private val fullDuotone = duotone(0xFF2A221A.toInt(), 0xFFF3D4A4.toInt(), 1.15f)

    fun styled(key: String, size: Int, loader: () -> Drawable): Bitmap {
        val cacheKey = "$key@$size"
        cache[cacheKey]?.let { return it }
        val bmp = try {
            render(loader().mutate(), size)
        } catch (e: Exception) {
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        }
        cache[cacheKey] = bmp
        return bmp
    }

    fun clear() = cache.clear()

    private fun render(d: Drawable, size: Int): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        if (d is AdaptiveIconDrawable) {
            val mono: Drawable? = if (Build.VERSION.SDK_INT >= 33) d.monochrome else null
            val layer: Drawable? = mono ?: d.foreground
            if (layer != null) {
                // Adaptive layers are 108dp with the visible area in the middle 72dp,
                // so draw at 1.5x and let the canvas crop the edges.
                val pad = size / 4
                layer.setBounds(-pad, -pad, size + pad, size + pad)
                layer.colorFilter = if (mono != null) {
                    PorterDuffColorFilter(GLYPH, PorterDuff.Mode.SRC_IN)
                } else {
                    glyphDuotone
                }
                layer.draw(canvas)
                return out
            }
        }

        d.setBounds(0, 0, size, size)
        d.colorFilter = fullDuotone
        d.draw(canvas)
        return out
    }

    /** Maps brightness to a colour between [dark] and [light], keeping transparency. */
    private fun duotone(dark: Int, light: Int, gain: Float): ColorMatrixColorFilter {
        val m = FloatArray(20)
        val darks = intArrayOf(Color.red(dark), Color.green(dark), Color.blue(dark))
        val lights = intArrayOf(Color.red(light), Color.green(light), Color.blue(light))
        for (row in 0..2) {
            val span = (lights[row] - darks[row]) / 255f * gain
            m[row * 5] = span * 0.299f
            m[row * 5 + 1] = span * 0.587f
            m[row * 5 + 2] = span * 0.114f
            m[row * 5 + 3] = 0f
            m[row * 5 + 4] = darks[row].toFloat()
        }
        m[18] = 1f // keep alpha
        return ColorMatrixColorFilter(ColorMatrix(m))
    }
}
