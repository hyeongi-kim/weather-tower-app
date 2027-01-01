package com.weathertower.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.weathertower.app.data.HourForecast
import com.weathertower.app.data.WeatherTime
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 24시간 기온 곡선 + 강수 확률 막대 그래프.
 * 0°C 결빙선과 50% 기준선을 함께 그린다.
 */
class ForecastChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private var hours: List<HourForecast> = emptyList()
    private val density = resources.displayMetrics.density

    private val tempPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF59E0B.toInt()
        strokeWidth = dp(2.6f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val tempFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x22F59E0B
        style = Paint.Style.FILL
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC3B82F6.toInt()
        style = Paint.Style.FILL
    }
    private val barEmptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33808080
        style = Paint.Style.FILL
    }
    private val dotFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val dotStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF59E0B.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val nowDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF59E0B.toInt() }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55708090
        strokeWidth = dp(1f)
        pathEffect = DashPathEffect(floatArrayOf(dp(3f), dp(3f)), 0f)
    }
    private val freezePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC3B82F6.toInt()
        strokeWidth = dp(1.4f)
        pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(3f)), 0f)
    }
    private val refPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x553B82F6
        strokeWidth = dp(1f)
        pathEffect = DashPathEffect(floatArrayOf(dp(2f), dp(3f)), 0f)
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF111318.toInt()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val quietPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF6B7280.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF6B7280.toInt()
        textAlign = Paint.Align.LEFT
    }
    private val bluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2563EB.toInt()
        textAlign = Paint.Align.LEFT
        isFakeBoldText = true
    }

    fun setData(list: List<HourForecast>) {
        hours = list.take(24)
        invalidate()
    }

    private fun dp(value: Float): Float = value * density
    private fun sp(value: Float): Float =
        android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val text = UiTheme.color(context, com.weathertower.app.R.attr.colorText)
        val quiet = UiTheme.color(context, com.weathertower.app.R.attr.colorQuiet)
        valuePaint.color = text
        quietPaint.color = quiet
        axisPaint.color = quiet

        val list = hours
        val w = width.toFloat()
        val h = height.toFloat()
        if (list.isEmpty()) {
            quietPaint.textSize = sp(12f)
            canvas.drawText("24시간 예보 준비 중", w / 2f, h / 2f, quietPaint)
            return
        }
        val n = list.size
        val left = dp(36f)
        val right = w - dp(12f)
        val top = dp(20f)
        val bottom = h - dp(22f)
        val chartW = right - left
        val tempTop = top + dp(24f)
        val tempBottom = top + (bottom - top) * 0.52f
        val barBase = bottom
        val barMaxH = (bottom - tempBottom) * 0.74f

        fun xOf(i: Int): Float =
            if (n == 1) (left + right) / 2f else left + chartW * i / (n - 1)

        val temps = list.map { it.tempC }
        val minT = temps.minOrNull() ?: 0.0
        val maxT = temps.maxOrNull() ?: 0.0
        val span = max(1.0, maxT - minT)

        fun yOfTemp(t: Double): Float =
            tempBottom - ((t - minT) / span).toFloat() * (tempBottom - tempTop)

        // top/bottom temperature reference lines
        canvas.drawLine(left - dp(6f), tempTop, right, tempTop, gridPaint)
        canvas.drawLine(left - dp(6f), tempBottom, right, tempBottom, gridPaint)
        axisPaint.textSize = sp(9f)
        canvas.drawText("${maxT.roundToInt()}°", dp(2f), tempTop + dp(3f), axisPaint)
        canvas.drawText("${minT.roundToInt()}°", dp(2f), tempBottom + dp(3f), axisPaint)

        // 0°C freezing line
        if (minT <= 0.0 && maxT >= 0.0) {
            val y0 = yOfTemp(0.0)
            canvas.drawLine(left - dp(6f), y0, right, y0, freezePaint)
            bluePaint.textSize = sp(9f)
            canvas.drawText("0° 결빙선", left, y0 - dp(3f), bluePaint)
        }

        // 50% reference line
        val y50 = barBase - barMaxH * 0.5f
        canvas.drawLine(left - dp(6f), y50, right, y50, refPaint)
        bluePaint.textSize = sp(8.5f)
        canvas.drawText("50%", dp(2f), y50 + dp(3f), bluePaint)

        // base line
        val baseLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55708090
            strokeWidth = dp(1f)
        }
        canvas.drawLine(left - dp(6f), barBase, right, barBase, baseLine)

        // precipitation bars
        val slot = if (n > 1) chartW / (n - 1) else chartW
        val barW = max(dp(5f), slot * 0.42f)
        valuePaint.textSize = sp(8.5f)
        for (i in 0 until n) {
            val prob = list[i].avgProb
            val x = xOf(i)
            if (prob <= 0) {
                canvas.drawRoundRect(
                    RectF(x - barW / 2f, barBase - dp(2f), x + barW / 2f, barBase),
                    dp(1f), dp(1f), barEmptyPaint,
                )
                continue
            }
            val barH = max(dp(2.5f), (prob / 100f) * barMaxH)
            val rect = RectF(x - barW / 2f, barBase - barH, x + barW / 2f, barBase)
            canvas.drawRoundRect(rect, dp(3f), dp(3f), barPaint)
            val showLabel = prob >= 50 || (prob >= 20 && i % 2 == 0) || (i == 0 && prob >= 10)
            if (showLabel) {
                bluePaint.textAlign = Paint.Align.CENTER
                canvas.drawText("${prob}%", x, barBase - barH - dp(3f), bluePaint)
                bluePaint.textAlign = Paint.Align.LEFT
            }
        }

        // temperature area + line
        val linePath = Path()
        val areaPath = Path()
        for (i in 0 until n) {
            val x = xOf(i)
            val y = yOfTemp(list[i].tempC)
            if (i == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, tempBottom)
                areaPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                areaPath.lineTo(x, y)
            }
        }
        areaPath.lineTo(xOf(n - 1), tempBottom)
        areaPath.close()
        canvas.drawPath(areaPath, tempFillPaint)
        canvas.drawPath(linePath, tempPaint)

        // dots + temperature labels + hour labels
        valuePaint.textSize = sp(10.5f)
        quietPaint.textSize = sp(9.5f)
        for (i in 0 until n) {
            val x = xOf(i)
            val y = yOfTemp(list[i].tempC)
            if (i == 0) {
                canvas.drawCircle(x, y, dp(4.6f), nowDotPaint)
            } else {
                canvas.drawCircle(x, y, dp(3.4f), dotFillPaint)
                canvas.drawCircle(x, y, dp(3.4f), dotStrokePaint)
            }
            if (i == 0 || i % 3 == 0) {
                val labelText = "${list[i].tempC.roundToInt()}°"
                val ly = max(tempTop - dp(4f), y - dp(9f))
                valuePaint.isFakeBoldText = i == 0 || i % 6 == 0
                canvas.drawText(labelText, x.coerceIn(left, right), ly, valuePaint)
            }
        }
        valuePaint.isFakeBoldText = true

        for (i in 0 until n step 3) {
            val x = xOf(i).coerceIn(left + dp(8f), right - dp(8f))
            val label = if (i == 0) "지금" else WeatherTime.hourOf(list[i].time)
            quietPaint.isFakeBoldText = i == 0
            canvas.drawText(label, x, h - dp(6f), quietPaint)
        }
        quietPaint.isFakeBoldText = false
    }
}
