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

/** A Zepp night replaces only a missing or clearly partial workbook or Health Connect sleep record. */
fun ZeppSleepNight.shouldReplaceWorkbookSleep(recordedAsleepMin: Double?): Boolean =
    recordedAsleepMin == null || recordedAsleepMin < 180

object ZeppSleep {
    /**
     * Zepp band data carries one base64 JSON summary per date. The summary's slp object has the
     * session bounds (st/ed), deep (dp), light (lt), awake (wk) and optional REM stages.
     */
    fun parse(root: JSONObject, zone: ZoneId): List<ZeppSleepNight> {
        val data = root.optJSONArray("data") ?: return emptyList()
        val nights = mutableListOf<ZeppSleepNight>()
        for (index in 0 until data.length()) {
            val item = data.optJSONObject(index) ?: continue
            val summary = item.optString("summary")
            if (summary.isBlank()) continue
            val decoded = runCatching {
                JSONObject(String(Base64.getDecoder().decode(summary), Charsets.UTF_8))
            }.getOrNull() ?: continue
            val sleep = decoded.optJSONObject("slp") ?: continue
            val start = sleep.optLong("st")
            val end = sleep.optLong("ed")
            if (start <= 0 || end <= start) continue
            val sessionMin = ((end - start) / 60).toInt()
            // Without recorded awake time the session length cannot be treated as asleep time.
            val awakeMin = sleep.optInt("wk", -1).takeIf { it >= 0 } ?: continue
            val asleepMin = (sessionMin - awakeMin).coerceAtLeast(0)
            if (asleepMin < 180) continue
            val deepMin = sleep.optInt("dp", -1).takeIf { it >= 0 }
            val lightMin = sleep.optInt("lt", -1).takeIf { it >= 0 }
            val remMin = if (deepMin != null && lightMin != null) {
                (asleepMin - deepMin - lightMin).coerceAtLeast(0)
            } else {
                null
            }
            val wakeDate = runCatching {
                Instant.ofEpochSecond(end).atZone(zone).toLocalDate()
            }.getOrElse {
                runCatching { LocalDate.parse(item.optString("date_time")) }.getOrNull()
            } ?: continue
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
        return nights.distinctBy { it.wakeDate }.sortedBy { it.wakeDate }
    }
}
