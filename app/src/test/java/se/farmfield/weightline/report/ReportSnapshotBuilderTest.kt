package se.farmfield.weightline.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.BasalRateRecord
import se.farmfield.weightline.domain.DailyActivity
import se.farmfield.weightline.domain.DailyAggregate
import se.farmfield.weightline.domain.DailyBody
import se.farmfield.weightline.domain.DailyNutrition
import se.farmfield.weightline.domain.DailyWeight
import se.farmfield.weightline.domain.EnergyBalanceEngine
import se.farmfield.weightline.domain.EnergyInput
import se.farmfield.weightline.domain.ForecastModelEngine
import se.farmfield.weightline.domain.HistoryRange
import se.farmfield.weightline.domain.MaintenanceStatus
import se.farmfield.weightline.domain.PredictionScenario
import se.farmfield.weightline.domain.SourceInfo
import se.farmfield.weightline.domain.WeightSummary
import se.farmfield.weightline.health.HealthConnectAvailability
import se.farmfield.weightline.ui.AppUiState
import se.farmfield.weightline.ui.BodySummary
import se.farmfield.weightline.ui.PermissionUiState
import se.farmfield.weightline.ui.RefreshUiState
import se.farmfield.weightline.ui.SourceLists
import java.time.Instant
import java.time.LocalDate

class ReportSnapshotBuilderTest {
    private val today = LocalDate.now()

    @Test
    fun selectedPeriodStopsBeforeTodayAndKeepsCompletedDays() {
        val state = stateWithDays(10)
        val snapshot = ReportSnapshotBuilder.build(state, ReportPeriod.ONE_WEEK)

        assertEquals(7, snapshot.days)
        assertEquals(today.minusDays(7), snapshot.start)
        assertEquals(today, snapshot.endExclusive)
        assertEquals(7, snapshot.series.getValue("weight_kg").size)
        assertTrue(snapshot.summary.contains("Measured days: 7 of 7"))
        assertTrue(snapshot.summary.contains("Today is excluded"))
        assertTrue(snapshot.summary.contains("Total burn already includes"))
    }

    @Test
    fun summaryUsesCompletedPeriodWeightInsteadOfLiveDashboardWeight() {
        val snapshot = ReportSnapshotBuilder.build(stateWithDays(7), ReportPeriod.ONE_WEEK)
        assertTrue(snapshot.summary.contains("Completed-period weight summary"))
        assertFalse(snapshot.summary.contains("App weight summary"))
    }

    @Test
    fun allAvailableIncludesEveryCompletedDay() {
        val snapshot = ReportSnapshotBuilder.build(stateWithDays(10), ReportPeriod.ALL)

        assertEquals(10, snapshot.days)
        assertEquals(today.minusDays(10), snapshot.start)
    }

    @Test
    fun nutritionEvidenceRequiresAReportedValueAndAcceptsZero() {
        val base = stateWithDays(1)
        val day = today.minusDays(1)
        val empty = DailyNutrition(day, null, null, null, null, 1, true, true)
        fun evidence(food: DailyNutrition): Boolean {
            val daily = listOf(DailyAggregate(day, null, null, food, DailyActivity(day)))
            return ReportSnapshotBuilder.build(base.copy(daily = daily), ReportPeriod.ONE_WEEK).hasEvidence
        }
        assertFalse(evidence(empty))
        assertTrue(evidence(empty.copy(kcal = 0.0)))
        assertTrue(evidence(empty.copy(proteinG = 0.0)))
        assertTrue(evidence(empty.copy(carbsG = 2.0)))
        assertTrue(evidence(empty.copy(fatG = 1.0)))
    }

    @Test
    fun placeholderDaysDoNotCountAsReportEvidence() {
        val base = stateWithDays(8)
        val oldDay = base.daily.last()
        val placeholders = (1..7).map { offset ->
            val date = today.minusDays(offset.toLong())
            DailyAggregate(date, null, null, null, DailyActivity(day = date))
        }
        val daily = placeholders + oldDay
        val snapshot = ReportSnapshotBuilder.build(base.copy(daily = daily, history = daily), ReportPeriod.ONE_WEEK)
        assertEquals(7, snapshot.days)
        assertFalse(snapshot.hasEvidence)
        assertTrue(snapshot.series.isEmpty())
    }

