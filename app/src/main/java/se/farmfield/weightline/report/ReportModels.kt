package se.farmfield.weightline.report

import java.time.LocalDate
import java.time.ZoneId

enum class ReportKind(val title: String) {
    HEALTH("Health report"),
    WEIGHT("Weight report"),
}

enum class ReportPeriod(val label: String, val days: Long?) {
    ONE_WEEK("1 week", 7),
    TWO_WEEKS("2 weeks", 14),
    ONE_MONTH("1 month", 30),
    THREE_MONTHS("3 months", 90),
    SIX_MONTHS("6 months", 180),
    ALL("All available", null),
}

data class ReportPoint(
    val date: LocalDate,
    val value: Double,
)

data class LocalReportSnapshot(
    val start: LocalDate?,
    val endExclusive: LocalDate,
    val zone: ZoneId,
    val days: Int,
    val summary: String,
    val series: Map<String, List<ReportPoint>>,
    val hasEvidence: Boolean = days > 0,
)

data class SavedReport(
    val title: String,
    val kind: ReportKind,
    val generated: String,
    val body: String,
    val summary: String,
    val periodLabel: String,
    val start: String,
    val endExclusive: String,
    val zone: String,
    val model: String,
    val reasoning: String,
    val series: Map<String, List<ReportPoint>> = emptyMap(),
    val id: String = "",
    val createdAt: Long = 0L,
)

/** Lightweight archive row; the report body and series stay in the encrypted report file. */
data class ReportSummary(
    val id: String,
    val title: String,
    val kind: ReportKind,
    val generated: String,
    val periodLabel: String,
    val model: String,
    val createdAt: Long,
    val bodyChars: Int,
)

/** Dated event context, or null date for ongoing context used in every report. */
data class ReportNote(
    val id: String = "",
    val date: LocalDate?,
    val text: String,
    val createdAt: Long = 0L,
)

object ReportChartDates {
    /** Plot recorded points on elapsed calendar days so gaps stay gaps, not compressed spacing. */
    fun calendar(points: List<ReportPoint>): List<LocalDate> {
        if (points.isEmpty()) return emptyList()
        val first = points.minOf { it.date }
        val last = points.maxOf { it.date }
        return generateSequence(first) { it.plusDays(1) }
            .takeWhile { !it.isAfter(last) }
            .toList()
    }
}

object ReportNoteFormatter {
    /**
     * Ongoing notes always apply. Ordinary dated notes belong only to the completed-day
     * window [start, endExclusive); a note dated on the exclusive end date (today) is current
     * context supplied separately as the quick note, not a completed-day observation.
     */
    fun forPeriod(notes: List<ReportNote>, start: LocalDate?, endExclusive: LocalDate): List<ReportNote> =
        notes.filter { note ->
            val date = note.date
            date == null ||
                (date.isBefore(endExclusive) && (start == null || !date.isBefore(start)))
        }

    fun format(notes: List<ReportNote>): String =
        notes.sortedWith(compareByDescending<ReportNote> { it.date == null }.thenBy { it.date })
            .joinToString("\n") { note ->
                val whenText = note.date?.toString() ?: "Ongoing"
                "$whenText: ${note.text.trim()}"
            }
}

object ReportNoteDates {
    private val months = mapOf(
        "january" to 1, "february" to 2, "march" to 3, "april" to 4,
        "may" to 5, "june" to 6, "july" to 7, "august" to 8,
        "september" to 9, "october" to 10, "november" to 11, "december" to 12,
    )
    private val iso = Regex("""\b(\d{4})-(\d{2})-(\d{2})\b""")
    private val longDate = Regex(
        """\b(January|February|March|April|May|June|July|August|September|October|November|December)\s+(\d{1,2}),?\s+(\d{4})\b""",
        RegexOption.IGNORE_CASE,
    )

    fun distinctDates(text: String): List<LocalDate> {
        val found = linkedSetOf<LocalDate>()
        iso.findAll(text).forEach { match ->
            runCatching {
                LocalDate.of(
                    match.groupValues[1].toInt(),
                    match.groupValues[2].toInt(),
                    match.groupValues[3].toInt(),
                )
            }.getOrNull()?.let(found::add)
        }
        longDate.findAll(text).forEach { match ->
            val month = months[match.groupValues[1].lowercase()] ?: return@forEach
            runCatching {
                LocalDate.of(match.groupValues[3].toInt(), month, match.groupValues[2].toInt())
            }.getOrNull()?.let(found::add)
        }
        return found.sorted()
    }

    /** Null when the note has no date or several dates; ambiguous legacy text is kept as ongoing. */
    fun fromText(text: String): LocalDate? = distinctDates(text).singleOrNull()
}
