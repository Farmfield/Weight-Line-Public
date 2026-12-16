package se.farmfield.weightline.zepp

import java.time.Instant

data class ZeppSession(val token: String, val userId: String, val country: String) {
    override fun toString() = "ZeppSession(redacted)"
}

data class ZeppWorkout(
    val id: String,
    val source: String,
    val start: Instant,
    val type: Int,
    val durationSeconds: Double,
    val distanceMeters: Double?,
    val averageHeartRate: Double?,
    val maximumHeartRate: Double?,
    val ascentMeters: Double?,
    val calories: Double?,
) {
    val activity: String get() = when (type) {
        6 -> "walking"
        else -> "activity-type-$type"
    }
}

data class ZeppHistoryPage(val workouts: List<ZeppWorkout>, val next: String?)
data class SensorValue(val seconds: Double, val value: Double?)
data class ZeppTracks(
    val heartRate: List<SensorValue>,
    val speed: List<SensorValue>,
    val distance: List<SensorValue>,
    val altitude: List<SensorValue>,
    val cadence: List<SensorValue>,
    val issues: List<String> = emptyList(),
)
data class ZeppRecordedWorkout(val workout: ZeppWorkout, val tracks: ZeppTracks?)
data class ZeppFetchResult(val workouts: List<WorkoutAnalysis>, val failedDetails: Int)

class ZeppException(message: String, val reconnect: Boolean = false) : Exception(message)
