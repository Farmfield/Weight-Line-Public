package se.farmfield.weightline.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import se.farmfield.weightline.R
import se.farmfield.weightline.domain.PredictionResult
import se.farmfield.weightline.ui.Fmt
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

object WidgetChartRenderer {

    private const val CHART_WIDTH = 600
    private const val CHART_HEIGHT = 190
    private const val SPLIT_WIDTH = 600
    private const val SPLIT_HEIGHT = 16

    fun forecastBitmap(
        context: Context,
        history: Map<LocalDate, Double>,
        forecast: PredictionResult?,
        targetWeightKg: Double,
        today: LocalDate,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(CHART_WIDTH, CHART_HEIGHT, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        val teal = context.getColor(R.color.widget_teal)
        val primary = context.getColor(R.color.widget_text_primary)
        val secondary = context.getColor(R.color.widget_text_secondary)
        val outline = context.getColor(R.color.widget_outline)
        val surface = context.getColor(R.color.widget_surface)
        canvas.drawColor(surface)
        val historyStart = today.minusDays(7)
        val end = today.plusDays(14)
        val days = ChronoUnit.DAYS.between(historyStart, end).toInt().coerceAtLeast(1)
        val left = 20f
        val right = CHART_WIDTH - 16f
        val top = 28f
        val bottom = CHART_HEIGHT - 26f

        fun xOf(day: LocalDate): Float {
            val index = ChronoUnit.DAYS.between(historyStart, day).toInt().coerceIn(0, days)
            return left + (right - left) * (index.toFloat() / days)
        }

        fun yOf(value: Double, min: Double, max: Double): Float {
            if (abs(max - min) < 1e-6) return (top + bottom) / 2f
            return bottom - (((value - min) / (max - min)).toFloat() * (bottom - top))
        }

        val all = buildList {
            addAll(history.values)
            forecast?.points?.forEach {
                add(it.weightKg)
                add(it.lowerKg)
                add(it.upperKg)
            }
            add(targetWeightKg)
        }.filter { it.isFinite() }
        if (history.isEmpty() || forecast == null || all.isEmpty()) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = secondary
                textSize = 24f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            }
            canvas.drawText("No recent weigh-in", CHART_WIDTH / 2f, CHART_HEIGHT / 2f, paint)
            return bitmap
        }
        val min = (all.minOrNull() ?: 0.0) - 0.4
        val max = (all.maxOrNull() ?: 1.0) + 0.4

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = outline
            strokeWidth = 1f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(5f, 7f), 0f)
        }
        listOf(0.15f, 0.5f, 0.85f).forEach { fraction ->
            val y = top + (bottom - top) * fraction
            canvas.drawLine(left, y, right, y, gridPaint)
        }

        // Target line
        val targetY = yOf(targetWeightKg, min, max)
        if (targetY in top..bottom) {
            val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = teal
                alpha = 90
                strokeWidth = 1.4f
                style = Paint.Style.STROKE
                pathEffect = DashPathEffect(floatArrayOf(4f, 6f), 0f)
            }
            canvas.drawLine(left, targetY, right, targetY, targetPaint)
        }

        // Uncertainty band as one closed polygon: upper edge forward, lower edge backward.
        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = teal
            alpha = 30
            style = Paint.Style.FILL
        }
        val points = forecast.points
        val band = Path()
        points.forEachIndexed { index, point ->
            val x = xOf(point.day)
            val y = yOf(point.upperKg, min, max)
            if (index == 0) band.moveTo(x, y) else band.lineTo(x, y)
        }
        points.asReversed().forEach { point ->
            band.lineTo(xOf(point.day), yOf(point.lowerKg, min, max))
        }
        band.close()
        canvas.drawPath(band, bandPaint)

        // History
        if (history.isNotEmpty()) {
            val historyPath = Path()
            history.entries.sortedBy { it.key }.forEachIndexed { index, entry ->
                val x = xOf(entry.key)
                val y = yOf(entry.value, min, max)
                if (index == 0) historyPath.moveTo(x, y) else historyPath.lineTo(x, y)
            }
            val historyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primary
                strokeWidth = 2.6f
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            canvas.drawPath(historyPath, historyPaint)
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primary
                style = Paint.Style.FILL
            }
            history.entries.sortedBy { it.key }.forEach { entry ->
                canvas.drawCircle(xOf(entry.key), yOf(entry.value, min, max), 3f, dotPaint)
            }
        }

        // Forecast
        val forecastPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = teal
            strokeWidth = 3f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
        }
        val forecastPath = Path()
        points.forEachIndexed { index, point ->
            val x = xOf(point.day)
            val y = yOf(point.weightKg, min, max)
            if (index == 0) forecastPath.moveTo(x, y) else forecastPath.lineTo(x, y)
        }
        canvas.drawPath(forecastPath, forecastPaint)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondary
            textSize = 20f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = teal
            textSize = 23f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

        // Today divider and date labels
        val todayX = xOf(today)
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = outline
            strokeWidth = 1f
            pathEffect = DashPathEffect(floatArrayOf(3f, 5f), 0f)
        }
        canvas.drawLine(todayX, top, todayX, bottom, dividerPaint)
        canvas.drawText("Today", todayX - 26f, CHART_HEIGHT - 6f, labelPaint)
        labelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("+14 days", right, CHART_HEIGHT - 6f, labelPaint)
        labelPaint.textAlign = Paint.Align.LEFT

        val startHistory = history.entries.minByOrNull { it.key }
        if (startHistory != null) {
            val x = xOf(startHistory.key)
            val y = yOf(startHistory.value, min, max)
            canvas.drawText("${Fmt.number(startHistory.value, 1)}", x + 4f, (y - 8f).coerceAtLeast(22f), valuePaint)
        }
        val endPoint = points.lastOrNull()
        if (endPoint != null) {
            valuePaint.textAlign = Paint.Align.RIGHT
            valuePaint.color = teal
            val x = (xOf(endPoint.day) - 4f).coerceAtMost(right)
            val y = (yOf(endPoint.weightKg, min, max) - 10f).coerceIn(22f, bottom - 4f)
            canvas.drawText("${Fmt.number(endPoint.weightKg, 1)} kg", x, y, valuePaint)
            valuePaint.textAlign = Paint.Align.LEFT
        }

        return bitmap
    }

    fun splitBitmap(
        context: Context,
        dietKcal: Double?,
        exerciseKcal: Double?,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(SPLIT_WIDTH, SPLIT_HEIGHT, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        val track = context.getColor(R.color.widget_track)
        val dietColor = context.getColor(R.color.widget_teal)
        val exerciseColor = context.getColor(R.color.widget_mint)
        val surface = context.getColor(R.color.widget_surface)
        canvas.drawColor(surface)
        val radius = SPLIT_HEIGHT / 2f
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = track
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(0f, 0f, SPLIT_WIDTH.toFloat(), SPLIT_HEIGHT.toFloat()), radius, radius, trackPaint)

        val diet = (dietKcal ?: 0.0).coerceAtLeast(0.0)
        val exercise = (exerciseKcal ?: 0.0).coerceAtLeast(0.0)
        val total = diet + exercise
        if (total <= 0.0) return bitmap

        val clip = Path().apply {
            addRoundRect(RectF(0f, 0f, SPLIT_WIDTH.toFloat(), SPLIT_HEIGHT.toFloat()), radius, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clip)
        val gap = 3f
        val dietWidth = if (exercise > 0.0) (SPLIT_WIDTH - gap) * (diet / total).toFloat() else SPLIT_WIDTH.toFloat()
        canvas.drawRect(0f, 0f, dietWidth, SPLIT_HEIGHT.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dietColor })
        if (exercise > 0.0) {
            canvas.drawRect(
                dietWidth + gap,
                0f,
                SPLIT_WIDTH.toFloat(),
                SPLIT_HEIGHT.toFloat(),
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = exerciseColor },
            )
        }
        canvas.restore()
        return bitmap
    }
}
