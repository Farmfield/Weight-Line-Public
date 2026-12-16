package se.farmfield.weightline.domain

/**
 * Pure energy-balance model.
 *
 * Intake goals are deliberately independent of exercise:
 *   adjusted exercise = measured additional activity x correction factor
 *   total expenditure = baseline maintenance + adjusted exercise
 *   deficit = total expenditure - intake
 *
 * Missing activity or intake remains null; it is never silently replaced with zero.
 */
data class EnergyInput(
    val baselineExpenditureKcal: Double,
    val intakeTargetKcal: Double,
    val intakeKcal: Double?,
    val additionalExerciseKcal: Double?,
    val correctionFactor: Double,
    val elapsedDayFraction: Double,
)

data class EnergyBalance(
    val baselineExpenditureKcal: Double,
    val intakeTargetKcal: Double,
    val intakeKcal: Double?,
    val additionalExerciseKcal: Double?,
    val adjustedExerciseKcal: Double?,
    val totalEstimatedExpenditureKcal: Double?,
    val dietaryDeficitKcal: Double?,
    val dietaryDeficitAtTargetKcal: Double,
    val exerciseDeficitKcal: Double?,
    val currentEstimatedDeficitKcal: Double?,
    val projectedDeficitAtIntakeGoalKcal: Double?,
    val remainingFoodAllowanceKcal: Double?,
    val overIntakeTarget: Boolean,
    val estimatedBurnedSoFarKcal: Double?,
    val elapsedDayFraction: Double,
)

object EnergyBalanceEngine {

    fun calculate(input: EnergyInput): EnergyBalance {
        val intake = input.intakeKcal?.takeIf { it.isFinite() && it >= 0.0 }
        val activity = input.additionalExerciseKcal?.takeIf { it.isFinite() && it >= 0.0 }
        val baseline = input.baselineExpenditureKcal.coerceAtLeast(0.0)
        val goal = input.intakeTargetKcal.coerceAtLeast(0.0)
        val factor = input.correctionFactor.coerceIn(0.25, 2.5)

        val adjustedExercise = activity?.times(factor)
        val totalExpenditure = adjustedExercise?.let { baseline + it }
        val dietaryDeficit = intake?.let { baseline - it }
        val dietaryDeficitAtTarget = baseline - goal
        val currentDeficit = if (intake != null && totalExpenditure != null) {
            totalExpenditure - intake
        } else {
            null
        }
        val projectedAtGoal = totalExpenditure?.minus(goal)
        val remaining = intake?.let { goal - it }
        val elapsed = input.elapsedDayFraction.coerceIn(0.0, 1.0)
        val burnedSoFar = adjustedExercise?.let { baseline * elapsed + it }

        return EnergyBalance(
            baselineExpenditureKcal = baseline,
            intakeTargetKcal = goal,
            intakeKcal = intake,
            additionalExerciseKcal = activity,
            adjustedExerciseKcal = adjustedExercise,
            totalEstimatedExpenditureKcal = totalExpenditure,
            dietaryDeficitKcal = dietaryDeficit,
            dietaryDeficitAtTargetKcal = dietaryDeficitAtTarget,
            exerciseDeficitKcal = adjustedExercise,
            currentEstimatedDeficitKcal = currentDeficit,
            projectedDeficitAtIntakeGoalKcal = projectedAtGoal,
            remainingFoodAllowanceKcal = remaining,
            overIntakeTarget = intake != null && intake > goal,
            estimatedBurnedSoFarKcal = burnedSoFar,
            elapsedDayFraction = elapsed,
        )
    }

}
