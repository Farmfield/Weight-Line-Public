package se.farmfield.weightline.widget

import se.farmfield.weightline.domain.OperatingMode
import se.farmfield.weightline.domain.PredictionResult
import java.time.LocalDate

data class WidgetMacro(
    val value: Double?,
    val target: Double,
)

data class WidgetSnapshot(
    val currentWeightKg: Double?,
    val usingFallback: Boolean,
    val targetWeightKg: Double,
    val operatingMode: OperatingMode,
    val maintenanceLowerKg: Double,
    val maintenanceUpperKg: Double,
    val consumedKcal: Double?,
    val intakeTargetKcal: Double,
    val remainingKcal: Double?,
    val projectedDeficitKcal: Double?,
    val dietaryDeficitAtGoalKcal: Double?,
    val exerciseKcal: Double?,
    val protein: WidgetMacro,
    val carbs: WidgetMacro,
    val fat: WidgetMacro,
    val lastSuccessMs: Long,
    val lastMessage: String,
    val lastRefreshFailed: Boolean,
    val hasWeightData: Boolean,
    val hasNutritionData: Boolean,
    val hasActivityData: Boolean,
    val hasBackgroundPermission: Boolean,
    val today: LocalDate,
    val forecastHistory: Map<LocalDate, Double>,
    val forecast: PredictionResult?,
    val forecastActivityKcal: Double?,
)
