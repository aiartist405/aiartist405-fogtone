package com.fogtone.launcher

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import java.net.URLEncoder

/** Black-and-gold shopping widgets: a search box and three quick links for each shop. */
object Shops {
    class Link(val label: String, val icon: Int, val url: String?)
    class Shop(
        val id: String, val name: String, val pkg: String, val home: String, val search: (String) -> String, val links: List<Link>,
        /** White-and-gold look instead of black-and-gold. */
        val light: Boolean = false,
        /** Your account lives in the app: never fall back to a browser (you wouldn't be signed in there). */
        val appOnly: Boolean = false
    )

    val ALL = listOf(
        Shop(
            "amazon", "Amazon", "com.amazon.mShop.android.shopping", "https://www.amazon.co.uk/",
            { q -> "https://www.amazon.co.uk/s?k=" + URLEncoder.encode(q, "UTF-8") },
            listOf(
                Link("Orders", R.drawable.ic_s_box, "https://www.amazon.co.uk/gp/your-account/order-history"),
                Link("Wishlist", R.drawable.sym_heart, "https://www.amazon.co.uk/hz/wishlist/ls"),
                Link("Deals", R.drawable.ic_s_tag, "https://www.amazon.co.uk/deals")
            )
        ),
        Shop(
            "aliexpress", "AliExpress", "com.alibaba.aliexpresshd", "https://www.aliexpress.com/",
            { q -> "https://www.aliexpress.com/w/wholesale-" + URLEncoder.encode(q.replace(' ', '-'), "UTF-8") + ".html" },
            listOf(
                Link("Orders", R.drawable.ic_s_box, "https://www.aliexpress.com/p/order/index.html"),
                Link("Wishlist", R.drawable.sym_heart, "https://www.aliexpress.com/p/wish-manage/index.html"),
                Link("Cart", R.drawable.sym_cart, "https://www.aliexpress.com/p/shoppingcart/index.html")
            )
        ),
        Shop(
            "temu", "Temu", "com.einnovation.temu", "https://www.temu.com/",
            { q -> "https://www.temu.com/search_result.html?search_key=" + URLEncoder.encode(q, "UTF-8") },
            listOf(
                Link("Orders", R.drawable.ic_s_box, "https://www.temu.com/bgt_orders.html"),
                Link("Cart", R.drawable.sym_cart, "https://www.temu.com/shopping_cart.html"),
                Link("Browse", R.drawable.sym_bag, null) // just opens the app
            )
        ),
        Shop(
            "asda", "Asda", "com.asda.android", "https://www.asda.com/groceries",
            { q -> "https://www.asda.com/groceries/search/" + URLEncoder.encode(q, "UTF-8").replace("+", "%20") },
            listOf(
                Link("Trolley", R.drawable.sym_cart, "https://www.asda.com/groceries/trolley"),
                Link("Favourites", R.drawable.sym_heart, "https://www.asda.com/groceries/favourites"),
                Link("Offers", R.drawable.ic_s_tag, "https://www.asda.com/groceries/special-offers/all-offers")
            ),
            light = true, appOnly = true
        )
    )

    fun byId(id: String?) = ALL.firstOrNull { it.id == id } ?: ALL[0]

