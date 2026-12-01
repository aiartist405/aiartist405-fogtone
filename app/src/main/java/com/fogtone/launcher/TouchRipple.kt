package com.fogtone.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator

/** Draws soft gold rings that spread out from where you touch. */
class RippleOverlay(ctx: Context) : View(ctx) {

    private class Ring(val x: Float, val y: Float, val start: Long)

    private val rings = ArrayList<Ring>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val density = ctx.resources.displayMetrics.density
    private val duration = 700L
    var color: Int = 0xFFF3D4A4.toInt()

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun ripple(x: Float, y: Float) {
        if (rings.size > 6) rings.removeAt(0)
        rings.add(Ring(x, y, SystemClock.uptimeMillis()))
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.uptimeMillis()
        val it = rings.iterator()
        while (it.hasNext()) {
            val r = it.next()
            val t = (now - r.start).toFloat() / duration
            if (t >= 1f) {
                it.remove()
                continue
            }
            val ease = 1f - (1f - t) * (1f - t) // ease-out
            val fade = 1f - t
            // Two rings: a bright one and a fainter echo behind it.
            drawRing(canvas, r, ease * 110f, fade * 0.55f, 2.2f)
            drawRing(canvas, r, ease * 70f, fade * 0.30f, 1.4f)
        }
        if (rings.isNotEmpty()) postInvalidateOnAnimation()
    }

    private fun drawRing(c: Canvas, r: Ring, radiusDp: Float, alpha: Float, widthDp: Float) {
        paint.color = color
        paint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        paint.strokeWidth = widthDp * density
        c.drawCircle(r.x, r.y, radiusDp * density, paint)
    }
}

/**
 * Android 13+: makes the wallpaper ripple like water where you touch, using a small
 * GPU shader. Silently does nothing on older phones or if the shader isn't supported.
 */
class WaterRipple(private val target: View) {

    private val shaderSrc = """
        uniform shader content;
        uniform float2 origin;
        uniform float progress;
        uniform float amp;
        uniform float speed;
        half4 main(float2 p) {
            float2 d = p - origin;
            float dist = length(d);
            float radius = progress * speed;
            float x = dist - radius;
            float band = 90.0;
            float env = exp(-(x * x) / (band * band)) * (1.0 - progress);
            float2 dir = d / max(dist, 0.001);
            float off = sin(x * 0.09) * amp * env;
            return content.eval(p + dir * off);
        }
    """.trimIndent()

    private var animator: ValueAnimator? = null

    fun ripple(x: Float, y: Float) {
        if (Build.VERSION.SDK_INT < 33) return
        try {
            val shader = RuntimeShader(shaderSrc)
            val density = target.resources.displayMetrics.density
            shader.setFloatUniform("origin", x, y)
            shader.setFloatUniform("amp", 7f * density)
            shader.setFloatUniform("speed", 260f * density)
            animator?.cancel()
            val a = ValueAnimator.ofFloat(0f, 1f)
            a.duration = 900
            a.interpolator = LinearInterpolator()
            a.addUpdateListener { va ->
                val p = va.animatedValue as Float
                shader.setFloatUniform("progress", p)
                target.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
                if (p >= 1f) target.setRenderEffect(null)
            }
            animator = a
            a.start()
        } catch (e: Throwable) {
            target.setRenderEffect(null)
        }
    }
}
