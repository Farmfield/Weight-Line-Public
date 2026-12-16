package se.farmfield.weightline.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.DailyAggregate
import se.farmfield.weightline.domain.DailyAggregation
import se.farmfield.weightline.domain.ForecastMethod
import se.farmfield.weightline.domain.ForecastModelEngine
import se.farmfield.weightline.domain.ForecastSet
import se.farmfield.weightline.domain.KCAL_PER_KG
import se.farmfield.weightline.domain.PredictionPeriod
import se.farmfield.weightline.domain.PredictionScenario
import se.farmfield.weightline.ui.AppUiState
import se.farmfield.weightline.ui.Fmt
import se.farmfield.weightline.ui.components.ChoiceRow
import se.farmfield.weightline.ui.components.ForecastHistoryChart
import se.farmfield.weightline.ui.components.InfoNote
import se.farmfield.weightline.ui.components.InlineDivider
import se.farmfield.weightline.ui.components.MetricText
import se.farmfield.weightline.ui.components.ScreenHeader
import se.farmfield.weightline.ui.components.SectionCard
import se.farmfield.weightline.ui.theme.WeightlineTheme
import java.time.LocalDate

@Composable
fun PredictScreen(
    state: AppUiState,
    scenarios: List<PredictionScenario>,
    selectedScenarioId: Long?,
    period: PredictionPeriod,
    onSelectScenario: (Long) -> Unit,
    onUpdateScenario: (PredictionScenario) -> Unit,
    onAddScenario: () -> Unit,
    onRemoveScenario: (Long) -> Unit,
    onPeriodSelected: (PredictionPeriod) -> Unit,
    onEnsureScenario: () -> Unit,
    onUseRecentData: () -> Unit,
    onOpenCalibration: () -> Unit,
) {
    androidx.compose.runtime.LaunchedEffect(Unit) { onEnsureScenario() }
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val themeColors = WeightlineTheme.colors
    val scenarioColors = listOf(themeColors.calorie, themeColors.carbs, themeColors.protein, themeColors.fat)
    val today = state.today.day
    val selected = scenarios.firstOrNull { it.id == selectedScenarioId } ?: scenarios.firstOrNull()
    val horizonDays = (period.days ?: 90).coerceAtLeast(1)
    var showTrend by remember { mutableStateOf(true) }
    var showRecent by remember { mutableStateOf(true) }
    var showPlanned by remember { mutableStateOf(true) }
    val trendWindowDays = 14
    var selectedHistoryDay by remember { mutableStateOf<LocalDate?>(null) }
    val visibleMethods = buildSet {
        if (showTrend) add(ForecastMethod.HISTORICAL_TREND)
        if (showRecent) add(ForecastMethod.RECENT_DEFICIT)
        if (showPlanned) add(ForecastMethod.PLANNED)
    }
    val actual = remember(state.daily, today, horizonDays) {
        state.daily
            .filter { !it.day.isBefore(today.minusDays(horizonDays.toLong())) && !it.day.isAfter(today) }
            .mapNotNull { item -> item.weight?.let { it.day to it.weightKg } }
            .toMap()
    }
    val forecast = remember(state.daily, state.settings, today, selected, horizonDays, trendWindowDays) {
        selected?.let {
            ForecastModelEngine.build(
                daily = state.daily,
                settings = state.settings,
                today = today,
                plannedScenario = it.copy(
                    intakeKcal = it.intakeKcal.coerceIn(
                        PlannedIntakeMinKcal,
                        PlannedIntakeMaxKcal,
                    ),
                    walkingSpeedKmh = PlannedWalkingSpeedKmh,
                    walkingMinutesPerDay = it.walkingMinutesPerDay
                        .coerceIn(0.0, PlannedWalkingMaxMinutes),
                    walkingDistanceKmPerDay = it.walkingDistanceKmPerDay
                        ?.coerceIn(0.0, PlannedWalkingMaxDistanceKm),
                    workoutKcalPerDay = 0.0,
                ),
                horizonDays = horizonDays,
                trendLookbackDays = trendWindowDays,
            )
        } ?: state.forecast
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
                bottom = 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ScreenHeader(title = "Forecast")
            }

            item {
                ChoiceRow(
                    options = PredictionPeriod.entries.map { periodChartLabel(it) to (it == period) },
                    onSelectIndex = { onPeriodSelected(PredictionPeriod.entries[it]) },
                )
            }

            item {
                val historyEntries = actual.entries.sortedBy { it.key }
                val historyChange = if (historyEntries.size >= 2) {
                    historyEntries.last().value - historyEntries.first().value
                } else {
                    null
                }
                val projected = forecast.trend?.points?.lastOrNull()?.weightKg
                    ?: forecast.planned.points.lastOrNull()?.weightKg
                SectionCard(
                    title = "Weight Forecast",
                    subtitle = "${horizonDays}+${horizonDays} days · today centered · illustrative",
                    action = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (scenarios.size > 1) {
                                IconButton(onClick = { selected?.let { onRemoveScenario(it.id) } }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove scenario")
                                }
                            }
                            IconButton(onClick = onAddScenario, enabled = scenarios.size < 4) {
                                Icon(Icons.Outlined.Add, contentDescription = "Add scenario")
                            }
                        }
                    },
                ) {
                    PlannedScenarioContent(
                        scenarios = scenarios,
                        selected = selected,
                        forecast = forecast,
                        scenarioColors = scenarioColors,
                        onSelectScenario = onSelectScenario,
                        onUpdateScenario = onUpdateScenario,
                        onRemoveScenario = onRemoveScenario,
                    )
                    Spacer(Modifier.height(8.dp))
                    InlineDivider()
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        MetricText(
                            value = Fmt.signedKg(historyChange),
                            label = "History ${horizonDays}d",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                        MetricText(
                            value = Fmt.kg(forecast.start.latestWeightKg),
                            label = "Latest",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                        MetricText(
                            value = Fmt.kg(projected),
                            label = "Trend +${horizonDays}d",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                            valueColor = WeightlineTheme.colors.calorie,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ForecastToggle("Trend", Color(0xFF4A9EFF), showTrend) { showTrend = !showTrend }
                        ForecastToggle("Recent", Color(0xFF24D3C4), showRecent) { showRecent = !showRecent }
                        ForecastToggle("Planned", Color(0xFFFF9E38), showPlanned) { showPlanned = !showPlanned }
                    }
                    Spacer(Modifier.height(4.dp))
                    ForecastHistoryChart(
                        today = today,
                        actual = actual,
                        forecast = forecast,
                        horizonDays = horizonDays,
                        historyDays = horizonDays,
                        visibleMethods = visibleMethods,
                        selectedHistoryDay = selectedHistoryDay,
                        onHistoryTap = { selectedHistoryDay = it },
                        height = 180.dp,
                    )
                    selectedHistoryDay?.let { day ->
                        Spacer(Modifier.height(8.dp))
                        HistoryDayDetails(
                            day = day,
                            item = state.daily.firstOrNull { it.day == day },
                            settings = state.settings,
                            onClose = { selectedHistoryDay = null },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    ForecastFooter(onOpenCalibration = onOpenCalibration)
                }
            }

        }
    }
}

