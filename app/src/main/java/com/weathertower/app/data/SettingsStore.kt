package com.weathertower.app.data

import android.content.Context

object SettingsStore {
    private const val PREFS = "weather_tower_settings"
    private const val K_RAIN3H = "rain3h_enabled"
    private const val K_RADAR = "radar_enabled"
    private const val K_ALERTS = "alerts_enabled"
    private const val K_BRIEFING = "briefing_enabled"
    private const val K_MIN_MODELS = "min_agree_models"
    private const val K_RAIN_PROB = "rain_prob_threshold"
    private const val K_WIND = "wind_threshold_kmh"
    private const val K_DND_ENABLED = "dnd_enabled"
    private const val K_DND_START = "dnd_start_minute"
    private const val K_DND_END = "dnd_end_minute"
    private const val K_DND_URGENT = "dnd_allow_urgent"
    private const val K_THEME = "theme_mode"

    fun load(context: Context): AppSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AppSettings(
            rain3hEnabled = p.getBoolean(K_RAIN3H, true),
            radarEnabled = p.getBoolean(K_RADAR, true),
            alertsEnabled = p.getBoolean(K_ALERTS, true),
            briefingEnabled = p.getBoolean(K_BRIEFING, true),
            minAgreeModels = p.getInt(K_MIN_MODELS, 2),
            rainProbThreshold = p.getInt(K_RAIN_PROB, 35),
            windThresholdKmh = p.getInt(K_WIND, 15),
            dndEnabled = p.getBoolean(K_DND_ENABLED, true),
            dndStartMinute = p.getInt(K_DND_START, 23 * 60),
            dndEndMinute = p.getInt(K_DND_END, 7 * 60),
            dndAllowUrgent = p.getBoolean(K_DND_URGENT, true),
            themeMode = p.getString(K_THEME, AppSettings.THEME_SYSTEM) ?: AppSettings.THEME_SYSTEM,
        ).sanitized()
    }

    fun save(context: Context, settings: AppSettings) {
        val s = settings.sanitized()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(K_RAIN3H, s.rain3hEnabled)
            .putBoolean(K_RADAR, s.radarEnabled)
            .putBoolean(K_ALERTS, s.alertsEnabled)
            .putBoolean(K_BRIEFING, s.briefingEnabled)
            .putInt(K_MIN_MODELS, s.minAgreeModels)
            .putInt(K_RAIN_PROB, s.rainProbThreshold)
            .putInt(K_WIND, s.windThresholdKmh)
            .putBoolean(K_DND_ENABLED, s.dndEnabled)
            .putInt(K_DND_START, s.dndStartMinute)
            .putInt(K_DND_END, s.dndEndMinute)
            .putBoolean(K_DND_URGENT, s.dndAllowUrgent)
            .putString(K_THEME, s.themeMode)
            .apply()
    }
}
