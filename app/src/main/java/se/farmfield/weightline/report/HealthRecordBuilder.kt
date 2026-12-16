package se.farmfield.weightline.report

import org.json.JSONArray
import java.time.LocalDate
import java.time.ZoneId

/**
 * Builds the report snapshot from the local Health Bridge Public workbook. Daily, Workouts and
 * Measurements come from the same local workbook; cloud workouts remain separate enrichment.
 */
object HealthRecordBuilder {
    fun date(raw: String): LocalDate? = runCatching { LocalDate.parse(raw) }.getOrNull()
        ?: raw.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 1 && it < 100000 && it % 1 == 0.0 }
            ?.let { LocalDate.of(1899, 12, 30).plusDays(it.toLong()) }

    fun build(data: LocalWorkbookData, period: ReportPeriod, today: LocalDate? = null): LocalReportSnapshot {
        val zone = data.zoneId.takeIf { it.isNotBlank() }
            ?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: HealthRecordSnapshot.resolveZone(data.daily, data.workouts)
        val end = today ?: data.endDate ?: LocalDate.now(zone)
        val original = HealthRecordSnapshot.build(
            data.daily,
            data.workouts,
            data.measurements,
            HealthRecordSnapshot.Period.valueOf(period.name),
            end,
            zone,
        )
        val start = original.start
        fun selected(day: LocalDate) = day < end && (start == null || day >= start)
        val dailyHeader = data.daily.optJSONArray(0)
        val dateColumn = (0 until (dailyHeader?.length() ?: 0))
            .firstOrNull { dailyHeader?.optString(it) == "date" } ?: 0
        val days = (1 until data.daily.length())
            .mapNotNull { index -> date(data.daily.optJSONArray(index)?.optString(dateColumn).orEmpty()) }
            .filter(::selected).distinct().size
        fun inPeriodRows(rows: JSONArray?, vararg dateColumns: String): Int {
            if (rows == null || rows.length() <= 1) return 0
            val header = rows.optJSONArray(0) ?: return 0
            val column = dateColumns.firstNotNullOfOrNull { name ->
                (0 until header.length()).firstOrNull { header.optString(it) == name }
            } ?: return 0
            return (1 until rows.length()).count { index ->
                val day = date(rows.optJSONArray(index)?.optString(column).orEmpty()) ?: return@count false
                selected(day)
            }
        }
        // Only in-period observations count; the loader prefetches a comparison window and raw
        // row counts would otherwise let an out-of-period workout create an empty report.
        val hasEvidence = days > 0 ||
            inPeriodRows(data.workouts, "local_date") > 0 ||
            inPeriodRows(data.measurements, "local_date", "date") > 0 ||
            inPeriodRows(data.labs, "sample_date") > 0
        val extra = buildString {
            appendLine("PRIMARY HEALTH RECORD: Local health file / ${data.title.ifBlank { LocalWorkbookReportSource.DEFAULT_NAME }}. Workbook modified ${data.modified.ifBlank { "unavailable" }}.")
            appendLine("Source: the local Health Bridge Public .xlsx workbook (Daily, Measurements and Workouts) read-only; no cloud service is used. Labs, lab context and shared cloud notes are unavailable in the public workbook and are never inferred.")
            appendLine("Daily, Workouts and Measurements are views of the same Health Bridge export: do not add their totals together. Zepp workout detail enriches the cardio assessment only. Local Health Connect dashboard totals are not added to this record.")
            appendLine("Sleep belongs to wake date. sleep_min is actual recorded asleep duration; sleep_session_min can include awake time. Sleep stages are wearable estimates, not clinical sleep measurements. Daily/resting heart rate and HRV are independent of workout heart rate.")
            appendLine("Short sleep records under 180 minutes are treated as naps or incomplete captures: they are excluded from nightly sleep and stage averages, but remain in the individual Measurements listing for context.")
            appendLine("Selected-period sleep timing and individual vitals (context only; do not sum again):")
            data.measurements?.let { rows ->
                val header = rows.optJSONArray(0) ?: return@let
                val fields = (0 until header.length()).associate { header.optString(it) to it }
                val kept = mutableSetOf<String>()
                for (i in 1 until rows.length()) {
                    val row = rows.optJSONArray(i) ?: continue
                    fun cell(key: String) = fields[key]?.let { row.optString(it) }.orEmpty()
                    val day = date(cell("local_date")) ?: continue
                    if (!selected(day) || cell("type") !in setOf("sleep", "blood_pressure", "bp")) continue
                    val key = cell("record_id").ifBlank { row.toString() }
                    if (!kept.add(key)) continue
                    appendLine(listOf("local_date", "type", "start_utc", "end_utc", "source_app", "sleep_min",
                        "sleep_session_min", "deep_min", "light_min", "rem_min", "awake_min", "sys_mmHg", "dia_mmHg")
                        .joinToString(" ") { "$it=${cell(it).ifBlank { "unavailable" }}" })
                }
            }
            appendLine("SHARED NOTES: Unavailable in the public local workbook. Only local dated and ongoing report notes supplied separately by Weight Line Public are included.")
            fun labs(label: String, rows: JSONArray?, sheetName: String, context: Boolean = false) {
                appendLine("$label:")
                if (rows == null || rows.length() <= 1) {
                    appendLine("Unavailable. The public Health Bridge Public workbook does not contain a $sheetName sheet; this data is never invented.")
                    return
                }
                val h = rows.getJSONArray(0)
                val dateIndex = (0 until h.length()).firstOrNull { h.optString(it) == "sample_date" }
                    ?: throw ReportSourceException("$label has no sample_date column.")
                val parsed = (1 until rows.length()).mapNotNull { i -> rows.optJSONArray(i)?.let { row ->
                    date(row.optString(dateIndex))?.let { it to row }
                } }.filter { it.first < end }
                val current = parsed.filter { selected(it.first) }
                val previous = parsed.filter { start != null && it.first < start }
                val priorDate = previous.maxOfOrNull { it.first }
                appendLine("columns: " + (0 until h.length()).joinToString(" | ") { h.optString(it) })
                appendLine("Selected-period rows=${current.size}. Exact sample dates, units, reference ranges and flags follow. A lab result is not a diagnosis.")
                fun output(list: List<Pair<LocalDate, JSONArray>>) { for ((_, row) in list.sortedBy { it.first })
                    appendLine((0 until h.length()).joinToString(" | ") { row.optString(it).ifBlank { "unavailable" }.replace('\n', ' ') }) }
                output(current)
                if (priorDate != null) {
                    appendLine("HISTORICAL CONTEXT ONLY: latest prior sample $priorDate; outside the selected period, not a current result${if (context) " or evidence of current diet" else ""}.")
                    output(previous.filter { it.first == priorDate })
                }
            }
            labs("LAB RESULTS", data.labs, "Lab Results")
            labs("LAB CONTEXT", data.labContext, "Lab Context", true)
            appendLine("Missing values remain unavailable. Read the actual coverage above; do not claim sleep, resting HR, HRV, SpO2 or BP are missing merely because the local dashboard does not read them.")
        }
        val summary = extra + "\n" + original.summary
        if (summary.length > 160_000) throw ReportSourceException("The selected health record is too large to include completely. Select a shorter period.")
        return LocalReportSnapshot(start, end, zone, days, summary,
            original.series.mapValues { (_, values) -> values.map { ReportPoint(it.date, it.value) } }.filterValues { it.isNotEmpty() },
            hasEvidence = hasEvidence)
    }
}
