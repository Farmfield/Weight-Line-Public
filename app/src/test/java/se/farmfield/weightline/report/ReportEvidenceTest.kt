package se.farmfield.weightline.report

import org.json.JSONArray
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReportEvidenceTest {
    private val end = LocalDate.parse("2026-12-13")
    private val start = LocalDate.parse("2026-12-06")

    private fun rows(vararg cells: List<Any?>): JSONArray = JSONArray(cells.map { JSONArray(it) })

    private fun evidence(
        daily: JSONArray? = null,
        workouts: JSONArray? = null,
        measurements: JSONArray? = null,
        labs: JSONArray? = null,
    ) = ReportEvidence.hasEvidence(daily, workouts, measurements, labs, start, end)

    @Test
    fun dateOnlyAndMetadataOnlyDailyRowsAreNotEvidence() {
        assertFalse(evidence(daily = rows(listOf("date"), listOf("2026-12-12"))))
        assertFalse(evidence(daily = rows(listOf("date", "timezone"), listOf("2026-12-12", "Europe/Stockholm"))))
        assertFalse(
            evidence(
                daily = rows(
                    listOf(
                        "date", "timezone", "source_apps", "last_synced_at", "nutrition_records_count",
                        "protein_g_records_count", "bp_readings_count", "weigh_in_count", "hr_samples_count",
                        "workout_count", "workout_distance_sessions_count", "workout_energy_sessions_count",
                    ),
                    listOf("2026-12-12", "Europe/Stockholm", "", "2026-12-13T06:00:00Z", 0, 0, 0, 0, 0, 0, 0, 0),
                ),
            )
        )
    }

    @Test
    fun unknownOrUnusedNumericColumnsAreNotEvidence() {
        assertFalse(
            evidence(
                daily = rows(
                    listOf("date", "timezone", "export_version", "height_cm", "bmr_kcal_per_day"),
                    listOf("2026-12-12", "Europe/Stockholm", 1, 180, 1700),
                )
            )
        )
        assertTrue(
            evidence(
                daily = rows(
                    listOf("date", "export_version", "steps"),
                    listOf("2026-12-12", 1, 0),
                )
            )
        )
    }

    @Test
    fun measuredZeroAndNutritionOnlyDailyRowsAreValidEvidence() {
        assertTrue(
            evidence(
                daily = rows(
                    listOf("date", "steps", "workout_count", "timezone"),
                    listOf("2026-12-12", 0, 0, "Europe/Stockholm"),
                )
            )
        )
        assertTrue(
            evidence(
                daily = rows(
                    listOf("date", "kcal_in", "nutrition_records_count", "timezone"),
                    listOf("2026-12-12", 1500, 1, "Europe/Stockholm"),
                )
            )
        )
    }

    @Test
    fun emptyOrUnsupportedMeasurementsRowsAreNotEvidence() {
        assertFalse(
            evidence(
                measurements = rows(
                    listOf("record_id", "type", "local_date", "kcal", "name"),
                    listOf("m1", "unsupported_sensor", "2026-12-12", 123, "Mystery"),
                )
            )
        )
        assertFalse(
            evidence(
                measurements = rows(
                    listOf("record_id", "type", "local_date", "kcal", "name"),
                    listOf("m1", "nutrition", "2026-12-12", "", ""),
                )
            )
        )
        assertTrue(
            evidence(
                measurements = rows(
                    listOf("record_id", "type", "local_date", "kcal", "name"),
                    listOf("m1", "nutrition", "2026-12-12", "", "Porridge"),
                )
            )
        )
        assertTrue(
            evidence(
                measurements = rows(
                    listOf("record_id", "type", "local_date", "sys_mmHg", "dia_mmHg", "name"),
                    listOf("bp1", "blood_pressure", "2026-12-12", 124, 77, "Blood pressure"),
                )
            )
        )
        // Measurement types/values that never enter the prepared report are not evidence.
        assertFalse(
            evidence(
                measurements = rows(
                    listOf("record_id", "type", "local_date", "weight_kg", "exercise_min"),
                    listOf("w1", "weight", "2026-12-12", 99.0, ""),
                )
            )
        )
        assertFalse(
            evidence(
                measurements = rows(
                    listOf("record_id", "type", "local_date", "exercise_min"),
                    listOf("e1", "exercise", "2026-12-12", 30.0),
                )
            )
        )
        assertFalse(
            evidence(
                measurements = rows(
                    listOf("record_id", "type", "local_date", "sleep_min", "unknown_value"),
                    listOf("s1", "sleep", "2026-12-12", "", 1),
                )
            )
        )
        assertTrue(
            evidence(
                measurements = rows(
                    listOf("record_id", "type", "local_date", "sleep_min"),
                    listOf("s1", "sleep", "2026-12-12", 0),
                )
            )
        )
    }

    @Test
    fun emptyWorkoutRowsAreNotEvidenceButRealOrZeroWorkoutsAre() {
        assertFalse(
            evidence(
                workouts = rows(
                    listOf("record_id", "local_date", "activity", "elapsed_min", "hr_samples_count"),
                    listOf("w1", "2026-12-12", "walking", "", 0),
                )
            )
        )
        assertFalse(
            evidence(
                workouts = rows(
                    listOf("record_id", "local_date"),
                    listOf("w1", "2026-12-12"),
                )
            )
        )
        assertTrue(
            evidence(
                workouts = rows(
                    listOf("record_id", "local_date", "activity", "elapsed_min"),
                    listOf("w1", "2026-12-12", "walking", 35.0),
                )
            )
        )
        assertTrue(
            evidence(
                workouts = rows(
                    listOf("record_id", "local_date", "activity", "elapsed_min"),
                    listOf("w1", "2026-12-12", "walking", 0.0),
                )
            )
        )
    }

    @Test
    fun outOfPeriodAndTodayRowsDoNotCount() {
        assertFalse(
            evidence(
                daily = rows(
                    listOf("date", "sleep_min"),
                    listOf("2026-12-01", 420),
                    listOf("2026-12-13", 420),
                )
            )
        )
        assertTrue(
            evidence(
                daily = rows(
                    listOf("date", "sleep_min"),
                    listOf("2026-12-01", 420),
                    listOf("2026-12-12", 420),
                )
            )
        )
    }

    @Test
    fun labsRowsNeedADateAndUsableContent() {
        assertFalse(
            evidence(
                labs = rows(
                    listOf("sample_date", "test_name", "result"),
                    listOf("2026-12-10", "", ""),
                )
            )
        )
        assertTrue(
            evidence(
                labs = rows(
                    listOf("sample_date", "test_name", "result"),
                    listOf("2026-12-10", "Test", 4.5),
                )
            )
        )
    }

    @Test
    fun zeppOnlyEvidenceStillPassesTheFinalGuard() {
        assertFalse(ReportGenerationGuard.hasUsableEvidence(false, false, 0))
        assertTrue(ReportGenerationGuard.hasUsableEvidence(false, true, 0))
        assertTrue(ReportGenerationGuard.hasUsableEvidence(false, false, 1))
        assertTrue(ReportGenerationGuard.hasUsableEvidence(true, false, 0))
    }
}
