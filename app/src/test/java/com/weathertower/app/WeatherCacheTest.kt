package com.weathertower.app

import com.weathertower.app.data.AlertSeverity
import com.weathertower.app.data.RadarPoint
import com.weathertower.app.data.SkyCondition
import com.weathertower.app.data.WeatherCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeatherCacheTest {
    private fun richHour(time: String, temp: Double, prob: Int): com.weathertower.app.data.HourForecast =
        TestFixtures.hour(
            time = time,
            tempC = temp,
            avgProb = prob,
            modelProb = prob,
            ensProb = 55,
            ensWet = 28,
            ensTotal = 51,
            wetModels = 2,
            validModels = 8,
            windKmh = 9,
            windDirDeg = 300,
            gustKmh = 18,
            ice = true,
            precipMm = 0.3,
            isDay = false,
            cloudCover = 82.5,
            weatherCodes = listOf(3, 61, 71, 0, 0, 0, 0, 0),
            models = TestFixtures.models(temp = temp, prob = prob, mm = 0.3, wet = prob >= 35),
        ).copy(uv = 0.8, pm25 = 33)

    @Test
    fun snapshotRoundTripPreservesEveryField() {
        val snapshot = TestFixtures.snapshot(
            place = "부산 해운대",
            locationKey = "fav:fav_abc",
            lat = 35.1796,
            lon = 129.0756,
            tempC = -3.4,
            feelsLike60C = -9,
            condition = SkyCondition.SNOW,
            isDay = false,
            precipitationProbability = 41,
            wetModels = 2,
            modelCount = 8,
            windSpeedKmh = 9,
            windDirectionDegrees = 300,
            gustMaxKmh = 18,
            pm25 = 33,
            pm25Grade = "나쁨",
            uvIndex = 0.8,
            sunrise = "07:43",
            sunset = "17:18",
            yTemp = 5.2,
            yDelta = -8,
            alerts = listOf(
                TestFixtures.alert(id = "cold", detail = "기온 -3°C", severity = AlertSeverity.WARN),
                TestFixtures.alert(
                    id = "black_ice",
                    icon = "🧊",
                    title = "블랙아이스",
                    detail = "23시 -1°C · 강수 41%",
                    severity = AlertSeverity.DANGER,
                ),
            ),
            radar = TestFixtures.radar(
                points = listOf(RadarPoint(0.0, -3.0, false), RadarPoint(4.5, 2.0, true)),
                dx = 0.0,
                dy = -3.0,
                prevEchoPct = 1.8,
            ),
            hours = listOf(
                richHour("2026-12-23T22:00", -3.4, 41),
                richHour("2026-12-23T23:00", -4.0, 20),
            ),
            days = listOf(
                TestFixtures.day("2026-12-23", 1.0, 8.0, 3, 19, 9),
                TestFixtures.day("2026-12-24", -1.0, 5.0, 71, 50, 20),
            ),
            offline = true,
        )
        val json = WeatherCache.snapshotToJson(snapshot)
        val restored = WeatherCache.snapshotFromJson(json)
        assertEquals(snapshot, restored)
    }

    @Test
    fun snapshotRoundTripHandlesNullOptionalFields() {
        val snapshot = TestFixtures.snapshot(
            pm25 = null,
            pm25Grade = null,
            uvIndex = null,
            yTemp = null,
            yDelta = null,
            radar = com.weathertower.app.data.RadarSummary(),
            hours = listOf(TestFixtures.hour("2026-12-23T22:00").copy(windDirDeg = null, gustKmh = null)),
        )
        val restored = WeatherCache.snapshotFromJson(WeatherCache.snapshotToJson(snapshot))
        assertEquals(snapshot, restored)
    }

    @Test
    fun corruptedJsonReturnsNull() {
        assertNull(WeatherCache.snapshotFromJson("{not valid"))
        assertNull(WeatherCache.snapshotFromJson(""))
    }
}
