package com.fogtone.launcher

import android.animation.ValueAnimator
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Brings a still wallpaper to life (Android 13+). It looks at the photo once and finds sky and
 * clouds, leaves and bushes, and gold. Then, every frame, a GPU shader drifts and billows the
 * clouds, sways the leaves, and runs a soft glint through the gold. People and everything else
 * in the photo stay still.
 *
 * [source] is the ImageView holding the photo; [target] is the view the effect is applied to
 * (the same view, or a wrapper around it when the photo already has its own effect, like blur).
 */
class LivingWallpaper(
    private val source: ImageView,
    private val target: View,
    private val prefs: SharedPreferences
) {
    companion object {
        val SUPPORTED = Build.VERSION.SDK_INT >= 33
        private const val SCALE = 6f

        private const val SHADER = """
            uniform shader content;
            uniform shader mask;
            uniform float t;
            uniform float scale;
            uniform float2 size;
            uniform float dens;
            uniform float clouds;
            uniform float leaves;
            uniform float gold;

            float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
            float vnoise(float2 p) {
                float2 i = floor(p);
                float2 f = fract(p);
                float2 u = f * f * (3.0 - 2.0 * f);
                return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), u.x),
                           mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x), u.y);
            }
            float fbm(float2 p) {
                float v = 0.0;
                float a = 0.5;
                for (int k = 0; k < 4; k++) { v += a * vnoise(p); p = p * 2.03 + float2(17.0, 9.0); a *= 0.5; }
                return v;
            }

            half4 main(float2 p) {
                half4 m = mask.eval(p / scale);
                float cf = m.r * clouds;
                float lf = m.g * leaves;
                float gf = m.b * gold;
                float2 off = float2(0.0);

                // Leaves: each clump sways on its own little breeze.
                if (lf > 0.01) {
                    float n = vnoise(p * 0.018 / dens + float2(t * 0.35, t * 0.2));
                    float gust = 0.6 + 0.4 * sin(t * 0.5 + p.x * 0.002);
                    off += lf * gust * float2(sin(t * 1.6 + p.y * 0.03 / dens + n * 5.0),
                                              0.6 * cos(t * 1.25 + p.x * 0.028 / dens + n * 4.0)) * 2.4 * dens;
                }
                // Clouds: a slow flowing warp that drifts across the sky.
                if (cf > 0.01) {
                    float2 q = p * 0.0032 / dens + float2(t * 0.018, t * 0.004);
                    off += cf * float2(fbm(q) - 0.5, (fbm(q + 5.2) - 0.5) * 0.5) * 22.0 * dens;
                }
                half4 c = content.eval(p + off);

                // Soft wisps of cloud forming and drifting through the sky.
                if (cf > 0.01) {
                    float w = fbm(p * float2(0.0022, 0.0045) / dens + float2(-t * 0.022, t * 0.003));
                    w = smoothstep(0.52, 0.82, w);
                    c.rgb = mix(c.rgb, half3(0.98, 0.98, 1.0) * c.a, half(w * 0.32 * cf));
                }
                // Leaves catching the light now and then.
                if (lf > 0.01) {
                    float f = vnoise(p * 0.03 / dens + float2(0.0, t * 0.9));
                    c.rgb *= half(1.0 + lf * 0.07 * (f - 0.4));
                }
                // Gold: a glint that travels down the gold, plus tiny sparkles.
                if (gf > 0.01) {
                    float d = (p.y + p.x * 0.45) / size.y;
                    float pos = fract(t * 0.07) * 2.0 - 0.4;
                    float band = d - pos;
                    float shine = exp(-band * band * 70.0);
                    float2 cell = floor(p / (14.0 * dens));
                    float r = hash(cell);
                    float tw = pow(max(0.0, sin(t * (1.5 + r * 2.0) + r * 40.0)), 24.0) * step(0.9, r);
                    c.rgb += half3(1.0, 0.9, 0.7) * half(gf * (shine * 0.42 + tw * 0.55)) * c.a;
                }
                return c;
            }
        """
    }

    private var shader: RuntimeShader? = null
    private var maskBmp: Bitmap? = null
    private var animator: ValueAnimator? = null
    private var lastFrame = 0L
    private val start = SystemClock.uptimeMillis()
    private var maskFor: Any? = null
    private var wantRunning = false

    private fun on(k: String) = Look.b(prefs, k)

    val enabled: Boolean
        get() = SUPPORTED && on("motion_on") && (on("motion_clouds") || on("motion_leaves") || on("motion_gold"))

    /** Call when the photo or the view size changes. */
    fun invalidateMask() {
        maskFor = null
        if (wantRunning) start()
    }

    fun start() {
        wantRunning = true
        if (!enabled) { stopInternal(); return }
        if (target.width == 0 || target.height == 0) { target.post { if (wantRunning) start() }; return }
        val ok = try { buildMaskIfNeeded() } catch (e: Throwable) { false }
        if (!ok) { stopInternal(); return }
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 10_000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { frame() }
            start()
        }
    }

    fun stop() {
        wantRunning = false
        stopInternal()
    }

    private fun stopInternal() {
        animator?.cancel()
        animator = null
        if (SUPPORTED) try { target.setRenderEffect(null) } catch (e: Exception) { }
    }

    private fun frame() {
        val now = SystemClock.uptimeMillis()
        if (now - lastFrame < 33) return // ~30 fps is plenty for slow motion and kinder to the battery.
        lastFrame = now
        val sh = shader ?: return
        val speed = Look.i(prefs, "motion_speed") / 100f
        val strength = Look.i(prefs, "motion_strength") / 100f
        sh.setFloatUniform("t", (now - start) / 1000f * speed)
        sh.setFloatUniform("size", target.width.toFloat(), target.height.toFloat())
        sh.setFloatUniform("clouds", if (on("motion_clouds")) strength * 1.4f else 0f)
        sh.setFloatUniform("leaves", if (on("motion_leaves")) strength * 1.4f else 0f)
        sh.setFloatUniform("gold", if (on("motion_gold")) strength * 1.3f else 0f)
        try {
            target.setRenderEffect(RenderEffect.createRuntimeShaderEffect(sh, "content"))
        } catch (e: Exception) {
            stopInternal()
        }
    }

    /** Finds sky/clouds (red channel), leaves (green) and gold (blue) in a small copy of the photo as it is shown. */
    private fun buildMaskIfNeeded(): Boolean {
        val d = source.drawable as? BitmapDrawable ?: return false
        val bmp = d.bitmap ?: return false
        val key = Triple(bmp, target.width, target.height)
        if (maskFor == key && shader != null) return true

        val w = max(8, (target.width / SCALE).toInt())
        val h = max(8, (target.height / SCALE).toInt())
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(small)
        c.scale(1 / SCALE, 1 / SCALE)
        c.concat(Matrix(source.imageMatrix))
        c.drawBitmap(bmp, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        small.recycle()

        val sky = FloatArray(w * h)
        val leaf = FloatArray(w * h)
        val gld = FloatArray(w * h)
        val cloudCandidate = BooleanArray(w * h)
        val hsv = FloatArray(3)
        val queue = ArrayDeque<Int>()
        for (i in px.indices) {
            val p = px[i]
            val r = Color.red(p); val g = Color.green(p); val b = Color.blue(p)
            Color.RGBToHSV(r, g, b, hsv)
            val hue = hsv[0]; val s = hsv[1]; val v = hsv[2]
            val y = i / w
            val upper = y < h * 0.6f
            // Blue sky: cool, fairly bright, in the upper part of the picture.
            if (upper && b > r + 18 && b >= g - 4 && v > 0.45f && hue in 185f..240f) { sky[i] = 1f; queue.add(i) }
            // White/grey cloud: pale and slightly cool (warm-white hair and skin don't qualify). Only kept if it touches blue sky (below).
            else if (upper && s < 0.2f && v > 0.62f && b >= r + 3) cloudCandidate[i] = true
            // Leaves and bushes.
            if (hue in 65f..170f && s > 0.18f && v > 0.1f && g >= r) leaf[i] = min(1f, (s - 0.18f) * 4f + 0.4f)
            // Gold: warm yellow, rich and bright (skin tones sit lower on the hue wheel and are left alone).
            if (hue in 34f..60f && s > 0.2f && v > 0.42f) gld[i] = min(1f, (v - 0.42f) * 2.2f + 0.3f)
        }
        // Clouds: grow from the blue sky into touching pale areas.
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val x = i % w; val y = i / w
            for ((dx, dy) in arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                val nx = x + dx; val ny = y + dy
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                val j = ny * w + nx
                if (cloudCandidate[j] && sky[j] == 0f) { sky[j] = 1f; queue.add(j) }
            }
        }
        // Blobs of sky that are too small are probably not sky (a white shirt, a reflection).
        var skyCount = 0
        for (v in sky) if (v > 0f) skyCount++
        if (skyCount < w * h / 60) java.util.Arrays.fill(sky, 0f)

        blur(sky, w, h); blur(leaf, w, h); blur(gld, w, h)
        val out = IntArray(w * h)
        for (i in out.indices) {
            out[i] = Color.argb(255, (sky[i] * 255).toInt().coerceIn(0, 255), (leaf[i] * 255).toInt().coerceIn(0, 255), (gld[i] * 255).toInt().coerceIn(0, 255))
        }
        maskBmp?.recycle()
        val m = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        maskBmp = m

        val sh = RuntimeShader(SHADER)
        val ms = BitmapShader(m, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        ms.filterMode = BitmapShader.FILTER_MODE_LINEAR
        sh.setInputShader("mask", ms)
        sh.setFloatUniform("scale", SCALE)
        sh.setFloatUniform("dens", target.resources.displayMetrics.density / 2.6f)
        shader = sh
        maskFor = key
        return true
    }

    /** Soft edges so moving areas fade into still ones. */
    private fun blur(a: FloatArray, w: Int, h: Int) {
        val tmp = FloatArray(a.size)
        repeat(3) {
            for (y in 0 until h) for (x in 0 until w) {
                var s = 0f; var n = 0
                for (k in -2..2) { val xx = x + k; if (xx in 0 until w) { s += a[y * w + xx]; n++ } }
                tmp[y * w + x] = s / n
            }
            for (y in 0 until h) for (x in 0 until w) {
                var s = 0f; var n = 0
                for (k in -2..2) { val yy = y + k; if (yy in 0 until h) { s += tmp[yy * w + x]; n++ } }
                a[y * w + x] = s / n
            }
        }
    }
}

