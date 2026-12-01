package com.fogtone.launcher

import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.Html
import android.text.format.DateUtils
import android.util.LruCache
import android.util.Xml
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

class NewsTopic(val id: String, val name: String, val url: String)

class Article(
    val title: String,
    val link: String,
    val source: String,
    val time: Long,
    val image: String?,
    val summary: String?,
    val topicId: String
)

/** Where news comes from: BBC News feeds, plus your own keywords (Google News) or RSS links. */
object NewsFeeds {
    private const val BBC = "https://feeds.bbci.co.uk"

    val PRESETS = listOf(
        NewsTopic("top", "Top stories", "$BBC/news/rss.xml"),
        NewsTopic("uk", "UK", "$BBC/news/uk/rss.xml"),
        NewsTopic("world", "World", "$BBC/news/world/rss.xml"),
        NewsTopic("politics", "Politics", "$BBC/news/politics/rss.xml"),
        NewsTopic("business", "Business", "$BBC/news/business/rss.xml"),
        NewsTopic("tech", "Technology", "$BBC/news/technology/rss.xml"),
        NewsTopic("science", "Science", "$BBC/news/science_and_environment/rss.xml"),
        NewsTopic("health", "Health", "$BBC/news/health/rss.xml"),
        NewsTopic("entertainment", "Entertainment & arts", "$BBC/news/entertainment_and_arts/rss.xml"),
        NewsTopic("sport", "Sport", "$BBC/sport/rss.xml"),
        NewsTopic("football", "Football", "$BBC/sport/football/rss.xml")
    )
    private val DEFAULT = setOf("top", "uk", "world", "tech")

    fun selectedIds(p: SharedPreferences): Set<String> {
        val raw = p.getString("news_topics", null) ?: return DEFAULT
        return raw.split(",").filter { it.isNotBlank() }.toSet()
    }

    fun saveSelected(p: SharedPreferences, ids: Collection<String>) {
        p.edit().putString("news_topics", ids.joinToString(",")).apply()
    }

    fun customs(p: SharedPreferences): List<NewsTopic> = try {
        val arr = JSONArray(p.getString("news_custom", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            NewsTopic(o.getString("id"), o.getString("name"), o.getString("url"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun saveCustoms(p: SharedPreferences, list: List<NewsTopic>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.url)) }
        p.edit().putString("news_custom", arr.toString()).apply()
    }

    fun active(p: SharedPreferences): List<NewsTopic> {
        val ids = selectedIds(p)
        return PRESETS.filter { it.id in ids } + customs(p)
    }

    fun keywordTopic(keyword: String): NewsTopic {
        val q = URLEncoder.encode(keyword, "UTF-8")
        return NewsTopic(
            "kw_" + keyword.lowercase(Locale.ROOT).hashCode(),
            keyword,
            "https://news.google.com/rss/search?q=$q&hl=en-GB&gl=GB&ceid=GB:en"
        )
    }

    fun feedTopic(url: String): NewsTopic {
        val host = try {
            Uri.parse(url).host?.removePrefix("www.") ?: url
        } catch (e: Exception) {
            url
        }
        return NewsTopic("rss_" + url.hashCode(), host, url)
    }

    // ------------------------------------------------------------ fetching

    fun fetch(t: NewsTopic): List<Article> {
        var url = t.url
        repeat(4) {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Fogtone/1.2")
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: return emptyList()
                    url = URL(URL(url), loc).toString()
                    return@repeat
                }
                if (code !in 200..299) return emptyList()
                return conn.inputStream.use { parse(it, t) }
            } finally {
                conn.disconnect()
            }
        }
        return emptyList()
    }

