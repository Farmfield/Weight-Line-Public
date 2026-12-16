package se.farmfield.weightline.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PredictionEngineTest {

    private val today = LocalDate.of(2026, 12, 7)

    private val settings = AppSettings(
        baselineExpenditureKcal = 2_277.0,
        intakeTargetKcal = 1_800.0,
        targetWeightKg = 88.0,
        exerciseCorrectionFactor = 1.0,
    )

    private fun scenario(
        intake: Double = 1_800.0,
        walkingMinutes: Double = 0.0,
        speed: Double = 5.5,
        distance: Double? = null,
        workout: Double = 313.0,
    ) = PredictionScenario(
        id = 1,
        name = "Test",
        intakeKcal = intake,
        walkingMinutesPerDay = walkingMinutes,
        walkingSpeedKmh = speed,
        walkingDistanceKmPerDay = distance,
        workoutKcalPerDay = workout,
    )

    @Test
    fun fourteenDayExampleUses7700KcalPerKg() {
        val result = PredictionEngine.predict(
            startWeightKg = 101.5,
            startDate = today,
            settings = settings,
            scenario = scenario(),
            period = PredictionPeriod.D14,
        )
        assertEquals(790.0, result.dailyDeficitAtStartKcal, 0.001)
        assertEquals(15, result.points.size)
        assertEquals(101.5, result.points.first().weightKg, 0.001)
        assertEquals(100.0636, result.endWeightKg, 0.01)
        assertEquals(-1.4364, result.totalChangeKg, 0.02)
        // The 14-day chart stays short, but the projected target date is still calculated.
        assertNotNull(result.targetDate)
        assertTrue(result.targetDate!!.isAfter(today.plusDays(14)))
    }

    @Test
    fun untilTargetStopsAtTargetDate() {
        val targetSettings = settings.copy(targetWeightKg = 100.5)
        val result = PredictionEngine.predict(
            startWeightKg = 101.5,
            startDate = today,
            settings = targetSettings,
            scenario = scenario(),
            period = PredictionPeriod.UNTIL_TARGET,
        )
        assertNotNull(result.targetDate)
        assertEquals(today.plusDays(10), result.targetDate)
        assertTrue(result.endWeightKg <= 100.5)
    }

    @Test
    fun shortPeriodStillReportsProjectedTargetDate() {
        val targetSettings = settings.copy(targetWeightKg = 100.0)
        val result = PredictionEngine.predict(
            startWeightKg = 101.5,
            startDate = today,
            settings = targetSettings,
            scenario = scenario(),
            period = PredictionPeriod.D14,
        )
        assertEquals(15, result.points.size)
        assertEquals(today.plusDays(15), result.targetDate)
    }

    @Test
    fun walkingDistanceAddsWeightDependentEnergy() {
        val result = PredictionEngine.predict(
            startWeightKg = 101.5,
            startDate = today,
            settings = settings,
            scenario = scenario(walkingMinutes = 30.0, speed = 5.5, workout = 0.0),
            period = PredictionPeriod.D7,
        )
        // 2.75 km * 101.5 kg * 0.5 = 139.56 kcal at the start.
        assertEquals(139.56, result.walkingKcalAtStart, 0.1)
        assertEquals(2_277.0 + 139.56 - 1_800.0, result.dailyDeficitAtStartKcal, 0.1)
    }

    @Test
    fun distanceInputOverridesDuration() {
        val result = PredictionEngine.predict(
            startWeightKg = 100.0,
            startDate = today,
            settings = settings,
            scenario = scenario(walkingMinutes = 120.0, speed = 6.0, distance = 5.0, workout = 0.0),
            period = PredictionPeriod.D7,
        )
        assertEquals(250.0, result.walkingKcalAtStart, 0.1)
    }

    @Test
    fun calibrationOffsetChangesProjectedDeficitWithoutChangingInputs() {
        val withoutOffset = PredictionEngine.predict(
            startWeightKg = 101.5,
            startDate = today,
            settings = settings,
            scenario = scenario(),
            period = PredictionPeriod.D14,
        )
        val withOffset = PredictionEngine.predict(
            startWeightKg = 101.5,
            startDate = today,
            settings = settings,
            scenario = scenario(),
            period = PredictionPeriod.D14,
            deficitOffsetKcal = 150.0,
        )
        assertEquals(790.0, withoutOffset.dailyDeficitAtStartKcal, 0.001)
        assertEquals(940.0, withOffset.dailyDeficitAtStartKcal, 0.001)
        assertTrue(withOffset.endWeightKg < withoutOffset.endWeightKg)
    }

    @Test
    fun calibrationOffsetIsClamped() {
        val withoutOffset = PredictionEngine.predict(
            startWeightKg = 101.5,
            startDate = today,
            settings = settings,
            scenario = scenario(),
            period = PredictionPeriod.D14,
        )
        val clamped = PredictionEngine.predict(
            startWeightKg = 101.5,
            startDate = today,
            settings = settings,
            scenario = scenario(),
            period = PredictionPeriod.D14,
            deficitOffsetKcal = 5_000.0,
        )
        assertEquals(
            withoutOffset.dailyDeficitAtStartKcal + 500.0,
            clamped.dailyDeficitAtStartKcal,
            0.001,
        )
    }

    @Test
    fun uncertaintyBandWidens() {
        val result = PredictionEngine.predict(
            startWeightKg = 101.5,
            startDate = today,
            settings = settings,
            scenario = scenario(),
            period = PredictionPeriod.D30,
        )
        val firstWidth = result.points.first().upperKg - result.points.first().lowerKg
        val lastWidth = result.points.last().upperKg - result.points.last().lowerKg
        assertTrue(lastWidth > firstWidth)
        assertTrue(result.points.last().lowerKg <= result.points.last().weightKg)
        assertTrue(result.points.last().upperKg >= result.points.last().weightKg)
    }

    @Test
    fun maintenanceModeHasNoTargetDate() {
        val maintenance = settings.copy(operatingMode = OperatingMode.MAINTENANCE)
        val result = PredictionEngine.predict(
            startWeightKg = 89.0,
            startDate = today,
            settings = maintenance,
            scenario = scenario(workout = 0.0),
            period = PredictionPeriod.UNTIL_TARGET,
        )
        assertNull(result.targetDate)
    }

    @Test
    fun surplusScenarioDoesNotReachTarget() {
        val result = PredictionEngine.predict(
            startWeightKg = 101.5,
            startDate = today,
            settings = settings,
            scenario = scenario(intake = 3_000.0, workout = 0.0),
            period = PredictionPeriod.UNTIL_TARGET,
        )
        assertTrue(result.dailyDeficitAtStartKcal < 0.0)
        assertNull(result.targetDate)
        assertTrue(result.endWeightKg > 101.5)
    }
}
