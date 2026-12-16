package se.farmfield.weightline.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class CalibrationEngineTest {

    private val today = LocalDate.of(2026, 12, 7)
    private val settings = AppSettings(
        baselineExpenditureKcal = 2_277.0,
        intakeTargetKcal = 1_800.0,
        targetWeightKg = 88.0,
        exerciseCorrectionFactor = 1.0,
    )

    private fun series(days: Int, slopeKgPerDay: Double = -790.0 / KCAL_PER_KG): List<DailyAggregate> {
        val start = today.minusDays((days - 1).toLong())
        return (0 until days).map { index ->
            val day = start.plusDays(index.toLong())
            val weight = 101.5 + slopeKgPerDay * index
            DailyAggregate(
                day = day,
                weight = DailyWeight(day, weight, "test", Instant.now()),
                body = null,
                nutrition = DailyNutrition(
                    day = day,
                    kcal = 1_800.0,
                    proteinG = 120.0,
                    carbsG = 172.5,
                    fatG = 70.0,
                    entryCount = 1,
                    energyPartial = false,
                    macrosPartial = false,
                ),
                activity = DailyActivity(day, activeKcal = 313.0, source = "test"),
            )
        }
    }

    @Test
    fun perfectTwentyEightDayDataRecoversBaseline() {
        // A week of preceding data lets the rolling average at the start of the
        // 28-day calibration window use a complete seven-day window.
        val result = CalibrationEngine.calibrate(series(35), settings, 28, today)
        assertEquals(CalibrationReliability.REASONABLE, result.reliability)
        assertEquals(28, result.weightDays)
        assertEquals(28, result.energyDays)
        assertEquals(1_800.0, result.averageIntakeKcal!!, 1.0)
        assertEquals(2_590.0, result.averageExpenditureKcal!!, 1.0)
        assertEquals(790.0, result.averageDeficitKcal!!, 1.0)
        assertEquals(-790.0 * 28 / KCAL_PER_KG, result.observedWeightChangeKg!!, 0.02)
        assertEquals(-790.0 * 28 / KCAL_PER_KG, result.predictedWeightChangeKg!!, 0.02)
        assertEquals(0.0, result.differenceKg!!, 0.03)
        assertEquals(2_590.0, result.effectiveExpenditureKcal!!, 1.0)
        assertNotNull(result.suggestedBaselineKcal)
        assertEquals(2_277.0, result.suggestedBaselineKcal!!, 2.0)
        assertNotNull(result.suggestedCorrectionFactor)
        assertEquals(1.0, result.suggestedCorrectionFactor!!, 0.02)
    }

    @Test
    fun partialAndCurrentDaysAreExcludedFromCalibration() {
        val base = series(35).toMutableList()
        val partialIndex = 20
        base[partialIndex] = base[partialIndex].copy(
            nutrition = base[partialIndex].nutrition!!.copy(kcal = 200.0, energyPartial = true),
        )
        base[base.lastIndex] = base[base.lastIndex].copy(
            nutrition = base[base.lastIndex].nutrition!!.copy(kcal = 200.0, energyPartial = true),
        )

        val result = CalibrationEngine.calibrate(base, settings, 28, today)

        assertEquals(today.minusDays(1), result.endDate)
        assertEquals(27, result.intakeDays)
        assertEquals(27, result.energyDays)
        assertEquals(1_800.0, result.averageIntakeKcal!!, 0.01)
        assertEquals(2_590.0, result.averageExpenditureKcal!!, 0.01)
        assertEquals(790.0, result.averageDeficitKcal!!, 0.01)
    }

    @Test
    fun shortPeriodIsMarkedLessReliable() {
        val result = CalibrationEngine.calibrate(series(14), settings, 14, today)
        assertEquals(CalibrationReliability.SHORT, result.reliability)
        assertTrue(result.note.contains("28", ignoreCase = true))
    }

    @Test
    fun insufficientDataProducesLimitedResult() {
        val result = CalibrationEngine.calibrate(emptyList(), settings, 28, today)
        assertEquals(CalibrationReliability.INSUFFICIENT, result.reliability)
        assertEquals(null, result.averageIntakeKcal)
        assertEquals(null, result.averageDeficitKcal)
        assertEquals(null, result.observedWeightChangeKg)
        assertEquals(null, result.predictedWeightChangeKg)
        assertEquals(null, result.suggestedBaselineKcal)
    }

    @Test
    fun observedTrendUsesSmoothedDirectionRatherThanSinglePoints() {
        val base = series(35).toMutableList()
        // Add a sharp water-weight spike on one day.
        val index = 20
        val day = base[index].day
        base[index] = base[index].copy(
            weight = DailyWeight(day, base[index].weight!!.weightKg + 1.5, "test", Instant.now())
        )
        val result = CalibrationEngine.calibrate(base, settings, 28, today)
        assertNotNull(result.observedTrendKgPerDay)
        assertTrue(result.observedTrendKgPerDay!! < 0.0)
    }
}
