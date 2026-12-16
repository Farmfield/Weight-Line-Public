package se.farmfield.weightline.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "weights",
    indices = [Index("timeMs"), Index("dayEpoch"), Index("source")],
)
data class WeightEntity(
    @PrimaryKey val recordId: String,
    val timeMs: Long,
    val dayEpoch: Long,
    val weightKg: Double,
    val source: String,
)

@Entity(
    tableName = "body_metrics",
    indices = [Index("timeMs"), Index("dayEpoch"), Index("source"), Index("type")],
)
data class BodyMetricEntity(
    @PrimaryKey val recordId: String,
    val timeMs: Long,
    val dayEpoch: Long,
    val type: String,
    val value: Double,
    val source: String,
)

@Entity(
    tableName = "nutrition",
    indices = [Index("timeMs"), Index("dayEpoch"), Index("source")],
)
data class NutritionEntity(
    @PrimaryKey val recordId: String,
    val timeMs: Long,
    val dayEpoch: Long,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val fiberG: Double?,
    val mealName: String?,
    val mealType: Int?,
    val source: String,
)

@Entity(
    tableName = "activity",
    indices = [Index("timeMs"), Index("dayEpoch"), Index("source"), Index("type")],
)
data class ActivityEntity(
    @PrimaryKey val recordId: String,
    val type: String,
    val timeMs: Long,
    val endTimeMs: Long,
    val dayEpoch: Long,
    val value: Double,
    val source: String,
    val title: String? = null,
    val exerciseType: Int? = null,
)

@Entity(
    tableName = "basal_rates",
    indices = [Index("timeMs"), Index("dayEpoch")],
)
data class BasalRateEntity(
    @PrimaryKey val recordId: String,
    val timeMs: Long,
    val dayEpoch: Long,
    val kcalPerDay: Double,
    val source: String,
)

@Entity(
    tableName = "forecast_snapshots",
    indices = [Index(value = ["forecastDayEpoch", "method"], unique = true)],
)
data class ForecastSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val forecastDayEpoch: Long,
    val capturedAtMs: Long,
    val method: String,
    val startWeightKg: Double,
    val dailyDeficitKcal: Double?,
    val dailyChangeKg: Double?,
    val horizonDays: Int,
    val baselineExpenditureKcal: Double,
    val exerciseCorrectionFactor: Double,
    val averageIntakeKcal: Double?,
    val averageActivityKcal: Double?,
    val recentDays: Int,
    val trendLookbackDays: Int,
    val coverageLabel: String,
)

@Entity(
    tableName = "forecast_snapshot_points",
    primaryKeys = ["snapshotId", "dayEpoch"],
    indices = [Index("snapshotId")],
    foreignKeys = [
        ForeignKey(
            entity = ForecastSnapshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["snapshotId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ForecastSnapshotPointEntity(
    val snapshotId: Long,
    val dayEpoch: Long,
    val weightKg: Double,
)

data class ForecastSnapshotWithPoints(
    @Embedded val snapshot: ForecastSnapshotEntity,
    @Relation(parentColumn = "id", entityColumn = "snapshotId")
    val points: List<ForecastSnapshotPointEntity>,
)
