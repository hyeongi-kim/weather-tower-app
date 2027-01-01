package com.weathertower.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

data class DayAdvice(
    val icon: String,
    val note: String,
    val level: String,
    val label: String,
)

object WeatherCalculator {
    const val RIDING_SPEED_KMH = 60.0

    /**
     * 60km/h 라이딩 체감온도.
     * 기온이 10°C 이하일 때 표준 체감온도식을 쓰고, 그보다 따뜻하면 기온을 그대로 쓴다.
     */
    fun windChill60(tempC: Double): Int {
        if (tempC > 10.0) return tempC.roundToInt()
        val v = RIDING_SPEED_KMH
        val vPow = v.pow(0.16)
        val value = 13.12 + 0.6215 * tempC - 11.37 * vPow + 0.3965 * tempC * vPow
        return value.roundToInt()
    }

    fun pm25Grade(value: Int): String = when {
        value <= 15 -> "좋음"
        value <= 35 -> "보통"
        value <= 75 -> "나쁨"
        else -> "매우나쁨"
    }

    fun uvWord(value: Double): String = when {
        value < 3.0 -> "낮음"
        value < 6.0 -> "보통"
        value < 8.0 -> "높음"
        value < 11.0 -> "매우 높음"
        else -> "위험"
    }

    /** 풍향은 0°와 360°가 같으므로 각도를 단위원에 올려 원형 평균을 낸다. */
    fun circularMeanDegrees(degrees: List<Double>): Int {
        if (degrees.isEmpty()) return 0
        var sinSum = 0.0
        var cosSum = 0.0
        for (degree in degrees) {
            val rad = Math.toRadians(degree)
            sinSum += sin(rad)
            cosSum += cos(rad)
        }
        if (abs(sinSum) < 1e-9 && abs(cosSum) < 1e-9) return 0
        val mean = Math.toDegrees(atan2(sinSum, cosSum))
        return ((mean % 360.0 + 360.0) % 360.0).roundToInt() % 360
    }

    /** 가중치를 반영한 원형 평균(도). 값이 없으면 null. */
    fun weightedCircularMeanDegrees(degrees: List<Pair<Double, Double>>): Int? {
        if (degrees.isEmpty()) return null
        var sinSum = 0.0
        var cosSum = 0.0
        for ((degree, weight) in degrees) {
            val rad = Math.toRadians(degree)
            sinSum += sin(rad) * weight
            cosSum += cos(rad) * weight
        }
        if (abs(sinSum) < 1e-9 && abs(cosSum) < 1e-9) return null
        val mean = Math.toDegrees(atan2(sinSum, cosSum))
        return ((mean % 360.0 + 360.0) % 360.0).roundToInt() % 360
    }

    fun directionLabel(degrees: Int): String {
        val labels = arrayOf(
            "북", "북북동", "북동", "동북동",
            "동", "동남동", "남동", "남남동",
            "남", "남남서", "남서", "서남서",
            "서", "서북서", "북서", "북북서",
        )
        val normalized = ((degrees % 360) + 360) % 360
        val index = ((normalized / 22.5).roundToInt()) % 16
        return labels[index]
    }

    /** 8방위(북·북동·동·남동·남·남서·서·북서). */
    fun direction8(degrees: Int): String {
        val labels = arrayOf("북", "북동", "동", "남동", "남", "남서", "서", "북서")
        val normalized = ((degrees % 360) + 360) % 360
        return labels[((normalized / 45.0).roundToInt()) % 8]
    }

    fun skyCondition(
        tempC: Double,
        wetModels: Int,
        averagePrecipitationProbability: Double,
        averageCloudCover: Double,
        weatherCodes: List<Int>,
    ): SkyCondition {
        val rainCodes = weatherCodes.count { it in 51..67 || it in 80..82 || it in 95..99 }
        val snowCodes = weatherCodes.count { it in 71..77 || it in 85..86 }
        val wetSignal = wetModels >= 2 || averagePrecipitationProbability >= 50.0 ||
            rainCodes >= 2 || snowCodes >= 2
        if (wetSignal) {
            val frozen = tempC <= 0.5
            return if (frozen || (snowCodes > rainCodes && snowCodes > 0)) {
                SkyCondition.SNOW
            } else {
                SkyCondition.RAIN
            }
        }
        if (averageCloudCover >= 55.0 || weatherCodes.any { it in 2..3 || it in 45..48 }) {
            return SkyCondition.CLOUDY
        }
        return SkyCondition.CLEAR
    }

    fun skyEmoji(condition: SkyCondition, isDay: Boolean): String = when (condition) {
        SkyCondition.CLEAR -> if (isDay) "☀️" else "🌙"
        SkyCondition.CLOUDY -> if (isDay) "⛅" else "☁️"
        SkyCondition.RAIN -> "🌧️"
        SkyCondition.SNOW -> "🌨️"
    }

    fun weatherCodeEmoji(code: Int): String = when (code) {
        0 -> "☀️"
        1 -> "🌤️"
        2 -> "⛅"
        3 -> "☁️"
        45, 48 -> "🌫️"
        in 51..57 -> "🌦️"
        in 61..67 -> "🌧️"
        in 71..77 -> "🌨️"
        in 80..82 -> "🌦️"
        85, 86 -> "🌨️"
        in 95..99 -> "⛈️"
        else -> "⛅"
    }

