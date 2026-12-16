package se.farmfield.weightline.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import se.farmfield.weightline.domain.ForecastConfidence
import se.farmfield.weightline.domain.ForecastMethod
import se.farmfield.weightline.domain.ForecastSeries
import se.farmfield.weightline.domain.ForecastSet
import se.farmfield.weightline.domain.PredictionPoint
import se.farmfield.weightline.domain.PredictionResult
import se.farmfield.weightline.domain.PredictionScenario
import se.farmfield.weightline.ui.Fmt
import se.farmfield.weightline.ui.theme.WeightlineTheme
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class ChartSeries(
    val label: String,
    val color: Color,
    val values: List<Double?>,
    val dashed: Boolean = false,
    val filled: Boolean = false,
    val showPoints: Boolean = false,
    val lineWidth: Dp = 2.dp,
    val pointColor: Color? = null,
)

data class ForecastLine(
    val scenario: PredictionScenario,
    val result: PredictionResult,
    val color: Color,
)

data class ScenarioForecastLine(
    val label: String,
    val color: Color,
    val weights: List<Double>,
)

private val ForecastTableDeficits = listOf(500, 600, 700, 800, 1_000)

@Composable
fun DeficitProjectionTable(
    startWeightKg: Double,
    modifier: Modifier = Modifier,
) {
    SectionCard(modifier = modifier, contentPadding = PaddingValues(0.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TableHeader("Average daily deficit", Modifier.weight(1.25f))
            TableHeader("Weekly loss", Modifier.weight(1f))
            TableHeader("Weight in 14 days", Modifier.weight(1.25f))
        }
        TableDivider()
        ForecastTableDeficits.forEachIndexed { index, deficit ->
            val weeklyLoss = deficit * 7.0 / 7_700.0
            val endWeight = startWeightKg - deficit * 14.0 / 7_700.0
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TableCell("${Fmt.number(deficit.toDouble())} kcal", Modifier.weight(1.25f))
                TableCell("${Fmt.number(weeklyLoss, 2)} kg", Modifier.weight(1f))
                TableCell("${Fmt.number(endWeight, 2)} kg", Modifier.weight(1.25f))
            }
            if (index < ForecastTableDeficits.lastIndex) TableDivider()
        }
    }
}

@Composable
private fun TableHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        modifier = modifier,
    )
}

@Composable
private fun TableCell(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        modifier = modifier,
    )
}

@Composable
private fun TableDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
    )
}

@Composable
fun ScenarioForecastChart(
    lines: List<ScenarioForecastLine>,
    modifier: Modifier = Modifier,
    height: Dp = 310.dp,
) {
    val textMeasurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val values = lines.flatMap { it.weights }.filter { it.isFinite() }
    if (values.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Text(
                "No forecast yet",
                style = MaterialTheme.typography.bodySmall,
                color = axisColor,
            )
        }
        return
    }

    var yMin = values.min()
    var yMax = values.max()
    if (yMax - yMin < 2.0) {
        val center = (yMin + yMax) / 2.0
        yMin = center - 1.0
        yMax = center + 1.0
    }
    val gridStep = if (yMax - yMin > 5.0) 2.0 else 1.0
    yMin = kotlin.math.floor((yMin - 0.05) / gridStep) * gridStep
    yMax = kotlin.math.ceil((yMax + 0.05) / gridStep) * gridStep

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(height),
        ) {
            val left = 54.dp.toPx()
            val right = size.width - 10.dp.toPx()
            val top = 28.dp.toPx()
            val bottom = size.height - 28.dp.toPx()
            val plotWidth = (right - left).coerceAtLeast(1f)
            val plotHeight = (bottom - top).coerceAtLeast(1f)
            fun yOf(weight: Double): Float {
                val fraction = ((weight - yMin) / (yMax - yMin)).toFloat()
                return bottom - fraction * plotHeight
            }
            fun xOf(index: Int): Float {
                val last = (lines.maxOfOrNull { it.weights.size } ?: 1).coerceAtLeast(2) - 1
                return left + plotWidth * index.toFloat() / last.toFloat()
            }

            var gridValue = yMin
            while (gridValue <= yMax + 1e-9) {
                val y = yOf(gridValue)
                drawLine(
                    color = gridColor,
                    start = Offset(left, y),
                    end = Offset(right, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())),
                )
                val label = textMeasurer.measure(
                    AnnotatedString("${Fmt.number(gridValue, 0)} kg"),
                    style = TextStyle(fontSize = 11.sp, color = axisColor),
                )
                drawText(label, topLeft = Offset(left - label.size.width - 7.dp.toPx(), y - label.size.height / 2f))
                gridValue += gridStep
            }

            val markerIndices = listOf(0, 3, 7, 10, 14)
            val xLabels = listOf("Today", "+3 days", "+7 days", "+10 days", "+14 days")
            markerIndices.forEachIndexed { labelIndex, index ->
                val label = textMeasurer.measure(
                    AnnotatedString(xLabels[labelIndex]),
                    style = TextStyle(fontSize = 10.sp, color = axisColor),
                )
                val x = xOf(index)
                val tx = clampOffset(x - label.size.width / 2f, left, right - label.size.width)
                drawText(label, topLeft = Offset(tx, bottom + 9.dp.toPx()))
            }

            lines.forEach { line ->
                if (line.weights.size < 2) return@forEach
                val path = Path()
                line.weights.forEachIndexed { index, weight ->
                    val x = xOf(index)
                    val y = yOf(weight)
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = line.color,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
                )
                markerIndices.forEach { index ->
                    val weight = line.weights.getOrNull(index) ?: return@forEach
                    val center = Offset(xOf(index), yOf(weight))
                    drawCircle(Color.White, radius = 4.4.dp.toPx(), center = center)
                    drawCircle(line.color, radius = 3.1.dp.toPx(), center = center)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        ForecastLegend(lines.map { it.label to it.color })
    }
}

