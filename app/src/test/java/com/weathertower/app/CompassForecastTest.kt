package com.weathertower.app

import com.weathertower.app.data.CompassForecastParser
import com.weathertower.app.data.CompassGrid
import com.weathertower.app.data.CompassTimeline
import com.weathertower.app.data.FutureRainForecast
import com.weathertower.app.data.FutureRainPoint
import com.weathertower.app.data.FutureRainSlot
import com.weathertower.app.data.PastRadarSlot
import com.weathertower.app.data.RadarAnalyzer
import com.weathertower.app.data.RadarPoint
import com.weathertower.app.data.RadarSummary
import com.weathertower.app.data.WeatherApi
import com.weathertower.app.data.WeatherCache
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CompassForecastTest {

    private fun loc(
        lat: Double,
        lon: Double,
        times: List<String>,
        precip: List<Double?>,
        probs: List<Int?>,
    ): JSONObject {
        val t = JSONArray()
        for (x in times) t.put(x)
        val p = JSONArray()
        for (x in precip) p.put(x ?: JSONObject.NULL)
        val pr = JSONArray()
        for (x in probs) pr.put(x ?: JSONObject.NULL)
        return JSONObject()
            .put("latitude", lat)
            .put("longitude", lon)
            .put(
                "hourly",
                JSONObject()
                    .put("time", t)
                    .put("precipitation", p)
                    .put("precipitation_probability", pr),
            )
    }

    @Test
    fun gridHasCenterAnd24RingPoints() {
        val lat = 37.2798
        val lon = 126.9956
        val grid = CompassGrid.points(lat, lon)
        assertEquals(25, grid.size)
        assertEquals(0.0, grid[0].dxKm, 1e-9)
        assertEquals(0.0, grid[0].dyKm, 1e-9)
        assertEquals(lat, grid[0].lat, 1e-9)
        assertEquals(lon, grid[0].lon, 1e-9)

        // index 1 = 10km 북 (dx≈0, dy≈+10, 위도 증가)
        assertEquals(10.0, grid[1].dyKm, 1e-6)
        assertEquals(0.0, grid[1].dxKm, 1e-6)
        assertTrue(grid[1].lat > lat)
        assertEquals(lon, grid[1].lon, 1e-6)

        // index 3 = 10km 동 (dx≈+10, dy≈0)
        assertEquals(10.0, grid[3].dxKm, 1e-6)
        assertEquals(0.0, grid[3].dyKm, 1e-6)
        assertTrue(grid[3].lon > lon)

        // 마지막 = 30km 북서 (az 315 → dx=-, dy=+)
        val last = grid[24]
        assertEquals(30.0, kotlin.math.hypot(last.dxKm, last.dyKm), 1e-6)
        assertTrue(last.dxKm < 0 && last.dyKm > 0)
    }

    @Test
    fun parseMultiLocationBatchBuildsThreeSlots() {
        val now = TestFixtures.millis(2026, 12, 23, 22, 10)
        val times = listOf(
            "2026-12-23T22:00", "2026-12-23T23:00", "2026-12-24T00:00",
            "2026-12-24T01:00", "2026-12-24T02:00",
        )
        val grid = CompassGrid.points(37.28, 126.996)
        val arr = JSONArray()
        for (i in grid.indices) {
            val precip = MutableList<Double?>(times.size) { 0.0 }
            val prob = MutableList<Int?>(times.size) { 0 }
            when (i) {
                // 20번 점: +1시간(23:00)에 0.4mm / 65%
                20 -> { precip[1] = 0.4; prob[1] = 65 }
                // 21번 점: +3시간(01:00)에 강수확률만 30%
                21 -> { prob[3] = 30 }
            }
            arr.put(loc(grid[i].lat, grid[i].lon, times, precip, prob))
        }
        val parsed = CompassForecastParser.parse(arr.toString(), grid, now)
        assertTrue(parsed.ok)
        assertEquals(3, parsed.slots.size)

        val s1 = parsed.slot(1)!!
        assertTrue(s1.ok)
        assertEquals("23:00", s1.timeLabel)
        assertEquals(0.4, s1.maxPrecipMm, 1e-6)
        assertEquals(65, s1.maxProb)
        assertTrue(s1.points.any { abs(it.dxKm - grid[20].dxKm) < 1e-6 && abs(it.dyKm - grid[20].dyKm) < 1e-6 })
        assertTrue(s1.summary.startsWith("예보 · "))
        assertTrue(s1.summary.contains("0.4mm"))
        assertTrue(s1.summary.contains("65%"))
        assertNotNull(s1.nearestKm)

        val s2 = parsed.slot(2)!!
        assertTrue(s2.ok)
        assertEquals("00:00", s2.timeLabel)
        assertEquals(0.0, s2.maxPrecipMm, 1e-6)
        assertEquals(0, s2.maxProb)
        assertTrue(s2.points.isEmpty())
        assertEquals("예보 · 반경 30km 뚜렷한 강수 예보 없음", s2.summary)

        val s3 = parsed.slot(3)!!
        assertTrue(s3.ok)
        assertEquals("01:00", s3.timeLabel)
        assertEquals(30, s3.maxProb)
        assertTrue(s3.summary.contains("강수확률 30%"))
    }

    @Test
    fun parseSingleLocationObjectWorksAndNullsAreTolerated() {
        val now = TestFixtures.millis(2026, 12, 23, 22, 10)
        val times = listOf("2026-12-23T22:00", "2026-12-23T23:00", "2026-12-24T00:00", "2026-12-24T01:00")
        val grid = CompassGrid.points(37.28, 126.996)
        val single = loc(
            grid[0].lat, grid[0].lon, times,
            listOf(0.0, null, 0.2, 0.0),
            listOf(0, null, 55, 0),
        )
        val parsed = CompassForecastParser.parse(single.toString(), grid, now)
        assertTrue(parsed.ok)
        val s1 = parsed.slot(1)!!
        assertTrue(s1.ok)
        assertEquals(0.0, s1.maxPrecipMm, 1e-6)
        assertEquals(0, s1.maxProb)
        val s2 = parsed.slot(2)!!
        assertTrue(s2.ok)
        assertEquals(0.2, s2.maxPrecipMm, 1e-6)
        assertEquals(55, s2.maxProb)
    }

    @Test
    fun parseInvalidOrEmptyReturnsUnavailableWithoutThrowing() {
        val grid = CompassGrid.points(37.28, 126.996)
        val now = TestFixtures.millis(2026, 12, 23, 22, 10)
        for (bad in listOf("", "not json", "[]", "{}", "{\"hourly\":{}}")) {
            val parsed = CompassForecastParser.parse(bad, grid, now)
            assertFalse("bad=$bad", parsed.ok)
            assertEquals(3, parsed.slots.size)
            assertTrue(parsed.slots.all { !it.ok })
            assertTrue(parsed.slots.all { it.summary.startsWith("예보 · ") })
        }
        val unavailable = CompassForecastParser.unavailable()
        assertFalse(unavailable.ok)
        assertEquals(listOf(1, 2, 3), unavailable.slots.map { it.hoursAhead })
    }

    @Test
    fun parseMissingTargetHourMarksSlotNotOk() {
        val now = TestFixtures.millis(2026, 12, 23, 22, 10)
        val grid = CompassGrid.points(37.28, 126.996)
        // 22시만 있고 +1/+2/+3시간 시각이 없는 응답
        val array = JSONArray().put(
            loc(grid[0].lat, grid[0].lon, listOf("2026-12-23T22:00"), listOf(0.0), listOf(0)),
        )
        val parsed = CompassForecastParser.parse(array.toString(), grid, now)
        assertFalse(parsed.ok)
        assertTrue(parsed.slots.all { !it.ok })
        assertTrue(parsed.slots.first().summary.contains("자료를 찾지 못했어요"))
    }

    @Test
    fun timelineBuildsSixSlotsAndFallsBackWhenPastMissing() {
        val past60 = PastRadarSlot(
            minutesAgo = 60,
            timeLabel = "21:10",
            ok = true,
            points = listOf(RadarPoint(10.0, 0.0, false)),
            echoPct = 2.5,
            nearestKm = 10.0,
            nearestDxKm = 10.0,
            nearestDyKm = 0.0,
            dir = "동",
            summary = "동 약 10km 강수 구름 (범위 2.5%)",
        )
        val past30 = PastRadarSlot(
            minutesAgo = 30,
            timeLabel = "21:40",
            ok = false,
            summary = "레이더 자료 없음",
        )
        val pastNow = PastRadarSlot(
            minutesAgo = 0,
            timeLabel = "22:10",
            ok = true,
            points = listOf(RadarPoint(0.0, 3.0, true)),
            echoPct = 4.0,
            nearestKm = 3.0,
            nearestDxKm = 0.0,
            nearestDyKm = 3.0,
            dir = "북",
            summary = "고색동 쪽(북 3km) 강수 구름 (범위 4.0%)",
        )
        val radar = RadarSummary(
            ok = true,
            time = "22:10",
            summary = "고색동 쪽(북 3km) 강수 구름 (범위 4.0%)",
            compassPast = listOf(past60, past30, pastNow),
        )
        val future = FutureRainForecast(
            ok = true,
            slots = listOf(
                FutureRainSlot(1, "23:00", true, emptyList(), summary = "예보 · 반경 30km 뚜렷한 강수 예보 없음"),
                FutureRainSlot(2, "00:00", true, listOf(FutureRainPoint(-20.0, 0.0, 0.2, 65)), 0.2, 65, 20.0, -20.0, 0.0, "서", "예보 · 서 20km 강수 0.2mm / 65%"),
                FutureRainSlot(3, "01:00", false, summary = "예보 · 불러오지 못했어요"),
            ),
        )
        val slots = CompassTimeline.build(radar, future)
        assertEquals(6, slots.size)
        assertEquals(listOf("−1h", "−30m", "지금", "+1h", "+2h", "+3h"), slots.map { it.chipLabel })
        assertEquals(listOf("-60", "-30", "0", "+1", "+2", "+3"), slots.map { it.id })
        assertEquals(2, CompassTimeline.DEFAULT_INDEX)

        assertEquals(CompassTimeline.KIND_PAST, slots[0].kind)
        assertTrue(slots[0].summary.startsWith("실측 · "))
        assertTrue(slots[0].summary.contains("동 약 10km"))
        assertFalse(slots[1].ok)
        assertTrue(slots[2].ok)
        assertEquals(CompassTimeline.KIND_FUTURE, slots[3].kind)
        assertTrue(slots[5].summary.startsWith("예보 · "))
        assertFalse(slots[5].ok)
        assertEquals("23:00", slots[3].timeLabel)
    }

    @Test
    fun timelineSynthesizesNowSlotFromOldRadarSummary() {
        val radar = TestFixtures.radar(ok = true, summary = "남 3km 강수 구름", compassPast = emptyList())
        val slots = CompassTimeline.build(radar, FutureRainForecast())
        assertEquals(6, slots.size)
        val nowSlot = slots[2]
        assertTrue(nowSlot.ok)
        assertEquals(CompassTimeline.KIND_PAST, nowSlot.kind)
        assertEquals("실측 · 남 3km 강수 구름", nowSlot.summary)
        assertFalse(slots[0].ok)
        assertFalse(slots[1].ok)
        assertFalse(slots[3].ok)
    }

    @Test
    fun makePastSlotBuildsDirectionAndSummary() {
        val scan = RadarAnalyzer.TileScan(
            pct = 4.2,
            strongCount = 2,
            nearestKm = 13.0,
            vecX = 13,
            vecY = 0,
            nearestDxKm = 13.0,
            nearestDyKm = 0.0,
            points = listOf(RadarPoint(13.0, 0.0, false)),
            totalSamples = 1000,
            strongMin = 5,
        )
        val slot = RadarAnalyzer.makePastSlot(30, "21:40", scan)
        assertTrue(slot.ok)
        assertEquals(30, slot.minutesAgo)
        assertEquals("21:40", slot.timeLabel)
        assertEquals("동", slot.dir)
        assertEquals(13.0, slot.nearestKm!!, 1e-9)
        assertEquals("동 약 13km 강수 구름 (범위 4.2%)", slot.summary)
        assertEquals(1, slot.points.size)

        val none = RadarAnalyzer.makePastSlot(60, null, null)
        assertFalse(none.ok)
        assertEquals("레이더 자료 없음", none.summary)
    }

    @Test
    fun cacheRoundTripKeepsCompassPastAndFutureForecast() {
        val slot = PastRadarSlot(
            minutesAgo = 30,
            timeLabel = "21:40",
            ok = true,
            points = listOf(RadarPoint(1.0, -2.0, true)),
            echoPct = 3.3,
            nearestKm = 2.2,
            nearestDxKm = 1.0,
            nearestDyKm = -2.0,
            dir = "남동",
            strong = true,
            summary = "남동 약 2km 강수 구름 (범위 3.3%)",
        )
        val future = FutureRainForecast(
            ok = true,
            slots = listOf(
                FutureRainSlot(
                    hoursAhead = 1,
                    timeLabel = "23:00",
                    ok = true,
                    points = listOf(FutureRainPoint(20.0, 0.0, 0.4, 65)),
                    maxPrecipMm = 0.4,
                    maxProb = 65,
                    nearestKm = 20.0,
                    nearestDxKm = 20.0,
                    nearestDyKm = 0.0,
                    dir = "동",
                    summary = "예보 · 동 20km 강수 0.4mm / 65%",
                ),
            ),
        )
        val snap = TestFixtures.snapshot(
            radar = TestFixtures.radar(compassPast = listOf(slot)),
            rainFuture = future,
        )
        val json = WeatherCache.snapshotToJson(snap)
        val restored = WeatherCache.snapshotFromJson(json)
        assertNotNull(restored)
        val r = restored!!
        assertEquals(1, r.radar.compassPast.size)
        val ps = r.radar.compassPast[0]
        assertEquals(30, ps.minutesAgo)
        assertEquals("21:40", ps.timeLabel)
        assertEquals(3.3, ps.echoPct, 1e-6)
        assertEquals("남동", ps.dir)
        assertTrue(ps.strong)
        assertEquals(1, ps.points.size)
        assertEquals(1.0, ps.points[0].dxKm, 1e-6)
        assertTrue(r.rainFuture.ok)
        assertEquals(1, r.rainFuture.slots.size)
        val fs = r.rainFuture.slots[0]
        assertEquals(1, fs.hoursAhead)
        assertEquals(0.4, fs.maxPrecipMm, 1e-6)
        assertEquals(65, fs.maxProb)
        assertEquals("동", fs.dir)
        assertEquals(1, fs.points.size)
        assertEquals(0.4, fs.points[0].precipMm, 1e-6)
    }

    @Test
    fun urlsAreBuiltForMultiPointBatchAndWindyEmbed() {
        val url = WeatherApi.compassRainUrl(37.2798, 126.9956)
        assertTrue(url.startsWith("https://api.open-meteo.com/v1/forecast?"))
        assertTrue(url.contains("hourly=precipitation,precipitation_probability"))
        assertTrue(url.contains("forecast_days=2"))
        assertTrue(url.contains("timezone=Asia%2FSeoul"))
        val latPart = url.substringAfter("latitude=").substringBefore("&longitude=")
        val lonPart = url.substringAfter("longitude=").substringBefore("&hourly=")
        assertEquals(25, latPart.split(",").size)
        assertEquals(25, lonPart.split(",").size)

        val windy = WeatherApi.windyEmbedUrl(37.2798, 126.9956)
        assertTrue(windy.startsWith("https://embed.windy.com/embed.html?"))
        assertTrue(windy.contains("overlay=rain"))
        assertTrue(windy.contains("product=ecmwf"))
        assertTrue(windy.contains("calendar=now"))
        assertTrue(windy.contains("lang=ko"))
        assertFalse(windy.contains("play=1"))
        assertTrue(windy.contains("lat=37.2798&lon=126.9956"))

        val windy3h = WeatherApi.windyEmbedUrl(37.2798, 126.9956, forecastHours = 3)
        assertTrue(windy3h.contains("calendar=in&forecast=3"))
        assertFalse(windy3h.contains("calendar=now"))
    }
}
