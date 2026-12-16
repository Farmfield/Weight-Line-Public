package se.farmfield.weightline.report

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID

/**
 * Local report archive. Each report is a Keystore-encrypted file; the unencrypted index holds only
 * display metadata (title, period, model, timestamp), never the report body or health data.
 */
class ReportStore(context: Context) {
    private val appContext = context.applicationContext
    private val secure = SecureTokenStore(appContext)
    private val preferences =
        appContext.getSharedPreferences("weightline_report_settings", Context.MODE_PRIVATE)
    private val reportDir = File(appContext.filesDir, "reports")
    private val indexFile = File(appContext.filesDir, "report-index.json")

    @Synchronized
    fun save(report: SavedReport): SavedReport {
        val saved = report.copy(
            id = report.id.ifBlank { UUID.randomUUID().toString() },
            createdAt = report.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
        )
        val file = reportFile(saved.id) ?: throw IllegalArgumentException("Invalid report id")
        EncryptedFileStore.write(file, toJson(saved).toString())
        val summaries = reconcileIndex(readIndex()).filterNot { it.id == saved.id }
        writeIndex(listOf(saved.toSummary()) + summaries)
        runCatching { secure.remove(KEY_LAST_REPORT) }
        return saved
    }

    @Synchronized
    fun list(): List<ReportSummary> {
        migrateLegacy()
        return reconcileIndex(readIndex()).sortedByDescending { it.createdAt }
    }

    @Synchronized
    fun load(id: String): SavedReport? {
        val file = reportFile(id) ?: return null
        if (!file.exists()) return null
        return runCatching { fromJson(JSONObject(EncryptedFileStore.read(file))) }.getOrNull()
    }

    fun load(): SavedReport? = list().firstOrNull()?.let { load(it.id) }

    @Synchronized
    fun delete(id: String): Boolean = deleteReports(setOf(id)) == 1

    /** Deletes files first, then rewrites the index once. Returns the number actually removed. */
    @Synchronized
    fun deleteReports(ids: Set<String>): Int {
        if (ids.isEmpty()) return 0
        val current = reconcileIndex(readIndex())
        val removed = mutableSetOf<String>()
        ids.forEach { id ->
            val file = reportFile(id) ?: return@forEach
            if (!file.exists() || file.delete()) removed += id
        }
        if (removed.isNotEmpty()) {
            writeIndex(current.filterNot { it.id in removed })
        }
        return removed.size
    }

    @Synchronized
    fun loadNotes(): List<ReportNote> {
        migrateLegacyNote()
        // Do not turn a decryption/parse failure into an empty collection: saving after such a
        // failure would silently replace the existing notes with just the new one.
        val raw = secure.get(KEY_REPORT_NOTES)
        if (raw.isBlank()) return emptyList()
        val array = JSONArray(raw)
        val notes = (0 until array.length()).map { index ->
            val json = array.optJSONObject(index)
                ?: throw IllegalStateException("Stored note is unreadable")
            val id = json.optString("id")
            if (id.isBlank()) throw IllegalStateException("Stored note has no id")
            val rawDate = json.optString("date")
            val date = if (rawDate.isBlank()) {
                null
            } else {
                runCatching { LocalDate.parse(rawDate) }.getOrNull()
                    ?: throw IllegalStateException("Stored note has an invalid date")
            }
            val text = json.optString("text")
            if (text.isBlank()) throw IllegalStateException("Stored note has no text")
            ReportNote(id, date, text, json.optLong("created_at", 0L))
        }
        return notes.sortedWith(
            compareByDescending<ReportNote> { it.date == null }
                .thenByDescending { it.date }
                .thenByDescending { it.createdAt }
        )
    }

    @Synchronized
    fun saveNote(note: ReportNote): ReportNote {
        val saved = note.copy(
            id = note.id.ifBlank { UUID.randomUUID().toString() },
            text = note.text.trim(),
            createdAt = note.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
        )
        val notes = loadNotes().filterNot { it.id == saved.id } + saved
        writeNotes(notes)
        return saved
    }

