package se.farmfield.weightline.domain

import java.time.Instant
import java.time.LocalDate

const val KCAL_PER_KG: Double = 7_700.0

enum class Sex { MALE, FEMALE, OTHER }
enum class OperatingMode { LOSS, MAINTENANCE }
enum class ThemePreference { SYSTEM, LIGHT, DARK }

/** All user-configurable values. Nothing here is written back into Health Connect. */
data class AppSettings(
    val age: Int = 55,
    val heightCm: Double = 183.0,
    val sex: Sex = Sex.MALE,
    val fallbackWeightKg: Double = 101.5,
    val targetWeightKg: Double = 88.0,
    val baselineExpenditureKcal: Double = 2_277.0,
    val intakeTargetKcal: Double = 1_800.0,
    val preferredDeficitLowKcal: Double = 500.0,
    val preferredDeficitHighKcal: Double = 700.0,
    val proteinTargetG: Double = 120.0,
    val carbsTargetG: Double = 172.5,
    val fatTargetG: Double = 70.0,
    val exerciseCorrectionFactor: Double = 1.0,
    val operatingMode: OperatingMode = OperatingMode.LOSS,
    val maintenanceLowerKg: Double = 87.0,
    val maintenanceUpperKg: Double = 90.0,
    val theme: ThemePreference = ThemePreference.DARK,
    val preferredNutritionSource: String = "",
    val preferredActivitySource: String = "",
    val preferredWeightSource: String = "",
    val trackingStartWeightKg: Double? = null,
    val trackingStartEpochDay: Long? = null,
    val lastRefreshMs: Long = 0L,
    val lastRefreshMessage: String = "",
    val lastRefreshFailed: Boolean = false,
    val initialBackfillDone: Boolean = false,
) {
    val correctionFactorClamped: Double get() = exerciseCorrectionFactor.coerceIn(0.25, 2.5)
    val macroTargetKcal: Double
        get() = proteinTargetG * 4.0 + carbsTargetG * 4.0 + fatTargetG * 9.0
}

data class WeighIn(
    val recordId: String,
    val time: Instant,
    val day: LocalDate,
    val weightKg: Double,
    val source: String,
)

enum class BodyMetricType { BODY_FAT_PCT, LEAN_MASS_KG, BODY_WATER_KG, BONE_MASS_KG }

data class BodyMeasurement(
    val recordId: String,
    val time: Instant,
    val day: LocalDate,
    val type: BodyMetricType,
    val value: Double,
    val source: String,
)

data class NutritionEntry(
    val recordId: String,
    val time: Instant,
    val day: LocalDate,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val fiberG: Double?,
    val mealName: String?,
    val mealType: Int?,
    val source: String,
)

enum class ActivityType { STEPS, DISTANCE_M, ACTIVE_KCAL, TOTAL_BURNED_KCAL, EXERCISE, BMR_KCAL }

data class ActivityRecord(
    val recordId: String,
    val type: ActivityType,
    val time: Instant,
    val endTime: Instant,
    val day: LocalDate,
    val value: Double,
    val source: String,
    val title: String? = null,
    val exerciseType: Int? = null,
)

data class BasalRateRecord(
    val recordId: String,
    val time: Instant,
    val day: LocalDate,
    val kcalPerDay: Double,
    val source: String,
)

data class DailyWeight(
    val day: LocalDate,
    val weightKg: Double,
    val source: String,
    val time: Instant,
)

data class DailyBody(
    val day: LocalDate,
    val bodyFatPct: Double?,
    val leanMassKg: Double?,
    val bodyWaterKg: Double?,
    val boneMassKg: Double?,
    val source: String?,
)

data class DailyNutrition(
    val day: LocalDate,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val entryCount: Int,
    val energyPartial: Boolean,
    val macrosPartial: Boolean,
) {
    private fun progress(actual: Double?, target: Double): Float {
        if (actual == null || target <= 0.0) return 0f
        return (actual / target).toFloat().coerceIn(0f, 1f)
    }

    fun proteinProgress(target: Double) = progress(proteinG, target)
    fun carbsProgress(target: Double) = progress(carbsG, target)
    fun fatProgress(target: Double) = progress(fatG, target)
}

data class DailyActivity(
    val day: LocalDate,
    val steps: Long? = null,
    val distanceKm: Double? = null,
    val activeKcal: Double? = null,
    val activeKcalEstimated: Boolean = false,
    val totalBurnedKcal: Double? = null,
    val exerciseMinutes: Double? = null,
    val exerciseSessions: Int = 0,
    val source: String? = null,
)

data class DailyAggregate(
    val day: LocalDate,
    val weight: DailyWeight?,
    val body: DailyBody?,
    val nutrition: DailyNutrition?,
    val activity: DailyActivity,
)

data class SourceInfo(
    val packageName: String,
    val label: String,
    val recordCount: Int,
)

data class WeightSummary(
    val currentKg: Double?,
    val currentTime: Instant?,
    val currentSource: String?,
    val usingFallback: Boolean,
    val targetKg: Double,
    val startKg: Double?,
    val startEpochDay: Long?,
    val remainingKg: Double?,
    val lostKg: Double?,
    val progress: Float?,
    val average7Kg: Double?,
    val averageSampleDays: Int,
    val weeklyRateKg: Double?,
    val weeklyRateSampleDays: Int,
    val daysSinceWeighIn: Long?,
)

data class MaintenanceStatus(
    val lowerKg: Double,
    val upperKg: Double,
    val average7Kg: Double?,
    val latestKg: Double?,
    val position: Float?,
    val aboveRange: Boolean,
    val belowRange: Boolean,
    val sustainedOutsideDays: Int,
    val trendKgPerWeek: Double?,
    val averageIntakeKcal: Double?,
    val averageDeficitKcal: Double?,
    val averageExpenditureKcal: Double?,
)
