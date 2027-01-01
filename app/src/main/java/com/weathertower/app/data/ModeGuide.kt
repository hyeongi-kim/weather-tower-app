package com.weathertower.app.data

import kotlin.math.roundToInt

enum class ActivityMode(val id: String, val label: String, val emoji: String) {
    DAILY("daily", "일상", "🚶"),
    RIDE("ride", "라이딩", "🏍️"),
    CAMP("camp", "캠핑", "⛺"),
    FISH("fish", "낚시", "🎣"),
    RUN("run", "러닝", "🏃");

    companion object {
        fun fromId(id: String?): ActivityMode = values().firstOrNull { it.id == id } ?: DAILY
    }
}

data class ModeAdvice(
    val pill: String,
    val keyLabel: String,
    val keyValue: String,
    val strip: String,
    val guides: List<Pair<String, String>>,
)

/** 미니앱의 5가지 활동 모드 맞춤 조언 로직을 8모델+앙상블51 데이터 기준으로 이식. */
object ModeGuide {
    fun build(
        hours: List<HourForecast>,
        pm25: Int?,
        pm25Grade: String?,
        windThresholdKmh: Int = 15,
    ): Map<ActivityMode, ModeAdvice> {
        val r0 = hours.firstOrNull() ?: return fallback()
        val near = hours.take(4)
        val nearAvg = if (near.isNotEmpty()) {
            (near.sumOf { it.avgProb.toDouble() } / near.size).roundToInt()
        } else {
            r0.avgProb
        }
        val nearMaxWet = if (near.isNotEmpty()) near.maxOf { it.wetModels } else r0.wetModels
        val tNow = r0.tempC.roundToInt()
        val wc60 = r0.wc60
        val wind = r0.windKmh
        val gust = r0.gustKmh ?: wind
        val pmText = if (pm25 != null) {
            "${pm25Grade ?: WeatherCalculator.pm25Grade(pm25)}(${pm25})"
        } else {
            pm25Grade ?: "보통"
        }
        val pmHigh = pm25 != null && pm25 >= 30
        val rainWord = when {
            nearAvg >= 40 -> "우산·방수 필수"
            nearAvg >= 20 -> "약한 비 변수 주의"
            else -> "비 걱정 적음"
        }

        return mapOf(
            ActivityMode.DAILY to ModeAdvice(
                pill = when {
                    nearAvg >= 45 -> "🌧️ 비/눈 주의"
                    tNow <= -5 -> "🥶 한파 주의"
                    else -> "✨ 무난해요"
                },
                keyLabel = "일상 체감",
                keyValue = "${tNow}°C",
                strip = "☂️ ${rainWord} (평균 ${nearAvg}% · 8곳 중 ${nearMaxWet}곳 비 예보)",
                guides = listOf(
                    "🧥" to "현재 ${tNow}°C · " + when {
                        tNow <= 0 -> "패딩·방한용품 필수"
                        tNow <= 8 -> "코트·경량패딩 추천"
                        else -> "가벼운 외투 무난"
                    },
                    "😷" to "초미세먼지 ${pmText} · ${if (pmHigh) "외출 시 마스크 권장" else "공기질 무난해요"}",
                    "📊" to "앞으로 4시간 종합 강수 확률 ${nearAvg}% (상세 탭에서 8곳+앙상블51 비교)",
                ),
            ),
            ActivityMode.RIDE to ModeAdvice(
                pill = when {
                    nearAvg >= 35 -> "🌧️ 노면 주의"
                    wc60 <= -8 -> "🥶 결빙·한파"
                    wind >= windThresholdKmh -> "💨 강풍 주의"
                    else -> "🏍️ 주행 무난"
                },
                keyLabel = "60km/h 체감",
                keyValue = "${wc60}°C",
                strip = "🛣️ 종합 비 확률(8모델+앙상블51) ${nearAvg}% · 바람 ${wind}km/h",
                guides = listOf(
                    "🧤" to "60km/h 주행 체감 ${wc60}°C · " +
                        if (wc60 <= -5) "열선장갑·방풍 이너 필수" else "방풍 자켓 + 기모 장갑",
                    "🧊" to if (r0.ice) {
                        "결빙 위험 시간대 — 그늘길·교량 감속 필수!"
                    } else {
                        "노면 결빙 위험 낮음 (아침 그늘은 항상 조심)"
                    },
                    "🛰️" to "강수 확률 평균 ${nearAvg}% · 출발 전 Windy 레이더 1초 확인!",
                ),
            ),
            ActivityMode.CAMP to ModeAdvice(
                pill = if (wind >= windThresholdKmh) "💨 강풍 주의" else "⛺ 설치 무난",
                keyLabel = "바람·풍속",
                keyValue = "${wind}km/h",
                strip = "🌬️ 바람 ${wind}km/h · 강수 평균 ${nearAvg}%",
                guides = listOf(
                    "🛏️" to "기온 ${tNow}°C · " +
                        if (tNow <= 3) "동계 침낭 + 핫팩, 아침 결로 대비" else "기본 침낭 + 바람막이",
                    "💨" to if (wind >= windThresholdKmh) {
                        "바람 강함 — 타프·팩다운 단단히!"
                    } else {
                        "바람 잔잔해서 텐트·타프 설치 무난"
                    },
                    "🥾" to "비·눈 평균 ${nearAvg}% · 산행 시 일몰 시각 미리 체크",
                ),
            ),
            ActivityMode.FISH to ModeAdvice(
                pill = if (wind >= windThresholdKmh) "⚠️ 출조 보류" else "🎣 출조 무난",
                keyLabel = "풍속·돌풍",
                keyValue = "${wind}km/h (돌풍 ${gust})",
                strip = "🌊 바람 ${wind}km/h · 강수 평균 ${nearAvg}%",
                guides = listOf(
                    "🎣" to if (wind >= windThresholdKmh) {
                        "강풍으로 캐스팅·찌 보기 불편"
                    } else {
                        "바람 잔잔해 캐스팅·찌 보기 무난"
                    },
                    "🧊" to if (tNow <= 2) "밤새 손 시림 심함 — 방한장갑·핫팩 챙기기" else "가벼운 방풍 겉옷 추천",
                    "☂️" to "앞으로 4시간 강수 평균 ${nearAvg}%",
                ),
            ),
            ActivityMode.RUN to ModeAdvice(
                pill = when {
                    pmHigh -> "😷 실내 권장"
                    nearAvg >= 45 -> "🌧️ 야외 비 주의"
                    else -> "🏃 야외 무난"
                },
                keyLabel = "호흡기·먼지",
                keyValue = pmText,
                strip = "💨 기온 ${tNow}°C · 초미세먼지 ${pmText}",
                guides = listOf(
                    "🫁" to if (pmHigh) {
                        "초미세먼지 높음 — 고강도 야외 운동 대신 실내 추천"
                    } else {
                        "공기질 괜찮음 — 야외 러닝·자전거 무난"
                    },
                    "🧊" to if (r0.ice) "노면 결빙 위험 — 자전거는 특히 주의!" else "노면 상태 무난",
                    "☂️" to "앞으로 4시간 비 확률 평균 ${nearAvg}%",
                ),
            ),
        )
    }

    private fun fallback(): Map<ActivityMode, ModeAdvice> {
        val modes = ActivityMode.values().associateWith { mode ->
            ModeAdvice(
                pill = "—",
                keyLabel = mode.label,
                keyValue = "—",
                strip = "날씨 데이터를 불러오면 ${mode.label} 맞춤 조언이 여기에 나옵니다.",
                guides = emptyList(),
            )
        }
        return modes
    }
}
