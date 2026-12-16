package se.farmfield.weightline.report

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import java.io.File
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Renders the saved report and its chart series into a self-contained PDF. The PDF uses the
 * system PDF canvas rather than a screenshot, so text stays selectable and the file remains small.
 */
object ReportPdfExporter {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 40f
    private const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN

    private val INK = Color.rgb(25, 30, 39)
    private val MUTED = Color.rgb(108, 117, 130)
    private val BORDER = Color.rgb(222, 226, 230)
    private val ORANGE = Color.rgb(232, 91, 37)
    private val TEAL = Color.rgb(21, 160, 148)
    private val AMBER = Color.rgb(190, 120, 15)
    private val BLUE = Color.rgb(32, 132, 190)
    private val PURPLE = Color.rgb(126, 89, 190)

    fun fileName(report: SavedReport): String {
        val kind = if (report.kind == ReportKind.WEIGHT) "Weight" else "Health"
        return "WeightLinePublic-$kind-${LocalDate.now()}.pdf"
    }

    fun write(context: Context, uri: Uri, report: SavedReport) {
        val output = context.contentResolver.openOutputStream(uri)
            ?: error("Could not open the selected document")
        output.use { write(it, report) }
    }

    fun createShareFile(context: Context, report: SavedReport): File {
        val directory = File(context.cacheDir, "exports").apply { mkdirs() }
        // A fresh immutable file per share. Reusing a date-based name could replace the
        // contents of a PDF another app is still reading.
        val kind = if (report.kind == ReportKind.WEIGHT) "Weight" else "Health"
        val file = File(directory, "WeightLinePublic-$kind-${java.util.UUID.randomUUID()}.pdf")
        file.outputStream().use { write(it, report) }
        // Keep a week of exports so a receiving app that opens its URI later still succeeds.
        val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        directory.listFiles()
            ?.filter { it.isFile && it.lastModified() < cutoff }
            ?.forEach { it.delete() }
        return file
    }

    private fun write(output: OutputStream, report: SavedReport) {
        val document = PdfDocument()
        val writer = PdfWriter(document, report)
        try {
            writer.begin()
            writer.drawReportBody()
            writer.drawCharts()
            writer.finish()
            document.writeTo(output)
        } finally {
            writer.finish()
            document.close()
        }
    }

    private data class PdfSeries(
        val label: String,
        val color: Int,
        val values: List<Double?>,
        val dashed: Boolean = false,
        val showPoints: Boolean = false,
        val connectGaps: Boolean = false,
        val smooth: Boolean = false,
        val pointColor: Int? = null,
    )

    private class PdfWriter(
        private val document: PdfDocument,
        private val report: SavedReport,
    ) {
        private val titlePaint = paint(22f, INK, bold = true)
        private val metaPaint = paint(8.5f, MUTED)
        private val headingPaint = paint(13f, INK, bold = true)
        private val bodyPaint = paint(9.6f, INK)
        private val bulletPaint = paint(9.6f, ORANGE, bold = true)
        private val smallPaint = paint(8f, MUTED)
        private val chartTitlePaint = paint(11f, INK, bold = true)
        private val chartSubtitlePaint = paint(8f, MUTED)
        private val axisPaint = paint(7.5f, MUTED)
        private val footerPaint = paint(7.5f, MUTED)
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BORDER
            style = Paint.Style.STROKE
            strokeWidth = 0.6f
        }

        private var page: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var y = MARGIN
        private var pageNumber = 0

        fun begin() {
            newPage()
            drawFirstHeader()
        }

        fun finish() {
            val current = page ?: return
            val currentCanvas = canvas ?: return
            currentCanvas.drawText(
                "Weight Line Public  ·  page $pageNumber",
                MARGIN,
                PAGE_HEIGHT - 22f,
                footerPaint,
            )
            document.finishPage(current)
            page = null
            canvas = null
        }

