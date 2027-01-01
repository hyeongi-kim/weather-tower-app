package com.weathertower.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 과거~미래 통합 30km 컴퍼스용 격자.
 *
 * 현재 위치(중심) + 반경 10·20·30km × 8방위 = 25개 지점을 한 번의 Open-Meteo
 * 멀티포인트 배치 요청(comma-separated latitude / longitude)으로 조회한다.
 * 각 지점의 (dxKm, dyKm)은 동쪽 +, 북쪽 + 이다.
 */
object CompassGrid {
    val RINGS_KM: DoubleArray = doubleArrayOf(10.0, 20.0, 30.0)
    /** 북(N)=0° 부터 시계 방향 45° 간격 8방위. */
    val AZIMUTH_DEG: DoubleArray = doubleArrayOf(0.0, 45.0, 90.0, 135.0, 180.0, 225.0, 270.0, 315.0)
    private const val KM_PER_DEG_LAT = 111.0

    data class GridPoint(
        val dxKm: Double,
        val dyKm: Double,
        val lat: Double,
        val lon: Double,
    )

    /** 중심 1점 + (10/20/30km × 8방위) 24점 = 25점. 순서는 항상 같다. */
    fun points(lat: Double, lon: Double): List<GridPoint> {
        val out = ArrayList<GridPoint>(1 + RINGS_KM.size * AZIMUTH_DEG.size)
        out += GridPoint(0.0, 0.0, lat, lon)
        val cosLat = cos(Math.toRadians(lat))
        for (ring in RINGS_KM) {
            for (az in AZIMUTH_DEG) {
                val rad = Math.toRadians(az)
                val dx = ring * sin(rad)
                val dy = ring * cos(rad)
                val plat = lat + dy / KM_PER_DEG_LAT
                val plon = lon + dx / (KM_PER_DEG_LAT * cosLat)
                out += GridPoint(dx, dy, plat, plon)
            }
        }
        return out
    }
}

/**
 * Open-Meteo 멀티포인트 배치 응답(JSON 배열)을 +1/+2/+3시간 컴퍼스 슬롯으로 파싱한다.
 *
 * 응답 예: [
 *   {"latitude":37.28,"longitude":127.0,"hourly":{"time":["2027-01-02T00:00",...],
 *     "precipitation":[0.0,...],"precipitation_probability":[2,...]}}, ... (지점 수만큼)
 * ]
 *
 * - 지점 수가 격자(25점)보다 적거나 일부 지점이 비어도 받은 만큼만 사용한다.
 * - 응답이 단일 객체(위치 1개)여도 처리한다.
 * - JSON 오류·시간대 누락 시에도 예외를 밖으로 던지지 않고 ok=false 슬롯을 돌려준다.
 */
object CompassForecastParser {
    val SLOT_HOURS: List<Int> = listOf(1, 2, 3)

    /** 이 값 이상이면 "강수 있음"으로 본다(mm/시간). */
    const val WET_PRECIP_MM = 0.05
    /** 강수량이 거의 없어도 이 확률 이상이면 컴퍼스에 표시한다. */
    const val WET_PROB = 20
    /** 중심에서 이 거리(km) 안이면 "머리 위"로 표시. */
    const val OVERHEAD_KM = 1.5

    private val KST: ZoneId = ZoneId.of("Asia/Seoul")
    private val ISO_HOUR: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:00")
    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val DIRECTION_NAMES = arrayOf("북", "북동", "동", "남동", "남", "남서", "서", "북서")

    fun unavailable(): FutureRainForecast = FutureRainForecast(
        ok = false,
        slots = SLOT_HOURS.map { h ->
            FutureRainSlot(hoursAhead = h, ok = false, summary = "예보 · 불러오지 못했어요")
        },
    )

    fun parse(
        json: String,
        grid: List<CompassGrid.GridPoint>,
        nowMillis: Long,
    ): FutureRainForecast {
        val failed = unavailable()
        if (grid.isEmpty()) return failed
        val array = runCatching { toArray(json) }.getOrNull() ?: return failed
        if (array.length() == 0) return failed
        val first = array.optJSONObject(0) ?: return failed
        val firstHourly = first.optJSONObject("hourly") ?: return failed
        if (firstHourly.optJSONArray("time") == null) return failed

        val base = Instant.ofEpochMilli(nowMillis).atZone(KST).truncatedTo(ChronoUnit.HOURS)
        val built = ArrayList<FutureRainSlot>(SLOT_HOURS.size)
        for (h in SLOT_HOURS) {
            val target = base.plusHours(h.toLong())
            val targetIso = target.format(ISO_HOUR)
            val timeLabel = target.format(CLOCK)
            built += parseSlot(array, grid, h, targetIso, timeLabel)
        }
        val anyOk = built.any { it.ok }
        return FutureRainForecast(ok = anyOk, slots = built)
    }

