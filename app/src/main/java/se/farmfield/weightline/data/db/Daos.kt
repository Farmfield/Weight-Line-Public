package se.farmfield.weightline.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface WeightDao {
    @Query("SELECT * FROM weights ORDER BY timeMs ASC")
    fun observeAll(): Flow<List<WeightEntity>>

    @Query("SELECT * FROM weights ORDER BY timeMs ASC")
    suspend fun all(): List<WeightEntity>

    @Query("SELECT * FROM weights WHERE timeMs >= :startMs AND timeMs < :endMs ORDER BY timeMs ASC")
    suspend fun between(startMs: Long, endMs: Long): List<WeightEntity>

    @Query("SELECT * FROM weights ORDER BY timeMs DESC LIMIT 1")
    suspend fun latest(): WeightEntity?

    @Query("SELECT * FROM weights WHERE source = :source ORDER BY timeMs DESC LIMIT 1")
    suspend fun latestForSource(source: String): WeightEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<WeightEntity>)

    @Query("DELETE FROM weights WHERE timeMs >= :startMs AND timeMs < :endMs")
    suspend fun deleteBetween(startMs: Long, endMs: Long)

    @Query("DELETE FROM weights")
    suspend fun clear()
}

@Dao
interface BodyMetricDao {
    @Query("SELECT * FROM body_metrics ORDER BY timeMs ASC")
    fun observeAll(): Flow<List<BodyMetricEntity>>

    @Query("SELECT * FROM body_metrics ORDER BY timeMs ASC")
    suspend fun all(): List<BodyMetricEntity>

    @Query("SELECT * FROM body_metrics WHERE timeMs >= :startMs AND timeMs < :endMs ORDER BY timeMs ASC")
    suspend fun between(startMs: Long, endMs: Long): List<BodyMetricEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<BodyMetricEntity>)

    @Query("DELETE FROM body_metrics WHERE type = :type AND timeMs >= :startMs AND timeMs < :endMs")
    suspend fun deleteTypeBetween(type: String, startMs: Long, endMs: Long)

    @Query("DELETE FROM body_metrics WHERE timeMs >= :startMs AND timeMs < :endMs")
    suspend fun deleteBetween(startMs: Long, endMs: Long)

    @Query("DELETE FROM body_metrics")
    suspend fun clear()
}

@Dao
interface NutritionDao {
    @Query("SELECT * FROM nutrition ORDER BY timeMs ASC")
    fun observeAll(): Flow<List<NutritionEntity>>

    @Query("SELECT * FROM nutrition ORDER BY timeMs ASC")
    suspend fun all(): List<NutritionEntity>

    @Query("SELECT * FROM nutrition WHERE timeMs >= :startMs AND timeMs < :endMs ORDER BY timeMs ASC")
    suspend fun between(startMs: Long, endMs: Long): List<NutritionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<NutritionEntity>)

    @Query("DELETE FROM nutrition WHERE timeMs >= :startMs AND timeMs < :endMs")
    suspend fun deleteBetween(startMs: Long, endMs: Long)

    @Query("DELETE FROM nutrition")
    suspend fun clear()
}

@Dao
interface ActivityDao {
    @Query("SELECT * FROM activity ORDER BY timeMs ASC")
    fun observeAll(): Flow<List<ActivityEntity>>

    @Query("SELECT * FROM activity ORDER BY timeMs ASC")
    suspend fun all(): List<ActivityEntity>

    /** Includes intervals that started before the window but overlap its start boundary. */
    @Query("SELECT * FROM activity WHERE timeMs < :endMs AND (timeMs >= :startMs OR endTimeMs > :startMs) ORDER BY timeMs ASC")
    suspend fun overlapping(startMs: Long, endMs: Long): List<ActivityEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<ActivityEntity>)

    @Query("DELETE FROM activity WHERE type = :type AND timeMs >= :startMs AND timeMs < :endMs")
    suspend fun deleteTypeBetween(type: String, startMs: Long, endMs: Long)

    @Query("DELETE FROM activity WHERE timeMs >= :startMs AND timeMs < :endMs")
    suspend fun deleteBetween(startMs: Long, endMs: Long)

    @Query("DELETE FROM activity")
    suspend fun clear()
}

@Dao
interface ForecastSnapshotDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHeader(header: ForecastSnapshotEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPoints(points: List<ForecastSnapshotPointEntity>)

    @Transaction
    suspend fun insertSnapshot(
        header: ForecastSnapshotEntity,
        points: List<ForecastSnapshotPointEntity>,
    ) {
        val id = insertHeader(header)
        if (id > 0L) {
            insertPoints(points.map { it.copy(snapshotId = id) })
        }
    }

    @Transaction
    @Query("SELECT * FROM forecast_snapshots ORDER BY forecastDayEpoch DESC")
    fun observeAllWithPoints(): Flow<List<ForecastSnapshotWithPoints>>
}

@Dao
interface BasalRateDao {
    @Query("SELECT * FROM basal_rates ORDER BY timeMs ASC")
    fun observeAll(): Flow<List<BasalRateEntity>>

    @Query("SELECT * FROM basal_rates ORDER BY timeMs ASC")
    suspend fun all(): List<BasalRateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<BasalRateEntity>)

    @Query("DELETE FROM basal_rates WHERE timeMs >= :startMs AND timeMs < :endMs")
    suspend fun deleteBetween(startMs: Long, endMs: Long)

    @Query("DELETE FROM basal_rates")
    suspend fun clear()
}
