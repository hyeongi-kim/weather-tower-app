package com.weathertower.app.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.weathertower.app.widget.WidgetAlarm
import com.weathertower.app.widget.WidgetRenderer

/** 부팅/앱 업데이트 후 1시간 알림 작업과 위젯 갱신 알람을 다시 등록한다. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val appContext = context.applicationContext
        AlertWorkScheduler.schedule(appContext)
        if (WidgetAlarm.hasWidgets(appContext)) {
            WidgetAlarm.schedule(appContext)
            WidgetRenderer.updateFromCache(appContext)
        }
    }
}
