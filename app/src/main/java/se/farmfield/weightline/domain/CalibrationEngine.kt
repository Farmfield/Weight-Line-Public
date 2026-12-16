package se.farmfield.weightline.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class CalibrationReliability(val label: String) {
    REASONABLE("Reasonably reliable"),
    LOW("Less reliable"),
    SHORT("Short period"),
    INSUFFICIENT("Not enough data"),
}

data class CalibrationResult(
    val startDate: LocalDate?,
    val endDate: LocalDate,
    val periodDays: Int,
    val intakeDays: Int,
    val energyDays: Int,
    val weightDays: Int,
    val averageIntakeKcal: Double?,
    val averageExpenditureKcal: Double?,
    val averageAdjustedExerciseKcal: Double?,
    val averageDeficitKcal: Double?,
    val observedWeightChangeKg: Double?,
    val predictedWeightChangeKg: Double?,
    val differenceKg: Double?,
    val effectiveExpenditureKcal: Double?,
    val suggestedBaselineKcal: Double?,
    val suggestedCorrectionFactor: Double?,
    val observedTrendKgPerDay: Double?,
    val reliability: CalibrationReliability,
    val note: String,
)

object CalibrationEngine {

    fun calibrate(
        series: List<DailyAggregate>,
        settings: AppSettings,
        periodDays: Int,
        today: LocalDate,
    ): CalibrationResult {
        // Calibration uses completed days only. Today is usually partial, as are nutrition
        // records explicitly marked energyPartial. One eligible-day set is used for intake,
        // expenditure and deficit so the displayed averages are directly comparable.
        val windowEnd = today.minusDays(1)
        val start = today.minusDays(periodDays.toLong())
        val window = series.filter { !it.day.isBefore(start) && !it.day.isAfter(windowEnd) }
        val energyDays = window.filter {
            val nutrition = it.nutrition
            nutrition?.kcal != null &&
                !nutrition.energyPartial &&
                it.activity.activeKcal != null
        }
        val intakeValues = energyDays.mapNotNull { it.nutrition?.kcal }
        val balances = energyDays.map { DailyAggregation.energyForDay(it, settings) }
        val averageIntake = intakeValues.takeIf { it.isNotEmpty() }?.average()
        val averageExpenditure = balances.mapNotNull { it.totalEstimatedExpenditureKcal }
            .takeIf { it.isNotEmpty() }?.average()
        val averageDeficit = balances.mapNotNull { it.currentEstimatedDeficitKcal }
            .takeIf { it.isNotEmpty() }?.average()
        val averageAdjustedExercise = balances.mapNotNull { it.exerciseDeficitKcal }
            .takeIf { it.isNotEmpty() }?.average()

        // Smooth over the whole cached history first, then evaluate only the selected period.
        // Using prior days for the rolling window avoids a biased seven-day average at the
        // beginning of the calibration period.
        val allDailyWeights = series.mapNotNull { item ->
            item.weight?.let { DailyWeight(it.day, it.weightKg, it.source, it.time) }
        }
        val rolling = if (allDailyWeights.isEmpty()) {
            emptyMap()
        } else {
            WeightTrendEngine.rollingAverageSeries(allDailyWeights)
        }
        val dailyWeights = allDailyWeights.filter { !it.day.isBefore(start) && !it.day.isAfter(windowEnd) }
        val smoothed = dailyWeights.map { w ->
            w.copy(weightKg = rolling[w.day] ?: w.weightKg)
        }
        val regression = if (smoothed.size >= 2) {
            WeightTrendEngine.regression(smoothed, windowEnd, periodDays)
        } else {
            null
        }
        val observedChange = regression?.slopePerDay?.times(periodDays.toDouble())
        val predictedChange = averageDeficit?.let { -it * periodDays / KCAL_PER_KG }
        val difference = if (observedChange != null && predictedChange != null) {
            observedChange - predictedChange
        } else {
            null
        }

        val effectiveExpenditure = if (averageIntake != null && regression != null) {
            averageIntake - regression.slopePerDay * KCAL_PER_KG
        } else {
            null
        }
        val suggestedBaseline = if (effectiveExpenditure != null) {
            val exercise = averageAdjustedExercise ?: 0.0
            (effectiveExpenditure - exercise).coerceIn(800.0, 6_000.0)
        } else {
            null
        }
        val rawExerciseAverage = energyDays.mapNotNull { it.activity.activeKcal }
            .takeIf { it.isNotEmpty() }?.average()
        val suggestedFactor = if (effectiveExpenditure != null && rawExerciseAverage != null && rawExerciseAverage > 50.0) {
            ((effectiveExpenditure - settings.baselineExpenditureKcal) / rawExerciseAverage)
                .coerceIn(0.25, 2.5)
        } else {
            null
        }

        val reliability = when {
            regression == null || intakeValues.size < 4 || balances.size < 4 ->
                CalibrationReliability.INSUFFICIENT
            periodDays < 28 -> CalibrationReliability.SHORT
            dailyWeights.size >= 8 && balances.size >= 21 -> CalibrationReliability.REASONABLE
            else -> CalibrationReliability.LOW
        }
        val note = when (reliability) {
            CalibrationReliability.INSUFFICIENT ->
                "At least a few weigh-ins and logged nutrition days are needed. Keep logging and check again later."
            CalibrationReliability.SHORT ->
                "Periods under 28 days are strongly affected by water weight and are marked as less reliable."
            CalibrationReliability.LOW ->
                "Fewer weigh-ins or complete nutrition days were available in this period. Treat the result as a rough indication."
            CalibrationReliability.REASONABLE ->
                "The period has reasonable coverage, but calibration can never identify whether error comes from food logging, baseline expenditure or activity data."
        }

        return CalibrationResult(
            startDate = window.minOfOrNull { it.day },
            endDate = windowEnd,
            periodDays = periodDays,
            intakeDays = intakeValues.size,
            energyDays = energyDays.size,
            weightDays = dailyWeights.size,
            averageIntakeKcal = averageIntake,
            averageExpenditureKcal = averageExpenditure,
            averageAdjustedExerciseKcal = averageAdjustedExercise,
            averageDeficitKcal = averageDeficit,
            observedWeightChangeKg = observedChange,
            predictedWeightChangeKg = predictedChange,
            differenceKg = difference,
            effectiveExpenditureKcal = effectiveExpenditure,
            suggestedBaselineKcal = suggestedBaseline,
            suggestedCorrectionFactor = suggestedFactor,
            observedTrendKgPerDay = regression?.slopePerDay,
            reliability = reliability,
            note = note,
        )
    }
}
