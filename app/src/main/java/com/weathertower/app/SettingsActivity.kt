package com.weathertower.app

import android.Manifest
import android.app.Activity
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.weathertower.app.data.AppSettings
import com.weathertower.app.data.NotificationHelper
import com.weathertower.app.data.SettingsStore
import com.weathertower.app.data.WeatherTime
import com.weathertower.app.ui.UiTheme

class SettingsActivity : Activity() {
    companion object {
        private const val RC_NOTIFY = 3201
        private const val RAIN_MIN = 10
        private const val RAIN_STEP = 5
        private const val RAIN_MAX = 90
        private const val WIND_MIN = 5
        private const val WIND_MAX = 40
    }

    private var settings = AppSettings()

    private lateinit var btnBack: TextView
    private lateinit var swRain3h: Switch
    private lateinit var swRadar: Switch
    private lateinit var swAlerts: Switch
    private lateinit var swBriefing: Switch
    private lateinit var sbMinModels: SeekBar
    private lateinit var tvMinModelsValue: TextView
    private lateinit var sbRainProb: SeekBar
    private lateinit var tvRainProbValue: TextView
    private lateinit var sbWind: SeekBar
    private lateinit var tvWindValue: TextView
    private lateinit var swDnd: Switch
    private lateinit var swDndUrgent: Switch
    private lateinit var tvDndStart: TextView
    private lateinit var tvDndEnd: TextView
    private lateinit var rgTheme: RadioGroup
    private lateinit var rbSystem: RadioButton
    private lateinit var rbLight: RadioButton
    private lateinit var rbDark: RadioButton
    private lateinit var btnTestNotify: TextView
    private lateinit var tvNotifyStatus: TextView
    private lateinit var btnBattery: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        settings = SettingsStore.load(this)
        UiTheme.applyTheme(this, settings.themeMode)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        btnBack = findViewById(R.id.btnBack)
        swRain3h = findViewById(R.id.swRain3h)
        swRadar = findViewById(R.id.swRadar)
        swAlerts = findViewById(R.id.swAlerts)
        swBriefing = findViewById(R.id.swBriefing)
        sbMinModels = findViewById(R.id.sbMinModels)
        tvMinModelsValue = findViewById(R.id.tvMinModelsValue)
        sbRainProb = findViewById(R.id.sbRainProb)
        tvRainProbValue = findViewById(R.id.tvRainProbValue)
        sbWind = findViewById(R.id.sbWind)
        tvWindValue = findViewById(R.id.tvWindValue)
        swDnd = findViewById(R.id.swDnd)
        swDndUrgent = findViewById(R.id.swDndUrgent)
        tvDndStart = findViewById(R.id.tvDndStart)
        tvDndEnd = findViewById(R.id.tvDndEnd)
        rgTheme = findViewById(R.id.rgTheme)
        rbSystem = findViewById(R.id.rbSystem)
        rbLight = findViewById(R.id.rbLight)
        rbDark = findViewById(R.id.rbDark)
        btnTestNotify = findViewById(R.id.btnTestNotify)
        tvNotifyStatus = findViewById(R.id.tvNotifyStatus)
        btnBattery = findViewById(R.id.btnBattery)

