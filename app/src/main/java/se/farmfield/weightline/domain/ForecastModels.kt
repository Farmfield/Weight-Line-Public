package se.farmfield.weightline.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

enum class ForecastMethod { HISTORICAL_TREND, RECENT_DEFICIT, PLANNED }

enum class ForecastConfidence { GOOD, PRELIMINARY, INSUFFICIENT }

data class ForecastCoverage(
    val label: String,
    val confidence: ForecastConfidence,
)

data class ForecastSeries(
    val method: ForecastMethod,
    val label: String,
    val startWeightKg: Double,
    val startDate: LocalDate,
    val points: List<PredictionPoint>,
    val dailyChangeKg: Double?,
    val dailyDeficitKcal: Double?,
    val targetDate: LocalDate?,
    val coverage: ForecastCoverage,
)

data class ForecastStart(
    val anchorWeightKg: Double,
    val latestWeightKg: Double?,
    val latestWeightDate: LocalDate?,
    val sevenDayAverageKg: Double?,
    val sevenDaySamples: Int,
    val fittedTrendWeightKg: Double?,
    val fittedTrendDate: LocalDate?,
    val coverage: ForecastCoverage,
) {
    val anchorLabel: String get() = if (latestWeightKg != null) "Latest weigh-in" else "Manual fallback"
    val anchorDifferenceKg: Double?
        get() = if (fittedTrendWeightKg != null && latestWeightKg != null) {
            latestWeightKg - fittedTrendWeightKg
        } else {
            null
        }
}

fun ForecastSeries.toPredictionResult(): PredictionResult {
    val last = points.lastOrNull()
    return PredictionResult(
        scenario = PredictionScenario(
            id = -100L - method.ordinal,
            name = label,
            intakeKcal = 0.0,
            walkingMinutesPerDay = 0.0,
            walkingSpeedKmh = 0.0,
            workoutKcalPerDay = 0.0,
        ),
        points = points,
        targetDate = targetDate,
        dailyDeficitAtStartKcal = dailyDeficitKcal ?: 0.0,
        walkingKcalAtStart = 0.0,
        startWeightKg = startWeightKg,
        endWeightKg = last?.weightKg ?: startWeightKg,
        totalChangeKg = (last?.weightKg ?: startWeightKg) - startWeightKg,
    )
}

data class ForecastSet(
    val start: ForecastStart,
    val trend: ForecastSeries?,
    val recentDeficit: ForecastSeries?,
    val planned: ForecastSeries,
    val recentAverageIntakeKcal: Double?,
    val recentAverageActivityKcal: Double?,
    val recentDeficitDays: Int,
    val recentDeficitStart: LocalDate?,
    val recentDeficitEnd: LocalDate?,
    val trendLookbackDays: Int,
    val recentLookbackDays: Int,
)

/**
 * Three deliberately separate forecasts:
 *
 *  A. historical scale trend (no calorie model),
 *  B. recent complete-day energy deficit (actual intake and activity),
 *  C. the planned deficit (configured intake and activity).
 *
 * Calibration is not applied here. The differences between the three series are useful
 * information, so they are kept visible instead of being collapsed into one number.
 */
object ForecastModelEngine {

