package se.farmfield.weightline.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class AggregationTest {

    private val day = LocalDate.of(2026, 12, 7)
    private val time = day.atTime(12, 0).toInstant(java.time.ZoneOffset.UTC)

    private fun nutrition(
        id: String,
        source: String,
        kcal: Double? = 500.0,
        protein: Double? = 30.0,
        carbs: Double? = 50.0,
        fat: Double? = 20.0,
        minute: Long = 0,
    ) = NutritionEntry(
        recordId = id,
        time = time.plusSeconds(minute * 60),
        day = day,
        kcal = kcal,
        proteinG = protein,
        carbsG = carbs,
        fatG = fat,
        fiberG = null,
        mealName = "Meal",
        mealType = 1,
        source = source,
    )

    private fun activity(
        id: String,
        type: ActivityType,
        source: String,
        value: Double,
        startMinute: Long = 0,
        durationMinutes: Long = 30,
    ) = ActivityRecord(
        recordId = id,
        type = type,
        time = time.plusSeconds(startMinute * 60),
        endTime = time.plusSeconds((startMinute + durationMinutes) * 60),
        day = day,
        value = value,
        source = source,
        exerciseType = if (type == ActivityType.EXERCISE) 1 else null,
    )

    @Test
    fun mirroredNutritionAcrossSourcesIsCountedOnce() {
        val records = listOf(
            nutrition("a", "healthbridge"),
            nutrition("b", "zepp", minute = 1),
        )
        val deduped = DailyAggregation.dedupeNutrition(records)
        assertEquals(1, deduped.size)
        val daily = DailyAggregation.nutritionForDay(day, records, "")!!
        assertEquals(500.0, daily.kcal!!, 0.01)
        assertEquals(1, daily.entryCount)
    }

    @Test
    fun sameSourceIdenticalRecordsAreNotSilentlyMerged() {
        val records = listOf(
            nutrition("a", "healthbridge"),
            nutrition("b", "healthbridge", minute = 1),
        )
        assertEquals(2, DailyAggregation.dedupeNutrition(records).size)
    }

    @Test
    fun preferredNutritionSourceBypassesDeduplication() {
        val records = listOf(
            nutrition("a", "healthbridge", kcal = 400.0),
            nutrition("b", "zepp", kcal = 600.0),
        )
        val daily = DailyAggregation.nutritionForDay(day, records, "zepp")!!
        assertEquals(600.0, daily.kcal!!, 0.01)
        assertEquals(1, daily.entryCount)
    }

    @Test
    fun missingEnergyIsNotTurnedIntoZero() {
        val records = listOf(nutrition("a", "healthbridge", kcal = null, protein = null, carbs = null, fat = null))
        val daily = DailyAggregation.nutritionForDay(day, records, "")!!
        assertNull(daily.kcal)
        assertNull(daily.proteinG)
        assertTrue(daily.energyPartial)
        assertTrue(daily.macrosPartial)
    }

    @Test
    fun activityUsesOneSourcePerMetricRatherThanSummingApps() {
        val records = listOf(
            activity("a-steps", ActivityType.STEPS, "a", 1_000.0),
            activity("b-steps", ActivityType.STEPS, "b", 700.0),
            activity("a-dist", ActivityType.DISTANCE_M, "a", 1_000.0),
            activity("b-dist", ActivityType.DISTANCE_M, "b", 2_000.0),
            activity("a-kcal", ActivityType.ACTIVE_KCAL, "a", 200.0),
            activity("b-kcal", ActivityType.ACTIVE_KCAL, "b", 300.0),
            activity("a-total", ActivityType.TOTAL_BURNED_KCAL, "a", 2_500.0),
            activity("b-total", ActivityType.TOTAL_BURNED_KCAL, "b", 2_700.0),
        )
        val daily = DailyAggregation.activityForDay(day, records, "", 100.0)
        assertEquals(1_000L, daily.steps)
        assertEquals(2.0, daily.distanceKm!!, 0.01)
        assertEquals(300.0, daily.activeKcal!!, 0.01)
        assertEquals(2_700.0, daily.totalBurnedKcal!!, 0.01)
        assertFalse(daily.activeKcalEstimated)
        assertNull(daily.exerciseMinutes)
    }

    @Test
    fun overlappingCaloriesWithinOneSourceAreNotSummedTwice() {
        val records = listOf(
            // A whole-hour total and a smaller interval nested inside it.
            activity("whole", ActivityType.ACTIVE_KCAL, "a", 200.0, startMinute = 0, durationMinutes = 60),
            activity("nested", ActivityType.ACTIVE_KCAL, "a", 80.0, startMinute = 20, durationMinutes = 15),
            activity("later", ActivityType.ACTIVE_KCAL, "a", 50.0, startMinute = 90, durationMinutes = 30),
        )
        val daily = DailyAggregation.activityForDay(day, records, "", 100.0)
        assertEquals(250.0, daily.activeKcal!!, 0.01)
    }

    @Test
    fun partiallyOverlappingActivityKeepsDistinctPortions() {
        val records = listOf(
            activity("a", ActivityType.ACTIVE_KCAL, "scale", 60.0, startMinute = 0, durationMinutes = 60),
            activity("b", ActivityType.ACTIVE_KCAL, "scale", 60.0, startMinute = 30, durationMinutes = 60),
            activity("c", ActivityType.ACTIVE_KCAL, "scale", 60.0, startMinute = 60, durationMinutes = 60),
        )
        val daily = DailyAggregation.activityForDay(day, records, "", 100.0)
        assertEquals(120.0, daily.activeKcal!!, 0.01)
    }

    @Test
    fun overlappingStepRecordsRoundOnceAtTheDailyTotal() {
        val records = listOf(
            activity("a", ActivityType.STEPS, "watch", 101.0, startMinute = 0, durationMinutes = 60),
            activity("b", ActivityType.STEPS, "watch", 101.0, startMinute = 30, durationMinutes = 60),
        )
        val daily = DailyAggregation.activityForDay(day, records, "", 100.0)
        assertEquals(152L, daily.steps)
        val built = DailyAggregation.build(
            day, day, emptyList(), emptyList(), emptyList(), records, AppSettings(), 100.0,
            java.time.ZoneOffset.UTC,
        )
        assertEquals(152L, built.single().activity.steps)
    }

    @Test
    fun preferredActivitySourceIsRespected() {
        val records = listOf(
            activity("a-kcal", ActivityType.ACTIVE_KCAL, "a", 200.0),
            activity("b-kcal", ActivityType.ACTIVE_KCAL, "b", 300.0),
        )
        val daily = DailyAggregation.activityForDay(day, records, "a", 100.0)
        assertEquals(200.0, daily.activeKcal!!, 0.01)
    }

    @Test
    fun activeCaloriesAreEstimatedOnceFromMovementWhenMissing() {
        val records = listOf(
            activity("dist", ActivityType.DISTANCE_M, "a", 2_000.0),
            activity("steps", ActivityType.STEPS, "a", 2_500.0),
        )
        val daily = DailyAggregation.activityForDay(day, records, "", 100.0)
        assertEquals(100.0, daily.activeKcal!!, 0.01) // 2 km * 100 kg * 0.5
        assertTrue(daily.activeKcalEstimated)
    }

    @Test
    fun noActivityRecordsMeansUnknownActivity() {
        val daily = DailyAggregation.activityForDay(day, emptyList(), "", 100.0)
        assertNull(daily.steps)
        assertNull(daily.distanceKm)
        assertNull(daily.activeKcal)
        assertNull(daily.exerciseMinutes)
        assertEquals(0, daily.exerciseSessions)
    }

    @Test
    fun mirroredWorkoutSessionsAreCountedOnce() {
        val records = listOf(
            activity("a-ex", ActivityType.EXERCISE, "a", 1.0, startMinute = 60, durationMinutes = 45),
            activity("b-ex", ActivityType.EXERCISE, "b", 1.0, startMinute = 60, durationMinutes = 45),
            activity("c-ex", ActivityType.EXERCISE, "c", 1.0, startMinute = 180, durationMinutes = 20),
        )
        val daily = DailyAggregation.activityForDay(day, records, "", 100.0)
        assertEquals(2, daily.exerciseSessions)
        assertEquals(65.0, daily.exerciseMinutes!!, 0.01)
    }

    @Test
    fun repeatedIdenticalServingsFromOneSourceArePreservedAndOrderIndependent() {
        val singleFromA = nutrition("a", "one", minute = 1)
        val firstFromB = nutrition("b1", "two", minute = 0)
        val secondFromB = nutrition("b2", "two", minute = 2)
        val records = listOf(singleFromA, firstFromB, secondFromB)
        val deduped = DailyAggregation.dedupeNutrition(records)
        assertEquals(2, deduped.size)
        assertEquals(1_000.0, DailyAggregation.nutritionForDay(day, records, "")!!.kcal!!, 0.001)
        val reversedRecords = listOf(secondFromB, singleFromA, firstFromB)
        val reversed = DailyAggregation.dedupeNutrition(reversedRecords)
        assertEquals(deduped.map { it.recordId }, reversed.map { it.recordId })
        assertEquals(1_000.0, DailyAggregation.nutritionForDay(day, reversedRecords, "")!!.kcal!!, 0.001)
    }

    @Test
    fun repeatedServingsFromTheOtherSourceAreAlsoPreserved() {
        val firstFromA = nutrition("a1", "one", minute = 0)
        val secondFromA = nutrition("a2", "one", minute = 2)
        val singleFromB = nutrition("b", "two", minute = 1)
        val records = listOf(firstFromA, secondFromA, singleFromB)
        assertEquals(2, DailyAggregation.dedupeNutrition(records).size)
        assertEquals(2, DailyAggregation.dedupeNutrition(records.reversed()).size)
        assertEquals(1_000.0, DailyAggregation.nutritionForDay(day, records.reversed(), "")!!.kcal!!, 0.001)
    }

    @Test
    fun expiringOldGroupsKeepsTheInclusiveBoundaryForNewerGroups() {
        val records = listOf(
            nutrition("a", "one", minute = 0),
            nutrition("b", "one", minute = 1),
            nutrition("c", "two", minute = 3),
            nutrition("d", "three", minute = 4),
        )
        assertEquals(listOf("a", "b", "d"), DailyAggregation.dedupeNutrition(records.reversed()).map { it.recordId })
    }

    @Test
    fun chainedNutritionMatchesDoNotCollapseBeyondTheTimeTolerance() {
        // A 12:00 matches B 12:02 and B matches C 12:04, but A and C are four minutes apart.
        val a = nutrition("a", "one", minute = 0)
        val b = nutrition("b", "two", minute = 2)
        val c = nutrition("c", "three", minute = 4)
        val records = listOf(a, b, c)
        val deduped = DailyAggregation.dedupeNutrition(records)
        assertEquals(2, deduped.size)
        assertEquals(1_000.0, DailyAggregation.nutritionForDay(day, records, "")!!.kcal!!, 0.001)
        val reversed = DailyAggregation.dedupeNutrition(records.reversed())
        assertEquals(deduped.map { it.recordId }, reversed.map { it.recordId })
        assertEquals(1_000.0, DailyAggregation.nutritionForDay(day, records.reversed(), "")!!.kcal!!, 0.001)
    }

    @Test
    fun chainedOverlappingWorkoutsDoNotCollapseBeyondTolerance() {
        // A starts at 0, B at +2 min, C at +4 min: A-B and B-C match, A-C exceeds the 180 s start tolerance.
        val a = activity("a", ActivityType.EXERCISE, "one", 1.0, startMinute = 0, durationMinutes = 10)
        val b = activity("b", ActivityType.EXERCISE, "two", 1.0, startMinute = 2, durationMinutes = 10)
        val c = activity("c", ActivityType.EXERCISE, "three", 1.0, startMinute = 4, durationMinutes = 10)
        val records = listOf(a, b, c)
        val daily = DailyAggregation.activityForDay(day, records, "", 100.0)
        assertEquals(2, daily.exerciseSessions)
        assertEquals(20.0, daily.exerciseMinutes!!, 0.001)
        val reversed = DailyAggregation.activityForDay(day, records.reversed(), "", 100.0)
        assertEquals(2, reversed.exerciseSessions)
        assertEquals(20.0, reversed.exerciseMinutes!!, 0.001)
    }

    @Test
    fun mirroredSessionsWithLowOverlapAreNotDeduplicated() {
        val a = activity("a", ActivityType.EXERCISE, "one", 1.0, startMinute = 0, durationMinutes = 3)
        val b = activity("b", ActivityType.EXERCISE, "two", 1.0, startMinute = 1, durationMinutes = 3)
        val daily = DailyAggregation.activityForDay(day, listOf(a, b), "", 100.0)
        assertEquals(2, daily.exerciseSessions)
        assertEquals(6.0, daily.exerciseMinutes!!, 0.001)
    }

    @Test
    fun adjacentShortSessionsFromDifferentSourcesAreBothRetained() {
        val a = activity("a", ActivityType.EXERCISE, "one", 1.0, startMinute = 0, durationMinutes = 2)
        val b = activity("b", ActivityType.EXERCISE, "two", 1.0, startMinute = 2, durationMinutes = 2)
        val daily = DailyAggregation.activityForDay(day, listOf(a, b), "", 100.0)
        assertEquals(2, daily.exerciseSessions)
        assertEquals(4.0, daily.exerciseMinutes!!, 0.001)
    }

    @Test
    fun differentExerciseTypesAtTheSameTimeAreBothRetained() {
        val a = activity("a", ActivityType.EXERCISE, "one", 1.0, startMinute = 0, durationMinutes = 30)
        val b = activity("b", ActivityType.EXERCISE, "two", 1.0, startMinute = 0, durationMinutes = 30)
            .copy(exerciseType = 2)
        val daily = DailyAggregation.activityForDay(day, listOf(a, b), "", 100.0)
        assertEquals(2, daily.exerciseSessions)
        assertEquals(60.0, daily.exerciseMinutes!!, 0.001)
    }

    @Test
    fun sameSourceOverlappingSessionsArePreserved() {
        val a = activity("a", ActivityType.EXERCISE, "one", 1.0, startMinute = 0, durationMinutes = 30)
        val b = activity("b", ActivityType.EXERCISE, "one", 1.0, startMinute = 0, durationMinutes = 30)
        val daily = DailyAggregation.activityForDay(day, listOf(a, b), "", 100.0)
        assertEquals(2, daily.exerciseSessions)
        assertEquals(60.0, daily.exerciseMinutes!!, 0.001)
    }

    @Test
    fun energyForDayLeavesIncompleteBalanceNull() {
        val item = DailyAggregate(
            day = day,
            weight = DailyWeight(day, 100.0, "a", time),
            body = null,
            nutrition = DailyNutrition(day, 1_800.0, 120.0, 172.5, 70.0, 1, false, false),
            activity = DailyActivity(day, activeKcal = null),
        )
        val energy = DailyAggregation.energyForDay(item, AppSettings())
        assertNull(energy.currentEstimatedDeficitKcal)
        assertNull(energy.projectedDeficitAtIntakeGoalKcal)
    }

    @Test
    fun equalCaloriesDoNotMergeDifferentMealsOrMacros() {
        val a = nutrition("a", "one")
        val b = nutrition("b", "two", protein = 10.0, minute = 1)
        assertEquals(2, DailyAggregation.dedupeNutrition(listOf(a, b)).size)
        assertEquals(2, DailyAggregation.dedupeNutrition(listOf(a, b.copy(proteinG = a.proteinG, mealName = "Different meal"))).size)
        assertEquals(1_000.0, DailyAggregation.nutritionForDay(day, listOf(a, b), "")!!.kcal!!, 0.001)
    }

    @Test
    fun unknownNutritionIsNotEvidenceOfMirroring() {
        val a = nutrition("a", "one", null, null, null, null)
        assertEquals(2, DailyAggregation.dedupeNutrition(listOf(a, a.copy(recordId = "b", source = "two"))).size)
    }

    private fun aggregateInterval(record: ActivityRecord, start: LocalDate, end: LocalDate,
                                  zone: java.time.ZoneId = java.time.ZoneOffset.UTC) =
        DailyAggregation.build(start, end, emptyList(), emptyList(), emptyList(), listOf(record), AppSettings(), 100.0, zone)

    @Test
    fun midnightSplitsEnergyAndStepsWithoutLosingTotals() {
        val start = day.atTime(23, 0).toInstant(java.time.ZoneOffset.UTC)
        val record = ActivityRecord("overnight", ActivityType.ACTIVE_KCAL, start, start.plusSeconds(7200), day, 200.0, "watch")
        val daily = aggregateInterval(record, day, day.plusDays(1))
        assertEquals(listOf(100.0, 100.0), daily.map { it.activity.activeKcal })
        val steps = aggregateInterval(record.copy(type = ActivityType.STEPS, value = 2_000.0), day, day.plusDays(1))
        assertEquals(listOf(1_000L, 1_000L), steps.map { it.activity.steps })
    }

    @Test
    fun overnightExerciseCountsOnceButAllocatesDurationToBothDays() {
        val start = day.atTime(23, 0).toInstant(java.time.ZoneOffset.UTC)
        val record = ActivityRecord("session", ActivityType.EXERCISE, start, start.plusSeconds(7200), day, 1.0, "watch")
        val daily = aggregateInterval(record, day, day.plusDays(1))
        assertEquals(listOf(1, 0), daily.map { it.activity.exerciseSessions })
        assertEquals(listOf(60.0, 60.0), daily.map { it.activity.exerciseMinutes })
    }

    @Test
    fun splittingRespectsDstAndClipsToRequestedWindow() {
        val zone = java.time.ZoneId.of("Europe/Stockholm")
        val dstDay = LocalDate.of(2026, 3, 29)
        val start = dstDay.minusDays(1).atTime(23, 0).atZone(zone).toInstant()
        val end = dstDay.plusDays(1).atTime(1, 0).atZone(zone).toInstant()
        val record = ActivityRecord("dst", ActivityType.ACTIVE_KCAL, start, end, dstDay.minusDays(1), 2_500.0, "watch")
        val daily = aggregateInterval(record, dstDay.minusDays(1), dstDay.plusDays(1), zone)
        assertEquals(listOf(100.0, 2300.0, 100.0), daily.map { it.activity.activeKcal })
        assertEquals(2300.0, aggregateInterval(record, dstDay, dstDay, zone).single().activity.activeKcal!!, 0.001)
    }

    @Test
    fun denseActivityAndInputOrderKeepTheSameUnionTotal() {
        val records = (0 until 10_000).map {
            activity(it.toString(), ActivityType.ACTIVE_KCAL, "watch", 2.0, it.toLong(), 1)
        }
        assertEquals(20_000.0, DailyAggregation.activityForDay(day, records, "", 100.0).activeKcal!!, 0.001)
        assertEquals(20_000.0, DailyAggregation.activityForDay(day, records.reversed(), "", 100.0).activeKcal!!, 0.001)
    }

    @Test
    fun historyEligibilityExcludesTodayFutureAndPartialDays() {
        fun item(date: LocalDate, partial: Boolean = false, active: Double? = 300.0) = DailyAggregate(
            date, null, null, DailyNutrition(date, 1800.0, null, null, null, 1, partial, true),
            DailyActivity(date, activeKcal = active))
        val yesterday = item(day.minusDays(1))
        val eligible = DailyAggregation.completeEnergyDays(listOf(
            item(day), yesterday, item(day.plusDays(1)), item(day.minusDays(2), partial = true),
            item(day.minusDays(3), active = null)), day)
        assertEquals(listOf(yesterday), eligible)
        assertEquals(777.0, eligible.map { DailyAggregation.energyForDay(it, AppSettings()).currentEstimatedDeficitKcal!! }.average(), 0.001)
    }


    @Test
    fun overlappingCrossMidnightIntervalsKeepUnionBeforeClipping() {
        val start = day.atTime(23, 0).toInstant(java.time.ZoneOffset.UTC)
        val a = ActivityRecord("a", ActivityType.ACTIVE_KCAL, start, start.plusSeconds(7200), day, 400.0, "watch")
        val b = a.copy(recordId = "b", time = start.plusSeconds(3600), endTime = start.plusSeconds(10800), value = 200.0)
        val daily = DailyAggregation.build(day, day.plusDays(1), emptyList(), emptyList(), emptyList(), listOf(a,b), AppSettings(), 100.0, java.time.ZoneOffset.UTC)
        assertEquals(listOf(200.0, 300.0), daily.map { it.activity.activeKcal })
    }

    @Test
    fun oddStepCountIsConservedWhenSplittingAtMidnight() {
        val start = day.atTime(23, 0).toInstant(java.time.ZoneOffset.UTC)
        val record = ActivityRecord("steps", ActivityType.STEPS, start, start.plusSeconds(7200), day, 2001.0, "watch")
        assertEquals(listOf(1001L, 1000L), aggregateInterval(record, day, day.plusDays(1)).map { it.activity.steps })
    }

    @Test
    fun midnightEndDoesNotCreateAnExtraDay() {
        val start = day.atTime(23, 0).toInstant(java.time.ZoneOffset.UTC)
        val record = ActivityRecord("end", ActivityType.ACTIVE_KCAL, start, start.plusSeconds(3600), day, 100.0, "watch")
        val daily = aggregateInterval(record, day, day.plusDays(1))
        assertEquals(100.0, daily[0].activity.activeKcal!!, 0.001)
        assertNull(daily[1].activity.activeKcal)
    }

    @Test
    fun calorieOnlyRecordsWithoutMealIdentityAreNotMerged() {
        val a = nutrition("a", "one", protein = null, carbs = null, fat = null).copy(mealName = null, mealType = null)
        assertEquals(2, DailyAggregation.dedupeNutrition(listOf(a, a.copy(recordId = "b", source = "two"))).size)
    }
}
