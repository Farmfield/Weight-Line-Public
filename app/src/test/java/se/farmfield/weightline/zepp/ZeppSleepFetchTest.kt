package se.farmfield.weightline.zepp

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.util.Base64
import java.util.concurrent.CancellationException

class ZeppSleepFetchTest {
    private val zone = ZoneId.of("Europe/Stockholm")

    private fun responseWithOneNight(): JSONObject {
        val sleep = JSONObject()
            .put("st", 1797039180)
            .put("ed", 1797064860)
            .put("dp", 92)
            .put("lt", 216)
            .put("wk", 3)
            .put("sleepSource", 9568513)
        val summary = Base64.getEncoder().encodeToString(
            JSONObject().put("slp", sleep).toString().toByteArray(Charsets.UTF_8)
        )
        return JSONObject().put(
            "data",
            org.json.JSONArray().put(JSONObject().put("date_time", "2026-12-12").put("summary", summary)),
        )
    }

    @Test
    fun successfulResponseWithNightsHasNoCoverageWarning() {
        val result = ZeppSleepFetch.fromResponse(responseWithOneNight(), zone)
        assertEquals(ZeppSleepOutcome.SUCCESS, result.outcome)
        assertEquals(1, result.nights.size)
        assertNull(result.warning)
        assertNull(ZeppSleepFetch.coverageLine(result))
    }

    @Test
    fun successfulResponseWithoutNightsIsDistinctFromFailure() {
        val result = ZeppSleepFetch.fromResponse(JSONObject().put("data", org.json.JSONArray()), zone)
        assertEquals(ZeppSleepOutcome.EMPTY, result.outcome)
        assertTrue(result.nights.isEmpty())
        assertNull(result.warning)
        assertTrue(ZeppSleepFetch.coverageLine(result)!!.contains("no nightly sleep records"))
    }

    @Test
    fun missingDataArrayAndMalformedRecordsAreParseFailures() {
        val missing = ZeppSleepFetch.fromResponse(JSONObject(), zone)
        assertEquals(ZeppSleepOutcome.PARSE_FAILURE, missing.outcome)
        assertTrue(missing.warning!!.contains("no data array"))
        assertTrue(ZeppSleepFetch.coverageLine(missing)!!.contains("ZEPP SLEEP COVERAGE WARNING"))

        val undecodable = JSONObject().put(
            "data",
            org.json.JSONArray()
                .put(JSONObject().put("summary", "not-base64"))
                .put(
                    JSONObject().put(
                        "summary",
                        Base64.getEncoder().encodeToString("{\"not_sleep\":true}".toByteArray(Charsets.UTF_8)),
                    )
                ),
        )
        val malformed = ZeppSleepFetch.fromResponse(undecodable, zone)
        assertEquals(ZeppSleepOutcome.PARSE_FAILURE, malformed.outcome)
        assertTrue(malformed.nights.isEmpty())
        assertTrue(malformed.warning!!.contains("2 malformed sleep record"))
        assertTrue(ZeppSleepFetch.coverageLine(malformed)!!.contains("ZEPP SLEEP COVERAGE WARNING"))
    }

    @Test
    fun malformedRecordsAlongsideValidNightsKeepCoverageWarning() {
        val validData = responseWithOneNight().getJSONArray("data").getJSONObject(0)
        val mixed = JSONObject().put(
            "data",
            org.json.JSONArray()
                .put(validData)
                .put(JSONObject().put("summary", "%%%not-base64%%%")),
        )
        val result = ZeppSleepFetch.fromResponse(mixed, zone)
        assertEquals(ZeppSleepOutcome.SUCCESS, result.outcome)
        assertEquals(1, result.nights.size)
        assertTrue(result.warning!!.contains("1 malformed sleep record"))
        assertTrue(ZeppSleepFetch.coverageLine(result)!!.contains("may be incomplete"))
    }

    @Test
    fun authenticationFailureReportsReconnectWarning() {
        val result = ZeppSleepFetch.failure(ZeppException("Your Zepp session expired.", reconnect = true))
        assertEquals(ZeppSleepOutcome.AUTH_FAILURE, result.outcome)
        assertTrue(result.warning!!.contains("session expired"))
        assertTrue(ZeppSleepFetch.coverageLine(result)!!.contains("ZEPP SLEEP COVERAGE WARNING"))
    }

    @Test
    fun networkAndParseFailuresAreReportedExplicitly() {
        val network = ZeppSleepFetch.failure(ZeppException("Could not reach Zepp."))
        assertEquals(ZeppSleepOutcome.NETWORK_FAILURE, network.outcome)
        assertTrue(network.warning!!.contains("Could not reach Zepp"))

        val parse = ZeppSleepFetch.failure(JSONException("bad json"))
        assertEquals(ZeppSleepOutcome.PARSE_FAILURE, parse.outcome)
        assertTrue(parse.warning!!.contains("could not be parsed"))

        val generic = ZeppSleepFetch.failure(RuntimeException("socket closed"))
        assertEquals(ZeppSleepOutcome.NETWORK_FAILURE, generic.outcome)
        assertTrue(generic.warning!!.contains("request failed"))
    }

    @Test
    fun cancellationIsNotTurnedIntoACoverageWarning() {
        val error = assertThrows(CancellationException::class.java) {
            ZeppSleepFetch.failure(CancellationException("cancelled"))
        }
        assertEquals("cancelled", error.message)
    }
}
