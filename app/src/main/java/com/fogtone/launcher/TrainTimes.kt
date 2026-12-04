package com.fogtone.launcher

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Live train times from National Rail (Darwin, via the Rail Data Marketplace).
 * Needs a free key you get yourself; it's kept only on this phone, never in the code.
 * Refreshes every few minutes while the phone is awake, and when you go home.
 */
object TrainTimes {
    const val KEY = "train_key"
    const val FROM = "train_from"
    const val TO = "train_to"
    private const val DATA = "train_data"
    private const val BASE = "train_base"
    const val SIGNUP = "https://raildata.org.uk/dataProduct/P-d81d6eaf-8060-4467-a339-1c833e50cbbe/overview"
    private val bases = listOf(
        "https://api1.raildata.org.uk/1010-live-departure-board-dep1_2/LDBWS/api/20220120",
        "https://api1.raildata.org.uk/1010-live-departure-board-dep1_1/LDBWS/api/20220120",
        "https://api1.raildata.org.uk/1010-live-departure-board-dep/LDBWS/api/20220120"
    )
    private val io = Executors.newSingleThreadExecutor()

    class Train(val std: String, val etd: String, val platform: String, val cancelled: Boolean)

    fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences(AppRepo.PREFS, Context.MODE_PRIVATE)
    fun from(p: SharedPreferences) = (p.getString(FROM, null) ?: "DEW").uppercase()
    fun to(p: SharedPreferences) = (p.getString(TO, null) ?: "LDS").uppercase()

    private val NAMES = mapOf("DEW" to "Dewsbury", "LDS" to "Leeds", "HUD" to "Huddersfield", "MAN" to "Manchester Piccadilly", "MCV" to "Manchester Victoria", "BTL" to "Batley", "MIR" to "Mirfield", "WKF" to "Wakefield Westgate", "YRK" to "York", "BDI" to "Bradford Interchange")
    fun name(crs: String) = NAMES[crs] ?: crs

