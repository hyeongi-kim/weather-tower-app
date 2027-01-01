package com.weathertower.app

import com.weathertower.app.data.RadarMapMath
import com.weathertower.app.data.RadarMapParser
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarMapTest {

    private fun weatherMapsJson(pastCount: Int = 13, nowcastCount: Int = 3): String {
        val past = JSONArray()
        for (i in 0 until pastCount) {
            past.put(JSONObject().put("time", 1798804200L + i * 600L).put("path", "/v2/radar/p$i"))
        }
        val nowcast = JSONArray()
        for (i in 0 until nowcastCount) {
            nowcast.put(JSONObject().put("time", 1798812000L + i * 600L).put("path", "/v2/radar/n$i"))
        }
        val radar = JSONObject().put("past", past).put("nowcast", nowcast)
        return JSONObject()
            .put("version", "2.0")
            .put("generated", 1798811730L)
            .put("host", "https://tilecache.rainviewer.com")
            .put("radar", radar)
            .toString()
    }

    @Test
    fun parsesPastAndNowcastFramesKeepingRecentTwoHours() {
        val meta = RadarMapParser.parseWeatherMaps(weatherMapsJson())
        assertNotNull(meta)
        meta!!
        assertEquals("https://tilecache.rainviewer.com", meta.host)
        // past 13장 중 최근 12장 + nowcast 3장 = 15장
        assertEquals(15, meta.frames.size)
        // 가장 오래된 past(p0)는 잘리고 p1부터 남는다
        assertEquals("/v2/radar/p1", meta.frames.first().path)
        assertEquals(1798804200L + 600L, meta.frames.first().timeEpochSec)
        assertEquals(false, meta.frames.first().forecast)
        // nowcast 프레임은 forecast=true
        assertEquals("/v2/radar/n0", meta.frames[12].path)
        assertTrue(meta.frames[12].forecast)
        assertEquals(3, meta.frames.count { it.forecast })
        assertEquals(1798811730L, meta.generatedEpochSec)
    }

    @Test
    fun parseWeatherMapsHonoursLimitsAndHandlesEmptyNowcast() {
        val meta = RadarMapParser.parseWeatherMaps(weatherMapsJson(pastCount = 5, nowcastCount = 0), maxPast = 12, maxNowcast = 4)!!
        assertEquals(5, meta.frames.size)
        assertTrue(meta.frames.none { it.forecast })

        val limited = RadarMapParser.parseWeatherMaps(weatherMapsJson(pastCount = 20, nowcastCount = 6), maxPast = 12, maxNowcast = 2)!!
        assertEquals(14, limited.frames.size)
        assertEquals("/v2/radar/p8", limited.frames.first().path)
        assertEquals(2, limited.frames.count { it.forecast })
    }

    @Test
    fun parseWeatherMapsRejectsBrokenJson() {
        assertNull(RadarMapParser.parseWeatherMaps("nope"))
        assertNull(RadarMapParser.parseWeatherMaps("{}"))
        assertNull(RadarMapParser.parseWeatherMaps(JSONObject().put("host", "https://x").put("radar", JSONObject()).toString()))
    }

    @Test
    fun frameLabelIsKstAndMarksForecastFrames() {
        // 1798804200 = 2027-01-01 20:50 KST, 1798812000 = 2027-01-01 23:00 KST
        assertEquals("20:50", RadarMapParser.frameLabel(1798804200L, forecast = false))
        assertEquals("23:00 예측", RadarMapParser.frameLabel(1798812000L, forecast = true))
    }

    @Test
    fun buildsRainViewerAndBaseMapTileUrls() {
        assertEquals(
            "https://tilecache.rainviewer.com/v2/radar/abc/256/7/109/49/2/1_1.png",
            RadarMapParser.radarTileUrl("https://tilecache.rainviewer.com", "/v2/radar/abc", 7, 109, 49),
        )
        // Esri 타일 경로는 /{z}/{y}/{x} 순서
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/7/49/109",
            RadarMapParser.baseTileUrl(7, 109, 49),
        )
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Reference/MapServer/tile/7/49/109",
            RadarMapParser.labelTileUrl(7, 109, 49),
        )
    }

    @Test
    fun worldPixelMatchesTileGeometryForFixedZoom() {
        // 지도 중심(수원시청 37.2636, 127.0286)은 z=7 타일 (109,49)의 픽셀 (42,180) 안에 있다
        val wx = RadarMapMath.worldPixelX(127.0286, 7)
        val wy = RadarMapMath.worldPixelY(37.2636, 7)
        assertEquals(109.0, Math.floor(wx / 256.0), 0.0)
        assertEquals(49.0, Math.floor(wy / 256.0), 0.0)
        assertEquals(42.42, wx - 109 * 256, 0.05)
        assertEquals(180.20, wy - 49 * 256, 0.05)
    }

    @Test
    fun tilesForViewCoversTheWholeViewportAroundCenter() {
        // 1080x750 화면, 한 타일 480px(160dp @ 3x) → 가로 약 2.25타일
        val tiles = RadarMapMath.tilesForView(37.2636, 127.0286, 7, 1080f, 750f, 480f)
        assertEquals(9, tiles.size)
        assertEquals(listOf(108, 109, 110), tiles.map { it.x }.distinct().sorted())
        assertEquals(listOf(48, 49, 50), tiles.map { it.y }.distinct().sorted())

        val center = tiles.first { it.x == 109 && it.y == 49 }
        assertEquals(460.45f, center.leftPx, 0.05f)
        assertEquals(37.13f, center.topPx, 0.05f)
        assertEquals(480f, center.sizePx, 0.001f)
        // 화면 한가운데(540, 375)가 중심 타일 안에 들어온다
        assertTrue(540f >= center.leftPx && 540f <= center.leftPx + center.sizePx)
        assertTrue(375f >= center.topPx && 375f <= center.topPx + center.sizePx)
    }

    @Test
    fun overlayTilesScaleUpWhenRadarFallsBackToZoom6() {
        // 같은 지도(z=7) 위에서 레이더가 z=6 폴백이면 타일 한 장이 512 지도px = 960 화면px 로 2배 커진다
        val scaled = RadarMapMath.overlayTilesForView(37.2636, 127.0286, 7, 6, 1080f, 750f, 480f)
        assertEquals(listOf(54, 55), scaled.map { it.x }.distinct().sorted())
        assertEquals(listOf(24, 25), scaled.map { it.y }.distinct().sorted())
        val t = scaled.first { it.x == 54 && it.y == 24 }
        assertEquals(-19.55f, t.leftPx, 0.05f)
        assertEquals(960f, t.sizePx, 0.001f)

        // 같은 줌이면 지도 타일과 같은 격자·크기
        val sameZoom = RadarMapMath.overlayTilesForView(37.2636, 127.0286, 7, 7, 1080f, 750f, 480f)
        val base = RadarMapMath.tilesForView(37.2636, 127.0286, 7, 1080f, 750f, 480f)
        assertEquals(base.map { it.x to it.y }, sameZoom.map { it.x to it.y })
        assertEquals(base.map { it.leftPx }, sameZoom.map { it.leftPx })
    }

    @Test
    fun tilesForViewHandlesDegenerateViewport() {
        assertTrue(RadarMapMath.tilesForView(37.2636, 127.0286, 7, 0f, 0f, 480f).isEmpty())
        assertTrue(RadarMapMath.overlayTilesForView(37.2636, 127.0286, 7, 7, 1080f, 750f, 0f).isEmpty())
    }
}
