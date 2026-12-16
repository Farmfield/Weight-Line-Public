package se.farmfield.weightline.data

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import se.farmfield.weightline.data.db.ActivityEntity
import se.farmfield.weightline.data.db.AppDatabase
import se.farmfield.weightline.data.db.BasalRateEntity
import se.farmfield.weightline.data.db.BodyMetricEntity
import se.farmfield.weightline.data.db.NutritionEntity
import se.farmfield.weightline.data.db.WeightEntity
import se.farmfield.weightline.domain.ActivityRecord
import se.farmfield.weightline.domain.BodyMeasurement
import se.farmfield.weightline.domain.NutritionEntry
import se.farmfield.weightline.domain.WeighIn
import se.farmfield.weightline.health.HealthConnectAccess
import se.farmfield.weightline.health.HealthConnectAvailability
import se.farmfield.weightline.health.HealthConnectReader
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class RefreshSummary(
    val success: Boolean,
    val timestampMs: Long,
    val message: String,
    val missingPermissions: Set<String> = emptySet(),
    val errors: List<String> = emptyList(),
    val readCategories: Int = 0,
    val recordCount: Int = 0,
    val backgroundDenied: Boolean = false,
    val available: Boolean = true,
)

class HealthRepository(
    context: Context,
    private val database: AppDatabase,
    private val settingsRepository: SettingsRepository,
) {
    private val context = context.applicationContext
    private val reader = HealthConnectReader(this.context)
    private val refreshMutex = Mutex()

    suspend fun refresh(forceFullHistory: Boolean = false, background: Boolean = false): RefreshSummary =
        withContext(Dispatchers.IO) {
            refreshMutex.withLock {
                if (background && !HealthConnectAccess.hasBackground(context)) {
                    return@withLock RefreshSummary(
                        success = false,
                        timestampMs = 0L,
                        message = "Background Health Connect access is not enabled. Open Weight Line Public to refresh.",
                        backgroundDenied = true,
                    )
                }
                if (HealthConnectAccess.availability(context) != HealthConnectAvailability.AVAILABLE) {
                    val message = if (HealthConnectAccess.availability(context) == HealthConnectAvailability.UPDATE_REQUIRED) {
                        "Health Connect needs an update before data can be read."
                    } else {
                        "Health Connect is not available on this device."
                    }
                    settingsRepository.updateRefreshMetadata(null, message, failed = true)
                    return@withLock RefreshSummary(
                        success = false,
                        timestampMs = 0L,
                        message = message,
                        available = false,
                    )
                }
                val settings = settingsRepository.current()
                val zone = ZoneId.systemDefault()
                val now = Instant.now()
                val today = now.atZone(zone).toLocalDate()
                // Include records that started today but end after the current instant.
                val end = today.plusDays(1).atStartOfDay(zone).toInstant()
                val hasHistory = HealthConnectAccess.hasHistory(context)
                val completed = settingsRepository.backfilledCategories()
                val categorySuccess = settingsRepository.categorySuccessMs()
                fun startFor(permission: String, fullDays: Long, quickDays: Long): Instant {
                    val base = BackfillPolicy.days(permission, completed, hasHistory,
                        background, forceFullHistory, fullDays, quickDays)
                    val last = categorySuccess[permission] ?: 0L
                    val days = if (hasHistory && !background && last > 0L) {
                        BackfillPolicy.coveredDays(base, last, now.toEpochMilli(), fullDays)
                    } else {
                        base
                    }
                    return today.minusDays(days).atStartOfDay(zone).toInstant()
                }
                val quickDays = if (background) 21L else 45L
                val weightStart = startFor(HealthConnectAccess.READ_WEIGHT, 1_095L, 90L)
                val fatStart = startFor(HealthConnectAccess.READ_BODY_FAT, 1_095L, 90L)
                val leanStart = startFor(HealthConnectAccess.READ_LEAN_MASS, 1_095L, 90L)
                val waterStart = startFor(HealthConnectAccess.READ_BODY_WATER, 1_095L, 90L)
                val boneStart = startFor(HealthConnectAccess.READ_BONE_MASS, 1_095L, 90L)
                val foodStart = startFor(HealthConnectAccess.READ_NUTRITION, 1_095L, quickDays)
                val bmrStart = startFor(HealthConnectAccess.READ_BMR, 400L, quickDays)

                val missing = HealthConnectAccess.missingData(context)
                val errors = mutableListOf<String>()
                var readCategories = 0
                var records = 0
                var anySuccess = false
                val succeeded = mutableSetOf<String>()

                // Weight and body composition
                if (HealthConnectAccess.READ_WEIGHT in missing) {
                    // Missing is reported at the end; cached rows stay visible with a stale marker.
                } else {
                    try {
                        val count = BoundedHistoryReader().read(
                            start = weightStart,
                            end = end,
                            read = { windowStart, windowEnd ->
                                reader.readWeights(windowStart, windowEnd).map {
                                    WeightEntity(it.recordId, it.time.toEpochMilli(), it.day.toEpochDay(), it.weightKg, it.source)
                                }
                            },
                            store = { windowStart, windowEnd, rows ->
                                replaceWeights(windowStart, windowEnd, rows)
                            },
                        )
                        succeeded += HealthConnectAccess.READ_WEIGHT
                        readCategories++
                        records += count
                        anySuccess = true
                    } catch (error: Exception) {
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        errors += "Weight: ${friendly(error)}"
                    }
                }

                anySuccess = readBodyMetric(
                    permission = HealthConnectAccess.READ_BODY_FAT,
                    type = "BODY_FAT_PCT",
                    start = fatStart,
                    end = end,
                    read = { start, finish -> reader.readBodyFat(start, finish) },
                    missing = missing,
                    errors = errors,
                    onCount = { count -> readCategories++; records += count },
                    onSuccess = { anySuccess = true; succeeded += HealthConnectAccess.READ_BODY_FAT },
                ) || anySuccess

                anySuccess = readBodyMetric(
                    permission = HealthConnectAccess.READ_LEAN_MASS,
                    type = "LEAN_MASS_KG",
                    start = leanStart,
                    end = end,
                    read = { start, finish -> reader.readLeanMass(start, finish) },
                    missing = missing,
                    errors = errors,
                    onCount = { count -> readCategories++; records += count },
                    onSuccess = { anySuccess = true; succeeded += HealthConnectAccess.READ_LEAN_MASS },
                ) || anySuccess

                anySuccess = readBodyMetric(
                    permission = HealthConnectAccess.READ_BODY_WATER,
                    type = "BODY_WATER_KG",
                    start = waterStart,
                    end = end,
                    read = { start, finish -> reader.readBodyWater(start, finish) },
                    missing = missing,
                    errors = errors,
                    onCount = { count -> readCategories++; records += count },
                    onSuccess = { anySuccess = true; succeeded += HealthConnectAccess.READ_BODY_WATER },
                ) || anySuccess

                anySuccess = readBodyMetric(
                    permission = HealthConnectAccess.READ_BONE_MASS,
                    type = "BONE_MASS_KG",
                    start = boneStart,
                    end = end,
                    read = { start, finish -> reader.readBoneMass(start, finish) },
                    missing = missing,
                    errors = errors,
                    onCount = { count -> readCategories++; records += count },
                    onSuccess = { anySuccess = true; succeeded += HealthConnectAccess.READ_BONE_MASS },
                ) || anySuccess

                // Nutrition
                if (HealthConnectAccess.READ_NUTRITION !in missing) {
                    try {
                        val count = BoundedHistoryReader().read(
                            start = foodStart,
                            end = end,
                            read = { windowStart, windowEnd ->
                                reader.readNutrition(windowStart, windowEnd).map {
                                    NutritionEntity(
                                        recordId = it.recordId,
                                        timeMs = it.time.toEpochMilli(),
                                        dayEpoch = it.day.toEpochDay(),
                                        kcal = it.kcal,
                                        proteinG = it.proteinG,
                                        carbsG = it.carbsG,
                                        fatG = it.fatG,
                                        fiberG = it.fiberG,
                                        mealName = it.mealName,
                                        mealType = it.mealType,
                                        source = it.source,
                                    )
                                }
                            },
                            store = { windowStart, windowEnd, rows ->
                                replaceNutrition(windowStart, windowEnd, rows)
                            },
                        )
                        succeeded += HealthConnectAccess.READ_NUTRITION
                        readCategories++
                        records += count
                        anySuccess = true
                    } catch (error: Exception) {
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        errors += "Nutrition: ${friendly(error)}"
                    }
                }

                // Activity metrics. Each type is read and replaced independently so a missing
                // permission does not erase another metric's cache.
                suspend fun activityRead(
                    label: String,
                    permission: String,
                    typeName: String,
                    readBlock: suspend (Instant, Instant) -> List<ActivityRecord>,
                ) {
                    if (permission in missing) return
                    try {
                        val start = startFor(permission, 400L, quickDays)
                        val count = BoundedHistoryReader(initialWindowDays = 31L).read(
                            start = start,
                            end = end,
                            read = { windowStart, windowEnd -> readBlock(windowStart, windowEnd) },
                            store = { windowStart, windowEnd, rows ->
                                val entities = rows.map {
                                    ActivityEntity(
                                        recordId = it.recordId,
                                        type = it.type.name,
                                        timeMs = it.time.toEpochMilli(),
                                        endTimeMs = it.endTime.toEpochMilli(),
                                        dayEpoch = it.day.toEpochDay(),
                                        value = it.value,
                                        source = it.source,
                                        title = it.title,
                                        exerciseType = it.exerciseType,
                                    )
                                }
                                database.withTransaction {
                                    database.activityDao().deleteTypeBetween(typeName, windowStart.toEpochMilli(), windowEnd.toEpochMilli())
                                    database.activityDao().upsertAll(entities)
                                }
                            },
                        )
                        succeeded += permission
                        readCategories++
                        records += count
                        anySuccess = true
                    } catch (error: Exception) {
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        errors += "$label: ${friendly(error)}"
                    }
                }

                activityRead("Steps", HealthConnectAccess.READ_STEPS, "STEPS") { windowStart, windowEnd ->
                    reader.readSteps(windowStart, windowEnd)
                }
                activityRead("Distance", HealthConnectAccess.READ_DISTANCE, "DISTANCE_M") { windowStart, windowEnd ->
                    reader.readDistance(windowStart, windowEnd)
                }
                activityRead("Active calories", HealthConnectAccess.READ_ACTIVE_CALORIES, "ACTIVE_KCAL") { windowStart, windowEnd ->
                    reader.readActiveCalories(windowStart, windowEnd)
                }
                activityRead("Total calories", HealthConnectAccess.READ_TOTAL_CALORIES, "TOTAL_BURNED_KCAL") { windowStart, windowEnd ->
                    reader.readTotalCalories(windowStart, windowEnd)
                }
                activityRead("Exercise sessions", HealthConnectAccess.READ_EXERCISE, "EXERCISE") { windowStart, windowEnd ->
                    reader.readExerciseSessions(windowStart, windowEnd)
                }

                // Basal rate (reference only; not used for the deficit calculation).
                if (HealthConnectAccess.READ_BMR !in missing) {
                    try {
                        val count = BoundedHistoryReader().read(
                            start = bmrStart,
                            end = end,
                            read = { windowStart, windowEnd ->
                                reader.readBasalRates(windowStart, windowEnd).map {
                                    BasalRateEntity(it.recordId, it.time.toEpochMilli(), it.day.toEpochDay(), it.kcalPerDay, it.source)
                                }
                            },
                            store = { windowStart, windowEnd, rows ->
                                database.withTransaction {
                                    database.basalRateDao().deleteBetween(windowStart.toEpochMilli(), windowEnd.toEpochMilli())
                                    database.basalRateDao().upsertAll(rows)
                                }
                            },
                        )
                        succeeded += HealthConnectAccess.READ_BMR
                        readCategories++
                        records += count
                        anySuccess = true
                    } catch (error: Exception) {
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        errors += "Basal metabolic rate: ${friendly(error)}"
                    }
                }

                val granted = HealthConnectAccess.dataPermissions.map { it.permission }.toSet() - missing
                val backfilled = BackfillPolicy.afterRefresh(completed, granted, succeeded, hasHistory, background)
                settingsRepository.saveBackfilledCategories(backfilled)
                val updatedSuccess = BackfillPolicy.updatedSuccessTimes(
                    categorySuccess, succeeded, System.currentTimeMillis(), background,
                )
                if (updatedSuccess != categorySuccess) {
                    runCatching { settingsRepository.saveCategorySuccess(updatedSuccess) }
                }
                if (!anySuccess) {
                    val message = when {
                        missing.isNotEmpty() && missing.size >= HealthConnectAccess.dataPermissions.size ->
                            "Health Connect permission is required to read health data."
                        errors.isNotEmpty() -> "Health Connect data could not be read: ${errors.first()}"
                        else -> "No Health Connect data could be read."
                    }
                    settingsRepository.updateRefreshMetadata(null, message, failed = true)
                    return@withLock RefreshSummary(
                        success = false,
                        timestampMs = 0L,
                        message = message,
                        missingPermissions = missing,
                        errors = errors,
                        readCategories = readCategories,
                        recordCount = records,
                    )
                }

                // Establish the user's starting weight once from a real measured weigh-in.
                // A manual fallback must not become permanent progress history.
                val latest = se.farmfield.weightline.domain.WeightTrendEngine.latest(
                    HealthDataMapper.weights(database.weightDao().all()), settings.preferredWeightSource,
                )
                if (latest != null) settingsRepository.ensureTrackingStart(latest.weightKg, today)
                val completedFull = granted.isNotEmpty() && granted.all {
                    BackfillPolicy.key(it, hasHistory) in backfilled
                }
                val message = buildMessage(records, missing, errors)
                val partialFailure = errors.isNotEmpty()
                settingsRepository.updateRefreshMetadata(
                    lastSuccessMs = System.currentTimeMillis(),
                    message = message,
                    initialBackfillDone = if (!background) completedFull else null,
                    failed = partialFailure,
                )
                RefreshSummary(
                    success = !partialFailure,
                    timestampMs = System.currentTimeMillis(),
                    message = message,
                    missingPermissions = missing,
                    errors = errors,
                    readCategories = readCategories,
                    recordCount = records,
                )
            }
        }

    private suspend fun readBodyMetric(
        permission: String,
        type: String,
        start: Instant,
        end: Instant,
        read: suspend (Instant, Instant) -> List<BodyMeasurement>,
        missing: Set<String>,
        errors: MutableList<String>,
        onCount: (Int) -> Unit,
        onSuccess: () -> Unit,
    ): Boolean {
        if (permission in missing) return false
        return try {
            val count = BoundedHistoryReader().read(
                start = start,
                end = end,
                read = { windowStart, windowEnd -> read(windowStart, windowEnd) },
                store = { windowStart, windowEnd, rows ->
                    val entities = rows.map {
                        BodyMetricEntity(
                            recordId = it.recordId,
                            timeMs = it.time.toEpochMilli(),
                            dayEpoch = it.day.toEpochDay(),
                            type = type,
                            value = it.value,
                            source = it.source,
                        )
                    }
                    database.withTransaction {
                        database.bodyMetricDao().deleteTypeBetween(type, windowStart.toEpochMilli(), windowEnd.toEpochMilli())
                        database.bodyMetricDao().upsertAll(entities)
                    }
                },
            )
            onCount(count)
            onSuccess()
            true
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            errors += "${type.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }}: ${friendly(error)}"
            false
        }
    }

    private suspend fun replaceWeights(start: Instant, end: Instant, rows: List<WeightEntity>) {
        database.withTransaction {
            database.weightDao().deleteBetween(start.toEpochMilli(), end.toEpochMilli())
            database.weightDao().upsertAll(rows)
        }
    }

    private suspend fun replaceNutrition(start: Instant, end: Instant, rows: List<NutritionEntity>) {
        database.withTransaction {
            database.nutritionDao().deleteBetween(start.toEpochMilli(), end.toEpochMilli())
            database.nutritionDao().upsertAll(rows)
        }
    }

    private fun buildMessage(records: Int, missing: Set<String>, errors: List<String>): String {
        if (records == 0) return when {
            errors.isNotEmpty() -> "Health Connect could not be read: ${errors.first()}"
            missing.isNotEmpty() -> "No records found; ${missing.size} permissions not granted."
            else -> "Checked Health Connect - no records found for this period."
        }
        val base = "Updated ${records} Health Connect records"
        return when {
            missing.isNotEmpty() -> "$base · ${missing.size} permissions not granted"
            errors.isNotEmpty() -> "$base · ${errors.size} categories could not be read"
            else -> base
        }
    }

    private fun friendly(error: Exception): String = when (error) {
        is SecurityException -> "permission not granted"
        is java.util.concurrent.TimeoutException -> "request timed out"
        else -> error.message?.take(120) ?: error::class.java.simpleName
    }
}
