package com.weathertower.app.data

import android.content.Context
import com.weathertower.app.location.LocationResolver
import org.json.JSONArray
import org.json.JSONObject

object WeatherCache {
    private const val PREFS = "weather_tower_cache"
    private const val K_SNAPSHOTS = "snapshots_json"
    private const val K_ERRORS = "errors_json"
    private const val K_CLOUD_PLACES = "cloud_places_json"
    private const val CLOUD_PLACE_MAX_AGE_MS = 24 * 60 * 60 * 1000L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(context: Context, snapshot: WeatherSnapshot) {
        val p = prefs(context)
        val snapshots = JSONObject(p.getString(K_SNAPSHOTS, null) ?: "{}")
        snapshots.put(snapshot.locationKey, snapshotToJson(snapshot))
        val errors = JSONObject(p.getString(K_ERRORS, null) ?: "{}")
        errors.remove(snapshot.locationKey)
        p.edit()
            .putString(K_SNAPSHOTS, snapshots.toString())
            .putString(K_ERRORS, errors.toString())
            .apply()
    }

    fun load(context: Context, key: String): WeatherSnapshot? {
        val snapshots = JSONObject(prefs(context).getString(K_SNAPSHOTS, null) ?: "{}")
        if (snapshots.isNull(key)) return null
        val raw = snapshots.optString(key, "")
        if (raw.isEmpty()) return null
        return snapshotFromJson(raw)
    }

    fun loadSelected(context: Context): WeatherSnapshot? {
        val favorites = FavoriteStore.load(context)
        val target = FavoriteStore.targetFor(favorites, FavoriteStore.loadSelectedKey(context))
        return load(context, target.key)
    }

    fun saveError(context: Context, key: String, message: String) {
        val p = prefs(context)
        val errors = JSONObject(p.getString(K_ERRORS, null) ?: "{}")
        errors.put(key, message)
        p.edit().putString(K_ERRORS, errors.toString()).apply()
    }

    fun loadError(context: Context, key: String): String? {
        val errors = JSONObject(prefs(context).getString(K_ERRORS, null) ?: "{}")
        if (errors.isNull(key)) return null
        return errors.optString(key, "").takeIf { it.isNotEmpty() }
    }

    fun clearError(context: Context, key: String) {
        val p = prefs(context)
        val errors = JSONObject(p.getString(K_ERRORS, null) ?: "{}")
        if (!errors.has(key)) return
        errors.remove(key)
        p.edit().putString(K_ERRORS, errors.toString()).apply()
    }

    fun loadCloudPlace(context: Context, key: String): String? {
        val all = JSONObject(prefs(context).getString(K_CLOUD_PLACES, null) ?: "{}")
        val item = all.optJSONObject(key) ?: return null
        val place = item.optString("place", "").trim()
        val at = item.optLong("at", 0L)
        if (place.isEmpty()) return null
        if (System.currentTimeMillis() - at > CLOUD_PLACE_MAX_AGE_MS) return null
        return place
    }

    fun saveCloudPlace(context: Context, key: String, place: String, nowMillis: Long) {
        val p = prefs(context)
        val all = JSONObject(p.getString(K_CLOUD_PLACES, null) ?: "{}")
        all.put(key, JSONObject().put("place", place).put("at", nowMillis))
        p.edit().putString(K_CLOUD_PLACES, all.toString()).apply()
    }

    // ---------------------------------------------------------------- pure JSON

    fun snapshotToJson(s: WeatherSnapshot): String {
        val obj = JSONObject()
        obj.put("fetchedAtMillis", s.fetchedAtMillis)
        obj.put("place", s.place)
        obj.put("locationKey", s.locationKey)
        obj.put("lat", s.lat)
        obj.put("lon", s.lon)
        obj.put("tempC", s.tempC)
        obj.put("feelsLike60C", s.feelsLike60C)
        obj.put("condition", s.condition.name)
        obj.put("isDay", s.isDay)
        obj.put("precipitationProbability", s.precipitationProbability)
        obj.put("wetModels", s.wetModels)
        obj.put("modelCount", s.modelCount)
        obj.put("windSpeedKmh", s.windSpeedKmh)
        obj.put("windDirectionDegrees", s.windDirectionDegrees)
        obj.put("gustMaxKmh", s.gustMaxKmh)
        obj.put("pm25", s.pm25 ?: JSONObject.NULL)
        obj.put("pm25Grade", s.pm25Grade ?: JSONObject.NULL)
        obj.put("uvIndex", s.uvIndex ?: JSONObject.NULL)
        obj.put("sunrise", s.sunrise)
        obj.put("sunset", s.sunset)
        obj.put("yTemp", s.yTemp ?: JSONObject.NULL)
        obj.put("yDelta", s.yDelta ?: JSONObject.NULL)
        obj.put("alerts", alertsToJson(s.alerts))
        obj.put("radar", radarToJson(s.radar))
        obj.put("rainFuture", rainFutureToJson(s.rainFuture))
        obj.put("hours", hoursToJson(s.hours))
        obj.put("days", daysToJson(s.days))
        obj.put("offline", s.offline)
        return obj.toString()
    }

