package se.farmfield.weightline.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

object MaintenanceEngine {

    fun analyse(series: List<DailyAggregate>, settings: AppSettings, today: LocalDate): MaintenanceStatus {
        val daily = series.mapNotNull { item ->
            item.weight?.let { DailyWeight(it.day, it.weightKg, it.source, it.time) }
        }
        val rolling = WeightTrendEngine.rollingAverageSeries(daily)
        val avg = WeightTrendEngine.rollingAverage(daily.associate { it.day to it.weightKg }, today)
        val completed = DailyAggregation.completeEnergyDays(
            series.filter { !it.day.isBefore(today.minusDays(7)) }, today,
        )
        val balances = completed.map { DailyAggregation.energyForDay(it, settings) }
        val intake = completed.mapNotNull { it.nutrition?.kcal }.takeIf { it.isNotEmpty() }?.average()
        val deficits = balances.mapNotNull { it.currentEstimatedDeficitKcal }
            .takeIf { it.isNotEmpty() }?.average()
        val expenditures = balances.mapNotNull { it.totalEstimatedExpenditureKcal }
            .takeIf { it.isNotEmpty() }?.average()
        val lower = settings.maintenanceLowerKg
        val upper = settings.maintenanceUpperKg
        val range = (upper - lower).takeIf { it > 0.05 } ?: 1.0
        val position = avg?.let { ((it - lower) / range).toFloat() }
        val above = avg != null && avg > upper
        val below = avg != null && avg < lower
        val outside = above || below

        var sustained = 0
        if (outside) {
            for (offset in 0..20) {
                val day = today.minusDays(offset.toLong())
                val dayAvg = rolling[day] ?: break
                val isOutside = dayAvg > upper || dayAvg < lower
                if (isOutside) sustained++ else break
            }
        }

        val regression = WeightTrendEngine.weeklyRate(daily, today)
        return MaintenanceStatus(
            lowerKg = lower,
            upperKg = upper,
            average7Kg = avg,
            latestKg = series.lastOrNull { it.weight != null }?.weight?.weightKg,
            position = position?.coerceIn(-0.25f, 1.25f),
            aboveRange = above,
            belowRange = below,
            sustainedOutsideDays = sustained,
            trendKgPerWeek = regression?.slopePerDay?.times(7.0),
            averageIntakeKcal = intake,
            averageDeficitKcal = deficits,
            averageExpenditureKcal = expenditures,
        )
    }

    fun daysUntilToday(firstDay: LocalDate?, today: LocalDate): Int =
        if (firstDay == null) 0 else (ChronoUnit.DAYS.between(firstDay, today) + 1).toInt()
}
