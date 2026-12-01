package com.fogtone.launcher

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.util.LruCache
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The page you reach by swiping right from home: a magazine-style daily news feed
 * (cover story, "Must know today" carousel, "For you today" list), with an in-app reader.
 */
class NewsPage(
    private val act: HomeActivity,
    private val prefs: SharedPreferences,
    private val root: FrameLayout
) {
    companion object {
        private const val GOLD = 0xFFF3D4A4.toInt()
        private const val GOLD_DEEP = 0xFFE2B970.toInt()
        private const val INK = 0xFF15120E.toInt()
        private const val CREAM = 0xFFF3E6CF.toInt()
        private const val DIM = 0x99F3E6CF.toInt()
        private const val LIVE_RED = 0xFFE5483B.toInt()
        private const val STALE_MS = 30 * 60 * 1000L
        private const val SAVED = "__saved"
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    }

    private val ui = Handler(Looper.getMainLooper())
    private val fetchPool = Executors.newFixedThreadPool(4)
    private val imagePool = Executors.newFixedThreadPool(3)
    private val images = object : LruCache<String, Bitmap>(28 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val cacheFile = File(act.filesDir, "news_cache.json")
    private val serif: Typeface = Fonts.get(act, "playfair", 600)

    private val scroll = ScrollView(act)
    private val content = LinearLayout(act)
    private val greeting = TextView(act)
    private val title = TextView(act)
    private val refreshBtn = TextView(act)
    private val search = EditText(act)
    private val chipRow = LinearLayout(act)
    private val status = TextView(act)
    private val feed = LinearLayout(act)
    private val topBar = LinearLayout(act)
    private val topBarTitle = TextView(act)

    private var all: List<Article> = emptyList()
    private var filterId: String? = null
    private var query = ""
    private var lastFetch = 0L
    private var loading = false
    private var visible = false
    private var insetTop = 0
    private var insetBottom = 0
    private var spinner: ObjectAnimator? = null

    // Things animated while scrolling
    private val reveal = ArrayList<View>()
    private var heroImage: ImageView? = null
    private var heroText: View? = null
    private var heroExtra = 0

    // In-app reader
    private var reader: FrameLayout? = null
    private var readerWeb: WebView? = null

    init {
        root.setBackgroundColor(0x99090807.toInt())

        content.orientation = LinearLayout.VERTICAL
        content.clipChildren = false
        scroll.isVerticalScrollBarEnabled = false
        scroll.clipToPadding = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.addView(content, ViewGroup.LayoutParams(MATCH, WRAP))
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        buildHeader()
        buildTopBar()

        scroll.setOnScrollChangeListener { _, _, y, _, _ -> onScrolled(y) }

        val (fetched, cached) = NewsFeeds.loadCache(cacheFile)
        lastFetch = fetched
        all = cached
        rebuildChips()
        render()
        if (cached.isEmpty()) showStatus("Swipe here any time for the latest headlines.")
    }

    // ------------------------------------------------------------ public hooks

    private var bigShown: Boolean? = null

    fun applyLook(titleFont: Typeface) {
        title.typeface = pageTitleFont(act, prefs, titleFont)
        title.textSize = Look.i(prefs, "apps_title_size").toFloat()
        paintText(title, Look.s(prefs, "apps_title_color"))
        updateGreeting()
        val big = Look.b(prefs, "news_big")
        if (bigShown != null && bigShown != big) render()
        bigShown = big
    }

    fun setInsets(top: Int, bottom: Int) {
        insetTop = top
        insetBottom = bottom
        content.setPadding(dp(18), top + dp(12), dp(18), bottom + dp(32))
        topBar.setPadding(dp(20), top + dp(8), dp(12), dp(10))
    }

    fun onShown() {
        visible = true
        updateGreeting()
        ui.post { checkReveal() }
        if (!loading && System.currentTimeMillis() - lastFetch > STALE_MS) refresh()
    }

    fun onHidden() {
        visible = false
        hideKeyboard()
    }

    /** Back button: go back inside the article, then close the reader. */
    fun handleBack(): Boolean {
        if (reader == null) return false
        val web = readerWeb
        if (web != null && web.canGoBack()) web.goBack() else closeReader()
        return true
    }

    fun closeReader(animate: Boolean = true) {
        val r = reader ?: return
        val web = readerWeb
        reader = null
        readerWeb = null
        val host = r.parent as? ViewGroup
        val finish = {
            host?.removeView(r)
            web?.destroy()
        }
        if (animate) {
            r.animate().translationX(r.width.toFloat()).alpha(0.6f).setDuration(260)
                .setInterpolator(DecelerateInterpolator()).withEndAction { finish() }.start()
        } else {
            finish()
        }
    }

    // ------------------------------------------------------------ header

    private fun buildHeader() {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titles = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        greeting.textSize = 14f
        greeting.setTextColor(DIM)
        title.text = "Today's news"
        title.textSize = 40f
        title.setTextColor(GOLD)
        titles.addView(greeting)
        titles.addView(title)
        row.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))

        refreshBtn.text = "↻"
        refreshBtn.textSize = 22f
        refreshBtn.setTextColor(GOLD)
        refreshBtn.gravity = Gravity.CENTER
        refreshBtn.contentDescription = "Refresh"
        refreshBtn.background = circle(0x1FFFFFFF)
        refreshBtn.setOnClickListener { refresh() }
        row.addView(refreshBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        content.addView(row)

        // Search
        search.hint = "Search news"
        search.textSize = 15f
        search.setTextColor(CREAM)
        search.setHintTextColor(0x80F3E6CF.toInt())
        search.isSingleLine = true
        search.setPadding(dp(18), 0, dp(18), 0)
        search.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(0x1AFFFFFF)
            setStroke(dp(1), 0x14FFFFFF)
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty()
                render()
            }
        })
        content.addView(search, LinearLayout.LayoutParams(MATCH, dp(48)).apply { topMargin = dp(14) })

        // Topic chips
        chipRow.orientation = LinearLayout.HORIZONTAL
        content.addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(chipRow)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) })

        status.textSize = 14f
        status.setTextColor(DIM)
        status.setPadding(dp(2), dp(14), 0, 0)
        status.visibility = View.GONE
        content.addView(status)

        feed.orientation = LinearLayout.VERTICAL
        feed.clipChildren = false
        content.addView(feed, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
    }

    /** Slim bar that fades in once the big header has scrolled away. */
    private fun buildTopBar() {
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xF20B0A08.toInt(), 0xD90B0A08.toInt())
        )
        topBar.alpha = 0f
        topBar.visibility = View.GONE
        topBarTitle.text = "Today's news"
        topBarTitle.typeface = serif
        topBarTitle.textSize = 19f
        topBarTitle.setTextColor(CREAM)
        topBar.addView(topBarTitle, LinearLayout.LayoutParams(0, WRAP, 1f))
        topBar.addView(TextView(act).apply {
            text = "↑ Top"
            textSize = 14f
            setTextColor(GOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        })
        topBar.setOnClickListener { scroll.smoothScrollTo(0, 0) }
        root.addView(topBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
    }

    private fun updateGreeting() {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val part = when (h) {
            in 5..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            else -> "Good evening"
        }
        greeting.text = "$part  ·  " + SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date())
    }

    // ------------------------------------------------------------ loading

    fun refresh() {
        if (loading) return
        val topics = NewsFeeds.active(prefs)
        if (topics.isEmpty()) {
            showStatus("No topics chosen. Tap + to pick some.")
            return
        }
        loading = true
        startSpinner()
        if (all.isEmpty()) showStatus("Loading headlines…")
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
                stopSpinner()
                if (finalList.isEmpty()) {
                    showStatus(
                        if (all.isEmpty()) "Couldn't load news. Check your internet connection and tap ↻."
                        else "Couldn't refresh, showing earlier headlines."
                    )
                    return@post
                }
                all = finalList
                lastFetch = now
                NewsFeeds.saveCache(cacheFile, finalList, now)
                hideStatus()
                rebuildChips()
                render()
            }
        }.start()
    }

    private fun startSpinner() {
        spinner?.cancel()
        spinner = ObjectAnimator.ofFloat(refreshBtn, "rotation", 0f, 360f).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
    }

    private fun stopSpinner() {
        spinner?.cancel()
        spinner = null
        refreshBtn.animate().rotation(0f).setDuration(200).start()
    }

    private fun showStatus(msg: String) {
        status.text = msg
        status.visibility = View.VISIBLE
    }

    private fun hideStatus() {
        status.visibility = View.GONE
    }

    // ------------------------------------------------------------ chips

    private fun rebuildChips() {
        chipRow.removeAllViews()
        val topics = NewsFeeds.active(prefs)
        if (filterId != null && filterId != SAVED && topics.none { it.id == filterId }) filterId = null
        addChip("+", "__add")
        addChip("For you", null)
        for (t in topics) addChip(t.name, t.id)
        addChip("★ Saved", SAVED)
    }

    private fun addChip(name: String, id: String?) {
        val isAdd = id == "__add"
        val selected = !isAdd && id == filterId
        val tv = TextView(act).apply {
            text = name
            textSize = if (isAdd) 18f else 14f
            isSingleLine = true
            gravity = Gravity.CENTER
            setPadding(dp(if (isAdd) 14 else 16), dp(7), dp(if (isAdd) 14 else 16), dp(7))
            setTextColor(if (selected) INK else CREAM)
            typeface = if (selected) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                if (selected) {
                    colors = intArrayOf(GOLD, GOLD_DEEP)
                    orientation = GradientDrawable.Orientation.TL_BR
                } else {
                    setColor(0x14FFFFFF)
                    setStroke(dp(1), 0x33FFFFFF)
                }
            }
            setOnClickListener { v ->
                bounce(v)
                if (isAdd) {
                    topicsDialog()
                } else {
                    filterId = id
                    rebuildChips()
                    render()
                }
            }
        }
        chipRow.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
    }

    // ------------------------------------------------------------ feed

    private fun render() {
        feed.removeAllViews()
        reveal.clear()
        heroImage = null
        heroText = null

        val q = query.trim()
        val base = when (filterId) {
            null -> all
            SAVED -> NewsFeeds.saved(prefs)
            else -> all.filter { it.topicId == filterId }
        }
        val items = if (q.isEmpty()) base else base.filter {
            it.title.contains(q, ignoreCase = true) || it.source.contains(q, ignoreCase = true) ||
                    (it.summary?.contains(q, ignoreCase = true) ?: false)
        }

        if (items.isEmpty()) {
            if (all.isNotEmpty() || filterId == SAVED) {
                feed.addView(TextView(act).apply {
                    text = when {
                        q.isNotEmpty() -> "No stories match “$q”."
                        filterId == SAVED -> "Nothing saved yet. Open a story and tap ☆ to keep it here."
                        else -> "No stories for this topic right now."
                    }
                    textSize = 15f
                    setTextColor(DIM)
                    setPadding(dp(2), dp(24), 0, 0)
                })
            }
            return
        }

        if (q.isNotEmpty() || filterId == SAVED) {
            sectionTitle(if (q.isNotEmpty()) "Results" else "Saved stories", "${items.size} stories")
            items.take(80).forEach { story(it) }
        } else {
            val heroA = items.firstOrNull { it.image != null } ?: items.first()
            feed.addView(hero(heroA))
            val rest = items.filter { it !== heroA }
            val carouselItems = rest.filter { it.image != null }.take(8)
            if (carouselItems.size >= 2) {
                sectionTitle("Must know today", SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date()))
                feed.addView(carousel(carouselItems))
            }
            val listItems = rest.filter { a -> carouselItems.none { it === a } }
            if (listItems.isNotEmpty()) {
                sectionTitle("For you today", "${listItems.size} more stories")
                listItems.take(70).forEach { story(it) }
            }
        }
        ui.post {
            onScrolled(scroll.scrollY)
        }
    }

    private fun sectionTitle(text: String, sub: String) {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(28), 0, dp(12))
        }
        box.addView(TextView(act).apply {
            this.text = text
            typeface = serif
            textSize = 26f
            setTextColor(CREAM)
        })
        box.addView(TextView(act).apply {
            this.text = sub
            textSize = 13f
            setTextColor(DIM)
        })
        feed.addView(box)
        markReveal(box)
    }

    /** Big cover story with the photo moving slower than the page (parallax). */
    private fun hero(a: Article): View {
        val screenH = act.resources.displayMetrics.heightPixels
        val h = min(dp(460), (screenH * 0.55f).toInt())
        heroExtra = dp(110)
        val frame = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(28).toFloat()
                setColor(0xFF1C1915.toInt())
            }
            clipToOutline = true
            elevation = dp(8).toFloat()
        }
        val img = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(img, FrameLayout.LayoutParams(MATCH, h + heroExtra, Gravity.TOP))
        loadImage(img, NewsFeeds.bigImage(a.image))
        heroImage = img

        frame.addView(View(act).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x14000000, 0x26000000, 0xF2000000.toInt())
            )
        }, FrameLayout.LayoutParams(MATCH, MATCH))

        val text = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(24))
        }
        text.addView(badge(a), LinearLayout.LayoutParams(WRAP, WRAP))
        text.addView(TextView(act).apply {
            this.text = a.title
            typeface = serif
            textSize = 28f
            maxLines = 4
            setTextColor(0xFFFFFFFF.toInt())
            setLineSpacing(0f, 1.05f)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
        text.addView(TextView(act).apply {
            this.text = meta(a)
            textSize = 13f
            setTextColor(0xCCF3E6CF.toInt())
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
        frame.addView(text, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        heroText = text

        frame.setOnClickListener { openReader(a) }
        pressable(frame)
        frame.layoutParams = LinearLayout.LayoutParams(MATCH, h).apply { topMargin = dp(10) }
        markReveal(frame)
        return frame
    }

    /** Sideways row of picture cards; cards grow as they reach the middle. */
    private fun carousel(items: List<Article>): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, dp(40), 0)
            clipChildren = false
        }
        val cardW = dp(250)
        for (a in items) {
            val card = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setOnClickListener { openReader(a) }
            }
            val imgFrame = FrameLayout(act).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(20).toFloat()
                    setColor(0xFF1C1915.toInt())
                }
                clipToOutline = true
            }
            val img = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            imgFrame.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
            loadImage(img, NewsFeeds.bigImage(a.image))
            if (isLive(a)) {
                imgFrame.addView(badge(a), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply {
                    setMargins(dp(12), 0, 0, dp(12))
                })
            }
            card.addView(imgFrame, LinearLayout.LayoutParams(MATCH, dp(180)))
            card.addView(TextView(act).apply {
                text = a.title
                textSize = 15f
                maxLines = 2
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(CREAM)
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
            card.addView(TextView(act).apply {
                text = meta(a)
                textSize = 12f
                isSingleLine = true
                setTextColor(DIM)
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
            row.addView(card, LinearLayout.LayoutParams(cardW, WRAP).apply { marginEnd = dp(14) })
        }
        val hsv = HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = false
            clipToPadding = false
            addView(row)
        }
        hsv.setOnScrollChangeListener { _, x, _, _, _ -> scaleCards(hsv, row, x) }
        hsv.post { scaleCards(hsv, row, 0) }
        markReveal(hsv)
        return hsv
    }

    private fun scaleCards(hsv: HorizontalScrollView, row: LinearLayout, x: Int) {
        val w = hsv.width
        if (w == 0) return
        for (i in 0 until row.childCount) {
            val c = row.getChildAt(i)
            val center = c.left + c.width / 2f - x
            val dist = min(abs(center - w / 2f) / w, 1f)
            val s = 1f - 0.07f * dist
            c.scaleX = s
            c.scaleY = s
            c.alpha = 1f - 0.35f * dist
        }
    }

    /** Stories with a photo get a big picture card (like the cover story); the rest stay compact. */
    private fun story(a: Article) {
        if (Look.b(prefs, "news_big") && a.image != null) bigCard(a) else row(a)
    }

    private fun bigCard(a: Article) {
        val w = act.resources.displayMetrics.widthPixels
        val h = min(dp(340), (w * 0.7f).toInt())
        val frame = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(0xFF1C1915.toInt())
            }
            clipToOutline = true
            elevation = dp(6).toFloat()
        }
        val img = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        loadImage(img, NewsFeeds.bigImage(a.image))
        frame.addView(View(act).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x00000000, 0x30000000, 0xF0000000.toInt())
            )
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        val text = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(18))
        }
        text.addView(badge(a), LinearLayout.LayoutParams(WRAP, WRAP))
        text.addView(TextView(act).apply {
            this.text = a.title
            typeface = serif
            textSize = 21f
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(0xFFFFFFFF.toInt())
            setLineSpacing(0f, 1.05f)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        text.addView(TextView(act).apply {
            this.text = meta(a)
            textSize = 12f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(0xCCF3E6CF.toInt())
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        frame.addView(text, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        frame.setOnClickListener { openReader(a) }
        pressable(frame)
        frame.layoutParams = LinearLayout.LayoutParams(MATCH, h).apply { topMargin = dp(14) }
        feed.addView(frame)
        markReveal(frame)
    }

    private fun row(a: Article) {
        val v = act.layoutInflater.inflate(R.layout.item_news, feed, false)
        v.findViewById<View>(R.id.card).background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(0x66000000)
            setStroke(dp(1), 0x1AF3D4A4)
        }
        val thumb = v.findViewById<ImageView>(R.id.thumb)
        thumb.background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(0x33F3D4A4)
        }
        thumb.clipToOutline = true
        v.findViewById<TextView>(R.id.meta).text = (if (isLive(a)) "● LIVE  ·  " else "") + meta(a)
        val t = v.findViewById<TextView>(R.id.title)
        t.text = a.title
        t.typeface = serif
        t.textSize = 17f
        val sum = v.findViewById<TextView>(R.id.summary)
        sum.text = a.summary ?: ""
        sum.visibility = if (a.summary.isNullOrBlank()) View.GONE else View.VISIBLE
        loadImage(thumb, a.image)
        v.setOnClickListener { openReader(a) }
        pressable(v)
        feed.addView(v)
        markReveal(v)
    }

    private fun badge(a: Article): TextView = TextView(act).apply {
        val live = isLive(a)
        text = if (live) "●  LIVE" else topicName(a.topicId).uppercase(Locale.getDefault())
        textSize = 11f
        letterSpacing = 0.08f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (live) 0xFFFFFFFF.toInt() else INK)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (live) LIVE_RED else GOLD)
        }
    }

    private fun isLive(a: Article) = a.link.contains("/live/")

    private fun topicName(id: String): String =
        NewsFeeds.active(prefs).firstOrNull { it.id == id }?.name
            ?: NewsFeeds.PRESETS.firstOrNull { it.id == id }?.name ?: "News"

    private fun meta(a: Article): String {
        val ago = if (a.time > 0) {
            DateUtils.getRelativeTimeSpanString(a.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
        } else ""
        return if (ago.isEmpty()) a.source else "${a.source}  ·  $ago"
    }

    // ------------------------------------------------------------ scroll effects

    private fun onScrolled(y: Int) {
        heroImage?.translationY = min(y * 0.32f, heroExtra.toFloat())
        heroText?.alpha = (1f - y / dp(360).toFloat()).coerceIn(0f, 1f)
        heroText?.translationY = -min(y * 0.12f, dp(40).toFloat())

        val showBar = y > dp(140)
        if (showBar && topBar.visibility != View.VISIBLE) {
            topBar.visibility = View.VISIBLE
            topBar.translationY = -dp(16).toFloat()
            topBar.animate().alpha(1f).translationY(0f).setDuration(200).start()
        } else if (!showBar && topBar.visibility == View.VISIBLE && topBar.alpha >= 1f) {
            topBar.animate().alpha(0f).translationY(-dp(16).toFloat()).setDuration(160)
                .withEndAction { topBar.visibility = View.GONE }.start()
        }
        checkReveal()
    }

    private fun markReveal(v: View) {
        v.alpha = 0f
        v.translationY = dp(36).toFloat()
        reveal.add(v)
    }

    /** Slides and fades in each item as it scrolls into view. */
    private fun checkReveal() {
        if (!visible || reveal.isEmpty()) return
        val bottom = scroll.scrollY + scroll.height
        var delay = 0L
        val it = reveal.iterator()
        while (it.hasNext()) {
            val v = it.next()
            if (v.parent == null) {
                it.remove()
                continue
            }
            if (topInContent(v) < bottom - dp(12)) {
                v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(480)
                    .setInterpolator(DecelerateInterpolator(2.2f)).start()
                delay += 70
                it.remove()
            }
        }
    }

    private fun topInContent(v: View): Int {
        var y = 0
        var cur: View? = v
        while (cur != null && cur !== content) {
            y += cur.top
            cur = cur.parent as? View
        }
        return y
    }

    private fun pressable(v: View) {
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.975f).scaleY(0.975f).setDuration(120).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
            }
            false
        }
    }

    private fun bounce(v: View) {
        v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(DecelerateInterpolator()).start()
        }.start()
    }

    // ------------------------------------------------------------ in-app reader

    private fun openReader(a: Article) {
        hideKeyboard()
        closeReader(animate = false)
        val host = act.findViewById<FrameLayout>(R.id.root)
        val r = FrameLayout(act).apply {
            setBackgroundColor(0xFF0E0D0B.toInt())
            isClickable = true
            isFocusable = true
            elevation = dp(24).toFloat()
        }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), insetTop + dp(6), dp(8), dp(6))
        }
        bar.addView(barButton("‹", 28f) { handleBack() })
        bar.addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(act).apply {
                text = a.source
                textSize = 14f
                isSingleLine = true
                setTextColor(GOLD)
            })
            addView(TextView(act).apply {
                text = a.title
                textSize = 12f
                isSingleLine = true
                setTextColor(DIM)
            })
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        val star = barButton(if (NewsFeeds.isSaved(prefs, a)) "★" else "☆", 22f) {}
        star.setOnClickListener {
            val saved = NewsFeeds.toggleSaved(prefs, a)
            star.text = if (saved) "★" else "☆"
            bounce(star)
            act.toastText(if (saved) "Saved to ★ Saved" else "Removed from saved")
            if (filterId == SAVED) render()
        }
        bar.addView(star)
        bar.addView(barButton("↗", 20f) {
            try {
                act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                // no browser
            }
        })
        col.addView(bar)

        val progress = View(act).apply {
            setBackgroundColor(GOLD)
            pivotX = 0f
            scaleX = 0.05f
        }
        col.addView(progress, LinearLayout.LayoutParams(MATCH, dp(2)))

        val web = WebView(act)
        web.setBackgroundColor(0xFF0E0D0B.toInt())
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.loadWithOverviewMode = true
        web.settings.useWideViewPort = true
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                web.settings.isAlgorithmicDarkeningAllowed = true
            } catch (e: Throwable) {
                // not supported
            }
        }
        web.webViewClient = WebViewClient()
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.animate().scaleX(newProgress / 100f).setDuration(150).start()
                if (newProgress >= 100) progress.animate().alpha(0f).setStartDelay(300).setDuration(300).start()
            }
        }
        web.setPadding(0, 0, 0, insetBottom)
        col.addView(web, LinearLayout.LayoutParams(MATCH, 0, 1f))
        r.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        host.addView(r, FrameLayout.LayoutParams(MATCH, MATCH))
        reader = r
        readerWeb = web
        web.loadUrl(a.link)

        val w = act.resources.displayMetrics.widthPixels.toFloat()
        r.translationX = w
        r.alpha = 0.6f
        r.animate().translationX(0f).alpha(1f).setDuration(320).setInterpolator(DecelerateInterpolator(2f)).start()
    }

    private fun barButton(text: String, size: Float, onClick: () -> Unit): TextView = TextView(act).apply {
        this.text = text
        textSize = size
        setTextColor(GOLD)
        gravity = Gravity.CENTER
        minWidth = dp(44)
        setPadding(dp(8), 0, dp(8), dp(2))
        setOnClickListener { onClick() }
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
                    NewsFeeds.saveCustoms(prefs, NewsFeeds.customs(prefs).filter { it.id != topic.id } + topic)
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

    // ------------------------------------------------------------ images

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
            val bmp = download(url)
            if (bmp != null) {
                images.put(url, bmp)
                ui.post {
                    if (iv.tag == url) {
                        iv.alpha = 0f
                        iv.setImageBitmap(bmp)
                        iv.animate().alpha(1f).setDuration(350).start()
                    }
                }
            }
        }
    }

    private fun download(url: String): Bitmap? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 12000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Fogtone")
        val bytes = try {
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                input.copyTo(out)
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1000) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (e: Throwable) {
        null
    }

    // ------------------------------------------------------------ helpers

    private fun hideKeyboard() {
        val imm = act.getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    private fun circle(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun dp(v: Int): Int = (v * act.resources.displayMetrics.density).roundToInt()
}
