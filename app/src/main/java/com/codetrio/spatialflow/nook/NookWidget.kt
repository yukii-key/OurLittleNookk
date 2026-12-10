package com.codetrio.spatialflow.nook

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import com.codetrio.spatialflow.R
import java.text.SimpleDateFormat
import java.util.Locale

/** Home-screen widget: days together and the countdown to the next meet-up. */
class NookWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val prefs = context.getSharedPreferences("nook", Context.MODE_PRIVATE)
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todayTime = format.parse(today())!!.time

        fun daysFromToday(key: String): Int? = runCatching {
            Math.round((format.parse(prefs.getString(key, "")!!)!!.time - todayTime) / 86_400_000.0).toInt()
        }.getOrNull()

        val together = daysFromToday("widget_since")?.let { "💞 ${(-it).coerceAtLeast(0)} days together" }
            ?: "💞 Set our anniversary"
        val days = daysFromToday("widget_meet")
        val meet = when {
            days == null || days < 0 -> "🗓 Set next meet-up"
            days == 0 -> "🗓 We meet today!! 🎉"
            days == 1 -> "🗓 1 day until we meet"
            else -> "🗓 $days days until we meet"
        }

        val views = RemoteViews(context.packageName, R.layout.nook_widget)
        views.setTextViewText(R.id.nook_widget_together, together)
        views.setTextViewText(R.id.nook_widget_meet, meet)
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            views.setOnClickPendingIntent(
                R.id.nook_widget_root,
                PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE)
            )
        }
        manager.updateAppWidget(ids, views)
    }

    companion object {
        fun save(context: Context, since: String, meet: String) {
            context.getSharedPreferences("nook", Context.MODE_PRIVATE).edit()
                .putString("widget_since", since).putString("widget_meet", meet).apply()
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, NookWidget::class.java))
            if (ids.isNotEmpty()) NookWidget().onUpdate(context, manager, ids)
        }
    }
}
