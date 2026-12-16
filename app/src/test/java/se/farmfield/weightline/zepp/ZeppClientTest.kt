package se.farmfield.weightline.zepp

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.URLDecoder
import java.time.Instant
import java.util.concurrent.CancellationException

class ZeppClientTest {
    private val session = ZeppSession("test-token", "test-user", "SE")
    private val epoch = 1_797_107_471L
    private data class Request(val url: String, val method: String, val form: Map<String, String>?, val headers: Map<String, String>)
    private class Fake(private val reply: (Request) -> ZeppHttpResponse) : ZeppTransport {
        val requests = mutableListOf<Request>()
        var cancelled = false
        override fun request(url: String, method: String, form: Map<String, String>?, headers: Map<String, String>): ZeppHttpResponse {
            if (cancelled) throw CancellationException()
            val request = Request(url, method, form, headers)
            requests += request
            return reply(request)
        }
        override fun cancel() { cancelled = true }
    }
    private fun ok(json: JSONObject) = ZeppHttpResponse(200, json)

    @Test fun loginUsesThreeStepsAndSessionHasNoPassword() {
        val transport = Fake { request -> when {
            request.url.contains("registrations") -> ZeppHttpResponse(302, JSONObject(), "https://example.com/?access=test-access")
            request.url.contains("/login") -> ok(JSONObject().put("token_info", JSONObject().put("login_token", "test-login").put("user_id", "test-user")))
            else -> ok(JSONObject().put("token_info", JSONObject().put("app_token", "test-token")))
        } }
        val result = ZeppClient(transport).login("test+user@example.com", "test-password", "SE")
        assertEquals(session, result)
        assertEquals(3, transport.requests.size)
        assertTrue(transport.requests.first().url.contains("test%2Buser%40example.com"))
        assertEquals("test-password", transport.requests.first().form?.get("password"))
        assertTrue(transport.requests.drop(1).all { it.form?.containsKey("password") != true })
        assertFalse(result.toString().contains(result.token))
    }

    @Test fun pagingFiltersBothBoundsDeduplicatesAndUsesActualDeviceSource() {
        var page = 0
        val transport = Fake { request -> if (request.url.contains("history")) {
            page++
            ok(if (page == 1) history(historyRow(epoch + 86400), historyRow(epoch), next = "older")
                else history(historyRow(epoch), historyRow(epoch - 86400)))
        } else ok(JSONObject().put("code", 1).put("data", JSONObject().put("heart_rate", "1,120;1,0"))) }
        val fetched = ZeppClient(transport).fetch(session, Instant.ofEpochSecond(epoch), Instant.ofEpochSecond(epoch + 86400))
        assertEquals(1, fetched.workouts.size)
        assertEquals(2, page)
        assertNull(fetched.workouts.single().record.tracks) // raw tracks released after analysis
        val detail = transport.requests.single { it.url.contains("detail") }
        assertTrue(URLDecoder.decode(detail.url, "UTF-8").contains("source=run.9572611.huami.com"))
        assertEquals("test-token", detail.headers["apptoken"])
        assertTrue(transport.requests[1].url.contains("trackid=older"))
    }

    @Test fun crossingMidnightWorkoutIsNotIncludedInCompletedPeriod() {
        val transport = Fake { ok(history(historyRow(epoch).put("run_time", 1000))) }
        assertTrue(ZeppClient(transport).fetch(session, null, Instant.ofEpochSecond(epoch + 500)).workouts.isEmpty())
    }

    @Test fun repeatedCursorFailsInsteadOfSilentlyTruncatingHistory() {
        val transport = Fake { ok(history(historyRow(epoch), next = "same")) }
        assertThrows(ZeppException::class.java) { ZeppClient(transport).fetch(session, null, Instant.ofEpochSecond(epoch + 86400)) }
        assertEquals(2, transport.requests.size)
    }

    @Test fun missingDetailsAreCountedAndSummaryIsRetained() {
        val transport = Fake { request -> if (request.url.contains("history")) ok(history(historyRow(epoch)))
            else ZeppHttpResponse(404, JSONObject()) }
        val fetched = ZeppClient(transport).fetch(session, null, Instant.ofEpochSecond(epoch + 86400))
        assertEquals(1, fetched.failedDetails)
        assertFalse(fetched.workouts.single().detailsAvailable)
        assertEquals(1000.0, fetched.workouts.single().record.workout.distanceMeters!!, 0.001)
    }

    @Test fun expiredSessionStopsWholeFetch() {
        val transport = Fake { ZeppHttpResponse(401, JSONObject()) }
        val error = assertThrows(ZeppException::class.java) { ZeppClient(transport).fetch(session, null, Instant.now()) }
        assertTrue(error.reconnect)
    }

    @Test fun cancellationIsNeverSwallowedAsMissingDetails() {
        lateinit var client: ZeppClient
        val transport = Fake { request -> if (request.url.contains("history")) ok(history(historyRow(epoch))) else throw CancellationException() }
        client = ZeppClient(transport)
        assertThrows(CancellationException::class.java) { client.fetch(session, null, Instant.ofEpochSecond(epoch + 86400)) }
        client.cancel()
        assertTrue(transport.cancelled)
    }

    @Test fun rejectedLoginDoesNotContinue() {
        val transport = Fake { ZeppHttpResponse(200, JSONObject().put("code", 0)) }
        assertThrows(ZeppException::class.java) { ZeppClient(transport).login("a@b.c", "test", "SE") }
        assertEquals(1, transport.requests.size)
    }
}
