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

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val preferences = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun selectedUri(): String = preferences.getString(KEY_URI, "").orEmpty()

    fun selectedName(): String {
        if (selectedUri().isBlank()) return ""
        return preferences.getString(KEY_NAME, "").orEmpty().ifBlank { DEFAULT_NAME }
    }

    fun hasFile(): Boolean = selectedUri().isNotBlank()

    /**
     * Takes persisted read-only access to [uri], stores the URI and display name and releases
     * the previous document's read permission. Write access is never requested.
     */
    fun accept(uri: Uri) {
        val previous = selectedUri()
        try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            throw ReportSourceException("This location cannot keep read access for reports. Choose the file from Documents or Downloads instead.")
        } catch (_: UnsupportedOperationException) {
            throw ReportSourceException("This location cannot keep read access for reports. Choose the file from Documents or Downloads instead.")
        }
        val name = displayName(uri)
        preferences.edit().putString(KEY_URI, uri.toString()).putString(KEY_NAME, name).apply()
        if (previous.isNotBlank() && previous != uri.toString()) release(Uri.parse(previous))
    }

    /** Releases the persisted read permission and forgets the selected file. */
    fun forget() {
        val uri = selectedUri()
        if (uri.isNotBlank()) release(Uri.parse(uri))
        preferences.edit().remove(KEY_URI).remove(KEY_NAME).apply()
    }

    /** Reads the selected file and validates that it is an .xlsx workbook with a Daily sheet and date column. */
    fun inspect(): LocalWorkbookInfo {
        val uriText = selectedUri()
        if (uriText.isBlank()) throw ReportSourceException("No local health file is selected.")
        val uri = Uri.parse(uriText)
        val name = selectedName()
        val modifiedMillis = queryLastModified(uri)
        val modifiedIso = if (modifiedMillis > 0) Instant.ofEpochMilli(modifiedMillis).toString() else ""
        val modifiedLabel = if (modifiedMillis > 0) {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(modifiedMillis))
        } else {
            "unavailable"
        }
        val bytes = loadBytes(uri)
        val workbook = try {
            XlsxReader.read(bytes, setOf(LocalWorkbookMapper.DAILY))
        } catch (error: XlsxException) {
            throw ReportSourceException(error.message ?: "The selected file is not a valid .xlsx workbook.")
        }
        val daily = workbook.sheet(LocalWorkbookMapper.DAILY)
        if (daily == null) {
            throw ReportSourceException("Required Daily sheet is missing from the health workbook. No report was generated.")
        }
        if (daily.isEmpty()) {
            throw ReportSourceException("The Daily sheet is empty; expected a header row. No report was generated.")
        }
        if (daily[0].none { it.trim() == "date" }) {
            throw ReportSourceException("Daily has no date column. No report was generated.")
        }
        val zone = LocalWorkbookMapper.resolveZone(workbook)
        return LocalWorkbookInfo(
            uri = uriText,
            name = name,
            lastModifiedIso = modifiedIso,
            lastModifiedLabel = modifiedLabel,
            sheets = workbook.sheetNames,
            dailyRows = (daily.size - 1).coerceAtLeast(0),
            timezone = zone.id,
        )
    }

    /**
     * Reads the selected workbook and returns the filtered report input. One report window is
     * resolved from the workbook timezone and frozen in the returned data. Any read, permission
     * or format failure raises ReportSourceException; callers must not fall back silently.
     */
    fun read(period: ReportPeriod, progress: (String) -> Unit = {}): LocalWorkbookData {
        val uriText = selectedUri()
        if (uriText.isBlank()) {
            throw ReportSourceException("No local health file is selected. Choose the Health Bridge Public workbook in Settings.")
        }
        progress("Reading the local health file…")
        val uri = Uri.parse(uriText)
        val modifiedMillis = queryLastModified(uri)
        val modifiedIso = if (modifiedMillis > 0) Instant.ofEpochMilli(modifiedMillis).toString() else ""
        val bytes = loadBytes(uri)
        progress("Reading Daily, Measurements and Workouts…")
        val workbook = try {
            XlsxReader.read(bytes, LocalWorkbookMapper.REPORT_SHEETS)
        } catch (error: XlsxException) {
            throw ReportSourceException(error.message ?: "The selected file is not a valid .xlsx workbook.")
        }
        if (workbook.sheet(LocalWorkbookMapper.DAILY) == null) {
            throw ReportSourceException("Required Daily sheet is missing from the health workbook. No report was generated.")
        }
        val zone = LocalWorkbookMapper.resolveZone(workbook)
        val end = LocalDate.now(zone)
        progress("Preparing the report window…")
        return LocalWorkbookMapper.map(
            workbook = workbook,
            period = period,
            end = end,
            zone = zone,
            title = selectedName(),
            modified = modifiedIso,
        )
    }

    private fun loadBytes(uri: Uri): ByteArray {
        try {
            val stream = resolver.openInputStream(uri) ?: throw FileNotFoundException()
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

    private fun queryLastModified(uri: Uri): Long {
        return try {
            resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        if (index >= 0 && !cursor.isNull(index)) cursor.getLong(index) else 0L
                    } else {
                        0L
                    }
                } ?: 0L
        } catch (_: Exception) {
            0L
        }
    }
}
