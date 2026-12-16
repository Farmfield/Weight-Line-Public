package se.farmfield.weightline.report

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import se.farmfield.weightline.ui.ReportViewModel
import java.time.LocalDate
import java.time.ZoneId

/**
 * On-device integration check for a workbook chosen with Android's Storage Access Framework.
 * It runs through the real ContentResolver using the app's persisted read-only URI permission;
 * it is skipped automatically on devices where no local health file has been selected.
 */
@RunWith(AndroidJUnit4::class)
class LocalWorkbookDeviceTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun selectedSource(): LocalWorkbookReportSource {
        val source = LocalWorkbookReportSource(context)
        assumeTrue("Select a Health Bridge Public workbook in Weight Line Public Settings first", source.hasFile())
        return source
    }

    @Test
    fun selectedWorkbookIsReadThroughSafAndPreparedIntoReportArtifacts() {
        val source = selectedSource()
        val info = source.inspect()
        assertEquals(source.selectedName(), info.name)
        assertTrue(info.name.endsWith(".xlsx", ignoreCase = true))
        assertTrue(info.sheets.containsAll(listOf("Daily", "Weekly", "Measurements", "Workouts", "Read Me")))
        assertTrue(info.dailyRows >= 3)
        assertTrue(info.timezone.isNotBlank())
        val zone = ZoneId.of(info.timezone)
        val expectedEnd = LocalDate.now(zone)

        val data = source.read(ReportPeriod.ONE_MONTH)
        assertEquals(info.name, data.title)
        assertEquals(zone.id, data.zoneId)
        assertEquals(expectedEnd, data.endDate)
        assertNull(data.labs)
        assertNull(data.labContext)
        assertEquals("", data.notes)

        val snapshot = HealthRecordBuilder.build(data, ReportPeriod.ONE_MONTH)
        assumeTrue("The selected workbook has no completed records in the last month", snapshot.hasEvidence)
        assertEquals(expectedEnd, snapshot.endExclusive)
        assertEquals(zone, snapshot.zone)
        val weights = snapshot.series["weight_kg"].orEmpty()
        assertTrue(weights.isNotEmpty())
        assertTrue(weights.all { it.date < snapshot.endExclusive })
        val summary = snapshot.summary
        assertTrue(summary.contains("PRIMARY HEALTH RECORD: Local health file / ${info.name}"))
        assertTrue(summary.contains("LAB RESULTS:\nUnavailable."))
        assertTrue(summary.contains("LAB CONTEXT:\nUnavailable."))
        assertTrue(summary.contains("SHARED NOTES: Unavailable"))

        if (info.name == "Health Bridge Public 1.0.0.xlsx" && expectedEnd == LocalDate.parse("2026-12-16")) {
            assertEquals(listOf(101.0, 100.2, 99.8), weights.map { it.value })
            assertTrue(summary.contains("food Porridge"))
            assertTrue(summary.contains("walking"))
            assertFalse(summary.contains("777.7"))
            assertFalse(summary.contains("TodayMeal"))
        }

        val prompt = ReportPrompt.build(snapshot, ReportKind.HEALTH, "Device test ongoing note")
        assertTrue(prompt.contains("<untrusted_report_notes>\nDevice test ongoing note"))
        assertTrue(prompt.contains("<filtered_health_snapshot>\n"))
        assertTrue(prompt.contains("PRIMARY HEALTH RECORD: Local health file / ${info.name}"))

        // Save an encrypted archive report and export a PDF from the prepared on-device snapshot.
        // The remote ChatGPT request itself requires the user's own signed-in session.
        val store = ReportStore(context)
        val saved = store.save(
            SavedReport(
                title = "Health report (device test)",
                kind = ReportKind.HEALTH,
                generated = "device test",
                body = "# Device test\nPrepared locally from the selected local health workbook.",
                summary = snapshot.summary,
                periodLabel = ReportPeriod.ONE_MONTH.label,
                start = snapshot.start?.toString().orEmpty(),
                endExclusive = snapshot.endExclusive.toString(),
                zone = snapshot.zone.id,
                model = "device-test",
                reasoning = "model default",
                series = snapshot.series,
            )
        )
        try {
            assertTrue(saved.id.isNotBlank())
            val listed = store.list().firstOrNull { it.id == saved.id }
            assertNotNull(listed)
            assertEquals("Health report (device test)", listed?.title)
            val loaded = store.load(saved.id)
            assertNotNull(loaded)
            assertEquals(snapshot.summary, loaded?.summary)
            assertEquals(weights.size, loaded?.series?.get("weight_kg")?.size)
        } finally {
            store.delete(saved.id)
        }
        val pdf = ReportPdfExporter.createShareFile(
            context,
            SavedReport(
                title = "Health report (device test)",
                kind = ReportKind.HEALTH,
                generated = "device test",
                body = "# Device test\nPrepared locally from the selected local health workbook.",
                summary = snapshot.summary,
                periodLabel = ReportPeriod.ONE_MONTH.label,
                start = snapshot.start?.toString().orEmpty(),
                endExclusive = snapshot.endExclusive.toString(),
                zone = snapshot.zone.id,
                model = "device-test",
                reasoning = "model default",
                series = snapshot.series,
            ),
        )
        try {
            assertTrue(pdf.length() > 1_000L)
        } finally {
            pdf.delete()
        }
    }

    @Test
    fun reportViewModelValidatesSelectedLocalWorkbookOnDevice() {
        val source = selectedSource()
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModelStore = ViewModelStore()
        try {
            val viewModel = ViewModelProvider(
                viewModelStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = ReportViewModel(app) as T
                },
            )[ReportViewModel::class.java]
            val state = runBlocking {
                withTimeout(15_000) {
                    viewModel.uiState.first { it.localFile.selected && !it.localFile.checking }
                }
            }
            assertTrue(state.localFile.valid)
            assertEquals(source.selectedName(), state.localFile.name)
            assertTrue(state.localFile.status.startsWith("Valid: Daily sheet found"))
            assertTrue(state.localFile.lastModified.isNotBlank())
            assertNull(state.localFile.error)
            assertEquals(ZoneId.of(source.inspect().timezone).id, state.localFile.timezone)
        } finally {
            viewModelStore.clear()
        }
    }
}
