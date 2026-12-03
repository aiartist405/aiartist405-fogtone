package com.fogtone.launcher

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.widget.RemoteViews
import android.widget.Toast

/**
 * A stand-alone brushed-gold power button for Proton VPN. It glows when the phone has a VPN
 * running. A tap runs Proton's own "Quick connect" or "Disconnect" shortcut (Fogtone can do
 * that because it's your home screen), or opens Proton VPN if it has no such shortcut.
 */
object Vpn {
    const val PKG = "ch.protonvpn.android"

    fun isOn(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    } catch (e: Exception) {
        false
    }

    fun refresh(ctx: Context) {
        PowerSkin.refreshAll()
        val m = AppWidgetManager.getInstance(ctx)
        val ids = m.getAppWidgetIds(ComponentName(ctx, VpnWidget::class.java))
        if (ids.isNotEmpty()) VpnWidget.update(ctx, m, ids)
    }

    /** The brushed gold disc, lit and glowing when on, dimmer when off. */
    fun button(ctx: Context, on: Boolean, finish: String, black: Boolean = false): Bitmap {
        val size = (ctx.resources.displayMetrics.density * 120).toInt()
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val cx = size / 2f
        // Black: the same brushed metal, in graphite.
        val pal = if (black) intArrayOf(0xFF050505.toInt(), 0xFF262626.toInt(), 0xFF6E6E6E.toInt()) else LockScene.palette(finish) // deep, mid, light
        val r = size * 0.4f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun dim(col: Int) = if (on) col else LockScene.mix(col, 0xFF000000.toInt(), 0.38f)

        // Glow when connected; a soft shadow either way.
        if (on) {
            val gl = if (black) 0xFFBFBFBF.toInt() else pal[2]
            p.shader = RadialGradient(cx, cx, size / 2f, intArrayOf(LockScene.alpha(gl, if (black) 0.35f else 0.55f), LockScene.alpha(gl, 0.12f), 0x00000000), floatArrayOf(0.55f, 0.8f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cx, size / 2f, p)
        }
        p.shader = null
        p.color = 0x99000000.toInt()
        p.maskFilter = BlurMaskFilter(size * 0.03f, BlurMaskFilter.Blur.NORMAL)
        c.drawCircle(cx, cx + size * 0.02f, r * 1.02f, p)
        p.maskFilter = null
        p.color = Color.BLACK // back to fully opaque, so the metal isn't see-through

        // Outer bevel ring: brushed metal (sweep) with light from the top-left.
        p.shader = SweepGradient(cx, cx, intArrayOf(dim(pal[2]), dim(pal[1]), dim(pal[0]), dim(pal[1]), dim(pal[2]), dim(pal[1]), dim(pal[0]), dim(pal[1]), dim(pal[2])), null)
        c.drawCircle(cx, cx, r, p)
        p.shader = LinearGradient(cx - r, cx - r, cx + r, cx + r, intArrayOf(0x66FFFFFF, 0x00FFFFFF, 0x55000000), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cx, r, p)
        // Inner face: finer brushed metal, slightly recessed.
        val ri = r * 0.84f
        p.shader = SweepGradient(cx, cx, intArrayOf(dim(pal[1]), dim(pal[2]), dim(pal[1]), dim(pal[0]), dim(pal[1]), dim(pal[2]), dim(pal[1]), dim(pal[0]), dim(pal[1])), null)
        c.drawCircle(cx, cx, ri, p)
        p.shader = LinearGradient(cx, cx - ri, cx, cx + ri, intArrayOf(0x33000000, 0x00000000, 0x40FFFFFF), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cx, ri, p)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = size * 0.008f; color = 0x66000000 }
        c.drawCircle(cx, cx, ri, edge)
        c.drawCircle(cx, cx, r, edge)

        // Power symbol, engraved (dark) with a light lip below; bright when on.
        val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = size * 0.055f
        }
        val gr = ri * 0.5f
        val arc = RectF(cx - gr, cx - gr, cx + gr, cx + gr)
        fun drawGlyph(col: Int, dy: Float) {
            glyph.color = col
            c.drawArc(RectF(arc.left, arc.top + dy, arc.right, arc.bottom + dy), -60f, 300f, false, glyph)
            c.drawLine(cx, cx - gr * 1.15f + dy, cx, cx - gr * 0.15f + dy, glyph)
        }
        if (on) {
            // On: the power symbol lights up white, with a soft glow.
            glyph.maskFilter = BlurMaskFilter(size * 0.025f, BlurMaskFilter.Blur.NORMAL)
            drawGlyph(LockScene.alpha(0xFFFFFFFF.toInt(), 0.85f), 0f)
            glyph.maskFilter = null
            drawGlyph(0xFFFFFFFF.toInt(), 0f)
        } else {
            // Off: dark, engraved into the gold, with a light lip below.
            drawGlyph(0x55FFFFFF, size * 0.008f)
            drawGlyph(if (black) 0xFF020202.toInt() else 0xFF1A130A.toInt(), 0f)
        }
        return b
    }
}

