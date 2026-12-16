package se.farmfield.weightline.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import se.farmfield.weightline.report.ChatGptConnection
import se.farmfield.weightline.report.HealthRecordBuilder
import se.farmfield.weightline.report.LocalReportSnapshot
import se.farmfield.weightline.report.ReportKind
import se.farmfield.weightline.report.ReportNote
import se.farmfield.weightline.report.ReportNoteFormatter
import se.farmfield.weightline.report.ReportPoint
import se.farmfield.weightline.report.ReportSummary
import se.farmfield.weightline.report.ReportPeriod
import se.farmfield.weightline.report.ReportPrompt
import se.farmfield.weightline.report.ReportSnapshotBuilder
import se.farmfield.weightline.report.ReportStore
import se.farmfield.weightline.report.SavedReport
import se.farmfield.weightline.report.ZeppSessionStore
import se.farmfield.weightline.report.LocalWorkbookReportSource
import se.farmfield.weightline.report.ReportSourceException
import se.farmfield.weightline.zepp.ZeppAnalysis
import se.farmfield.weightline.zepp.ZeppClient
import se.farmfield.weightline.zepp.ZeppException
import se.farmfield.weightline.zepp.ZeppReportWindow
import se.farmfield.weightline.zepp.ZeppSleep
import se.farmfield.weightline.zepp.ZeppSleepNight
import se.farmfield.weightline.zepp.shouldReplaceWorkbookSleep
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import kotlin.math.roundToInt

/** State of the user-chosen local Health Bridge Public workbook. */
data class LocalFileUiState(
    val selected: Boolean = false,
    val name: String = "",
    val lastModified: String = "",
    val sheets: Int? = null,
    val dailyRows: Int? = null,
    val timezone: String = "",
    val valid: Boolean = false,
    val checking: Boolean = false,
    val status: String = "No local health file chosen.",
    val error: String? = null,
)

data class ReportUiState(
    val period: ReportPeriod = ReportPeriod.ONE_MONTH,
    val busy: Boolean = false,
    val status: String = "Ready",
    val signedIn: Boolean = false,
    val zeppConnected: Boolean = false,
    val localFile: LocalFileUiState = LocalFileUiState(),
    val notes: List<ReportNote> = emptyList(),
    val lastReport: SavedReport? = null,
    val reports: List<ReportSummary> = emptyList(),
    val newReportId: String? = null,
    val error: String? = null,
    val archiveStatus: String? = null,
    val archiveWarning: Boolean = false,
)

private data class ZeppEvidence(
    val workoutText: String,
    val earliestWorkout: LocalDate?,
    val sleepNights: List<ZeppSleepNight>,
    val hasSelectedWorkout: Boolean,
)

class ReportViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val chatGpt = ChatGptConnection(application)
    private val store = ReportStore(application)
    private val zepp = ZeppClient()
    private val zeppStore = ZeppSessionStore(application)
    private val localWorkbook = LocalWorkbookReportSource(application)
    private var networkJob: Job? = null
    @Volatile private var operation = 0L
    @Volatile private var fileOperation = 0L

    private val _uiState = MutableStateFlow(
        ReportUiState(
            period = store.loadPeriod(),
            signedIn = chatGpt.hasSession(),
            zeppConnected = zeppStore.load() != null,
            localFile = if (localWorkbook.hasFile()) {
                LocalFileUiState(
                    selected = true,
                    name = localWorkbook.selectedName(),
                    checking = true,
                    status = "Checking the selected health file…",
                )
            } else {
                LocalFileUiState()
            },
            notes = runCatching { store.loadNotes() }.getOrDefault(emptyList()),
        )
    )
    val uiState: StateFlow<ReportUiState> = _uiState.asStateFlow()

    init {
        // Reading/decrypting the archive can be nontrivial (especially when it has to rebuild a
        // missing index); keep it off the main thread so first composition is not blocked.
        viewModelScope.launch {
            val reports = runCatching {
                withContext(Dispatchers.IO) { store.list() }
            }.getOrDefault(emptyList())
            val last = runCatching {
                withContext(Dispatchers.IO) { store.load() }
            }.getOrNull()
            _uiState.update { it.copy(reports = reports, lastReport = last) }
        }
        if (localWorkbook.hasFile()) refreshLocalFile()
    }

    fun consumeNewReport() {
        _uiState.update { it.copy(newReportId = null) }
    }

    fun reportById(id: String): SavedReport? = store.load(id)

    fun deleteReports(ids: Set<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val (deleted, reports, last) = withContext(Dispatchers.IO) {
                val deleted = runCatching { store.deleteReports(ids) }.getOrDefault(0)
                val reports = runCatching { store.list() }.getOrDefault(_uiState.value.reports)
                val last = runCatching { store.load() }.getOrNull()
                Triple(deleted, reports, last)
            }
            val message = when {
                deleted == ids.size ->
                    if (ids.size == 1) "Report deleted." else "$deleted reports deleted."
                deleted == 0 -> "No reports were deleted."
                else -> "$deleted of ${ids.size} reports deleted."
            }
            val warning = if (deleted < ids.size) "Some report files could not be removed." else null
            _uiState.update {
                it.copy(
                    reports = reports,
                    lastReport = last,
                    status = message,
                    error = warning,
                    archiveStatus = if (warning == null) message else "$message $warning",
                    archiveWarning = warning != null,
                )
            }
        }
    }

    fun setPeriod(period: ReportPeriod) {
        _uiState.update { it.copy(period = period) }
        store.savePeriod(period)
    }

    fun saveNote(id: String?, date: LocalDate?, text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return true
        val result = runCatching {
            store.saveNote(ReportNote(id = id.orEmpty(), date = date, text = trimmed))
        }
        _uiState.update {
            it.copy(
                notes = runCatching { store.loadNotes() }.getOrDefault(it.notes),
                status = if (result.isSuccess) "Note saved." else "Note could not be saved.",
                error = result.exceptionOrNull()?.message,
            )
        }
        return result.isSuccess
    }

    fun deleteNote(id: String) {
        val result = runCatching { store.deleteNote(id) }
        _uiState.update {
            it.copy(
                notes = runCatching { store.loadNotes() }.getOrDefault(it.notes),
                status = if (result.isSuccess) "Note deleted." else "Note could not be deleted.",
                error = result.exceptionOrNull()?.message,
            )
        }
    }

    fun setForeground(foreground: Boolean) {
        chatGpt.setForeground(foreground)
    }

    fun signIn() {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true, status = "Opening ChatGPT sign-in...", error = null) }
        chatGpt.signIn(listener())
    }

    fun test() {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true, status = "Testing ChatGPT...", error = null) }
        chatGpt.test(listener())
    }

    fun disconnect() {
        chatGpt.disconnect()
        _uiState.update {
            it.copy(
                busy = false,
                signedIn = false,
                status = "ChatGPT session removed from this device.",
                error = null,
            )
        }
    }

    fun cancel() {
        operation++
        zepp.cancel()
        networkJob?.cancel()
        chatGpt.cancelOperation()
        _uiState.update { it.copy(busy = false, status = "Cancelled.", error = null) }
    }

    fun refreshLocalFileIfIdle() {
        if (localWorkbook.hasFile() && !_uiState.value.localFile.checking) refreshLocalFile()
    }

    fun refreshLocalFile() {
        if (!localWorkbook.hasFile()) {
            fileOperation++
            _uiState.update { it.copy(localFile = LocalFileUiState()) }
            return
        }
        val id = ++fileOperation
        val name = localWorkbook.selectedName()
        _uiState.update { state ->
            state.copy(localFile = state.localFile.copy(
                selected = true,
                name = name,
                checking = true,
                status = "Checking the selected health file…",
                error = null,
            ))
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { localWorkbook.inspect() } }
            if (id != fileOperation) return@launch
            applyLocalFileResult(result)
        }
    }

    fun acceptLocalFile(uri: Uri) {
        val previous = _uiState.value.localFile
        val id = ++fileOperation
        _uiState.update { state ->
            state.copy(localFile = previous.copy(
                checking = true,
                status = "Checking the selected health file…",
                error = null,
            ))
        }
        viewModelScope.launch {
            val accepted = withContext(Dispatchers.IO) { runCatching { localWorkbook.accept(uri) } }
            if (id != fileOperation) return@launch
            accepted.onFailure { error ->
                val message = error.message ?: "The selected health file could not be opened."
                _uiState.update { state ->
                    state.copy(localFile = previous.copy(checking = false, status = message, error = message))
                }
                return@launch
            }
            val name = localWorkbook.selectedName()
            _uiState.update { state ->
                state.copy(localFile = LocalFileUiState(
                    selected = true,
                    name = name,
                    checking = true,
                    status = "Checking the selected health file…",
                ))
            }
            val inspected = withContext(Dispatchers.IO) { runCatching { localWorkbook.inspect() } }
            if (id != fileOperation) return@launch
            applyLocalFileResult(inspected)
        }
    }

    fun forgetLocalFile() {
        fileOperation++
        runCatching { localWorkbook.forget() }
        _uiState.update { it.copy(localFile = LocalFileUiState()) }
    }

    private fun applyLocalFileResult(result: Result<se.farmfield.weightline.report.LocalWorkbookInfo>) {
        result.fold(
            onSuccess = { info ->
                _uiState.update { state ->
                    state.copy(localFile = LocalFileUiState(
                        selected = true,
                        name = info.name,
                        lastModified = info.lastModifiedLabel,
                        sheets = info.sheets.size,
                        dailyRows = info.dailyRows,
                        timezone = info.timezone,
                        valid = true,
                        checking = false,
                        status = "Valid: Daily sheet found (${info.dailyRows} data rows, ${info.sheets.size} sheets, timezone ${info.timezone}).",
                    ))
                }
            },
            onFailure = { error ->
                val message = error.message ?: "The local health file could not be read."
                _uiState.update { state ->
                    val previous = state.localFile
                    state.copy(localFile = LocalFileUiState(
                        selected = true,
                        name = previous.name.ifBlank { localWorkbook.selectedName() },
                        lastModified = previous.lastModified,
                        valid = false,
                        checking = false,
                        status = message,
                        error = message,
                    ))
                }
            },
        )
    }

    fun connectZepp(email: String, password: String, country: String) {
        if (_uiState.value.busy) return
        val id = ++operation
        _uiState.update { it.copy(busy = true, status = "Signing in to Zepp…", error = null) }
        networkJob = viewModelScope.launch {
            try {
                val session = runInterruptible(Dispatchers.IO) { zepp.login(email, password, country) }
                if (operation != id) return@launch
                zeppStore.save(session)
                _uiState.update { it.copy(busy = false, zeppConnected = true, status = "Zepp connected. Workouts are fetched when you generate a report.") }
            } catch (_: CancellationException) {
                // cancel() owns the visible state; a late completion cannot replace it.
            } catch (error: Exception) {
                if (operation == id) _uiState.update { it.copy(busy = false,
                    status = "Zepp connection failed.", error = if (error is ZeppException) error.message else "Could not connect or securely save the Zepp session.") }
            }
        }
    }

    fun disconnectZepp() {
        if (_uiState.value.busy) return
        zeppStore.clear()
        _uiState.update { it.copy(zeppConnected = false, status = "Zepp session removed from this device.", error = null) }
    }

    fun generate(kind: ReportKind, state: AppUiState, draftNote: String? = null) {
        if (_uiState.value.busy) return
        val period = _uiState.value.period
        val session = zeppStore.load()
        if (!chatGpt.hasSession()) {
            _uiState.update {
                it.copy(
                    status = "Sign in with ChatGPT first.",
                    error = "The Report page needs a ChatGPT session before it can generate.",
                )
            }
            return
        }
        val allNotesResult = runCatching { store.loadNotes() }
        if (allNotesResult.isFailure) {
            // Notes carry corrections (incorrect readings, illness). Silently dropping them would
            // make the report misread the data, so stop before anything is sent.
            _uiState.update {
                it.copy(
                    status = "Report notes could not be read.",
                    error = "Stored report notes could not be read. Restore or remove them before generating a report.",
                )
            }
            return
        }
        val allNotes = allNotesResult.getOrDefault(_uiState.value.notes)
        val hasLocalFile = localWorkbook.hasFile()
        val id = ++operation
        _uiState.update {
            it.copy(
                busy = true,
                status = "Preparing report evidence...",
                error = null,
            )
        }
        networkJob = viewModelScope.launch {
            try {
                val modeNote = "Current operating mode: ${state.settings.operatingMode.name.lowercase()}. " +
                    "In loss mode the calorie deficit is intentional. Intake target ${state.settings.intakeTargetKcal} kcal/day."
                val snapshot: LocalReportSnapshot
                val sourceNote: String
                if (hasLocalFile) {
                    // A chosen file is authoritative: read/format errors stop generation with a clear error.
                    val data = runInterruptible(Dispatchers.IO) {
                        localWorkbook.read(period) { message -> if (operation == id) _uiState.update { it.copy(status = message) } }
                    }
                    if (operation != id) return@launch
                    snapshot = runInterruptible(Dispatchers.Default) { HealthRecordBuilder.build(data, period) }
                    sourceNote = "REPORT DATA SOURCE: Local health file / ${data.title} (Health Bridge Public workbook; complete period record, read-only).\n\n$modeNote"
                } else {
                    _uiState.update { it.copy(status = "Reading the local Health Connect record…") }
                    snapshot = runInterruptible(Dispatchers.Default) { ReportSnapshotBuilder.build(state, period) }
                    sourceNote = "REPORT DATA SOURCE: Local Health Connect cache. No local health file is selected, so " +
                        "sleep, resting heart rate, HRV, SpO2, blood pressure, lab results, lab context and shared notes are " +
                        "unavailable; do not claim or infer them.\n\n$modeNote"
                }
                val periodNotes = ReportNoteFormatter.forPeriod(allNotes, snapshot.start, snapshot.endExclusive)
                val notesText = ReportNoteFormatter.format(periodNotes)
                val draft = draftNote?.trim().orEmpty()
                val notesWithDraft = if (draft.isNotBlank() && periodNotes.none { it.text.trim() == draft }) {
                    (notesText + "\nCurrent: $draft").trim()
                } else {
                    notesText
                }
                val userNotes = buildString {
                    append("LOCAL REPORT NOTES (dated and ongoing; shared cloud notes are unavailable in the public edition):\n")
                    append(notesWithDraft.ifBlank { "(none)" })
                }
                val prepared = if (session != null) {
                    val window = ZeppReportWindow.forPeriod(period, snapshot.endExclusive, snapshot.zone)
                    val weights = snapshot.series["weight_kg"].orEmpty().associate { it.date to it.value }
                    runInterruptible(Dispatchers.IO) {
                        val fetched = zepp.fetch(session, window.fetchStart, window.end) { message ->
                            if (operation == id) _uiState.update { it.copy(status = message) }
                        }
                        val workoutText = ZeppAnalysis.report(
                            fetched, window.selectedStart, window.end, snapshot.zone, weights, verbose = false,
                        )
                        val earliest = fetched.workouts.minOfOrNull {
                            it.record.workout.start.atZone(snapshot.zone).toLocalDate()
                        }
                        val selectedStart = window.selectedStart
                        val hasSelectedWorkout = fetched.workouts.any {
                            val start = it.record.workout.start
                            start < window.end && (selectedStart == null || !start.isBefore(selectedStart))
                        }
                        val from = window.fetchStart?.atZone(snapshot.zone)?.toLocalDate()
                            ?: snapshot.start
                            ?: window.end.minusSeconds(90L * 86_400).atZone(snapshot.zone).toLocalDate()
                        val to = window.end.minusSeconds(1).atZone(snapshot.zone).toLocalDate()
                        if (operation == id) _uiState.update { it.copy(status = "Reading Zepp sleep…") }
                        val nights = runCatching {
                            ZeppSleep.parse(zepp.bandData(session, from, to), snapshot.zone)
                        }.getOrDefault(emptyList())
                        ZeppEvidence(workoutText, earliest, nights, hasSelectedWorkout)
                    }
                } else {
                    ZeppEvidence(
                        "Zepp Cloud is not connected. Detailed workout HR, speed and elevation are unavailable.",
                        null,
                        emptyList(),
                        false,
                    )
                }
                if (operation != id) return@launch
                val selectedNights = prepared.sleepNights.filter {
                    (snapshot.start == null || !it.wakeDate.isBefore(snapshot.start)) &&
                        it.wakeDate < snapshot.endExclusive
                }
                // The guard runs after both sources are assembled: Zepp-only evidence can still
                // produce a report, while a truly empty period stops before calling ChatGPT.
                if (!snapshot.hasEvidence && !prepared.hasSelectedWorkout && selectedNights.isEmpty()) {
                    val sources = if (hasLocalFile) "the local health file and Zepp Cloud" else "Health Connect and Zepp Cloud"
                    _uiState.update {
                        it.copy(
                            busy = false,
                            status = "No usable records are available for this period.",
                            error = "The selected period has no usable records in $sources.",
                        )
                    }
                    return@launch
                }
                val workbookSleep = snapshot.series["sleep_min"].orEmpty().associate { it.date to it.value }
                // Replace only a missing/partial night. A complete workbook record stays authoritative
                // so the chart, prompt and archived report all use the same evidence.
                val overrides = selectedNights.filter {
                    it.shouldReplaceWorkbookSleep(workbookSleep[it.wakeDate])
                }
                val mergedSeries = snapshot.series.toMutableMap()
                if (overrides.isNotEmpty()) {
                    fun setPoint(key: String, night: ZeppSleepNight, value: Double?) {
                        val points = mergedSeries[key].orEmpty().associateBy { it.date }.toMutableMap()
                        if (value == null) {
                            points.remove(night.wakeDate)
                        } else {
                            points[night.wakeDate] = ReportPoint(night.wakeDate, value)
                        }
                        mergedSeries[key] = points.values.sortedBy { it.date }
                    }
                    overrides.forEach { night ->
                        setPoint("sleep_min", night, night.asleepMin.toDouble())
                        setPoint("sleep_session_min", night, night.sessionMin.toDouble())
                        setPoint("deep_min", night, night.deepMin?.toDouble())
                        setPoint("light_min", night, night.lightMin?.toDouble())
                        setPoint("rem_min", night, night.remMin?.toDouble())
                        setPoint("awake_min", night, night.awakeMin?.toDouble())
                    }
                }
                val reconciledSleep = mergedSeries["sleep_min"].orEmpty().filter { point ->
                    point.date < snapshot.endExclusive &&
                        (snapshot.start == null || !point.date.isBefore(snapshot.start))
                }
                val sleepEvidence = if (overrides.isEmpty()) "" else buildString {
                    appendLine("RECONCILED NIGHTLY SLEEP (use this for the sleep assessment):")
                    overrides.forEach { night ->
                        appendLine(
                            "${night.wakeDate}: ${night.asleepMin} min asleep; session ${night.sessionMin} min; " +
                                "deep=${night.deepMin?.toString() ?: "unavailable"}; " +
                                "light=${night.lightMin?.toString() ?: "unavailable"}; " +
                                "rem=${night.remMin?.toString() ?: "unavailable"}; " +
                                "awake=${night.awakeMin?.toString() ?: "unavailable"}. " +
                                "Zepp replaced a missing or partial recorded night; the workbook sleep " +
                                "statistics above are superseded where they differ."
                        )
                    }
                    if (reconciledSleep.isNotEmpty()) {
                        val values = reconciledSleep.map { it.value }
                        appendLine(
                            "Reconciled nights: ${reconciledSleep.size}; mean ${values.average().roundToInt()} min; " +
                                "first ${reconciledSleep.first().date} ${values.first().roundToInt()} min; " +
                                "last ${reconciledSleep.last().date} ${values.last().roundToInt()} min."
                        )
                    }
                    appendLine(
                        "These reconciled values feed the sleep chart and this report. Do not add Zepp " +
                            "sleep to workbook totals. Naps and records under 180 minutes are excluded."
                    )
                    if (!hasLocalFile) {
                        appendLine(
                            "The local source note above says sleep is unavailable; the reconciled Zepp " +
                                "values in this section supply it."
                        )
                    }
                }
                val enriched = snapshot.copy(
                    start = if (period == ReportPeriod.ALL) listOfNotNull(snapshot.start, prepared.earliestWorkout).minOrNull() else snapshot.start,
                    summary = sourceNote + "\n\n" + snapshot.summary + "\n\n" + prepared.workoutText +
                        (if (sleepEvidence.isNotBlank()) "\n\n$sleepEvidence" else ""),
                    series = mergedSeries,
                )
                val prompt = ReportPrompt.build(enriched, kind, userNotes)
                if (prompt.length > 200_000) throw ZeppException("This report has too much evidence to send safely. Select a shorter period.")
                _uiState.update { it.copy(status = "Generating ${kind.title.lowercase()}…") }
                generatePrepared(kind, period, enriched, prompt, id)
            } catch (_: CancellationException) {
                // Cancellation must not send a partially prepared report.
            } catch (error: Exception) {
                if (operation == id) {
                    if (error is ZeppException && error.reconnect) zeppStore.clear()
                    val message = when (error) {
                        is ZeppException -> error.message ?: "Zepp fetch failed."
                        is ReportSourceException -> error.message ?: "The local health record could not be read."
                        is IllegalArgumentException -> "Health source format could not be validated (${error.message ?: "invalid workbook data"}). No report was generated."
                        else -> "Could not prepare report evidence. Try again."
                    }
                    _uiState.update { it.copy(busy = false, status = "Report stopped before generation.",
                        error = message, zeppConnected = zeppStore.load() != null) }
                }
            }
        }
    }

    private fun generatePrepared(kind: ReportKind, period: ReportPeriod,
        snapshot: se.farmfield.weightline.report.LocalReportSnapshot, prompt: String, id: Long) {
        chatGpt.generate(prompt,
            object : ChatGptConnection.Listener {
                override fun openBrowser(url: String) {
                    if (operation == id) this@ReportViewModel.openBrowser(url)
                }

                override fun complete(ok: Boolean, message: String) {
                    if (operation != id) return
                    if (!ok) {
                        _uiState.update {
                            it.copy(
                                busy = false,
                                status = message,
                                error = message,
                                signedIn = chatGpt.hasSession(),
                            )
                        }
                        return
                    }
                    val report = SavedReport(
                        title = kind.title,
                        kind = kind,
                        generated = DateFormat.getDateTimeInstance().format(Date()),
                        body = message,
                        summary = snapshot.summary,
                        periodLabel = period.label,
                        start = snapshot.start?.toString() ?: "",
                        endExclusive = snapshot.endExclusive.toString(),
                        zone = snapshot.zone.id,
                        model = chatGpt.lastModel,
                        reasoning = chatGpt.lastReasoning,
                        series = snapshot.series,
                    )
                    viewModelScope.launch {
                        val save = withContext(Dispatchers.IO) { runCatching { store.save(report) } }
                        val saved = save.getOrNull()
                        val reports = withContext(Dispatchers.IO) {
                            runCatching { store.list() }.getOrDefault(emptyList())
                        }
                        if (operation != id) return@launch
                        _uiState.update {
                            it.copy(
                                busy = false,
                                signedIn = true,
                                lastReport = saved ?: report,
                                reports = reports,
                                newReportId = saved?.id,
                                status = if (saved != null) {
                                    "Report ready."
                                } else {
                                    "Report generated, but it could not be saved on this device."
                                },
                                error = save.exceptionOrNull()?.message,
                            )
                        }
                    }
                }
            },
        )
    }

    private fun listener(): ChatGptConnection.Listener = object : ChatGptConnection.Listener {
        private val id = ++operation
        override fun openBrowser(url: String) {
            if (operation == id) this@ReportViewModel.openBrowser(url)
        }

        override fun complete(ok: Boolean, message: String) {
            if (operation != id) return
            _uiState.update {
                it.copy(
                    busy = false,
                    signedIn = chatGpt.hasSession(),
                    status = message,
                    error = if (ok) null else message,
                )
            }
        }
    }

    private fun openBrowser(url: String) {
        runCatching {
            app.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            _uiState.update {
                it.copy(
                    busy = false,
                    status = "Could not open the browser.",
                    error = "Could not open the ChatGPT sign-in page.",
                )
            }
        }
    }

    override fun onCleared() {
        operation++
        fileOperation++
        zepp.cancel()
        networkJob?.cancel()
        chatGpt.close()
        super.onCleared()
    }
}
