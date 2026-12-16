package se.farmfield.weightline.domain

import java.time.LocalDate

/**
 * Resolves the latest measured weigh-in independently from any limited history window.
 * The dashboard, widget and saved forecast snapshots all use this so a weigh-in older than
 * the recent aggregation window still anchors every forecast the same way.
 */
object ForecastAnchor {
    fun latestDailyWeight(weights: List<WeighIn>, preferredSource: String, today: LocalDate): DailyWeight? {
        val eligible = weights.filter { !it.day.isAfter(today) }
        val latest = WeightTrendEngine.latest(eligible, preferredSource) ?: return null
        return DailyWeight(latest.day, latest.weightKg, latest.source, latest.time)
    }
}
