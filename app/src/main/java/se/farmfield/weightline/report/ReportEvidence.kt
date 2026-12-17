package se.farmfield.weightline.report

import org.json.JSONArray
import java.time.LocalDate

/**
 * Observation-based evidence for the report generation guard. Dates, metadata rows,
 * coverage counters and empty placeholder rows are not evidence; measured zero values
 * are valid observations.
 */
object ReportEvidence {
    /**
     * Explicit allowlists of fields that actually reach the generated report. Unknown extra
     * columns, metadata, coverage counters and unsupported measurement types never count.
     */
    private val DAILY_OBSERVATION_FIELDS = setOf(
        "sleep_min", "sleep_session_min", "deep_min", "light_min", "rem_min", "awake_min",
        "hr_avg_bpm", "hr_min_bpm", "hr_max_bpm", "resting_hr_bpm", "steps", "hrv_rmssd_ms",
        "weight_kg", "kcal_in", "kcal_out", "workout_elapsed_min", "distance_km", "active_kcal",
        "exercise_min", "workout_distance_km", "workout_active_kcal", "spo2_avg_pct",
        "bp_sys_mmHg", "bp_dia_mmHg", "body_fat_pct", "body_water_kg", "lean_mass_kg",
        "protein_g", "carbs_g", "fat_g", "fiber_g", "sugar_g", "bone_mass_kg", "fat_mass_kg",
        "body_water_pct",
    )
    private val MEASUREMENT_OBSERVATION_FIELDS = mapOf(
        "nutrition" to setOf("kcal", "protein_g", "carbs_g", "fat_g", "fiber_g", "sugar_g"),
        "sleep" to setOf("sleep_min", "sleep_session_min", "deep_min", "light_min", "rem_min", "awake_min"),
        "blood_pressure" to setOf("sys_mmHg", "dia_mmHg"),
        "bp" to setOf("sys_mmHg", "dia_mmHg"),
    )
    private val WORKOUT_OBSERVATION_FIELDS = setOf("elapsed_min", "distance_km", "active_kcal", "hr_avg_bpm")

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

    private fun dailyObservation(rows: JSONArray?, selected: (LocalDate) -> Boolean): Boolean {
        val headers = headers(rows) ?: return false
        val dateIndex = headers["date"] ?: return false
        val observationColumns = headers.keys.filter { it in DAILY_OBSERVATION_FIELDS }.mapNotNull { headers[it] }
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
        val nameIndex = headers["name"]
        for (index in 1 until rows!!.length()) {
            val row = rows.optJSONArray(index) ?: continue
            val day = date(cell(row, dateIndex)) ?: continue
            if (!selected(day)) continue
            val type = cell(row, typeIndex).lowercase()
            val fields = MEASUREMENT_OBSERVATION_FIELDS[type] ?: continue
            if (type == "nutrition" && cell(row, nameIndex).isNotEmpty()) return true
            if (fields.any { field -> headers[field]?.let { column -> number(cell(row, column)) } == true }) return true
        }
        return false
    }

    private fun workoutsObservation(rows: JSONArray?, selected: (LocalDate) -> Boolean): Boolean {
        val headers = headers(rows) ?: return false
        val dateIndex = headers["local_date"] ?: headers["date"] ?: return false
        val valueColumns = WORKOUT_OBSERVATION_FIELDS.mapNotNull { headers[it] }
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
