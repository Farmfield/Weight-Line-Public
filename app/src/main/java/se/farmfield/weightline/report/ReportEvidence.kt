package se.farmfield.weightline.report

import org.json.JSONArray
import java.time.LocalDate

/**
 * Observation-based evidence for the report generation guard. Dates, metadata rows,
 * coverage counters and empty placeholder rows are not evidence; measured zero values
 * are valid observations.
 */
object ReportEvidence {
    private val DAILY_METADATA = setOf("date", "timezone", "last_synced_at", "source_apps")
    private val DAILY_COUNT_COLUMNS = setOf(
        "weigh_in_count",
        "hr_samples_count",
        "workout_count",
        "workout_distance_sessions_count",
        "workout_energy_sessions_count",
    )
    private val MEASUREMENT_METADATA = setOf(
        "record_id", "type", "start_utc", "end_utc", "local_date", "date", "source_app", "name",
        "timezone", "last_synced_at", "exercise_type",
    )
    private val SUPPORTED_MEASUREMENT_TYPES = setOf(
        "nutrition", "sleep", "blood_pressure", "bp", "weight", "hrv", "resting_hr",
        "spo2", "body_fat", "body_water", "lean_mass", "bone_mass", "height", "bmr", "exercise",
    )
    private val WORKOUT_OBSERVATION_COLUMNS = setOf(
        "elapsed_min", "distance_km", "active_kcal", "hr_avg_bpm", "hr_min_bpm", "hr_max_bpm",
    )

    fun hasEvidence(
        daily: JSONArray?,
        workouts: JSONArray?,
        measurements: JSONArray?,
        labs: JSONArray?,
        start: LocalDate?,
        end: LocalDate,
    ): Boolean {
        fun selected(day: LocalDate) = day < end && (start == null || !day.isBefore(start))
        return dailyObservation(daily, ::selected) ||
            measurementObservation(measurements, ::selected) ||
            workoutsObservation(workouts, ::selected) ||
            labsObservation(labs, ::selected)
    }

    private fun headers(rows: JSONArray?): Map<String, Int>? {
        if (rows == null || rows.length() == 0) return null
        val header = rows.optJSONArray(0) ?: return null
        val map = LinkedHashMap<String, Int>()
        for (index in 0 until header.length()) {
            val name = header.optString(index).trim()
            if (name.isNotEmpty() && name !in map) map[name] = index
        }
        return map
    }

    private fun cell(row: JSONArray, index: Int?): String {
        if (index == null || index < 0 || index >= row.length() || row.isNull(index)) return ""
        return row.optString(index).trim()
    }

    private fun number(raw: String): Boolean {
        if (raw.isEmpty()) return false
        val value = raw.toDoubleOrNull() ?: return false
        return value.isFinite()
    }

    private fun date(raw: String): LocalDate? = HealthRecordBuilder.date(raw)

    private fun isDailyCountColumn(name: String): Boolean =
        name in DAILY_COUNT_COLUMNS || name.endsWith("_records_count") || name.endsWith("_readings_count")

    private fun dailyObservation(rows: JSONArray?, selected: (LocalDate) -> Boolean): Boolean {
        val headers = headers(rows) ?: return false
        val dateIndex = headers["date"] ?: return false
        val observationColumns = headers.filterKeys { it !in DAILY_METADATA && !isDailyCountColumn(it) }.values
        if (observationColumns.isEmpty()) return false
        for (index in 1 until rows!!.length()) {
            val row = rows.optJSONArray(index) ?: continue
            val day = date(cell(row, dateIndex)) ?: continue
            if (!selected(day)) continue
            if (observationColumns.any { column -> number(cell(row, column)) }) return true
        }
        return false
    }

    private fun measurementObservation(rows: JSONArray?, selected: (LocalDate) -> Boolean): Boolean {
        val headers = headers(rows) ?: return false
        val dateIndex = headers["local_date"] ?: headers["date"] ?: return false
        val typeIndex = headers["type"] ?: return false
        val valueColumns = headers.filterKeys { it !in MEASUREMENT_METADATA }.values
        val nameIndex = headers["name"]
        for (index in 1 until rows!!.length()) {
            val row = rows.optJSONArray(index) ?: continue
            val day = date(cell(row, dateIndex)) ?: continue
            if (!selected(day)) continue
            val type = cell(row, typeIndex).lowercase()
            if (type !in SUPPORTED_MEASUREMENT_TYPES) continue
            if (type == "nutrition" && cell(row, nameIndex).isNotEmpty()) return true
            if (valueColumns.any { column -> number(cell(row, column)) }) return true
        }
        return false
    }

    private fun workoutsObservation(rows: JSONArray?, selected: (LocalDate) -> Boolean): Boolean {
        val headers = headers(rows) ?: return false
        val dateIndex = headers["local_date"] ?: headers["date"] ?: return false
        val valueColumns = WORKOUT_OBSERVATION_COLUMNS.mapNotNull { headers[it] }
        if (valueColumns.isEmpty()) return false
        for (index in 1 until rows!!.length()) {
            val row = rows.optJSONArray(index) ?: continue
            val day = date(cell(row, dateIndex)) ?: continue
            if (!selected(day)) continue
            if (valueColumns.any { column -> number(cell(row, column)) }) return true
        }
        return false
    }

    private fun labsObservation(rows: JSONArray?, selected: (LocalDate) -> Boolean): Boolean {
        val headers = headers(rows) ?: return false
        val dateIndex = headers["sample_date"] ?: return false
        val otherColumns = headers.filterKeys { it != "sample_date" }.values
        for (index in 1 until rows!!.length()) {
            val row = rows.optJSONArray(index) ?: continue
            val day = date(cell(row, dateIndex)) ?: continue
            if (!selected(day)) continue
            if (otherColumns.any { column -> cell(row, column).isNotEmpty() }) return true
        }
        return false
    }
}

/** The final guard before a prepared report is sent to ChatGPT. */
object ReportGenerationGuard {
    fun hasUsableEvidence(
        hasWorkbookObservation: Boolean,
        hasSelectedZeppWorkout: Boolean,
        selectedSleepNights: Int,
    ): Boolean = hasWorkbookObservation || hasSelectedZeppWorkout || selectedSleepNights > 0
}
