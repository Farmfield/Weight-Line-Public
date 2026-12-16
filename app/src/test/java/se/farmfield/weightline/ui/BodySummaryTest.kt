package se.farmfield.weightline.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import se.farmfield.weightline.domain.BodyMeasurement
import se.farmfield.weightline.domain.BodyMetricType
import java.time.Instant
import java.time.LocalDate

class BodySummaryTest {

    private val today = LocalDate.of(2026, 12, 7)

    private fun measurement(
        id: String,
        source: String,
        type: BodyMetricType,
        value: Double,
        day: LocalDate,
    ) = BodyMeasurement(
        recordId = id,
        time = day.atTime(8, 0).toInstant(java.time.ZoneOffset.UTC),
        day = day,
        type = type,
        value = value,
        source = source,
    )

    @Test
    fun preferredSourceFiltersLatestAndDeltas() {
        val bodies = listOf(
            measurement("a-old", "scaleA", BodyMetricType.BODY_FAT_PCT, 30.0, today.minusDays(10)),
            measurement("a-new", "scaleA", BodyMetricType.BODY_FAT_PCT, 28.0, today.minusDays(1)),
            measurement("b-new", "scaleB", BodyMetricType.BODY_FAT_PCT, 42.0, today),
            measurement("a-lean", "scaleA", BodyMetricType.LEAN_MASS_KG, 70.0, today.minusDays(1)),
        )

        val summary = buildBodySummary(
            currentWeightKg = 100.0,
            bodies = bodies,
            daily = emptyList(),
            today = today,
            preferredWeightSource = "scaleA",
        )

        assertEquals(28.0, summary.bodyFatPct!!, 0.001)
        assertEquals(28.0, summary.fatMassKg!!, 0.001)
        assertEquals("scaleA", summary.source)
        assertEquals(-2.0, summary.bodyFatDelta30!!, 0.001)
        assertNull(summary.fatMassDelta30)
    }

    @Test
    fun unknownPreferredSourceDoesNotFallBackToAnotherScale() {
        val bodies = listOf(
            measurement("b", "scaleB", BodyMetricType.BODY_FAT_PCT, 42.0, today),
            measurement("b-lean", "scaleB", BodyMetricType.LEAN_MASS_KG, 58.0, today),
        )

        val summary = buildBodySummary(
            currentWeightKg = 100.0,
            bodies = bodies,
            daily = emptyList(),
            today = today,
            preferredWeightSource = "scaleA",
        )

        assertNull(summary.bodyFatPct)
        assertNull(summary.fatMassKg)
        assertNull(summary.leanMassKg)
        assertNull(summary.source)
    }
}