@Composable
private fun ForecastLegend(entries: List<Pair<String, Color>>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        entries.forEach { (label, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(color),
                    )
                }
                Spacer(Modifier.width(7.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun ChartLegend(
    entries: List<Pair<String, Color>>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        entries.forEach { (label, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(color)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun LineChart(
    dates: List<LocalDate>,
    series: List<ChartSeries>,
    modifier: Modifier = Modifier,
    height: Dp = 190.dp,
    decimals: Int = 1,
    unit: String = "",
    zeroLine: Boolean = false,
    connectGaps: Boolean = false,
    smooth: Boolean = false,
    emptyText: String = "Not enough data for this period",
) {
    val textMeasurer = rememberTextMeasurer()
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val emptyColor = MaterialTheme.colorScheme.onSurfaceVariant
    val hasData = series.any { it.values.any { value -> value != null } } && dates.isNotEmpty()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        if (!hasData) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodySmall,
                color = emptyColor,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val bounds = computeBounds(series.flatMap { it.values }, includeZero = zeroLine)
                val metrics = ChartMetrics(size, bounds, textMeasurer, 10.sp, this)
                drawGrid(metrics, gridColor)
                drawDateAxis(metrics, dates, axisColor, textMeasurer)
                clipRect(metrics.left, metrics.top, metrics.right, metrics.bottom) {
                    series.forEach { entry ->
                        drawSeries(
                            entry = entry,
                            metrics = metrics,
                            count = dates.size,
                            connectGaps = connectGaps,
                            smooth = smooth,
                        )
                    }
                }
                drawAxisValues(metrics, decimals, unit, axisColor, textMeasurer)
                if (zeroLine && metrics.y(0.0) in metrics.top..metrics.bottom) {
                            drawLine(
                                color = gridColor,
                                start = Offset(metrics.left, metrics.y(0.0)),
                                end = Offset(metrics.right, metrics.y(0.0)),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 6.dp.toPx())),
                            )
                        }
            }
        }
    }
}

@Composable
fun BarChart(
    dates: List<LocalDate>,
    values: List<Double?>,
    modifier: Modifier = Modifier,
    height: Dp = 170.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    negativeColor: Color? = null,
    decimals: Int = 0,
    unit: String = "",
    emptyText: String = "Not enough data for this period",
) {
    val textMeasurer = rememberTextMeasurer()
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val emptyColor = MaterialTheme.colorScheme.onSurfaceVariant
    val hasData = values.any { it != null } && dates.isNotEmpty()
    Box(modifier = modifier.fillMaxWidth().height(height)) {
        if (!hasData) {
            Text(
                emptyText,
                style = MaterialTheme.typography.bodySmall,
                color = emptyColor,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val rawBounds = computeBounds(values, includeZero = true)
                // Non-negative bar metrics (steps, distance, activity energy) should start at
                // zero instead of showing a padded negative tick.
                val bounds = if (values.filterNotNull().all { it >= 0.0 }) {
                    0.0 to rawBounds.second
                } else {
                    rawBounds
                }
                val metrics = ChartMetrics(size, bounds, textMeasurer, 10.sp, this)
                drawGrid(metrics, gridColor)
                drawDateAxis(metrics, dates, axisColor, textMeasurer)
                clipRect(metrics.left, metrics.top, metrics.right, metrics.bottom) {
                    val slot = metrics.plotWidth / values.size.toFloat()
                    val barWidth = max(2.dp.toPx(), slot * 0.62f)
                    val zeroY = metrics.y(0.0)
                    values.forEachIndexed { index, value ->
                        if (value == null) return@forEachIndexed
                        val x = metrics.left + slot * (index + 0.5f)
                        val y = metrics.y(value)
                        val top = min(y, zeroY)
                        val bottom = max(y, zeroY)
                        val barColor = if (value < 0 && negativeColor != null) negativeColor else color
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(x - barWidth / 2f, top),
                            size = Size(barWidth, max(1.dp.toPx(), bottom - top)),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        )
                    }
                }
                drawAxisValues(metrics, decimals, unit, axisColor, textMeasurer)
                if (metrics.y(0.0) in metrics.top..metrics.bottom) {
                    drawLine(
                        color = gridColor,
                        start = Offset(metrics.left, metrics.y(0.0)),
                        end = Offset(metrics.right, metrics.y(0.0)),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
        }
    }
}

@Composable
fun DeficitWeightChart(
    dates: List<LocalDate>,
    deficits: List<Double?>,
    weights: List<Double?>,
    modifier: Modifier = Modifier,
    height: Dp = 200.dp,
) {
    val colors = WeightlineTheme.colors
    val textMeasurer = rememberTextMeasurer()
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val emptyColor = MaterialTheme.colorScheme.onSurfaceVariant
    val hasData = deficits.any { it != null } || weights.any { it != null }

    Box(modifier = modifier.fillMaxWidth().height(height)) {
        if (!hasData) {
            Text(
                "Deficit and weight data are not available for this period",
                style = MaterialTheme.typography.bodySmall,
                color = emptyColor,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val deficitBounds = computeBounds(deficits, includeZero = true)
                val weightBounds = computeBounds(weights, includeZero = false)
                val metrics = ChartMetrics(
                    size = size,
                    bounds = deficitBounds,
                    textMeasurer = textMeasurer,
                    textSize = 10.sp,
                    density = this,
                    leftPadding = 48.dp,
                    rightPadding = 42.dp,
                    bottomPadding = 28.dp,
                    topPadding = 12.dp,
                )
                drawGrid(metrics, gridColor)
                drawDateAxis(metrics, dates, axisColor, textMeasurer)
                val zeroY = metrics.y(0.0)
                if (zeroY in metrics.top..metrics.bottom) {
                    drawLine(
                        color = axisColor.copy(alpha = 0.55f),
                        start = Offset(metrics.left, zeroY),
                        end = Offset(metrics.right, zeroY),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
                    )
                }
                val slot = metrics.plotWidth / dates.size.coerceAtLeast(1).toFloat()
                val barWidth = max(2.dp.toPx(), slot * 0.56f)
                clipRect(metrics.left, metrics.top, metrics.right, metrics.bottom) {
                    deficits.forEachIndexed { index, value ->
                        if (value == null) return@forEachIndexed
                        val x = metrics.left + slot * (index + 0.5f)
                        val y = metrics.y(value)
                        val top = min(y, zeroY)
                        val bottom = max(y, zeroY)
                        drawRoundRect(
                            color = if (value >= 0) colors.calorie else colors.warning,
                            topLeft = Offset(x - barWidth / 2f, top),
                            size = Size(barWidth, max(1.dp.toPx(), bottom - top)),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        )
                    }
                }
                drawAxisValues(metrics, 0, "kcal", axisColor, textMeasurer)

                // Weight is drawn on a second axis.
                val weightPlotHeight = metrics.bottom - metrics.top
                val wMin = weightBounds.first
                val wMax = weightBounds.second
                fun wy(value: Double): Float {
                    if (abs(wMax - wMin) < 0.001) return metrics.centerY
                    val frac = ((value - wMin) / (wMax - wMin)).toFloat()
                    return metrics.bottom - frac * weightPlotHeight
                }
                clipRect(metrics.left, metrics.top, metrics.right, metrics.bottom) {
                    val weightPoints = weights.mapIndexedNotNull { index, value ->
                        value?.let {
                            Offset(metrics.left + slot * (index + 0.5f), wy(it))
                        }
                    }
                    if (weightPoints.size >= 2) {
                        drawPath(
                            path = smoothPath(weightPoints),
                            color = colors.chartLine,
                            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
                // Right-side weight labels
                if (weights.any { it != null }) {
                    listOf(wMax, (wMax + wMin) / 2.0, wMin).forEach { value ->
                        val y = wy(value)
                        val label = Fmt.number(value, 1)
                        val layout = textMeasurer.measure(
                            AnnotatedString(label),
                            style = TextStyle(fontSize = 9.sp, color = axisColor),
                        )
                        drawText(
                            textLayoutResult = layout,
                            topLeft = Offset(metrics.right + 6.dp.toPx(), y - layout.size.height / 2f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun Sparkline(
    values: List<Double?>,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 54.dp,
) {
    val present = values.filterNotNull()
    if (present.size < 2) {
        Spacer(modifier.height(height))
        return
    }
    val gradient = Brush.verticalGradient(listOf(color.copy(alpha = 0.22f), color.copy(alpha = 0f)))
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val min = present.min()
        val max = present.max()
        val range = (max - min).takeIf { abs(it) > 0.001 } ?: 1.0
        fun y(v: Double): Float = size.height - 4.dp.toPx() - (((v - min) / range).toFloat() * (size.height - 8.dp.toPx()))
        val step = size.width / (values.size - 1).coerceAtLeast(1)
        val points = values.mapIndexedNotNull { index, value ->
            value?.let { Offset(index * step, y(it)) }
        }
        if (points.size >= 2) {
            val linePath = smoothPath(points)
            val fillPath = smoothPath(points)
            fillPath.lineTo(points.last().x, size.height)
            fillPath.lineTo(points.first().x, size.height)
            fillPath.close()
            drawPath(fillPath, brush = gradient)
            drawPath(
                linePath,
                color = color,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
            )
            points.forEach { point ->
                drawCircle(color = color, radius = 1.7.dp.toPx(), center = point)
            }
        }
    }
}

/**
 * Zepp-style, chrome-free forecast: dotted guides, a dashed teal line, a widening band and only
 * the start/end weight labels plus Today / +14 days. Used on the dashboard.
 */
private val ForecastBlue = Color(0xFF4A9EFF)
private val ForecastTeal = Color(0xFF24D3C4)
private val ForecastOrange = Color(0xFFFF9E38)
private val ForecastActual = Color(0xFF7FB6FF)

fun forecastColor(method: ForecastMethod): Color = when (method) {
    ForecastMethod.HISTORICAL_TREND -> ForecastBlue
    ForecastMethod.RECENT_DEFICIT -> ForecastTeal
    ForecastMethod.PLANNED -> ForecastOrange
}

@Composable
fun ForecastHistoryChart(
    today: LocalDate,
    actual: Map<LocalDate, Double>,
    forecast: ForecastSet,
    horizonDays: Int,
    modifier: Modifier = Modifier,
    historyDays: Int = 14,
    visibleMethods: Set<ForecastMethod> = ForecastMethod.entries.toSet(),
    selectedHistoryDay: LocalDate? = null,
    onHistoryTap: ((LocalDate) -> Unit)? = null,
    height: Dp = 330.dp,
) {
    val textMeasurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val historyLength = historyDays.coerceIn(1, 180)
    val horizon = horizonDays.coerceAtLeast(1)
    val historyStart = today.minusDays(historyLength.toLong())
    val end = today.plusDays(horizon.toLong())
    val series = listOfNotNull(forecast.trend, forecast.recentDeficit, forecast.planned)
        .filter { it.method in visibleMethods }
    val actualHistory = actual.entries
        .filter { !it.key.isBefore(historyStart) && !it.key.isAfter(today) }
        .sortedBy { it.key }
    // The historical guide is a local fit, shifted so it meets the latest measurement at Today.
    // This keeps the visual history continuous without hiding the difference between the
    // fitted trend and the latest scale reading.
    val fitted = if (actualHistory.size >= 3) {
        val xs = actualHistory.map { ChronoUnit.DAYS.between(historyStart, it.key).toDouble() }
        val ys = actualHistory.map { it.value }
        val meanX = xs.average()
        val meanY = ys.average()
        val denominator = xs.indices.sumOf { (xs[it] - meanX) * (xs[it] - meanX) }
        if (denominator < 1e-9) {
            emptyList()
        } else {
            val numerator = xs.indices.sumOf { (xs[it] - meanX) * (ys[it] - meanY) }
            val slope = numerator / denominator
            val intercept = meanY - slope * meanX
            val raw = (0..historyLength).map { offset ->
                historyStart.plusDays(offset.toLong()) to (intercept + slope * offset)
            }
            val shift = forecast.start.anchorWeightKg - (raw.lastOrNull()?.second ?: forecast.start.anchorWeightKg)
            raw.map { (day, weight) -> day to (weight + shift) }
        }
    } else {
        emptyList()
    }
    val yValues = buildList {
        addAll(actualHistory.map { it.value })
        addAll(fitted.map { it.second })
        series.forEach { addAll(it.points.map { p -> p.weightKg }) }
        add(forecast.start.anchorWeightKg)
    }.filter { it.isFinite() }
    if (yValues.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Text(
                "No weight data yet",
                style = MaterialTheme.typography.bodySmall,
                color = axisColor,
            )
        }
        return
    }
    var yMin = kotlin.math.floor(yValues.min() - 0.15)
    var yMax = kotlin.math.ceil(yValues.max() + 0.15)
    if (yMax - yMin < 2.0) {
        val center = (yMin + yMax) / 2.0
        yMin = center - 1.0
        yMax = center + 1.0
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .pointerInput(actualHistory, historyLength, horizon, onHistoryTap) {
                    detectTapGestures { tap ->
                        val left = 46.dp.toPx()
                        val right = size.width - 12.dp.toPx()
                        val plotWidth = (right - left).coerceAtLeast(1f)
                        val totalDays = (historyLength + horizon).toFloat().coerceAtLeast(1f)
                        val nearest = actualHistory.minByOrNull { (day, _) ->
                            val offset = ChronoUnit.DAYS.between(historyStart, day).toFloat()
                            val x = left + plotWidth * (offset / totalDays).coerceIn(0f, 1f)
                            kotlin.math.abs(x - tap.x)
                        } ?: return@detectTapGestures
                        val offset = ChronoUnit.DAYS.between(historyStart, nearest.key).toFloat()
                        val x = left + plotWidth * (offset / totalDays).coerceIn(0f, 1f)
                        if (kotlin.math.abs(x - tap.x) <= 24.dp.toPx()) {
                            onHistoryTap?.invoke(nearest.key)
                        }
                    }
                },
        ) {
            val left = 46.dp.toPx()
            val right = size.width - 12.dp.toPx()
            val top = 32.dp.toPx()
            val bottom = size.height - 30.dp.toPx()
            val plotWidth = (right - left).coerceAtLeast(1f)
            val plotHeight = (bottom - top).coerceAtLeast(1f)
            fun xOf(day: LocalDate): Float {
                val total = ChronoUnit.DAYS.between(historyStart, end).toFloat().coerceAtLeast(1f)
                val offset = ChronoUnit.DAYS.between(historyStart, day).toFloat()
                return left + plotWidth * (offset / total).coerceIn(0f, 1f)
            }
            fun yOf(weight: Double): Float {
                val fraction = ((weight - yMin) / (yMax - yMin)).toFloat()
                return bottom - fraction * plotHeight
            }

            drawText(
                textMeasurer.measure(
                    AnnotatedString("HISTORY"),
                    style = TextStyle(fontSize = 11.sp, color = axisColor, fontWeight = FontWeight.SemiBold),
                ),
                topLeft = Offset((left + xOf(today)) / 2f - 25.dp.toPx(), 7.dp.toPx()),
            )
            drawText(
                textMeasurer.measure(
                    AnnotatedString("FORECAST"),
                    style = TextStyle(fontSize = 11.sp, color = ForecastTeal, fontWeight = FontWeight.SemiBold),
                ),
                topLeft = Offset((xOf(today) + right) / 2f - 29.dp.toPx(), 7.dp.toPx()),
            )

            var gridValue = yMin
            while (gridValue <= yMax + 1e-9) {
                val y = yOf(gridValue)
                drawLine(
                    color = gridColor,
                    start = Offset(left, y),
                    end = Offset(right, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())),
                )
                val label = textMeasurer.measure(
                    AnnotatedString("${Fmt.number(gridValue, 0)} kg"),
                    style = TextStyle(fontSize = 10.sp, color = axisColor),
                )
                drawText(label, topLeft = Offset(left - label.size.width - 7.dp.toPx(), y - label.size.height / 2f))
                gridValue += 1.0
            }

            val todayX = xOf(today)
            drawRect(
                color = Color.White.copy(alpha = 0.025f),
                topLeft = Offset(todayX, top),
                size = Size((right - todayX).coerceAtLeast(0f), plotHeight),
            )
            drawLine(
                color = axisColor.copy(alpha = 0.6f),
                start = Offset(todayX, top),
                end = Offset(todayX, bottom),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx())),
            )

            if (fitted.size >= 2) {
                val path = Path()
                fitted.forEachIndexed { index, (day, weight) ->
                    val x = xOf(day)
                    val y = yOf(weight)
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = axisColor,
                    style = Stroke(
                        width = 1.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx())),
                    ),
                )
            }

            val actualPoints = actualHistory
            if (actualPoints.size >= 2) {
                val path = Path()
                actualPoints.forEachIndexed { index, (day, weight) ->
                    val x = xOf(day)
                    val y = yOf(weight)
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = ForecastActual,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
                )
                actualPoints.forEach { (day, weight) ->
                    drawCircle(Color.White, 3.2.dp.toPx(), Offset(xOf(day), yOf(weight)))
                    drawCircle(ForecastActual, 2.2.dp.toPx(), Offset(xOf(day), yOf(weight)))
                }
                selectedHistoryDay?.let { selected ->
                    val weight = actual[selected]
                    if (weight != null) {
                        val center = Offset(xOf(selected), yOf(weight))
                        drawCircle(ForecastTeal, 6.5.dp.toPx(), center)
                        drawCircle(Color.White, 4.2.dp.toPx(), center)
                    }
                }
                val first = actualPoints.first()
                val firstLabel = textMeasurer.measure(
                    AnnotatedString(Fmt.number(first.value, 1)),
                    style = TextStyle(fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.SemiBold),
                )
                drawText(
                    firstLabel,
                    topLeft = Offset(xOf(first.key) - firstLabel.size.width / 2f, yOf(first.value) - 20.dp.toPx()),
                )
            }

            if (series.isNotEmpty()) {
                val upper = mutableListOf<Pair<Float, Float>>()
                val lower = mutableListOf<Pair<Float, Float>>()
                for (offset in 0..horizon) {
                    val day = today.plusDays(offset.toLong())
                    val weights = series.mapNotNull { it.points.getOrNull(offset)?.weightKg }
                    if (weights.size >= 2) {
                        val margin = 0.05 + 0.22 * (offset.toFloat() / horizon)
                        upper += xOf(day) to yOf(weights.max() + margin)
                        lower += xOf(day) to yOf(weights.min() - margin)
                    }
                }
                if (upper.size >= 2) {
                    val band = Path()
                    upper.forEachIndexed { index, (x, y) ->
                        if (index == 0) band.moveTo(x, y) else band.lineTo(x, y)
                    }
                    lower.asReversed().forEach { (x, y) -> band.lineTo(x, y) }
                    band.close()
                    drawPath(band, color = ForecastTeal.copy(alpha = 0.12f))
                }
            }

            val endLabels = mutableListOf<Triple<Float, String, Color>>()
            series.forEach { line ->
                if (line.points.size < 2) return@forEach
                val path = Path()
                line.points.forEachIndexed { index, point ->
                    val x = xOf(point.day)
                    val y = yOf(point.weightKg)
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                val dash = when (line.method) {
                    ForecastMethod.HISTORICAL_TREND -> floatArrayOf(9.dp.toPx(), 5.dp.toPx())
                    ForecastMethod.RECENT_DEFICIT -> floatArrayOf(2.5.dp.toPx(), 4.dp.toPx())
                    ForecastMethod.PLANNED -> floatArrayOf(7.dp.toPx(), 4.dp.toPx(), 2.dp.toPx(), 4.dp.toPx())
                }
                drawPath(
                    path = path,
                    color = forecastColor(line.method),
                    style = Stroke(
                        width = if (line.method == ForecastMethod.RECENT_DEFICIT) 2.2.dp.toPx() else 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(dash),
                    ),
                )
                val last = line.points.last()
                drawCircle(Color.White, 3.5.dp.toPx(), Offset(xOf(last.day), yOf(last.weightKg)))
                drawCircle(forecastColor(line.method), 2.4.dp.toPx(), Offset(xOf(last.day), yOf(last.weightKg)))
                endLabels += Triple(
                    yOf(last.weightKg),
                    "${Fmt.number(last.weightKg, 1)} kg",
                    forecastColor(line.method),
                )
            }

            val anchorX = xOf(today)
            val anchorY = yOf(forecast.start.anchorWeightKg)
            drawCircle(ForecastTeal, 5.2.dp.toPx(), Offset(anchorX, anchorY))
            drawCircle(Color.White, 3.2.dp.toPx(), Offset(anchorX, anchorY))
            val anchorText = textMeasurer.measure(
                AnnotatedString(Fmt.number(forecast.start.anchorWeightKg, 1)),
                style = TextStyle(fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold),
            )
            drawText(anchorText, topLeft = Offset(anchorX - anchorText.size.width / 2f, anchorY - 22.dp.toPx()))

            val labelStyle = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            var lastLabelBottom = Float.NEGATIVE_INFINITY
            var lastLabelText: String? = null
            endLabels.sortedBy { it.first }.forEach { (rawY, text, color) ->
                if (text == lastLabelText) return@forEach
                val layout = textMeasurer.measure(AnnotatedString(text), style = labelStyle.copy(color = color))
                var y = rawY - layout.size.height / 2f
                if (y < lastLabelBottom + 3.dp.toPx()) y = lastLabelBottom + 3.dp.toPx()
                y = y.coerceIn(top, bottom - layout.size.height)
                drawText(
                    layout,
                    topLeft = Offset(right - layout.size.width - 4.dp.toPx(), y),
                )
                lastLabelBottom = y + layout.size.height
                lastLabelText = text
            }

            val xOffsets = when {
                horizon <= 7 -> listOf(-7, -3, 0, 3, 7)
                horizon <= 14 -> listOf(-14, -7, 0, 7, 14)
                horizon <= 30 -> listOf(-30, -15, 0, 10, 20, 30)
                else -> listOf(-90, -45, 0, 45, 90)
            }.distinct()
                .filter { it >= -historyLength && it <= horizon }
            xOffsets.forEach { offset ->
                val day = today.plusDays(offset.toLong())
                val label = textMeasurer.measure(
                    AnnotatedString(
                        when {
                            offset == 0 -> "Today"
                            offset > 0 -> "+${offset}d"
                            else -> "−${-offset}d"
                        },
                    ),
                    style = TextStyle(fontSize = 10.sp, color = axisColor),
                )
                val x = xOf(day)
                val tx = clampOffset(x - label.size.width / 2f, left, right - label.size.width)
                drawText(label, topLeft = Offset(tx, bottom + 9.dp.toPx()))
            }
        }
        Spacer(Modifier.height(10.dp))
        ForecastLegend(
            listOfNotNull(
                forecast.trend?.let { "Trend" to ForecastBlue },
                forecast.recentDeficit?.let { "Recent deficit" to ForecastTeal },
                forecast.planned.let { "Planned" to ForecastOrange },
            ),
        )
    }
}

@Composable
fun ForecastMethodTable(
    forecast: ForecastSet,
    horizonDays: Int,
    modifier: Modifier = Modifier,
) {
    val methods = listOfNotNull(forecast.trend, forecast.recentDeficit, forecast.planned)
    SectionCard(modifier = modifier, contentPadding = PaddingValues(0.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TableHeader("Forecast method", Modifier.weight(1.5f))
            TableHeader("Weekly", Modifier.weight(0.8f))
            TableHeader("Weight +${horizonDays}d", Modifier.weight(1f))
        }
        TableDivider()
        methods.forEachIndexed { index, series ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1.5f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(forecastColor(series.method)),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = series.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        text = "${Fmt.kcal(series.dailyDeficitKcal)}/day · ${series.coverage.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = series.dailyChangeKg?.let { "${Fmt.number(abs(it) * 7.0, 2)} kg" } ?: "—",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(0.8f),
                )
                Text(
                    text = series.points.lastOrNull()?.let { Fmt.kg(it.weightKg) } ?: "—",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
            if (index < methods.lastIndex) TableDivider()
        }
    }
}

@Composable
fun ForecastMiniChart(
    forecast: PredictionResult?,
    today: LocalDate,
    modifier: Modifier = Modifier,
    height: Dp = 168.dp,
) {
    val textMeasurer = rememberTextMeasurer()
    val colors = WeightlineTheme.colors
    val outline = MaterialTheme.colorScheme.outlineVariant
    val axis = MaterialTheme.colorScheme.onSurfaceVariant
    val onSurface = MaterialTheme.colorScheme.onSurface
    val empty = MaterialTheme.colorScheme.onSurfaceVariant
    val points = forecast?.points.orEmpty()

    Box(modifier = modifier.fillMaxWidth().height(height)) {
        if (points.isEmpty()) {
            Text(
                "No forecast available",
                style = MaterialTheme.typography.bodySmall,
                color = empty,
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val start = points.first().day
                val end = points.last().day
                val days = ChronoUnit.DAYS.between(start, end).toInt().coerceAtLeast(1)
                val left = 8.dp.toPx()
                val right = size.width - 8.dp.toPx()
                val top = 26.dp.toPx()
                val bottom = size.height - 26.dp.toPx()
                val min = points.minOf { it.lowerKg } - 0.15
                val max = points.maxOf { it.upperKg } + 0.15
                fun x(day: LocalDate): Float =
                    left + (right - left) * (ChronoUnit.DAYS.between(start, day).toFloat() / days)
                fun y(value: Double): Float =
                    bottom - (((value - min) / (max - min)).toFloat() * (bottom - top))

                val gridDash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx()))
                listOf(0.15f, 0.5f, 0.85f).forEach { fraction ->
                    val gy = top + (bottom - top) * fraction
                    drawLine(
                        color = outline.copy(alpha = 0.7f),
                        start = Offset(left, gy),
                        end = Offset(right, gy),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = gridDash,
                    )
                }

                val band = Path()
                points.forEachIndexed { index, point ->
                    if (index == 0) band.moveTo(x(point.day), y(point.upperKg))
                    else band.lineTo(x(point.day), y(point.upperKg))
                }
                points.asReversed().forEach { band.lineTo(x(it.day), y(it.lowerKg)) }
                band.close()
                drawPath(band, color = colors.calorie.copy(alpha = 0.18f))

                val line = Path()
                points.forEachIndexed { index, point ->
                    if (index == 0) line.moveTo(x(point.day), y(point.weightKg))
                    else line.lineTo(x(point.day), y(point.weightKg))
                }
                drawPath(
                    path = line,
                    color = colors.calorie,
                    style = Stroke(
                        width = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = androidx.compose.ui.graphics.StrokeJoin.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 7.dp.toPx())),
                    ),
                )

                val whiteStyle = TextStyle(fontSize = 12.sp, color = onSurface)
                val startLabel = points.first()
                val startText = textMeasurer.measure(AnnotatedString(Fmt.number(startLabel.weightKg, 1)), style = whiteStyle)
                drawText(startText, topLeft = Offset(left + 2.dp.toPx(), y(startLabel.weightKg) - startText.size.height - 4.dp.toPx()))
                val endLabel = points.last()
                val endText = textMeasurer.measure(
                    AnnotatedString("${Fmt.number(endLabel.weightKg, 1)} kg"),
                    style = TextStyle(fontSize = 13.sp, color = colors.calorie, fontWeight = FontWeight.SemiBold),
                )
                drawText(
                    endText,
                    topLeft = Offset(
                        (right - endText.size.width - 2.dp.toPx()).coerceAtLeast(left),
                        (y(endLabel.weightKg) + 5.dp.toPx()).coerceIn(top, bottom - endText.size.height),
                    ),
                )
                val todayText = textMeasurer.measure(AnnotatedString("Today"), style = TextStyle(fontSize = 11.sp, color = axis))
                drawText(todayText, topLeft = Offset(left, bottom + 8.dp.toPx()))
                val endTextLabel = textMeasurer.measure(
                    AnnotatedString("+14 days"),
                    style = TextStyle(fontSize = 11.sp, color = axis),
                )
                drawText(endTextLabel, topLeft = Offset(right - endTextLabel.size.width, bottom + 8.dp.toPx()))
            }
        }
    }
}

@Composable
fun ForecastChart(
    startDate: LocalDate,
    chartEndDate: LocalDate,
    actual: Map<LocalDate, Double>,
    smoothed: Map<LocalDate, Double>,
    forecasts: List<ForecastLine>,
    selectedScenarioId: Long?,
    targetWeight: Double,
    today: LocalDate,
    modifier: Modifier = Modifier,
    height: Dp = 260.dp,
) {
    val colors = WeightlineTheme.colors
    val textMeasurer = rememberTextMeasurer()
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surface
    val emptyColor = MaterialTheme.colorScheme.onSurfaceVariant
    val actualColor = MaterialTheme.colorScheme.onSurface
    val smoothedColor = colors.chartLineMuted
    val targetColor = colors.calorie.copy(alpha = 0.5f)

    val endDate = maxOf(chartEndDate, startDate)
    val totalDays = ChronoUnit.DAYS.between(startDate, endDate).toInt().coerceAtLeast(1)
    val dates = remember(startDate, endDate) { (0..totalDays).map { startDate.plusDays(it.toLong()) } }
    val allValues = buildList {
        addAll(actual.values)
        addAll(smoothed.values)
        forecasts.forEach { line ->
            addAll(line.result.points.filter { !it.day.isAfter(endDate) }.map { it.weightKg })
        }
        forecasts.forEach { line ->
            if (line.scenario.id == selectedScenarioId) {
                line.result.points.filter { !it.day.isAfter(endDate) }.forEach {
                    add(it.lowerKg)
                    add(it.upperKg)
                }
            }
        }
    }.filter { it.isFinite() }
    val minValue = (allValues.minOrNull() ?: 0.0) - 0.3
    val maxValue = (allValues.maxOrNull() ?: 1.0) + 0.3
    val selected = forecasts.firstOrNull { it.scenario.id == selectedScenarioId } ?: forecasts.firstOrNull()
    val hasData = actual.isNotEmpty() || forecasts.isNotEmpty()

    Box(modifier = modifier.fillMaxWidth().height(height)) {
        if (!hasData) {
            Text(
                "No weight history yet",
                style = MaterialTheme.typography.bodySmall,
                color = emptyColor,
                modifier = Modifier.align(Alignment.Center),
            )
            return@Box
        }
        Canvas(Modifier.fillMaxSize()) {
            val metrics = ChartMetrics(
                size = size,
                bounds = minValue to maxValue,
                textMeasurer = textMeasurer,
                textSize = 10.sp,
                density = this,
                leftPadding = 42.dp,
                rightPadding = 12.dp,
                bottomPadding = 28.dp,
                topPadding = 16.dp,
            )
            fun xOf(day: LocalDate): Float {
                val index = ChronoUnit.DAYS.between(startDate, day).toInt().coerceIn(0, totalDays)
                return metrics.left + metrics.plotWidth * (index.toFloat() / totalDays)
            }
            drawGrid(metrics, gridColor)
            drawAxisValues(metrics, 1, "kg", axisColor, textMeasurer)

            // Target line
            val targetY = metrics.y(targetWeight)
            if (targetY in metrics.top..metrics.bottom) {
                drawLine(
                    color = targetColor,
                    start = Offset(metrics.left, targetY),
                    end = Offset(metrics.right, targetY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 7.dp.toPx())),
                )
                val targetLabel = textMeasurer.measure(
                    AnnotatedString("Target ${Fmt.number(targetWeight, 1)}"),
                    style = TextStyle(fontSize = 9.sp, color = targetColor),
                )
                drawText(
                    textLayoutResult = targetLabel,
                    topLeft = Offset(metrics.right - targetLabel.size.width - 2.dp.toPx(), targetY - targetLabel.size.height - 2.dp.toPx()),
                )
            }

            // Uncertainty band for selected scenario, clipped to the visible period.
            val selectedPoints = selected?.result?.points?.filter { !it.day.isAfter(endDate) }.orEmpty()
            val selectedColor = selected?.color ?: axisColor
            if (selectedPoints.isNotEmpty()) {
                val bandPath = Path()
                var started = false
                selectedPoints.forEach { point ->
                    val x = xOf(point.day)
                    val y = metrics.y(point.upperKg)
                    if (!started) {
                        bandPath.moveTo(x, y)
                        started = true
                    } else {
                        bandPath.lineTo(x, y)
                    }
                }
                selectedPoints.asReversed().forEach { point ->
                    bandPath.lineTo(xOf(point.day), metrics.y(point.lowerKg))
                }
                if (started) {
                    bandPath.close()
                    drawPath(bandPath, color = selectedColor.copy(alpha = 0.12f))
                }
            }

            // Today marker
            val todayX = xOf(today)
            drawLine(
                color = gridColor,
                start = Offset(todayX, metrics.top),
                end = Offset(todayX, metrics.bottom),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())),
            )

            // Actual and smoothed history
            drawDatedLine(actual, ::xOf, metrics, actualColor, 2.2.dp.toPx(), dashed = false, dots = true)
            drawDatedLine(smoothed, ::xOf, metrics, smoothedColor, 1.3.dp.toPx(), dashed = true, dots = false)

            // Predictions
            forecasts.forEach { line ->
                val m = line.result.points
                    .filter { !it.day.isAfter(endDate) }
                    .associate { it.day to it.weightKg }
                drawDatedLine(
                    values = m,
                    xOf = ::xOf,
                    metrics = metrics,
                    color = line.color,
                    width = if (line.scenario.id == selectedScenarioId) 2.5.dp.toPx() else 1.8.dp.toPx(),
                    dashed = true,
                    dots = false,
                )
            }

            // End label for the selected scenario, if it has a visible point.
            val lastForecast = selectedPoints.lastOrNull()
            if (lastForecast != null) {
                val x = xOf(lastForecast.day)
                val y = metrics.y(lastForecast.weightKg)
                val label = textMeasurer.measure(
                    AnnotatedString("${Fmt.number(lastForecast.weightKg, 1)} kg"),
                    style = TextStyle(fontSize = 10.sp, color = selected?.color ?: axisColor, fontWeight = FontWeight.SemiBold),
                )
                val bgWidth = label.size.width + 10.dp.toPx()
                val bgHeight = label.size.height + 6.dp.toPx()
                val lx = clampOffset(x - bgWidth - 2.dp.toPx(), metrics.left, metrics.right - bgWidth)
                val ly = clampOffset(y - bgHeight - 4.dp.toPx(), metrics.top, metrics.bottom - bgHeight)
                drawRoundRect(
                    color = surface,
                    topLeft = Offset(lx, ly),
                    size = Size(bgWidth, bgHeight),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                )
                drawText(label, topLeft = Offset(lx + 5.dp.toPx(), ly + 3.dp.toPx()))
            }

            val xLabels = listOf(startDate, today, endDate).distinct()
            xLabels.forEach { day ->
                val x = xOf(day)
                val text = if (day == today) "Today" else Fmt.date(day)
                val layout = textMeasurer.measure(
                    AnnotatedString(text),
                    style = TextStyle(fontSize = 9.sp, color = axisColor),
                )
                val tx = clampOffset(x - layout.size.width / 2f, metrics.left, metrics.right - layout.size.width)
                drawText(layout, topLeft = Offset(tx, metrics.bottom + 9.dp.toPx()))
            }
        }
    }
}

