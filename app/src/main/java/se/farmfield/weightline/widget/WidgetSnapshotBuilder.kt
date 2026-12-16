package se.farmfield.weightline.widget

import android.content.Context
import se.farmfield.weightline.data.RecentHealthDataLoader
import se.farmfield.weightline.WeightlineApplication
import se.farmfield.weightline.domain.DailyActivity
import se.farmfield.weightline.domain.DailyAggregate
import se.farmfield.weightline.domain.DailyAggregation
import se.farmfield.weightline.domain.CalendarTime
import se.farmfield.weightline.domain.EnergyBalanceEngine
import se.farmfield.weightline.domain.EnergyInput
import se.farmfield.weightline.domain.ForecastModelEngine
import se.farmfield.weightline.domain.PredictionScenario
import se.farmfield.weightline.domain.toPredictionResult
import se.farmfield.weightline.domain.WeightTrendEngine
import se.farmfield.weightline.health.HealthConnectAccess
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId

object WidgetSnapshotBuilder {

    suspend fun build(context: Context): WidgetSnapshot {
        val app = context.applicationContext as WeightlineApplication
        val container = app.container
        val settings = container.settingsRepository.current()
        val database = container.database
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val today = now.atZone(zone).toLocalDate()

        val recent = RecentHealthDataLoader.load(
            database = database,
            settings = settings,
            today = today,
            zone = zone,
            days = 45L,
        )
        val weights = recent.weights
        val bodies = recent.bodies
        val nutrition = recent.nutrition
        val activity = recent.activity

        val weightSummary = WeightTrendEngine.summary(settings, weights, today)
        val currentWeight = recent.latestWeight?.weightKg ?: weightSummary.currentKg ?: settings.fallbackWeightKg
        val earliest = DailyAggregation.earliestDay(weights, bodies, nutrition, activity)
        val start = (earliest ?: today.minusDays(45)).coerceAtLeast(today.minusDays(45))
        val daily = DailyAggregation.build(
            startDay = start,
            endDay = today,
            weights = weights,
            bodies = bodies,
            nutrition = nutrition,
            activity = activity,
            settings = settings,
            currentWeightForEstimateKg = currentWeight,
        )
        val todayItem = daily.lastOrNull { it.day == today }
            ?: DailyAggregate(today, null, null, null, DailyActivity(today))
        val elapsed = CalendarTime.elapsedDayFraction(now, zone)
        val energy = EnergyBalanceEngine.calculate(
            EnergyInput(
                baselineExpenditureKcal = settings.baselineExpenditureKcal,
                intakeTargetKcal = settings.intakeTargetKcal,
                intakeKcal = todayItem.nutrition?.kcal,
                additionalExerciseKcal = todayItem.activity.activeKcal,
                correctionFactor = settings.correctionFactorClamped,
                elapsedDayFraction = elapsed,
            )
        )

        // Use the same trend forecast engine as the dashboard so both surfaces agree.
        val plannedForWidget = PredictionScenario(
            id = -1L,
            name = "Planned",
            intakeKcal = settings.intakeTargetKcal,
            walkingMinutesPerDay = 0.0,
            walkingSpeedKmh = 5.5,
            workoutKcalPerDay = 0.0,
        )
        val forecastSet = ForecastModelEngine.build(
            daily = daily,
            settings = settings,
            today = today,
            plannedScenario = plannedForWidget,
            horizonDays = 14,
            latestWeight = recent.latestWeight,
        )
        val trend = forecastSet.trend
        val forecast = trend?.toPredictionResult()
        val forecastScenario = forecast?.scenario ?: plannedForWidget
        val forecastHistory = daily
            .filter { it.day >= today.minusDays(7) && it.day <= today }
            .mapNotNull { item -> item.weight?.let { it.day to it.weightKg } }
            .toMap()

        return WidgetSnapshot(
            currentWeightKg = weightSummary.currentKg,
            usingFallback = weightSummary.usingFallback,
            targetWeightKg = settings.targetWeightKg,
            operatingMode = settings.operatingMode,
            maintenanceLowerKg = settings.maintenanceLowerKg,
            maintenanceUpperKg = settings.maintenanceUpperKg,
            consumedKcal = energy.intakeKcal,
            intakeTargetKcal = energy.intakeTargetKcal,
            remainingKcal = energy.remainingFoodAllowanceKcal,
            projectedDeficitKcal = energy.projectedDeficitAtIntakeGoalKcal,
            dietaryDeficitAtGoalKcal = energy.dietaryDeficitAtTargetKcal,
            exerciseKcal = energy.adjustedExerciseKcal,
            protein = WidgetMacro(todayItem.nutrition?.proteinG, settings.proteinTargetG),
            carbs = WidgetMacro(todayItem.nutrition?.carbsG, settings.carbsTargetG),
            fat = WidgetMacro(todayItem.nutrition?.fatG, settings.fatTargetG),
            lastSuccessMs = settings.lastRefreshMs,
            lastMessage = settings.lastRefreshMessage,
            lastRefreshFailed = settings.lastRefreshFailed,
            hasWeightData = weightSummary.currentKg != null && !weightSummary.usingFallback,
            hasNutritionData = todayItem.nutrition != null,
            hasActivityData = todayItem.activity.activeKcal != null,
            hasBackgroundPermission = HealthConnectAccess.hasBackground(context),
            today = today,
            forecastHistory = forecastHistory,
            forecast = forecast,
            forecastActivityKcal = forecastScenario.workoutKcalPerDay,
        )
    }
}
