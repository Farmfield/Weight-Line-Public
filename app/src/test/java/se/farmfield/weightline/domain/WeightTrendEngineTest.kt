package se.farmfield.weightline.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class WeightTrendEngineTest {

    private val today = LocalDate.of(2026, 12, 7)

    private fun record(day: LocalDate, weight: Double, source: String = "zepp", minute: Long = 8) =
        WeighIn(
            recordId = "$day-$weight-$source",
            time = day.atTime(minute.toInt(), 0).toInstant(java.time.ZoneOffset.UTC),
            day = day,
            weightKg = weight,
            source = source,
        )

    private fun daily(records: List<WeighIn>): List<DailyWeight> =
        WeightTrendEngine.dailyWeights(records, "")

    @Test
    fun picksLatestRecordPerDayAndPreferredSource() {
        val day = today.minusDays(1)
        val records = listOf(
            record(day, 101.0, "a", 7),
            record(day, 100.5, "a", 9),
            record(day, 99.9, "b", 10),
        )
        val latest = daily(records).single { it.day == day }
        assertEquals(99.9, latest.weightKg, 0.001)

        val preferred = WeightTrendEngine.dailyWeights(records, "a").single { it.day == day }
        assertEquals(100.5, preferred.weightKg, 0.001)
    }

    @Test
    fun rollingAverageUsesAvailableDaysInWindow() {
        val records = (0..9).map { record(today.minusDays(it.toLong()), 100.0 + it) }
        val result = WeightTrendEngine.dailyWeights(records, "")
        val map = result.associate { it.day to it.weightKg }
        val average = WeightTrendEngine.rollingAverage(map, today, 7)!!
        val expected = (0..6).map { 100.0 + it }.average()
        assertEquals(expected, average, 0.001)
    }

    @Test
    fun regressionFindsExpectedWeeklyRate() {
        val records = (0..20).map { offset ->
            record(today.minusDays((20 - offset).toLong()), 101.5 - 0.1 * offset)
        }
        val daily = daily(records)
        val regression = WeightTrendEngine.weeklyRate(daily, today, 21)
        assertNotNull(regression)
        assertEquals(-0.7, regression!!.slopePerDay * 7.0, 0.001)
        assertEquals(21, regression.points)
    }

    @Test
    fun theilSenIgnoresASingleLargeOutlier() {
        val records = (0..20).map { offset ->
            val weight = 101.5 - 0.1 * offset
            record(today.minusDays((20 - offset).toLong()), if (offset == 10) weight + 5.0 else weight)
        }
        val regression = WeightTrendEngine.theilSen(daily(records), today, 21)
        assertNotNull(regression)
        assertEquals(-0.1, regression!!.slopePerDay, 0.02)
    }

    @Test
    fun weightedTheilSenKeepsLongIntervalsFromBeingOverwhelmedByShortGaps() {
        val start = today.minusDays(12)
        val points = listOf(
            DailyWeight(start, 103.3, "scale", start.atTime(8, 0).toInstant(java.time.ZoneOffset.UTC)),
            DailyWeight(today.minusDays(7), 103.5, "scale", today.minusDays(7).atTime(8, 0).toInstant(java.time.ZoneOffset.UTC)),
            DailyWeight(today.minusDays(6), 102.9, "scale", today.minusDays(6).atTime(8, 0).toInstant(java.time.ZoneOffset.UTC)),
            DailyWeight(today.minusDays(4), 102.4, "scale", today.minusDays(4).atTime(8, 0).toInstant(java.time.ZoneOffset.UTC)),
            DailyWeight(today.minusDays(2), 101.6, "scale", today.minusDays(2).atTime(8, 0).toInstant(java.time.ZoneOffset.UTC)),
        )
        val regression = WeightTrendEngine.theilSen(points, today, 14)
        assertNotNull(regression)
        assertEquals(-0.17, regression!!.slopePerDay, 0.03)
    }

    @Test
    fun insufficientWeightsDoNotProduceATrend() {
        val records = (0..2).map { record(today.minusDays(it.toLong()), 101.0 - it * 0.1) }
        assertNull(WeightTrendEngine.weeklyRate(daily(records), today, 21))
    }

    @Test
    fun summaryComputesRemainingLossButDoesNotInventWeights() {
        val settings = AppSettings(
            fallbackWeightKg = 101.5,
            targetWeightKg = 88.0,
            trackingStartWeightKg = 101.5,
            trackingStartEpochDay = today.minusDays(10).toEpochDay(),
        )
        val records = (0..9).map { offset ->
            record(today.minusDays((9 - offset).toLong()), 101.5 - 0.15 * offset)
        }
        val summary = WeightTrendEngine.summary(settings, records, today)
        assertEquals(100.15, summary.currentKg!!, 0.001)
        assertEquals(12.15, summary.remainingKg!!, 0.001)
        assertEquals(1.35, summary.lostKg!!, 0.001)
        assertTrue(summary.progress!! > 0.09f)
        assertNotNull(summary.average7Kg)
        assertNotNull(summary.weeklyRateKg)
    }

    @Test
    fun fallbackIsMarkedAsSuch() {
        val settings = AppSettings(fallbackWeightKg = 101.5, targetWeightKg = 88.0)
        val summary = WeightTrendEngine.summary(settings, emptyList(), today)
        assertTrue(summary.usingFallback)
        assertEquals(101.5, summary.currentKg!!, 0.001)
        assertNull(summary.lostKg)
        assertNull(summary.progress)
        assertEquals(13.5, summary.remainingKg!!, 0.001)
        assertNull(summary.average7Kg)
    }

    @Test
    fun predictionStartPrefersSevenDayAverage() {
        val settings = AppSettings(fallbackWeightKg = 101.5)
        val records = (0..6).map { offset -> record(today.minusDays(offset.toLong()), 100.0 + offset) }
        val (start, usedAverage) = WeightTrendEngine.predictionStart(settings, records, today)
        assertEquals(103.0, start, 0.001)
        assertTrue(usedAverage)
    }

    @Test
    fun absentPreferredScaleDoesNotUseAnUnselectedScale() {
        val date = LocalDate.of(2026, 12, 10)
        val settings = AppSettings(preferredWeightSource = "selected", fallbackWeightKg = 99.0)
        val other = listOf(WeighIn("other", Instant.parse("2026-12-10T12:00:00Z"), date, 120.0, "other"))
        val result = WeightTrendEngine.summary(settings, other, date)
        assertTrue(result.usingFallback)
        assertEquals(99.0, result.currentKg!!, 0.001)
        assertNull(result.currentSource)
        assertNull(result.lostKg)
        assertEquals(99.0, WeightTrendEngine.predictionStart(settings, other, date).first, 0.001)
        assertEquals(120.0, WeightTrendEngine.summary(settings.copy(preferredWeightSource = ""), other, date).currentKg!!, 0.001)
    }

}
