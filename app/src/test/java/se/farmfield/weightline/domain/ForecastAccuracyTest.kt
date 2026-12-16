package se.farmfield.weightline.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ForecastAccuracyTest {

    private val today = LocalDate.of(2026, 12, 7)

    private fun point(day: LocalDate, weight: Double) = PredictionPoint(day, weight, weight, weight)

    @Test
    fun usesTodayActualAndComputesDifference() {
        val points = listOf(
            point(today.minusDays(2), 102.0),
            point(today.minusDays(1), 101.7),
            point(today, 101.4),
            point(today.plusDays(1), 101.1),
        )
        val actual = mapOf(
            today.minusDays(2) to 101.9,
            today.minusDays(1) to 101.8,
            today to 101.6,
        )
        val result = ForecastAccuracyEngine.evaluate(points, actual, today)
        assertEquals(101.4, result.predictedTodayKg!!, 0.001)
        assertEquals(101.6, result.actualKg!!, 0.001)
        assertEquals(today, result.actualDate)
        assertEquals(-0.2, result.differenceKg!!, 0.001)
        // The forecast creation date (offset zero anchor) is excluded from forward accuracy.
        assertEquals(2, result.comparableDays)
        assertEquals(0.15, result.averageErrorKg!!, 0.001)
    }

    @Test
    fun forecastCreationDateMeasuredWeightIsExcludedFromForwardAccuracy() {
        val creation = today.minusDays(2)
        val points = listOf(
            point(creation, 100.0),
            point(creation.plusDays(1), 99.4),
            point(creation.plusDays(2), 98.8),
        )
        val actual = mapOf(
            creation to 100.0, // anchor error 0.0
            creation.plusDays(1) to 100.0, // error 0.6
            today to 99.7, // error 0.9
        )
        val result = ForecastAccuracyEngine.evaluate(points, actual, today)
        // Anchor day error 0.0 kg is not part of forward accuracy: (0.6 + 0.9) / 2 = 0.75.
        assertEquals(2, result.comparableDays)
        assertEquals(0.75, result.averageErrorKg!!, 0.001)
        assertEquals(-0.9, result.differenceKg!!, 0.001)
    }

    @Test
    fun fallsBackToLatestActualAndReportsItsDate() {
        val points = listOf(point(today, 101.4))
        val actual = mapOf(today.minusDays(2) to 102.0)
        val result = ForecastAccuracyEngine.evaluate(points, actual, today)
        assertEquals(102.0, result.actualKg!!, 0.001)
        assertEquals(today.minusDays(2), result.actualDate)
        assertNull(result.differenceKg)
        assertEquals(0, result.comparableDays)
        assertNull(result.averageErrorKg)
    }

    @Test
    fun noPredictionForTodayStillReportsComparableError() {
        val snapshotDay = today.minusDays(30)
        val points = listOf(
            point(snapshotDay, 103.0),
            point(snapshotDay.plusDays(7), 102.3),
        )
        val actual = mapOf(snapshotDay to 103.1, snapshotDay.plusDays(7) to 102.0)
        val result = ForecastAccuracyEngine.evaluate(points, actual, today)
        assertNull(result.predictedTodayKg)
        assertNull(result.differenceKg)
        // The snapshot creation date is the anchor; only the later date is comparable.
        assertEquals(1, result.comparableDays)
        assertEquals(0.3, result.averageErrorKg!!, 0.001)
    }
}
