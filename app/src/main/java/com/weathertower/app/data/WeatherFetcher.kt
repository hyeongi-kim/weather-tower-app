package com.weathertower.app.data

import android.graphics.BitmapFactory
import com.weathertower.app.location.LocationInfo
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

object WeatherApi {
    const val USER_AGENT = "WeatherTowerApp/2.3 (Android)"
    const val RADAR_META_URL = "https://api.rainviewer.com/public/weather-maps.json"

    private const val HOURLY_FIELDS = "temperature_2m,relative_humidity_2m," +
        "precipitation_probability,precipitation,wind_speed_10m," +
        "wind_direction_10m,wind_gusts_10m,weather_code,cloud_cover,is_day"
    private const val DAILY_FIELDS = "weather_code,temperature_2m_max,temperature_2m_min," +
        "precipitation_probability_max,wind_speed_10m_max,sunrise,sunset"

    private fun coords(lat: Double, lon: Double): String =
        String.format(Locale.US, "latitude=%.5f&longitude=%.5f", lat, lon)

    fun forecastUrl(lat: Double, lon: Double): String =
        "https://api.open-meteo.com/v1/forecast?${coords(lat, lon)}" +
            "&hourly=$HOURLY_FIELDS&models=${WeatherModels.CSV}&forecast_days=3&timezone=Asia%2FSeoul"

    fun ensembleUrl(lat: Double, lon: Double): String =
        "https://ensemble-api.open-meteo.com/v1/ensemble?${coords(lat, lon)}" +
            "&hourly=precipitation&models=ecmwf_ifs025&forecast_days=3&timezone=Asia%2FSeoul"

    fun uvUrl(lat: Double, lon: Double): String =
        "https://api.open-meteo.com/v1/forecast?${coords(lat, lon)}" +
            "&hourly=uv_index&forecast_days=3&timezone=Asia%2FSeoul"

    fun pm25Url(lat: Double, lon: Double): String =
        "https://air-quality-api.open-meteo.com/v1/air-quality?${coords(lat, lon)}" +
            "&hourly=pm2_5&forecast_days=3&timezone=Asia%2FSeoul"

    fun dailyUrl(lat: Double, lon: Double): String =
        "https://api.open-meteo.com/v1/forecast?${coords(lat, lon)}" +
            "&daily=$DAILY_FIELDS&forecast_days=10&timezone=Asia%2FSeoul"

    fun yesterdayUrl(lat: Double, lon: Double): String =
        "https://api.open-meteo.com/v1/forecast?${coords(lat, lon)}" +
            "&hourly=temperature_2m&past_days=1&forecast_days=1&timezone=Asia%2FSeoul"

    /**
     * 과거~미래 통합 30km 컴퍼스용 Open-Meteo 멀티포인트 배치 요청 1회.
     * 중심 + 10/20/30km × 8방위 = 25개 지점을 comma-separated latitude/longitude 로 보낸다.
     */
    fun compassRainUrl(lat: Double, lon: Double): String {
        val grid = CompassGrid.points(lat, lon)
        val lats = grid.joinToString(",") { String.format(Locale.US, "%.5f", it.lat) }
        val lons = grid.joinToString(",") { String.format(Locale.US, "%.5f", it.lon) }
        return "https://api.open-meteo.com/v1/forecast?latitude=$lats&longitude=$lons" +
            "&hourly=precipitation,precipitation_probability&forecast_days=2&timezone=Asia%2FSeoul"
    }

    /**
     * Windy 공식 무인증 임베드(embed.windy.com) 미래 강수 예보 지도.
     * - calendar=now: 현재 시각에서 시작(자동재생 없이 일시정지 상태)
     * - overlay=rain: 비·눈 강수 예보 레이어(ECMWF)
     * - lang=ko: 한국어 라벨
     * (재생은 play=1 을 넣지 않아 기본 OFF, 앱의 재생 버튼이 #playpause 를 누른다)
     */
    fun windyEmbedUrl(lat: Double, lon: Double, forecastHours: Int? = null): String {
        val calendar = if (forecastHours == null || forecastHours <= 0) "calendar=now" else "calendar=in&forecast=$forecastHours"
        return String.format(
            Locale.US,
            "https://embed.windy.com/embed.html?type=map&location=coordinates" +
                "&metricRain=mm&metricTemp=%%C2%%B0C&metricWind=km/h&zoom=9" +
                "&overlay=rain&product=ecmwf&level=surface" +
                "&lat=%.4f&lon=%.4f&detailLat=%.4f&detailLon=%.4f" +
                "&$calendar&lang=ko",
            lat, lon, lat, lon,
        )
    }

