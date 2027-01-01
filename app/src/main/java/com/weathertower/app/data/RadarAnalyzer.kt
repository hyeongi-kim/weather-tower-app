package com.weathertower.app.data

import kotlin.math.asinh
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * RainViewer 원본 dBZ 타일(scheme 0) 2장 비교 기반 30km 반경 강수 구름 분석.
 * (0,0,0,140) 바닥값은 제외하고 실제 강수 반사도(a>=165 && r>=120)만 검출한다.
 *
 * 줌 레벨: RainViewer 공개 타일 API는 2027-01-01 실측 기준 z=7까지만 정상 타일을 주고,
 * z>=8 은 HTTP 200 + "Zoom Level Not Supported" 회색 글자 오류 타일(1370B, 팔레트 PNG)을 준다.
 * 그래서 z=7(약 0.97km/px)을 쓰고, 표본 간격도 1px(= 약 0.97km)로 두어 예전 z=8·2px 표본과
 * 같은 물리 해상도(약 0.97km 간격, 약 3,000 표본)를 유지한다.
 * 30km 원이 타일 경계에 걸치면 필요한 타일(최대 4장)을 이어 붙여 훑고,
 * 오류 타일이 오면 그 줌을 버리고 더 낮은 줌으로 내려가며, 모두 실패하면 "레이더 확인 불가"로 처리한다.
 */
object RadarAnalyzer {
    const val ECHO_ALPHA_MIN = 165
    const val ECHO_R_MIN = 120
    const val STRONG_R_MIN = 190
    /** 실측 최대 지원 줌. z>=8 요청은 "Zoom Level Not Supported" 오류 이미지가 온다. */
    const val RADAR_ZOOM = 7
    /** RADAR_ZOOM이 막히면 차례로 내려가 볼 줌 후보. */
    val ZOOM_CHAIN: IntArray = intArrayOf(RADAR_ZOOM, 6)
    const val TILE_SIZE = 256
    const val RADIUS_KM = 30.0
    const val ECHO_MIN_PCT = 1.5
    const val MOVE_KM_THRESHOLD = 1.2
    const val PCT_DELTA_THRESHOLD = 2.0
    /** 표본 간격(px). z=7에서 1px ≈ 0.97km. */
    const val SAMPLE_STEP = 1
    const val MAX_POINTS = 400
    const val UMBRELLA_OVERHEAD = "머리 위"
    /** 최근접 구름이 이 거리(km) 안이면 "머리 위"로 본다. */
    const val OVERHEAD_KM = 1.5
    /** "강한 구름" 기준 면적(km²). 표본 간격이 달라져도 같은 면적 기준을 쓴다. (5표본 × 0.97km² ≈ 4.7km²) */
    const val STRONG_AREA_KM2 = 4.7

    // 오류 타일 판별: 정상 반사도 타일은 비투명 픽셀이 모두 유색이고,
    // 오류 타일은 회색 글자(r==g==b, alpha 140~200)만 있으며 유색 반사도 픽셀이 0개다.
    const val ERROR_INK_ALPHA_MIN = 64
    const val ERROR_NEUTRAL_CHROMA_MAX = 8
    const val ERROR_MIN_INK_PIXELS = 500

    data class TileCoord(val x: Int, val y: Int)

    data class TileGeometry(
        val zoom: Int,
        val xtile: Int,
        val ytile: Int,
        val px: Int,
        val py: Int,
        val kmPerPx: Double,
        val radiusPx: Int,
    )

    data class TileScan(
        val pct: Double,
        val strongCount: Int,
        val nearestKm: Double?,
        /** 타일 픽셀 오프셋: 동쪽 +, 아래쪽 + */
        val vecX: Int,
        val vecY: Int,
        /** 사용자 기준 오프셋(km): 동쪽 +, 북쪽 + */
        val nearestDxKm: Double?,
        val nearestDyKm: Double?,
        val points: List<RadarPoint>,
        val totalSamples: Int,
        /** "강한 구름"으로 볼 strongCount 임계값(표본 면적에 맞춰 z=7 기준 약 5). */
        val strongMin: Int = 5,
    )

    fun geometry(lat: Double, lon: Double, zoom: Int = RADAR_ZOOM): TileGeometry {
        val n = 1 shl zoom
        val xf = (lon + 180.0) / 360.0 * n
        val latRad = Math.toRadians(lat)
        val yf = (1.0 - asinh(tan(latRad)) / Math.PI) / 2.0 * n
        val xtile = floor(xf).toInt()
        val ytile = floor(yf).toInt()
        val px = ((xf - xtile) * TILE_SIZE).toInt()
        val py = ((yf - ytile) * TILE_SIZE).toInt()
        val kmPerPx = (156543.03392 * cos(latRad) / n) / 1000.0
        val radiusPx = maxOf(3, minOf(128, Math.round(RADIUS_KM / kmPerPx).toInt()))
        return TileGeometry(zoom, xtile, ytile, px, py, kmPerPx, radiusPx)
    }