class VpnWidget : AppWidgetProvider() {
    companion object {
        fun update(ctx: Context, m: AppWidgetManager, ids: IntArray) {
            val prefs = ctx.getSharedPreferences(AppRepo.PREFS, Context.MODE_PRIVATE)
            val on = Vpn.isOn(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_vpn)
            v.setImageViewBitmap(R.id.v_btn, Vpn.button(ctx, on, Look.s(prefs, "icon_finish")))
            v.setTextViewText(R.id.v_label, if (on) "VPN ON" else "VPN OFF")
            v.setTextColor(R.id.v_label, if (on) 0xFFF7E3A8.toInt() else 0xB3E9C46A.toInt())
            val tap = PendingIntent.getActivity(
                ctx, 77, Intent(ctx, VpnToggleActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            v.setOnClickPendingIntent(R.id.v_root, tap)
            v.setOnClickPendingIntent(R.id.v_btn, tap)
            for (id in ids) m.updateAppWidget(id, v)
        }
    }

    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = update(ctx, m, ids)
}

/** Invisible hop that flips Proton VPN on or off. */
class VpnToggleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val on = Vpn.isOn(this)
        val ok = runProtonShortcut(disconnect = on)
        if (!ok) {
            val launch = packageManager.getLaunchIntentForPackage(Vpn.PKG)
            if (launch != null) {
                startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Toast.makeText(this, if (on) "Tap Disconnect in Proton VPN" else "Tap Quick connect in Proton VPN", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Proton VPN isn't installed", Toast.LENGTH_SHORT).show()
            }
        }
        // Check again once the connection has had time to change.
        val app = applicationContext
        val h = Handler(Looper.getMainLooper())
        for (delay in longArrayOf(1500, 4000, 8000)) h.postDelayed({ Vpn.refresh(app) }, delay)
        finish()
    }

    /** Finds Proton's own connect / disconnect shortcut (the ones you see when long-pressing its icon). */
    private fun runProtonShortcut(disconnect: Boolean): Boolean = try {
        val la = getSystemService(LauncherApps::class.java)
        if (!la.hasShortcutHostPermission()) false else {
            val q = LauncherApps.ShortcutQuery().setPackage(Vpn.PKG).setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
            )
            val list: List<ShortcutInfo> = la.getShortcuts(q, Process.myUserHandle()) ?: emptyList()
            fun text(s: ShortcutInfo) = ((s.shortLabel ?: "").toString() + " " + (s.longLabel ?: "").toString() + " " + s.id).lowercase()
            val pick = if (disconnect) list.firstOrNull { text(it).contains("disconnect") }
            else list.firstOrNull { val t = text(it); t.contains("quick") || (t.contains("connect") && !t.contains("disconnect")) }
            if (pick == null) false else {
                la.startShortcut(Vpn.PKG, pick.id, null, null, Process.myUserHandle())
                true
            }
        }
    } catch (e: Exception) {
        false
    }
}
