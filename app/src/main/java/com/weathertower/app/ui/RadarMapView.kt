package com.weathertower.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import com.weathertower.app.data.RadarAnalyzer
import com.weathertower.app.data.RadarFrame
import com.weathertower.app.data.RadarMapMath
import com.weathertower.app.data.RadarMapMeta
import com.weathertower.app.data.RadarMapParser

/**
 * 움직이는 실시간 레이더 지도.
 *
 * - 다크 베이스 지도(Esri World Dark Gray) + 지명 라벨 + RainViewer 레이더 타일(현재 프레임)을 겹쳐 그린다.
 * - 내 위치(centerLat/centerLon)를 화면 가운데에 두고, 레이더 줌은 z=7 → 오류 타일이면 z=6 폴백.
 * - 프레임은 최근 1~2시간(past) + nowcast 예측을 FRAME_INTERVAL_MS 간격으로 자동 루프 재생하며,
 *   현재 프레임과 다음 프레임 타일을 미리 받아 둔다.
 * - 모든 레이더 줌이 오류 타일이면 지도 위에 "레이더 확인 불가"를 표시한다.
 */
class RadarMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        fun onFrameChanged(index: Int, count: Int, forecast: Boolean)
        fun onRadarAvailabilityChanged(available: Boolean)
    }

    companion object {
        const val MAP_ZOOM = 7
        /** 한 타일(256px)을 화면에서 몇 dp 크기로 그릴지. 160dp → 360dp 화면에 약 2.2타일(≈550km) 폭. */
        const val TILE_RENDER_DP = 160f
        const val FRAME_INTERVAL_MS = 650L
        const val ATTRIBUTION = "지도 © Esri · OpenStreetMap · 레이더 © RainViewer"
    }

    private val density = resources.displayMetrics.density
    private val tilePx = TILE_RENDER_DP * density
    private val handler = Handler(Looper.getMainLooper())

    private var centerLat = 37.2636
    private var centerLon = 127.0286
    private var meta: RadarMapMeta? = null
    private var frameIndex = 0
    private var radarZoom = RadarAnalyzer.RADAR_ZOOM
    private var radarUnavailable = false
    private var radarTileSeen = false
    private var playing = true

    var listener: Listener? = null

    private val bgPaint = Paint().apply { color = 0xFF0B1220.toInt() }
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private val dotRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF60A5FA.toInt()
        strokeWidth = dp(2.5f)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val dotHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3360A5FA }
    private val statusBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC0B1220.toInt() }
    private val statusTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEAF1FA.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val attributionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB3DCE6F5.toInt()
        textAlign = Paint.Align.RIGHT
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (!playing) return
            if (windowVisibility != VISIBLE || !isShown) {
                handler.postDelayed(this, FRAME_INTERVAL_MS * 2)
                return
            }
            val count = frameCount()
            if (count > 1) {
                frameIndex = (frameIndex + 1) % count
                notifyFrame()
                invalidate()
            }
            handler.postDelayed(this, FRAME_INTERVAL_MS)
        }
    }

    private fun dp(value: Float): Float = value * density

    // ------------------------------------------------------------------ public API

    fun setCenter(lat: Double, lon: Double) {
        if (lat == centerLat && lon == centerLon) return
        centerLat = lat
        centerLon = lon
        invalidate()
    }

    /** 새 weather-maps.json 메타 적용(5분 자동 갱신·최초 로드). 재생 위치는 처음 프레임으로 돌아간다. */
    fun setMeta(newMeta: RadarMapMeta?) {
        meta = newMeta
        frameIndex = 0
        radarZoom = RadarAnalyzer.RADAR_ZOOM
        radarUnavailable = false
        radarTileSeen = false
        RadarTileCache.clearFailures()
        notifyFrame()
        notifyAvailability()
        invalidate()
    }

    fun frameCount(): Int = meta?.frames?.size ?: 0

    fun currentFrame(): RadarFrame? {
        val frames = meta?.frames ?: return null
        if (frames.isEmpty()) return null
        return frames[frameIndex.coerceIn(0, frames.size - 1)]
    }

    fun isPlaying(): Boolean = playing

    /** 재생 ↔ 일시정지 전환. 새 재생 상태를 돌려준다. */
    fun togglePlay(): Boolean {
        setPlaying(!playing)
        return playing
    }

    fun setPlaying(value: Boolean) {
        if (playing == value) return
        playing = value
        handler.removeCallbacks(ticker)
        if (playing && isAttachedToWindow) handler.postDelayed(ticker, FRAME_INTERVAL_MS)
        invalidate()
    }

    fun isRadarAvailable(): Boolean = !radarUnavailable

    fun currentRadarZoom(): Int = radarZoom

    // ------------------------------------------------------------------ lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RadarTileCache.onTileDone = { result -> onTileResult(result) }
        handler.removeCallbacks(ticker)
        if (playing) handler.postDelayed(ticker, FRAME_INTERVAL_MS)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(ticker)
        RadarTileCache.onTileDone = null
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE && playing && isAttachedToWindow) {
            handler.removeCallbacks(ticker)
            handler.postDelayed(ticker, FRAME_INTERVAL_MS)
        }
    }

    private fun onTileResult(result: RadarTileCache.TileResult) {
        if (result.radar && result.errorTile) {
            val errorZoom = zoomFromRadarKey(result.key)
            if (errorZoom != null && errorZoom == radarZoom) {
                // "Zoom Level Not Supported" 오류 타일 → 더 낮은 줌(ZOOM_CHAIN)으로 폴백
                val next = RadarAnalyzer.ZOOM_CHAIN.firstOrNull { it < radarZoom }
                if (next != null) {
                    radarZoom = next
                    radarTileSeen = false
                    RadarTileCache.clearFailures()
                    notifyAvailability()
                    invalidate()
                } else if (!radarUnavailable) {
                    radarUnavailable = true
                    notifyAvailability()
                    invalidate()
                }
            }
            return
        }
        if (result.radar && !result.errorTile) radarTileSeen = true
        invalidate()
    }

    private fun zoomFromRadarKey(key: String): Int? {
        // key = "radar|{zoom}|{frame}|{x}|{y}"
        val parts = key.split('|')
        return if (parts.size >= 5 && parts[0] == "radar") parts[1].toIntOrNull() else null
    }

    private fun notifyFrame() {
        val count = frameCount()
        if (count == 0) {
            listener?.onFrameChanged(0, 0, false)
            return
        }
        val frame = meta!!.frames[frameIndex.coerceIn(0, count - 1)]
        listener?.onFrameChanged(frameIndex, count, frame.forecast)
    }

    private fun notifyAvailability() {
        listener?.onRadarAvailabilityChanged(!radarUnavailable)
    }

    // ------------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val m = meta

        // 1) 다크 베이스 지도
        val baseTiles = RadarMapMath.tilesForView(centerLat, centerLon, MAP_ZOOM, w, h, tilePx)
        for (t in baseTiles) {
            val key = "base|${t.x}|${t.y}"
            val bmp = RadarTileCache.peek(key)
            if (bmp != null) {
                drawTile(canvas, bmp, t)
            } else {
                RadarTileCache.request(key, RadarMapParser.baseTileUrl(MAP_ZOOM, t.x, t.y), radar = false, sampleSize = 1)
            }
        }

        // 2) 레이더 오버레이(현재 프레임) + 다음 프레임 미리 받기
        val frames = m?.frames ?: emptyList()
        if (m != null && frames.isNotEmpty()) {
            val idx = frameIndex.coerceIn(0, frames.size - 1)
            val frame = frames[idx]
            val overlayTiles = RadarMapMath.overlayTilesForView(
                centerLat, centerLon, MAP_ZOOM, radarZoom, w, h, tilePx,
            )
            val sample = if (radarZoom == MAP_ZOOM) 2 else 1
            for (t in overlayTiles) {
                val key = "radar|$radarZoom|$idx|${t.x}|${t.y}"
                val bmp = RadarTileCache.peek(key)
                if (bmp != null) {
                    drawTile(canvas, bmp, t)
                } else {
                    RadarTileCache.request(
                        key,
                        RadarMapParser.radarTileUrl(m.host, frame.path, radarZoom, t.x, t.y),
                        radar = true,
                        sampleSize = sample,
                    )
                }
            }
            // 다음 프레임(루프) 타일을 미리 받아 재생이 끊기지 않게 한다
            if (frames.size > 1) {
                val nextIdx = (idx + 1) % frames.size
                val next = frames[nextIdx]
                for (t in overlayTiles) {
                    val key = "radar|$radarZoom|$nextIdx|${t.x}|${t.y}"
                    if (RadarTileCache.peek(key) == null) {
                        RadarTileCache.request(
                            key,
                            RadarMapParser.radarTileUrl(m.host, next.path, radarZoom, t.x, t.y),
                            radar = true,
                            sampleSize = sample,
                        )
                    }
                }
            }
        }

        // 3) 도시 이름 라벨(레이더 위에 그려 글자가 가려지지 않게)
        for (t in baseTiles) {
            val key = "label|${t.x}|${t.y}"
            val bmp = RadarTileCache.peek(key)
            if (bmp != null) {
                drawTile(canvas, bmp, t)
            } else {
                RadarTileCache.request(key, RadarMapParser.labelTileUrl(MAP_ZOOM, t.x, t.y), radar = false, sampleSize = 1)
            }
        }

        // 4) 상태 문구
        if (m == null) {
            drawStatus(canvas, w, h, "🛰️ 레이더 지도 불러오는 중…")
        } else if (radarUnavailable) {
            drawStatus(canvas, w, h, "레이더 확인 불가")
        } else if (!radarTileSeen) {
            drawStatus(canvas, w, h, "레이더 불러오는 중…")
        }

        // 5) 내 위치 표시
        val cx = w / 2f
        val cy = h / 2f
        canvas.drawCircle(cx, cy, dp(11f), dotHaloPaint)
        canvas.drawCircle(cx, cy, dp(6f), dotPaint)
        canvas.drawCircle(cx, cy, dp(6f), dotRingPaint)

        // 6) 출처 표기
        attributionPaint.textSize = sp(8.5f)
        canvas.drawText(ATTRIBUTION, w - dp(6f), h - dp(5f), attributionPaint)
    }

    private fun drawTile(canvas: Canvas, bitmap: Bitmap, t: RadarMapMath.TilePlacement) {
        dst.set(t.leftPx, t.topPx, t.leftPx + t.sizePx, t.topPx + t.sizePx)
        canvas.drawBitmap(bitmap, null, dst, tilePaint)
    }

    private fun drawStatus(canvas: Canvas, w: Float, h: Float, text: String) {
        statusTextPaint.textSize = sp(12.5f)
        val textWidth = statusTextPaint.measureText(text)
        val padX = dp(12f)
        val padY = dp(8f)
        val cx = w / 2f
        val cy = h / 2f - dp(30f)
        val halfW = textWidth / 2f + padX
        dst.set(cx - halfW, cy - dp(15f) - padY, cx + halfW, cy + dp(5f) + padY)
        canvas.drawRoundRect(dst, dp(14f), dp(14f), statusBgPaint)
        canvas.drawText(text, cx, cy, statusTextPaint)
    }

    private fun sp(value: Float): Float =
        android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics,
        )
}
