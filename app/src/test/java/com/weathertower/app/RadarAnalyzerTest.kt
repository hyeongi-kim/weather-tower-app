package com.weathertower.app

import com.weathertower.app.data.RadarAnalyzer
import com.weathertower.app.data.RadarAnalyzer.TileScan
import com.weathertower.app.data.RadarPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarAnalyzerTest {

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    private fun emptyTile(): IntArray = IntArray(256 * 256) { argb(140, 0, 0, 0) }

    @Test
    fun scanTileDetectsOnlyRealReflectivityWithinRadius() {
        val pixels = emptyTile()
        // 북쪽 10px(z=7 kmPerPx 0.973 → 약 9.7km) 지점 강한 구름
        pixels[(128 - 10) * 256 + 128] = argb(220, 200, 80, 40)
        // 남서쪽 (-15, +5)px 지점 보통 구름
        pixels[(128 + 5) * 256 + (128 - 15)] = argb(200, 150, 80, 40)
        // 반경 밖(50px 북쪽) 구름은 무시
        pixels[(128 - 50) * 256 + 128] = argb(220, 200, 80, 40)
        // 알파 낮음/빨강 낮음 잡음은 무시
        pixels[(128 + 2) * 256 + (128 + 2)] = argb(100, 220, 80, 40)
        pixels[(128 + 4) * 256 + (128 + 4)] = argb(220, 100, 80, 40)

        val scan = RadarAnalyzer.scanTile(pixels, 256, 256, 128, 128, 31, 0.97312)
        assertTrue(scan.totalSamples > 2900)
        // 표본 중 강수 반사도 2개만 검출
        val echoCount = scan.points.size
        assertEquals(2, echoCount)
        assertEquals(1, scan.strongCount)
        assertEquals(9.7, scan.nearestKm!!, 0.0001)
        assertEquals(0, scan.vecX)
        assertEquals(-10, scan.vecY)
        assertEquals(0.0, scan.nearestDxKm!!, 0.0001)
        assertEquals(10 * 0.97312, scan.nearestDyKm!!, 0.0001)
        assertEquals("북", RadarAnalyzer.directionLabel(scan.nearestDxKm!!, scan.nearestDyKm!!))
        assertTrue(scan.pct > 0.0 && scan.pct < 1.0)
        assertTrue(scan.points.any { it.dyKm > 0.0 && it.strong })
        assertEquals(5, scan.strongMin)
    }

    @Test
    fun scanTileWithOnlyBaseNoiseFindsNoEcho() {
        val scan = RadarAnalyzer.scanTile(emptyTile(), 256, 256, 128, 128, 62, 0.5)
        assertEquals(0.0, scan.pct, 0.0001)
        assertNull(scan.nearestKm)
        assertNull(scan.nearestDxKm)
        assertEquals(0, scan.points.size)
    }

    @Test
    fun directionLabelEightPointsAndOverhead() {
        assertEquals("북", RadarAnalyzer.directionLabel(0.0, 5.0))
        assertEquals("북동", RadarAnalyzer.directionLabel(5.0, 5.0))
        assertEquals("동", RadarAnalyzer.directionLabel(5.0, 0.0))
        assertEquals("남동", RadarAnalyzer.directionLabel(5.0, -5.0))
        assertEquals("남", RadarAnalyzer.directionLabel(0.0, -5.0))
        assertEquals("남서", RadarAnalyzer.directionLabel(-5.0, -5.0))
        assertEquals("서", RadarAnalyzer.directionLabel(-5.0, 0.0))
        assertEquals("북서", RadarAnalyzer.directionLabel(-5.0, 5.0))
        // 1.5km 이내는 머리 위
        assertEquals("머리 위", RadarAnalyzer.directionLabel(0.5, 1.0))
        assertEquals("머리 위", RadarAnalyzer.directionLabel(0.97, 0.0))
        assertEquals("남", RadarAnalyzer.directionLabel(0.0, -1.95))
    }

    @Test
    fun decideTrendApproachingRecedingSteadyForming() {
        // 거리가 1.2km 이상 가까워짐
        assertEquals("approaching", RadarAnalyzer.decideTrend(3.0, 3.0, 3.0, 5.0))
        // 거리 변화가 작아도 범위가 2%p 이상 커짐
        assertEquals("approaching", RadarAnalyzer.decideTrend(5.5, 4.8, 3.0, 5.0))
        // 멀어짐
        assertEquals("receding", RadarAnalyzer.decideTrend(3.0, 5.0, 3.0, 3.0))
        assertEquals("receding", RadarAnalyzer.decideTrend(2.5, 4.2, 5.0, 4.0))
        // 유지/정체
        assertEquals("steady", RadarAnalyzer.decideTrend(3.2, 4.5, 3.0, 4.0))
        // 이전엔 구름이 없었는데 새로 발생
        assertEquals("forming", RadarAnalyzer.decideTrend(2.0, 8.0, 0.0, null))
        assertNull(RadarAnalyzer.decideTrend(1.0, 8.0, 0.0, null))
        // 이전 자료 없음 / 현재 구름 없음
        assertNull(RadarAnalyzer.decideTrend(3.0, 3.0, null, null))
        assertNull(RadarAnalyzer.decideTrend(0.0, null, 3.0, 3.0))
    }

    private fun scan(
        pct: Double,
        nearestKm: Double?,
        vecX: Int = 0,
        vecY: Int = 6,
        strongCount: Int = 0,
    ): TileScan {
        val dxKm = if (nearestKm == null) null else vecX * 0.5
        val dyKm = if (nearestKm == null) null else -vecY * 0.5
        return TileScan(
            pct = pct,
            strongCount = strongCount,
            nearestKm = nearestKm,
            vecX = vecX,
            vecY = vecY,
            nearestDxKm = dxKm,
            nearestDyKm = dyKm,
            points = if (nearestKm == null) emptyList() else listOf(RadarPoint(dxKm!!, dyKm!!, false)),
            totalSamples = 2500,
        )
    }

    @Test
    fun buildSummaryFormatsKoreanOneLineAndDetailedSummary() {
        val cur = scan(3.0, 3.0, vecY = 6) // 남쪽 3km
        val prev = scan(3.0, 3.0, vecY = 6)
        val summary = RadarAnalyzer.buildSummary(true, cur, prev, "고색동", "22:10")
        assertTrue(summary.ok)
        assertEquals("남", summary.dir)
        assertEquals("steady", summary.trend)
        assertEquals("고색동 쪽 남 3km · 정체", summary.oneLine)
        assertTrue(summary.summary.startsWith("고색동 쪽(남 3km) 강수 구름"))
        assertTrue(summary.summary.contains("범위 3.0%"))
        assertTrue(summary.summary.contains("정체"))

        val withoutPlace = RadarAnalyzer.buildSummary(true, cur, prev, null, "22:10")
        assertEquals("남 방향 3km · 정체", withoutPlace.oneLine)
        assertTrue(withoutPlace.summary.startsWith("남 약 3km 강수 구름"))

        // 접근 중 표기
        val approaching = RadarAnalyzer.buildSummary(true, cur, scan(3.0, 6.0, vecY = 12), "고색동", "22:10")
        assertEquals("approaching", approaching.trend)
        assertEquals("고색동 쪽 남 3km · 접근 중", approaching.oneLine)

        // 머리 위
        val overhead = RadarAnalyzer.buildSummary(true, scan(4.0, 0.4, vecX = 1, vecY = 1), null, "고색동", "22:10")
        assertEquals("머리 위", overhead.dir)
        assertEquals("머리 위 강수 구름", overhead.oneLine)
    }

    @Test
    fun buildSummaryHandlesClearClearingAndUnavailableRadar() {
        val clear = RadarAnalyzer.buildSummary(true, scan(0.0, null), scan(0.0, null), null, "22:10")
        assertEquals("반경 30km 맑음", clear.oneLine)
        assertTrue(clear.summary.contains("뚜렷한 비구름 없음"))

        val clearing = RadarAnalyzer.buildSummary(true, scan(0.0, null), scan(3.0, 4.0), null, "22:10")
        assertEquals("반경 30km 맑아짐", clearing.oneLine)
        assertTrue(clearing.summary.contains("흩어짐"))

        val unavailable = RadarAnalyzer.buildSummary(false, null, null, null, null)
        assertFalse(unavailable.ok)
        assertEquals("레이더 확인 불가", unavailable.oneLine)
        assertEquals("레이더 확인 불가", unavailable.summary)
    }

    @Test
    fun geometryMatchesRainViewerTileMathAtSupportedZoom() {
        // RainViewer 공개 타일 API 실측 최대 지원 줌은 7 (z>=8 은 "Zoom Level Not Supported" 오류 타일)
        val geo = RadarAnalyzer.geometry(37.2636, 127.0286)
        assertEquals(7, geo.zoom)
        assertEquals(109, geo.xtile)
        assertEquals(49, geo.ytile)
        assertEquals(42, geo.px)
        assertEquals(180, geo.py)
        assertEquals(0.97333, geo.kmPerPx, 0.0005)
        assertEquals(31, geo.radiusPx)
        assertEquals(
            "https://tilecache.rainviewer.com/v2/radar/abc/256/7/109/49/0/0_0.png",
            RadarAnalyzer.tilePath("https://tilecache.rainviewer.com", "/v2/radar/abc", geo),
        )
        // 30km 반경 원(31px)이 수원 타일 한 장 안에 들어온다
        assertEquals(listOf(RadarAnalyzer.TileCoord(109, 49)), RadarAnalyzer.neededTiles(geo))
    }

    @Test
    fun neededTilesIncludesNeighborsWhen30kmCircleCrossesTileEdge() {
        // 타일 왼쪽 경계에서 약 5px(약 5km) 안쪽 → 반경 31px 원이 왼쪽 타일까지 걸친다
        val edge = RadarAnalyzer.geometry(37.2636, 126.6064453125)
        assertEquals(7, edge.zoom)
        assertEquals(109, edge.xtile)
        assertEquals(4, edge.px)
        assertEquals(
            listOf(RadarAnalyzer.TileCoord(108, 49), RadarAnalyzer.TileCoord(109, 49)),
            RadarAnalyzer.neededTiles(edge),
        )
        // 타일 모서리(px=5, py=5) → 4장
        val corner = RadarAnalyzer.geometry(38.77978, 126.617431640625)
        assertEquals(7, corner.zoom)
        val tiles = RadarAnalyzer.neededTiles(corner)
        assertEquals(4, tiles.size)
        assertTrue(tiles.containsAll(listOf(
            RadarAnalyzer.TileCoord(108, 48),
            RadarAnalyzer.TileCoord(109, 48),
            RadarAnalyzer.TileCoord(108, 49),
            RadarAnalyzer.TileCoord(109, 49),
        )))
    }

    @Test
    fun compositeCanvasScansEchoFromAdjacentTile() {
        // 왼쪽 타일(108)과 오른쪽 타일(109)을 이어 붙인 512x256 판에서, 중심은 오른쪽 타일 px=4
        val canvas = IntArray(512 * 256) { argb(0, 0, 0, 0) }
        // 중심(4 + 256 = 260, 128)에서 서쪽 10px(약 9.7km) 지점, 즉 왼쪽 타일에 강한 구름
        canvas[128 * 512 + 250] = argb(220, 200, 80, 40)
        val scan = RadarAnalyzer.scanTile(canvas, 512, 256, 260, 128, 31, 0.97312)
        assertTrue(scan.totalSamples > 2900)
        assertEquals(1, scan.points.size)
        assertEquals(-10.0 * 0.97312, scan.nearestDxKm!!, 0.0001)
        assertEquals(0.0, scan.nearestDyKm!!, 0.0001)
        assertEquals("서", RadarAnalyzer.directionLabel(scan.nearestDxKm!!, scan.nearestDyKm!!))
        assertEquals(5, scan.strongMin)
    }

    @Test
    fun errorTileZoomNotSupportedIsDetectedAndNormalTilesAreNot() {
        // RainViewer "Zoom Level Not Supported" 오류 타일: 회색 글자(alpha 140~200)만 있고 유색 픽셀 없음
        val error = IntArray(256 * 256) { argb(0, 0, 0, 0) }
        for (i in 0 until 11000) error[i] = argb(140, 0, 0, 0)
        for (i in 11000 until 13324) error[i] = argb(200, 255, 255, 255)
        assertTrue(RadarAnalyzer.isErrorTile(error, 256, 256))

        // 실제 반사도 타일: 유색 픽셀이 있으면 오류가 아니다
        val rain = IntArray(256 * 256) { argb(0, 0, 0, 0) }
        for (i in 0 until 5000) rain[i] = argb(120, 170, 158, 121)
        assertFalse(RadarAnalyzer.isErrorTile(rain, 256, 256))
        // 비가 안 오는 빈 타일(전부 투명)
        assertFalse(RadarAnalyzer.isErrorTile(IntArray(256 * 256), 256, 256))
        // 반사도가 아주 약한 픽셀(alpha<64)만 있는 타일도 오류가 아니다
        val faint = IntArray(256 * 256) { argb(30, 170, 158, 121) }
        assertFalse(RadarAnalyzer.isErrorTile(faint, 256, 256))
    }

    @Test
    fun errorTilePixelLayoutWouldBeMisreadAsRainIfNotDefended() {
        // 실제 RainViewer 오류 타일과 같은 구성: (0,0,0,140) 그림자 + 회색 글자(alpha 190~200)
        val error = IntArray(256 * 256) { argb(0, 0, 0, 0) }
        for (i in 0 until 11210) error[i] = argb(140, 0, 0, 0)
        var y = 96
        while (y < 232) {
            for (x in 18 until 236 step 3) {
                error[y * 256 + x] = argb(200, 255, 255, 255)
                error[y * 256 + x + 1] = argb(200, 255, 255, 255)
            }
            y += 5
        }
        val geo = RadarAnalyzer.geometry(37.2636, 127.0286)
        // 방어 없이 훑으면 (실기기에서 봤던 것처럼) 강수 구름으로 오탐된다
        val raw = RadarAnalyzer.scanTile(error, 256, 256, geo.px, geo.py, geo.radiusPx, geo.kmPerPx)
        assertTrue(raw.pct >= RadarAnalyzer.ECHO_MIN_PCT)
        assertTrue(raw.strongCount >= raw.strongMin)
        // 그래서 isErrorTile 로 먼저 걸러낸다
        assertTrue(RadarAnalyzer.isErrorTile(error, 256, 256))
    }

    @Test
    fun fallbackZoomGeometryAndStrongThresholdScaleWithSampleArea() {
        // 폴백 줌 후보는 [7, 6] — z=7 이 막히면 z=6 으로 내려가 같은 30km 반경을 훑는다
        assertEquals(listOf(7, 6), RadarAnalyzer.ZOOM_CHAIN.toList())
        val g6 = RadarAnalyzer.geometry(37.2636, 127.0286, 6)
        assertEquals(6, g6.zoom)
        assertEquals(54, g6.xtile)
        assertEquals(24, g6.ytile)
        assertEquals(1.94666, g6.kmPerPx, 0.0005)
        assertEquals(15, g6.radiusPx) // 30km / 1.946km/px
        // z=6 은 1px 이 2배 넓이 → "강한 구름" 임계 표본 수가 z=7(5)의 약 1/4
        val pixels = IntArray(256 * 256)
        pixels[128 * 256 + 128] = argb(220, 200, 80, 40)
        val scan = RadarAnalyzer.scanTile(pixels, 256, 256, 128, 128, 15, 1.94624)
        assertEquals(2, scan.strongMin)
        assertEquals(1, scan.strongCount)
        assertTrue(scan.totalSamples in 600..800)
    }

    @Test
    fun cloudLatLonOffsetsTowardNearestEcho() {
        val north = RadarAnalyzer.cloudLatLon(37.28, 126.996, 0.0, 3.0, 3.0)
        assertNotNull(north)
        assertEquals(37.28 + 3.0 / 111.0, north!!.first, 0.0005)
        assertEquals(126.996, north.second, 0.0005)

        val south = RadarAnalyzer.cloudLatLon(37.28, 126.996, 0.0, -3.0, 3.0)
        assertEquals(37.28 - 3.0 / 111.0, south!!.first, 0.0005)

        val east = RadarAnalyzer.cloudLatLon(37.28, 126.996, 3.0, 0.0, 3.0)
        assertTrue(east!!.second > 126.996)

        assertNull(RadarAnalyzer.cloudLatLon(37.28, 126.996, null, null, null))
    }
}