private data class ChartMetrics(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val yMin: Double,
    val yMax: Double,
    val textMeasurer: TextMeasurer,
    val textSize: androidx.compose.ui.unit.TextUnit,
) {
    val plotWidth: Float get() = right - left
    val plotHeight: Float get() = bottom - top
    val centerY: Float get() = (top + bottom) / 2f

    fun y(value: Double): Float {
        if (abs(yMax - yMin) < 1e-9) return centerY
        val fraction = ((value - yMin) / (yMax - yMin)).toFloat()
        return bottom - fraction * plotHeight
    }

    companion object {
        operator fun invoke(
            size: Size,
            bounds: Pair<Double, Double>,
            textMeasurer: TextMeasurer,
            textSize: androidx.compose.ui.unit.TextUnit,
            density: Density,
            leftPadding: Dp = 46.dp,
            rightPadding: Dp = 10.dp,
            bottomPadding: Dp = 26.dp,
            topPadding: Dp = 10.dp,
        ): ChartMetrics {
            return with(density) {
                ChartMetrics(
                    left = leftPadding.toPx(),
                    top = topPadding.toPx(),
                    right = size.width - rightPadding.toPx(),
                    bottom = size.height - bottomPadding.toPx(),
                    yMin = bounds.first,
                    yMax = bounds.second,
                    textMeasurer = textMeasurer,
                    textSize = textSize,
                )
            }
        }
    }
}

