package com.weathertower.app.data

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

data class WeatherModel(
    val label: String,
    val apiName: String,
    val weight: Double,
)

object WeatherModels {
    /** 8개 글로벌 모델 + 동아시아 초기 가중치(미니앱 원본 그대로). */
    val MODELS = listOf(
        WeatherModel("ECMWF", "ecmwf_ifs025", 1.45),
        WeatherModel("UKMO", "ukmo_seamless", 1.20),
        WeatherModel("JMA", "jma_seamless", 1.15),
        WeatherModel("ICON", "icon_seamless", 1.10),
        WeatherModel("GEM", "gem_seamless", 1.00),
        WeatherModel("GFS", "gfs_seamless", 1.00),
        WeatherModel("MF", "meteofrance_seamless", 0.95),
        WeatherModel("KNMI", "knmi_seamless", 0.90),
    )

    val LABELS: List<String> = MODELS.map { it.label }
    val CSV: String = MODELS.joinToString(",") { it.apiName }
}

object WeatherApiParser {
    private const val WET_MM = 0.1
    private const val WET_PROB = 35.0
    private const val DEFAULT_HUMIDITY = 60.0

    /**
     * 시간대별 8모델 예보를 읽어 가중 평균(기온·강수확률·풍속)과 앙상블 51 혼합 종합 확률을 계산한다.
     * - 첫 번째 "cutoffHour 이상" 시간 행부터 최대 maxRows개.
     * - 종합 확률 = 앙상블 51멤버 비율 50% + 8모델 가중 평균 50% (앙상블 값이 없으면 모델 평균만).
     * - 비/눈 판정: 강수량 ≥ 0.1mm 또는 강수확률 ≥ 35%.
     */
    fun parseHourlyModels(
        json: String,
        cutoffHour: String,
        fallbackIsDay: Boolean,
        ensemble: Map<String, EnsemblePoint> = emptyMap(),
        maxRows: Int = 48,
    ): List<HourForecast> {
        val hourly = JSONObject(json).optJSONObject("hourly") ?: return emptyList()
        val times = stringArray(hourly.optJSONArray("time"))
        if (times.isEmpty()) return emptyList()
        val start = times.indexOfFirst { it >= cutoffHour }
        if (start < 0) return emptyList()

        val rows = ArrayList<HourForecast>()
        for (i in start until times.size) {
            if (rows.size >= maxRows) break
            val time = times[i]

            val entries = ArrayList<ModelHour>(WeatherModels.MODELS.size)
            var valid = 0
            var tempWeighted = 0.0
            var tempWeight = 0.0
            var probWeighted = 0.0
            var probWeight = 0.0
            var mmWeighted = 0.0
            var mmWeight = 0.0
            var windWeighted = 0.0
            var windWeight = 0.0
            val dirs = ArrayList<Pair<Double, Double>>()
            val gusts = ArrayList<Double>()
            val humidities = ArrayList<Double>()
            val clouds = ArrayList<Double>()
            val weatherCodes = ArrayList<Int>()
            val dayFlags = ArrayList<Double>()
            var wetModels = 0

            for (model in WeatherModels.MODELS) {
                val api = model.apiName
                val weight = model.weight
                val temp = valueAt(hourly, "temperature_2m_$api", i)
                val mm = valueAt(hourly, "precipitation_$api", i)
                val pp = valueAt(hourly, "precipitation_probability_$api", i)
                val rh = valueAt(hourly, "relative_humidity_2m_$api", i)
                val wind = valueAt(hourly, "wind_speed_10m_$api", i)
                val dir = valueAt(hourly, "wind_direction_10m_$api", i)
                val gust = valueAt(hourly, "wind_gusts_10m_$api", i)
                val cloud = valueAt(hourly, "cloud_cover_$api", i)
                val code = valueAt(hourly, "weather_code_$api", i)
                val isDay = valueAt(hourly, "is_day_$api", i)

                if (cloud != null) clouds += cloud
                if (code != null) weatherCodes += code.roundToInt()
                if (isDay != null) dayFlags += isDay

                if (temp == null) {
                    entries += ModelHour(model.label, null, null, null, false)
                    continue
                }
                valid++
                tempWeighted += temp * weight
                tempWeight += weight
                if (rh != null) humidities += rh
                if (wind != null) {
                    windWeighted += wind * weight
                    windWeight += weight
                }
                if (dir != null) dirs += dir to weight
                if (gust != null) gusts += gust
                if (pp != null) {
                    probWeighted += pp * weight
                    probWeight += weight
                }
                if (mm != null) {
                    mmWeighted += mm * weight
                    mmWeight += weight
                }
                val safeMm = maxOf(0.0, mm ?: 0.0)
                val wet = (mm != null && mm >= WET_MM) || (pp != null && pp >= WET_PROB)
                if (wet) wetModels++
                entries += ModelHour(
                    label = model.label,
                    tempC = round1(temp),
                    precipMm = round1(safeMm),
                    prob = pp?.roundToInt(),
                    wet = wet,
                )
            }

            if (valid == 0) continue

            val tAvg = tempWeighted / tempWeight
            val modelProb = if (probWeight > 0) probWeighted / probWeight else 0.0
            val modelProbInt = modelProb.roundToInt()
            val modelMm = if (mmWeight > 0) mmWeighted / mmWeight else 0.0

            val ens = ensemble[time]
            val avgProb = if (ens != null) {
                ((ens.pctWet * 0.5) + (modelProb * 0.5)).roundToInt()
            } else {
                modelProbInt
            }

            val windAvg = if (windWeight > 0) (windWeighted / windWeight).roundToInt() else 0
            val gustMax = if (gusts.isNotEmpty()) gusts.maxOrNull()!!.roundToInt() else null
            val dirAvg = WeatherCalculator.weightedCircularMeanDegrees(dirs)
            val rhAvg = if (humidities.isNotEmpty()) humidities.average() else DEFAULT_HUMIDITY
            val avgCloud = if (clouds.isNotEmpty()) clouds.average() else 0.0
            val isDay = if (dayFlags.isNotEmpty()) dayFlags.average() >= 0.5 else fallbackIsDay

            rows += HourForecast(
                time = time,
                tempC = round1(tAvg),
                modelProb = modelProbInt,
                avgProb = avgProb,
                ensProb = ens?.pctWet,
                ensWet = ens?.wetMembers ?: 0,
                ensTotal = ens?.totalMembers ?: 0,
                wetModels = wetModels,
                validModels = valid,
                windKmh = windAvg,
                windDirDeg = dirAvg,
                gustKmh = gustMax,
                wc60 = WeatherCalculator.windChill60(tAvg),
                ice = tAvg <= 2.0 && (rhAvg >= 75.0 || wetModels > 0),
                precipMm = round1(modelMm),
                isDay = isDay,
                cloudCover = round1(avgCloud),
                weatherCodes = weatherCodes.toList(),
                uv = null,
                pm25 = null,
                models = entries,
            )
        }
        return rows
    }