@Composable
private fun ForecastFooter(onOpenCalibration: () -> Unit) {
    var showInfo by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = onOpenCalibration,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(
                text = "Open expenditure calibration",
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier
                .width(28.dp)
                .height(28.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    androidx.compose.foundation.shape.CircleShape,
                )
                .clickable { showInfo = !showInfo },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = if (showInfo) "Hide model information" else "Show model information",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .width(16.dp)
                    .height(16.dp),
            )
        }
    }
    if (showInfo) {
        Spacer(Modifier.height(6.dp))
        InfoNote(
            text = "Three independent models are shown: the fitted scale trend, the recent complete-day " +
                "calorie deficit, and the planned intake/activity deficit. The trend follows the " +
                "selected robust 7/14/28-day scale regression and does not use calories. Recent " +
                "deficit averages up to seven complete logged intake/activity days in a 14-day " +
                "lookback. Planned deficit = baseline expenditure + planned activity - planned intake. " +
                "All convert weight change at ${Fmt.number(KCAL_PER_KG)} kcal per kg. Expenditure " +
                "calibration is separate and is not applied automatically. The shaded range is " +
                "illustrative, not a statistical confidence interval. Tap a measurement point to " +
                "inspect that day.",
            collapsible = false,
        )
    }
}

@Composable
private fun ForecastToggle(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = {
            Box(
                modifier = Modifier
                    .width(7.dp)
                    .height(7.dp)
                    .background(color, androidx.compose.foundation.shape.CircleShape),
            )
        },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = color.copy(alpha = 0.18f),
            selectedLabelColor = color,
        ),
    )
}

