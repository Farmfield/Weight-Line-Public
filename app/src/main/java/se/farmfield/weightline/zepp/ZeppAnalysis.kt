package se.farmfield.weightline.zepp

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

data class WorkloadBin(val start: Double, val duration: Double, val hr: Double?, val hrCoverage: Double,
    val speedKmh: Double?, val speedCoverage: Double, val grade: Double?, val stable: Boolean)
data class WorkoutAnalysis(val record: ZeppRecordedWorkout, val bins: List<WorkloadBin>,
    val hrCoverage: Double, val movingSeconds: Double?, val driftPercent: Double?,
    val detailsAvailable: Boolean = true, val issues: List<String> = emptyList())

/** Deterministic evidence for longitudinal interpretation, not a medical fitness score. */
object ZeppAnalysis {
    const val MAX_GAP_SECONDS = 5.0
    private data class Mean(val value: Double?, val seconds: Double)

    private fun lowerBound(samples: List<SensorValue>, time: Double): Int {
        var lo = 0
        var hi = samples.size
        while (lo < hi) {
            val middle = (lo + hi) ushr 1
            if (samples[middle].seconds < time) lo = middle + 1 else hi = middle
        }
        return lo
    }

    private fun window(samples: List<SensorValue>, start: Double, end: Double): List<SensorValue> =
        samples.subList(lowerBound(samples, start), lowerBound(samples, Math.nextUp(end)))

    private fun mean(samples: List<SensorValue>, start: Double, end: Double): Mean {
        var sum = 0.0
        var covered = 0.0
        val firstIndex = maxOf(0, lowerBound(samples, start) - 1)
        val lastIndex = minOf(samples.size - 1, lowerBound(samples, end))
        for (index in firstIndex until lastIndex) {
            val a = samples[index]
            val b = samples[index + 1]
            val seconds = b.seconds - a.seconds
            if (seconds <= 0 || seconds > MAX_GAP_SECONDS || a.value == null || b.value == null) continue
            val lo = maxOf(start, a.seconds)
            val hi = minOf(end, b.seconds)
            if (hi <= lo) continue
            val first = a.value + (b.value - a.value) * (lo - a.seconds) / seconds
            val last = a.value + (b.value - a.value) * (hi - a.seconds) / seconds
            covered += hi - lo
            sum += (first + last) / 2 * (hi - lo)
        }
        return Mean(if (covered > 0) sum / covered else null, covered)
    }

    private fun at(samples: List<SensorValue>, time: Double): Double? {
        val index = lowerBound(samples, time)
        samples.getOrNull(index)?.takeIf { it.seconds == time }?.let { return it.value }
        val before = samples.getOrNull(index - 1) ?: return null
        val after = samples.getOrNull(index) ?: return null
        val span = after.seconds - before.seconds
        val a = before.value ?: return null
        val b = after.value ?: return null
        if (span > MAX_GAP_SECONDS || span <= 0) return null
        return a + (b - a) * (time - before.seconds) / span
    }

    private fun median(values: List<Double>): Double? = values.sorted().takeIf { it.isNotEmpty() }?.let {
        if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2
    }

