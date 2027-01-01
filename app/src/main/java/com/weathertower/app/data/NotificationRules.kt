package com.weathertower.app.data

import org.json.JSONObject
import java.util.Locale

enum class NotificationKind(val channelId: String, val notificationId: Int) {
    WEATHER_ALERT("urgent", 2001),
    RADAR("urgent", 2002),
    RAIN_3H("rain3h", 2003),
    BRIEFING("daily", 2004),
}

data class PendingAlert(
    val kind: NotificationKind,
    val key: String,
    val title: String,
    val body: String,
    val urgent: Boolean,
)

object DndWindow {
    /** 자정을 넘어가는 구간(예: 23:00~07:00)도 처리한다. start == end면 방해금지 없음. */
    fun isActive(nowMinuteOfDay: Int, startMinute: Int, endMinute: Int): Boolean {
        val now = ((nowMinuteOfDay % 1440) + 1440) % 1440
        val start = ((startMinute % 1440) + 1440) % 1440
        val end = ((endMinute % 1440) + 1440) % 1440
        if (start == end) return false
        return if (start < end) {
            now in start until end
        } else {
            now >= start || now < end
        }
    }
}

/** 동일 현상·시간대·지역 중복 알림 억제용 기록(key -> 마지막 발송 시각). */
class AlertHistory(entries: Map<String, Long> = emptyMap()) {
    private val entries = HashMap<String, Long>(entries)

    fun isBlocked(key: String, nowMillis: Long, windowMs: Long = DEFAULT_WINDOW_MS): Boolean {
        val sentAt = entries[key] ?: return false
        return nowMillis - sentAt < windowMs
    }

    fun mark(key: String, nowMillis: Long) {
        entries[key] = nowMillis
    }

    fun prune(nowMillis: Long, windowMs: Long = PRUNE_WINDOW_MS) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val e = iterator.next()
            if (nowMillis - e.value > windowMs) iterator.remove()
        }
    }

    fun size(): Int = entries.size

    fun toJson(): String {
        val obj = JSONObject()
        for ((key, value) in entries) obj.put(key, value)
        return obj.toString()
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 24 * 60 * 60 * 1000L
        const val PRUNE_WINDOW_MS = 48 * 60 * 60 * 1000L

        fun fromJson(raw: String?): AlertHistory {
            if (raw.isNullOrBlank()) return AlertHistory()
            return runCatching {
                val obj = JSONObject(raw)
                val map = HashMap<String, Long>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = obj.optLong(key, -1L)
                    if (value > 0L) map[key] = value
                }
                AlertHistory(map)
            }.getOrDefault(AlertHistory())
        }
    }
}

object NotificationRules {
    const val BRIEFING_START_HOUR = 21
    const val BRIEFING_END_HOUR = 23 // 21:00~23:59 사이에 한 번

    fun locationKey(lat: Double, lon: Double): String =
        String.format(Locale.US, "%.2f,%.2f", lat, lon)

