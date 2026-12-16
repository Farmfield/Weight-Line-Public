package se.farmfield.weightline.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class WorkbookValidationTest {
    private fun workbook(vararg sheets: XlsxTestSupport.Sheet): XlsxWorkbook =
        XlsxReader.read(XlsxTestSupport.workbookBytes(sheets.toList()), LocalWorkbookMapper.REPORT_SHEETS)

    @Test
    fun validationUsesTheSameRequiredHeadersAsGeneration() {
        val missingDailyDate = workbook(XlsxTestSupport.Sheet("Daily", listOf(listOf("wrong"))))
        val dailyError = assertThrows(ReportSourceException::class.java) {
            LocalWorkbookMapper.validate(missingDailyDate)
        }
        assertTrue(dailyError.message!!.contains("Daily has no date column"))

        val missingMeasurementDate = workbook(
            XlsxTestSupport.Sheet("Daily", listOf(listOf("date"), listOf("2026-12-12"))),
            XlsxTestSupport.Sheet("Measurements", listOf(listOf("record_id", "type"))),
        )
        val measurementError = assertThrows(ReportSourceException::class.java) {
            LocalWorkbookMapper.validate(missingMeasurementDate)
        }
        assertTrue(measurementError.message!!.contains("Measurements has no local_date column"))

        val missingWorkoutDate = workbook(
            XlsxTestSupport.Sheet("Daily", listOf(listOf("date"), listOf("2026-12-12"))),
            XlsxTestSupport.Sheet("Workouts", listOf(listOf("record_id", "activity"))),
        )
        val workoutError = assertThrows(ReportSourceException::class.java) {
            LocalWorkbookMapper.validate(missingWorkoutDate)
        }
        assertTrue(workoutError.message!!.contains("Workouts has no local_date column"))
    }

    @Test
    fun validationDetectsMixedDailyAndWorkoutTimezones() {
        val mixed = workbook(
            XlsxTestSupport.Sheet(
                "Daily",
                listOf(listOf("date", "timezone"), listOf("2026-12-12", "Europe/Stockholm")),
            ),
            XlsxTestSupport.Sheet(
                "Workouts",
                listOf(
                    listOf("record_id", "local_date", "timezone", "elapsed_min"),
                    listOf("w1", "2026-12-12", "America/New_York", 30),
                ),
            ),
        )
        val error = assertThrows(ReportSourceException::class.java) {
            LocalWorkbookMapper.validate(mixed)
        }
        assertTrue(error.message!!.contains("mixes export time zones"))
    }

    @Test
    fun validationResolvesTimezoneFromWorkoutsWhenDailyHasNoTimezoneColumn() {
        val workbook = workbook(
            XlsxTestSupport.Sheet("Daily", listOf(listOf("date", "sleep_min"), listOf("2026-12-12", 420))),
            XlsxTestSupport.Sheet(
                "Workouts",
                listOf(
                    listOf("record_id", "local_date", "timezone", "elapsed_min"),
                    listOf("w1", "2026-12-12", "America/New_York", 30),
                ),
            ),
        )
        val validated = LocalWorkbookMapper.validate(workbook)
        assertEquals(ZoneId.of("America/New_York"), validated.zone)
        assertEquals(1, validated.dailyRows)
        assertEquals(listOf("Daily", "Workouts"), validated.sheets)
    }

    @Test
    fun validationAcceptsHeaderOnlyOptionalSheetsAndReturnsSheetCount() {
        val workbook = workbook(
            XlsxTestSupport.Sheet("Daily", listOf(listOf("date"), listOf("2026-12-12"))),
            XlsxTestSupport.Sheet("Measurements", listOf(listOf("record_id", "local_date"))),
            XlsxTestSupport.Sheet("Workouts", listOf(listOf("record_id", "local_date"))),
            XlsxTestSupport.Sheet("Read Me", listOf(listOf("Tab", "Column", "Note"))),
        )
        val validated = LocalWorkbookMapper.validate(workbook)
        assertEquals(4, validated.sheets.size)
        assertTrue(validated.sheets.containsAll(listOf("Daily", "Measurements", "Workouts", "Read Me")))
        assertEquals(1, validated.dailyRows)
    }
}
