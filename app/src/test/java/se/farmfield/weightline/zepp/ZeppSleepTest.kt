package se.farmfield.weightline.zepp

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64

class ZeppSleepTest {
    private fun summary(st: Long, ed: Long, deep: Int, light: Int, awake: Int): String {
        val sleep = JSONObject()
            .put("st", st)
            .put("ed", ed)
            .put("dp", deep)
            .put("lt", light)
            .put("wk", awake)
            .put("sleepSource", 9568513)
        return Base64.getEncoder().encodeToString(
            JSONObject().put("slp", sleep).toString().toByteArray(Charsets.UTF_8)
        )
    }

    @Test
    fun parsesMainNightAndIgnoresShortPartialRecords() {
        val data = JSONArray()
            .put(JSONObject().put("date_time", "2026-12-12").put("summary", summary(1797039180, 1797064860, 92, 216, 3)))
            .put(JSONObject().put("date_time", "2026-12-12").put("summary", summary(1797039180, 1797039180 + 139 * 60, 0, 68, 46)))
        val nights = ZeppSleep.parse(JSONObject().put("data", data), ZoneId.of("Europe/Stockholm"))

        assertEquals(1, nights.size)
        val night = nights.single()
        assertEquals(LocalDate.parse("2026-12-12"), night.wakeDate)
        assertEquals(428, night.sessionMin)
        assertEquals(425, night.asleepMin)
        assertEquals(92, night.deepMin ?: 0)
        assertEquals(216, night.lightMin ?: 0)
        assertEquals(117, night.remMin ?: 0)
        assertEquals(3, night.awakeMin ?: 0)
        assertTrue(night.asleepMin > 180)
    }

    @Test
    fun missingStageFieldsRemainMissing() {
        val sleep = JSONObject()
            .put("st", 1797039180)
            .put("ed", 1797064860)
            .put("wk", 3)
            .put("sleepSource", 9568513)
        val summary = Base64.getEncoder().encodeToString(
            JSONObject().put("slp", sleep).toString().toByteArray(Charsets.UTF_8)
        )
        val nights = ZeppSleep.parse(
            JSONObject().put("data", JSONArray().put(JSONObject().put("date_time", "2026-12-12").put("summary", summary))),
            ZoneId.of("Europe/Stockholm"),
        )
        val night = nights.single()
        assertEquals(425, night.asleepMin)
        assertNull(night.deepMin)
        assertNull(night.lightMin)
        assertNull(night.remMin)
        assertEquals(3, night.awakeMin)
    }

    @Test
    fun replacesOnlyMissingOrPartialWorkbookNights() {
        val night = ZeppSleepNight(
            wakeDate = LocalDate.parse("2026-12-12"),
            start = Instant.ofEpochSecond(1797039180),
            end = Instant.ofEpochSecond(1797064860),
            asleepMin = 425,
            sessionMin = 428,
            deepMin = 92,
            lightMin = 216,
            remMin = 117,
            awakeMin = 3,
            source = "9568513",
        )
        assertTrue(night.shouldReplaceWorkbookSleep(null))
        assertTrue(night.shouldReplaceWorkbookSleep(93.0))
        assertFalse(night.shouldReplaceWorkbookSleep(420.0))
    }
}
