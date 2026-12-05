package com.fogtone.launcher

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.ThumbnailUtils
import android.net.Uri
import android.provider.MediaStore
import android.text.InputType
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.VideoView
import org.json.JSONObject
import java.io.File

/**
 * Velvet: an X-style feed and Snapchat-style chats with the Velvet cast, plus a pretend
 * credits wallet. Lives as a page in the private screens.
 */
class VelvetPage(private val act: HomeActivity, prefs: SharedPreferences) : FrameLayout(act) {

    private val eng = VelvetEngine(act, prefs)
    private val GOLD = 0xFFE9C46A.toInt()
    private val GOLD_HI = 0xFFFBE7B0.toInt()
    private val INK = 0xFFF2EEE6.toInt()
    private val MUTED = 0x99F2EEE6.toInt()
    private val LINE = 0x22FFFFFF
    private val CARD = 0xFF0E0D0B.toInt()
    private val cond = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    private val condB = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    private val bmpCache = LruCache<String, Bitmap>(40)

    private var tab = "feed"
    private var openChat: String? = null
    private var insetTop = 0
    private var insetBottom = 0

    private val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val topSpace = View(act)
    private val header = LinearLayout(act)
    private val body = FrameLayout(act)
    private val tabs = LinearLayout(act)
    private val bottomSpace = View(act)
    private val overlay = FrameLayout(act).apply { visibility = View.GONE; setBackgroundColor(Color.BLACK); isClickable = true }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    init {
        setBackgroundColor(Color.BLACK)
        column.addView(topSpace, LinearLayout.LayoutParams(-1, 0))
        buildHeader()
        column.addView(header)
        column.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        buildTabs()
        column.addView(tabs)
        column.addView(bottomSpace, LinearLayout.LayoutParams(-1, 0))
        addView(column, LayoutParams(-1, -1))
        addView(overlay, LayoutParams(-1, -1))
        eng.onChange = { refresh() }
        eng.onError = { act.toastText(it) }
        eng.clearPendingAvatars()
        render()
    }

    fun setInsets(top: Int, bottom: Int) {
        insetTop = top; insetBottom = bottom
        topSpace.layoutParams = LinearLayout.LayoutParams(-1, top)
        bottomSpace.layoutParams = LinearLayout.LayoutParams(-1, bottom)
    }

    /** First time on screen (and each time after): let the world catch up. */
    fun onShown() {
        if (eng.orKey.isBlank()) { if (tab != "me") { tab = "me"; render() }; return }
        eng.tick()
        eng.ensureAvatars()
    }

    fun back(): Boolean {
        if (overlay.visibility == View.VISIBLE) { closeOverlay(); return true }
        if (openChat != null) { openChat = null; render(); return true }
        if (tab != "feed") { tab = "feed"; render(); return true }
        return false
    }

    /** True if a sideways swipe should stay here (inside a chat or a viewer). */
    fun ownsTouch() = overlay.visibility == View.VISIBLE

    // ── frame

