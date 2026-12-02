package com.fogtone.launcher

import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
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
    private val grids = HashMap<Int, GridLayout>()
    private val cards = HashMap<Int, View>()
    private var drag: Drag? = null
    private val layer = DragLayer()
    private val title = TextView(act)
    private val scroll = ScrollView(act)
    private val list = LinearLayout(act)
    private val headerButtons = ArrayList<TextView>()

    private var apps: List<AppEntry> = emptyList()
    private var sections: MutableList<Section> = load()

    init {
        root.setBackgroundColor(0x8C0B0A08.toInt())
        container.orientation = LinearLayout.VERTICAL
        root.addView(layer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        layer.addView(container, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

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
        grids.clear(); cards.clear()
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

        val grid = GridLayout(act).apply {
            columnCount = COLS
            // Apps glide to their new places while you drag.
            layoutTransition = android.animation.LayoutTransition().apply {
                enableTransitionType(android.animation.LayoutTransition.CHANGING)
                setDuration(180)
                disableTransitionType(android.animation.LayoutTransition.APPEARING)
                disableTransitionType(android.animation.LayoutTransition.DISAPPEARING)
            }
        }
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
            // Hold to pick the app up: it follows your finger and the other apps make room as you move.
            cell.tag = e.key
            cell.setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                startDrag(it, index, e)
                true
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

        grids[index] = grid
        cards[index] = card
        return FrameLayout(act).apply {
            setPadding(0, dp(6), 0, dp(6))
            addView(card)
        }
    }

    // ------------------------------------------------------------ drag to rearrange


    private class Drag(val key: String, val entry: AppEntry, var section: Int, val cell: View, val ghost: ImageView,
                       val startX: Float, val startY: Float, val grabX: Float, val grabY: Float) {
        var moved = false
        var cancelled = false
    }

    /** Wraps the page: once an app is picked up, every touch goes to the drag (not to scrolling or paging). */
    private inner class DragLayer : FrameLayout(act) {
        var lastRawX = 0f
        var lastRawY = 0f
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            lastRawX = ev.rawX; lastRawY = ev.rawY
            val d = drag ?: return super.dispatchTouchEvent(ev)
            if (!d.cancelled) {
                d.cancelled = true
                val c = MotionEvent.obtain(ev); c.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(c); c.recycle()
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> dragMove(ev.rawX, ev.rawY)
                MotionEvent.ACTION_UP -> dragDrop()
                MotionEvent.ACTION_CANCEL -> dragDrop()
            }
            return true
        }
    }

    private fun startDrag(cell: View, section: Int, e: AppEntry) {
        if (drag != null) return
        val bmp = android.graphics.Bitmap.createBitmap(cell.width.coerceAtLeast(1), cell.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        cell.draw(android.graphics.Canvas(bmp))
        val cl = IntArray(2); cell.getLocationOnScreen(cl)
        val ll = IntArray(2); layer.getLocationOnScreen(ll)
        val ghost = ImageView(act).apply {
            setImageBitmap(bmp)
            elevation = dp(12).toFloat()
            translationX = (cl[0] - ll[0]).toFloat()
            translationY = (cl[1] - ll[1]).toFloat()
        }
        layer.addView(ghost, FrameLayout.LayoutParams(cell.width, cell.height))
        ghost.animate().scaleX(1.15f).scaleY(1.15f).alpha(0.95f).setDuration(140).start()
        cell.visibility = View.INVISIBLE
        drag = Drag(e.key, e, section, cell, ghost, layer.lastRawX, layer.lastRawY,
            layer.lastRawX - cl[0], layer.lastRawY - cl[1])
        // Keep the pager and page scrolling from taking this touch.
        layer.parent?.requestDisallowInterceptTouchEvent(true)
        act.setPagerLocked(true)
    }

    private fun dragMove(rx: Float, ry: Float) {
        val d = drag ?: return
        if (!d.moved && Math.hypot((rx - d.startX).toDouble(), (ry - d.startY).toDouble()) > dp(10)) d.moved = true
        val ll = IntArray(2); layer.getLocationOnScreen(ll)
        d.ghost.translationX = rx - d.grabX - ll[0]
        d.ghost.translationY = ry - d.grabY - ll[1]

        // Scroll when near the top or bottom.
        val sl = IntArray(2); scroll.getLocationOnScreen(sl)
        val y = ry - sl[1]
        if (y < dp(90)) scroll.scrollBy(0, -dp(14)) else if (y > scroll.height - dp(90)) scroll.scrollBy(0, dp(14))

        // Which slot is under the finger?
        val r = android.graphics.Rect()
        for ((si, grid) in grids) {
            val card = cards[si] ?: continue
            if (!card.getGlobalVisibleRect(r) || !r.contains(rx.toInt(), ry.toInt())) continue
            var target = -1
            for (ci in 0 until grid.childCount) {
                val c = grid.getChildAt(ci)
                if (c === d.cell) continue
                if (c.getGlobalVisibleRect(r) && r.contains(rx.toInt(), ry.toInt())) { target = ci; break }
            }
            if (target < 0 && si == d.section) return // over its own section's empty space: stay put
            val from = d.cell.parent as? GridLayout ?: return
            if (from === grid && target == grid.indexOfChild(d.cell)) return
            if (target < 0) target = grid.childCount
            from.removeView(d.cell)
            grid.addView(d.cell, target.coerceIn(0, grid.childCount), GridLayout.LayoutParams().apply { width = d.cell.width })
            d.section = si
            d.cell.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            return
        }
    }

    private fun dragDrop() {
        val d = drag ?: return
        drag = null
        act.setPagerLocked(false)
        if (!d.moved) {
            d.ghost.animate().cancel(); layer.removeView(d.ghost)
            d.cell.visibility = View.VISIBLE
            appMenu(sectionIndexOf(d.key), d.entry) // held without moving: the usual menu
            return
        }
        // Save the new order from what's on screen.
        val grid = d.cell.parent as? GridLayout
        if (grid != null) {
            val keys = (0 until grid.childCount).mapNotNull { grid.getChildAt(it).tag as? String }
            for (sec in sections) sec.apps.remove(d.key)
            val target = sections.getOrNull(d.section)
            if (target != null) {
                val before = keys.indexOf(d.key)
                // Put it after the visible app before it (hidden/uninstalled entries keep their spots).
                val prev = keys.getOrNull(before - 1)
                val at = if (prev == null) 0 else target.apps.indexOf(prev) + 1
                target.apps.add(at.coerceIn(0, target.apps.size), d.key)
            }
            save()
        }
        // Settle the icon into its new spot.
        d.cell.post {
            val cl = IntArray(2); d.cell.getLocationOnScreen(cl)
            val ll = IntArray(2); layer.getLocationOnScreen(ll)
            d.ghost.animate().translationX((cl[0] - ll[0]).toFloat()).translationY((cl[1] - ll[1]).toFloat())
                .scaleX(1f).scaleY(1f).alpha(1f).setDuration(160).withEndAction {
                    layer.removeView(d.ghost)
                    d.cell.visibility = View.VISIBLE
                    render()
                }.start()
        }
    }

    private fun sectionIndexOf(key: String) = sections.indexOfFirst { key in it.apps }.coerceAtLeast(0)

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
        val items = mutableListOf("Add to a screen…", "Remove from ${s.name}")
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
                    "Add to a screen…" -> act.addToScreenDialog(e)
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