    /** Fetch both directions (background thread). Returns an error message, or null when all went well. */
    fun fetch(ctx: Context): String? {
        val p = prefs(ctx)
        val key = p.getString(KEY, null)?.trim().orEmpty()
        if (key.isEmpty()) return "no key"
        val a = from(p); val b = to(p)
        val out = JSONObject()
        for ((dir, pair) in listOf("a" to (a to b), "b" to (b to a))) {
            val off0 = (offsetTo(time(p, if (dir == "a") TIME_A else TIME_B)) ?: 0).coerceIn(-120, 119)
            val r = board(p, key, pair.first, pair.second, off0, 120) ?: return "Couldn't reach National Rail"
            if (r.has("error")) return r.getString("error")
            // A few hours of trains to scroll through: some just gone (scroll up), then later ones.
            val all = ArrayList<JSONObject>()
            board(p, key, pair.first, pair.second, (off0 - 45).coerceAtLeast(-120), 45)?.optJSONArray("trainServices")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { all += it } }
            r.optJSONArray("trainServices")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { all += it } }
            if (off0 + 60 < 119) board(p, key, pair.first, pair.second, 119, 120)?.optJSONArray("trainServices")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { all += it } }
            val seen = HashSet<String>()
            val merged = JSONArray()
            for (t in all) { val id = t.optString("serviceID").ifBlank { t.optString("std") + t.optString("operatorCode") }; if (seen.add(id)) merged.put(t) }
            r.put("trainServices", merged)
            rememberName(p, pair.first, r.optString("locationName"))
            rememberName(p, pair.second, r.optString("filterLocationName"))
            out.put(dir, r)
        }
        out.put("time", System.currentTimeMillis())
        p.edit().putString(DATA, out.toString()).apply()
        return null
    }

    private fun board(p: SharedPreferences, key: String, from: String, to: String, offset: Int? = null, window: Int = 120): JSONObject? {
        val known = p.getString(BASE, null)
        val tryBases = if (known != null) listOf(known) + bases.filter { it != known } else bases
        for (base in tryBases) {
            try {
                val c = URL("$base/GetDepartureBoard/$from?numRows=10&filterCrs=$to&filterType=to" + (if (offset != null) "&timeOffset=$offset&timeWindow=$window" else "")).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 10_000
                c.setRequestProperty("x-apikey", key)
                c.setRequestProperty("User-Agent", "Fogtone")
                val code = c.responseCode
                if (code == 401 || code == 403) return JSONObject().put("error", "Key not accepted. Check it's the Live Departure Board key")
                if (code != 200) continue
                val body = c.inputStream.bufferedReader().use { it.readText() }
                p.edit().putString(BASE, base).apply()
                return JSONObject(body)
            } catch (e: Exception) {
                continue
            }
        }
        return null
    }

    fun trains(board: JSONObject?): List<Train> {
        val a = board?.optJSONArray("trainServices") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val t = a.optJSONObject(i) ?: return@mapNotNull null
            Train(t.optString("std"), t.optString("etd"), t.optString("platform"), t.optBoolean("isCancelled") || t.optString("etd") == "Cancelled")
        }
    }

    /** When it actually leaves: the expected time if it's late, otherwise the timetable. */
    fun leaves(t: Train) = if (t.etd.matches(Regex("\\d\\d:\\d\\d"))) t.etd else t.std
    fun gone(t: Train) = (minutesUntil(leaves(t)) ?: 0) < 0
    fun upcoming(board: JSONObject?) = trains(board).filter { !gone(it) }

    /** "in 9 min" from a HH:mm time (today, or just after midnight). */
    fun minutesUntil(hhmm: String): Int? {
        val parts = hhmm.split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val now = Calendar.getInstance()
        var diff = h * 60 + m - (now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE))
        if (diff < -720) diff += 1440
        return diff
    }

    fun refresh(ctx: Context, force: Boolean = false) {
        val p = prefs(ctx)
        val last = p.getString(DATA, null)?.let { try { JSONObject(it).optLong("time") } catch (e: Exception) { 0L } } ?: 0L
        if (!force && System.currentTimeMillis() - last < 90_000) { render(ctx); return }
        io.execute {
            val err = fetch(ctx)
            p.edit().putString("train_err", err).apply()
            render(ctx)
        }
    }

    fun hasWidgets(ctx: Context) = AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, TrainTimesWidget::class.java)).isNotEmpty()

    /** Every 5 minutes while the phone is awake (no wake-ups, so it's gentle on the battery). */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, TrainTimesTick::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (hasWidgets(ctx)) am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 60_000, 5 * 60_000L, pi)
        else am.cancel(pi)
    }

    fun render(ctx: Context) {
        val m = AppWidgetManager.getInstance(ctx)
        val ids = m.getAppWidgetIds(ComponentName(ctx, TrainTimesWidget::class.java))
        if (ids.isEmpty()) return
        val p = prefs(ctx)
        val noKey = p.getString(KEY, null).isNullOrBlank()
        // Tap: the journey sheet (stations, times, refresh).
        val tap = PendingIntent.getActivity(
            ctx, 501, Intent(ctx, TrainSetupActivity::class.java).putExtra("sheet", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        for (id in ids) {
            val (wDp, hDp) = sizeDp(m, id)
            val v = RemoteViews(ctx.packageName, R.layout.widget_trains)
            try { v.setImageViewBitmap(R.id.t_img, TrainBoardArt.draw(ctx, p, wDp, hDp, noKey)) } catch (e: Throwable) { }
            v.setOnClickPendingIntent(R.id.t_root, tap)
            // The two scrolling lists.
            val data = p.getString(DATA, null)?.let { try { JSONObject(it) } catch (e: Exception) { null } }
            val template = PendingIntent.getActivity(
                ctx, 502, Intent(ctx, TrainSetupActivity::class.java).putExtra("sheet", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            )
            for ((dir, list, empty) in listOf(Triple("a", R.id.t_list_a, R.id.t_empty_a), Triple("b", R.id.t_list_b, R.id.t_empty_b))) {
                val svc = Intent(ctx, TrainListService::class.java).putExtra("dir", dir).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                svc.data = Uri.parse("fogtone://trains/$id/$dir")
                @Suppress("DEPRECATION") v.setRemoteAdapter(list, svc)
                v.setEmptyView(list, empty)
                v.setTextViewText(empty, if (noKey) "--:--" else if (data == null) "Loading…" else "No direct trains")
                v.setPendingIntentTemplate(list, template)
                // Open at the next train (the ones just gone are above it).
                val gone = trains(data?.optJSONObject(dir)).count { gone(it) }
                v.setScrollPosition(list, gone)
            }
            m.updateAppWidget(id, v)
            @Suppress("DEPRECATION") m.notifyAppWidgetViewDataChanged(id, R.id.t_list_a)
            @Suppress("DEPRECATION") m.notifyAppWidgetViewDataChanged(id, R.id.t_list_b)
        }
    }

    private fun sizeDp(m: AppWidgetManager, id: Int): Pair<Float, Float> {
        val o = m.getAppWidgetOptions(id)
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            @Suppress("DEPRECATION")
            val sizes = o.getParcelableArrayList<android.util.SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            sizes?.firstOrNull()?.let { if (it.width > 50 && it.height > 50) return it.width to it.height }
        }
        val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        return (if (w > 50) w.toFloat() else 360f) to (if (h > 50) h.toFloat() else 270f)
    }

    // ── chosen times ("" = now). Live data reaches up to 2 hours ahead.
    const val TIME_A = "train_time_a"
    /** Text size on the board, as a percentage. */
    const val TEXT = "train_text"
    const val TIME_B = "train_time_b"
    fun time(p: SharedPreferences, k: String) = p.getString(k, "") ?: ""
    /** Minutes from now to HH:mm (today, or tomorrow if it's already gone by over an hour). */
    fun offsetTo(hhmm: String): Int? {
        if (hhmm.isBlank()) return null
        var d = minutesUntil(hhmm) ?: return null
        if (d < -60) d += 1440
        return d
    }

    fun rememberName(p: SharedPreferences, crs: String, name: String?) {
        if (!name.isNullOrBlank() && NAMES[crs] == null) p.edit().putString("train_name_$crs", name).apply()
    }
    fun name(p: SharedPreferences, crs: String) = NAMES[crs] ?: p.getString("train_name_$crs", null) ?: crs

    /** Stations to pick from (you can also type any station's 3-letter code). */
    val PICK = listOf(
        "DEW" to "Dewsbury", "LDS" to "Leeds", "BTL" to "Batley", "MIR" to "Mirfield", "RVN" to "Ravensthorpe",
        "HUD" to "Huddersfield", "MLY" to "Morley", "CTL" to "Cottingley", "WKF" to "Wakefield Westgate", "WKK" to "Wakefield Kirkgate",
        "BDI" to "Bradford Interchange", "HFX" to "Halifax", "YRK" to "York", "SHF" to "Sheffield", "MAN" to "Manchester Piccadilly",
        "MCV" to "Manchester Victoria", "MIA" to "Manchester Airport", "LIV" to "Liverpool Lime Street", "NCL" to "Newcastle",
        "EDB" to "Edinburgh", "KGX" to "London King's Cross", "HGT" to "Harrogate", "SKI" to "Skipton", "HUL" to "Hull"
    )
}

/** Draws the board: a gold heads-up display, like flight info on a plane window. */
object TrainBoardArt {
    private const val GOLD = 0xFFE9C46A.toInt()
    private const val GOLD_HI = 0xFFFBE7B0.toInt()
    private const val GOLD_DIM = 0xB3D9B76A.toInt()
    private const val INK = 0xFFF6EBD0.toInt()
    private const val MUTED = 0x99F4EAD2.toInt()
    private const val WARN = 0xFFF2A86B.toInt()

    fun draw(ctx: Context, p: SharedPreferences, wDp: Float, hDp: Float, noKey: Boolean): android.graphics.Bitmap {
        val dm = ctx.resources.displayMetrics
        val k = dm.density.coerceAtMost(2.6f)
        val W = wDp * k; val H = hDp * k
        val bmp = android.graphics.Bitmap.createBitmap(W.toInt().coerceAtLeast(10), H.toInt().coerceAtLeast(10), android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        fun d(v: Float) = v * k
        val cond = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        val condB = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        val pt = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        fun text(t: String, x: Float, y: Float, size: Float, col: Int, bold: Boolean = false, spacing: Float = 0.06f,
                 align: android.graphics.Paint.Align = android.graphics.Paint.Align.LEFT, glow: Boolean = false, maxW: Float = 0f) {
            pt.reset(); pt.isAntiAlias = true
            pt.typeface = if (bold) condB else cond
            pt.textSize = d(size); pt.color = col; pt.letterSpacing = spacing; pt.textAlign = align
            var s = t
            if (maxW > 0) while (s.length > 3 && pt.measureText(s) > maxW) s = s.dropLast(2) + "…"
            if (glow) pt.setShadowLayer(d(6f), 0f, 0f, 0x99E9C46A.toInt())
            c.drawText(s, x, y, pt)
            pt.clearShadowLayer()
        }
        val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE }

        // ── glass panel
        val r = d(22f)
        val panel = android.graphics.RectF(0f, 0f, W, H)
        pt.reset(); pt.isAntiAlias = true
        pt.shader = android.graphics.LinearGradient(0f, 0f, W, H, intArrayOf(0xEB0C0B09.toInt(), 0xE6141109.toInt(), 0xEB070706.toInt()), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(panel, r, r, pt)
        // warm glow from the top right, like sun through the window
        pt.shader = android.graphics.RadialGradient(W * 0.88f, H * 0.05f, W * 0.7f, intArrayOf(0x40E9C46A, 0x00E9C46A), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(panel, r, r, pt)
        pt.shader = null
        // faint scan lines
        pt.color = 0x08FFFFFF
        var yy = d(3f); while (yy < H) { c.drawRect(d(8f), yy, W - d(8f), yy + 1f, pt); yy += d(4f) }
        stroke.strokeWidth = d(1f); stroke.color = 0x59E9C46A
        c.drawRoundRect(android.graphics.RectF(d(0.5f), d(0.5f), W - d(0.5f), H - d(0.5f)), r, r, stroke)

        val pad = d(14f)
        val a = TrainTimes.from(p); val b = TrainTimes.to(p)
        val nameA = TrainTimes.name(p, a); val nameB = TrainTimes.name(p, b)
        val data = p.getString("train_data", null)?.let { try { JSONObject(it) } catch (e: Exception) { null } }
        val err = p.getString("train_err", null)
        val updated = data?.optLong("time") ?: 0L
        val hhmm = SimpleDateFormat("HH:mm", Locale.UK)

        // ── header: JOURNEY OVERVIEW / DEWSBURY ⇄ LEEDS
        val headH = d(46f)
        hudBox(c, android.graphics.RectF(pad, pad, W - pad, pad + headH), d(9f), k, strong = false)
        val ic = d(13f)
        val icx = pad + d(22f); val icy = pad + headH / 2
        stroke.color = GOLD_DIM; stroke.strokeWidth = d(1.2f)
        c.drawCircle(icx, icy, ic, stroke)
        ctx.getDrawable(R.drawable.sym_train)?.let { dr ->
            dr.setTint(GOLD); val s2 = d(9f).toInt()
            dr.setBounds((icx - s2).toInt(), (icy - s2).toInt(), (icx + s2).toInt(), (icy + s2).toInt()); dr.draw(c)
        }
        val tx = icx + ic + d(10f)
        text("JOURNEY OVERVIEW", tx, pad + d(17f), 8.5f, GOLD_DIM, spacing = 0.16f)
        text("${nameA.uppercase()}  ⇄  ${nameB.uppercase()}", tx, pad + d(35f), 15f, GOLD_HI, bold = true, spacing = 0.05f, glow = true, maxW = W - pad - tx - d(64f))
        val live = if (updated > 0) "LIVE · ${hhmm.format(Date(updated))}" else "LIVE"
        pt.reset(); pt.isAntiAlias = true; pt.color = if (err == null && !noKey) GOLD_HI else WARN
        pt.setShadowLayer(d(4f), 0f, 0f, pt.color)
        c.drawCircle(W - pad - d(12f) - textW(live, 8.5f, k, cond, 0.12f) - d(7f), pad + d(16f), d(2.6f), pt)
        text(live, W - pad - d(12f), pad + d(19f), 8.5f, GOLD_DIM, spacing = 0.12f, align = android.graphics.Paint.Align.RIGHT)
        text("WEST YORKSHIRE RAIL", W - pad - d(12f), pad + d(35f), 8f, 0x66E9C46A, spacing = 0.14f, align = android.graphics.Paint.Align.RIGHT)

        // ── route: two glowing pins joined by a dashed arc
        val routeY = pad + headH + d(22f)
        val px1 = pad + d(18f); val px2 = W - pad - d(18f)
        val arc = android.graphics.Path().apply { moveTo(px1, routeY + d(4f)); quadTo((px1 + px2) / 2, routeY - d(14f), px2, routeY + d(4f)) }
        stroke.color = 0x55E9C46A; stroke.strokeWidth = d(5f); stroke.maskFilter = android.graphics.BlurMaskFilter(d(5f), android.graphics.BlurMaskFilter.Blur.NORMAL)
        c.drawPath(arc, stroke); stroke.maskFilter = null
        stroke.color = GOLD; stroke.strokeWidth = d(1.4f); stroke.pathEffect = android.graphics.DashPathEffect(floatArrayOf(d(5f), d(4f)), 0f)
        c.drawPath(arc, stroke); stroke.pathEffect = null
        pin(c, px1, routeY + d(4f), k); pin(c, px2, routeY + d(4f), k)
        text(a, px1 + d(11f), routeY + d(16f), 9f, GOLD_DIM, bold = true, spacing = 0.12f)
        text(b, px2 - d(11f), routeY + d(16f), 9f, GOLD_DIM, bold = true, spacing = 0.12f, align = android.graphics.Paint.Align.RIGHT)

        // ── two cards: OUTBOUND and RETURN, next two trains each
        val barH = d(30f)
        val cardTop = routeY + d(26f)
        val cardBot = H - pad - barH - d(8f)
        val gap = d(10f)
        val cw = (W - pad * 2 - gap) / 2
        val tA = TrainTimes.time(p, TrainTimes.TIME_A); val tB = TrainTimes.time(p, TrainTimes.TIME_B)
        card(c, k, android.graphics.RectF(pad, cardTop, pad + cw, cardBot), "OUTBOUND", "$a → $b", if (tA.isBlank()) "NEXT TRAINS" else "FROM $tA",
            TrainTimes.trains(data?.optJSONObject("a")), data != null && !noKey, ::text)
        card(c, k, android.graphics.RectF(pad + cw + gap, cardTop, W - pad, cardBot), "RETURN", "$b → $a", if (tB.isBlank()) "NEXT TRAINS" else "FROM $tB",
            TrainTimes.trains(data?.optJSONObject("b")), data != null && !noKey, ::text)

        // ── status bar with a glowing progress line to the next departure
        val bar = android.graphics.RectF(pad + d(16f), H - pad - barH, W - pad - d(16f), H - pad)
        hudBox(c, bar, d(8f), k, strong = true)
        val first = TrainTimes.upcoming(data?.optJSONObject("a")).firstOrNull()
        val mins = first?.let { TrainTimes.minutesUntil(TrainTimes.leaves(it)) }
        val msg = when {
            noKey -> "TAP TO ADD YOUR FREE NATIONAL RAIL KEY"
            err != null -> err.uppercase() + " · TAP TO RETRY"
            first == null -> "NO DIRECT TRAINS SHOWING · TAP TO CHANGE"
            first.cancelled -> "NEXT TO ${nameB.uppercase()} CANCELLED"
            mins != null && mins >= 0 -> "NEXT TO ${nameB.uppercase()} · ${if (mins == 0) "DEPARTING NOW" else "$mins MIN"}"
            else -> "NEXT TO ${nameB.uppercase()} · ${first.std}"
        }
        ctx.getDrawable(R.drawable.sym_train)?.let { dr ->
            dr.setTint(GOLD); val s2 = d(6.5f).toInt(); val cx = (bar.left + d(16f)).toInt(); val cy = (bar.top + d(12f)).toInt()
            dr.setBounds(cx - s2, cy - s2, cx + s2, cy + s2); dr.draw(c)
        }
        text(msg, bar.left + d(30f), bar.top + d(15.5f), 8.8f, if (noKey || err != null) WARN else GOLD_HI, bold = true, spacing = 0.12f, maxW = bar.width() - d(40f))
        val frac = if (mins == null) 0.15f else (1f - mins.coerceIn(0, 30) / 30f).coerceIn(0.06f, 1f)
        val ly = bar.bottom - d(7f)
        pt.reset(); pt.isAntiAlias = true; pt.color = 0x33E9C46A; pt.strokeWidth = d(2f)
        c.drawLine(bar.left + d(30f), ly, bar.right - d(14f), ly, pt)
        pt.shader = android.graphics.LinearGradient(bar.left + d(30f), 0f, bar.right, 0f, intArrayOf(0x66E9C46A, GOLD_HI), null, android.graphics.Shader.TileMode.CLAMP)
        pt.setShadowLayer(d(4f), 0f, 0f, GOLD)
        val ex = bar.left + d(30f) + (bar.right - d(14f) - bar.left - d(30f)) * frac
        c.drawLine(bar.left + d(30f), ly, ex, ly, pt)
        pt.shader = null; pt.color = GOLD_HI
        c.drawCircle(ex, ly, d(2.2f), pt)
        return bmp
    }

    private fun textW(t: String, size: Float, k: Float, tf: Typeface, sp: Float): Float {
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = size * k; letterSpacing = sp }
        return p.measureText(t)
    }

    /** Panel with cut corners and gold edges, like the HUD boxes. */
    private fun hudBox(c: android.graphics.Canvas, r: android.graphics.RectF, cut: Float, k: Float, strong: Boolean) {
        val path = android.graphics.Path().apply {
            moveTo(r.left + cut, r.top); lineTo(r.right, r.top); lineTo(r.right, r.bottom - cut)
            lineTo(r.right - cut, r.bottom); lineTo(r.left, r.bottom); lineTo(r.left, r.top + cut); close()
        }
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, r.top, 0f, r.bottom, intArrayOf(0x40000000, 0x66000000), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawPath(path, p); p.shader = null
        p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = k * 1f
        p.color = if (strong) 0x8CE9C46A.toInt() else 0x59E9C46A
        c.drawPath(path, p)
        // bright brackets on two corners
        p.color = GOLD; p.strokeWidth = k * 1.6f
        p.setShadowLayer(k * 3f, 0f, 0f, 0x99E9C46A.toInt())
        val L = k * 10f
        c.drawLine(r.right - L, r.top, r.right, r.top, p); c.drawLine(r.right, r.top, r.right, r.top + L, p)
        c.drawLine(r.left, r.bottom - L, r.left, r.bottom, p); c.drawLine(r.left, r.bottom, r.left + L, r.bottom, p)
    }

    private fun pin(c: android.graphics.Canvas, x: Float, y: Float, k: Float) {
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.color = 0x66E9C46A; p.maskFilter = android.graphics.BlurMaskFilter(k * 7f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        c.drawCircle(x, y, k * 8f, p); p.maskFilter = null
        p.color = GOLD_HI; c.drawCircle(x, y, k * 4.2f, p)
        p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = k * 1.3f; p.color = GOLD
        c.drawCircle(x, y, k * 7.5f, p)
    }

    private fun card(
        c: android.graphics.Canvas, k: Float, r: android.graphics.RectF, label: String, route: String, sub: String,
        trains: List<TrainTimes.Train>, loaded: Boolean,
        text: (String, Float, Float, Float, Int, Boolean, Float, android.graphics.Paint.Align, Boolean, Float) -> Unit
    ) {
        fun d(v: Float) = v * k
        hudBox(c, r, d(10f), k, strong = false)
        val x = r.left + d(11f)
        val L = android.graphics.Paint.Align.LEFT; val R = android.graphics.Paint.Align.RIGHT
        text(label, x, r.top + d(16f), 8.5f, GOLD_DIM, false, 0.16f, L, false, 0f)
        text(sub, r.right - d(10f), r.top + d(16f), 7.5f, 0x80E9C46A.toInt(), false, 0.1f, R, false, 0f)
        text(route, x, r.top + d(33f), 14f, GOLD_HI, true, 0.06f, L, true, r.width() - d(20f))
        // dashed divider
        val dv = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x4DE9C46A; strokeWidth = k; pathEffect = android.graphics.DashPathEffect(floatArrayOf(d(3f), d(3f)), 0f)
        }
        val top = r.top + d(42f)
        c.drawLine(x, top, r.right - d(11f), top, dv)
        // The trains themselves are a scrolling list laid over this card.
    }
}

class TrainTimesWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) {
        TrainTimes.render(ctx)
        TrainTimes.refresh(ctx)
        TrainTimes.schedule(ctx)
    }
    override fun onAppWidgetOptionsChanged(ctx: Context, m: AppWidgetManager, id: Int, o: Bundle) = TrainTimes.render(ctx)
    override fun onEnabled(ctx: Context) = TrainTimes.schedule(ctx)
    override fun onDisabled(ctx: Context) = TrainTimes.schedule(ctx)
}

