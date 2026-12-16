package se.farmfield.weightline.ui

import se.farmfield.weightline.domain.EnergyBalanceEngine
import se.farmfield.weightline.domain.EnergyInput
import java.time.LocalDate
import java.time.ZoneId

internal fun shiftDashboardDay(day: LocalDate, offset: Long, first: LocalDate, today: LocalDate): LocalDate =
    day.plusDays(offset).coerceIn(minOf(first, today), today)

/** Past-day readings and trends are recalculated with no later records. Current settings still apply. */
internal fun historicalDashboard(live: AppUiState, health: CalculatedHealth, zone: ZoneId): AppUiState = live.copy(
    today = health.today,
    todayMeals = health.meals,
    daily = health.daily,
    history = health.daily,
    weight = health.weight,
    maintenance = health.maintenance,
    body = health.body,
    forecast = health.forecast,
    latestBmr = health.latestBmr,
    savedForecasts = live.savedForecasts.filter { it.forecastDay <= health.today.day },
    energy = EnergyBalanceEngine.calculate(EnergyInput(
        baselineExpenditureKcal = live.settings.baselineExpenditureKcal,
        intakeTargetKcal = live.settings.intakeTargetKcal,
        intakeKcal = health.today.nutrition?.kcal,
        additionalExerciseKcal = health.today.activity.activeKcal,
        correctionFactor = live.settings.correctionFactorClamped,
        elapsedDayFraction = 1.0,
    )),
    now = health.today.day.plusDays(1).atStartOfDay(zone).toInstant().minusNanos(1),
    isHistoricalDay = true,
)