/** coerceIn throws when a large label makes max less than min; pin to the minimum instead. */
private fun clampOffset(value: Float, min: Float, max: Float): Float =
    if (min > max) min else value.coerceIn(min, max)

private fun computeBounds(values: List<Double?>, includeZero: Boolean): Pair<Double, Double> {
    val present = values.filterNotNull().filter { it.isFinite() }
    if (present.isEmpty()) return 0.0 to 1.0
    var min = present.min()
    var max = present.max()
    if (includeZero) {
        min = min(min, 0.0)
        max = max(max, 0.0)
    }
    if (abs(max - min) < 1e-6) {
        min -= 1.0
        max += 1.0
    } else {
        val padding = (max - min) * 0.10
        min -= padding
        max += padding
    }
    return min to max
}

private fun DrawScope.drawGrid(metrics: ChartMetrics, color: Color) {
    listOf(metrics.yMax, (metrics.yMax + metrics.yMin) / 2.0, metrics.yMin).forEach { value ->
        val y = metrics.y(value)
        drawLine(
            color = color,
            start = Offset(metrics.left, y),
            end = Offset(metrics.right, y),
            strokeWidth = 1.dp.toPx() * 0.7f,
        )
    }
}

private fun DrawScope.drawAxisValues(
    metrics: ChartMetrics,
    decimals: Int,
    unit: String,
    color: Color,
    textMeasurer: TextMeasurer,
) {
    val values = listOf(metrics.yMax, (metrics.yMax + metrics.yMin) / 2.0, metrics.yMin)
    values.forEach { value ->
        val label = Fmt.number(value, decimals)
        val layout = textMeasurer.measure(
            AnnotatedString(label),
            style = TextStyle(fontSize = 9.sp, color = color),
        )
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(
                x = (metrics.left - layout.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                y = metrics.y(value) - layout.size.height / 2f,
            ),
        )
    }
    if (unit.isNotBlank()) {
        val layout = textMeasurer.measure(
            AnnotatedString(unit),
            style = TextStyle(fontSize = 8.sp, color = color),
        )
        drawText(layout, topLeft = Offset(0f, 0f))
    }
}

