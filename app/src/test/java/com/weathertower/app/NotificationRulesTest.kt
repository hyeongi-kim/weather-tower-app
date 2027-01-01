package com.weathertower.app

import com.weathertower.app.data.AlertHistory
import com.weathertower.app.data.AppSettings
import com.weathertower.app.data.DndWindow
import com.weathertower.app.data.HourForecast
import com.weathertower.app.data.ModelHour
import com.weathertower.app.data.NotificationKind
import com.weathertower.app.data.NotificationRules
import com.weathertower.app.data.WeatherModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationRulesTest {
    private val now = TestFixtures.millis(2026, 12, 23, 22, 10) // 22:10 KST

    private fun rainModels(wetCount: Int, prob: Int = 40, mm: Double = 0.1): List<ModelHour> =
        WeatherModels.LABELS.mapIndexed { index, label ->
            val wet = index < wetCount
            ModelHour(
                label = label,
                tempC = 5.0,
                precipMm = if (wet) mm else 0.0,
                prob = if (wet) prob else 0,
                wet = wet,
            )
        }

    private fun quietSettings(settings: AppSettings = AppSettings()): AppSettings =
        settings.copy(briefingEnabled = false)

    @Test
    fun dndWindowHandlesOvernightAndDaytimeRanges() {
        // 23:00~07:00
        assertTrue(DndWindow.isActive(23 * 60 + 30, 23 * 60, 7 * 60))
        assertTrue(DndWindow.isActive(0, 23 * 60, 7 * 60))
        assertTrue(DndWindow.isActive(6 * 60 + 59, 23 * 60, 7 * 60))
        assertFalse(DndWindow.isActive(7 * 60, 23 * 60, 7 * 60))
        assertFalse(DndWindow.isActive(12 * 60, 23 * 60, 7 * 60))
        assertFalse(DndWindow.isActive(22 * 60 + 59, 23 * 60, 7 * 60))
        // 09:00~18:00
        assertTrue(DndWindow.isActive(9 * 60, 9 * 60, 18 * 60))
        assertFalse(DndWindow.isActive(18 * 60, 9 * 60, 18 * 60))
        // 같은 시각이면 방해금지 없음
        assertFalse(DndWindow.isActive(12 * 60, 12 * 60, 12 * 60))
    }

    @Test
    fun alertHistorySuppressesDuplicatesAndSerializes() {
        val history = AlertHistory()
        assertFalse(history.isBlocked("k1", now))
        history.mark("k1", now)
        assertTrue(history.isBlocked("k1", now + 60_000L))
        assertTrue(history.isBlocked("k1", now + AlertHistory.DEFAULT_WINDOW_MS - 1))
        assertFalse(history.isBlocked("k1", now + AlertHistory.DEFAULT_WINDOW_MS))
        assertFalse(history.isBlocked("k2", now))

        val restored = AlertHistory.fromJson(history.toJson())
        assertTrue(restored.isBlocked("k1", now + 1000L))

        val garbage = AlertHistory.fromJson("not-json")
        assertFalse(garbage.isBlocked("k1", now))
        assertEquals(0, AlertHistory.fromJson(null).size())

        val older = AlertHistory()
        older.mark("old", now - AlertHistory.PRUNE_WINDOW_MS - 1)
        older.mark("fresh", now)
        older.prune(now)
        assertEquals(1, older.size())
        assertFalse(older.isBlocked("old", now))
        assertTrue(older.isBlocked("fresh", now))
    }

    @Test
    fun threeHourRainRuleTriggersOnAgreeingModelsOrThreshold() {
        val hours = listOf(
            TestFixtures.hour("2026-12-23T22:00", tempC = 5.0, avgProb = 0, wetModels = 0),
            TestFixtures.hour(
                "2026-12-23T23:00",
                tempC = 5.0,
                avgProb = 15,
                modelProb = 15,
                wetModels = 2,
                precipMm = 0.1,
                models = rainModels(2),
            ),
            TestFixtures.hour("2026-12-24T00:00", avgProb = 0),
        )
        val snapshot = TestFixtures.snapshot(hours = hours)
        val candidates = NotificationRules.buildCandidates(snapshot, quietSettings(), now)
        val rain = candidates.first { it.kind == NotificationKind.RAIN_3H }
        assertEquals("rain3h|37.57,126.98|2026-12-23T23:00|2", rain.key)
        assertEquals("🌧️ 3시간 안 비·눈", rain.title)
        assertTrue(rain.body.contains("23시"))
        assertTrue(rain.body.contains("2/8곳"))
        assertTrue(rain.body.contains("ECMWF·UKMO"))
        assertTrue(rain.body.contains("종합 15%"))
        assertTrue(rain.body.contains("예상 0.1mm"))
        assertFalse(rain.urgent)

        // 1곳만 비 예보 + 낮은 확률 → 기본 설정(최소 2곳, 35%)에서는 알림 없음
        val weakHours = listOf(
            TestFixtures.hour("2026-12-23T23:00", avgProb = 10, wetModels = 1, models = rainModels(1)),
        )
        val weak = NotificationRules.buildCandidates(TestFixtures.snapshot(hours = weakHours), quietSettings(), now)
        assertTrue(weak.none { it.kind == NotificationKind.RAIN_3H })

        // 최소 동의 모델 수를 1곳으로 낮추면 같은 시간에 알림
        val single = NotificationRules.buildCandidates(
            TestFixtures.snapshot(hours = weakHours),
            quietSettings(AppSettings(minAgreeModels = 1)),
            now,
        )
        assertTrue(single.any { it.kind == NotificationKind.RAIN_3H })

        // 모델 수는 1곳이지만 강수확률 기준(50%)을 넘으면 알림
        val highProbHours = listOf(
            TestFixtures.hour("2026-12-23T23:00", avgProb = 55, wetModels = 1, models = rainModels(1)),
        )
        val byProb = NotificationRules.buildCandidates(
            TestFixtures.snapshot(hours = highProbHours),
            quietSettings(AppSettings(rainProbThreshold = 50)),
            now,
        )
        assertTrue(byProb.any { it.kind == NotificationKind.RAIN_3H })

        // 3시간 창 밖(4시간 뒤)은 제외
        val lateHours = listOf(
            TestFixtures.hour("2026-12-24T02:00", avgProb = 60, wetModels = 3, models = rainModels(3)),
        )
        val late = NotificationRules.buildCandidates(TestFixtures.snapshot(hours = lateHours), quietSettings(), now)
        assertTrue(late.none { it.kind == NotificationKind.RAIN_3H })

        // 유효 모델이 1곳뿐이면 최소 동의 1곳이어도 알림하지 않음
        val singleValid = listOf(
            TestFixtures.hour(
                "2026-12-23T23:00",
                avgProb = 60,
                wetModels = 1,
                validModels = 1,
                models = rainModels(1),
            ),
        )
        val invalid = NotificationRules.buildCandidates(
            TestFixtures.snapshot(hours = singleValid),
            quietSettings(AppSettings(minAgreeModels = 1)),
            now,
        )
        assertTrue(invalid.none { it.kind == NotificationKind.RAIN_3H })
    }

    @Test
    fun radarRuleTriggersOnlyOnApproachingOrForming() {
        val base = quietSettings(AppSettings(radarEnabled = true))
        val approaching = TestFixtures.snapshot(radar = TestFixtures.radar(trend = "approaching", echoPct = 3.0))
        val hit = NotificationRules.buildCandidates(approaching, base, now)
            .first { it.kind == NotificationKind.RADAR }
        assertEquals("📡 비구름 접근 중", hit.title)
        assertTrue(hit.body.contains("고색동 쪽 남 3km · 정체"))
        assertTrue(hit.body.contains("범위 3.0%"))
        assertEquals("radar|37.57,126.98|approaching|2026122322", hit.key)
        assertFalse(hit.urgent)

        val forming = NotificationRules.buildCandidates(
            TestFixtures.snapshot(radar = TestFixtures.radar(trend = "forming", echoPct = 2.0)),
            base,
            now,
        )
        assertEquals("📡 비구름 새로 발생", forming.first { it.kind == NotificationKind.RADAR }.title)

        val steady = NotificationRules.buildCandidates(
            TestFixtures.snapshot(radar = TestFixtures.radar(trend = "steady")),
            base,
            now,
        )
        assertTrue(steady.none { it.kind == NotificationKind.RADAR })

        val tiny = NotificationRules.buildCandidates(
            TestFixtures.snapshot(radar = TestFixtures.radar(trend = "approaching", echoPct = 1.0)),
            base,
            now,
        )
        assertTrue(tiny.none { it.kind == NotificationKind.RADAR })

        val disabled = NotificationRules.buildCandidates(
            approaching,
            quietSettings(AppSettings(radarEnabled = false)),
            now,
        )
        assertTrue(disabled.none { it.kind == NotificationKind.RADAR })
    }

    @Test
    fun weatherAlertRuleBuildsBadgeNotificationAndUrgency() {
        val settings = quietSettings(AppSettings(alertsEnabled = true))
        val coldSnap = TestFixtures.snapshot(
            tempC = -6.0,
            hours = listOf(TestFixtures.hour("2026-12-23T22:00", tempC = -6.0, windKmh = 5)),
        )
        val cold = NotificationRules.buildCandidates(coldSnap, settings, now)
            .first { it.kind == NotificationKind.WEATHER_ALERT }
        assertTrue(cold.title.contains("한파"))
        assertTrue(cold.title.contains("-6°C"))
        assertTrue(cold.body.contains("안전에 유의"))
        assertFalse(cold.urgent)
        assertEquals("alert|37.57,126.98|cold.WARN.2026-12-23", cold.key)

        val iceSnap = TestFixtures.snapshot(
            tempC = 0.0,
            hours = listOf(TestFixtures.hour("2026-12-23T22:00", tempC = 0.0, wetModels = 2, avgProb = 10)),
        )
        val ice = NotificationRules.buildCandidates(iceSnap, settings, now)
            .first { it.kind == NotificationKind.WEATHER_ALERT }
        assertTrue(ice.urgent)
        assertTrue(ice.title.contains("블랙아이스"))
        assertTrue(ice.key.contains("black_ice.DANGER.2026122322"))

        val disabled = NotificationRules.buildCandidates(coldSnap, quietSettings(AppSettings(alertsEnabled = false)), now)
        assertTrue(disabled.none { it.kind == NotificationKind.WEATHER_ALERT })
    }

    @Test
    fun dailyBriefingFiresOnceInEveningWindowWithTomorrowTips() {
        val hours = listOf(
            TestFixtures.hour("2026-12-23T22:00", tempC = 5.0),
            TestFixtures.hour("2026-12-24T00:00", tempC = -1.0, avgProb = 45, wetModels = 2),
            TestFixtures.hour("2026-12-24T05:00", tempC = -3.0, avgProb = 20),
        )
        val snapshot = TestFixtures.snapshot(hours = hours)
        val settings = AppSettings(briefingEnabled = true, radarEnabled = false, alertsEnabled = false, rain3hEnabled = false)

        val evening = TestFixtures.millis(2026, 12, 23, 21, 30)
        val briefing = NotificationRules.buildCandidates(snapshot, settings, evening)
            .first { it.kind == NotificationKind.BRIEFING }
        assertEquals("🛵 내일 날씨 브리핑", briefing.title)
        assertEquals("briefing|37.57,126.98|2026-12-24", briefing.key)
        assertTrue(briefing.body.contains("내일(목)"))
        assertTrue(briefing.body.contains("최저 -3°C"))
        assertTrue(briefing.body.contains("최고 -1°C"))
        assertTrue(briefing.body.contains("비·눈 최대 45%"))
        assertTrue(briefing.body.contains("8곳 중 2곳"))
        assertTrue(briefing.body.contains("패딩·장갑"))
        assertTrue(briefing.body.contains("우산 챙기기"))
        assertTrue(briefing.body.contains("결빙 주의"))
        assertFalse(briefing.urgent)

        // 23:59까지는 허용, 낮 시간과 자정 이후엔 없음
        val lateNight = TestFixtures.millis(2026, 12, 23, 23, 50)
        assertTrue(
            NotificationRules.buildCandidates(snapshot, settings, lateNight).any { it.kind == NotificationKind.BRIEFING },
        )
        val afternoon = TestFixtures.millis(2026, 12, 23, 18, 0)
        assertTrue(
            NotificationRules.buildCandidates(snapshot, settings, afternoon).none { it.kind == NotificationKind.BRIEFING },
        )
        val nextDay = TestFixtures.millis(2026, 12, 24, 0, 30)
        assertTrue(
            NotificationRules.buildCandidates(snapshot, settings, nextDay).none { it.kind == NotificationKind.BRIEFING },
        )
        // 브리핑 끄면 없음
        assertTrue(
            NotificationRules.buildCandidates(snapshot, settings.copy(briefingEnabled = false), evening)
                .none { it.kind == NotificationKind.BRIEFING },
        )
    }

    @Test
    fun dndFilterAllowsOnlyUrgentWhenEnabled() {
        val nonUrgent = TestFixtures.pending(key = "rain")
        val urgent = TestFixtures.pending(key = "ice", urgent = true)
        val settings = AppSettings(dndEnabled = true, dndStartMinute = 23 * 60, dndEndMinute = 7 * 60, dndAllowUrgent = true)

        // 23:30 → 방해금지 중: 긴급만 남음
        val during = NotificationRules.filterByDnd(listOf(nonUrgent, urgent), settings, 23 * 60 + 30)
        assertEquals(listOf(urgent), during)

        // 긴급 예외 끄면 모두 차단
        assertTrue(
            NotificationRules.filterByDnd(
                listOf(nonUrgent, urgent),
                settings.copy(dndAllowUrgent = false),
                23 * 60 + 30,
            ).isEmpty(),
        )

        // 07:00 정각과 22:59는 방해금지 밖 → 모두 통과
        assertEquals(2, NotificationRules.filterByDnd(listOf(nonUrgent, urgent), settings, 7 * 60).size)
        assertEquals(2, NotificationRules.filterByDnd(listOf(nonUrgent, urgent), settings, 22 * 60 + 59).size)

        // 방해금지 자체를 끄면 모두 통과
        assertEquals(
            2,
            NotificationRules.filterByDnd(listOf(nonUrgent, urgent), settings.copy(dndEnabled = false), 0).size,
        )
    }

    @Test
    fun selectDeliverableAppliesDedupeAndDndTogether() {
        val settings = AppSettings(dndEnabled = true, dndAllowUrgent = true)
        val history = AlertHistory()
        val rain = TestFixtures.pending(key = "rain")
        val ice = TestFixtures.pending(key = "ice", urgent = true)

        history.mark("rain", now)
        val atNight = NotificationRules.selectDeliverable(
            listOf(rain, ice),
            history,
            settings,
            nowMinuteOfDay = 23 * 60 + 30,
            nowMillis = now + 60_000L,
        )
        assertEquals(listOf(ice), atNight)

        val inDaytime = NotificationRules.selectDeliverable(
            listOf(rain, ice),
            history,
            settings,
            nowMinuteOfDay = 10 * 60,
            nowMillis = now + 60_000L,
        )
        assertEquals(listOf(ice), inDaytime)

        val fresh = NotificationRules.selectDeliverable(
            listOf(ice),
            AlertHistory(),
            settings,
            nowMinuteOfDay = 10 * 60,
            nowMillis = now,
        )
        assertEquals(listOf(ice), fresh)
    }
}
