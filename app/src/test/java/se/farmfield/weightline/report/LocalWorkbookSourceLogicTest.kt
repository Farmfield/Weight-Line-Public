package se.farmfield.weightline.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import java.time.ZoneId

class LocalWorkbookSourceLogicTest {
    @Test
    fun boundedReadAcceptsLimitAndRejectsOversizedFiles() {
        val payload = "health bridge workbook bytes".toByteArray()
        val exact = LocalWorkbookReportSource.readBounded(ByteArrayInputStream(payload), payload.size)
        assertTrue(payload.contentEquals(exact))

        val tooLarge = assertThrows(XlsxException::class.java) {
            LocalWorkbookReportSource.readBounded(ByteArrayInputStream(payload), payload.size - 1)
        }
        assertTrue(tooLarge.message!!.contains("too large to read safely"))
    }

    @Test
    fun boundedReadPropagatesIoErrorsForMapping() {
        val failing = object : InputStream() {
            override fun read(): Int = throw IOException("stream failed")
        }
        assertThrows(IOException::class.java) {
            LocalWorkbookReportSource.readBounded(failing, 1024)
        }
    }

    @Test
    fun localFileErrorsMapToClearUserMessages() {
        assertEquals(
            "The selected health file is missing or was moved. Choose the file again in Settings.",
            LocalWorkbookReportSource.mapReadError(FileNotFoundException()),
        )
        assertEquals(
            "Access to the selected health file was revoked. Choose the file again in Settings.",
            LocalWorkbookReportSource.mapReadError(SecurityException()),
        )
        assertTrue(LocalWorkbookReportSource.mapReadError(IOException()).contains("Could not read the selected health file"))
        assertTrue(LocalWorkbookReportSource.mapReadError(IllegalArgumentException()).contains("provider is unavailable"))
        assertEquals(
            "Required Daily sheet is missing from the health workbook.",
            LocalWorkbookReportSource.mapReadError(XlsxException("Required Daily sheet is missing from the health workbook.")),
        )
        assertEquals(
            "custom source failure",
            LocalWorkbookReportSource.mapReadError(ReportSourceException("custom source failure")),
        )
        assertTrue(LocalWorkbookReportSource.mapReadError(RuntimeException()).contains("Could not read the selected health file"))
    }

    @Test
    fun defaultLimitsMatchReportSafetyBounds() {
        val limits = XlsxLimits()
        assertEquals(100_000, limits.maxRows)
        assertEquals(128, limits.maxColumns)
        assertTrue(limits.maxFileBytes > 0)
        assertTrue(limits.maxEntryBytes <= limits.maxFileBytes)
        assertTrue(limits.maxTotalUncompressedBytes >= limits.maxEntryBytes)
    }

    @Test
    fun invalidNonBlankRowsSurviveMappingForBuilderDiagnostics() {
        val bytes = XlsxTestSupport.workbookBytes(
            listOf(
                XlsxTestSupport.Sheet(
                    "Daily",
                    listOf(
                        listOf("date", "sleep_min", "timezone"),
                        listOf("not-a-date", 999, "Europe/Stockholm"),
                        listOf("2026-12-12", 420, "Europe/Stockholm"),
                    ),
                )
            )
        )
        val workbook = XlsxReader.read(bytes, LocalWorkbookMapper.REPORT_SHEETS)
        val zone = LocalWorkbookMapper.resolveZone(workbook)
        assertEquals(ZoneId.of("Europe/Stockholm"), zone)
        val data = LocalWorkbookMapper.map(
            workbook, ReportPeriod.ONE_WEEK, LocalDate.parse("2026-12-13"), zone, "Health Bridge.xlsx", "",
        )
        assertEquals(3, data.daily.length())
        val snapshot = HealthRecordBuilder.build(data, ReportPeriod.ONE_WEEK)
        assertTrue(snapshot.summary.contains("Rows with unparseable nonblank dates excluded: Daily 1"))
        assertEquals(1, snapshot.days)
    }
}