    private fun toArray(json: String): JSONArray {
        val trimmed = json.trim()
        if (trimmed.startsWith("[")) return JSONArray(trimmed)
        return JSONArray().put(JSONObject(trimmed))
    }

    private fun parseSlot(
        array: JSONArray,
        grid: List<CompassGrid.GridPoint>,
        hoursAhead: Int,
        targetIso: String,
        timeLabel: String,
    ): FutureRainSlot {
        val n = min(array.length(), grid.size)
        val points = ArrayList<FutureRainPoint>()
        var maxMm = 0.0
        var maxProb = 0
        var rep: FutureRainPoint? = null
        var repGrid: CompassGrid.GridPoint? = null
        var anyLocation = false

        for (i in 0 until n) {
            val loc = array.optJSONObject(i) ?: continue
            val hourly = loc.optJSONObject("hourly") ?: continue
            val idx = indexOfTime(hourly.optJSONArray("time"), targetIso)
            if (idx < 0) continue
            anyLocation = true
            val mm = optDoubleOrNull(hourly.optJSONArray("precipitation"), idx) ?: 0.0
            val prob = optIntOrNull(hourly.optJSONArray("precipitation_probability"), idx) ?: 0
            if (mm > maxMm) maxMm = mm
            if (prob > maxProb) maxProb = prob
            if (mm >= WET_PRECIP_MM || prob >= WET_PROB) {
                val g = grid[i]
                val p = FutureRainPoint(dxKm = g.dxKm, dyKm = g.dyKm, precipMm = mm, prob = prob)
                points += p
                if (isBetter(p, rep)) {
                    rep = p
                    repGrid = g
                }
            }
        }
        if (!anyLocation) {
            return FutureRainSlot(
                hoursAhead = hoursAhead,
                timeLabel = timeLabel,
                ok = false,
                summary = "예보 · ${timeLabel} 자료를 찾지 못했어요",
            )
        }
        val roundedMaxMm = round1(maxMm)
        val repPoint = rep
        val repG = repGrid
        val dist = if (repPoint != null) hypot(repPoint.dxKm, repPoint.dyKm) else null
        val dir = if (repPoint != null && dist != null) directionLabel(repPoint.dxKm, repPoint.dyKm) else null
        val hasRain = maxMm >= WET_PRECIP_MM
        val summary = when {
            repPoint == null || dist == null || dir == null -> "예보 · 반경 30km 뚜렷한 강수 예보 없음"
            hasRain -> {
                val where = whereText(dir, dist)
                val probTxt = if (maxProb > 0) " / ${maxProb}%" else ""
                "예보 · ${where} 강수 ${formatMm(maxMm)}mm${probTxt}"
            }
            else -> {
                val where = whereText(dir, dist)
                "예보 · ${where} 강수확률 ${maxProb}% (강수량 적음)"
            }
        }
        return FutureRainSlot(
            hoursAhead = hoursAhead,
            timeLabel = timeLabel,
            ok = true,
            points = points,
            maxPrecipMm = roundedMaxMm,
            maxProb = maxProb,
            nearestKm = dist?.let { round1(it) },
            nearestDxKm = repG?.dxKm,
            nearestDyKm = repG?.dyKm,
            dir = dir,
            summary = summary,
        )
    }

    private fun whereText(dir: String, distKm: Double): String {
        return if (dir == RadarAnalyzer.UMBRELLA_OVERHEAD) {
            "머리 위"
        } else {
            val km = distKm.roundToInt().coerceAtLeast(1)
            "$dir ${km}km"
        }
    }

    /** 강수량이 큰 점을 대표로, 같으면 확률이 높은 점, 같으면 더 가까운 점. */
    private fun isBetter(candidate: FutureRainPoint, current: FutureRainPoint?): Boolean {
        if (current == null) return true
        if (candidate.precipMm != current.precipMm) return candidate.precipMm > current.precipMm
        if (candidate.prob != current.prob) return candidate.prob > current.prob
        val d1 = hypot(candidate.dxKm, candidate.dyKm)
        val d2 = hypot(current.dxKm, current.dyKm)
        return d1 < d2
    }

    private fun indexOfTime(times: JSONArray?, targetIso: String): Int {
        if (times == null) return -1
        for (i in 0 until times.length()) {
            if (times.optString(i) == targetIso) return i
        }
        return -1
    }

    private fun optDoubleOrNull(array: JSONArray?, index: Int): Double? {
        if (array == null || index < 0 || index >= array.length() || array.isNull(index)) return null
        val v = array.optDouble(index, Double.NaN)
        return if (v.isNaN()) null else v
    }