private fun DrawScope.drawDateAxis(
    metrics: ChartMetrics,
    dates: List<LocalDate>,
    color: Color,
    textMeasurer: TextMeasurer,
) {
    if (dates.isEmpty()) return
    val indices = when {
        dates.size <= 2 -> dates.indices.toList()
        else -> listOf(0, dates.size / 3, (dates.size * 2) / 3, dates.lastIndex).distinct()
    }
    indices.forEach { index ->
        val x = if (dates.size == 1) {
            metrics.left + metrics.plotWidth / 2f
        } else {
            metrics.left + metrics.plotWidth * (index.toFloat() / (dates.size - 1))
        }
        val layout = textMeasurer.measure(
            AnnotatedString(Fmt.date(dates[index])),
            style = TextStyle(fontSize = 9.sp, color = color),
        )
        val tx = clampOffset(x - layout.size.width / 2f, 0f, metrics.right - layout.size.width)
        drawText(layout, topLeft = Offset(tx, metrics.bottom + 8.dp.toPx()))
    }
}

private fun smoothPath(points: List<Offset>): Path {
    val path = Path()
    path.moveTo(points.first().x, points.first().y)
    if (points.size < 3) {
        points.drop(1).forEach { path.lineTo(it.x, it.y) }
        return path
    }
    for (index in 0 until points.size - 1) {
        val p0 = points[(index - 1).coerceAtLeast(0)]
        val p1 = points[index]
        val p2 = points[index + 1]
        val p3 = points[(index + 2).coerceAtMost(points.lastIndex)]
        path.cubicTo(
            x1 = p1.x + (p2.x - p0.x) / 6f,
            y1 = p1.y + (p2.y - p0.y) / 6f,
            x2 = p2.x - (p3.x - p1.x) / 6f,
            y2 = p2.y - (p3.y - p1.y) / 6f,
            x3 = p2.x,
            y3 = p2.y,
        )
    }
    return path
}

