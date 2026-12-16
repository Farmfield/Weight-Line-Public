package se.farmfield.weightline.domain

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

object CalendarTime {
    /** Baseline expenditure belongs to the whole local day, including 23/25-hour days. */
    fun elapsedDayFraction(instant: Instant, zone: ZoneId): Double {
        val today = instant.atZone(zone).toLocalDate()
        val start = today.atStartOfDay(zone).toInstant()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant()
        return Duration.between(start, instant).toMillis().toDouble() / Duration.between(start, end).toMillis()
    }
}
