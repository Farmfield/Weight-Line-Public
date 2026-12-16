package se.farmfield.weightline.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class ForecastModelEngineTest {

    private val today = LocalDate.of(2026, 12, 7)
    private val settings = AppSettings(
        baselineExpenditureKcal = 2_277.0,
        intakeTargetKcal = 1_800.0,
        targetWeightKg = 88.0,
        exerciseCorrectionFactor = 1.0,
    )
    private val plan = PredictionScenario(
        id = 1L,
        name = "Planned",
        intakeKcal = 1_800.0,
        walkingMinutesPerDay = 0.0,
        walkingSpeedKmh = 5.5,
        workoutKcalPerDay = 0.0,
    )

    private fun aggregate(
        day: LocalDate,
        weightKg: Double?,
        intakeKcal: Double? = 1_800.0,
        activeKcal: Double? = 300.0,
        energyPartial: Boolean = false,
    ): DailyAggregate = DailyAggregate(
        day = day,
        weight = weightKg?.let {
            DailyWeight(day, it, "scale", day.atTime(8, 0).toInstant(java.time.ZoneOffset.UTC))
        },
        body = null,
        nutrition = intakeKcal?.let {
            DailyNutrition(day, it, 120.0, 172.5, 70.0, 4, energyPartial, false)
        },
        activity = DailyActivity(day, activeKcal = activeKcal, source = "watch"),
    )

    private fun linearDays(
        days: Int = 28,
        startWeight: Double = 104.2,
        weightSlope: Double = -0.1,
        intake: Double? = 1_800.0,
        active: Double? = 300.0,
    ): List<DailyAggregate> {
        val start = today.minusDays((days - 1).toLong())
        return (0 until days).map { index ->
            aggregate(
                day = start.plusDays(index.toLong()),
                weightKg = startWeight + weightSlope * index,
                intakeKcal = intake,
                activeKcal = active,
            )
        }
    }

    @Test
    fun threeModelsUseSeparateInputs() {
        val forecast = ForecastModelEngine.build(
            daily = linearDays(),
            settings = settings,
            today = today,
            plannedScenario = plan,
            horizonDays = 14,
        )

        assertEquals(101.5, forecast.start.latestWeightKg!!, 0.001)
        assertEquals(101.5, forecast.start.anchorWeightKg, 0.001)
        assertTrue(forecast.trend!!.coverage.label.contains("14 weigh-ins"))
        assertEquals(770.0, forecast.trend!!.dailyDeficitKcal!!, 0.2)
        assertEquals(777.0, forecast.recentDeficit!!.dailyDeficitKcal!!, 0.2)
        assertEquals(477.0, forecast.planned.dailyDeficitKcal!!, 0.2)
        assertEquals(100.1, forecast.trend!!.points.last().weightKg, 0.05)
        assertEquals(100.09, forecast.recentDeficit!!.points.last().weightKg, 0.05)
        assertEquals(100.63, forecast.planned.points.last().weightKg, 0.05)
        assertEquals(15, forecast.trend!!.points.size)
    }

    @Test
    fun recentDeficitUsesOnlyCompleteDaysAndExcludesToday() {
        val start = today.minusDays(19)
        val days = (0 until 20).map { index ->
            val day = start.plusDays(index.toLong())
            aggregate(
                day = day,
                weightKg = 103.0 - index * 0.1,
                intakeKcal = if (day >= today.minusDays(7)) 1_800.0 else null,
                activeKcal = 300.0,
                energyPartial = day == today.minusDays(1),
            )
        }
        val forecast = ForecastModelEngine.build(
            daily = days,
            settings = settings,
            today = today,
            plannedScenario = plan,
            horizonDays = 14,
        )

        assertEquals(6, forecast.recentDeficitDays)
        assertEquals(today.minusDays(7), forecast.recentDeficitStart)
        assertEquals(today.minusDays(2), forecast.recentDeficitEnd)
        assertEquals(777.0, forecast.recentDeficit!!.dailyDeficitKcal!!, 0.2)
    }

    @Test
    fun sparseWeightsDisableTrendButKeepOtherModels() {
        val days = linearDays().mapIndexed { index, item ->
            if (index == 20 || index == 27) item else item.copy(weight = null)
        }
        val forecast = ForecastModelEngine.build(
            daily = days,
            settings = settings,
            today = today,
            plannedScenario = plan,
            horizonDays = 14,
        )

        assertNull(forecast.trend)
        assertNotNull(forecast.recentDeficit)
        assertEquals(477.0, forecast.planned.dailyDeficitKcal!!, 0.2)
        assertEquals(101.5, forecast.start.latestWeightKg!!, 0.001)
    }

    @Test
    fun staleLatestWeightIsDisclosedAndStillAnchorsForecast() {
        val days = linearDays().mapIndexed { index, item ->
            if (index >= 24) item.copy(weight = null) else item
        }
        val forecast = ForecastModelEngine.build(
            daily = days,
            settings = settings,
            today = today,
            plannedScenario = plan,
            horizonDays = 14,
        )

        val latestDate = today.minusDays(4)
        assertEquals(latestDate, forecast.start.latestWeightDate)
        assertEquals(101.9, forecast.start.latestWeightKg!!, 0.001)
        assertEquals(101.9, forecast.start.anchorWeightKg, 0.001)
        assertNotNull(forecast.start.fittedTrendWeightKg)
    }

    @Test
    fun plannedForecastMatchesItsFormula() {
        val forecast = ForecastModelEngine.build(
            daily = linearDays(),
            settings = settings,
            today = today,
            plannedScenario = plan.copy(workoutKcalPerDay = 0.0),
            horizonDays = 30,
        )

        assertEquals(477.0, forecast.planned.dailyDeficitKcal!!, 0.2)
        assertEquals(101.5 - 477.0 * 30.0 / 7_700.0, forecast.planned.points.last().weightKg, 0.05)
        assertEquals(31, forecast.planned.points.size)
    }

    @Test
    fun explicitLatestWeightAnchorsModelsWhenRecentWindowHasNoWeighIn() {
        val recent = (0 until 20).map { offset ->
            aggregate(
                day = today.minusDays(19L - offset),
                weightKg = null,
                intakeKcal = 1_800.0,
                activeKcal = 300.0,
            )
        }
        val oldDay = today.minusDays(60)
        val oldWeight = DailyWeight(
            day = oldDay,
            weightKg = 102.4,
            source = "scale",
            time = oldDay.atTime(8, 0).toInstant(java.time.ZoneOffset.UTC),
        )
        val forecast = ForecastModelEngine.build(
            daily = recent,
            settings = settings,
            today = today,
            plannedScenario = plan,
            horizonDays = 14,
            latestWeight = oldWeight,
        )
        assertEquals(102.4, forecast.start.latestWeightKg!!, 0.001)
        assertEquals(102.4, forecast.start.anchorWeightKg, 0.001)
        assertEquals(oldDay, forecast.start.latestWeightDate)
        assertNotNull(forecast.recentDeficit)
        assertEquals(102.4, forecast.recentDeficit!!.startWeightKg, 0.001)
        assertEquals(102.4, forecast.planned.startWeightKg, 0.001)
    }

    @Test
    fun forecastAnchorUsesLatestEligibleWeighInAndPreferredSource() {
        val oldDay = today.minusDays(60)
        val yesterday = today.minusDays(1)
        val weights = listOf(
            WeighIn(
                "old", oldDay.atTime(8, 0).toInstant(java.time.ZoneOffset.UTC),
                oldDay, 105.0, "a",
            ),
            WeighIn(
                "yesterday", yesterday.atTime(8, 0).toInstant(java.time.ZoneOffset.UTC),
                yesterday, 101.0, "a",
            ),
            WeighIn(
                "today", today.atTime(8, 0).toInstant(java.time.ZoneOffset.UTC),
                today, 99.0, "b",
            ),
        )
        assertEquals(99.0, ForecastAnchor.latestDailyWeight(weights, "", today)!!.weightKg, 0.001)
        assertEquals(101.0, ForecastAnchor.latestDailyWeight(weights, "a", today)!!.weightKg, 0.001)
        assertEquals(105.0, ForecastAnchor.latestDailyWeight(weights, "a", today.minusDays(2))!!.weightKg, 0.001)
        assertNull(ForecastAnchor.latestDailyWeight(weights, "missing", today))
    }

    @Test
    fun noForecastPointsBeforeToday() {
        val forecast = ForecastModelEngine.build(
            daily = linearDays(),
            settings = settings,
            today = today,
            plannedScenario = plan,
            horizonDays = 7,
        )
        listOfNotNull(forecast.trend, forecast.recentDeficit, forecast.planned).forEach { series ->
            assertEquals(today, series.points.first().day)
            assertTrue(series.points.all { !it.day.isBefore(today) })
            assertEquals(today.plusDays(7), series.points.last().day)
        }
    }
}
