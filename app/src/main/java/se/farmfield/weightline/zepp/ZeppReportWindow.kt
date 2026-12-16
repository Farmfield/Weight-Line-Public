package se.farmfield.weightline.zepp

import se.farmfield.weightline.report.ReportPeriod
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Calendar periods preserve local midnight across daylight-saving changes. */
data class ZeppReportWindow(val fetchStart: Instant?, val selectedStart: Instant?, val end: Instant) {
    companion object {
        fun forPeriod(period: ReportPeriod, endDate: LocalDate, zone: ZoneId): ZeppReportWindow {
            val days = period.days
            return ZeppReportWindow(
                days?.let { endDate.minusDays(it * 2).atStartOfDay(zone).toInstant() },
                days?.let { endDate.minusDays(it).atStartOfDay(zone).toInstant() },
                endDate.atStartOfDay(zone).toInstant(),
            )
        }
    }
}