private fun DrawScope.drawSeries(
    entry: ChartSeries,
    metrics: ChartMetrics,
    count: Int,
    connectGaps: Boolean,
    smooth: Boolean,
) {
    if (count == 0) return
    val step = if (count <= 1) 0f else metrics.plotWidth / (count - 1)
    val segments = mutableListOf<List<Offset>>()
    if (connectGaps) {
        val points = entry.values.mapIndexedNotNull { index, value ->
            value?.let { Offset(metrics.left + step * index, metrics.y(it)) }
        }
        if (points.isNotEmpty()) segments += points
    } else {
        var current = mutableListOf<Offset>()
        entry.values.forEachIndexed { index, value ->
            if (value == null) {
                if (current.isNotEmpty()) {
                    segments += current
                    current = mutableListOf()
                }
            } else {
                current += Offset(metrics.left + step * index, metrics.y(value))
            }
        }
        if (current.isNotEmpty()) segments += current
    }

    segments.forEach { points ->
        if (points.isEmpty()) return@forEach
        val path = Path()
        path.moveTo(points.first().x, points.first().y)
        if (smooth && points.size >= 3) {
            for (index in 0 until points.size - 1) {
                val p0 = points[(index - 1).coerceAtLeast(0)]
                val p1 = points[index]
                val p2 = points[index + 1]
                val p3 = points[(index + 2).coerceAtMost(points.lastIndex)]
                path.cubicTo(
                    x1 = p1.x + (p2.x - p0.x) / 6f,
                    y1 = p1.y + (p2.y - p0.y) / 6f,
                    x2 = p2.x - (p3.x - p1.x) / 6f,
                    y2 = p2.y - (p3.y - p1.y) / 6f,
                    x3 = p2.x,
                    y3 = p2.y,
                )
            }
        } else {
            points.drop(1).forEach { path.lineTo(it.x, it.y) }
        }

        if (entry.filled && points.size >= 2) {
            val area = Path()
            area.addPath(path)
            area.lineTo(points.last().x, metrics.bottom)
            area.lineTo(points.first().x, metrics.bottom)
            area.close()
            drawPath(
                area,
                brush = Brush.verticalGradient(
                    listOf(entry.color.copy(alpha = 0.2f), entry.color.copy(alpha = 0f)),
                    startY = metrics.top,
                    endY = metrics.bottom,
                ),
            )
        }
        drawPath(
            path = path,
            color = entry.color,
            style = Stroke(
                width = entry.lineWidth.toPx(),
                cap = StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
                pathEffect = if (entry.dashed) PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 7.dp.toPx())) else null,
            ),
        )
    }

    if (entry.showPoints) {
        entry.values.forEachIndexed { index, value ->
            if (value == null) return@forEachIndexed
            val x = metrics.left + step * index
            drawCircle(
                entry.pointColor ?: entry.color,
                radius = 2.2.dp.toPx(),
                center = Offset(x, metrics.y(value)),
            )
        }
    }
}

private fun DrawScope.drawDatedLine(
    values: Map<LocalDate, Double>,
    xOf: (LocalDate) -> Float,
    metrics: ChartMetrics,
    color: Color,
    width: Float,
    dashed: Boolean,
    dots: Boolean,
) {
    if (values.size < 1) return
    val ordered = values.entries.sortedBy { it.key }
    val path = Path()
    ordered.forEachIndexed { index, entry ->
        val x = xOf(entry.key)
        val y = metrics.y(entry.value)
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(
            width = width,
            cap = StrokeCap.Round,
            join = androidx.compose.ui.graphics.StrokeJoin.Round,
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 7.dp.toPx())) else null,
        ),
    )
    if (dots) {
        ordered.forEach { entry ->
            drawCircle(color, radius = 2.4.dp.toPx(), center = Offset(xOf(entry.key), metrics.y(entry.value)))
        }
    }
}
