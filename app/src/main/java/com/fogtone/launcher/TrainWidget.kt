package com.fogtone.launcher

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.RemoteViews
import android.widget.Toast

/** "Train to Leeds": Book in Uber (Dewsbury → Leeds trains) or see today's train times. */
class TrainWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        for (id in ids) {
            val v = RemoteViews(context.packageName, R.layout.widget_train)
            v.setOnClickPendingIntent(R.id.w_book, pending(context, "book", 1))
            v.setOnClickPendingIntent(R.id.w_root, pending(context, "book", 2))
            mgr.updateAppWidget(id, v)
        }
    }

    private fun pending(ctx: Context, what: String, code: Int): PendingIntent =
        PendingIntent.getActivity(
            ctx, code,
            Intent(ctx, TrainLaunchActivity::class.java).putExtra("what", what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}

/** Invisible hop: Android 12+ only lets widget taps open apps through an activity. */
class TrainLaunchActivity : Activity() {
    companion object {
        const val ROUTE = "https://www.uber.com/gb/en/r/trains/dewsbury-eng-gb-to-leeds-eng-gb/"
        const val UBER = "com.ubercab"
        const val BRAVE = "com.brave.browser"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = Uri.parse(ROUTE)
        if (intent.getStringExtra("what") == "times") {
            openWeb(url)
        } else {
            // 1) Uber app opening the Dewsbury → Leeds trains page, 2) the Uber app itself, 3) the page in Brave.
            // Try the Uber app's trains pages (route first), then its trains link, before falling back.
            val tries = listOf(url, Uri.parse("https://www.uber.com/gb/en/ride/travel/trains/"), Uri.parse("uber://travel/trains"))
            val opened = tries.any { u ->
                val i = Intent(Intent.ACTION_VIEW, u).setPackage(UBER)
                i.resolveActivity(packageManager) != null && start(i)
            }
            if (!opened) {
                val app = packageManager.getLaunchIntentForPackage(UBER)
                if (app != null && start(app)) {
                    Toast.makeText(this, "Tap Services → Trains & coaches, then Dewsbury → Leeds", Toast.LENGTH_LONG).show()
                } else {
                    openWeb(url)
                }
            }
        }
        finish()
    }

    private fun openWeb(url: Uri) {
        if (!start(Intent(Intent.ACTION_VIEW, url).setPackage(BRAVE))) start(Intent(Intent.ACTION_VIEW, url))
    }

    private fun start(i: Intent): Boolean = try {
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