    private fun buildHeader() {
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(18), dp(10), dp(12), dp(10))
        header.addView(TextView(act).apply {
            text = "VELVET"; setTextColor(GOLD); textSize = 22f; typeface = condB; letterSpacing = 0.22f
            setShadowLayer(dp(8).toFloat(), 0f, 0f, 0x80E9C46A.toInt())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(act).apply {
            tag = "bal"; textSize = 14f; typeface = condB; setTextColor(GOLD_HI)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setStroke(dp(1), 0x66E9C46A) }
            setOnClickListener { tab = "me"; openChat = null; render() }
        })
        header.addView(TextView(act).apply {
            text = "↻"; textSize = 20f; setTextColor(GOLD); setPadding(dp(14), 0, dp(6), 0)
            setOnClickListener { act.toastText("Checking what everyone's been up to…"); eng.tick(force = true) }
        })
    }

    private fun buildTabs() {
        tabs.setBackgroundColor(0xFF070707.toInt())
        tabs.setPadding(0, dp(4), 0, dp(4))
        for ((key, label) in listOf("feed" to "Feed", "chats" to "Chats", "me" to "Wallet")) {
            tabs.addView(TextView(act).apply {
                tag = "tab_$key"; text = label; textSize = 14f; typeface = condB; letterSpacing = 0.1f; gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { tab = key; openChat = null; render() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun refresh() {
        // Keep typing in progress: only redraw what's safe.
        val focused = findFocus()
        if (focused is EditText && focused.text.isNotEmpty()) { updateBadges(); return }
        render()
    }

    private fun updateBadges() {
        header.findViewWithTag<TextView>("bal")?.text = if (eng.unlimited) "∞ credits" else "${eng.balance} credits"
        val unread = VelvetCast.people.sumOf { eng.charState(it.id).optInt("un") }
        tabs.findViewWithTag<TextView>("tab_chats")?.text = if (unread > 0) "Chats ($unread)" else "Chats"
        for (k in listOf("feed", "chats", "me")) tabs.findViewWithTag<TextView>("tab_$k")?.setTextColor(if (k == tab) GOLD else MUTED)
    }

    private var lastView = ""

    private fun render() {
        updateBadges()
        // Stay where you were in the feed when something new arrives.
        val here = "$tab/${openChat ?: ""}"
        val keep = if (here == lastView && openChat == null) (body.getChildAt(0) as? ScrollView)?.scrollY ?: 0 else 0
        lastView = here
        body.removeAllViews()
        try {
            when {
                openChat != null -> body.addView(chatView(openChat!!))
                tab == "chats" -> body.addView(chatList())
                tab == "me" -> body.addView(walletView())
                else -> body.addView(feedView())
            }
        } catch (e: Exception) { }
        if (keep > 0) (body.getChildAt(0) as? ScrollView)?.let { sv -> sv.post { sv.scrollTo(0, keep) } }
    }

    // ── little builders

    private fun text(t: CharSequence, size: Float, color: Int, bold: Boolean = false) = TextView(act).apply {
        text = t; textSize = size; setTextColor(color); typeface = if (bold) condB else cond; setLineSpacing(0f, 1.08f)
    }

    private fun pill(t: String, filled: Boolean, onTap: () -> Unit) = TextView(act).apply {
        text = t; textSize = 13.5f; typeface = condB; gravity = Gravity.CENTER
        setPadding(dp(14), dp(8), dp(14), dp(8))
        setTextColor(if (filled) 0xFF14110A.toInt() else GOLD)
        background = if (filled) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFF6DC93.toInt(), GOLD, 0xFFC99A3F.toInt())).apply { cornerRadius = dp(16).toFloat() }
        else GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setStroke(dp(1), 0x8CE9C46A.toInt()) }
        setOnClickListener { onTap() }
    }

    private fun bitmap(path: String, maxW: Int): Bitmap? {
        if (path.isEmpty() || !File(path).exists()) return null
        bmpCache.get("$path@$maxW")?.let { return it }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var s = 1; while (o.outWidth / (s * 2) >= maxW) s *= 2
        val b = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        bmpCache.put("$path@$maxW", b); return b
    }

    private fun videoThumb(path: String): Bitmap? = bmpCache.get("v:$path") ?: try {
        @Suppress("DEPRECATION") ThumbnailUtils.createVideoThumbnail(path, MediaStore.Images.Thumbnails.MINI_KIND)?.also { bmpCache.put("v:$path", it) }
    } catch (e: Exception) { null }

    private fun avatar(id: String, size: Int): View {
        val box = FrameLayout(act)
        val path = if (id == "me") "" else eng.charState(id).optString("av")
        val b = bitmap(path, size)
        if (b != null) {
            box.addView(ImageView(act).apply {
                setImageBitmap(b); scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(CARD) }
            }, LayoutParams(size, size))
        } else {
            val name = if (id == "me") "You" else eng.person(id)?.name ?: "?"
            box.addView(TextView(act).apply {
                text = name.take(1).uppercase(); gravity = Gravity.CENTER; textSize = 16f; typeface = condB; setTextColor(0xFF14110A.toInt())
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFF6DC93.toInt(), GOLD, 0xFFC99A3F.toInt())).apply { shape = GradientDrawable.OVAL }
            }, LayoutParams(size, size))
        }
        box.layoutParams = LinearLayout.LayoutParams(size, size)
        if (id != "me") box.setOnClickListener { profile(id) }
        return box
    }

    private fun ago(t: Long): String {
        val m = ((System.currentTimeMillis() - t) / 60_000L).coerceAtLeast(0)
        return when { m < 1 -> "now"; m < 60 -> "${m}m"; m < 1440 -> "${m / 60}h"; else -> "${m / 1440}d" }
    }

    private fun mediaView(img: String, vid: String, maxW: Int): View? {
        if (vid.isNotEmpty()) {
            val f = FrameLayout(act)
            f.addView(ImageView(act).apply {
                videoThumb(vid)?.let { setImageBitmap(it) } ?: setBackgroundColor(CARD)
                adjustViewBounds = true; scaleType = ImageView.ScaleType.CENTER_CROP
            }, LayoutParams(-1, dp(220)))
            f.addView(text("▶", 40f, GOLD_HI, true).apply { gravity = Gravity.CENTER }, LayoutParams(-1, dp(220)))
            f.setOnClickListener { viewMedia("", vid) }
            return f
        }
        val b = bitmap(img, maxW) ?: return null
        return ImageView(act).apply {
            setImageBitmap(b); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER; clipToOutline = true
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(CARD) }
            setOnClickListener { viewMedia(img, "") }
        }
    }

    // ── feed

    private var pendingPostMedia: Pair<Uri, Boolean>? = null

    private fun feedView(): View {
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false }
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        // Compose
        val compose = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(6), dp(16), dp(12)) }
        val input = EditText(act).apply {
            hint = "What's happening?"; setHintTextColor(0x66F2EEE6); setTextColor(INK); textSize = 16f; typeface = cond
            background = null; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 5
        }
        compose.addView(input)
        val row = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL }
        val attachLabel = text(pendingPostMedia?.let { if (it.second) "🎬 Video attached" else "📷 Photo attached" } ?: "", 12.5f, GOLD)
        row.addView(text("📷  🎬", 18f, GOLD).apply {
            setPadding(0, dp(6), dp(12), dp(6))
            setOnClickListener { act.pickMedia { uri, isVideo -> pendingPostMedia = uri to isVideo; attachLabel.text = if (isVideo) "🎬 Video attached" else "📷 Photo attached" } }
        })
        row.addView(attachLabel, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(pill("Post", true) {
            val t = input.text.toString().trim()
            if (t.isEmpty() && pendingPostMedia == null) return@pill
            eng.post(t, pendingPostMedia?.first, pendingPostMedia?.second == true)
            pendingPostMedia = null; input.setText(""); act.hideKeyboard(input)
        })
        compose.addView(row)
        list.addView(compose)
        list.addView(View(act).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(-1, 1))

        val posts = eng.posts
        if (posts.length() == 0) {
            list.addView(text(if (eng.orKey.isBlank()) "Add your free OpenRouter key in Wallet → Settings to bring Velvet to life." else "Velvet is waking up… pull ↻ if nothing appears in a minute.", 14f, MUTED).apply { setPadding(dp(18), dp(24), dp(18), dp(24)) })
        }
        val all = (0 until posts.length()).map { posts.getJSONObject(it) }.sortedByDescending { it.optLong("t") }.take(80)
        for (p in all) list.addView(postCard(p))
        scroll.addView(list)
        return scroll
    }

    private fun postCard(p: JSONObject): View {
        val by = p.optString("by")
        val person = eng.person(by)
        val card = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(14), dp(12), dp(14), dp(10)) }
        card.addView(avatar(by, dp(44)))
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        col.addView(LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text(person?.name ?: "You", 15f, INK, true))
            addView(text("  @${if (by == "me") "you" else by} · ${ago(p.optLong("t"))}", 13f, MUTED))
        })
        val t = p.optString("text")
        if (t.isNotBlank()) col.addView(text(t, 15f, INK).apply { setPadding(0, dp(2), 0, dp(6)) })
        mediaView(p.optString("img"), p.optString("vid"), resources.displayMetrics.widthPixels)?.let {
            col.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(6) })
        } ?: run {
            if (p.optBoolean("imgPending")) col.addView(text("📷  photo developing…", 13f, GOLD).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(40), 0, dp(40))
                background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(CARD); setStroke(dp(1), 0x26E9C46A) }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(6) })
        }
        val likes = p.optJSONArray("likes")?.length() ?: 0
        val liked = p.optBoolean("liked")
        val comments = p.optJSONArray("comments")
        val actions = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(2), 0, 0) }
        actions.addView(text("💬 ${comments?.length() ?: 0}", 13.5f, MUTED).apply { setPadding(0, dp(4), dp(24), dp(4)); setOnClickListener { commentBox(p) } })
        actions.addView(text("${if (liked) "♥" else "♡"} ${likes + if (liked) 1 else 0}", 13.5f, if (liked) GOLD else MUTED).apply {
            setPadding(0, dp(4), dp(24), dp(4)); setOnClickListener { eng.like(p.optString("id")) }
        })
        col.addView(actions)
        // Latest comments
        if (comments != null && comments.length() > 0) {
            val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(6), 0, 0) }
            for (i in maxOf(0, comments.length() - 3) until comments.length()) {
                val c = comments.getJSONObject(i)
                val cb = c.optString("by")
                box.addView(text("${if (cb == "me") "You" else eng.person(cb)?.name ?: cb}  ", 13.5f, GOLD, true).let { name ->
                    LinearLayout(act).apply {
                        addView(name)
                        addView(text(c.optString("text"), 13.5f, INK), LinearLayout.LayoutParams(0, -2, 1f))
                        setPadding(0, dp(2), 0, dp(2))
                    }
                })
            }
            if (comments.length() > 3) box.addView(text("View all ${comments.length()} comments", 12.5f, MUTED).apply { setOnClickListener { commentBox(p) } })
            col.addView(box)
        }
        card.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        return LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(card)
            addView(View(act).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(-1, 1))
        }
    }

    private fun commentBox(p: JSONObject) {
        val v = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), insetTop + dp(12), dp(16), dp(16)) }
        v.addView(text("✕  Close", 15f, GOLD, true).apply { setPadding(0, dp(8), 0, dp(12)); setOnClickListener { closeOverlay() } })
        val sc = ScrollView(act)
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        list.addView(postCard(p))
        val cm = p.optJSONArray("comments")
        if (cm != null) for (i in 0 until cm.length()) {
            val c = cm.getJSONObject(i); val cb = c.optString("by")
            list.addView(LinearLayout(act).apply {
                setPadding(0, dp(8), 0, dp(8))
                addView(avatar(cb, dp(32)))
                addView(LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0)
                    addView(text(if (cb == "me") "You" else eng.person(cb)?.name ?: cb, 13.5f, GOLD, true))
                    addView(text(c.optString("text"), 14.5f, INK))
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }
        sc.addView(list)
        v.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f))
        val row = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, insetBottom) }
        val e = field("Reply…")
        row.addView(e, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(pill("Reply", true) {
            val t = e.text.toString().trim(); if (t.isEmpty()) return@pill
            eng.comment(p.optString("id"), t); act.hideKeyboard(e); closeOverlay()
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        v.addView(row)
        showOverlay(v)
    }

    private fun field(hint: String) = EditText(act).apply {
        this.hint = hint; setHintTextColor(0x66F2EEE6); setTextColor(INK); textSize = 15f; typeface = cond
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        maxLines = 4
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = GradientDrawable().apply { setColor(0xFF161512.toInt()); cornerRadius = dp(20).toFloat(); setStroke(dp(1), 0x33E9C46A) }
    }

    // ── profiles

    private fun profile(id: String) {
        val p = eng.person(id) ?: return
        val st = eng.charState(id)
        val msg = StringBuilder().append("${p.age} · ${p.label} · ${p.style}\n\n${p.bio}\n\n")
        if (p.isSub) msg.append("Pays you credits when you take charge.")
        else if (p.isMan) msg.append("Sets tasks; rewards you with credits when you complete them.")
        else msg.append(if (p.tribute == 0) "No tribute needed to talk." else "Expects ${p.tribute} credits tribute.").append("\nYou've sent ${st.optInt("dev")} credits.")
        if (p.chatOnly) msg.append("\nKeeps her best content for private chats.")
        act.dialog().setTitle("${p.name}  @${p.id}").setMessage(msg.toString())
            .setPositiveButton("Message") { _, _ -> openChat = id; render() }
            .setNegativeButton("Close", null).show()
    }

    // ── chats

    private fun chatList(): View {
        val scroll = ScrollView(act)
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val withMsgs = VelvetCast.people.map { it to eng.thread(it.id) }.sortedByDescending { (_, t) -> if (t.length() > 0) t.getJSONObject(t.length() - 1).optLong("t") else 0L }
        list.addView(text("Tap anyone to start a chat. Some only show their best side in private.", 13f, MUTED).apply { setPadding(dp(18), dp(10), dp(18), dp(10)) })
        for ((p, t) in withMsgs) {
            val st = eng.charState(p.id)
            val last = if (t.length() > 0) t.getJSONObject(t.length() - 1) else null
            val un = st.optInt("un")
            val row = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10)) }
            row.addView(avatar(p.id, dp(50)))
            val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
            col.addView(LinearLayout(act).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(text(p.name, 15.5f, INK, true))
                if (p.chatOnly) addView(text("  · private", 12f, GOLD))
                if (!p.isSub && !p.isMan && p.tribute > 0 && st.optInt("dev") < p.tribute) addView(text("  · tribute ${p.tribute}", 12f, 0xFFF2A86B.toInt()))
            })
            val preview = when {
                st.optBoolean("typing") -> "typing…"
                last == null -> p.bio
                last.optInt("cr") != 0 -> if (last.optInt("cr") < 0) "You sent ${-last.optInt("cr")} credits" else "Sent you ${last.optInt("cr")} credits"
                last.optBoolean("once") && last.optString("from") != "me" && !last.optBoolean("seen") -> "📸 New snap"
                last.optString("img").isNotEmpty() -> "📷 Photo"
                last.optString("vid").isNotEmpty() -> "🎬 Video"
                else -> (if (last.optString("from") == "me") "You: " else "") + last.optString("text")
            }
            col.addView(text(preview, 13.5f, if (un > 0) GOLD_HI else MUTED, un > 0).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            if (un > 0) row.addView(text("$un", 12f, 0xFF14110A.toInt(), true).apply {
                gravity = Gravity.CENTER; minWidth = dp(22); setPadding(dp(6), dp(2), dp(6), dp(2))
                background = GradientDrawable().apply { cornerRadius = dp(11).toFloat(); setColor(GOLD) }
            })
            row.setOnClickListener { openChat = p.id; render() }
            list.addView(row)
        }
        scroll.addView(list)
        return scroll
    }

    private var pendingChatMedia: Pair<Uri, Boolean>? = null
    private var sendOnce = true

    private fun chatView(id: String): View {
        val p = eng.person(id)!!
        eng.markRead(id)
        val st = eng.charState(id)
        val v = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        // Bar
        v.addView(LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(6), dp(12), dp(8))
            addView(text("‹", 30f, GOLD).apply { setPadding(dp(6), 0, dp(10), dp(4)); setOnClickListener { openChat = null; render() } })
            addView(avatar(id, dp(36)))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0)
                addView(text(p.name, 16f, INK, true))
                addView(text(when {
                    st.optBoolean("typing") -> "typing…"
                    st.optLong("seenOnly") > 0 && System.currentTimeMillis() - st.optLong("seenOnly") < 3_600_000 -> "Seen"
                    else -> "@${p.id}"
                }, 12.5f, GOLD))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(pill("💰 Send", false) { sendCreditsDialog(id) })
        })
        v.addView(View(act).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(-1, 1))
        // Messages
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false }
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10)) }
        val t = eng.thread(id)
        if (t.length() == 0) list.addView(text(p.bio, 14f, MUTED).apply { gravity = Gravity.CENTER; setPadding(dp(20), dp(30), dp(20), dp(30)) })
        for (i in 0 until t.length()) list.addView(bubble(id, t.getJSONObject(i)))
        scroll.addView(list)
        v.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        // Composer
        val bar = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(6), dp(10), dp(8)) }
        val attached = text("", 12.5f, GOLD).apply { visibility = View.GONE }
        fun showAttached() {
            val m = pendingChatMedia
            attached.visibility = if (m == null) View.GONE else View.VISIBLE
            attached.text = if (m == null) "" else (if (m.second) "🎬 Video" else "📷 Photo") + (if (sendOnce) " · view once" else " · keep in chat") + "   (tap to switch, hold to remove)"
        }
        attached.setOnClickListener { sendOnce = !sendOnce; showAttached() }
        attached.setOnLongClickListener { pendingChatMedia = null; showAttached(); true }
        showAttached()
        bar.addView(attached)
        val row = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(text("📷", 22f, GOLD).apply {
            setPadding(dp(4), dp(4), dp(10), dp(4))
            setOnClickListener { act.pickMedia { uri, isVideo -> pendingChatMedia = uri to isVideo; showAttached() } }
        })
        val e = field("Chat with ${p.name.substringBefore(' ')}…")
        row.addView(e, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(pill("Send", true) {
            val txt = e.text.toString().trim()
            val m = pendingChatMedia
            if (txt.isEmpty() && m == null) return@pill
            eng.sendMessage(id, txt, m?.first, m?.second == true, m != null && sendOnce)
            pendingChatMedia = null; e.setText(""); showAttached()
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        bar.addView(row)
        if (p.isSub || p.isMan) bar.addView(LinearLayout(act).apply {
            setPadding(0, dp(6), 0, 0)
            addView(pill(if (p.isSub) "Demand credits" else "Ask for a task", false) {
                e.setText(if (p.isSub) "Pay me. Now." else "Give me a task, sir.")
            })
        })
        v.addView(bar)
        return v
    }

    private fun bubble(charId: String, m: JSONObject): View {
        val mine = m.optString("from") == "me"
        val wrap = LinearLayout(act).apply { gravity = if (mine) Gravity.END else Gravity.START; setPadding(0, dp(3), 0, dp(3)) }
        val b = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                if (mine) setColor(0xFF2A2214.toInt()) else { setColor(0xFF141311.toInt()); setStroke(dp(1), 0x26E9C46A) }
            }
        }
        val cr = m.optInt("cr")
        if (cr != 0) b.addView(text(if (cr < 0) "💰 You sent ${-cr} credits" else "💰 Sent you $cr credits", 14.5f, GOLD_HI, true))
        val once = m.optBoolean("once")
        val img = m.optString("img"); val vid = m.optString("vid")
        when {
            m.optBoolean("imgPending") -> b.addView(text("📸 Taking a picture…", 13.5f, GOLD))
            once && !mine && !m.optBoolean("seen") && img.isNotEmpty() -> b.addView(pill("📸  Tap to view", true) {
                viewMedia(img, "") { eng.markSeen(charId, m.optString("id")) }
            })
            once && !mine && m.optBoolean("seen") -> b.addView(text("📸 Opened", 13.5f, MUTED))
            once && mine -> b.addView(text(if (vid.isNotEmpty()) "🎬 Video · view once" else "📸 Snap · view once", 13.5f, GOLD))
            else -> mediaView(img, vid, dp(240))?.let { b.addView(it, LinearLayout.LayoutParams(dp(220), -2).apply { bottomMargin = dp(4) }) }
        }
        val t = m.optString("text")
        if (t.isNotBlank()) b.addView(text(t, 15f, INK))
        val ask = m.optInt("ask")
        if (ask > 0 && !mine) b.addView(pill("Pay $ask credits", true) { if (!eng.sendCredits(charId, ask)) act.toastText("Not enough credits") }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
        b.addView(text(ago(m.optLong("t")), 10.5f, MUTED).apply { gravity = Gravity.END })
        wrap.addView(b, LinearLayout.LayoutParams(-2, -2).apply { if (mine) marginStart = dp(50) else marginEnd = dp(50) })
        return wrap
    }

    private fun sendCreditsDialog(id: String) {
        val p = eng.person(id) ?: return
        val opts = arrayOf("25", "50", "100", "250", "500", "1000", "Other amount…")
        act.dialog().setTitle("Send credits to ${p.name}")
            .setItems(opts) { _, w ->
                fun go(n: Int) { if (!eng.sendCredits(id, n)) act.toastText("Not enough credits") }
                if (w < 6) go(opts[w].toInt()) else {
                    val e = EditText(act).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = "Amount" }
                    act.dialog().setTitle("Amount").setView(e).setPositiveButton("Send") { _, _ -> e.text.toString().toIntOrNull()?.let { go(it) } }
                        .setNegativeButton("Cancel", null).show()
                }
            }.show()
    }

    // ── wallet and settings

    private fun walletView(): View {
        val scroll = ScrollView(act)
        val v = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(12), dp(18), dp(24)) }
        v.addView(text("BALANCE", 11f, 0xB3D9B76A.toInt()).apply { letterSpacing = 0.18f })
        v.addView(text(if (eng.unlimited) "∞" else "${eng.balance}", 44f, GOLD_HI, true).apply { setShadowLayer(dp(10).toFloat(), 0f, 0f, 0x80E9C46A.toInt()) })
        v.addView(text("credits · pretend money, only for Velvet", 13f, MUTED))
        v.addView(pill(if (eng.unlimited) "Unlimited credits: ON" else "Unlimited credits: OFF", eng.unlimited) { eng.setUnlimited(!eng.unlimited) },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
        v.addView(text("Earn credits by dominating the subs in chat, or by doing what dominant men ask (photos, tasks). Dominant women give you more attention the more tribute you send.", 13f, MUTED).apply { setPadding(0, dp(12), 0, dp(6)) })

        v.addView(text("HISTORY", 11f, 0xB3D9B76A.toInt()).apply { letterSpacing = 0.18f; setPadding(0, dp(16), 0, dp(6)) })
        val h = eng.wallet.optJSONArray("hist")
        if (h == null || h.length() == 0) v.addView(text("Nothing yet.", 13.5f, MUTED))
        else for (i in h.length() - 1 downTo maxOf(0, h.length() - 25)) {
            val e = h.getJSONObject(i); val amt = e.optInt("amt")
            v.addView(LinearLayout(act).apply {
                setPadding(0, dp(5), 0, dp(5))
                addView(text("${eng.person(e.optString("who"))?.name ?: e.optString("who")} · ${e.optString("note")}", 14f, INK), LinearLayout.LayoutParams(0, -2, 1f))
                addView(text((if (amt > 0) "+" else "") + amt, 14f, if (amt > 0) GOLD_HI else 0xFFF2A86B.toInt(), true))
            })
        }

        v.addView(text("SETTINGS", 11f, 0xB3D9B76A.toInt()).apply { letterSpacing = 0.18f; setPadding(0, dp(22), 0, dp(6)) })
        v.addView(text("OpenRouter key (free at openrouter.ai → Keys). It stays on this phone.", 13f, MUTED))
        val key = field("sk-or-…").apply {
            setText(eng.orKey); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD; maxLines = 1
        }
        v.addView(key, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        v.addView(text("Venice API key for pictures (paid, about 1p a picture: venice.ai → Settings → API). Leave blank to use free AI Horde.", 13f, MUTED).apply { setPadding(0, dp(10), 0, 0) })
        val vk = field("Venice key").apply {
            setText(eng.veniceKey); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD; maxLines = 1
        }
        v.addView(vk, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        v.addView(text("AI Horde key (optional; free at aihorde.net, only used without a Venice key)", 13f, MUTED).apply { setPadding(0, dp(10), 0, 0) })
        val hk = field("leave blank to use anonymously").apply {
            setText(eng.hordeKey); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD; maxLines = 1
        }
        v.addView(hk, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        v.addView(text("Model", 13f, MUTED).apply { setPadding(0, dp(10), 0, 0) })
        val model = field(VelvetEngine.DEFAULT_MODEL).apply { setText(eng.model); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; maxLines = 1 }
        v.addView(model, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        v.addView(pill("Choose model…", false) { chooseModel { id -> model.setText(id); eng.model = id; act.toastText("Model set") } },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        v.addView(pill("Save", true) {
            val first = eng.orKey.isBlank()
            val newVenice = vk.text.toString().trim().isNotEmpty() && vk.text.toString().trim() != eng.veniceKey
            eng.orKey = key.text.toString(); eng.hordeKey = hk.text.toString(); eng.model = model.text.toString(); eng.veniceKey = vk.text.toString()
            if (newVenice) { eng.clearPendingAvatars(); eng.ensureAvatars() }
            act.hideKeyboard(key)
            act.toastText("Saved")
            if (first && eng.orKey.isNotBlank()) { tab = "feed"; render(); eng.tick(force = true); eng.ensureAvatars() }
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
        v.addView(text("Requests used today: ${eng.requestsToday()} (free limit is about 50 a day, or 1,000 after a one-off \$10 on OpenRouter).", 13f, MUTED).apply { setPadding(0, dp(12), 0, 0) })
        v.addView(LinearLayout(act).apply {
            addView(pill(if (eng.pictures) "Pictures: ON" else "Pictures: OFF", eng.pictures) { eng.pictures = !eng.pictures; render() })
            addView(pill("Test pictures", false) { eng.testPicture() }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
        v.addView(pill("Start Velvet over", false) {
            act.dialog().setTitle("Start over?").setMessage("Deletes every post, chat, picture and your credit history. The characters stay.")
                .setPositiveButton("Delete everything") { _, _ -> eng.reset(); render() }.setNegativeButton("Cancel", null).show()
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(24) })
        scroll.addView(v)
        return scroll
    }

    private fun chooseModel(set: (String) -> Unit) {
        act.toastText("Getting OpenRouter's current models…")
        eng.listModels { list ->
            if (list == null) { act.toastText("Couldn't reach OpenRouter"); return@listModels }
            val venice = list.firstOrNull { it.id == VelvetEngine.DEFAULT_MODEL }
            val free = list.filter { it.free }.sortedBy { it.name.lowercase() }
            val items = ArrayList<Pair<String, String>>()
            if (venice != null) items += venice.id to "★ Venice Uncensored · adult-friendly · about 0.1p a message (needs OpenRouter credit)"
            for (m in free) items += m.id to "${m.name} · free"
            act.dialog().setTitle("Choose model")
                .setItems(items.map { it.second }.toTypedArray()) { _, w -> set(items[w].first) }
                .setNegativeButton("Cancel", null).show()
        }
    }

    // ── viewers

    private var onOverlayClosed: (() -> Unit)? = null

    private fun showOverlay(v: View) {
        overlay.removeAllViews(); overlay.addView(v, LayoutParams(-1, -1)); overlay.visibility = View.VISIBLE
    }

    private fun closeOverlay() {
        (overlay.getChildAt(0) as? ViewGroup)?.let { g -> for (i in 0 until g.childCount) (g.getChildAt(i) as? VideoView)?.stopPlayback() }
        overlay.removeAllViews(); overlay.visibility = View.GONE
        onOverlayClosed?.invoke(); onOverlayClosed = null
        render()
    }

    private fun viewMedia(img: String, vid: String, closed: (() -> Unit)? = null) {
        val f = FrameLayout(act).apply { setBackgroundColor(Color.BLACK) }
        if (vid.isNotEmpty()) {
            val vv = VideoView(act)
            f.addView(vv, LayoutParams(-1, -1, Gravity.CENTER))
            vv.setVideoPath(vid); vv.setOnPreparedListener { it.isLooping = true; vv.start() }
        } else {
            val b = bitmap(img, resources.displayMetrics.widthPixels) ?: return
            f.addView(ImageView(act).apply { setImageBitmap(b); scaleType = ImageView.ScaleType.FIT_CENTER }, LayoutParams(-1, -1))
        }
        f.addView(text("✕", 24f, Color.WHITE, true).apply {
            setPadding(dp(18), insetTop + dp(12), dp(18), dp(12)); setShadowLayer(8f, 0f, 0f, Color.BLACK)
            setOnClickListener { closeOverlay() }
        }, LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        f.setOnClickListener { closeOverlay() }
        onOverlayClosed = closed
        showOverlay(f)
    }
}
