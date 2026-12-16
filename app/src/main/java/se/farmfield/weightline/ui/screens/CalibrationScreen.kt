package se.farmfield.weightline.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import se.farmfield.weightline.domain.CalibrationEngine
import se.farmfield.weightline.domain.CalibrationReliability
import se.farmfield.weightline.domain.DailyWeight
import se.farmfield.weightline.domain.WeightTrendEngine
import se.farmfield.weightline.ui.AppUiState
import se.farmfield.weightline.ui.Fmt
import se.farmfield.weightline.ui.components.BarChart
import se.farmfield.weightline.ui.components.ChartLegend
import se.farmfield.weightline.ui.components.ChartSeries
import se.farmfield.weightline.ui.components.ChoiceRow
import se.farmfield.weightline.ui.components.InfoNote
import se.farmfield.weightline.ui.components.LineChart
import se.farmfield.weightline.ui.components.MetricText
import se.farmfield.weightline.ui.components.SectionCard
import se.farmfield.weightline.ui.components.SectionLabel
import se.farmfield.weightline.ui.theme.WeightlineTheme
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun CalibrationScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val today = LocalDate.now()
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val earliest = state.daily.firstOrNull()?.day
    val allDays = if (earliest != null) {
        (ChronoUnit.DAYS.between(earliest, today) + 1).toInt().coerceAtLeast(7)
    } else {
        28
    }
    var selectedDays by rememberSaveable { mutableIntStateOf(28) }
    val effectiveDays = if (selectedDays == 0) allDays else selectedDays
    val result = remember(state.daily, state.settings, effectiveDays, today) {
        CalibrationEngine.calibrate(state.daily, state.settings, effectiveDays, today)
    }
    val start = today.minusDays((effectiveDays - 1).toLong())
    val window = remember(state.daily, start, today) {
        state.daily.filter { !it.day.isBefore(start) && !it.day.isAfter(today) }
    }
    val dates = remember(window) { window.map { it.day } }
    val dailyWeights = remember(window) {
        window.mapNotNull { item ->
            item.weight?.let { DailyWeight(it.day, it.weightKg, it.source, it.time) }
        }
    }
    val smoothed = remember(dailyWeights) { WeightTrendEngine.rollingAverageSeries(dailyWeights) }
    val actual = remember(dailyWeights) { dailyWeights.associate { it.day to it.weightKg } }
    val deficits = remember(window, state.settings) {
        window.map { se.farmfield.weightline.domain.DailyAggregation.energyForDay(it, state.settings).currentEstimatedDeficitKcal }
    }
    val colors = WeightlineTheme.colors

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
                top = topInset + 4.dp,
                bottom = bottomInset + 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 56.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "CALIBRATION",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            letterSpacing = 2.sp,
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            "Compare estimated energy balance with observed weight",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                    IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            }

            item {
                ChoiceRow(
                    options = listOf(
                        "28 days" to (selectedDays == 28),
                        "56 days" to (selectedDays == 56),
                        "90 days" to (selectedDays == 90),
                        "180 days" to (selectedDays == 180),
                        "All" to (selectedDays == 0),
                    ),
                    onSelectIndex = { index ->
                        selectedDays = listOf(28, 56, 90, 180, 0)[index]
                    },
                )
            }

            item {
                InfoNote(
                    text = result.note,
                    warning = result.reliability == CalibrationReliability.INSUFFICIENT ||
                        result.reliability == CalibrationReliability.SHORT ||
                        result.reliability == CalibrationReliability.LOW,
                )
            }

            item {
                SectionCard(title = "Reliability") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("Rating")
                        Spacer(Modifier.padding(horizontal = 5.dp))
                        Text(
                            result.reliability.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = when (result.reliability) {
                                CalibrationReliability.REASONABLE -> colors.positive
                                CalibrationReliability.INSUFFICIENT -> MaterialTheme.colorScheme.error
                                else -> colors.warning
                            },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row {
                        MetricText(
                            value = "${result.weightDays}",
                            label = "Weigh-in days",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                        MetricText(
                            value = "${result.intakeDays}",
                            label = "Intake days",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                        MetricText(
                            value = "${result.energyDays}",
                            label = "Complete energy days",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }

            item {
                SectionCard(title = "Observed vs estimated") {
                    Row {
                        MetricText(
                            value = Fmt.kcal(result.averageIntakeKcal),
                            label = "Average intake",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                        MetricText(
                            value = Fmt.kcal(result.averageExpenditureKcal),
                            label = "Average est. expenditure",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row {
                        MetricText(
                            value = Fmt.kcal(result.averageDeficitKcal),
                            label = "Average est. deficit",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                        MetricText(
                            value = Fmt.kcal(result.effectiveExpenditureKcal),
                            label = "Effective expenditure",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                            valueColor = colors.calorie,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row {
                        MetricText(
                            value = Fmt.signedKg(result.observedWeightChangeKg),
                            label = "Observed weight change",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                        MetricText(
                            value = Fmt.signedKg(result.predictedWeightChangeKg),
                            label = "Predicted weight change",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                        MetricText(
                            value = Fmt.signedKg(result.differenceKg),
                            label = "Observed minus predicted",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }

            item {
                SectionCard(
                    title = "Weight trend used for calibration",
                    subtitle = "Seven-day smoothed weights reduce single-reading noise",
                ) {
                    ChartLegend(
                        listOf(
                            "Actual" to MaterialTheme.colorScheme.onSurface,
                            "Smoothed" to colors.chartLineMuted,
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    LineChart(
                        dates = dates,
                        series = listOf(
                            ChartSeries("Actual", MaterialTheme.colorScheme.onSurface, window.map { it.weight?.weightKg }, showPoints = true),
                            ChartSeries("Smoothed", colors.chartLineMuted, window.map { item -> smoothed[item.day] }, dashed = true),
                        ),
                        height = 210.dp,
                        decimals = 1,
                        emptyText = "Not enough weigh-ins in this period",
                    )
                }
            }

            item {
                SectionCard(
                    title = "Daily estimated deficit",
                    subtitle = "Days without complete intake and activity data are left blank",
                ) {
                    BarChart(
                        dates = dates,
                        values = deficits,
                        height = 170.dp,
                        color = colors.calorie,
                        negativeColor = colors.warning,
                        decimals = 0,
                    )
                }
            }

            item {
                SectionCard(title = "Potential adjustments", subtitle = "Suggestions only — nothing is applied automatically") {
                    if (result.suggestedBaselineKcal != null) {
                        val delta = result.suggestedBaselineKcal - state.settings.baselineExpenditureKcal
                        Text(
                            text = "If the entire difference were attributed to baseline expenditure, a fitted baseline of " +
                                "${Fmt.kcal(result.suggestedBaselineKcal)} (${Fmt.signedKcal(delta)}) would match the observed trend.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        Text(
                            text = "A baseline suggestion needs more weigh-ins and complete energy days.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    if (result.suggestedCorrectionFactor != null) {
                        Text(
                            text = "If the entire difference were attributed to exercise, the correction factor would be about " +
                                "${Fmt.number(result.suggestedCorrectionFactor * 100.0)}%.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        Text(
                            text = "An exercise correction suggestion needs enough measured activity in the period.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    InfoNote(
                        text = "Calibration cannot determine whether the difference comes from food logging, baseline expenditure, activity data, or normal body-composition change. Do not apply an adjustment based on a short or incomplete period.",
                        warning = result.reliability != CalibrationReliability.REASONABLE,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.fillMaxWidth(),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    ) {
                        Text("Open settings to adjust manually")
                    }
                }
            }

            item {
                Text(
                    text = "Effective expenditure = average intake − (weight trend change in kg × 7,700 / days). " +
                        "Weight loss is a negative trend change.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}
