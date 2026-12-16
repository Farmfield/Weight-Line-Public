package se.farmfield.weightline

import android.app.Application
import android.content.Context
import se.farmfield.weightline.data.ForecastSnapshotRepository
import se.farmfield.weightline.data.HealthRepository
import se.farmfield.weightline.data.ScenarioRepository
import se.farmfield.weightline.data.SettingsRepository
import se.farmfield.weightline.data.db.AppDatabase

class AppContainer(context: Context) {
    val database: AppDatabase = AppDatabase.create(context)
    val settingsRepository: SettingsRepository = SettingsRepository(context)
    val healthRepository: HealthRepository = HealthRepository(context, database, settingsRepository)
    val forecastSnapshotRepository: ForecastSnapshotRepository =
        ForecastSnapshotRepository(database)
    val scenarioRepository: ScenarioRepository = ScenarioRepository(context)
}

class WeightlineApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
