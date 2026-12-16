package se.farmfield.weightline.domain

import java.time.LocalDate
import kotlin.math.abs

data class ForecastAccuracy(
    val predictedTodayKg: Double?,
    val actualKg: Double?,
    val actualDate: LocalDate?,
    val differenceKg: Double?,
    val averageErrorKg: Double?,
    val comparableDays: Int,
)

/**
 * Compares a saved forecast with recorded weights. Missing weigh-ins are skipped; the
 * "actual" value for today falls back to the latest measurement before today and reports
 * its date.
 */
object ForecastAccuracyEngine {

    fun evaluate(
        points: List<PredictionPoint>,
        actual: Map<LocalDate, Double>,
        today: LocalDate,
    ): ForecastAccuracy {
        val predictedToday = points.firstOrNull { it.day == today }?.weightKg
        val latestActual = actual.entries
            .filter { !it.key.isAfter(today) }
            .maxByOrNull { it.key }
        val actualForToday = actual[today]?.let { today to it } ?: latestActual?.let { it.key to it.value }
        val comparable = points
            .filter { !it.day.isAfter(today) }
            .mapNotNull { point ->
                actual[point.day]?.let { measured -> abs(point.weightKg - measured) }
            }
        return ForecastAccuracy(
            predictedTodayKg = predictedToday,
            actualKg = actualForToday?.second,
            actualDate = actualForToday?.first,
            // A difference is meaningful only when the forecast and measurement share a date.
            differenceKg = if (predictedToday != null && actualForToday?.first == today) {
                predictedToday - actualForToday.second
            } else {
                null
            },
            averageErrorKg = comparable.takeIf { it.isNotEmpty() }?.average(),
            comparableDays = comparable.size,
        )
    }
}