    /** 브라우저로 열기용 Windy 본사이트 강수 레이어 URL. */
    fun windyRainUrl(lat: Double, lon: Double): String =
        String.format(Locale.US, "https://www.windy.com/?rain,%.3f,%.3f,9", lat, lon)

    fun windyUrl(lat: Double, lon: Double): String =
        String.format(Locale.US, "https://www.windy.com/%.3f/%.3f?radar,%.3f,%.3f,9", lat, lon, lat, lon)

    fun rainViewerUrl(lat: Double, lon: Double): String =
        String.format(Locale.US, "https://www.rainviewer.com/map.html?loc=%.3f,%.3f,9&layer=radar&sm=1&sn=1", lat, lon)

    fun getJson(
        url: String,
        timeoutMs: Int = 8000,
        userAgent: String = USER_AGENT,
        accept: String = "application/json",
    ): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = minOf(timeoutMs, 5000)
            readTimeout = timeoutMs
            useCaches = false
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", userAgent)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    fun getBytes(url: String, timeoutMs: Int = 4000, userAgent: String = USER_AGENT): ByteArray {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = minOf(timeoutMs, 5000)
            readTimeout = timeoutMs
            useCaches = false
            setRequestProperty("User-Agent", userAgent)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }
}

object WeatherFetcher {
    private val KST: ZoneId = ZoneId.of("Asia/Seoul")
    private val RADAR_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

