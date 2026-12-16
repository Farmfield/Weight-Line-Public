package se.farmfield.weightline.ui

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.CalendarTime

internal data class UiMoment(val instant: Instant, val zone: ZoneId) {
    val today get() = instant.atZone(zone).toLocalDate()
    val elapsedDayFraction: Double get() = CalendarTime.elapsedDayFraction(instant, zone)

    companion object {
        fun current() = UiMoment(Instant.now(), ZoneId.systemDefault())
    }
}

/** Local UI clock only: no Health Connect reads or background timer. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun uiMoments(
    foreground: Flow<Boolean>, current: () -> UiMoment = UiMoment::current,
): Flow<UiMoment> = foreground.flatMapLatest { active ->
    flow {
        emit(current())
        if (active) while (true) {
            delay(60_000)
            emit(current())
        }
    }
}

internal fun AppSettings.forCalculations(): AppSettings = copy(
    lastRefreshMs = 0L, lastRefreshMessage = "", lastRefreshFailed = false,
    initialBackfillDone = false,
)
