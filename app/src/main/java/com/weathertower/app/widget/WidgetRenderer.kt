package com.weathertower.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.weathertower.app.R
import com.weathertower.app.data.AlertSeverity
import com.weathertower.app.data.FavoriteStore
import com.weathertower.app.data.WeatherCache
import com.weathertower.app.data.WeatherCalculator
import com.weathertower.app.data.WeatherSnapshot
import com.weathertower.app.data.WeatherTextFormat
import com.weathertower.app.data.WeatherTime

object WidgetRenderer {
    private const val COLOR_UPDATED_NORMAL = 0xCCFFFFFF.toInt()
    private const val COLOR_UPDATED_FADED = 0x80FFFFFF.toInt()
    private const val COLOR_BADGE_WARN = 0xFFFFE08A.toInt()
    private const val COLOR_BADGE_DANGER = 0xFFFFB4C0.toInt()

    fun hasWidgets(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        return manager.getAppWidgetIds(ComponentName(context, WeatherWidgetProvider::class.java)).isNotEmpty()
    }

    private fun selectedKey(context: Context): String {
        val favorites = FavoriteStore.load(context)
        return FavoriteStore.targetFor(favorites, FavoriteStore.loadSelectedKey(context)).key
    }

    fun updateFromCache(context: Context) {
        val snapshot = WeatherCache.load(context, selectedKey(context))
        updateAll(context, snapshot, refreshing = false)
    }

    fun updateAllSelected(context: Context) {
        updateFromCache(context)
    }

    fun showRefreshing(context: Context) {
        val cached = WeatherCache.load(context, selectedKey(context))
        updateAll(context, cached, refreshing = true)
    }

    fun updateAll(context: Context, snapshot: WeatherSnapshot?, refreshing: Boolean) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, WeatherWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val views = buildViews(context, snapshot, refreshing)
        for (id in ids) {
            manager.updateAppWidget(id, views)
        }
    }

    fun buildViews(context: Context, snapshot: WeatherSnapshot?, refreshing: Boolean): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_weather)
        views.setOnClickPendingIntent(R.id.widget_root, WidgetIntents.openApp(context))
        views.setOnClickPendingIntent(R.id.btn_refresh, WidgetIntents.refresh(context))

        if (snapshot == null) {
            val error = if (refreshing) null else WeatherCache.loadError(context, selectedKey(context))
            views.setTextViewText(R.id.tv_place, "📍 수원")
            views.setTextViewText(R.id.tv_condition, if (error != null) "⚠️" else "🌤️")
            views.setTextViewText(R.id.tv_temp, "—°C")
            views.setTextViewText(
                R.id.tv_precip,
                if (error != null) "날씨를 불러오지 못했어요" else "날씨 불러오는 중…",
            )
            views.setTextViewText(R.id.tv_feels, if (error != null) "↻를 눌러 다시 시도" else "잠시만 기다려 주세요")
            views.setTextViewText(R.id.tv_radar, "📡 레이더 확인 대기")
            views.setViewVisibility(R.id.tv_badge, View.GONE)
            views.setTextViewText(R.id.tv_air, "PM2.5 —")
            views.setTextViewText(
                R.id.tv_updated,
                if (refreshing) "불러오는 중…" else if (error != null) "갱신 실패" else "준비 중",
            )
            views.setTextColor(R.id.tv_updated, COLOR_UPDATED_FADED)
            return views
        }

        val now = System.currentTimeMillis()
        views.setTextViewText(R.id.tv_place, WeatherTextFormat.place(snapshot))
        views.setTextViewText(
            R.id.tv_condition,
            WeatherCalculator.skyEmoji(snapshot.condition, snapshot.isDay),
        )
        views.setTextViewText(R.id.tv_temp, WeatherTextFormat.temperature(snapshot))
        views.setTextViewText(R.id.tv_precip, WeatherTextFormat.precipitation(snapshot))
        views.setTextViewText(
            R.id.tv_feels,
            WeatherTextFormat.feelsLike(snapshot) + if (snapshot.isDay) "" else " · 밤",
        )
        val radarLine = WeatherTextFormat.radarLine(snapshot)
        views.setTextViewText(R.id.tv_radar, radarLine)
        views.setTextViewTextSize(
            R.id.tv_radar,
            TypedValue.COMPLEX_UNIT_SP,
            if (radarLine.length > 30) 8.4f else 9.4f,
        )
        val badge = WeatherTextFormat.alertBadge(snapshot)
        if (badge != null) {
            views.setViewVisibility(R.id.tv_badge, View.VISIBLE)
            views.setTextViewText(R.id.tv_badge, badge)
            val top = snapshot.alerts.first()
            views.setTextColor(
                R.id.tv_badge,
                if (top.severity == AlertSeverity.DANGER) COLOR_BADGE_DANGER else COLOR_BADGE_WARN,
            )
            views.setTextViewTextSize(
                R.id.tv_badge,
                TypedValue.COMPLEX_UNIT_SP,
                if (badge.length > 18) 8.2f else 9.2f,
            )
        } else {
            views.setViewVisibility(R.id.tv_badge, View.GONE)
        }
        views.setTextViewText(R.id.tv_air, "🌿 ${WeatherTextFormat.pm25(snapshot)}")
        views.setTextViewText(R.id.tv_updated, WeatherTextFormat.updated(snapshot, now, refreshing))
        val faded = refreshing || snapshot.offline || WeatherTime.isStale(snapshot.fetchedAtMillis, now)
        views.setTextColor(
            R.id.tv_updated,
            if (faded) COLOR_UPDATED_FADED else COLOR_UPDATED_NORMAL,
        )
        return views
    }
}
