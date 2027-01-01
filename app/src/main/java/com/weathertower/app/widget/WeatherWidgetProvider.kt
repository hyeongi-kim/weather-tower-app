package com.weathertower.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.weathertower.app.data.WeatherRefresher

class WeatherWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val appContext = context.applicationContext
        WidgetAlarm.schedule(appContext)
        WidgetRenderer.updateFromCache(appContext)
        triggerRefresh(appContext, manual = false)
    }

    override fun onEnabled(context: Context) {
        val appContext = context.applicationContext
        WidgetAlarm.schedule(appContext)
        WidgetRenderer.updateFromCache(appContext)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetAlarm.cancel(context.applicationContext)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        when (intent.action) {
            AppWidgetManager.ACTION_APPWIDGET_UPDATE -> {
                WidgetAlarm.schedule(appContext)
                WidgetRenderer.updateFromCache(appContext)
                triggerRefresh(appContext, manual = false)
            }

            WidgetIntents.ACTION_REFRESH -> {
                if (!WidgetAlarm.hasWidgets(appContext)) return
                WidgetAlarm.schedule(appContext)
                triggerRefresh(appContext, manual = true)
            }

            WidgetIntents.ACTION_PERIODIC -> {
                if (!WidgetAlarm.hasWidgets(appContext)) {
                    WidgetAlarm.cancel(appContext)
                    return
                }
                triggerRefresh(appContext, manual = false)
            }

            else -> super.onReceive(context, intent)
        }
    }

    private fun triggerRefresh(context: Context, manual: Boolean) {
        val pendingResult = goAsync()
        val accepted = WeatherRefresher.refresh(context, manual) {
            pendingResult.finish()
        }
        if (!accepted) pendingResult.finish()
    }
}
