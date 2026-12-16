package se.farmfield.weightline.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import se.farmfield.weightline.WeightlineApplication
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import se.farmfield.weightline.domain.ThemePreference
import se.farmfield.weightline.health.HealthConnectAccess
import se.farmfield.weightline.report.ReportKind
import se.farmfield.weightline.report.ReportPeriod
import se.farmfield.weightline.ui.screens.CalibrationScreen
import se.farmfield.weightline.ui.screens.DashboardScreen
import se.farmfield.weightline.ui.screens.HistoryScreen
import se.farmfield.weightline.ui.screens.MealLogScreen
import se.farmfield.weightline.ui.screens.PredictScreen
import se.farmfield.weightline.ui.screens.ReportArchiveScreen
import se.farmfield.weightline.ui.screens.ReportDetailScreen
import se.farmfield.weightline.ui.screens.ReportNotesScreen
import se.farmfield.weightline.ui.screens.ReportScreen
import se.farmfield.weightline.ui.screens.SettingsScreen
import se.farmfield.weightline.ui.theme.WeightlineTheme

private data class MainDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val mainDestinations = listOf(
    MainDestination("today", "Today", Icons.Outlined.Home),
    MainDestination("forecast", "Forecast", Icons.Outlined.Timeline),
    MainDestination("report", "Report", Icons.Outlined.Description),
    MainDestination("history", "History", Icons.AutoMirrored.Outlined.ShowChart),
    MainDestination("settings", "Settings", Icons.Outlined.Settings),
)

@Composable
fun WeightlineApp() {
    val context = LocalContext.current
    val application = context.applicationContext as WeightlineApplication
    val viewModel: AppViewModel = viewModel(
        factory = viewModelFactory {
            initializer { AppViewModel(application) }
        }
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dashboardState by viewModel.dashboardState.collectAsStateWithLifecycle()
    val reportViewModel: ReportViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ReportViewModel(application) }
        }
    )
    val reportState by reportViewModel.uiState.collectAsStateWithLifecycle()
    val scenarios by viewModel.scenarios.collectAsStateWithLifecycle()
    val selectedScenarioId by viewModel.selectedScenarioId.collectAsStateWithLifecycle()
    val predictionPeriod by viewModel.predictionPeriod.collectAsStateWithLifecycle()

    val themePreference = state?.settings?.theme ?: ThemePreference.DARK
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract(),
    ) {
        viewModel.onPermissionsResult()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onAppResumed()
        reportViewModel.setForeground(true)
        reportViewModel.refreshLocalFileIfIdle()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.onAppPaused()
        reportViewModel.setForeground(false)
    }

    WeightlineTheme(preference = themePreference) {
        val loaded = state
        if (loaded == null) {
            LoadingScreen()
        } else {
            AppContent(
                state = loaded,
                dashboardState = dashboardState ?: loaded,
                onDashboardDay = viewModel::moveDashboardDay,
                onDashboardToday = viewModel::showDashboardToday,
                scenarios = scenarios,
                selectedScenarioId = selectedScenarioId,
                predictionPeriod = predictionPeriod,
                reportState = reportState,
                onRefresh = { viewModel.refresh() },
                onReloadHistory = { viewModel.refresh(forceFullHistory = true) },
                onRequestPermissions = {
                    runCatching { permissionLauncher.launch(viewModel.requestPermissions()) }
                        .onFailure {
                            // Some Health Connect versions do not accept the background permission
                            // in the permission contract. Retry with the data permissions only.
                            runCatching { permissionLauncher.launch(viewModel.requestPermissionsWithoutBackground()) }
                                .onFailure {
                                    Toast.makeText(context, "Health Connect permission screen is unavailable", Toast.LENGTH_LONG).show()
                                }
                        }
                },
                onOpenHealthConnect = {
                    runCatching { context.startActivity(HealthConnectAccess.openHealthConnectOrStore(context)) }
                        .onFailure { Toast.makeText(context, "Health Connect is not available", Toast.LENGTH_LONG).show() }
                },
                onHistoryRange = viewModel::setHistoryRange,
                onSelectScenario = viewModel::selectScenario,
                onUpdateScenario = viewModel::updateScenario,
                onAddScenario = viewModel::addScenario,
                onRemoveScenario = viewModel::removeScenario,
                onPredictionPeriod = viewModel::setPredictionPeriod,
                onEnsureScenario = viewModel::ensureScenarioInitialized,
                onUseRecentData = viewModel::useRecentDataForSelected,
                onSaveSettings = viewModel::saveSettings,
                onResetStart = viewModel::resetProgressStart,
                onReportPeriod = reportViewModel::setPeriod,
                onSaveReportNote = reportViewModel::saveNote,
                onDeleteReportNote = reportViewModel::deleteNote,
                onGenerateReport = { kind, draft -> reportViewModel.generate(kind, loaded, draft) },
                onReportCancel = reportViewModel::cancel,
                onChatGptSignIn = reportViewModel::signIn,
                onChatGptTest = reportViewModel::test,
                onChatGptDisconnect = reportViewModel::disconnect,
                onZeppConnect = reportViewModel::connectZepp,
                onZeppDisconnect = reportViewModel::disconnectZepp,
                onLocalFileChosen = reportViewModel::acceptLocalFile,
                onForgetLocalFile = reportViewModel::forgetLocalFile,
                onRefreshLocalFile = reportViewModel::checkLocalFileAgain,
                onConsumeNewReport = reportViewModel::consumeNewReport,
                onLoadReport = reportViewModel::reportById,
                onDeleteReports = reportViewModel::deleteReports,
            )
        }
    }
}