    fun snapshotFromJson(raw: String): WeatherSnapshot? {
        return runCatching {
            val obj = JSONObject(raw)
            val condition = runCatching {
                SkyCondition.valueOf(obj.optString("condition", SkyCondition.CLEAR.name))
            }.getOrDefault(SkyCondition.CLEAR)
            WeatherSnapshot(
                fetchedAtMillis = obj.optLong("fetchedAtMillis"),
                place = obj.optString("place", LocationResolver.DEFAULT_PLACE),
                locationKey = obj.optString("locationKey", FavoriteStore.CURRENT_KEY),
                lat = obj.optDouble("lat", LocationResolver.DEFAULT_LAT),
                lon = obj.optDouble("lon", LocationResolver.DEFAULT_LON),
                tempC = obj.optDouble("tempC", 0.0),
                feelsLike60C = obj.optInt("feelsLike60C", 0),
                condition = condition,
                isDay = obj.optBoolean("isDay", true),
                precipitationProbability = obj.optInt("precipitationProbability", 0),
                wetModels = obj.optInt("wetModels", 0),
                modelCount = obj.optInt("modelCount", WeatherModels.MODELS.size),
                windSpeedKmh = obj.optInt("windSpeedKmh", 0),
                windDirectionDegrees = obj.optInt("windDirectionDegrees", 0),
                gustMaxKmh = obj.optInt("gustMaxKmh", 0),
                pm25 = optIntOrNull(obj, "pm25"),
                pm25Grade = optStringOrNull(obj, "pm25Grade"),
                uvIndex = optDoubleOrNull(obj, "uvIndex"),
                sunrise = obj.optString("sunrise", "07:43"),
                sunset = obj.optString("sunset", "17:18"),
                yTemp = optDoubleOrNull(obj, "yTemp"),
                yDelta = optIntOrNull(obj, "yDelta"),
                alerts = alertsFromJson(obj.optJSONArray("alerts")),
                radar = radarFromJson(obj.optJSONObject("radar")),
                hours = hoursFromJson(obj.optJSONArray("hours")),
                days = daysFromJson(obj.optJSONArray("days")),
                offline = obj.optBoolean("offline", false),
                rainFuture = rainFutureFromJson(obj.optJSONObject("rainFuture")),
            )
        }.getOrNull()
    }

    private fun alertsToJson(alerts: List<WeatherAlert>): JSONArray {
        val array = JSONArray()
        for (a in alerts) {
            array.put(
                JSONObject()
                    .put("id", a.id)
                    .put("icon", a.icon)
                    .put("title", a.title)
                    .put("detail", a.detail)
                    .put("severity", a.severity.name),
            )
        }
        return array
    }

