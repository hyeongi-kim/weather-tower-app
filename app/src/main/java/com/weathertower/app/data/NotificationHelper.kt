package com.weathertower.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.weathertower.app.MainActivity
import com.weathertower.app.R

object NotificationHelper {
    const val CHANNEL_URGENT = "urgent"
    const val CHANNEL_RAIN = "rain3h"
    const val CHANNEL_DAILY = "daily"
    private const val PREFS = "weather_tower_notify_state"
    private const val KEY_HISTORY = "alert_history"
    private const val REQ_OPEN_APP = 2100

    fun createChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val urgent = NotificationChannel(
            CHANNEL_URGENT,
            "긴급 특보·레이더",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "한파·강풍·블랙아이스·호우·대설 특보와 레이더 비구름 접근 알림"
            enableVibration(true)
        }
        val rain = NotificationChannel(
            CHANNEL_RAIN,
            "3시간 비·눈",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "3시간 안에 비·눈이 올 가능성이 높을 때 알림"
            enableVibration(true)
        }
        val daily = NotificationChannel(
            CHANNEL_DAILY,
            "일일 브리핑",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "매일 21시 내일 날씨 브리핑"
        }
        manager.createNotificationChannels(listOf(urgent, rain, daily))
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return hasNotificationPermission(context) && manager.areNotificationsEnabled()
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            REQ_OPEN_APP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * 알림 규칙(기상특보·레이더·3시간 비·눈·브리핑)을 평가해 중복·방해금지를 통과한 알림을 발송한다.
     * 실제로 보낸 알림 목록을 돌려준다.
     */
    fun runRules(
        context: Context,
        snapshot: WeatherSnapshot,
        settings: AppSettings,
        nowMillis: Long,
    ): List<PendingAlert> {
        createChannels(context)
        if (!canPostNotifications(context)) return emptyList()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val history = AlertHistory.fromJson(prefs.getString(KEY_HISTORY, null))
        val candidates = NotificationRules.buildCandidates(snapshot, settings, nowMillis)
        val deliverable = NotificationRules.selectDeliverable(
            candidates = candidates,
            history = history,
            settings = settings,
            nowMinuteOfDay = WeatherTime.minuteOfDay(nowMillis),
            nowMillis = nowMillis,
        )
        for (alert in deliverable) {
            if (post(context, alert.kind.notificationId, alert.kind.channelId, alert.title, alert.body, alert.urgent)) {
                history.mark(alert.key, nowMillis)
            }
        }
        history.prune(nowMillis)
        prefs.edit().putString(KEY_HISTORY, history.toJson()).apply()
        return deliverable
    }

    private fun post(
        context: Context,
        notificationId: Int,
        channelId: String,
        title: String,
        body: String,
        urgent: Boolean,
    ): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_radar)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent(context))
            .build()
        return runCatching {
            manager.notify(notificationId, notification)
            true
        }.getOrDefault(false)
    }

    /** 설정 화면의 '테스트 알림 지금 보내기' 버튼: 3개 채널로 각각 1개씩 보낸다. */
    fun postTestNotifications(context: Context): Int {
        createChannels(context)
        if (!canPostNotifications(context)) return 0
        val samples = listOf(
            Triple(9001, CHANNEL_URGENT, "🧊 [테스트] 긴급 특보·레이더"),
            Triple(9002, CHANNEL_RAIN, "🌧️ [테스트] 3시간 비·눈"),
            Triple(9003, CHANNEL_DAILY, "🛵 [테스트] 일일 브리핑"),
        )
        var sent = 0
        for ((id, channel, title) in samples) {
            val body = when (channel) {
                CHANNEL_URGENT -> "한파·강풍·블랙아이스·호우·대설과 레이더 접근 알림이 이 채널로 옵니다."
                CHANNEL_RAIN -> "3시간 안에 비·눈이 올 가능성이 높을 때 이 채널로 알림이 옵니다."
                else -> "매일 21시 내일 날씨 브리핑이 이 채널로 옵니다."
            }
            if (post(context, id, channel, title, body, channel != CHANNEL_DAILY)) sent++
        }
        return sent
    }

    fun clearHistory(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_HISTORY).apply()
    }
}
