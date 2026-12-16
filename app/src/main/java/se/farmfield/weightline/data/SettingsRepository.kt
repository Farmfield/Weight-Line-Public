package se.farmfield.weightline.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.OperatingMode
import se.farmfield.weightline.domain.Sex
import se.farmfield.weightline.domain.ThemePreference
import java.io.IOException
import java.time.LocalDate

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "weightline_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val AGE = intPreferencesKey("age")
        val HEIGHT = stringPreferencesKey("height_cm")
        val SEX = stringPreferencesKey("sex")
        val FALLBACK_WEIGHT = stringPreferencesKey("fallback_weight_kg")
        val TARGET_WEIGHT = stringPreferencesKey("target_weight_kg")
        val BASELINE = stringPreferencesKey("baseline_expenditure_kcal")
        val INTAKE_TARGET = stringPreferencesKey("intake_target_kcal")
        val DEFICIT_LOW = stringPreferencesKey("preferred_deficit_low_kcal")
        val DEFICIT_HIGH = stringPreferencesKey("preferred_deficit_high_kcal")
        val PROTEIN = stringPreferencesKey("protein_target_g")
        val CARBS = stringPreferencesKey("carbs_target_g")
        val FAT = stringPreferencesKey("fat_target_g")
        val CORRECTION = stringPreferencesKey("exercise_correction_factor")
        val MODE = stringPreferencesKey("operating_mode")
        val MAINTENANCE_LOW = stringPreferencesKey("maintenance_lower_kg")
        val MAINTENANCE_HIGH = stringPreferencesKey("maintenance_upper_kg")
        val THEME = stringPreferencesKey("theme")
        val NUTRITION_SOURCE = stringPreferencesKey("preferred_nutrition_source")
        val ACTIVITY_SOURCE = stringPreferencesKey("preferred_activity_source")
        val WEIGHT_SOURCE = stringPreferencesKey("preferred_weight_source")
        val TRACKING_START_WEIGHT = stringPreferencesKey("tracking_start_weight_kg")
        val TRACKING_START_DAY = longPreferencesKey("tracking_start_epoch_day")
        val LAST_REFRESH_MS = longPreferencesKey("last_refresh_ms")
        val LAST_REFRESH_MESSAGE = stringPreferencesKey("last_refresh_message")
        val LAST_REFRESH_FAILED = booleanPreferencesKey("last_refresh_failed")
        val INITIAL_BACKFILL_DONE = booleanPreferencesKey("initial_backfill_done")
        val BACKFILLED_CATEGORIES = stringSetPreferencesKey("backfilled_categories_v1")
        val CATEGORY_SUCCESS_MS = stringPreferencesKey("category_success_ms_v1")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> read(preferences) }

    suspend fun current(): AppSettings = settings.first()

    suspend fun backfilledCategories(): Set<String> =
        context.settingsDataStore.data.first()[Keys.BACKFILLED_CATEGORIES].orEmpty()

    suspend fun saveBackfilledCategories(categories: Set<String>) {
        context.settingsDataStore.edit { it[Keys.BACKFILLED_CATEGORIES] = categories }
    }

    suspend fun categorySuccessMs(): Map<String, Long> =
        context.settingsDataStore.data.first()[Keys.CATEGORY_SUCCESS_MS].orEmpty()
            .lineSequence()
            .mapNotNull { line ->
                val parts = line.split('=', limit = 2)
                if (parts.size == 2) {
                    parts[1].toLongOrNull()?.let { parts[0] to it }
                } else {
                    null
                }
            }
            .toMap()

    suspend fun saveCategorySuccess(values: Map<String, Long>) {
        context.settingsDataStore.edit {
            it[Keys.CATEGORY_SUCCESS_MS] =
                values.entries.joinToString("\n") { entry -> "${entry.key}=${entry.value}" }
        }
    }

    suspend fun saveUserSettings(settings: AppSettings) {
        context.settingsDataStore.edit { p ->
            p[Keys.AGE] = settings.age
            p[Keys.HEIGHT] = settings.heightCm.toString()
            p[Keys.SEX] = settings.sex.name
            p[Keys.FALLBACK_WEIGHT] = settings.fallbackWeightKg.toString()
            p[Keys.TARGET_WEIGHT] = settings.targetWeightKg.toString()
            p[Keys.BASELINE] = settings.baselineExpenditureKcal.toString()
            p[Keys.INTAKE_TARGET] = settings.intakeTargetKcal.toString()
            p[Keys.DEFICIT_LOW] = settings.preferredDeficitLowKcal.toString()
            p[Keys.DEFICIT_HIGH] = settings.preferredDeficitHighKcal.toString()
            p[Keys.PROTEIN] = settings.proteinTargetG.toString()
            p[Keys.CARBS] = settings.carbsTargetG.toString()
            p[Keys.FAT] = settings.fatTargetG.toString()
            p[Keys.CORRECTION] = settings.exerciseCorrectionFactor.toString()
            p[Keys.MODE] = settings.operatingMode.name
            p[Keys.MAINTENANCE_LOW] = settings.maintenanceLowerKg.toString()
            p[Keys.MAINTENANCE_HIGH] = settings.maintenanceUpperKg.toString()
            p[Keys.THEME] = settings.theme.name
            p[Keys.NUTRITION_SOURCE] = settings.preferredNutritionSource
            p[Keys.ACTIVITY_SOURCE] = settings.preferredActivitySource
            p[Keys.WEIGHT_SOURCE] = settings.preferredWeightSource
            // Operational sync metadata is intentionally left untouched here. A refresh
            // may finish while the user is editing and must not be overwritten by a save.
        }
    }

    suspend fun updateRefreshMetadata(
        lastSuccessMs: Long?,
        message: String,
        initialBackfillDone: Boolean? = null,
        failed: Boolean? = null,
    ) {
        context.settingsDataStore.edit { p ->
            if (lastSuccessMs != null) p[Keys.LAST_REFRESH_MS] = lastSuccessMs
            p[Keys.LAST_REFRESH_MESSAGE] = message
            if (initialBackfillDone != null) p[Keys.INITIAL_BACKFILL_DONE] = initialBackfillDone
            if (failed != null) p[Keys.LAST_REFRESH_FAILED] = failed
        }
    }

    suspend fun markInitialBackfillDone() {
        context.settingsDataStore.edit { p -> p[Keys.INITIAL_BACKFILL_DONE] = true }
    }

    suspend fun ensureTrackingStart(weightKg: Double, date: LocalDate) {
        val current = current()
        if (current.trackingStartWeightKg == null) {
            context.settingsDataStore.edit { p ->
                p[Keys.TRACKING_START_WEIGHT] = weightKg.toString()
                p[Keys.TRACKING_START_DAY] = date.toEpochDay()
            }
        }
    }

    suspend fun resetTrackingStart(weightKg: Double, date: LocalDate) {
        context.settingsDataStore.edit { p ->
            p[Keys.TRACKING_START_WEIGHT] = weightKg.toString()
            p[Keys.TRACKING_START_DAY] = date.toEpochDay()
        }
    }

    private fun read(p: Preferences): AppSettings {
        fun double(key: Preferences.Key<String>, fallback: Double): Double =
            p[key]?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: fallback
        val startWeight = p[Keys.TRACKING_START_WEIGHT]?.toDoubleOrNull()
        val startDay = p[Keys.TRACKING_START_DAY]?.takeIf { it >= 0 }
        return AppSettings(
            age = p[Keys.AGE] ?: 55,
            heightCm = double(Keys.HEIGHT, 183.0),
            sex = enumOr(p[Keys.SEX], Sex.MALE),
            fallbackWeightKg = double(Keys.FALLBACK_WEIGHT, 101.5),
            targetWeightKg = double(Keys.TARGET_WEIGHT, 88.0),
            baselineExpenditureKcal = double(Keys.BASELINE, 2_277.0),
            intakeTargetKcal = double(Keys.INTAKE_TARGET, 1_800.0),
            preferredDeficitLowKcal = double(Keys.DEFICIT_LOW, 500.0),
            preferredDeficitHighKcal = double(Keys.DEFICIT_HIGH, 700.0),
            proteinTargetG = double(Keys.PROTEIN, 120.0),
            carbsTargetG = double(Keys.CARBS, 172.5),
            fatTargetG = double(Keys.FAT, 70.0),
            exerciseCorrectionFactor = double(Keys.CORRECTION, 1.0),
            operatingMode = enumOr(p[Keys.MODE], OperatingMode.LOSS),
            maintenanceLowerKg = double(Keys.MAINTENANCE_LOW, 87.0),
            maintenanceUpperKg = double(Keys.MAINTENANCE_HIGH, 90.0),
            theme = enumOr(p[Keys.THEME], ThemePreference.DARK),
            preferredNutritionSource = p[Keys.NUTRITION_SOURCE].orEmpty(),
            preferredActivitySource = p[Keys.ACTIVITY_SOURCE].orEmpty(),
            preferredWeightSource = p[Keys.WEIGHT_SOURCE].orEmpty(),
            trackingStartWeightKg = startWeight,
            trackingStartEpochDay = startDay,
            lastRefreshMs = p[Keys.LAST_REFRESH_MS] ?: 0L,
            lastRefreshMessage = p[Keys.LAST_REFRESH_MESSAGE].orEmpty(),
            lastRefreshFailed = p[Keys.LAST_REFRESH_FAILED] ?: false,
            initialBackfillDone = p[Keys.INITIAL_BACKFILL_DONE] ?: false,
        )
    }

    private inline fun <reified T : Enum<T>> enumOr(value: String?, fallback: T): T =
        runCatching { enumValueOf<T>(value.orEmpty()) }.getOrDefault(fallback)
}
