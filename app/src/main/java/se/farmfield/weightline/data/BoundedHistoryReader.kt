package se.farmfield.weightline.data

import kotlinx.coroutines.CancellationException
import se.farmfield.weightline.health.RecordLimitExceededException
import java.time.Duration
import java.time.Instant

/**
 * Reads one health category in bounded windows, newest first. Each successful window is
 * persisted immediately, so a failure in an older range keeps the recent cache intact.
 * When Health Connect reports its per-request record limit, the window is split in half
 * recursively (recent half first) until every request fits under the safety limit.
 */
class BoundedHistoryReader(
    private val initialWindowDays: Long? = null,
    private val minimumWindow: Duration = Duration.ofMinutes(1),
) {
    suspend fun <T> read(
        start: Instant,
        end: Instant,
        read: suspend (Instant, Instant) -> List<T>,
        store: suspend (Instant, Instant, List<T>) -> Unit,
    ): Int {
        if (!end.isAfter(start)) return 0
        val windows = if (initialWindowDays != null && initialWindowDays > 0L) {
            chunksNewestFirst(start, end, Duration.ofDays(initialWindowDays))
        } else {
            listOf(start to end)
        }
        var stored = 0
        for ((windowStart, windowEnd) in windows) {
            try {
                stored += readAdaptive(windowStart, windowEnd, read, store)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // Stop at the first failed range; recently stored windows remain in the cache.
                throw IllegalStateException(error.message ?: error::class.java.simpleName, error)
            }
        }
        return stored
    }

    private suspend fun <T> readAdaptive(
        start: Instant,
        end: Instant,
        read: suspend (Instant, Instant) -> List<T>,
        store: suspend (Instant, Instant, List<T>) -> Unit,
    ): Int {
        return try {
            val rows = read(start, end)
            store(start, end, rows)
            rows.size
        } catch (error: RecordLimitExceededException) {
            val duration = Duration.between(start, end)
            if (duration <= minimumWindow || duration.toMillis() < 2L) {
                throw IllegalStateException(
                    "Health Connect returned too many records even for a narrow time window; the category could not be completed.",
                    error,
                )
            }
            val minutes = duration.toMinutes().coerceAtLeast(1L)
            val midpoint = start.plusMillis(duration.toMillis() / 2L)
            if (!midpoint.isAfter(start) || !end.isAfter(midpoint)) {
                throw IllegalStateException(
                    "Health Connect returned too many records for a $minutes-minute window.",
                    error,
                )
            }
            val recent = readAdaptive(midpoint, end, read, store)
            val older = readAdaptive(start, midpoint, read, store)
            recent + older
        }
    }

    private fun chunksNewestFirst(start: Instant, end: Instant, window: Duration): List<Pair<Instant, Instant>> {
        val chunks = ArrayList<Pair<Instant, Instant>>()
        var windowEnd = end
        while (windowEnd.isAfter(start)) {
            val candidate = windowEnd.minus(window)
            val windowStart = if (candidate.isBefore(start)) start else candidate
            chunks.add(windowStart to windowEnd)
            windowEnd = windowStart
        }
        return chunks
    }
}
