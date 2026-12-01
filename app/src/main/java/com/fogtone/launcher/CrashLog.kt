package com.fogtone.launcher

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves crash details to a file so the app can show (and copy) them next time it opens. */
object CrashLog {
    private var installed = false

    private fun file(ctx: Context) = File(ctx.filesDir, "last_crash.txt")

    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val version = try {
                    app.packageManager.getPackageInfo(app.packageName, 0).versionName
                } catch (e: Exception) {
                    "?"
                }
                val header = "Fogtone $version · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
                        "${Build.MANUFACTURER} ${Build.MODEL} · " +
                        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.UK).format(Date())
                file(app).writeText(header + "\n\n" + Log.getStackTraceString(error))
            } catch (e: Throwable) {
                // nothing more we can do
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Returns the last crash report (once), or null if there wasn't one. */
    fun take(ctx: Context): String? {
        val f = file(ctx)
        if (!f.exists()) return null
        val text = try {
            f.readText()
        } catch (e: Exception) {
            null
        }
        f.delete()
        return text
    }
}
