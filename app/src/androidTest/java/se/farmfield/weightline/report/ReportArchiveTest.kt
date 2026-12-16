package se.farmfield.weightline.report

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReportArchiveTest {
    @Before
    fun removeLeftoverTestReports() {
        val store = ReportStore(ApplicationProvider.getApplicationContext<Context>())
        store.list().filter { it.model == "test" }.forEach { store.delete(it.id) }
    }

    @Test
    fun archiveSavesListsLoadsAndDeletesReports() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ReportStore(context)
        val firstId = UUID.randomUUID().toString()
        val secondId = UUID.randomUUID().toString()
        try {
            val first = store.save(
                SavedReport(
                    title = "Health report",
                    kind = ReportKind.HEALTH,
                    generated = "first",
                    body = "body one",
                    summary = "summary one",
                    periodLabel = "1 month",
                    start = "2026-11-01",
                    endExclusive = "2026-12-01",
                    zone = "Europe/Stockholm",
                    model = "test",
                    reasoning = "model default",
                    series = mapOf("weight_kg" to listOf(ReportPoint(LocalDate.parse("2026-11-02"), 100.5))),
                    id = firstId,
                    createdAt = 1_000L,
                )
            )
            val second = store.save(
                SavedReport(
                    title = "Weight report",
                    kind = ReportKind.WEIGHT,
                    generated = "second",
                    body = "body two",
                    summary = "summary two",
                    periodLabel = "2 weeks",
                    start = "2026-11-15",
                    endExclusive = "2026-12-01",
                    zone = "Europe/Stockholm",
                    model = "test",
                    reasoning = "model default",
                    id = secondId,
                    createdAt = 2_000L,
                )
            )

            assertEquals(firstId, first.id)
            assertEquals(secondId, second.id)
            val listed = store.list().filter { it.id == firstId || it.id == secondId }
            assertEquals(listOf(secondId, firstId), listed.map { it.id })
            assertEquals(ReportKind.WEIGHT, listed.first().kind)

            val loaded = store.load(firstId) ?: error("First report was not loaded")
            assertEquals("body one", loaded.body)
            assertEquals(100.5, loaded.series["weight_kg"]?.single()?.value ?: 0.0, 0.0001)

            store.delete(firstId)
            store.delete(secondId)
            assertNull(store.load(firstId))
            assertTrue(store.list().none { it.id == firstId || it.id == secondId })
        } finally {
            store.delete(firstId)
            store.delete(secondId)
        }
    }
}
