package com.weathertower.app

import android.app.Application
import com.weathertower.app.data.NotificationHelper
import com.weathertower.app.work.AlertWorkScheduler

class WeatherTowerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannels(this)
        AlertWorkScheduler.schedule(this)
    }
}
