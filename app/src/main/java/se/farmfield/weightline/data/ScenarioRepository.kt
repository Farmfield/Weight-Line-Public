package se.farmfield.weightline.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import se.farmfield.weightline.domain.PredictionScenario
import java.io.IOException

private val Context.scenarioDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "weightline_scenarios",
)

data class StoredScenarios(
    val scenarios: List<PredictionScenario>,
    val selectedId: Long?,
)

class ScenarioRepository(private val context: Context) {

    private object Keys {
        val LIST = stringPreferencesKey("scenarios_json")
        val SELECTED = longPreferencesKey("selected_scenario_id")
    }

    suspend fun load(): StoredScenarios {
        val preferences = context.scenarioDataStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .first()
        val parsed = runCatching {
            decode(preferences[Keys.LIST].orEmpty())
        }.getOrDefault(emptyList())
        val selected = preferences[Keys.SELECTED]
            ?.takeIf { id -> parsed.any { it.id == id } }
            ?: parsed.firstOrNull()?.id
        return StoredScenarios(parsed, selected)
    }

    suspend fun save(scenarios: List<PredictionScenario>, selectedId: Long?) {
        context.scenarioDataStore.edit { preferences ->
            preferences[Keys.LIST] = encode(scenarios)
            if (selectedId == null) {
                preferences.remove(Keys.SELECTED)
            } else {
                preferences[Keys.SELECTED] = selectedId
            }
        }
    }

    private fun encode(scenarios: List<PredictionScenario>): String {
        val array = JSONArray()
        scenarios.take(4).forEach { scenario ->
            array.put(
                JSONObject()
                    .put("id", scenario.id)
                    .put("name", scenario.name)
                    .put("intakeKcal", scenario.intakeKcal)
                    .put("walkingMinutesPerDay", scenario.walkingMinutesPerDay)
                    .put("walkingSpeedKmh", scenario.walkingSpeedKmh)
                    .put("walkingDistanceKmPerDay", scenario.walkingDistanceKmPerDay ?: JSONObject.NULL)
                    .put("workoutKcalPerDay", scenario.workoutKcalPerDay),
            )
        }
        return array.toString()
    }

    private fun decode(raw: String): List<PredictionScenario> {
        if (raw.isBlank()) return emptyList()
        val array = JSONArray(raw)
        val ids = mutableSetOf<Long>()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optLong("id", -1L)
                val name = item.optString("name").trim()
                val intake = item.optDouble("intakeKcal", Double.NaN)
                val minutes = item.optDouble("walkingMinutesPerDay", Double.NaN)
                val speed = item.optDouble("walkingSpeedKmh", Double.NaN)
                val workout = item.optDouble("workoutKcalPerDay", 0.0)
                if (id <= 0L || name.isBlank() || !ids.add(id)) continue
                if (!intake.isFinite() || !minutes.isFinite() || !speed.isFinite() || !workout.isFinite()) continue
                val distance = if (item.isNull("walkingDistanceKmPerDay")) {
                    null
                } else {
                    val value = item.optDouble("walkingDistanceKmPerDay", Double.NaN)
                    value.takeIf { it.isFinite() && it > 0.0 }
                }
                add(
                    PredictionScenario(
                        id = id,
                        name = name,
                        intakeKcal = intake,
                        walkingMinutesPerDay = minutes,
                        walkingSpeedKmh = speed,
                        walkingDistanceKmPerDay = distance,
                        workoutKcalPerDay = workout,
                    ),
                )
            }
        }.take(4)
    }
}
