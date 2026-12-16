package se.farmfield.weightline.report

import se.farmfield.weightline.zepp.ZeppSleepNight
import java.time.LocalDate

/** Single effective report window shared by local evidence, Zepp evidence, notes and sleep. */
object ReportWindow {
    fun effectiveStart(
        period: ReportPeriod,
        localStart: LocalDate?,
        earliestZeppWorkout: LocalDate?,
        sleepWakeDates: List<LocalDate> = emptyList(),
    ): LocalDate? {
        if (period != ReportPeriod.ALL) return localStart
        return listOfNotNull(localStart, earliestZeppWorkout, sleepWakeDates.minOrNull()).minOrNull()
    }

    fun selectNights(nights: List<ZeppSleepNight>, start: LocalDate?, endExclusive: LocalDate): List<ZeppSleepNight> =
        nights.filter { night ->
            night.wakeDate < endExclusive && (start == null || !night.wakeDate.isBefore(start))
        }

    fun allHistorySleepCoverageWarning(
        period: ReportPeriod,
        localStart: LocalDate?,
        earliestZeppWorkout: LocalDate?,
        hasZeppSession: Boolean,
    ): String? {
        if (!hasZeppSession || period != ReportPeriod.ALL) return null
        if (localStart != null || earliestZeppWorkout != null) return null
        return "ALL-HISTORY ZEPP SLEEP COVERAGE: no local or workout start date exists, so Zepp sleep was requested for the last 90 days only; earlier nights are unavailable."
    }
}
