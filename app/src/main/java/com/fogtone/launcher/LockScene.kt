package com.fogtone.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Draws the weather lock screen. Everything is painted in code in your colours (black plus your
 * metal finish), so it always matches the theme:
 *  - "scene": sky, sun or moon, stars, drifting clouds and layered hills with a gold rim light
 *  - "photo": your own photo, colour-graded, with the weather over it
 *  - "cutout": the weather scene behind you, cut out of your own photo
 * Rain, snow, fog and lightning move on top. The slow parts are drawn once into a bitmap.
 */
class LockScene(private val ctx: Context, private val prefs: SharedPreferences) {

    companion object {
        fun cutoutFile(ctx: Context) = File(ctx.filesDir, "lock_cutout.png")
        const val PHOTO_SLOT = "lock_photo"

        /** Accent colours for each finish: deep, mid, light. */
        fun palette(finish: String): IntArray = when (finish) {
            "rose" -> intArrayOf(0xFF744839.toInt(), 0xFFCF9580.toInt(), 0xFFF8D6C6.toInt())
            "champagne" -> intArrayOf(0xFF96805C.toInt(), 0xFFCDB48C.toInt(), 0xFFFFF3DA.toInt())
            "bronze" -> intArrayOf(0xFF553519.toInt(), 0xFFA86E3B.toInt(), 0xFFE7B47F.toInt())
            "silver" -> intArrayOf(0xFF56585C.toInt(), 0xFFA9ADB3.toInt(), 0xFFF3F4F6.toInt())
            else -> intArrayOf(0xFF6E4F1F.toInt(), 0xFFC9A257.toInt(), 0xFFF7E3A8.toInt())
        }

        fun mix(a: Int, b: Int, t: Float): Int {
            val u = t.coerceIn(0f, 1f)
            fun ch(x: Int, y: Int) = (x + (y - x) * u).toInt()
            return Color.argb(ch(Color.alpha(a), Color.alpha(b)), ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
        }

        fun alpha(c: Int, a: Float) = (c and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)
    }

    var w = 0; var h = 0
    private var d = 1f
    private var bg: Bitmap? = null
    private var clouds: Bitmap? = null
    private var person: Bitmap? = null
    private var personM = Matrix()
    private var kind = "clear"
    private var isDay = true
    private var wind = 10.0
    private var mode = "scene"
    private var accent = palette("gold")
    private var label = ""
    private var showText = true
    private var strength = 1f

    private val rnd = Random(7)
    private var drops = FloatArray(0)   // x, y, len, speed per drop
    private var flakes = FloatArray(0)  // x, y, r, speed, phase
    private var stars = FloatArray(0)   // x, y, r, phase
    private var nextBolt = 4f
    private var boltStart = -10f
    private var bolt: Path? = null

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    /** Re-reads settings and weather and redraws the still parts. */
    fun build(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        w = width; h = height
        d = ctx.resources.displayMetrics.density
        val wx = Weather.cached(prefs)
        kind = Look.s(prefs, "lock_force").takeIf { it != "auto" } ?: wx?.kind ?: "partly"
        isDay = when (Look.s(prefs, "lock_time")) {
            "day" -> true
            "night" -> false
            else -> wx?.isDay ?: (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) in 7..18)
        }
        wind = wx?.wind ?: 10.0
        mode = Look.s(prefs, "lock_mode")
        accent = palette(Look.s(prefs, "icon_finish"))
        showText = Look.b(prefs, "lock_text")
        strength = Look.i(prefs, "lock_strength") / 100f
        label = if (wx != null) "${wx.tempText}  ·  ${wx.label}" else ""

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val photo = if (mode == "photo") WallpaperStore.loadSlot(ctx, PHOTO_SLOT) else null
        if (photo != null) drawPhoto(c, photo) else drawSky(c)
        if (photo == null) {
            drawSunMoon(c)
        }
        bg?.recycle()
        bg = out

        clouds?.recycle()
        clouds = if (photo == null || kind != "clear") makeClouds() else null

        person?.recycle()
        person = null
        if (mode == "cutout") {
            val f = cutoutFile(ctx)
            if (f.exists()) person = try { BitmapFactory.decodeFile(f.path) } catch (e: Throwable) { null }
            person?.let { pb ->
                val s = min(h * 0.74f / pb.height, w * 1.05f / pb.width)
                personM = Matrix().apply {
                    postScale(s, s)
                    postTranslate((w - pb.width * s) / 2f, h - pb.height * s)
                }
            }
        }
        seedParticles()
        text.typeface = try { Fonts.get(ctx, Look.s(prefs, "month_font"), 400) } catch (e: Throwable) { null }
        text.textSize = 17f * d
    }