    /** 30km 반경 원(외접 정사각형 범위)이 걸치는 타일 목록. 보통 1장, 타일 경계에 가까우면 2~4장. */
    fun neededTiles(geo: TileGeometry): List<TileCoord> {
        val n = 1 shl geo.zoom
        val worldX = geo.xtile * TILE_SIZE + geo.px
        val worldY = geo.ytile * TILE_SIZE + geo.py
        val tx0 = Math.floorDiv(worldX - geo.radiusPx, TILE_SIZE)
        val tx1 = Math.floorDiv(worldX + geo.radiusPx, TILE_SIZE)
        val ty0 = Math.floorDiv(worldY - geo.radiusPx, TILE_SIZE)
        val ty1 = Math.floorDiv(worldY + geo.radiusPx, TILE_SIZE)
        val out = ArrayList<TileCoord>()
        for (ty in ty0..ty1) {
            for (tx in tx0..tx1) {
                if (tx in 0 until n && ty in 0 until n) out += TileCoord(tx, ty)
            }
        }
        return out
    }

    fun tilePath(host: String, radarPath: String, zoom: Int, xtile: Int, ytile: Int): String {
        return "$host$radarPath/$TILE_SIZE/$zoom/$xtile/$ytile/0/0_0.png"
    }

    fun tilePath(host: String, radarPath: String, geo: TileGeometry): String {
        return tilePath(host, radarPath, geo.zoom, geo.xtile, geo.ytile)
    }

    /**
     * RainViewer가 지원하지 않는 줌 요청에 HTTP 200 + PNG로 돌려주는
     * "Zoom Level Not Supported" 오류 타일인지 판별한다.
     *
     * 정상 반사도 타일(scheme 0)의 비투명 픽셀은 모두 색을 띤 반사도 색(r≠g≠b)이고,
     * 오류 타일은 회색 글자(흰 글자 + (0,0,0,140) 그림자, alpha 140~200)만 있고 유색 픽셀이 하나도 없다.
     * 비가 안 오는 빈 타일은 전부 투명이라 여기에 해당하지 않는다.
     */
    fun isErrorTile(pixels: IntArray, width: Int, height: Int): Boolean {
        val count = min(pixels.size, width * height)
        var neutralInk = 0
        var colored = 0
        for (i in 0 until count) {
            val color = pixels[i]
            val a = (color ushr 24) and 0xff
            if (a < ERROR_INK_ALPHA_MIN) continue
            val r = (color ushr 16) and 0xff
            val g = (color ushr 8) and 0xff
            val b = color and 0xff
            val chroma = max(r, max(g, b)) - min(r, min(g, b))
            if (chroma <= ERROR_NEUTRAL_CHROMA_MAX) neutralInk++ else colored++
        }
        return colored == 0 && neutralInk >= ERROR_MIN_INK_PIXELS
    }

