package se.farmfield.weightline.health

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission

enum class HealthConnectAvailability { AVAILABLE, UPDATE_REQUIRED, UNAVAILABLE }

data class HealthPermissionInfo(
    val permission: String,
    val label: String,
    val detail: String,
)

object HealthConnectAccess {

    const val READ_NUTRITION = "android.permission.health.READ_NUTRITION"
    const val READ_STEPS = "android.permission.health.READ_STEPS"
    const val READ_DISTANCE = "android.permission.health.READ_DISTANCE"
    const val READ_EXERCISE = "android.permission.health.READ_EXERCISE"
    const val READ_ACTIVE_CALORIES = "android.permission.health.READ_ACTIVE_CALORIES_BURNED"
    const val READ_TOTAL_CALORIES = "android.permission.health.READ_TOTAL_CALORIES_BURNED"
    const val READ_BMR = "android.permission.health.READ_BASAL_METABOLIC_RATE"
    const val READ_WEIGHT = "android.permission.health.READ_WEIGHT"
    const val READ_BODY_FAT = "android.permission.health.READ_BODY_FAT"
    const val READ_LEAN_MASS = "android.permission.health.READ_LEAN_BODY_MASS"
    const val READ_BODY_WATER = "android.permission.health.READ_BODY_WATER_MASS"
    const val READ_BONE_MASS = "android.permission.health.READ_BONE_MASS"
    const val READ_HISTORY = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
    const val READ_BACKGROUND = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

    val dataPermissions: List<HealthPermissionInfo> = listOf(
        HealthPermissionInfo(READ_NUTRITION, "Nutrition", "Energy and macronutrients written by Meal Bridge or another food app"),
        HealthPermissionInfo(READ_WEIGHT, "Weight", "Weigh-ins and weight history"),
        HealthPermissionInfo(READ_BODY_FAT, "Body fat", "Body fat percentage"),
        HealthPermissionInfo(READ_LEAN_MASS, "Lean body mass", "Lean mass records"),
        HealthPermissionInfo(READ_BODY_WATER, "Body water", "Body water mass records where available"),
        HealthPermissionInfo(READ_BONE_MASS, "Bone mass", "Bone mass records where available"),
        HealthPermissionInfo(READ_STEPS, "Steps", "Daily step counts"),
        HealthPermissionInfo(READ_DISTANCE, "Walking distance", "Distance walked"),
        HealthPermissionInfo(READ_EXERCISE, "Exercise sessions", "Workout count and duration"),
        HealthPermissionInfo(READ_ACTIVE_CALORIES, "Active calories", "Walking and workout energy"),
        HealthPermissionInfo(READ_TOTAL_CALORIES, "Total calories", "Measured total burn, shown separately from the estimate"),
        HealthPermissionInfo(READ_BMR, "Basal metabolic rate", "Reference only; the app uses your configurable baseline"),
    )

    val requestablePermissions: Set<String> = buildSet {
        dataPermissions.forEach { add(it.permission) }
        add(READ_HISTORY)
    }

    fun allMissing(context: Context): Set<String> =
        (requestablePermissions + READ_BACKGROUND).filter { !granted(context, it) }.toSet()

    fun missingData(context: Context): Set<String> =
        dataPermissions.map { it.permission }.filter { !granted(context, it) }.toSet()

    fun granted(context: Context, permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun hasAnyDataPermission(context: Context): Boolean =
        dataPermissions.any { granted(context, it.permission) }

    fun hasBackground(context: Context): Boolean = granted(context, READ_BACKGROUND)

    fun hasHistory(context: Context): Boolean = granted(context, READ_HISTORY)

    fun grantedCount(context: Context): Int =
        requestablePermissions.count { granted(context, it) }

    fun availability(context: Context): HealthConnectAvailability =
        when (HealthConnectClient.getSdkStatus(context)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.UPDATE_REQUIRED
            else -> HealthConnectAvailability.UNAVAILABLE
        }

    fun backgroundFeatureAvailable(context: Context): Boolean = runCatching {
        HealthConnectClient.getOrCreate(context)
            .features
            .getFeatureStatus(androidx.health.connect.client.HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
            androidx.health.connect.client.HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
    }.getOrDefault(false)

    fun openHealthConnectSettings(context: Context): Intent =
        Intent("androidx.health.ACTION_HEALTH_CONNECT_SETTINGS")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openHealthConnectOrStore(context: Context): Intent {
        val intent = openHealthConnectSettings(context)
        return if (intent.resolveActivity(context.packageManager) != null) {
            intent
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.apps.healthdata"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
