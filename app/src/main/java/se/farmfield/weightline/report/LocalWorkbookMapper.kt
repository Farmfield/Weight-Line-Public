package se.farmfield.weightline.report

import org.json.JSONArray
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CancellationException

/**
 * Pure mapping from the local Health Bridge Public workbook to the report snapshot input.
 * Daily is required; Measurements and Workouts are optional. Weekly and Read Me are ignored.
 * Labs, lab context and shared cloud notes do not exist in the public workbook and stay null/empty.
 */
object LocalWorkbookMapper {
    const val DAILY = "Daily"
    const val MEASUREMENTS = "Measurements"
    const val WORKOUTS = "Workouts"
    const val READ_ME = "Read Me"
    const val WEEKLY = "Weekly"
    const val TIMEZONE = "timezone"

    /** Worksheet names needed to build a report. */
    val REPORT_SHEETS: Set<String> = setOf(DAILY, MEASUREMENTS, WORKOUTS)

    /** Result of the shared validation used by Settings inspection and report generation. */
    data class ValidatedWorkbook(
        val sheets: List<String>,
        val dailyRows: Int,
        val zone: ZoneId,
    )

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw CancellationException()
    }

    private fun rowsToJson(row: List<String>): JSONArray {
        val array = JSONArray()
        row.forEach { array.put(it) }
        return array
    }

    /**
     * Resolves the export time zone from the workbook timezone column (Daily, then Workouts).
     * Falls back to the device zone when no timezone cell is present, matching the local report fallback.
     */
    fun resolveZone(workbook: XlsxWorkbook): ZoneId = resolveZone(workbook.sheet(DAILY), workbook.sheet(WORKOUTS))

    fun resolveZone(daily: List<List<String>>?, workouts: List<List<String>>?): ZoneId {
        var zone: ZoneId? = null
        fun scan(rows: List<List<String>>?) {
            if (rows.isNullOrEmpty()) return
            val header = rows[0].map { it.trim() }
            val timezoneIndex = header.indexOf(TIMEZONE)
            if (timezoneIndex < 0) return
            for (index in 1 until rows.size) {
                checkInterrupted()
                val raw = rows[index].getOrNull(timezoneIndex)?.trim().orEmpty()
                if (raw.isEmpty()) continue
                val parsed = try {
                    ZoneId.of(raw)
                } catch (_: Exception) {
                    throw ReportSourceException("The health workbook has an invalid export time zone ($raw). No report was generated.")
                }
                val existing = zone
                if (existing != null && existing != parsed) {
                    throw ReportSourceException("The health workbook mixes export time zones (${existing.id} and ${parsed.id}). No report was generated.")
                }
                zone = parsed
            }
        }
        scan(daily)
        scan(workouts)
        return zone ?: ZoneId.systemDefault()
    }

    /**
     * Applies the same prefetch window and completed-day cutoff as the private report source:
     * rows at or after [end] (today in the workbook zone) are excluded, and only rows inside the
     * selected period plus the preceding comparison period are kept. Header rows stay first.
     */
    internal fun selectTable(
        rows: List<List<String>>?,
        name: String,
        dateColumn: String?,
        required: Boolean,
        end: LocalDate,
        first: LocalDate?,
    ): JSONArray? {
        if (rows == null) {
            if (required) throw ReportSourceException("Required $name sheet is missing from the health workbook. No report was generated.")
            return null
        }
        if (rows.isEmpty()) {
            throw ReportSourceException("The $name sheet is empty; expected a header row. No report was generated.")
        }
        val header = rows[0]
        val result = JSONArray()
        result.put(rowsToJson(header))
        var dateIndex = -1
        if (dateColumn != null) {
            dateIndex = header.indexOfFirst { it.trim() == dateColumn }
            if (dateIndex < 0) throw ReportSourceException("$name has no $dateColumn column. No report was generated.")
        }
        for (index in 1 until rows.size) {
            checkInterrupted()
            val row = rows[index]
            val day = if (dateIndex >= 0) HealthRecordBuilder.date(row.getOrNull(dateIndex).orEmpty()) else null
            val inWindow = day != null && day < end && (first == null || !day.isBefore(first))
            val invalidNonBlank = day == null && row.any { it.isNotBlank() }
            if (dateColumn == null || inWindow || invalidNonBlank) result.put(rowsToJson(row))
        }
        return result
    }

    /**
     * Validates the sheets and headers that report generation requires and resolves the
     * workbook timezone from Daily and Workouts. Inspection and generation both use this routine
     * so Settings cannot report a workbook as valid that generation would later reject.
     */
    fun validate(workbook: XlsxWorkbook): ValidatedWorkbook {
        val dailyRows = workbook.sheet(DAILY)
            ?: throw ReportSourceException("Required Daily sheet is missing from the health workbook. No report was generated.")
        if (dailyRows.isEmpty()) {
            throw ReportSourceException("The Daily sheet is empty; expected a header row. No report was generated.")
        }
        validateHeaders(DAILY, dailyRows[0], listOf("date"))
        workbook.sheet(MEASUREMENTS)?.let { rows ->
            if (rows.isEmpty()) {
                throw ReportSourceException("The Measurements sheet is empty; expected a header row. No report was generated.")
            }
            validateHeaders(MEASUREMENTS, rows[0], listOf("local_date", "type"))
        }
        workbook.sheet(WORKOUTS)?.let { rows ->
            if (rows.isEmpty()) {
                throw ReportSourceException("The Workouts sheet is empty; expected a header row. No report was generated.")
            }
            validateHeaders(WORKOUTS, rows[0], listOf("local_date"))
        }
        val zone = resolveZone(workbook)
        return ValidatedWorkbook(workbook.sheetNames, (dailyRows.size - 1).coerceAtLeast(0), zone)
    }

    /**
     * Validates mandatory columns and rejects duplicate non-empty headers exactly as the
     * snapshot reader does later, so inspection/replacement cannot accept a workbook that
     * report generation would reject.
     */
    private fun validateHeaders(sheet: String, header: List<String>, required: List<String>) {
        val seen = HashSet<String>()
        for (raw in header) {
            val key = raw.trim()
            if (key.isEmpty()) continue
            if (!seen.add(key)) {
                throw ReportSourceException("Duplicate header in $sheet: $key. No report was generated.")
            }
        }
        for (column in required) {
            if (column !in seen) {
                throw ReportSourceException("$sheet has no $column column. No report was generated.")
            }
        }
    }

    /** Builds the report input from parsed sheets with one frozen [end] date in [zone]. */
    fun map(
        workbook: XlsxWorkbook,
        period: ReportPeriod,
        end: LocalDate,
        zone: ZoneId,
        title: String,
        modified: String,
        labs: JSONArray? = null,
        labContext: JSONArray? = null,
        notes: String = "",
    ): LocalWorkbookData {
        validate(workbook)
        val dailyRows = workbook.sheet(DAILY)
            ?: throw ReportSourceException("Required Daily sheet is missing from the health workbook. No report was generated.")
        val first = period.days?.let { end.minusDays(it * 2) }
        val daily = selectTable(dailyRows, DAILY, "date", required = true, end = end, first = first)!!
        val workoutRows = workbook.sheet(WORKOUTS)
        val workouts = if (workoutRows == null) {
            JSONArray().put(JSONArray().put("local_date"))
        } else {
            selectTable(workoutRows, WORKOUTS, "local_date", required = false, end = end, first = first)
        }
        val measurements = workbook.sheet(MEASUREMENTS)?.let {
            selectTable(it, MEASUREMENTS, "local_date", required = false, end = end, first = first)
        }
        return LocalWorkbookData(
            daily = daily,
            workouts = workouts ?: JSONArray().put(JSONArray().put("local_date")),
            measurements = measurements,
            labs = labs,
            labContext = labContext,
            notes = notes,
            title = title,
            modified = modified,
            zoneId = zone.id,
            endDate = end,
        )
    }
}