    fun build(
        daily: List<DailyAggregate>,
        settings: AppSettings,
        today: LocalDate,
        plannedScenario: PredictionScenario,
        horizonDays: Int,
        trendLookbackDays: Int = 14,
        recentLookbackDays: Int = 14,
        recentMaxDays: Int = 7,
        latestWeight: DailyWeight? = null,
    ): ForecastSet {
        val horizon = horizonDays.coerceIn(1, 730)
        val trendDays = trendLookbackDays.coerceIn(2, 60)
        val recentDays = recentLookbackDays.coerceIn(3, 60)
        val weights = daily.mapNotNull { item ->
            item.weight?.let { DailyWeight(it.day, it.weightKg, it.source, it.time) }
        }
        // The explicit anchor resolution includes weigh-ins older than the limited recent
        // window so the dashboard, widget and saved snapshots cannot disagree.
        val latest = latestWeight?.takeIf { !it.day.isAfter(today) }
            ?: weights.filter { !it.day.isAfter(today) }.maxByOrNull { it.day }
        val sevenDayValues = (0..6).mapNotNull { offset ->
            weights.firstOrNull { it.day == today.minusDays(offset.toLong()) }?.weightKg
        }

        val trendEnd = today.minusDays(1)
        val trendStart = trendEnd.minusDays((trendDays - 1).toLong())
        val trendPoints = weights.filter { !it.day.isBefore(trendStart) && !it.day.isAfter(trendEnd) }
        val trendRegression = WeightTrendEngine.theilSen(trendPoints, trendEnd, trendDays)
        val trendCoverage = coverage(trendRegression, trendDays)

        val fittedAtLatest = if (trendRegression != null && latest != null) {
            val firstDay = trendPoints.minOfOrNull { it.day } ?: latest.day
            val x = ChronoUnit.DAYS.between(firstDay, latest.day).toDouble().coerceAtLeast(0.0)
            trendRegression.intercept + trendRegression.slopePerDay * x
        } else {
            null
        }
        val usableTrend = trendRegression != null && trendCoverage.confidence != ForecastConfidence.INSUFFICIENT
        // Anchor scenarios to what the scale actually says today. The fitted trend is shown
        // separately so the difference between the two is visible, never silently applied.
        val anchorWeight = latest?.weightKg
            ?: fittedAtLatest?.takeIf { usableTrend && it.isFinite() }
            ?: settings.fallbackWeightKg

        val start = ForecastStart(
            anchorWeightKg = anchorWeight,
            latestWeightKg = latest?.weightKg,
            latestWeightDate = latest?.day,
            sevenDayAverageKg = sevenDayValues.takeIf { it.isNotEmpty() }?.average(),
            sevenDaySamples = sevenDayValues.size,
            fittedTrendWeightKg = fittedAtLatest?.takeIf { usableTrend },
            fittedTrendDate = if (usableTrend) latest?.day else null,
            coverage = trendCoverage,
        )

        val trendSeries = if (usableTrend && trendRegression != null) {
            linearSeries(
                method = ForecastMethod.HISTORICAL_TREND,
                label = "Historical trend",
                startWeightKg = anchorWeight,
                startDate = today,
                dailyChangeKg = trendRegression.slopePerDay,
                dailyDeficitKcal = -trendRegression.slopePerDay * KCAL_PER_KG,
                horizonDays = horizon,
                targetWeightKg = settings.targetWeightKg,
                targetEnabled = settings.operatingMode == OperatingMode.LOSS,
                coverage = trendCoverage,
            )
        } else {
            null
        }

        val eligible = daily
            .filter {
                val nutrition = it.nutrition
                !it.day.isBefore(today.minusDays(recentDays.toLong())) &&
                    it.day.isBefore(today) &&
                    nutrition?.kcal != null &&
                    nutrition.energyPartial.not() &&
                    it.activity.activeKcal != null
            }
            .sortedBy { it.day }
            .takeLast(recentMaxDays)
        val eligibleDeficits = eligible.mapNotNull {
            DailyAggregation.energyForDay(it, settings).currentEstimatedDeficitKcal
        }
        val averageRecentIntake = eligible.mapNotNull { it.nutrition?.kcal }
            .takeIf { it.isNotEmpty() }?.average()
        val averageRecentActivity = eligible.mapNotNull { it.activity.activeKcal }
            .takeIf { it.isNotEmpty() }?.average()
        val averageRecentDeficit = eligibleDeficits.takeIf { it.isNotEmpty() }?.average()
        val recentCoverage = recentCoverage(eligible, eligibleDeficits.size)
        val recentSeries = if (averageRecentDeficit != null && eligibleDeficits.size >= 3) {
            linearSeries(
                method = ForecastMethod.RECENT_DEFICIT,
                label = "Recent deficit",
                startWeightKg = anchorWeight,
                startDate = today,
                dailyChangeKg = -averageRecentDeficit / KCAL_PER_KG,
                dailyDeficitKcal = averageRecentDeficit,
                horizonDays = horizon,
                targetWeightKg = settings.targetWeightKg,
                targetEnabled = settings.operatingMode == OperatingMode.LOSS,
                coverage = recentCoverage,
            )
        } else {
            null
        }

        val period = periodFor(horizon)
        val plannedResult = PredictionEngine.predict(
            startWeightKg = anchorWeight,
            startDate = today,
            settings = settings,
            scenario = plannedScenario,
            period = period,
            deficitOffsetKcal = 0.0,
        )
        val plannedCoverage = ForecastCoverage(
            label = "Planned scenario",
            confidence = ForecastConfidence.GOOD,
        )
        val plannedSeries = ForecastSeries(
            method = ForecastMethod.PLANNED,
            label = "Planned deficit",
            startWeightKg = anchorWeight,
            startDate = today,
            points = plannedResult.points,
            dailyChangeKg = plannedResult.dailyDeficitAtStartKcal.takeIf { it.isFinite() }
                ?.let { -it / KCAL_PER_KG },
            dailyDeficitKcal = plannedResult.dailyDeficitAtStartKcal,
            targetDate = plannedResult.targetDate,
            coverage = plannedCoverage,
        )

        return ForecastSet(
            start = start,
            trend = trendSeries,
            recentDeficit = recentSeries,
            planned = plannedSeries,
            recentAverageIntakeKcal = averageRecentIntake,
            recentAverageActivityKcal = averageRecentActivity,
            recentDeficitDays = eligibleDeficits.size,
            recentDeficitStart = eligible.firstOrNull()?.day,
            recentDeficitEnd = eligible.lastOrNull()?.day,
            trendLookbackDays = trendDays,
            recentLookbackDays = recentDays,
        )
    }

