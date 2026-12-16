package se.farmfield.weightline.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max

data class Regression(val slopePerDay: Double, val intercept: Double, val points: Int, val spanDays: Long)

object WeightTrendEngine {

    fun dailyWeights(records: List<WeighIn>, preferredSource: String): List<DailyWeight> {
        val filtered = if (preferredSource.isBlank()) records else records.filter { it.source == preferredSource }
        return filtered
            .groupBy { it.day }
            .map { (day, list) ->
                val latest = list.maxBy { it.time }
                DailyWeight(day, latest.weightKg, latest.source, latest.time)
            }
            .sortedBy { it.day }
    }

    fun latest(records: List<WeighIn>, preferredSource: String): WeighIn? {
        val filtered = if (preferredSource.isBlank()) records else records.filter { it.source == preferredSource }
        return filtered.maxByOrNull { it.time }
    }

    fun rollingAverage(daily: Map<LocalDate, Double>, day: LocalDate, windowDays: Int = 7): Double? {
        val values = (0 until windowDays)
            .map { day.minusDays(it.toLong()) }
            .mapNotNull { daily[it] }
        return if (values.isEmpty()) null else values.average()
    }

    fun rollingAverageSeries(daily: List<DailyWeight>, windowDays: Int = 7): Map<LocalDate, Double> {
        val byDay = daily.associate { it.day to it.weightKg }
        return daily.associate { item ->
            item.day to (rollingAverage(byDay, item.day, windowDays) ?: item.weightKg)
        }
    }