    /** ARGB_8888 픽셀 배열(타일 1장 또는 이어 붙인 캔버스)에서 30km 반경 표본을 훑어 강수 반사도 분포·최근접 구름을 계산한다. */
    fun scanTile(
        pixels: IntArray,
        width: Int,
        height: Int,
        px: Int,
        py: Int,
        radiusPx: Int,
        kmPerPx: Double,
    ): TileScan {
        var total = 0
        var echo = 0
        var strong = 0
        var bestDistPx: Double? = null
        var bestDx = 0
        var bestDy = 0
        val points = ArrayList<RadarPoint>()
        val r2 = radiusPx.toLong() * radiusPx.toLong()

        var dy = -radiusPx
        while (dy <= radiusPx) {
            var dx = -radiusPx
            while (dx <= radiusPx) {
                val d2 = dx.toLong() * dx + dy.toLong() * dy
                if (d2 <= r2) {
                    val x = px + dx
                    val y = py + dy
                    if (x in 0 until width && y in 0 until height) {
                        val color = pixels[y * width + x]
                        val a = (color ushr 24) and 0xff
                        val r = (color ushr 16) and 0xff
                        total++
                        if (a >= ECHO_ALPHA_MIN && r >= ECHO_R_MIN) {
                            echo++
                            val isStrong = r >= STRONG_R_MIN
                            if (isStrong) strong++
                            val distPx = sqrt(d2.toDouble())
                            if (bestDistPx == null || distPx < bestDistPx) {
                                bestDistPx = distPx
                                bestDx = dx
                                bestDy = dy
                            }
                            if (points.size < MAX_POINTS) {
                                points += RadarPoint(
                                    dxKm = dx * kmPerPx,
                                    dyKm = -dy * kmPerPx,
                                    strong = isStrong,
                                )
                            }
                        }
                    }
                }
                dx += SAMPLE_STEP
            }
            dy += SAMPLE_STEP
        }

        val pct = if (total > 0) Math.round(echo * 1000.0 / total) / 10.0 else 0.0
        val nearestKm = bestDistPx?.let { Math.round(it * kmPerPx * 10.0) / 10.0 }
        val sampleAreaKm2 = (kmPerPx * SAMPLE_STEP) * (kmPerPx * SAMPLE_STEP)
        val strongMin = maxOf(1, ceil(STRONG_AREA_KM2 / sampleAreaKm2).toInt())
        return TileScan(
            pct = pct,
            strongCount = strong,
            nearestKm = nearestKm,
            vecX = bestDx,
            vecY = bestDy,
            nearestDxKm = if (bestDistPx != null) bestDx * kmPerPx else null,
            nearestDyKm = if (bestDistPx != null) -bestDy * kmPerPx else null,
            points = points,
            totalSamples = total,
            strongMin = strongMin,
        )
    }

    /**
     * 과거 시점(–60분/–30분) 스캔 결과를 컴퍼스 슬롯으로 만든다.
     * scan == null 이면 자료 없음 슬롯(ok=false).
     */
    fun makePastSlot(minutesAgo: Int, timeLabel: String?, scan: TileScan?): PastRadarSlot {
        if (scan == null) {
            return PastRadarSlot(
                minutesAgo = minutesAgo,
                timeLabel = timeLabel,
                ok = false,
                summary = "레이더 자료 없음",
            )
        }
        val nearestKm = scan.nearestKm
        val dx = scan.nearestDxKm
        val dy = scan.nearestDyKm
        val dir = if (nearestKm != null && dx != null && dy != null) directionLabel(dx, dy) else null
        val hasEcho = scan.pct >= ECHO_MIN_PCT && nearestKm != null
        val strongEnough = scan.strongCount >= scan.strongMin
        val text = when {
            !hasEcho -> "반경 30km 뚜렷한 비구름 없음"
            dir == UMBRELLA_OVERHEAD -> "머리 위 강수 구름 (범위 ${scan.pct}%)"
            dir != null -> "${dir} 약 ${nearestKm!!.roundToInt()}km 강수 구름 (범위 ${scan.pct}%)"
            else -> "주변 강수 구름 (범위 ${scan.pct}%)"
        }
        return PastRadarSlot(
            minutesAgo = minutesAgo,
            timeLabel = timeLabel,
            ok = true,
            points = scan.points,
            echoPct = scan.pct,
            nearestKm = nearestKm,
            nearestDxKm = dx,
            nearestDyKm = dy,
            dir = dir,
            strong = strongEnough,
            summary = text,
        )
    }

    /** 최근접 구름의 8방위 이름. 1.5km 이내면 "머리 위". */
    fun directionLabel(dxKm: Double, dyKm: Double): String {
        if (hypot(dxKm, dyKm) <= OVERHEAD_KM) return UMBRELLA_OVERHEAD
        val degrees = (Math.toDegrees(atan2(dxKm, dyKm)) + 360.0) % 360.0
        val names = arrayOf("북", "북동", "동", "남동", "남", "남서", "서", "북서")
        return names[((degrees / 45.0).roundToInt()) % 8]
    }

    /**
     * 2장(10분 전 vs 최신) 비교 추세 판정.
     * - forming: 이전엔 구름이 없었는데(최근접 없음) 이제 범위 ≥ 1.5%
     * - approaching: 최근접 거리가 1.2km 이상 가까워졌거나 범위가 2%p 이상 커짐
     * - receding: 최근접 거리가 1.2km 이상 멀어졌거나 범위가 2%p 이상 줄어듦
     * - steady: 그 외(유지/정체)
     * - null: 이전 자료가 없거나 현재 구름이 없음
     */
    fun decideTrend(
        curPct: Double,
        curNearestKm: Double?,
        prevPct: Double?,
        prevNearestKm: Double?,
    ): String? {
        if (prevPct == null || curNearestKm == null) return null
        if (prevNearestKm == null) {
            return if (curPct >= ECHO_MIN_PCT) "forming" else null
        }
        val diff = curNearestKm - prevNearestKm
        return when {
            diff <= -MOVE_KM_THRESHOLD || (curPct - prevPct) >= PCT_DELTA_THRESHOLD -> "approaching"
            diff >= MOVE_KM_THRESHOLD || (prevPct - curPct) >= PCT_DELTA_THRESHOLD -> "receding"
            else -> "steady"
        }
    }

