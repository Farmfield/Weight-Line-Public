package se.farmfield.weightline.data

import se.farmfield.weightline.data.db.AppDatabase
import se.farmfield.weightline.domain.ActivityRecord
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.BodyMeasurement
import se.farmfield.weightline.domain.DailyWeight
import se.farmfield.weightline.domain.ForecastAnchor
import se.farmfield.weightline.domain.NutritionEntry
import se.farmfield.weightline.domain.WeighIn
import java.time.LocalDate
import java.time.ZoneId

/** Time-bounded recent health data used by widgets and saved forecast snapshots. */
data class RecentHealthData(
    val weights: List<WeighIn>,
    val bodies: List<BodyMeasurement>,
    val nutrition: List<NutritionEntry>,
    val activity: List<ActivityRecord>,
    val latestWeight: DailyWeight?,
)

/**
 * Loads only the recent calendar window needed for aggregation plus the single latest weigh-in
 * (which may be older than the window). This avoids reading complete history tables for the
 * widget and forecast snapshot, and shares anchor resolution with the dashboard.
 */
object RecentHealthDataLoader {
    suspend fun load(
        database: AppDatabase,
        settings: AppSettings,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
        days: Long = 45L,
    ): RecentHealthData {
        val startMs = today.minusDays(days).atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val latestEntity = if (settings.preferredWeightSource.isBlank()) {
            database.weightDao().latest()
        } else {
            database.weightDao().latestForSource(settings.preferredWeightSource)
        }
        val weightEntities = database.weightDao().between(startMs, endMs).toMutableList()
        if (latestEntity != null && weightEntities.none { it.recordId == latestEntity.recordId }) {
            weightEntities.add(latestEntity)
        }
        val weights = HealthDataMapper.weights(weightEntities, zone).filter { !it.day.isAfter(today) }
        val bodies = HealthDataMapper.bodies(database.bodyMetricDao().between(startMs, endMs), zone)
            .filter { !it.day.isAfter(today) }
        val nutrition = HealthDataMapper.nutrition(database.nutritionDao().between(startMs, endMs), zone)
            .filter { !it.day.isAfter(today) }
        val activity = HealthDataMapper.activity(database.activityDao().overlapping(startMs, endMs), zone)
            .filter { !it.day.isAfter(today) }
        return RecentHealthData(
            weights = weights,
            bodies = bodies,
            nutrition = nutrition,
            activity = activity,
            latestWeight = ForecastAnchor.latestDailyWeight(weights, settings.preferredWeightSource, today),
        )
    }
}
