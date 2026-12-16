package se.farmfield.weightline.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class MaintenanceEngineTest {

    private val today = LocalDate.of(2026, 12, 7)
    private val settings = AppSettings(
        operatingMode = OperatingMode.MAINTENANCE,
        maintenanceLowerKg = 87.0,
        maintenanceUpperKg = 90.0,
        baselineExpenditureKcal = 2_277.0,
        intakeTargetKcal = 1_800.0,
    )

    private fun series(days: Int, weight: Double): List<DailyAggregate> {
        val start = today.minusDays((days - 1).toLong())
        return (0 until days).map { index ->
            val day = start.plusDays(index.toLong())
            DailyAggregate(
                day = day,
                weight = DailyWeight(day, weight, "test", Instant.now()),
                body = null,
                nutrition = DailyNutrition(day, 1_950.0, 120.0, 172.5, 70.0, 1, false, false),
                activity = DailyActivity(day, activeKcal = 300.0, source = "test"),
            )
        }
    }

    @Test
    fun insideRangeHasNoWarning() {
        val result = MaintenanceEngine.analyse(series(10, 88.5), settings, today)
        assertNotNull(result.average7Kg)
        assertFalse(result.aboveRange)
        assertFalse(result.belowRange)
        assertEquals(0, result.sustainedOutsideDays)
        assertEquals(1_950.0, result.averageIntakeKcal!!, 0.01)
    }

    @Test
    fun sustainedAboveRangeIsFlaggedWithoutChangingTargets() {
        val result = MaintenanceEngine.analyse(series(10, 91.0), settings, today)
        assertTrue(result.aboveRange)
        assertTrue(result.sustainedOutsideDays >= 3)
        assertEquals(87.0, result.lowerKg, 0.001)
        assertEquals(90.0, result.upperKg, 0.001)
    }

    @Test
    fun belowRangeIsFlagged() {
        val result = MaintenanceEngine.analyse(series(8, 86.0), settings, today)
        assertTrue(result.belowRange)
        assertTrue(result.sustainedOutsideDays >= 3)
    }

    private fun assertNotNull(value: Any?) {
        assertTrue(value != null)
    }

    @Test
    fun rangeUsesCurrentSevenDayMeanRatherThanMeanOfRollingMeans() {
        val changing = series(14, 89.0).mapIndexed { index, item ->
            item.copy(weight = item.weight!!.copy(weightKg = if (index < 7) 94.0 else 89.0))
        }
        val result = MaintenanceEngine.analyse(changing, settings, today)
        assertEquals(89.0, result.average7Kg!!, 0.001)
        assertFalse(result.aboveRange)
        assertFalse(result.belowRange)
    }

    @Test
    fun missingDaysDoNotCountAsConsecutiveOutsideDays() {
        val sparse = series(10, 91.0).filter { it.day != today.minusDays(1) }
        assertEquals(1, MaintenanceEngine.analyse(sparse, settings, today).sustainedOutsideDays)
    }

}
