package se.farmfield.weightline.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import se.farmfield.weightline.health.RecordLimitExceededException
import java.time.Duration
import java.time.Instant

class BoundedHistoryReaderTest {
    private val start = Instant.parse("2026-01-01T00:00:00Z")
    private val end = start.plus(Duration.ofDays(100))

    @Test
    fun recordLimitTriggersAdaptiveSplitAndCoversWholeRangeNewestFirst() = runBlocking {
        val stored = mutableListOf<Pair<Instant, Instant>>()
        val readCalls = mutableListOf<Pair<Instant, Instant>>()
        // Simulate a dense category: any request over 10 days exceeds the per-request safety limit.
        val count = BoundedHistoryReader(minimumWindow = Duration.ofMinutes(1)).read(
            start = start,
            end = end,
            read = { windowStart, windowEnd ->
                readCalls += windowStart to windowEnd
                if (Duration.between(windowStart, windowEnd) > Duration.ofDays(10)) {
                    throw RecordLimitExceededException("simulated dense category")
                }
                listOf(windowStart to windowEnd)
            },
            store = { windowStart, windowEnd, rows ->
                stored += windowStart to windowEnd
                assertEquals(1, rows.size)
            },
        )
        assertTrue(count >= 16)
        assertEquals(end, stored.first().second) // recent half is persisted first
        assertEquals(start, stored.last().first)
        assertTrue(stored.all { Duration.between(it.first, it.second) <= Duration.ofDays(10) })
        assertCoverageWithoutGapsOrOverlaps(stored)
        assertTrue(readCalls.any { it.first == start && it.second == end })
    }

    @Test
    fun initialCalendarWindowSplitsLongActivityHistoryNewestFirst() = runBlocking {
        val stored = mutableListOf<Pair<Instant, Instant>>()
        val count = BoundedHistoryReader(initialWindowDays = 31).read(
            start = start,
            end = end,
            read = { windowStart, windowEnd -> listOf(windowStart to windowEnd) },
            store = { windowStart, windowEnd, _ -> stored += windowStart to windowEnd },
        )
        assertEquals(4, count)
        assertEquals(end, stored.first().second)
        assertEquals(start, stored.last().first)
        assertTrue(stored.all { Duration.between(it.first, it.second) <= Duration.ofDays(31) })
        assertCoverageWithoutGapsOrOverlaps(stored)
        assertTrue(stored.zipWithNext().all { (newer, older) -> !newer.first.isBefore(older.second) })
    }

    @Test
    fun failedOlderRangeKeepsRecentWindowsPersisted() = runBlocking {
        val stored = mutableListOf<Pair<Instant, Instant>>()
        val cutoff = start.plus(Duration.ofDays(90))
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                BoundedHistoryReader(initialWindowDays = 10).read(
                    start = start,
                    end = end,
                    read = { windowStart, windowEnd ->
                        if (windowStart.isBefore(cutoff)) throw IllegalStateException("simulated history failure")
                        listOf(windowStart)
                    },
                    store = { windowStart, windowEnd, _ -> stored += windowStart to windowEnd },
                )
            }
        }
        assertTrue(error.message!!.contains("simulated history failure"))
        // The newest 10-day window stayed persisted while the next older window failed.
        assertEquals(listOf(start.plus(Duration.ofDays(90)) to end), stored)
    }

    @Test
    fun narrowWindowStillOverLimitFailsWithClearMessage() {
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                BoundedHistoryReader(minimumWindow = Duration.ofMinutes(1)).read<Any>(
                    start = start,
                    end = start.plus(Duration.ofMinutes(1)),
                    read = { _, _ -> throw RecordLimitExceededException("too dense") },
                    store = { _, _, _ -> },
                )
            }
        }
        assertTrue(error.message!!.contains("narrow time window"))
    }

    @Test
    fun cancellationIsPropagatedUnchanged() {
        val error = assertThrows(CancellationException::class.java) {
            runBlocking {
                BoundedHistoryReader().read<Any>(
                    start = start,
                    end = end,
                    read = { _, _ -> throw CancellationException("cancelled") },
                    store = { _, _, _ -> },
                )
            }
        }
        assertEquals("cancelled", error.message)
    }

    @Test
    fun emptyRangeDoesNothing() = runBlocking {
        var reads = 0
        val count = BoundedHistoryReader().read(
            start = end,
            end = start,
            read = { _, _ -> reads++; emptyList<Any>() },
            store = { _, _, _ -> },
        )
        assertEquals(0, count)
        assertEquals(0, reads)
    }

    private fun assertCoverageWithoutGapsOrOverlaps(windows: List<Pair<Instant, Instant>>) {
        // Windows are newest-first and contiguous; walk them oldest-to-newest.
        var cursor = start
        for ((windowStart, windowEnd) in windows.reversed()) {
            assertEquals(cursor, windowStart)
            assertTrue(windowEnd.isAfter(windowStart))
            cursor = windowEnd
        }
        assertEquals(end, cursor)
    }
}
