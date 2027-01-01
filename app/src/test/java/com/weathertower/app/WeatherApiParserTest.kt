package com.weathertower.app

import com.weathertower.app.data.EnsemblePoint
import com.weathertower.app.data.WeatherApiParser
import com.weathertower.app.data.WeatherCalculator
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherApiParserTest {

    private data class ModelSpec(
        val api: String,
        val t: Double,
        val mm: Double?,
        val p: Double?,
        val rh: Double,
        val wind: Double,
        val dir: Double,
        val gust: Double?,
        val cloud: Double,
        val code: Int,
        val day: Int,
    )

    private fun buildForecastJson(includeIsDay: Boolean = true): String {
        val hourly = JSONObject()
        hourly.put("time", TestFixtures.jsonArray("2026-12-23T21:00", "2026-12-23T22:00", "2026-12-23T23:00"))
        val spec = listOf(
            ModelSpec("ecmwf_ifs025", 10.0, 0.0, 40.0, 80.0, 10.0, 350.0, 12.0, 60.0, 3, 1),
            ModelSpec("ukmo_seamless", 8.0, 0.2, 10.0, 85.0, 12.0, 10.0, 16.0, 80.0, 61, 0),
            ModelSpec("jma_seamless", 6.0, 0.0, null, 70.0, 8.0, 0.0, null, 50.0, 0, 0),
            ModelSpec("icon_seamless", 4.0, 0.0, 20.0, 65.0, 6.0, 350.0, 9.0, 40.0, 2, 0),
            ModelSpec("gem_seamless", 2.0, 0.0, 0.0, 60.0, 4.0, 0.0, 5.0, 30.0, 0, 0),
            ModelSpec("gfs_seamless", 0.0, 0.0, 0.0, 50.0, 6.0, 0.0, 6.0, 20.0, 0, 0),
            ModelSpec("meteofrance_seamless", -2.0, null, null, 40.0, 2.0, 0.0, 3.0, 10.0, 0, 0),
            ModelSpec("knmi_seamless", -4.0, 0.0, 5.0, 30.0, 8.0, 0.0, 7.0, 5.0, 0, 0),
        )
        for (m in spec) {
            hourly.put("temperature_2m_${m.api}", TestFixtures.jsonArray(9.0, m.t, 5.0))
            hourly.put("relative_humidity_2m_${m.api}", TestFixtures.jsonArray(80.0, m.rh, 60.0))
            hourly.put("precipitation_probability_${m.api}", TestFixtures.jsonArray(90.0, m.p, 0.0))
            hourly.put("precipitation_${m.api}", TestFixtures.jsonArray(5.0, m.mm, 0.0))
            hourly.put("wind_speed_10m_${m.api}", TestFixtures.jsonArray(20.0, m.wind, 3.0))
            hourly.put("wind_direction_10m_${m.api}", TestFixtures.jsonArray(180.0, m.dir, 90.0))
            hourly.put("wind_gusts_10m_${m.api}", TestFixtures.jsonArray(30.0, m.gust, 5.0))
            hourly.put("cloud_cover_${m.api}", TestFixtures.jsonArray(90.0, m.cloud, 10.0))
            hourly.put("weather_code_${m.api}", TestFixtures.jsonArray(0, m.code, 0))
            if (includeIsDay) {
                hourly.put("is_day_${m.api}", TestFixtures.jsonArray(1, m.day, 1))
            }
        }
        return JSONObject().put("hourly", hourly).toString()
    }

    @Test
    fun weightsEightModelsAtFirstCurrentHourAndMixesEnsembleHalfAndHalf() {
        val ensemble = mapOf("2026-12-23T22:00" to EnsemblePoint(pctWet = 80, wetMembers = 41, totalMembers = 51))
        val rows = WeatherApiParser.parseHourlyModels(
            buildForecastJson(),
            cutoffHour = "2026-12-23T22:00",
            fallbackIsDay = true,
            ensemble = ensemble,
        )
        assertEquals(2, rows.size)
        val row = rows[0]
        assertEquals("2026-12-23T22:00", row.time)
        // 가중 평균 기온 3.6457 -> 3.6
        assertEquals(3.6, row.tempC, 0.0001)
        assertEquals(2, row.wetModels)
        assertEquals(8, row.validModels)
        // 가중 평균 모델 확률 14.51 -> 15, 앙상블 80%와 50:50 -> 47%
        assertEquals(15, row.modelProb)
        assertEquals(47, row.avgProb)
        assertEquals(80, row.ensProb)
        assertEquals(41, row.ensWet)
        assertEquals(51, row.ensTotal)
        assertEquals(7, row.windKmh)
        assertEquals(358, row.windDirDeg)
        assertEquals(16, row.gustKmh)
        assertEquals(WeatherCalculator.windChill60(row.tempC), row.wc60)
        assertFalse(row.ice)
        assertFalse(row.isDay)
        assertEquals(8, row.models.size)
        assertEquals(listOf(3, 61, 0, 2, 0, 0, 0, 0), row.weatherCodes)
        assertEquals(36.9, row.cloudCover, 0.001)

        val jma = row.models.first { it.label == "JMA" }
        assertNull(jma.prob)
        assertFalse(jma.wet)
        val mf = row.models.first { it.label == "MF" }
        assertNull(mf.prob)
        assertFalse(mf.wet)
        val ecmwf = row.models.first { it.label == "ECMWF" }
        assertTrue(ecmwf.wet)
        assertEquals(40, ecmwf.prob)

        // 앙상블 값이 없는 시간대는 모델 가중 평균만 사용
        val second = rows[1]
        assertEquals("2026-12-23T23:00", second.time)
        assertNull(second.ensProb)
        assertEquals(0, second.ensTotal)
        assertEquals(second.modelProb, second.avgProb)
        assertEquals(5.0, second.tempC, 0.0001)
        assertEquals(0, second.wetModels)
    }

    @Test
    fun returnsEmptyWhenCutoffIsAfterLastHourAndUsesFallbackDayFlag() {
        assertTrue(WeatherApiParser.parseHourlyModels(buildForecastJson(), "2026-12-24T00:00", true).isEmpty())

        val rows = WeatherApiParser.parseHourlyModels(buildForecastJson(includeIsDay = false), "2026-12-23T22:00", false)
        assertEquals(2, rows.size)
        assertFalse(rows[0].isDay)
        val rowsDay = WeatherApiParser.parseHourlyModels(buildForecastJson(includeIsDay = false), "2026-12-23T22:00", true)
        assertTrue(rowsDay[0].isDay)
    }

    @Test
    fun parsesEnsembleFiftyOneMembersWithNulls() {
        val hourly = JSONObject()
            .put("time", TestFixtures.jsonArray("2026-12-23T22:00", "2026-12-23T23:00"))
            .put("precipitation", TestFixtures.jsonArray(0.2, 0.0))
            .put("precipitation_member01", TestFixtures.jsonArray(0.0, 0.0))
            .put("precipitation_member02", TestFixtures.jsonArray(0.3, null))
            .put("precipitation_member03", TestFixtures.jsonArray(null, 0.0))
        val json = JSONObject().put("hourly", hourly).toString()
        val map = WeatherApiParser.parseEnsemble(json)
        val first = map["2026-12-23T22:00"]!!
        assertEquals(3, first.totalMembers)
        assertEquals(2, first.wetMembers)
        assertEquals(67, first.pctWet)
        val second = map["2026-12-23T23:00"]!!
        assertEquals(3, second.totalMembers)
        assertEquals(0, second.wetMembers)
        assertEquals(0, second.pctWet)

        assertTrue(WeatherApiParser.parseEnsemble("{\"hourly\":{\"time\":[\"t\"]}}").isEmpty())
    }

    @Test
    fun parsesUvPmMapsAndAttachesToHours() {
        val uvJson = JSONObject()
            .put(
                "hourly",
                JSONObject()
                    .put("time", TestFixtures.jsonArray("2026-12-23T22:00", "2026-12-23T23:00"))
                    .put("uv_index", TestFixtures.jsonArray(0.8, null)),
            ).toString()
        val pmJson = JSONObject()
            .put(
                "hourly",
                JSONObject()
                    .put("time", TestFixtures.jsonArray("2026-12-23T22:00", "2026-12-23T23:00"))
                    .put("pm2_5", TestFixtures.jsonArray(33.4, 40.0)),
            ).toString()
        val uvMap = WeatherApiParser.parseUvMap(uvJson)
        val pmMap = WeatherApiParser.parsePm25Map(pmJson)
        assertEquals(0.8, uvMap["2026-12-23T22:00"]!!, 0.0001)
        assertNull(uvMap["2026-12-23T23:00"])
        assertEquals(33, pmMap["2026-12-23T22:00"])
        assertEquals(40, pmMap["2026-12-23T23:00"])

        val rows = WeatherApiParser.attachUvPm(
            listOf(
                TestFixtures.hour("2026-12-23T22:00"),
                TestFixtures.hour("2026-12-23T23:00"),
            ),
            uvMap,
            pmMap,
        )
        assertEquals(0.8, rows[0].uv!!, 0.0001)
        assertEquals(33, rows[0].pm25)
        assertNull(rows[1].uv)
        assertEquals(40, rows[1].pm25)
    }

    @Test
    fun parsesDailyForecastAndSunTimes() {
        val daily = JSONObject()
            .put("time", TestFixtures.jsonArray("2026-12-23", "2026-12-24", "2026-12-25"))
            .put("weather_code", TestFixtures.jsonArray(3, 71, 0))
            .put("temperature_2m_max", TestFixtures.jsonArray(8.2, 5.4, -2.0))
            .put("temperature_2m_min", TestFixtures.jsonArray(1.1, -1.2, -10.5))
            .put("precipitation_probability_max", TestFixtures.jsonArray(19, 50, 0))
            .put("wind_speed_10m_max", TestFixtures.jsonArray(9.4, 20.2, 15.0))
            .put("sunrise", TestFixtures.jsonArray("2026-12-23T07:43", "2026-12-24T07:44", "2026-12-25T07:45"))
            .put("sunset", TestFixtures.jsonArray("2026-12-23T17:18", "2026-12-24T17:19", "2026-12-25T17:20"))
        val json = JSONObject().put("daily", daily).toString()
        val days = WeatherApiParser.parseDaily(json)
        assertEquals(3, days.size)
        assertEquals("2026-12-23", days[0].date)
        assertEquals("수", days[0].weekday)
        assertEquals(3, days[0].weatherCode)
        assertEquals(8.2, days[0].highC, 0.0001)
        assertEquals(1.1, days[0].lowC, 0.0001)
        assertEquals(19, days[0].precipProb)
        assertEquals(9, days[0].windMaxKmh)
        assertEquals("목", days[1].weekday)
        val sun = WeatherApiParser.parseSunTimes(json)
        assertNotNull(sun)
        assertEquals("07:43", sun!!.first)
        assertEquals("17:18", sun.second)
    }

    @Test
    fun findsYesterdaySameHourTemperature() {
        val hourly = JSONObject()
            .put("time", TestFixtures.jsonArray("2026-12-22T21:00", "2026-12-22T22:00", "2026-12-22T23:00"))
            .put("temperature_2m", TestFixtures.jsonArray(4.0, 6.6, 5.0))
        val json = JSONObject().put("hourly", hourly).toString()
        assertEquals(6.6, WeatherApiParser.parseTempAtHour(json, "2026-12-22T22:00")!!, 0.0001)
        assertNull(WeatherApiParser.parseTempAtHour(json, "2026-12-22T20:00"))
    }

    @Test
    fun parsesGeocodingResultsAndNominatimPlaceNames() {
        val geo = JSONObject().put(
            "results",
            TestFixtures.jsonArray(
                JSONObject()
                    .put("name", "수원시")
                    .put("admin1", "경기도")
                    .put("admin2", "팔달구")
                    .put("latitude", 37.2636)
                    .put("longitude", 127.0286),
                JSONObject().put("name", "").put("latitude", 0.0).put("longitude", 0.0),
                JSONObject().put("name", "해운대구").put("admin1", "부산광역시").put("latitude", 35.1631).put("longitude", 129.1636),
            ),
        ).toString()
        val places = WeatherApiParser.parseGeocoding(geo)
        assertEquals(2, places.size)
        assertEquals("수원시 팔달구 경기도", places[0].name)
        assertEquals(37.2636, places[0].lat, 0.0001)
        assertEquals("해운대구 부산광역시", places[1].name)

        val nominatim = JSONObject()
            .put(
                "address",
                JSONObject()
                    .put("quarter", "오목천동")
                    .put("borough", "권선구")
                    .put("city", "수원시"),
            ).toString()
        assertEquals("오목천동", WeatherApiParser.parseNominatimPlace(nominatim))
        assertEquals("권선구", WeatherApiParser.parseNominatimPlace("{\"address\":{\"borough\":\"권선구\"}}"))
        assertNull(WeatherApiParser.parseNominatimPlace("{\"address\":{}}"))

        assertTrue(WeatherApiParser.isUnknownPlaceName(null))
        assertTrue(WeatherApiParser.isUnknownPlaceName("  "))
        assertTrue(WeatherApiParser.isUnknownPlaceName("Unknown"))
        assertTrue(WeatherApiParser.isUnknownPlaceName("N/A"))
        assertFalse(WeatherApiParser.isUnknownPlaceName("고색동"))
    }
}
