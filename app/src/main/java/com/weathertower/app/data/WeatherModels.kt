package com.weathertower.app.data

enum class SkyCondition(val label: String) {
    CLEAR("맑음"),
    CLOUDY("구름"),
    RAIN("비"),
    SNOW("눈"),
}

enum class AlertSeverity {
    NONE,
    WARN,
    DANGER,
}

data class WeatherAlert(
    val id: String,
    val icon: String,
    val title: String,
    val detail: String,
    val severity: AlertSeverity,
) {
    fun badgeText(): String = if (detail.isBlank()) "$icon $title" else "$icon $title · $detail"
}

data class ModelHour(
    val label: String,
    val tempC: Double?,
    val precipMm: Double?,
    val prob: Int?,
    val wet: Boolean,
)

data class HourForecast(
    val time: String,
    val tempC: Double,
    val modelProb: Int,
    val avgProb: Int,
    val ensProb: Int?,
    val ensWet: Int,
    val ensTotal: Int,
    val wetModels: Int,
    val validModels: Int,
    val windKmh: Int,
    val windDirDeg: Int?,
    val gustKmh: Int?,
    val wc60: Int,
    val ice: Boolean,
    val precipMm: Double,
    val isDay: Boolean,
    val cloudCover: Double = 0.0,
    val weatherCodes: List<Int> = emptyList(),
    val uv: Double?,
    val pm25: Int?,
    val models: List<ModelHour>,
)

data class DayForecast(
    val date: String,
    val weekday: String,
    val weatherCode: Int,
    val lowC: Double,
    val highC: Double,
    val precipProb: Int,
    val windMaxKmh: Int,
)

data class RadarPoint(
    val dxKm: Double,
    val dyKm: Double,
    val strong: Boolean,
)

/** 실측(RainViewer) 과거 시점 컴퍼스 슬롯. minutesAgo: 60, 30, 0(현재). */
data class PastRadarSlot(
    val minutesAgo: Int,
    val timeLabel: String? = null,
    val ok: Boolean = false,
    val points: List<RadarPoint> = emptyList(),
    val echoPct: Double = 0.0,
    val nearestKm: Double? = null,
    val nearestDxKm: Double? = null,
    val nearestDyKm: Double? = null,
    val dir: String? = null,
    val strong: Boolean = false,
    val summary: String = "레이더 자료 없음",
)

/** 예보(Open-Meteo) 격자 한 점의 특정 시각 강수 값. */
data class FutureRainPoint(
    val dxKm: Double,
    val dyKm: Double,
    val precipMm: Double,
    val prob: Int,
)

/** 미래 +N시간 컴퍼스 슬롯(30km 격자 예보). */
data class FutureRainSlot(
    val hoursAhead: Int,
    val timeLabel: String? = null,
    val ok: Boolean = false,
    val points: List<FutureRainPoint> = emptyList(),
    val maxPrecipMm: Double = 0.0,
    val maxProb: Int = 0,
    val nearestKm: Double? = null,
    val nearestDxKm: Double? = null,
    val nearestDyKm: Double? = null,
    val dir: String? = null,
    val summary: String = "예보 · 불러오지 못했어요",
)

data class FutureRainForecast(
    val ok: Boolean = false,
    val slots: List<FutureRainSlot> = emptyList(),
) {
    fun slot(hoursAhead: Int): FutureRainSlot? = slots.firstOrNull { it.hoursAhead == hoursAhead }
}

data class RadarSummary(
    val ok: Boolean = false,
    val cloudPlace: String? = null,
    val echoPct: Double = 0.0,
    val nearestKm: Double? = null,
    val dir: String? = null,
    val trend: String? = null,
    val time: String? = null,
    val summary: String = "레이더 확인 불가",
    val oneLine: String = "레이더 확인 불가",
    val points: List<RadarPoint> = emptyList(),
    val nearestDxKm: Double? = null,
    val nearestDyKm: Double? = null,
    val prevEchoPct: Double? = null,
    val strong: Boolean = false,
    /** 과거 −60분 / −30분 / 현재 실측 컴퍼스 슬롯. */
    val compassPast: List<PastRadarSlot> = emptyList(),
)

data class WeatherSnapshot(
    val fetchedAtMillis: Long,
    val place: String,
    val locationKey: String,
    val lat: Double,
    val lon: Double,
    val tempC: Double,
    val feelsLike60C: Int,
    val condition: SkyCondition,
    val isDay: Boolean,
    val precipitationProbability: Int,
    val wetModels: Int,
    val modelCount: Int,
    val windSpeedKmh: Int,
    val windDirectionDegrees: Int,
    val gustMaxKmh: Int,
    val pm25: Int?,
    val pm25Grade: String?,
    val uvIndex: Double?,
    val sunrise: String,
    val sunset: String,
    val yTemp: Double?,
    val yDelta: Int?,
    val alerts: List<WeatherAlert>,
    val radar: RadarSummary,
    val hours: List<HourForecast>,
    val days: List<DayForecast>,
    val offline: Boolean = false,
    /** 30km 컴퍼스의 미래(+1/+2/+3시간) 격자 강수 예보. */
    val rainFuture: FutureRainForecast = FutureRainForecast(),
)

data class ForecastSummary(
    val tempC: Double,
    val precipitationProbability: Int,
    val modelProbability: Int,
    val definedCount: Int,
)

data class EnsemblePoint(
    val pctWet: Int,
    val wetMembers: Int,
    val totalMembers: Int,
)

data class GeoPlace(
    val name: String,
    val lat: Double,
    val lon: Double,
)

data class FavoritePlace(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
)

data class AppSettings(
    val rain3hEnabled: Boolean = true,
    val radarEnabled: Boolean = true,
    val alertsEnabled: Boolean = true,
    val briefingEnabled: Boolean = true,
    val minAgreeModels: Int = 2,
    val rainProbThreshold: Int = 35,
    val windThresholdKmh: Int = 15,
    val dndEnabled: Boolean = true,
    val dndStartMinute: Int = 23 * 60,
    val dndEndMinute: Int = 7 * 60,
    val dndAllowUrgent: Boolean = true,
    val themeMode: String = THEME_SYSTEM,
) {
    fun toThresholds(): AlertThresholds = AlertThresholds(
        windKmh = windThresholdKmh,
        rainProbThreshold = rainProbThreshold,
    )

    fun sanitized(): AppSettings = copy(
        minAgreeModels = minAgreeModels.coerceIn(1, 8),
        rainProbThreshold = rainProbThreshold.coerceIn(5, 100),
        windThresholdKmh = windThresholdKmh.coerceIn(3, 60),
        dndStartMinute = dndStartMinute.coerceIn(0, 24 * 60 - 1),
        dndEndMinute = dndEndMinute.coerceIn(0, 24 * 60 - 1),
        themeMode = if (themeMode == THEME_LIGHT || themeMode == THEME_DARK) themeMode else THEME_SYSTEM,
    )

    companion object {
        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
    }
}
