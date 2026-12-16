package se.farmfield.weightline.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import se.farmfield.weightline.zepp.ZeppSleepNight
import java.time.Instant
import java.time.LocalDate

class ReportWindowTest {
    private val localStart = LocalDate.parse("2026-12-01")
    private val endExclusive = LocalDate.parse("2026-12-16")

    private fun night(date: LocalDate) = ZeppSleepNight(
        wakeDate = date,
        start = Instant.parse("2026-12-01T22:00:00Z"),
        end = Instant.parse("2026-12-02T06:00:00Z"),
        asleepMin = 430,
        sessionMin = 480,
        deepMin = 60,
        lightMin = 150,
        remMin = 80,
        awakeMin = 50,
        source = "zepp",
    )

    @Test
    fun nonAllPeriodsKeepTheSelectedLocalStart() {
        val earlierWorkout = LocalDate.parse("2026-11-01")
        assertEquals(
            localStart,
            ReportWindow.effectiveStart(
                ReportPeriod.ONE_MONTH,
                localStart,
                earlierWorkout,
                listOf(LocalDate.parse("2026-11-05")),
            ),
        )
    }

    @Test
    fun allHistoryStartIncludesEarlierMeasurementsZeppWorkoutsAndSleep() {
        assertEquals(
            LocalDate.parse("2026-11-20"),
            ReportWindow.effectiveStart(ReportPeriod.ALL, localStart, LocalDate.parse("2026-11-20"), emptyList()),
        )
        assertEquals(
            LocalDate.parse("2026-11-10"),
            ReportWindow.effectiveStart(ReportPeriod.ALL, localStart, null, listOf(LocalDate.parse("2026-11-10"), LocalDate.parse("2026-12-10"))),
        )
        assertEquals(
            LocalDate.parse("2026-11-01"),
            ReportWindow.effectiveStart(ReportPeriod.ALL, null, LocalDate.parse("2026-11-01"), listOf(LocalDate.parse("2026-11-05"))),
        )
        assertNull(ReportWindow.effectiveStart(ReportPeriod.ALL, null, null, emptyList()))
    }

    @Test
    fun sleepNightsAreFilteredToTheEffectiveCompletedWindow() {
        val nights = listOf(
            night(LocalDate.parse("2026-11-30")),
            night(LocalDate.parse("2026-12-01")),
            night(LocalDate.parse("2026-12-15")),
            night(endExclusive),
        )
        val selected = ReportWindow.selectNights(nights, localStart, endExclusive)
        assertEquals(listOf(LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-15")), selected.map { it.wakeDate })
    }

    @Test
    fun allHistorySleepCoverageWarningOnlyForMissingStartWithZeppSession() {
        val warning = ReportWindow.allHistorySleepCoverageWarning(ReportPeriod.ALL, null, null, true)
        assertTrue(warning!!.contains("last 90 days only"))
        assertNull(ReportWindow.allHistorySleepCoverageWarning(ReportPeriod.ALL, localStart, null, true))
        assertNull(ReportWindow.allHistorySleepCoverageWarning(ReportPeriod.ALL, null, LocalDate.parse("2026-10-01"), true))
        assertNull(ReportWindow.allHistorySleepCoverageWarning(ReportPeriod.ALL, null, null, false))
        assertNull(ReportWindow.allHistorySleepCoverageWarning(ReportPeriod.ONE_MONTH, null, null, true))
    }
}
