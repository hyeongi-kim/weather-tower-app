package com.weathertower.app.data

import kotlin.math.roundToInt

data class AlertThresholds(
    val coldC: Double = -5.0,
    val windKmh: Int = 15,
    val blackIceTempC: Double = 1.0,
    val rainProbThreshold: Int = 35,
)

object AlertEvaluator {
    const val ID_COLD = "cold"
    const val ID_WIND = "wind"
    const val ID_BLACK_ICE = "black_ice"
    const val ID_HEAVY_RAIN = "heavy_rain"
    const val ID_HEAVY_SNOW = "heavy_snow"

    private const val DANGER_COLD_EXTRA_C = 5.0
    private const val HEAVY_RAIN_WARN = 80
    private const val HEAVY_RAIN_DANGER = 90
    private const val HEAVY_SNOW_WARN = 60
    private const val HEAVY_SNOW_DANGER = 80
    private const val NEAR_HOURS = 3
    private const val ICE_LOOKAHEAD_HOURS = 6

    fun wetSignal(hour: HourForecast, thresholds: AlertThresholds): Boolean {
        return hour.wetModels >= 2 ||
            hour.avgProb >= thresholds.rainProbThreshold ||
            hour.precipMm >= 0.1
    }

    /**
     * 기상특보·블랙아이스 배지 판정.
     * - 한파: 현재 또는 3시간 안 기온 ≤ -5°C (≤ -10°C는 위험)
     * - 강풍: 현재 또는 3시간 안 풍속 ≥ 기준(기본 15km/h, 기준의 2배면 위험)
     * - 블랙아이스: 6시간 안 기온 ≤ 1°C + 강수 신호 (≤ 0°C면 위험)
     * - 호우: 6시간 안 종합 강수확률 ≥ 80% (≥ 90%면 위험)
     * - 대설: 6시간 안 기온 ≤ 1°C + 강수확률 ≥ 60% (≥ 80%면 위험)
     */
    fun evaluate(
        hours: List<HourForecast>,
        thresholds: AlertThresholds,
        nowTempC: Double? = null,
    ): List<WeatherAlert> {
        if (hours.isEmpty()) return emptyList()
        val alerts = mutableListOf<WeatherAlert>()
        val tNow = nowTempC ?: hours.first().tempC
        val near = hours.take(NEAR_HOURS)
        val iceWindow = hours.take(ICE_LOOKAHEAD_HOURS)

        // 한파
        val coldHour = near.filter { it.tempC <= thresholds.coldC }.minByOrNull { it.tempC }
        if (tNow <= thresholds.coldC || coldHour != null) {
            val minC = minOf(tNow, coldHour?.tempC ?: tNow)
            val severity = if (minC <= thresholds.coldC - DANGER_COLD_EXTRA_C) {
                AlertSeverity.DANGER
            } else {
                AlertSeverity.WARN
            }
            alerts += WeatherAlert(
                id = ID_COLD,
                icon = "🥶",
                title = "한파",
                detail = "기온 ${minC.roundToInt()}°C",
                severity = severity,
            )
        }

        // 강풍
        val windy = near.maxByOrNull { it.windKmh }
        if (windy != null && windy.windKmh >= thresholds.windKmh) {
            val severity = if (windy.windKmh >= thresholds.windKmh * 2) {
                AlertSeverity.DANGER
            } else {
                AlertSeverity.WARN
            }
            val detail = buildString {
                append("${windy.windKmh}km/h")
                windy.gustKmh?.let { append(" · 돌풍 ${it}km/h") }
            }
            alerts += WeatherAlert(
                id = ID_WIND,
                icon = "💨",
                title = "강풍",
                detail = detail,
                severity = severity,
            )
        }

        // 블랙아이스
        val iceHour = iceWindow.firstOrNull {
            it.tempC <= thresholds.blackIceTempC && wetSignal(it, thresholds)
        }
        if (iceHour != null) {
            val severity = if (iceHour.tempC <= 0.0) AlertSeverity.DANGER else AlertSeverity.WARN
            alerts += WeatherAlert(
                id = ID_BLACK_ICE,
                icon = "🧊",
                title = "블랙아이스",
                detail = "${WeatherTime.hourOf(iceHour.time)} ${iceHour.tempC.roundToInt()}°C · 강수 ${iceHour.avgProb}%",
                severity = severity,
            )
        }

        // 호우
        val rainy = iceWindow.maxByOrNull { it.avgProb }
        if (rainy != null && rainy.avgProb >= HEAVY_RAIN_WARN && rainy.tempC > thresholds.blackIceTempC) {
            val severity = if (rainy.avgProb >= HEAVY_RAIN_DANGER) AlertSeverity.DANGER else AlertSeverity.WARN
            alerts += WeatherAlert(
                id = ID_HEAVY_RAIN,
                icon = "🌧️",
                title = "호우 주의",
                detail = "${WeatherTime.hourOf(rainy.time)} 강수 ${rainy.avgProb}%",
                severity = severity,
            )
        }

        // 대설
        val snowy = iceWindow.filter { it.tempC <= thresholds.blackIceTempC }.maxByOrNull { it.avgProb }
        if (snowy != null && snowy.avgProb >= HEAVY_SNOW_WARN) {
            val severity = if (snowy.avgProb >= HEAVY_SNOW_DANGER) AlertSeverity.DANGER else AlertSeverity.WARN
            alerts += WeatherAlert(
                id = ID_HEAVY_SNOW,
                icon = "❄️",
                title = "대설 주의",
                detail = "${WeatherTime.hourOf(snowy.time)} 눈 ${snowy.avgProb}%",
                severity = severity,
            )
        }

        val order = mapOf(
            ID_COLD to 0,
            ID_WIND to 1,
            ID_BLACK_ICE to 2,
            ID_HEAVY_RAIN to 3,
            ID_HEAVY_SNOW to 4,
        )
        return alerts.sortedWith(
            compareByDescending<WeatherAlert> { it.severity.ordinal }
                .thenBy { order[it.id] ?: 99 },
        )
    }

    fun topSeverity(alerts: List<WeatherAlert>): AlertSeverity =
        alerts.maxOfOrNull { it.severity } ?: AlertSeverity.NONE

    fun top(alerts: List<WeatherAlert>): WeatherAlert? =
        alerts.maxByOrNull { it.severity.ordinal }

    fun isUrgent(alert: WeatherAlert): Boolean =
        alert.severity == AlertSeverity.DANGER || alert.id == ID_BLACK_ICE
}
