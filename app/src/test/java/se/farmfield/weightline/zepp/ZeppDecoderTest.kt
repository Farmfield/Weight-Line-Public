package se.farmfield.weightline.zepp

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

internal fun historyRow(epoch: Long, source: String = "run.9572611.huami.com") = JSONObject()
    .put("trackid", epoch.toString()).put("run_time", "600").put("type", 6)
    .put("dis", "1000").put("source", source).put("avg_heart_rate", "130").put("max_heart_rate", "150")

internal fun history(vararg rows: JSONObject, next: String = "-1") = JSONObject().put("code", 1).put("data", JSONObject()
    .put("summary", JSONObject().put("data", JSONArray(rows.toList())).toString()).put("next", next))

class ZeppDecoderTest {
    @Test fun realApiSummaryIsAnEncodedJsonString() {
        val page = ZeppDecoder.history(history(historyRow(1_797_107_471)))
        assertEquals(1, page.workouts.size)
        assertEquals("walking", page.workouts.single().activity)
        assertEquals("run.9572611.huami.com", page.workouts.single().source)
        assertEquals(1000.0, page.workouts.single().distanceMeters!!, 0.001)
        assertNull(page.next)
    }

    @Test fun elapsedDurationIncludesPausesAndUnknownValuesStayMissing() {
        val row = historyRow(1_797_107_471).put("end_time", 1_797_108_371)
            .put("avg_heart_rate", -20000).put("max_heart_rate", "NaN").put("dis", JSONObject.NULL)
        val workout = ZeppDecoder.history(history(row)).workouts.single()
        assertEquals(900.0, workout.durationSeconds, 0.001)
        assertNull(workout.distanceMeters)
        assertNull(workout.averageHeartRate)
        assertNull(workout.maximumHeartRate)
    }

    @Test fun heartRateAndSpeedKeepIndependentClocksWithoutGps() {
        val tracks = ZeppDecoder.tracks(JSONObject().put("data", JSONObject()
            .put("heart_rate", "22,101;,-3;,1;5,2")
            .put("speed", "1,0;1,1.5;1,1.6")), 100.0)
        assertEquals(listOf(22.0, 23.0, 24.0, 29.0), tracks.heartRate.map { it.seconds })
        assertEquals(listOf(101.0, 98.0, 99.0, 101.0), tracks.heartRate.map { it.value })
        assertEquals(listOf(1.0, 2.0, 3.0), tracks.speed.map { it.seconds })
        assertEquals(0.0, tracks.speed.first().value!!, 0.001)
        assertTrue(tracks.altitude.isEmpty())
    }

    @Test fun distanceAndAltitudeAreCentimetresAndWalkingCadenceIsFullSteps() {
        val tracks = ZeppDecoder.tracks(JSONObject().put("data", JSONObject()
            .put("currentDistance", "1,171;1,293077")
            .put("time", "1;1").put("altitude", "0;606")
            .put("gait", "1,1,20,108;1,0,20,0")), 100.0)
        assertEquals(2930.77, tracks.distance.last().value!!, 0.001)
        assertEquals(listOf(0.0, 6.06), tracks.altitude.map { it.value })
        assertEquals(listOf(108.0, 0.0), tracks.cadence.map { it.value })
    }

    @Test fun malformedElevationDoesNotDiscardOtherTracks() {
        val tracks = ZeppDecoder.tracks(JSONObject().put("heart_rate", "1,120;,2")
            .put("time", "1;1").put("altitude", "606"), 100.0)
        assertEquals(2, tracks.heartRate.size)
        assertTrue(tracks.altitude.isEmpty())
        assertTrue(tracks.issues.single().startsWith("Elevation"))
    }

    @Test fun missingDeltaDoesNotFabricateLaterAbsoluteHeartRates() {
        val tracks = ZeppDecoder.tracks(JSONObject().put("heart_rate", "1,120;1,-20000;1,2"), 100.0)
        assertEquals(120.0, tracks.heartRate.first().value!!, 0.001)
        assertNull(tracks.heartRate[1].value)
        assertNull(tracks.heartRate[2].value)
    }

    @Test fun samplesOutsideWorkoutAreExcludedAndSentinelsAreNotElevation() {
        val tracks = ZeppDecoder.tracks(JSONObject().put("heart_rate", "1,120;100,2")
            .put("time", "1;1").put("altitude", "-20000;-2000000"), 60.0)
        assertEquals(1, tracks.heartRate.size)
        assertTrue(tracks.altitude.all { it.value == null })
    }

    @Test fun apiErrorsAreNeverPresentedAsEmptyHistory() {
        assertThrows(ZeppException::class.java) { ZeppDecoder.history(JSONObject().put("code", 0).put("data", JSONObject())) }
        assertThrows(ZeppException::class.java) { ZeppDecoder.history(JSONObject().put("code", 1).put("data", JSONObject())) }
        assertThrows(ZeppException::class.java) { ZeppDecoder.history(history(historyRow(1))) }
    }
}
