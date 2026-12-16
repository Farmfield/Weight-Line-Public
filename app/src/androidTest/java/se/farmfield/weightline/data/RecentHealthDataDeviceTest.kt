package se.farmfield.weightline.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import se.farmfield.weightline.data.db.ActivityEntity
import se.farmfield.weightline.data.db.AppDatabase
import se.farmfield.weightline.data.db.BodyMetricEntity
import se.farmfield.weightline.data.db.NutritionEntity
import se.farmfield.weightline.data.db.WeightEntity
import se.farmfield.weightline.domain.ActivityType
import se.farmfield.weightline.domain.AppSettings
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class RecentHealthDataDeviceTest {
    private lateinit var database: AppDatabase
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("Europe/Stockholm")
    private val today = LocalDate.parse("2026-12-16")

    private fun ms(day: LocalDate, hour: Int = 12): Long =
        day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun boundedLoaderKeepsOldAnchorAndOverlappingActivityAndForecastUsesIt() = runBlocking {
        val oldWeightDay = today.minusDays(60)
        database.weightDao().upsertAll(
            listOf(WeightEntity("old-weight", ms(oldWeightDay), oldWeightDay.toEpochDay(), 102.0, "scale"))
        )
        database.bodyMetricDao().upsertAll(
            listOf(
                BodyMetricEntity("body-old", ms(today.minusDays(60)), today.minusDays(60).toEpochDay(), "BODY_FAT_PCT", 30.0, "scale"),
                BodyMetricEntity("body-recent", ms(today.minusDays(5)), today.minusDays(5).toEpochDay(), "BODY_FAT_PCT", 24.0, "scale"),
            )
        )
        val foods = (1..5).map { offset ->
            val day = today.minusDays(offset.toLong())
            NutritionEntity(
                recordId = "food-$offset",
                timeMs = ms(day),
                dayEpoch = day.toEpochDay(),
                kcal = 1_800.0,
                proteinG = 120.0,
                carbsG = 180.0,
                fatG = 60.0,
                fiberG = 25.0,
                mealName = "Meal $offset",
                mealType = 1,
                source = "test",
            )
        } + NutritionEntity(
            recordId = "food-old",
            timeMs = ms(today.minusDays(60)),
            dayEpoch = today.minusDays(60).toEpochDay(),
            kcal = 1_800.0, proteinG = 120.0, carbsG = 180.0, fatG = 60.0, fiberG = 25.0,
            mealName = "Old meal", mealType = 1, source = "test",
        )
        database.nutritionDao().upsertAll(foods)

        val activeDays = (1..5).map { offset ->
            val day = today.minusDays(offset.toLong())
            ActivityEntity(
                recordId = "active-$offset",
                type = ActivityType.ACTIVE_KCAL.name,
                timeMs = ms(day),
                endTimeMs = ms(day) + 30 * 60_000L,
                dayEpoch = day.toEpochDay(),
                value = 300.0,
                source = "watch",
            )
        }
        val windowStart = today.minusDays(45).atStartOfDay(zone).toInstant().toEpochMilli()
        val boundaryActivity = ActivityEntity(
            recordId = "cross-boundary",
            type = ActivityType.ACTIVE_KCAL.name,
            timeMs = windowStart - 2L * 86_400_000L,
            endTimeMs = windowStart + 2L * 86_400_000L,
            dayEpoch = today.minusDays(47).toEpochDay(),
            value = 100.0,
            source = "watch",
        )
        val tooOldActivity = ActivityEntity(
            recordId = "too-old",
            type = ActivityType.ACTIVE_KCAL.name,
            timeMs = windowStart - 5L * 86_400_000L,
            endTimeMs = windowStart - 2L * 86_400_000L,
            dayEpoch = today.minusDays(50).toEpochDay(),
            value = 100.0,
            source = "watch",
        )
        database.activityDao().upsertAll(activeDays + boundaryActivity + tooOldActivity)

        val recent = RecentHealthDataLoader.load(database, AppSettings(), today, zone, 45L)
        assertNotNull(recent.latestWeight)
        assertEquals(102.0, recent.latestWeight!!.weightKg, 0.001)
        assertEquals(listOf("old-weight"), recent.weights.map { it.recordId })
        assertEquals(listOf("body-recent"), recent.bodies.map { it.recordId })
        assertEquals(5, recent.nutrition.size)
        assertTrue(recent.activity.any { it.recordId == "cross-boundary" })
        assertTrue(recent.activity.none { it.recordId == "too-old" })

        ForecastSnapshotRepository(database).capture(AppSettings(), today, horizonDays = 14)
        val snapshots = database.forecastSnapshotDao().observeAllWithPoints().first()
        val recentDeficit = snapshots.firstOrNull { it.snapshot.method == "RECENT_DEFICIT" }
        assertNotNull(recentDeficit)
        assertEquals(102.0, recentDeficit!!.snapshot.startWeightKg, 0.001)
        assertTrue(recentDeficit.snapshot.coverageLabel.contains("complete days"))
    }
}