    fun parseEnsemble(json: String): Map<String, EnsemblePoint> {
        val out = HashMap<String, EnsemblePoint>()
        val hourly = JSONObject(json).optJSONObject("hourly") ?: return out
        val times = stringArray(hourly.optJSONArray("time"))
        val memberKeys = ArrayList<String>()
        val keys = hourly.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key == "time") continue
            if (key == "precipitation" || key.startsWith("precipitation_member")) {
                memberKeys += key
            }
        }
        if (memberKeys.isEmpty()) return out
        val arrays = memberKeys.map { hourly.optJSONArray(it) }
        for (i in times.indices) {
            var wet = 0
            var total = 0
            for (arr in arrays) {
                if (arr == null || i >= arr.length() || arr.isNull(i)) continue
                total++
                val value = arr.optDouble(i, Double.NaN)
                if (!value.isNaN() && value >= WET_MM) wet++
            }
            if (total > 0) {
                out[times[i]] = EnsemblePoint(
                    pctWet = (wet * 100.0 / total).roundToInt(),
                    wetMembers = wet,
                    totalMembers = total,
                )
            }
        }
        return out
    }

    fun parseUvMap(json: String): Map<String, Double> {
        val out = HashMap<String, Double>()
        val hourly = JSONObject(json).optJSONObject("hourly") ?: return out
        val times = stringArray(hourly.optJSONArray("time"))
        val values = hourly.optJSONArray("uv_index") ?: return out
        for (i in times.indices) {
            if (i >= values.length() || values.isNull(i)) continue
            val value = values.optDouble(i, Double.NaN)
            if (!value.isNaN()) out[times[i]] = value
        }
        return out
    }

    fun parsePm25Map(json: String): Map<String, Int> {
        val out = HashMap<String, Int>()
        val hourly = JSONObject(json).optJSONObject("hourly") ?: return out
        val times = stringArray(hourly.optJSONArray("time"))
        val values = hourly.optJSONArray("pm2_5") ?: return out
        for (i in times.indices) {
            if (i >= values.length() || values.isNull(i)) continue
            val value = values.optDouble(i, Double.NaN)
            if (!value.isNaN()) out[times[i]] = value.roundToInt()
        }
        return out
    }

    fun attachUvPm(
        rows: List<HourForecast>,
        uvMap: Map<String, Double>,
        pmMap: Map<String, Int>,
    ): List<HourForecast> {
        return rows.map { row ->
            val uv = uvMap[row.time]
            val pm = pmMap[row.time]
            if (uv == null && pm == null) row else row.copy(uv = uv ?: row.uv, pm25 = pm ?: row.pm25)
        }
    }

    fun parseDaily(json: String): List<DayForecast> {
        val daily = JSONObject(json).optJSONObject("daily") ?: return emptyList()
        val times = stringArray(daily.optJSONArray("time"))
        val codes = doubleArray(daily.optJSONArray("weather_code"))
        val highs = doubleArray(daily.optJSONArray("temperature_2m_max"))
        val lows = doubleArray(daily.optJSONArray("temperature_2m_min"))
        val probs = doubleArray(daily.optJSONArray("precipitation_probability_max"))
        val winds = doubleArray(daily.optJSONArray("wind_speed_10m_max"))
        val out = ArrayList<DayForecast>()
        for (i in times.indices) {
            val low = lows.getOrNull(i) ?: continue
            val high = highs.getOrNull(i) ?: continue
            val date = times[i]
            out += DayForecast(
                date = date,
                weekday = WeatherTime.weekdayOf(date),
                weatherCode = codes.getOrNull(i)?.roundToInt() ?: 0,
                lowC = low,
                highC = high,
                precipProb = probs.getOrNull(i)?.roundToInt() ?: 0,
                windMaxKmh = winds.getOrNull(i)?.roundToInt() ?: 0,
            )
        }
        return out
    }

    fun parseSunTimes(dailyJson: String): Pair<String, String>? {
        val daily = JSONObject(dailyJson).optJSONObject("daily") ?: return null
        val sunrises = stringArray(daily.optJSONArray("sunrise"))
        val sunsets = stringArray(daily.optJSONArray("sunset"))
        val first = sunrises.firstOrNull() ?: return null
        val last = sunsets.firstOrNull() ?: return null
        return clockPart(first) to clockPart(last)
    }

    private fun clockPart(iso: String): String {
        val t = iso.indexOf('T')
        return if (t >= 0 && iso.length >= t + 6) iso.substring(t + 1, t + 6) else iso
    }

    /** past_days=1 예보에서 "어제 같은 시각"(targetHour 예: 2026-12-22T22:00) 기온을 찾는다. */
    fun parseTempAtHour(json: String, targetHour: String): Double? {
        val hourly = JSONObject(json).optJSONObject("hourly") ?: return null
        val times = stringArray(hourly.optJSONArray("time"))
        val index = times.indexOf(targetHour)
        if (index < 0) return null
        val temps = hourly.optJSONArray("temperature_2m") ?: return null
        if (index >= temps.length() || temps.isNull(index)) return null
        val value = temps.optDouble(index, Double.NaN)
        return if (value.isNaN()) null else value
    }

    fun parseGeocoding(json: String): List<GeoPlace> {
        val results = JSONObject(json).optJSONArray("results") ?: return emptyList()
        val out = ArrayList<GeoPlace>()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val name = item.optString("name").trim()
            val lat = item.optDouble("latitude", Double.NaN)
            val lon = item.optDouble("longitude", Double.NaN)
            if (name.isBlank() || lat.isNaN() || lon.isNaN()) continue
            val admin1 = item.optString("admin1").trim()
            val admin2 = item.optString("admin2").trim()
            val parts = LinkedHashSet<String>()
            parts += name
            if (admin2.isNotBlank() && admin2 != name) parts += admin2
            if (admin1.isNotBlank() && admin1 != name) parts += admin1
            out += GeoPlace(parts.joinToString(" "), lat, lon)
        }
        return out
    }

    /**Nominatim 역지오코딩 응답에서 동네 이름을 뽑는다. (없으면 null)*/
    fun parseNominatimPlace(json: String): String? {
        val address = JSONObject(json).optJSONObject("address") ?: return null
        val keys = listOf("quarter", "neighbourhood", "suburb", "town", "village", "borough", "county", "city")
        for (key in keys) {
            val value = address.optString(key).trim()
            if (value.isNotEmpty()) return value
        }
        return null
    }

    fun isUnknownPlaceName(name: String?): Boolean {
        if (name == null) return true
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return true
        val lowered = trimmed.lowercase()
        return lowered in setOf("unknown", "none", "null", "n/a", "-", "—", "?")
    }

    private fun stringArray(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            out += if (array.isNull(i)) "" else array.optString(i)
        }
        return out
    }

    private fun doubleArray(array: JSONArray?): List<Double?> {
        if (array == null) return emptyList()
        val out = ArrayList<Double?>(array.length())
        for (i in 0 until array.length()) {
            if (array.isNull(i)) {
                out += null
            } else {
                val value = array.optDouble(i, Double.NaN)
                out += if (value.isNaN()) null else value
            }
        }
        return out
    }

    private fun valueAt(hourly: JSONObject, key: String, index: Int): Double? {
        val values = hourly.optJSONArray(key) ?: return null
        if (index < 0 || index >= values.length() || values.isNull(index)) return null
        val value = values.optDouble(index, Double.NaN)
        return if (value.isNaN()) null else value
    }

    private fun round1(value: Double): Double = (value * 10.0).roundToInt() / 10.0
}