    private fun parse(input: InputStream, t: NewsTopic): List<Article> {
        val out = ArrayList<Article>()
        val isGoogle = t.url.contains("news.google.")
        val fallbackSource = if (t.url.contains("bbci.co.uk")) "BBC News" else t.name
        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(input, null)
            var inItem = false
            var title = ""
            var link = ""
            var date = ""
            var image: String? = null
            var summary: String? = null
            var source: String? = null
            val text = StringBuilder()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name
                        if (name == "item" || name == "entry") {
                            inItem = true
                            title = ""; link = ""; date = ""
                            image = null; summary = null; source = null
                        } else if (inItem) {
                            when (name) {
                                "link" -> parser.getAttributeValue(null, "href")?.let { if (link.isEmpty()) link = it }
                                "media:thumbnail", "media:content" ->
                                    if (image == null) image = parser.getAttributeValue(null, "url")
                                "enclosure" -> {
                                    val type = parser.getAttributeValue(null, "type") ?: ""
                                    if (image == null && type.startsWith("image")) image = parser.getAttributeValue(null, "url")
                                }
                            }
                        }
                        text.setLength(0)
                    }
                    XmlPullParser.TEXT -> text.append(parser.text)
                    XmlPullParser.END_TAG -> {
                        val name = parser.name
                        if (inItem) {
                            val v = text.toString().trim()
                            when (name) {
                                "title" -> if (title.isEmpty()) title = v
                                "link" -> if (v.isNotEmpty()) link = v
                                "pubDate", "published", "updated", "dc:date" -> if (date.isEmpty()) date = v
                                "description", "summary" -> if (summary == null) summary = v
                                "source" -> if (v.isNotEmpty()) source = v
                                "item", "entry" -> {
                                    if (title.isNotEmpty() && link.isNotEmpty()) {
                                        var cleanTitle = clean(title)
                                        val src = source ?: fallbackSource
                                        if (isGoogle && cleanTitle.endsWith(" - $src")) {
                                            cleanTitle = cleanTitle.removeSuffix(" - $src")
                                        }
                                        val sum = if (isGoogle) null else summary?.let { clean(it) }?.takeIf { it.isNotBlank() }
                                        out.add(Article(cleanTitle, link, src, parseDate(date), image, sum, t.id))
                                    }
                                    inItem = false
                                }
                            }
                        }
                        text.setLength(0)
                    }
                }
                event = parser.next()
            }
        } catch (e: Exception) {
            // Keep whatever was read before the problem.
        }
        return out
    }

    private fun clean(s: String): String =
        Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().replace('￼', ' ').trim()

    private val DATE_FORMATS = listOf(
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, d MMM yyyy HH:mm:ss zzz",
        "dd MMM yyyy HH:mm:ss zzz",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ss'Z'"
    )

    private fun parseDate(s: String): Long {
        if (s.isBlank()) return 0L
        for (f in DATE_FORMATS) {
            try {
                val fmt = SimpleDateFormat(f, Locale.US)
                if (f.endsWith("'Z'")) fmt.timeZone = TimeZone.getTimeZone("UTC")
                val d: Date? = fmt.parse(s.trim())
                if (d != null) return d.time
            } catch (e: Exception) {
                // try next format
            }
        }
        return 0L
    }

    // ------------------------------------------------------------ cache

    fun saveCache(file: File, items: List<Article>, fetched: Long) {
        try {
            val arr = JSONArray()
            for (a in items) {
                arr.put(
                    JSONObject().put("t", a.title).put("l", a.link).put("s", a.source).put("time", a.time)
                        .put("i", a.image ?: "").put("d", a.summary ?: "").put("topic", a.topicId)
                )
            }
            file.writeText(JSONObject().put("fetched", fetched).put("items", arr).toString())
        } catch (e: Exception) {
            // cache is optional
        }
    }

    fun loadCache(file: File): Pair<Long, List<Article>> = try {
        val o = JSONObject(file.readText())
        val arr = o.getJSONArray("items")
        val list = (0 until arr.length()).map {
            val a = arr.getJSONObject(it)
            Article(
                a.getString("t"), a.getString("l"), a.getString("s"), a.getLong("time"),
                a.optString("i").ifBlank { null }, a.optString("d").ifBlank { null }, a.optString("topic")
            )
        }
        Pair(o.getLong("fetched"), list)
    } catch (e: Exception) {
        Pair(0L, emptyList())
    }
}