/** A soft gold-white glint that sweeps across a widget every so often. */
class WidgetShine(ctx: android.content.Context, private val prefs: SharedPreferences) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pos = -1f
    private var anim: ValueAnimator? = null
    private val next = Runnable { sweep() }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun on() = Look.b(prefs, "motion_on") && Look.b(prefs, "motion_shine")

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        schedule(Random.nextLong(1500, 6000))
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(next)
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    private fun schedule(delay: Long) {
        removeCallbacks(next)
        postDelayed(next, delay)
    }

    private fun sweep() {
        if (!isShown || !on() || width == 0) { schedule(5000); return }
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1500
            interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
            doOnEnd { pos = -1f; invalidate(); schedule(Random.nextLong(6000, 11000)) }
            start()
        }
    }

    private fun ValueAnimator.doOnEnd(f: () -> Unit) = addListener(object : android.animation.AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: android.animation.Animator) = f()
    })

    override fun onDraw(c: Canvas) {
        if (pos < 0f) return
        val w = width.toFloat()
        val h = height.toFloat()
        val band = max(w, h) * 0.35f
        val x = -band + (w + h + band * 2) * pos
        val strength = Look.i(prefs, "motion_strength") / 100f
        val a = (0x46 * min(1.4f, strength * 1.4f)).toInt().coerceIn(0, 255)
        paint.shader = LinearGradient(
            x - band, 0f, x, band,
            intArrayOf(0x00FFFFFF, (a shl 24) or 0xFFF1D0, 0x00FFFFFF),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, paint)
    }
}
