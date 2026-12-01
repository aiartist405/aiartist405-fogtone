package com.fogtone.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.MediaStore
import android.provider.Telephony
import android.telecom.TelecomManager

class AppEntry(val label: String, val component: ComponentName) {
    val key: String = component.flattenToString()
}

/** Lists installed apps and remembers which ones are in the 8-slot dock. */
class AppRepo(private val ctx: Context, private val prefs: SharedPreferences) {

    companion object {
        const val PREFS = "fogtone"
        const val DOCK_SIZE = 8

        // Default dock mirrors the reference: browser, Pinterest, Telegram, Reddit /
        // camera, photos, messages, phone. "*x" = the phone's default app of that kind.
        private val PREFERRED = listOf(
            listOf("com.android.chrome", "*browser"),
            listOf("com.pinterest"),
            listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram"),
            listOf("com.reddit.frontpage"),
            listOf("*camera"),
            listOf("com.google.android.apps.photos", "com.sec.android.gallery3d", "com.miui.gallery", "*gallery"),
            listOf("*sms", "com.google.android.apps.messaging", "com.samsung.android.messaging"),
            listOf("*dialer", "com.google.android.dialer", "com.samsung.android.dialer")
        )
        private val FALLBACKS = listOf(
            "com.whatsapp", "com.instagram.android", "com.spotify.music",
            "com.google.android.youtube", "com.google.android.gm",
            "com.google.android.apps.maps", "com.android.vending"
        )
    }

    private val pm: PackageManager = ctx.packageManager

    fun loadApps(): List<AppEntry> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val infos = pm.queryIntentActivities(intent, 0)
        return infos
            .filter { it.activityInfo.packageName != ctx.packageName }
            .map {
                val ai = it.activityInfo
                AppEntry(it.loadLabel(pm).toString(), ComponentName(ai.packageName, ai.name))
            }
            .distinctBy { it.key }
            .sortedBy { it.label.lowercase() }
    }

    fun icon(e: AppEntry): Drawable = try {
        pm.getActivityIcon(e.component)
    } catch (ex: Exception) {
        pm.defaultActivityIcon
    }

    fun dock(apps: List<AppEntry>): Array<AppEntry?> {
        if (!prefs.getBoolean("dock_init", false) && apps.isNotEmpty()) initDock(apps)
        val byKey = apps.associateBy { it.key }
        return Array(DOCK_SIZE) { i ->
            val k = prefs.getString("dock_$i", null) ?: return@Array null
            byKey[k] ?: ComponentName.unflattenFromString(k)?.packageName?.let { p ->
                apps.firstOrNull { it.component.packageName == p }
            }
        }
    }

    fun setDock(i: Int, e: AppEntry?) {
        val ed = prefs.edit()
        if (e == null) ed.remove("dock_$i") else ed.putString("dock_$i", e.key)
        ed.apply()
    }

    fun resetDock() {
        val ed = prefs.edit()
        ed.remove("dock_init")
        for (i in 0 until DOCK_SIZE) ed.remove("dock_$i")
        ed.apply()
    }

    private fun initDock(apps: List<AppEntry>) {
        val byPkg = apps.groupBy { it.component.packageName }
        val used = HashSet<String>()
        val chosen = arrayOfNulls<AppEntry>(DOCK_SIZE)

        PREFERRED.forEachIndexed { i, candidates ->
            for (c in candidates) {
                val pkg = if (c.startsWith("*")) defaultPackage(c.substring(1)) else c
                val e = pkg?.let { byPkg[it]?.firstOrNull() }
                if (e != null && used.add(e.component.packageName)) {
                    chosen[i] = e
                    break
                }
            }
        }

        val extra = FALLBACKS.mapNotNull { byPkg[it]?.firstOrNull() }
            .filter { it.component.packageName !in used }
            .toMutableList()
        for (i in 0 until DOCK_SIZE) {
            if (chosen[i] == null && extra.isNotEmpty()) {
                val e = extra.removeAt(0)
                chosen[i] = e
                used.add(e.component.packageName)
            }
        }

        val ed = prefs.edit()
        chosen.forEachIndexed { i, e ->
            if (e != null) ed.putString("dock_$i", e.key) else ed.remove("dock_$i")
        }
        ed.putBoolean("dock_init", true).apply()
    }

    private fun defaultPackage(kind: String): String? = try {
        when (kind) {
            "browser" -> resolvePkg(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
            ) ?: resolvePkg(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER))
            "camera" -> resolvePkg(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            "gallery" -> resolvePkg(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY))
            "sms" -> Telephony.Sms.getDefaultSmsPackage(ctx)
            "dialer" -> (ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.defaultDialerPackage
            else -> null
        }
    } catch (e: Exception) {
        null
    }

    private fun resolvePkg(i: Intent): String? {
        val ri = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY) ?: return null
        val p = ri.activityInfo?.packageName ?: return null
        return if (p == "android") null else p // "android" = the "choose an app" sheet
    }
}
