package com.fogtone.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Connection panel: watches the network (Wi-Fi or mobile, signal, VPN), tests speed and
 * delay, says what's slowing things down and offers fixes: reconnect the VPN to the fastest
 * server, block ads and trackers in the browsers, or save data by skipping pictures.
 */
class NetPanel(private val act: HomeActivity, private val prefs: SharedPreferences, private val onWebSettings: () -> Unit) : LinearLayout(act) {

    private val GOLD = 0xFFE9C46A.toInt()
    private val GOLD_HI = 0xFFFBE7B0.toInt()
    private val INK = 0xFFF2EEE6.toInt()
    private val MUTED = 0x99F2EEE6.toInt()
    private val WARN = 0xFFF2A86B.toInt()
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private val cond = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    private val condB = Typeface.create("sans-serif-condensed", Typeface.BOLD)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val netVal = value()
    private val vpnVal = value()
    private val speedVal = value()
    private val delayVal = value()
    private val verdict = TextView(act).apply { textSize = 13f; typeface = cond; setTextColor(MUTED); setPadding(0, dp(8), 0, dp(2)) }
    private val testBtn: TextView
    private var busy = false
    private var lastDelay = -1
    private var lastSpeed = -1.0

    init {
        orientation = VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xE60C0B09.toInt(), 0xE6070706.toInt())).apply {
            cornerRadius = dp(20).toFloat(); setStroke(dp(1), 0x59E9C46A)
        }
        isClickable = true

        addView(LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(act).apply { text = "CONNECTION"; setTextColor(GOLD); textSize = 11f; letterSpacing = 0.18f; typeface = condB },
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(act).apply { text = "LIVE"; setTextColor(0x80E9C46A.toInt()); textSize = 10f; letterSpacing = 0.16f; typeface = cond })
        })

        val grid = LinearLayout(act).apply { orientation = HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        grid.addView(cell("NETWORK", netVal), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        grid.addView(cell("VPN", vpnVal), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(grid)
        val grid2 = LinearLayout(act).apply { orientation = HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        grid2.addView(cell("DOWNLOAD", speedVal), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        grid2.addView(cell("DELAY", delayVal), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(grid2)
        addView(verdict)

        val btns = LinearLayout(act).apply { orientation = HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        testBtn = button("Test speed", filled = true) { speedTest() }
        btns.addView(testBtn, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        btns.addView(button("Faster VPN server", filled = false) { reconnectVpn() }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(btns)

        val toggles = LinearLayout(act).apply { orientation = HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        toggles.addView(toggle("Block ads & trackers", "ps_block", true), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        toggles.addView(toggle("Save data (no pictures)", "ps_lite", false), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(toggles)
    }

    private fun value() = TextView(act).apply { textSize = 17f; typeface = condB; setTextColor(GOLD_HI); maxLines = 1; text = "—" }

    private fun cell(label: String, v: TextView) = LinearLayout(act).apply {
        orientation = VERTICAL
        addView(TextView(act).apply { text = label; setTextColor(0xB3D9B76A.toInt()); textSize = 9.5f; letterSpacing = 0.16f; typeface = cond })
        addView(v)
    }

    private fun button(t: String, filled: Boolean, onTap: () -> Unit) = TextView(act).apply {
        text = t; textSize = 13.5f; typeface = condB; gravity = Gravity.CENTER; maxLines = 1
        setPadding(dp(8), dp(10), dp(8), dp(10))
        setTextColor(if (filled) 0xFF14110A.toInt() else GOLD)
        background = if (filled) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFF6DC93.toInt(), GOLD, 0xFFC99A3F.toInt())).apply { cornerRadius = dp(14).toFloat() }
        else GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setStroke(dp(1), 0x8CE9C46A.toInt()) }
        setOnClickListener { onTap() }
    }

    private fun toggle(t: String, key: String, def: Boolean) = TextView(act).apply {
        textSize = 12.5f; typeface = cond; gravity = Gravity.CENTER
        setPadding(dp(6), dp(9), dp(6), dp(9))
        fun paint() {
            val on = prefs.getBoolean(key, def)
            text = (if (on) "● " else "○ ") + t
            setTextColor(if (on) GOLD_HI else MUTED)
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(if (on) 0x26E9C46A else 0); setStroke(dp(1), if (on) 0x8CE9C46A.toInt() else 0x33FFFFFF) }
        }
        paint()
        setOnClickListener { prefs.edit().putBoolean(key, !prefs.getBoolean(key, def)).apply(); paint(); onWebSettings() }
    }

    // ── live watching

    private val tick = object : Runnable {
        override fun run() { refreshStatus(); ui.postDelayed(this, 3000) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ui.post(tick)
        ui.postDelayed({ delayTest() }, 1500)
    }

    fun pause() = ui.removeCallbacks(tick)
    fun resume() { ui.removeCallbacks(tick); ui.post(tick) }

    override fun onDetachedFromWindow() {
        ui.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    private var weakSignal = false

    private fun refreshStatus() {
        val cm = act.getSystemService(ConnectivityManager::class.java)
        var wifi = false; var cell = false
        try {
            for (n in cm.allNetworks) {
                val c = cm.getNetworkCapabilities(n) ?: continue
                if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) wifi = true
                if (c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) cell = true
            }
        } catch (_: Exception) {}
        weakSignal = false
        netVal.text = when {
            wifi -> {
                val rssi = try {
                    @Suppress("DEPRECATION") act.applicationContext.getSystemService(WifiManager::class.java).connectionInfo.rssi
                } catch (_: Exception) { -127 }
                val q = when { rssi >= -60 -> "strong"; rssi >= -70 -> "good"; rssi >= -78 -> "weak"; rssi > -127 -> "very weak"; else -> "" }
                weakSignal = rssi in -126..-71
                "Wi-Fi" + if (q.isNotEmpty()) " · $q" else ""
            }
            cell -> {
                val lvl = try { if (android.os.Build.VERSION.SDK_INT >= 28) act.getSystemService(TelephonyManager::class.java).signalStrength?.level ?: -1 else -1 } catch (_: Exception) { -1 }
                weakSignal = lvl in 0..1
                "Mobile" + when (lvl) { 4, 3 -> " · strong"; 2 -> " · good"; 1 -> " · weak"; 0 -> " · very weak"; else -> "" }
            }
            else -> "Offline"
        }
        netVal.setTextColor(if (weakSignal || (!wifi && !cell)) WARN else GOLD_HI)
        val vpn = Vpn.isOn(act)
        vpnVal.text = if (vpn) "On" else "Off"
        vpnVal.setTextColor(if (vpn) GOLD_HI else WARN)
        updateVerdict(vpn)
    }

    private fun updateVerdict(vpn: Boolean) {
        val tips = ArrayList<String>()
        if (weakSignal) tips += "Weak signal: move closer to the router, or switch between Wi-Fi and mobile."
        if (lastDelay > 180 && vpn) tips += "Slow VPN route: tap Faster VPN server."
        else if (lastDelay > 180) tips += "High delay on this network."
        if (lastSpeed in 0.0..5.0) tips += if (vpn) "Low speed: try Faster VPN server, and turn on Save data." else "Low speed: turn on Save data."
        if (!vpn) tips += "VPN is off: tap the VPN button to turn it on."
        verdict.text = when {
            tips.isNotEmpty() -> tips.joinToString("\n")
            lastSpeed > 0 -> "Looking good."
            else -> "Tap Test speed to check how fast it is."
        }
        verdict.setTextColor(if (tips.isNotEmpty()) WARN else MUTED)
    }

    // ── tests

    /** Delay: time for a tiny request, after the connection is open (best of 4). */
    private fun delayTest() {
        io.execute {
            var best = Int.MAX_VALUE
            for (i in 0 until 5) {
                try {
                    val t0 = SystemClock.elapsedRealtime()
                    val c = URL("https://speed.cloudflare.com/__down?bytes=0").openConnection() as HttpURLConnection
                    c.connectTimeout = 5000; c.readTimeout = 5000; c.useCaches = false
                    c.inputStream.use { it.readBytes() }
                    val ms = (SystemClock.elapsedRealtime() - t0).toInt()
                    if (i > 0) best = minOf(best, ms) // first one includes setting up the connection
                } catch (_: Exception) {}
            }
            ui.post {
                lastDelay = if (best == Int.MAX_VALUE) -1 else best
                delayVal.text = if (lastDelay < 0) "—" else "$lastDelay ms"
                delayVal.setTextColor(if (lastDelay > 180) WARN else GOLD_HI)
                updateVerdict(Vpn.isOn(act))
            }
        }
    }

    /** Download for up to 6 seconds (at most 25 MB) and work out the speed. */
    private fun speedTest() {
        if (busy) return
        busy = true
        testBtn.text = "Testing…"
        speedVal.text = "…"
        delayTest()
        io.execute {
            var mbps = -1.0
            try {
                val c = URL("https://speed.cloudflare.com/__down?bytes=25000000").openConnection() as HttpURLConnection
                c.connectTimeout = 6000; c.readTimeout = 6000; c.useCaches = false
                val buf = ByteArray(64 * 1024)
                var total = 0L
                c.inputStream.use { ins ->
                    val t0 = SystemClock.elapsedRealtime()
                    var last = t0
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        val now = SystemClock.elapsedRealtime()
                        if (now - last > 400) {
                            last = now
                            val live = total * 8.0 / ((now - t0) / 1000.0) / 1_000_000
                            ui.post { speedVal.text = String.format(java.util.Locale.UK, "%.1f Mbps", live) }
                        }
                        if (now - t0 > 6000) break
                    }
                    val secs = (SystemClock.elapsedRealtime() - t0) / 1000.0
                    if (secs > 0) mbps = total * 8.0 / secs / 1_000_000
                }
            } catch (_: Exception) {}
            ui.post {
                busy = false
                testBtn.text = "Test speed"
                lastSpeed = mbps
                speedVal.text = if (mbps < 0) "Failed" else String.format(java.util.Locale.UK, "%.1f Mbps", mbps)
                speedVal.setTextColor(if (mbps in 0.0..5.0) WARN else GOLD_HI)
                updateVerdict(Vpn.isOn(act))
            }
        }
    }

    private fun reconnectVpn() {
        vpnVal.text = "Switching…"
        PowerSkin.reconnect(act) { ok ->
            vpnVal.text = if (ok) "On" else if (Vpn.isOn(act)) "On" else "Off"
            if (!ok && !Vpn.isOn(act)) act.toastText("Couldn't reach the VPN button. Open Proton VPN to connect.")
            ui.postDelayed({ delayTest() }, 1500)
        }
    }
}