    fun fetch(
        location: LocationInfo,
        nowMillis: Long,
        thresholds: AlertThresholds,
        locationKey: String,
        prevCloudPlace: String? = null,
    ): WeatherSnapshot {
        val cutoff = WeatherTime.cutoffHour(nowMillis)
        val fallbackDay = WeatherTime.isDaytimeFallback(nowMillis)
        val lat = location.lat
        val lon = location.lon
        val pool = Executors.newFixedThreadPool(8)
        try {
            val forecastFuture = pool.submit(Callable { WeatherApi.getJson(WeatherApi.forecastUrl(lat, lon), 8000) })
            val ensembleFuture = pool.submit(Callable { runCatching { WeatherApi.getJson(WeatherApi.ensembleUrl(lat, lon), 6000) }.getOrNull() })
            val uvFuture = pool.submit(Callable { runCatching { WeatherApi.getJson(WeatherApi.uvUrl(lat, lon), 5000) }.getOrNull() })
            val pmFuture = pool.submit(Callable { runCatching { WeatherApi.getJson(WeatherApi.pm25Url(lat, lon), 5000) }.getOrNull() })
            val dailyFuture = pool.submit(Callable { runCatching { WeatherApi.getJson(WeatherApi.dailyUrl(lat, lon), 6000) }.getOrNull() })
            val ydayFuture = pool.submit(Callable { runCatching { WeatherApi.getJson(WeatherApi.yesterdayUrl(lat, lon), 5000) }.getOrNull() })
            val radarFuture = pool.submit(Callable { fetchRadar(lat, lon, prevCloudPlace) })
            val compassFutureFuture = pool.submit(Callable {
                runCatching { WeatherApi.getJson(WeatherApi.compassRainUrl(lat, lon), 5500) }.getOrNull()
            })

            val forecastJson = forecastFuture.get(10, TimeUnit.SECONDS)
            val ensembleJson = awaitOrNull(ensembleFuture, 7)
            val uvJson = awaitOrNull(uvFuture, 6)
            val pmJson = awaitOrNull(pmFuture, 6)
            val dailyJson = awaitOrNull(dailyFuture, 7)
            val ydayJson = awaitOrNull(ydayFuture, 6)

            val ensemble = if (ensembleJson != null) WeatherApiParser.parseEnsemble(ensembleJson) else emptyMap()
            var rows = WeatherApiParser.parseHourlyModels(forecastJson, cutoff, fallbackDay, ensemble, 48)
            if (rows.isEmpty()) throw IOException("예보 시간대를 찾지 못했습니다")

            val uvMap = if (uvJson != null) WeatherApiParser.parseUvMap(uvJson) else emptyMap()
            val pmMap = if (pmJson != null) WeatherApiParser.parsePm25Map(pmJson) else emptyMap()
            rows = WeatherApiParser.attachUvPm(rows, uvMap, pmMap)

            val days = if (dailyJson != null) WeatherApiParser.parseDaily(dailyJson) else emptyList()
            val sunTimes = if (dailyJson != null) WeatherApiParser.parseSunTimes(dailyJson) else null
            val yTemp = if (ydayJson != null) {
                WeatherApiParser.parseTempAtHour(ydayJson, WeatherTime.previousDaySameHour(cutoff))
            } else {
                null
            }
            val radar = awaitOrNull(radarFuture, 16) ?: RadarSummary()
            val compassJson = awaitOrNull(compassFutureFuture, 6)
            val rainFuture = if (compassJson != null) {
                CompassForecastParser.parse(compassJson, CompassGrid.points(lat, lon), nowMillis)
            } else {
                CompassForecastParser.unavailable()
            }

            val cur = rows.first()
            val near = rows.take(4)
            val nearProb = near.map { it.avgProb }.average().roundToInt()
            val nearWet = near.maxOf { it.wetModels }
            val modelCount = near.maxOf { it.validModels }.coerceAtLeast(1)

            val condition = WeatherCalculator.skyCondition(
                tempC = cur.tempC,
                wetModels = cur.wetModels,
                averagePrecipitationProbability = cur.avgProb.toDouble(),
                averageCloudCover = cur.cloudCover,
                weatherCodes = cur.weatherCodes,
            )

            val pm25 = pmMap[cutoff] ?: cur.pm25
            val uvIndex = uvMap[cutoff] ?: cur.uv
            val tempNow = cur.tempC
            val yDelta = yTemp?.let { (tempNow - it).roundToInt() }
            val alerts = AlertEvaluator.evaluate(rows, thresholds, tempNow)

            return WeatherSnapshot(
                fetchedAtMillis = System.currentTimeMillis(),
                place = location.place,
                locationKey = locationKey,
                lat = lat,
                lon = lon,
                tempC = tempNow,
                feelsLike60C = cur.wc60,
                condition = condition,
                isDay = cur.isDay,
                precipitationProbability = nearProb,
                wetModels = nearWet,
                modelCount = modelCount,
                windSpeedKmh = cur.windKmh,
                windDirectionDegrees = cur.windDirDeg ?: 0,
                gustMaxKmh = cur.gustKmh ?: cur.windKmh,
                pm25 = pm25,
                pm25Grade = pm25?.let { WeatherCalculator.pm25Grade(it) },
                uvIndex = uvIndex,
                sunrise = sunTimes?.first ?: "07:43",
                sunset = sunTimes?.second ?: "17:18",
                yTemp = yTemp,
                yDelta = yDelta,
                alerts = alerts,
                radar = radar,
                hours = rows,
                days = days,
                offline = false,
                rainFuture = rainFuture,
            )
        } finally {
            pool.shutdownNow()
        }
    }

    private fun <T> awaitOrNull(future: Future<T>, timeoutSeconds: Long): T? {
        return runCatching { future.get(timeoutSeconds, TimeUnit.SECONDS) }.getOrNull()
    }

