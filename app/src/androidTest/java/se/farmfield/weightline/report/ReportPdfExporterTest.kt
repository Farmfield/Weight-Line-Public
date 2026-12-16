package se.farmfield.weightline.report

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class ReportPdfExporterTest {
    @Test
    fun writesReportWithChartsAndLeavesPreviewInTheApp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val today = LocalDate.now()
        val dates = (13 downTo 0)
            .map { today.minusDays(it.toLong()) }
            .filter { it.isBefore(today) }

        fun points(offset: Double): List<ReportPoint> = dates.mapIndexed { index, date ->
            ReportPoint(date, 100.0 - index * 0.15 + offset)
        }

        val series = mapOf(
            "weight_kg" to points(0.0),
            "weight_trend_kg" to points(0.1),
            "kcal_in" to dates.map { ReportPoint(it, 1750.0 + it.dayOfMonth % 5 * 30) },
            "kcal_out" to dates.map { ReportPoint(it, 2250.0 + it.dayOfMonth % 4 * 20) },
            "steps" to dates.map { ReportPoint(it, 6000.0 + it.dayOfMonth % 7 * 500) },
            "exercise_min" to dates.map { ReportPoint(it, 20.0 + it.dayOfMonth % 5 * 5) },
            "body_fat_pct" to dates.map { ReportPoint(it, 24.5 - it.dayOfMonth * 0.01) },
            "lean_mass_kg" to dates.map { ReportPoint(it, 75.0 + it.dayOfMonth * 0.02) },
        )

        val report = SavedReport(
            title = "Weight report",
            kind = ReportKind.WEIGHT,
            generated = "9 Dec 2026, 15:30",
            body = """
                # What this means for you
                Your weight trend is **steadily down** over the selected period, with intake and burn broadly consistent.

                ## The patterns that matter
                - Measured weight declined while the 7-day mean followed.
                - Recorded intake stayed near target on most logged days.
                - Exercise minutes were steady, with a small dip in the second week.

                ## What to do with this
                1. Keep the current intake target for another week.
                2. Watch the next week for a plateau rather than reacting to one day.
                3. Keep logging meals consistently so the intake picture stays useful.
            """.trimIndent(),
            summary = "Synthetic report used to verify PDF export. " +
                "Blanks are unavailable, never zero. Total burn already includes active calories.",
            periodLabel = "2 weeks",
            start = dates.first().toString(),
            endExclusive = today.toString(),
            zone = "Europe/Stockholm",
            model = "gpt-6.2-sol",
            reasoning = "medium",
            series = series,
        )

        val pdf = ReportPdfExporter.createShareFile(context, report)
        assertTrue(pdf.exists())
        assertTrue(pdf.length() > 1_000L)

        val externalDirectory = context.getExternalFilesDir(null) ?: context.filesDir
        val external = File(externalDirectory, "synthetic-weight-line-public-report.pdf")
        pdf.copyTo(external, overwrite = true)
        println("PDF: ${external.absolutePath} (${external.length()} bytes)")
    }

    @Test
    fun eachShareUsesADistinctImmutableFile() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val today = LocalDate.now()
        val report = SavedReport(
            title = "Health report",
            kind = ReportKind.HEALTH,
            generated = "now",
            body = "Test body",
            summary = "Test summary",
            periodLabel = "1 week",
            start = today.minusDays(7).toString(),
            endExclusive = today.toString(),
            zone = "Europe/Stockholm",
            model = "test",
            reasoning = "test",
            series = mapOf(
                "weight_kg" to listOf(
                    ReportPoint(today.minusDays(6), 101.0),
                    ReportPoint(today.minusDays(1), 100.0),
                )
            ),
        )
        val first = ReportPdfExporter.createShareFile(context, report)
        val second = ReportPdfExporter.createShareFile(context, report)
        try {
            assertNotEquals(first.name, second.name)
            assertTrue(first.length() > 0)
            assertTrue(second.length() > 0)
        } finally {
            first.delete()
            second.delete()
        }
    }
}