    private fun optIntOrNull(array: JSONArray?, index: Int): Int? {
        if (array == null || index < 0 || index >= array.length() || array.isNull(index)) return null
        val v = array.optDouble(index, Double.NaN)
        return if (v.isNaN()) null else v.roundToInt()
    }

    fun directionLabel(dxKm: Double, dyKm: Double): String {
        if (hypot(dxKm, dyKm) <= OVERHEAD_KM) return RadarAnalyzer.UMBRELLA_OVERHEAD
        val degrees = (Math.toDegrees(kotlin.math.atan2(dxKm, dyKm)) + 360.0) % 360.0
        return DIRECTION_NAMES[((degrees / 45.0).roundToInt()) % 8]
    }

    fun formatMm(mm: Double): String {
        return if (mm >= 10.0) String.format(java.util.Locale.US, "%.0f", mm)
        else String.format(java.util.Locale.US, "%.1f", mm)
    }

    private fun round1(v: Double): Double = Math.round(v * 10.0) / 10.0
}

/** 컴퍼스 하단 시간대 칩·슬라이더가 쓰는 6개 슬롯(과거 3 + 미래 3). */
data class CompassSlot(
    val id: String,
    val chipLabel: String,
    val kind: String,
    val timeLabel: String?,
    val ok: Boolean,
    val summary: String,
    val past: PastRadarSlot? = null,
    val future: FutureRainSlot? = null,
)

object CompassTimeline {
    const val KIND_PAST = "past"
    const val KIND_FUTURE = "future"
    const val PAST_60_ID = "-60"
    const val PAST_30_ID = "-30"
    const val NOW_ID = "0"
    const val FUTURE_1_ID = "+1"
    const val FUTURE_2_ID = "+2"
    const val FUTURE_3_ID = "+3"

    private val PAST_DEFS = listOf(
        Triple(60, PAST_60_ID, "−1h"),
        Triple(30, PAST_30_ID, "−30m"),
        Triple(0, NOW_ID, "지금"),
    )
    private val FUTURE_DEFS = listOf(
        Triple(1, FUTURE_1_ID, "+1h"),
        Triple(2, FUTURE_2_ID, "+2h"),
        Triple(3, FUTURE_3_ID, "+3h"),
    )

    /** 항상 6개: [−1h, −30m, 지금, +1h, +2h, +3h]. 기본 선택은 index 2(지금). */
    const val DEFAULT_INDEX = 2

    fun build(radar: RadarSummary, future: FutureRainForecast): List<CompassSlot> {
        val out = ArrayList<CompassSlot>(PAST_DEFS.size + FUTURE_DEFS.size)
        for ((minutes, id, chip) in PAST_DEFS) {
            val slot = pastSlotFor(radar, minutes)
            out += CompassSlot(
                id = id,
                chipLabel = chip,
                kind = KIND_PAST,
                timeLabel = slot.timeLabel,
                ok = slot.ok,
                summary = if (slot.ok) "실측 · ${slot.summary}" else "실측 · ${slot.summary}",
                past = slot,
            )
        }
        for ((hours, id, chip) in FUTURE_DEFS) {
            val slot = future.slot(hours) ?: FutureRainSlot(
                hoursAhead = hours,
                ok = false,
                summary = "예보 · 불러오지 못했어요",
            )
            out += CompassSlot(
                id = id,
                chipLabel = chip,
                kind = KIND_FUTURE,
                timeLabel = slot.timeLabel,
                ok = slot.ok,
                summary = slot.summary,
                future = slot,
            )
        }
        return out
    }

    private fun pastSlotFor(radar: RadarSummary, minutesAgo: Int): PastRadarSlot {
        radar.compassPast.firstOrNull { it.minutesAgo == minutesAgo }?.let { return it }
        if (minutesAgo == 0) {
            // 과거 슬롯이 없는 옛 캐시/요약만 있을 때는 현재 요약으로 '지금'을 채운다.
            return if (radar.ok) {
                PastRadarSlot(
                    minutesAgo = 0,
                    timeLabel = radar.time,
                    ok = true,
                    points = radar.points,
                    echoPct = radar.echoPct,
                    nearestKm = radar.nearestKm,
                    nearestDxKm = radar.nearestDxKm,
                    nearestDyKm = radar.nearestDyKm,
                    dir = radar.dir,
                    strong = radar.strong,
                    summary = radar.summary,
                )
            } else {
                PastRadarSlot(minutesAgo = 0, timeLabel = radar.time, ok = false, summary = "레이더 확인 불가")
            }
        }
        return PastRadarSlot(minutesAgo = minutesAgo, ok = false, summary = "과거 레이더 자료 없음")
    }
}