    private fun fetchRadar(lat: Double, lon: Double, prevCloudPlace: String?): RadarSummary {
        return try {
            val meta = JSONObject(WeatherApi.getJson(WeatherApi.RADAR_META_URL, 3800))
            val host = meta.optString("host")
            val past = meta.optJSONObject("radar")?.optJSONArray("past") ?: return RadarSummary()
            if (host.isEmpty() || past.length() == 0) return RadarSummary()
            // (epochSec, path) 목록. 보통 10분 간격 2시간(12장)이다.
            val frameList = ArrayList<Pair<Long, String>>(past.length())
            for (i in 0 until past.length()) {
                val o = past.optJSONObject(i) ?: continue
                val path = o.optString("path").trim()
                val time = o.optLong("time", 0L)
                if (path.isNotEmpty() && time > 0) frameList += time to path
            }
            if (frameList.isEmpty()) return RadarSummary()
            val latest = frameList.last()
            val previous = if (frameList.size >= 2) frameList[frameList.size - 2] else null

            val frames = scanFrames(
                host = host,
                curPath = latest.second,
                prevPath = previous?.second,
                lat = lat,
                lon = lon,
            ) ?: return RadarSummary()
            val cur = frames.first
            val prevScan = frames.second
            val timeLabel = frameClock(latest.first)

            // 과거 −60분 / −30분 실측 컴퍼스 슬롯(최신 프레임 시각 기준).
            val earlier = if (frameList.size >= 2) frameList.subList(0, frameList.size - 1) else emptyList()
            val frame60 = findNearestPastFrame(earlier, latest.first - 3600L)
            val frame30 = findNearestPastFrame(earlier, latest.first - 1800L)
            val scan60 = frame60?.let { scanSingleFrame(host, it.second, lat, lon, 2600) }
            val scan30 = frame30?.let { scanSingleFrame(host, it.second, lat, lon, 2600) }
            val pastSlots = listOf(
                RadarAnalyzer.makePastSlot(60, frame60?.let { frameClock(it.first) }, scan60),
                RadarAnalyzer.makePastSlot(30, frame30?.let { frameClock(it.first) }, scan30),
                RadarAnalyzer.makePastSlot(0, timeLabel, cur),
            )

            var summary = RadarAnalyzer.buildSummary(true, cur, prevScan, null, timeLabel)
            val needsPlace = summary.echoPct >= RadarAnalyzer.ECHO_MIN_PCT &&
                summary.nearestKm != null &&
                summary.dir != null &&
                summary.dir != RadarAnalyzer.UMBRELLA_OVERHEAD
            if (needsPlace) {
                val coord = RadarAnalyzer.cloudLatLon(lat, lon, summary.nearestDxKm, summary.nearestDyKm, summary.nearestKm)
                if (coord != null) {
                    val raw = Geocoding.reverseRaw(coord.first, coord.second)
                    val resolved = when {
                        raw == null -> null // Nominatim 실패 → 방향·거리 폴백
                        WeatherApiParser.isUnknownPlaceName(raw) -> prevCloudPlace // unknown 방어: 직전 정상 이름 유지
                        else -> raw.trim()
                    }
                    if (resolved != null) {
                        summary = RadarAnalyzer.buildSummary(true, cur, prevScan, resolved, timeLabel)
                    }
                }
            }
            summary.copy(compassPast = pastSlots)
        } catch (t: Throwable) {
            RadarSummary()
        }
    }

    private fun frameClock(epochSec: Long): String =
        Instant.ofEpochSecond(epochSec).atZone(KST).format(RADAR_TIME_FORMAT)

    /** latest 기준 targetEpoch 초에 가장 가까운 과거 프레임(15분 이내 차이만 인정). */
    private fun findNearestPastFrame(
        candidates: List<Pair<Long, String>>,
        targetEpochSec: Long,
    ): Pair<Long, String>? {
        val best = candidates.minByOrNull { kotlin.math.abs(it.first - targetEpochSec) } ?: return null
        return if (kotlin.math.abs(best.first - targetEpochSec) <= 900L) best else null
    }

    /** 한 프레임만 스캔(과거 −60분/−30분 슬롯용). z=7 이 막히면 z=6 폴백. */
    private fun scanSingleFrame(
        host: String,
        radarPath: String,
        lat: Double,
        lon: Double,
        timeoutMs: Int,
    ): RadarAnalyzer.TileScan? {
        for (zoom in RadarAnalyzer.ZOOM_CHAIN) {
            val geo = RadarAnalyzer.geometry(lat, lon, zoom)
            val scan = scanFrame(host, radarPath, geo, timeoutMs)
            if (scan != null) return scan
        }
        return null
    }

