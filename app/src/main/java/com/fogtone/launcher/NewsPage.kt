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

    fun toJson(a: Article): JSONObject = JSONObject().put("t", a.title).put("l", a.link).put("s", a.source)
        .put("time", a.time).put("i", a.image ?: "").put("d", a.summary ?: "").put("topic", a.topicId)

    fun fromJson(a: JSONObject) = Article(
        a.getString("t"), a.getString("l"), a.getString("s"), a.getLong("time"),
        a.optString("i").ifBlank { null }, a.optString("d").ifBlank { null }, a.optString("topic")
    )

    fun saveCache(file: File, items: List<Article>, fetched: Long) {
        try {
            val arr = JSONArray()
            items.forEach { arr.put(toJson(it)) }
            file.writeText(JSONObject().put("fetched", fetched).put("items", arr).toString())
        } catch (e: Exception) {
            // cache is optional
        }
    }

    fun loadCache(file: File): Pair<Long, List<Article>> = try {
        val o = JSONObject(file.readText())
        val arr = o.getJSONArray("items")
        Pair(o.getLong("fetched"), (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) })
    } catch (e: Exception) {
        Pair(0L, emptyList())
    }

    // ------------------------------------------------------------ saved stories

    fun saved(p: SharedPreferences): List<Article> = try {
        val arr = JSONArray(p.getString("news_saved", "[]"))
        (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
    } catch (e: Exception) {
        emptyList()
    }

    fun isSaved(p: SharedPreferences, a: Article) = saved(p).any { it.link == a.link }

    fun toggleSaved(p: SharedPreferences, a: Article): Boolean {
        val list = saved(p).toMutableList()
        val existing = list.indexOfFirst { it.link == a.link }
        val nowSaved = existing < 0
        if (nowSaved) list.add(0, a) else list.removeAt(existing)
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        p.edit().putString("news_saved", arr.toString()).apply()
        return nowSaved
    }

    /** BBC thumbnails are tiny; ask their image server for a bigger version. */
    fun bigImage(url: String?): String? {
        if (url == null) return null
        return if (url.contains("ichef.bbci.co.uk")) {
            url.replace(Regex("/(standard|news|ws)/\\d+/"), "/\$1/800/")
        } else url
    }
}