    fun analyze(record: ZeppRecordedWorkout): WorkoutAnalysis {
        val raw = record.tracks ?: return WorkoutAnalysis(record, emptyList(), 0.0, null, null, detailsAvailable = false)
        fun ordered(samples: List<SensorValue>) = samples.associateBy { it.seconds }.values.sortedBy { it.seconds }
        val tracks = raw.copy(heartRate = ordered(raw.heartRate), speed = ordered(raw.speed),
            distance = ordered(raw.distance), altitude = ordered(raw.altitude))
        val duration = record.workout.durationSeconds
        val bins = mutableListOf<WorkloadBin>()
        var start = 0.0
        while (start < duration) {
            val end = minOf(start + 60, duration)
            if (end - start < 30) break
            val hr = mean(tracks.heartRate, start, end)
            val speed = mean(tracks.speed, start, end)
            val head = median(window(tracks.altitude, start, start + 10).mapNotNull { it.value })
            val tail = median(window(tracks.altitude, end - 10, end).mapNotNull { it.value })
            val from = at(tracks.distance, start + 5)
            val to = at(tracks.distance, end - 5)
            val distance = if (from != null && to != null) to - from else null
            val covered = mean(tracks.altitude, start, end).seconds >= 0.8 * (end - start) &&
                mean(tracks.distance, start, end).seconds >= 0.8 * (end - start)
            val grade = if (covered && head != null && tail != null && distance != null && distance >= 30) {
                (100 * (tail - head) / distance).takeIf { abs(it) <= 30 }
            } else null
            val speeds = window(tracks.speed, start, end).mapNotNull { it.value }
            val stable = speeds.isNotEmpty() && speeds.max() - speeds.min() <= 0.7 && (speed.value ?: 0.0) >= 0.8
            bins += WorkloadBin(start, end - start, hr.value, hr.seconds / (end - start),
                speed.value?.times(3.6), speed.seconds / (end - start), grade, stable)
            start = end
        }
        val coverage = mean(tracks.heartRate, 0.0, duration).seconds / duration
        var moving = 0.0
        var speedObserved = 0.0
        for ((a, b) in tracks.speed.zipWithNext()) {
            val seconds = b.seconds - a.seconds
            if (seconds <= 0 || seconds > MAX_GAP_SECONDS || a.value == null || b.value == null) continue
            speedObserved += seconds
            if ((a.value + b.value) / 2 >= 0.35) moving += seconds
        }
        // Only a continuous, well-covered, flat, stable 15+ minute stretch is eligible.
        val eligible = bins.filter { it.start >= 180 && it.hr != null && it.hrCoverage >= 0.8 &&
            it.speedCoverage >= 0.8 && it.stable && it.grade != null && abs(it.grade) <= 2 }
        val runs = mutableListOf<MutableList<WorkloadBin>>()
        for (bin in eligible) {
            val last = runs.lastOrNull()?.lastOrNull()
            if (last == null || abs(last.start + last.duration - bin.start) > 0.01) runs += mutableListOf(bin)
            else runs.last() += bin
        }
        val stretch = runs.maxByOrNull { run -> run.sumOf { it.duration } }
        val drift = stretch?.takeIf { run ->
            run.sumOf { it.duration } >= 900 &&
                run.mapNotNull { it.speedKmh }.let { speeds -> speeds.isNotEmpty() && (speeds.max() - speeds.min()) / speeds.average() <= 0.10 }
        }?.let { run ->
            val middle = run.size / 2
            val first = weightedHr(run.take(middle))
            val second = weightedHr(run.drop(middle))
            if (first != null && second != null && first > 0) 100 * (second - first) / first else null
        }
        return WorkoutAnalysis(record.copy(tracks = null), bins, coverage,
            moving.takeIf { speedObserved / duration >= 0.8 }, drift, issues = tracks.issues)
    }

    private fun weightedHr(bins: List<WorkloadBin>): Double? {
        val present = bins.filter { it.hr != null }
        val seconds = present.sumOf { it.duration * it.hrCoverage }
        return if (seconds <= 0) null else present.sumOf { it.hr!! * it.duration * it.hrCoverage } / seconds
    }

    private fun terrain(grade: Double): String = when {
        grade < -6 -> "steep-downhill"
        grade < -2 -> "downhill"
        grade <= 2 -> "flat"
        grade <= 5 -> "uphill-2-to-5pct"
        grade <= 8 -> "uphill-5-to-8pct"
        else -> "uphill-over-8pct"
    }

