package com.weathertower.app

import com.weathertower.app.data.DayForecast
import com.weathertower.app.data.SkyCondition
import com.weathertower.app.data.WeatherCalculator
import com.weathertower.app.data.WeatherTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherCalculatorTest {
    private val kst = TestFixtures.KST

    @Test
    fun windChillFormulaAt60KmhAndWarmFallback() {
        assertEquals(-6, WeatherCalculator.windChill60(2.0))
        assertEquals(5, WeatherCalculator.windChill60(10.0))
        assertEquals(11, WeatherCalculator.windChill60(11.0))
        assertEquals(12, WeatherCalculator.windChill60(12.4))
        assertEquals(-9, WeatherCalculator.windChill60(0.0))
    }

    @Test
    fun pm25GradesAndUvWordsUseBoundaries() {
        assertEquals("좋음", WeatherCalculator.pm25Grade(0))
        assertEquals("좋음", WeatherCalculator.pm25Grade(15))
        assertEquals("보통", WeatherCalculator.pm25Grade(16))
        assertEquals("보통", WeatherCalculator.pm25Grade(35))
        assertEquals("나쁨", WeatherCalculator.pm25Grade(36))
        assertEquals("나쁨", WeatherCalculator.pm25Grade(75))
        assertEquals("매우나쁨", WeatherCalculator.pm25Grade(76))
        assertEquals("낮음", WeatherCalculator.uvWord(0.0))
        assertEquals("보통", WeatherCalculator.uvWord(3.0))
        assertEquals("높음", WeatherCalculator.uvWord(6.0))
        assertEquals("매우 높음", WeatherCalculator.uvWord(8.0))
        assertEquals("위험", WeatherCalculator.uvWord(11.0))
    }

    @Test
    fun circularMeanHandlesWrapAroundAndWeights() {
        assertEquals(0, WeatherCalculator.circularMeanDegrees(listOf(350.0, 10.0)))
        assertEquals(225, WeatherCalculator.circularMeanDegrees(listOf(225.0)))
        assertEquals(90, WeatherCalculator.circularMeanDegrees(listOf(80.0, 100.0)))
        assertEquals(0, WeatherCalculator.circularMeanDegrees(listOf(0.0, 360.0)) % 360)
        assertEquals(0, WeatherCalculator.weightedCircularMeanDegrees(listOf(350.0 to 1.0, 10.0 to 1.0)))
        assertEquals(225, WeatherCalculator.weightedCircularMeanDegrees(listOf(225.0 to 2.0)))
        // 350(가중 3) + 10(가중 1) -> 355
        assertEquals(355, WeatherCalculator.weightedCircularMeanDegrees(listOf(350.0 to 3.0, 10.0 to 1.0)))
        assertEquals(null, WeatherCalculator.weightedCircularMeanDegrees(emptyList()))
    }

    @Test
    fun directionLabelsFor16And8Points() {
        assertEquals("북", WeatherCalculator.directionLabel(0))
        assertEquals("북동", WeatherCalculator.directionLabel(45))
        assertEquals("남서", WeatherCalculator.directionLabel(225))
        assertEquals("서", WeatherCalculator.directionLabel(270))
        assertEquals("북서", WeatherCalculator.directionLabel(315))
        assertEquals("북", WeatherCalculator.directionLabel(350))
        assertEquals("남", WeatherCalculator.direction8(180))
        assertEquals("동", WeatherCalculator.direction8(90))
        assertEquals("북서", WeatherCalculator.direction8(315))
    }

    @Test
    fun skyConditionDistinguishesClearCloudRainAndSnow() {
        assertEquals(SkyCondition.CLEAR, WeatherCalculator.skyCondition(8.0, 0, 10.0, 20.0, listOf(0, 0, 1, 1)))
        assertEquals(SkyCondition.CLOUDY, WeatherCalculator.skyCondition(8.0, 0, 10.0, 70.0, listOf(2, 3, 2, 3)))
        assertEquals(SkyCondition.RAIN, WeatherCalculator.skyCondition(4.0, 2, 35.0, 80.0, listOf(61, 61, 3, 2)))
        assertEquals(SkyCondition.SNOW, WeatherCalculator.skyCondition(0.0, 2, 40.0, 80.0, listOf(71, 71, 3, 2)))
        assertEquals(SkyCondition.SNOW, WeatherCalculator.skyCondition(3.0, 0, 20.0, 90.0, listOf(71, 71, 3, 2)))
    }

    @Test
    fun skyEmojiAndWeatherCodeEmoji() {
        assertEquals("☀️", WeatherCalculator.skyEmoji(SkyCondition.CLEAR, true))
        assertEquals("🌙", WeatherCalculator.skyEmoji(SkyCondition.CLEAR, false))
        assertEquals("⛅", WeatherCalculator.skyEmoji(SkyCondition.CLOUDY, true))
        assertEquals("🌧️", WeatherCalculator.skyEmoji(SkyCondition.RAIN, true))
        assertEquals("🌨️", WeatherCalculator.skyEmoji(SkyCondition.SNOW, true))
        assertEquals("☀️", WeatherCalculator.weatherCodeEmoji(0))
        assertEquals("🌧️", WeatherCalculator.weatherCodeEmoji(61))
        assertEquals("🌨️", WeatherCalculator.weatherCodeEmoji(71))
        assertEquals("⛈️", WeatherCalculator.weatherCodeEmoji(95))
        assertEquals("🌫️", WeatherCalculator.weatherCodeEmoji(45))
    }

    @Test
    fun dayAdviceFlagsSnowRainColdAndIce() {
        val snow = WeatherCalculator.dayAdvice(DayForecast("2026-12-27", "일", 71, -12.0, -1.0, 50, 12))
        assertEquals("눈", snow.label)
        assertEquals("bad", snow.level)
        assertTrue(snow.note.contains("눈 예보 50%"))

        val rain = WeatherCalculator.dayAdvice(DayForecast("2026-12-26", "토", 61, 3.0, 9.0, 70, 12))
        assertEquals("비", rain.label)
        assertEquals("warn", rain.level)

        val cold = WeatherCalculator.dayAdvice(DayForecast("2026-12-25", "금", 0, -10.0, 2.0, 0, 20))
        assertEquals("한파", cold.label)
        assertEquals("bad", cold.level)

        val icy = WeatherCalculator.dayAdvice(DayForecast("2026-12-24", "목", 1, -1.0, 5.0, 0, 8))
        assertEquals("주의", icy.label)
        assertEquals("warn", icy.level)
        assertTrue(icy.note.contains("결빙"))

        val fine = WeatherCalculator.dayAdvice(DayForecast("2026-12-23", "수", 2, 3.0, 10.0, 10, 8))
        assertEquals("무난", fine.label)
        assertEquals("ok", fine.level)
    }

    @Test
    fun timeHelpersUseSeoulTimezone() {
        val fetched = TestFixtures.millis(2026, 12, 23, 17, 40)
        val sameDay = TestFixtures.millis(2026, 12, 23, 18, 5)
        val nextDay = TestFixtures.millis(2026, 12, 24, 9, 0)
        assertEquals("2026-12-23T18:00", WeatherTime.cutoffHour(sameDay))
        assertEquals("17:40 기준", WeatherTime.updatedLabel(fetched, sameDay))
        assertEquals("12/23 17:40 기준", WeatherTime.updatedLabel(fetched, nextDay))
        assertFalse(WeatherTime.isStale(fetched, fetched + WeatherTime.STALE_AFTER_MS))
        assertTrue(WeatherTime.isStale(fetched, fetched + WeatherTime.STALE_AFTER_MS + 1))
        assertTrue(WeatherTime.isDaytimeFallback(TestFixtures.millis(2026, 12, 23, 12, 0)))
        assertFalse(WeatherTime.isDaytimeFallback(TestFixtures.millis(2026, 12, 23, 21, 0)))
        assertEquals(21, WeatherTime.kstHour(TestFixtures.millis(2026, 12, 23, 21, 30)))
        assertEquals(21 * 60 + 30, WeatherTime.minuteOfDay(TestFixtures.millis(2026, 12, 23, 21, 30)))
        assertEquals("2026-12-23", WeatherTime.kstDate(TestFixtures.millis(2026, 12, 23, 23, 59)))
        assertEquals("2026122323", WeatherTime.hourBucket(TestFixtures.millis(2026, 12, 23, 23, 59)))
        assertEquals("22:10", WeatherTime.clockLabel(TestFixtures.millis(2026, 12, 23, 22, 10)))
        assertEquals("23시", WeatherTime.hourOf("2026-12-23T23:00"))
        assertEquals("12/23 23시", WeatherTime.shortDateTime("2026-12-23T23:00"))
        assertEquals("2026-12-24", WeatherTime.tomorrowDate(TestFixtures.millis(2026, 12, 23, 23, 30)))
        assertEquals("2026-12-24", WeatherTime.tomorrowDate(TestFixtures.millis(2026, 12, 23, 0, 10)))
        assertEquals("목", WeatherTime.weekdayOf("2026-12-24"))
        assertEquals("2026-12-24T01:00", WeatherTime.cutoffPlusHours("2026-12-23T22:00", 3))
        assertEquals("2026-12-22T22:00", WeatherTime.previousDaySameHour("2026-12-23T22:00"))
        assertEquals("23:00", WeatherTime.formatMinuteOfDay(23 * 60))
        assertEquals("07:05", WeatherTime.formatMinuteOfDay(7 * 60 + 5))
        assertEquals("00:00", WeatherTime.formatMinuteOfDay(0))
    }
}
