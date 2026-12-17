package se.farmfield.weightline.ui.screens

import android.content.ClipData
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import se.farmfield.weightline.R
import se.farmfield.weightline.report.ReportChartDates
import se.farmfield.weightline.report.ReportKind
import se.farmfield.weightline.report.ReportPdfExporter
import se.farmfield.weightline.report.ReportPeriod
import se.farmfield.weightline.report.ReportPoint
import se.farmfield.weightline.report.ReportSummary
import se.farmfield.weightline.report.SavedReport
import se.farmfield.weightline.ui.AppUiState
import se.farmfield.weightline.ui.Fmt
import se.farmfield.weightline.ui.ReportUiState
import se.farmfield.weightline.ui.components.BarChart
import se.farmfield.weightline.ui.components.ChartSeries
import se.farmfield.weightline.ui.components.InfoNote
import se.farmfield.weightline.ui.components.LineChart
import se.farmfield.weightline.ui.components.ScreenHeader
import se.farmfield.weightline.ui.components.SectionCard
import java.time.LocalDate

@Composable
fun ReportScreen(
    state: AppUiState,
    reportState: ReportUiState,
    onPeriodSelected: (ReportPeriod) -> Unit,
    onOpenNotes: () -> Unit,
    onSaveNote: (String?, LocalDate?, String, (Boolean) -> Unit) -> Unit,
    onGenerate: (ReportKind, String?) -> Unit,
    onCancel: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenReport: (String) -> Unit,
    onOpenArchive: () -> Unit,
    onConsumeNewReport: () -> Unit,
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val completedDays = remember(state.daily) {
        state.daily.count { it.day.isBefore(LocalDate.now()) }
    }
    var quickNote by remember { mutableStateOf("") }
    var quickNoteFocused by remember { mutableStateOf(false) }
    var savingQuickNote by remember { mutableStateOf(false) }
    fun generateWithQuickNote(kind: ReportKind) {
        if (savingQuickNote) return
        val draft = quickNote.trim()
        if (draft.isBlank()) {
            onGenerate(kind, null)
            return
        }
        savingQuickNote = true
        onSaveNote(null, LocalDate.now(), draft) { saved ->
            savingQuickNote = false
            if (saved) {
                quickNote = ""
                onGenerate(kind, draft)
            }
        }
    }

    LaunchedEffect(reportState.newReportId) {
        reportState.newReportId?.let { id ->
            onOpenReport(id)
            onConsumeNewReport()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topInset + 10.dp,
                bottom = 36.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ScreenHeader(
                    title = "Report",
                    subtitle = "Your full health record, analyzed when you ask",
                )
            }

            if (reportState.initialized && !reportState.signedIn) {
                item {
                    SectionCard(
                        title = "ChatGPT not connected",
                        subtitle = "Report generation needs a ChatGPT session.",
                    ) {
                        Text(
                            text = "Connect ChatGPT in Settings. Health data stays local until " +
                                "you generate a report.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onOpenSettings) {
                            Text("Open Settings")
                        }
                    }
                }
            }

            item {
                SectionCard(
                    title = "Report period",
                    subtitle = "Completed days only. Today is excluded until it is complete.",
                ) {
                    PeriodChipRow(
                        selected = reportState.period,
                        onSelect = onPeriodSelected,
                    )
                }
            }

            item {
                SectionCard(
                    title = "Generate",
                    subtitle = "The prepared snapshot is sent to OpenAI for this request only.",
                ) {
                    val localFile = reportState.localFile
                    val zeppNote = if (reportState.zeppConnected) {
                        "Zepp workout detail supplies a condensed cardio section."
                    } else {
                        "Connect Zepp in Settings to enrich the cardio assessment."
                    }
                    val failedReplacement = localFile.error?.let { "The last file change failed: $it The previous health file remains selected. " }.orEmpty()
                    Text(
                        text = when {
                            localFile.selected && localFile.checking ->
                                "${localFile.status.ifBlank { "Checking the selected local health file…" }} $zeppNote"
                            localFile.selected && localFile.valid ->
                                "${failedReplacement}Both reports read ${localFile.name.ifBlank { "the local health file" }} " +
                                    "(Health Bridge Public workbook: Daily, Measurements and Workouts) and your local notes " +
                                    "for the selected period. Labs, lab context and shared notes are unavailable in the " +
                                    "public workbook. $zeppNote"
                            localFile.selected ->
                                "The selected local health file cannot be validated or read. Report generation stops with a " +
                                    "clear error until the file is fixed or chosen again in Settings. $zeppNote"
                            else ->
                                "No local health file is chosen, so reports use the local Health Connect cache; sleep, " +
                                    "vitals, lab results, lab context and shared notes are unavailable. Choose the Health " +
                                    "Bridge Public .xlsx in Settings for the full local record. $zeppNote"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Quick note (optional)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = quickNote,
                        onValueChange = { quickNote = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { quickNoteFocused = it.isFocused },
                        minLines = 3,
                        maxLines = 4,
                        placeholder = {
                            if (!quickNoteFocused) {
                                Text(
                                    text = "Context for this report: unusual readings, illness, " +
                                        "travel, or a routine change.",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        },
                        textStyle = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Saved automatically when you generate a report.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    val canGenerate = !reportState.busy && reportState.initialized && reportState.signedIn &&
                        !reportState.localFile.checking && !savingQuickNote
                    Button(
                        onClick = { generateWithQuickNote(ReportKind.HEALTH) },
                        enabled = canGenerate,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (savingQuickNote) "Saving note…" else "Generate health report")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { generateWithQuickNote(ReportKind.WEIGHT) },
                        enabled = canGenerate,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Generate weight report")
                    }
                    if (reportState.initialized && !reportState.signedIn) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Connect ChatGPT in Settings to enable report generation.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (reportState.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(9.dp))
                        }
                        Text(
                            text = reportState.status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (reportState.busy) {
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }
                    reportState.error?.let { error ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            item {
                SectionCard(
                    title = "Notes",
                    subtitle = if (reportState.notes.isEmpty()) {
                        "Dated events and ongoing context"
                    } else {
                        "${reportState.notes.size} saved · dated events and ongoing context"
                    },
                ) {
                    if (reportState.notes.isEmpty()) {
                        Text(
                            text = "Add dated notes for incorrect readings, illness, travel or anything " +
                                "else that explains the numbers. Dated notes are used only inside their " +
                                "period; ongoing notes inform every report.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        reportState.notes.take(3).forEach { note ->
                            Text(
                                text = "${note.date?.let { Fmt.fullDate(it) } ?: "Ongoing"}: ${note.text}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                        if (reportState.notes.size > 3) {
                            Text(
                                text = "+ ${reportState.notes.size - 3} more",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenNotes,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Manage notes")
                    }
                }
            }

            item {
                ReportArchiveLink(reportState.reports, onOpenArchive)
            }
        }
    }
}

@Composable
private fun ReportArchiveLink(reports: List<ReportSummary>, onOpen: () -> Unit) {
    SectionCard(
        title = "Report archive",
        subtitle = if (reports.isEmpty()) {
            "No saved reports yet"
        } else {
            "${reports.size} saved on this device"
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpen)
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Open archive",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = if (reports.isEmpty()) {
                        "Reports you generate will be listed here."
                    } else {
                        "Latest: ${reports.first().title} · ${reports.first().generated}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ReportDetailScreen(
    report: SavedReport?,
    loading: Boolean = false,
    onBack: () -> Unit,
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (report == null && loading) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            return@Box
        }
        if (report == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "Report not found",
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "This report is no longer stored on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = onBack) { Text("Back") }
            }
            return@Box
        }

        var showCoverage by remember(report.id) { mutableStateOf(false) }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topInset + 10.dp,
                bottom = 36.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ReportDetailHeader(report, onBack)
            }
            item {
                SectionCard(
                    title = report.title,
                    subtitle = "${report.generated}  ·  ${report.periodLabel}  ·  ${report.model}",
                ) {
                    MarkdownText(report.body)
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { showCoverage = !showCoverage }) {
                        Text(if (showCoverage) "Hide data coverage" else "Show data coverage")
                    }
                    if (showCoverage) {
                        Text(
                            text = report.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ReportCharts(report)
                    ExportCard(report)
                }
            }
        }
    }
}

@Composable
private fun ReportDetailHeader(report: SavedReport, onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = report.kind.title.uppercase(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = "${report.generated} · ${report.periodLabel}".uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(
            onClick = onBack,
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back",
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun ReportCharts(report: SavedReport) {
    val series = report.series
    if (series.isEmpty()) return

    if (report.kind == ReportKind.HEALTH) {
        for ((key, title, unit) in listOf(
            Triple("sleep_min", "Nightly sleep (asleep minutes)", "min"),
            Triple("resting_hr_bpm", "Resting heart rate", "bpm"),
            Triple("hrv_rmssd_ms", "HRV (RMSSD)", "ms"),
            Triple("spo2_avg_pct", "Recorded SpO₂", "%"),
        )) {
            val points = series[key].orEmpty()
            if (points.isNotEmpty()) {
                val dates = ReportChartDates.calendar(points)
                val subtitle = if (key == "sleep_min") {
                    "Naps and partial records under 3 hours are excluded."
                } else {
                    "Recorded daily values; missing readings remain missing."
                }
                LineChartCard(title, subtitle, dates,
                    listOf(ChartSeries(title, ReportTeal, aligned(dates, points), showPoints = true)), 0, unit)
            }
        }
        val systolic = series["bp_sys_mmHg"].orEmpty()
        val diastolic = series["bp_dia_mmHg"].orEmpty()
        if (systolic.isNotEmpty() || diastolic.isNotEmpty()) {
            val dates = ReportChartDates.calendar(systolic + diastolic)
            LineChartCard("Blood pressure", "Recorded daily values; mmHg.", dates,
                listOf(ChartSeries("Systolic", ReportOrange, aligned(dates, systolic), showPoints = true),
                    ChartSeries("Diastolic", ReportBlue, aligned(dates, diastolic), showPoints = true)), 0, "mmHg")
        }
    }

    val weight = series["weight_kg"].orEmpty()
    val trend = series["weight_trend_kg"].orEmpty()
    if (weight.isNotEmpty()) {
        val dates = ReportChartDates.calendar(weight + trend)
        LineChartCard(
            title = "Weight (kg)",
            subtitle = "Measured observations and 7-day mean.",
            dates = dates,
            entries = listOf(
                ChartSeries("Measured", ReportOrange, aligned(dates, weight), showPoints = true,
                    pointColor = MaterialTheme.colorScheme.onSurface),
                ChartSeries("7-day mean", ReportMuted, aligned(dates, trend), dashed = true),
            ),
            decimals = 1,
            unit = "kg",
            connectGaps = true,
            smooth = true,
        )
    }

    val intake = series["kcal_in"].orEmpty()
    val burn = series["kcal_out"].orEmpty()
    if (intake.isNotEmpty() || burn.isNotEmpty()) {
        val dates = ReportChartDates.calendar(intake + burn)
        LineChartCard(
            title = "Energy (kcal)",
            subtitle = "Recorded intake and total burn.",
            dates = dates,
            entries = listOf(
                ChartSeries("Recorded intake", ReportTeal, aligned(dates, intake)),
                ChartSeries("Total burn", ReportAmber, aligned(dates, burn), dashed = true),
            ),
            decimals = 0,
            unit = "kcal",
            connectGaps = true,
            smooth = true,
        )
    }

    val steps = series["steps"].orEmpty()
    if (steps.isNotEmpty()) {
        BarChartCard(
            title = "Steps",
            points = steps,
            color = ReportTeal,
        )
    }

    val exercise = series["exercise_min"].orEmpty()
    if (exercise.isNotEmpty()) {
        BarChartCard(
            title = "Exercise (minutes)",
            points = exercise,
            color = ReportBlue,
        )
    }

    if (report.kind == ReportKind.WEIGHT) {
        val bodyFat = series["body_fat_pct"].orEmpty()
        if (bodyFat.isNotEmpty()) {
            val dates = ReportChartDates.calendar(bodyFat)
            LineChartCard(
                title = "Body fat (%)",
                subtitle = "Measured observations.",
                dates = dates,
                entries = listOf(
                    ChartSeries("Body fat", ReportAmber, aligned(dates, bodyFat), showPoints = true,
                        pointColor = MaterialTheme.colorScheme.onSurface),
                ),
                decimals = 1,
                unit = "%",
                connectGaps = true,
                smooth = true,
            )
        }

        val leanMass = series["lean_mass_kg"].orEmpty()
        if (leanMass.isNotEmpty()) {
            val dates = ReportChartDates.calendar(leanMass)
            LineChartCard(
                title = "Lean mass (kg)",
                subtitle = "Measured observations.",
                dates = dates,
                entries = listOf(
                    ChartSeries("Lean mass", ReportPurple, aligned(dates, leanMass), showPoints = true,
                        pointColor = MaterialTheme.colorScheme.onSurface),
                ),
                decimals = 1,
                unit = "kg",
                connectGaps = true,
                smooth = true,
            )
        }
    }
}

@Composable
private fun ExportCard(report: SavedReport) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { ReportPdfExporter.write(context, uri, report) }
                }
                Toast.makeText(
                    context,
                    if (result.isSuccess) "PDF saved." else "Could not save the PDF.",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    SectionCard(
        title = "Share or save",
        subtitle = if (report.series.isEmpty()) {
            "PDF includes the report text. Charts are unavailable for this older report."
        } else {
            "PDF includes the report text and graphs."
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { saveLauncher.launch(ReportPdfExporter.fileName(report)) },
                modifier = Modifier.weight(1f),
            ) {
                Text("Save PDF")
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val shareIntent = withContext(Dispatchers.IO) {
                            runCatching {
                                val file = ReportPdfExporter.createShareFile(context, report)
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file,
                                )
                                Intent(Intent.ACTION_SEND).apply {
                                    type = "application/pdf"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    clipData = ClipData.newRawUri(
                                        "${context.getString(R.string.app_name)} report",
                                        uri,
                                    )
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            }
                        }
                        shareIntent.onSuccess {
                            context.startActivity(
                                Intent.createChooser(
                                    it,
                                    "Share ${context.getString(R.string.app_name)} report",
                                )
                            )
                        }.onFailure {
                            Toast.makeText(
                                context,
                                "Could not create the PDF.",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("Share PDF")
            }
        }
    }
}

@Composable
private fun LineChartCard(
    title: String,
    subtitle: String,
    dates: List<LocalDate>,
    entries: List<ChartSeries>,
    decimals: Int,
    unit: String,
    connectGaps: Boolean = false,
    smooth: Boolean = false,
) {
    SectionCard(title = title, subtitle = subtitle) {
        LineChart(
            dates = dates,
            series = entries,
            height = 180.dp,
            decimals = decimals,
            unit = unit,
            connectGaps = connectGaps,
            smooth = smooth,
        )
    }
}

@Composable
private fun BarChartCard(
    title: String,
    points: List<ReportPoint>,
    color: Color,
) {
    val dates = ReportChartDates.calendar(points)
    SectionCard(title = title, subtitle = "Daily values; bars start at zero.") {
        BarChart(
            dates = dates,
            values = aligned(dates, points),
            height = 160.dp,
            color = color,
            decimals = 0,
        )
    }
}

private fun aligned(dates: List<LocalDate>, points: List<ReportPoint>): List<Double?> {
    val valuesByDate = points.associate { it.date to it.value }
    return dates.map { valuesByDate[it] }
}

@Composable
private fun PeriodChipRow(
    selected: ReportPeriod,
    onSelect: (ReportPeriod) -> Unit,
) {
    val labels = listOf("1v", "2v", "1m", "3m", "6m", "All")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ReportPeriod.entries.forEachIndexed { index, period ->
            val isSelected = period == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    )
                    .clickable { onSelect(period) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = labels[index],
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

private val ReportOrange = Color(0xFFE85B25)
private val ReportTeal = Color(0xFF2DD9C8)
private val ReportAmber = Color(0xFFF5A62A)
private val ReportBlue = Color(0xFF2FB8F6)
private val ReportPurple = Color(0xFFB18CFF)
private val ReportMuted = Color(0xFFA5A8AE)

@Composable
private fun MarkdownText(markdown: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        markdown.lines().forEach { raw ->
            val line = raw.trimEnd()
            when {
                line.isBlank() -> Spacer(Modifier.height(2.dp))
                line.startsWith("### ") -> Text(
                    text = line.removePrefix("### "),
                    style = MaterialTheme.typography.titleMedium,
                )
                line.startsWith("## ") -> Text(
                    text = line.removePrefix("## "),
                    style = MaterialTheme.typography.titleLarge,
                )
                line.startsWith("# ") -> Text(
                    text = line.removePrefix("# "),
                    style = MaterialTheme.typography.headlineSmall,
                )
                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            text = "•",
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(
                            text = boldText(line.trimStart().drop(2)),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                else -> Text(
                    text = boldText(line),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

private fun boldText(text: String): AnnotatedString {
    val builder = AnnotatedString.Builder()
    val pattern = Regex("\\*\\*(.+?)\\*\\*")
    var cursor = 0
    pattern.findAll(text).forEach { match ->
        builder.append(text.substring(cursor, match.range.first))
        builder.pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
        builder.append(match.groupValues[1])
        builder.pop()
        cursor = match.range.last + 1
    }
    builder.append(text.substring(cursor))
    return builder.toAnnotatedString()
}
