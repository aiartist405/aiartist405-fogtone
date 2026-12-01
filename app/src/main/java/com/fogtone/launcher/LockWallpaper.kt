package com.fogtone.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Fogtone's weather lock screen, as a live wallpaper. Android draws its own clock and
 * notifications on top. It only animates while you can see it, and checks the weather
 * at most every 30 minutes.
 */
class LockWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = LockEngine()

    inner class LockEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val prefs = getSharedPreferences(AppRepo.PREFS, MODE_PRIVATE)
        private val scene = LockScene(this@LockWallpaperService, prefs)
        private val thread = HandlerThread("fogtone-lock").apply { start() }
        private val handler = Handler(thread.looper)
        private val net = Executors.newSingleThreadExecutor()
        private var visible = false
        private var width = 0
        private var height = 0
        private val start = SystemClock.uptimeMillis()
        private var dirty = true

        private val frame = object : Runnable {
            override fun run() {
                drawFrame()
                if (visible) handler.postDelayed(this, 33)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            prefs.registerOnSharedPreferenceChangeListener(this)
            setTouchEventsEnabled(false)
        }

        override fun onDestroy() {
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            visible = false
            handler.removeCallbacksAndMessages(null)
            handler.post { scene.recycle() }
            thread.quitSafely()
            net.shutdown()
            super.onDestroy()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
            super.onSurfaceChanged(holder, format, w, h)
            width = w; height = h
            dirty = true
            handler.post { drawFrame() }
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            handler.removeCallbacks(frame)
            if (v) {
                refreshWeather()
                handler.post(frame)
            }
        }

        override fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) {
            if (key == null || key.startsWith("lock_") || key.startsWith("wx_") || key == "icon_finish" || key == "tone_style" || key == "tone" || key == "month_font") {
                dirty = true
                if (key == "lock_place") refreshWeather(force = true)
            }
        }

        private fun refreshWeather(force: Boolean = false) {
            if (!force && !Weather.isStale(prefs)) return
            net.execute {
                if (Weather.fetch(prefs) != null) dirty = true
            }
        }

        private fun drawFrame() {
            val holder = surfaceHolder ?: return
            if (width == 0 || height == 0) return
            if (dirty) {
                dirty = false
                try { scene.build(width, height) } catch (e: Throwable) { }
            }
            val c = try { holder.lockHardwareCanvas() } catch (e: Throwable) { try { holder.lockCanvas() } catch (e2: Throwable) { null } } ?: return
            try {
                c.drawColor(Color.BLACK)
                scene.draw(c, (SystemClock.uptimeMillis() - start) / 1000f)
            } catch (e: Throwable) {
            } finally {
                try { holder.unlockCanvasAndPost(c) } catch (e: Throwable) { }
            }
        }
    }
}

/** Cuts the person out of your lock-screen photo, on the phone (nothing is uploaded). */
object LockCutout {
    fun run(ctx: Context, done: (Boolean) -> Unit) {
        val src = WallpaperStore.loadSlot(ctx, LockScene.PHOTO_SLOT)
        if (src == null) { done(false); return }
        // Work on a sensibly sized copy.
        val s = 1280f / max(src.width, src.height)
        val img = if (s < 1f) Bitmap.createScaledBitmap(src, (src.width * s).toInt(), (src.height * s).toInt(), true) else src
        val seg = try {
            Segmentation.getClient(
                SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build()
            )
        } catch (e: Throwable) {
            done(false); return
        }
        seg.process(InputImage.fromBitmap(img, 0))
            .addOnSuccessListener { mask ->
                Executors.newSingleThreadExecutor().execute {
                    val ok = try {
                        val mw = mask.width; val mh = mask.height
                        val buf = mask.buffer
                        buf.rewind()
                        val scaled = if (img.width != mw || img.height != mh) Bitmap.createScaledBitmap(img, mw, mh, true) else img
                        val px = IntArray(mw * mh)
                        scaled.getPixels(px, 0, mw, 0, 0, mw, mh)
                        var minX = mw; var minY = mh; var maxX = 0; var maxY = 0
                        for (i in 0 until mw * mh) {
                            val conf = buf.float
                            // Soft edge: fully kept above 0.7, faded between 0.35 and 0.7.
                            val a = ((conf - 0.35f) / 0.35f).coerceIn(0f, 1f)
                            px[i] = (px[i] and 0x00FFFFFF) or ((a * 255).toInt() shl 24)
                            if (a > 0.5f) {
                                val x = i % mw; val y = i / mw
                                if (x < minX) minX = x; if (x > maxX) maxX = x
                                if (y < minY) minY = y; if (y > maxY) maxY = y
                            }
                        }
                        if (maxX <= minX || maxY <= minY) false else {
                            val full = Bitmap.createBitmap(px, mw, mh, Bitmap.Config.ARGB_8888)
                            // Trim to the person, keeping everything down to the bottom edge.
                            val pad = 6
                            val x0 = (minX - pad).coerceAtLeast(0); val y0 = (minY - pad).coerceAtLeast(0)
                            val cut = Bitmap.createBitmap(full, x0, y0, (maxX + pad).coerceAtMost(mw - 1) - x0, mh - y0)
                            File(ctx.filesDir, "lock_cutout.png").outputStream().use { cut.compress(Bitmap.CompressFormat.PNG, 100, it) }
                            true
                        }
                    } catch (e: Throwable) {
                        false
                    }
                    try { seg.close() } catch (e: Throwable) { }
                    android.os.Handler(android.os.Looper.getMainLooper()).post { done(ok) }
                }
            }
            .addOnFailureListener {
                try { seg.close() } catch (e: Throwable) { }
                done(false)
            }
    }

    fun has(ctx: Context) = File(ctx.filesDir, "lock_cutout.png").exists()

    @Suppress("unused")
    private fun decode(f: File): Bitmap? = BitmapFactory.decodeFile(f.path)
}
