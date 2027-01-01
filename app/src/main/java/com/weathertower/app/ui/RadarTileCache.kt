package com.weathertower.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.weathertower.app.data.RadarAnalyzer
import com.weathertower.app.data.WeatherApi
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 레이더 지도 타일(베이스 지도 · 지명 라벨 · RainViewer 레이더 프레임) 메모리 캐시 + 비동기 다운로드.
 *
 * - 같은 타일은 한 번만 내려받는다(in-flight 중복 요청 무시, 실패한 타일은 RETRY_BACKOFF_MS 동안 재시도 안 함).
 * - 레이더 타일이 RainViewer "Zoom Level Not Supported" 오류 타일이면(isErrorTile) 캐시하지 않고
 *   errorTile=true 로 알려 준다 → RadarMapView가 z=6으로 폴백하거나 "레이더 확인 불가"를 표시한다.
 * - 완료 알림(onTileDone)은 메인 스레드에서 부른다.
 */
object RadarTileCache {
    private const val MAX_BYTES = 18 * 1024 * 1024
    private const val RETRY_BACKOFF_MS = 40_000L
    private const val TIMEOUT_MS = 6000

    class TileResult(val key: String, val radar: Boolean, val errorTile: Boolean)

    private val cache = object : LruCache<String, Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val inFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val failedAt = ConcurrentHashMap<String, Long>()
    private val executor = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 메인 스레드에서 호출된다. */
    @Volatile
    var onTileDone: ((TileResult) -> Unit)? = null

    fun peek(key: String): Bitmap? = cache.get(key)

    fun request(key: String, url: String, radar: Boolean, sampleSize: Int = 1) {
        if (cache.get(key) != null) return
        if (inFlight.contains(key)) return
        val failed = failedAt[key]
        if (failed != null && System.currentTimeMillis() - failed < RETRY_BACKOFF_MS) return
        if (!inFlight.add(key)) return
        executor.execute {
            var bitmap: Bitmap? = null
            var errorTile = false
            try {
                val bytes = WeatherApi.getBytes(url, TIMEOUT_MS, WeatherApi.USER_AGENT)
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = if (sampleSize >= 2) 2 else 1
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                if (decoded != null) {
                    if (radar) {
                        val w = decoded.width
                        val h = decoded.height
                        val pixels = IntArray(w * h)
                        decoded.getPixels(pixels, 0, w, 0, 0, w, h)
                        if (RadarAnalyzer.isErrorTile(pixels, w, h)) {
                            errorTile = true
                            decoded.recycle()
                        } else {
                            bitmap = decoded
                        }
                    } else {
                        bitmap = decoded
                    }
                }
            } catch (_: Throwable) {
            }
            inFlight.remove(key)
            if (bitmap != null) {
                cache.put(key, bitmap)
                failedAt.remove(key)
            } else if (!errorTile) {
                failedAt[key] = System.currentTimeMillis()
            }
            mainHandler.post { onTileDone?.invoke(TileResult(key, radar, errorTile)) }
        }
    }

    /** 지도 메타가 새로 들어오면 이전 실패 기록은 버린다(네트워크 일시 오류 복구). */
    fun clearFailures() {
        failedAt.clear()
    }

    fun clearAll() {
        cache.evictAll()
        failedAt.clear()
    }
}