    @Test
    fun promptKeepsUntrustedContentSeparated() {
        val snapshot = ReportSnapshotBuilder.build(stateWithDays(3), ReportPeriod.ONE_WEEK)
        val prompt = ReportPrompt.build(snapshot, ReportKind.WEIGHT, "Avoid evening meals.")

        assertTrue(prompt.contains("<untrusted_report_notes>"))
        assertTrue(prompt.contains("Avoid evening meals."))
        assertTrue(prompt.contains("<filtered_health_snapshot>"))
        assertTrue(prompt.contains("Interpret weight progress"))
    }

    @Test
    fun bothReportKindsInterpretCloudCardioEvidenceWithoutDoubleCounting() {
        val snapshot = ReportSnapshotBuilder.build(stateWithDays(7), ReportPeriod.ONE_WEEK)
            .copy(summary = "ZEPP CLOUD WORKOUT EVIDENCE: selected HR=120; previous HR=130")
        for (kind in ReportKind.entries) {
            val prompt = ReportPrompt.build(snapshot, kind, "")
            assertTrue(prompt.contains("selected HR=120; previous HR=130"))
            assertTrue(prompt.contains("Zepp enriches Health Connect workouts and must never be added"))
            assertTrue(prompt.contains("comparable speed and derived terrain"))
        }
        assertTrue(ReportPrompt.build(snapshot, ReportKind.WEIGHT, "").contains("support or complicate the weight-loss interpretation"))
    }

    @Test
    fun generalHealthAndWeightReportsHaveDistinctPurposesAndFactualHeadings() {
        val snapshot = ReportSnapshotBuilder.build(stateWithDays(7), ReportPeriod.ONE_WEEK)
        val health = ReportPrompt.build(snapshot, ReportKind.HEALTH, "")
        val weight = ReportPrompt.build(snapshot, ReportKind.WEIGHT, "")
        assertTrue(health.contains("general health report"))
        assertTrue(health.contains("not a weight-loss report"))
        assertFalse(health.contains("Interpret weight progress:"))
        assertTrue(weight.contains("Interpret weight progress:"))
        assertTrue(health.contains("intentional calorie deficit is expected context"))
        for (prompt in listOf(health, weight)) {
            assertFalse(prompt.contains("What this means for you"))
            assertTrue(prompt.contains("1. Overview"))
            assertTrue(prompt.contains("2. The patterns that matter"))
            assertTrue(prompt.contains("3. Cardio and training"))
            assertTrue(prompt.contains("4. What to do with this"))
        }
        assertTrue(health.contains("sleep, resting heart rate, HRV"))
        assertTrue(health.contains("no more than one fifth of the report"))
    }

