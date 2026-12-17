package se.farmfield.weightline.ui.screens

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import se.farmfield.weightline.domain.AppSettings
import se.farmfield.weightline.domain.OperatingMode
import se.farmfield.weightline.domain.Sex
import se.farmfield.weightline.domain.SourceInfo
import se.farmfield.weightline.domain.ThemePreference
import se.farmfield.weightline.health.HealthConnectAccess
import se.farmfield.weightline.health.HealthConnectAvailability
import se.farmfield.weightline.report.LocalWorkbookReportSource
import se.farmfield.weightline.ui.AppUiState
import se.farmfield.weightline.ui.Fmt
import se.farmfield.weightline.ui.LocalFileUiState
import se.farmfield.weightline.ui.ReportUiState
import se.farmfield.weightline.ui.components.ChoiceRow
import se.farmfield.weightline.ui.components.InfoNote
import se.farmfield.weightline.ui.components.MetricText
import se.farmfield.weightline.ui.components.RefreshAction
import se.farmfield.weightline.ui.components.ScreenHeader
import se.farmfield.weightline.ui.components.SectionCard
import se.farmfield.weightline.ui.components.SectionLabel
import se.farmfield.weightline.ui.theme.WeightlineTheme
import se.farmfield.weightline.widget.WeightWidgetProvider
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    state: AppUiState,
    reportState: ReportUiState,
    onChatGptSignIn: () -> Unit,
    onChatGptTest: () -> Unit,
    onChatGptDisconnect: () -> Unit,
    onChatGptCancel: () -> Unit,
    onZeppConnect: (String, String, String) -> Unit,
    onZeppDisconnect: () -> Unit,
    onLocalFileChosen: (Uri) -> Unit,
    onForgetLocalFile: () -> Unit,
    onRefreshLocalFile: () -> Unit,
    onSave: (AppSettings) -> Unit,
    onRefresh: () -> Unit,
    onReloadHistory: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenHealthConnect: () -> Unit,
    onResetStart: () -> Unit,
) {
    val context = LocalContext.current
    val localFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) onLocalFileChosen(uri)
    }
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var draft by remember { mutableStateOf(SettingsDraft.from(state.settings)) }
    var saved by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val validation = remember(draft, state.settings) { draft.validate(state.settings) }
    val errors = validation.errors

    LaunchedEffect(saved) {
        if (saved) {
            delay(2_500)
            saved = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topInset + 10.dp,
                bottom = 36.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ScreenHeader(
                    title = "Settings",
                    subtitle = if (saved) "Changes saved" else "Targets, Health Connect and widget behaviour",
                    actions = {
                        RefreshAction(state.refresh.isRefreshing, onRefresh)
                        TextButton(
                            onClick = {
                                validation.settings?.let {
                                    onSave(it)
                                    saved = true
                                }
                            },
                            enabled = validation.settings != null,
                        ) {
                            Text("Save")
                        }
                    },
                )
            }

            item {
                HealthAccessCard(
                    state = state,
                    onRequestPermissions = onRequestPermissions,
                    onOpenHealthConnect = onOpenHealthConnect,
                )
            }

            item {
                SectionCard(
                    title = "Connections",
                    subtitle = "Optional report services. The health pages stay local.",
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ChatGPT",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = when {
                                    !reportState.initialized -> "Checking saved session…"
                                    reportState.signedIn -> "Connected on this device"
                                    else -> "Not connected"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (reportState.signedIn) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onChatGptTest,
                                    enabled = reportState.initialized && !reportState.busy,
                                ) {
                                    Text("Test")
                                }
                                OutlinedButton(
                                    onClick = onChatGptDisconnect,
                                    enabled = reportState.initialized && !reportState.busy,
                                ) {
                                    Text("Disconnect")
                                }
                            }
                        } else {
                            Button(
                                onClick = onChatGptSignIn,
                                enabled = reportState.initialized && !reportState.busy,
                            ) {
                                Text("Connect")
                            }
                        }
                    }
                    if (reportState.busy) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = reportState.status,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        TextButton(onClick = onChatGptCancel) {
                            Text("Cancel")
                        }
                    } else {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = reportState.status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    reportState.error?.let { error ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Sign-in is experimental. Connections are used for sign-in and " +
                            "reports you request; there is no background cloud collection.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Reports read the local Health Connect cache, or the local Health Bridge Public workbook when a health file is selected. " +
                            "Zepp workout detail and sleep support a condensed cardio assessment. Your local notes, the selected health record and " +
                            "Zepp evidence are sent to ChatGPT only when you generate.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                LocalHealthFileCard(
                    localFile = reportState.localFile,
                    busy = reportState.busy,
                    onChoose = {
                        runCatching { localFileLauncher.launch(LocalWorkbookReportSource.openIntent()) }
                            .onFailure { Toast.makeText(context, "No document picker is available.", Toast.LENGTH_LONG).show() }
                    },
                    onForget = onForgetLocalFile,
                    onRefresh = onRefreshLocalFile,
                )
            }
            item {
                ZeppConnectionCard(reportState, onZeppConnect, onZeppDisconnect)
            }

            item {
                SourcesCard(
                    state = state,
                    draft = draft,
                    onChange = { draft = it },
                )
            }

            item {
                SectionCard(
                    title = "Profile",
                    subtitle = "Stored locally. Basal expenditure remains an independent setting.",
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField(
                            label = "Age",
                            value = draft.age,
                            onValueChange = { draft = draft.copy(age = it) },
                            error = errors["age"],
                            modifier = Modifier.weight(1f),
                            keyboardType = KeyboardType.Number,
                        )
                        NumberField(
                            label = "Height",
                            value = draft.height,
                            onValueChange = { draft = draft.copy(height = it) },
                            error = errors["height"],
                            modifier = Modifier.weight(1f),
                            suffix = "cm",
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    SectionLabel("Sex")
                    Spacer(Modifier.height(6.dp))
                    ChoiceRow(
                        options = listOf(
                            "Female" to (draft.sex == Sex.FEMALE),
                            "Male" to (draft.sex == Sex.MALE),
                            "Other" to (draft.sex == Sex.OTHER),
                        ),
                        onSelectIndex = {
                            draft = draft.copy(
                                sex = when (it) {
                                    0 -> Sex.FEMALE
                                    1 -> Sex.MALE
                                    else -> Sex.OTHER
                                }
                            )
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField(
                            label = "Target weight",
                            value = draft.targetWeight,
                            onValueChange = { draft = draft.copy(targetWeight = it) },
                            error = errors["targetWeight"],
                            modifier = Modifier.weight(1f),
                            suffix = "kg",
                        )
                        NumberField(
                            label = "Fallback weight",
                            value = draft.fallbackWeight,
                            onValueChange = { draft = draft.copy(fallbackWeight = it) },
                            error = errors["fallbackWeight"],
                            modifier = Modifier.weight(1f),
                            suffix = "kg",
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Current weight is read from Health Connect. " +
                            (if (state.weight.usingFallback) {
                                "No weight record is available, so the fallback is used and labelled as manual."
                            } else {
                                "Latest record: ${Fmt.kg(state.weight.currentKg)} ${state.weight.currentTime?.let { "· ${Fmt.relativeTime(it)}" } ?: ""}."
                            }),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SectionCard(
                    title = "Energy targets",
                    subtitle = "Nutrition goals never increase with exercise.",
                ) {
                    SectionLabel("Operating mode")
                    Spacer(Modifier.height(6.dp))
                    ChoiceRow(
                        options = listOf(
                            "Weight loss" to (draft.operatingMode == OperatingMode.LOSS),
                            "Maintenance" to (draft.operatingMode == OperatingMode.MAINTENANCE),
                        ),
                        onSelectIndex = {
                            draft = draft.copy(
                                operatingMode = if (it == 0) OperatingMode.LOSS else OperatingMode.MAINTENANCE
                            )
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    NumberField(
                        label = "Baseline daily maintenance expenditure",
                        value = draft.baseline,
                        onValueChange = { draft = draft.copy(baseline = it) },
                        error = errors["baseline"],
                        suffix = "kcal",
                    )
                    Spacer(Modifier.height(12.dp))
                    NumberField(
                        label = "Daily calorie intake target",
                        value = draft.intake,
                        onValueChange = { draft = draft.copy(intake = it) },
                        error = errors["intake"],
                        suffix = "kcal",
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField(
                            label = "Preferred deficit low",
                            value = draft.deficitLow,
                            onValueChange = { draft = draft.copy(deficitLow = it) },
                            error = errors["deficitLow"],
                            modifier = Modifier.weight(1f),
                            suffix = "kcal",
                        )
                        NumberField(
                            label = "Preferred deficit high",
                            value = draft.deficitHigh,
                            onValueChange = { draft = draft.copy(deficitHigh = it) },
                            error = errors["deficitHigh"],
                            modifier = Modifier.weight(1f),
                            suffix = "kcal",
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    NumberField(
                        label = "Exercise expenditure correction factor",
                        value = draft.correctionPercent,
                        onValueChange = { draft = draft.copy(correctionPercent = it) },
                        error = errors["correction"],
                        suffix = "%",
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Baseline and correction are independent. Changing exercise cannot raise the food allowance. " +
                            "Preferred deficits are context only, not an automatic setting.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SectionCard(
                    title = "Macronutrients",
                    subtitle = "Fixed daily targets in grams",
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(
                            label = "Protein",
                            value = draft.protein,
                            onValueChange = { draft = draft.copy(protein = it) },
                            error = errors["protein"],
                            modifier = Modifier.weight(1f),
                            suffix = "g",
                        )
                        NumberField(
                            label = "Carbs",
                            value = draft.carbs,
                            onValueChange = { draft = draft.copy(carbs = it) },
                            error = errors["carbs"],
                            modifier = Modifier.weight(1f),
                            suffix = "g",
                        )
                        NumberField(
                            label = "Fat",
                            value = draft.fat,
                            onValueChange = { draft = draft.copy(fat = it) },
                            error = errors["fat"],
                            modifier = Modifier.weight(1f),
                            suffix = "g",
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    val macroKcal = validation.macroKcal
                    Text(
                        text = if (macroKcal != null) {
                            "Macro targets total ${Fmt.kcal(macroKcal)}. These are user-configurable values, not medical recommendations."
                        } else {
                            "Enter valid gram targets to see the macro energy total."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SectionCard(
                    title = "Maintenance range",
                    subtitle = "Used only in maintenance mode; seven-day average is monitored.",
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField(
                            label = "Lower threshold",
                            value = draft.maintenanceLow,
                            onValueChange = { draft = draft.copy(maintenanceLow = it) },
                            error = errors["maintenanceLow"],
                            modifier = Modifier.weight(1f),
                            suffix = "kg",
                        )
                        NumberField(
                            label = "Upper threshold",
                            value = draft.maintenanceHigh,
                            onValueChange = { draft = draft.copy(maintenanceHigh = it) },
                            error = errors["maintenanceHigh"],
                            modifier = Modifier.weight(1f),
                            suffix = "kg",
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Temporary water-weight fluctuations do not change targets automatically. " +
                            "Informational warnings appear when the seven-day trend stays outside the range.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SectionCard(title = "Appearance") {
                    ChoiceRow(
                        options = listOf(
                            "System" to (draft.theme == ThemePreference.SYSTEM),
                            "Light" to (draft.theme == ThemePreference.LIGHT),
                            "Dark" to (draft.theme == ThemePreference.DARK),
                        ),
                        onSelectIndex = {
                            draft = draft.copy(
                                theme = when (it) {
                                    0 -> ThemePreference.SYSTEM
                                    1 -> ThemePreference.LIGHT
                                    else -> ThemePreference.DARK
                                }
                            )
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "The home-screen widget follows the system theme.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                WidgetCard(
                    state = state,
                    onOpenHealthConnect = onOpenHealthConnect,
                    onAddWidget = {
                        val manager = AppWidgetManager.getInstance(context)
                        if (manager.isRequestPinAppWidgetSupported) {
                            manager.requestPinAppWidget(
                                ComponentName(context, WeightWidgetProvider::class.java),
                                null,
                                null,
                            )
                        }
                    },
                )
            }

            item {
                SectionCard(
                    title = "History and local cache",
                    subtitle = "Health Connect is read only when you refresh",
                ) {
                    Text(
                        text = "The app caches health records locally so charts and the widget can render without network access. " +
                            "Up to three years of weight and nutrition history is requested when available; activity backfill is limited to about 13 months to keep refresh work reasonable.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onReloadHistory,
                            shape = RoundedCornerShape(14.dp),
                            enabled = !state.refresh.isRefreshing,
                        ) {
                            Text("Reload all history")
                        }
                        OutlinedButton(
                            onClick = { confirmReset = true },
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text("Reset progress start")
                        }
                    }
                    if (state.latestBmr != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Health Connect BMR reference: ${Fmt.kcal(state.latestBmr.kcalPerDay)} " +
                                "· source ${Fmt.sourceLabel(context, state.latestBmr.source)}. " +
                                "The deficit uses your configurable baseline instead.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                if (validation.settings == null) {
                    InfoNote(
                        text = "Some values need attention before saving. Check the fields marked in red.",
                        warning = true,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = {
                        validation.settings?.let {
                            onSave(it)
                            saved = true
                        }
                    },
                    enabled = validation.settings != null,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text("Save settings")
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "These are user-configurable targets, not medical advice. Changes update the dashboard and widget immediately.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset progress start?") },
            text = {
                Text(
                    "The starting weight will be set to the latest measured weight (or the manual fallback) from today. " +
                        "This changes total weight lost and progress toward target; it does not change any health records."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        onResetStart()
                    }
                ) {
                    Text("Reset")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun LocalHealthFileCard(
    localFile: LocalFileUiState,
    busy: Boolean,
    onChoose: () -> Unit,
    onForget: () -> Unit,
    onRefresh: () -> Unit,
) {
    SectionCard(
        title = "Local health file",
        subtitle = "Health Bridge Public .xlsx · read-only",
    ) {
        if (localFile.selected) {
            Text(
                text = localFile.name.ifBlank { LocalWorkbookReportSource.DEFAULT_NAME },
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Last modified: ${localFile.lastModified.ifBlank { "unavailable" }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            if (localFile.checking) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = localFile.status.ifBlank { "Checking the selected file…" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    text = localFile.error ?: localFile.status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (localFile.error != null || !localFile.valid) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onChoose, enabled = !busy && !localFile.checking) { Text("Change file") }
                OutlinedButton(onClick = onForget, enabled = !busy && !localFile.checking) { Text("Forget file") }
                TextButton(onClick = onRefresh, enabled = !busy && !localFile.checking) { Text("Check again") }
            }
        } else {
            Text(
                text = "Choose the workbook written by Health Bridge Public (default Health Bridge.xlsx). " +
                    "Weight Line Public only reads the selected file and never modifies it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (localFile.error != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = localFile.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onChoose, enabled = !busy && !localFile.checking) { Text("Choose file") }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Reports use Daily, Measurements and Workouts. Weekly and Read Me are ignored. " +
                "Labs, lab context and shared notes are unavailable in the public workbook. " +
                "Without a chosen file, reports use the local Health Connect cache.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HealthAccessCard(
    state: AppUiState,
    onRequestPermissions: () -> Unit,
    onOpenHealthConnect: () -> Unit,
) {
    val permissions = state.permissions
    SectionCard(
        title = "Health Connect",
        subtitle = "Read-only · local cache",
    ) {
        when (permissions.availability) {
            HealthConnectAvailability.AVAILABLE -> {
                Text(
                    text = "${permissions.grantedData} of ${permissions.totalData} data permissions granted",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "History permission: ${if (permissions.hasHistory) "granted" else "not granted"} · " +
                        "Background permission: ${if (permissions.hasBackground) "granted" else "not granted"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (permissions.missingData.isNotEmpty()) {
                    val names = HealthConnectAccess.dataPermissions
                        .filter { it.permission in permissions.missingData }
                        .joinToString(", ") { it.label }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Missing: $names",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onRequestPermissions, shape = RoundedCornerShape(14.dp)) {
                        Text("Review access")
                    }
                    OutlinedButton(onClick = onOpenHealthConnect, shape = RoundedCornerShape(14.dp)) {
                        Text("Open Health Connect")
                    }
                }
            }
            HealthConnectAvailability.UPDATE_REQUIRED -> {
                Text("Health Connect needs an update before data can be read.")
                Spacer(Modifier.height(10.dp))
                Button(onClick = onOpenHealthConnect) { Text("Open store") }
            }
            HealthConnectAvailability.UNAVAILABLE -> {
                Text("Health Connect is not available on this device.")
                Spacer(Modifier.height(10.dp))
                Button(onClick = onOpenHealthConnect) { Text("Open Health Connect") }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = state.refresh.message,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = Fmt.lastUpdated(state.refresh.lastSuccessMs),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SourcesCard(
    state: AppUiState,
    draft: SettingsDraft,
    onChange: (SettingsDraft) -> Unit,
) {
    SectionCard(
        title = "Preferred data sources",
        subtitle = "Useful when more than one app writes the same records",
    ) {
        SourceDropdown(
            label = "Nutrition",
            selectedPackage = draft.nutritionSource,
            autoDescription = "Auto · de-duplicates mirrored meals",
            sources = state.sources.nutrition,
            onSelect = { onChange(draft.copy(nutritionSource = it)) },
        )
        Spacer(Modifier.height(12.dp))
        SourceDropdown(
            label = "Activity",
            selectedPackage = draft.activitySource,
            autoDescription = "Auto · one source per metric",
            sources = state.sources.activity,
            onSelect = { onChange(draft.copy(activitySource = it)) },
        )
        Spacer(Modifier.height(12.dp))
        SourceDropdown(
            label = "Weight & body composition",
            selectedPackage = draft.weightSource,
            autoDescription = "Auto · latest record per day",
            sources = state.sources.weight,
            onSelect = { onChange(draft.copy(weightSource = it)) },
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Auto mode avoids adding the same walking, workout or meal twice when multiple apps mirror Health Connect data.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SourceDropdown(
    label: String,
    selectedPackage: String,
    autoDescription: String,
    sources: List<SourceInfo>,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = if (selectedPackage.isBlank()) {
        autoDescription
    } else {
        sources.firstOrNull { it.packageName == selectedPackage }?.label ?: selectedPackage
    }
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    selectedLabel,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.widthIn(min = 240.dp, max = 360.dp),
            ) {
                DropdownMenuItem(
                    text = { Text(autoDescription) },
                    onClick = {
                        onSelect("")
                        expanded = false
                    },
                )
                sources.forEach { source ->
                    DropdownMenuItem(
                        text = {
                            Row {
                                Text(source.label, modifier = Modifier.weight(1f))
                                Text(
                                    "${source.recordCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        onClick = {
                            onSelect(source.packageName)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun WidgetCard(
    state: AppUiState,
    onOpenHealthConnect: () -> Unit,
    onAddWidget: () -> Unit,
) {
    val permissions = state.permissions
    SectionCard(
        title = "Home-screen widget",
        subtitle = "Manual refresh only · no periodic polling",
    ) {
        Text(
            text = "Compact and expanded layouts show weight, calories, projected deficit, macros and a short forecast. " +
                "Automatic updates are disabled; tap the refresh icon on the widget to update from Health Connect.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (!permissions.backgroundAvailable) {
                "This Health Connect version does not support background reads. The widget shows cached values and marks when a refresh cannot run."
            } else if (permissions.hasBackground) {
                "Background read access is granted. The widget can refresh from Health Connect when you tap refresh."
            } else {
                "Background read access is not granted. Tapping refresh will mark the widget as unable to update until access is allowed in Health Connect settings."
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (permissions.backgroundAvailable && !permissions.hasBackground) {
                WeightlineTheme.colors.warning
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onAddWidget, shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Outlined.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Add widget")
            }
            if (permissions.backgroundAvailable && !permissions.hasBackground) {
                OutlinedButton(onClick = onOpenHealthConnect, shape = RoundedCornerShape(14.dp)) {
                    Text("Background access")
                }
            }
        }
    }
}

@Composable
private fun NumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String?,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    keyboardType: KeyboardType = KeyboardType.Decimal,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { next ->
            onValueChange(
                next.filter { it.isDigit() || it == '.' || it == ',' || it == '-' }
            )
        },
        label = { Text(label) },
        isError = error != null,
        supportingText = if (error != null) {
            { Text(error) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        singleLine = true,
        suffix = suffix?.let { { Text(it) } },
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth(),
    )
}

private data class SettingsDraft(
    val age: String,
    val height: String,
    val sex: Sex,
    val fallbackWeight: String,
    val targetWeight: String,
    val baseline: String,
    val intake: String,
    val deficitLow: String,
    val deficitHigh: String,
    val protein: String,
    val carbs: String,
    val fat: String,
    val correctionPercent: String,
    val operatingMode: OperatingMode,
    val maintenanceLow: String,
    val maintenanceHigh: String,
    val theme: ThemePreference,
    val nutritionSource: String,
    val activitySource: String,
    val weightSource: String,
) {
    companion object {
        fun from(settings: AppSettings) = SettingsDraft(
            age = settings.age.toString(),
            height = settings.heightCm.pretty(),
            sex = settings.sex,
            fallbackWeight = settings.fallbackWeightKg.pretty(),
            targetWeight = settings.targetWeightKg.pretty(),
            baseline = settings.baselineExpenditureKcal.pretty(),
            intake = settings.intakeTargetKcal.pretty(),
            deficitLow = settings.preferredDeficitLowKcal.pretty(),
            deficitHigh = settings.preferredDeficitHighKcal.pretty(),
            protein = settings.proteinTargetG.pretty(),
            carbs = settings.carbsTargetG.pretty(),
            fat = settings.fatTargetG.pretty(),
            correctionPercent = (settings.exerciseCorrectionFactor * 100.0).roundToInt().toString(),
            operatingMode = settings.operatingMode,
            maintenanceLow = settings.maintenanceLowerKg.pretty(),
            maintenanceHigh = settings.maintenanceUpperKg.pretty(),
            theme = settings.theme,
            nutritionSource = settings.preferredNutritionSource,
            activitySource = settings.preferredActivitySource,
            weightSource = settings.preferredWeightSource,
        )

        private fun Double.pretty(): String =
            if (this % 1.0 == 0.0) toInt().toString() else toString().trimEnd('0').trimEnd('.')
    }

    fun validate(base: AppSettings): Validation {
        val errors = mutableMapOf<String, String>()
        val ages = age.toIntOrNull()
        val heights = height.number()
        val fallbacks = fallbackWeight.number()
        val targets = targetWeight.number()
        val baselines = baseline.number()
        val intakes = intake.number()
        val lows = deficitLow.number()
        val highs = deficitHigh.number()
        val proteins = protein.number()
        val carbsValue = carbs.number()
        val fatValue = fat.number()
        val correction = correctionPercent.number()
        val maintLow = maintenanceLow.number()
        val maintHigh = maintenanceHigh.number()

        if (ages == null || ages !in 18..120) errors["age"] = "18–120"
        if (heights == null || heights !in 100.0..250.0) errors["height"] = "100–250 cm"
        if (fallbacks == null || fallbacks !in 30.0..300.0) errors["fallbackWeight"] = "30–300 kg"
        if (targets == null || targets !in 30.0..300.0) errors["targetWeight"] = "30–300 kg"
        if (baselines == null || baselines !in 800.0..6_000.0) errors["baseline"] = "800–6,000 kcal"
        if (intakes == null || intakes !in 400.0..6_000.0) errors["intake"] = "400–6,000 kcal"
        if (lows == null || lows !in 0.0..3_000.0) errors["deficitLow"] = "0–3,000 kcal"
        if (highs == null || highs !in 0.0..3_000.0) errors["deficitHigh"] = "0–3,000 kcal"
        if (lows != null && highs != null && lows > highs) errors["deficitHigh"] = "Must be ≥ low"
        if (proteins == null || proteins !in 0.0..1_000.0) errors["protein"] = "0–1,000 g"
        if (carbsValue == null || carbsValue !in 0.0..1_500.0) errors["carbs"] = "0–1,500 g"
        if (fatValue == null || fatValue !in 0.0..1_000.0) errors["fat"] = "0–1,000 g"
        if (correction == null || correction !in 25.0..250.0) errors["correction"] = "25–250%"
        if (maintLow == null || maintLow !in 30.0..300.0) errors["maintenanceLow"] = "30–300 kg"
        if (maintHigh == null || maintHigh !in 30.0..300.0) errors["maintenanceHigh"] = "30–300 kg"
        if (maintLow != null && maintHigh != null && maintLow >= maintHigh) {
            errors["maintenanceHigh"] = "Must be above lower threshold"
        }

        val macroKcal = if (proteins != null && carbsValue != null && fatValue != null) {
            proteins * 4.0 + carbsValue * 4.0 + fatValue * 9.0
        } else null

        if (errors.isNotEmpty()) return Validation(null, errors, macroKcal)
        return Validation(
            settings = base.copy(
                age = ages!!,
                heightCm = heights!!,
                sex = sex,
                fallbackWeightKg = fallbacks!!,
                targetWeightKg = targets!!,
                baselineExpenditureKcal = baselines!!,
                intakeTargetKcal = intakes!!,
                preferredDeficitLowKcal = lows!!,
                preferredDeficitHighKcal = highs!!,
                proteinTargetG = proteins!!,
                carbsTargetG = carbsValue!!,
                fatTargetG = fatValue!!,
                exerciseCorrectionFactor = correction!! / 100.0,
                operatingMode = operatingMode,
                maintenanceLowerKg = maintLow!!,
                maintenanceUpperKg = maintHigh!!,
                theme = theme,
                preferredNutritionSource = nutritionSource,
                preferredActivitySource = activitySource,
                preferredWeightSource = weightSource,
            ),
            errors = emptyMap(),
            macroKcal = macroKcal,
        )
    }

    private fun String.number(): Double? = replace(',', '.').toDoubleOrNull()
}

private data class Validation(
    val settings: AppSettings?,
    val errors: Map<String, String>,
    val macroKcal: Double?,
)