/** The page you reach by swiping right from home. */
class NewsPage(
    private val act: HomeActivity,
    private val prefs: SharedPreferences,
    private val root: FrameLayout
) {
    companion object {
        private const val GOLD = 0xFFF3D4A4.toInt()
        private const val CREAM = 0xFFF3E6CF.toInt()
        private const val DIM = 0x99F3E6CF.toInt()
        private const val STALE_MS = 30 * 60 * 1000L
    }

    private val ui = Handler(Looper.getMainLooper())
    private val fetchPool = Executors.newFixedThreadPool(4)
    private val imagePool = Executors.newFixedThreadPool(3)
    private val images = LruCache<String, Bitmap>(80)
    private val cacheFile = File(act.filesDir, "news_cache.json")

    private val container = LinearLayout(act)
    private val title = TextView(act)
    private val subtitle = TextView(act)
    private val chipRow = LinearLayout(act)
    private val status = TextView(act)
    private val list = ListView(act)
    private val adapter = NewsAdapter()

    private var all: List<Article> = emptyList()
    private var shown: List<Article> = emptyList()
    private var filterId: String? = null
    private var lastFetch = 0L
    private var loading = false

    init {
        root.setBackgroundColor(0x8C0B0A08.toInt())
        container.orientation = LinearLayout.VERTICAL
        root.addView(container, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Header
        val header = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titles = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        title.text = "today's news"
        title.textSize = 40f
        title.setTextColor(GOLD)
        title.setPadding(0, 0, dp(12), 0)
        subtitle.textSize = 14f
        subtitle.setTextColor(DIM)
        titles.addView(title)
        titles.addView(subtitle)
        header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(headerButton("↻") { refresh() })
        header.addView(headerButton("Topics") { topicsDialog() })
        container.addView(header)

        chipRow.orientation = LinearLayout.HORIZONTAL
        container.addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(12), 0, dp(6))
            clipToPadding = false
            addView(chipRow)
        })

        status.textSize = 14f
        status.setTextColor(DIM)
        status.setPadding(0, dp(8), 0, dp(4))
        status.visibility = View.GONE
        container.addView(status)

        list.divider = null
        list.dividerHeight = 0
        list.selector = GradientDrawable().apply { setColor(0x00000000) }
        list.clipToPadding = false
        list.isVerticalScrollBarEnabled = false
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val a = shown[position]
            try {
                act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                // no browser
            }
        }
        container.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val (fetched, cached) = NewsFeeds.loadCache(cacheFile)
        lastFetch = fetched
        all = cached
        rebuildChips()
        applyFilter()
        if (cached.isEmpty()) showStatus("Swipe here any time for the latest headlines.")
    }

    fun applyLook(titleFont: Typeface) {
        title.typeface = titleFont
        subtitle.text = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date())
    }

    fun setInsets(top: Int, bottom: Int) {
        container.setPadding(dp(18), top + dp(14), dp(18), 0)
        list.setPadding(0, dp(4), 0, bottom + dp(24))
    }

    fun onShown() {
        subtitle.text = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date())
        if (!loading && System.currentTimeMillis() - lastFetch > STALE_MS) refresh()
    }

    fun refresh() {
        if (loading) return
        val topics = NewsFeeds.active(prefs)
        if (topics.isEmpty()) {
            showStatus("No topics chosen. Tap Topics to pick some.")
            return
        }
        loading = true
        showStatus("Loading headlines…")
        Thread {
            val futures = topics.map { t -> fetchPool.submit(Callable { NewsFeeds.fetch(t) }) }
            val results = futures.flatMap {
                try {
                    it.get(30, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    emptyList()
                }
            }
            val now = System.currentTimeMillis()
            val sorted = results
                .distinctBy { it.title.lowercase(Locale.ROOT).take(80) }
                .sortedByDescending { it.time }
            val recent = sorted.filter { it.time > now - 48 * 3600 * 1000L }
            val finalList = (if (recent.size >= 10) recent else sorted).take(120)
            ui.post {
                loading = false
                if (finalList.isEmpty()) {
                    showStatus(
                        if (all.isEmpty()) "Couldn't load news. Check your internet connection and tap ↻."
                        else "Couldn't refresh. Showing earlier headlines."
                    )
                    return@post
                }
                all = finalList
                lastFetch = now
                NewsFeeds.saveCache(cacheFile, finalList, now)
                hideStatus()
                rebuildChips()
                applyFilter()
                list.setSelection(0)
            }
        }.start()
    }

    private fun showStatus(msg: String) {
        status.text = msg
        status.visibility = View.VISIBLE
    }

    private fun hideStatus() {
        status.visibility = View.GONE
    }

    // ------------------------------------------------------------ topic chips & filter

    private fun rebuildChips() {
        chipRow.removeAllViews()
        val topics = NewsFeeds.active(prefs)
        if (filterId != null && topics.none { it.id == filterId }) filterId = null
        addChip("All", null)
        for (t in topics) addChip(t.name, t.id)
    }

    private fun addChip(name: String, id: String?) {
        val selected = id == filterId
        val tv = TextView(act).apply {
            text = name
            textSize = 14f
            isSingleLine = true
            setPadding(dp(14), dp(7), dp(14), dp(7))
            setTextColor(if (selected) GOLD else CREAM)
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(if (selected) 0xFF3A2F1C.toInt() else 0x26000000)
                setStroke(dp(1), if (selected) GOLD else 0x33FFFFFF)
            }
            setOnClickListener {
                filterId = id
                rebuildChips()
                applyFilter()
            }
        }
        chipRow.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        })
    }

    private fun applyFilter() {
        val id = filterId
        shown = if (id == null) all else all.filter { it.topicId == id }
        adapter.notifyDataSetChanged()
    }

    // ------------------------------------------------------------ topic settings

    private fun topicsDialog() {
        val presets = NewsFeeds.PRESETS
        val customs = NewsFeeds.customs(prefs)
        val selected = NewsFeeds.selectedIds(prefs)
        val names = presets.map { it.name } + customs.map { "★ ${it.name}" }
        val checked = BooleanArray(names.size) { i -> if (i < presets.size) presets[i].id in selected else true }
        act.dialog().setTitle("News topics")
            .setMultiChoiceItems(names.toTypedArray(), checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Save") { _, _ ->
                NewsFeeds.saveSelected(prefs, presets.filterIndexed { i, _ -> checked[i] }.map { it.id })
                NewsFeeds.saveCustoms(prefs, customs.filterIndexed { i, _ -> checked[presets.size + i] })
                afterTopicChange()
            }
            .setNeutralButton("Add your own") { _, _ -> addTopicDialog() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addTopicDialog() {
        val input = EditText(act).apply {
            hint = "e.g. Arsenal, Formula 1, or an RSS link"
            setSingleLine()
            setTextColor(CREAM)
            setHintTextColor(DIM)
        }
        val box = FrameLayout(act).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input)
        }
        act.dialog().setTitle("Add a topic")
            .setMessage("Type any subject to follow it (from Google News), or paste a website's RSS feed link.")
            .setView(box)
            .setPositiveButton("Add") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isNotEmpty()) {
                    val topic = if (text.startsWith("http://") || text.startsWith("https://")) {
                        NewsFeeds.feedTopic(text)
                    } else {
                        NewsFeeds.keywordTopic(text)
                    }
                    val list = NewsFeeds.customs(prefs).filter { it.id != topic.id } + topic
                    NewsFeeds.saveCustoms(prefs, list)
                    afterTopicChange()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun afterTopicChange() {
        lastFetch = 0L
        filterId = null
        rebuildChips()
        refresh()
    }

    // ------------------------------------------------------------ list

    private fun headerButton(text: String, onClick: () -> Unit): TextView = TextView(act).apply {
        this.text = text
        textSize = 15f
        setTextColor(GOLD)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        setOnClickListener { onClick() }
    }

    private fun loadImage(iv: ImageView, url: String?) {
        iv.tag = url
        if (url.isNullOrBlank()) {
            iv.visibility = View.GONE
            return
        }
        iv.visibility = View.VISIBLE
        val cached = images.get(url)
        if (cached != null) {
            iv.setImageBitmap(cached)
            return
        }
        iv.setImageDrawable(null)
        imagePool.execute {
            val bmp = try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 10000
                try {
                    conn.inputStream.use { BitmapFactory.decodeStream(it) }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                null
            }
            if (bmp != null) {
                images.put(url, bmp)
                ui.post { if (iv.tag == url) iv.setImageBitmap(bmp) }
            }
        }
    }

    private inner class NewsAdapter : BaseAdapter() {
        override fun getCount(): Int = shown.size
        override fun getItem(position: Int): Any = shown[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: act.layoutInflater.inflate(R.layout.item_news, parent, false).also { view ->
                view.findViewById<View>(R.id.card).background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(0x73000000)
                    setStroke(dp(1), 0x1FF3D4A4)
                }
                val thumb = view.findViewById<ImageView>(R.id.thumb)
                thumb.background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(0x33F3D4A4)
                }
                thumb.clipToOutline = true
            }
            val a = shown[position]
            val ago = if (a.time > 0) {
                DateUtils.getRelativeTimeSpanString(a.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
            } else ""
            v.findViewById<TextView>(R.id.meta).text = if (ago.isEmpty()) a.source else "${a.source}  ·  $ago"
            v.findViewById<TextView>(R.id.title).text = a.title
            val sum = v.findViewById<TextView>(R.id.summary)
            sum.text = a.summary ?: ""
            sum.visibility = if (a.summary.isNullOrBlank()) View.GONE else View.VISIBLE
            loadImage(v.findViewById(R.id.thumb), a.image)
            return v
        }
    }

    private fun dp(v: Int): Int = (v * act.resources.displayMetrics.density).roundToInt()
}