    private fun stateWithDays(count: Int): AppUiState {
        val daily = (1..count).map { offset ->
            val date = today.minusDays(offset.toLong())
            DailyAggregate(
                day = date,
                weight = DailyWeight(
                    day = date,
                    weightKg = 100.0 - offset * 0.1,
                    source = "test",
                    time = Instant.now(),
                ),
                body = DailyBody(
                    day = date,
                    bodyFatPct = 25.0,
                    leanMassKg = 75.0,
                    bodyWaterKg = 50.0,
                    boneMassKg = 3.0,
                    source = "test",
                ),
                nutrition = DailyNutrition(
                    day = date,
                    kcal = 1800.0,
                    proteinG = 120.0,
                    carbsG = 180.0,
                    fatG = 60.0,
                    entryCount = 3,
                    energyPartial = false,
                    macrosPartial = false,
                ),
                activity = DailyActivity(
                    day = date,
                    steps = 8_000,
                    distanceKm = 6.0,
                    activeKcal = 400.0,
                    totalBurnedKcal = 2_300.0,
                    exerciseMinutes = 30.0,
                    exerciseSessions = 1,
                    source = "test",
                ),
            )
        }
        val settings = AppSettings()
        val planned = PredictionScenario(
            id = 1L,
            name = "Planned",
            intakeKcal = settings.intakeTargetKcal,
            walkingMinutesPerDay = 0.0,
            walkingSpeedKmh = 5.5,
            workoutKcalPerDay = 0.0,
        )
        return AppUiState(
            settings = settings,
            today = DailyAggregate(today, null, null, null, DailyActivity(today)),
            todayMeals = emptyList(),
            daily = daily,
            history = daily,
            historyRange = HistoryRange.D30,
            energy = EnergyBalanceEngine.calculate(
                EnergyInput(
                    baselineExpenditureKcal = settings.baselineExpenditureKcal,
                    intakeTargetKcal = settings.intakeTargetKcal,
                    intakeKcal = 1800.0,
                    additionalExerciseKcal = 400.0,
                    correctionFactor = 1.0,
                    elapsedDayFraction = 0.5,
                )
            ),
            weight = WeightSummary(
                currentKg = 99.0,
                currentTime = Instant.now(),
                currentSource = "test",
                usingFallback = false,
                targetKg = 88.0,
                startKg = 100.0,
                startEpochDay = today.toEpochDay(),
                remainingKg = 11.0,
                lostKg = 1.0,
                progress = 0.1f,
                average7Kg = 99.2,
                averageSampleDays = 7,
                weeklyRateKg = -0.7,
                weeklyRateSampleDays = 7,
                daysSinceWeighIn = 0,
            ),
            maintenance = MaintenanceStatus(
                lowerKg = 87.0,
                upperKg = 90.0,
                average7Kg = 99.2,
                latestKg = 99.0,
                position = 0.5f,
                aboveRange = true,
                belowRange = false,
                sustainedOutsideDays = 0,
                trendKgPerWeek = -0.7,
                averageIntakeKcal = 1800.0,
                averageDeficitKcal = 500.0,
                averageExpenditureKcal = 2300.0,
            ),
            body = BodySummary(
                weightKg = 99.0,
                bodyFatPct = 25.0,
                bodyFatTime = Instant.now(),
                fatMassKg = 24.75,
                leanMassKg = 74.25,
                bodyWaterKg = 50.0,
                boneMassKg = 3.0,
                bodyFatDelta30 = null,
                fatMassDelta30 = null,
                leanMassDelta30 = null,
                weightDelta30 = null,
                source = "test",
            ),
            forecast = ForecastModelEngine.build(
                daily = daily,
                settings = settings,
                today = today,
                plannedScenario = planned,
                horizonDays = 14,
            ),
            savedForecasts = emptyList(),
            latestBmr = null,
            sources = SourceLists(),
            permissions = PermissionUiState(
                availability = HealthConnectAvailability.AVAILABLE,
                missingData = emptySet(),
                grantedData = 12,
                totalData = 12,
                hasHistory = true,
                hasBackground = true,
                backgroundAvailable = true,
                requestedPermissions = emptySet(),
            ),
            refresh = RefreshUiState(
                isRefreshing = false,
                lastSuccessMs = 0L,
                message = "test",
                failed = false,
            ),
            now = Instant.now(),
        )
    }

    @Test
    fun monthlyMissingActivityRemainsUnavailableInWeeklyRowsAndCharts() {
        val original = stateWithDays(30)
        val daily = original.daily.map { it.copy(activity = DailyActivity(it.day)) }
        val snapshot = ReportSnapshotBuilder.build(original.copy(daily = daily), ReportPeriod.ONE_MONTH)
        val rows = snapshot.summary.lineSequence().filter { it.matches(Regex("\\d{4}-\\d{2}-\\d{2} .*")) }.toList()
        assertTrue(rows.isNotEmpty())
        rows.forEach { row ->
            val columns = row.split(" ")
            assertEquals("unavailable", columns[5])
            assertEquals("unavailable", columns[6])
            assertEquals("unavailable", columns[7])
            assertEquals("0", columns[10])
            assertEquals("0", columns[11])
        }
        assertTrue("steps" !in snapshot.series)
        assertTrue("exercise_min" !in snapshot.series)
        assertTrue("workout_count" !in snapshot.series)
    }

