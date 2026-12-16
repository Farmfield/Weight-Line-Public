package se.farmfield.weightline.ui

import se.farmfield.weightline.domain.BodyMeasurement
import se.farmfield.weightline.domain.BodyMetricType
import se.farmfield.weightline.domain.DailyAggregate
import java.time.LocalDate

/**
 * Dashboard body-composition summary.
 *
 * The preferred weight source is applied before choosing the latest measurement and before
 * calculating the 30-day deltas, so a selected scale cannot be mixed with another source's
 * body-fat or lean-mass readings.
 */
internal fun buildBodySummary(
    currentWeightKg: Double?,
    bodies: List<BodyMeasurement>,
    daily: List<DailyAggregate>,
    today: LocalDate,
    preferredWeightSource: String,
): BodySummary {
    val selectedBodies = if (preferredWeightSource.isBlank()) {
        bodies
    } else {
        bodies.filter { it.source == preferredWeightSource }
    }
    fun latest(type: BodyMetricType) =
        selectedBodies.filter { it.type == type }.maxByOrNull { it.time }

    fun within30(type: BodyMetricType): List<BodyMeasurement> {
        val cutoff = today.minusDays(30)
        return selectedBodies
            .filter { it.type == type && !it.day.isBefore(cutoff) }
            .sortedBy { it.time }
    }

    val fat = latest(BodyMetricType.BODY_FAT_PCT)
    val lean = latest(BodyMetricType.LEAN_MASS_KG)
    val water = latest(BodyMetricType.BODY_WATER_KG)
    val bone = latest(BodyMetricType.BONE_MASS_KG)
    val weight = currentWeightKg
    val fatMass = if (weight != null && fat != null) weight * fat.value / 100.0 else null
    val derivedLean = if (weight != null && fatMass != null) (weight - fatMass).takeIf { it > 0 } else null

    fun delta(type: BodyMetricType): Double? {
        val values = within30(type)
        return if (values.size >= 2) values.last().value - values.first().value else null
    }

    val fatSeries = daily.mapNotNull { item ->
        val bf = item.body?.bodyFatPct
        val w = item.weight?.weightKg
        if (bf != null && w != null) item.day to (w * bf / 100.0) else null
    }.filter { it.first >= today.minusDays(30) }
    val fatDelta = if (fatSeries.size >= 2) fatSeries.last().second - fatSeries.first().second else null
    val weightSeries = daily
        .filter { it.day >= today.minusDays(30) }
        .mapNotNull { it.weight?.weightKg }
    val weightDelta = if (weightSeries.size >= 2) weightSeries.last() - weightSeries.first() else null

    return BodySummary(
        weightKg = weight,
        bodyFatPct = fat?.value,
        bodyFatTime = fat?.time,
        fatMassKg = fatMass,
        leanMassKg = lean?.value ?: derivedLean,
        bodyWaterKg = water?.value,
        boneMassKg = bone?.value,
        bodyFatDelta30 = if (fat != null) delta(BodyMetricType.BODY_FAT_PCT) else null,
        fatMassDelta30 = fatDelta,
        leanMassDelta30 = if (lean != null) delta(BodyMetricType.LEAN_MASS_KG) else null,
        weightDelta30 = weightDelta,
        source = fat?.source ?: lean?.source ?: water?.source ?: bone?.source,
    )
}
