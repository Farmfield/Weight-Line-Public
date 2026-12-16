package se.farmfield.weightline.domain

import java.time.LocalDate
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.TreeMap
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

enum class HistoryRange(val label: String, val days: Long?) {
    D7("7 days", 7),
    D14("14 days", 14),
    D30("30 days", 30),
    D90("90 days", 90),
    D180("180 days", 180),
    ALL("All", null),
}

object DailyAggregation {

    fun startDay(range: HistoryRange, today: LocalDate, earliest: LocalDate?): LocalDate {
        val days = range.days
        return if (days != null) {
            today.minusDays(days - 1)
        } else {
            earliest ?: today
        }
    }

    fun earliestDay(
        weights: List<WeighIn>,
        bodies: List<BodyMeasurement>,
        nutrition: List<NutritionEntry>,
        activity: List<ActivityRecord>,
    ): LocalDate? = sequenceOf(
        weights.minOfOrNull { it.day },
        bodies.minOfOrNull { it.day },
        nutrition.minOfOrNull { it.day },
        activity.minOfOrNull { it.day },
    ).filterNotNull().minOrNull()

    fun build(
        startDay: LocalDate,
        endDay: LocalDate,
        weights: List<WeighIn>,
        bodies: List<BodyMeasurement>,
        nutrition: List<NutritionEntry>,
        activity: List<ActivityRecord>,
        settings: AppSettings,
        currentWeightForEstimateKg: Double,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<DailyAggregate> {
        if (endDay.isBefore(startDay)) return emptyList()
        val weightByDay = WeightTrendEngine.dailyWeights(weights, settings.preferredWeightSource)
            .associateBy { it.day }
        val bodyByDay = dailyBodies(bodies, settings.preferredWeightSource).associateBy { it.day }
        val nutritionByDay = nutrition.groupBy { it.day }
        val activityByDay = splitActivity(normalizeActivity(activity), startDay, endDay, zone).groupBy { it.day }

        val days = ChronoUnit.DAYS.between(startDay, endDay).toInt().coerceAtLeast(0)
        return (0..days).map { offset ->
            val day = startDay.plusDays(offset.toLong())
            DailyAggregate(
                day = day,
                weight = weightByDay[day],
                body = bodyByDay[day],
                nutrition = nutritionForDay(day, nutritionByDay[day].orEmpty(), settings.preferredNutritionSource),
                activity = activityForDay(
                    day,
                    activityByDay[day].orEmpty(),
                    settings.preferredActivitySource,
                    weightByDay[day]?.weightKg ?: currentWeightForEstimateKg,
                ),
            )
        }
    }

    fun dailyBodies(records: List<BodyMeasurement>, preferredSource: String): List<DailyBody> {
        val filtered = if (preferredSource.isBlank()) records else records.filter { it.source == preferredSource }
        return filtered
            .groupBy { it.day }
            .map { (day, list) ->
                fun latest(type: BodyMetricType): BodyMeasurement? =
                    list.filter { it.type == type }.maxByOrNull { it.time }

                val fat = latest(BodyMetricType.BODY_FAT_PCT)
                val lean = latest(BodyMetricType.LEAN_MASS_KG)
                val water = latest(BodyMetricType.BODY_WATER_KG)
                val bone = latest(BodyMetricType.BONE_MASS_KG)
                DailyBody(
                    day = day,
                    bodyFatPct = fat?.value,
                    leanMassKg = lean?.value,
                    bodyWaterKg = water?.value,
                    boneMassKg = bone?.value,
                    source = (fat ?: lean ?: water ?: bone)?.source,
                )
            }
            .sortedBy { it.day }
    }

    fun nutritionForDay(day: LocalDate, records: List<NutritionEntry>, preferredSource: String): DailyNutrition? {
        if (records.isEmpty()) return null
        val selected = if (preferredSource.isNotBlank()) {
            records.filter { it.source == preferredSource }
        } else {
            dedupeNutrition(records)
        }
        if (selected.isEmpty()) return null

        val kcals = selected.mapNotNull { it.kcal }
        val proteins = selected.mapNotNull { it.proteinG }
        val carbs = selected.mapNotNull { it.carbsG }
        val fats = selected.mapNotNull { it.fatG }
        val energyPartial = selected.any { it.kcal == null }
        val macrosPartial = selected.any { it.proteinG == null || it.carbsG == null || it.fatG == null }

        return DailyNutrition(
            day = day,
            kcal = kcals.takeIf { it.isNotEmpty() }?.sum(),
            proteinG = proteins.takeIf { it.isNotEmpty() }?.sum(),
            carbsG = carbs.takeIf { it.isNotEmpty() }?.sum(),
            fatG = fats.takeIf { it.isNotEmpty() }?.sum(),
            entryCount = selected.size,
            energyPartial = energyPartial,
            macrosPartial = macrosPartial,
        )
    }

    /**
     * Health Connect can contain mirrored copies of a meal written by more than one app.
     * Preferred sources bypass this and are shown verbatim. In automatic mode mirrored
     * records across different sources are matched one-to-one in deterministic time/source/id
     * order while repeated identical servings within one source are preserved. When a short
     * time cluster has several sources, the source with the most servings represents the
     * cluster (ties resolved by source name), which is independent of input ordering.
     */
    fun dedupeNutrition(records: List<NutritionEntry>): List<NutritionEntry> =
        dedupeMirrored(
            records = records,
            timeMs = { it.time.toEpochMilli() },
            source = { it.source },
            id = { it.recordId },
            maxGapMs = 120_000L,
            sameObservation = ::sameNutrition,
        )

    /**
     * Deterministic mirrored-record deduplication. Records are sorted by time, source and
     * record id; only different-source pairs close in time can be mirror duplicates. Each
     * source keeps its own repeated records unless another source introduces fewer copies.
     */
    private fun <T> dedupeMirrored(
        records: List<T>,
        timeMs: (T) -> Long,
        source: (T) -> String,
        id: (T) -> String,
        maxGapMs: Long,
        sameObservation: (T, T) -> Boolean,
    ): List<T> {
        if (records.size < 2) return records
        val sorted = records.sortedWith(compareBy<T>({ timeMs(it) }, { source(it) }, { id(it) }))
        val parent = IntArray(sorted.size) { it }
        fun find(value: Int): Int {
            var root = value
            while (parent[root] != root) root = parent[root]
            var cursor = value
            while (parent[cursor] != root) {
                val next = parent[cursor]
                parent[cursor] = root
                cursor = next
            }
            return root
        }
        fun union(a: Int, b: Int) {
            val rootA = find(a)
            val rootB = find(b)
            if (rootA != rootB) parent[maxOf(rootA, rootB)] = minOf(rootA, rootB)
        }
        for (index in sorted.indices) {
            var other = index - 1
            while (other >= 0 && timeMs(sorted[index]) - timeMs(sorted[other]) <= maxGapMs) {
                if (source(sorted[other]) != source(sorted[index]) &&
                    sameObservation(sorted[other], sorted[index])
                ) {
                    union(index, other)
                }
                other--
            }
        }
        val components = LinkedHashMap<Int, MutableList<Int>>()
        for (index in sorted.indices) {
            components.getOrPut(find(index)) { mutableListOf() }.add(index)
        }
        val kept = BooleanArray(sorted.size)
        for (indices in components.values) {
            val bySource = indices.groupBy { source(sorted[it]) }
            if (bySource.size == 1) {
                indices.forEach { kept[it] = true }
            } else {
                val maxCount = bySource.values.maxOf { it.size }
                val winningSource = bySource.filterValues { it.size == maxCount }.keys.min()
                bySource.getValue(winningSource).forEach { kept[it] = true }
            }
        }
        return sorted.filterIndexed { index, _ -> kept[index] }
    }

    private fun sameNutrition(a: NutritionEntry, b: NutritionEntry): Boolean {
        val kcalMatches = when {
            a.kcal != null && b.kcal != null -> abs(a.kcal - b.kcal) <= 1.0
            a.kcal == null && b.kcal == null -> true
            else -> false
        }
        if (!kcalMatches) return false
        if (a.mealName.isNullOrBlank() && a.proteinG == null && a.carbsG == null && a.fatG == null && a.fiberG == null) return false
        // Equal calories alone are not evidence of a mirrored meal.
        if (a.mealName?.trim()?.lowercase() != b.mealName?.trim()?.lowercase()) return false
        if (a.mealType != b.mealType) return false
        if (a.kcal == null && a.proteinG == null && a.carbsG == null && a.fatG == null) return false
        return numberMatches(a.proteinG, b.proteinG) &&
            numberMatches(a.carbsG, b.carbsG) &&
            numberMatches(a.fatG, b.fatG) && numberMatches(a.fiberG, b.fiberG)
    }

    private fun numberMatches(a: Double?, b: Double?): Boolean =
        when {
            a != null && b != null -> abs(a - b) <= 0.5
            a == null && b == null -> true
            else -> false
        }

    fun activityForDay(
        day: LocalDate,
        records: List<ActivityRecord>,
        preferredSource: String,
        currentWeightKg: Double,
    ): DailyActivity {
        if (records.isEmpty()) return DailyActivity(day)

        fun metric(type: ActivityType): List<ActivityRecord> {
            val typed = records.filter { it.type == type }
            if (typed.isEmpty()) return emptyList()
            if (preferredSource.isNotBlank()) return typed.filter { it.source == preferredSource }
            return typed.groupBy { it.source }
                .maxByOrNull { (_, sourceRecords) -> nonOverlappingTotal(sourceRecords) }
                ?.value
                .orEmpty()
        }

        val stepsRecords = metric(ActivityType.STEPS)
        val distanceRecords = metric(ActivityType.DISTANCE_M)
        val activeRecords = metric(ActivityType.ACTIVE_KCAL)
        val totalRecords = metric(ActivityType.TOTAL_BURNED_KCAL)

        val steps = stepsRecords.takeIf { it.isNotEmpty() }?.let { nonOverlappingTotal(it).roundToLong() }
        val distanceKm = distanceRecords.takeIf { it.isNotEmpty() }?.let { nonOverlappingTotal(it) / 1000.0 }
        val measuredActive = activeRecords.takeIf { it.isNotEmpty() }?.let { nonOverlappingTotal(it) }
        val totalBurned = totalRecords.takeIf { it.isNotEmpty() }?.let { nonOverlappingTotal(it) }

        val sessions = exerciseSessions(records, preferredSource)
        val sessionMinutes = sessions.sumOf { session ->
            max(0.0, ChronoUnit.SECONDS.between(session.time, session.endTime) / 60.0)
        }.takeIf { sessions.isNotEmpty() }

        val estimatedActive = when {
            measuredActive != null -> null
            distanceKm != null -> distanceKm * currentWeightKg * 0.5
            steps != null -> steps * 0.00075 * currentWeightKg * 0.5
            else -> null
        }
        val activeKcal = measuredActive ?: estimatedActive
        val source = activeRecords.firstOrNull()?.source
            ?: stepsRecords.firstOrNull()?.source
            ?: distanceRecords.firstOrNull()?.source
            ?: sessions.firstOrNull()?.source
            ?: if (preferredSource.isNotBlank()) preferredSource else null

        return DailyActivity(
            day = day,
            steps = steps,
            distanceKm = distanceKm,
            activeKcal = activeKcal,
            activeKcalEstimated = measuredActive == null && estimatedActive != null,
            totalBurnedKcal = totalBurned,
            exerciseMinutes = sessionMinutes,
            exerciseSessions = sessions.sumOf { it.value.toInt() },
            source = source,
        )
    }

    private fun exerciseSessions(records: List<ActivityRecord>, preferredSource: String): List<ActivityRecord> {
        val sessions = records.filter { it.type == ActivityType.EXERCISE }.let {
            if (preferredSource.isBlank()) it else it.filter { session -> session.source == preferredSource }
        }
        return dedupeMirrored(
            records = sessions,
            timeMs = { it.time.toEpochMilli() },
            source = { it.source },
            id = { it.recordId },
            maxGapMs = 180_000L,
            sameObservation = ::mirroredExercise,
        )
    }

    /**
     * Mirrored workouts must be close in both start and end time, share the same exercise
     * type and overlap strongly (relative to the longer session). Distinct adjacent short
     * sessions have no overlap and are never merged.
     */
    private fun mirroredExercise(a: ActivityRecord, b: ActivityRecord): Boolean {
        if (a.source == b.source) return false
        if (a.exerciseType != b.exerciseType) return false
        val aStart = a.time.toEpochMilli()
        val aEnd = a.endTime.toEpochMilli()
        val bStart = b.time.toEpochMilli()
        val bEnd = b.endTime.toEpochMilli()
        if (abs(aStart - bStart) > 180_000L) return false
        if (abs(aEnd - bEnd) > 300_000L) return false
        val aDuration = aEnd - aStart
        val bDuration = bEnd - bStart
        if (aDuration <= 0L || bDuration <= 0L) return false
        val overlap = minOf(aEnd, bEnd) - maxOf(aStart, bStart)
        if (overlap <= 0L) return false
        val longer = maxOf(aDuration, bDuration).toDouble()
        return overlap.toDouble() / longer >= 0.75
    }

    /**
     * Totals activity over the union of its intervals.
     *
     * Nested intervals are treated as duplicates: the outer interval is kept and receives the
     * larger value. Partially overlapping intervals are preserved by taking the highest
     * activity rate in each covered time segment, which avoids both double-counting and the
     * old behaviour of discarding a distinct partially overlapping interval.
     */
    private fun nonOverlappingTotal(records: List<ActivityRecord>): Double =
        if (records.none { it.endTime.isAfter(it.time) }) records.maxOfOrNull { it.value } ?: 0.0
        else unionSegments(records).sumOf { it.value }

    private fun unionSegments(records: List<ActivityRecord>): List<ActivityInterval> {
        val intervals = records.mapNotNull { record ->
            val start = record.time.toEpochMilli()
            val end = if (record.endTime.isAfter(record.time)) {
                record.endTime.toEpochMilli()
            } else {
                start
            }
            if (end > start) ActivityInterval(start, end, record.value) else null
        }
        if (intervals.isEmpty()) return emptyList()

        // Sort outer intervals first. A nested duplicate is absorbed by the enclosing
        // interval with the furthest end. This is deterministic even with shuffled input.
        val kept = mutableListOf<ActivityInterval>()
        for (interval in intervals.sortedWith(compareBy<ActivityInterval> { it.start }.thenByDescending { it.end })) {
            val outer = kept.lastOrNull()
            if (outer != null && interval.end <= outer.end) {
                kept[kept.lastIndex] = outer.copy(value = max(outer.value, interval.value))
            } else {
                kept += interval
            }
        }

        data class Event(val time: Long, val rate: Double, val delta: Int)
        val events = kept.flatMap {
            val rate = it.value / (it.end - it.start)
            listOf(Event(it.start, rate, 1), Event(it.end, rate, -1))
        }.sortedBy { it.time }
        val rates = TreeMap<Double, Int>()
        val segments = mutableListOf<ActivityInterval>()
        var previous = events.first().time
        for (event in events) {
            if (event.time > previous && rates.isNotEmpty()) {
                val rate = rates.lastKey()
                val value = (event.time - previous) * rate
                val last = segments.lastOrNull()
                val lastRate = last?.takeIf { it.end > it.start }?.let { it.value / (it.end - it.start) }
                if (last != null && last.end == previous && lastRate != null &&
                    abs(lastRate - rate) < 1e-9
                ) {
                    segments[segments.lastIndex] = last.copy(end = event.time, value = last.value + value)
                } else {
                    segments += ActivityInterval(previous, event.time, value)
                }
            }
            val count = (rates[event.rate] ?: 0) + event.delta
            if (count == 0) rates.remove(event.rate) else rates[event.rate] = count
            previous = event.time
        }
        return segments
    }

    // Resolve overlap on original intervals before clipping at midnight: clipping first
    // could make two distinct crossing intervals look like nested duplicates.
    private fun normalizeActivity(records: List<ActivityRecord>): List<ActivityRecord> =
        records.groupBy { it.type to it.source }.flatMap { (key, group) ->
            if (key.first == ActivityType.EXERCISE) group else {
                val segments = unionSegments(group)
                if (segments.isEmpty()) group else segments.map { segment ->
                    group.first().copy(time = Instant.ofEpochMilli(segment.start),
                        endTime = Instant.ofEpochMilli(segment.end), value = segment.value)
                }
            }
        }

    /** Allocate interval totals by elapsed time, using local midnight (including DST).
     * Exercise duration spans days, but its session count belongs only to its start day.
     */
    internal fun splitActivity(
        records: List<ActivityRecord>, start: LocalDate, end: LocalDate, zone: ZoneId,
    ): List<ActivityRecord> = buildList {
        val windowStart = start.atStartOfDay(zone).toInstant()
        val windowEnd = end.plusDays(1).atStartOfDay(zone).toInstant()
        for (record in records) {
            val originalDay = record.time.atZone(zone).toLocalDate()
            if (!record.endTime.isAfter(record.time)) {
                if (originalDay in start..end) add(record.copy(day = originalDay))
                continue
            }
            var cursor = maxOf(record.time, windowStart)
            val limit = minOf(record.endTime, windowEnd)
            val seconds = Duration.between(record.time, record.endTime).toNanos().toDouble()
            while (cursor < limit) {
                val day = cursor.atZone(zone).toLocalDate()
                val next = minOf(limit, day.plusDays(1).atStartOfDay(zone).toInstant())
                val value = if (record.type == ActivityType.EXERCISE) {
                    if (day == originalDay) record.value else 0.0
                } else if (record.type == ActivityType.STEPS) {
                    // Round cumulative counts, so an odd total is conserved across days.
                    val from = record.value * Duration.between(record.time, cursor).toNanos() / seconds
                    val to = record.value * Duration.between(record.time, next).toNanos() / seconds
                    (to.roundToLong() - from.roundToLong()).toDouble()
                } else {
                    record.value * Duration.between(cursor, next).toNanos() / seconds
                }
                add(record.copy(time = cursor, endTime = next, day = day, value = value))
                cursor = next
            }
        }
    }

    fun completeEnergyDays(series: List<DailyAggregate>, today: LocalDate): List<DailyAggregate> =
        series.filter {
            it.day.isBefore(today) && it.nutrition?.kcal != null &&
                !it.nutrition.energyPartial && it.activity.activeKcal != null
        }

    private data class ActivityInterval(
        val start: Long,
        val end: Long,
        val value: Double,
    )

    /** Daily energy values for charts. Missing input stays null. */
    fun energyForDay(item: DailyAggregate, settings: AppSettings): EnergyBalance {
        return EnergyBalanceEngine.calculate(
            EnergyInput(
                baselineExpenditureKcal = settings.baselineExpenditureKcal,
                intakeTargetKcal = settings.intakeTargetKcal,
                intakeKcal = item.nutrition?.kcal,
                additionalExerciseKcal = item.activity.activeKcal,
                correctionFactor = settings.correctionFactorClamped,
                elapsedDayFraction = 1.0,
            )
        )
    }

    fun average(values: List<Double?>): Double? {
        val present = values.filterNotNull()
        return present.takeIf { it.isNotEmpty() }?.average()
    }
}