    private fun linearSeries(
        method: ForecastMethod,
        label: String,
        startWeightKg: Double,
        startDate: LocalDate,
        dailyChangeKg: Double,
        dailyDeficitKcal: Double?,
        horizonDays: Int,
        targetWeightKg: Double,
        targetEnabled: Boolean,
        coverage: ForecastCoverage,
    ): ForecastSeries {
        val points = (0..horizonDays).map { offset ->
            val weight = startWeightKg + dailyChangeKg * offset
            PredictionPoint(
                day = startDate.plusDays(offset.toLong()),
                weightKg = weight,
                lowerKg = weight,
                upperKg = weight,
            )
        }
        val targetDate = if (targetEnabled && dailyChangeKg < 0.0 && startWeightKg > targetWeightKg) {
            val days = ceil((startWeightKg - targetWeightKg) / -dailyChangeKg).toLong()
            if (days in 1..730) startDate.plusDays(days) else null
        } else {
            null
        }
        return ForecastSeries(
            method = method,
            label = label,
            startWeightKg = startWeightKg,
            startDate = startDate,
            points = points,
            dailyChangeKg = dailyChangeKg,
            dailyDeficitKcal = dailyDeficitKcal,
            targetDate = targetDate,
            coverage = coverage,
        )
    }

    private fun coverage(regression: Regression?, requestedDays: Int): ForecastCoverage {
        if (regression == null) {
            return ForecastCoverage("Not enough weigh-ins", ForecastConfidence.INSUFFICIENT)
        }
        val level = when {
            requestedDays <= 10 && regression.points >= 4 && regression.spanDays >= 5 -> ForecastConfidence.GOOD
            requestedDays <= 21 && regression.points >= 7 && regression.spanDays >= 10 -> ForecastConfidence.GOOD
            requestedDays > 21 && regression.points >= 10 && regression.spanDays >= 18 -> ForecastConfidence.GOOD
            regression.points >= 4 && regression.spanDays >= 5 -> ForecastConfidence.PRELIMINARY
            else -> ForecastConfidence.INSUFFICIENT
        }
        val suffix = if (level == ForecastConfidence.PRELIMINARY) " · preliminary" else ""
        return ForecastCoverage(
            label = "${regression.points} weigh-ins · ${regression.spanDays + 1} days$suffix",
            confidence = level,
        )
    }

    private fun recentCoverage(days: List<DailyAggregate>, deficitDays: Int): ForecastCoverage {
        if (days.isEmpty() || deficitDays == 0) {
            return ForecastCoverage("No complete intake/activity days", ForecastConfidence.INSUFFICIENT)
        }
        val start = days.first().day
        val end = days.last().day
        val level = when {
            deficitDays >= 7 -> ForecastConfidence.GOOD
            deficitDays >= 3 -> ForecastConfidence.PRELIMINARY
            else -> ForecastConfidence.INSUFFICIENT
        }
        val range = if (start == end) FmtDate.short(start) else "${FmtDate.short(start)}–${FmtDate.short(end)}"
        val suffix = if (level == ForecastConfidence.PRELIMINARY) " · preliminary" else ""
        return ForecastCoverage("$deficitDays complete days · $range$suffix", level)
    }

    private fun periodFor(days: Int): PredictionPeriod = when (days) {
        7 -> PredictionPeriod.D7
        14 -> PredictionPeriod.D14
        30 -> PredictionPeriod.D30
        90 -> PredictionPeriod.D90
        else -> PredictionPeriod.D14
    }
}

/** Small date helper kept in domain so coverage labels do not need Android formatting. */
internal object FmtDate {
    fun short(date: LocalDate): String {
        val month = date.month.name.take(3).lowercase()
            .replaceFirstChar { it.uppercase() }
        return "$month ${date.dayOfMonth}"
    }
}
