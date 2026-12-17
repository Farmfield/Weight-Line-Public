package se.farmfield.weightline.zepp

import org.json.JSONException
import org.json.JSONObject
import java.time.ZoneId
import java.util.concurrent.CancellationException

enum class ZeppSleepOutcome { SUCCESS, EMPTY, AUTH_FAILURE, NETWORK_FAILURE, PARSE_FAILURE }

/** Explicit sleep-fetch outcome so failures are reported as coverage warnings, not missing data. */
data class ZeppSleepFetchResult(
    val nights: List<ZeppSleepNight>,
    val outcome: ZeppSleepOutcome,
    val warning: String? = null,
)

object ZeppSleepFetch {
    fun fromResponse(response: JSONObject, zone: ZoneId): ZeppSleepFetchResult {
        return try {
            val parsed = ZeppSleep.parseDetailed(response, zone)
            if (parsed.missingDataArray) {
                return ZeppSleepFetchResult(
                    nights = emptyList(),
                    outcome = ZeppSleepOutcome.PARSE_FAILURE,
                    warning = "Zepp sleep response had no data array; the response may be malformed or use an incompatible interface.",
                )
            }
            val malformedWarning = parsed.malformedRecords.takeIf { it > 0 }?.let { count ->
                if (parsed.nights.isEmpty()) {
                    "Zepp sleep response contained $count malformed sleep record(s); no valid nightly sleep could be parsed."
                } else {
                    "Zepp sleep response contained $count malformed sleep record(s); parsed nightly sleep may be incomplete."
                }
            }
            when {
                parsed.nights.isEmpty() && parsed.malformedRecords > 0 -> ZeppSleepFetchResult(
                    nights = emptyList(),
                    outcome = ZeppSleepOutcome.PARSE_FAILURE,
                    warning = malformedWarning,
                )
                parsed.nights.isEmpty() -> ZeppSleepFetchResult(emptyList(), ZeppSleepOutcome.EMPTY, null)
                else -> ZeppSleepFetchResult(parsed.nights, ZeppSleepOutcome.SUCCESS, malformedWarning)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            parseFailure()
        }
    }

    fun parseFailure(): ZeppSleepFetchResult = ZeppSleepFetchResult(
        nights = emptyList(),
        outcome = ZeppSleepOutcome.PARSE_FAILURE,
        warning = "Zepp sleep data could not be parsed; nightly sleep from Zepp is unavailable.",
    )

    fun failure(error: Exception): ZeppSleepFetchResult {
        if (error is CancellationException) throw error
        return when {
            error is ZeppException && error.reconnect -> ZeppSleepFetchResult(
                nights = emptyList(),
                outcome = ZeppSleepOutcome.AUTH_FAILURE,
                warning = "Zepp session expired while reading sleep; reconnect Zepp in Settings. Nightly sleep from Zepp is unavailable.",
            )
            error is ZeppException -> ZeppSleepFetchResult(
                nights = emptyList(),
                outcome = ZeppSleepOutcome.NETWORK_FAILURE,
                warning = "Zepp sleep request failed (${error.message ?: "network or service error"}); nightly sleep from Zepp is unavailable.",
            )
            error is JSONException -> parseFailure()
            else -> ZeppSleepFetchResult(
                nights = emptyList(),
                outcome = ZeppSleepOutcome.NETWORK_FAILURE,
                warning = "Zepp sleep request failed; nightly sleep from Zepp is unavailable.",
            )
        }
    }

    /** Coverage line appended to the prepared report when a fetch failed, was partial or returned no nights. */
    fun coverageLine(result: ZeppSleepFetchResult): String? = when {
        !result.warning.isNullOrBlank() -> "ZEPP SLEEP COVERAGE WARNING: ${result.warning}"
        result.outcome == ZeppSleepOutcome.SUCCESS -> null
        result.outcome == ZeppSleepOutcome.EMPTY ->
            "ZEPP SLEEP COVERAGE: Zepp returned no nightly sleep records for the requested range."
        else -> "ZEPP SLEEP COVERAGE WARNING: ${result.warning ?: "Zepp sleep data is unavailable."}"
    }
}
