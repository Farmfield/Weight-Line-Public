package se.farmfield.weightline.report

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.CancellationException

/** Sheet data prepared for a report: filtered rows plus frozen window metadata. */
data class LocalWorkbookData(
    val daily: JSONArray,
    val workouts: JSONArray,
    val measurements: JSONArray?,
    val labs: JSONArray? = null,
    val labContext: JSONArray? = null,
    val notes: String = "",
    val title: String,
    val modified: String,
    val zoneId: String = "",
    val endDate: LocalDate? = null,
)

/** Result of validating the selected local workbook. */
data class LocalWorkbookInfo(
    val uri: String,
    val name: String,
    val lastModifiedIso: String,
    val lastModifiedLabel: String,
    val sheets: List<String>,
    val dailyRows: Int,
    val timezone: String,
)

/** Immutable selection captured before report generation so a mid-flight change cannot mix sources. */
data class SelectedLocalFile(val uri: String, val name: String)

class ReportSourceException(message: String) : Exception(message)

/**
 * Read-only Storage Access Framework access to the local Health Bridge Public workbook.
 * The chosen document URI and display name live in this app's own preferences; Weight Line
 * Public never shares Health Bridge Public's preferences, never requests write access and
 * never opens the document for writing.
 */
class LocalWorkbookReportSource(private val context: Context) {
    companion object {
        const val MIME = XlsxReader.MIME
        const val DEFAULT_NAME = "Health Bridge.xlsx"
        internal const val PREFS = "weightline_report_sources"
        private const val KEY_URI = "local_uri"
        private const val KEY_NAME = "local_name"
        private const val KEY_VALIDATED_URI = "validated_uri"
        private const val KEY_VALIDATED_NAME = "validated_name"
        private const val KEY_VALIDATED_MODIFIED = "validated_modified_ms"
        private const val KEY_VALIDATED_SIZE = "validated_size"
        private const val KEY_VALIDATED_SHEETS = "validated_sheets"
        private const val KEY_VALIDATED_DAILY_ROWS = "validated_daily_rows"
        private const val KEY_VALIDATED_TIMEZONE = "validated_timezone"

        /** Picker intent: read-only, persisted by the caller through takePersistableUriPermission(READ). */
        fun openIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(MIME)

        internal fun readBounded(input: InputStream, maxBytes: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw XlsxException("The selected health file is too large to read safely; no report was generated.")
                }
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }

