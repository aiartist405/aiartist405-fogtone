package com.fogtone.launcher

import android.app.Activity
import android.content.pm.LauncherApps
import android.os.Bundle
import android.widget.Toast

/**
 * Android sends this screen a request when another app (Brave, Chrome, Contacts…) wants to put a
 * shortcut on the home screen, e.g. "Add to Home screen" / "Install app" for a web app.
 * We accept it straight away, so it shows up in Fogtone's app list with a gold icon.
 */
class PinShortcutActivity : Activity() {

    companion object {
        const val PREF_NEW = "pin_new"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val la = getSystemService(LAUNCHER_APPS_SERVICE) as LauncherApps
            val req = la.getPinItemRequest(intent)
            if (req != null && req.isValid && req.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
                val info = req.shortcutInfo
                if (req.accept() && info != null) {
                    val prefs = getSharedPreferences(AppRepo.PREFS, MODE_PRIVATE)
                    val set = HashSet(prefs.getStringSet(PREF_NEW, emptySet()) ?: emptySet())
                    set.add(shortcutKey(info.`package`, info.id))
                    prefs.edit().putStringSet(PREF_NEW, set).apply()
                    val name = (info.shortLabel ?: info.longLabel ?: "Shortcut").toString()
                    Toast.makeText(this, "$name added to Fogtone", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn't add that shortcut", Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}
