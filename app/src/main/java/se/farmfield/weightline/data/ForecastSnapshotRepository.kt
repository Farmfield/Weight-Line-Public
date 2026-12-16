package se.farmfield.weightline.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import se.farmfield.weightline.data.db.AppDatabase
import se.farmfield.weightline.data.db.ForecastSnapshotEntity
import se.farmfield.weightline.data.db.ForecastSnapshotPointEntity
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.DailyAggregation
import se.farmfield.weightline.domain.ForecastModelEngine
import se.farmfield.weightline.domain.PredictionScenario
import se.farmfield.weightline.domain.WeightTrendEngine
import java.time.LocalDate

/**
 * Captures immutable daily forecasts from the data-driven models. Planned/what-if scenarios are
 * deliberately excluded. The unique (forecastDayEpoch, method) index means a later refresh on
 * the same day can never overwrite the first snapshot.
 */
class ForecastSnapshotRepository(
    private val database: AppDatabase,
) {

    suspend fun capture(
        settings: AppSettings,
        today: LocalDate,
        horizonDays: Int = 30,
    ) = withContext(Dispatchers.IO) {
        val weights = HealthDataMapper.weights(database.weightDao().all())
        val bodies = HealthDataMapper.bodies(database.bodyMetricDao().all())
        val nutrition = HealthDataMapper.nutrition(database.nutritionDao().all())
        val activity = HealthDataMapper.activity(database.activityDao().all())

        val weightSummary = WeightTrendEngine.summary(settings, weights, today)
        val currentWeight = weightSummary.currentKg ?: settings.fallbackWeightKg
        val earliest = DailyAggregation.earliestDay(weights, bodies, nutrition, activity)
        val start = (earliest ?: today).coerceAtLeast(today.minusDays(45))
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
        val planned = PredictionScenario(
            id = -1L,
            name = "Planned",
            intakeKcal = settings.intakeTargetKcal,
            walkingMinutesPerDay = 0.0,
            walkingSpeedKmh = 5.5,
            workoutKcalPerDay = 0.0,
        )
        val forecast = ForecastModelEngine.build(
            daily = daily,
            settings = settings,
            today = today,
            plannedScenario = planned,
            horizonDays = horizonDays,
        )
        val series = listOfNotNull(forecast.trend, forecast.recentDeficit)
        if (series.isEmpty()) return@withContext

        val capturedAt = System.currentTimeMillis()
        series.forEach { snapshot ->
            val header = ForecastSnapshotEntity(
                forecastDayEpoch = today.toEpochDay(),
                capturedAtMs = capturedAt,
                method = snapshot.method.name,
                startWeightKg = snapshot.startWeightKg,
                dailyDeficitKcal = snapshot.dailyDeficitKcal,
                dailyChangeKg = snapshot.dailyChangeKg,
                horizonDays = horizonDays,
                baselineExpenditureKcal = settings.baselineExpenditureKcal,
                exerciseCorrectionFactor = settings.correctionFactorClamped,
                averageIntakeKcal = forecast.recentAverageIntakeKcal,
                averageActivityKcal = forecast.recentAverageActivityKcal,
                recentDays = forecast.recentDeficitDays,
                trendLookbackDays = forecast.trendLookbackDays,
                coverageLabel = snapshot.coverage.label,
            )
            val points = snapshot.points.map {
                ForecastSnapshotPointEntity(
                    snapshotId = 0L,
                    dayEpoch = it.day.toEpochDay(),
                    weightKg = it.weightKg,
                )
            }
            database.forecastSnapshotDao().insertSnapshot(header, points)
        }
    }
}
