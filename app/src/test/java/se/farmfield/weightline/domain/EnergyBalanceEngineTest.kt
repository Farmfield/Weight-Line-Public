package se.farmfield.weightline.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyBalanceEngineTest {

    private fun input(
        intake: Double? = 1_315.0,
        activity: Double? = 313.0,
        factor: Double = 1.0,
    ) = EnergyInput(
        baselineExpenditureKcal = 2_277.0,
        intakeTargetKcal = 1_800.0,
        intakeKcal = intake,
        additionalExerciseKcal = activity,
        correctionFactor = factor,
        elapsedDayFraction = 0.5,
    )

    @Test
    fun exampleModelMatchesSpecification() {
        val result = EnergyBalanceEngine.calculate(input())
        assertEquals(313.0, result.adjustedExerciseKcal!!, 0.001)
        assertEquals(2_590.0, result.totalEstimatedExpenditureKcal!!, 0.001)
        assertEquals(962.0, result.dietaryDeficitKcal!!, 0.001)
        assertEquals(477.0, result.dietaryDeficitAtTargetKcal, 0.001)
        assertEquals(313.0, result.exerciseDeficitKcal!!, 0.001)
        assertEquals(1_275.0, result.currentEstimatedDeficitKcal!!, 0.001)
        assertEquals(790.0, result.projectedDeficitAtIntakeGoalKcal!!, 0.001)
        assertEquals(485.0, result.remainingFoodAllowanceKcal!!, 0.001)
        assertEquals(1_451.5, result.estimatedBurnedSoFarKcal!!, 0.001)
        assertFalse(result.overIntakeTarget)
    }

    @Test
    fun exerciseNeverChangesFoodAllowance() {
        val withoutExercise = EnergyBalanceEngine.calculate(input(activity = 0.0))
        val withExercise = EnergyBalanceEngine.calculate(input(activity = 900.0))
        assertEquals(withoutExercise.remainingFoodAllowanceKcal!!, withExercise.remainingFoodAllowanceKcal!!, 0.001)
        assertEquals(withoutExercise.intakeTargetKcal, withExercise.intakeTargetKcal, 0.001)
        assertEquals(1_800.0, withExercise.intakeTargetKcal, 0.001)
    }

    @Test
    fun correctionFactorScalesOnlyExercise() {
        val result = EnergyBalanceEngine.calculate(input(factor = 0.5))
        assertEquals(156.5, result.adjustedExerciseKcal!!, 0.001)
        assertEquals(2_433.5, result.totalEstimatedExpenditureKcal!!, 0.001)
        assertEquals(633.5, result.projectedDeficitAtIntakeGoalKcal!!, 0.001)
    }

    @Test
    fun missingIntakeStaysMissing() {
        val result = EnergyBalanceEngine.calculate(input(intake = null))
        assertNull(result.dietaryDeficitKcal)
        assertNull(result.currentEstimatedDeficitKcal)
        assertNull(result.remainingFoodAllowanceKcal)
        assertEquals(790.0, result.projectedDeficitAtIntakeGoalKcal!!, 0.001)
    }

    @Test
    fun missingActivityStaysMissing() {
        val result = EnergyBalanceEngine.calculate(input(activity = null))
        assertNull(result.adjustedExerciseKcal)
        assertNull(result.totalEstimatedExpenditureKcal)
        assertNull(result.currentEstimatedDeficitKcal)
        assertNull(result.projectedDeficitAtIntakeGoalKcal)
        assertEquals(962.0, result.dietaryDeficitKcal!!, 0.001)
    }

    @Test
    fun overTargetIsReportedWithoutHidingTheOvershoot() {
        val result = EnergyBalanceEngine.calculate(input(intake = 1_950.0))
        assertTrue(result.overIntakeTarget)
        assertEquals(-150.0, result.remainingFoodAllowanceKcal!!, 0.001)
        // Still below the 2,590 kcal estimated expenditure, even though the
        // 1,800 kcal intake goal has been exceeded.
        assertEquals(640.0, result.currentEstimatedDeficitKcal!!, 0.001)
        assertEquals(327.0, result.dietaryDeficitKcal!!, 0.001)
    }

}