    private fun stratum(analysis: WorkoutAnalysis, bin: WorkloadBin): String? {
        if (bin.start < 180 || !bin.stable || bin.hrCoverage < 0.8 || bin.speedCoverage < 0.8 ||
            bin.hr == null || bin.grade == null || bin.speedKmh == null) return null
        val speed = floor(bin.speedKmh * 2) / 2
        return "${analysis.record.workout.activity}|${terrain(bin.grade)}|${fmt(speed)}-${fmt(speed + 0.5)}km/h"
    }

    fun report(
        result: ZeppFetchResult, currentStart: Instant?, end: Instant, zone: ZoneId,
        weights: Map<LocalDate, Double> = emptyMap(), verbose: Boolean = true,
    ): String {
        val analyses = result.workouts
        val current = analyses.filter { currentStart == null || it.record.workout.start >= currentStart }
        val previous = analyses.filter { currentStart != null && it.record.workout.start < currentStart }
        return buildString {
            appendLine("ZEPP CLOUD WORKOUT EVIDENCE")
            appendLine("Selected workouts start within ${currentStart?.atZone(zone)?.toLocalDate() ?: "all available history"} through ${end.atZone(zone).toLocalDate()} (end exclusive), in $zone.")
            if (currentStart != null) {
                val startDate = currentStart.atZone(zone).toLocalDate()
                val days = java.time.temporal.ChronoUnit.DAYS.between(startDate, end.atZone(zone).toLocalDate())
                appendLine("Preceding comparison period: ${startDate.minusDays(days)} through $startDate (end exclusive). Its workouts are excluded from selected totals.")
            } else appendLine("All available history has no separate preceding period; assess covered weekly observations within the available history.")
            appendLine("Selected workouts=${current.size}; preceding comparison workouts=${previous.size}; failed detailed downloads across both windows=${result.failedDetails}.")
            appendLine("Separate Zepp representation of workouts already present in the workbook or Health Connect export: use as enrichment; never add its counts or calories to Health Connect totals.")
            appendLine("HR, speed, distance and elevation retain independent timestamps. Means below are time-weighted; gaps over ${MAX_GAP_SECONDS.toInt()} seconds are excluded, never bridged. No GPS coordinates are included.")
            appendLine("Gradient is a derived estimate from elevation and cumulative distance, smoothed with 10-second endpoint medians over approximately 60-second bins; it is not a direct inclinometer measurement.")
            appendLine("Moving time uses observed speed >=0.35 m/s and is available only with >=80% speed coverage. It is an estimate, not Zepp's official moving time.")
            appendLine("Workout summary HR/ascent/calories are manufacturer-reported; unavailable remains unavailable. Cardiac drift requires 15+ continuous flat/stable minutes after the first 3 minutes, >=80% coverage and <=10% speed variation.")
            appendLine()
            if (verbose) {
            appendLine("SELECTED WORKOUTS: date activity elapsed_min distance_km manufacturer_avg_hr manufacturer_peak_hr hr_coverage_pct observed_moving_min eligible_drift_pct closest_prior_weight_kg")
            for (analysis in current) {
                val w = analysis.record.workout
                val day = w.start.atZone(zone).toLocalDate()
                val weight = weights.filterKeys { it <= day && it >= day.minusDays(14) }.maxByOrNull { it.key }?.value
                appendLine("$day ${w.activity} ${fmt(w.durationSeconds / 60)} ${fmt(w.distanceMeters?.div(1000))} ${fmt(w.averageHeartRate)} ${fmt(w.maximumHeartRate)} ${fmt(analysis.hrCoverage * 100)} ${fmt(analysis.movingSeconds?.div(60))} ${fmt(analysis.driftPercent)} ${fmt(weight)}")
                analysis.issues.forEach { appendLine("  Data quality: $it") }
                if (!analysis.detailsAvailable) appendLine("  Detailed tracks unavailable; summary only.")
            }
            appendLine()
            }
            appendLine("COMPARABLE WORKLOAD BANDS (same activity, terrain category and 0.5 km/h speed band; these are not GPS-matched routes):")
            fun grouped(list: List<WorkoutAnalysis>): Map<String, List<WorkloadBin>> = list.flatMap { a ->
                a.bins.mapNotNull { bin -> stratum(a, bin)?.let { it to bin } }
            }.groupBy({ it.first }, { it.second })
            val nowBands = grouped(current)
            val oldBands = grouped(previous)
            appendLine("band selected_workouts selected_min selected_hr previous_workouts previous_min previous_hr hr_change_bpm")
            var matches = 0
            for ((key, nowBins) in nowBands.toSortedMap()) {
                val oldBins = oldBands[key].orEmpty()
                val nowSeconds = nowBins.sumOf { it.duration }
                val oldSeconds = oldBins.sumOf { it.duration }
                val nowHr = weightedHr(nowBins)
                val oldHr = weightedHr(oldBins)
                val delta = if (nowSeconds >= 300 && oldSeconds >= 300 && nowHr != null && oldHr != null) {
                    matches++; nowHr - oldHr
                } else null
                val nowCount = current.count { a -> a.bins.any { stratum(a, it) == key } }
                val oldCount = previous.count { a -> a.bins.any { stratum(a, it) == key } }
                appendLine("$key $nowCount ${fmt(nowSeconds / 60)} ${fmt(nowHr)} $oldCount ${fmt(oldSeconds / 60)} ${fmt(oldHr)} ${fmt(delta)}")
            }
            if (matches == 0 && currentStart != null) appendLine("No workload band has >=5 eligible minutes in both periods. A preceding-period HR change cannot be established; covered weekly observations may still support changes within the selected period.")
            appendLine()
            // Weekly observations support longer reports even when previous-period coverage is sparse.
            appendLine("WEEKLY OBSERVATIONS within selected period: week_start workload_band eligible_min mean_hr")
            val weekly = current.flatMap { a ->
                val day = a.record.workout.start.atZone(zone).toLocalDate()
                val week = day.minusDays((day.dayOfWeek.value - 1).toLong())
                a.bins.mapNotNull { bin -> stratum(a, bin)?.let { "$week $it" to bin } }
            }.groupBy({ it.first }, { it.second })
            for ((key, bins) in weekly.toSortedMap()) appendLine("$key ${fmt(bins.sumOf { it.duration } / 60)} ${fmt(weightedHr(bins))}")
            val periodDays = currentStart?.let { java.time.Duration.between(it, end).toDays() }
            if (verbose && periodDays != null && periodDays <= 14 && current.sumOf { it.bins.size } <= 1500) {
                appendLine()
                appendLine("SELECTED WORKOUT TIMELINES: local_start offset_min hr_bpm speed_kmh derived_grade_pct hr_coverage_pct")
                for (a in current) for (bin in a.bins) {
                    appendLine("${a.record.workout.start.atZone(zone).toOffsetDateTime()} ${fmt(bin.start / 60)} ${fmt(bin.hr)} ${fmt(bin.speedKmh)} ${fmt(bin.grade)} ${fmt(bin.hrCoverage * 100)}")
                }
            }
            if (verbose && periodDays != null && periodDays <= 14 && current.sumOf { it.bins.size } > 1500) appendLine("Minute timelines omitted due to size; all workout summaries and workload bands above are retained.")
            appendLine("INTERPRETATION: assess repeated changes in HR at similar pace/terrain and ability to sustain effort. Consider reduced body mass, temperature, medication changes, wrist-sensor artefacts and stop/start transitions. Do not equate lower HR with proven conditioning or calculate clinical VO2max. Post-exercise recovery is unavailable because these tracks end with the workout. Missing drift/gradient is not a normal result. Do not infer physiological recovery from missing data.")
        }
    }

    private fun fmt(value: Double?): String = if (value == null || !value.isFinite()) "unavailable" else String.format(Locale.US, "%.1f", value)
}
