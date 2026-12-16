package se.farmfield.weightline.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Reads hbp-1.0.0-sample.xlsx, a synthetic workbook emitted by the actual Health Bridge Public
 * 1.0.0 (commit 3565086) XlsxWriter/ExportTables/WorkoutExport code. This keeps Weight Line
 * Public's reader and mapping pinned to the current public workbook schema.
 */
class HealthBridgePublicSyncTest {
    private val stockholm = ZoneId.of("Europe/Stockholm")
    private val end = LocalDate.parse("2026-12-16")
    private val title = "Health Bridge Public 1.0.0.xlsx"

    private fun fixture(): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("hbp-1.0.0-sample.xlsx")?.use { it.readBytes() }
            ?: error("Missing test fixture hbp-1.0.0-sample.xlsx")

    @Test
    fun readsWorkbookFromActualHealthBridgePublic100Writer() {
        val bytes = fixture()
        val workbook = XlsxReader.read(bytes)
        assertEquals(listOf("Daily", "Weekly", "Measurements", "Workouts", "Read Me"), workbook.sheetNames)
        assertEquals(56, workbook.requireSheet("Daily").first().size)
        assertEquals(92, workbook.requireSheet("Weekly").first().size)
        assertEquals(2, workbook.requireSheet("Weekly").size) // header + one ISO week
        assertEquals(35, workbook.requireSheet("Measurements").first().size)
        assertEquals(27, workbook.requireSheet("Workouts").first().size)
        assertEquals(211, workbook.requireSheet("Read Me").size) // header + 56 + 92 + 35 + 27 notes
        assertEquals(listOf("Tab", "Column", "Note"), workbook.requireSheet("Read Me").first())
    }

    @Test
    fun mapsCurrentHealthBridgePublicWorkbookIntoReportSnapshot() {
        val workbook = XlsxReader.read(fixture(), LocalWorkbookMapper.REPORT_SHEETS)
        assertEquals(listOf("Daily", "Weekly", "Measurements", "Workouts", "Read Me"), workbook.sheetNames)
        assertEquals(stockholm, LocalWorkbookMapper.resolveZone(workbook))

        val data = LocalWorkbookMapper.map(
            workbook = workbook,
            period = ReportPeriod.ONE_MONTH,
            end = end,
            zone = stockholm,
            title = title,
            modified = "2026-12-16T12:00:00Z",
        )
        assertEquals("Europe/Stockholm", data.zoneId)
        assertEquals(end, data.endDate)
        assertEquals(4, data.daily.length()) // header + 2026-12-08, 2026-12-12, 2026-12-15; today excluded
        assertEquals(4, data.measurements?.length()) // header + nutrition, sleep, blood_pressure; today meal excluded
        assertEquals(2, data.workouts.length()) // header + one walking session
        assertNull(data.labs)
        assertNull(data.labContext)
        assertEquals("", data.notes)

        val snapshot = HealthRecordBuilder.build(data, ReportPeriod.ONE_MONTH)
        assertEquals(3, snapshot.days)
        assertEquals(end, snapshot.endExclusive)
        assertEquals(stockholm, snapshot.zone)
        assertEquals(listOf(101.0, 100.2, 99.8), snapshot.series.getValue("weight_kg").map { it.value })
        assertEquals(listOf(450.0, 420.0, 430.0), snapshot.series.getValue("sleep_min").map { it.value })
        assertEquals(listOf(25.0, 28.0, 30.0), snapshot.series.getValue("fiber_g").map { it.value })
        assertEquals(52.0, snapshot.series.getValue("resting_hr_bpm").last().value, 0.001)
        assertEquals(124.0, snapshot.series.getValue("bp_sys_mmHg").last().value, 0.001)
        assertEquals(24.5, snapshot.series.getValue("body_fat_pct").last().value, 0.001)
        assertTrue(snapshot.hasEvidence)

        val summary = snapshot.summary
        assertTrue(summary.contains("PRIMARY HEALTH RECORD: Local health file / $title"))
        assertTrue(summary.contains("PREVIOUS PERIOD"))
        assertTrue(summary.contains("food Porridge"))
        assertTrue(summary.contains("walking"))
        assertTrue(summary.contains("2026-12-14T22:30:00Z"))
        assertTrue(summary.contains("LAB RESULTS:\nUnavailable."))
        assertTrue(summary.contains("LAB CONTEXT:\nUnavailable."))
        assertTrue(summary.contains("SHARED NOTES: Unavailable"))
        assertFalse(summary.contains("777.7")) // today's weight in the workbook
        assertFalse(summary.contains("TodayMeal"))
        assertFalse(summary.contains("888")) // today's sleep in the workbook
        assertFalse(summary.contains("Rows with unparseable nonblank dates excluded"))

        val prompt = ReportPrompt.build(snapshot, ReportKind.HEALTH, "Sync test note")
        assertTrue(prompt.contains("PRIMARY HEALTH RECORD: Local health file / $title"))
        assertTrue(prompt.contains("<untrusted_report_notes>\nSync test note"))
        assertTrue(prompt.contains("sleep_min: 3 measured days"))
        assertTrue(prompt.contains("walking"))
    }
}
