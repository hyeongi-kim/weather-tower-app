package com.weathertower.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class LocationTarget(
    val key: String,
    val favorite: FavoritePlace?,
    val isCurrent: Boolean,
)

object FavoriteStore {
    private const val PREFS = "weather_tower_favorites"
    private const val KEY_FAVORITES = "favorites_json"
    private const val KEY_SELECTED = "selected_key"
    const val CURRENT_KEY = "current"
    const val FAVORITE_PREFIX = "fav:"
    const val MAX_FAVORITES = 20

    fun locationKeyFor(favorite: FavoritePlace): String = "$FAVORITE_PREFIX${favorite.id}"

    /** 즐겨찾기 JSON 파싱. 잘못된 항목은 건너뛰고, id 중복은 첫 번째만 남긴다. */
    fun parseFavorites(raw: String?): List<FavoritePlace> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val seen = HashSet<String>()
            val out = ArrayList<FavoritePlace>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val name = obj.optString("name").trim()
                if (id.isEmpty() || name.isEmpty() || !seen.add(id)) continue
                val lat = obj.optDouble("lat", Double.NaN)
                val lon = obj.optDouble("lon", Double.NaN)
                if (lat.isNaN() || lon.isNaN() || lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
                out += FavoritePlace(id, name, lat, lon)
                if (out.size >= MAX_FAVORITES) break
            }
            out
        }.getOrDefault(emptyList())
    }

    fun favoritesToJson(list: List<FavoritePlace>): String {
        val array = JSONArray()
        for (f in list.take(MAX_FAVORITES)) {
            array.put(
                JSONObject()
                    .put("id", f.id)
                    .put("name", f.name)
                    .put("lat", f.lat)
                    .put("lon", f.lon),
            )
        }
        return array.toString()
    }

    fun newId(existing: List<FavoritePlace>, nowMillis: Long = System.currentTimeMillis()): String {
        val used = existing.map { it.id }.toSet()
        var n = 0
        while (true) {
            val candidate = "fav_" + nowMillis.toString(36) + (if (n == 0) "" else "_$n")
            if (candidate !in used) return candidate
            n++
        }
    }

    fun findSelected(favorites: List<FavoritePlace>, selectedKey: String?): FavoritePlace? {
        if (selectedKey == null || !selectedKey.startsWith(FAVORITE_PREFIX)) return null
        val id = selectedKey.removePrefix(FAVORITE_PREFIX)
        return favorites.firstOrNull { it.id == id }
    }

    fun targetFor(favorites: List<FavoritePlace>, selectedKey: String?): LocationTarget {
        val favorite = findSelected(favorites, selectedKey)
        return if (favorite != null) {
            LocationTarget(locationKeyFor(favorite), favorite, isCurrent = false)
        } else {
            LocationTarget(CURRENT_KEY, null, isCurrent = true)
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): List<FavoritePlace> =
        parseFavorites(prefs(context).getString(KEY_FAVORITES, null))

    fun save(context: Context, list: List<FavoritePlace>) {
        prefs(context).edit().putString(KEY_FAVORITES, favoritesToJson(list)).apply()
    }

    fun loadSelectedKey(context: Context): String =
        prefs(context).getString(KEY_SELECTED, CURRENT_KEY) ?: CURRENT_KEY

    fun saveSelectedKey(context: Context, key: String) {
        prefs(context).edit().putString(KEY_SELECTED, key).apply()
    }

    fun addFavorite(context: Context, name: String, lat: Double, lon: Double): FavoritePlace? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val list = load(context).toMutableList()
        if (list.size >= MAX_FAVORITES) return null
        val favorite = FavoritePlace(newId(list), trimmed, lat, lon)
        list += favorite
        save(context, list)
        return favorite
    }

    fun removeFavorite(context: Context, id: String) {
        val list = load(context).filterNot { it.id == id }
        save(context, list)
        val selected = loadSelectedKey(context)
        if (selected == "$FAVORITE_PREFIX$id") saveSelectedKey(context, CURRENT_KEY)
    }
}
