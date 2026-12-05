package com.fogtone.launcher

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHost
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * A separate set of screens, reached only by a quick triple tap on a blank part of a main
 * screen and left with the Home button. Nothing about it shows on the main screens.
 * Screens: app pages, full-screen websites and browsers that keep nothing (no history,
 * no cookies; each one starts fresh every time).
 */
class PrivateSpace(private val act: HomeActivity, private val prefs: SharedPreferences, private val host: AppWidgetHost) : FrameLayout(act) {

    private class Scr(val id: String, val kind: String, val url: String = "")

    private interface Page {
        val view: View
        fun onShown() {}
        fun back(): Boolean = false
        fun destroy() {}
        fun ownsTouch(rawX: Float, rawY: Float, dx: Float): Boolean = false
        fun applyInsets() {}
        fun pausePage() {}
        fun resumePage() {}
        val area: WidgetArea? get() = null
    }

    private val pager = PagerLayout(act)
    private val pages = ArrayList<Page>()
    private var insetTop = 0
    private var insetBottom = 0
    private val GOLD = 0xFFE9C46A.toInt()
    private val INK = 0xFFF2EEE6.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        addView(pager, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pager.ownsTouch = { x, y, dx -> pages.getOrNull(pager.current)?.ownsTouch(x, y, dx) == true }
        // Only the page on screen is active: the others are paused (no video or loading in the background).
        pager.onPageChanged = { i -> pages.forEachIndexed { j, p -> if (j == i) { p.resumePage(); p.onShown() } else p.pausePage() } }
    }

    val areas: List<WidgetArea> get() = pages.mapNotNull { it.area }

    // ── screens list ("ps_" keys; nothing here is shown elsewhere)

