package se.farmfield.weightline.zepp

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64

/** One main nightly sleep record from Zepp band data. Naps and partial captures are ignored. */
data class ZeppSleepNight(
    val wakeDate: LocalDate,
    val start: Instant,
    val end: Instant,
    val asleepMin: Int,
    val sessionMin: Int,
    val deepMin: Int?,
    val lightMin: Int?,
    val remMin: Int?,
    val awakeMin: Int?,
    val source: String,
)

/** Parse result distinguishing malformed responses from genuine empty sleeps/naps. */
data class ZeppSleepParseResult(
    val nights: List<ZeppSleepNight>,
    val malformedRecords: Int = 0,
    val missingDataArray: Boolean = false,
    val skippedShortNights: Int = 0,
    val skippedIncompleteNights: Int = 0,
)

/** A Zepp night replaces only a missing or clearly partial workbook or Health Connect sleep record. */
fun ZeppSleepNight.shouldReplaceWorkbookSleep(recordedAsleepMin: Double?): Boolean =
    recordedAsleepMin == null || recordedAsleepMin < 180

object ZeppSleep {
    /**
     * Zepp band data carries one base64 JSON summary per date. The summary's slp object has the
     * session bounds (st/ed), deep (dp), light (lt), awake (wk) and optional REM stages.
     * Malformed records are counted separately from genuine empty results, naps/short captures
     * and sessions without awake time.
     */
    fun parse(root: JSONObject, zone: ZoneId): List<ZeppSleepNight> = parseDetailed(root, zone).nights

    fun parseDetailed(root: JSONObject, zone: ZoneId): ZeppSleepParseResult {
        val data = root.optJSONArray("data")
            ?: return ZeppSleepParseResult(emptyList(), missingDataArray = true)
        val nights = mutableListOf<ZeppSleepNight>()
        var malformed = 0
        var skippedShort = 0
        var skippedIncomplete = 0
        for (index in 0 until data.length()) {
            val item = data.optJSONObject(index)
            if (item == null) {
                malformed++
                continue
            }
            val summary = item.optString("summary")
            if (summary.isBlank()) continue
            val decoded = try {
                JSONObject(String(Base64.getDecoder().decode(summary), Charsets.UTF_8))
            } catch (_: Exception) {
                malformed++
                continue
            }
            val sleep = decoded.optJSONObject("slp")
            if (sleep == null) {
                malformed++
                continue
            }
            val start = sleep.optLong("st")
            val end = sleep.optLong("ed")
            if (start <= 0 || end <= start) {
                malformed++
                continue
            }
            val sessionMin = ((end - start) / 60).toInt()
            // Without recorded awake time the session is incomplete, not a sleep of unknown duration.
            val awakeMin = sleep.optInt("wk", -1)
            if (awakeMin < 0) {
                skippedIncomplete++
                continue
            }
            val asleepMin = (sessionMin - awakeMin).coerceAtLeast(0)
            if (asleepMin < 180) {
                skippedShort++
                continue
            }
            val deepMin = sleep.optInt("dp", -1).takeIf { it >= 0 }
            val lightMin = sleep.optInt("lt", -1).takeIf { it >= 0 }
            val remMin = if (deepMin != null && lightMin != null) {
                (asleepMin - deepMin - lightMin).coerceAtLeast(0)
            } else {
                null
            }
            val wakeDate: LocalDate? = runCatching {
                Instant.ofEpochSecond(end).atZone(zone).toLocalDate()
            }.getOrElse {
                runCatching { LocalDate.parse(item.optString("date_time")) }.getOrNull()
            }
            if (wakeDate == null) {
                malformed++
                continue
            }
            nights += ZeppSleepNight(
                wakeDate = wakeDate,
                start = Instant.ofEpochSecond(start),
                end = Instant.ofEpochSecond(end),
                asleepMin = asleepMin,
                sessionMin = sessionMin,
                deepMin = deepMin,
                lightMin = lightMin,
                remMin = remMin,
                awakeMin = awakeMin,
                source = sleep.optString("sleepSource"),
            )
        }
        return ZeppSleepParseResult(
            nights = nights.distinctBy { it.wakeDate }.sortedBy { it.wakeDate },
            malformedRecords = malformed,
            missingDataArray = false,
            skippedShortNights = skippedShort,
            skippedIncompleteNights = skippedIncomplete,
        )
    }
}
