package se.farmfield.weightline.health

import android.content.Context
import android.content.pm.PackageManager
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.ReadRecordsRequestUsingFilters
import android.health.connect.ReadRecordsResponse
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.ActiveCaloriesBurnedRecord
import android.health.connect.datatypes.BasalMetabolicRateRecord
import android.health.connect.datatypes.BodyFatRecord
import android.health.connect.datatypes.BodyWaterMassRecord
import android.health.connect.datatypes.BoneMassRecord
import android.health.connect.datatypes.DistanceRecord
import android.health.connect.datatypes.ExerciseSessionRecord
import android.health.connect.datatypes.LeanBodyMassRecord
import android.health.connect.datatypes.NutritionRecord
import android.health.connect.datatypes.Record
import android.health.connect.datatypes.StepsRecord
import android.health.connect.datatypes.TotalCaloriesBurnedRecord
import android.health.connect.datatypes.WeightRecord
import android.os.OutcomeReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import se.farmfield.weightline.domain.ActivityRecord
import se.farmfield.weightline.domain.ActivityType
import se.farmfield.weightline.domain.BasalRateRecord
import se.farmfield.weightline.domain.BodyMeasurement
import se.farmfield.weightline.domain.BodyMetricType
import se.farmfield.weightline.domain.NutritionEntry
import se.farmfield.weightline.domain.WeighIn
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The per-request safety limit was reached with more pages remaining; callers split the range. */
class RecordLimitExceededException(message: String) : Exception(message)

/**
 * Read-only Health Connect bridge. The platform API is used so that the existing Health Bridge
 * integration remains untouched and no extra background service is introduced.
 */