    private fun screens(): MutableList<Scr> {
        val raw = prefs.getString("ps_screens", null)
        if (raw == null) {
            val def = mutableListOf(
                Scr("p1", "apps"), Scr("p2", "web", "https://www.reddit.com/"), Scr("p3", "incog"), Scr("p4", "incog")
            )
            saveScreens(def)
            // First app page: Chrome, Reddit, TikTok.
            val keys = act.appKeysFor(listOf("com.android.chrome", "com.reddit.frontpage", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill"))
            prefs.edit().putString("ps_apps_p1", JSONArray(keys).toString()).putBoolean("ps_vpn_p1", true).apply()
            return def
        }
        val list = try {
            val a = JSONArray(raw)
            (0 until a.length()).map { val o = a.getJSONObject(it); Scr(o.getString("id"), o.getString("kind"), o.optString("url")) }.toMutableList()
        } catch (e: Exception) { mutableListOf(Scr("p1", "apps")) }
        if (!prefs.getBoolean("ps_velvet_added", false)) {
            prefs.edit().putBoolean("ps_velvet_added", true).apply()
            if (list.none { it.kind == "social" }) { list.add(minOf(1, list.size), Scr("pv", "social")); saveScreens(list) }
        }
        return list
    }

    private fun saveScreens(l: List<Scr>) {
        val a = JSONArray()
        for (s in l) a.put(JSONObject().put("id", s.id).put("kind", s.kind).put("url", s.url))
        prefs.edit().putString("ps_screens", a.toString()).apply()
    }

    // ── open / close

    fun open() {
        if (pages.isEmpty()) build()
        pager.setPage(0, false)
        visibility = View.VISIBLE
        alpha = 0f
        animate().alpha(1f).setDuration(220).start()
        pages.forEachIndexed { j, p -> if (j == 0) { p.resumePage(); p.onShown() } else p.pausePage() }
    }

    /** Everything is torn down: browsers forget what they saw. */
    fun close() {
        visibility = View.GONE
        for (p in pages) p.destroy()
        pages.clear()
        pager.removeAllViews()
    }

    /** Leaving to another app: everything here goes quiet. */
    fun pause() { for (p in pages) p.pausePage() }
    fun resume() { pages.getOrNull(pager.current)?.resumePage() }

    fun handleBack(): Boolean = pages.getOrNull(pager.current)?.back() == true

    /** Only nudges the spacing: never rebuilds (that would reload the pages and drop the keyboard). */
    fun setInsets(top: Int, bottom: Int) {
        if (top == insetTop && bottom == insetBottom) return
        insetTop = top; insetBottom = bottom
        for (p in pages) p.applyInsets()
    }

    private fun build(keepPage: Boolean = false) {
        val cur = pager.current
        for (p in pages) p.destroy()
        pages.clear()
        pager.removeAllViews()
        for (s in screens()) {
            val p: Page = when (s.kind) {
                "apps" -> AppsPage(s)
                "social" -> SocialHolder()
                "web" -> WebPage(s, incognito = false)
                else -> WebPage(s, incognito = true)
            }
            pages += p
            pager.addView(p.view)
        }
        if (keepPage) pager.setPage(cur, false)
    }

    // ── the menu (only reachable in here)

    private fun menu(here: Scr) {
        val netOn = prefs.getBoolean("ps_net_${here.id}", here.id == "p1")
        val items = arrayOf("Add an app here", "Add a widget here", "Add the black VPN button", "Background…", "Add a screen…", "Remove a screen…", "Leave",
            if (netOn) "Hide the connection panel" else "Show the connection panel")
        act.dialog().setTitle("These screens")
            .setItems(items) { _, w ->
                when (w) {
                    0 -> pickApp(here)
                    1 -> (pages.firstOrNull { (it as? AppsPage)?.s?.id == here.id }?.area)?.pick()
                    2 -> (pages.firstOrNull { (it as? AppsPage)?.s?.id == here.id }?.area)?.addVpnButton("power_black")
                    3 -> backgroundMenu(here)
                    4 -> addScreen()
                    5 -> removeScreen()
                    6 -> act.leavePrivate()
                    7 -> { prefs.edit().putBoolean("ps_net_${here.id}", !netOn).apply(); build(keepPage = true) }
                }
            }.show()
    }

    private fun backgroundMenu(s: Scr) {
        act.dialog().setTitle("Background")
            .setItems(arrayOf("Choose a photo…", "Plain black", "Darken the photo…")) { _, w ->
                when (w) {
                    0 -> { prefs.edit().putString("ps_bg_${s.id}", "photo").apply(); act.pickWallpaper("ps_${s.id}") }
                    1 -> { prefs.edit().putString("ps_bg_${s.id}", "black").apply(); applyBackgrounds() }
                    2 -> act.dialog().setTitle("Darken")
                        .setItems(arrayOf("None", "A little", "More", "A lot")) { _, d ->
                            prefs.edit().putInt("ps_dim_${s.id}", d).apply(); applyBackgrounds()
                        }.show()
                }
            }.show()
    }

    fun applyBackgrounds() { for (p in pages) (p as? AppsPage)?.applyBackground() }

    fun applyWebSettings() { for (p in pages) (p as? WebPage)?.applyLite() }

    private fun addScreen() {
        act.dialog().setTitle("Add a screen")
            .setItems(arrayOf("Apps and widgets", "A website, full screen", "A browser that keeps nothing", "Velvet")) { _, w ->
                val l = screens()
                val id = "p" + System.currentTimeMillis().toString(36)
                when (w) {
                    0 -> { l += Scr(id, "apps"); saveScreens(l); build(keepPage = true); pager.setPage(l.size - 1, true) }
                    1 -> {
                        val e = EditText(act).apply { hint = "e.g. reddit.com"; isSingleLine = true; inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI }
                        act.dialog().setTitle("Website").setView(e)
                            .setPositiveButton("Add") { _, _ ->
                                var u = e.text.toString().trim()
                                if (u.isNotEmpty()) {
                                    if (!u.startsWith("http")) u = "https://$u"
                                    l += Scr(id, "web", u); saveScreens(l); build(keepPage = true); pager.setPage(l.size - 1, true)
                                }
                            }.setNegativeButton("Cancel", null).show()
                    }
                    2 -> { l += Scr(id, "incog"); saveScreens(l); build(keepPage = true); pager.setPage(l.size - 1, true) }
                    3 -> if (l.none { it.kind == "social" }) { l += Scr(id, "social"); saveScreens(l); build(keepPage = true); pager.setPage(l.size - 1, true) }
                }
            }.show()
    }

    private fun removeScreen() {
        val l = screens()
        if (l.size <= 1) { act.toastText("This is the last screen"); return }
        val names = l.mapIndexed { i, s -> "${i + 1}. " + when (s.kind) { "apps" -> "Apps"; "social" -> "Velvet"; "web" -> Uri.parse(s.url).host ?: s.url; else -> "Browser" } }
        act.dialog().setTitle("Remove which screen?")
            .setItems(names.toTypedArray()) { _, w ->
                val gone = l.removeAt(w)
                prefs.edit().remove("ps_apps_${gone.id}").apply()
                saveScreens(l); build(keepPage = false); pager.setPage(0, false)
            }.show()
    }

    private fun pickApp(s: Scr) {
        val apps = act.allApps()
        act.dialog().setTitle("Add an app")
            .setItems(apps.map { it.label }.toTypedArray()) { _, w ->
                val key = apps[w].key
                val cur = appKeys(s)
                if (key !in cur) { cur += key; prefs.edit().putString("ps_apps_${s.id}", JSONArray(cur).toString()).apply() }
                (pages.firstOrNull { (it as? AppsPage)?.s?.id == s.id } as? AppsPage)?.renderApps()
            }.show()
    }

    private fun appKeys(s: Scr): MutableList<String> = try {
        val a = JSONArray(prefs.getString("ps_apps_${s.id}", "[]")); (0 until a.length()).map { a.getString(it) }.toMutableList()
    } catch (e: Exception) { mutableListOf() }

    // ── an apps page: icons (no names), widgets and the black VPN button. No clock.

    private inner class AppsPage(val s: Scr) : Page {
        val root = FrameLayout(act)
        val grid = GridLayout(act).apply { columnCount = 4 }
        val bg = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val shade = View(act)
        var net: NetPanel? = null

        fun applyBackground() {
            val photo = if (prefs.getString("ps_bg_${s.id}", "black") == "photo") WallpaperStore.loadSlot(act, "ps_${s.id}") else null
            bg.setImageBitmap(photo)
            val a = when (prefs.getInt("ps_dim_${s.id}", 1)) { 0 -> 0x00; 1 -> 0x40; 2 -> 0x80; else -> 0xB8 }
            shade.setBackgroundColor(if (photo == null) 0 else (a shl 24))
        }
        override val area = WidgetArea(act, prefs, host, "widgets_ps_${s.id}", null)
        override val view: View get() = root

        init {
            root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF050505.toInt(), 0xFF0B0B0B.toInt(), 0xFF000000.toInt()))
            // A long press on empty space opens the menu.
            val gd = GestureDetector(act, object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent) = true
                override fun onLongPress(e: MotionEvent) { root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); menu(s) }
            })
            root.setOnTouchListener { _, e -> gd.onTouchEvent(e); true }
            root.addView(bg, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            root.addView(shade, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            applyBackground()
            root.addView(grid, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply {
                bottomMargin = insetBottom + dp(110)
            })
            area.freeLayer = root
            area.rebuild()
            renderApps()
            // Connection panel on the first page (can be hidden from the menu).
            if (prefs.getBoolean("ps_net_${s.id}", s.id == "p1")) {
                net = NetPanel(act, prefs) { applyWebSettings() }
                root.addView(net, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
                    topMargin = insetTop + dp(16); leftMargin = dp(16); rightMargin = dp(16)
                })
            }
            // First time: put the black VPN button on the first page.
            if (prefs.getBoolean("ps_vpn_${s.id}", false)) {
                prefs.edit().putBoolean("ps_vpn_${s.id}", false).apply()
                if (area.count == 0) root.post { area.addVpnButton("power_black") }
            }
        }

        override fun pausePage() { net?.pause() }
        override fun resumePage() { net?.resume() }

        override fun applyInsets() {
            (grid.layoutParams as? LayoutParams)?.let { it.bottomMargin = insetBottom + dp(110); grid.layoutParams = it }
            (net?.layoutParams as? LayoutParams)?.let { it.topMargin = insetTop + dp(16); net?.layoutParams = it }
        }

        fun renderApps() {
            grid.removeAllViews()
            val size = act.homeIconPx()
            for (key in appKeys(s)) {
                val e = act.appByKey(key) ?: continue
                grid.addView(ImageView(act).apply {
                    setImageBitmap(act.iconFor(e, size))
                    contentDescription = e.label
                    setOnClickListener { act.launch(e, this) }
                    setOnLongClickListener {
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        act.dialog().setTitle(e.label).setItems(arrayOf("Remove from this screen")) { _, _ ->
                            val cur = appKeys(s); cur.remove(key)
                            prefs.edit().putString("ps_apps_${s.id}", JSONArray(cur).toString()).apply()
                            renderApps()
                        }.show()
                        true
                    }
                }, GridLayout.LayoutParams().apply { width = size; height = size; setMargins(dp(12), dp(12), dp(12), dp(12)) })
            }
        }
    }

    // ── Velvet (one per set of screens; it keeps running while you're in here)

    private var velvet: VelvetPage? = null

    private inner class SocialHolder : Page {
        val v = velvet ?: VelvetPage(act, prefs).also { velvet = it }
        override val view: View get() = v
        init { v.setInsets(insetTop, insetBottom) }
        override fun applyInsets() { v.setInsets(insetTop, insetBottom) }
        override fun onShown() { v.onShown() }
        override fun back() = v.back()
        override fun ownsTouch(rawX: Float, rawY: Float, dx: Float) = v.ownsTouch()
    }

    // ── a full-screen web page; "incognito" ones keep nothing and start fresh each time

    private inner class WebPage(val s: Scr, val incognito: Boolean) : Page {
        val frame = FrameLayout(act)
        val root = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        /** Sign-in windows a site opens (e.g. "Continue with Google") show on top, then close themselves. */
        private val popups = ArrayList<View>()
        private var web: WebView? = null
        private var loaded = false
        @Volatile private var sideways = -1
        private val profile = "ps_" + s.id
        private var address: EditText? = null
        private val bar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressDrawable.setColorFilter(GOLD, android.graphics.PorterDuff.Mode.SRC_IN)
        }
        override val view: View get() = frame

        private val topSpace = View(act)
        private val bottomSpace = View(act)

        override fun applyInsets() {
            topSpace.layoutParams = LinearLayout.LayoutParams(-1, insetTop)
            bottomSpace.layoutParams = LinearLayout.LayoutParams(-1, insetBottom)
        }

        init {
            root.addView(topSpace, LinearLayout.LayoutParams(-1, insetTop))
            if (incognito) root.addView(addressBar())
            root.addView(bar, LinearLayout.LayoutParams(-1, dp(2)))
            val w = makeWeb()
            web = w
            root.addView(w, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(bottomSpace, LinearLayout.LayoutParams(-1, insetBottom))
            frame.addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        private fun openPopup(resultMsg: android.os.Message): Boolean {
            val holder = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK); isClickable = true }
            val pw = makeWeb(popup = true)
            holder.addView(View(act), LinearLayout.LayoutParams(-1, insetTop))
            holder.addView(TextView(act).apply {
                text = "✕  Close"; setTextColor(GOLD); textSize = 15f; setPadding(dp(16), dp(10), dp(16), dp(10))
                setOnClickListener { closePopup(pw) }
            })
            holder.addView(pw, LinearLayout.LayoutParams(-1, 0, 1f))
            holder.addView(View(act), LinearLayout.LayoutParams(-1, insetBottom))
            holder.tag = pw
            frame.addView(holder, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            popups += holder
            val t = resultMsg.obj as WebView.WebViewTransport
            t.webView = pw
            resultMsg.sendToTarget()
            return true
        }

        private fun closePopup(w: WebView) {
            val h = popups.firstOrNull { it.tag === w } ?: return
            popups.remove(h)
            frame.removeView(h)
            try { w.destroy() } catch (_: Exception) {}
            // Back on the page you signed in from: show the result.
            web?.postDelayed({
                val m = web ?: return@postDelayed
                if (m.url.isNullOrBlank() || m.url == "about:blank") m.loadUrl(s.url.ifBlank { "https://duckduckgo.com/" }) else m.reload()
            }, 300)
        }

        private fun closePopupQuiet(h: View, w: WebView) {
            popups.remove(h); frame.removeView(h); try { w.destroy() } catch (_: Exception) {}
        }

        private fun addressBar(): View {
            val row = LinearLayout(act).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(8), dp(8))
            }
            val pill = LinearLayout(act).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply { setColor(0xFF161616.toInt()); cornerRadius = dp(22).toFloat(); setStroke(dp(1), 0x33FFFFFF) }
                setPadding(dp(14), 0, dp(6), 0)
            }
            pill.addView(TextView(act).apply { text = "◐"; setTextColor(0xFFBDBDBD.toInt()); textSize = 15f; setPadding(0, 0, dp(8), 0) })
            val ed = EditText(act).apply {
                hint = "Search or type a web address"; setHintTextColor(0x80FFFFFF.toInt()); setTextColor(INK); textSize = 15f
                background = null; isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_GO
                inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                setSelectAllOnFocus(true)
                setOnEditorActionListener { v, a, e ->
                    if (a == EditorInfo.IME_ACTION_GO || e?.keyCode == KeyEvent.KEYCODE_ENTER) { go(v.text.toString()); true } else false
                }
            }
            address = ed
            pill.addView(ed, LinearLayout.LayoutParams(0, dp(44), 1f))
            pill.addView(TextView(act).apply {
                text = "↻"; setTextColor(GOLD); textSize = 18f; setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener { web?.reload() }
            })
            row.addView(pill, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(act).apply {
                text = "✕"; setTextColor(0xFFBDBDBD.toInt()); textSize = 17f; setPadding(dp(12), dp(6), dp(8), dp(6))
                contentDescription = "Start again"
                setOnClickListener { fresh() }
            })
            return row
        }

        @SuppressLint("SetJavaScriptEnabled")
        private fun makeWeb(popup: Boolean = false): WebView {
            val w = WebView(act)
            if (incognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                // Its own cookie jar and storage, wiped when you leave.
                try {
                    ProfileStore.getInstance().getOrCreateProfile(profile)
                    WebViewCompat.setProfile(w, profile)
                } catch (_: Exception) {}
            }
            w.setBackgroundColor(Color.BLACK)
            w.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                loadWithOverviewMode = true
                useWideViewPort = true
                mediaPlaybackRequiresUserGesture = true
                javaScriptCanOpenWindowsAutomatically = true
                setSupportMultipleWindows(true)
                if (incognito) { @Suppress("DEPRECATION") saveFormData = false } // cache stays on (it's wiped with the profile): much faster
                userAgentString = userAgentString.replace("; wv", "").replace(Regex("Version/\\S+ "), "")
                val lite = prefs.getBoolean("ps_lite", false)
                blockNetworkImage = lite; loadsImagesAutomatically = !lite
            }
            if (!incognito) CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
            w.addJavascriptInterface(object {
                @android.webkit.JavascriptInterface fun sideways(on: Boolean) { sideways = if (on) 1 else 0 }
            }, "FogtoneShop")
            w.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) sideways = -1; false }
            w.webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, p: Int) {
                    if (popup) return
                    bar.progress = p; bar.visibility = if (p >= 100) View.INVISIBLE else View.VISIBLE
                }
                override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean = openPopup(resultMsg)
                override fun onCloseWindow(window: WebView) { closePopup(window) }
            }
            w.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, req: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? {
                    if (!prefs.getBoolean("ps_block", true) || req.isForMainFrame) return null
                    val h = req.url.host ?: return null
                    return if (AdBlock.blocked(h)) android.webkit.WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0))) else null
                }
                override fun shouldOverrideUrlLoading(view: WebView, req: android.webkit.WebResourceRequest): Boolean {
                    val sch = req.url.scheme
                    if (sch == "http" || sch == "https" || sch == "about" || sch == "blob" || sch == "data") return false
                    // App links (e.g. "open in the Reddit app") are ignored so you stay on the page.
                    return true
                }
                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    if (popup) return
                    if (address?.hasFocus() == false) address?.setText(url)
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (popup) return
                    view.evaluateJavascript(SIDEWAYS_JS, null)
                    if (address?.hasFocus() == false) address?.setText(url)
                    if (!incognito) CookieManager.getInstance().flush()
                }
            }
            return w
        }

        private fun go(text: String) {
            val t = text.trim()
            if (t.isEmpty()) return
            val url = when {
                t.startsWith("http://") || t.startsWith("https://") -> t
                !t.contains(' ') && t.contains('.') -> "https://$t"
                else -> "https://duckduckgo.com/?q=" + URLEncoder.encode(t, "UTF-8")
            }
            address?.clearFocus()
            (act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(root.windowToken, 0)
            web?.loadUrl(url)
        }

        /** Throw this browser away and start a clean one. */
        private fun fresh() {
            val i = root.indexOfChild(web)
            destroy()
            val w = makeWeb(); web = w
            root.addView(w, i, LinearLayout.LayoutParams(-1, 0, 1f))
            loaded = false
            address?.setText("")
            onShown()
        }

        override fun onShown() {
            if (loaded) return
            loaded = true
            web?.loadUrl(if (incognito) "https://duckduckgo.com/" else s.url)
        }

        override fun pausePage() {
            web?.let { it.onPause(); it.evaluateJavascript("document.querySelectorAll('video,audio').forEach(function(m){try{m.pause()}catch(e){}})", null) }
        }
        override fun resumePage() { web?.onResume() }

        fun applyLite() {
            val lite = prefs.getBoolean("ps_lite", false)
            web?.settings?.blockNetworkImage = lite
            web?.settings?.loadsImagesAutomatically = !lite
        }

        override fun back(): Boolean {
            (popups.lastOrNull()?.tag as? WebView)?.let { p -> if (p.canGoBack()) p.goBack() else closePopup(p); return true }
            val w = web ?: return false; if (w.canGoBack()) { w.goBack(); return true }; return false
        }

        override fun ownsTouch(rawX: Float, rawY: Float, dx: Float): Boolean {
            if (popups.isNotEmpty()) return true
            val w = web ?: return false
            val r = android.graphics.Rect()
            if (!w.getGlobalVisibleRect(r) || !r.contains(rawX.toInt(), rawY.toInt())) return false
            if (w.canScrollHorizontally(if (dx > 0) -1 else 1)) return true
            return sideways != 0
        }

        override fun destroy() {
            for (h in popups.toList()) (h.tag as? WebView)?.let { closePopupQuiet(h, it) }
            val w = web ?: return
            web = null
            try {
                (w.parent as? android.view.ViewGroup)?.removeView(w)
                if (incognito) { w.clearHistory(); w.clearCache(true); w.clearFormData() }
                w.destroy()
            } catch (_: Exception) {}
            if (incognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                // Wipe its cookies and storage once the page has fully gone.
                act.window.decorView.postDelayed({ try { ProfileStore.getInstance().deleteProfile(profile) } catch (_: Exception) {} }, 800)
            }
        }
    }

    companion object {
        /** Tells Fogtone when a touch is on something that scrolls sideways (galleries, carousels). */
        private const val SIDEWAYS_JS = """
(function(){
  if (window.__fgSide) return; window.__fgSide=1;
  function sideways(el){
    for(;el&&el!==document.documentElement;el=el.parentElement){
      var cs=getComputedStyle(el);
      if((cs.overflowX=='auto'||cs.overflowX=='scroll')&&el.scrollWidth>el.clientWidth+4) return 1;
      if(cs.scrollSnapType&&cs.scrollSnapType!='none'&&el.scrollWidth>el.clientWidth+4) return 1;
      if(el.getAttribute&&el.getAttribute('aria-roledescription')=='carousel') return 1;
      var c=el.className; c=(c&&c.baseVal!==undefined)?c.baseVal:(c||'');
      if(/carousel|swiper|slider|slick|glide|splide|gallery|scroller|flicking/i.test(c)) return 1;
    }
    return 0;
  }
  document.addEventListener('touchstart',function(e){ try{ FogtoneShop.sideways(sideways(e.target)==1); }catch(x){} },{capture:true,passive:true});
})();
"""
    }
}


