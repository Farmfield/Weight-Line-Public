package se.farmfield.weightline.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Grain
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import se.farmfield.weightline.domain.OperatingMode
import se.farmfield.weightline.domain.toPredictionResult
import se.farmfield.weightline.health.HealthConnectAvailability
import se.farmfield.weightline.ui.AppUiState
import se.farmfield.weightline.ui.Fmt
import se.farmfield.weightline.ui.components.CalorieRing
import se.farmfield.weightline.ui.components.ForecastMiniChart
import se.farmfield.weightline.ui.components.Dot
import se.farmfield.weightline.ui.components.DeltaBadge
import se.farmfield.weightline.ui.components.InfoNote
import se.farmfield.weightline.ui.components.InlineDivider
import se.farmfield.weightline.ui.components.MacroRing
import se.farmfield.weightline.ui.components.MetricText
import se.farmfield.weightline.ui.components.ProgressTrack
import se.farmfield.weightline.ui.components.RefreshAction
import se.farmfield.weightline.ui.components.SectionCard
import se.farmfield.weightline.ui.components.SectionLabel
import se.farmfield.weightline.ui.components.Sparkline
import se.farmfield.weightline.ui.theme.WeightlineTheme
import kotlin.math.max

@Composable
fun DashboardScreen(
    state: AppUiState,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onToday: () -> Unit,
    onRefresh: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenHealthConnect: () -> Unit,
    onOpenCalibration: () -> Unit,
    onOpenMealLog: () -> Unit,
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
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
                TodayHeader(state, onRefresh, canGoBack, canGoForward, onPreviousDay, onNextDay, onToday)
            }

            if (state.permissions.availability != HealthConnectAvailability.AVAILABLE) {
                item {
                    HealthConnectUnavailableCard(
                        updateRequired = state.permissions.availability == HealthConnectAvailability.UPDATE_REQUIRED,
                        onOpenHealthConnect = onOpenHealthConnect,
                    )
                }
            } else if (!state.permissions.allDataGranted) {
                item {
                    PermissionCard(state, onRequestPermissions, onOpenHealthConnect)
                }
            }

            if (state.refresh.failed && state.permissions.hasAnyData) {
                item {
                    InfoNote(
                        text = state.refresh.message,
                        warning = true,
                    )
                }
            }

            item {
                NutritionCard(state, onOpenMealLog)
            }

            item {
                if (state.settings.operatingMode == OperatingMode.LOSS) {
                    WeightLossCard(state)
                } else {
                    MaintenanceWeightCard(state)
                }
            }

            if (state.settings.operatingMode == OperatingMode.MAINTENANCE) {
                item { MaintenanceCard(state) }
            }

            item {
                DashboardForecastCard(state)
            }

            item {
                EnergyBreakdownCard(state, onOpenCalibration)
            }

            item {
                ActivityCard(state)
            }

            item {
                BodyCompositionCard(state)
            }

            item {
                Text(
                    text = if (state.isHistoricalDay) "Past days use your current targets and settings. Estimates only."
                        else "Estimates only. Not medical advice. Data stays local unless you generate a report.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun TodayHeader(state: AppUiState, onRefresh: () -> Unit, canGoBack: Boolean, canGoForward: Boolean,
    onPreviousDay: () -> Unit, onNextDay: () -> Unit, onToday: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
    ) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (state.isHistoricalDay) "DAY OVERVIEW" else "TODAY",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPreviousDay, enabled = canGoBack) {
                    Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous day")
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = state.isHistoricalDay, onClickLabel = "Return to today", onClick = onToday)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarMonth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = Fmt.fullDate(state.today.day).uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onNextDay, enabled = canGoForward) {
                    Icon(Icons.Outlined.ChevronRight, contentDescription = "Next day")
                }
            }
            if (state.isHistoricalDay) Text("Tap date to return to today", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(5.dp))
            Text(
                text = if (state.refresh.isRefreshing) "Updating Health Connect…" else Fmt.lastUpdated(state.refresh.lastSuccessMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(modifier = Modifier.align(Alignment.TopEnd)) {
            RefreshAction(refreshing = state.refresh.isRefreshing, onClick = onRefresh)
        }
    }
}

