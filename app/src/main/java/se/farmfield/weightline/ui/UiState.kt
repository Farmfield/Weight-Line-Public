package se.farmfield.weightline.ui

import se.farmfield.weightline.data.RefreshSummary
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.BasalRateRecord
import se.farmfield.weightline.domain.DailyAggregate
import se.farmfield.weightline.domain.EnergyBalance
import se.farmfield.weightline.domain.ForecastMethod
import se.farmfield.weightline.domain.ForecastSet
import se.farmfield.weightline.domain.HistoryRange
import se.farmfield.weightline.domain.MaintenanceStatus
import se.farmfield.weightline.domain.NutritionEntry
import se.farmfield.weightline.domain.PredictionPoint
import se.farmfield.weightline.domain.SourceInfo
import se.farmfield.weightline.domain.WeightSummary
import se.farmfield.weightline.health.HealthConnectAvailability
import java.time.Instant

data class PermissionUiState(
    val availability: HealthConnectAvailability,
    val missingData: Set<String>,
    val grantedData: Int,
    val totalData: Int,
    val hasHistory: Boolean,
    val hasBackground: Boolean,
    val backgroundAvailable: Boolean,
    val requestedPermissions: Set<String>,
) {
    val hasAnyData: Boolean get() = grantedData > 0
    val allDataGranted: Boolean get() = missingData.isEmpty()
}

data class RefreshUiState(
    val isRefreshing: Boolean,
    val lastSuccessMs: Long,
    val message: String,
    val failed: Boolean,
    val lastResult: RefreshSummary? = null,
)

data class SourceLists(
    val nutrition: List<SourceInfo> = emptyList(),
    val activity: List<SourceInfo> = emptyList(),
    val weight: List<SourceInfo> = emptyList(),
)

data class BodySummary(
    val weightKg: Double?,
    val bodyFatPct: Double?,
    val bodyFatTime: Instant?,
    val fatMassKg: Double?,
    val leanMassKg: Double?,
    val bodyWaterKg: Double?,
    val boneMassKg: Double?,
    val bodyFatDelta30: Double?,
    val fatMassDelta30: Double?,
    val leanMassDelta30: Double?,
    val weightDelta30: Double?,
    val source: String?,
)

data class SavedForecast(
    val id: Long,
    val forecastDay: java.time.LocalDate,
    val method: ForecastMethod,
    val startWeightKg: Double,
    val dailyDeficitKcal: Double?,
    val points: List<PredictionPoint>,
    val coverageLabel: String,
    val capturedAtMs: Long,
)

data class AppUiState(
    val settings: AppSettings,
    val today: DailyAggregate,
    val todayMeals: List<NutritionEntry>,
    val daily: List<DailyAggregate>,
    val history: List<DailyAggregate>,
    val historyRange: HistoryRange,
    val energy: EnergyBalance,
    val weight: WeightSummary,
    val maintenance: MaintenanceStatus,
    val body: BodySummary,
    val forecast: ForecastSet,
    val savedForecasts: List<SavedForecast>,
    val latestBmr: BasalRateRecord?,
    val sources: SourceLists,
    val permissions: PermissionUiState,
    val refresh: RefreshUiState,
    val now: Instant,
    val isHistoricalDay: Boolean = false,
)
