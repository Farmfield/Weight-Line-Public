package se.farmfield.weightline.domain

import java.time.LocalDate
import kotlin.math.max
import kotlin.math.sqrt

enum class PredictionPeriod(val label: String, val days: Int?) {
    D7("7 days", 7),
    D14("14 days", 14),
    D30("30 days", 30),
    D90("90 days", 90),
    UNTIL_TARGET("Until target", null),
}

data class PredictionScenario(
    val id: Long,
    val name: String,
    val intakeKcal: Double,
    val walkingMinutesPerDay: Double,
    val walkingSpeedKmh: Double,
    val walkingDistanceKmPerDay: Double? = null,
    val workoutKcalPerDay: Double = 0.0,
) {
    val walkingDistanceKm: Double
        get() = walkingDistanceKmPerDay ?: (walkingSpeedKmh * walkingMinutesPerDay / 60.0)
}

data class PredictionPoint(
    val day: LocalDate,
    val weightKg: Double,
    val lowerKg: Double,
    val upperKg: Double,
)

data class PredictionResult(
    val scenario: PredictionScenario,
    val points: List<PredictionPoint>,
    val targetDate: LocalDate?,
    val dailyDeficitAtStartKcal: Double,
    val walkingKcalAtStart: Double,
    val startWeightKg: Double,
    val endWeightKg: Double,
    val totalChangeKg: Double,
)

object PredictionEngine {

    private const val MAX_SIMULATION_DAYS = 730

    fun predict(
        startWeightKg: Double,
        startDate: LocalDate,
        settings: AppSettings,
        scenario: PredictionScenario,
        period: PredictionPeriod,
        historicalNoiseKg: Double? = null,
        deficitOffsetKcal: Double = 0.0,
    ): PredictionResult {
        val calibrationOffset = deficitOffsetKcal.coerceIn(-500.0, 500.0)
        val baseline = settings.baselineExpenditureKcal.coerceAtLeast(0.0)
        val factor = settings.correctionFactorClamped
        val intake = scenario.intakeKcal.coerceAtLeast(0.0)
        var weight = startWeightKg
        val points = mutableListOf<PredictionPoint>()
        var targetDate: LocalDate? = null
        var walkingAtStart = 0.0
        var deficitAtStart = 0.0

        val desiredDays = period.days ?: MAX_SIMULATION_DAYS
        for (offset in 0..desiredDays) {
            val day = startDate.plusDays(offset.toLong())
            val walkingDistance = if (scenario.walkingDistanceKmPerDay != null) {
                scenario.walkingDistanceKmPerDay
            } else {
                scenario.walkingSpeedKmh.coerceAtLeast(0.0) *
                    scenario.walkingMinutesPerDay.coerceAtLeast(0.0) / 60.0
            }
            val walkingKcal = max(0.0, weight * walkingDistance.coerceAtLeast(0.0) * 0.5)
            val adjustedExercise = (walkingKcal + scenario.workoutKcalPerDay.coerceAtLeast(0.0)) * factor
            val dailyDeficit = baseline + adjustedExercise - intake + calibrationOffset
            if (offset == 0) {
                walkingAtStart = walkingKcal
                deficitAtStart = dailyDeficit
            }
            val weightChange = -dailyDeficit / KCAL_PER_KG
            val uncertainty = uncertaintyKg(offset, historicalNoiseKg)
            points += PredictionPoint(
                day = day,
                weightKg = weight,
                lowerKg = max(0.0, weight - uncertainty),
                upperKg = weight + uncertainty,
            )
            if (targetDate == null && weight <= settings.targetWeightKg && settings.operatingMode == OperatingMode.LOSS) {
                targetDate = day
                if (period == PredictionPeriod.UNTIL_TARGET) break
            }
            weight = max(0.0, weight + weightChange)
            if (period == PredictionPeriod.UNTIL_TARGET && targetDate != null) break
        }

        // A short display period should not hide the projected target date. Keep simulating
        // without adding chart points so the summary can still show when the target is reached.
        if (targetDate == null && settings.operatingMode == OperatingMode.LOSS && period != PredictionPeriod.UNTIL_TARGET) {
            var extraWeight = weight
            var extraOffset = desiredDays + 1
            while (extraOffset <= MAX_SIMULATION_DAYS) {
                if (extraWeight <= settings.targetWeightKg) {
                    targetDate = startDate.plusDays(extraOffset.toLong())
                    break
                }
                val distance = if (scenario.walkingDistanceKmPerDay != null) {
                    scenario.walkingDistanceKmPerDay
                } else {
                    scenario.walkingSpeedKmh.coerceAtLeast(0.0) *
                        scenario.walkingMinutesPerDay.coerceAtLeast(0.0) / 60.0
                }
                val walking = max(0.0, extraWeight * distance.coerceAtLeast(0.0) * 0.5)
                val exercise = (walking + scenario.workoutKcalPerDay.coerceAtLeast(0.0)) * factor
                val deficit = baseline + exercise - intake + calibrationOffset
                if (deficit <= 0.0 && extraWeight >= settings.targetWeightKg) {
                    // A surplus cannot reach a lower target; stop the unbounded search.
                    break
                }
                extraWeight = max(0.0, extraWeight - deficit / KCAL_PER_KG)
                extraOffset++
            }
        }

        val end = points.lastOrNull() ?: PredictionPoint(startDate, startWeightKg, startWeightKg, startWeightKg)
        return PredictionResult(
            scenario = scenario,
            points = points,
            targetDate = targetDate,
            dailyDeficitAtStartKcal = deficitAtStart,
            walkingKcalAtStart = walkingAtStart,
            startWeightKg = startWeightKg,
            endWeightKg = end.weightKg,
            totalChangeKg = end.weightKg - startWeightKg,
        )
    }

    private fun uncertaintyKg(dayOffset: Int, historicalNoiseKg: Double?): Double {
        val base = 0.30 + 0.20 * sqrt(dayOffset.toDouble())
        val noiseFactor = when {
            historicalNoiseKg == null -> 1.0
            else -> (0.85 + (historicalNoiseKg / 0.6).coerceIn(0.0, 0.9)).coerceIn(0.85, 1.75)
        }
        return base * noiseFactor
    }
}
