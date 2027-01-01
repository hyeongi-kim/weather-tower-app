package com.weathertower.app.data

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.tan

/** RainViewer 레이더 지도 프레임 한 장(10분 간격). */
data class RadarFrame(
    val timeEpochSec: Long,
    val path: String,
    val forecast: Boolean,
)

data class RadarMapMeta(
    val host: String,
    val frames: List<RadarFrame>,
    val generatedEpochSec: Long = 0L,
)

/**
 * 움직이는 레이더 지도용 데이터:
 * - RainViewer `weather-maps.json` → 최근 2시간(past 12장) + nowcast 예측 프레임
 * - 타일 URL(레이더 표시용 컬러, 다크 베이스 지도/지명 라벨)
 */
object RadarMapParser {
    /** past 프레임 간격은 10분 → 12장이면 최근 2시간. */
    const val MAX_PAST_FRAMES = 12
    const val MAX_NOWCAST_FRAMES = 4
    const val RADAR_COLOR_SCHEME = 2

    private val KST: ZoneId = ZoneId.of("Asia/Seoul")
    private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

    private const val ESRI_BASE =
        "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile"
    private const val ESRI_REFERENCE =
        "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Reference/MapServer/tile"

    fun parseWeatherMaps(
        json: String,
        maxPast: Int = MAX_PAST_FRAMES,
        maxNowcast: Int = MAX_NOWCAST_FRAMES,
    ): RadarMapMeta? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val host = obj.optString("host").trim().trimEnd('/')
        if (host.isEmpty()) return null
        val radar = obj.optJSONObject("radar") ?: return null
        val frames = ArrayList<RadarFrame>()

        val past = radar.optJSONArray("past")
        if (past != null) {
            val from = maxOf(0, past.length() - maxPast.coerceAtLeast(0))
            for (i in from until past.length()) {
                val f = past.optJSONObject(i) ?: continue
                val path = f.optString("path").trim()
                val time = f.optLong("time", 0L)
                if (path.isNotEmpty() && time > 0) frames += RadarFrame(time, path, forecast = false)
            }
        }
        val nowcast = radar.optJSONArray("nowcast")
        if (nowcast != null) {
            var added = 0
            for (i in 0 until nowcast.length()) {
                if (added >= maxNowcast) break
                val f = nowcast.optJSONObject(i) ?: continue
                val path = f.optString("path").trim()
                val time = f.optLong("time", 0L)
                if (path.isNotEmpty() && time > 0) {
                    frames += RadarFrame(time, path, forecast = true)
                    added++
                }
            }
        }
        if (frames.isEmpty()) return null
        return RadarMapMeta(host = host, frames = frames, generatedEpochSec = obj.optLong("generated", 0L))
    }

    /** 프레임 시각 라벨(KST). 예측 프레임은 "22:50 예측". */
    fun frameLabel(epochSec: Long, forecast: Boolean): String {
        val hm = Instant.ofEpochSecond(epochSec).atZone(KST).format(TIME_FORMAT)
        return if (forecast) "$hm 예측" else hm
    }

    /**
     * RainViewer 타일 URL. 예: {host}/v2/radar/{id}/256/7/109/49/2/1_1.png
     * (1_1 = 부드럽게 + 눈 표시)
     */
    fun radarTileUrl(
        host: String,
        path: String,
        zoom: Int,
        x: Int,
        y: Int,
        colorScheme: Int = RADAR_COLOR_SCHEME,
    ): String = "$host$path/${RadarAnalyzer.TILE_SIZE}/$zoom/$x/$y/$colorScheme/1_1.png"

    /** 다크 베이스 지도(Esri World Dark Gray, 무료·무인증·키 불필요). */
    fun baseTileUrl(zoom: Int, x: Int, y: Int): String = "$ESRI_BASE/$zoom/$y/$x"

    /** 도시 이름 라벨 레이어(Esri World Dark Gray Reference). */
    fun labelTileUrl(zoom: Int, x: Int, y: Int): String = "$ESRI_REFERENCE/$zoom/$y/$x"
}