        internal fun mapReadError(error: Throwable): String = when (error) {
            is ReportSourceException -> error.message ?: "The local health file could not be read."
            is XlsxException -> error.message ?: "The selected file is not a valid .xlsx workbook."
            is SecurityException -> "Access to the selected health file was revoked. Choose the file again in Settings."
            is FileNotFoundException -> "The selected health file is missing or was moved. Choose the file again in Settings."
            is IOException -> "Could not read the selected health file. Choose it again in Settings."
            is IllegalArgumentException -> "The selected health file provider is unavailable. Choose the file again in Settings."
            else -> "Could not read the selected health file. Choose it again in Settings."
        }
    }

    private data class DocumentMeta(val lastModified: Long, val size: Long?)

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val preferences = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun selectedUri(): String = preferences.getString(KEY_URI, "").orEmpty()

    fun selectedName(): String {
        if (selectedUri().isBlank()) return ""
        return preferences.getString(KEY_NAME, "").orEmpty().ifBlank { DEFAULT_NAME }
    }

    fun hasFile(): Boolean = selectedUri().isNotBlank()

    fun currentSelection(): SelectedLocalFile? {
        val uri = selectedUri()
        if (uri.isBlank()) return null
        return SelectedLocalFile(uri, selectedName())
    }

    /**
     * Validates the candidate workbook before changing any preference or permission. Invalid
     * replacements leave the previous selection and its persisted read permission intact.
     * Only after validation succeeds is persisted read access taken and the previous permission
     * released. Write access is never requested.
     */
    fun accept(uri: Uri): LocalWorkbookInfo {
        val uriText = uri.toString()
        val previous = selectedUri()
        val name = displayName(uri)
        val meta = queryMetadata(uri)
        val modifiedIso = if (meta.lastModified > 0) Instant.ofEpochMilli(meta.lastModified).toString() else ""
        val modifiedLabel = modifiedLabel(meta.lastModified)
        val bytes = loadBytes(uriText)
        val validated = validateBytes(bytes)
        try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            throw ReportSourceException("This location cannot keep read access for reports. Choose the file from Documents or Downloads instead.")
        } catch (_: UnsupportedOperationException) {
            throw ReportSourceException("This location cannot keep read access for reports. Choose the file from Documents or Downloads instead.")
        }
        val info = LocalWorkbookInfo(
            uri = uriText,
            name = name,
            lastModifiedIso = modifiedIso,
            lastModifiedLabel = modifiedLabel,
            sheets = validated.sheets,
            dailyRows = validated.dailyRows,
            timezone = validated.zone.id,
        )
        val editor = preferences.edit()
            .putString(KEY_URI, uriText)
            .putString(KEY_NAME, name)
        writeValidationCache(editor, info, meta)
        if (!editor.commit()) {
            release(uri)
            throw ReportSourceException("Could not save the selected health file. Choose the file again in Settings.")
        }
        if (previous.isNotBlank() && previous != uriText) release(Uri.parse(previous))
        return info
    }

    /** Releases the persisted read permission and forgets the selected file plus validation cache. */
    fun forget() {
        val uri = selectedUri()
        val editor = preferences.edit().clear()
        if (!editor.commit()) {
            throw ReportSourceException("Could not forget the selected health file. Try again.")
        }
        if (uri.isNotBlank()) release(Uri.parse(uri))
    }

    /**
     * Validates that the selected file is an .xlsx workbook with the sheets/headers/timezone
     * required for report generation. Reuses cached metadata matching unless [force] is true
     * (the explicit Check again action); report generation always reads the file afresh.
     */
    fun inspect(force: Boolean = false): LocalWorkbookInfo {
        val selection = currentSelection() ?: throw ReportSourceException("No local health file is selected.")
        val uri = Uri.parse(selection.uri)
        val meta = queryMetadata(uri)
        val modifiedIso = if (meta.lastModified > 0) Instant.ofEpochMilli(meta.lastModified).toString() else ""
        val modifiedLabel = modifiedLabel(meta.lastModified)
        if (!force) {
            cachedInfo(selection, meta, modifiedIso, modifiedLabel)?.let { return it }
        }
        val bytes = loadBytes(selection.uri)
        val validated = try {
            validateBytes(bytes)
        } catch (error: ReportSourceException) {
            clearValidationCache()
            throw error
        }
        val info = LocalWorkbookInfo(
            uri = selection.uri,
            name = selection.name,
            lastModifiedIso = modifiedIso,
            lastModifiedLabel = modifiedLabel,
            sheets = validated.sheets,
            dailyRows = validated.dailyRows,
            timezone = validated.zone.id,
        )
        val editor = preferences.edit()
        writeValidationCache(editor, info, meta)
        editor.apply()
        return info
    }

    /**
     * Reads the selected workbook and returns the filtered report input. [selection] is captured
     * before generation so changing the file mid-flight cannot mix sources. One report window is
     * resolved from the validated workbook timezone and frozen in the returned data. Any read,
     * permission or format failure raises ReportSourceException; callers must not fall back silently.
     */
    fun read(
        period: ReportPeriod,
        progress: (String) -> Unit = {},
        selection: SelectedLocalFile? = currentSelection(),
    ): LocalWorkbookData {
        val selected = selection
            ?: throw ReportSourceException("No local health file is selected. Choose the Health Bridge Public workbook in Settings.")
        progress("Reading the local health file…")
        val uri = Uri.parse(selected.uri)
        val meta = queryMetadata(uri)
        val modifiedIso = if (meta.lastModified > 0) Instant.ofEpochMilli(meta.lastModified).toString() else ""
        val bytes = loadBytes(selected.uri)
        progress("Reading Daily, Measurements and Workouts…")
        val workbook = try {
            XlsxReader.read(bytes, LocalWorkbookMapper.REPORT_SHEETS)
        } catch (error: XlsxException) {
            throw ReportSourceException(error.message ?: "The selected file is not a valid .xlsx workbook.")
        }
        val validated = LocalWorkbookMapper.validate(workbook)
        val zone = validated.zone
        val end = LocalDate.now(zone)
        progress("Preparing the report window…")
        return LocalWorkbookMapper.map(
            workbook = workbook,
            period = period,
            end = end,
            zone = zone,
            title = selected.name,
            modified = modifiedIso,
        )
    }

    private fun validateBytes(bytes: ByteArray): LocalWorkbookMapper.ValidatedWorkbook {
        val workbook = try {
            XlsxReader.read(bytes, LocalWorkbookMapper.REPORT_SHEETS)
        } catch (error: XlsxException) {
            throw ReportSourceException(error.message ?: "The selected file is not a valid .xlsx workbook.")
        }
        if (!workbook.hasSheet(LocalWorkbookMapper.DAILY)) {
            throw ReportSourceException("Required Daily sheet is missing from the health workbook. No report was generated.")
        }
        return LocalWorkbookMapper.validate(workbook)
    }

    private fun writeValidationCache(editor: android.content.SharedPreferences.Editor, info: LocalWorkbookInfo, meta: DocumentMeta) {
        editor.putString(KEY_VALIDATED_URI, info.uri)
            .putString(KEY_VALIDATED_NAME, info.name)
            .putLong(KEY_VALIDATED_MODIFIED, meta.lastModified.takeIf { it > 0 } ?: -1L)
            .putLong(KEY_VALIDATED_SIZE, meta.size ?: -1L)
            .putString(KEY_VALIDATED_SHEETS, JSONArray(info.sheets).toString())
            .putInt(KEY_VALIDATED_DAILY_ROWS, info.dailyRows)
            .putString(KEY_VALIDATED_TIMEZONE, info.timezone)
    }

    private fun clearValidationCache() {
        preferences.edit()
            .remove(KEY_VALIDATED_URI)
            .remove(KEY_VALIDATED_NAME)
            .remove(KEY_VALIDATED_MODIFIED)
            .remove(KEY_VALIDATED_SIZE)
            .remove(KEY_VALIDATED_SHEETS)
            .remove(KEY_VALIDATED_DAILY_ROWS)
            .remove(KEY_VALIDATED_TIMEZONE)
            .apply()
    }

    private fun cachedInfo(
        selection: SelectedLocalFile,
        meta: DocumentMeta,
        modifiedIso: String,
        modifiedLabel: String,
    ): LocalWorkbookInfo? {
        if (preferences.getString(KEY_VALIDATED_URI, "") != selection.uri) return null
        if (preferences.getString(KEY_VALIDATED_NAME, "") != selection.name) return null
        val cachedModified = preferences.getLong(KEY_VALIDATED_MODIFIED, -1L)
        val cachedSize = preferences.getLong(KEY_VALIDATED_SIZE, -1L)
        val currentModified = meta.lastModified.takeIf { it > 0 } ?: -1L
        val currentSize = meta.size ?: -1L
        if (cachedModified <= 0L && currentModified <= 0L && cachedSize < 0L && currentSize < 0L) return null
        if (cachedModified != currentModified || cachedSize != currentSize) return null
        val sheetsRaw = preferences.getString(KEY_VALIDATED_SHEETS, "") ?: return null
        val sheetsArray = runCatching { JSONArray(sheetsRaw) }.getOrNull() ?: return null
        val sheets = (0 until sheetsArray.length()).map { sheetsArray.optString(it) }
        val timezone = preferences.getString(KEY_VALIDATED_TIMEZONE, "")?.takeIf { it.isNotBlank() } ?: return null
        val dailyRows = preferences.getInt(KEY_VALIDATED_DAILY_ROWS, -1)
        if (dailyRows < 0) return null
        return LocalWorkbookInfo(
            uri = selection.uri,
            name = selection.name,
            lastModifiedIso = modifiedIso,
            lastModifiedLabel = modifiedLabel,
            sheets = sheets,
            dailyRows = dailyRows,
            timezone = timezone,
        )
    }

    private fun modifiedLabel(modifiedMillis: Long): String =
        if (modifiedMillis > 0) {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(modifiedMillis))
        } else {
            "unavailable"
        }

    private fun loadBytes(uriText: String): ByteArray {
        try {
            val stream = resolver.openInputStream(Uri.parse(uriText)) ?: throw FileNotFoundException()
            stream.use { return readBounded(it, XlsxLimits().maxFileBytes) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: XlsxException) {
            throw ReportSourceException(error.message ?: "The selected file is not a valid .xlsx workbook.")
        } catch (error: Exception) {
            throw ReportSourceException(mapReadError(error))
        }
    }

    private fun release(uri: Uri) {
        try {
            resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
            // The previous permission is already gone or was never persisted.
        }
    }

    private fun displayName(uri: Uri): String {
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) {
                        val name = cursor.getString(index)?.trim().orEmpty()
                        if (name.isNotEmpty()) return name
                    }
                }
            }
        } catch (_: Exception) {
            // Fall back to the document id below.
        }
        val last = uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.substringAfter(':')
            ?.takeIf { it.isNotBlank() && !it.matches(Regex("\\d+")) }
        return last ?: DEFAULT_NAME
    }

    private fun queryMetadata(uri: Uri): DocumentMeta {
        var modified = 0L
        var size: Long? = null
        try {
            resolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) modified = cursor.getLong(modifiedIndex)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                }
            }
        } catch (_: Exception) {
            modified = queryLongColumn(uri, DocumentsContract.Document.COLUMN_LAST_MODIFIED) ?: 0L
            size = queryLongColumn(uri, OpenableColumns.SIZE)?.takeIf { it >= 0L }
        }
        return DocumentMeta(modified, size)
    }

    private fun queryLongColumn(uri: Uri, column: String): Long? {
        return try {
            resolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(column)
                    if (index >= 0 && !cursor.isNull(index)) cursor.getLong(index) else null
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