/** The 5-minute tick. */
class TrainTimesTick : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        Executors.newSingleThreadExecutor().execute {
            try {
                TrainTimes.prefs(ctx).edit().putString("train_err", TrainTimes.fetch(ctx)).apply()
                TrainTimes.render(ctx)
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * Tapping the board: pick the stations (either way round), when you want to leave and come
 * back, refresh, or add your National Rail key. Also opens when the widget is first added.
 */
class TrainSetupActivity : Activity() {
    private val gold = 0xFFE9C46A.toInt()
    private val ink = 0xFFF6EBD0.toInt()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = TrainTimes.prefs(this)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))

        var from = TrainTimes.from(p); var to = TrainTimes.to(p)
        var tA = TrainTimes.time(p, TrainTimes.TIME_A); var tB = TrainTimes.time(p, TrainTimes.TIME_B)
        val hasKey = !p.getString(TrainTimes.KEY, null).isNullOrBlank()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xF5100E0A.toInt(), 0xF5070706.toInt())).apply {
                cornerRadius = dp(22).toFloat(); setStroke(dp(1), 0x66E9C46A)
            }
        }
        fun cap(t: String) = TextView(this).apply { text = t; setTextColor(0xB3D9B76A.toInt()); textSize = 10.5f; letterSpacing = 0.16f; typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL); setPadding(0, dp(12), 0, dp(5)) }
        fun chip(t: String, onTap: () -> Unit) = TextView(this).apply {
            text = t; setTextColor(ink); textSize = 15f; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD); letterSpacing = 0.04f
            setPadding(dp(14), dp(11), dp(14), dp(11)); maxLines = 1
            background = GradientDrawable().apply { setColor(0xFF15120C.toInt()); cornerRadius = dp(12).toFloat(); setStroke(dp(1), 0x59E9C46A) }
            setOnClickListener { onTap() }
        }

        box.addView(TextView(this).apply { text = "JOURNEY"; setTextColor(gold); textSize = 12f; letterSpacing = 0.18f; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) })

        // From ⇄ To
        val row = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
        val colA = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val colB = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var fromChip: TextView; lateinit var toChip: TextView
        fun label(crs: String) = TrainTimes.name(p, crs)
        colA.addView(cap("FROM"))
        fromChip = chip(label(from)) { pickStation("From") { from = it; fromChip.text = label(it) } }; colA.addView(fromChip)
        colB.addView(cap("TO"))
        toChip = chip(label(to)) { pickStation("To") { to = it; toChip.text = label(it) } }; colB.addView(toChip)
        row.addView(colA, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(this).apply {
            text = "⇄"; setTextColor(gold); textSize = 22f; gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(10), dp(6))
            setOnClickListener { val x = from; from = to; to = x; fromChip.text = label(from); toChip.text = label(to) }
        })
        row.addView(colB, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row)

        // Times
        val trow = LinearLayout(this)
        val ca = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cb = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun tl(t: String) = if (t.isBlank()) "Now" else "From $t"
        lateinit var aChip: TextView; lateinit var bChip: TextView
        ca.addView(cap("LEAVE"))
        aChip = chip(tl(tA)) { pickTime(tA) { tA = it; aChip.text = tl(it) } }; ca.addView(aChip)
        cb.addView(cap("COME BACK"))
        bChip = chip(tl(tB)) { pickTime(tB) { tB = it; bChip.text = tl(it) } }; cb.addView(bChip)
        trow.addView(ca, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        trow.addView(cb, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(trow)
        box.addView(TextView(this).apply {
            text = "Scroll each list for trains up to about 4 hours ahead (and ones just gone, above)."
            setTextColor(0x80F4EAD2.toInt()); textSize = 12f; setPadding(0, dp(6), 0, 0)
        })

        // Key
        val keyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = if (hasKey) View.GONE else View.VISIBLE }
        keyBox.addView(cap("NATIONAL RAIL KEY"))
        keyBox.addView(TextView(this).apply {
            text = "Free from the Rail Data Marketplace: subscribe to “Live Departure Board”, then copy the Consumer key from its Specification tab. It stays on this phone."
            setTextColor(0xCCF4EAD2.toInt()); textSize = 12.5f
        })
        val key = EditText(this).apply {
            setText(p.getString(TrainTimes.KEY, "") ?: ""); hint = "Paste your Consumer key"
            setTextColor(Color.WHITE); setHintTextColor(0x66FFFFFF); textSize = 15f; isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            background = GradientDrawable().apply { setColor(0xFF15120C.toInt()); cornerRadius = dp(12).toFloat(); setStroke(dp(1), 0x59E9C46A) }
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        keyBox.addView(key, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        keyBox.addView(TextView(this).apply {
            text = "Get a free key ↗"; setTextColor(gold); textSize = 13.5f; typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(8), 0, 0)
            setOnClickListener {
                val u = Uri.parse(TrainTimes.SIGNUP)
                try { startActivity(Intent(Intent.ACTION_VIEW, u).setPackage("com.brave.browser")) } catch (e: Exception) {
                    try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (e2: Exception) { }
                }
            }
        })
        box.addView(keyBox)
        if (hasKey) box.addView(TextView(this).apply {
            text = "Change National Rail key"; setTextColor(0x99E9C46A.toInt()); textSize = 12.5f; setPadding(0, dp(12), 0, 0)
            setOnClickListener { keyBox.visibility = View.VISIBLE; visibility = View.GONE }
        })

        // Text size
        var textPct = p.getInt(TrainTimes.TEXT, 100)
        val sizeCap = cap("TEXT SIZE · $textPct%")
        box.addView(sizeCap)
        box.addView(android.widget.SeekBar(this).apply {
            max = 70; progress = textPct - 70
            progressTintList = android.content.res.ColorStateList.valueOf(gold)
            thumbTintList = android.content.res.ColorStateList.valueOf(gold)
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, v: Int, fromUser: Boolean) { textPct = 70 + v; sizeCap.text = "TEXT SIZE · $textPct%" }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
            })
        })

        // Buttons
        val btns = LinearLayout(this)
        btns.addView(TextView(this).apply {
            text = "Refresh"; setTextColor(gold); textSize = 15f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            background = GradientDrawable().apply { setColor(0x00000000); cornerRadius = dp(16).toFloat(); setStroke(dp(1), 0x99E9C46A.toInt()) }
            setOnClickListener {
                TrainTimes.refresh(this@TrainSetupActivity, force = true)
                android.widget.Toast.makeText(this@TrainSetupActivity, "Checking live trains…", android.widget.Toast.LENGTH_SHORT).show()
                finish()
            }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        btns.addView(TextView(this).apply {
            text = "Save"; setTextColor(0xFF14110A.toInt()); textSize = 15f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFF6DC93.toInt(), gold, 0xFFC99A3F.toInt())).apply { cornerRadius = dp(16).toFloat() }
            setOnClickListener {
                p.edit()
                    .putString(TrainTimes.KEY, key.text.toString().trim())
                    .putString(TrainTimes.FROM, from).putString(TrainTimes.TO, to)
                    .putString(TrainTimes.TIME_A, tA).putString(TrainTimes.TIME_B, tB)
                    .putInt(TrainTimes.TEXT, textPct)
                    .remove("train_data")
                    .apply()
                TrainTimes.render(this@TrainSetupActivity)
                TrainTimes.refresh(this@TrainSetupActivity, force = true)
                TrainTimes.schedule(this@TrainSetupActivity)
                finish()
            }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(btns, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })

        setContentView(android.widget.ScrollView(this).apply { addView(box) })
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun dialog() = android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    private fun pickStation(title: String, done: (String) -> Unit) {
        val p = TrainTimes.prefs(this)
        val list = TrainTimes.PICK.map { it.second } + "Other station (3-letter code)…"
        dialog().setTitle(title)
            .setItems(list.toTypedArray()) { _, w ->
                if (w < TrainTimes.PICK.size) done(TrainTimes.PICK[w].first)
                else {
                    val e = EditText(this).apply {
                        hint = "e.g. KGX"; isSingleLine = true
                        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                        filters = arrayOf(android.text.InputFilter.LengthFilter(3))
                    }
                    dialog().setTitle("Station code")
                        .setMessage("Every station has a 3-letter code (on National Rail's website and tickets).")
                        .setView(e)
                        .setPositiveButton("OK") { _, _ ->
                            val c = e.text.toString().trim().uppercase()
                            if (c.length == 3) { p.edit().remove("train_name_$c").apply(); done(c) }
                        }
                        .setNegativeButton("Cancel", null).show()
                }
            }.show()
    }

    private fun pickTime(current: String, done: (String) -> Unit) {
        dialog().setItems(arrayOf("Now (next trains)", "Pick a time…")) { _, w ->
            if (w == 0) done("")
            else {
                val now = Calendar.getInstance()
                val parts = current.split(":")
                val h = parts.getOrNull(0)?.toIntOrNull() ?: now.get(Calendar.HOUR_OF_DAY)
                val m = parts.getOrNull(1)?.toIntOrNull() ?: now.get(Calendar.MINUTE)
                android.app.TimePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, hh, mm ->
                    done(String.format(Locale.UK, "%02d:%02d", hh, mm))
                }, h, m, true).show()
            }
        }.show()
    }
}