@Composable
private fun CaloriesBlock(state: AppUiState) {
    val colors = WeightlineTheme.colors
    val energy = state.energy
    Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Restaurant,
                    contentDescription = null,
                    tint = colors.calorie,
                    modifier = Modifier.size(25.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = Fmt.number(energy.intakeKcal),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Eaten",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            CalorieRing(
                consumed = energy.intakeKcal,
                target = state.settings.intakeTargetKcal,
                remaining = energy.remainingFoodAllowanceKcal,
                over = energy.overIntakeTarget,
                size = 148.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Outlined.LocalFireDepartment,
                    contentDescription = null,
                    tint = colors.exercise,
                    modifier = Modifier.size(25.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (energy.adjustedExerciseKcal == null) "—" else "+${Fmt.number(energy.adjustedExerciseKcal)}",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Activity",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "deficit only",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    Spacer(Modifier.height(14.dp))
    Text(
        text = "Intake goal: ${Fmt.number(state.settings.intakeTargetKcal)} kcal · fixed",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun DashboardForecastCard(state: AppUiState) {
    val colors = WeightlineTheme.colors
    val today = state.today.day
    val forecast = state.forecast
    val trend = forecast.trend
    val recent = forecast.recentDeficit
    val start = forecast.start
    val miniForecast = remember(trend) { trend?.toPredictionResult() }
    val trendLabel = trend?.coverage?.label ?: start.coverage.label
    val recentLabel = recent?.coverage?.label ?: "No complete days"

    SectionCard(
        title = "Forecast",
        subtitle = "${start.anchorLabel} ${Fmt.kg(start.anchorWeightKg)} · $trendLabel",
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 20.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Trend deficit",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    Fmt.kcal(trend?.dailyDeficitKcal),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (trend != null) colors.calorie else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    trendLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Recent deficit",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    Fmt.kcal(recent?.dailyDeficitKcal),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    recentLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "14-day weight forecast",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "Illustrative",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        ForecastMiniChart(
            forecast = miniForecast,
            today = today,
            height = 162.dp,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (start.latestWeightDate != null) {
                "Start: latest weigh-in ${Fmt.kg(start.latestWeightKg)} on ${Fmt.date(start.latestWeightDate)}"
            } else {
                "Start: manual fallback ${Fmt.kg(start.anchorWeightKg)}"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (trend == null) {
            Spacer(Modifier.height(10.dp))
            InfoNote(
                "Not enough weigh-ins for a recent trend. Log scale readings to enable the trend forecast.",
            )
        }
    }
}

@Composable
private fun NutritionCard(
    state: AppUiState,
    onOpenMealLog: () -> Unit,
) {
    val settings = state.settings
    val nutrition = state.today.nutrition
    val colors = WeightlineTheme.colors

    SectionCard(
        modifier = Modifier.clickable(onClick = onOpenMealLog),
        title = "Nutrition",
        subtitle = "Calories, macros and meals · Tap for the full Meal Log",
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 20.dp),
    ) {
        CaloriesBlock(state)

        Spacer(Modifier.height(16.dp))
        InlineDivider()
        Spacer(Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MacroRing(
                name = "Carbs",
                consumed = nutrition?.carbsG,
                target = settings.carbsTargetG,
                color = colors.carbs,
                size = 96.dp,
                icon = Icons.Outlined.Grain,
                modifier = Modifier.weight(1f),
            )
            MacroRing(
                name = "Protein",
                consumed = nutrition?.proteinG,
                target = settings.proteinTargetG,
                color = colors.protein,
                size = 96.dp,
                icon = Icons.Outlined.Eco,
                modifier = Modifier.weight(1f),
            )
            MacroRing(
                name = "Fat",
                consumed = nutrition?.fatG,
                target = settings.fatTargetG,
                color = colors.fat,
                size = 96.dp,
                icon = Icons.Outlined.LocalFireDepartment,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Fixed targets · not increased by exercise",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (nutrition == null) {
            Spacer(Modifier.height(12.dp))
            InfoNote("No nutrition records were found for this day. Targets stay fixed; intake is shown as unavailable, not zero.")
        } else if (nutrition.energyPartial || nutrition.macrosPartial) {
            Spacer(Modifier.height(12.dp))
            InfoNote("Some nutrition records for this day are missing energy or macro values. The totals shown only include available values.")
        }

        Spacer(Modifier.height(16.dp))
        InlineDivider()
        Spacer(Modifier.height(16.dp))
        SectionLabel(if (state.isHistoricalDay) "Meals" else "Today's meals")
        Spacer(Modifier.height(10.dp))
        if (state.todayMeals.isEmpty()) {
            Text(
                text = "No meals logged for this day.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.todayMeals.forEachIndexed { index, meal ->
                if (index > 0) {
                    InlineDivider(modifier = Modifier.padding(vertical = 10.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = meal.mealName?.takeIf { it.isNotBlank() } ?: "Meal",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = Fmt.kcal(meal.kcal),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = onOpenMealLog,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Outlined.Restaurant,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("Meal Log")
        }
    }
}

@Composable
private fun PermissionCard(
    state: AppUiState,
    onRequestPermissions: () -> Unit,
    onOpenHealthConnect: () -> Unit,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = Icons.Outlined.HealthAndSafety,
                contentDescription = null,
                tint = WeightlineTheme.colors.calorie,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (state.permissions.hasAnyData) "Some health data is unavailable" else "Connect Health Connect",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Read-only access to nutrition, weight, body composition and activity. " +
                        "Nothing is written to Health Connect. Data stays local unless you generate an optional ChatGPT report.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "${state.permissions.grantedData} of ${state.permissions.totalData} health data permissions granted",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onRequestPermissions,
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(if (state.permissions.hasAnyData) "Review access" else "Allow health data")
            }
            OutlinedButton(
                onClick = onOpenHealthConnect,
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Health Connect")
            }
        }
        if (!state.permissions.hasBackground && state.permissions.backgroundAvailable) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Background access is not granted. The home-screen widget can still show cached data, " +
                    "and will clearly mark it when a manual refresh cannot run.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HealthConnectUnavailableCard(
    updateRequired: Boolean,
    onOpenHealthConnect: () -> Unit,
) {
    SectionCard {
        Text(
            text = if (updateRequired) "Health Connect needs an update" else "Health Connect is not available",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Weight Line Public uses Health Connect for all health data. Install or update Health Connect, " +
                "then return here to grant read access.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = onOpenHealthConnect, shape = RoundedCornerShape(14.dp)) {
            Text("Open Health Connect")
        }
    }
}

@Composable
private fun WeightLossCard(state: AppUiState) {
    val weight = state.weight
    val settings = state.settings
    val current = weight.currentKg
    val target = weight.targetKg
    val start = weight.startKg
    val remaining = weight.remainingKg
    val lost = weight.lostKg
    val weekly = weight.weeklyRateKg
    val recent = state.daily.takeLast(30)
    val recentDays = recent.map { it.day }
    val recentWeights = recent.map { it.weight?.weightKg }

    SectionCard(title = "Weight") {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(modifier = Modifier.weight(1f)) {
                SectionLabel("Current")
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = Fmt.kgValue(current),
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "kg",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp, start = 4.dp),
                    )
                }
                Text(
                    text = when {
                        weight.usingFallback -> "Manual fallback · connect Health Connect"
                        weight.currentTime != null && state.isHistoricalDay -> "Recorded ${Fmt.fullDate(weight.currentTime.atZone(java.time.ZoneId.systemDefault()).toLocalDate())}"
                        weight.currentTime != null -> "Recorded ${Fmt.relativeTime(weight.currentTime, state.now)}"
                        else -> "No weigh-in found"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                SectionLabel("Target")
                Text(
                    text = Fmt.kg(target),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (remaining != null && remaining > 0) "${Fmt.kg(remaining)} to go" else "Target reached",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (remaining != null && remaining <= 0) WeightlineTheme.colors.positive
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        ProgressTrack(
            progress = weight.progress ?: 0f,
            height = 9.dp,
            color = WeightlineTheme.colors.calorie,
        )
        Spacer(Modifier.height(6.dp))
        Row {
            Text(
                text = if (start != null) "Start ${Fmt.kg(start)}" else "Start weight not set",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = when {
                    lost == null && weight.usingFallback -> "No measured weight"
                    lost == null -> "—"
                    lost > 0.05 -> "${Fmt.kg(lost)} lost since start"
                    lost < -0.05 -> "${Fmt.kg(kotlin.math.abs(lost))} gained since start"
                    else -> "No net change since start"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            MetricText(
                value = Fmt.kg(weight.average7Kg),
                label = "7-day average",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleLarge,
            )
            MetricText(
                value = Fmt.signedKgPerWeek(weekly),
                label = "Weekly trend",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleLarge,
                valueColor = when {
                    weekly == null -> MaterialTheme.colorScheme.onSurface
                    weekly < 0 -> WeightlineTheme.colors.calorie
                    weekly > 0 -> WeightlineTheme.colors.warning
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            MetricText(
                value = if (weight.weeklyRateSampleDays >= 4) "${weight.weeklyRateSampleDays} weigh-ins" else "—",
                label = "Trend basis",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
        }

        if (recentWeights.count { it != null } >= 2) {
            Spacer(Modifier.height(14.dp))
            SectionLabel("30-day weight")
            Spacer(Modifier.height(6.dp))
            val present = recentWeights.filterNotNull()
            val maxWeight = present.maxOrNull()
            val minWeight = present.minOrNull()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .width(46.dp)
                        .height(64.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        text = Fmt.kg(maxWeight),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = Fmt.kg(minWeight),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Sparkline(
                    values = recentWeights,
                    color = WeightlineTheme.colors.calorie,
                    height = 64.dp,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(54.dp))
                Text(
                    text = Fmt.date(recentDays.firstOrNull()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = Fmt.date(recentDays.lastOrNull()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (weight.usingFallback) {
            Spacer(Modifier.height(10.dp))
            InfoNote(
                "No weight record was found in Health Connect. The manual fallback (${Fmt.kg(settings.fallbackWeightKg)}) is shown " +
                    "and is not treated as a measured value.",
            )
        } else if ((weight.daysSinceWeighIn ?: 0) > 3) {
            Spacer(Modifier.height(10.dp))
            InfoNote(
                "The latest weigh-in is ${weight.daysSinceWeighIn} days old. Trend values may not reflect the current week.",
                warning = true,
            )
        }
    }
}

@Composable
private fun MaintenanceWeightCard(state: AppUiState) {
    val weight = state.weight
    val maintenance = state.maintenance
    SectionCard(title = "Weight") {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(modifier = Modifier.weight(1f)) {
                SectionLabel("Current")
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = Fmt.kgValue(weight.currentKg),
                        style = MaterialTheme.typography.displayMedium,
                    )
                    Text(
                        text = "kg",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp, start = 4.dp),
                    )
                }
                Text(
                    text = if (weight.usingFallback) {
                        "Manual fallback · no measured weight"
                    } else {
                        "7-day average ${Fmt.kg(maintenance.average7Kg)}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                SectionLabel("Maintenance range")
                Text(
                    text = "${Fmt.number(maintenance.lowerKg, 1)}–${Fmt.number(maintenance.upperKg, 1)} kg",
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        MaintenanceRangeBar(maintenance.position, maintenance.aboveRange, maintenance.belowRange)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            MetricText(
                value = Fmt.signedKgPerWeek(weight.weeklyRateKg),
                label = "Weekly trend",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleLarge,
            )
            MetricText(
                value = maintenance.average7Kg?.let { Fmt.kg(it) } ?: "—",
                label = "7-day average",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleLarge,
            )
            MetricText(
                value = if (maintenance.average7Kg == null) "—" else "${maintenance.sustainedOutsideDays} d",
                label = "Outside range",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleLarge,
            )
        }
        if (weight.usingFallback) {
            Spacer(Modifier.height(10.dp))
            InfoNote(
                "No weight record was found in Health Connect. The manual fallback is shown, but the range position and trend are not measured.",
            )
        } else if (maintenance.average7Kg == null) {
            Spacer(Modifier.height(10.dp))
            InfoNote("No recent weigh-ins are available for a seven-day average. The maintenance range is not being evaluated yet.")
        }
    }
}

@Composable
private fun MaintenanceRangeBar(position: Float?, above: Boolean, below: Boolean) {
    val colors = WeightlineTheme.colors
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp),
    ) {
        val marker = 14.dp
        val travel = (maxWidth - marker).coerceAtLeast(0.dp)
        val fraction = position?.coerceIn(0f, 1f)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .align(Alignment.Center),
        ) {
            drawRoundRect(
                color = colors.track,
                size = size,
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2, size.height / 2),
            )
            drawRoundRect(
                color = colors.calorieSoft,
                topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.08f, 0f),
                size = androidx.compose.ui.geometry.Size(size.width * 0.84f, size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2, size.height / 2),
            )
        }
        if (fraction != null) {
            Box(
                modifier = Modifier
                    .offset(x = travel * fraction)
                    .size(marker)
                    .clip(CircleShape)
                    .background(
                        when {
                            above || below -> colors.warning
                            else -> colors.calorie
                        }
                    )
                    .align(Alignment.CenterStart),
            )
        }
    }
    Row {
        Text(
            "Below",
            style = MaterialTheme.typography.labelSmall,
            color = if (below) WeightlineTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            "In range",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
        )
        Text(
            "Above",
            style = MaterialTheme.typography.labelSmall,
            color = if (above) WeightlineTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun MaintenanceCard(state: AppUiState) {
    val maintenance = state.maintenance
    SectionCard(
        title = "Maintenance",
        subtitle = "Seven-day trend, not individual weigh-ins",
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            MetricText(
                value = Fmt.kcal(maintenance.averageIntakeKcal),
                label = "Average intake",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
            val balance = maintenance.averageDeficitKcal
            MetricText(
                value = Fmt.kcal(balance?.let { kotlin.math.abs(it) }),
                label = when {
                    balance == null -> "Average balance"
                    balance > 0 -> "Average deficit"
                    balance < 0 -> "Average surplus"
                    else -> "Average balance"
                },
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            MetricText(
                value = Fmt.kcal(maintenance.averageExpenditureKcal),
                label = "Est. maintenance expenditure",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
            MetricText(
                value = when {
                    maintenance.trendKgPerWeek == null -> "—"
                    maintenance.trendKgPerWeek > 0 -> "Up"
                    maintenance.trendKgPerWeek < 0 -> "Down"
                    else -> "Stable"
                },
                label = "Trend direction",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
        }
        when {
            maintenance.average7Kg == null -> {
                Spacer(Modifier.height(12.dp))
                InfoNote("At least one weigh-in is needed to place the trend in the maintenance range.")
            }
            maintenance.aboveRange || maintenance.belowRange -> {
                Spacer(Modifier.height(12.dp))
                InfoNote(
                    text = "The 7-day average is ${if (maintenance.aboveRange) "above" else "below"} the " +
                        "${Fmt.number(maintenance.lowerKg, 1)}–${Fmt.number(maintenance.upperKg, 1)} kg range" +
                        (if (maintenance.sustainedOutsideDays >= 3) " for ${maintenance.sustainedOutsideDays} days." else ".") +
                        " Targets were not changed automatically.",
                    warning = true,
                )
            }
        }
    }
}

@Composable
private fun InlineStatsRow(leftLabel: String, leftValue: String, rightLabel: String, rightValue: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(leftLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(leftValue, style = MaterialTheme.typography.titleMedium)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(rightLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(rightValue, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun DeficitSplitBar(dietKcal: Double?, exerciseKcal: Double?) {
    val colors = WeightlineTheme.colors
    val diet = max(0.0, dietKcal ?: 0.0)
    val exercise = max(0.0, exerciseKcal ?: 0.0)
    val total = diet + exercise
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        drawRoundRect(
            color = colors.track,
            size = size,
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2, size.height / 2),
        )
        if (total > 0.0) {
            val gap = 2.dp.toPx()
            val dietWidth = if (exercise > 0.0) {
                (size.width - gap) * (diet / total).toFloat()
            } else {
                size.width
            }
            drawRoundRect(
                color = colors.calorie,
                size = androidx.compose.ui.geometry.Size(dietWidth.coerceAtLeast(0f), size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2, size.height / 2),
            )
            if (exercise > 0.0) {
                val exerciseWidth = (size.width - gap - dietWidth).coerceAtLeast(0f)
                drawRoundRect(
                    color = colors.exercise,
                    topLeft = androidx.compose.ui.geometry.Offset(dietWidth + gap, 0f),
                    size = androidx.compose.ui.geometry.Size(exerciseWidth, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2, size.height / 2),
                )
            }
        }
    }
}

@Composable
private fun EnergyBreakdownCard(state: AppUiState, onOpenCalibration: () -> Unit) {
    val energy = state.energy
    val colors = WeightlineTheme.colors
    val settings = state.settings
    val activity = energy.adjustedExerciseKcal
    val dietAtGoal = energy.dietaryDeficitAtTargetKcal
    val projected = energy.projectedDeficitAtIntakeGoalKcal

    SectionCard(
        title = "Energy balance",
        subtitle = "Formula estimate at the fixed intake goal",
        action = {
            TextButton(onClick = onOpenCalibration) { Text("Calibrate") }
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MetricText(
                value = Fmt.kcal(energy.baselineExpenditureKcal),
                label = "Baseline",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
            MetricText(
                value = Fmt.kcal(energy.totalEstimatedExpenditureKcal),
                label = "Formula total",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
            )
            MetricText(
                value = Fmt.kcal(projected),
                label = "Projected deficit",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
                valueColor = if (projected != null && projected >= 0) colors.calorie else MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(colors.calorie)
                    Spacer(Modifier.width(6.dp))
                    Text("Dietary", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(Fmt.kcal(dietAtGoal), style = MaterialTheme.typography.titleMedium, color = colors.calorie)
                Text("at fixed goal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(colors.exercise)
                    Spacer(Modifier.width(6.dp))
                    Text("Exercise", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(Fmt.kcal(activity), style = MaterialTheme.typography.titleMedium, color = colors.exercise)
                Text("adjusted", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text("Combined", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    Fmt.kcal(projected),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (projected != null && projected >= 0) colors.calorie else MaterialTheme.colorScheme.onSurface,
                )
                Text("at goal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (activity != null && dietAtGoal > 0.0) {
            Spacer(Modifier.height(12.dp))
            DeficitSplitBar(dietKcal = dietAtGoal, exerciseKcal = activity)
        }
        Spacer(Modifier.height(14.dp))
        InlineStatsRow(
            leftLabel = "Daily deficit (logged intake)",
            leftValue = Fmt.kcal(energy.currentEstimatedDeficitKcal),
            rightLabel = if (state.isHistoricalDay) "Day burn (est.)" else "Burned so far (est.)",
            rightValue = Fmt.kcal(energy.estimatedBurnedSoFarKcal),
        )
        Spacer(Modifier.height(6.dp))
        Row {
            Text(
                text = "HC measured total${if (state.isHistoricalDay) "" else " so far"}: ${Fmt.kcal(state.today.activity.totalBurnedKcal)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "Preferred ${Fmt.number(settings.preferredDeficitLowKcal)}–${Fmt.number(settings.preferredDeficitHighKcal)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Dietary = baseline − intake goal. Exercise = measured activity × correction. " +
                "The fixed intake goal is never increased by exercise.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (activity == null) {
            Spacer(Modifier.height(10.dp))
            InfoNote("No additional activity data is available for this day. Formula expenditure and projected deficit are left blank rather than treated as zero.")
        } else if (state.today.activity.activeKcalEstimated) {
            Spacer(Modifier.height(10.dp))
            InfoNote("Active calories were missing, so movement expenditure was estimated from steps or distance.")
        }
    }
}

@Composable
private fun ActivityCard(state: AppUiState) {
    val context = LocalContext.current
    val activity = state.today.activity
    val sourceLabel = activity.source?.let { Fmt.sourceLabel(context, it) }
    SectionCard(
        title = "Activity",
        subtitle = "Walking and workout energy counted once",
        action = {
            if (sourceLabel != null) {
                Text(
                    sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MetricText(
                value = Fmt.steps(activity.steps),
                label = "Steps",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.headlineSmall,
            )
            MetricText(
                value = Fmt.distance(activity.distanceKm),
                label = "Walking distance",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.headlineSmall,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MetricText(
                value = Fmt.duration(activity.exerciseMinutes),
                label = "Exercise duration",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.headlineSmall,
            )
            MetricText(
                value = activity.exerciseSessions.toString().takeIf { activity.exerciseMinutes != null } ?: "—",
                label = "Workout sessions",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.headlineSmall,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MetricText(
                value = Fmt.kcal(activity.activeKcal),
                label = if (activity.activeKcalEstimated) "Walking/workout calories (est.)" else "Walking/workout calories",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.headlineSmall,
                valueColor = WeightlineTheme.colors.exercise,
            )
            MetricText(
                value = Fmt.kcal(activity.totalBurnedKcal),
                label = "HC measured day total",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.headlineSmall,
            )
        }
        if (activity.steps == null && activity.activeKcal == null && activity.exerciseMinutes == null) {
            Spacer(Modifier.height(12.dp))
            InfoNote("No activity records were found for this day. Values are shown as unavailable rather than zero.")
        } else if (activity.activeKcalEstimated) {
            Spacer(Modifier.height(12.dp))
            InfoNote("No active-calorie record was found. Movement calories are estimated from steps/distance and are counted once.", warning = false)
        }
    }
}

@Composable
private fun BodyCompositionCard(state: AppUiState) {
    val context = LocalContext.current
    val body = state.body
    val colors = WeightlineTheme.colors
    SectionCard(
        title = "Body composition",
        subtitle = "Estimates · 30-day change",
    ) {
        if (body.bodyFatPct == null && body.leanMassKg == null) {
            InfoNote("No body composition records were found. Weight and energy balance are still available.")
            return@SectionCard
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BodyStat(
                label = "Body fat",
                value = body.bodyFatPct?.let { "${Fmt.number(it, 1)}%" } ?: "—",
                delta = Fmt.signedPercent(body.bodyFatDelta30, 1),
                color = colors.fat,
                modifier = Modifier.weight(1f),
            )
            BodyStat(
                label = "Fat mass",
                value = Fmt.kg(body.fatMassKg),
                delta = Fmt.signedKg(body.fatMassDelta30),
                color = colors.fat,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BodyStat(
                label = "Lean mass",
                value = Fmt.kg(body.leanMassKg),
                delta = Fmt.signedKg(body.leanMassDelta30),
                color = colors.protein,
                modifier = Modifier.weight(1f),
            )
            BodyStat(
                label = "Body weight",
                value = Fmt.kg(body.weightKg),
                delta = Fmt.signedKg(body.weightDelta30),
                color = colors.calorie,
                modifier = Modifier.weight(1f),
            )
        }
        val extra = listOfNotNull(
            body.bodyWaterKg?.let { "Body water ${Fmt.kg(it)}" },
            body.boneMassKg?.let { "Bone mass ${Fmt.kg(it)}" },
            body.source?.let { "Source: ${Fmt.sourceLabel(context, it)}" },
        )
        if (extra.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = extra.joinToString("  ·  "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(10.dp))
        InfoNote("Body composition values are estimates. Longer-term trends are more meaningful than a single reading.")
    }
}

@Composable
private fun BodyStat(
    label: String,
    value: String,
    delta: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(color, 6.dp)
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(3.dp))
        Text(value, style = MaterialTheme.typography.headlineSmall)
        DeltaBadge(text = delta, neutral = true)
    }
}
