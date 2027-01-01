package com.weathertower.app

import com.weathertower.app.data.ActivityMode
import com.weathertower.app.data.ModeGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeGuideTest {
    @Test
    fun returnsAdviceForAllFiveModes() {
        val hours = listOf(
            TestFixtures.hour("2026-12-23T22:00", tempC = 6.0, avgProb = 10, wetModels = 0, windKmh = 5, gustKmh = 9),
            TestFixtures.hour("2026-12-23T23:00", tempC = 5.0, avgProb = 20, wetModels = 1),
        )
        val map = ModeGuide.build(hours, pm25 = 20, pm25Grade = "보통")
        assertEquals(5, map.size)
        val daily = map[ActivityMode.DAILY]!!
        assertEquals("✨ 무난해요", daily.pill)
        assertEquals("6°C", daily.keyValue)
        assertTrue(daily.strip.contains("평균 15%"))
        assertTrue(daily.strip.contains("8곳 중 1곳"))
        val ride = map[ActivityMode.RIDE]!!
        assertEquals("🏍️ 주행 무난", ride.pill)
        assertEquals("60km/h 체감", ride.keyLabel)
        assertTrue(ride.strip.contains("바람 5km/h"))
        assertEquals(3, ride.guides.size)
        assertEquals("⛺ 설치 무난", map[ActivityMode.CAMP]!!.pill)
        assertEquals("🎣 출조 무난", map[ActivityMode.FISH]!!.pill)
        assertEquals("🏃 야외 무난", map[ActivityMode.RUN]!!.pill)
        assertEquals("보통(20)", map[ActivityMode.RUN]!!.keyValue)
    }

    @Test
    fun flagsWindRainAndDustWhenHarsh() {
        val hours = listOf(
            TestFixtures.hour(
                "2026-12-23T22:00",
                tempC = 0.0,
                avgProb = 50,
                wetModels = 3,
                windKmh = 18,
                gustKmh = 30,
                ice = true,
            ),
        )
        val map = ModeGuide.build(hours, pm25 = 45, pm25Grade = "나쁨")
        assertEquals("🌧️ 비/눈 주의", map[ActivityMode.DAILY]!!.pill)
        assertEquals("🌧️ 노면 주의", map[ActivityMode.RIDE]!!.pill)
        assertEquals("💨 강풍 주의", map[ActivityMode.CAMP]!!.pill)
        assertEquals("⚠️ 출조 보류", map[ActivityMode.FISH]!!.pill)
        assertEquals("😷 실내 권장", map[ActivityMode.RUN]!!.pill)
        assertTrue(map[ActivityMode.RUN]!!.keyValue.contains("나쁨(45)"))
        assertTrue(
            map[ActivityMode.RIDE]!!.guides.any { it.first == "🧊" && it.second.contains("결빙 위험") },
        )
        assertTrue(map[ActivityMode.DAILY]!!.guides.any { it.second.contains("마스크 권장") })

        // 강풍 기준을 25km/h로 올리면 18km/h는 강풍이 아님
        val relaxed = ModeGuide.build(hours, pm25 = 45, pm25Grade = "나쁨", windThresholdKmh = 25)
        assertEquals("⛺ 설치 무난", relaxed[ActivityMode.CAMP]!!.pill)
        assertEquals("🎣 출조 무난", relaxed[ActivityMode.FISH]!!.pill)
    }

    @Test
    fun ridePillShowsBlackIceColdWhenFeelsLikeDropsBelowMinusEight() {
        val hours = listOf(
            TestFixtures.hour("2026-12-23T22:00", tempC = -8.0, avgProb = 0, windKmh = 5, wc60 = -14),
        )
        val map = ModeGuide.build(hours, pm25 = 10, pm25Grade = "좋음")
        assertEquals("🥶 결빙·한파", map[ActivityMode.RIDE]!!.pill)
        assertEquals("-14°C", map[ActivityMode.RIDE]!!.keyValue)
    }

    @Test
    fun emptyHoursFallsBackGracefully() {
        val map = ModeGuide.build(emptyList(), null, null)
        assertEquals(5, map.size)
        assertEquals("—", map[ActivityMode.DAILY]!!.pill)
        assertTrue(map[ActivityMode.RIDE]!!.guides.isEmpty())
    }
}
