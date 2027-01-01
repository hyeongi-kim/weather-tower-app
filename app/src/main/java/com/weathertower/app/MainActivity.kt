package com.weathertower.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.weathertower.app.data.ActivityMode
import com.weathertower.app.data.AlertEvaluator
import com.weathertower.app.data.AlertSeverity
import com.weathertower.app.data.AppSettings
import com.weathertower.app.data.CompassSlot
import com.weathertower.app.data.CompassTimeline
import com.weathertower.app.data.FavoritePlace
import com.weathertower.app.data.FavoriteStore
import com.weathertower.app.data.Geocoding
import com.weathertower.app.data.ModeAdvice
import com.weathertower.app.data.ModeGuide
import com.weathertower.app.data.FutureRainForecast
import com.weathertower.app.data.NotificationHelper
import com.weathertower.app.data.RadarSummary
import com.weathertower.app.data.SettingsStore
import com.weathertower.app.data.UpdateChecker
import com.weathertower.app.data.WeatherAlert
import com.weathertower.app.data.WeatherApi
import com.weathertower.app.data.WeatherCache
import com.weathertower.app.data.WeatherCalculator
import com.weathertower.app.data.WeatherRefresher
import com.weathertower.app.data.WeatherSnapshot
import com.weathertower.app.data.WeatherTextFormat
import com.weathertower.app.data.WeatherTime
import com.weathertower.app.location.LocationResolver
import com.weathertower.app.ui.ForecastChartView
import com.weathertower.app.ui.RadarCompassView
import com.weathertower.app.ui.UiTheme
import com.weathertower.app.ui.WindyWebView
import org.json.JSONTokener
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : Activity() {
    companion object {
        private const val RC_LOCATION = 3101
        private const val RC_NOTIFICATIONS = 3102
        private const val UI_PREFS = "weather_tower_ui"
        private const val K_MODE = "mode"
        private const val K_TAB = "tab"
        private const val K_FILTER = "table_filter"
        private const val K_LOCATION_ASKED = "location_asked"
        private const val K_NOTIFY_ASKED = "notify_asked"
        private const val K_RADAR_VIEW = "radar_view"
        private const val RADAR_VIEW_WINDY = "windy"
        private const val RADAR_VIEW_COMPASS = "compass"
        private const val REOPEN_REFRESH_GUARD_MS = 120_000L
        private const val SWITCH_REFRESH_AFTER_MS = 10 * 60 * 1000L
        private const val COMPASS_SLOT_COUNT = 6

        private val RADAR_VIEW_DEFS = listOf(
            RADAR_VIEW_WINDY to "🌧️ 미래 강수 (Windy)",
            RADAR_VIEW_COMPASS to "🧭 30km 컴퍼스",
        )

        /** Windy 무료 예보는 3시간 단위(00·03·06…)로 갱신되므로 칩도 3시간 단위로 둔다. */
        private val WINDY_CHIP_DEFS = listOf(
            0 to "지금",
            3 to "+3시간",
            6 to "+6시간",
            9 to "+9시간",
            12 to "+12시간",
            24 to "+24시간",
        )

        private val TAB_DEFS = listOf(
            "sum" to "요약",
            "pro" to "상세 8모델",
            "week" to "주간·결빙",
        )
        private val FILTER_DEFS = listOf(
            "all" to "전체 48시간",
            "wet" to "🌧️ 강수 감지",
            "ice" to "🧊 결빙 주의",
        )
        private val TABLE_COLS = listOf(
            "시간" to 64,
            "종합" to 46,
            "앙상블51" to 56,
            "비예보" to 54,
            "기온" to 42,
            "60km" to 44,
        )
        private const val MODEL_COL_DP = 66
    }

    // Header & chips
    private lateinit var tvTitle: TextView
    private lateinit var btnTheme: TextView
    private lateinit var btnRefresh: TextView
    private lateinit var btnSettings: TextView
    private lateinit var llChips: LinearLayout
    private lateinit var tvPlace: TextView
    private lateinit var tvUpdated: TextView
    private lateinit var llAlerts: LinearLayout

    // Version & update bar
    private lateinit var tvVersion: TextView
    private lateinit var btnUpdate: TextView

    // Hero
    private lateinit var tvHeroIcon: TextView
    private lateinit var tvHeroPlace: TextView
    private lateinit var tvHeroTemp: TextView
    private lateinit var tvHeroPill: TextView
    private lateinit var tvHeroDelta: TextView
    private lateinit var tvStatFeels: TextView
    private lateinit var tvStatPrecip: TextView
    private lateinit var tvStatWet: TextView
    private lateinit var tvStatPm: TextView
    private lateinit var tvHeroStrip: TextView

    // Modes & tabs
    private lateinit var llModes: LinearLayout
    private lateinit var llTabs: LinearLayout
    private lateinit var panelSummary: LinearLayout
    private lateinit var panelDetail: LinearLayout
    private lateinit var panelWeek: LinearLayout

    // Summary panel
    private lateinit var llRadarTabs: LinearLayout
    private lateinit var llWindyBox: LinearLayout
    private lateinit var llRadarCompassBox: LinearLayout
    private lateinit var windyWeb: WindyWebView
    private lateinit var tvWindyTime: TextView
    private lateinit var btnWindyPlay: TextView
    private lateinit var llWindyChips: LinearLayout
    private lateinit var btnWindyFull: TextView
    private lateinit var btnWindyBrowser: TextView
    private lateinit var radarCompass: RadarCompassView
    private lateinit var sbCompass: SeekBar
    private lateinit var llCompassChips: LinearLayout
    private lateinit var tvCompassSlot: TextView
    private lateinit var tvCompassSummary: TextView
    private lateinit var tvRadarTime: TextView
    private lateinit var tvRadarSummary: TextView
    private lateinit var chartView: ForecastChartView
    private lateinit var tvWindValue: TextView
    private lateinit var tvGustValue: TextView
    private lateinit var tvUvValue: TextView
    private lateinit var tvPmValue: TextView
    private lateinit var tvSun: TextView
    private lateinit var tvGuidesTitle: TextView
    private lateinit var llGuides: LinearLayout

    // Detail panel
    private lateinit var llFilters: LinearLayout
    private lateinit var llTable: LinearLayout

    // Week panel
    private lateinit var llDays: LinearLayout

    private lateinit var tvInAppBanner: TextView

    private var settings = AppSettings()
    private var appliedThemeMode = AppSettings.THEME_SYSTEM
    private var favorites: List<FavoritePlace> = emptyList()
    private var selectedKey: String = FavoriteStore.CURRENT_KEY
    private var currentMode: ActivityMode = ActivityMode.DAILY
    private var currentTab = "sum"
    private var currentFilter = "all"
    private var refreshing = false
    private var snapshot: WeatherSnapshot? = null
    private var adviceMap: Map<ActivityMode, ModeAdvice> = emptyMap()
    private var lastRefreshRequestAt = 0L

    // 레이더 탭: 미래 강수(Windy) / 과거~미래 통합 30km 컴퍼스
    private var currentRadarView = RADAR_VIEW_WINDY
    private var compassSlots: List<CompassSlot> = emptyList()
    private var compassSelectedIndex = CompassTimeline.DEFAULT_INDEX

    // Windy 미래 강수 예보 지도
    private var windyOffsetHours = 0
    private var windyPageReady = false
    private var windyLoadedLat: Double? = null
    private var windyLoadedLon: Double? = null
    private var windyPlaying = false
    private var windySkipJumpOnce = false
    private var windyDialog: AlertDialog? = null

    // 자동 업데이트
    private var latestRelease: UpdateChecker.LatestRelease? = null
    private var updateCheckInFlight = false
    private var updateCheckedOk = false
    private var downloadingUpdate = false
    private var pendingInstallAfterPermission = false
    private var updateDialog: AlertDialog? = null
    private var updateProgressBar: ProgressBar? = null
    private var updateStatusText: TextView? = null

    private val uiHandler = Handler(Looper.getMainLooper())
    private val hideBanner = Runnable { tvInAppBanner.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore.load(this)
        appliedThemeMode = settings.themeMode
        UiTheme.applyTheme(this, appliedThemeMode)

        val prefs = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
        currentMode = ActivityMode.fromId(prefs.getString(K_MODE, null))
        currentTab = prefs.getString(K_TAB, "sum") ?: "sum"
        currentFilter = prefs.getString(K_FILTER, "all") ?: "all"
        currentRadarView = normalizeRadarView(prefs.getString(K_RADAR_VIEW, RADAR_VIEW_WINDY))
        favorites = FavoriteStore.load(this)
        selectedKey = FavoriteStore.loadSelectedKey(this)

        setContentView(R.layout.activity_main)
        bindViews()
        buildChips()
        buildModeButtons()
        buildTabs()
        buildFilterChips()
        buildRadarTabs()
        buildWindyChips()
        buildCompassChips()
        setupWindy()
        setupCompassControls()
        updateRadarViewMode()
        renderVersionBar()
        wireListeners()
        updateThemeButton()
        renderAll()

        handleFirstRunPermissions()
        uiHandler.postDelayed({ maybeAutoRefresh() }, 250)
        uiHandler.postDelayed({ checkForUpdate(silent = true) }, 1500)
    }

    override fun onResume() {
        super.onResume()
        val latest = SettingsStore.load(this)
        if (latest.themeMode != appliedThemeMode) {
            appliedThemeMode = latest.themeMode
            UiTheme.applyTheme(this, latest.themeMode)
            recreate()
            return
        }
        settings = latest
        favorites = FavoriteStore.load(this)
        selectedKey = FavoriteStore.loadSelectedKey(this)
        buildChips()
        buildFilterChips()
        buildTabs()
        updateThemeButton()
        renderAll()
        windyWeb.onResume()
        resumePendingUpdateIfAllowed()
        if (windyPageReady) refreshWindyStatus()
        applyCompassSlot()
    }

    override fun onPause() {
        super.onPause()
        windyWeb.onPause()
        uiHandler.removeCallbacks(windyStatusTicker)
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacks(hideBanner)
        uiHandler.removeCallbacks(pollBusy)
        uiHandler.removeCallbacks(windyStatusTicker)
        windyDialog?.dismiss()
        windyWeb.destroy()
    }

    private fun bindViews() {
        tvTitle = findViewById(R.id.tvTitle)
        btnTheme = findViewById(R.id.btnTheme)
        btnRefresh = findViewById(R.id.btnRefresh)
        btnSettings = findViewById(R.id.btnSettings)
        llChips = findViewById(R.id.llChips)
        tvPlace = findViewById(R.id.tvPlace)
        tvUpdated = findViewById(R.id.tvUpdated)
        llAlerts = findViewById(R.id.llAlerts)
        tvVersion = findViewById(R.id.tvVersion)
        btnUpdate = findViewById(R.id.btnUpdate)

        tvHeroIcon = findViewById(R.id.tvHeroIcon)
        tvHeroPlace = findViewById(R.id.tvHeroPlace)
        tvHeroTemp = findViewById(R.id.tvHeroTemp)
        tvHeroPill = findViewById(R.id.tvHeroPill)
        tvHeroDelta = findViewById(R.id.tvHeroDelta)
        tvStatFeels = findViewById(R.id.tvStatFeels)
        tvStatPrecip = findViewById(R.id.tvStatPrecip)
        tvStatWet = findViewById(R.id.tvStatWet)
        tvStatPm = findViewById(R.id.tvStatPm)
        tvHeroStrip = findViewById(R.id.tvHeroStrip)

        llModes = findViewById(R.id.llModes)
        llTabs = findViewById(R.id.llTabs)
        panelSummary = findViewById(R.id.panelSummary)
        panelDetail = findViewById(R.id.panelDetail)
        panelWeek = findViewById(R.id.panelWeek)

        llRadarTabs = findViewById(R.id.llRadarTabs)
        llWindyBox = findViewById(R.id.llWindyBox)
        llRadarCompassBox = findViewById(R.id.llRadarCompassBox)
        windyWeb = findViewById(R.id.windyWeb)
        tvWindyTime = findViewById(R.id.tvWindyTime)
        btnWindyPlay = findViewById(R.id.btnWindyPlay)
        llWindyChips = findViewById(R.id.llWindyChips)
        btnWindyFull = findViewById(R.id.btnWindyFull)
        btnWindyBrowser = findViewById(R.id.btnWindyBrowser)
        radarCompass = findViewById(R.id.radarCompass)
        sbCompass = findViewById(R.id.sbCompass)
        llCompassChips = findViewById(R.id.llCompassChips)
        tvCompassSlot = findViewById(R.id.tvCompassSlot)
        tvCompassSummary = findViewById(R.id.tvCompassSummary)
        tvRadarTime = findViewById(R.id.tvRadarTime)
        tvRadarSummary = findViewById(R.id.tvRadarSummary)
        chartView = findViewById(R.id.chartView)
        tvWindValue = findViewById(R.id.tvWindValue)
        tvGustValue = findViewById(R.id.tvGustValue)
        tvUvValue = findViewById(R.id.tvUvValue)
        tvPmValue = findViewById(R.id.tvPmValue)
        tvSun = findViewById(R.id.tvSun)
        tvGuidesTitle = findViewById(R.id.tvGuidesTitle)
        llGuides = findViewById(R.id.llGuides)

        llFilters = findViewById(R.id.llFilters)
        llTable = findViewById(R.id.llTable)
        llDays = findViewById(R.id.llDays)

        tvInAppBanner = findViewById(R.id.tvInAppBanner)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun handleFirstRunPermissions() {
        val prefs = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
        if (!LocationResolver.hasLocationPermission(this) && !prefs.getBoolean(K_LOCATION_ASKED, false)) {
            prefs.edit().putBoolean(K_LOCATION_ASKED, true).apply()
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                RC_LOCATION,
            )
        } else if (Build.VERSION.SDK_INT >= 33 &&
            !NotificationHelper.hasNotificationPermission(this) &&
            !prefs.getBoolean(K_NOTIFY_ASKED, false)
        ) {
            prefs.edit().putBoolean(K_NOTIFY_ASKED, true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), RC_NOTIFICATIONS)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            RC_LOCATION -> {
                if (LocationResolver.hasLocationPermission(this)) {
                    showBanner("위치 권한이 허용되었습니다. 현재 위치로 날씨를 받아옵니다.", urgent = false)
                } else {
                    showBanner("위치 권한 없이 기본 위치(수원)로 동작합니다.", urgent = false)
                }
                refreshNow(manual = false)
            }

            RC_NOTIFICATIONS -> {
                if (NotificationHelper.hasNotificationPermission(this)) {
                    showBanner("알림 권한이 허용되었습니다. 1시간마다 날씨 알림을 확인합니다.", urgent = false)
                }
            }
        }
    }

    // ------------------------------------------------------------------ listeners

    private fun wireListeners() {
        btnRefresh.setOnClickListener { refreshNow(manual = true) }
        btnUpdate.setOnClickListener { onUpdateButtonClick() }
        btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        btnTheme.setOnClickListener { cycleTheme() }
        tvInAppBanner.setOnClickListener { tvInAppBanner.visibility = View.GONE }
    }

    private fun updateThemeButton() {
        btnTheme.text = when (settings.themeMode) {
            AppSettings.THEME_LIGHT -> "☀️"
            AppSettings.THEME_DARK -> "🌙"
            else -> "🌓"
        }
    }

    private fun cycleTheme() {
        val next = when (settings.themeMode) {
            AppSettings.THEME_SYSTEM -> AppSettings.THEME_LIGHT
            AppSettings.THEME_LIGHT -> AppSettings.THEME_DARK
            else -> AppSettings.THEME_SYSTEM
        }
        settings = settings.copy(themeMode = next)
        SettingsStore.save(this, settings)
        recreate()
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            showBanner("브라우저를 열 수 없습니다.", urgent = false)
        }
    }

    // ------------------------------------------------------------------ chips & tabs

    private fun buildChips() {
        llChips.removeAllViews()
        val entries = ArrayList<Pair<String, String>>()
        entries += FavoriteStore.CURRENT_KEY to "📍 현재 위치"
        for (f in favorites) entries += FavoriteStore.locationKeyFor(f) to f.name
        for ((index, entry) in entries.withIndex()) {
            val (key, label) = entry
            val chip = TextView(this)
            chip.text = label
            chip.textSize = 13f
            chip.setTypeface(null, Typeface.BOLD)
            chip.gravity = Gravity.CENTER
            chip.setPadding(dp(14), dp(8), dp(14), dp(8))
            chip.includeFontPadding = false
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            if (index > 0) lp.marginStart = dp(6)
            chip.layoutParams = lp
            val selected = key == selectedKey
            chip.setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip)
            chip.setTextColor(UiTheme.color(this, if (selected) R.attr.colorOnKey else R.attr.colorText))
            chip.setOnClickListener { selectLocation(key) }
            chip.setOnLongClickListener {
                if (key != FavoriteStore.CURRENT_KEY) {
                    confirmRemoveFavorite(key)
                    true
                } else {
                    false
                }
            }
            llChips.addView(chip)
        }
        val add = TextView(this)
        add.text = "＋"
        add.textSize = 15f
        add.setTypeface(null, Typeface.BOLD)
        add.gravity = Gravity.CENTER
        add.setPadding(dp(13), dp(7), dp(13), dp(7))
        add.includeFontPadding = false
        val addLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        addLp.marginStart = dp(6)
        add.layoutParams = addLp
        add.setBackgroundResource(R.drawable.bg_chip)
        add.setTextColor(UiTheme.color(this, R.attr.colorKey))
        add.setOnClickListener { showAddPlaceDialog() }
        llChips.addView(add)
    }

    private fun selectLocation(key: String) {
        if (key == selectedKey) return
        selectedKey = key
        FavoriteStore.saveSelectedKey(this, key)
        buildChips()
        renderAll()
        val cached = WeatherCache.load(this, key)
        val now = System.currentTimeMillis()
        val needsRefresh = cached == null || cached.offline || now - cached.fetchedAtMillis > SWITCH_REFRESH_AFTER_MS
        if (needsRefresh) refreshNow(manual = false)
    }

    private fun confirmRemoveFavorite(key: String) {
        val fav = FavoriteStore.findSelected(favorites, key) ?: return
        AlertDialog.Builder(this)
            .setTitle("즐겨찾기 삭제")
            .setMessage("'${fav.name}'을(를) 삭제할까요?")
            .setPositiveButton("삭제") { _, _ ->
                FavoriteStore.removeFavorite(this, fav.id)
                favorites = FavoriteStore.load(this)
                selectedKey = FavoriteStore.loadSelectedKey(this)
                buildChips()
                renderAll()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun showAddPlaceDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_add_place, null)
        val dialog = AlertDialog.Builder(this).setView(view).create()
        val et = view.findViewById<EditText>(R.id.etPlaceSearch)
        val btnSearch = view.findViewById<TextView>(R.id.btnPlaceSearch)
        val tvStatus = view.findViewById<TextView>(R.id.tvSearchStatus)
        val llResults = view.findViewById<LinearLayout>(R.id.llSearchResults)
        val llFavList = view.findViewById<LinearLayout>(R.id.llFavoriteList)
        val btnClose = view.findViewById<TextView>(R.id.btnDialogClose)

        fun refreshFavoriteList() {
            llFavList.removeAllViews()
            val list = FavoriteStore.load(this)
            if (list.isEmpty()) {
                llFavList.addView(
                    TextView(this).apply {
                        text = "아직 저장된 동네가 없어요"
                        textSize = 12f
                        setTextColor(UiTheme.color(this@MainActivity, R.attr.colorQuiet))
                        setPadding(0, dp(6), 0, dp(6))
                    },
                )
                return
            }
            for (f in list) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(5), dp(4), dp(5))
                    setBackgroundResource(R.drawable.bg_cell_guide)
                }
                val name = TextView(this).apply {
                    text = f.name
                    textSize = 13f
                    setTextColor(UiTheme.color(this@MainActivity, R.attr.colorText))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val del = TextView(this).apply {
                    text = "삭제"
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(UiTheme.color(this@MainActivity, R.attr.colorBad))
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    includeFontPadding = false
                    setBackgroundResource(R.drawable.bg_chip)
                    isClickable = true
                }
                del.setOnClickListener {
                    FavoriteStore.removeFavorite(this@MainActivity, f.id)
                    favorites = FavoriteStore.load(this@MainActivity)
                    selectedKey = FavoriteStore.loadSelectedKey(this@MainActivity)
                    buildChips()
                    renderAll()
                    refreshFavoriteList()
                }
                row.addView(name)
                row.addView(del)
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.bottomMargin = dp(4)
                row.layoutParams = lp
                llFavList.addView(row)
            }
        }

        fun doSearch() {
            val query = et.text.toString().trim()
            if (query.isEmpty()) {
                tvStatus.text = "검색어를 입력해 주세요 (예: 수원, 강남)"
                return
            }
            tvStatus.text = "검색 중…"
            llResults.removeAllViews()
            Thread {
                val places = Geocoding.searchPlaces(query)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    llResults.removeAllViews()
                    if (places.isEmpty()) {
                        tvStatus.text = "검색 결과가 없어요. 다른 동네 이름으로 검색해 보세요."
                        return@runOnUiThread
                    }
                    tvStatus.text = "결과를 누르면 즐겨찾기에 추가됩니다"
                    for (place in places) {
                        val row = TextView(this@MainActivity).apply {
                            text = place.name
                            textSize = 13.5f
                            setTextColor(UiTheme.color(this@MainActivity, R.attr.colorText))
                            setPadding(dp(10), dp(10), dp(10), dp(10))
                            setBackgroundResource(R.drawable.bg_cell_guide)
                            isClickable = true
                        }
                        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        lp.bottomMargin = dp(4)
                        row.layoutParams = lp
                        row.setOnClickListener {
                            val added = FavoriteStore.addFavorite(this@MainActivity, place.name, place.lat, place.lon)
                            if (added == null) {
                                tvStatus.text = "즐겨찾기를 더 추가할 수 없습니다 (최대 20개)"
                            } else {
                                dialog.dismiss()
                                selectLocation(FavoriteStore.locationKeyFor(added))
                            }
                        }
                        llResults.addView(row)
                    }
                }
            }.start()
        }

        btnSearch.setOnClickListener { doSearch() }
        et.setOnEditorActionListener { _, _, _ ->
            doSearch()
            true
        }
        btnClose.setOnClickListener { dialog.dismiss() }

        dialog.show()
        dialog.window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
        )
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        refreshFavoriteList()
    }

    private fun buildModeButtons() {
        llModes.removeAllViews()
        for ((index, mode) in ActivityMode.values().withIndex()) {
            val button = TextView(this)
            button.text = "${mode.emoji}\n${mode.label}"
            button.gravity = Gravity.CENTER
            button.textSize = 11.5f
            button.setTypeface(null, Typeface.BOLD)
            button.includeFontPadding = false
            button.setLineSpacing(0f, 0.95f)
            button.setPadding(0, dp(7), 0, dp(7))
            val lp = LinearLayout.LayoutParams(0, dp(56), 1f)
            if (index > 0) lp.marginStart = dp(6)
            button.layoutParams = lp
            button.setOnClickListener { selectMode(mode) }
            llModes.addView(button)
        }
        updateModeButtons()
    }

    private fun updateModeButtons() {
        for (i in 0 until llModes.childCount) {
            val button = llModes.getChildAt(i) as TextView
            val mode = ActivityMode.values()[i]
            val selected = mode == currentMode
            button.setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_card)
            button.setTextColor(UiTheme.color(this, if (selected) R.attr.colorOnKey else R.attr.colorQuiet))
        }
    }

    private fun selectMode(mode: ActivityMode) {
        currentMode = mode
        getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putString(K_MODE, mode.id).apply()
        updateModeButtons()
        snapshot?.let { snap ->
            val advice = adviceMap[mode]
            if (advice != null) {
                tvHeroPill.text = advice.pill
                tvHeroStrip.text = advice.strip
                renderGuides(advice)
            } else if (snap.hours.isEmpty()) {
                tvHeroPill.text = "—"
            }
        }
    }

    private fun buildTabs() {
        llTabs.removeAllViews()
        for ((index, def) in TAB_DEFS.withIndex()) {
            val tab = TextView(this)
            tab.text = def.second
            tab.gravity = Gravity.CENTER
            tab.textSize = 13.5f
            tab.setTypeface(null, Typeface.BOLD)
            tab.setPadding(0, dp(10), 0, dp(10))
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (index > 0) lp.marginStart = dp(4)
            tab.layoutParams = lp
            tab.setOnClickListener { selectTab(def.first) }
            llTabs.addView(tab)
        }
        updateTabs()
    }

    private fun selectTab(tab: String) {
        currentTab = tab
        getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putString(K_TAB, tab).apply()
        updateTabs()
        if (tab == "pro") renderTable()
        if (tab == "week") renderDays()
    }

    private fun updateTabs() {
        for (i in 0 until llTabs.childCount) {
            val tab = llTabs.getChildAt(i) as TextView
            val selected = TAB_DEFS[i].first == currentTab
            if (selected) {
                tab.setBackgroundResource(R.drawable.bg_tab_selected)
                tab.setTextColor(UiTheme.color(this, R.attr.colorText))
            } else {
                tab.background = null
                tab.setTextColor(UiTheme.color(this, R.attr.colorQuiet))
            }
        }
        panelSummary.visibility = if (currentTab == "sum") View.VISIBLE else View.GONE
        panelDetail.visibility = if (currentTab == "pro") View.VISIBLE else View.GONE
        panelWeek.visibility = if (currentTab == "week") View.VISIBLE else View.GONE
    }

    private fun buildFilterChips() {
        llFilters.removeAllViews()
        for ((index, def) in FILTER_DEFS.withIndex()) {
            val chip = TextView(this)
            chip.text = def.second
            chip.textSize = 12.5f
            chip.setTypeface(null, Typeface.BOLD)
            chip.gravity = Gravity.CENTER
            chip.setPadding(dp(12), dp(8), dp(12), dp(8))
            chip.includeFontPadding = false
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            if (index > 0) lp.marginStart = dp(6)
            chip.layoutParams = lp
            val selected = def.first == currentFilter
            chip.setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip)
            chip.setTextColor(UiTheme.color(this, if (selected) R.attr.colorOnKey else R.attr.colorText))
            chip.setOnClickListener {
                currentFilter = def.first
                getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putString(K_FILTER, def.first).apply()
                buildFilterChips()
                renderTable()
            }
            llFilters.addView(chip)
        }
    }

    // ------------------------------------------------------------------ refresh

    private val pollBusy = object : Runnable {
        private var tries = 0

        override fun run() {
            if (isFinishing || isDestroyed) return
            if (WeatherRefresher.isBusy() && tries < 25) {
                tries++
                tvUpdated.text = "갱신 중…"
                uiHandler.postDelayed(this, 800)
                return
            }
            tries = 0
            refreshing = false
            btnRefresh.isEnabled = true
            btnRefresh.alpha = 1f
            settings = SettingsStore.load(this@MainActivity)
            favorites = FavoriteStore.load(this@MainActivity)
            selectedKey = FavoriteStore.loadSelectedKey(this@MainActivity)
            renderAll()
        }
    }

    private fun maybeAutoRefresh() {
        val now = System.currentTimeMillis()
        val cached = WeatherCache.load(this, selectedKey)
        if (cached != null && now - lastRefreshRequestAt < REOPEN_REFRESH_GUARD_MS) {
            renderAll()
            return
        }
        lastRefreshRequestAt = now
        refreshNow(manual = false)
    }

    private fun refreshNow(manual: Boolean) {
        if (refreshing) return
        refreshing = true
        lastRefreshRequestAt = System.currentTimeMillis()
        btnRefresh.isEnabled = false
        btnRefresh.alpha = 0.5f
        tvUpdated.text = "갱신 중…"
        val context = this
        val accepted = WeatherRefresher.refresh(context, manual) { outcome ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                refreshing = false
                btnRefresh.isEnabled = true
                btnRefresh.alpha = 1f
                settings = SettingsStore.load(context)
                favorites = FavoriteStore.load(context)
                selectedKey = FavoriteStore.loadSelectedKey(context)
                buildChips()
                renderAll()
                outcome.notifications.firstOrNull()?.let { alert ->
                    showBanner("${alert.title}  ${alert.body}", alert.urgent)
                }
                val snap = outcome.snapshot
                if (outcome.error != null && snap != null) {
                    tvUpdated.text = WeatherTextFormat.updated(snap, System.currentTimeMillis()) + " · 실패(${outcome.error})"
                } else if (outcome.error != null) {
                    tvUpdated.text = "불러오기 실패"
                }
            }
        }
        if (!accepted) {
            // 위젯 새로고침 등 다른 갱신이 진행 중 → 끝날 때까지 잠깐 기다렸다 다시 그린다
            uiHandler.postDelayed(pollBusy, 800)
        }
    }

    private fun showBanner(message: String, urgent: Boolean) {
        tvInAppBanner.text = message
        tvInAppBanner.setBackgroundResource(if (urgent) R.drawable.bg_banner_danger else R.drawable.bg_banner_warn)
        tvInAppBanner.visibility = View.VISIBLE
        tvInAppBanner.alpha = 0f
        tvInAppBanner.animate().alpha(1f).setDuration(180).start()
        uiHandler.removeCallbacks(hideBanner)
        uiHandler.postDelayed(hideBanner, 8000)
    }

    // ------------------------------------------------------------------ render

    private fun renderAll() {
        val now = System.currentTimeMillis()
        val target = FavoriteStore.targetFor(favorites, selectedKey)
        val snap = WeatherCache.load(this, selectedKey)
        snapshot = snap
        val error = WeatherCache.loadError(this, selectedKey)

        val placeName = snap?.place ?: target.favorite?.name ?: LocationResolver.DEFAULT_PLACE
        val placeTag = if (target.isCurrent) "현재 위치" else "즐겨찾기"
        tvPlace.text = "📍 $placeName · $placeTag"

        if (snap == null) {
            renderEmpty(error)
            return
        }

        tvUpdated.text = WeatherTextFormat.updated(snap, now, refreshing)
        tvUpdated.alpha = if (snap.offline || WeatherTime.isStale(snap.fetchedAtMillis, now)) 0.55f else 0.85f

        val displayAlerts = AlertEvaluator.evaluate(snap.hours, settings.toThresholds(), snap.tempC)
        renderAlerts(displayAlerts)

        adviceMap = ModeGuide.build(snap.hours, snap.pm25, snap.pm25Grade, settings.windThresholdKmh)
        val advice = adviceMap[currentMode] ?: ModeAdvice("—", "—", "—", "날씨 조언을 준비 중이에요.", emptyList())

        tvHeroIcon.text = WeatherCalculator.skyEmoji(snap.condition, snap.isDay)
        tvHeroPlace.text = "${snap.place} · ${snap.condition.label}"
        tvHeroTemp.text = WeatherTextFormat.temperature(snap)
        tvHeroPill.text = advice.pill
        tvHeroDelta.text = WeatherTextFormat.delta(snap)
        tvStatFeels.text = "${snap.feelsLike60C}°C"
        tvStatPrecip.text = "${snap.precipitationProbability}%"
        tvStatWet.text = "${snap.modelCount}곳 중 ${snap.wetModels}곳 비"
        tvStatPm.text = if (snap.pm25 != null) "${snap.pm25} ${snap.pm25Grade ?: ""}".trim() else "—"
        tvHeroStrip.text = advice.strip
        updateModeButtons()
        renderGuides(advice)

        compassSlots = CompassTimeline.build(snap.radar, snap.rainFuture)
        if (compassSelectedIndex !in 0 until COMPASS_SLOT_COUNT) compassSelectedIndex = CompassTimeline.DEFAULT_INDEX
        buildCompassChips()
        if (sbCompass.progress != compassSelectedIndex) sbCompass.progress = compassSelectedIndex
        applyCompassSlot()
        updateWindyCenter(snap.lat, snap.lon)
        tvRadarSummary.text = "📡 ${snap.radar.summary}" +
            (snap.radar.time?.let { " (${it} 촬영)" } ?: "")
        tvRadarTime.text = snap.radar.time?.let { "🕒 $it 촬영" } ?: ""

        chartView.setData(snap.hours.take(24))

        tvWindValue.text = "${WeatherCalculator.directionLabel(snap.windDirectionDegrees)} ${snap.windSpeedKmh}km/h"
        tvGustValue.text = "${snap.gustMaxKmh}km/h"
        tvUvValue.text = snap.uvIndex?.let {
            "${String.format(Locale.US, "%.1f", it)} ${WeatherCalculator.uvWord(it)}"
        } ?: "—"
        tvPmValue.text = snap.pm25?.let { "${it} ${snap.pm25Grade ?: WeatherCalculator.pm25Grade(it)}" } ?: "—"
        tvSun.text = "🌅 일출 ${snap.sunrise} · 🌇 일몰 ${snap.sunset}"

        renderTable(snap)
        renderDays(snap)
    }

    private fun renderEmpty(error: String?) {
        tvUpdated.text = if (refreshing) "갱신 중…" else if (error != null) "불러오기 실패" else "준비 중"
        tvUpdated.alpha = 0.7f
        llAlerts.removeAllViews()
        tvHeroIcon.text = if (error != null) "⚠️" else "🌤️"
        tvHeroPlace.text = if (error != null) "날씨를 불러오지 못했어요" else "날씨 불러오는 중…"
        tvHeroTemp.text = "—°C"
        tvHeroPill.text = "—"
        tvHeroDelta.text = if (error != null) error else "잠시만 기다려 주세요"
        tvStatFeels.text = "—°C"
        tvStatPrecip.text = "—%"
        tvStatWet.text = "${com.weathertower.app.data.WeatherModels.MODELS.size}곳 중 —곳 비"
        tvStatPm.text = "—"
        tvHeroStrip.text = if (error != null) "↻ 를 눌러 다시 시도해 주세요." else "날씨 데이터를 불러오는 중…"
        updateModeButtons()
        tvGuidesTitle.text = "${currentMode.emoji} ${currentMode.label} 맞춤 조언"
        llGuides.removeAllViews()
        compassSlots = CompassTimeline.build(RadarSummary(), FutureRainForecast())
        buildCompassChips()
        applyCompassSlot()
        val emptyTarget = FavoriteStore.targetFor(favorites, selectedKey)
        val favCenter = emptyTarget.favorite
        if (favCenter != null) {
            updateWindyCenter(favCenter.lat, favCenter.lon)
        } else {
            val defaultCenter = LocationResolver.defaultLocation()
            updateWindyCenter(defaultCenter.lat, defaultCenter.lon)
        }
        tvRadarSummary.text = "📡 레이더 확인 중…"
        tvRadarTime.text = ""
        chartView.setData(emptyList())
        tvWindValue.text = "—"
        tvGustValue.text = "—"
        tvUvValue.text = "—"
        tvPmValue.text = "—"
        tvSun.text = "🌅 일출 — · 🌇 일몰 —"
        llTable.removeAllViews()
        llDays.removeAllViews()
    }

    private fun renderAlerts(alerts: List<WeatherAlert>) {
        llAlerts.removeAllViews()
        for ((index, alert) in alerts.withIndex()) {
            val banner = TextView(this)
            banner.text = alert.badgeText()
            banner.textSize = 13f
            banner.setTypeface(null, Typeface.BOLD)
            banner.setTextColor(Color.WHITE)
            banner.includeFontPadding = false
            banner.setPadding(dp(14), dp(10), dp(14), dp(10))
            banner.setBackgroundResource(
                if (alert.severity == AlertSeverity.DANGER) R.drawable.bg_alert_danger else R.drawable.bg_alert_warn,
            )
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            if (index > 0) lp.topMargin = dp(6)
            banner.layoutParams = lp
            llAlerts.addView(banner)
        }
    }

    private fun renderGuides(advice: ModeAdvice) {
        tvGuidesTitle.text = "${currentMode.emoji} ${currentMode.label} 맞춤 조언"
        llGuides.removeAllViews()
        for ((index, pair) in advice.guides.withIndex()) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.TOP
            row.setBackgroundResource(R.drawable.bg_cell_guide)
            row.setPadding(dp(10), dp(9), dp(10), dp(9))
            val icon = TextView(this)
            icon.text = pair.first
            icon.textSize = 18f
            icon.includeFontPadding = false
            icon.setPadding(0, 0, dp(8), 0)
            val text = TextView(this)
            text.text = pair.second
            text.textSize = 13f
            text.setTextColor(UiTheme.color(this, R.attr.colorText))
            text.setLineSpacing(0f, 1.15f)
            row.addView(icon)
            row.addView(text)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            if (index > 0) lp.topMargin = dp(6)
            row.layoutParams = lp
            llGuides.addView(row)
        }
    }

    private fun renderTable(snap: WeatherSnapshot? = snapshot) {
        llTable.removeAllViews()
        if (snap == null) return
        val rows = when (currentFilter) {
            "wet" -> snap.hours.filter { it.wetModels > 0 }
            "ice" -> snap.hours.filter { it.ice }
            else -> snap.hours
        }

        // header
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.setPadding(0, dp(2), 0, dp(6))
        for ((title, width) in TABLE_COLS) {
            header.addView(makeCell(title, width, 11f, UiTheme.color(this, R.attr.colorQuiet), bold = false))
        }
        for (label in com.weathertower.app.data.WeatherModels.LABELS) {
            header.addView(makeCell(label, MODEL_COL_DP, 11f, UiTheme.color(this, R.attr.colorQuiet), bold = false))
        }
        llTable.addView(header)

        if (rows.isEmpty()) {
            val empty = TextView(this)
            empty.text = "해당 시간대가 없어요 ✨"
            empty.textSize = 12f
            empty.setTextColor(UiTheme.color(this, R.attr.colorQuiet))
            empty.setPadding(dp(6), dp(12), dp(6), dp(12))
            llTable.addView(empty)
            return
        }

        val textColor = UiTheme.color(this, R.attr.colorText)
        val quietColor = UiTheme.color(this, R.attr.colorQuiet)
        val keyColor = UiTheme.color(this, R.attr.colorKey)
        val warnColor = UiTheme.color(this, R.attr.colorWarn)
        val okColor = UiTheme.color(this, R.attr.colorOk)

        for (hour in rows) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, dp(7), 0, dp(7))

            row.addView(makeCell(WeatherTime.shortDateTime(hour.time), 64, 11.5f, textColor, bold = true))
            val probColor = if (hour.avgProb >= settings.rainProbThreshold) keyColor else textColor
            row.addView(makeCell("${hour.avgProb}%", 46, 12f, probColor, bold = true))
            row.addView(makeCell(hour.ensProb?.let { "$it%" } ?: "-", 56, 11.5f, keyColor, bold = true))
            row.addView(
                makeCell(
                    "${hour.wetModels}/${hour.validModels}곳",
                    54,
                    11f,
                    if (hour.wetModels >= 2) warnColor else okColor,
                    bold = true,
                ),
            )
            row.addView(makeCell("${hour.tempC.roundToInt()}°", 42, 11.5f, textColor, bold = false))
            row.addView(makeCell("${hour.wc60}°", 44, 11.5f, textColor, bold = false))
            for (model in hour.models) {
                val cellText: String
                val cellColor: Int
                if (model.wet) {
                    cellText = "💧${model.precipMm ?: 0.0}mm(${model.prob ?: "-"}%)"
                    cellColor = keyColor
                } else {
                    cellText = model.tempC?.let { "${it}°" } ?: "-"
                    cellColor = quietColor
                }
                row.addView(makeCell(cellText, MODEL_COL_DP, 10.5f, cellColor, bold = model.wet))
            }
            llTable.addView(row)

            val divider = View(this)
            divider.setBackgroundColor(UiTheme.color(this, R.attr.colorDivider))
            val dividerLp = LinearLayout.LayoutParams(
                dp(TABLE_COLS.sumOf { it.second } + MODEL_COL_DP * 8),
                dp(1),
            )
            divider.layoutParams = dividerLp
            llTable.addView(divider)
        }
    }

    private fun makeCell(text: String, widthDp: Int, textSize: Float, color: Int, bold: Boolean): TextView {
        val cell = TextView(this)
        cell.text = text
        cell.textSize = textSize
        cell.maxLines = 1
        cell.includeFontPadding = false
        cell.setTextColor(color)
        if (bold) cell.setTypeface(null, Typeface.BOLD)
        cell.gravity = Gravity.CENTER_VERTICAL
        cell.setPadding(dp(3), 0, dp(3), 0)
        val lp = LinearLayout.LayoutParams(dp(widthDp), LinearLayout.LayoutParams.WRAP_CONTENT)
        cell.layoutParams = lp
        return cell
    }

    private fun renderDays(snap: WeatherSnapshot? = snapshot) {
        llDays.removeAllViews()
        if (snap == null) return
        if (snap.days.isEmpty()) {
            llDays.addView(
                TextView(this).apply {
                    text = "10일 예보를 불러오지 못했어요"
                    textSize = 12f
                    setTextColor(UiTheme.color(this@MainActivity, R.attr.colorQuiet))
                    setPadding(0, dp(8), 0, dp(8))
                },
            )
            return
        }
        for ((index, day) in snap.days.withIndex()) {
            val advice = WeatherCalculator.dayAdvice(day)
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setBackgroundResource(R.drawable.bg_cell_guide)
            row.setPadding(dp(10), dp(10), dp(10), dp(10))

            val icon = TextView(this)
            icon.text = advice.icon
            icon.textSize = 21f
            icon.gravity = Gravity.CENTER
            icon.includeFontPadding = false
            icon.layoutParams = LinearLayout.LayoutParams(dp(34), LinearLayout.LayoutParams.WRAP_CONTENT)

            val dateCol = LinearLayout(this)
            dateCol.orientation = LinearLayout.VERTICAL
            dateCol.layoutParams = LinearLayout.LayoutParams(dp(54), LinearLayout.LayoutParams.WRAP_CONTENT)
            val dateText = TextView(this)
            dateText.text = if (day.date.length >= 10) {
                "${day.date.substring(5, 7).toInt()}/${day.date.substring(8, 10).toInt()}"
            } else {
                day.date
            }
            dateText.textSize = 13f
            dateText.setTypeface(null, Typeface.BOLD)
            dateText.setTextColor(UiTheme.color(this, R.attr.colorText))
            dateText.includeFontPadding = false
            val weekText = TextView(this)
            weekText.text = if (index == 0) "오늘" else day.weekday
            weekText.textSize = 11.5f
            weekText.setTextColor(UiTheme.color(this, R.attr.colorQuiet))
            dateCol.addView(dateText)
            dateCol.addView(weekText)

            val mid = LinearLayout(this)
            mid.orientation = LinearLayout.VERTICAL
            mid.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            mid.setPadding(dp(6), 0, dp(6), 0)
            val note = TextView(this)
            note.text = advice.note
            note.textSize = 13f
            note.setTypeface(null, Typeface.BOLD)
            note.setTextColor(UiTheme.color(this, R.attr.colorText))
            note.includeFontPadding = false
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            bar.max = 100
            bar.progress = day.precipProb.coerceIn(0, 100)
            bar.progressTintList = ColorStateList.valueOf(UiTheme.color(this, R.attr.colorKey))
            val barLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(8))
            barLp.topMargin = dp(6)
            bar.layoutParams = barLp
            mid.addView(note)
            mid.addView(bar)

            val tempCol = TextView(this)
            tempCol.text = "${day.lowC.roundToInt()}°/${day.highC.roundToInt()}°"
            tempCol.textSize = 13f
            tempCol.setTypeface(null, Typeface.BOLD)
            tempCol.setTextColor(UiTheme.color(this, R.attr.colorText))
            tempCol.gravity = Gravity.END
            tempCol.includeFontPadding = false
            tempCol.layoutParams = LinearLayout.LayoutParams(dp(76), LinearLayout.LayoutParams.WRAP_CONTENT)

            val pill = TextView(this)
            pill.text = advice.label
            pill.textSize = 11f
            pill.setTypeface(null, Typeface.BOLD)
            pill.gravity = Gravity.CENTER
            pill.includeFontPadding = false
            pill.setPadding(dp(8), dp(5), dp(8), dp(5))
            when (advice.level) {
                "bad" -> {
                    pill.setBackgroundResource(R.drawable.bg_pill_bad)
                    pill.setTextColor(UiTheme.color(this, R.attr.colorBad))
                }
                "warn" -> {
                    pill.setBackgroundResource(R.drawable.bg_pill_warn)
                    pill.setTextColor(UiTheme.color(this, R.attr.colorWarn))
                }
                else -> {
                    pill.setBackgroundResource(R.drawable.bg_pill_ok)
                    pill.setTextColor(UiTheme.color(this, R.attr.colorOk))
                }
            }

            row.addView(icon)
            row.addView(dateCol)
            row.addView(mid)
            row.addView(tempCol)
            row.addView(pill)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            if (index > 0) lp.topMargin = dp(8)
            row.layoutParams = lp
            llDays.addView(row)
        }
    }

    // ------------------------------------------------------------------ 강수 레이더 탭 (Windy 예보 · 통합 컴퍼스)

    private fun normalizeRadarView(view: String?): String =
        if (view == RADAR_VIEW_COMPASS) RADAR_VIEW_COMPASS else RADAR_VIEW_WINDY

    private fun buildRadarTabs() {
        llRadarTabs.removeAllViews()
        for ((index, def) in RADAR_VIEW_DEFS.withIndex()) {
            val chip = TextView(this)
            chip.text = def.second
            chip.textSize = 12.5f
            chip.setTypeface(null, Typeface.BOLD)
            chip.gravity = Gravity.CENTER
            chip.includeFontPadding = false
            chip.setPadding(dp(8), dp(8), dp(8), dp(8))
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (index > 0) lp.marginStart = dp(6)
            chip.layoutParams = lp
            val selected = def.first == currentRadarView
            chip.setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip)
            chip.setTextColor(UiTheme.color(this, if (selected) R.attr.colorOnKey else R.attr.colorText))
            chip.setOnClickListener { selectRadarView(def.first) }
            llRadarTabs.addView(chip)
        }
    }

    private fun selectRadarView(view: String) {
        val next = normalizeRadarView(view)
        if (currentRadarView == next) return
        currentRadarView = next
        getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putString(K_RADAR_VIEW, next).apply()
        buildRadarTabs()
        updateRadarViewMode()
    }

    private fun updateRadarViewMode() {
        val showWindy = currentRadarView == RADAR_VIEW_WINDY
        llWindyBox.visibility = if (showWindy) View.VISIBLE else View.GONE
        llRadarCompassBox.visibility = if (showWindy) View.GONE else View.VISIBLE
        if (showWindy) {
            if (windyPageReady) applyWindyOffset()
        } else {
            applyCompassSlot()
        }
    }

    // ------------------------------------------------------------------ Windy 미래 강수 예보 지도 (WebView)

    private fun makeChip(text: String, selected: Boolean): TextView {
        val chip = TextView(this)
        chip.text = text
        chip.textSize = 12.5f
        chip.setTypeface(null, Typeface.BOLD)
        chip.gravity = Gravity.CENTER
        chip.includeFontPadding = false
        chip.setPadding(dp(12), dp(7), dp(12), dp(7))
        chip.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        chip.setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip)
        chip.setTextColor(UiTheme.color(this, if (selected) R.attr.colorOnKey else R.attr.colorText))
        return chip
    }

    private fun buildWindyChips() {
        populateWindyChips(llWindyChips, windyOffsetHours) { selectWindyOffset(it) }
    }

    private fun populateWindyChips(container: LinearLayout, selectedHours: Int, onClick: (Int) -> Unit) {
        container.removeAllViews()
        for ((index, def) in WINDY_CHIP_DEFS.withIndex()) {
            val chip = makeChip(def.second, def.first == selectedHours)
            val lp = chip.layoutParams as LinearLayout.LayoutParams
            if (index > 0) lp.marginStart = dp(6)
            chip.layoutParams = lp
            chip.setOnClickListener { onClick(def.first) }
            container.addView(chip)
        }
    }

    private fun windyOffsetLabel(): String = if (windyOffsetHours == 0) "지금" else "+${windyOffsetHours}시간"

    private fun setupWindy() {
        windyWeb.pageListener = object : WindyWebView.PageListener {
            override fun onWindyPageStarted(url: String?) {
                windyPageReady = false
            }

            override fun onWindyPageFinished(url: String?) {
                windyPageReady = true
                if (windySkipJumpOnce) {
                    windySkipJumpOnce = false
                    uiHandler.postDelayed({ refreshWindyStatus() }, 700)
                } else {
                    uiHandler.postDelayed({ applyWindyOffset() }, 350)
                }
            }
        }
        btnWindyPlay.setOnClickListener { toggleWindyPlay() }
        btnWindyFull.setOnClickListener { showWindyFullscreen() }
        btnWindyBrowser.setOnClickListener {
            val s = snapshot
            openUrl(WeatherApi.windyRainUrl(s?.lat ?: LocationResolver.DEFAULT_LAT, s?.lon ?: LocationResolver.DEFAULT_LON))
        }
        updatePlayButton(btnWindyPlay, windyPlaying)
    }

    private fun updateWindyCenter(lat: Double, lon: Double) {
        val oldLat = windyLoadedLat
        val oldLon = windyLoadedLon
        if (oldLat != null && oldLon != null &&
            kotlin.math.abs(oldLat - lat) < 0.0005 && kotlin.math.abs(oldLon - lon) < 0.0005
        ) return
        windyLoadedLat = lat
        windyLoadedLon = lon
        windyPageReady = false
        tvWindyTime.text = "🕒 ${windyOffsetLabel()} · 불러오는 중…"
        windyWeb.loadUrl(WeatherApi.windyEmbedUrl(lat, lon))
    }

    private fun selectWindyOffset(hours: Int) {
        windyOffsetHours = hours
        buildWindyChips()
        if (!windyPageReady) {
            tvWindyTime.text = "🕒 ${windyOffsetLabel()} · 불러오는 중…"
            return
        }
        applyWindyOffset()
    }

    /**
     * 현재 시각 기준 hours 시간 뒤에 가장 가까운 Windy 예보 스텝(3시간 간격)으로 타임라인을 옮긴다.
     * 지금(0)은 현재 유효한 스텝(floor), +N시간은 가장 가까운 스텝(round) + 20분(픽셀 반올림 보정).
     */
    private fun windyJumpJs(hours: Int): String = """
        (function(){
          try{
            var line=document.querySelector('.progress-line');
            var pb=document.getElementById('plugin-progress-bar');
            if(!line||!pb){return 'no-bar';}
            var w=pb.offsetWidth-45;
            if(w<=0){return 'no-width';}
            var r=line.getBoundingClientRect();
            var d=new Date();
            var start=new Date(d.getFullYear(),d.getMonth(),d.getDate(),0,0,0,0).getTime();
            var STEP=3*3600000, now=Date.now(), hours=$hours;
            var step = hours<=0 ? Math.floor(now/STEP)*STEP : Math.round((now+hours*3600000)/STEP)*STEP;
            var target = step + 20*60000;
            var frac=(target-start)/(144*3600000);
            if(frac<0){frac=0;} if(frac>1){frac=1;}
            var x=r.left+frac*w+0.5, y=r.top+r.height/2;
            line.dispatchEvent(new MouseEvent('mouseup',{bubbles:true,clientX:x,clientY:y,pageX:x+window.scrollX,pageY:y+window.scrollY}));
            return 'ok';
          }catch(e){return 'err:'+e;}
        })()
    """.trimIndent()

    private fun applyWindyOffset() {
        if (!windyPageReady) return
        tvWindyTime.text = "🕒 ${windyOffsetLabel()} · 이동 중…"
        windyWeb.evaluateJavascript(windyJumpJs(windyOffsetHours)) { raw ->
            val result = raw ?: ""
            if (!result.contains("ok")) {
                // 예외: 타임라인 DOM 이 준비되지 않았으면 캘린더 파라미터로 다시 연다.
                val lat = windyLoadedLat
                val lon = windyLoadedLon
                if (lat != null && lon != null) {
                    windySkipJumpOnce = true
                    windyWeb.loadUrl(WeatherApi.windyEmbedUrl(lat, lon, windyOffsetHours))
                }
                return@evaluateJavascript
            }
            uiHandler.postDelayed({ refreshWindyStatus() }, 900)
            uiHandler.postDelayed({ refreshWindyStatus() }, 2200)
        }
    }

    private fun windyStatusJs(): String =
        "(function(){try{var b=document.querySelector('.main-timecode .box');" +
            "var p=document.getElementById('playpause');" +
            "return (b?b.textContent:'')+'\\t'+(p&&p.className.indexOf('off')<0?'on':'off');}catch(e){return '';}})()"

    private fun windyPlayToggleJs(): String =
        "(function(){try{var p=document.getElementById('playpause');if(!p){return 'none';}p.click();" +
            "return p.className.indexOf('off')<0?'on':'off';}catch(e){return 'err';}})()"

    private fun parseJsString(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return runCatching {
            val v = JSONTokener(raw).nextValue()
            if (v is String) v else ""
        }.getOrDefault("")
    }

    private fun refreshWindyStatus() {
        if (!windyPageReady) return
        windyWeb.evaluateJavascript(windyStatusJs()) { raw ->
            val status = parseJsString(raw)
            if (status.isEmpty()) return@evaluateJavascript
            val parts = status.split('\t')
            val time = parts.getOrNull(0)?.trim().orEmpty()
            val playing = parts.getOrNull(1) == "on"
            windyPlaying = playing
            if (time.isNotEmpty()) tvWindyTime.text = "🕒 ${windyOffsetLabel()} · $time"
            updatePlayButton(btnWindyPlay, windyPlaying)
            scheduleWindyTicker()
        }
    }

    private fun scheduleWindyTicker() {
        uiHandler.removeCallbacks(windyStatusTicker)
        if (windyPlaying && currentRadarView == RADAR_VIEW_WINDY) {
            uiHandler.postDelayed(windyStatusTicker, 1200)
        }
    }

    private fun updatePlayButton(button: TextView, playing: Boolean) {
        button.text = if (playing) "⏸ 일시정지" else "▶ 재생"
    }

    private fun toggleWindyPlay() {
        if (!windyPageReady) return
        windyWeb.evaluateJavascript(windyPlayToggleJs()) { raw ->
            val state = parseJsString(raw)
            windyPlaying = state == "on"
            updatePlayButton(btnWindyPlay, windyPlaying)
            uiHandler.removeCallbacks(windyStatusTicker)
            if (windyPlaying) uiHandler.postDelayed(windyStatusTicker, 600)
            else uiHandler.postDelayed({ refreshWindyStatus() }, 300)
        }
    }

    private val windyStatusTicker = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            refreshWindyStatus()
        }
    }

    /** 크게 보기: 화면 가득 차는 대화상자에 같은 Windy 지도 + 시간대 칩 + 재생 버튼을 띄운다. */
    private fun showWindyFullscreen() {
        windyDialog?.dismiss()
        val lat = windyLoadedLat ?: snapshot?.lat ?: LocationResolver.defaultLocation().lat
        val lon = windyLoadedLon ?: snapshot?.lon ?: LocationResolver.defaultLocation().lon

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1220"))
            setPadding(dp(10), dp(10), dp(10), dp(8))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "🌧️ 미래 강수 예보 · Windy"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClose = TextView(this).apply {
            text = "✕ 닫기"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FDE68A"))
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setBackgroundResource(R.drawable.bg_chip)
        }
        header.addView(title)
        header.addView(btnClose)

        val web = WindyWebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        val tvTime = TextView(this).apply {
            text = "🕒 ${windyOffsetLabel()} · 불러오는 중…"
            textSize = 12f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnPlay = TextView(this).apply {
            text = if (windyPlaying) "⏸ 일시정지" else "▶ 재생"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(UiTheme.color(this@MainActivity, R.attr.colorKey))
            setBackgroundResource(R.drawable.bg_chip)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        row.addView(tvTime)
        row.addView(btnPlay)

        val chipsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6) }
        }
        val chipsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipsScroll.addView(chipsRow)

        root.addView(header)
        root.addView(web)
        root.addView(row)
        root.addView(chipsScroll)

        var dialogReady = false

        fun refreshDialogStatus() {
            if (!dialogReady) return
            web.evaluateJavascript(windyStatusJs()) { raw ->
                val status = parseJsString(raw)
                if (status.isEmpty()) return@evaluateJavascript
                val parts = status.split('\t')
                val time = parts.getOrNull(0)?.trim().orEmpty()
                val playing = parts.getOrNull(1) == "on"
                windyPlaying = playing
                if (time.isNotEmpty()) tvTime.text = "🕒 ${windyOffsetLabel()} · $time"
                updatePlayButton(btnPlay, playing)
                updatePlayButton(btnWindyPlay, windyPlaying)
            }
        }

        fun jumpDialog() {
            if (!dialogReady) return
            tvTime.text = "🕒 ${windyOffsetLabel()} · 이동 중…"
            web.evaluateJavascript(windyJumpJs(windyOffsetHours)) { _ ->
                uiHandler.postDelayed({ refreshDialogStatus() }, 900)
                uiHandler.postDelayed({ refreshDialogStatus() }, 2200)
            }
        }

        fun buildDialogChips() {
            populateWindyChips(chipsRow, windyOffsetHours) { hours ->
                windyOffsetHours = hours
                buildWindyChips()
                buildDialogChips()
                if (windyPageReady) applyWindyOffset()
                jumpDialog()
            }
        }

        web.pageListener = object : WindyWebView.PageListener {
            override fun onWindyPageStarted(url: String?) {
                dialogReady = false
            }

            override fun onWindyPageFinished(url: String?) {
                dialogReady = true
                uiHandler.postDelayed({ jumpDialog() }, 350)
            }
        }
        btnPlay.setOnClickListener {
            if (!dialogReady) return@setOnClickListener
            web.evaluateJavascript(windyPlayToggleJs()) { raw ->
                val state = parseJsString(raw)
                windyPlaying = state == "on"
                updatePlayButton(btnPlay, windyPlaying)
                updatePlayButton(btnWindyPlay, windyPlaying)
                uiHandler.postDelayed({ refreshDialogStatus() }, 500)
            }
        }

        web.loadUrl(WeatherApi.windyEmbedUrl(lat, lon, if (windyOffsetHours == 0) null else windyOffsetHours))

        val dialog = AlertDialog.Builder(this).setView(root).create()
        dialog.setOnDismissListener {
            if (windyDialog === dialog) windyDialog = null
            runCatching { web.destroy() }
            if (windyPageReady) refreshWindyStatus()
        }
        btnClose.setOnClickListener { dialog.dismiss() }
        windyDialog = dialog
        buildDialogChips()
        dialog.show()
        dialog.window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
        )
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.parseColor("#0B1220")))
    }

    // ------------------------------------------------------------------ 과거~미래 통합 30km 컴퍼스

    private fun buildCompassChips() {
        llCompassChips.removeAllViews()
        val labels = compassSlots.map { it.chipLabel }.ifEmpty { listOf("−1h", "−30m", "지금", "+1h", "+2h", "+3h") }
        for ((index, label) in labels.withIndex()) {
            val chip = makeChip(label, index == compassSelectedIndex)
            val lp = chip.layoutParams as LinearLayout.LayoutParams
            if (index > 0) lp.marginStart = dp(6)
            chip.layoutParams = lp
            chip.setOnClickListener { selectCompassSlot(index) }
            llCompassChips.addView(chip)
        }
    }

    private fun setupCompassControls() {
        sbCompass.max = COMPASS_SLOT_COUNT - 1
        sbCompass.progressTintList = ColorStateList.valueOf(UiTheme.color(this, R.attr.colorKey))
        sbCompass.thumbTintList = ColorStateList.valueOf(UiTheme.color(this, R.attr.colorKey))
        sbCompass.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) selectCompassSlot(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        buildCompassChips()
    }

    private fun selectCompassSlot(index: Int) {
        if (index !in 0 until COMPASS_SLOT_COUNT) return
        compassSelectedIndex = index
        buildCompassChips()
        if (sbCompass.progress != index) sbCompass.progress = index
        applyCompassSlot()
    }

    private fun applyCompassSlot() {
        val slot = compassSlots.getOrNull(compassSelectedIndex) ?: return
        if (slot.kind == CompassTimeline.KIND_PAST) {
            radarCompass.showPast(slot.past)
            tvCompassSlot.text = "🕒 ${slot.chipLabel} · ${slot.timeLabel ?: "--:--"} · 실측(RainViewer)"
        } else {
            radarCompass.showFuture(slot.future)
            tvCompassSlot.text = "🔮 ${slot.chipLabel} · ${slot.timeLabel ?: "--:--"} · 예보(Open-Meteo)"
        }
        tvCompassSummary.text = slot.summary
    }

    // ------------------------------------------------------------------ 앱 내 원클릭 자동 업데이트

    private fun onUpdateButtonClick() {
        val release = latestRelease
        if (release != null && UpdateChecker.isNewer(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, release)) {
            showUpdateDialog(release)
        } else {
            checkForUpdate(silent = false)
        }
    }

    private fun renderVersionBar() {
        val versionLabel = "v${BuildConfig.VERSION_NAME}"
        val release = latestRelease
        if (release != null && UpdateChecker.isNewer(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, release)) {
            tvVersion.text = "🚀 새 버전 ${release.tag} 사용 가능"
            tvVersion.setTextColor(UiTheme.color(this, R.attr.colorKey))
            tvVersion.setTypeface(null, Typeface.BOLD)
            btnUpdate.text = "⬇ 지금 업데이트"
            btnUpdate.setBackgroundResource(R.drawable.bg_chip_selected)
            btnUpdate.setTextColor(UiTheme.color(this, R.attr.colorOnKey))
        } else {
            tvVersion.text = if (updateCheckedOk) "버전 $versionLabel · 최신 버전" else "버전 $versionLabel"
            tvVersion.setTextColor(UiTheme.color(this, R.attr.colorQuiet))
            tvVersion.setTypeface(null, Typeface.NORMAL)
            btnUpdate.text = "🔄 업데이트 확인"
            btnUpdate.setBackgroundResource(R.drawable.bg_chip)
            btnUpdate.setTextColor(UiTheme.color(this, R.attr.colorKey))
        }
    }

    private fun checkForUpdate(silent: Boolean) {
        if (updateCheckInFlight) return
        updateCheckInFlight = true
        if (!silent) btnUpdate.text = "확인 중…"
        Thread {
            val release = UpdateChecker.fetchLatest()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                updateCheckInFlight = false
                if (release == null) {
                    if (!silent) {
                        renderVersionBar()
                        showBanner("업데이트 확인 실패 — 인터넷 연결을 확인해 주세요.", urgent = false)
                    }
                    return@runOnUiThread
                }
                updateCheckedOk = true
                val newer = UpdateChecker.isNewer(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, release)
                latestRelease = if (newer) release else null
                renderVersionBar()
                if (newer) {
                    if (silent) {
                        showBanner("🚀 새 버전 ${release.tag}이(가) 나왔어요. 위의 '⬇ 지금 업데이트'를 눌러 주세요.", urgent = false)
                    } else {
                        showUpdateDialog(release)
                    }
                } else if (!silent) {
                    showBanner("최신 버전(v${BuildConfig.VERSION_NAME})을 쓰고 있어요.", urgent = false)
                }
            }
        }.start()
    }

    private fun showUpdateDialog(release: UpdateChecker.LatestRelease) {
        updateDialog?.dismiss()
        val asset = UpdateChecker.pickApkAsset(release)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        val tvTitle = TextView(this).apply {
            text = "🆕 새 버전 ${release.tag}"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(UiTheme.color(this@MainActivity, R.attr.colorText))
        }
        val tvNotes = TextView(this).apply {
            text = UpdateChecker.displayNotes(release)
            textSize = 13.5f
            setLineSpacing(0f, 1.15f)
            setTextColor(UiTheme.color(this@MainActivity, R.attr.colorText))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(10)
            layoutParams = lp
        }
        val tvMeta = TextView(this).apply {
            val parts = ArrayList<String>()
            val size = asset?.sizeBytes ?: 0L
            if (size > 0) parts += "APK ${UpdateChecker.formatBytes(size)}"
            if (release.publishedAt.length >= 10) parts += "${release.publishedAt.substring(0, 10)} 게시"
            parts += "현재 v${BuildConfig.VERSION_NAME}"
            text = parts.joinToString(" · ")
            textSize = 12f
            setTextColor(UiTheme.color(this@MainActivity, R.attr.colorQuiet))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(8)
            layoutParams = lp
        }
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = ColorStateList.valueOf(UiTheme.color(this@MainActivity, R.attr.colorKey))
            visibility = View.GONE
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(10))
            lp.topMargin = dp(12)
            layoutParams = lp
        }
        val tvStatus = TextView(this).apply {
            text = ""
            textSize = 12.5f
            setTextColor(UiTheme.color(this@MainActivity, R.attr.colorQuiet))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(4)
            layoutParams = lp
        }
        root.addView(tvTitle)
        root.addView(tvNotes)
        root.addView(tvMeta)
        root.addView(progress)
        root.addView(tvStatus)

        val dialog = AlertDialog.Builder(this)
            .setView(root)
            .setPositiveButton("⬇ 지금 업데이트", null)
            .setNegativeButton("나중에", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                latestRelease = release
                startUpdateOrAskPermission(release, progress, tvStatus, dialog)
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(UiTheme.color(this, R.attr.colorQuiet))
        }
        dialog.setOnDismissListener {
            if (updateDialog === dialog) {
                updateDialog = null
                updateProgressBar = null
                updateStatusText = null
            }
        }
        updateDialog = dialog
        updateProgressBar = progress
        updateStatusText = tvStatus
        dialog.show()
    }

    private fun canInstallPackages(): Boolean = packageManager.canRequestPackageInstalls()

    /** "알 수 없는 앱 설치" 권한을 확인하고, 없으면 설정 화면으로 안내한 뒤 다운로드를 시작한다. */
    private fun startUpdateOrAskPermission(
        release: UpdateChecker.LatestRelease,
        progress: ProgressBar,
        status: TextView,
        dialog: AlertDialog,
    ) {
        if (!canInstallPackages()) {
            pendingInstallAfterPermission = true
            latestRelease = release
            status.text = "'알 수 없는 앱 설치' 권한을 허용해 주세요. 설정에서 '날씨 관제탑'을 켜면 자동으로 이어집니다."
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName"),
                    ),
                )
            } catch (e: Exception) {
                showBanner("설정 화면을 열 수 없습니다. 앱 정보 → 알 수 없는 앱 설치에서 허용해 주세요.", urgent = false)
            }
            return
        }
        if (downloadingUpdate) return
        val asset = UpdateChecker.pickApkAsset(release) ?: run {
            status.text = "릴리스에 APK 파일이 없습니다."
            return
        }
        downloadingUpdate = true
        progress.visibility = View.VISIBLE
        progress.progress = 0
        status.text = "다운로드 준비 중…"
        val appContext = applicationContext
        Thread {
            val dir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            val file = File(dir, "weather-tower-app-${release.tag}-debug.apk")
            var ok = UpdateChecker.verifyDownload(file, asset)
            if (ok) {
                uiHandler.post { if (!isFinishing && !isDestroyed) updateProgressUi(progress, status, 100) }
            } else {
                if (file.exists()) file.delete()
                ok = UpdateChecker.downloadApk(asset.downloadUrl, file, onProgress = { pct ->
                    uiHandler.post {
                        if (!isFinishing && !isDestroyed) updateProgressUi(progress, status, pct)
                    }
                })
            }
            val verified = ok && UpdateChecker.verifyDownload(file, asset)
            uiHandler.post {
                if (isFinishing || isDestroyed) return@post
                downloadingUpdate = false
                if (verified) {
                    updateProgressUi(progress, status, 100)
                    status.text = "다운로드 완료 — 설치 화면에서 '설치'를 눌러 주세요."
                    dialog.dismiss()
                    launchInstaller(file)
                } else {
                    progress.visibility = View.GONE
                    status.text = "다운로드 실패 — 잠시 후 다시 시도해 주세요."
                }
            }
        }.start()
    }

    private fun updateProgressUi(progress: ProgressBar, status: TextView, pct: Int) {
        progress.visibility = View.VISIBLE
        progress.progress = pct.coerceIn(0, 100)
        status.text = if (pct >= 100) "다운로드 완료 — 설치 준비 중…" else "다운로드 중… $pct%"
    }

    private fun launchInstaller(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            showBanner("설치 화면이 열립니다. '설치'를 누르면 새 버전으로 업데이트됩니다.", urgent = false)
        } catch (e: Exception) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName"),
                    ),
                )
            } catch (_: Exception) {
            }
            showBanner("설치 화면을 열지 못했습니다: ${e.message ?: "오류"}", urgent = false)
        }
    }

    /** 설정 화면에서 '알 수 없는 앱 설치'를 허용하고 돌아오면 열려 있는 업데이트 창에서 다운로드를 이어 간다. */
    private fun resumePendingUpdateIfAllowed() {
        if (!pendingInstallAfterPermission || !canInstallPackages()) return
        pendingInstallAfterPermission = false
        val release = latestRelease ?: return
        val dialog = updateDialog
        val progress = updateProgressBar
        val status = updateStatusText
        if (dialog != null && dialog.isShowing && progress != null && status != null && !downloadingUpdate) {
            startUpdateOrAskPermission(release, progress, status, dialog)
        } else if (!downloadingUpdate) {
            showUpdateDialog(release)
        }
    }
}
