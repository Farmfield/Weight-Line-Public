package se.farmfield.weightline.report

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HealthRecordBuilderTest {
    private val end = LocalDate.parse("2026-12-13")

    private fun rows(vararg cells: List<Any?>): JSONArray = JSONArray(cells.map { JSONArray(it) })

    private fun data(
        daily: JSONArray,
        measurements: JSONArray? = null,
        labs: JSONArray? = null,
        labContext: JSONArray? = null,
        notes: String = "",
    ) = LocalWorkbookData(
        daily = daily,
        workouts = rows(listOf("local_date")),
        measurements = measurements,
        labs = labs,
        labContext = labContext,
        notes = notes,
        title = "Health Bridge.xlsx",
        modified = "2026-12-13T00:00:00Z",
    )

    private fun daily() = rows(
        listOf(
            "date", "sleep_min", "sleep_session_min", "deep_min", "light_min", "rem_min", "awake_min",
            "resting_hr_bpm", "hrv_rmssd_ms", "spo2_avg_pct", "bp_sys_mmHg", "bp_dia_mmHg", "kcal_in",
            "protein_g", "fiber_g", "timezone",
        ),
        listOf("2026-11-30", 450, 480, 70, 150, 80, 30, 55, 35, 97, 130, 80, 1800, 100, 25, "Europe/Stockholm"),
        listOf("2026-12-12", 420, 470, 60, 150, 75, 50, 52, 40, 98, 125, 78, 1700, 110, 30, "Europe/Stockholm"),
        listOf("2026-12-13", 999, 999, 999, 999, 999, 999, 999, 999, 999, 999, 999, 999, 999, 999, "Europe/Stockholm"),
    )

    @Test
    fun workbookSleepVitalsNutritionAndPreviousPeriodReachBothReportPrompts() {
        val snapshot = HealthRecordBuilder.build(data(daily()), ReportPeriod.ONE_WEEK, end)
        assertEquals(1, snapshot.days)
        assertEquals(420.0, snapshot.series.getValue("sleep_min").single().value, 0.001)
        assertEquals(470.0, snapshot.series.getValue("sleep_session_min").single().value, 0.001)
        assertEquals(52.0, snapshot.series.getValue("resting_hr_bpm").single().value, 0.001)
        assertEquals(30.0, snapshot.series.getValue("fiber_g").single().value, 0.001)
        assertFalse(snapshot.summary.contains("999"))
        assertTrue(snapshot.summary.contains("PREVIOUS PERIOD"))
        assertTrue(snapshot.summary.contains("sleep_min prior_n=1 prior_mean=450"))
        assertTrue(snapshot.summary.contains("PRIMARY HEALTH RECORD: Local health file / Health Bridge.xlsx"))
        assertTrue(snapshot.summary.contains("LAB RESULTS:\nUnavailable."))
        assertTrue(snapshot.summary.contains("LAB CONTEXT:\nUnavailable."))
        assertTrue(snapshot.summary.contains("SHARED NOTES: Unavailable"))
        for (kind in ReportKind.entries) {
            val prompt = ReportPrompt.build(snapshot, kind, "Intentional dieting")
            assertTrue(prompt.contains("PRIMARY HEALTH RECORD: Local health file"))
            assertTrue(prompt.contains("sleep_min: 1 measured days"))
            assertTrue(prompt.contains("hrv_rmssd_ms: 1 measured days"))
            assertTrue(prompt.contains("bp_sys_mmHg: 1 measured days"))
        }
    }

    @Test
    fun unnamedNutritionHasSeparateSubtotalsWithCoverageAndDeduplication() {
        val measurements = rows(
            listOf("record_id", "type", "local_date", "name", "kcal", "protein_g"),
            listOf("a", "nutrition", "2026-12-12", "", 120, 0),
            listOf("a", "nutrition", "2026-12-12", "", 120, 0),
            listOf("b", "nutrition", "2026-12-12", " ", 80, ""),
            listOf("c", "nutrition", "2026-12-12", "Soup", 300, 10),
            listOf("d", "nutrition", "2026-12-13", "", 999, 99),
        )
        val input = data(rows(listOf("date", "timezone")), measurements)
        val report = HealthRecordBuilder.build(input, ReportPeriod.ONE_WEEK, end)
        assertTrue(report.hasEvidence)
        assertTrue(report.summary.contains("Unnamed meals records=2 kcal_subtotal=200.00 n=2 protein_g_subtotal=0.00 n=1 carbs_g_subtotal=unavailable n=0"))
        assertTrue(report.summary.contains("food Soup records=1 kcal_subtotal=300.00 n=1"))
    }

    @Test
    fun onlyInPeriodRowsCountAsReportEvidence() {
        val emptyDaily = rows(listOf("date", "sleep_min"))
        val oldWorkout = rows(
            listOf("local_date", "record_id", "activity", "elapsed_min"),
            listOf("2026-12-01", "w1", "walking", 30.0),
        )
        val currentWorkout = rows(
            listOf("local_date", "record_id", "activity", "elapsed_min"),
            listOf("2026-12-12", "w2", "walking", 30.0),
        )
        fun build(workouts: JSONArray) = HealthRecordBuilder.build(
            LocalWorkbookData(
                daily = emptyDaily,
                workouts = workouts,
                measurements = null,
                title = "Health Bridge.xlsx",
                modified = "",
            ),
            ReportPeriod.ONE_WEEK,
            end,
        )
        assertFalse(build(oldWorkout).hasEvidence)
        assertTrue(build(currentWorkout).hasEvidence)
    }

    @Test
    fun dateColumnCanMoveWithoutHidingValidDays() {
        val daily = rows(
            listOf("source", "date", "sleep_min"),
            listOf("watch", "2026-12-11", 400),
        )
        val snapshot = HealthRecordBuilder.build(data(daily), ReportPeriod.ONE_WEEK, end)
        assertEquals(1, snapshot.days)
        assertTrue(snapshot.hasEvidence)
    }

    @Test
    fun shortSleepRecordsAreTreatedAsPartialAndExcludedFromNightlySeries() {
        val daily = rows(
            listOf("date", "sleep_min", "sleep_session_min", "deep_min", "rem_min", "awake_min"),
            listOf("2026-12-11", 420, 470, 60, 150, 50),
            listOf("2026-12-12", 93, 139, 0, 25, 46),
        )
        val snapshot = HealthRecordBuilder.build(data(daily), ReportPeriod.TWO_WEEKS, end)
        assertEquals(listOf(420.0), snapshot.series.getValue("sleep_min").map { it.value })
        assertTrue(snapshot.summary.contains("Short sleep records under 180 minutes"))
        assertTrue(snapshot.summary.contains("excluded from nightly sleep"))
    }

    @Test
    fun foodNamesAndSleepTimingAreIncludedWithoutAddingSleepSessionsAgain() {
        val measurements = rows(
            listOf("record_id", "local_date", "type", "name", "kcal", "start_utc", "end_utc", "sleep_min", "sleep_session_min"),
            listOf("food1", "2026-12-12", "nutrition", "Porridge", 350, "", "", "", ""),
            listOf("sleep1", "2026-12-12", "sleep", "", "", "2026-12-11T22:30:00Z", "2026-12-12T06:20:00Z", 420, 470),
        )
        val snapshot = HealthRecordBuilder.build(data(daily(), measurements), ReportPeriod.ONE_WEEK, end)
        assertTrue(snapshot.summary.contains("food Porridge"))
        assertTrue(snapshot.summary.contains("2026-12-11T22:30:00Z"))
        assertTrue(snapshot.summary.contains("context only; do not sum again"))
        assertEquals(420.0, snapshot.series.getValue("sleep_min").single().value, 0.001)
    }

    @Test
    fun labDatesUnitsAndRangesAreKeptAndHistoricalLabsAreLabelled() {
        val labs = rows(
            listOf("result_id", "sample_date", "test_name_sv", "result", "unit", "reference_range"),
            listOf("old", "2026-10-10", "Test", 4.0, "mmol/L", "3-5"),
            listOf("current", "2026-12-10", "Test", 4.5, "mmol/L", "3-5"),
            listOf("future", "2026-12-13", "FutureOnly", 999, "mmol/L", "3-5"),
        )
        val snapshot = HealthRecordBuilder.build(data(daily(), labs = labs), ReportPeriod.ONE_WEEK, end)
        assertTrue(snapshot.summary.contains("current | 2026-12-10 | Test | 4.5 | mmol/L | 3-5"))
        assertTrue(snapshot.summary.contains("HISTORICAL CONTEXT ONLY: latest prior sample 2026-10-10"))
        assertFalse(snapshot.summary.contains("FutureOnly"))
    }

    @Test
    fun blankSleepIsUnavailableRatherThanZeroOrWorkoutDerived() {
        val snapshot = HealthRecordBuilder.build(
            data(
                rows(
                    listOf("date", "sleep_min", "resting_hr_bpm"),
                    listOf("2026-12-12", "", ""),
                )
            ),
            ReportPeriod.ONE_WEEK,
            end,
        )
        assertFalse(snapshot.series.containsKey("sleep_min"))
        assertTrue(snapshot.summary.contains("sleep_min: 0 measured days"))
    }

    @Test
    fun duplicateDatesAndInvalidHeadersStopPreparation() {
        assertThrows(IllegalArgumentException::class.java) {
            HealthRecordBuilder.build(
                data(rows(listOf("date"), listOf("2026-12-12"), listOf("2026-12-12"))),
                ReportPeriod.ONE_WEEK,
                end,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            HealthRecordBuilder.build(data(rows(listOf("wrong"))), ReportPeriod.ONE_WEEK, end)
        }
    }

    @Test
    fun monthBoundsMatchTheAppPeriodAndUseExportTimezone() {
        val snapshot = HealthRecordBuilder.build(data(daily()), ReportPeriod.ONE_MONTH, end)
        assertEquals(end.minusDays(30), snapshot.start)
        assertEquals("Europe/Stockholm", snapshot.zone.id)
    }

    @Test
    fun allHistoryStartCoversEarlierMeasurements() {
        val daily = rows(
            listOf("date", "sleep_min", "timezone"),
            listOf("2026-12-12", 420, "Europe/Stockholm"),
        )
        val measurements = rows(
            listOf("record_id", "type", "local_date", "start_utc", "end_utc", "sleep_min", "sleep_session_min"),
            listOf("sleepOld", "sleep", "2026-11-20", "2026-11-19T22:30:00Z", "2026-11-20T06:00:00Z", 450, 450),
        )
        val snapshot = HealthRecordBuilder.build(
            LocalWorkbookData(
                daily = daily,
                workouts = rows(listOf("local_date")),
                measurements = measurements,
                title = "Health Bridge.xlsx",
                modified = "",
                zoneId = "Europe/Stockholm",
                endDate = LocalDate.parse("2026-12-13"),
            ),
            ReportPeriod.ALL,
        )
        assertEquals(LocalDate.parse("2026-11-20"), snapshot.start)
        assertEquals(1, snapshot.days)
        assertTrue(snapshot.summary.contains("2026-11-19T22:30:00Z"))
        assertTrue(snapshot.hasEvidence)
    }

    @Test
    fun frozenEndDateIsUsedWhenTodayIsNotPassed() {
        val frozen = data(daily()).copy(endDate = end, zoneId = "Europe/Stockholm")
        val snapshot = HealthRecordBuilder.build(frozen, ReportPeriod.ONE_WEEK)
        assertEquals(end, snapshot.endExclusive)
        assertEquals(1, snapshot.days)
        assertFalse(snapshot.summary.contains("999"))
    }
}