    @Synchronized
    fun deleteNote(id: String) {
        writeNotes(loadNotes().filterNot { it.id == id })
    }

    private fun writeNotes(notes: List<ReportNote>) {
        val array = JSONArray()
        notes.sortedWith(compareByDescending<ReportNote> { it.date == null }.thenBy { it.date }).forEach { note ->
            val json = JSONObject()
                .put("id", note.id)
                .put("text", note.text)
                .put("created_at", note.createdAt)
            note.date?.let { json.put("date", it.toString()) }
            array.put(json)
        }
        secure.put(KEY_REPORT_NOTES, array.toString())
    }

    /** The previous build kept one free-text note; turn it into a dated note with a best-effort date. */
    private fun migrateLegacyNote() {
        val existing = secure.get(KEY_REPORT_NOTES)
        if (existing.isNotBlank()) return
        val legacy = runCatching { secure.get(KEY_NOTES) }.getOrNull()
        if (legacy.isNullOrBlank()) return
        val note = ReportNote(
            id = UUID.randomUUID().toString(),
            date = ReportNoteDates.fromText(legacy),
            text = legacy.trim(),
            createdAt = System.currentTimeMillis(),
        )
        writeNotes(listOf(note))
        runCatching { secure.remove(KEY_NOTES) }
    }

    fun loadPeriod(): ReportPeriod {
        val stored = preferences.getString(KEY_PERIOD, null)
        return runCatching { ReportPeriod.valueOf(stored.orEmpty()) }
            .getOrDefault(ReportPeriod.ONE_MONTH)
    }

    fun savePeriod(period: ReportPeriod) {
        preferences.edit().putString(KEY_PERIOD, period.name).apply()
    }

    /** The previous build kept one encrypted report; move it into the archive on first launch. */
    private fun migrateLegacy() {
        if (indexFile.exists()) return
        runCatching {
            val legacy = secure.get(KEY_LAST_REPORT)
            if (legacy.isNullOrBlank()) return
            val parsed = fromJson(JSONObject(legacy))
            val migrated = parsed.copy(
                id = parsed.id.ifBlank { UUID.randomUUID().toString() },
                createdAt = parsed.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
            )
            val file = reportFile(migrated.id) ?: return
            EncryptedFileStore.write(file, toJson(migrated).toString())
            writeIndex(listOf(migrated.toSummary()))
            secure.remove(KEY_LAST_REPORT)
        }
    }