class HealthConnectReader(
    context: Context,
) {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val context = context.applicationContext
    private val manager: HealthConnectManager? =
        this.context.getSystemService(HealthConnectManager::class.java)

    private val callbacks: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "weightline-health-connect").apply { isDaemon = true }
    }

    private fun requirePermission(permission: String) {
        if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Health Connect permission not granted: $permission")
        }
    }

    suspend fun readWeights(start: Instant, end: Instant): List<WeighIn> {
        requirePermission(HealthConnectAccess.READ_WEIGHT)
        return readAll(WeightRecord::class.java, start, end).mapNotNull { record ->
            val grams = record.weight.inGrams
            val kg = grams / 1000.0
            if (!kg.isFinite() || kg !in 20.0..400.0) return@mapNotNull null
            val time = record.time
            WeighIn(record.metadata.id, time, time.atZone(zone).toLocalDate(), kg, record.source())
        }
    }

    suspend fun readBodyFat(start: Instant, end: Instant): List<BodyMeasurement> {
        requirePermission(HealthConnectAccess.READ_BODY_FAT)
        return readAll(BodyFatRecord::class.java, start, end).mapNotNull { record ->
            val value = record.percentage.value
            if (!value.isFinite() || value !in 1.0..75.0) return@mapNotNull null
            val time = record.time
            BodyMeasurement(record.metadata.id, time, time.atZone(zone).toLocalDate(), BodyMetricType.BODY_FAT_PCT, value, record.source())
        }
    }

    suspend fun readLeanMass(start: Instant, end: Instant): List<BodyMeasurement> {
        requirePermission(HealthConnectAccess.READ_LEAN_MASS)
        return readAll(LeanBodyMassRecord::class.java, start, end).mapNotNull { record ->
            val kg = record.mass.inGrams / 1000.0
            if (!kg.isFinite() || kg !in 5.0..250.0) return@mapNotNull null
            val time = record.time
            BodyMeasurement(record.metadata.id, time, time.atZone(zone).toLocalDate(), BodyMetricType.LEAN_MASS_KG, kg, record.source())
        }
    }

    suspend fun readBodyWater(start: Instant, end: Instant): List<BodyMeasurement> {
        requirePermission(HealthConnectAccess.READ_BODY_WATER)
        return readAll(BodyWaterMassRecord::class.java, start, end).mapNotNull { record ->
            val kg = record.bodyWaterMass.inGrams / 1000.0
            if (!kg.isFinite() || kg !in 1.0..200.0) return@mapNotNull null
            val time = record.time
            BodyMeasurement(record.metadata.id, time, time.atZone(zone).toLocalDate(), BodyMetricType.BODY_WATER_KG, kg, record.source())
        }
    }

    suspend fun readBoneMass(start: Instant, end: Instant): List<BodyMeasurement> {
        requirePermission(HealthConnectAccess.READ_BONE_MASS)
        return readAll(BoneMassRecord::class.java, start, end).mapNotNull { record ->
            val kg = record.mass.inGrams / 1000.0
            if (!kg.isFinite() || kg !in 0.3..20.0) return@mapNotNull null
            val time = record.time
            BodyMeasurement(record.metadata.id, time, time.atZone(zone).toLocalDate(), BodyMetricType.BONE_MASS_KG, kg, record.source())
        }
    }

    suspend fun readNutrition(start: Instant, end: Instant): List<NutritionEntry> {
        requirePermission(HealthConnectAccess.READ_NUTRITION)
        return readAll(NutritionRecord::class.java, start, end).map { record ->
            val time = record.startTime
            NutritionEntry(
                recordId = record.metadata.id,
                time = time,
                day = time.atZone(zone).toLocalDate(),
                kcal = record.energy?.inCalories?.div(1000.0)?.takeIf { it.isFinite() && it >= 0.0 },
                proteinG = record.protein?.inGrams?.takeIf { it.isFinite() && it >= 0.0 },
                carbsG = record.totalCarbohydrate?.inGrams?.takeIf { it.isFinite() && it >= 0.0 },
                fatG = record.totalFat?.inGrams?.takeIf { it.isFinite() && it >= 0.0 },
                fiberG = record.dietaryFiber?.inGrams?.takeIf { it.isFinite() && it >= 0.0 },
                mealName = record.mealName,
                mealType = record.mealType,
                source = record.source(),
            )
        }
    }

    suspend fun readSteps(start: Instant, end: Instant): List<ActivityRecord> {
        requirePermission(HealthConnectAccess.READ_STEPS)
        return readAll(StepsRecord::class.java, start, end).mapNotNull { record ->
            val value = record.count.toDouble()
            if (value < 0.0) return@mapNotNull null
            ActivityRecord(record.metadata.id, ActivityType.STEPS, record.startTime, record.endTime,
                record.startTime.atZone(zone).toLocalDate(), value, record.source())
        }
    }

    suspend fun readDistance(start: Instant, end: Instant): List<ActivityRecord> {
        requirePermission(HealthConnectAccess.READ_DISTANCE)
        return readAll(DistanceRecord::class.java, start, end).mapNotNull { record ->
            val value = record.distance.inMeters
            if (!value.isFinite() || value < 0.0) return@mapNotNull null
            ActivityRecord(record.metadata.id, ActivityType.DISTANCE_M, record.startTime, record.endTime,
                record.startTime.atZone(zone).toLocalDate(), value, record.source())
        }
    }

    suspend fun readActiveCalories(start: Instant, end: Instant): List<ActivityRecord> {
        requirePermission(HealthConnectAccess.READ_ACTIVE_CALORIES)
        return readAll(ActiveCaloriesBurnedRecord::class.java, start, end).mapNotNull { record ->
            val kcal = record.energy.inCalories / 1000.0
            if (!kcal.isFinite() || kcal < 0.0) return@mapNotNull null
            ActivityRecord(record.metadata.id, ActivityType.ACTIVE_KCAL, record.startTime, record.endTime,
                record.startTime.atZone(zone).toLocalDate(), kcal, record.source())
        }
    }

    suspend fun readTotalCalories(start: Instant, end: Instant): List<ActivityRecord> {
        requirePermission(HealthConnectAccess.READ_TOTAL_CALORIES)
        return readAll(TotalCaloriesBurnedRecord::class.java, start, end).mapNotNull { record ->
            val kcal = record.energy.inCalories / 1000.0
            if (!kcal.isFinite() || kcal < 0.0) return@mapNotNull null
            ActivityRecord(record.metadata.id, ActivityType.TOTAL_BURNED_KCAL, record.startTime, record.endTime,
                record.startTime.atZone(zone).toLocalDate(), kcal, record.source())
        }
    }

    suspend fun readExerciseSessions(start: Instant, end: Instant): List<ActivityRecord> {
        requirePermission(HealthConnectAccess.READ_EXERCISE)
        return readAll(ExerciseSessionRecord::class.java, start, end).mapNotNull { record ->
            if (!record.endTime.isAfter(record.startTime)) return@mapNotNull null
            val title = record.title?.toString()?.takeIf { it.isNotBlank() }
            ActivityRecord(
                recordId = record.metadata.id,
                type = ActivityType.EXERCISE,
                time = record.startTime,
                endTime = record.endTime,
                day = record.startTime.atZone(zone).toLocalDate(),
                value = 1.0,
                source = record.source(),
                title = title,
                exerciseType = record.exerciseType,
            )
        }
    }

    suspend fun readBasalRates(start: Instant, end: Instant): List<BasalRateRecord> {
        requirePermission(HealthConnectAccess.READ_BMR)
        return readAll(BasalMetabolicRateRecord::class.java, start, end).mapNotNull { record ->
            val kcalPerDay = record.basalMetabolicRate.inWatts * 86400.0 / 4184.0
            if (!kcalPerDay.isFinite() || kcalPerDay !in 500.0..6_000.0) return@mapNotNull null
            val time = record.time
            BasalRateRecord(record.metadata.id, time, time.atZone(zone).toLocalDate(), kcalPerDay, record.source())
        }
    }

    private suspend fun <T : Record> readAll(
        type: Class<T>,
        start: Instant,
        end: Instant,
    ): List<T> {
        val service = manager ?: throw IllegalStateException("Health Connect is not available on this device")
        if (!end.isAfter(start)) return emptyList()
        val records = mutableListOf<T>()
        var pageToken = -1L
        while (true) {
            val builder = ReadRecordsRequestUsingFilters.Builder(type)
                .setTimeRangeFilter(
                    TimeInstantRangeFilter.Builder()
                        .setStartTime(start)
                        .setEndTime(end)
                        .build()
                )
                .setPageSize(1_000)
            if (pageToken != -1L) builder.setPageToken(pageToken)
            val future = CompletableFuture<ReadRecordsResponse<T>>()
            service.readRecords(builder.build(), callbacks, receiver(future))
            val response = try {
                withContext(Dispatchers.IO) { future.get(40, TimeUnit.SECONDS) }
            } catch (error: ExecutionException) {
                throw (error.cause as? Exception) ?: error
            } catch (error: TimeoutException) {
                throw IllegalStateException("Health Connect read timed out", error)
            }
            records += response.records
            pageToken = response.nextPageToken
            if (pageToken == -1L) break
            if (records.size >= MAX_RECORDS_PER_TYPE) {
                // Abort with an explicit error rather than silently returning a partial window.
                // The repository keeps the previous cache when a category read fails.
                throw RecordLimitExceededException(
                    "Health Connect returned more than $MAX_RECORDS_PER_TYPE records for this type; split the backfill window."
                )
            }
        }
        return records
    }

    private companion object {
        const val MAX_RECORDS_PER_TYPE = 200_000
    }

    private fun <T> receiver(future: CompletableFuture<T>): OutcomeReceiver<T, HealthConnectException> =
        object : OutcomeReceiver<T, HealthConnectException> {
            override fun onResult(result: T) {
                future.complete(result)
            }

            override fun onError(error: HealthConnectException) {
                future.completeExceptionally(error)
            }
        }

    private fun Record.source(): String = metadata.dataOrigin.packageName
}
