package se.farmfield.weightline.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import se.farmfield.weightline.WeightlineApplication
import se.farmfield.weightline.data.RefreshSummary
import se.farmfield.weightline.data.HealthDataMapper
import se.farmfield.weightline.domain.WeightTrendEngine
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.DailyAggregation
import se.farmfield.weightline.domain.EnergyBalanceEngine
import se.farmfield.weightline.domain.EnergyInput
import se.farmfield.weightline.domain.ForecastMethod
import se.farmfield.weightline.domain.ForecastModelEngine
import se.farmfield.weightline.domain.PredictionPoint
import se.farmfield.weightline.domain.HistoryRange
import se.farmfield.weightline.domain.PredictionPeriod
import se.farmfield.weightline.domain.PredictionScenario
import se.farmfield.weightline.health.HealthConnectAccess
import se.farmfield.weightline.health.HealthConnectAvailability
import se.farmfield.weightline.widget.WidgetUpdater
import java.time.LocalDate
import java.time.ZoneId

private data class MetaState(
    val permissions: PermissionUiState,
    val refreshing: Boolean,
    val lastResult: RefreshSummary?,
    val range: HistoryRange,
)

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as WeightlineApplication
    private val container = app.container
    private val settingsRepository = container.settingsRepository
    private val healthRepository = container.healthRepository
    private val forecastSnapshotRepository = container.forecastSnapshotRepository
    private val scenarioRepository = container.scenarioRepository
    private val database = container.database

    private val settingsFlow = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val refreshing = MutableStateFlow(false)

    // A refresh commits categories incrementally. While refreshing, upstream Room queries are
    // unsubscribed entirely so they cannot keep materializing full history after each commit;
    // when the refresh completes, fresh query subscriptions produce one consolidated snapshot
    // and one downstream recalculation.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val rawDataFlow = refreshing.flatMapLatest { isRefreshing ->
        if (isRefreshing) {
            emptyFlow()
        } else {
            combine(
                database.weightDao().observeAll(),
                database.bodyMetricDao().observeAll(),
                database.nutritionDao().observeAll(),
                database.activityDao().observeAll(),
                database.basalRateDao().observeAll(),
            ) { weights, bodies, nutrition, activity, bmr ->
                RawData(weights, bodies, nutrition, activity, bmr)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null).filterNotNull()

    private val savedForecastsFlow = database.forecastSnapshotDao().observeAllWithPoints()
        .map { rows ->
            rows.mapNotNull { row ->
                runCatching {
                    SavedForecast(
                        id = row.snapshot.id,
                        forecastDay = LocalDate.ofEpochDay(row.snapshot.forecastDayEpoch),
                        method = ForecastMethod.valueOf(row.snapshot.method),
                        startWeightKg = row.snapshot.startWeightKg,
                        dailyDeficitKcal = row.snapshot.dailyDeficitKcal,
                        points = row.points
                            .sortedBy { it.dayEpoch }
                            .map {
                                val day = LocalDate.ofEpochDay(it.dayEpoch)
                                PredictionPoint(day, it.weightKg, it.weightKg, it.weightKg)
                            },
                        coverageLabel = row.snapshot.coverageLabel,
                        capturedAtMs = row.snapshot.capturedAtMs,
                    )
                }.getOrNull()
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val permissions = MutableStateFlow(readPermissions())
    private val lastRefreshResult = MutableStateFlow<RefreshSummary?>(null)
    private val historyRange = MutableStateFlow(HistoryRange.D30)

    private val metaFlow = combine(permissions, refreshing, lastRefreshResult, historyRange) { p, r, result, range ->
        MetaState(p, r, result, range)
    }

    private val foreground = MutableStateFlow(false)
    private val moments = uiMoments(foreground)
        .stateIn(viewModelScope, SharingStarted.Eagerly, UiMoment.current())

    // Sync messages and the spinner do not invalidate historical calculations.
    private val calculationSettings = settingsFlow.filterNotNull()
        .map { it.forCalculations() }.distinctUntilChanged()
    private val calculated = combine(
        calculationSettings,
        rawDataFlow,
        moments.map { it.today to it.zone }.distinctUntilChanged(),
    ) { settings, raw, date -> calculateHealth(settings, raw, date.first, date.second) { Fmt.sourceLabel(app, it) } }
        .flowOn(Dispatchers.Default)

    val uiState: StateFlow<AppUiState?> = combine(
        settingsFlow, calculated, metaFlow, savedForecastsFlow, moments,
    ) { settings, health, meta, saved, moment ->
        if (settings == null) null else buildUiState(settings, health, meta, saved, moment)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // A null selection follows the real date. Explicit past dates stay selected across midnight.
    private val dashboardDay = MutableStateFlow<LocalDate?>(null)
    private val historicalHealth = combine(calculationSettings, rawDataFlow,
        combine(dashboardDay, moments.map { it.today to it.zone }.distinctUntilChanged()) { day, date ->
            day?.takeIf { it < date.first } to date.second
        }.distinctUntilChanged(),
    ) { settings, raw, selection ->
        selection.first?.let { calculateHealth(settings, raw, it, selection.second) { name -> Fmt.sourceLabel(app, name) } }
    }.flowOn(Dispatchers.Default)

    val dashboardState: StateFlow<AppUiState?> = combine(uiState, historicalHealth, moments) { live, historical, moment ->
        if (live == null || historical == null) live else historicalDashboard(live, historical, moment.zone)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun moveDashboardDay(offset: Long) {
        val live = uiState.value ?: return
        val first = live.daily.minOfOrNull { it.day } ?: live.today.day
        val next = shiftDashboardDay(dashboardDay.value ?: live.today.day, offset, first, live.today.day)
        dashboardDay.value = next.takeIf { it < live.today.day }
    }

    fun showDashboardToday() { dashboardDay.value = null }

    private val _scenarios = MutableStateFlow<List<PredictionScenario>>(emptyList())
    val scenarios: StateFlow<List<PredictionScenario>> = _scenarios.asStateFlow()

    private val _selectedScenarioId = MutableStateFlow<Long?>(null)
    val selectedScenarioId: StateFlow<Long?> = _selectedScenarioId.asStateFlow()

    private val _predictionPeriod = MutableStateFlow(PredictionPeriod.D14)
    val predictionPeriod: StateFlow<PredictionPeriod> = _predictionPeriod.asStateFlow()

    private val _calibrationPeriodDays = MutableStateFlow(28)
    val calibrationPeriodDays: StateFlow<Int> = _calibrationPeriodDays.asStateFlow()

    private var nextScenarioId = 1L
    private var scenariosLoaded = false

    init {
        refreshIfNeeded()
        viewModelScope.launch {
            try {
                val stored = scenarioRepository.load()
                if (stored.scenarios.isNotEmpty()) {
                    _scenarios.value = stored.scenarios
                    _selectedScenarioId.value = stored.selectedId ?: stored.scenarios.first().id
                    nextScenarioId = maxOf(
                        nextScenarioId,
                        stored.scenarios.maxOf { it.id } + 1L,
                    )
                } else {
                    val settings = settingsRepository.settings.first()
                    seedDefaultScenarios(settings)
                    scenarioRepository.save(_scenarios.value, _selectedScenarioId.value)
                }
            } catch (_: Exception) {
                if (_scenarios.value.isEmpty()) {
                    val settings = settingsRepository.settings.first()
                    seedDefaultScenarios(settings)
                }
            } finally {
                scenariosLoaded = true
            }
        }
    }

    fun refresh(forceFullHistory: Boolean = false) {
        if (refreshing.value) return
        viewModelScope.launch {
            // Wait for Room's first snapshot, including a genuinely empty database.
            // Startup and resume may both be waiting for the same emission.
            rawDataFlow.first()
            if (!refreshing.compareAndSet(false, true)) return@launch
            val result = try {
                healthRepository.refresh(forceFullHistory = forceFullHistory)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                RefreshSummary(
                    success = false,
                    timestampMs = 0L,
                    message = "Refresh failed: ${error.message ?: error::class.java.simpleName}",
                )
            }
            try {
                settingsRepository.updateRefreshMetadata(
                    lastSuccessMs = null,
                    message = result.message,
                    failed = !result.success,
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The result is still shown in the UI even if persisting its status fails.
            }
            refreshing.value = false
            lastRefreshResult.value = result
            permissions.value = readPermissions()
            if (result.success) {
                try {
                    forecastSnapshotRepository.capture(
                        settings = settingsRepository.current(),
                        today = java.time.LocalDate.now(java.time.ZoneId.systemDefault()),
                    )
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Snapshot persistence is secondary; a refresh must still succeed.
                }
            }
            // A failed attempt must still redraw the explicit cached/failed widget state.
            try {
                WidgetUpdater.updateAll(app)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Widgets are a secondary surface.
            }
        }
    }

    fun onPermissionsResult() {
        permissions.value = readPermissions()
        if (HealthConnectAccess.hasAnyDataPermission(app)) {
            refresh()
        }
    }

    fun onAppPaused() { foreground.value = false }

    fun onAppResumed() {
        foreground.value = true
        permissions.value = readPermissions()
        refreshIfNeeded()
    }

    private fun refreshIfNeeded() {
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            val stale = settings.lastRefreshMs == 0L ||
                System.currentTimeMillis() - settings.lastRefreshMs > 10 * 60_000L
            val completed = settingsRepository.backfilledCategories()
            val hasHistory = HealthConnectAccess.hasHistory(app)
            val pendingBackfill = HealthConnectAccess.dataPermissions.any {
                HealthConnectAccess.granted(app, it.permission) &&
                    se.farmfield.weightline.data.BackfillPolicy.key(it.permission, hasHistory) !in completed
            }
            if (HealthConnectAccess.hasAnyDataPermission(app) && (stale || pendingBackfill)) {
                refresh()
            }
        }
    }

    fun saveSettings(settings: AppSettings) {
        viewModelScope.launch {
            settingsRepository.saveUserSettings(settings)
            WidgetUpdater.updateAll(app)
        }
    }

    fun resetProgressStart() {
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            val latest = WeightTrendEngine.latest(HealthDataMapper.weights(database.weightDao().all()), settings.preferredWeightSource)
            settingsRepository.resetTrackingStart(
                latest?.weightKg ?: settings.fallbackWeightKg,
                LocalDate.now(),
            )
            WidgetUpdater.updateAll(app)
        }
    }

    fun setHistoryRange(range: HistoryRange) {
        historyRange.value = range
    }

    fun setPredictionPeriod(period: PredictionPeriod) {
        _predictionPeriod.value = period
    }

    /**
     * Seed the first scenario from the recent real-data plan once the dashboard has loaded.
     * Called when the Forecast screen opens, so it is not stuck on a hypothetical target plan.
     */
    fun ensureScenarioInitialized(state: AppUiState) {
        if (!scenariosLoaded || _scenarios.value.isNotEmpty()) return
        seedDefaultScenarios(state.settings)
        persistScenarios()
    }

    /** Copy recent complete-day habits into the planned scenario without changing saved targets. */
    fun useRecentDataForSelected(state: AppUiState) {
        val id = _selectedScenarioId.value ?: return
        val existing = _scenarios.value.firstOrNull { it.id == id } ?: return
        val recentIntake = (state.forecast.recentAverageIntakeKcal ?: existing.intakeKcal)
            .coerceIn(800.0, 2_500.0)
        val recentActivity = state.forecast.recentAverageActivityKcal
        val weight = state.forecast.start.anchorWeightKg
        val recentDistance = if (recentActivity != null && weight > 0.0) {
            (recentActivity / (weight * 0.5)).coerceIn(0.0, 13.75)
        } else {
            existing.walkingDistanceKm.coerceIn(0.0, 13.75)
        }
        updateScenario(
            existing.copy(
                name = "Recent habits",
                intakeKcal = recentIntake,
                walkingMinutesPerDay = recentDistance / 5.5 * 60.0,
                walkingSpeedKmh = 5.5,
                walkingDistanceKmPerDay = recentDistance,
                workoutKcalPerDay = 0.0,
            )
        )
    }

    private fun seedDefaultScenarios(settings: AppSettings) {
        val intake = settings.intakeTargetKcal
        val scenarios = listOf(
            PredictionScenario(
                id = 1L,
                name = "No walk",
                intakeKcal = intake,
                walkingMinutesPerDay = 0.0,
                walkingSpeedKmh = 5.5,
                workoutKcalPerDay = 0.0,
            ),
            PredictionScenario(
                id = 2L,
                name = "30 min walk",
                intakeKcal = intake,
                walkingMinutesPerDay = 30.0,
                walkingSpeedKmh = 5.5,
                workoutKcalPerDay = 0.0,
            ),
            PredictionScenario(
                id = 3L,
                name = "60 min walk",
                intakeKcal = intake,
                walkingMinutesPerDay = 60.0,
                walkingSpeedKmh = 5.5,
                workoutKcalPerDay = 0.0,
            ),
        )
        _scenarios.value = scenarios
        _selectedScenarioId.value = scenarios.first().id
        nextScenarioId = scenarios.maxOf { it.id } + 1L
    }

    fun setCalibrationPeriod(days: Int) {
        _calibrationPeriodDays.value = days
    }

    fun selectScenario(id: Long) {
        if (_scenarios.value.any { it.id == id }) {
            _selectedScenarioId.value = id
            persistScenarios()
        }
    }

    fun updateScenario(scenario: PredictionScenario) {
        _scenarios.value = _scenarios.value.map { if (it.id == scenario.id) scenario else it }
        persistScenarios()
    }

    fun addScenario() {
        if (_scenarios.value.size >= 4) return
        val base = _scenarios.value.firstOrNull { it.id == _selectedScenarioId.value }
            ?: _scenarios.value.firstOrNull()
            ?: return
        val scenario = base.copy(
            id = nextScenarioId++,
            name = "Scenario ${_scenarios.value.size + 1}",
        )
        _scenarios.value = _scenarios.value + scenario
        _selectedScenarioId.value = scenario.id
        persistScenarios()
    }

    fun removeScenario(id: Long) {
        if (_scenarios.value.size <= 1) return
        val remaining = _scenarios.value.filterNot { it.id == id }
        _scenarios.value = remaining
        if (_selectedScenarioId.value == id) {
            _selectedScenarioId.value = remaining.firstOrNull()?.id
        }
        persistScenarios()
    }

    private fun persistScenarios() {
        val scenarios = _scenarios.value
        val selectedId = _selectedScenarioId.value
        viewModelScope.launch {
            try {
                scenarioRepository.save(scenarios, selectedId)
            } catch (_: Exception) {
                // The in-memory scenarios remain usable if persistence is unavailable.
            }
        }
    }

    fun requestPermissions(): Set<String> =
        HealthConnectAccess.requestablePermissions + HealthConnectAccess.READ_BACKGROUND

    fun requestPermissionsWithoutBackground(): Set<String> = HealthConnectAccess.requestablePermissions

    fun requestedPermissionInfos() = HealthConnectAccess.dataPermissions

    private fun readPermissions(): PermissionUiState {
        val missing = HealthConnectAccess.missingData(app)
        val availability = HealthConnectAccess.availability(app)
        return PermissionUiState(
            availability = availability,
            missingData = missing,
            grantedData = HealthConnectAccess.dataPermissions.size - missing.size,
            totalData = HealthConnectAccess.dataPermissions.size,
            hasHistory = HealthConnectAccess.hasHistory(app),
            hasBackground = HealthConnectAccess.hasBackground(app),
            backgroundAvailable = availability == HealthConnectAvailability.AVAILABLE &&
                HealthConnectAccess.backgroundFeatureAvailable(app),
            requestedPermissions = HealthConnectAccess.requestablePermissions + HealthConnectAccess.READ_BACKGROUND,
        )
    }

    private fun buildUiState(
        settings: AppSettings, health: CalculatedHealth, meta: MetaState,
        savedForecasts: List<SavedForecast>, moment: UiMoment,
    ): AppUiState {
        val elapsed = moment.elapsedDayFraction
        val energy = EnergyBalanceEngine.calculate(
            EnergyInput(
                baselineExpenditureKcal = settings.baselineExpenditureKcal,
                intakeTargetKcal = settings.intakeTargetKcal,
                intakeKcal = health.today.nutrition?.kcal,
                additionalExerciseKcal = health.today.activity.activeKcal,
                correctionFactor = settings.correctionFactorClamped,
                elapsedDayFraction = elapsed,
            )
        )

        val historyStart = DailyAggregation.startDay(meta.range, moment.today, health.earliest)
        val history = health.daily.filter { !it.day.isBefore(historyStart) }
        val message = when {
            meta.lastResult != null -> meta.lastResult.message
            settings.lastRefreshMessage.isNotBlank() -> settings.lastRefreshMessage
            settings.lastRefreshMs > 0 -> "Cached Health Connect data"
            else -> "Not synced yet"
        }
        return AppUiState(
            settings = settings,
            today = health.today,
            todayMeals = health.meals,
            daily = health.daily,
            history = history,
            historyRange = meta.range,
            energy = energy,
            weight = health.weight,
            maintenance = health.maintenance,
            body = health.body,
            forecast = health.forecast,
            savedForecasts = savedForecasts,
            latestBmr = health.latestBmr,
            sources = health.sources,
            permissions = meta.permissions,
            refresh = RefreshUiState(
                isRefreshing = meta.refreshing,
                lastSuccessMs = settings.lastRefreshMs,
                message = message,
                failed = settings.lastRefreshFailed,
                lastResult = meta.lastResult,
            ),
            now = moment.instant,
        )
    }

}
