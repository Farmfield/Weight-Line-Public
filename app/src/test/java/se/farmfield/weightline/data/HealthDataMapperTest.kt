package se.farmfield.weightline.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import se.farmfield.weightline.data.db.ActivityEntity
import se.farmfield.weightline.data.db.WeightEntity

class HealthDataMapperTest {
    @Test
    fun cachedDatesFollowCurrentZoneRatherThanOriginalImportDate() {
        val instant = Instant.parse("2026-12-10T23:30:00Z")
        val row = WeightEntity("weight", instant.toEpochMilli(), LocalDate.of(2026, 12, 10).toEpochDay(), 90.0, "scale")
        assertEquals(LocalDate.of(2026, 12, 10), HealthDataMapper.weights(listOf(row), ZoneId.of("UTC")).single().day)
        assertEquals(LocalDate.of(2026, 12, 11), HealthDataMapper.weights(listOf(row), ZoneId.of("Europe/Stockholm")).single().day)
    }

    @Test
    fun malformedCachedActivityDoesNotHideValidRecords() {
        val valid = ActivityEntity("valid", "STEPS", 1000, 2000, 0, 100.0, "watch")
        val unknown = valid.copy(recordId = "unknown", type = "UNKNOWN")
        assertEquals(listOf("valid"), HealthDataMapper.activity(listOf(unknown, valid)).map { it.recordId })
    }
}
