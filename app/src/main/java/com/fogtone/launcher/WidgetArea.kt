package com.fogtone.launcher

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Outline
import android.os.Bundle
import android.util.SizeF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Home-screen widgets: a stack of widgets placed under the clock or just above the docks.
 * Long-press a widget for Size / Move / Remove. Saved as "id:sizeIndex,id:sizeIndex" in prefs.
 */
class WidgetArea(
    private val act: HomeActivity,
    private val prefs: SharedPreferences,
    private val host: AppWidgetHost,
    /** "widgets" for the home screen, "widgets_scr_<id>" for an extra screen. */
    private val KEY: String,
    /** Home screen only: the column the stack sits in (under the clock or above the docks). */
    private val content: LinearLayout?,
    /** Called after the stack changes, e.g. to show an "add a widget" hint on an empty screen. */
    var onChanged: (() -> Unit)? = null
) {
    companion object {
        const val HOST_ID = 2611
        const val REQ_BIND = 51
        const val REQ_CONFIG = 52
        private const val KEY_PLACE = "widgets_place"
        val SIZES = listOf("Small" to 96, "Medium" to 180, "Large" to 270, "Extra large" to 360)
    }

    private val mgr = AppWidgetManager.getInstance(act)
    val stack = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
    }
    private var pendingId = -1
    private var pendingSize = 1

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).roundToInt()

    /** A widget frame that spots a long-press itself (widgets swallow touches) and then takes over the touch. */
    private inner class Frame(ctx: Context, val widgetId: Int) : FrameLayout(ctx) {
        var stealing = false
        private var downX = 0f
        private var downY = 0f
        private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
        private val longPress = Runnable {
            stealing = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            menu(widgetId)
        }
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stealing = false
                    downX = ev.rawX; downY = ev.rawY
                    postDelayed(longPress, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(ev.rawX - downX) > slop || kotlin.math.abs(ev.rawY - downY) > slop) removeCallbacks(longPress)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
            }
            super.dispatchTouchEvent(ev)
            return true
        }
        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = stealing
        override fun onTouchEvent(ev: MotionEvent): Boolean = true
    }

    // ------------------------------------------------------------ saved list

    private fun saved(): MutableList<Pair<Int, Int>> =
        (prefs.getString(KEY, "") ?: "").split(",").filter { it.contains(":") }.mapNotNull {
            val (a, b) = it.split(":")
            val id = a.toIntOrNull() ?: return@mapNotNull null
            id to (b.toIntOrNull() ?: 1).coerceIn(0, SIZES.size - 1)
        }.toMutableList()

    private fun save(list: List<Pair<Int, Int>>) =
        prefs.edit().putString(KEY, list.joinToString(",") { "${it.first}:${it.second}" }).apply()

    // ------------------------------------------------------------ lifecycle

    val count: Int get() = saved().size

    /** Removes every widget in this area (when its screen is deleted). */
    fun removeAll() {
        for ((id, _) in saved()) try { host.deleteAppWidgetId(id) } catch (e: Exception) { }
        prefs.edit().remove(KEY).apply()
        stack.removeAllViews()
    }

    /** Puts the stack under the clock ("top") or just above the docks ("bottom") and builds it. */
    fun place() {
        val content = content ?: return rebuild()
        (stack.parent as? ViewGroup)?.removeView(stack)
        val top = (prefs.getString(KEY_PLACE, "top") ?: "top") == "top"
        // content = [clockBlock, spacer, bottomArea]
        val index = if (top) 1 else content.childCount - 1
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = -dp(24)
            topMargin = if (top) dp(18) else 0
            bottomMargin = if (top) 0 else dp(12)
        }
        content.addView(stack, index, lp)
        rebuild()
    }

    fun rebuild() {
        stack.removeAllViews()
        val list = saved()
        val alive = list.filter { mgr.getAppWidgetInfo(it.first) != null }
        if (alive.size != list.size) save(alive)
        for ((id, size) in alive) {
            val info = mgr.getAppWidgetInfo(id) ?: continue
            val hv: AppWidgetHostView = try {
                host.createView(act.applicationContext, id, info)
            } catch (e: Exception) {
                continue
            }
            hv.setAppWidget(id, info)
            val heightDp = SIZES[size].second
            val frame = Frame(act, id)
            frame.clipToOutline = true
            frame.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, dp(22).toFloat())
            }
            frame.addView(hv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            stack.addView(frame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp)).apply {
                bottomMargin = dp(10)
            })
            frame.post { tellSize(hv, id, frame.width, frame.height) }
        }
        onChanged?.invoke()
    }

    private fun tellSize(hv: AppWidgetHostView, id: Int, wPx: Int, hPx: Int) {
        if (wPx <= 0 || hPx <= 0) return
        val d = act.resources.displayMetrics.density
        val w = (wPx / d).roundToInt()
        val h = (hPx / d).roundToInt()
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                hv.updateAppWidgetSize(Bundle(), listOf(SizeF(w.toFloat(), h.toFloat())))
            } else {
                @Suppress("DEPRECATION")
                hv.updateAppWidgetSize(Bundle(), w, h, w, h)
            }
        } catch (e: Exception) { }
    }

    // ------------------------------------------------------------ touch

    /** Returns the widget frame under a screen point, if any. */
    private fun frameAt(rawX: Float, rawY: Float): Frame? {
        if (stack.parent == null) return null
        val loc = IntArray(2)
        for (i in 0 until stack.childCount) {
            val f = stack.getChildAt(i) as? Frame ?: continue
            f.getLocationOnScreen(loc)
            if (rawX >= loc[0] && rawX <= loc[0] + f.width && rawY >= loc[1] && rawY <= loc[1] + f.height) return f
        }
        return null
    }

    fun isOnWidget(rawX: Float, rawY: Float) = frameAt(rawX, rawY) != null

    private fun menu(id: Int) {
        val list = saved()
        val pos = list.indexOfFirst { it.first == id }
        if (pos < 0) return
        val label = mgr.getAppWidgetInfo(id)?.loadLabel(act.packageManager) ?: "Widget"
        val top = (prefs.getString(KEY_PLACE, "top") ?: "top") == "top"
        val items = mutableListOf("Size…")
        if (pos > 0) items.add("Move up")
        if (pos < list.size - 1) items.add("Move down")
        if (content != null) items.add(if (top) "Show widgets above the docks" else "Show widgets under the clock")
        if (mgr.getAppWidgetInfo(id)?.configure != null) items.add("Widget settings")
        items.add("Add another widget…")
        items.add("Remove")
        act.dialog().setTitle(label)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    "Size…" -> sizeDialog(id)
                    "Move up" -> { list.add(pos - 1, list.removeAt(pos)); save(list); rebuild() }
                    "Move down" -> { list.add(pos + 1, list.removeAt(pos)); save(list); rebuild() }
                    "Show widgets above the docks" -> { prefs.edit().putString(KEY_PLACE, "bottom").apply(); place() }
                    "Show widgets under the clock" -> { prefs.edit().putString(KEY_PLACE, "top").apply(); place() }
                    "Widget settings" -> configure(id, reconfigure = true)
                    "Add another widget…" -> pick()
                    "Remove" -> {
                        list.removeAt(pos); save(list)
                        try { host.deleteAppWidgetId(id) } catch (e: Exception) { }
                        rebuild()
                    }
                }
            }.show()
    }

    private fun sizeDialog(id: Int) {
        val list = saved()
        val pos = list.indexOfFirst { it.first == id }
        if (pos < 0) return
        act.dialog().setTitle("Widget size")
            .setSingleChoiceItems(SIZES.map { it.first }.toTypedArray(), list[pos].second) { d, which ->
                list[pos] = id to which
                save(list)
                rebuild()
                d.dismiss()
            }.show()
    }

    // ------------------------------------------------------------ adding

    /** Lists every widget on the phone, grouped by app, Fogtone-styled. */
    fun pick() {
        val pm = act.packageManager
        val providers = mgr.installedProviders
            .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
            .map { p ->
                val app = try { pm.getApplicationLabel(pm.getApplicationInfo(p.provider.packageName, 0)).toString() } catch (e: Exception) { p.provider.packageName }
                Triple(app, p.loadLabel(pm) ?: "Widget", p)
            }
            .sortedWith(compareBy({ if (it.third.provider.packageName.startsWith("com.ironlog") || it.third.provider.packageName.startsWith("com.rotation") || it.third.provider.packageName == act.packageName) 0 else 1 }, { it.first.lowercase() }, { it.second.lowercase() }))
        if (providers.isEmpty()) {
            act.toastText("No widgets found on this phone")
            return
        }
        val adapter = object : BaseAdapter() {
            override fun getCount() = providers.size
            override fun getItem(p: Int) = providers[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, convert: View?, parent: ViewGroup?): View {
                val (app, label, info) = providers[p]
                return LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(10), dp(20), dp(10))
                    addView(ImageView(act).apply {
                        try { setImageDrawable(pm.getApplicationIcon(info.provider.packageName)) } catch (e: Exception) { }
                    }, LinearLayout.LayoutParams(dp(36), dp(36)))
                    addView(LinearLayout(act).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(16), 0, 0, 0)
                        addView(TextView(act).apply { text = label; textSize = 16f })
                        addView(TextView(act).apply { text = app; textSize = 12f; alpha = 0.6f })
                    })
                }
            }
        }
        act.dialog().setTitle("Add a widget")
            .setAdapter(adapter) { _, which -> add(providers[which].third) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun defaultSize(info: AppWidgetProviderInfo): Int {
        val h = info.minHeight / act.resources.displayMetrics.density
        return when {
            h <= 110 -> 0
            h <= 200 -> 1
            h <= 290 -> 2
            else -> 3
        }
    }

    private fun add(info: AppWidgetProviderInfo) {
        val id = host.allocateAppWidgetId()
        pendingId = id
        pendingSize = defaultSize(info)
        val ok = try { mgr.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) } catch (e: Exception) { false }
        if (ok) {
            configure(id, reconfigure = false)
        } else {
            // Android asks you once per app: "Allow Fogtone to create widgets and access their data?"
            val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            try {
                act.startActivityForResult(i, REQ_BIND)
            } catch (e: Exception) {
                host.deleteAppWidgetId(id)
                act.toastText("This phone didn't allow the widget")
            }
        }
    }

    private fun configure(id: Int, reconfigure: Boolean) {
        val info = mgr.getAppWidgetInfo(id)
        if (info?.configure != null) {
            pendingId = id
            try {
                host.startAppWidgetConfigureActivityForResult(act, id, 0, REQ_CONFIG, null)
                if (reconfigure) pendingId = -1
                return
            } catch (e: Exception) {
                if (reconfigure) return
            }
        }
        if (!reconfigure) finishAdd(id)
    }

    private fun finishAdd(id: Int) {
        val list = saved()
        if (list.none { it.first == id }) list.add(id to pendingSize)
        save(list)
        pendingId = -1
        rebuild()
    }

    /** Called from HomeActivity.onActivityResult. Returns true if it was ours. */
    fun onResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId) ?: pendingId
        if (requestCode != REQ_BIND && requestCode != REQ_CONFIG) return false
        if (pendingId == -1 && saved().none { it.first == id }) return false
        when (requestCode) {
            REQ_BIND -> {
                if (resultCode == Activity.RESULT_OK && id != -1) configure(id, reconfigure = false)
                else if (id != -1) { host.deleteAppWidgetId(id); pendingId = -1 }
                return true
            }
            REQ_CONFIG -> {
                if (id == -1) return true
                if (resultCode == Activity.RESULT_OK || saved().any { it.first == id }) finishAdd(id)
                else { host.deleteAppWidgetId(id); pendingId = -1 }
                return true
            }
        }
        return false
    }

    /** Adds a specific widget by component, e.g. from a "Add widget" shortcut. */
    fun addByComponent(cn: ComponentName) {
        val info = mgr.installedProviders.firstOrNull { it.provider == cn } ?: return pick()
        add(info)
    }
}
