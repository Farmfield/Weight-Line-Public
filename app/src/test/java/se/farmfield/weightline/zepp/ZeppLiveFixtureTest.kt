package se.farmfield.weightline.zepp

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/** Optional local validation. Private health/GPS fixtures must never enter source control. */
class ZeppLiveFixtureTest {
    @Test fun nativeDecoderAndAnalysisAcceptVerifiedCloudResponse() {
        val directory = System.getenv("ZEPP_FIXTURE_DIR")
        assumeTrue("Set ZEPP_FIXTURE_DIR to the local proof fixture directory", !directory.isNullOrBlank())
        fun read(name: String) = JSONObject(GZIPInputStream(File(directory, name).inputStream())
            .bufferedReader().use { it.readText() })
        val page = ZeppDecoder.history(read("history.json.gz"))
        assertEquals(31, page.workouts.size)
        val summary = read("selected_summary.json.gz")
        val workout = page.workouts.single { it.id == summary.getString("trackid") }
        val tracks = ZeppDecoder.tracks(read("detail.json.gz"), workout.durationSeconds)
        assertTrue(tracks.heartRate.size > 1700)
        assertEquals(2930.77, tracks.distance.last().value!!, 0.1)
        assertEquals(6.06, tracks.altitude.first().value!!, 0.001)
        assertTrue(tracks.issues.isEmpty())
        val analysis = ZeppAnalysis.analyze(ZeppRecordedWorkout(workout, tracks))
        assertTrue(analysis.hrCoverage > 0.95)
        assertTrue(analysis.bins.size > 25)
        assertTrue(analysis.bins.any { it.grade != null })
        assertNull(analysis.record.tracks)
    }
}
