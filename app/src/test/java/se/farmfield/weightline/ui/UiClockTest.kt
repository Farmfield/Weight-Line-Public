package se.farmfield.weightline.ui

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import se.farmfield.weightline.domain.AppSettings

@OptIn(ExperimentalCoroutinesApi::class)
class UiClockTest {
    @Test
    fun foregroundClockCrossesMidnightAndStopsInBackground() = runTest {
        val active = MutableStateFlow(true)
        val zone = ZoneId.of("Europe/Stockholm")
        val start = Instant.parse("2026-12-10T22:59:30Z")
        val values = mutableListOf<UiMoment>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            uiMoments(active) { UiMoment(start.plusMillis(testScheduler.currentTime), zone) }
                .collect { values += it }
        }
        runCurrent()
        assertEquals("2026-12-10", values.last().today.toString())
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("2026-12-11", values.last().today.toString())
        active.value = false
        runCurrent()
        val count = values.size
        advanceTimeBy(3_600_000)
        runCurrent()
        assertEquals(count, values.size)
        active.value = true
        runCurrent()
        assertEquals(start.plusMillis(testScheduler.currentTime), values.last().instant)
    }

    @Test
    fun dayFractionUsesActualDstDayLength() {
        val zone = ZoneId.of("Europe/Stockholm")
        val noon = java.time.LocalDate.of(2026, 3, 29).atTime(12, 0).atZone(zone).toInstant()
        assertEquals(11.0 / 23.0, UiMoment(noon, zone).elapsedDayFraction, 0.000001)
    }

    @Test
    fun syncMetadataDoesNotInvalidateCalculationsButTargetsDo() {
        val settings = AppSettings()
        assertEquals(settings.forCalculations(), settings.copy(lastRefreshMs = 123,
            lastRefreshMessage = "Refreshing", lastRefreshFailed = true,
            initialBackfillDone = true).forCalculations())
        assertNotEquals(settings.forCalculations(), settings.copy(intakeTargetKcal = 2000.0).forCalculations())
    }
}
