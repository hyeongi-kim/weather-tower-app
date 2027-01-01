package com.weathertower.app

import com.weathertower.app.data.FavoritePlace
import com.weathertower.app.data.FavoriteStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteStoreTest {
    @Test
    fun parseFavoritesSkipsInvalidAndDuplicateEntries() {
        val raw = "[" +
            "{\"id\":\"fav_1\",\"name\":\"집\",\"lat\":37.28,\"lon\":126.99}," +
            "{\"id\":\"fav_1\",\"name\":\"중복\",\"lat\":37.1,\"lon\":127.0}," +
            "{\"id\":\"\",\"name\":\"아이디없음\",\"lat\":37.0,\"lon\":127.0}," +
            "{\"id\":\"fav_2\",\"name\":\"회사\",\"lat\":200.0,\"lon\":127.0}," +
            "{\"id\":\"fav_3\",\"name\":\"   \",\"lat\":37.0,\"lon\":127.0}," +
            "{\"id\":\"fav_4\",\"name\":\"강남역\",\"lat\":37.4979,\"lon\":127.0276}" +
            "]"
        val list = FavoriteStore.parseFavorites(raw)
        assertEquals(2, list.size)
        assertEquals("집", list[0].name)
        assertEquals(37.28, list[0].lat, 0.0001)
        assertEquals("강남역", list[1].name)
        assertEquals("fav_4", list[1].id)

        assertTrue(FavoriteStore.parseFavorites(null).isEmpty())
        assertTrue(FavoriteStore.parseFavorites("").isEmpty())
        assertTrue(FavoriteStore.parseFavorites("broken").isEmpty())
        assertTrue(FavoriteStore.parseFavorites("[]").isEmpty())
    }

    @Test
    fun favoritesRoundTripJsonAndCapAtTwenty() {
        val list = (1..25).map { FavoritePlace("fav_$it", "동네$it", 37.0 + it * 0.001, 127.0) }
        val json = FavoriteStore.favoritesToJson(list)
        val parsed = FavoriteStore.parseFavorites(json)
        assertEquals(FavoriteStore.MAX_FAVORITES, parsed.size)
        assertEquals(list[0], parsed[0])
        assertEquals(list[19], parsed[19])
        assertEquals(json, FavoriteStore.favoritesToJson(parsed))
    }

    @Test
    fun targetForResolvesCurrentMissingAndFavorite() {
        val fav = FavoritePlace("fav_a", "회사", 37.5, 127.0)
        val list = listOf(fav)

        val current = FavoriteStore.targetFor(list, FavoriteStore.CURRENT_KEY)
        assertTrue(current.isCurrent)
        assertNull(current.favorite)
        assertEquals(FavoriteStore.CURRENT_KEY, current.key)

        val selected = FavoriteStore.targetFor(list, FavoriteStore.locationKeyFor(fav))
        assertFalse(selected.isCurrent)
        assertEquals(fav, selected.favorite)
        assertEquals("fav:fav_a", selected.key)

        val missing = FavoriteStore.targetFor(list, "fav:missing")
        assertTrue(missing.isCurrent)
        assertEquals(FavoriteStore.CURRENT_KEY, missing.key)

        val nullKey = FavoriteStore.targetFor(list, null)
        assertTrue(nullKey.isCurrent)
    }

    @Test
    fun newIdIsUniqueAndPrefixed() {
        val existing = listOf(FavoritePlace("fav_rs", "집", 37.0, 127.0))
        val id = FavoriteStore.newId(existing, 1000L)
        assertTrue(id.startsWith("fav_"))
        assertFalse(existing.any { it.id == id })
        assertEquals(id, FavoriteStore.newId(existing, 1000L))
    }
}
