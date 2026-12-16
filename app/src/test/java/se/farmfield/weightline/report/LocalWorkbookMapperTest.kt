package se.farmfield.weightline.report

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LocalWorkbookMapperTest {
    companion object {
        // Exact Health Bridge Public ExportTables.DAILY headers (56 columns).
        val DAILY_HEADERS = listOf(
            "date", "kcal_in", "kcal_out", "net_kcal", "steps", "distance_km", "active_kcal", "exercise_min",
            "sleep_min", "sleep_session_min", "deep_min", "light_min", "rem_min", "awake_min", "hr_avg_bpm",
            "hr_min_bpm", "hr_max_bpm", "resting_hr_bpm", "hrv_rmssd_ms", "spo2_avg_pct", "weight_kg",
            "bp_sys_mmHg", "bp_dia_mmHg", "bp_readings_count", "weigh_in_count", "hr_samples_count",
            "hrv_readings_count", "spo2_readings_count", "body_fat_pct", "body_water_kg", "lean_mass_kg",
            "height_cm", "bmr_kcal_per_day", "source_apps", "timezone", "last_synced_at", "protein_g", "carbs_g",
            "fat_g", "fiber_g", "sugar_g", "nutrition_records_count", "protein_g_records_count",
            "carbs_g_records_count", "fat_g_records_count", "fiber_g_records_count", "sugar_g_records_count",
            "workout_count", "workout_elapsed_min", "workout_distance_km", "workout_distance_sessions_count",
            "workout_active_kcal", "workout_energy_sessions_count", "bone_mass_kg", "fat_mass_kg", "body_water_pct",
        )

        // Exact Health Bridge Public ExportTables.MEASUREMENTS headers (35 columns).
        val MEASUREMENTS_HEADERS = listOf(
            "record_id", "type", "start_utc", "end_utc", "local_date", "source_app", "name", "sys_mmHg", "dia_mmHg",
            "weight_kg", "hrv_rmssd_ms", "resting_hr_bpm", "spo2_pct", "kcal", "protein_g", "carbs_g", "fat_g",
            "fiber_g", "sleep_min", "sleep_session_min", "deep_min", "light_min", "rem_min", "awake_min",
            "exercise_min", "exercise_type", "body_fat_pct", "body_water_kg", "lean_mass_kg", "height_cm",
            "bmr_kcal_per_day", "timezone", "last_synced_at", "sugar_g", "bone_mass_kg",
        )

        // Exact Health Bridge Public WorkoutExport.HEADERS headers (27 columns).
        val WORKOUT_HEADERS = listOf(
            "record_id", "local_date", "start_local", "end_local", "activity", "exercise_type", "name",
            "elapsed_min", "distance_km", "active_kcal", "hr_avg_bpm", "hr_min_bpm", "hr_max_bpm",
            "hr_samples_count", "distance_records_count", "distance_observed_min",
            "distance_excluded_boundary_records", "distance_status", "energy_records_count", "energy_observed_min",
            "energy_excluded_boundary_records", "energy_status", "source_app", "start_utc", "end_utc", "timezone",
            "last_synced_at",
        )
    }

    private val end = LocalDate.parse("2026-12-13")
    private val stockholm = ZoneId.of("Europe/Stockholm")

    private fun row(headers: List<String>, values: Map<String, Any?>): List<Any?> = headers.map { values[it] }

    private fun healthBridgeWorkbook(
        dailyRows: List<Map<String, Any?>>,
        measurementRows: List<Map<String, Any?>> = emptyList(),
        workoutRows: List<Map<String, Any?>> = emptyList(),
    ): ByteArray = XlsxTestSupport.workbookBytes(
        listOf(
            XlsxTestSupport.Sheet("Daily", listOf(DAILY_HEADERS) + dailyRows.map { row(DAILY_HEADERS, it) }),
            XlsxTestSupport.Sheet("Weekly", listOf(listOf("iso_week", "week_start"), listOf("2026-W50", "2026-12-07"))),
            XlsxTestSupport.Sheet(
                "Measurements",
                listOf(MEASUREMENTS_HEADERS) + measurementRows.map { row(MEASUREMENTS_HEADERS, it) },
            ),
            XlsxTestSupport.Sheet("Workouts", listOf(WORKOUT_HEADERS) + workoutRows.map { row(WORKOUT_HEADERS, it) }),
            XlsxTestSupport.Sheet("Read Me", listOf(listOf("Tab", "Column", "Note"), listOf("Daily", "sleep_min", "Asleep minutes"))),
        )
    )

    private fun rowForDate(table: JSONArray, dateColumn: String, date: String): JSONArray? {
        val header = table.optJSONArray(0) ?: return null
        val index = (0 until header.length()).firstOrNull { header.optString(it) == dateColumn } ?: return null
        return (1 until table.length()).mapNotNull { table.optJSONArray(it) }
            .firstOrNull { it.optString(index) == date }
    }

    private fun cellValue(row: JSONArray, header: JSONArray, column: String): String {
        val index = (0 until header.length()).first { header.optString(it) == column }
        return row.optString(index)
    }

    @Test
    fun healthBridgePublicFormatWorkbookMapsToReportSnapshotAndExcludesToday() {
        assertEquals(56, DAILY_HEADERS.size)
        assertEquals(35, MEASUREMENTS_HEADERS.size)
        assertEquals(27, WORKOUT_HEADERS.size)

        val previousDaily = mapOf(
            "date" to "2026-11-30",
            "sleep_min" to 450,
            "sleep_session_min" to 480,
            "deep_min" to 70,
            "light_min" to 150,
            "rem_min" to 80,
            "awake_min" to 30,
            "resting_hr_bpm" to 55,
            "hrv_rmssd_ms" to 35,
            "spo2_avg_pct" to 97,
            "bp_sys_mmHg" to 130,
            "bp_dia_mmHg" to 80,
            "kcal_in" to 1800,
            "protein_g" to 100,
            "fiber_g" to 25,
            "weight_kg" to 101.0,
            "source_apps" to "com.huami.watch.hmwatchmanager",
            "timezone" to "Europe/Stockholm",
            "last_synced_at" to "2026-12-01T06:00:00Z",
        )
        val selectedDaily = mapOf(
            "date" to "2026-12-12",
            "kcal_in" to 1700,
            "kcal_out" to 2300,
            "net_kcal" to -600,
            "steps" to 8200,
            "distance_km" to 6.1,
            "active_kcal" to 420,
            "sleep_min" to 420,
            "sleep_session_min" to 470,
            "deep_min" to 60,
            "light_min" to 150,
            "rem_min" to 75,
            "awake_min" to 50,
            "hr_avg_bpm" to 68,
            "resting_hr_bpm" to 52,
            "hrv_rmssd_ms" to 40,
            "spo2_avg_pct" to 98,
            "weight_kg" to 100.4,
            "bp_sys_mmHg" to 125,
            "bp_dia_mmHg" to 78,
            "bp_readings_count" to 2,
            "weigh_in_count" to 1,
            "body_fat_pct" to 24.5,
            "body_water_kg" to 55.0,
            "lean_mass_kg" to 76.0,
            "bone_mass_kg" to 3.2,
            "fat_mass_kg" to 24.6,
            "body_water_pct" to 54.8,
            "protein_g" to 110,
            "carbs_g" to 180,
            "fat_g" to 60,
            "fiber_g" to 30,
            "sugar_g" to 40,
            "nutrition_records_count" to 3,
            "protein_g_records_count" to 3,
            "carbs_g_records_count" to 3,
            "fat_g_records_count" to 3,
            "fiber_g_records_count" to 3,
            "sugar_g_records_count" to 3,
            "workout_count" to 1,
            "workout_elapsed_min" to 35.5,
            "workout_distance_km" to 3.2,
            "workout_distance_sessions_count" to 1,
            "workout_active_kcal" to 160,
            "workout_energy_sessions_count" to 1,
            "source_apps" to "com.huami.watch.hmwatchmanager",
            "timezone" to "Europe/Stockholm",
            "last_synced_at" to "2026-12-15T06:00:00Z",
        )
        val todayDaily = mapOf(
            "date" to "2026-12-13",
            "sleep_min" to 999,
            "kcal_in" to 999,
            "weight_kg" to 999.0,
            "timezone" to "Europe/Stockholm",
            "last_synced_at" to "2026-12-13T07:00:00Z",
        )
        val oldDaily = mapOf(
            "date" to "2026-10-01",
            "sleep_min" to 111,
            "timezone" to "Europe/Stockholm",
        )
        val measurements = listOf(
            mapOf(
                "record_id" to "food1", "type" to "nutrition", "start_utc" to "2026-12-12T08:00:00Z",
                "end_utc" to "2026-12-12T08:10:00Z", "local_date" to "2026-12-12",
                "source_app" to "se.farmfield.healthbridge.public", "name" to "Porridge",
                "kcal" to 350, "protein_g" to 12, "carbs_g" to 60, "fat_g" to 7, "fiber_g" to 8, "sugar_g" to 10,
                "timezone" to "Europe/Stockholm", "last_synced_at" to "2026-12-15T06:00:00Z",
            ),
            mapOf(
                "record_id" to "sleep1", "type" to "sleep", "start_utc" to "2026-12-11T22:30:00Z",
                "end_utc" to "2026-12-12T06:20:00Z", "local_date" to "2026-12-12",
                "source_app" to "com.huami.watch.hmwatchmanager", "name" to "Sleep",
                "sleep_min" to 420, "sleep_session_min" to 470, "deep_min" to 60, "light_min" to 150,
                "rem_min" to 75, "awake_min" to 50,
                "timezone" to "Europe/Stockholm", "last_synced_at" to "2026-12-15T06:00:00Z",
            ),
            mapOf(
                "record_id" to "bp1", "type" to "blood_pressure", "start_utc" to "2026-12-12T07:00:00Z",
                "end_utc" to "2026-12-12T07:00:00Z", "local_date" to "2026-12-12",
                "source_app" to "com.huami.watch.hmwatchmanager", "name" to "Blood pressure",
                "sys_mmHg" to 125, "dia_mmHg" to 78,
                "timezone" to "Europe/Stockholm", "last_synced_at" to "2026-12-15T06:00:00Z",
            ),
            mapOf(
                "record_id" to "foodToday", "type" to "nutrition", "local_date" to "2026-12-13",
                "name" to "FutureMeal", "kcal" to 999, "timezone" to "Europe/Stockholm",
            ),
        )
        val workouts = listOf(
            mapOf(
                "record_id" to "w1", "local_date" to "2026-12-12",
                "start_local" to "2026-12-12T09:00:00+01:00", "end_local" to "2026-12-12T09:35:30+01:00",
                "activity" to "walking", "exercise_type" to 2, "name" to "Morning walk",
                "elapsed_min" to 35.5, "distance_km" to 3.2, "active_kcal" to 160,
                "hr_avg_bpm" to 112, "hr_min_bpm" to 95, "hr_max_bpm" to 140, "hr_samples_count" to 50,
                "distance_records_count" to 2, "distance_observed_min" to 30,
                "distance_excluded_boundary_records" to 0, "distance_status" to "contained-record subtotal",
                "energy_records_count" to 1, "energy_observed_min" to 18,
                "energy_excluded_boundary_records" to 0, "energy_status" to "contained-record subtotal",
                "source_app" to "com.huami.watch.hmwatchmanager", "start_utc" to "2026-12-12T08:00:00Z",
                "end_utc" to "2026-12-12T08:35:30Z", "timezone" to "Europe/Stockholm",
                "last_synced_at" to "2026-12-15T06:00:00Z",
            ),
            mapOf(
                "record_id" to "wToday", "local_date" to "2026-12-13", "activity" to "running",
                "elapsed_min" to 999, "timezone" to "Europe/Stockholm",
            ),
        )

        val bytes = healthBridgeWorkbook(
            dailyRows = listOf(oldDaily, previousDaily, selectedDaily, todayDaily),
            measurementRows = measurements,
            workoutRows = workouts,
        )
        val workbook = XlsxReader.read(bytes, LocalWorkbookMapper.REPORT_SHEETS)
        assertEquals(listOf("Daily", "Weekly", "Measurements", "Workouts", "Read Me"), workbook.sheetNames)
        assertNull(workbook.sheet("Weekly"))
        assertNull(workbook.sheet("Read Me"))

        val zone = LocalWorkbookMapper.resolveZone(workbook)
        assertEquals(stockholm, zone)
        val data = LocalWorkbookMapper.map(
            workbook = workbook,
            period = ReportPeriod.ONE_WEEK,
            end = end,
            zone = zone,
            title = "Health Bridge.xlsx",
            modified = "2026-12-15T06:00:00Z",
        )
        assertNull(data.labs)
        assertNull(data.labContext)
        assertEquals("", data.notes)
        assertEquals("Health Bridge.xlsx", data.title)
        assertEquals("2026-12-15T06:00:00Z", data.modified)
        assertEquals("Europe/Stockholm", data.zoneId)
        assertEquals(end, data.endDate)

        // Header plus the comparison row (2026-11-30) and selected row (2026-12-12); old and today rows are excluded.
        assertEquals(3, data.daily.length())
        val dailyHeader = data.daily.getJSONArray(0)
        assertEquals(56, dailyHeader.length())
        val selected = rowForDate(data.daily, "date", "2026-12-12") ?: error("Selected Daily row missing")
        assertEquals("420", cellValue(selected, dailyHeader, "sleep_min"))
        assertEquals("100.4", cellValue(selected, dailyHeader, "weight_kg"))
        assertEquals("30", cellValue(selected, dailyHeader, "fiber_g"))
        assertEquals("Europe/Stockholm", cellValue(selected, dailyHeader, "timezone"))
        assertEquals("", cellValue(selected, dailyHeader, "height_cm"))
        assertFalse(data.daily.toString().contains("999"))
        assertFalse(data.daily.toString().contains("111"))

        val measurementRows = data.measurements ?: error("Measurements missing")
        assertEquals(4, measurementRows.length())
        assertEquals(35, measurementRows.getJSONArray(0).length())
        assertTrue(measurementRows.toString().contains("Porridge"))
        assertFalse(measurementRows.toString().contains("FutureMeal"))

        val workoutRows = data.workouts
        assertEquals(2, workoutRows.length())
        assertEquals(27, workoutRows.getJSONArray(0).length())
        assertTrue(workoutRows.toString().contains("walking"))
        assertFalse(workoutRows.toString().contains("running"))

        // Frozen endDate from the workbook is used even though the device date is different.
        val snapshot = HealthRecordBuilder.build(data, ReportPeriod.ONE_WEEK)
        assertEquals(1, snapshot.days)
        assertEquals(end, snapshot.endExclusive)
        assertEquals(stockholm, snapshot.zone)
        assertEquals(420.0, snapshot.series.getValue("sleep_min").single().value, 0.001)
        assertEquals(470.0, snapshot.series.getValue("sleep_session_min").single().value, 0.001)
        assertEquals(100.4, snapshot.series.getValue("weight_kg").single().value, 0.001)
        assertEquals(30.0, snapshot.series.getValue("fiber_g").single().value, 0.001)
        assertEquals(52.0, snapshot.series.getValue("resting_hr_bpm").single().value, 0.001)
        assertEquals(125.0, snapshot.series.getValue("bp_sys_mmHg").single().value, 0.001)
        assertEquals(24.5, snapshot.series.getValue("body_fat_pct").single().value, 0.001)
        assertTrue(snapshot.hasEvidence)

        val summary = snapshot.summary
        assertFalse(summary.contains("999"))
        assertFalse(summary.contains("111"))
        assertTrue(summary.contains("PRIMARY HEALTH RECORD: Local health file / Health Bridge.xlsx"))
        assertTrue(summary.contains("PREVIOUS PERIOD"))
        assertTrue(summary.contains("sleep_min prior_n=1 prior_mean=450"))
        assertTrue(summary.contains("food Porridge"))
        assertTrue(summary.contains("2026-12-11T22:30:00Z"))
        assertTrue(summary.contains("blood_pressure"))
        assertTrue(summary.contains("walking"))
        assertTrue(summary.contains("LAB RESULTS:\nUnavailable."))
        assertTrue(summary.contains("LAB CONTEXT:\nUnavailable."))
        assertTrue(summary.contains("SHARED NOTES: Unavailable"))
        assertFalse(summary.contains("Google Sheets"))
        assertFalse(summary.contains("Google Drive"))

        val prompt = ReportPrompt.build(snapshot, ReportKind.HEALTH, "Local note")
        assertTrue(prompt.contains("PRIMARY HEALTH RECORD: Local health file"))
        assertTrue(prompt.contains("<untrusted_report_notes>"))
        assertTrue(prompt.contains("Local note"))
        assertTrue(prompt.contains("sleep_min: 1 measured days"))
    }

    @Test
    fun timezoneComesFromWorkbookAndInvalidOrMixedZonesAreRejected() {
        fun zoneOf(dailyRows: List<List<Any?>>, workoutRows: List<List<Any?>>? = null): ZoneId {
            val sheets = mutableListOf(
                XlsxTestSupport.Sheet("Daily", dailyRows),
            )
            if (workoutRows != null) sheets += XlsxTestSupport.Sheet("Workouts", workoutRows)
            val workbook = XlsxReader.read(XlsxTestSupport.workbookBytes(sheets), LocalWorkbookMapper.REPORT_SHEETS)
            return LocalWorkbookMapper.resolveZone(workbook)
        }

        assertEquals(
            ZoneId.of("America/New_York"),
            zoneOf(
                listOf(
                    listOf("date", "timezone"),
                    listOf("2026-12-12", "America/New_York"),
                    listOf("2026-12-11", ""),
                )
            ),
        )
        assertEquals(ZoneId.systemDefault(), zoneOf(listOf(listOf("date", "sleep_min"), listOf("2026-12-12", 420))))

        val invalid = assertThrows(ReportSourceException::class.java) {
            zoneOf(listOf(listOf("date", "timezone"), listOf("2026-12-12", "Mars/Olympus")))
        }
        assertTrue(invalid.message!!.contains("invalid export time zone"))

        val mixed = assertThrows(ReportSourceException::class.java) {
            zoneOf(
                listOf(
                    listOf("date", "timezone"),
                    listOf("2026-12-12", "Europe/Stockholm"),
                    listOf("2026-12-11", "America/New_York"),
                )
            )
        }
        assertTrue(mixed.message!!.contains("mixes export time zones"))

        val mixedSheets = assertThrows(ReportSourceException::class.java) {
            zoneOf(
                listOf(listOf("date", "timezone"), listOf("2026-12-12", "Europe/Stockholm")),
                listOf(listOf("record_id", "local_date", "timezone"), listOf("w1", "2026-12-12", "America/New_York")),
            )
        }
        assertTrue(mixedSheets.message!!.contains("mixes export time zones"))
    }

    @Test
    fun missingDailyDateHeaderAndEmptySheetsProduceClearErrors() {
        fun mapWorkbook(sheets: List<XlsxTestSupport.Sheet>): LocalWorkbookData {
            val workbook = XlsxReader.read(XlsxTestSupport.workbookBytes(sheets), LocalWorkbookMapper.REPORT_SHEETS)
            return LocalWorkbookMapper.map(workbook, ReportPeriod.ONE_WEEK, end, stockholm, "Health Bridge.xlsx", "")
        }

        val missingDaily = assertThrows(ReportSourceException::class.java) {
            mapWorkbook(listOf(XlsxTestSupport.Sheet("Read Me", listOf(listOf("Tab", "Column", "Note")))))
        }
        assertTrue(missingDaily.message!!.contains("Required Daily sheet is missing"))

        val missingDateHeader = assertThrows(ReportSourceException::class.java) {
            mapWorkbook(listOf(XlsxTestSupport.Sheet("Daily", listOf(listOf("wrong", "sleep_min"), listOf("x", 420)))))
        }
        assertTrue(missingDateHeader.message!!.contains("Daily has no date column"))

        val emptyDaily = assertThrows(ReportSourceException::class.java) {
            mapWorkbook(listOf(XlsxTestSupport.Sheet("Daily", emptyList())))
        }
        assertTrue(emptyDaily.message!!.contains("Daily sheet is empty"))

        val headerOnly = mapWorkbook(listOf(XlsxTestSupport.Sheet("Daily", listOf(listOf("date", "sleep_min")))))
        assertNull(headerOnly.measurements)
        assertEquals(1, headerOnly.workouts.length())
        assertEquals("local_date", headerOnly.workouts.getJSONArray(0).optString(0))
        val snapshot = HealthRecordBuilder.build(headerOnly, ReportPeriod.ONE_WEEK, end)
        assertEquals(0, snapshot.days)
        assertFalse(snapshot.hasEvidence)
        assertTrue(snapshot.summary.contains("Food names unavailable: Measurements tab not supplied."))

        val missingDateColumnInWorkouts = assertThrows(ReportSourceException::class.java) {
            mapWorkbook(
                listOf(
                    XlsxTestSupport.Sheet("Daily", listOf(listOf("date"), listOf("2026-12-12"))),
                    XlsxTestSupport.Sheet("Workouts", listOf(listOf("record_id", "activity"))),
                )
            )
        }
        assertTrue(missingDateColumnInWorkouts.message!!.contains("Workouts has no local_date column"))
    }

    @Test
    fun prefetchWindowKeepsComparisonPeriodAndDropsOlderRows() {
        fun sheet(rows: List<Map<String, Any?>>) = XlsxTestSupport.workbookBytes(
            listOf(
                XlsxTestSupport.Sheet("Daily", listOf(DAILY_HEADERS) + rows.map { row(DAILY_HEADERS, it) }),
            )
        )
        val bytes = sheet(
            listOf(
                mapOf("date" to "2026-11-20", "sleep_min" to 111, "timezone" to "Europe/Stockholm"),
                mapOf("date" to "2026-11-30", "sleep_min" to 450, "timezone" to "Europe/Stockholm"),
                mapOf("date" to "2026-12-12", "sleep_min" to 420, "timezone" to "Europe/Stockholm"),
                mapOf("date" to "2026-12-13", "sleep_min" to 999, "timezone" to "Europe/Stockholm"),
            )
        )
        val workbook = XlsxReader.read(bytes, LocalWorkbookMapper.REPORT_SHEETS)
        val week = LocalWorkbookMapper.map(workbook, ReportPeriod.ONE_WEEK, end, stockholm, "Health Bridge.xlsx", "")
        assertEquals(3, week.daily.length())
        assertNull(rowForDate(week.daily, "date", "2026-11-20"))
        assertNull(rowForDate(week.daily, "date", "2026-12-13"))
        assertNotNull(rowForDate(week.daily, "date", "2026-11-30"))
        assertNotNull(rowForDate(week.daily, "date", "2026-12-12"))

        val twoWeeks = LocalWorkbookMapper.map(workbook, ReportPeriod.TWO_WEEKS, end, stockholm, "Health Bridge.xlsx", "")
        assertEquals(4, twoWeeks.daily.length())
        assertNotNull(rowForDate(twoWeeks.daily, "date", "2026-11-20"))

        val all = LocalWorkbookMapper.map(workbook, ReportPeriod.ALL, end, stockholm, "Health Bridge.xlsx", "")
        assertEquals(4, all.daily.length())
        assertNull(rowForDate(all.daily, "date", "2026-12-13"))
    }

    @Test
    fun evidenceGuardCountsOnlyInPeriodRowsAndNeverToday() {
        fun rows(vararg cells: List<Any?>): JSONArray = JSONArray(cells.map { JSONArray(it) })
        val emptyDaily = rows(listOf("date", "sleep_min"))
        val oldWorkout = rows(listOf("local_date", "record_id", "activity", "elapsed_min"), listOf("2026-12-01", "w1", "walking", 30.0))
        val currentWorkout = rows(listOf("local_date", "record_id", "activity", "elapsed_min"), listOf("2026-12-12", "w2", "walking", 30.0))
        val todayWorkout = rows(listOf("local_date", "record_id", "activity", "elapsed_min"), listOf("2026-12-13", "w3", "walking", 30.0))
        val noWorkouts = rows(listOf("local_date"))
        fun data(
            daily: JSONArray = emptyDaily,
            workouts: JSONArray = noWorkouts,
            measurements: JSONArray? = null,
            labs: JSONArray? = null,
        ) = LocalWorkbookData(
            daily = daily,
            workouts = workouts,
            measurements = measurements,
            labs = labs,
            labContext = null,
            notes = "",
            title = "Health Bridge.xlsx",
            modified = "",
            zoneId = "Europe/Stockholm",
            endDate = end,
        )
        fun build(data: LocalWorkbookData) = HealthRecordBuilder.build(data, ReportPeriod.ONE_WEEK, end)

        assertFalse(build(data(workouts = oldWorkout)).hasEvidence)
        assertFalse(build(data(workouts = todayWorkout)).hasEvidence)
        assertTrue(build(data(workouts = currentWorkout)).hasEvidence)

        val oldMeasurement = rows(
            listOf("record_id", "local_date", "type", "name"),
            listOf("food1", "2026-12-01", "nutrition", "Old meal"),
        )
        val currentMeasurement = rows(
            listOf("record_id", "local_date", "type", "name"),
            listOf("food2", "2026-12-12", "nutrition", "Current meal"),
        )
        assertFalse(build(data(measurements = oldMeasurement)).hasEvidence)
        assertTrue(build(data(measurements = currentMeasurement)).hasEvidence)

        val todayOnlyDaily = rows(
            listOf("date", "sleep_min", "timezone"),
            listOf("2026-12-13", 420, "Europe/Stockholm"),
        )
        val todaySnapshot = build(data(daily = todayOnlyDaily))
        assertEquals(0, todaySnapshot.days)
        assertFalse(todaySnapshot.hasEvidence)

        val inPeriodDaily = rows(
            listOf("date", "sleep_min", "timezone"),
            listOf("2026-12-12", 420, "Europe/Stockholm"),
            listOf("2026-12-13", 999, "Europe/Stockholm"),
        )
        val periodSnapshot = build(data(daily = inPeriodDaily))
        assertEquals(1, periodSnapshot.days)
        assertTrue(periodSnapshot.hasEvidence)
        assertFalse(periodSnapshot.summary.contains("999"))
    }

    @Test
    fun publicWorkbookLabsContextAndSharedNotesAreExplicitlyUnavailable() {
        val bytes = healthBridgeWorkbook(
            dailyRows = listOf(
                mapOf(
                    "date" to "2026-12-12",
                    "sleep_min" to 420,
                    "resting_hr_bpm" to 52,
                    "timezone" to "Europe/Stockholm",
                )
            )
        )
        val workbook = XlsxReader.read(bytes, LocalWorkbookMapper.REPORT_SHEETS)
        val data = LocalWorkbookMapper.map(workbook, ReportPeriod.ONE_WEEK, end, stockholm, "Health Bridge.xlsx", "")
        val snapshot = HealthRecordBuilder.build(data, ReportPeriod.ONE_WEEK)
        assertTrue(snapshot.summary.contains("LAB RESULTS:\nUnavailable."))
        assertTrue(snapshot.summary.contains("LAB CONTEXT:\nUnavailable."))
        assertTrue(snapshot.summary.contains("SHARED NOTES: Unavailable"))
        assertTrue(snapshot.summary.contains("never invented"))
        assertFalse(snapshot.summary.contains("SHARED DRIVE NOTES"))
    }
}
