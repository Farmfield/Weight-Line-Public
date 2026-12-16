package se.farmfield.weightline.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReportNoteTest {
    private fun note(date: String?, text: String = "text") =
        ReportNote(id = date ?: "ongoing", date = date?.let(LocalDate::parse), text = text)

    @Test
    fun onlyNotesDatedInsideTheCompletedReportWindowAreIncluded() {
        val notes = listOf(
            note(null, "I keep walks under 30 minutes"),
            note("2026-10-01", "sick weekend"),
            note("2026-11-20", "travel"),
            note("2026-12-03", "blood pressure reading was incorrect"),
            note("2026-12-13", "today note"),
        )
        val oneWeek = ReportNoteFormatter.forPeriod(
            notes,
            LocalDate.parse("2026-11-29"),
            LocalDate.parse("2026-12-13"),
        )
        // 2026-12-13 is the exclusive end date (today), not a completed-day observation.
        assertEquals(listOf(null, "2026-12-03"), oneWeek.map { it.date?.toString() })

        val all = ReportNoteFormatter.forPeriod(notes, null, LocalDate.parse("2026-12-13"))
        assertEquals(4, all.size)
        assertTrue(all.none { it.date == LocalDate.parse("2026-12-13") })

        val beforeDecember = ReportNoteFormatter.forPeriod(
            notes,
            LocalDate.parse("2026-11-29"),
            LocalDate.parse("2026-12-01"),
        )
        assertEquals(listOf(null), beforeDecember.map { it.date?.toString() })
    }

    @Test
    fun formatsOngoingNotesFirstAndDatesChronologically() {
        val formatted = ReportNoteFormatter.format(
            listOf(
                note("2026-12-03", "  BP reading was incorrect  "),
                note("2026-10-01", "sick weekend"),
                note(null, "I keep walks under 30 minutes"),
            )
        )
        assertEquals(
            "Ongoing: I keep walks under 30 minutes\n" +
                "2026-10-01: sick weekend\n" +
                "2026-12-03: BP reading was incorrect",
            formatted,
        )
    }

    @Test
    fun chartDatesKeepElapsedCalendarSpacing() {
        val dates = ReportChartDates.calendar(
            listOf(
                ReportPoint(LocalDate.parse("2026-12-01"), 1.0),
                ReportPoint(LocalDate.parse("2026-12-02"), 2.0),
                ReportPoint(LocalDate.parse("2026-12-20"), 3.0),
            )
        )
        assertEquals(20, dates.size)
        assertEquals(LocalDate.parse("2026-12-01"), dates.first())
        assertEquals(LocalDate.parse("2026-12-20"), dates.last())
    }

    @Test
    fun parsesEventDatesFromMigratedText() {
        assertEquals(
            LocalDate.parse("2026-12-03"),
            ReportNoteDates.fromText("The December 3, 2026, very high blood pressure readings are not correct."),
        )
        assertEquals(
            LocalDate.parse("2026-12-03"),
            ReportNoteDates.fromText("2026-12-03: BP reading was incorrect."),
        )
        assertNull(ReportNoteDates.fromText("Sick over the weekend; values were unusual."))
        assertNull(
            ReportNoteDates.fromText(
                "December 3, 2026 was a bad reading, and December 10, 2026 was a sick day."
            )
        )
        assertEquals(
            2,
            ReportNoteDates.distinctDates(
                "December 3, 2026 was a bad reading, and December 10, 2026 was a sick day."
            ).size,
        )
    }
}