    @Test
    fun weeklyRowsDistinguishObservedZeroFromMissingDays() {
        val original = stateWithDays(30)
        val daily = original.daily.map { it.copy(activity = DailyActivity(it.day)) }.toMutableList()
        daily[0] = daily[0].copy(activity = DailyActivity(daily[0].day, steps = 0, exerciseMinutes = 0.0))
        val snapshot = ReportSnapshotBuilder.build(original.copy(daily = daily), ReportPeriod.ONE_MONTH)
        val week = daily[0].day.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        val row = snapshot.summary.lineSequence().single { it.startsWith("$week ") }.split(" ")
        assertEquals("0", row[5])
        assertEquals("0", row[6])
        assertEquals("1", row[10])
        assertEquals("1", row[11])
    }

    @Test
    fun partialNutritionIsExcludedFromCompleteDayEnergyBalance() {
        val base = stateWithDays(7)
        val daily = base.daily.mapIndexed { index, day ->
            if (index == 0) {
                day.copy(nutrition = day.nutrition!!.copy(kcal = 1_000.0, energyPartial = true))
            } else day
        }
        val snapshot = ReportSnapshotBuilder.build(base.copy(daily = daily, history = daily), ReportPeriod.ONE_WEEK)
        val summary = snapshot.summary
        assertTrue(summary.contains("Complete-day paired recorded intake minus total burn (excludes days flagged partial energy): 6 days, mean -500.0 kcal/day."))
        assertTrue(summary.contains("Partial-day recorded subtotal intake minus total burn (separate from complete-day balance; intake subtotal may be incomplete): 1 days, mean -1300.0 kcal/day."))
    }

    @Test
    fun basalMetabolicRateOutsideCompletedPeriodIsExcluded() {
        val base = stateWithDays(7)
        val todayBmr = BasalRateRecord("today", Instant.now(), today, 1_800.0, "test")
        val todaySnapshot = ReportSnapshotBuilder.build(base.copy(latestBmr = todayBmr), ReportPeriod.ONE_WEEK)
        assertFalse(todaySnapshot.summary.contains("basal metabolic rate"))

        val eligibleDay = today.minusDays(3)
        val eligibleBmr = BasalRateRecord("eligible", Instant.now(), eligibleDay, 1_750.0, "test")
        val eligibleSnapshot = ReportSnapshotBuilder.build(base.copy(latestBmr = eligibleBmr), ReportPeriod.ONE_WEEK)
        assertTrue(eligibleSnapshot.summary.contains("Latest basal metabolic rate record in the selected period: 1750 kcal/day on $eligibleDay."))
    }

    @Test
    fun sourceCountsAreScopedToSelectedCompletedDays() {
        val base = stateWithDays(7)
        val unrelated = SourceLists(
            nutrition = listOf(SourceInfo("unrelated-source", "Unrelated", 99)),
            activity = listOf(SourceInfo("unrelated-source", "Unrelated", 99)),
            weight = listOf(SourceInfo("unrelated-source", "Unrelated", 99)),
        )
        val snapshot = ReportSnapshotBuilder.build(base.copy(sources = unrelated), ReportPeriod.ONE_WEEK)
        val summary = snapshot.summary
        assertTrue(summary.contains("OBSERVED SOURCE APPS (selected completed days only"))
        assertTrue(summary.contains("weight: test (7 measured days)"))
        assertTrue(summary.contains("activity: test (7 measured days)"))
        assertFalse(summary.contains("unrelated-source"))
    }

    @Test
    fun slidingWeightTrendUsesSevenCalendarDayWindow() {
        val snapshot = ReportSnapshotBuilder.build(stateWithDays(7), ReportPeriod.ONE_WEEK)
        val weights = snapshot.series.getValue("weight_kg")
        val trend = snapshot.series.getValue("weight_trend_kg")
        assertEquals(weights.size, trend.size)
        assertEquals(weights.first().value, trend.first().value, 0.001)
        assertEquals(weights.takeLast(7).map { it.value }.average(), trend.last().value, 0.001)
    }

}
