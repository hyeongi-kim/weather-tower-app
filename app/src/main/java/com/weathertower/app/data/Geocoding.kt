package com.weathertower.app.data

import java.net.URLEncoder
import java.util.Locale

/** Nominatim 역지오코딩(비구름 좌표 → 동네 이름) + Open-Meteo 지명 검색(즐겨찾기 추가). */
object Geocoding {
    private const val USER_AGENT = WeatherApi.USER_AGENT

    fun nominatimUrl(lat: Double, lon: Double): String {
        return String.format(
            Locale.US,
            "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=%.5f&lon=%.5f&zoom=14&accept-language=ko",
            lat, lon,
        )
    }

    fun searchUrl(query: String): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        return "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=6&language=ko&format=json"
    }

    /** 원시 응답 문자열(예: "고색동", "unknown")을 돌려준다. 실패하면 null. */
    fun reverseRaw(lat: Double, lon: Double, timeoutMs: Int = 2800): String? {
        return runCatching {
            val json = WeatherApi.getJson(
                nominatimUrl(lat, lon),
                timeoutMs = timeoutMs,
                userAgent = USER_AGENT,
            )
            WeatherApiParser.parseNominatimPlace(json)
        }.getOrNull()
    }

    fun searchPlaces(query: String, timeoutMs: Int = 6000): List<GeoPlace> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return runCatching {
            val json = WeatherApi.getJson(searchUrl(trimmed), timeoutMs = timeoutMs, userAgent = USER_AGENT)
            WeatherApiParser.parseGeocoding(json)
        }.getOrDefault(emptyList())
    }
}
