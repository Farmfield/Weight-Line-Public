package se.farmfield.weightline.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import se.farmfield.weightline.domain.DailyAggregation
import se.farmfield.weightline.domain.DailyWeight
import se.farmfield.weightline.domain.ForecastAccuracyEngine
import se.farmfield.weightline.domain.ForecastMethod
import se.farmfield.weightline.domain.HistoryRange
import se.farmfield.weightline.domain.WeightTrendEngine
import se.farmfield.weightline.ui.AppUiState
import se.farmfield.weightline.ui.Fmt
import se.farmfield.weightline.ui.SavedForecast
import se.farmfield.weightline.ui.components.BarChart
import se.farmfield.weightline.ui.components.ChartLegend
import se.farmfield.weightline.ui.components.ChartSeries
import se.farmfield.weightline.ui.components.ChoiceRow
import se.farmfield.weightline.ui.components.DeficitWeightChart
import se.farmfield.weightline.ui.components.LineChart
import se.farmfield.weightline.ui.components.MetricText
import se.farmfield.weightline.ui.components.RefreshAction
import se.farmfield.weightline.ui.components.ScreenHeader
import se.farmfield.weightline.ui.components.SectionCard
import se.farmfield.weightline.ui.components.forecastColor
import se.farmfield.weightline.ui.theme.WeightlineTheme

private fun forecastMethodLabel(method: ForecastMethod): String = when (method) {
    ForecastMethod.HISTORICAL_TREND -> "Trend"
    ForecastMethod.RECENT_DEFICIT -> "Recent deficit"
    ForecastMethod.PLANNED -> "Planned"
}

