package com.weathertower.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import com.weathertower.app.data.FutureRainPoint
import com.weathertower.app.data.FutureRainSlot
import com.weathertower.app.data.PastRadarSlot
import com.weathertower.app.data.RadarAnalyzer
import com.weathertower.app.data.RadarPoint
import kotlin.math.hypot
import kotlin.math.min

/**
 * 과거~미래 통합 30km 원형 컴퍼스.
 * - 내 위치 중심 N/E/S/W, 반경 10/20/30km 링.
 * - 실측(과거·현재, RainViewer): 노랑(보통)·분홍(강한) 점.
 * - 예보(+1/+2/+3시간, Open-Meteo 25점 격자): 하늘·파랑 점/블롭(강수량·확률에 따라 크기·진하기).
 * - 최근접/대표 강수 지점 방향 화살표.
 */
class RadarCompassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private companion object {
        const val MODE_NONE = 0
        const val MODE_PAST = 1
        const val MODE_FUTURE = 2
    }

    private var mode = MODE_NONE
    private var pastPoints: List<RadarPoint> = emptyList()
    private var futurePoints: List<FutureRainPoint> = emptyList()
    private var nearestKm: Double? = null
    private var nearestDxKm: Double? = null
    private var nearestDyKm: Double? = null
    private var hasEcho = false
    private var emptyText = "레이더 정보 없음"

    private val density = resources.displayMetrics.density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF13213A.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF3E5677.toInt()
        strokeWidth = dp(1f)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x55FFFFFF
        strokeWidth = dp(1f)
    }
    private val ringOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x88FFFFFF.toInt()
        strokeWidth = dp(1.2f)
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x30FFFFFF
        strokeWidth = dp(1f)
    }
    // 실측(과거) 점: 노랑·분홍
    private val echoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFBBF24.toInt() }
    private val echoGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x44FBBF24 }
    private val strongPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFB7185.toInt() }
    private val strongGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x44FB7185 }
    // 예보(미래) 점: 하늘·파랑
    private val futureCorePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val futureGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    // 화살표: 실측 시안 / 예보 하늘파랑
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF67E8F9.toInt()
        strokeWidth = dp(1.8f)
        pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(4f)), 0f)
    }
    private val arrowHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF67E8F9.toInt() }
    private val futureArrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF7DD3FC.toInt()
        strokeWidth = dp(1.8f)
        pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(4f)), 0f)
    }
    private val futureArrowHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7DD3FC.toInt() }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val centerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF60A5FA.toInt()
        strokeWidth = dp(2f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEAF1FA.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val quietPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFA9C0DA.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val ringLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9FB3CC.toInt()
        textAlign = Paint.Align.LEFT
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    fun clear() {
        mode = MODE_NONE
        pastPoints = emptyList()
        futurePoints = emptyList()
        nearestKm = null
        nearestDxKm = null
        nearestDyKm = null
        hasEcho = false
        emptyText = "레이더 정보 없음"
        invalidate()
    }

    /** 실측(과거·현재) 레이더 슬롯 표시. */
    fun showPast(slot: PastRadarSlot?) {
        if (slot == null || !slot.ok) {
            clear()
            emptyText = "레이더 정보 없음"
            invalidate()
            return
        }
        mode = MODE_PAST
        pastPoints = slot.points
        futurePoints = emptyList()
        nearestKm = slot.nearestKm
        nearestDxKm = slot.nearestDxKm
        nearestDyKm = slot.nearestDyKm
        hasEcho = slot.echoPct >= RadarAnalyzer.ECHO_MIN_PCT && slot.nearestKm != null
        emptyText = "반경 30km 강수 없음"
        invalidate()
    }

    /** 미래(+1/+2/+3시간) 예보 슬롯 표시. */
    fun showFuture(slot: FutureRainSlot?) {
        if (slot == null || !slot.ok) {
            clear()
            emptyText = "예보 정보 없음"
            invalidate()
            return
        }
        mode = MODE_FUTURE
        pastPoints = emptyList()
        futurePoints = slot.points
        nearestKm = slot.nearestKm
        nearestDxKm = slot.nearestDxKm
        nearestDyKm = slot.nearestDyKm
        val hasRain = slot.maxPrecipMm >= 0.05
        val hasChance = slot.maxProb >= 20
        hasEcho = (hasRain || hasChance) && slot.nearestKm != null
        emptyText = if (hasChance && !hasRain) {
            "강수량은 적음 · 확률 ${slot.maxProb}%"
        } else {
            "반경 30km 강수 예보 없음"
        }
        invalidate()
    }

    private fun dp(value: Float): Float = value * density
    private fun sp(value: Float): Float =
        android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val outerRadius = min(w, h) / 2f - dp(2f)
        val r = outerRadius - dp(18f)

        canvas.drawCircle(cx, cy, outerRadius, bgPaint)
        canvas.drawCircle(cx, cy, outerRadius - dp(0.5f), borderPaint)

        // 10 / 20 / 30km rings
        canvas.drawCircle(cx, cy, r, ringOuterPaint)
        canvas.drawCircle(cx, cy, r * 2f / 3f, ringPaint)
        canvas.drawCircle(cx, cy, r / 3f, ringPaint)
        canvas.drawLine(cx - r, cy, cx + r, cy, crossPaint)
        canvas.drawLine(cx, cy - r, cx, cy + r, crossPaint)

        ringLabelPaint.textSize = sp(8.5f)
        canvas.drawText("10", cx + dp(3f), cy - r / 3f + dp(10f), ringLabelPaint)
        canvas.drawText("20", cx + dp(3f), cy - r * 2f / 3f + dp(10f), ringLabelPaint)
        canvas.drawText("30km", cx + dp(3f), cy - r + dp(11f), ringLabelPaint)

        // compass labels
        textPaint.textSize = sp(12f)
        textPaint.isFakeBoldText = true
        canvas.drawText("N", cx, cy - r + dp(16f), textPaint)
        canvas.drawText("S", cx, cy + r - dp(6f), textPaint)
        canvas.drawText("E", cx + r - dp(10f), cy + dp(4f), textPaint)
        canvas.drawText("W", cx - r + dp(10f), cy + dp(4f), textPaint)
        textPaint.isFakeBoldText = false

        if (mode == MODE_NONE) {
            quietPaint.textSize = sp(12f)
            canvas.drawText(emptyText, cx, cy + dp(34f), quietPaint)
            drawCenterDot(canvas, cx, cy)
            return
        }

        if (mode == MODE_PAST) {
            drawPastPoints(canvas, cx, cy, r)
        } else {
            drawFuturePoints(canvas, cx, cy, r)
        }

        // 최근접(실측) / 대표(예보) 강수 지점 화살표
        val dx = nearestDxKm
        val dy = nearestDyKm
        if (hasEcho && dx != null && dy != null && nearestKm != null) {
            val targetX = cx + (dx / RadarAnalyzer.RADIUS_KM).toFloat() * r
            val targetY = cy - (dy / RadarAnalyzer.RADIUS_KM).toFloat() * r
            val arrowEndX = cx + (targetX - cx) * 0.72f
            val arrowEndY = cy + (targetY - cy) * 0.72f
            if (hypot((arrowEndX - cx).toDouble(), (arrowEndY - cy).toDouble()) > dp(8f)) {
                val line = if (mode == MODE_FUTURE) futureArrowPaint else arrowPaint
                val head = if (mode == MODE_FUTURE) futureArrowHeadPaint else arrowHeadPaint
                canvas.drawLine(cx, cy, arrowEndX, arrowEndY, line)
                drawArrowHead(canvas, cx, cy, arrowEndX, arrowEndY, head)
            }
        } else {
            quietPaint.textSize = sp(11f)
            canvas.drawText(emptyText, cx, cy + dp(34f), quietPaint)
        }

        // 실측/예보 구분 배지(원 안 왼쪽 아래)
        badgePaint.textSize = sp(9f)
        if (mode == MODE_PAST) {
            badgePaint.color = 0xFFFBBF24.toInt()
            canvas.drawText("실측", cx - r * 0.66f, cy + r * 0.82f, badgePaint)
        } else {
            badgePaint.color = 0xFF7DD3FC.toInt()
            canvas.drawText("예보", cx - r * 0.66f, cy + r * 0.82f, badgePaint)
        }

        drawCenterDot(canvas, cx, cy)
        quietPaint.textSize = sp(8.5f)
        canvas.drawText("내 위치", cx, cy + dp(22f), quietPaint)
    }

    private fun drawPastPoints(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        for (point in pastPoints) {
            val px = cx + (point.dxKm / RadarAnalyzer.RADIUS_KM).toFloat() * r
            val py = cy - (point.dyKm / RadarAnalyzer.RADIUS_KM).toFloat() * r
            if (hypot((px - cx).toDouble(), (py - cy).toDouble()) > r) continue
            if (point.strong) {
                canvas.drawCircle(px, py, dp(6.5f), strongGlowPaint)
                canvas.drawCircle(px, py, dp(4.2f), strongPaint)
            } else {
                canvas.drawCircle(px, py, dp(5.5f), echoGlowPaint)
                canvas.drawCircle(px, py, dp(3.4f), echoPaint)
            }
        }
    }

    private fun drawFuturePoints(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        for (point in futurePoints) {
            val px = cx + (point.dxKm / RadarAnalyzer.RADIUS_KM).toFloat() * r
            val py = cy - (point.dyKm / RadarAnalyzer.RADIUS_KM).toFloat() * r
            if (hypot((px - cx).toDouble(), (py - cy).toDouble()) > r) continue
            val mmStrength = (point.precipMm / 2.0).coerceIn(0.0, 1.0)
            val probStrength = (point.prob / 100.0).coerceIn(0.0, 1.0)
            val strength = maxOf(mmStrength, probStrength)
            val radius = dp(3.0f + 4.2f * strength.toFloat())
            val alpha = (0.35f + 0.55f * probStrength.toFloat()).coerceIn(0.35f, 0.9f)
            val coreColor = if (point.precipMm >= 0.5) 0xFF38BDF8.toInt() else 0xFF7DD3FC.toInt()
            futureGlowPaint.color = coreColor
            futureGlowPaint.alpha = (alpha * 0.30f * 255f).toInt().coerceIn(0, 255)
            futureCorePaint.color = coreColor
            futureCorePaint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
            canvas.drawCircle(px, py, radius + dp(4.5f), futureGlowPaint)
            canvas.drawCircle(px, py, radius, futureCorePaint)
        }
    }

    private fun drawCenterDot(canvas: Canvas, cx: Float, cy: Float) {
        canvas.drawCircle(cx, cy, dp(6.5f), centerRingPaint)
        canvas.drawCircle(cx, cy, dp(3.2f), centerPaint)
    }

    private fun drawArrowHead(canvas: Canvas, fromX: Float, fromY: Float, toX: Float, toY: Float, headPaint: Paint) {
        val angle = kotlin.math.atan2((toY - fromY).toDouble(), (toX - fromX).toDouble())
        val headLen = dp(7f).toDouble()
        val spread = Math.toRadians(26.0)
        val path = Path()
        path.moveTo(toX, toY)
        path.lineTo(
            (toX - headLen * kotlin.math.cos(angle - spread)).toFloat(),
            (toY - headLen * kotlin.math.sin(angle - spread)).toFloat(),
        )
        path.lineTo(
            (toX - headLen * kotlin.math.cos(angle + spread)).toFloat(),
            (toY - headLen * kotlin.math.sin(angle + spread)).toFloat(),
        )
        path.close()
        canvas.drawPath(path, headPaint)
    }
}
