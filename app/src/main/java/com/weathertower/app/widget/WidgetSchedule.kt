package com.weathertower.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.weathertower.app.MainActivity

object WidgetIntents {
    const val ACTION_REFRESH = "com.weathertower.app.action.WIDGET_REFRESH"
    const val ACTION_PERIODIC = "com.weathertower.app.action.WIDGET_PERIODIC"

    private const val REQ_OPEN = 1001
    private const val REQ_REFRESH = 1002
    private const val REQ_PERIODIC = 1003
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(context, REQ_OPEN, intent, FLAGS)
    }

    fun refresh(context: Context): PendingIntent {
        val intent = Intent(context, WeatherWidgetProvider::class.java).setAction(ACTION_REFRESH)
        return PendingIntent.getBroadcast(context, REQ_REFRESH, intent, FLAGS)
    }

    fun periodic(context: Context): PendingIntent {
        val intent = Intent(context, WeatherWidgetProvider::class.java).setAction(ACTION_PERIODIC)
        return PendingIntent.getBroadcast(context, REQ_PERIODIC, intent, FLAGS)
    }
}

object WidgetAlarm {
    const val REFRESH_INTERVAL_MS = 45 * 60 * 1000L

    fun hasWidgets(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, WeatherWidgetProvider::class.java))
        return ids.isNotEmpty()
    }

    fun schedule(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = WidgetIntents.periodic(context)
        val now = System.currentTimeMillis()
        manager.setInexactRepeating(
            AlarmManager.RTC,
            now + REFRESH_INTERVAL_MS,
            REFRESH_INTERVAL_MS,
            pendingIntent,
        )
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = WidgetIntents.periodic(context)
        manager.cancel(pendingIntent)
        pendingIntent.cancel()
    }
}
