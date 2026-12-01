package com.fogtone.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Random

/**
 * Stores the chosen photo and provides the "foggy sepia" look that is applied on top of it,
 * so any photo you pick ends up in the same colour scheme.
 */
object WallpaperStore {

    val TONE_STYLES = listOf("fog" to "Sepia fog", "noir" to "Black & gold", "mono" to "Mono mist")

    /** Gradient over the photo: (top, middle, bottom). */
    fun scrim(style: String): IntArray = when (style) {
        "noir" -> intArrayOf(0x8C000000.toInt(), 0x26000000, 0xD9000000.toInt())
        "mono" -> intArrayOf(0xA6D6D3CE.toInt(), 0x14000000, 0xCC080808.toInt())
        else -> intArrayOf(0xA6D9C69C.toInt(), 0x14000000, 0xCC0A0907.toInt())
    }

    /** Dark text/icons in the status bar only when the top of the screen is light. */
    fun lightTop(style: String) = style != "noir"

    /** slot: "home", "news" or "apps" (each page can have its own photo). */
    private fun file(ctx: Context, slot: String = "home") =
        File(ctx.filesDir, if (slot == "home") "wallpaper.jpg" else "wallpaper_$slot.jpg")

    fun hasCustom(ctx: Context, slot: String = "home") = file(ctx, slot).exists()

    fun clear(ctx: Context, slot: String = "home") {
        file(ctx, slot).delete()
    }

    /** The photo for a side page, or null when it should use the home photo. */
    fun loadSlot(ctx: Context, slot: String): Bitmap? {
        val f = file(ctx, slot)
        return if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
    }

    fun load(ctx: Context, w: Int, h: Int): Bitmap {
        val f = file(ctx)
        if (f.exists()) {
            BitmapFactory.decodeFile(f.absolutePath)?.let { return it }
        }
        return defaultForest(maxOf(w / 2, 360), maxOf(h / 2, 640))
    }

    /** Copies the picked photo into the app (downscaled and upright) so it survives reboots. */
    fun importPhoto(ctx: Context, uri: Uri, targetLong: Int, slot: String = "home"): Boolean = try {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            false
        } else {
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= targetLong) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            if (decoded == null) {
                false
            } else {
                val deg = cr.openInputStream(uri)?.use { exifDegrees(it) } ?: 0
                val upright = if (deg != 0) {
                    val m = Matrix().apply { postRotate(deg.toFloat()) }
                    Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
                } else decoded
                val tmp = File(ctx.filesDir, "wallpaper_$slot.tmp")
                FileOutputStream(tmp).use { upright.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                tmp.renameTo(file(ctx, slot))
            }
        }
    } catch (e: Exception) {
        false
    }

    private fun exifDegrees(input: InputStream): Int = try {
        when (ExifInterface(input).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    } catch (e: Exception) {
        0
    }

    /**
     * Colour grade. strength 0 = original photo, 1 = full style.
     * fog: warm parchment highlights, soft contrast. noir: deep black with gold highlights.
     * mono: soft black-and-white mist.
     */
    fun toneFilter(style: String, strength: Float): ColorMatrixColorFilter {
        val s = strength.coerceIn(0f, 1f)
        val tint: FloatArray
        val k: Float
        val lift: Float
        when (style) {
            "noir" -> { tint = floatArrayOf(1.0f, 0.80f, 0.48f); k = 0.80f; lift = 2f }
            "mono" -> { tint = floatArrayOf(1.0f, 0.99f, 0.97f); k = 0.86f; lift = 22f }
            else -> { tint = floatArrayOf(1.0f, 0.86f, 0.64f); k = 0.86f; lift = 26f }
        }
        val sep = FloatArray(20)
        for (r in 0..2) {
            sep[r * 5] = 0.299f * k * tint[r]
            sep[r * 5 + 1] = 0.587f * k * tint[r]
            sep[r * 5 + 2] = 0.114f * k * tint[r]
            sep[r * 5 + 4] = lift * tint[r]
        }
        sep[18] = 1f
        val id = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
        val m = FloatArray(20) { i -> id[i] + (sep[i] - id[i]) * s }
        return ColorMatrixColorFilter(m)
    }

    /** Full-screen styled image (tone + fog gradient) for the system / lock-screen wallpaper. */
    fun renderStyled(src: Bitmap, w: Int, h: Int, style: String, tone: Float): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val scale = maxOf(w / src.width.toFloat(), h / src.height.toFloat())
        val dw = src.width * scale
        val dh = src.height * scale
        val left = (w - dw) / 2f
        val top = (h - dh) / 2f
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = toneFilter(style, tone) }
        c.drawBitmap(src, null, RectF(left, top, left + dw, top + dh), p)
        val g = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(), scrim(style), null, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), g)
        return out
    }

    /** A painted misty pine forest, used until you pick your own photo. */
    fun defaultForest(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val wf = w.toFloat()
        val hf = h.toFloat()

        val sky = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, hf,
                intArrayOf(0xFFE6D6B2.toInt(), 0xFFA89D84.toInt(), 0xFF4A443B.toInt()),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, wf, hf, sky)

        val rnd = Random(11)
        val layers = 4
        val tree = Paint(Paint.ANTI_ALIAS_FLAG)
        val fog = Paint()
        for (li in 0 until layers) {
            val t = li / (layers - 1f)
            tree.color = blend(0xFF8E8670.toInt(), 0xFF0E0D0B.toInt(), t)
            val base = hf * (0.52f + 0.12f * li)
            var x = -wf * 0.05f
            while (x < wf * 1.05f) {
                val th = hf * (0.14f + 0.12f * t) * (0.6f + rnd.nextFloat() * 0.6f)
                drawPine(c, x, base + rnd.nextFloat() * hf * 0.03f, th, tree)
                x += wf * (0.05f + 0.07f * t) * (0.5f + rnd.nextFloat())
            }
            c.drawRect(0f, base, wf, hf, tree)
            if (li < layers - 1) {
                val fogTop = base - hf * 0.22f
                fog.shader = LinearGradient(
                    0f, fogTop, 0f, hf,
                    intArrayOf(0x00D8C8A4, 0x88B5A98E.toInt(), 0xAA6E6656.toInt()),
                    floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP
                )
                c.drawRect(0f, fogTop, wf, hf, fog)
            }
        }
        return bmp
    }

    private fun drawPine(c: Canvas, x: Float, base: Float, h: Float, p: Paint) {
        val path = Path()
        val tiers = 7
        val top = base - h
        for (i in 0 until tiers) {
            val f = i / tiers.toFloat()
            val ty = top + h * f * 0.85f
            val by = ty + h * 0.22f
            val half = h * (0.04f + 0.15f * (i + 1) / tiers)
            path.moveTo(x, ty)
            path.lineTo(x - half, by)
            path.lineTo(x + half, by)
            path.close()
        }
        c.drawPath(path, p)
        c.drawRect(x - h * 0.012f, base - h * 0.1f, x + h * 0.012f, base, p)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun mix(x: Int, y: Int) = (x + (y - x) * t).toInt()
        return Color.argb(
            mix(Color.alpha(a), Color.alpha(b)),
            mix(Color.red(a), Color.red(b)),
            mix(Color.green(a), Color.green(b)),
            mix(Color.blue(a), Color.blue(b))
        )
    }
}
