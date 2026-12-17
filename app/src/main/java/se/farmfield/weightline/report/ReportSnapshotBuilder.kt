package se.farmfield.weightline.report

import se.farmfield.weightline.domain.DailyAggregate
import se.farmfield.weightline.domain.Sex
import se.farmfield.weightline.domain.WeightTrendEngine
import se.farmfield.weightline.ui.AppUiState
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Builds a deterministic, local-only snapshot from the same Health Connect cache that powers the
 * dashboard, forecasts and history. The generated text is the only health data sent to ChatGPT,
 * and only when the user explicitly generates a report.
 */
object ReportSnapshotBuilder {
    private val iso = DateTimeFormatter.ISO_LOCAL_DATE

    fun build(state: AppUiState, period: ReportPeriod): LocalReportSnapshot {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val completed = state.daily.filter { it.day.isBefore(today) }
        val earliest = completed.minOfOrNull { it.day }
        val days = period.days
        val start = if (days == null) earliest else today.minusDays(days)
        val selected = completed.filter { start == null || !it.day.isBefore(start) }
        val previous = if (days != null && start != null) {
            val previousStart = start.minusDays(days)
            completed.filter { !it.day.isBefore(previousStart) && it.day.isBefore(start) }
        } else {
            emptyList()
        }
        return LocalReportSnapshot(
            start = start,
            endExclusive = today,
            zone = zone,
            days = selected.size,
            summary = buildSummary(state, period, selected, previous, start, today, zone),
            series = buildSeries(selected),
            hasEvidence = selected.any(::hasRecordedData),
        )
    }

    /** Placeholder calendar days from DailyAggregation carry no measurements and are not evidence. */
    private fun hasRecordedData(day: DailyAggregate): Boolean =
        day.weight != null || day.body != null ||
            day.nutrition?.run { kcal != null || proteinG != null || carbsG != null || fatG != null } == true ||
            day.activity.steps != null || day.activity.distanceKm != null ||
            day.activity.activeKcal != null || day.activity.totalBurnedKcal != null ||
            day.activity.exerciseMinutes != null || day.activity.exerciseSessions > 0

    private fun buildSeries(days: List<DailyAggregate>): Map<String, List<ReportPoint>> {
        val weights = days.mapNotNull { day ->
            day.weight?.let { ReportPoint(day.day, it.weightKg) }
        }
        val trend = ArrayList<ReportPoint>(weights.size)
        var windowFirst = 0
        var windowSum = 0.0
        for (index in weights.indices) {
            val point = weights[index]
            windowSum += point.value
            val from = point.date.minusDays(6)
            while (windowFirst < index && weights[windowFirst].date.isBefore(from)) {
                windowSum -= weights[windowFirst].value
                windowFirst++
            }
            trend.add(ReportPoint(point.date, windowSum / (index - windowFirst + 1)))
        }

        fun points(selector: (DailyAggregate) -> Double?): List<ReportPoint> =
            days.mapNotNull { day -> selector(day)?.let { ReportPoint(day.day, it) } }

        return mapOf(
            "weight_kg" to weights,
            "weight_trend_kg" to trend,
            "kcal_in" to points { it.nutrition?.kcal },
            "kcal_out" to points { it.activity.totalBurnedKcal },
            "body_fat_pct" to points { it.body?.bodyFatPct },
            "lean_mass_kg" to points { it.body?.leanMassKg },
            "steps" to points { it.activity.steps?.toDouble() },
            "distance_km" to points { it.activity.distanceKm },
            "active_kcal" to points { it.activity.activeKcal },
            "exercise_min" to points { it.activity.exerciseMinutes },
            "workout_count" to points { if (it.activity.exerciseMinutes != null) it.activity.exerciseSessions.toDouble() else null },
        ).filterValues { it.isNotEmpty() }
    }

