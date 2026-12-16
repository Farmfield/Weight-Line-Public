package se.farmfield.weightline.zepp

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Preserve independent sample clocks and gaps. GPS coordinates never enter the report model. */
object ZeppDecoder {
    private val sentinels = setOf(-2_000_000.0, -20_000.0, -274.0)

    fun checkResponse(json: JSONObject) {
        if (json.has("code") && !json.isNull("code")) {
            val code = json.optString("code")
            if (code != "1") {
                throw ZeppException("Zepp rejected the data request. Reconnect Zepp if this persists.", reconnect = true)
            }
        }
    }

    fun history(json: JSONObject): ZeppHistoryPage {
        checkResponse(json)
        val data = json.opt("data") ?: json
        val summary = (data as? JSONObject)?.opt("summary")
        val parsed = if (summary is String) {
            try {
                if (summary.trimStart().startsWith("[")) JSONArray(summary) else JSONObject(summary)
            } catch (_: Exception) { throw ZeppException("Zepp workout history contains an unreadable summary.") }
        } else summary
        val rows = when {
            data is JSONArray -> data
            parsed is JSONArray -> parsed
            parsed is JSONObject -> parsed.optJSONArray("data") ?: parsed.optJSONArray("items")
            data is JSONObject -> data.optJSONArray("items") ?: data.optJSONArray("records")
            else -> null
        } ?: throw ZeppException("Zepp returned an unfamiliar workout-history format.")
        val workouts = (0 until rows.length()).map { index ->
            val row = rows.optJSONObject(index) ?: throw ZeppException("Invalid workout history entry.")
            val id = row.optString("trackid")
            val epoch = number(row, "start_time") ?: id.toDoubleOrNull()
            if (id.isBlank() || epoch == null || epoch !in 946684800.0..4102444800.0) {
                throw ZeppException("A Zepp workout has an invalid start time.")
            }
            val elapsed = number(row, "end_time")?.minus(epoch)
            val duration = (elapsed?.takeIf { it > 0 } ?: number(row, "run_time"))?.takeIf { it > 0 && it <= 7 * 86400 }
                ?: throw ZeppException("A Zepp workout has no valid duration.")
            ZeppWorkout(id, row.optString("source").ifBlank { "run.mi.com" }, Instant.ofEpochSecond(epoch.toLong()),
                row.optInt("type", -1), duration,
                number(row, "dis")?.takeIf { it >= 0 },
                number(row, "avg_heart_rate")?.takeIf { it in 20.0..260.0 },
                number(row, "max_heart_rate")?.takeIf { it in 20.0..260.0 },
                number(row, "altitude_ascend")?.takeIf { it >= 0 },
                number(row, "calorie")?.takeIf { it >= 0 })
        }
        val next = (data as? JSONObject)?.opt("next")?.toString()
            ?.takeUnless { it in setOf("", "null", "0", "-1") }
        return ZeppHistoryPage(workouts, next)
    }

    fun tracks(json: JSONObject, durationSeconds: Double): ZeppTracks {
        checkResponse(json)
        val data = json.optJSONObject("data") ?: json
        val issues = mutableListOf<String>()
        fun channel(name: String, decode: () -> List<SensorValue>): List<SensorValue> = try {
            decode().filter { it.seconds >= 0 && it.seconds <= durationSeconds }
        } catch (_: Exception) {
            issues += "$name unavailable: malformed sensor track"
            emptyList()
        }
        val heart = channel("Heart rate") { pairs(data.optString("heart_rate"), true, 1.0, 20.0..260.0) }
        val speed = channel("Speed") { pairs(data.optString("speed"), false, 1.0, 0.0..100.0) }
        // Verified against the live Balance 2 walk: 293000 encoded units ~= 2930 metres.
        val distance = channel("Distance") { pairs(data.optString("currentDistance"), false, 0.01, 0.0..10_000_000.0) }
        val cadence = channel("Cadence") {
            val rows = samples(data.optString("gait"))
            var elapsed = 0.0
            rows.map { row ->
                val parts = row.split(',')
                require(parts.size >= 4)
                val delta = parts[0].ifEmpty { "1" }.toDouble()
                require(delta.isFinite() && delta >= 0)
                elapsed += delta
                SensorValue(elapsed, parts[3].toDoubleOrNull()?.takeIf { it in 0.0..400.0 })
            }
        }
        val altitude = channel("Elevation") {
            val times = samples(data.optString("time"))
            val values = samples(data.optString("altitude"))
            if (values.isEmpty()) emptyList() else {
                require(values.size == times.size)
                var elapsed = 0.0
                values.indices.map { index ->
                    val delta = times[index].toDouble()
                    require(delta.isFinite() && delta >= 0)
                    elapsed += delta
                    val raw = values[index].toDoubleOrNull()
                    SensorValue(elapsed, raw?.takeUnless { it in sentinels }?.div(100.0)?.takeIf { it in -500.0..9000.0 })
                }
            }
        }
        return ZeppTracks(heart, speed, distance, altitude, cadence, issues)
    }

    internal fun pairs(raw: String, deltaValues: Boolean, scale: Double, range: ClosedFloatingPointRange<Double>): List<SensorValue> {
        var elapsed = 0.0
        var accumulated: Double? = 0.0
        return samples(raw).map { row ->
            val parts = row.split(',')
            require(parts.size == 2)
            val delta = parts[0].ifEmpty { "1" }.toDouble()
            require(delta.isFinite() && delta >= 0)
            elapsed += delta
            val encoded = parts[1].toDoubleOrNull()
            val value = if (encoded == null || !encoded.isFinite() || encoded in sentinels) {
                // A missing delta destroys the absolute HR baseline; never invent later values.
                if (deltaValues) accumulated = null
                null
            } else {
                accumulated = if (deltaValues) accumulated?.plus(encoded) else encoded
                accumulated?.times(scale)?.takeIf { it in range }
            }
            SensorValue(elapsed, value)
        }
    }

    private fun samples(raw: String): List<String> = raw.split(';').filter { it.isNotBlank() }
    private fun number(json: JSONObject, key: String): Double? = json.optString(key).toDoubleOrNull()
        ?.takeIf { it.isFinite() && it !in sentinels }
}