@Composable
private fun AppContent(
    state: AppUiState,
    dashboardState: AppUiState,
    onDashboardDay: (Long) -> Unit,
    onDashboardToday: () -> Unit,
    scenarios: List<se.farmfield.weightline.domain.PredictionScenario>,
    selectedScenarioId: Long?,
    predictionPeriod: se.farmfield.weightline.domain.PredictionPeriod,
    reportState: ReportUiState,
    onRefresh: () -> Unit,
    onReloadHistory: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenHealthConnect: () -> Unit,
    onHistoryRange: (se.farmfield.weightline.domain.HistoryRange) -> Unit,
    onSelectScenario: (Long) -> Unit,
    onUpdateScenario: (se.farmfield.weightline.domain.PredictionScenario) -> Unit,
    onAddScenario: () -> Unit,
    onRemoveScenario: (Long) -> Unit,
    onPredictionPeriod: (se.farmfield.weightline.domain.PredictionPeriod) -> Unit,
    onEnsureScenario: (AppUiState) -> Unit,
    onUseRecentData: (AppUiState) -> Unit,
    onSaveSettings: (se.farmfield.weightline.domain.AppSettings) -> Unit,
    onResetStart: () -> Unit,
    onReportPeriod: (ReportPeriod) -> Unit,
    onSaveReportNote: (String?, java.time.LocalDate?, String, (Boolean) -> Unit) -> Unit,
    onDeleteReportNote: (String) -> Unit,
    onGenerateReport: (ReportKind, String?) -> Unit,
    onReportCancel: () -> Unit,
    onChatGptSignIn: () -> Unit,
    onChatGptTest: () -> Unit,
    onChatGptDisconnect: () -> Unit,
    onZeppConnect: (String, String, String) -> Unit,
    onZeppDisconnect: () -> Unit,
    onLocalFileChosen: (Uri) -> Unit,
    onForgetLocalFile: () -> Unit,
    onRefreshLocalFile: () -> Unit,
    onConsumeNewReport: () -> Unit,
    onLoadReport: (String) -> se.farmfield.weightline.report.SavedReport?,
    onDeleteReports: (Set<String>) -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route
    val showBottomBar = route == null || mainDestinations.any { it.route == route }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        mainDestinations.forEach { destination ->
                            NavigationBarItem(
                                selected = route == destination.route,
                                onClick = {
                                    navController.navigate(destination.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(destination.icon, contentDescription = null) },
                                label = { Text(destination.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (showBottomBar) innerPadding.calculateBottomPadding() else 0.dp),
        ) {
            NavHost(
                navController = navController,
                startDestination = "today",
                modifier = Modifier.fillMaxSize(),
            ) {
                composable("today") {
                    DashboardScreen(
                        state = dashboardState,
                        canGoBack = dashboardState.today.day > (state.daily.minOfOrNull { it.day } ?: state.today.day),
                        canGoForward = dashboardState.today.day < state.today.day,
                        onPreviousDay = { onDashboardDay(-1) },
                        onNextDay = { onDashboardDay(1) },
                        onToday = onDashboardToday,
                        onRefresh = onRefresh,
                        onRequestPermissions = onRequestPermissions,
                        onOpenHealthConnect = onOpenHealthConnect,
                        onOpenCalibration = { navController.navigate("calibration") },
                        onOpenMealLog = { navController.navigate("meal-log") },
                    )
                }
                composable("meal-log") {
                    MealLogScreen(
                        state = dashboardState,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable("history") {
                    HistoryScreen(
                        state = state,
                        onRangeSelected = onHistoryRange,
                        onRefresh = onRefresh,
                    )
                }
                composable("report") {
                    ReportScreen(
                        state = state,
                        reportState = reportState,
                        onPeriodSelected = onReportPeriod,
                        onOpenNotes = { navController.navigate("notes") },
                        onSaveNote = onSaveReportNote,
                        onGenerate = onGenerateReport,
                        onCancel = onReportCancel,
                        onOpenSettings = {
                            navController.navigate("settings") {
                                launchSingleTop = true
                            }
                        },
                        onOpenReport = { id -> navController.navigate("report/$id") },
                        onOpenArchive = { navController.navigate("reports") },
                        onConsumeNewReport = onConsumeNewReport,
                    )
                }
                composable("reports") {
                    ReportArchiveScreen(
                        reports = reportState.reports,
                        status = reportState.archiveStatus,
                        warning = reportState.archiveWarning,
                        onOpenReport = { id -> navController.navigate("report/$id") },
                        onDeleteReports = onDeleteReports,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable("notes") {
                    ReportNotesScreen(
                        notes = reportState.notes,
                        onSave = onSaveReportNote,
                        onDelete = onDeleteReportNote,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(
                    route = "report/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType }),
                ) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    var report by remember(id) { mutableStateOf<se.farmfield.weightline.report.SavedReport?>(null) }
                    var loading by remember(id) { mutableStateOf(true) }
                    LaunchedEffect(id) {
                        report = withContext(Dispatchers.IO) { onLoadReport(id) }
                        loading = false
                    }
                    ReportDetailScreen(
                        report = report,
                        loading = loading,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable("forecast") {
                    PredictScreen(
                        state = state,
                        scenarios = scenarios,
                        selectedScenarioId = selectedScenarioId,
                        period = predictionPeriod,
                        onSelectScenario = onSelectScenario,
                        onUpdateScenario = onUpdateScenario,
                        onAddScenario = onAddScenario,
                        onRemoveScenario = onRemoveScenario,
                        onPeriodSelected = onPredictionPeriod,
                        onEnsureScenario = { onEnsureScenario(state) },
                        onUseRecentData = { onUseRecentData(state) },
                        onOpenCalibration = { navController.navigate("calibration") },
                    )
                }
                composable("settings") {
                    SettingsScreen(
                        state = state,
                        reportState = reportState,
                        onChatGptSignIn = onChatGptSignIn,
                        onChatGptTest = onChatGptTest,
                        onChatGptDisconnect = onChatGptDisconnect,
                        onChatGptCancel = onReportCancel,
                        onZeppConnect = onZeppConnect,
                        onZeppDisconnect = onZeppDisconnect,
                        onLocalFileChosen = onLocalFileChosen,
                        onForgetLocalFile = onForgetLocalFile,
                        onRefreshLocalFile = onRefreshLocalFile,
                        onSave = onSaveSettings,
                        onRefresh = onRefresh,
                        onReloadHistory = onReloadHistory,
                        onRequestPermissions = onRequestPermissions,
                        onOpenHealthConnect = onOpenHealthConnect,
                        onResetStart = onResetStart,
                    )
                }
                composable("calibration") {
                    CalibrationScreen(
                        state = state,
                        onBack = { navController.popBackStack() },
                        onOpenSettings = {
                            navController.navigate("settings") {
                                popUpTo("calibration") { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                    )
                }
            }
            // Keep scrolling content from showing through the transparent status bar.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding())
                    .background(MaterialTheme.colorScheme.background),
            )
        }
    }
}

@Composable
private fun LoadingScreen() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Text(
                    text = "Loading local data…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
        }
    }
}