    /** Opens a page in the shop's app if it's installed, otherwise in Brave or the browser. */
    /** Search suggestions as you type (Amazon UK's own suggestions). Runs off the main thread. */
    fun suggest(shop: Shop, prefix: String): List<String> {
        if (shop.id != "amazon") return emptyList()
        return try {
            val u = java.net.URL("https://completion.amazon.co.uk/api/2017/suggestions?limit=8&prefix=" +
                URLEncoder.encode(prefix, "UTF-8") + "&suggestion-type=KEYWORD&page-type=Gateway&lop=en_GB&site-variant=mobile" +
                "&client-info=amazon-search-ui&mid=A1F83G8C2ARO7P&alias=aps")
            val c = u.openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 4000; c.readTimeout = 4000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Mobile")
            val body = c.inputStream.bufferedReader().use { it.readText() }
            c.disconnect()
            val a = org.json.JSONObject(body).optJSONArray("suggestions") ?: return emptyList()
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("value")?.takeIf { v -> v.isNotBlank() } }
        } catch (e: Exception) { emptyList() }
    }

    fun open(ctx: Context, shop: Shop, url: String?) {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        fun tryStart(i: Intent) = try { ctx.startActivity(i.addFlags(flags)); true } catch (e: Exception) { false }
        if (url == null) {
            ctx.packageManager.getLaunchIntentForPackage(shop.pkg)?.let { if (tryStart(it)) return }
        } else {
            if (tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(shop.pkg))) return
        }
        if (shop.appOnly) {
            // Open the app itself so you stay signed in.
            ctx.packageManager.getLaunchIntentForPackage(shop.pkg)?.let { if (tryStart(it)) return }
        }
        val u = Uri.parse(url ?: shop.home)
        if (!tryStart(Intent(Intent.ACTION_VIEW, u).setPackage("com.brave.browser"))) tryStart(Intent(Intent.ACTION_VIEW, u))
    }

    fun update(ctx: Context, m: AppWidgetManager, ids: IntArray, shop: Shop) {
        val v = RemoteViews(ctx.packageName, if (shop.light) R.layout.widget_shop_light else R.layout.widget_shop)
        v.setTextViewText(R.id.s_store, shop.name)
        // The shop's own logo (its app icon on this phone), in the same gold style as your other icons.
        val logo = try {
            val icon = ctx.packageManager.getApplicationIcon(shop.pkg)
            val prefs = ctx.getSharedPreferences(AppRepo.PREFS, Context.MODE_PRIVATE)
            val px = (ctx.resources.displayMetrics.density * 68).toInt()
            IconStyler.styled("shoplogo_" + shop.id, px, Look.s(prefs, "icon_finish"), prefs.getString("icon_mode_shop_" + shop.id, "auto") ?: "auto") { icon }
        } catch (e: Exception) {
            null
        }
        if (logo != null) {
            v.setImageViewBitmap(R.id.s_logo, logo)
            v.setViewVisibility(R.id.s_logo, android.view.View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.s_logo, android.view.View.GONE)
        }
        v.setTextViewText(R.id.s_title, "Search ${shop.name}")
        val base = shop.id.hashCode() and 0xFFFF
        v.setOnClickPendingIntent(R.id.s_search, pending(ctx, base, shop, "search"))
        val tiles = intArrayOf(R.id.s_t0, R.id.s_t1, R.id.s_t2)
        val icons = intArrayOf(R.id.s_i0, R.id.s_i1, R.id.s_i2)
        val labels = intArrayOf(R.id.s_l0, R.id.s_l1, R.id.s_l2)
        shop.links.forEachIndexed { i, l ->
            v.setImageViewResource(icons[i], l.icon)
            v.setTextViewText(labels[i], l.label)
            v.setOnClickPendingIntent(tiles[i], pending(ctx, base + i + 1, shop, "link$i"))
        }
        for (id in ids) m.updateAppWidget(id, v)
    }

    /** Every tap goes through a tiny activity (Android 12+ only lets widgets open apps that way). */
    private fun pending(ctx: Context, code: Int, shop: Shop, what: String): PendingIntent =
        PendingIntent.getActivity(
            ctx, code,
            Intent(ctx, ShopSearchActivity::class.java).setData(Uri.parse("fogtone://shop/${shop.id}/$what"))
                .putExtra("shop", shop.id).putExtra("what", what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}

class ShopAmazonWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = Shops.update(ctx, m, ids, Shops.byId("amazon"))
}

class ShopAliWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = Shops.update(ctx, m, ids, Shops.byId("aliexpress"))
}

class ShopAsdaWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = Shops.update(ctx, m, ids, Shops.byId("asda"))
}

class ShopTemuWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = Shops.update(ctx, m, ids, Shops.byId("temu"))
}

/** A small gold search bar (widgets can't take typing), or a straight hop to a link. */
class ShopSearchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shop = Shops.byId(intent.getStringExtra("shop"))
        val what = intent.getStringExtra("what") ?: "search"
        if (shop.id == "asda") {
            // Asda opens in Fogtone's own signed-in shop page.
            val i = what.removePrefix("link").toIntOrNull()
            if (what.startsWith("link") && i != null) AsdaActivity.start(this, shop.links.getOrNull(i)?.url)
            else AsdaActivity.start(this, focusSearch = true)
            finish(); return
        }
        if (what.startsWith("link")) {
            val i = what.removePrefix("link").toIntOrNull() ?: 0
            Shops.open(this, shop, shop.links.getOrNull(i)?.url)
            finish()
            return
        }
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val light = shop.light
        val gold = if (light) 0xFFB8893F.toInt() else 0xFFF3D58B.toInt()
        val ink = if (light) 0xFF2A2418.toInt() else Color.WHITE

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(18))
            background = GradientDrawable().apply { setColor(if (light) 0xFAFFFDF8.toInt() else 0xF5161410.toInt()); cornerRadius = dp(22).toFloat(); setStroke(dp(1), if (light) 0x99C9A257.toInt() else 0x55F3D58B) }
        }
        box.addView(TextView(this).apply {
            text = shop.name.uppercase()
            setTextColor(gold); textSize = 13f; letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
        })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(6), 0)
            background = GradientDrawable().apply { setColor(if (light) 0xFFF6F0E3.toInt() else 0xFF1E1A12.toInt()); cornerRadius = dp(14).toFloat(); setStroke(dp(1), if (light) 0x66C9A257 else 0x33F3D58B) }
        }
        row.addView(ImageView(this).apply { setImageResource(R.drawable.ic_s_search); setColorFilter(gold) }, LinearLayout.LayoutParams(dp(20), dp(20)))
        val input = EditText(this).apply {
            hint = "Search ${shop.name}"
            setHintTextColor(if (light) 0x802A2418.toInt() else 0x80FFFFFF.toInt())
            setTextColor(ink)
            textSize = 17f
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(12), dp(14), dp(8), dp(14))
        }
        row.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val go = TextView(this).apply {
            text = "Go"
            setTextColor(if (light) Color.WHITE else 0xFF121212.toInt()); textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(9), dp(16), dp(9))
            background = GradientDrawable().apply { setColor(gold); cornerRadius = dp(14).toFloat() }
        }
        row.addView(go)
        box.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        // ── Recent searches (with ✕ and Clear all) and, as you type, suggestions.
        val prefs = getSharedPreferences("shop_search", MODE_PRIVATE)
        val recentKey = "recent_" + shop.id
        fun recents(): MutableList<String> = try {
            val a = org.json.JSONArray(prefs.getString(recentKey, "[]")); (0 until a.length()).map { a.getString(it) }.toMutableList()
        } catch (e: Exception) { mutableListOf() }
        fun saveRecents(l: List<String>) = prefs.edit().putString(recentKey, org.json.JSONArray(l.take(12)).toString()).apply()
        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, 0) }
        box.addView(listBox)
        val dim = if (light) 0x992A2418.toInt() else 0x99F4EAD2.toInt()
        lateinit var submitWith: (String) -> Unit
        fun rowView(textLabel: CharSequence, iconRes: Int, onTap: () -> Unit, trailing: String?, onTrailing: (() -> Unit)?): View =
            LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(11), dp(4), dp(11))
                addView(ImageView(context).apply { setImageResource(iconRes); setColorFilter(dim) }, LinearLayout.LayoutParams(dp(17), dp(17)))
                addView(TextView(context).apply {
                    text = textLabel; setTextColor(ink); textSize = 15.5f; maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(12), 0, dp(8), 0)
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                if (trailing != null) addView(TextView(context).apply {
                    text = trailing; setTextColor(dim); textSize = 17f; gravity = Gravity.CENTER
                    setPadding(dp(14), dp(2), dp(12), dp(2))
                    setOnClickListener { onTrailing?.invoke() }
                })
                val tv = android.util.TypedValue(); context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                if (tv.resourceId != 0) foreground = context.getDrawable(tv.resourceId)
                setOnClickListener { onTap() }
            }
        fun showRecents() {
            listBox.removeAllViews()
            val r = recents()
            if (r.isEmpty()) return
            listBox.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(8), dp(4), dp(2))
                addView(TextView(context).apply { text = "Recent searches"; setTextColor(gold); textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.04f },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(TextView(context).apply {
                    text = "Clear all"; setTextColor(gold); textSize = 13f; setPadding(dp(12), dp(6), dp(8), dp(6))
                    setOnClickListener { saveRecents(emptyList()); showRecents() }
                })
            })
            for (q in r.take(8)) listBox.addView(rowView(q, R.drawable.ic_recent, { submitWith(q) }, "✕") {
                saveRecents(recents().filter { it != q }); showRecents()
            })
        }
        val ui = android.os.Handler(mainLooper)
        var pending: Runnable? = null
        var seq = 0
        fun showSuggestions(typed: String, items: List<String>) {
            listBox.removeAllViews()
            // Matching recent searches first, then the shop's suggestions.
            val mine = recents().filter { it.startsWith(typed, true) && !it.equals(typed, true) }.take(3)
            for (q in (mine + items.filter { s2 -> mine.none { it.equals(s2, true) } }).take(8)) {
                val label = android.text.SpannableString(q)
                if (q.startsWith(typed, true)) label.setSpan(android.text.style.StyleSpan(Typeface.BOLD), typed.length, q.length, 0)
                listBox.addView(rowView(label, if (q in mine) R.drawable.ic_recent else R.drawable.ic_s_search, { submitWith(q) }, "↖") {
                    input.setText(q); input.setSelection(q.length)
                })
            }
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) {
                val typed = e?.toString()?.trim() ?: ""
                pending?.let { ui.removeCallbacks(it) }
                if (typed.isEmpty()) { showRecents(); return }
                showSuggestions(typed, emptyList())
                val my = ++seq
                pending = Runnable {
                    Thread {
                        val found = Shops.suggest(shop, typed)
                        ui.post { if (my == seq && !isFinishing) showSuggestions(typed, found) }
                    }.start()
                }.also { ui.postDelayed(it, 160) }
            }
        })
        showRecents()
        box.addView(TextView(this).apply {
            text = "Or open ${shop.name}"
            setTextColor(if (light) 0x992A2418.toInt() else 0x99FFFFFF.toInt()); textSize = 13f
            setPadding(dp(4), dp(14), 0, 0)
            setOnClickListener { Shops.open(this@ShopSearchActivity, shop, null); finish() }
        })

        fun submit() {
            val q = input.text.toString().trim()
            if (q.isNotEmpty()) saveRecents(listOf(q) + recents().filter { !it.equals(q, true) })
            if (q.isNotEmpty() && shop.appOnly) {
                // Some apps only open on their home page; have the search ready to paste just in case.
                (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("search", q))
            }
            Shops.open(this, shop, if (q.isEmpty()) null else shop.search(q))
            finish()
        }
        submitWith = { q -> input.setText(q); submit() }
        go.setOnClickListener { submit() }
        input.setOnEditorActionListener { _, action, ev ->
            if (action == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { submit(); true } else false
        }

        setContentView(box)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.TOP)
        window.attributes = window.attributes.apply { y = dp(80) }
        input.requestFocus()
        input.postDelayed({
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }, 150)
    }
}