    /**
     * 최신·직전(10분 전) 프레임의 30km 반경을 같은 줌으로 스캔한다.
     * RainViewer가 그 줌에 "Zoom Level Not Supported" 오류 타일을 주면 ZOOM_CHAIN의 다음(더 낮은) 줌으로 내려 재시도한다.
     * 모두 오류/실패면 null → 호출부에서 "레이더 확인 불가".
     */
    private fun scanFrames(
        host: String,
        curPath: String,
        prevPath: String?,
        lat: Double,
        lon: Double,
    ): Pair<RadarAnalyzer.TileScan, RadarAnalyzer.TileScan?>? {
        for (zoom in RadarAnalyzer.ZOOM_CHAIN) {
            val geo = RadarAnalyzer.geometry(lat, lon, zoom)
            val cur = scanFrame(host, curPath, geo, 3800) ?: continue
            val prev = prevPath?.let { p -> scanFrame(host, p, geo, 3200) }
            return cur to prev
        }
        return null
    }

    /**
     * 한 프레임의 30km 반경을 스캔한다.
     * 30km 원이 타일 경계에 걸치면 걸치는 타일(보통 1장, 최대 4장)을 이어 붙인 하나의 픽셀판을 만든 뒤 훑는다.
     * @return 오류 타일(미지원 줌)을 받았거나 가운데 타일을 못 받으면 null
     */
    private fun scanFrame(
        host: String,
        radarPath: String,
        geo: RadarAnalyzer.TileGeometry,
        timeoutMs: Int,
    ): RadarAnalyzer.TileScan? {
        val tiles = RadarAnalyzer.neededTiles(geo)
        if (tiles.isEmpty()) return null
        val center = tiles.firstOrNull { it.x == geo.xtile && it.y == geo.ytile } ?: return null
        val tx0 = tiles.minOf { it.x }
        val tx1 = tiles.maxOf { it.x }
        val ty0 = tiles.minOf { it.y }
        val ty1 = tiles.maxOf { it.y }
        val tileSize = RadarAnalyzer.TILE_SIZE
        val canvasW = (tx1 - tx0 + 1) * tileSize
        val canvasH = (ty1 - ty0 + 1) * tileSize
        val canvas = IntArray(canvasW * canvasH)
        for (tile in tiles) {
            val pixels = decodeRadarTile(host, radarPath, geo.zoom, tile, timeoutMs)
            if (pixels == null) {
                if (tile == center) return null
                continue // 가장자리 타일 하나 실패 → 그 구역 표본만 빠지고 계속
            }
            if (RadarAnalyzer.isErrorTile(pixels, tileSize, tileSize)) return null // 오류 타일 → 이 줌 사용 불가
            val ox = (tile.x - tx0) * tileSize
            val oy = (tile.y - ty0) * tileSize
            for (row in 0 until tileSize) {
                System.arraycopy(pixels, row * tileSize, canvas, (oy + row) * canvasW + ox, tileSize)
            }
        }
        val cpx = (geo.xtile - tx0) * tileSize + geo.px
        val cpy = (geo.ytile - ty0) * tileSize + geo.py
        return RadarAnalyzer.scanTile(canvas, canvasW, canvasH, cpx, cpy, geo.radiusPx, geo.kmPerPx)
    }

    /** RainViewer 타일 한 장 → ARGB_8888 픽셀 배열. 256x256이 아니면 null. */
    private fun decodeRadarTile(
        host: String,
        radarPath: String,
        zoom: Int,
        tile: RadarAnalyzer.TileCoord,
        timeoutMs: Int,
    ): IntArray? {
        val url = RadarAnalyzer.tilePath(host, radarPath, zoom, tile.x, tile.y)
        val bytes = runCatching { WeatherApi.getBytes(url, timeoutMs) }.getOrNull() ?: return null
        val bitmap = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: return null
        val width = bitmap.width
        val height = bitmap.height
        if (width != RadarAnalyzer.TILE_SIZE || height != RadarAnalyzer.TILE_SIZE) {
            bitmap.recycle()
            return null
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        return pixels
    }
}
