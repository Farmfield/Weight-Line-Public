package se.farmfield.weightline.ui

import se.farmfield.weightline.data.HealthDataMapper
import se.farmfield.weightline.data.db.ActivityEntity
import se.farmfield.weightline.data.db.BodyMetricEntity
import se.farmfield.weightline.data.db.BasalRateEntity
import se.farmfield.weightline.data.db.NutritionEntity
import se.farmfield.weightline.data.db.WeightEntity
import se.farmfield.weightline.domain.ActivityRecord
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.BasalRateRecord
import se.farmfield.weightline.domain.BodyMeasurement
import se.farmfield.weightline.domain.DailyActivity
import se.farmfield.weightline.domain.DailyAggregate
import se.farmfield.weightline.domain.DailyAggregation
import se.farmfield.weightline.domain.ForecastAnchor
import se.farmfield.weightline.domain.ForecastModelEngine
import se.farmfield.weightline.domain.MaintenanceEngine
import se.farmfield.weightline.domain.NutritionEntry
import se.farmfield.weightline.domain.PredictionScenario
import se.farmfield.weightline.domain.SourceInfo
import se.farmfield.weightline.domain.WeighIn
import se.farmfield.weightline.domain.WeightTrendEngine
import java.time.LocalDate
import java.time.ZoneId

internal data class RawData(
    val weights: List<WeightEntity>,
    val bodies: List<BodyMetricEntity>,
    val nutrition: List<NutritionEntity>,
    val activity: List<ActivityEntity>,
    val bmr: List<BasalRateEntity>,
)

internal data class CalculatedHealth(
    val daily: List<DailyAggregate>,
    val today: DailyAggregate,
    val meals: List<NutritionEntry>,
    val weight: se.farmfield.weightline.domain.WeightSummary,
    val maintenance: se.farmfield.weightline.domain.MaintenanceStatus,
    val body: BodySummary,
    val forecast: se.farmfield.weightline.domain.ForecastSet,
    val latestBmr: BasalRateRecord?,
    val sources: SourceLists,
    val earliest: LocalDate?,
)

internal fun calculateHealth(
    settings: AppSettings, raw: RawData, today: LocalDate, zone: ZoneId,
    sourceLabel: (String) -> String = { it },
): CalculatedHealth {
    val weights = HealthDataMapper.weights(raw.weights, zone).filter { it.day <= today }
    val bodies = HealthDataMapper.bodies(raw.bodies, zone).filter { it.day <= today }
    val nutrition = HealthDataMapper.nutrition(raw.nutrition, zone).filter { it.day <= today }
    val activity = HealthDataMapper.activity(raw.activity, zone).filter { it.day <= today }
    val bmr = HealthDataMapper.bmr(raw.bmr, zone).filter { it.day <= today }

    val weightSummary = WeightTrendEngine.summary(settings, weights, today)
    val earliest = DailyAggregation.earliestDay(weights, bodies, nutrition, activity)
    val fullStart = (earliest ?: today).coerceAtLeast(today.minusDays(1_095))
    val currentWeightEstimate = weightSummary.currentKg ?: settings.fallbackWeightKg
    val fullDaily = DailyAggregation.build(
        startDay = fullStart,
        endDay = today,
        weights = weights,
        bodies = bodies,
        nutrition = nutrition,
        activity = activity,
        settings = settings,
        currentWeightForEstimateKg = currentWeightEstimate,
    )
    val todayItem = fullDaily.lastOrNull { it.day == today }
        ?: DailyAggregate(today, null, null, null, DailyActivity(today))

    val maintenance = MaintenanceEngine.analyse(fullDaily, settings, today)
    val sources = sourceLists(raw, weights, bodies, nutrition, activity, sourceLabel)
    val body = buildBodySummary(
        currentWeightKg = weightSummary.currentKg,
        bodies = bodies,
        daily = fullDaily,
        today = today,
        preferredWeightSource = settings.preferredWeightSource,
    )
    val defaultPlan = PredictionScenario(
        id = -1L,
        name = "Planned",
        intakeKcal = settings.intakeTargetKcal,
        walkingMinutesPerDay = 0.0,
        walkingSpeedKmh = 5.5,
        workoutKcalPerDay = 0.0,
    )
    val forecastAnchor = ForecastAnchor.latestDailyWeight(weights, settings.preferredWeightSource, today)
    val forecast = ForecastModelEngine.build(
        daily = fullDaily,
        settings = settings,
        today = today,
        plannedScenario = defaultPlan,
        horizonDays = 14,
        latestWeight = forecastAnchor,
    )
    val latestBmr = bmr.maxByOrNull { it.time }

    val todayMeals = run {
        val raw = nutrition.filter { it.day == today }
        val selected = if (settings.preferredNutritionSource.isNotBlank()) {
            raw.filter { it.source == settings.preferredNutritionSource }
        } else {
            DailyAggregation.dedupeNutrition(raw)
        }
        selected.sortedBy { it.time }
    }

    return CalculatedHealth(fullDaily, todayItem, todayMeals, weightSummary, maintenance,
        body, forecast, latestBmr, sources, earliest)
}

private fun sourceLists(
    raw: RawData,
    weights: List<WeighIn>,
    bodies: List<BodyMeasurement>,
    nutrition: List<NutritionEntry>,
    activity: List<ActivityRecord>,
    sourceLabel: (String) -> String,
): SourceLists {
    fun infos(counts: Map<String, Int>): List<SourceInfo> = counts.entries
        .filter { it.key.isNotBlank() }
        .sortedByDescending { it.value }
        .map { SourceInfo(it.key, sourceLabel(it.key), it.value) }

    val nutritionSources = nutrition.groupingBy { it.source }.eachCount()
    val activitySources = activity.groupingBy { it.source }.eachCount()
    val weightSources = (raw.weights.groupingBy { it.source }.eachCount().toMutableMap()).apply {
        raw.bodies.groupingBy { it.source }.eachCount().forEach { (source, count) ->
            merge(source, count, Int::plus)
        }
    }
    return SourceLists(
        nutrition = infos(nutritionSources),
        activity = infos(activitySources),
        weight = infos(weightSources),
    )
}