@Composable
fun HistoryScreen(
    state: AppUiState,
    onRangeSelected: (HistoryRange) -> Unit,
    onRefresh: () -> Unit,
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val history = state.history
    val dates = remember(history) { history.map { it.day } }
    val colors = WeightlineTheme.colors

    val dailyWeights = remember(state.daily) {
        state.daily.mapNotNull { item ->
            item.weight?.let { DailyWeight(it.day, it.weightKg, it.source, it.time) }
        }
    }
    val rollingAll = remember(dailyWeights) { WeightTrendEngine.rollingAverageSeries(dailyWeights) }
    val weightByDay = remember(dailyWeights) { dailyWeights.associateBy { it.day } }
    val rollingValues = remember(history, rollingAll) { history.map { rollingAll[it.day] } }
    val actualWeights = remember(history, weightByDay) { history.map { weightByDay[it.day]?.weightKg } }
    val today = state.today.day
    val actualWeightMap = remember(weightByDay) { weightByDay.mapValues { it.value.weightKg } }
    val savedForecasts = state.savedForecasts
    val availableAges = remember(savedForecasts, today) {
        listOf(7, 14, 30).filter { age ->
            savedForecasts.any { it.forecastDay == today.minusDays(age.toLong()) }
        }
    }
    var previousEnabled by remember { mutableStateOf(false) }
    var selectedAge by remember(availableAges) {
        mutableStateOf(availableAges.firstOrNull { it == 14 } ?: availableAges.firstOrNull())
    }
    var selectedMethod by remember { mutableStateOf(ForecastMethod.HISTORICAL_TREND) }
    val ageForecasts = remember(savedForecasts, selectedAge, today) {
        selectedAge?.let { age ->
            savedForecasts.filter { it.forecastDay == today.minusDays(age.toLong()) }
        }.orEmpty()
    }
    val ageMethods = remember(ageForecasts) { ageForecasts.map { it.method }.distinct() }
    LaunchedEffect(availableAges) {
        if (availableAges.isEmpty()) previousEnabled = false
        if (selectedAge !in availableAges) {
            selectedAge = availableAges.firstOrNull { it == 14 } ?: availableAges.firstOrNull()
        }
    }
    LaunchedEffect(ageMethods) {
        if (selectedMethod !in ageMethods) {
            selectedMethod = ageMethods.firstOrNull() ?: ForecastMethod.HISTORICAL_TREND
        }
    }
    val selectedForecast: SavedForecast? = ageForecasts.firstOrNull { it.method == selectedMethod }
        ?: ageForecasts.firstOrNull()
    val energy = remember(history, state.settings) { history.map { DailyAggregation.energyForDay(it, state.settings) } }
    val intake = remember(history) { history.map { it.nutrition?.kcal } }
    val expenditure = remember(energy) { energy.map { it.totalEstimatedExpenditureKcal } }
    val deficits = remember(energy) { energy.map { it.currentEstimatedDeficitKcal } }
    val adjustedExercise = remember(energy) { energy.map { it.exerciseDeficitKcal } }
    val carbs = remember(history) { history.map { it.nutrition?.carbsG } }
    val protein = remember(history) { history.map { it.nutrition?.proteinG } }
    val fat = remember(history) { history.map { it.nutrition?.fatG } }
    val distance = remember(history) { history.map { it.activity.distanceKm } }
    val accumulated = remember(deficits) {
        var running = 0.0
        deficits.map { value ->
            if (value == null) {
                null
            } else {
                running += value
                running
            }
        }
    }
    val fatMass = remember(history) {
        history.map { item ->
            val bf = item.body?.bodyFatPct
            val weight = item.weight?.weightKg
            if (bf != null && weight != null) weight * bf / 100.0 else null
        }
    }
    val leanMass = remember(history) {
        history.map { item ->
            val weight = item.weight?.weightKg ?: return@map null
            val bf = item.body?.bodyFatPct
            item.body?.leanMassKg ?: if (bf != null) weight * (1.0 - bf / 100.0) else null
        }
    }
    val completeDays = remember(history, today) { DailyAggregation.completeEnergyDays(history, today) }
    val completeEnergy = remember(completeDays, state.settings) {
        completeDays.map { DailyAggregation.energyForDay(it, state.settings) }
    }
    val validIntakeDays = completeDays.size
    val validEnergyDays = completeDays.size
    val avgIntake = completeDays.mapNotNull { it.nutrition?.kcal }
        .takeIf { it.isNotEmpty() }?.average()
    val avgExpenditure = completeEnergy.mapNotNull { it.totalEstimatedExpenditureKcal }
        .takeIf { it.isNotEmpty() }?.average()
    val avgDeficit = completeEnergy.mapNotNull { it.currentEstimatedDeficitKcal }
        .takeIf { it.isNotEmpty() }?.average()
    val totalDeficit = completeEnergy.mapNotNull { it.currentEstimatedDeficitKcal }
        .takeIf { it.isNotEmpty() }?.sum()
    val weightChange = remember(actualWeights) {
        val present = actualWeights.filterNotNull()
        if (present.size >= 2) present.last() - present.first() else null
    }
    val periodSubtitle = if (history.isEmpty()) {
        "No data in this period"
    } else {
        "${Fmt.date(history.first().day)} – ${Fmt.date(history.last().day)}  ·  $validEnergyDays energy days"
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
                ScreenHeader(
                    title = "History",
                    subtitle = periodSubtitle,
                    actions = { RefreshAction(state.refresh.isRefreshing, onRefresh) },
                )
            }
            item {
                ChoiceRow(
                    options = HistoryRange.entries.map { it.label to (it == state.historyRange) },
                    onSelectIndex = { onRangeSelected(HistoryRange.entries[it]) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                SectionCard(title = "Period summary") {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricText(
                            value = Fmt.kcal(avgIntake),
                            label = "Avg intake",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                        MetricText(
                            value = Fmt.kcal(avgExpenditure),
                            label = "Avg expenditure",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricText(
                            value = Fmt.kcal(avgDeficit),
                            label = "Avg deficit",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                        MetricText(
                            value = Fmt.kcal(totalDeficit),
                            label = "Accumulated deficit",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                        MetricText(
                            value = Fmt.signedKg(weightChange),
                            label = "Weight change",
                            modifier = Modifier.weight(1f),
                            valueStyle = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "$validIntakeDays complete intake/activity days. Averages use only these complete days; missing values are not treated as zero.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SectionCard(
                    title = "Weight",
                    subtitle = "Daily weigh-ins and seven-day rolling average",
                ) {
                    if (availableAges.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = previousEnabled,
                                onClick = { previousEnabled = !previousEnabled },
                                label = { Text("Previous forecasts") },
                                shape = RoundedCornerShape(50),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                                ),
                            )
                            if (previousEnabled) {
                                availableAges.forEach { age ->
                                    FilterChip(
                                        selected = selectedAge == age,
                                        onClick = { selectedAge = age },
                                        label = { Text("${age}d ago") },
                                        shape = RoundedCornerShape(50),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                            selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                                        ),
                                    )
                                }
                            }
                        }
                        if (previousEnabled && ageMethods.size > 1) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ageMethods.forEach { method ->
                                    FilterChip(
                                        selected = selectedForecast?.method == method,
                                        onClick = { selectedMethod = method },
                                        label = { Text(forecastMethodLabel(method)) },
                                        shape = RoundedCornerShape(50),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = forecastColor(method).copy(alpha = 0.18f),
                                            selectedLabelColor = forecastColor(method),
                                        ),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    } else {
                        Text(
                            "Previous forecasts will appear after a few daily refreshes.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                    }

                    val previousValues = if (previousEnabled && selectedForecast != null) {
                        remember(dates, selectedForecast) {
                            dates.map { day ->
                                selectedForecast.points.firstOrNull { it.day == day }?.weightKg
                            }
                        }
                    } else {
                        null
                    }
                    ChartLegend(
                        buildList {
                            add("Actual" to MaterialTheme.colorScheme.onSurface)
                            add("7-day average" to colors.chartLineMuted)
                            if (previousValues != null && selectedForecast != null) {
                                add(
                                    "${selectedAge}d ago · ${forecastMethodLabel(selectedForecast.method)}" to
                                        forecastColor(selectedForecast.method).copy(alpha = 0.9f)
                                )
                            }
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    LineChart(
                        dates = dates,
                        series = buildList {
                            add(
                                ChartSeries(
                                    label = "Actual",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    values = actualWeights,
                                    showPoints = true,
                                )
                            )
                            add(
                                ChartSeries(
                                    label = "7-day average",
                                    color = colors.chartLineMuted,
                                    values = rollingValues,
                                    dashed = true,
                                )
                            )
                            if (previousValues != null && selectedForecast != null) {
                                add(
                                    ChartSeries(
                                        label = "Previous forecast",
                                        color = forecastColor(selectedForecast.method).copy(alpha = 0.85f),
                                        values = previousValues,
                                        dashed = true,
                                        showPoints = true,
                                        lineWidth = 1.3.dp,
                                    )
                                )
                            }
                        },
                        height = 131.dp,
                        decimals = 1,
                        connectGaps = true,
                        smooth = true,
                    )
                }
            }

            if (previousEnabled && selectedForecast != null) {
                item {
                    val accuracy = remember(selectedForecast, actualWeightMap, today) {
                        ForecastAccuracyEngine.evaluate(
                            points = selectedForecast.points,
                            actual = actualWeightMap,
                            today = today,
                        )
                    }
                    SectionCard(
                        title = "Previous forecast accuracy",
                        subtitle = "Generated ${selectedAge} days ago · ${forecastMethodLabel(selectedForecast.method)}",
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            MetricText(
                                value = Fmt.kg(accuracy.predictedTodayKg),
                                label = "Predicted today",
                                modifier = Modifier.weight(1f),
                                valueStyle = MaterialTheme.typography.titleMedium,
                                valueColor = forecastColor(selectedForecast.method),
                            )
                            MetricText(
                                value = Fmt.kg(accuracy.actualKg),
                                label = "Actual ${accuracy.actualDate?.let { Fmt.date(it) } ?: ""}".trim(),
                                modifier = Modifier.weight(1f),
                                valueStyle = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            MetricText(
                                value = Fmt.signedKg(accuracy.differenceKg),
                                label = "Predicted − actual",
                                modifier = Modifier.weight(1f),
                                valueStyle = MaterialTheme.typography.titleMedium,
                            )
                            MetricText(
                                value = Fmt.kg(accuracy.averageErrorKg),
                                label = "Avg error · ${accuracy.comparableDays} dates",
                                modifier = Modifier.weight(1f),
                                valueStyle = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Only dates after the forecast creation date with actual weigh-ins are compared; " +
                                "the anchor/creation date and missing measurements are skipped. " +
                                "The headline difference is shown only when today has a weigh-in. " +
                                "Saved forecasts are preserved exactly as calculated.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                SectionCard(
                    title = "Deficit and weight",
                    subtitle = "Estimated energy balance overlaid with measured weight · " +
                        "positive = deficit, negative = surplus",
                ) {
                    ChartLegend(
                        listOf(
                            "Daily deficit" to colors.calorie,
                            "Weight" to colors.chartLine,
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    DeficitWeightChart(
                        dates = dates,
                        deficits = deficits,
                        weights = actualWeights,
                        height = 132.dp,
                    )
                }
            }

            item {
                SectionCard(
                    title = "Intake and expenditure",
                    subtitle = "Estimated expenditure uses activity data available for each day",
                ) {
                    ChartLegend(
                        listOf(
                            "Intake" to colors.calorie,
                            "Est. expenditure" to colors.warning,
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    LineChart(
                        dates = dates,
                        series = listOf(
                            ChartSeries("Intake", colors.calorie, intake, filled = true),
                            ChartSeries("Est. expenditure", colors.warning, expenditure, dashed = true),
                        ),
                        height = 131.dp,
                        decimals = 0,
                        connectGaps = true,
                        smooth = true,
                    )
                }
            }

            item {
                SectionCard(
                    title = "Accumulated deficit",
                    subtitle = "Running total within the selected period",
                ) {
                    LineChart(
                        dates = dates,
                        series = listOf(
                            ChartSeries("Accumulated", colors.calorie, accumulated, filled = true),
                        ),
                        height = 114.dp,
                        decimals = 0,
                        connectGaps = true,
                        smooth = true,
                        emptyText = "Complete intake and activity days are needed",
                    )
                }
            }

            item {
                SectionCard(
                    title = "Macros",
                    subtitle = "Daily carbohydrate, protein and fat intake in grams",
                ) {
                    ChartLegend(
                        listOf(
                            "Carbs" to colors.carbs,
                            "Protein" to colors.protein,
                            "Fat" to colors.fat,
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    LineChart(
                        dates = dates,
                        series = listOf(
                            ChartSeries("Carbs", colors.carbs, carbs),
                            ChartSeries("Protein", colors.protein, protein),
                            ChartSeries("Fat", colors.fat, fat),
                        ),
                        height = 110.dp,
                        decimals = 0,
                        connectGaps = true,
                        smooth = true,
                        emptyText = "No nutrition records in this period",
                    )
                }
            }

            item {
                SectionCard(
                    title = "Body composition",
                    subtitle = "Estimated fat mass and lean mass",
                ) {
                    ChartLegend(
                        listOf(
                            "Fat mass" to colors.fat,
                            "Lean mass" to colors.protein,
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    LineChart(
                        dates = dates,
                        series = listOf(
                            ChartSeries("Fat mass", colors.fat, fatMass, showPoints = true),
                            ChartSeries("Lean mass", colors.protein, leanMass, dashed = true, showPoints = true),
                        ),
                        height = 120.dp,
                        decimals = 1,
                        connectGaps = true,
                        smooth = true,
                        emptyText = "No body composition records in this period",
                    )
                }
            }

            item {
                SectionCard(title = "Walking distance") {
                    BarChart(
                        dates = dates,
                        values = distance,
                        height = 102.dp,
                        color = colors.carbs,
                        decimals = 2,
                        emptyText = "No distance records in this period",
                    )
                }
            }

            item {
                SectionCard(
                    title = "Exercise expenditure",
                    subtitle = "Adjusted by the configured correction factor",
                ) {
                    BarChart(
                        dates = dates,
                        values = adjustedExercise,
                        height = 102.dp,
                        color = colors.exercise,
                        decimals = 0,
                        emptyText = "No active-calorie records in this period",
                    )
                }
            }
        }
    }
}