@Composable
private fun HistoryDayDetails(
    day: LocalDate,
    item: DailyAggregate?,
    settings: AppSettings,
    onClose: () -> Unit,
) {
    val energy = item?.let {
        DailyAggregation.energyForDay(it, settings).currentEstimatedDeficitKcal
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = Fmt.fullDate(day),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) { Text("Close") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricText(
                value = Fmt.kg(item?.weight?.weightKg),
                label = "Measured weight",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
            MetricText(
                value = Fmt.kcal(item?.nutrition?.kcal),
                label = "Intake",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricText(
                value = Fmt.kcal(energy),
                label = "Estimated deficit",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
            MetricText(
                value = Fmt.kcal(item?.activity?.activeKcal),
                label = "Activity expenditure",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricText(
                value = item?.activity?.steps?.let { Fmt.number(it.toDouble()) } ?: "—",
                label = "Steps",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
            MetricText(
                value = item?.activity?.exerciseMinutes?.let { "${Fmt.number(it)} min" } ?: "—",
                label = "Exercise",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
        }
        if (item == null) {
            Spacer(Modifier.height(6.dp))
            Text(
                "No cached record for this day.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PlannedScenarioContent(
    scenarios: List<PredictionScenario>,
    selected: PredictionScenario?,
    forecast: ForecastSet,
    scenarioColors: List<Color>,
    onSelectScenario: (Long) -> Unit,
    onUpdateScenario: (PredictionScenario) -> Unit,
    onRemoveScenario: (Long) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<PredictionScenario?>(null) }
    LaunchedEffect(selected?.id) {
        editing = false
        draft = null
    }
    val plan = selected?.let(::normalizedPlan)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        scenarios.forEachIndexed { index, scenario ->
            FilterChip(
                selected = scenario.id == selected?.id,
                onClick = { onSelectScenario(scenario.id) },
                label = { Text(scenario.name, maxLines = 1) },
                leadingIcon = {
                    Box(
                        modifier = Modifier
                            .width(7.dp)
                            .height(7.dp)
                            .background(
                                scenarioColors[index % scenarioColors.size],
                                androidx.compose.foundation.shape.CircleShape,
                            ),
                    )
                },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        }
    }
    if (selected == null || plan == null) return

    if (!editing) {
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricText(
                value = Fmt.kcal(plan.intakeKcal),
                label = "Intake",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
            MetricText(
                value = "${Fmt.number(plan.walkingDistanceKm, 2)} km",
                label = "Walking",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
            MetricText(
                value = Fmt.kcal(forecast.planned.dailyDeficitKcal),
                label = "Planned deficit",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
                valueColor = WeightlineTheme.colors.calorie,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${Fmt.number(plan.walkingMinutesPerDay)} min/day at " +
                    "${Fmt.number(PlannedWalkingSpeedKmh, 1)} km/h · " +
                    "target ${forecast.planned.targetDate?.let { Fmt.fullDate(it) } ?: "-"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    draft = plan
                    editing = true
                },
            ) {
                Text("Edit")
            }
        }
        return
    }

    val editPlan = draft ?: plan
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        CompactNameField(
            value = editPlan.name,
            onValueChange = { draft = editPlan.copy(name = it) },
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(6.dp))
        TextButton(onClick = { draft = recentHabitsPlan(editPlan, forecast) }) {
            Text("Use recent habits", style = MaterialTheme.typography.labelMedium)
        }
    }
    Spacer(Modifier.height(4.dp))

    CompactParameter(
        label = "Intake",
        value = editPlan.intakeKcal,
        range = PlannedIntakeMinKcal.toFloat()..PlannedIntakeMaxKcal.toFloat(),
        decimals = 0,
        unit = "kcal",
        onValueChange = { draft = editPlan.copy(intakeKcal = it) },
    )

    val distanceMode = editPlan.walkingDistanceKmPerDay != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = !distanceMode,
            onClick = {
                if (distanceMode) {
                    draft = editPlan.copy(walkingDistanceKmPerDay = null)
                }
            },
            label = { Text("Duration", style = MaterialTheme.typography.labelSmall) },
            shape = RoundedCornerShape(50),
        )
        FilterChip(
            selected = distanceMode,
            onClick = {
                if (!distanceMode) {
                    draft = editPlan.copy(
                        walkingDistanceKmPerDay = editPlan.walkingDistanceKm,
                        walkingMinutesPerDay = editPlan.walkingDistanceKm /
                            PlannedWalkingSpeedKmh * 60.0,
                    )
                }
            },
            label = { Text("Distance", style = MaterialTheme.typography.labelSmall) },
            shape = RoundedCornerShape(50),
        )
        Text(
            text = "${Fmt.number(editPlan.walkingDistanceKm, 2)} km/day · " +
                "${Fmt.number(PlannedWalkingSpeedKmh, 1)} km/h",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (distanceMode) {
        CompactParameter(
            label = "Walking",
            value = editPlan.walkingDistanceKm,
            range = 0f..PlannedWalkingMaxDistanceKm.toFloat(),
            decimals = 2,
            unit = "km",
            onValueChange = {
                draft = editPlan.copy(
                    walkingDistanceKmPerDay = it,
                    walkingMinutesPerDay = it / PlannedWalkingSpeedKmh * 60.0,
                )
            },
        )
    } else {
        CompactParameter(
            label = "Walking",
            value = editPlan.walkingMinutesPerDay,
            range = 0f..PlannedWalkingMaxMinutes.toFloat(),
            decimals = 0,
            unit = "min",
            onValueChange = { draft = editPlan.copy(walkingMinutesPerDay = it) },
        )
    }

    Spacer(Modifier.height(4.dp))
    Text(
        "Unsaved changes · Save to update the orange forecast.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (scenarios.size > 1) {
            TextButton(
                onClick = {
                    selected?.let { onRemoveScenario(it.id) }
                    editing = false
                    draft = null
                },
            ) {
                Text("Remove")
            }
        }
        Spacer(Modifier.weight(1f))
        TextButton(
            onClick = {
                editing = false
                draft = null
            },
        ) {
            Text("Cancel")
        }
        Spacer(Modifier.width(6.dp))
        Button(
            onClick = {
                onUpdateScenario(editPlan)
                editing = false
                draft = null
            },
        ) {
            Text("Save")
        }
    }
}

private fun normalizedPlan(plan: PredictionScenario): PredictionScenario = plan.copy(
    intakeKcal = plan.intakeKcal.coerceIn(PlannedIntakeMinKcal, PlannedIntakeMaxKcal),
    walkingSpeedKmh = PlannedWalkingSpeedKmh,
    walkingMinutesPerDay = plan.walkingMinutesPerDay.coerceIn(0.0, PlannedWalkingMaxMinutes),
    walkingDistanceKmPerDay = plan.walkingDistanceKmPerDay
        ?.coerceIn(0.0, PlannedWalkingMaxDistanceKm),
    workoutKcalPerDay = 0.0,
)

private fun recentHabitsPlan(
    base: PredictionScenario,
    forecast: ForecastSet,
): PredictionScenario {
    val recentIntake = (forecast.recentAverageIntakeKcal ?: base.intakeKcal)
        .coerceIn(PlannedIntakeMinKcal, PlannedIntakeMaxKcal)
    val recentActivity = forecast.recentAverageActivityKcal
    val weight = forecast.start.anchorWeightKg
    val distance = if (recentActivity != null && weight > 0.0) {
        (recentActivity / (weight * 0.5)).coerceIn(0.0, PlannedWalkingMaxDistanceKm)
    } else {
        base.walkingDistanceKm.coerceIn(0.0, PlannedWalkingMaxDistanceKm)
    }
    return base.copy(
        name = "Recent habits",
        intakeKcal = recentIntake,
        walkingDistanceKmPerDay = distance,
        walkingMinutesPerDay = distance / PlannedWalkingSpeedKmh * 60.0,
        walkingSpeedKmh = PlannedWalkingSpeedKmh,
        workoutKcalPerDay = 0.0,
    )
}


@Composable
private fun CompactParameter(
    label: String,
    value: Double,
    range: ClosedFloatingPointRange<Float>,
    decimals: Int,
    unit: String,
    onValueChange: (Double) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(72.dp),
        )
        Slider(
            value = value.toFloat().coerceIn(range.start, range.endInclusive),
            onValueChange = { onValueChange(it.toDouble()) },
            valueRange = range,
            modifier = Modifier
                .weight(1f)
                .height(38.dp),
        )
        Spacer(Modifier.width(6.dp))
        CompactNumberField(
            value = value,
            range = range,
            decimals = decimals,
            unit = unit,
            onValueChange = onValueChange,
        )
    }
}

@Composable
private fun CompactNumberField(
    value: Double,
    range: ClosedFloatingPointRange<Float>,
    decimals: Int,
    unit: String,
    onValueChange: (Double) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(formatInputValue(value, decimals)) }
    LaunchedEffect(value, focused) {
        if (!focused) text = formatInputValue(value, decimals)
    }
    Row(
        modifier = Modifier
            .width(96.dp)
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = text,
            onValueChange = { raw ->
                val filtered = raw.filter { it.isDigit() || it == '.' }.take(7)
                text = filtered
                filtered.toDoubleOrNull()?.let {
                    onValueChange(it.coerceIn(range.start.toDouble(), range.endInclusive.toDouble()))
                }
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.End,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (decimals == 0) KeyboardType.Number else KeyboardType.Decimal,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused },
        )
        if (unit.isNotEmpty()) {
            Spacer(Modifier.width(3.dp))
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CompactNameField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = value,
        onValueChange = { onValueChange(it.take(28)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp),
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (value.isEmpty()) {
                    Text(
                        "Scenario name",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(modifier = Modifier.weight(1f)) { inner() }
            }
        },
    )
}

private const val PlannedWalkingSpeedKmh = 5.5
private const val PlannedWalkingMaxMinutes = 150.0
private const val PlannedWalkingMaxDistanceKm = 13.75
private const val PlannedIntakeMinKcal = 800.0
private const val PlannedIntakeMaxKcal = 2_500.0

private fun formatInputValue(value: Double, decimals: Int): String =
    Fmt.number(value, decimals).replace(",", "")

private fun periodChartLabel(period: PredictionPeriod): String = when (period) {
    PredictionPeriod.D7 -> "7+7"
    PredictionPeriod.D14 -> "14+14"
    PredictionPeriod.D30 -> "30+30"
    PredictionPeriod.D90 -> "90+90"
    PredictionPeriod.UNTIL_TARGET -> "Target"
}