        private fun newPage() {
            finish()
            pageNumber += 1
            page = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            )
            canvas = page?.canvas
            y = MARGIN
            if (pageNumber > 1) {
                canvas?.drawText("Weight Line Public report, continued", MARGIN, y, metaPaint)
                y += 18f
                canvas?.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, gridPaint)
                y += 14f
            }
        }

        private fun drawFirstHeader() {
            val c = canvas ?: return
            c.drawText(report.title, MARGIN, y + 22f, titlePaint)
            y += 30f
            val meta = buildString {
                append(report.generated)
                if (report.periodLabel.isNotBlank()) append("  ·  ${report.periodLabel}")
                if (report.model.isNotBlank()) append("  ·  ${report.model}")
                if (report.reasoning.isNotBlank()) append("  ·  ${report.reasoning}")
            }
            c.drawText(meta, MARGIN, y + 8f, metaPaint)
            y += 18f
            c.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, gridPaint)
            y += 16f
        }

        fun drawReportBody() {
            report.body.lines().forEach { raw ->
                val line = raw.trimEnd()
                when {
                    line.isBlank() -> y += 4f
                    line.startsWith("### ") -> drawHeading(line.removePrefix("### "), 12f, 16f)
                    line.startsWith("## ") -> drawHeading(line.removePrefix("## "), 14f, 19f)
                    line.startsWith("# ") -> drawHeading(line.removePrefix("# "), 17f, 23f)
                    line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") ->
                        drawParagraph(
                            text = line.trimStart().drop(2),
                            paint = bodyPaint,
                            lineHeight = 13f,
                            indent = 12f,
                            bullet = true,
                        )
                    else -> drawParagraph(line, bodyPaint, 13f)
                }
            }
        }

        private fun drawHeading(text: String, textSize: Float, lineHeight: Float) {
            ensureSpace(lineHeight + 12f)
            y += 6f
            val paint = paint(textSize, INK, bold = true)
            canvas?.drawText(stripMarkdown(text), MARGIN, y + textSize, paint)
            y += lineHeight + 4f
        }

        private fun drawParagraph(
            text: String,
            paint: Paint,
            lineHeight: Float,
            indent: Float = 0f,
            bullet: Boolean = false,
        ) {
            val cleaned = stripMarkdown(text).trim()
            if (cleaned.isEmpty()) {
                y += 4f
                return
            }
            val available = CONTENT_WIDTH - indent
            val words = cleaned.split(Regex("\\s+"))
            val lines = mutableListOf<String>()
            var current = StringBuilder()
            words.forEach { word ->
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= available || current.isEmpty()) {
                    current = StringBuilder(candidate)
                } else {
                    lines += current.toString()
                    current = StringBuilder(word)
                }
            }
            if (current.isNotEmpty()) lines += current.toString()

            lines.forEachIndexed { index, line ->
                ensureSpace(lineHeight)
                val baseline = y + paint.textSize
                if (bullet && index == 0) {
                    canvas?.drawText("•", MARGIN, baseline, bulletPaint)
                }
                canvas?.drawText(line, MARGIN + indent, baseline, paint)
                y += lineHeight
            }
        }

        fun drawCharts() {
            val series = report.series
            if (series.isEmpty()) return

            ensureSpace(40f)
            y += 6f
            canvas?.drawText("Charts", MARGIN, y + 13f, headingPaint)
            y += 24f

            if (report.kind == ReportKind.HEALTH) {
                drawBodyCompositionChart("Sleep (asleep minutes)", "Recorded asleep duration, not total time in bed.", series["sleep_min"].orEmpty(), TEAL, "min")
                drawBodyCompositionChart("Resting heart rate", "Daily resting observations, not workout heart rate.", series["resting_hr_bpm"].orEmpty(), BLUE, "bpm")
                drawBodyCompositionChart("HRV (RMSSD)", "Recorded daily values.", series["hrv_rmssd_ms"].orEmpty(), PURPLE, "ms")
                drawBodyCompositionChart("Recorded SpO2", "Recorded daily values.", series["spo2_avg_pct"].orEmpty(), TEAL, "%")
                drawBodyCompositionChart("Systolic blood pressure", "Recorded daily values.", series["bp_sys_mmHg"].orEmpty(), ORANGE, "mmHg")
                drawBodyCompositionChart("Diastolic blood pressure", "Recorded daily values.", series["bp_dia_mmHg"].orEmpty(), BLUE, "mmHg")
            }

            drawWeightChart(series)
            drawEnergyChart(series)
            drawBarChart("Steps", "Daily values; bars start at zero.", series["steps"].orEmpty(), TEAL)
            drawBarChart(
                "Exercise (minutes)",
                "Daily values; bars start at zero.",
                series["exercise_min"].orEmpty(),
                BLUE,
            )
            if (report.kind == ReportKind.WEIGHT) {
                drawBodyCompositionChart(
                    "Body fat (%)",
                    "Measured observations.",
                    series["body_fat_pct"].orEmpty(),
                    AMBER,
                    "%",
                    connectGaps = true,
                    smooth = true,
                    pointColor = Color.WHITE,
                )
                drawBodyCompositionChart(
                    "Lean mass (kg)",
                    "Measured observations.",
                    series["lean_mass_kg"].orEmpty(),
                    PURPLE,
                    "kg",
                    connectGaps = true,
                    smooth = true,
                    pointColor = Color.WHITE,
                )
            }
            drawCoverage()
        }

        private fun drawWeightChart(series: Map<String, List<ReportPoint>>) {
            val measured = series["weight_kg"].orEmpty()
            val trend = series["weight_trend_kg"].orEmpty()
            if (measured.isEmpty()) return
            val dates = ReportChartDates.calendar(measured + trend)
            drawLineChart(
                title = "Weight (kg)",
                subtitle = "Measured observations and 7-day mean.",
                dates = dates,
                entries = listOf(
                    PdfSeries("Measured", ORANGE, aligned(dates, measured),
                        showPoints = true, connectGaps = true, smooth = true, pointColor = Color.WHITE),
                    PdfSeries("7-day mean", MUTED, aligned(dates, trend),
                        dashed = true, connectGaps = true, smooth = true),
                ),
                decimals = 1,
                unit = "kg",
            )
        }

        private fun drawEnergyChart(series: Map<String, List<ReportPoint>>) {
            val intake = series["kcal_in"].orEmpty()
            val burn = series["kcal_out"].orEmpty()
            if (intake.isEmpty() && burn.isEmpty()) return
            val dates = ReportChartDates.calendar(intake + burn)
            drawLineChart(
                title = "Energy (kcal)",
                subtitle = "Recorded intake and total burn.",
                dates = dates,
                entries = listOf(
                    PdfSeries("Recorded intake", TEAL, aligned(dates, intake),
                        connectGaps = true, smooth = true),
                    PdfSeries("Total burn", AMBER, aligned(dates, burn),
                        dashed = true, connectGaps = true, smooth = true),
                ),
                decimals = 0,
                unit = "kcal",
            )
        }

        private fun drawBodyCompositionChart(
            title: String,
            subtitle: String,
            points: List<ReportPoint>,
            color: Int,
            unit: String,
            connectGaps: Boolean = false,
            smooth: Boolean = false,
            pointColor: Int? = null,
        ) {
            if (points.isEmpty()) return
            val dates = ReportChartDates.calendar(points)
            drawLineChart(
                title = title,
                subtitle = subtitle,
                dates = dates,
                entries = listOf(PdfSeries("Measured", color, aligned(dates, points),
                    showPoints = true, connectGaps = connectGaps, smooth = smooth,
                    pointColor = pointColor)),
                decimals = 1,
                unit = unit,
            )
        }

        private fun drawLineChart(
            title: String,
            subtitle: String,
            dates: List<LocalDate>,
            entries: List<PdfSeries>,
            decimals: Int,
            unit: String,
        ) {
            val values = entries.flatMap { it.values }.filterNotNull()
            if (values.isEmpty() || dates.isEmpty()) return
            val chartHeight = 138f
            ensureSpace(chartHeight + 74f)
            drawChartHeading(title, subtitle)

            val left = MARGIN + 42f
            val right = PAGE_WIDTH - MARGIN
            val top = y
            val bottom = y + chartHeight
            var minValue = values.min()
            var maxValue = values.max()
            if (maxValue - minValue < 1e-6) {
                minValue -= 1.0
                maxValue += 1.0
            }
            val padding = (maxValue - minValue) * 0.12
            minValue -= padding
            maxValue += padding

            drawAxes(left, right, top, bottom, minValue, maxValue, decimals, unit)
            entries.forEach { entry ->
                val segments = mutableListOf<List<Pair<Float, Float>>>()
                if (entry.connectGaps) {
                    val points = entry.values.mapIndexedNotNull { index, value ->
                        value?.let {
                            xFor(index, dates.size, left, right) to
                                yFor(it, minValue, maxValue, top, bottom)
                        }
                    }
                    if (points.isNotEmpty()) segments += points
                } else {
                    var current = mutableListOf<Pair<Float, Float>>()
                    entry.values.forEachIndexed { index, value ->
                        if (value == null) {
                            if (current.isNotEmpty()) {
                                segments += current
                                current = mutableListOf()
                            }
                        } else {
                            current += xFor(index, dates.size, left, right) to
                                yFor(value, minValue, maxValue, top, bottom)
                        }
                    }
                    if (current.isNotEmpty()) segments += current
                }
                val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = entry.color
                    style = Paint.Style.STROKE
                    strokeWidth = if (entry.dashed) 1.2f else 1.8f
                    if (entry.dashed) pathEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)
                }
                segments.forEach { points ->
                    if (points.isEmpty()) return@forEach
                    val path = Path()
                    path.moveTo(points.first().first, points.first().second)
                    if (entry.smooth && points.size >= 3) {
                        for (i in 0 until points.size - 1) {
                            val p0 = points[(i - 1).coerceAtLeast(0)]
                            val p1 = points[i]
                            val p2 = points[i + 1]
                            val p3 = points[(i + 2).coerceAtMost(points.lastIndex)]
                            path.cubicTo(
                                p1.first + (p2.first - p0.first) / 6f,
                                p1.second + (p2.second - p0.second) / 6f,
                                p2.first - (p3.first - p1.first) / 6f,
                                p2.second - (p3.second - p1.second) / 6f,
                                p2.first,
                                p2.second,
                            )
                        }
                    } else {
                        points.drop(1).forEach { path.lineTo(it.first, it.second) }
                    }
                    canvas?.drawPath(path, linePaint)
                }
                if (entry.showPoints) {
                    val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = entry.pointColor ?: entry.color
                        style = Paint.Style.FILL
                    }
                    entry.values.forEachIndexed { index, value ->
                        if (value != null) {
                            canvas?.drawCircle(
                                xFor(index, dates.size, left, right),
                                yFor(value, minValue, maxValue, top, bottom),
                                2.1f,
                                pointPaint,
                            )
                        }
                    }
                }
            }

            drawDateLabels(dates, left, right, bottom + 9f)
            drawLegend(entries, bottom + 23f)
            y = bottom + 43f
        }

        private fun drawBarChart(
            title: String,
            subtitle: String,
            points: List<ReportPoint>,
            color: Int,
        ) {
            if (points.isEmpty()) return
            val dates = ReportChartDates.calendar(points)
            val values = aligned(dates, points)
            val nonNull = values.filterNotNull()
            if (nonNull.isEmpty()) return
            val chartHeight = 130f
            ensureSpace(chartHeight + 64f)
            drawChartHeading(title, subtitle)

            val left = MARGIN + 42f
            val right = PAGE_WIDTH - MARGIN
            val top = y
            val bottom = y + chartHeight
            val maxValue = max(1.0, nonNull.max() * 1.12)
            drawAxes(left, right, top, bottom, 0.0, maxValue, 0, "")

            val slot = (right - left) / values.size.toFloat()
            val barWidth = max(1.2f, slot * 0.62f)
            val zeroY = yFor(0.0, 0.0, maxValue, top, bottom)
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.FILL
            }
            values.forEachIndexed { index, value ->
                if (value == null) return@forEachIndexed
                val barTop = yFor(value, 0.0, maxValue, top, bottom)
                val x = left + slot * (index + 0.5f)
                canvas?.drawRect(
                    x - barWidth / 2f,
                    min(barTop, zeroY),
                    x + barWidth / 2f,
                    max(barTop, zeroY),
                    barPaint,
                )
            }
            drawDateLabels(dates, left, right, bottom + 9f)
            y = bottom + 28f
        }

        private fun drawChartHeading(title: String, subtitle: String) {
            y += 8f
            canvas?.drawText(title, MARGIN, y + 11f, chartTitlePaint)
            y += 15f
            canvas?.drawText(subtitle, MARGIN, y + 8f, chartSubtitlePaint)
            y += 13f
        }

        private fun drawAxes(
            left: Float,
            right: Float,
            top: Float,
            bottom: Float,
            minValue: Double,
            maxValue: Double,
            decimals: Int,
            unit: String,
        ) {
            val c = canvas ?: return
            val steps = 4
            for (index in 0..steps) {
                val fraction = index / steps.toFloat()
                val value = minValue + (maxValue - minValue) * fraction
                val lineY = bottom - (bottom - top) * fraction
                c.drawLine(left, lineY, right, lineY, gridPaint)
                val label = formatValue(value, decimals) + if (unit.isBlank()) "" else " $unit"
                c.drawText(
                    label,
                    MARGIN,
                    lineY + 2.5f,
                    axisPaint,
                )
            }
            c.drawLine(left, top, left, bottom, gridPaint)
            c.drawLine(left, bottom, right, bottom, gridPaint)
        }

        private fun drawDateLabels(
            dates: List<LocalDate>,
            left: Float,
            right: Float,
            baseline: Float,
        ) {
            if (dates.isEmpty()) return
            val formatter = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
            val indices = if (dates.size <= 2) {
                listOf(0, dates.lastIndex)
            } else {
                listOf(0, dates.size / 2, dates.lastIndex)
            }
            indices.distinct().forEachIndexed { slot, index ->
                val x = xFor(index, dates.size, left, right)
                axisPaint.textAlign = when (slot) {
                    0 -> Paint.Align.LEFT
                    indices.lastIndex -> Paint.Align.RIGHT
                    else -> Paint.Align.CENTER
                }
                canvas?.drawText(dates[index].format(formatter), x, baseline, axisPaint)
            }
            axisPaint.textAlign = Paint.Align.LEFT
        }

        private fun drawLegend(entries: List<PdfSeries>, baseline: Float) {
            var x = MARGIN
            entries.forEach { entry ->
                val labelWidth = axisPaint.measureText(entry.label)
                if (x + 18f + labelWidth > PAGE_WIDTH - MARGIN) {
                    return@forEach
                }
                val legendPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = entry.color
                    style = Paint.Style.FILL
                }
                canvas?.drawCircle(x + 3f, baseline - 2.5f, 2.6f, legendPaint)
                canvas?.drawText(entry.label, x + 9f, baseline, axisPaint)
                x += 18f + labelWidth + 14f
            }
        }

        private fun drawCoverage() {
            if (report.summary.isBlank()) return
            ensureSpace(36f)
            y += 10f
            canvas?.drawText("Data coverage", MARGIN, y + 12f, headingPaint)
            y += 20f
            report.summary.lines().forEach { line ->
                if (line.isBlank()) {
                    y += 3f
                } else {
                    drawParagraph(line, smallPaint, 10.5f)
                }
            }
        }

        private fun ensureSpace(height: Float) {
            if (y + height > PAGE_HEIGHT - 44f) {
                newPage()
            }
        }

        private fun xFor(index: Int, count: Int, left: Float, right: Float): Float {
            if (count <= 1) return left
            return left + (right - left) * index.toFloat() / (count - 1).toFloat()
        }

        private fun yFor(value: Double, min: Double, max: Double, top: Float, bottom: Float): Float {
            if (max - min < 1e-9) return bottom
            return bottom - ((value - min) / (max - min)).toFloat() * (bottom - top)
        }

        private fun formatValue(value: Double, decimals: Int): String =
            String.format(Locale.US, "%.${decimals}f", value)

        private fun stripMarkdown(text: String): String =
            text.replace("**", "").replace("`", "")

        private fun paint(size: Float, color: Int, bold: Boolean = false): Paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size
                this.color = color
                typeface = Typeface.create(
                    "sans-serif",
                    if (bold) Typeface.BOLD else Typeface.NORMAL,
                )
            }
    }

    private fun aligned(dates: List<LocalDate>, points: List<ReportPoint>): List<Double?> {
        val valuesByDate = points.associate { it.date to it.value }
        return dates.map { valuesByDate[it] }
    }
}
