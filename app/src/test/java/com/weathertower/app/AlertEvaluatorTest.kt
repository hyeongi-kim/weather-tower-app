package com.weathertower.app

import com.weathertower.app.data.AlertEvaluator
import com.weathertower.app.data.AlertSeverity
import com.weathertower.app.data.AlertThresholds
import com.weathertower.app.data.WeatherAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertEvaluatorTest {
    private val thresholds = AlertThresholds()

    private fun ids(alerts: List<WeatherAlert>): List<String> = alerts.map { it.id }

    @Test
    fun calmWeatherProducesNoAlerts() {
        val hours = listOf(
            TestFixtures.hour("2026-12-23T22:00", tempC = 8.0, windKmh = 5, avgProb = 10),
            TestFixtures.hour("2026-12-23T23:00", tempC = 7.0, windKmh = 6, avgProb = 10),
        )
        assertTrue(AlertEvaluator.evaluate(hours, thresholds).isEmpty())
        assertEquals(AlertSeverity.NONE, AlertEvaluator.topSeverity(emptyList()))
    }

    @Test
    fun coldWaveTriggersAtMinusFiveAndDangerAtMinusTen() {
        val warn = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T22:00", tempC = -5.0, windKmh = 5)),
            thresholds,
        )
        assertEquals(1, warn.size)
        assertEquals(AlertEvaluator.ID_COLD, warn[0].id)
        assertEquals(AlertSeverity.WARN, warn[0].severity)
        assertTrue(warn[0].badgeText().contains("한파"))
        assertTrue(warn[0].badgeText().contains("-5°C"))
        assertFalse(AlertEvaluator.isUrgent(warn[0]))

        val danger = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T22:00", tempC = -11.0, windKmh = 5)),
            thresholds,
        )
        assertEquals(AlertSeverity.DANGER, danger.first { it.id == AlertEvaluator.ID_COLD }.severity)
        assertTrue(AlertEvaluator.isUrgent(danger.first { it.id == AlertEvaluator.ID_COLD }))

        // 지금은 5°C라도 3시간 안에 -5°C가 오면 한파 배지
        val future = AlertEvaluator.evaluate(
            listOf(
                TestFixtures.hour("2026-12-23T22:00", tempC = 5.0),
                TestFixtures.hour("2026-12-24T01:00", tempC = -5.2),
                TestFixtures.hour("2026-12-24T02:00", tempC = -4.0),
            ),
            thresholds,
        )
        assertTrue(ids(future).contains(AlertEvaluator.ID_COLD))

        // 4시간 뒤 -8°C는 3시간 창 밖
        val later = AlertEvaluator.evaluate(
            listOf(
                TestFixtures.hour("2026-12-23T22:00", tempC = 5.0),
                TestFixtures.hour("2026-12-23T23:00", tempC = 4.0),
                TestFixtures.hour("2026-12-24T00:00", tempC = 3.0),
                TestFixtures.hour("2026-12-24T01:00", tempC = 2.0),
                TestFixtures.hour("2026-12-24T02:00", tempC = -8.0),
            ),
            thresholds,
        )
        assertFalse(ids(later).contains(AlertEvaluator.ID_COLD))
    }

    @Test
    fun strongWindUsesConfigurableThreshold() {
        val warn = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T22:00", tempC = 8.0, windKmh = 15, gustKmh = 24)),
            thresholds,
        )
        val wind = warn.first { it.id == AlertEvaluator.ID_WIND }
        assertEquals(AlertSeverity.WARN, wind.severity)
        assertTrue(wind.badgeText().contains("15km/h"))
        assertTrue(wind.badgeText().contains("돌풍 24km/h"))

        val danger = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T22:00", tempC = 8.0, windKmh = 30, gustKmh = 40)),
            AlertThresholds(windKmh = 15),
        )
        assertEquals(AlertSeverity.DANGER, danger.first { it.id == AlertEvaluator.ID_WIND }.severity)

        val custom = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T22:00", tempC = 8.0, windKmh = 18, gustKmh = 20)),
            AlertThresholds(windKmh = 20),
        )
        assertFalse(ids(custom).contains(AlertEvaluator.ID_WIND))
    }

    @Test
    fun blackIceNeedsLowTemperatureAndWetSignal() {
        val warn = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T23:00", tempC = 0.5, wetModels = 2, avgProb = 10)),
            thresholds,
        )
        val iceWarn = warn.first { it.id == AlertEvaluator.ID_BLACK_ICE }
        assertEquals(AlertSeverity.WARN, iceWarn.severity)
        assertTrue(AlertEvaluator.isUrgent(iceWarn))

        val danger = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T23:00", tempC = 0.0, wetModels = 1, avgProb = 40)),
            thresholds,
        )
        val iceDanger = danger.first { it.id == AlertEvaluator.ID_BLACK_ICE }
        assertEquals(AlertSeverity.DANGER, iceDanger.severity)

        val dry = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T23:00", tempC = 0.5, wetModels = 0, avgProb = 0)),
            thresholds,
        )
        assertFalse(ids(dry).contains(AlertEvaluator.ID_BLACK_ICE))

        val warm = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T23:00", tempC = 1.6, wetModels = 3, avgProb = 40)),
            thresholds,
        )
        assertFalse(ids(warm).contains(AlertEvaluator.ID_BLACK_ICE))
    }

    @Test
    fun heavyRainAndHeavySnowUseSeverityBands() {
        val rainWarn = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T23:00", tempC = 6.0, wetModels = 4, avgProb = 80)),
            thresholds,
        )
        val rain = rainWarn.first { it.id == AlertEvaluator.ID_HEAVY_RAIN }
        assertEquals(AlertSeverity.WARN, rain.severity)
        assertTrue(rain.badgeText().contains("호우"))

        val rainDanger = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T23:00", tempC = 6.0, wetModels = 5, avgProb = 90)),
            thresholds,
        )
        assertEquals(AlertSeverity.DANGER, rainDanger.first { it.id == AlertEvaluator.ID_HEAVY_RAIN }.severity)

        val snow = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T23:00", tempC = -1.0, wetModels = 4, avgProb = 70)),
            thresholds,
        )
        val snowAlert = snow.first { it.id == AlertEvaluator.ID_HEAVY_SNOW }
        assertEquals(AlertSeverity.WARN, snowAlert.severity)
        assertTrue(snowAlert.badgeText().contains("대설"))
        assertEquals(AlertSeverity.DANGER, snow.first { it.id == AlertEvaluator.ID_BLACK_ICE }.severity)
        assertFalse(ids(snow).contains(AlertEvaluator.ID_HEAVY_RAIN))
    }

    @Test
    fun alertsSortDangerFirstAndHelpersPickTop() {
        val alerts = AlertEvaluator.evaluate(
            listOf(TestFixtures.hour("2026-12-23T22:00", tempC = -11.0, windKmh = 16, gustKmh = 20)),
            thresholds,
        )
        assertEquals(AlertEvaluator.ID_COLD, alerts[0].id)
        assertEquals(AlertSeverity.DANGER, alerts[0].severity)
        assertTrue(alerts.any { it.id == AlertEvaluator.ID_WIND && it.severity == AlertSeverity.WARN })
        assertEquals(AlertSeverity.DANGER, AlertEvaluator.topSeverity(alerts))
        assertEquals(AlertEvaluator.ID_COLD, AlertEvaluator.top(alerts)!!.id)
    }
}