    private fun alertsFromJson(array: JSONArray?): List<WeatherAlert> {
        if (array == null) return emptyList()
        val out = ArrayList<WeatherAlert>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val severity = runCatching {
                AlertSeverity.valueOf(obj.optString("severity", AlertSeverity.WARN.name))
            }.getOrDefault(AlertSeverity.WARN)
            out += WeatherAlert(
                id = obj.optString("id"),
                icon = obj.optString("icon"),
                title = obj.optString("title"),
                detail = obj.optString("detail"),
                severity = severity,
            )
        }
        return out
    }

    private fun radarToJson(r: RadarSummary): JSONObject {
        val obj = JSONObject()
        obj.put("ok", r.ok)
        obj.put("cloudPlace", r.cloudPlace ?: JSONObject.NULL)
        obj.put("echoPct", r.echoPct)
        obj.put("nearestKm", r.nearestKm ?: JSONObject.NULL)
        obj.put("dir", r.dir ?: JSONObject.NULL)
        obj.put("trend", r.trend ?: JSONObject.NULL)
        obj.put("time", r.time ?: JSONObject.NULL)
        obj.put("summary", r.summary)
        obj.put("oneLine", r.oneLine)
        val points = JSONArray()
        for (p in r.points) {
            points.put(JSONObject().put("x", p.dxKm).put("y", p.dyKm).put("s", p.strong))
        }
        obj.put("points", points)
        obj.put("nearestDxKm", r.nearestDxKm ?: JSONObject.NULL)
        obj.put("nearestDyKm", r.nearestDyKm ?: JSONObject.NULL)
        obj.put("prevEchoPct", r.prevEchoPct ?: JSONObject.NULL)
        obj.put("strong", r.strong)
        val pastArray = JSONArray()
        for (slot in r.compassPast) pastArray.put(pastSlotToJson(slot))
        obj.put("compassPast", pastArray)
        return obj
    }

    private fun pastSlotToJson(slot: PastRadarSlot): JSONObject {
        val points = JSONArray()
        for (p in slot.points) {
            points.put(JSONObject().put("x", p.dxKm).put("y", p.dyKm).put("s", p.strong))
        }
        return JSONObject()
            .put("minutesAgo", slot.minutesAgo)
            .put("timeLabel", slot.timeLabel ?: JSONObject.NULL)
            .put("ok", slot.ok)
            .put("echoPct", slot.echoPct)
            .put("nearestKm", slot.nearestKm ?: JSONObject.NULL)
            .put("nearestDxKm", slot.nearestDxKm ?: JSONObject.NULL)
            .put("nearestDyKm", slot.nearestDyKm ?: JSONObject.NULL)
            .put("dir", slot.dir ?: JSONObject.NULL)
            .put("strong", slot.strong)
            .put("summary", slot.summary)
            .put("points", points)
    }

    private fun pastSlotFromJson(obj: JSONObject?): PastRadarSlot {
        if (obj == null) return PastRadarSlot(minutesAgo = 0)
        val points = ArrayList<RadarPoint>()
        val array = obj.optJSONArray("points")
        if (array != null) {
            for (i in 0 until array.length()) {
                val p = array.optJSONObject(i) ?: continue
                points += RadarPoint(p.optDouble("x", 0.0), p.optDouble("y", 0.0), p.optBoolean("s", false))
            }
        }
        return PastRadarSlot(
            minutesAgo = obj.optInt("minutesAgo", 0),
            timeLabel = optStringOrNull(obj, "timeLabel"),
            ok = obj.optBoolean("ok", false),
            points = points,
            echoPct = obj.optDouble("echoPct", 0.0),
            nearestKm = optDoubleOrNull(obj, "nearestKm"),
            nearestDxKm = optDoubleOrNull(obj, "nearestDxKm"),
            nearestDyKm = optDoubleOrNull(obj, "nearestDyKm"),
            dir = optStringOrNull(obj, "dir"),
            strong = obj.optBoolean("strong", false),
            summary = obj.optString("summary", "레이더 자료 없음"),
        )
    }

    private fun rainFutureToJson(f: FutureRainForecast): JSONObject {
        val slots = JSONArray()
        for (slot in f.slots) {
            val points = JSONArray()
            for (p in slot.points) {
                points.put(
                    JSONObject()
                        .put("x", p.dxKm)
                        .put("y", p.dyKm)
                        .put("mm", p.precipMm)
                        .put("pr", p.prob),
                )
            }
            slots.put(
                JSONObject()
                    .put("hoursAhead", slot.hoursAhead)
                    .put("timeLabel", slot.timeLabel ?: JSONObject.NULL)
                    .put("ok", slot.ok)
                    .put("maxPrecipMm", slot.maxPrecipMm)
                    .put("maxProb", slot.maxProb)
                    .put("nearestKm", slot.nearestKm ?: JSONObject.NULL)
                    .put("nearestDxKm", slot.nearestDxKm ?: JSONObject.NULL)
                    .put("nearestDyKm", slot.nearestDyKm ?: JSONObject.NULL)
                    .put("dir", slot.dir ?: JSONObject.NULL)
                    .put("summary", slot.summary)
                    .put("points", points),
            )
        }
        return JSONObject().put("ok", f.ok).put("slots", slots)
    }

    private fun rainFutureFromJson(obj: JSONObject?): FutureRainForecast {
        if (obj == null) return FutureRainForecast()
        val slots = ArrayList<FutureRainSlot>()
        val array = obj.optJSONArray("slots")
        if (array != null) {
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val points = ArrayList<FutureRainPoint>()
                val pointArray = o.optJSONArray("points")
                if (pointArray != null) {
                    for (j in 0 until pointArray.length()) {
                        val p = pointArray.optJSONObject(j) ?: continue
                        points += FutureRainPoint(
                            dxKm = p.optDouble("x", 0.0),
                            dyKm = p.optDouble("y", 0.0),
                            precipMm = p.optDouble("mm", 0.0),
                            prob = p.optInt("pr", 0),
                        )
                    }
                }
                slots += FutureRainSlot(
                    hoursAhead = o.optInt("hoursAhead", 0),
                    timeLabel = optStringOrNull(o, "timeLabel"),
                    ok = o.optBoolean("ok", false),
                    points = points,
                    maxPrecipMm = o.optDouble("maxPrecipMm", 0.0),
                    maxProb = o.optInt("maxProb", 0),
                    nearestKm = optDoubleOrNull(o, "nearestKm"),
                    nearestDxKm = optDoubleOrNull(o, "nearestDxKm"),
                    nearestDyKm = optDoubleOrNull(o, "nearestDyKm"),
                    dir = optStringOrNull(o, "dir"),
                    summary = o.optString("summary", "예보 · 불러오지 못했어요"),
                )
            }
        }
        return FutureRainForecast(ok = obj.optBoolean("ok", false), slots = slots)
    }

    private fun radarFromJson(obj: JSONObject?): RadarSummary {
        if (obj == null) return RadarSummary()
        val points = ArrayList<RadarPoint>()
        val array = obj.optJSONArray("points")
        if (array != null) {
            for (i in 0 until array.length()) {
                val p = array.optJSONObject(i) ?: continue
                points += RadarPoint(p.optDouble("x", 0.0), p.optDouble("y", 0.0), p.optBoolean("s", false))
            }
        }
        return RadarSummary(
            ok = obj.optBoolean("ok", false),
            cloudPlace = optStringOrNull(obj, "cloudPlace"),
            echoPct = obj.optDouble("echoPct", 0.0),
            nearestKm = optDoubleOrNull(obj, "nearestKm"),
            dir = optStringOrNull(obj, "dir"),
            trend = optStringOrNull(obj, "trend"),
            time = optStringOrNull(obj, "time"),
            summary = obj.optString("summary", "레이더 확인 불가"),
            oneLine = obj.optString("oneLine", "레이더 확인 불가"),
            points = points,
            nearestDxKm = optDoubleOrNull(obj, "nearestDxKm"),
            nearestDyKm = optDoubleOrNull(obj, "nearestDyKm"),
            prevEchoPct = optDoubleOrNull(obj, "prevEchoPct"),
            strong = obj.optBoolean("strong", false),
            compassPast = pastSlotsFromJson(obj.optJSONArray("compassPast")),
        )
    }

    private fun pastSlotsFromJson(array: JSONArray?): List<PastRadarSlot> {
        if (array == null) return emptyList()
        val out = ArrayList<PastRadarSlot>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            out += pastSlotFromJson(o)
        }
        return out
    }

    private fun hoursToJson(hours: List<HourForecast>): JSONArray {
        val array = JSONArray()
        for (h in hours) {
            val models = JSONArray()
            for (m in h.models) {
                models.put(
                    JSONObject()
                        .put("label", m.label)
                        .put("tempC", m.tempC ?: JSONObject.NULL)
                        .put("precipMm", m.precipMm ?: JSONObject.NULL)
                        .put("prob", m.prob ?: JSONObject.NULL)
                        .put("wet", m.wet),
                )
            }
            array.put(
                JSONObject()
                    .put("time", h.time)
                    .put("tempC", h.tempC)
                    .put("modelProb", h.modelProb)
                    .put("avgProb", h.avgProb)
                    .put("ensProb", h.ensProb ?: JSONObject.NULL)
                    .put("ensWet", h.ensWet)
                    .put("ensTotal", h.ensTotal)
                    .put("wetModels", h.wetModels)
                    .put("validModels", h.validModels)
                    .put("windKmh", h.windKmh)
                    .put("windDirDeg", h.windDirDeg ?: JSONObject.NULL)
                    .put("gustKmh", h.gustKmh ?: JSONObject.NULL)
                    .put("wc60", h.wc60)
                    .put("ice", h.ice)
                    .put("precipMm", h.precipMm)
                    .put("isDay", h.isDay)
                    .put("cloudCover", h.cloudCover)
                    .put("weatherCodes", JSONArray(h.weatherCodes))
                    .put("uv", h.uv ?: JSONObject.NULL)
                    .put("pm25", h.pm25 ?: JSONObject.NULL)
                    .put("models", models),
            )
        }
        return array
    }

    private fun hoursFromJson(array: JSONArray?): List<HourForecast> {
        if (array == null) return emptyList()
        val out = ArrayList<HourForecast>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val models = ArrayList<ModelHour>()
            val modelArray = obj.optJSONArray("models")
            if (modelArray != null) {
                for (j in 0 until modelArray.length()) {
                    val m = modelArray.optJSONObject(j) ?: continue
                    models += ModelHour(
                        label = m.optString("label"),
                        tempC = optDoubleOrNull(m, "tempC"),
                        precipMm = optDoubleOrNull(m, "precipMm"),
                        prob = optIntOrNull(m, "prob"),
                        wet = m.optBoolean("wet", false),
                    )
                }
            }
            val codes = ArrayList<Int>()
            val codeArray = obj.optJSONArray("weatherCodes")
            if (codeArray != null) {
                for (k in 0 until codeArray.length()) codes += codeArray.optInt(k, 0)
            }
            out += HourForecast(
                time = obj.optString("time"),
                tempC = obj.optDouble("tempC", 0.0),
                modelProb = obj.optInt("modelProb", 0),
                avgProb = obj.optInt("avgProb", 0),
                ensProb = optIntOrNull(obj, "ensProb"),
                ensWet = obj.optInt("ensWet", 0),
                ensTotal = obj.optInt("ensTotal", 0),
                wetModels = obj.optInt("wetModels", 0),
                validModels = obj.optInt("validModels", 0),
                windKmh = obj.optInt("windKmh", 0),
                windDirDeg = optIntOrNull(obj, "windDirDeg"),
                gustKmh = optIntOrNull(obj, "gustKmh"),
                wc60 = obj.optInt("wc60", 0),
                ice = obj.optBoolean("ice", false),
                precipMm = obj.optDouble("precipMm", 0.0),
                isDay = obj.optBoolean("isDay", true),
                cloudCover = obj.optDouble("cloudCover", 0.0),
                weatherCodes = codes,
                uv = optDoubleOrNull(obj, "uv"),
                pm25 = optIntOrNull(obj, "pm25"),
                models = models,
            )
        }
        return out
    }

    private fun daysToJson(days: List<DayForecast>): JSONArray {
        val array = JSONArray()
        for (d in days) {
            array.put(
                JSONObject()
                    .put("date", d.date)
                    .put("weekday", d.weekday)
                    .put("weatherCode", d.weatherCode)
                    .put("lowC", d.lowC)
                    .put("highC", d.highC)
                    .put("precipProb", d.precipProb)
                    .put("windMaxKmh", d.windMaxKmh),
            )
        }
        return array
    }

    private fun daysFromJson(array: JSONArray?): List<DayForecast> {
        if (array == null) return emptyList()
        val out = ArrayList<DayForecast>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            out += DayForecast(
                date = obj.optString("date"),
                weekday = obj.optString("weekday"),
                weatherCode = obj.optInt("weatherCode", 0),
                lowC = obj.optDouble("lowC", 0.0),
                highC = obj.optDouble("highC", 0.0),
                precipProb = obj.optInt("precipProb", 0),
                windMaxKmh = obj.optInt("windMaxKmh", 0),
            )
        }
        return out
    }

    private fun optIntOrNull(obj: JSONObject, key: String): Int? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.optInt(key)
    }

    private fun optDoubleOrNull(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val value = obj.optDouble(key, Double.NaN)
        return if (value.isNaN()) null else value
    }

    private fun optStringOrNull(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.optString(key)
    }
}