        bindInitialValues()
        wireListeners()
    }

    override fun onResume() {
        super.onResume()
        updateNotifyStatus()
    }

    private fun bindInitialValues() {
        swRain3h.isChecked = settings.rain3hEnabled
        swRadar.isChecked = settings.radarEnabled
        swAlerts.isChecked = settings.alertsEnabled
        swBriefing.isChecked = settings.briefingEnabled

        sbMinModels.max = 7
        sbMinModels.progress = (settings.minAgreeModels - 1).coerceIn(0, 7)
        tvMinModelsValue.text = "${sbMinModels.progress + 1}곳 이상"

        sbRainProb.max = (RAIN_MAX - RAIN_MIN) / RAIN_STEP
        sbRainProb.progress = ((settings.rainProbThreshold - RAIN_MIN) / RAIN_STEP).coerceIn(0, sbRainProb.max)
        tvRainProbValue.text = "${RAIN_MIN + sbRainProb.progress * RAIN_STEP}%"

        sbWind.max = WIND_MAX - WIND_MIN
        sbWind.progress = (settings.windThresholdKmh - WIND_MIN).coerceIn(0, sbWind.max)
        tvWindValue.text = "${WIND_MIN + sbWind.progress}km/h"

        swDnd.isChecked = settings.dndEnabled
        swDndUrgent.isChecked = settings.dndAllowUrgent
        tvDndStart.text = WeatherTime.formatMinuteOfDay(settings.dndStartMinute)
        tvDndEnd.text = WeatherTime.formatMinuteOfDay(settings.dndEndMinute)
        updateDndEnabledUi()

        when (settings.themeMode) {
            AppSettings.THEME_DARK -> rbDark.isChecked = true
            AppSettings.THEME_LIGHT -> rbLight.isChecked = true
            else -> rbSystem.isChecked = true
        }
    }

    private fun updateDndEnabledUi() {
        val enabled = settings.dndEnabled
        tvDndStart.alpha = if (enabled) 1f else 0.45f
        tvDndEnd.alpha = if (enabled) 1f else 0.45f
        tvDndStart.isEnabled = enabled
        tvDndEnd.isEnabled = enabled
        swDndUrgent.isEnabled = enabled
        swDndUrgent.alpha = if (enabled) 1f else 0.5f
    }

    private fun persist() {
        SettingsStore.save(this, settings)
    }

    private fun wireListeners() {
        btnBack.setOnClickListener { finish() }

        swRain3h.setOnCheckedChangeListener { _, checked ->
            settings = settings.copy(rain3hEnabled = checked)
            persist()
        }
        swRadar.setOnCheckedChangeListener { _, checked ->
            settings = settings.copy(radarEnabled = checked)
            persist()
        }
        swAlerts.setOnCheckedChangeListener { _, checked ->
            settings = settings.copy(alertsEnabled = checked)
            persist()
        }
        swBriefing.setOnCheckedChangeListener { _, checked ->
            settings = settings.copy(briefingEnabled = checked)
            persist()
        }

        sbMinModels.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                settings = settings.copy(minAgreeModels = progress + 1)
                tvMinModelsValue.text = "${progress + 1}곳 이상"
                persist()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        sbRainProb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val value = RAIN_MIN + progress * RAIN_STEP
                settings = settings.copy(rainProbThreshold = value)
                tvRainProbValue.text = "${value}%"
                persist()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        sbWind.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val value = WIND_MIN + progress
                settings = settings.copy(windThresholdKmh = value)
                tvWindValue.text = "${value}km/h"
                persist()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        swDnd.setOnCheckedChangeListener { _, checked ->
            settings = settings.copy(dndEnabled = checked)
            updateDndEnabledUi()
            persist()
        }
        swDndUrgent.setOnCheckedChangeListener { _, checked ->
            settings = settings.copy(dndAllowUrgent = checked)
            persist()
        }

        tvDndStart.setOnClickListener {
            if (!settings.dndEnabled) return@setOnClickListener
            pickTime(settings.dndStartMinute) { minute ->
                settings = settings.copy(dndStartMinute = minute)
                tvDndStart.text = WeatherTime.formatMinuteOfDay(minute)
                persist()
            }
        }
        tvDndEnd.setOnClickListener {
            if (!settings.dndEnabled) return@setOnClickListener
            pickTime(settings.dndEndMinute) { minute ->
                settings = settings.copy(dndEndMinute = minute)
                tvDndEnd.text = WeatherTime.formatMinuteOfDay(minute)
                persist()
            }
        }

        rgTheme.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbLight -> AppSettings.THEME_LIGHT
                R.id.rbDark -> AppSettings.THEME_DARK
                else -> AppSettings.THEME_SYSTEM
            }
            if (mode != settings.themeMode) {
                settings = settings.copy(themeMode = mode)
                persist()
                UiTheme.applyTheme(this, mode)
                recreate()
            }
        }

        btnTestNotify.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33 && !NotificationHelper.hasNotificationPermission(this)) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), RC_NOTIFY)
                tvNotifyStatus.text = "알림 권한을 허용하면 테스트 알림을 보내 드립니다."
                return@setOnClickListener
            }
            val sent = NotificationHelper.postTestNotifications(this)
            tvNotifyStatus.text = if (sent > 0) {
                "3개 채널(긴급 특보·레이더 / 3시간 비·눈 / 일일 브리핑)로 테스트 알림을 보냈습니다. 위쪽 알림을 확인해 보세요."
            } else {
                "알림이 차단되어 있습니다. 시스템 설정에서 '날씨 관제탑' 알림을 허용해 주세요."
            }
        }

        btnBattery.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e: Exception) {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName"),
                        ),
                    )
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun pickTime(currentMinute: Int, onPicked: (Int) -> Unit) {
        val hour = currentMinute / 60
        val minute = currentMinute % 60
        TimePickerDialog(this, { _, h, m -> onPicked(h * 60 + m) }, hour, minute, true).show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == RC_NOTIFY && NotificationHelper.hasNotificationPermission(this)) {
            val sent = NotificationHelper.postTestNotifications(this)
            tvNotifyStatus.text = if (sent > 0) {
                "3개 채널로 테스트 알림을 보냈습니다. 위쪽 알림을 확인해 보세요."
            } else {
                "알림이 차단되어 있습니다. 시스템 설정에서 알림을 허용해 주세요."
            }
        }
    }

    private fun updateNotifyStatus() {
        tvNotifyStatus.text = if (NotificationHelper.canPostNotifications(this)) {
            "알림 권한: 허용됨 · 1시간마다 자동 확인"
        } else {
            "알림 권한이 없습니다. 테스트 알림 버튼을 누르면 권한을 요청합니다."
        }
    }
}