/**
 * 레이더 지도 타일 배치 계산(월드 픽셀 좌표 ↔ 화면 픽셀).
 * 지도는 항상 내 위치를 화면 가운데에 두고, 한 타일을 tilePx 픽셀로 그린다.
 */
object RadarMapMath {
    const val TILE = RadarAnalyzer.TILE_SIZE

    data class TilePlacement(
        val x: Int,
        val y: Int,
        val leftPx: Float,
        val topPx: Float,
        val sizePx: Float,
    )

    fun worldPixelX(lon: Double, zoom: Int): Double {
        val n = (1 shl zoom).toDouble()
        return (lon + 180.0) / 360.0 * n * TILE
    }

    fun worldPixelY(lat: Double, zoom: Int): Double {
        val n = (1 shl zoom).toDouble()
        val latRad = Math.toRadians(lat)
        return (1.0 - asinh(tan(latRad)) / Math.PI) / 2.0 * n * TILE
    }

    /** 베이스 지도 타일 배치. */
    fun tilesForView(
        centerLat: Double,
        centerLon: Double,
        zoom: Int,
        viewW: Float,
        viewH: Float,
        tilePx: Float,
    ): List<TilePlacement> {
        val k = tilePx / TILE.toFloat() // 화면 px / 지도 월드 px
        if (k <= 0f || viewW <= 0f || viewH <= 0f) return emptyList()
        val kd = k.toDouble()
        val left = worldPixelX(centerLon, zoom) - (viewW.toDouble() / 2.0) / kd
        val top = worldPixelY(centerLat, zoom) - (viewH.toDouble() / 2.0) / kd
        val spanX = viewW.toDouble() / kd
        val spanY = viewH.toDouble() / kd
        return collect(zoom, left, top, spanX, spanY, TILE.toFloat(), k)
    }

    /**
     * 레이더 오버레이 타일 배치. 레이더 줌(radarZoom)이 지도 줌(mapZoom)보다 한 단계 낮으면(폴백 z=6)
     * 그 타일은 지도 위에서 2배 넓이(2×2 타일)로 그려진다.
     */
    fun overlayTilesForView(
        centerLat: Double,
        centerLon: Double,
        mapZoom: Int,
        radarZoom: Int,
        viewW: Float,
        viewH: Float,
        mapTilePx: Float,
    ): List<TilePlacement> {
        val k = mapTilePx / TILE.toFloat()
        if (k <= 0f || viewW <= 0f || viewH <= 0f) return emptyList()
        val scale = (1 shl (mapZoom - radarZoom)).coerceAtLeast(1)
        val kd = k.toDouble()
        val left = worldPixelX(centerLon, mapZoom) - (viewW.toDouble() / 2.0) / kd
        val top = worldPixelY(centerLat, mapZoom) - (viewH.toDouble() / 2.0) / kd
        val spanX = viewW.toDouble() / kd
        val spanY = viewH.toDouble() / kd
        val tileMapPx = TILE.toFloat() * scale
        return collect(radarZoom, left, top, spanX, spanY, tileMapPx, k)
    }

    private fun collect(
        zoom: Int,
        left: Double,
        top: Double,
        spanX: Double,
        spanY: Double,
        tileMapPx: Float,
        k: Float,
    ): List<TilePlacement> {
        val n = 1 shl zoom
        val t = tileMapPx.toDouble()
        val tx0 = floor(left / t).toInt()
        val tx1 = floor((left + spanX) / t).toInt()
        val ty0 = floor(top / t).toInt()
        val ty1 = floor((top + spanY) / t).toInt()
        val out = ArrayList<TilePlacement>()
        for (ty in ty0..ty1) {
            for (tx in tx0..tx1) {
                if (tx !in 0 until n || ty !in 0 until n) continue
                out += TilePlacement(
                    x = tx,
                    y = ty,
                    leftPx = ((tx * t - left) * k).toFloat(),
                    topPx = ((ty * t - top) * k).toFloat(),
                    sizePx = tileMapPx * k,
                )
            }
        }
        return out
    }
}