    /**
     * 현재 스냅샷에서 보낼 알림 후보(중복·방해금지 필터 전)를 만든다.
     * 1) 기상특보·블랙아이스 2) 레이더 접근·발생 3) 3시간 비·눈 4) 매일 21시 내일 브리핑
     */
    fun buildCandidates(
        snapshot: WeatherSnapshot,
        settings: AppSettings,
        nowMillis: Long,
    ): List<PendingAlert> {
        val out = ArrayList<PendingAlert>()
        val locKey = locationKey(snapshot.lat, snapshot.lon)
        val thresholds = settings.toThresholds()

        // 1) 기상특보·블랙아이스
        if (settings.alertsEnabled) {
            val alerts = AlertEvaluator.evaluate(snapshot.hours, thresholds, snapshot.tempC)
            if (alerts.isNotEmpty()) {
                val top = alerts.first()
                val keyParts = alerts.joinToString("+") { alert ->
                    if (alert.id == AlertEvaluator.ID_BLACK_ICE) {
                        "${alert.id}.${alert.severity.name}.${WeatherTime.hourBucket(nowMillis)}"
                    } else {
                        "${alert.id}.${alert.severity.name}.${WeatherTime.kstDate(nowMillis)}"
                    }
                }
                out += PendingAlert(
                    kind = NotificationKind.WEATHER_ALERT,
                    key = "alert|$locKey|$keyParts",
                    title = top.badgeText(),
                    body = alerts.joinToString(" · ") { it.badgeText() } + " — 안전에 유의하세요.",
                    urgent = alerts.any { AlertEvaluator.isUrgent(it) },
                )
            }
        }

        // 2) 레이더 접근·발생
        if (settings.radarEnabled) {
            val radar = snapshot.radar
            if (radar.ok && radar.echoPct >= RadarAnalyzer.ECHO_MIN_PCT &&
                (radar.trend == "approaching" || radar.trend == "forming")
            ) {
                val title = if (radar.trend == "approaching") "📡 비구름 접근 중" else "📡 비구름 새로 발생"
                val timePart = radar.time?.let { " · ${it} 촬영" } ?: ""
                out += PendingAlert(
                    kind = NotificationKind.RADAR,
                    key = "radar|$locKey|${radar.trend}|${WeatherTime.hourBucket(nowMillis)}",
                    title = title,
                    body = "${radar.oneLine} · 범위 ${radar.echoPct}%${timePart}",
                    urgent = false,
                )
            }
        }

        // 3) 3시간 안 비·눈
        if (settings.rain3hEnabled) {
            val cutoff = WeatherTime.cutoffHour(nowMillis)
            val end = WeatherTime.cutoffPlusHours(cutoff, 3)
            val targets = snapshot.hours.filter { it.time >= cutoff && it.time <= end }
            val hit = targets.firstOrNull { hour ->
                hour.validModels >= 2 && (
                    hour.wetModels >= settings.minAgreeModels ||
                        hour.avgProb >= settings.rainProbThreshold
                    )
            }
            if (hit != null) {
                val wetNames = hit.models.filter { it.wet }.map { it.label }
                val namesTxt = if (wetNames.isNotEmpty()) "(${wetNames.joinToString("·")})" else ""
                val mmTxt = String.format(Locale.US, "%.1f", hit.precipMm)
                val iceTxt = if (hit.tempC <= 1.0) " · 🧊 결빙 주의" else ""
                out += PendingAlert(
                    kind = NotificationKind.RAIN_3H,
                    key = "rain3h|$locKey|${hit.time}|${hit.wetModels}",
                    title = "🌧️ 3시간 안 비·눈",
                    body = "${WeatherTime.hourOf(hit.time)} · ${hit.wetModels}/${hit.validModels}곳${namesTxt} · " +
                        "종합 ${hit.avgProb}% · 예상 ${mmTxt}mm${iceTxt}",
                    urgent = false,
                )
            }
        }

        // 4) 매일 21시 내일 브리핑
        if (settings.briefingEnabled) {
            val hour = WeatherTime.kstHour(nowMillis)
            if (hour in BRIEFING_START_HOUR..BRIEFING_END_HOUR) {
                val tomorrow = WeatherTime.tomorrowDate(nowMillis)
                val rows = snapshot.hours.filter { WeatherTime.dateOf(it.time) == tomorrow }
                if (rows.isNotEmpty()) {
                    val minT = rows.minOf { it.tempC }
                    val maxT = rows.maxOf { it.tempC }
                    val maxProb = rows.maxOf { it.avgProb }
                    val maxWet = rows.maxOf { it.wetModels }
                    val iceRisk = rows.any { it.ice } || (minT <= 0.0 && maxProb >= 35)
                    val clothing = when {
                        minT <= -5.0 -> "🥶 롱패딩·열선장갑·바라클라바 필수"
                        minT <= 0.0 -> "🧥 패딩·장갑 챙기기"
                        minT <= 8.0 -> "🧥 코트·경량패딩"
                        else -> "👕 가벼운 외투"
                    }
                    val precip = when {
                        maxProb >= 60 -> "☔ 우산 필수"
                        maxProb >= 40 -> "☂️ 우산 챙기기"
                        else -> "비 걱정 적음"
                    }
                    val weekday = WeatherTime.weekdayOf(tomorrow)
                    val iceTxt = if (iceRisk) " · 🧊 결빙 주의" else ""
                    out += PendingAlert(
                        kind = NotificationKind.BRIEFING,
                        key = "briefing|$locKey|$tomorrow",
                        title = "🛵 내일 날씨 브리핑",
                        body = "내일($weekday) 최저 ${minT.toInt()}°C · 최고 ${maxT.toInt()}°C · " +
                            "비·눈 최대 ${maxProb}% (8곳 중 ${maxWet}곳) · $clothing · $precip${iceTxt}",
                        urgent = false,
                    )
                }
            }
        }
        return out
    }

    /** 방해금지 시간 필터. 긴급(블랙아이스·위험 특보)은 설정에 따라 예외 허용. */
    fun filterByDnd(
        candidates: List<PendingAlert>,
        settings: AppSettings,
        nowMinuteOfDay: Int,
    ): List<PendingAlert> {
        if (!settings.dndEnabled) return candidates
        if (!DndWindow.isActive(nowMinuteOfDay, settings.dndStartMinute, settings.dndEndMinute)) {
            return candidates
        }
        return if (settings.dndAllowUrgent) {
            candidates.filter { it.urgent }
        } else {
            emptyList()
        }
    }

    /** 방해금지 + 중복 억제를 통과해 실제로 보낼 알림 목록. */
    fun selectDeliverable(
        candidates: List<PendingAlert>,
        history: AlertHistory,
        settings: AppSettings,
        nowMinuteOfDay: Int,
        nowMillis: Long,
    ): List<PendingAlert> {
        return filterByDnd(candidates, settings, nowMinuteOfDay)
            .filter { !history.isBlocked(it.key, nowMillis) }
    }
}
