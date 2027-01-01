package com.weathertower.app.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LocationInfo(
    val lat: Double,
    val lon: Double,
    val place: String,
    val usedDefault: Boolean,
)

object LocationResolver {
    // 위치 권한이 없을 때 쓰는 공개 기준점(수원시청). 개인 위치가 아닌 공공 좌표다.
    const val DEFAULT_LAT = 37.2636
    const val DEFAULT_LON = 127.0286
    const val DEFAULT_PLACE = "수원"

    private const val PREFS_NAME = "weather_tower_location"
    private const val KEY_PLACE_LAT = "place_lat"
    private const val KEY_PLACE_LON = "place_lon"
    private const val KEY_PLACE_NAME = "place_name"
    private const val SAME_PLACE_DEGREES = 0.0015

    fun hasLocationPermission(context: Context): Boolean {
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    /** 마지막 알려진 위치(권한 없으면 기본 수원). 백그라운드 위치 권한은 요구하지 않는다. */
    fun resolve(context: Context): LocationInfo {
        if (!hasLocationPermission(context)) return defaultLocation()
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return defaultLocation()

        val candidates = mutableListOf<Location>()
        val providers = runCatching { locationManager.getProviders(true) }.getOrDefault(emptyList())
        val allProviders = (providers + LocationManager.GPS_PROVIDER +
            LocationManager.NETWORK_PROVIDER + LocationManager.PASSIVE_PROVIDER).distinct()
        for (provider in allProviders) {
            val location = runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull()
            if (location != null) candidates += location
        }
        val best = candidates.maxByOrNull { it.time } ?: return defaultLocation()
        val place = placeNameFor(context, best.latitude, best.longitude)
        return LocationInfo(
            lat = best.latitude,
            lon = best.longitude,
            place = place,
            usedDefault = false,
        )
    }

    fun defaultLocation(): LocationInfo = LocationInfo(
        lat = DEFAULT_LAT,
        lon = DEFAULT_LON,
        place = DEFAULT_PLACE,
        usedDefault = true,
    )

    fun hasLastKnownLocation(context: Context): Boolean {
        if (!hasLocationPermission(context)) return false
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return false
        val providers = runCatching { locationManager.getProviders(true) }.getOrDefault(emptyList())
        return (providers + LocationManager.GPS_PROVIDER +
            LocationManager.NETWORK_PROVIDER + LocationManager.PASSIVE_PROVIDER)
            .distinct()
            .any { provider ->
                runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull() != null
            }
    }

    private fun placeNameFor(context: Context, lat: Double, lon: Double): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_PLACE_LAT) && prefs.contains(KEY_PLACE_LON)) {
            val cachedLat = prefs.getFloat(KEY_PLACE_LAT, 0f).toDouble()
            val cachedLon = prefs.getFloat(KEY_PLACE_LON, 0f).toDouble()
            val cachedName = prefs.getString(KEY_PLACE_NAME, null)
            if (!cachedName.isNullOrBlank() &&
                abs(cachedLat - lat) <= SAME_PLACE_DEGREES &&
                abs(cachedLon - lon) <= SAME_PLACE_DEGREES
            ) {
                return cachedName
            }
        }

        val place = reverseGeocode(context, lat, lon) ?: fallbackPlaceName(lat, lon)
        prefs.edit()
            .putFloat(KEY_PLACE_LAT, lat.toFloat())
            .putFloat(KEY_PLACE_LON, lon.toFloat())
            .putString(KEY_PLACE_NAME, place)
            .apply()
        return place
    }

    private fun reverseGeocode(context: Context, lat: Double, lon: Double): String? {
        if (!Geocoder.isPresent()) return null
        return runCatching {
            val geocoder = Geocoder(context, Locale.KOREAN)
            @Suppress("DEPRECATION")
            val addresses: List<Address>? = geocoder.getFromLocation(lat, lon, 1)
            addresses?.firstOrNull()?.let { formatAddress(it) }
        }.getOrNull()
    }

    private fun formatAddress(address: Address): String? {
        val cityRaw = address.locality ?: address.subAdminArea ?: address.adminArea
        val city = cityRaw?.split(" ")?.firstOrNull()?.removeSuffix("시")?.trim()?.takeIf { it.isNotBlank() }
        val dong = listOf(address.subLocality, address.thoroughfare, address.featureName)
            .filterNotNull()
            .firstOrNull { it.endsWith("동") || it.endsWith("읍") || it.endsWith("면") }
        val local = address.subLocality ?: address.thoroughfare ?: address.featureName
        return when {
            city != null && dong != null -> "$city $dong"
            city != null && !local.isNullOrBlank() -> "$city $local"
            !local.isNullOrBlank() -> local
            city != null -> city
            else -> null
        }
    }

    private fun fallbackPlaceName(lat: Double, lon: Double): String {
        if (distanceKm(lat, lon, DEFAULT_LAT, DEFAULT_LON) <= 5.0) return DEFAULT_PLACE
        if (lat in 37.20..37.35 && lon in 126.90..127.10) return "수원"
        return "현재 위치"
    }

    private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusKm = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return earthRadiusKm * 2 * atan2(sqrt(a), sqrt(1 - a))
    }
}