/** Feeds the two scrolling lists on the train board. */
class TrainListService : android.widget.RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(applicationContext, intent.getStringExtra("dir") ?: "a")

    private class Factory(val ctx: Context, val dir: String) : RemoteViewsFactory {
        private var items: List<TrainTimes.Train> = emptyList()
        private var scale = 1f

        override fun onCreate() {}
        override fun onDestroy() {}
        override fun onDataSetChanged() {
            val p = TrainTimes.prefs(ctx)
            val data = p.getString("train_data", null)?.let { try { JSONObject(it) } catch (e: Exception) { null } }
            items = TrainTimes.trains(data?.optJSONObject(dir))
            scale = p.getInt(TrainTimes.TEXT, 100) / 100f
        }
        override fun getCount() = items.size
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false

        override fun getViewAt(position: Int): RemoteViews {
            val t = items.getOrNull(position)
            val v = RemoteViews(ctx.packageName, R.layout.widget_train_row)
            if (t == null) return v
            val gone = TrainTimes.gone(t) && !t.cancelled
            val mins = TrainTimes.minutesUntil(TrainTimes.leaves(t))
            fun size(id: Int, sp: Float) = v.setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_SP, sp * scale)
            size(R.id.r_time, 24f); size(R.id.r_status, 12f); size(R.id.r_in, 12f); size(R.id.r_plat_label, 8f); size(R.id.r_plat, 20f)

            v.setTextViewText(R.id.r_time, t.std)
            v.setTextColor(R.id.r_time, when { gone -> 0x66F4EAD2; t.cancelled -> 0x80E9C46A.toInt(); else -> 0xFFFBE7B0.toInt() })
            val (status, col) = when {
                t.cancelled -> "CANCELLED" to 0xFFF2A86B.toInt()
                gone -> "DEPARTED" to 0x66F4EAD2
                t.etd.equals("On time", true) -> "ON TIME" to 0xFFE9C46A.toInt()
                t.etd.matches(Regex("\\d\\d:\\d\\d")) -> "EXP ${t.etd}" to 0xFFF2A86B.toInt()
                else -> t.etd.uppercase() to 0xFFF2A86B.toInt()
            }
            v.setTextViewText(R.id.r_status, status); v.setTextColor(R.id.r_status, col)
            val inText = if (!gone && !t.cancelled && mins != null && mins >= 0) (if (mins == 0) "LEAVING NOW" else if (mins < 60) "IN $mins MIN" else "IN ${mins / 60}H ${mins % 60}M") else ""
            v.setTextViewText(R.id.r_in, inText)
            v.setViewVisibility(R.id.r_in, if (inText.isEmpty()) View.GONE else View.VISIBLE)
            val hasPlat = t.platform.isNotBlank() && !t.cancelled
            v.setViewVisibility(R.id.r_plat_label, if (hasPlat) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.r_plat, if (hasPlat) View.VISIBLE else View.GONE)
            v.setTextViewText(R.id.r_plat, t.platform)
            v.setTextColor(R.id.r_plat, if (gone) 0x66F4EAD2 else 0xFFFBE7B0.toInt())
            v.setOnClickFillInIntent(R.id.r_root, Intent())
            return v
        }
    }
}