/** Ad and tracker servers the browsers on these screens skip (they're a big part of slow pages). */
object AdBlock {
    private val HOSTS = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com", "googletagmanager.com",
        "googletagservices.com", "adservice.google.com", "pagead2.googlesyndication.com", "imasdk.googleapis.com",
        "facebook.net", "connect.facebook.net", "scorecardresearch.com", "amazon-adsystem.com", "adnxs.com", "taboola.com",
        "outbrain.com", "criteo.com", "criteo.net", "hotjar.com", "moatads.com", "rubiconproject.com", "pubmatic.com", "openx.net",
        "quantserve.com", "quantcount.com", "chartbeat.com", "chartbeat.net", "adsrvr.org", "casalemedia.com", "indexww.com",
        "teads.tv", "smartadserver.com", "yieldmo.com", "sharethrough.com", "media.net", "bidswitch.net", "3lift.com",
        "omtrdc.net", "demdex.net", "everesttech.net", "krxd.net", "bluekai.com", "adform.net", "mathtag.com", "zemanta.com",
        "segment.io", "segment.com", "mixpanel.com", "branch.io", "app-measurement.com", "crashlytics.com", "newrelic.com", "nr-data.net",
        "alb.reddit.com", "events.reddit.com", "events.redditmedia.com", "redditstatic.com/ads", "ads.reddit.com",
        "analytics.tiktok.com", "ads.tiktok.com", "log.byteoversea.com", "mon.byteoversea.com",
        "ads-twitter.com", "analytics.twitter.com", "static.ads-twitter.com", "bat.bing.com", "clarity.ms",
        "adcolony.com", "applovin.com", "unityads.unity3d.com", "inmobi.com", "vungle.com", "yandex.ru/metrika", "mc.yandex.ru"
    )

    fun blocked(host: String): Boolean {
        var h = host.lowercase()
        while (true) {
            if (h in HOSTS) return true
            val i = h.indexOf('.')
            if (i < 0 || h.indexOf('.', i + 1) < 0) return false
            h = h.substring(i + 1)
        }
    }
}