    private fun buildSummary(
        state: AppUiState,
        period: ReportPeriod,
        selected: List<DailyAggregate>,
        previous: List<DailyAggregate>,
        start: LocalDate?,
        today: LocalDate,
        zone: ZoneId,
    ): String = buildString {
        appendLine(
            "Completed calendar days in $zone: " +
                "${start?.format(iso) ?: "no available start date"} through " +
                "${today.minusDays(1).format(iso)} (end exclusive ${today.format(iso)})."
        )
        appendLine("Selected period: ${period.label}; completed calendar days: ${selected.size}.")
        appendLine(
            "Data source: Health Connect records cached locally by Weight Line Public on this device. " +
                "The same data drives the Today, Forecast and History pages."
        )
        appendLine("Units: weight and body mass kg; energy kcal; steps steps; distance km; exercise minutes; body fat percent.")
        appendLine(
            "Blanks are unavailable, never inferred zero. Today is excluded because it is incomplete. " +
                "Total burn already includes active and workout calories; do not add them. " +
                "Recorded food is a subtotal and may be incomplete even on logged days."
        )
        appendLine()
        appendLine("USER CONTEXT AND TARGETS:")
        appendLine(
            "Age ${state.settings.age}; sex ${sexLabel(state.settings.sex)}; " +
                "height ${num(state.settings.heightCm)} cm; " +
                "operating mode ${state.settings.operatingMode.name.lowercase(Locale.US)}; " +
                "target weight ${num(state.settings.targetWeightKg)} kg; " +
                "intake target ${num(state.settings.intakeTargetKcal, 0)} kcal; " +
                "protein target ${num(state.settings.proteinTargetG, 0)} g; " +
                "carbs target ${num(state.settings.carbsTargetG, 0)} g; " +
                "fat target ${num(state.settings.fatTargetG, 0)} g."
        )
        appendLine(
            "Preferred sources: weight=${state.settings.preferredWeightSource.ifBlank { "automatic" }}, " +
                "nutrition=${state.settings.preferredNutritionSource.ifBlank { "automatic" }}, " +
                "activity=${state.settings.preferredActivitySource.ifBlank { "automatic" }}."
        )
        appendLine()

        appendLine("WEIGHT AND BODY COMPOSITION:")
        val weights = selected.mapNotNull { day -> day.weight?.let { day.day to it.weightKg } }
        if (weights.isEmpty()) {
            appendLine("No weight measurements in the selected period.")
        } else {
            val first = weights.first()
            val last = weights.last()
            appendLine(
                "Measured days: ${weights.size} of ${selected.size}. " +
                    "First ${first.first.format(iso)} ${num(first.second)} kg; " +
                    "last ${last.first.format(iso)} ${num(last.second)} kg; " +
                    "change ${signed(last.second - first.second)} kg over " +
                    "${ChronoUnit.DAYS.between(first.first, last.first)} calendar days."
            )
            appendLine("Mean measured weight: ${num(weights.map { it.second }.average())} kg.")
        }
        val completedWeights = selected.mapNotNull { it.weight }
        val latestWeight = completedWeights.lastOrNull()
        val sevenDayWeights = latestWeight?.let { last ->
            completedWeights.filter { !it.day.isBefore(last.day.minusDays(6)) }
        }.orEmpty()
        val weekly = latestWeight?.let { WeightTrendEngine.weeklyRate(completedWeights, it.day) }
        appendLine(
            "Completed-period weight summary: current ${num(latestWeight?.weightKg)} kg; " +
                "7-day average ${num(sevenDayWeights.takeIf { it.isNotEmpty() }?.map { it.weightKg }?.average())} kg; " +
                "weekly rate ${num(weekly?.slopePerDay?.times(7.0), 2)} kg/week " +
                "(${weekly?.points ?: 0} sample days); " +
                "days since weigh-in ${latestWeight?.let { ChronoUnit.DAYS.between(it.day, today.minusDays(1)) } ?: "unavailable"}."
        )
        bodyLine("Body fat", selected.mapNotNull { it.body?.bodyFatPct }, "%")
        bodyLine("Lean mass", selected.mapNotNull { it.body?.leanMassKg }, "kg")
        bodyLine("Body water", selected.mapNotNull { it.body?.bodyWaterKg }, "kg")
        bodyLine("Bone mass", selected.mapNotNull { it.body?.boneMassKg }, "kg")
        appendLine()

        appendLine("NUTRITION:")
        val nutritionDays = selected.mapNotNull { it.nutrition }
        val energyDays = nutritionDays.filter { it.kcal != null }
        appendLine(
            "Logged nutrition days: ${nutritionDays.size} of ${selected.size}; " +
                "days with an energy value: ${energyDays.size}; " +
                "days flagged partial energy: ${nutritionDays.count { it.energyPartial }}; " +
                "days flagged partial macros: ${nutritionDays.count { it.macrosPartial }}."
        )
        if (energyDays.isNotEmpty()) {
            val kcal = energyDays.mapNotNull { it.kcal }
            appendLine(
                "Recorded intake on energy days: mean ${num(kcal.average(), 0)} kcal, " +
                    "min ${num(kcal.minOrNull(), 0)}, max ${num(kcal.maxOrNull(), 0)}."
            )
        }
        macroLine("Protein", nutritionDays.mapNotNull { it.proteinG }, "g")
        macroLine("Carbs", nutritionDays.mapNotNull { it.carbsG }, "g")
        macroLine("Fat", nutritionDays.mapNotNull { it.fatG }, "g")
        appendLine()

        appendLine("ACTIVITY:")
        val steps = selected.mapNotNull { it.activity.steps }
        if (steps.isEmpty()) {
            appendLine("Steps: no records.")
        } else {
            appendLine("Steps: ${steps.size} days, total ${steps.sum()}, mean ${num(steps.average(), 0)}.")
        }
        summaryLine("Distance", selected.mapNotNull { it.activity.distanceKm }, "km")
        summaryLine("Active calories", selected.mapNotNull { it.activity.activeKcal }, "kcal")
        summaryLine("Total burn", selected.mapNotNull { it.activity.totalBurnedKcal }, "kcal")
        summaryLine("Exercise minutes", selected.mapNotNull { it.activity.exerciseMinutes }, "min")
        val sessions = selected.sumOf { it.activity.exerciseSessions }
        appendLine("Exercise sessions starting on days with exercise records: ${if (selected.any { it.activity.exerciseMinutes != null }) sessions else "unavailable"}.")
        val estimatedActiveDays = selected.count { it.activity.activeKcalEstimated }
        if (estimatedActiveDays > 0) {
            appendLine("Days with estimated active calories: $estimatedActiveDays.")
        }
        appendLine()

        appendLine("ENERGY BALANCE:")
        val completePairs = selected.mapNotNull { day ->
            val nutrition = day.nutrition
            val burn = day.activity.totalBurnedKcal
            if (nutrition?.kcal != null && !nutrition.energyPartial && burn != null) {
                nutrition.kcal - burn
            } else null
        }
        val partialPairs = selected.mapNotNull { day ->
            val nutrition = day.nutrition
            val burn = day.activity.totalBurnedKcal
            if (nutrition?.kcal != null && nutrition.energyPartial && burn != null) {
                nutrition.kcal - burn
            } else null
        }
        if (completePairs.isEmpty() && partialPairs.isEmpty()) {
            appendLine("No days have both recorded intake and total burn; a paired energy balance is unavailable.")
        } else {
            if (completePairs.isNotEmpty()) {
                appendLine(
                    "Complete-day paired recorded intake minus total burn (excludes days flagged partial energy): " +
                        "${completePairs.size} days, mean ${signed(completePairs.average())} kcal/day."
                )
            } else {
                appendLine("Complete-day paired recorded intake minus total burn: no complete intake days; a complete-day energy balance is unavailable.")
            }
            if (partialPairs.isNotEmpty()) {
                appendLine(
                    "Partial-day recorded subtotal intake minus total burn (separate from complete-day balance; " +
                        "intake subtotal may be incomplete): ${partialPairs.size} days, mean ${signed(partialPairs.average())} kcal/day."
                )
            }
        }
        appendLine()

        if (previous.isNotEmpty()) {
            appendLine("PREVIOUS PERIOD COMPARISON (means on available days; observations, not causal effects):")
            compareLine(
                "weight_kg",
                previous.mapNotNull { it.weight?.weightKg },
                selected.mapNotNull { it.weight?.weightKg },
            )
            compareLine(
                "intake_kcal",
                previous.mapNotNull { it.nutrition?.kcal },
                selected.mapNotNull { it.nutrition?.kcal },
                decimals = 0,
            )
            compareLine(
                "steps",
                previous.mapNotNull { it.activity.steps?.toDouble() },
                selected.mapNotNull { it.activity.steps?.toDouble() },
                decimals = 0,
            )
            compareLine(
                "exercise_min",
                previous.mapNotNull { it.activity.exerciseMinutes },
                selected.mapNotNull { it.activity.exerciseMinutes },
            )
            compareLine(
                "total_burn_kcal",
                previous.mapNotNull { it.activity.totalBurnedKcal },
                selected.mapNotNull { it.activity.totalBurnedKcal },
                decimals = 0,
            )
            appendLine()
        }

        if (selected.isEmpty()) {
            appendLine("NO COMPLETED DAYS ARE AVAILABLE FOR THE SELECTED PERIOD.")
        } else if (selected.size <= 21) {
            appendLine("DAILY VALUES:")
            appendLine(
                "date weight_kg intake_kcal total_burn_kcal steps active_kcal " +
                    "exercise_min sessions body_fat_pct lean_mass_kg"
            )
            selected.forEach { day ->
                appendLine(
                    "${day.day.format(iso)} " +
                        "${num(day.weight?.weightKg)} " +
                        "${num(day.nutrition?.kcal, 0)} " +
                        "${num(day.activity.totalBurnedKcal, 0)} " +
                        "${day.activity.steps?.toString() ?: "unavailable"} " +
                        "${num(day.activity.activeKcal, 0)} " +
                        "${num(day.activity.exerciseMinutes)} " +
                        "${day.activity.exerciseSessions.takeIf { day.activity.exerciseMinutes != null }?.toString() ?: "unavailable"} " +
                        "${num(day.body?.bodyFatPct)} " +
                        "${num(day.body?.leanMassKg)}"
                )
            }
        } else {
            appendLine("WEEKLY AGGREGATES (all selected source dates represented; means and totals use available days; coverage in steps_days/exercise_days):")
            appendLine(
                "week_start days weight_mean_kg intake_mean_kcal total_burn_mean_kcal " +
                    "steps_sum exercise_min_sum sessions body_fat_mean_pct lean_mass_mean_kg steps_days exercise_days"
            )
            selected
                .groupBy { it.day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
                .toSortedMap()
                .forEach { (week, days) ->
                    appendLine(
                        "${week.format(iso)} ${days.size} " +
                            "${num(days.mapNotNull { it.weight?.weightKg }.averageOrNull())} " +
                            "${num(days.mapNotNull { it.nutrition?.kcal }.averageOrNull(), 0)} " +
                            "${num(days.mapNotNull { it.activity.totalBurnedKcal }.averageOrNull(), 0)} " +
                            "${days.mapNotNull { it.activity.steps?.toDouble() }.sumOrUnavailable()} " +
                            "${days.mapNotNull { it.activity.exerciseMinutes }.sumOrUnavailable()} " +
                            "${days.filter { it.activity.exerciseMinutes != null }.map { it.activity.exerciseSessions.toDouble() }.sumOrUnavailable()} " +
                            "${num(days.mapNotNull { it.body?.bodyFatPct }.averageOrNull())} " +
                            "${num(days.mapNotNull { it.body?.leanMassKg }.averageOrNull())} " +
                            "${days.count { it.activity.steps != null }} ${days.count { it.activity.exerciseMinutes != null }}"
                    )
                }
        }
        appendLine()

        val weightSourceDays = selected.mapNotNull { it.weight?.source }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount()
        val bodySourceDays = selected.mapNotNull { it.body?.source }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount()
        val activitySourceDays = selected.mapNotNull { it.activity.source }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount()
        if (weightSourceDays.isNotEmpty() || bodySourceDays.isNotEmpty() || activitySourceDays.isNotEmpty()) {
            appendLine("OBSERVED SOURCE APPS (selected completed days only; nutrition sources are not part of daily aggregates):")
            fun sourceLines(counts: Map<String, Int>, kind: String) {
                counts.entries.sortedByDescending { it.value }.take(5).forEach { (source, days) ->
                    appendLine("$kind: $source ($days measured days)")
                }
            }
            sourceLines(weightSourceDays, "weight")
            sourceLines(bodySourceDays, "body")
            sourceLines(activitySourceDays, "activity")
        }
        val eligibleBmr = state.latestBmr?.takeIf { it.day < today && (start == null || !it.day.isBefore(start)) }
        if (eligibleBmr != null) {
            appendLine("Latest basal metabolic rate record in the selected period: ${num(eligibleBmr.kcalPerDay, 0)} kcal/day on ${eligibleBmr.day.format(iso)}.")
        }
        appendLine()

        appendLine("AVAILABLE METRICS:")
        appendLine(
            "This local snapshot contains weight, body composition, nutrition, steps, distance, " +
                "active calories, total burn and exercise sessions. Sleep, resting heart rate, HRV, " +
                "SpO2, blood pressure, lab results, lab context, shared notes and detailed workout heart rate " +
                "are not available from the local Health Connect cache and must be treated as unavailable rather " +
                "than zero unless a separate Zepp evidence section explicitly supplies workout tracks."
        )
    }

    private fun StringBuilder.bodyLine(label: String, values: List<Double>, unit: String) {
        if (values.isEmpty()) {
            appendLine("$label: no measurements.")
        } else {
            appendLine(
                "$label: ${values.size} measured days, mean ${num(values.average())} $unit, " +
                    "latest ${num(values.last())} $unit."
            )
        }
    }

    private fun StringBuilder.macroLine(label: String, values: List<Double>, unit: String) {
        if (values.isEmpty()) {
            appendLine("$label: no values.")
        } else {
            appendLine("$label: ${values.size} days with a value, mean ${num(values.average(), 0)} $unit.")
        }
    }

    private fun StringBuilder.summaryLine(label: String, values: List<Double>, unit: String) {
        if (values.isEmpty()) {
            appendLine("$label: no records.")
        } else {
            appendLine(
                "$label: ${values.size} days, total ${num(values.sum(), 0)} $unit, " +
                    "mean ${num(values.average(), 0)} $unit."
            )
        }
    }

    private fun StringBuilder.compareLine(
        label: String,
        previous: List<Double>,
        selected: List<Double>,
        decimals: Int = 1,
    ) {
        val priorMean = previous.averageOrNull()
        val selectedMean = selected.averageOrNull()
        val change = if (priorMean != null && selectedMean != null) selectedMean - priorMean else null
        appendLine(
            "$label prior_n=${previous.size} prior_mean=${num(priorMean, decimals)} " +
                "selected_n=${selected.size} selected_mean=${num(selectedMean, decimals)} " +
                "change_in_mean=${change?.let { signed(it, decimals) } ?: "unavailable"}"
        )
    }

    private fun sexLabel(sex: Sex): String = when (sex) {
        Sex.MALE -> "male"
        Sex.FEMALE -> "female"
        Sex.OTHER -> "other"
    }

    private fun List<Double>.sumOrUnavailable(): String = if (isEmpty()) "unavailable" else num(sum(), 0)

    private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else average()

    private fun num(value: Double?, decimals: Int = 1): String {
        if (value == null || !value.isFinite()) return "unavailable"
        return String.format(Locale.US, "%.${decimals}f", value)
    }

    private fun signed(value: Double, decimals: Int = 1): String =
        String.format(Locale.US, "%+.${decimals}f", value)
}
