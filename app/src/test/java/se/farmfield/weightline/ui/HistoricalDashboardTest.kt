package se.farmfield.weightline.ui

import org.junit.Assert.*
import org.junit.Test
import se.farmfield.weightline.data.db.ActivityEntity
import se.farmfield.weightline.data.db.BasalRateEntity
import se.farmfield.weightline.data.db.BodyMetricEntity
import se.farmfield.weightline.data.db.NutritionEntity
import se.farmfield.weightline.data.db.WeightEntity
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.EnergyBalanceEngine
import se.farmfield.weightline.domain.EnergyInput
import se.farmfield.weightline.domain.HistoryRange
import se.farmfield.weightline.health.HealthConnectAvailability
import java.time.LocalDate
import java.time.ZoneId

class HistoricalDashboardTest {
    private val today = LocalDate.of(2026, 12, 13)
    private val yesterday = today.minusDays(1)
    private val zone = ZoneId.of("Europe/Stockholm")
    private val settings = AppSettings()
    private fun time(day: LocalDate) = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun food(day: LocalDate, kcal: Double, source: String = "test") = NutritionEntity(
        "$day-$source", time(day), day.toEpochDay(), kcal, 30.0, 40.0, 20.0, 5.0, "Meal $day", null, source)
    private fun activity(day: LocalDate, type: String, value: Double) = ActivityEntity(
        "$day-$type", type, time(day), time(day) + 60_000, day.toEpochDay(), value, "test")
    private fun raw() = RawData(
        weights = listOf(WeightEntity("old", time(yesterday), yesterday.toEpochDay(), 100.0, "test"),
            WeightEntity("new", time(today), today.toEpochDay(), 99.0, "test")),
        bodies = listOf(BodyMetricEntity("old", time(yesterday), yesterday.toEpochDay(), "BODY_FAT_PCT", 25.0, "test"),
            BodyMetricEntity("new", time(today), today.toEpochDay(), "BODY_FAT_PCT", 20.0, "test")),
        nutrition = listOf(food(yesterday, 1800.0), food(today, 500.0)),
        activity = listOf(activity(yesterday, "STEPS", 8000.0), activity(yesterday, "ACTIVE_KCAL", 400.0),
            activity(today, "STEPS", 500.0), activity(today, "ACTIVE_KCAL", 30.0)),
        bmr = listOf(BasalRateEntity("old", time(yesterday), yesterday.toEpochDay(), 1700.0, "test"),
            BasalRateEntity("new", time(today), today.toEpochDay(), 1800.0, "test")),
    )

    @Test fun pastDayReadsItsOwnMealsActivityAndMeasurementsWithoutFutureLeakage() {
        val past = calculateHealth(settings, raw(), yesterday, zone)
        assertEquals(yesterday, past.today.day)
        assertEquals(1800.0, past.today.nutrition!!.kcal!!, 0.001)
        assertEquals(8000L, past.today.activity.steps)
        assertEquals(400.0, past.today.activity.activeKcal!!, 0.001)
        assertEquals(100.0, past.weight.currentKg!!, 0.001)
        assertEquals(25.0, past.body.bodyFatPct!!, 0.001)
        assertEquals(1700.0, past.latestBmr!!.kcalPerDay, 0.001)
        assertEquals(listOf(yesterday), past.meals.map { it.day })
        assertTrue(past.daily.all { it.day <= yesterday })
        val live = calculateHealth(settings, raw(), today, zone)
        assertEquals(99.0, live.weight.currentKg!!, 0.001)
        assertEquals(500.0, live.today.nutrition!!.kcal!!, 0.001)
    }

    @Test fun pastEnergyUsesWholeDayAndDoesNotMutateLiveDashboard() {
        val live = liveState()
        val past = historicalDashboard(live, calculateHealth(settings, raw(), yesterday, zone), zone)
        assertEquals(1.0, past.energy.elapsedDayFraction, 0.00001)
        assertEquals(2677.0, past.energy.estimatedBurnedSoFarKcal!!, 0.001)
        assertEquals(877.0, past.energy.currentEstimatedDeficitKcal!!, 0.001)
        assertTrue(past.isHistoricalDay)
        assertEquals(yesterday, past.now.atZone(zone).toLocalDate())
        assertEquals(today, live.today.day)
        assertFalse(live.isHistoricalDay)
        assertEquals(settings, past.settings)
    }

    @Test fun daysWithoutRecordsRemainUnavailable() {
        val emptyDay = yesterday.minusDays(1)
        val past = calculateHealth(settings, raw(), emptyDay, zone)
        assertNull(past.today.nutrition)
        assertTrue(past.meals.isEmpty())
        assertNull(past.today.activity.steps)
        assertNull(past.body.bodyFatPct)
        assertTrue(past.weight.usingFallback)
    }

    @Test fun historicalMealLogUsesSelectedNutritionSource() {
        val data = raw().copy(nutrition = listOf(food(yesterday, 1200.0), food(yesterday, 1800.0, "preferred")))
        val past = calculateHealth(settings.copy(preferredNutritionSource = "preferred"), data, yesterday, zone)
        assertEquals(1800.0, past.today.nutrition!!.kcal!!, 0.001)
        assertEquals("preferred", past.meals.single().source)
    }

    @Test fun navigationClampsAtTodayAndFirstCachedDayIncludingAcrossMidnightAndDst() {
        assertEquals(yesterday, shiftDashboardDay(today, -1, yesterday, today))
        assertEquals(yesterday, shiftDashboardDay(yesterday, -1, yesterday, today))
        assertEquals(today, shiftDashboardDay(today, 1, yesterday, today))
        assertEquals(today, shiftDashboardDay(today.plusDays(1), -1, yesterday, today.plusDays(1)))
        val dst = LocalDate.of(2026, 3, 29)
        assertEquals(dst.minusDays(1), shiftDashboardDay(dst, -1, dst.minusDays(5), dst))
    }

    private fun liveState(): AppUiState {
        val health = calculateHealth(settings, raw(), today, zone)
        return AppUiState(settings, health.today, health.meals, health.daily, health.daily, HistoryRange.D30,
            EnergyBalanceEngine.calculate(EnergyInput(settings.baselineExpenditureKcal, settings.intakeTargetKcal,
                500.0, 30.0, 1.0, 0.01)), health.weight, health.maintenance, health.body, health.forecast,
            emptyList(), health.latestBmr, health.sources,
            PermissionUiState(HealthConnectAvailability.AVAILABLE, emptySet(), 12, 12, true, true, true, emptySet()),
            RefreshUiState(false, 0, "", false), today.atStartOfDay(zone).toInstant())
    }
}
