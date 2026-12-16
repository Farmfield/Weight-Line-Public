package se.farmfield.weightline.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WeightEntity::class,
        BodyMetricEntity::class,
        NutritionEntity::class,
        ActivityEntity::class,
        BasalRateEntity::class,
        ForecastSnapshotEntity::class,
        ForecastSnapshotPointEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun weightDao(): WeightDao
    abstract fun bodyMetricDao(): BodyMetricDao
    abstract fun nutritionDao(): NutritionDao
    abstract fun activityDao(): ActivityDao
    abstract fun basalRateDao(): BasalRateDao
    abstract fun forecastSnapshotDao(): ForecastSnapshotDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `forecast_snapshots` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`forecastDayEpoch` INTEGER NOT NULL, " +
                        "`capturedAtMs` INTEGER NOT NULL, " +
                        "`method` TEXT NOT NULL, " +
                        "`startWeightKg` REAL NOT NULL, " +
                        "`dailyDeficitKcal` REAL, " +
                        "`dailyChangeKg` REAL, " +
                        "`horizonDays` INTEGER NOT NULL, " +
                        "`baselineExpenditureKcal` REAL NOT NULL, " +
                        "`exerciseCorrectionFactor` REAL NOT NULL, " +
                        "`averageIntakeKcal` REAL, " +
                        "`averageActivityKcal` REAL, " +
                        "`recentDays` INTEGER NOT NULL, " +
                        "`trendLookbackDays` INTEGER NOT NULL, " +
                        "`coverageLabel` TEXT NOT NULL)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "`index_forecast_snapshots_forecastDayEpoch_method` " +
                        "ON `forecast_snapshots` (`forecastDayEpoch`, `method`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `forecast_snapshot_points` (" +
                        "`snapshotId` INTEGER NOT NULL, " +
                        "`dayEpoch` INTEGER NOT NULL, " +
                        "`weightKg` REAL NOT NULL, " +
                        "PRIMARY KEY(`snapshotId`, `dayEpoch`), " +
                        "FOREIGN KEY(`snapshotId`) REFERENCES `forecast_snapshots`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_forecast_snapshot_points_snapshotId` " +
                        "ON `forecast_snapshot_points` (`snapshotId`)",
                )
            }
        }

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "weightline.db")
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
