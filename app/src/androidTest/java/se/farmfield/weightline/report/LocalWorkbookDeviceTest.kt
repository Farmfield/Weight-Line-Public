package se.farmfield.weightline.report

import android.app.Application
import android.content.Context
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import se.farmfield.weightline.ui.ReportViewModel
import java.io.File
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
        // Any selected workbook shape is valid: weigh-ins, nutrition, sleep or workouts.
        snapshot.series.values.flatten().forEach { point ->
            assertTrue(point.date < snapshot.endExclusive)
        }
        val summary = snapshot.summary
        assertTrue(summary.contains("PRIMARY HEALTH RECORD: Local health file / ${info.name}"))
        assertTrue(summary.contains("LAB RESULTS:\nUnavailable."))
        assertTrue(summary.contains("LAB CONTEXT:\nUnavailable."))
        assertTrue(summary.contains("SHARED NOTES: Unavailable"))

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
            assertEquals(snapshot.series, loaded?.series)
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
    fun invalidReplacementRetainsPreviousSelectionAndPermission() {
        val source = selectedSource()
        val before = source.currentSelection() ?: error("Selected file expected")
        val invalid = File(context.cacheDir, "exports/invalid-replacement.xlsx").apply {
            parentFile?.mkdirs()
            writeText("not an xlsx workbook")
        }
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", invalid)
            assertThrows(ReportSourceException::class.java) { source.accept(uri) }
            // Validation happens before any preference or permission change.
            assertEquals(before, source.currentSelection())
            val info = source.inspect(force = true)
            assertEquals(before.name, info.name)
            assertTrue(info.sheets.contains("Daily"))
        } finally {
            invalid.delete()
        }
    }

    @Test
    fun reportViewModelSavesAndDeletesNotesOffTheMainThread() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = ReportStore(app)
        val marker = "Device review note ${System.nanoTime()}"
        val viewModelStore = ViewModelStore()
        try {
            val viewModel = ViewModelProvider(
                viewModelStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = ReportViewModel(app) as T
                },
            )[ReportViewModel::class.java]
            runBlocking {
                withTimeout(15_000) { viewModel.uiState.first { it.initialized } }
            }
            val result = CompletableDeferred<Boolean>()
            viewModel.saveNote(null, null, marker) { result.complete(it) }
            assertTrue(runBlocking { withTimeout(10_000) { result.await() } })
            val savedState = runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first { state -> state.notes.any { it.text == marker } }
                }
            }
            val noteId = savedState.notes.first { it.text == marker }.id
            assertTrue(store.loadNotes().any { it.id == noteId })
            viewModel.deleteNote(noteId)
            runBlocking {
                withTimeout(10_000) {
                    viewModel.uiState.first { state -> state.notes.none { it.id == noteId } }
                }
            }
            assertTrue(store.loadNotes().none { it.id == noteId })
        } finally {
            viewModelStore.clear()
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
                    viewModel.uiState.first { it.initialized && it.localFile.selected && !it.localFile.checking }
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
