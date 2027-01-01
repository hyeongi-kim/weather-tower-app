package com.weathertower.app

import com.weathertower.app.data.AlertSeverity
import com.weathertower.app.data.SkyCondition
import com.weathertower.app.data.WeatherAlert
import com.weathertower.app.data.WeatherCalculator
import com.weathertower.app.data.WeatherTextFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherTextFormatTest {
    private val snapshot = TestFixtures.snapshot(
        place = "서울 시청",
        tempC = -6.4,
        feelsLike60C = -12,
        condition = SkyCondition.SNOW,
        isDay = true,
        precipitationProbability = 28,
        wetModels = 2,
        modelCount = 8,
        pm25 = 18,
        pm25Grade = "보통",
        uvIndex = 1.4,
        yTemp = 5.0,
        yDelta = 2,
        alerts = listOf(
            WeatherAlert("cold", "🥶", "한파", "기온 -6°C", AlertSeverity.WARN),
            WeatherAlert("black_ice", "🧊", "블랙아이스", "23시 -1°C · 강수 40%", AlertSeverity.DANGER),
        ),
        radar = TestFixtures.radar(oneLine = "고색동 쪽 남 3km · 정체"),
    )
    private val now = TestFixtures.millis(2026, 12, 23, 18, 5)

    @Test
    fun formatsWidgetAndHeroTextsInKorean() {
        assertEquals("-6°C", WeatherTextFormat.temperature(snapshot))
        assertEquals("비 28% · 8곳 중 2곳 비", WeatherTextFormat.precipitation(snapshot))
        assertEquals("60km/h 체감 -12°C", WeatherTextFormat.feelsLike(snapshot))
        assertEquals("PM2.5 18 보통 · UV 1.4", WeatherTextFormat.air(snapshot))
        assertEquals("📡 고색동 쪽 남 3km · 정체", WeatherTextFormat.radarLine(snapshot))
        assertEquals("🥶 한파 · 기온 -6°C", WeatherTextFormat.alertBadge(snapshot))
        assertEquals(
            "🥶 한파 · 기온 -6°C · 🧊 블랙아이스 · 23시 -1°C · 강수 40%",
            WeatherTextFormat.alertsInline(snapshot.alerts),
        )
        assertEquals("📍 서울 시청", WeatherTextFormat.place(snapshot))
        assertEquals("어제(5°C)보다 +2°C 포근", WeatherTextFormat.delta(snapshot))
        assertEquals("어제(5°C)보다 -3°C 추움", WeatherTextFormat.delta(snapshot.copy(yDelta = -3)))
        assertEquals("어제(5°C)보다 0°C 비슷", WeatherTextFormat.delta(snapshot.copy(yDelta = 0)))
        assertEquals("어제 대비 정보 없음", WeatherTextFormat.delta(snapshot.copy(yTemp = null)))
        assertEquals("🥶 한파 · 기온 -6°C", WeatherTextFormat.widgetStatusLine(snapshot))
    }

    @Test
    fun hidesUvAtNightAndFallsBackToPmStatusWithoutAlerts() {
        val night = snapshot.copy(isDay = false)
        assertNull(WeatherTextFormat.uv(night))
        assertEquals("PM2.5 18 보통", WeatherTextFormat.air(night))
        assertFalse(WeatherTextFormat.air(night).contains("UV"))

        val noAlerts = snapshot.copy(alerts = emptyList())
        assertEquals("🌿 PM2.5 18 보통", WeatherTextFormat.widgetStatusLine(noAlerts))
        assertNull(WeatherTextFormat.alertBadge(noAlerts))

        val noPm = snapshot.copy(pm25 = null, pm25Grade = null)
        assertEquals("PM2.5 — · UV 1.4", WeatherTextFormat.air(noPm))
    }

    @Test
    fun updatedLabelShowsOfflineAndRefreshingStates() {
        val fetched = TestFixtures.millis(2026, 12, 23, 17, 40)
        val snap = snapshot.copy(fetchedAtMillis = fetched)
        assertEquals("17:40 기준", WeatherTextFormat.updated(snap, now))
        assertEquals("갱신 중…", WeatherTextFormat.updated(snap, now, refreshing = true))
        assertEquals("(오프라인) 17:40 기준", WeatherTextFormat.updated(snap.copy(offline = true), now))
        assertTrue(WeatherCalculator.skyEmoji(snap.condition, snap.isDay) == "🌨️")
    }
}
