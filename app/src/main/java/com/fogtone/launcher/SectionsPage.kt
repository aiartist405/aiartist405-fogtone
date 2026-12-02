package com.fogtone.launcher

import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.DragEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

class Section(var name: String, val apps: MutableList<String>)

/** The page you reach by swiping left from home: your apps grouped into named sections. */
class SectionsPage(
    private val act: HomeActivity,
    private val prefs: SharedPreferences,
    private val root: FrameLayout
) {
    companion object {
        private const val GOLD = 0xFFF3D4A4.toInt()
        private const val CREAM = 0xFFF3E6CF.toInt()
        private const val DIM = 0x99F3E6CF.toInt()
        private const val KEY = "sections"
        private const val COLS = 4

        /** Auto-sort rules: section name, Android category codes, words to look for in package/name. */
        class Rule(val name: String, val categories: Set<Int>, val words: List<String>)

        private val RULES = listOf(
            Rule(
                "Banking & money", emptySet(), listOf(
                    "bank", "monzo", "revolut", "starling", "barclays", "hsbc", "natwest", "lloyds", "santander",
                    "halifax", "nationwide", "paypal", "transferwise", "chase", "tsb", "klarna", "curve", "wallet",
                    "americanexpress", "finance", "coinbase", "trading212", "money", "plum", "chip.", "moneybox",
                    "firstdirect", "rbs", "virginmoney", "creditkarma", "clearscore", "vanguard", "freetrade"
                )
            ),
            Rule(
                "Fitness & health", emptySet(), listOf(
                    "fit", "health", "strava", "workout", "gym", "garmin", "nike", "myfitnesspal", "adidas",
                    "runtastic", "peloton", "calm", "headspace", "sleep", "nhs", "zwift", "sweat", "yoga",
                    "running", "steps", "oura", "whoop", "pedometer", "water"
                )
            ),
            Rule(
                "Social", setOf(ApplicationInfo.CATEGORY_SOCIAL), listOf(
                    "facebook", "instagram", "whatsapp", "telegram", "snapchat", "twitter", "tiktok",
                    "musically", "reddit", "discord", "pinterest", "linkedin", "messenger", "thoughtcrime",
                    "signal", "threads", "barcelona", "bereal", "tumblr", "mastodon", "bluesky", "bsky", "messaging", "mms"
                )
            ),
            Rule(
                "Entertainment", setOf(
                    ApplicationInfo.CATEGORY_VIDEO, ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_GAME
                ), listOf(
                    "netflix", "youtube", "spotify", "disney", "avod", "primevideo", "iplayer", "twitch", "music",
                    "podcast", "tv", "itv", "channel4", "sky", "soundcloud", "deezer", "tidal", "crunchyroll", "game"
                )
            ),
            Rule(
                "Shopping & food", emptySet(), listOf(
                    "amazon.mshop", "ebay", "vinted", "asos", "shein", "temu", "argos", "tesco", "sainsbury",
                    "asda", "deliveroo", "ubereats", "justeat", "shop", "etsy", "depop", "ikea", "nextretail",
                    "boots", "aliexpress", "lidl", "aldi", "morrisons", "ocado", "mcdonalds", "starbucks", "greggs"
                )
            ),
            Rule(
                "Travel & maps", setOf(ApplicationInfo.CATEGORY_MAPS), listOf(
                    "uber", "bolt", "trainline", "citymapper", "booking", "airbnb", "ryanair", "easyjet", "tfl",
                    "maps", "waze", "travel", "britishairways", "skyscanner", "expedia", "nationalrail", "lyft",
                    "parking", "ringgo", "flight"
                )
            ),
            Rule(
                "Photos & creative", setOf(ApplicationInfo.CATEGORY_IMAGE), listOf(
                    "camera", "gallery", "photos", "snapseed", "lightroom", "picsart", "canva", "capcut",
                    "vsco", "editor", "photo"
                )
            ),
            Rule(
                "Work & productivity", setOf(ApplicationInfo.CATEGORY_PRODUCTIVITY), listOf(
                    "gmail", "outlook", "office", "docs", "drive", "notion", "calendar", "keep", "slack",
                    "teams", "zoom", "notes", "dropbox", "onedrive", "todo", "evernote", "sheets", "word", "excel"
                )
            ),
            Rule(
                "News & reading", setOf(ApplicationInfo.CATEGORY_NEWS), listOf(
                    "news", "kindle", "audible", "medium", "guardian", "bbc.news", "times", "telegraph",
                    "flipboard", "reader", "book"
                )
            )
        )
    }

    private val container = LinearLayout(act)
    private val title = TextView(act)
    private val scroll = ScrollView(act)
    private val list = LinearLayout(act)
    private val headerButtons = ArrayList<TextView>()

    private var apps: List<AppEntry> = emptyList()
    private var sections: MutableList<Section> = load()

    init {
        root.setBackgroundColor(0x8C0B0A08.toInt())
        container.orientation = LinearLayout.VERTICAL
        root.addView(container, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val header = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        title.text = "my apps"
        title.textSize = 40f
        title.setTextColor(GOLD)
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(headerButton("+ Section") { addSectionDialog() }.also { headerButtons.add(it) })
        header.addView(headerButton("Auto-sort") { confirmAutoSort() }.also { headerButtons.add(it) })
        container.addView(header)

        list.orientation = LinearLayout.VERTICAL
        scroll.isVerticalScrollBarEnabled = false
        scroll.clipToPadding = false
        scroll.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        container.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private var lookSignature = ""

    /** Re-draws only when something that affects the icons has changed (keeps sliders smooth). */
    fun applyLook(titleFont: Typeface, signature: String) {
        title.typeface = pageTitleFont(act, prefs, titleFont)
        title.textSize = Look.i(prefs, "apps_title_size").toFloat()
        paint(title, Look.s(prefs, "apps_title_color"))
        for (b in headerButtons) {
            b.typeface = headFont()
            paint(b, Look.s(prefs, "apps_head_color"))
        }
        if (signature != lookSignature) {
            lookSignature = signature
            render()
        }
    }

    fun setInsets(top: Int, bottom: Int) {
        container.setPadding(dp(18), top + dp(14), dp(18), 0)
        scroll.setPadding(0, dp(6), 0, bottom + dp(24))
    }

    fun setApps(newApps: List<AppEntry>) {
        apps = newApps
        if (!prefs.contains(KEY) && newApps.isNotEmpty()) {
            sections = autoSort()
            save()
        }
        addNewPins(newApps)
        render()
    }

    /** Web apps just added from a browser land in a "Web apps" section so they're easy to find. */
    private fun addNewPins(newApps: List<AppEntry>) {
        val pending = prefs.getStringSet(PinShortcutActivity.PREF_NEW, null)
        if (pending.isNullOrEmpty()) return
        val have = newApps.map { it.key }.toHashSet()
        val waiting = HashSet<String>()
        var changed = false
        for (k in pending) {
            if (k !in have) { waiting.add(k); continue }
            if (sections.none { k in it.apps }) {
                val s = sections.firstOrNull { it.name == "Web apps" }
                    ?: Section("Web apps", mutableListOf()).also { sections.add(0, it) }
                s.apps.add(k)
                changed = true
            }
        }
        prefs.edit().putStringSet(PinShortcutActivity.PREF_NEW, waiting).apply()
        if (changed) save()
    }

    // ------------------------------------------------------------ storage

    private fun load(): MutableList<Section> = try {
        val arr = JSONArray(prefs.getString(KEY, "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val a = o.getJSONArray("apps")
            Section(o.getString("name"), (0 until a.length()).map { a.getString(it) }.toMutableList())
        }.toMutableList()
    } catch (e: Exception) {
        mutableListOf()
    }

    private fun save() {
        val arr = JSONArray()
        for (s in sections) {
            val a = JSONArray()
            s.apps.forEach { a.put(it) }
            arr.put(JSONObject().put("name", s.name).put("apps", a))
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private fun autoSort(): MutableList<Section> {
        val result = RULES.map { Section(it.name, mutableListOf()) }
        for (app in apps) {
            val pkg = app.component.packageName.lowercase(Locale.ROOT)
            val label = app.label.lowercase(Locale.ROOT)
            val cat = try {
                act.packageManager.getApplicationInfo(app.component.packageName, 0).category
            } catch (e: Exception) {
                ApplicationInfo.CATEGORY_UNDEFINED
            }
            val idx = RULES.indexOfFirst { r ->
                r.words.any { w -> pkg.contains(w) || label.contains(w) }
            }.takeIf { it >= 0 } ?: RULES.indexOfFirst { r -> cat in r.categories }
            if (idx >= 0) result[idx].apps.add(app.key)
        }
        return result.filter { it.apps.isNotEmpty() }.toMutableList()
    }

    private fun entry(key: String): AppEntry? {
        apps.firstOrNull { it.key == key }?.let { return it }
        if (isShortcutKey(key)) return null
        val pkg = key.substringBefore('/')
        return apps.firstOrNull { it.component.packageName == pkg }
    }

    // ------------------------------------------------------------ drawing

    private fun render() {
        list.removeAllViews()
        if (sections.isEmpty()) {
            list.addView(TextView(act).apply {
                text = "No sections yet.\nTap “+ Section” to make one (Banking, Fitness, Social…) or “Auto-sort” to group your apps for you."
                textSize = 15f
                setTextColor(DIM)
                setPadding(0, dp(24), 0, 0)
            })
            return
        }
        val screenW = act.resources.displayMetrics.widthPixels
        val cellW = (screenW - dp(18) * 2 - dp(12) * 2) / COLS
        sections.forEachIndexed { index, s -> list.addView(card(index, s, cellW)) }
    }

    private fun card(index: Int, s: Section, cellW: Int): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(0x73000000)
                setStroke(dp(1), 0x1FF3D4A4)
            }
        }
        val head = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, 0, dp(4))
        }
        head.addView(TextView(act).apply {
            text = s.name
            textSize = Look.i(prefs, "apps_head_size").toFloat()
            typeface = headFont()
            paint(this, Look.s(prefs, "apps_head_color"))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(TextView(act).apply {
            text = "⋯"
            textSize = 22f
            setTextColor(GOLD)
            setPadding(dp(14), 0, dp(8), 0)
            contentDescription = "Section options"
            setOnClickListener { sectionMenu(index) }
        })
        card.addView(head)

        val grid = GridLayout(act).apply { columnCount = COLS }
        val iconBox = minOf(dp(54), cellW - dp(14))
        var count = 0
        for (key in s.apps) {
            val e = entry(key) ?: continue
            val cell = act.layoutInflater.inflate(R.layout.item_app, grid, false)
            val frame = cell.findViewById<FrameLayout>(R.id.iconFrame)
            frame.layoutParams = frame.layoutParams.apply {
                width = iconBox
                height = iconBox
            }
            val icon = cell.findViewById<ImageView>(R.id.icon)
            act.styleButton(frame, icon, iconBox)
            icon.setImageBitmap(act.iconFor(e))
            cell.findViewById<TextView>(R.id.label).apply {
                text = e.label
                textSize = Look.i(prefs, "apps_label_size").toFloat()
                typeface = Fonts.get(act, Look.s(prefs, "apps_label_font"), 400)
                paint(this, Look.s(prefs, "apps_label_color"))
            }
            cell.setOnClickListener { act.launch(e, frame) }
            // Hold to pick the app up and drag it to a new spot (any section). Hold and let go without moving: the menu.
            cell.setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                dragKey = e.key
                dragSection = index
                dragMoved = false
                val started = it.startDragAndDrop(android.content.ClipData.newPlainText("app", e.key), View.DragShadowBuilder(frame), null, 0)
                if (started) it.alpha = 0.3f else appMenu(index, e)
                true
            }
            val myKey = e.key
            cell.setOnDragListener { v, ev ->
                when (ev.action) {
                    DragEvent.ACTION_DRAG_STARTED -> dragKey != null
                    DragEvent.ACTION_DRAG_ENTERED -> {
                        if (myKey != dragKey) { dragMoved = true; v.animate().scaleX(1.12f).scaleY(1.12f).setDuration(120).start() }
                        true
                    }
                    DragEvent.ACTION_DRAG_EXITED -> {
                        if (myKey == dragKey) dragMoved = true
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start(); true
                    }
                    DragEvent.ACTION_DRAG_LOCATION -> { autoScroll(v, ev.y); true }
                    DragEvent.ACTION_DROP -> {
                        v.scaleX = 1f; v.scaleY = 1f
                        if (myKey != dragKey) dropApp(index, s.apps.indexOf(myKey))
                        true
                    }
                    DragEvent.ACTION_DRAG_ENDED -> {
                        v.alpha = 1f; v.scaleX = 1f; v.scaleY = 1f
                        if (myKey == dragKey) dragEnded(index, e)
                        true
                    }
                    else -> true
                }
            }
            grid.addView(cell, GridLayout.LayoutParams().apply { width = cellW })
            count++
        }
        if (count == 0) {
            card.addView(TextView(act).apply {
                text = "+ Add apps"
                textSize = 15f
                typeface = headFont()
                paint(this, Look.s(prefs, "apps_label_color"))
                setPadding(dp(6), dp(10), dp(6), dp(6))
                setOnClickListener { pickApps(index) }
            })
        } else {
            card.addView(grid)
        }

        // Dropping on a section's empty space puts the app at the end of that section.
        card.setOnDragListener { v, ev ->
            when (ev.action) {
                DragEvent.ACTION_DRAG_STARTED -> dragKey != null
                DragEvent.ACTION_DRAG_ENTERED -> { if (index != dragSection) dragMoved = true; true }
                DragEvent.ACTION_DRAG_LOCATION -> { autoScroll(v, ev.y); true }
                DragEvent.ACTION_DROP -> { if (index != dragSection) { dragMoved = true; dropApp(index, -1) }; true }
                else -> true
            }
        }

        return FrameLayout(act).apply {
            setPadding(0, dp(6), 0, dp(6))
            addView(card)
        }
    }

    // ------------------------------------------------------------ drag to rearrange

    private var dragKey: String? = null
    private var dragSection = -1
    private var dragMoved = false
    private var dropped = false

    /** Moves the app being dragged into section [to] at [at] (-1 = the end). */
    private fun dropApp(to: Int, at: Int) {
        val key = dragKey ?: return
        val target = sections.getOrNull(to) ?: return
        val pos = if (at < 0) target.apps.size else at
        for (sec in sections) sec.apps.remove(key)
        target.apps.add(pos.coerceIn(0, target.apps.size), key)
        dropped = true
        save()
    }

    private fun dragEnded(index: Int, e: AppEntry) {
        val moved = dragMoved
        dragKey = null
        dragSection = -1
        if (dropped) { dropped = false; list.post { render() } }
        else if (!moved) list.post { appMenu(index, e) } // held without moving: the usual menu
    }

    private fun autoScroll(v: View, y: Float) {
        val at = IntArray(2); v.getLocationOnScreen(at)
        val sy = IntArray(2); scroll.getLocationOnScreen(sy)
        val pos = at[1] + y - sy[1]
        val edge = dp(90)
        when {
            pos < edge -> scroll.smoothScrollBy(0, -dp(18))
            pos > scroll.height - edge -> scroll.smoothScrollBy(0, dp(18))
        }
    }

    // ------------------------------------------------------------ menus

    private fun sectionMenu(index: Int) {
        val s = sections[index]
        val items = arrayOf("Add or remove apps", "Rename", "Move up", "Move down", "Delete section")
        act.dialog().setTitle(s.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> pickApps(index)
                    1 -> nameDialog("Rename section", s.name) { s.name = it; save(); render() }
                    2 -> move(index, -1)
                    3 -> move(index, 1)
                    4 -> act.dialog().setTitle("Delete “${s.name}”?")
                        .setMessage("The apps stay installed; only this section is removed.")
                        .setPositiveButton("Delete") { _, _ -> sections.removeAt(index); save(); render() }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }.show()
    }

    private fun move(index: Int, by: Int) {
        val to = index + by
        if (to < 0 || to >= sections.size) return
        val s = sections.removeAt(index)
        sections.add(to, s)
        save()
        render()
    }

    private fun appMenu(index: Int, e: AppEntry) {
        val s = sections[index]
        val others = sections.filterIndexed { i, _ -> i != index }
        val items = mutableListOf("Remove from ${s.name}")
        if (others.isNotEmpty()) items.add("Move to another section")
        items.add("Change icon")
        items.add("App info")
        act.dialog().setTitle(e.label)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    "Move to another section" -> {
                        act.dialog().setTitle("Move ${e.label} to…")
                            .setItems(others.map { it.name }.toTypedArray()) { _, w ->
                                s.apps.remove(e.key)
                                val target = others[w]
                                if (e.key !in target.apps) target.apps.add(e.key)
                                save()
                                render()
                            }.show()
                    }
                    "App info" -> act.appInfo(e)
                    "Change icon" -> act.iconStyleDialog(e)
                    else -> {
                        s.apps.remove(e.key)
                        save()
                        render()
                    }
                }
            }.show()
    }

    private fun pickApps(index: Int) {
        if (apps.isEmpty()) return
        val s = sections[index]
        val all = apps
        val checked = BooleanArray(all.size) { i -> s.apps.contains(all[i].key) }
        act.dialog().setTitle("Apps in ${s.name}")
            .setMultiChoiceItems(all.map { it.label }.toTypedArray(), checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Save") { _, _ ->
                // Keep the existing order, drop unticked apps, add newly ticked ones at the end.
                val ticked = all.filterIndexed { i, _ -> checked[i] }.map { it.key }.toSet()
                s.apps.retainAll { it in ticked }
                ticked.filter { it !in s.apps }.forEach { s.apps.add(it) }
                save()
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addSectionDialog() {
        nameDialog("New section", "") { name ->
            sections.add(Section(name, mutableListOf()))
            save()
            render()
            pickApps(sections.size - 1)
        }
    }

    private fun confirmAutoSort() {
        act.dialog().setTitle("Auto-sort apps?")
            .setMessage(
                "This replaces your current sections with suggested ones: Banking & money, Fitness & health, " +
                        "Social, Entertainment and more. You can edit them afterwards."
            )
            .setPositiveButton("Auto-sort") { _, _ ->
                sections = autoSort()
                save()
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun nameDialog(titleText: String, start: String, onOk: (String) -> Unit) {
        val input = EditText(act).apply {
            setText(start)
            hint = "e.g. Banking"
            setSingleLine()
            setTextColor(CREAM)
            setHintTextColor(DIM)
        }
        val box = FrameLayout(act).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input)
        }
        act.dialog().setTitle(titleText)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val t = input.text.toString().trim()
                if (t.isNotEmpty()) onOk(t)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun headFont(): Typeface = Fonts.get(act, Look.s(prefs, "apps_head_font"), Look.i(prefs, "apps_head_weight"))

    private fun paint(tv: TextView, id: String) = paintText(tv, id)

    private fun headerButton(text: String, onClick: () -> Unit): TextView = TextView(act).apply {
        this.text = text
        textSize = 14f
        setTextColor(GOLD)
        setPadding(dp(10), dp(10), dp(10), dp(10))
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int): Int = (v * act.resources.displayMetrics.density).roundToInt()
}