    fun trendWord(trend: String?): String? = when (trend) {
        "approaching" -> "접근 중"
        "receding" -> "멀어지는 중"
        "steady" -> "정체"
        "forming" -> "발생 중"
        else -> null
    }

    fun buildSummary(
        ok: Boolean,
        cur: TileScan?,
        prev: TileScan?,
        cloudPlace: String?,
        timeLabel: String?,
    ): RadarSummary {
        if (!ok || cur == null) {
            return RadarSummary(
                ok = false,
                time = timeLabel,
                summary = "레이더 확인 불가",
                oneLine = "레이더 확인 불가",
            )
        }
        val pct = cur.pct
        val nearestKm = cur.nearestKm
        val dxKm = cur.nearestDxKm
        val dyKm = cur.nearestDyKm
        val dirLabel = if (nearestKm != null && dxKm != null && dyKm != null) {
            directionLabel(dxKm, dyKm)
        } else {
            null
        }
        val trend = decideTrend(pct, nearestKm, prev?.pct, prev?.nearestKm)
        val trendWord = trendWord(trend)
        val trendSuffix = if (trendWord != null) " · $trendWord" else ""
        val nearestRound = nearestKm?.roundToInt()
        val hasEcho = pct >= ECHO_MIN_PCT && nearestKm != null
        val strongEnough = cur.strongCount >= cur.strongMin

        val whereText = when {
            cloudPlace != null && dirLabel != null -> "${cloudPlace} 쪽(${dirLabel} ${nearestRound}km)"
            dirLabel != null -> "${dirLabel} 약 ${nearestRound}km"
            else -> "주변"
        }
        val summary = when {
            !hasEcho -> if (prev != null && prev.pct >= 2.0) {
                "주변 30km 비구름 흩어짐 (맑아짐)"
            } else {
                "주변 30km 뚜렷한 비구름 없음"
            }
            nearestKm != null && nearestKm <= 5.0 -> {
                val strongTxt = if (strongEnough) " · 강한 구름" else ""
                "${whereText} 강수 구름 (범위 ${pct}%${strongTxt}${trendSuffix})"
            }
            else -> "${whereText} 강수 구름 (범위 ${pct}%${trendSuffix})"
        }

        val oneLine = when {
            !hasEcho -> if (prev != null && prev.pct >= 2.0) "반경 30km 맑아짐" else "반경 30km 맑음"
            else -> {
                val kmTxt = when {
                    nearestKm == null -> ""
                    nearestKm < 1.0 -> "1km 미만"
                    else -> "${nearestKm.roundToInt()}km"
                }
                val base = when {
                    cloudPlace != null && dirLabel != null && dirLabel != UMBRELLA_OVERHEAD ->
                        "${cloudPlace} 쪽 ${dirLabel} ${kmTxt}"
                    dirLabel == UMBRELLA_OVERHEAD -> "머리 위 강수 구름"
                    dirLabel != null -> "${dirLabel} 방향 ${kmTxt}"
                    else -> "주변 ${kmTxt}"
                }
                if (trendWord != null) "$base · $trendWord" else base
            }
        }

        return RadarSummary(
            ok = true,
            cloudPlace = cloudPlace,
            echoPct = pct,
            nearestKm = nearestKm,
            dir = dirLabel,
            trend = trend,
            time = timeLabel,
            summary = summary,
            oneLine = oneLine,
            points = cur.points,
            nearestDxKm = dxKm,
            nearestDyKm = dyKm,
            prevEchoPct = prev?.pct,
            strong = strongEnough,
        )
    }

    /** 최근접 구름 좌표(위도, 경도). */
    fun cloudLatLon(
        lat: Double,
        lon: Double,
        nearestDxKm: Double?,
        nearestDyKm: Double?,
        nearestKm: Double?,
    ): Pair<Double, Double>? {
        if (nearestDxKm == null || nearestDyKm == null || nearestKm == null) return null
        if (nearestKm <= 0.0) return null
        val ang = atan2(nearestDxKm, nearestDyKm)
        val clat = lat + nearestKm * cos(ang) / 111.0
        val clon = lon + nearestKm * sin(ang) / (111.0 * cos(Math.toRadians(lat)))
        return clat to clon
    }
}
