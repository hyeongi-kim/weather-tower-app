package com.weathertower.app.data

import java.util.Locale
import kotlin.math.roundToInt

object WeatherTextFormat {
    fun temperature(snapshot: WeatherSnapshot): String = "${snapshot.tempC.roundToInt()}°C"

    fun precipitation(snapshot: WeatherSnapshot): String =
        "비 ${snapshot.precipitationProbability}% · ${snapshot.modelCount}곳 중 ${snapshot.wetModels}곳 비"

    fun feelsLike(snapshot: WeatherSnapshot): String = "60km/h 체감 ${snapshot.feelsLike60C}°C"

    fun uv(snapshot: WeatherSnapshot): String? {
        if (!snapshot.isDay) return null
        val value = snapshot.uvIndex
        return if (value != null) "UV ${String.format(Locale.US, "%.1f", value)}" else "UV —"
    }

    fun pm25(snapshot: WeatherSnapshot): String {
        val value = snapshot.pm25
        val grade = snapshot.pm25Grade
        return if (value != null && !grade.isNullOrBlank()) {
            "PM2.5 $value $grade"
        } else {
            "PM2.5 —"
        }
    }

    fun air(snapshot: WeatherSnapshot): String {
        val pieces = mutableListOf(pm25(snapshot))
        uv(snapshot)?.let { pieces += it }
        return pieces.joinToString(" · ")
    }

    fun radarLine(snapshot: WeatherSnapshot): String = "📡 ${snapshot.radar.oneLine}"

    fun alertBadge(snapshot: WeatherSnapshot): String? = snapshot.alerts.firstOrNull()?.badgeText()

    fun alertsInline(alerts: List<WeatherAlert>): String =
        alerts.joinToString(" · ") { it.badgeText() }

    fun delta(snapshot: WeatherSnapshot): String {
        val yTemp = snapshot.yTemp
        val yDelta = snapshot.yDelta
        if (yTemp == null || yDelta == null) return "어제 대비 정보 없음"
        val sign = if (yDelta > 0) "+" else ""
        val word = when {
            yDelta > 0 -> "포근"
            yDelta < 0 -> "추움"
            else -> "비슷"
        }
        return "어제(${yTemp.roundToInt()}°C)보다 ${sign}${yDelta}°C ${word}"
    }

    fun updated(snapshot: WeatherSnapshot, nowMillis: Long, refreshing: Boolean = false): String {
        if (refreshing) return "갱신 중…"
        val label = WeatherTime.updatedLabel(snapshot.fetchedAtMillis, nowMillis)
        return if (snapshot.offline) "(오프라인) $label" else label
    }

    fun place(snapshot: WeatherSnapshot): String = "📍 ${snapshot.place}"

    /** 위젯에서 쓰는 한 줄 요약: 특보가 있으면 배지, 없으면 PM2.5. */
    fun widgetStatusLine(snapshot: WeatherSnapshot): String {
        val badge = alertBadge(snapshot)
        return badge ?: "🌿 ${pm25(snapshot)}"
    }
}