    private fun reportFile(id: String): File? =
        id.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,80}")) }?.let { File(reportDir, "$it.enc") }

    /** Repairs a missing/corrupt index and removes entries whose encrypted file is gone. */
    private fun reconcileIndex(index: List<ReportSummary>): List<ReportSummary> {
        val files = reportDir.listFiles { file -> file.isFile && file.name.endsWith(".enc") }
            ?.mapNotNull { file ->
                file.name.removeSuffix(".enc").takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,80}")) }
            }
            .orEmpty()
        if (files.isEmpty() && index.isEmpty()) return index
        val fileIds = files.toSet()
        val indexIds = index.map { it.id }.toSet()
        val missing = files.filter { it !in indexIds }
        val stale = index.filter { it.id !in fileIds }
        if (missing.isEmpty() && stale.isEmpty()) return index
        val recovered = missing.mapNotNull { id -> load(id)?.toSummary() }
        val merged = (index.filter { it.id in fileIds } + recovered)
            .distinctBy { it.id }
            .sortedByDescending { it.createdAt }
        runCatching { writeIndex(merged) }
        return merged
    }

    private fun readIndex(): List<ReportSummary> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val array = JSONArray(indexFile.readText())
            (0 until array.length()).mapNotNull { index ->
                val json = array.optJSONObject(index) ?: return@mapNotNull null
                val id = json.optString("id")
                if (id.isBlank()) return@mapNotNull null
                ReportSummary(
                    id = id,
                    title = json.optString("title", "Report"),
                    kind = runCatching {
                        ReportKind.valueOf(json.optString("kind", ReportKind.HEALTH.name))
                    }.getOrDefault(ReportKind.HEALTH),
                    generated = json.optString("generated", ""),
                    periodLabel = json.optString("period", ""),
                    model = json.optString("model", "ChatGPT"),
                    createdAt = json.optLong("created_at", 0L),
                    bodyChars = json.optInt("body_chars", 0),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun writeIndex(summaries: List<ReportSummary>) {
        val array = JSONArray()
        summaries.forEach { summary ->
            array.put(
                JSONObject()
                    .put("id", summary.id)
                    .put("title", summary.title)
                    .put("kind", summary.kind.name)
                    .put("generated", summary.generated)
                    .put("period", summary.periodLabel)
                    .put("model", summary.model)
                    .put("created_at", summary.createdAt)
                    .put("body_chars", summary.bodyChars)
            )
        }
        val temp = File(indexFile.path + ".tmp")
        temp.writeText(array.toString())
        if (!temp.renameTo(indexFile)) {
            indexFile.delete()
            if (!temp.renameTo(indexFile)) throw IllegalStateException("Could not save the report index")
        }
    }

    private fun SavedReport.toSummary() = ReportSummary(
        id = id,
        title = title,
        kind = kind,
        generated = generated,
        periodLabel = periodLabel,
        model = model,
        createdAt = createdAt,
        bodyChars = body.length,
    )

    private fun toJson(report: SavedReport): JSONObject {
        val seriesJson = JSONObject()
        report.series.forEach { (key, points) ->
            val array = JSONArray()
            points.forEach { point ->
                array.put(
                    JSONObject()
                        .put("date", point.date.toString())
                        .put("value", point.value)
                )
            }
            seriesJson.put(key, array)
        }
        return JSONObject()
            .put("id", report.id)
            .put("created_at", report.createdAt)
            .put("title", report.title)
            .put("kind", report.kind.name)
            .put("generated", report.generated)
            .put("body", report.body)
            .put("summary", report.summary)
            .put("period", report.periodLabel)
            .put("start", report.start)
            .put("end_exclusive", report.endExclusive)
            .put("zone", report.zone)
            .put("model", report.model)
            .put("reasoning", report.reasoning)
            .put("series", seriesJson)
    }

    private fun fromJson(json: JSONObject): SavedReport = SavedReport(
        title = json.optString("title", "Health report"),
        kind = runCatching {
            ReportKind.valueOf(json.optString("kind", ReportKind.HEALTH.name))
        }.getOrDefault(ReportKind.HEALTH),
        generated = json.optString("generated", ""),
        body = json.optString("body", ""),
        summary = json.optString("summary", ""),
        periodLabel = json.optString("period", ""),
        start = json.optString("start", ""),
        endExclusive = json.optString("end_exclusive", ""),
        zone = json.optString("zone", ""),
        model = json.optString("model", "ChatGPT"),
        reasoning = json.optString("reasoning", "model default"),
        series = json.optJSONObject("series")?.let { seriesJson ->
            seriesJson.keys().asSequence().associateWith { key ->
                val points = seriesJson.optJSONArray(key) ?: JSONArray()
                (0 until points.length()).mapNotNull { index ->
                    val point = points.optJSONObject(index) ?: return@mapNotNull null
                    runCatching {
                        ReportPoint(
                            date = LocalDate.parse(point.getString("date")),
                            value = point.getDouble("value"),
                        )
                    }.getOrNull()
                }
            }
        }.orEmpty(),
        id = json.optString("id", ""),
        createdAt = json.optLong("created_at", 0L),
    )

    private companion object {
        const val KEY_LAST_REPORT = "last_report"
        const val KEY_NOTES = "notes"
        const val KEY_REPORT_NOTES = "report_notes_v2"
        const val KEY_PERIOD = "period"
    }
}