    fun regression(daily: List<DailyWeight>, endDay: LocalDate, lookbackDays: Int): Regression? {
        val start = endDay.minusDays((lookbackDays - 1).toLong())
        val points = daily.filter { !it.day.isBefore(start) && !it.day.isAfter(endDay) }
        if (points.size < 2) return null
        val firstDay = points.minOf { it.day }
        val xs = points.map { ChronoUnit.DAYS.between(firstDay, it.day).toDouble() }
        val ys = points.map { it.weightKg }
        val spanDays = ChronoUnit.DAYS.between(firstDay, points.maxOf { it.day })
        if (spanDays < 1) return null
        val meanX = xs.average()
        val meanY = ys.average()
        var numerator = 0.0
        var denominator = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - meanX
            numerator += dx * (ys[i] - meanY)
            denominator += dx * dx
        }
        if (denominator < 1e-9) return null
        val slope = numerator / denominator
        if (!slope.isFinite()) return null
        val intercept = meanY - slope * meanX
        return Regression(slope, intercept, points.size, spanDays)
    }

    /**
     * Robust trend estimate: the median of all pairwise slopes. Resistant to one bad weigh-in
     * without requiring a smoothed series, which would add lag during active loss.
     */
    fun theilSen(daily: List<DailyWeight>, endDay: LocalDate, lookbackDays: Int): Regression? {
        val start = endDay.minusDays((lookbackDays - 1).toLong())
        val points = daily.filter { !it.day.isBefore(start) && !it.day.isAfter(endDay) }
            .sortedBy { it.day }
        if (points.size < 2) return null
        val firstDay = points.first().day
        val xs = points.map { ChronoUnit.DAYS.between(firstDay, it.day).toDouble() }
        val ys = points.map { it.weightKg }
        val slopeCandidates = mutableListOf<Pair<Double, Double>>()
        for (i in xs.indices) {
            for (j in i + 1 until xs.size) {
                val dx = xs[j] - xs[i]
                if (dx > 0.0) {
                    // Longer intervals carry more information than a single short interval.
                    slopeCandidates += ((ys[j] - ys[i]) / dx) to dx
                }
            }
        }
        if (slopeCandidates.isEmpty()) return null
        val slope = weightedMedian(slopeCandidates)
        if (!slope.isFinite()) return null
        val intercept = median(xs.indices.map { ys[it] - slope * xs[it] })
        val spanDays = ChronoUnit.DAYS.between(firstDay, points.last().day)
        return Regression(slope, intercept, points.size, spanDays)
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[middle]
        } else {
            (sorted[middle - 1] + sorted[middle]) / 2.0
        }
    }

    private fun weightedMedian(values: List<Pair<Double, Double>>): Double {
        val sorted = values.sortedBy { it.first }
        val totalWeight = sorted.sumOf { it.second }
        if (totalWeight <= 0.0) return median(sorted.map { it.first })
        var accumulated = 0.0
        for ((value, weight) in sorted) {
            accumulated += weight
            if (accumulated >= totalWeight / 2.0) return value
        }
        return sorted.last().first
    }

    fun weeklyRate(daily: List<DailyWeight>, endDay: LocalDate, lookbackDays: Int = 21): Regression? {
        val regression = regression(daily, endDay, lookbackDays) ?: return null
        if (regression.points < 4 || regression.spanDays < 7) return null
        return regression
    }

    fun summary(settings: AppSettings, records: List<WeighIn>, today: LocalDate): WeightSummary {
        val daily = dailyWeights(records, settings.preferredWeightSource)
        val latest = latest(records, settings.preferredWeightSource)
        val fallback = settings.fallbackWeightKg
        val current = latest?.weightKg ?: fallback
        val currentTime = latest?.time
        val target = settings.targetWeightKg
        val start = settings.trackingStartWeightKg
            ?: if (settings.trackingStartEpochDay == null) {
                // Before the first refresh establishes a tracking start, show the current value.
                current
            } else {
                daily.firstOrNull()?.weightKg ?: current
            }
        val startDay = settings.trackingStartEpochDay?.let(LocalDate::ofEpochDay)
        // Do not present progress as measured when the current value is only the manual
        // fallback. The card labels the fallback explicitly; derived loss stays unknown.
        val lost = if (latest != null) start - current else null
        val progress = if (lost != null) {
            if (start > target + 0.05) {
                (lost / (start - target)).toFloat().coerceIn(0f, 1f)
            } else {
                if (current <= target) 1f else 0f
            }
        } else {
            null
        }
        val sevenDay = (0..6)
            .map { today.minusDays(it.toLong()) }
            .mapNotNull { day -> daily.firstOrNull { it.day == day }?.weightKg }
        val week = weeklyRate(daily, today)
        val daysSince = latest?.let { max(0L, ChronoUnit.DAYS.between(it.day, today)) }

        return WeightSummary(
            currentKg = current,
            currentTime = currentTime,
            currentSource = latest?.source,
            usingFallback = latest == null,
            targetKg = target,
            startKg = start,
            startEpochDay = settings.trackingStartEpochDay
                ?: startDay?.toEpochDay()
                ?: today.toEpochDay(),
            remainingKg = current - target,
            lostKg = lost,
            progress = progress,
            average7Kg = if (sevenDay.isNotEmpty()) sevenDay.average() else null,
            averageSampleDays = sevenDay.size,
            weeklyRateKg = week?.slopePerDay?.times(7.0),
            weeklyRateSampleDays = week?.points ?: 0,
            daysSinceWeighIn = daysSince,
        )
    }

    /**
     * The best starting point for forecasting. A rolling average is preferred when it has
     * enough samples; otherwise the latest measured value is used.
     */
    fun predictionStart(settings: AppSettings, records: List<WeighIn>, today: LocalDate): Pair<Double, Boolean> {
        val daily = dailyWeights(records, settings.preferredWeightSource)
        val latest = latest(records, settings.preferredWeightSource)
        val avgSamples = (0..6).mapNotNull { offset ->
            daily.firstOrNull { it.day == today.minusDays(offset.toLong()) }?.weightKg
        }
        return when {
            avgSamples.size >= 2 -> avgSamples.average() to true
            latest != null -> latest.weightKg to false
            else -> settings.fallbackWeightKg to false
        }
    }

    fun recentWeightChange(daily: List<DailyWeight>, days: Int, today: LocalDate): Double? {
        val cutoff = today.minusDays(days.toLong())
        val recent = daily.filter { !it.day.isBefore(cutoff) && !it.day.isAfter(today) }
        if (recent.size < 2) return null
        return recent.last().weightKg - recent.first().weightKg
    }

    fun noiseEstimate(daily: List<DailyWeight>, endDay: LocalDate, lookbackDays: Int = 28): Double? {
        val start = endDay.minusDays((lookbackDays - 1).toLong())
        val points = daily.filter { !it.day.isBefore(start) && !it.day.isAfter(endDay) }
        if (points.size < 5) return null
        val regression = regression(points, endDay, lookbackDays) ?: return null
        val firstDay = points.minOf { it.day }
        val residuals = points.map {
            val x = ChronoUnit.DAYS.between(firstDay, it.day).toDouble()
            abs(it.weightKg - (regression.intercept + regression.slopePerDay * x))
        }
        return residuals.average()
    }
}
