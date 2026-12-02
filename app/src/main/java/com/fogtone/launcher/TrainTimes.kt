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
            val r = board(p, key, pair.first, pair.second) ?: return "Couldn't reach National Rail"
            if (r.has("error")) return r.getString("error")
            out.put(dir, r)
        }
        out.put("time", System.currentTimeMillis())
        p.edit().putString(DATA, out.toString()).apply()
        return null
    }

    private fun board(p: SharedPreferences, key: String, from: String, to: String): JSONObject? {
        val known = p.getString(BASE, null)
        val tryBases = if (known != null) listOf(known) + bases.filter { it != known } else bases
        for (base in tryBases) {
            try {
                val c = URL("$base/GetDepartureBoard/$from?numRows=4&filterCrs=$to&filterType=to").openConnection() as HttpURLConnection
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
        }.take(2)
    }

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
        val v = RemoteViews(ctx.packageName, R.layout.widget_trains)
        val a = from(p); val b = to(p)
        v.setTextViewText(R.id.t_title, "${name(a)} ⇄ ${name(b)}")
        v.setTextViewText(R.id.t_label_a, "TO ${name(b).uppercase()}")
        v.setTextViewText(R.id.t_label_b, "TO ${name(a).uppercase()}")
        val data = p.getString(DATA, null)?.let { try { JSONObject(it) } catch (e: Exception) { null } }
        val err = p.getString("train_err", null)
        val noKey = p.getString(KEY, null).isNullOrBlank()

        val rows = listOf(
            Triple("a", intArrayOf(R.id.t_a0, R.id.t_a0_time, R.id.t_a0_status, R.id.t_a0_plat), 0),
            Triple("a", intArrayOf(R.id.t_a1, R.id.t_a1_time, R.id.t_a1_status, R.id.t_a1_plat), 1),
            Triple("b", intArrayOf(R.id.t_b0, R.id.t_b0_time, R.id.t_b0_status, R.id.t_b0_plat), 0),
            Triple("b", intArrayOf(R.id.t_b1, R.id.t_b1_time, R.id.t_b1_status, R.id.t_b1_plat), 1)
        )
        for ((dir, ids4, i) in rows) {
            val t = trains(data?.optJSONObject(dir)).getOrNull(i)
            if (t == null) {
                v.setTextViewText(ids4[1], if (i == 0) "--:--" else "")
                v.setTextViewText(ids4[2], if (i == 0 && data != null && !noKey) "No direct trains soon" else "")
                v.setTextViewText(ids4[3], "")
                continue
            }
            v.setTextViewText(ids4[1], t.std)
            val (status, colour) = when {
                t.cancelled -> "Cancelled" to 0xFFE89A84.toInt()
                t.etd.equals("On time", true) -> {
                    val mins = minutesUntil(t.std)
                    (if (mins != null && mins >= 0) "On time · ${if (mins == 0) "now" else "$mins min"}" else "On time") to 0xFFE9C46A.toInt()
                }
                t.etd.matches(Regex("\\d\\d:\\d\\d")) -> {
                    val mins = minutesUntil(t.etd)
                    ("Expected ${t.etd}" + if (mins != null && mins >= 0) " · $mins min" else "") to 0xFFF2B865.toInt()
                }
                else -> t.etd to 0xFFF2B865.toInt() // "Delayed"
            }
            v.setTextViewText(ids4[2], status)
            v.setTextColor(ids4[2], colour)
            v.setTextViewText(ids4[3], if (t.platform.isNotBlank()) "Plat ${t.platform}" else "")
        }

        val updated = data?.optLong("time") ?: 0L
        v.setTextViewText(R.id.t_updated, if (updated > 0) "LIVE · " + SimpleDateFormat("HH:mm", Locale.UK).format(Date(updated)) else "LIVE")
        val note = when {
            noKey -> "Tap to add your free National Rail key"
            err != null -> "$err · tap to try again"
            else -> null
        }
        v.setViewVisibility(R.id.t_note, if (note != null) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.t_note, note ?: "")

        // Tap: refresh now (or set up the key first). Long-press for Fogtone's widget menu still works.
        val tap = PendingIntent.getActivity(
            ctx, 501, Intent(ctx, TrainSetupActivity::class.java).putExtra("refresh", !noKey).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        v.setOnClickPendingIntent(R.id.t_root, tap)
        for (id in ids) m.updateAppWidget(id, v)
    }
}

class TrainTimesWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) {
        TrainTimes.render(ctx)
        TrainTimes.refresh(ctx)
        TrainTimes.schedule(ctx)
    }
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

/** Tapping the widget: refresh, or (first time / long-pressed settings) add your key and stations. */
class TrainSetupActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = TrainTimes.prefs(this)
        // Opened while adding the widget (or from Widget settings): the widget is kept either way.
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (intent.getBooleanExtra("refresh", false)) {
            TrainTimes.refresh(this, force = true)
            android.widget.Toast.makeText(this, "Checking live trains…", android.widget.Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val gold = 0xFFF3D58B.toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = GradientDrawable().apply { setColor(0xF5161410.toInt()); cornerRadius = dp(22).toFloat(); setStroke(dp(1), 0x55F3D58B) }
        }
        fun label(t: String) = TextView(this).apply { text = t; setTextColor(0x99F4EAD2.toInt()); textSize = 13f; setPadding(0, dp(10), 0, dp(4)) }
        fun field(v: String, hint: String, caps: Boolean) = EditText(this).apply {
            setText(v); this.hint = hint
            setTextColor(Color.WHITE); setHintTextColor(0x66FFFFFF); textSize = 16f
            isSingleLine = true
            inputType = if (caps) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            background = GradientDrawable().apply { setColor(0xFF1E1A12.toInt()); cornerRadius = dp(12).toFloat(); setStroke(dp(1), 0x33F3D58B) }
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        box.addView(TextView(this).apply { text = "TRAIN TIMES"; setTextColor(gold); textSize = 12f; letterSpacing = 0.14f; typeface = Typeface.DEFAULT_BOLD })
        box.addView(TextView(this).apply {
            text = "Live times come from National Rail. They need a free key: sign up at the Rail Data Marketplace, subscribe to “Live Departure Board”, then copy the Consumer key from its Specification tab. It stays on this phone."
            setTextColor(0xFFF4EAD2.toInt()); textSize = 13f; setPadding(0, dp(8), 0, 0)
        })
        box.addView(TextView(this).apply {
            text = "Get a free key ↗"
            setTextColor(gold); textSize = 14f; typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(10), 0, dp(4))
            setOnClickListener {
                val u = Uri.parse(TrainTimes.SIGNUP)
                try { startActivity(Intent(Intent.ACTION_VIEW, u).setPackage("com.brave.browser")) } catch (e: Exception) {
                    try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (e2: Exception) { }
                }
            }
        })
        box.addView(label("Consumer key"))
        val key = field(p.getString(TrainTimes.KEY, "") ?: "", "Paste your key", false)
        box.addView(key)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val fromCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val toCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fromCol.addView(label("Station code"))
        val from = field(TrainTimes.from(p), "DEW", true); fromCol.addView(from)
        toCol.addView(label("Other station"))
        val to = field(TrainTimes.to(p), "LDS", true); toCol.addView(to)
        row.addView(fromCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        row.addView(toCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row)
        box.addView(TextView(this).apply {
            text = "Save"
            setTextColor(0xFF121212.toInt()); textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            background = GradientDrawable().apply { setColor(gold); cornerRadius = dp(16).toFloat() }
            setOnClickListener {
                p.edit()
                    .putString(TrainTimes.KEY, key.text.toString().trim())
                    .putString(TrainTimes.FROM, from.text.toString().trim().uppercase().ifEmpty { "DEW" })
                    .putString(TrainTimes.TO, to.text.toString().trim().uppercase().ifEmpty { "LDS" })
                    .apply()
                TrainTimes.refresh(this@TrainSetupActivity, force = true)
                TrainTimes.schedule(this@TrainSetupActivity)
                finish()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        setContentView(box)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
    }
}
