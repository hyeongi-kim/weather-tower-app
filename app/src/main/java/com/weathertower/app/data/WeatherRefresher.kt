package com.weathertower.app.data

import android.content.Context
import com.weathertower.app.location.LocationInfo
import com.weathertower.app.location.LocationResolver
import com.weathertower.app.widget.WidgetRenderer
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

object WeatherRefresher {
    data class Outcome(
        val snapshot: WeatherSnapshot?,
        val error: String?,
        val notifications: List<PendingAlert> = emptyList(),
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val inFlight = AtomicBoolean(false)
    private val lock = Any()

    fun isBusy(): Boolean = inFlight.get()

    /**
     * 백그라운드에서 선택된 지역(현재 위치 또는 즐겨찾기)의 날씨를 다시 받아
     * 캐시·위젯을 갱신하고 알림 조건을 검사한다. 이미 갱신 중이면 false.
     */
    fun refresh(context: Context, manual: Boolean, onFinished: ((Outcome) -> Unit)? = null): Boolean {
        val appContext = context.applicationContext
        if (!inFlight.compareAndSet(false, true)) return false
        if (manual) WidgetRenderer.showRefreshing(appContext)
        executor.execute {
            val outcome = try {
                executeRefresh(appContext, checkNotifications = true)
            } catch (t: Throwable) {
                Outcome(WeatherCache.loadSelected(appContext), friendlyError(t))
            } finally {
                inFlight.set(false)
            }
            onFinished?.invoke(outcome)
        }
        return true
    }

    /** WorkManager/앱 내부용 동기 갱신. */
    fun refreshBlocking(context: Context, checkNotifications: Boolean = true): Outcome {
        val appContext = context.applicationContext
        return try {
            executeRefresh(appContext, checkNotifications)
        } catch (t: Throwable) {
            Outcome(WeatherCache.loadSelected(appContext), friendlyError(t))
        }
    }

    private fun executeRefresh(context: Context, checkNotifications: Boolean): Outcome {
        synchronized(lock) {
            val settings = SettingsStore.load(context)
            val favorites = FavoriteStore.load(context)
            val target = FavoriteStore.targetFor(favorites, FavoriteStore.loadSelectedKey(context))
            val favorite = target.favorite
            val location: LocationInfo = if (favorite != null) {
                LocationInfo(favorite.lat, favorite.lon, favorite.name, usedDefault = false)
            } else {
                LocationResolver.resolve(context)
            }
            val locKey = target.key
            val prevCloudPlace = WeatherCache.loadCloudPlace(context, locKey)
            return try {
                val now = System.currentTimeMillis()
                val snapshot = WeatherFetcher.fetch(location, now, settings.toThresholds(), locKey, prevCloudPlace)
                snapshot.radar.cloudPlace?.let { WeatherCache.saveCloudPlace(context, locKey, it, now) }
                WeatherCache.save(context, snapshot)
                WidgetRenderer.updateAll(context, snapshot, refreshing = false)
                val posted = if (checkNotifications) {
                    NotificationHelper.runRules(context, snapshot, settings, System.currentTimeMillis())
                } else {
                    emptyList()
                }
                Outcome(snapshot, null, posted)
            } catch (t: Throwable) {
                val cached = WeatherCache.load(context, locKey)
                val message = friendlyError(t)
                if (cached != null) {
                    val offline = cached.copy(offline = true)
                    WeatherCache.save(context, offline)
                    WidgetRenderer.updateAll(context, offline, refreshing = false)
                    Outcome(offline, message)
                } else {
                    WeatherCache.saveError(context, locKey, message)
                    WidgetRenderer.updateAllSelected(context)
                    Outcome(null, message)
                }
            }
        }
    }

    private fun friendlyError(t: Throwable): String {
        val root = if (t is java.util.concurrent.ExecutionException && t.cause != null) t.cause!! else t
        return when (root) {
            is SocketTimeoutException, is TimeoutException -> "응답 시간 초과"
            is UnknownHostException -> "인터넷 연결 없음"
            is IOException -> {
                val msg = root.message
                if (!msg.isNullOrBlank() && msg.startsWith("HTTP")) "날씨 정보를 받지 못했습니다 ($msg)" else "날씨 정보를 받지 못했습니다"
            }
            else -> "날씨 갱신 실패"
        }
    }
}