    fun dayAdvice(day: DayForecast): DayAdvice {
        val code = day.weatherCode
        val p = day.precipProb
        val snow = code in 71..77 || code == 85 || code == 86
        val rain = code in 51..67 || code in 80..82 || code in 95..99
        return when {
            snow -> DayAdvice("🌨️", "눈 예보 ${p}% · 결빙 주의", "bad", "눈")
            rain -> DayAdvice(
                "🌧️",
                "비 예보 ${p}% · 우산·미끄럼 주의",
                if (day.lowC <= 0) "bad" else "warn",
                "비",
            )
            day.lowC <= -8.0 -> DayAdvice("🥶", "한파 · 방한용품 필수", "bad", "한파")
            day.lowC <= 0.0 -> DayAdvice(
                weatherCodeEmoji(code),
                if (code == 0 || code == 1) "맑음 · 새벽 결빙 체크" else "구름 많음 · 새벽 결빙 주의",
                "warn",
                "주의",
            )
            else -> DayAdvice(
                weatherCodeEmoji(code),
                if (code == 0 || code == 1) "맑음 · 무난" else "구름 많음 · 무난",
                "ok",
                "무난",
            )
        }
    }
}

object WeatherTime {
    private val KST: ZoneId = ZoneId.of("Asia/Seoul")
    private val CUTOFF_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:00")
    private val CLOCK_FORMAT = DateTimeFormatter.ofPattern("HH:mm")
    private val MONTH_DAY_CLOCK_FORMAT = DateTimeFormatter.ofPattern("M/d HH:mm")
    private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val BUCKET_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHH")
    const val STALE_AFTER_MS = 2 * 60 * 60 * 1000L
    private val WEEKDAYS = arrayOf("월", "화", "수", "목", "금", "토", "일")

    fun cutoffHour(nowMillis: Long): String {
        return Instant.ofEpochMilli(nowMillis)
            .atZone(KST)
            .truncatedTo(ChronoUnit.HOURS)
            .format(CUTOFF_FORMAT)
    }

    fun isDaytimeFallback(nowMillis: Long): Boolean {
        val hour = Instant.ofEpochMilli(nowMillis).atZone(KST).hour
        return hour in 6..18
    }

    fun kstHour(nowMillis: Long): Int = Instant.ofEpochMilli(nowMillis).atZone(KST).hour

    fun minuteOfDay(nowMillis: Long): Int {
        val t = Instant.ofEpochMilli(nowMillis).atZone(KST)
        return t.hour * 60 + t.minute
    }

    fun kstDate(nowMillis: Long): String =
        Instant.ofEpochMilli(nowMillis).atZone(KST).format(DATE_FORMAT)

    fun hourBucket(nowMillis: Long): String =
        Instant.ofEpochMilli(nowMillis).atZone(KST).format(BUCKET_FORMAT)

    fun clockLabel(nowMillis: Long): String =
        Instant.ofEpochMilli(nowMillis).atZone(KST).format(CLOCK_FORMAT)

    fun updatedLabel(fetchedAtMillis: Long, nowMillis: Long): String {
        val fetched = Instant.ofEpochMilli(fetchedAtMillis).atZone(KST)
        val now = Instant.ofEpochMilli(nowMillis).atZone(KST)
        val formatter = if (fetched.toLocalDate() == now.toLocalDate()) {
            CLOCK_FORMAT
        } else {
            MONTH_DAY_CLOCK_FORMAT
        }
        return "${fetched.format(formatter)} 기준"
    }

    fun isStale(fetchedAtMillis: Long, nowMillis: Long, staleAfterMs: Long = STALE_AFTER_MS): Boolean {
        return nowMillis - fetchedAtMillis > staleAfterMs
    }

    /** "2026-12-23T23:00" -> "23시" */
    fun hourOf(isoTime: String): String {
        val hour = isoTime.substring(11, 13).toIntOrNull() ?: return ""
        return "${hour}시"
    }

    /** "2026-12-23T23:00" -> "12/23 23시" */
    fun shortDateTime(isoTime: String): String {
        if (isoTime.length < 13) return isoTime
        val month = isoTime.substring(5, 7).toIntOrNull() ?: return isoTime
        val day = isoTime.substring(8, 10).toIntOrNull() ?: return isoTime
        val hour = isoTime.substring(11, 13).toIntOrNull() ?: return isoTime
        return "$month/$day ${hour}시"
    }

    fun dateOf(isoTime: String): String = if (isoTime.length >= 10) isoTime.substring(0, 10) else isoTime

    fun tomorrowDate(nowMillis: Long): String {
        return Instant.ofEpochMilli(nowMillis).atZone(KST).toLocalDate().plusDays(1).format(DATE_FORMAT)
    }

    fun weekdayOf(dateStr: String): String {
        return runCatching {
            val date = LocalDate.parse(dateStr)
            WEEKDAYS[date.dayOfWeek.value - 1]
        }.getOrDefault("")
    }

    fun cutoffPlusHours(cutoffHour: String, hours: Int): String {
        return runCatching {
            LocalDateTime.parse(cutoffHour).plusHours(hours.toLong()).format(CUTOFF_FORMAT)
        }.getOrDefault(cutoffHour)
    }

    fun previousDaySameHour(cutoffHour: String): String {
        return runCatching {
            LocalDateTime.parse(cutoffHour).minusDays(1).format(CUTOFF_FORMAT)
        }.getOrDefault(cutoffHour)
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val normalized = ((minuteOfDay % 1440) + 1440) % 1440
        return String.format(java.util.Locale.US, "%02d:%02d", normalized / 60, normalized % 60)
    }
}
