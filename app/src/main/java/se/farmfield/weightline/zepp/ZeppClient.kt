package se.farmfield.weightline.zepp

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.zip.GZIPInputStream

data class ZeppHttpResponse(val status: Int, val json: JSONObject, val location: String? = null)
interface ZeppTransport {
    fun request(url: String, method: String, form: Map<String, String>?, headers: Map<String, String>): ZeppHttpResponse
    fun begin() {}
    fun cancel() {}
}

/** Fixed HTTPS hosts, bounded responses, no redirects and no response/credential logging. */
class ZeppUrlTransport : ZeppTransport {
    @Volatile private var cancelled = false
    @Volatile private var active: HttpURLConnection? = null
    override fun begin() { cancelled = false }
    override fun cancel() { cancelled = true; active?.disconnect() }

    override fun request(url: String, method: String, form: Map<String, String>?, headers: Map<String, String>): ZeppHttpResponse {
        checkCancelled()
        val target = URL(url)
        require(target.protocol == "https" && target.host in setOf("api-user.huami.com", "api-mifit.zepp.com"))
        val connection = target.openConnection() as HttpURLConnection
        active = connection
        try {
            checkCancelled()
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 40_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Accept-Encoding", "gzip")
            headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
            if (form != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.outputStream.use { it.write(encodeForm(form).toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            val body = if (stream == null) "" else {
                val input = if (connection.contentEncoding.equals("gzip", true)) GZIPInputStream(stream) else stream
                input.use {
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        checkCancelled()
                        val read = it.read(buffer)
                        if (read < 0) break
                        if (out.size() + read > 32 * 1024 * 1024) throw ZeppException("Zepp response is too large.")
                        out.write(buffer, 0, read)
                    }
                    out.toString("UTF-8")
                }
            }
            checkCancelled()
            val json = try { JSONObject(body) } catch (_: Exception) {
                if (status != 200) JSONObject() else throw ZeppException("Zepp returned an unreadable response (HTTP $status).")
            }
            return ZeppHttpResponse(status, json, connection.getHeaderField("Location"))
        } catch (error: Exception) {
            checkCancelled()
            if (error is ZeppException || error is CancellationException) throw error
            throw ZeppException("Could not reach Zepp. Check the connection and try again.")
        } finally {
            connection.disconnect()
            if (active === connection) active = null
        }
    }

    private fun checkCancelled() {
        if (cancelled || Thread.currentThread().isInterrupted) throw CancellationException("Zepp request cancelled")
    }
}

internal fun encodeForm(values: Map<String, String>) = values.entries.joinToString("&") {
    URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
}

class ZeppClient(private val transport: ZeppTransport = ZeppUrlTransport()) {
    fun cancel() = transport.cancel()
    private val host = "https://api-mifit.zepp.com"
    private val app = "com.huami.webapp"

    fun login(email: String, password: String, country: String): ZeppSession {
        transport.begin()
        require(email.isNotBlank() && password.isNotEmpty() && country.matches(Regex("[A-Z]{2}")))
        val webHeaders = mapOf("app_name" to app, "appname" to app, "appplatform" to "web",
            "Origin" to "https://user.zepp.com", "Referer" to "https://user.zepp.com/", "User-Agent" to "Mozilla/5.0")
        val encodedEmail = URLEncoder.encode(email.trim(), "UTF-8").replace("+", "%20")
        val registration = transport.request("https://api-user.huami.com/registrations/$encodedEmail/tokens", "POST", mapOf(
            "client_id" to "HuaMi", "country_code" to country, "json_response" to "true", "name" to email.trim(),
            "password" to password, "redirect_uri" to "https://s3-us-west-2.amazonaws.com/hm-registration/successsignin.html",
            "state" to "REDIRECTION", "token" to "access"), webHeaders)
        val code = registration.location?.let { location ->
            try {
                URL(location).query?.split('&')?.map { it.split('=', limit = 2) }
                    ?.firstOrNull { it[0] == "access" && it.size == 2 }
                    ?.get(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") }
            } catch (_: Exception) { null }
        } ?: registration.json.optString("access").ifBlank { registration.json.optString("code") }
        if (registration.status !in 200..399 || code.isBlank() || code.toLongOrNull() != null) throw ZeppException("Zepp sign-in failed. Check your email, password and account country.")
        val login = transport.request("$host/v2/client/login", "POST", mapOf(
            "allow_registration" to "false", "app_name" to app, "app_version" to "1.0.0", "code" to code,
            "country_code" to country, "device_id" to "web_${UUID.randomUUID()}", "device_model" to "web",
            "dn" to "api-mifit.zepp.com,api-user.zepp.com,api-watch.zepp.com,auth.zepp.com",
            "grant_type" to "access_token", "source" to app, "third_name" to "huami"), webHeaders)
        val info = login.json.optJSONObject("token_info")
        val loginToken = info?.optString("login_token").orEmpty()
        val uid = info?.optString("user_id").orEmpty()
        if (login.status != 200 || loginToken.isBlank() || uid.isBlank()) throw ZeppException("Zepp did not issue a web session.")
        val query = encodeForm(mapOf("app_name" to app, "dn" to "api-mifit.zepp.com,api-user.zepp.com,auth.zepp.com", "login_token" to loginToken))
        val response = transport.request("$host/v1/client/app_tokens?$query", "GET", null, webHeaders)
        val token = response.json.optJSONObject("token_info")?.optString("app_token").orEmpty()
        if (response.status != 200 || token.isBlank()) throw ZeppException("Zepp did not issue a data-access session.")
        return ZeppSession(token, uid, country)
    }

    /** Date bounds are start-inclusive/end-exclusive. All pages are read until the bound is reached. */
    fun fetch(session: ZeppSession, start: Instant?, end: Instant, progress: (String) -> Unit = {}): ZeppFetchResult {
        transport.begin()
        val selected = linkedMapOf<String, ZeppWorkout>()
        val seenCursors = mutableSetOf<String>()
        var cursor: String? = null
        var exhausted = false
        progress("Finding Zepp workouts in the report period…")
        for (pageNumber in 0 until 1_000) {
            checkInterrupted()
            val params = mutableMapOf("source" to "run.mi.com", "userid" to session.userId, "count" to "100")
            cursor?.let { params["trackid"] = it }
            val page = ZeppDecoder.history(get(session, "/v1/sport/run/history.json", params))
            for (workout in page.workouts) {
                if ((start == null || workout.start >= start) && workout.start < end &&
                    !workout.start.plusMillis((workout.durationSeconds * 1000).toLong()).isAfter(end)) selected[workout.id] = workout
            }
            if (selected.size > 1_000) throw ZeppException("This period contains over 1,000 workouts. Choose a shorter report period.")
            if (page.next == null || page.workouts.isEmpty() || (start != null && page.workouts.all { it.start < start })) {
                exhausted = true
                break
            }
            if (!seenCursors.add(page.next)) throw ZeppException("Zepp repeated its history cursor. The report was stopped to avoid incomplete results.")
            cursor = page.next
        }
        if (!exhausted) throw ZeppException("Zepp history exceeded the paging limit. Choose a shorter report period.")
        var failed = 0
        val result = selected.values.sortedBy { it.start }.mapIndexed { index, workout ->
            checkInterrupted()
            progress("Reading Zepp workout ${index + 1} of ${selected.size}…")
            val tracks = try {
                ZeppDecoder.tracks(get(session, "/v1/sport/run/detail.json",
                    mapOf("trackid" to workout.id, "source" to workout.source, "userid" to session.userId)), workout.durationSeconds)
            } catch (error: ZeppException) {
                if (error.reconnect) throw error
                failed++
                null
            }
            ZeppAnalysis.analyze(ZeppRecordedWorkout(workout, tracks))
        }
        return ZeppFetchResult(result, failed)
    }

    /** Raw band data for sleep and daily heart-rate enrichment. */
    fun bandData(session: ZeppSession, from: java.time.LocalDate, to: java.time.LocalDate): JSONObject =
        get(session, "/v1/data/band_data.json", mapOf(
            "query_type" to "detail",
            "device_type" to "android_phone",
            "userid" to session.userId,
            "from_date" to from.toString(),
            "to_date" to to.toString(),
        ))

    private fun get(session: ZeppSession, path: String, params: Map<String, String>): JSONObject {
        val headers = mapOf("apptoken" to session.token, "country" to session.country, "appplatform" to "android_phone",
            "timezone" to ZoneId.systemDefault().id, "channel" to "a100900101016", "vb" to "202509151347",
            "cv" to "151689_9.12.5", "appname" to "com.huami.midong", "v" to "2.0", "vn" to "9.12.5",
            "lang" to "en_US", "User-Agent" to "Zepp/9.12.5 (Pixel 4; Android 12; Density/2.75)",
            "hm-privacy-diagnostics" to "false", "hm-privacy-ceip" to "false")
        for (attempt in 0..2) {
            checkInterrupted()
            val response = transport.request(host + path + "?" + encodeForm(params), "GET", null, headers + ("x-request-id" to UUID.randomUUID().toString()))
            if (response.status in setOf(401, 403)) throw ZeppException("Your Zepp session expired. Reconnect Zepp in Settings.", true)
            if ((response.status == 429 || response.status >= 500) && attempt < 2) {
                try { Thread.sleep(1000L shl attempt) } catch (_: InterruptedException) { throw CancellationException() }
                continue
            }
            if (response.status != 200) throw ZeppException("Zepp request failed (HTTP ${response.status}).")
            ZeppDecoder.checkResponse(response.json)
            return response.json
        }
        throw ZeppException("Zepp is temporarily unavailable.")
    }

    private fun checkInterrupted() { if (Thread.currentThread().isInterrupted) throw CancellationException() }
}