    // ------------------------------------------------------------ still layers

    private fun drawPhoto(c: Canvas, photo: Bitmap) {
        val s = max(w.toFloat() / photo.width, h.toFloat() / photo.height)
        val m = Matrix().apply { postScale(s, s); postTranslate((w - photo.width * s) / 2f, (h - photo.height * s) / 2f) }
        val pp = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = WallpaperStore.toneFilter(Look.s(prefs, "tone_style"), Look.i(prefs, "tone") / 100f)
        }
        c.drawBitmap(photo, m, pp)
        // The weather sets the mood: darker at night and in storms, softer in fog.
        val dim = when {
            !isDay -> 0.45f
            kind == "storm" -> 0.4f
            kind == "rain" || kind == "cloudy" -> 0.22f
            kind == "fog" -> 0.15f
            else -> 0.08f
        }
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(alpha(0xFF000000.toInt(), dim + 0.15f), alpha(0xFF000000.toInt(), dim), alpha(0xFF000000.toInt(), dim + 0.25f)), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        if (kind == "fog") {
            p.shader = null; p.color = alpha(mix(accent[2], 0xFFB8B4AC.toInt(), 0.6f), 0.28f)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        }
        p.shader = null
    }

    private fun drawSky(c: Canvas) {
        val black = 0xFF070605.toInt()
        val wet = kind in setOf("cloudy", "rain", "drizzle", "storm")
        val stops: IntArray = when {
            kind == "fog" -> intArrayOf(0xFF1B1916.toInt(), mix(0xFF2C2924.toInt(), accent[0], 0.25f), mix(0xFF3A3630.toInt(), accent[1], 0.2f), 0xFF14120F.toInt())
            kind == "snow" -> intArrayOf(0xFF0E1013.toInt(), mix(0xFF2A2E34.toInt(), accent[2], 0.15f), mix(0xFF5A5E64.toInt(), accent[2], 0.3f), 0xFF0E0E0F.toInt())
            !isDay -> intArrayOf(0xFF020203.toInt(), 0xFF07070A.toInt(), mix(black, accent[0], if (wet) 0.18f else 0.32f), black)
            wet -> intArrayOf(0xFF0B0B0C.toInt(), mix(0xFF1A1A1B.toInt(), accent[0], 0.25f), mix(0xFF3A362F.toInt(), accent[1], 0.3f), black)
            else -> intArrayOf(0xFF0E0B07.toInt(), mix(black, accent[0], 0.55f), mix(accent[0], accent[2], 0.45f), black)
        }
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), stops, floatArrayOf(0f, 0.42f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        if (mode == "scene" || mode == "cutout") drawHills(c)
    }

    private fun drawSunMoon(c: Canvas) {
        if (kind in setOf("rain", "storm", "fog", "snow", "drizzle")) return
        val cx = w * 0.72f
        if (isDay) {
            val cy = h * 0.3f
            val glow = if (kind == "cloudy") 0.25f else 0.6f
            p.shader = RadialGradient(cx, cy, w * 0.75f, intArrayOf(alpha(accent[2], glow), alpha(accent[1], glow * 0.35f), 0x00000000), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, w * 0.75f, p)
            if (kind != "cloudy") {
                p.shader = RadialGradient(cx, cy, w * 0.075f, intArrayOf(0xFFFFFBEF.toInt(), accent[2], alpha(accent[1], 0f)), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(cx, cy, w * 0.075f, p)
            }
        } else if (kind != "cloudy") {
            val cy = h * 0.22f
            val r = w * 0.055f
            p.shader = RadialGradient(cx, cy, r * 6, intArrayOf(alpha(accent[2], 0.22f), 0x00000000), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r * 6, p)
            p.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.3f, r * 1.3f, intArrayOf(0xFFFFF8E8.toInt(), mix(accent[2], 0xFFFFFFFF.toInt(), 0.3f)), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r, p)
            // Crescent: the night sky bites into the moon.
            p.shader = null; p.color = 0xFF050506.toInt()
            c.drawCircle(cx + r * 0.42f, cy - r * 0.18f, r * 0.86f, p)
        }
        p.shader = null
    }

    private fun drawHills(c: Canvas) {
        val seed = Look.s(prefs, "lock_place").hashCode()
        val layers = listOf(
            Triple(0.68f, 0.5f, 0.06f), // far
            Triple(0.76f, 0.75f, 0.05f),
            Triple(0.85f, 1f, 0.045f)   // near
        )
        val horizon = when {
            !isDay -> mix(0xFF070605.toInt(), accent[0], 0.25f)
            kind == "snow" -> 0xFF3A3D42.toInt()
            else -> mix(0xFF1C1812.toInt(), accent[0], 0.45f)
        }
        layers.forEachIndexed { li, (base, dark, amp) ->
            val r = Random(seed + li * 977)
            val ph = DoubleArray(4) { r.nextDouble() * 6.28 }
            val fr = doubleArrayOf(1.3, 2.7, 5.1, 9.7)
            val am = doubleArrayOf(1.0, 0.5, 0.22, 0.1)
            val path = Path()
            val n = 90
            fun yAt(i: Int): Float {
                val x = i.toDouble() / n
                var v = 0.0
                for (k in 0..3) v += am[k] * sin(x * fr[k] * PI + ph[k])
                return (h * base - h * amp * v.toFloat()).toFloat()
            }
            path.moveTo(0f, h.toFloat())
            for (i in 0..n) path.lineTo(w * i / n.toFloat(), yAt(i))
            path.lineTo(w.toFloat(), h.toFloat()); path.close()
            val col = mix(horizon, 0xFF040302.toInt(), dark)
            p.shader = LinearGradient(0f, h * (base - amp * 2), 0f, h.toFloat(), intArrayOf(col, 0xFF030202.toInt()), null, Shader.TileMode.CLAMP)
            c.drawPath(path, p)
            // Rim light along the ridge, brightest towards the sun.
            val ridge = Path()
            ridge.moveTo(0f, yAt(0))
            for (i in 1..n) ridge.lineTo(w * i / n.toFloat(), yAt(i))
            line.style = Paint.Style.STROKE
            line.strokeWidth = (if (li == 2) 1.6f else 1f) * d
            val a = (if (isDay) 0.75f else 0.4f) * (0.5f + li * 0.25f)
            line.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(alpha(accent[1], a * 0.3f), alpha(accent[2], a), alpha(accent[1], a * 0.5f)), floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP)
            c.drawPath(ridge, line)
            line.shader = null
        }
        p.shader = null
    }

    /** A soft, horizontally repeating cloud layer from layered noise. */
    private fun makeClouds(): Bitmap? {
        val cover = when (kind) {
            "clear" -> 0.12f; "partly" -> 0.42f; "cloudy" -> 0.78f; "fog" -> 0.5f
            "drizzle" -> 0.7f; "rain" -> 0.85f; "storm" -> 0.95f; "snow" -> 0.75f; else -> 0.5f
        }
        val gw = 96; val gh = 40
        val r = Random(Look.s(prefs, "lock_place").hashCode() + kind.hashCode())
        val lat = Array(4) { o -> val s = 1 shl (o + 2); FloatArray((s + 1) * (s / 2 + 2)) { r.nextFloat() } }
        fun noise(x: Float, y: Float, o: Int): Float {
            val s = 1 shl (o + 2)
            val cols = s; val rows = s / 2 + 1
            val fx = x * cols; val fy = y * rows
            val x0 = floor(fx).toInt(); val y0 = floor(fy).toInt()
            val tx = fx - x0; val ty = fy - y0
            fun at(i: Int, j: Int) = lat[o][((j.coerceIn(0, rows)) * (s + 1)) + ((i % cols + cols) % cols)]
            val sx = tx * tx * (3 - 2 * tx); val sy = ty * ty * (3 - 2 * ty)
            val a = at(x0, y0) + (at(x0 + 1, y0) - at(x0, y0)) * sx
            val b = at(x0, y0 + 1) + (at(x0 + 1, y0 + 1) - at(x0, y0 + 1)) * sx
            return a + (b - a) * sy
        }
        val dark = !isDay || kind in setOf("rain", "storm", "drizzle")
        val lit = if (dark) mix(0xFF2A2724.toInt(), accent[1], 0.25f) else mix(accent[2], 0xFFFFFFFF.toInt(), 0.35f)
        val shadow = if (dark) 0xFF0E0D0C.toInt() else mix(0xFF4A443A.toInt(), accent[0], 0.4f)
        val px = IntArray(gw * gh)
        for (y in 0 until gh) for (x in 0 until gw) {
            val u = x / gw.toFloat(); val v = y / gh.toFloat()
            var n = 0f; var a = 0.55f
            for (o in 0..3) { n += a * noise(u, v, o); a *= 0.5f }
            n /= 1.03f
            val top = (v / 0.25f).coerceIn(0f, 1f)
            val edge = top * top * (3 - 2 * top) * (1f - v.pow(1.6f)) // soft at the top, thinner towards the bottom
            val dens = ((n - (1f - cover)) / 0.32f).coerceIn(0f, 1f) * edge
            val light = (1f - v) * 0.7f + (n - 0.4f)
            val col = mix(shadow, lit, light.coerceIn(0f, 1f))
            px[y * gw + x] = alpha(col, dens * 0.92f)
        }
        val small = Bitmap.createBitmap(px, gw, gh, Bitmap.Config.ARGB_8888)
        val big = Bitmap.createScaledBitmap(small, w * 2, (h * 0.55f).toInt().coerceAtLeast(8), true)
        small.recycle()
        return big
    }

    private fun seedParticles() {
        val dropCount = (when (kind) { "drizzle" -> 120; "rain" -> 260; "storm" -> 380; else -> 0 } * strength).toInt()
        drops = FloatArray(dropCount * 4) { 0f }
        for (i in 0 until dropCount) {
            drops[i * 4] = rnd.nextFloat() * w
            drops[i * 4 + 1] = rnd.nextFloat() * h
            drops[i * 4 + 2] = (if (kind == "drizzle") 0.015f else 0.035f + rnd.nextFloat() * 0.03f) * h
            drops[i * 4 + 3] = (1.2f + rnd.nextFloat() * 1.1f) * h
        }
        val flakeCount = (if (kind == "snow") 170 else 0) * strength
        flakes = FloatArray(flakeCount.toInt() * 5)
        for (i in 0 until flakeCount.toInt()) {
            flakes[i * 5] = rnd.nextFloat() * w
            flakes[i * 5 + 1] = rnd.nextFloat() * h
            flakes[i * 5 + 2] = (0.8f + rnd.nextFloat() * 2.2f) * d
            flakes[i * 5 + 3] = (0.05f + rnd.nextFloat() * 0.1f) * h
            flakes[i * 5 + 4] = rnd.nextFloat() * 6.28f
        }
        val starCount = if (!isDay && kind in setOf("clear", "partly") && mode != "photo") 150 else 0
        stars = FloatArray(starCount * 4)
        for (i in 0 until starCount) {
            stars[i * 4] = rnd.nextFloat() * w
            stars[i * 4 + 1] = rnd.nextFloat() * h * 0.62f
            stars[i * 4 + 2] = (0.4f + rnd.nextFloat().pow(3) * 1.4f) * d
            stars[i * 4 + 3] = rnd.nextFloat() * 6.28f
        }
    }

    // ------------------------------------------------------------ each frame

    private var lastT = 0f

    fun draw(c: Canvas, t: Float) {
        val b = bg ?: return
        val dt = (t - lastT).coerceIn(0f, 0.1f)
        lastT = t
        c.drawBitmap(b, 0f, 0f, null)

        // Stars twinkle.
        for (i in stars.indices step 4) {
            val tw = 0.55f + 0.45f * sin(t * (0.8f + (i % 7) * 0.2f) + stars[i + 3])
            p.color = alpha(mix(accent[2], 0xFFFFFFFF.toInt(), 0.5f), tw)
            c.drawCircle(stars[i], stars[i + 1], stars[i + 2], p)
        }
        // Slow sun rays on clear days.
        if (isDay && kind in setOf("clear", "partly") && mode != "photo") {
            val cx = w * 0.72f; val cy = h * 0.3f
            c.save(); c.rotate(t * 1.5f, cx, cy)
            p.shader = RadialGradient(cx, cy, w * 0.9f, intArrayOf(alpha(accent[2], 0.10f * strength), 0x00000000), null, Shader.TileMode.CLAMP)
            for (k in 0 until 9) {
                val a0 = k * 40.0 * PI / 180
                val path = Path().apply {
                    moveTo(cx, cy)
                    lineTo(cx + (cos(a0) * w).toFloat(), cy + (sin(a0) * w).toFloat())
                    lineTo(cx + (cos(a0 + 0.12) * w).toFloat(), cy + (sin(a0 + 0.12) * w).toFloat())
                    close()
                }
                c.drawPath(path, p)
            }
            p.shader = null
            c.restore()
        }
        // Two cloud layers drifting at different speeds.
        clouds?.let { cl ->
            val speed = (6f + wind.toFloat() * 0.8f) * d
            // (speed factor, opacity, top as a share of the screen) for a far and a near layer.
            for (layer in arrayOf(floatArrayOf(0.6f, 0.75f, 0.02f), floatArrayOf(1f, 0.55f, 0.16f))) {
                val off = -((t * speed * layer[0]) % cl.width)
                bmpPaint.alpha = (layer[1] * 255 * (if (mode == "photo") 0.45f else 1f)).toInt()
                val top = h * layer[2]
                c.drawBitmap(cl, off, top, bmpPaint)
                c.drawBitmap(cl, off + cl.width, top, bmpPaint)
            }
            bmpPaint.alpha = 255
        }
        // Fog banks.
        if (kind == "fog") {
            for (k in 0 until 3) {
                val y = h * (0.45f + k * 0.16f)
                val x = ((t * (8f + k * 5f) * d) % (w * 2f)) - w
                p.shader = RadialGradient(x + w / 2f, y, w * 0.9f, intArrayOf(alpha(mix(0xFFBDB7AC.toInt(), accent[2], 0.3f), 0.22f * strength), 0x00000000), null, Shader.TileMode.CLAMP)
                c.save(); c.scale(1f, 0.28f, 0f, y); c.drawCircle(x + w / 2f, y, w * 0.9f, p); c.restore()
            }
            p.shader = null
        }

        val front = person
        if (front != null) {
            drawPrecip(c, t, dt, 0, 2) // behind you
            c.drawBitmap(front, personM, bmpPaint)
            drawPrecip(c, t, dt, 1, 2) // in front
        } else {
            drawPrecip(c, t, dt, 0, 1)
        }
        drawLightning(c, t)

        if (showText && label.isNotEmpty()) {
            text.shader = Finish.shader(Look.s(prefs, "icon_finish"), w * 0.3f, 0f, w * 0.7f, 0f)
            text.setShadowLayer(6f * d, 0f, 1f * d, 0xAA000000.toInt())
            c.drawText(label, w / 2f, h * 0.8f, text)
        }
    }

    /** Rain and snow, split into layers so some falls in front of a cut-out person. */
    private fun drawPrecip(c: Canvas, t: Float, dt: Float, layer: Int, layers: Int) {
        if (drops.isNotEmpty()) {
            val slant = (wind.toFloat() * 0.012f).coerceIn(0f, 0.35f)
            line.style = Paint.Style.STROKE
            line.strokeWidth = (if (kind == "drizzle") 0.8f else 1.1f) * d
            val n = drops.size / 4
            for (i in 0 until n) {
                if (i % layers != layer) continue
                var y = drops[i * 4 + 1] + drops[i * 4 + 3] * dt
                var x = drops[i * 4] + drops[i * 4 + 3] * dt * slant
                if (y > h) { y -= h + drops[i * 4 + 2]; x = rnd.nextFloat() * w }
                if (x > w) x -= w
                drops[i * 4] = x; drops[i * 4 + 1] = y
                val len = drops[i * 4 + 2]
                line.shader = LinearGradient(x, y - len, x, y, alpha(accent[2], 0f), alpha(mix(accent[2], 0xFFFFFFFF.toInt(), 0.4f), 0.5f * (0.6f + layer * 0.4f)), Shader.TileMode.CLAMP)
                c.drawLine(x - len * slant, y - len, x, y, line)
            }
            line.shader = null
        }
        if (flakes.isNotEmpty()) {
            val n = flakes.size / 5
            for (i in 0 until n) {
                if (i % layers != layer) continue
                var y = flakes[i * 5 + 1] + flakes[i * 5 + 3] * dt
                if (y > h + 4) y = -4f
                flakes[i * 5 + 1] = y
                val x = flakes[i * 5] + sin(t * 0.8f + flakes[i * 5 + 4]) * 14f * d
                p.color = alpha(mix(0xFFFFFFFF.toInt(), accent[2], 0.25f), 0.85f)
                c.drawCircle((x + w) % w, y, flakes[i * 5 + 2], p)
            }
        }
    }

    private fun drawLightning(c: Canvas, t: Float) {
        if (kind != "storm") return
        if (t > nextBolt) {
            boltStart = t
            nextBolt = t + 5f + rnd.nextFloat() * 8f
            bolt = Path().apply {
                var x = w * (0.2f + rnd.nextFloat() * 0.6f); var y = 0f
                moveTo(x, y)
                while (y < h * 0.62f) {
                    x += (rnd.nextFloat() - 0.5f) * w * 0.12f
                    y += h * (0.03f + rnd.nextFloat() * 0.05f)
                    lineTo(x, y)
                }
            }
        }
        val age = t - boltStart
        if (age in 0f..0.6f) {
            val flash = (1f - age / 0.6f).pow(2) * strength
            p.shader = null
            p.color = alpha(mix(accent[2], 0xFFFFFFFF.toInt(), 0.7f), 0.28f * flash)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            if (age < 0.22f) bolt?.let {
                line.style = Paint.Style.STROKE; line.shader = null
                line.strokeWidth = 5f * d; line.color = alpha(accent[2], 0.35f); c.drawPath(it, line)
                line.strokeWidth = 1.6f * d; line.color = 0xF2FFFFFF.toInt(); c.drawPath(it, line)
            }
        }
    }

    fun recycle() {
        bg?.recycle(); bg = null
        clouds?.recycle(); clouds = null
        person?.recycle(); person = null
    }

    @Suppress("unused")
    private fun near(a: Float, b: Float) = abs(a - b) < 0.001f
}
