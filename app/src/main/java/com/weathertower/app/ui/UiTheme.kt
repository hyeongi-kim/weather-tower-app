package com.weathertower.app.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.util.TypedValue
import androidx.core.content.ContextCompat
import com.weathertower.app.R
import com.weathertower.app.data.AppSettings

object UiTheme {
    fun isDark(context: Context, mode: String): Boolean = when (mode) {
        AppSettings.THEME_DARK -> true
        AppSettings.THEME_LIGHT -> false
        else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    fun applyTheme(activity: Activity, mode: String) {
        val style = if (isDark(activity, mode)) R.style.Theme_WeatherTower_Dark else R.style.Theme_WeatherTower
        activity.setTheme(style)
    }

    fun color(context: Context, attrRes: Int): Int {
        val value = TypedValue()
        if (!context.theme.resolveAttribute(attrRes, value, true)) return Color.GRAY
        return if (value.resourceId != 0) {
            ContextCompat.getColor(context, value.resourceId)
        } else {
            value.data
        }
    }
}
