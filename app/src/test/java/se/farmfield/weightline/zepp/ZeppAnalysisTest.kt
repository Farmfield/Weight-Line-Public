package se.farmfield.weightline.zepp

import org.junit.Assert.*
import org.junit.Test
import se.farmfield.weightline.report.ReportPeriod
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ZeppAnalysisTest {
    private val currentStart = Instant.parse("2026-12-01T00:00:00Z")
    private val zone = ZoneId.of("UTC")

    private fun record(start: Instant = currentStart, duration: Int = 1800, hr: (Int) -> Double = { 130.0 },
        speed: Double = 1.5, grade: Double = 0.0): ZeppRecordedWorkout {
        fun series(f: (Int) -> Double) = (0..duration).map { SensorValue(it.toDouble(), f(it)) }
        val workout = ZeppWorkout(start.epochSecond.toString(), "run.9572611.huami.com", start, 6,
            duration.toDouble(), duration * speed, 130.0, 150.0, null, null)
        val tracks = ZeppTracks(series(hr), series { speed }, series { it * speed },
            series { 10 + it * speed * grade / 100 }, emptyList())
        return ZeppRecordedWorkout(workout, tracks)
    }

    @Test fun flatSteadyWalkHasTimeWeightedHrCoverageAndZeroDrift() {
        val analysis = ZeppAnalysis.analyze(record())
        assertEquals(1.0, analysis.hrCoverage, 0.001)
        assertEquals(1800.0, analysis.movingSeconds!!, 0.001)
        assertEquals(0.0, analysis.driftPercent!!, 0.001)
        assertEquals(130.0, analysis.bins.first().hr!!, 0.001)
        assertEquals(5.4, analysis.bins.first().speedKmh!!, 0.001)
        assertEquals(0.0, analysis.bins.first().grade!!, 0.001)
        assertNull(analysis.record.tracks)
    }

    @Test fun hrMeansAreWeightedByTimeNotNumberOfSamples() {
        val original = record(duration = 60)
        val heart = listOf(SensorValue(0.0, 100.0), SensorValue(1.0, 100.0), SensorValue(5.0, 200.0))
        val analysis = ZeppAnalysis.analyze(original.copy(tracks = original.tracks!!.copy(heartRate = heart)))
        assertEquals(140.0, analysis.bins.single().hr!!, 0.001)
        assertEquals(5.0 / 60, analysis.hrCoverage, 0.001)
    }

    @Test fun longSensorGapsAreNotInterpolatedAndPreventComparison() {
        val original = record()
        val gap = original.tracks!!.heartRate.filter { it.seconds < 10 || it.seconds > 1790 }
        val analysis = ZeppAnalysis.analyze(original.copy(tracks = original.tracks.copy(heartRate = gap)))
        assertTrue(analysis.hrCoverage < 0.02)
        assertNull(analysis.driftPercent)
        assertNull(analysis.bins[5].hr)
        assertTrue(report(analysis).contains("No workload band has >=5 eligible minutes"))
    }

    @Test fun missingElevationDoesNotPretendWalkIsFlat() {
        val original = record()
        val analysis = ZeppAnalysis.analyze(original.copy(tracks = original.tracks!!.copy(altitude = emptyList())))
        assertEquals(1.0, analysis.hrCoverage, 0.001)
        assertTrue(analysis.bins.all { it.grade == null })
        assertNull(analysis.driftPercent)
        assertTrue(report(analysis).contains("No workload band has >=5 eligible minutes"))
    }

    @Test fun distantElevationEndpointsDoNotBridgeMissingMiddleTrack() {
        val original = record(duration = 60)
        val altitude = original.tracks!!.altitude.filter { it.seconds <= 10 || it.seconds >= 50 }
        val analysis = ZeppAnalysis.analyze(original.copy(tracks = original.tracks.copy(altitude = altitude)))
        assertNull(analysis.bins.single().grade)
    }

    @Test fun derivedInclineUsesMetresAndHillsAreNotEligibleForDrift() {
        val analysis = ZeppAnalysis.analyze(record(grade = 5.0))
        assertEquals(5.0, analysis.bins[5].grade!!, 0.001)
        assertNull(analysis.driftPercent)
    }

    @Test fun genuineSteadyEffortHrRiseProducesEligibleDrift() {
        val analysis = ZeppAnalysis.analyze(record(hr = { if (it < 960) 120.0 else 132.0 }))
        assertNotNull(analysis.driftPercent)
        assertTrue(analysis.driftPercent!! > 8.0)
    }

    @Test fun stopSplitsContinuousDriftWindow() {
        val original = record()
        val speed = original.tracks!!.speed.map { if (it.seconds in 800.0..1000.0) it.copy(value = 0.0) else it }
        val analysis = ZeppAnalysis.analyze(original.copy(tracks = original.tracks.copy(speed = speed)))
        assertNull(analysis.driftPercent)
        assertTrue(analysis.movingSeconds!! < 1700)
    }

    @Test fun matchedWorkloadsSeparatePreviousAndCurrentPeriods() {
        val now = ZeppAnalysis.analyze(record(hr = { 120.0 }))
        val old = ZeppAnalysis.analyze(record(currentStart.minusSeconds(86400), hr = { 130.0 }))
        val text = report(now, old)
        assertTrue(text.contains("Selected workouts=1; preceding comparison workouts=1"))
        assertTrue(text.contains("walking|flat|5.0-5.5km/h 1 27.0 120.0 1 27.0 130.0 -10.0"))
        assertFalse(text.contains("No workload band has"))
        assertTrue(text.contains("never add its counts or calories"))
    }

    @Test fun differentGradientsDoNotProduceFalseImprovement() {
        val now = ZeppAnalysis.analyze(record(hr = { 120.0 }))
        val old = ZeppAnalysis.analyze(record(currentStart.minusSeconds(86400), grade = 7.0, hr = { 150.0 }))
        assertTrue(report(now, old).contains("A preceding-period HR change cannot be established"))
    }

    @Test fun lowSpeedCoverageDoesNotClaimZeroMovingTime() {
        val original = record()
        val analysis = ZeppAnalysis.analyze(original.copy(tracks = original.tracks!!.copy(speed = emptyList())))
        assertNull(analysis.movingSeconds)
        assertTrue(analysis.bins.all { it.speedKmh == null })
    }

    @Test fun reportWindowUsesCalendarDaysAcrossDstAndAllMeansAllCloudHistory() {
        val stockholm = ZoneId.of("Europe/Stockholm")
        val window = ZeppReportWindow.forPeriod(ReportPeriod.ONE_WEEK, LocalDate.parse("2026-10-28"), stockholm)
        assertEquals(LocalDate.parse("2026-10-21"), window.selectedStart!!.atZone(stockholm).toLocalDate())
        assertEquals(169, Duration.between(window.selectedStart, window.end).toHours())
        assertEquals(LocalDate.parse("2026-10-14"), window.fetchStart!!.atZone(stockholm).toLocalDate())
        val all = ZeppReportWindow.forPeriod(ReportPeriod.ALL, LocalDate.parse("2026-10-28"), stockholm)
        assertNull(all.fetchStart)
        assertNull(all.selectedStart)
    }

    private fun report(vararg analyses: WorkoutAnalysis) = ZeppAnalysis.report(ZeppFetchResult(analyses.toList(), 0),
        currentStart, currentStart.plusSeconds(7 * 86400), zone)
}
