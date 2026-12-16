package se.farmfield.weightline.data

import se.farmfield.weightline.data.db.WeightEntity
import se.farmfield.weightline.data.db.BodyMetricEntity
import se.farmfield.weightline.data.db.NutritionEntity
import se.farmfield.weightline.data.db.ActivityEntity
import se.farmfield.weightline.data.db.BasalRateEntity
import se.farmfield.weightline.domain.WeighIn
import se.farmfield.weightline.domain.BodyMeasurement
import se.farmfield.weightline.domain.BodyMetricType
import se.farmfield.weightline.domain.NutritionEntry
import se.farmfield.weightline.domain.ActivityRecord
import se.farmfield.weightline.domain.ActivityType
import se.farmfield.weightline.domain.BasalRateRecord
import java.time.Instant
import java.time.ZoneId

/** Interpret cached timestamps in the current zone, rather than a zone saved on import. */
object HealthDataMapper {
    fun weights(rows: List<WeightEntity>, zone: ZoneId = ZoneId.systemDefault()): List<WeighIn> = rows.mapNotNull { entity ->
        runCatching {
            WeighIn(
                recordId = entity.recordId,
                time = Instant.ofEpochMilli(entity.timeMs),
                day = Instant.ofEpochMilli(entity.timeMs).atZone(zone).toLocalDate(),
                weightKg = entity.weightKg,
                source = entity.source,
            )
        }.getOrNull()
    }

    fun bodies(rows: List<BodyMetricEntity>, zone: ZoneId = ZoneId.systemDefault()): List<BodyMeasurement> = rows.mapNotNull { entity ->
        runCatching {
            BodyMeasurement(
                recordId = entity.recordId,
                time = Instant.ofEpochMilli(entity.timeMs),
                day = Instant.ofEpochMilli(entity.timeMs).atZone(zone).toLocalDate(),
                type = BodyMetricType.valueOf(entity.type),
                value = entity.value,
                source = entity.source,
            )
        }.getOrNull()
    }

    fun nutrition(rows: List<NutritionEntity>, zone: ZoneId = ZoneId.systemDefault()): List<NutritionEntry> = rows.mapNotNull { entity ->
        runCatching {
            NutritionEntry(
                recordId = entity.recordId,
                time = Instant.ofEpochMilli(entity.timeMs),
                day = Instant.ofEpochMilli(entity.timeMs).atZone(zone).toLocalDate(),
                kcal = entity.kcal,
                proteinG = entity.proteinG,
                carbsG = entity.carbsG,
                fatG = entity.fatG,
                fiberG = entity.fiberG,
                mealName = entity.mealName,
                mealType = entity.mealType,
                source = entity.source,
            )
        }.getOrNull()
    }

    fun activity(rows: List<ActivityEntity>, zone: ZoneId = ZoneId.systemDefault()): List<ActivityRecord> = rows.mapNotNull { entity ->
        runCatching {
            ActivityRecord(
                recordId = entity.recordId,
                type = ActivityType.valueOf(entity.type),
                time = Instant.ofEpochMilli(entity.timeMs),
                endTime = Instant.ofEpochMilli(entity.endTimeMs),
                day = Instant.ofEpochMilli(entity.timeMs).atZone(zone).toLocalDate(),
                value = entity.value,
                source = entity.source,
                title = entity.title,
                exerciseType = entity.exerciseType,
            )
        }.getOrNull()
    }

    fun bmr(rows: List<BasalRateEntity>, zone: ZoneId = ZoneId.systemDefault()): List<BasalRateRecord> = rows.mapNotNull { entity ->
        runCatching {
            BasalRateRecord(
                recordId = entity.recordId,
                time = Instant.ofEpochMilli(entity.timeMs),
                day = Instant.ofEpochMilli(entity.timeMs).atZone(zone).toLocalDate(),
                kcalPerDay = entity.kcalPerDay,
                source = entity.source,
            )
        }.getOrNull()
    }

}
