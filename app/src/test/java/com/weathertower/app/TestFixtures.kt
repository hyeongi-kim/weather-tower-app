package com.weathertower.app

import com.weathertower.app.data.AlertSeverity
import com.weathertower.app.data.DayForecast
import com.weathertower.app.data.FutureRainForecast
import com.weathertower.app.data.HourForecast
import com.weathertower.app.data.ModelHour
import com.weathertower.app.data.NotificationKind
import com.weathertower.app.data.PastRadarSlot
import com.weathertower.app.data.PendingAlert
import com.weathertower.app.data.RadarPoint
import com.weathertower.app.data.RadarSummary
import com.weathertower.app.data.SkyCondition
import com.weathertower.app.data.WeatherAlert
import com.weathertower.app.data.WeatherSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId
import java.time.ZonedDateTime

object TestFixtures {
    val KST: ZoneId = ZoneId.of("Asia/Seoul")

    fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, KST).toInstant().toEpochMilli()

    fun jsonArray(vararg values: Any?): JSONArray {
        val array = JSONArray()
        for (v in values) array.put(v ?: JSONObject.NULL)
        return array
    }

    fun models(
        temp: Double = 5.0,
        prob: Int? = 0,
        mm: Double = 0.0,
        wet: Boolean = false,
        labels: List<String> = listOf("ECMWF", "UKMO", "JMA", "ICON", "GEM", "GFS", "MF", "KNMI"),
    ): List<ModelHour> = labels.map { label ->
        ModelHour(label, temp, mm, prob, wet)
    }

    fun hour(
        time: String,
        tempC: Double = 5.0,
        avgProb: Int = 0,
        modelProb: Int = avgProb,
        ensProb: Int? = null,
        ensWet: Int = 0,
        ensTotal: Int = 0,
        wetModels: Int = 0,
        validModels: Int = 8,
        windKmh: Int = 5,
        windDirDeg: Int? = 225,
        gustKmh: Int? = 10,
        wc60: Int = com.weathertower.app.data.WeatherCalculator.windChill60(tempC),
        ice: Boolean = false,
        precipMm: Double = 0.0,
        isDay: Boolean = true,
        cloudCover: Double = 40.0,
        weatherCodes: List<Int> = listOf(1, 1, 1, 1, 1, 1, 1, 1),
        models: List<ModelHour> = models(temp = tempC, prob = if (avgProb > 0) avgProb else 0),
    ): HourForecast = HourForecast(
        time = time,
        tempC = tempC,
        modelProb = modelProb,
        avgProb = avgProb,
        ensProb = ensProb,
        ensWet = ensWet,
        ensTotal = ensTotal,
        wetModels = wetModels,
        validModels = validModels,
        windKmh = windKmh,
        windDirDeg = windDirDeg,
        gustKmh = gustKmh,
        wc60 = wc60,
        ice = ice,
        precipMm = precipMm,
        isDay = isDay,
        cloudCover = cloudCover,
        weatherCodes = weatherCodes,
        uv = null,
        pm25 = null,
        models = models,
    )

    fun day(
        date: String,
        low: Double = 1.0,
        high: Double = 8.0,
        code: Int = 1,
        prob: Int = 10,
        wind: Int = 8,
        weekday: String = "목",
    ): DayForecast = DayForecast(date, weekday, code, low, high, prob, wind)

    fun alert(
        id: String = "cold",
        icon: String = "🥶",
        title: String = "한파",
        detail: String = "기온 -6°C",
        severity: AlertSeverity = AlertSeverity.WARN,
    ): WeatherAlert = WeatherAlert(id, icon, title, detail, severity)

    fun radar(
        ok: Boolean = true,
        cloudPlace: String? = "고색동",
        echoPct: Double = 3.0,
        nearestKm: Double? = 3.0,
        dir: String? = "남",
        trend: String? = "steady",
        time: String? = "22:10",
        summary: String = "고색동 쪽(남 3km) 강수 구름 (범위 3.0% · 정체)",
        oneLine: String = "고색동 쪽 남 3km · 정체",
        points: List<RadarPoint> = listOf(RadarPoint(0.0, -3.0, false)),
        dx: Double? = 0.0,
        dy: Double? = -3.0,
        prevEchoPct: Double? = 3.0,
        compassPast: List<PastRadarSlot> = emptyList(),
    ): RadarSummary = RadarSummary(
        ok = ok,
        cloudPlace = cloudPlace,
        echoPct = echoPct,
        nearestKm = nearestKm,
        dir = dir,
        trend = trend,
        time = time,
        summary = summary,
        oneLine = oneLine,
        points = points,
        nearestDxKm = dx,
        nearestDyKm = dy,
        prevEchoPct = prevEchoPct,
        strong = false,
        compassPast = compassPast,
    )

    fun snapshot(
        fetchedAtMillis: Long = millis(2026, 12, 23, 22, 10),
        place: String = "서울 시청",
        locationKey: String = "current",
        lat: Double = 37.5665,
        lon: Double = 126.9780,
        tempC: Double = 5.0,
        feelsLike60C: Int = -2,
        condition: SkyCondition = SkyCondition.CLOUDY,
        isDay: Boolean = false,
        precipitationProbability: Int = 10,
        wetModels: Int = 0,
        modelCount: Int = 8,
        windSpeedKmh: Int = 5,
        windDirectionDegrees: Int = 225,
        gustMaxKmh: Int = 12,
        pm25: Int? = 33,
        pm25Grade: String? = "나쁨",
        uvIndex: Double? = 0.4,
        sunrise: String = "07:43",
        sunset: String = "17:18",
        yTemp: Double? = 5.0,
        yDelta: Int? = 0,
        alerts: List<WeatherAlert> = emptyList(),
        radar: RadarSummary = radar(),
        hours: List<HourForecast> = listOf(
            hour("2026-12-23T22:00"),
            hour("2026-12-23T23:00"),
            hour("2026-12-24T00:00"),
            hour("2026-12-24T01:00"),
        ),
        days: List<DayForecast> = listOf(day("2026-12-23", 1.0, 8.0), day("2026-12-24", -1.0, 5.0)),
        offline: Boolean = false,
        rainFuture: FutureRainForecast = FutureRainForecast(),
    ): WeatherSnapshot = WeatherSnapshot(
        fetchedAtMillis, place, locationKey, lat, lon, tempC, feelsLike60C, condition, isDay,
        precipitationProbability, wetModels, modelCount, windSpeedKmh, windDirectionDegrees,
        gustMaxKmh, pm25, pm25Grade, uvIndex, sunrise, sunset, yTemp, yDelta, alerts, radar,
        hours, days, offline, rainFuture,
    )

    fun pending(
        kind: NotificationKind = NotificationKind.RAIN_3H,
        key: String = "rain3h|37.28,127.00|2026-12-23T23:00|2",
        title: String = "🌧️ 3시간 안 비·눈",
        body: String = "23시 · 2/8곳",
        urgent: Boolean = false,
    ): PendingAlert = PendingAlert(kind, key, title, body, urgent)
}
