package se.farmfield.weightline.report

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.TreeMap
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory

/** The selected file is not a readable OOXML workbook within the safe read limits. */
class XlsxException(message: String) : Exception(message)

/** Bounded parsing limits for user-chosen workbooks. Defaults match the report safety limits. */
data class XlsxLimits(
    val maxFileBytes: Int = 32 * 1024 * 1024,
    val maxEntries: Int = 256,
    val maxEntryBytes: Int = 16 * 1024 * 1024,
    val maxTotalUncompressedBytes: Int = 64 * 1024 * 1024,
    val maxRows: Int = 100_000,
    val maxColumns: Int = 128,
)

/** A parsed workbook: every sheet name in workbook order plus the dense string rows of requested sheets. */
class XlsxWorkbook internal constructor(
    val sheetNames: List<String>,
    private val sheets: Map<String, List<List<String>>>,
) {
    fun hasSheet(name: String): Boolean = sheetNames.contains(name)

    fun sheet(name: String): List<List<String>>? = sheets[name]

    fun requireSheet(name: String): List<List<String>> {
        sheets[name]?.let { return it }
        if (sheetNames.contains(name)) throw XlsxException("The $name sheet was not parsed from the workbook.")
        throw XlsxException("Required $name sheet is missing from the health workbook.")
    }
}

/**
 * Minimal, dependency-free OOXML (.xlsx) reader: ZIP central-directory parsing plus SAX parsing
 * of xl/workbook.xml, its relationships, optional sharedStrings.xml and worksheet XML. Only the
 * requested worksheets and their metadata parts are decompressed; unused sheets are never
 * loaded into memory. Strings (inline or shared), numbers, booleans, error/formula values and
 * empty/sparse cells are supported. Malformed, truncated or oversized archives fail with clear
 * XlsxException messages; nothing is written.
 */
object XlsxReader {
    const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    private const val REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val WORKBOOK_PART = "xl/workbook.xml"
    private const val WORKBOOK_RELS_PART = "xl/_rels/workbook.xml.rels"
    private const val SHARED_STRINGS_PART = "xl/sharedStrings.xml"
    private const val INVALID_ARCHIVE = "The selected file is not a valid .xlsx workbook (corrupt or truncated archive)."

    /**
     * Reads [bytes]. When [sheets] is empty every worksheet is parsed; otherwise only the named
     * worksheets present in the workbook are parsed (sheet names are always available).
     */
    fun read(bytes: ByteArray, sheets: Set<String> = emptySet(), limits: XlsxLimits = XlsxLimits()): XlsxWorkbook {
        if (bytes.size > limits.maxFileBytes) {
            throw XlsxException("The selected health file is too large to read safely; no report was generated.")
        }
        val entries = readDirectory(bytes, limits)
        val workbookXml = readEntry(entries, bytes, WORKBOOK_PART, limits)
            ?: throw XlsxException("The selected file is not a valid .xlsx workbook (missing $WORKBOOK_PART).")
        val sheetRefs = parseWorkbook(workbookXml)
        if (sheetRefs.isEmpty()) throw XlsxException("The workbook contains no sheets.")
        val relsXml = readEntry(entries, bytes, WORKBOOK_RELS_PART, limits)
            ?: throw XlsxException("The selected file is not a valid .xlsx workbook (missing $WORKBOOK_RELS_PART).")
        val relationships = parseRelationships(relsXml)
        val shared = readEntry(entries, bytes, SHARED_STRINGS_PART, limits)?.let(::parseSharedStrings) ?: emptyList()

        val parsed = LinkedHashMap<String, List<List<String>>>()
        for ((name, relId) in sheetRefs) {
            if (sheets.isNotEmpty() && name !in sheets) continue
            val relationship = relationships[relId]
                ?: throw XlsxException("The worksheet relationship for $name is missing from the workbook.")
            if (!relationship.type.endsWith("/worksheet")) {
                throw XlsxException("The $name sheet is not a worksheet and cannot be read.")
            }
            val target = resolveTarget("xl/", relationship.target)
            val sheetXml = readEntry(entries, bytes, target, limits)
                ?: throw XlsxException("The worksheet part for $name is missing from the workbook.")
            parsed[name] = parseSheet(name, sheetXml, shared, limits)
        }
        // When sheets is non-empty only the requested sheets are parsed; sheetNames still lists all.
        return XlsxWorkbook(sheetRefs.map { it.first }, parsed)
    }

    private data class ZipEntryInfo(
        val name: String,
        val method: Int,
        val crc32: Long,
        val compressedSize: Int,
        val uncompressedSize: Long,
        val dataStart: Int,
    )

    /**
     * Validates the End of Central Directory record and every central-directory entry once,
     * enforcing entry count, per-entry and total uncompressed limits from the directory itself
     * before any data is decompressed.
     */
    private fun readDirectory(bytes: ByteArray, limits: XlsxLimits): Map<String, ZipEntryInfo> {
        fun u16(offset: Int): Int = (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
        fun u32(offset: Int): Long = (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)
        fun invalid(): Nothing = throw XlsxException(INVALID_ARCHIVE)

        if (bytes.size < 22) invalid()
        val eocd = searchEndOfCentralDirectory(bytes) ?: invalid()
        val totalEntries = u16(eocd + 10)
        val directorySize = u32(eocd + 12)
        val directoryOffset = u32(eocd + 16)
        if (totalEntries == 0xFFFF || directorySize == 0xFFFFFFFFL || directoryOffset == 0xFFFFFFFFL) invalid()
        if (directoryOffset + directorySize > eocd.toLong() || directoryOffset < 0) invalid()
        var position = directoryOffset.toInt()
        val directoryEnd = (directoryOffset + directorySize).toInt()
        val entries = LinkedHashMap<String, ZipEntryInfo>()
        var count = 0
        var totalUncompressed = 0L
        while (position < directoryEnd) {
            if (position + 46 > bytes.size || position + 46 > directoryEnd) invalid()
            if (u32(position) != 0x02014b50L) invalid()
            val method = u16(position + 10)
            val crc = u32(position + 16)
            val compressedSize = u32(position + 20)
            val uncompressedSize = u32(position + 24)
            val nameLength = u16(position + 28)
            val extraLength = u16(position + 30)
            val commentLength = u16(position + 32)
            val localOffset = u32(position + 42)
            val next = position.toLong() + 46L + nameLength + extraLength + commentLength
            if (next > directoryEnd || next > bytes.size) invalid()
            val nameStart = position + 46
            val rawName = String(bytes, nameStart, nameLength, Charsets.UTF_8).replace('\\', '/').removePrefix("/")
            position = next.toInt()
            count += 1
            if (count > limits.maxEntries) {
                throw XlsxException("The workbook contains too many parts to read safely; no report was generated.")
            }
            if (rawName.endsWith("/")) continue // directory entry
            if (crc == 0xFFFFFFFFL || compressedSize == 0xFFFFFFFFL || uncompressedSize == 0xFFFFFFFFL) invalid()
            if (compressedSize > Int.MAX_VALUE || uncompressedSize > Int.MAX_VALUE) invalid()
            val local = localOffset.toInt()
            if (localOffset > Int.MAX_VALUE || local + 30 > bytes.size) invalid()
            if (u32(local) != 0x04034b50L) invalid()
            val localNameLength = u16(local + 26)
            val localExtraLength = u16(local + 28)
            val dataStart = local.toLong() + 30L + localNameLength + localExtraLength
            val dataEnd = dataStart + compressedSize
            if (dataStart > bytes.size || dataEnd > directoryOffset) invalid()
            if (method != 0 && method != 8) invalid()
            if (uncompressedSize > limits.maxEntryBytes) {
                throw XlsxException("The workbook part $rawName is too large to read safely; no report was generated.")
            }
            totalUncompressed += uncompressedSize
            if (totalUncompressed > limits.maxTotalUncompressedBytes) {
                throw XlsxException("The workbook expands beyond the safe read limit; no report was generated.")
            }
            if (entries.containsKey(rawName)) invalid()
            entries[rawName] = ZipEntryInfo(
                name = rawName,
                method = method,
                crc32 = crc,
                compressedSize = compressedSize.toInt(),
                uncompressedSize = uncompressedSize,
                dataStart = dataStart.toInt(),
            )
        }
        if (position != directoryEnd || count != totalEntries) invalid()
        if (entries.isEmpty()) throw XlsxException("The selected file is not a valid .xlsx workbook (empty archive).")
        return entries
    }

    private fun searchEndOfCentralDirectory(bytes: ByteArray): Int? {
        val minimum = maxOf(0, bytes.size - 22 - 65_535)
        for (offset in bytes.size - 22 downTo minimum) {
            if (bytes[offset] == 0x50.toByte() && bytes[offset + 1] == 0x4b.toByte() &&
                bytes[offset + 2] == 0x05.toByte() && bytes[offset + 3] == 0x06.toByte()
            ) {
                val commentLength = (bytes[offset + 20].toInt() and 0xFF) or ((bytes[offset + 21].toInt() and 0xFF) shl 8)
                if (offset + 22 + commentLength <= bytes.size) return offset
            }
        }
        return null
    }

    private fun findEntryInfo(entries: Map<String, ZipEntryInfo>, path: String): ZipEntryInfo? {
        entries[path]?.let { return it }
        val lower = path.lowercase(Locale.ROOT)
        return entries.entries.firstOrNull { it.key.lowercase(Locale.ROOT) == lower }?.value
    }

    private fun readEntry(entries: Map<String, ZipEntryInfo>, bytes: ByteArray, path: String, limits: XlsxLimits): ByteArray? {
        val info = findEntryInfo(entries, path) ?: return null
        return extract(info, bytes, limits)
    }

    private fun extract(info: ZipEntryInfo, bytes: ByteArray, limits: XlsxLimits): ByteArray {
        try {
            val data: ByteArray = when (info.method) {
                0 -> {
                    if (info.compressedSize.toLong() != info.uncompressedSize) {
                        throw XlsxException("The workbook part ${info.name} is corrupt or truncated.")
                    }
                    bytes.copyOfRange(info.dataStart, info.dataStart + info.compressedSize)
                }
                8 -> {
                    val inflater = Inflater(true)
                    InflaterInputStream(
                        ByteArrayInputStream(bytes, info.dataStart, info.compressedSize),
                        inflater,
                    ).use { stream ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = stream.read(buffer)
                            if (read < 0) break
                            if (out.size().toLong() + read > info.uncompressedSize) {
                                throw XlsxException("The workbook part ${info.name} is corrupt or truncated.")
                            }
                            if (out.size() + read > limits.maxEntryBytes) {
                                throw XlsxException("The workbook part ${info.name} is too large to read safely; no report was generated.")
                            }
                            out.write(buffer, 0, read)
                        }
                        out.toByteArray()
                    }
                }
                else -> throw XlsxException(INVALID_ARCHIVE)
            }
            if (data.size.toLong() != info.uncompressedSize) {
                throw XlsxException("The workbook part ${info.name} is corrupt or truncated.")
            }
            val crc = CRC32().apply { update(data) }.value
            if (crc != info.crc32) throw XlsxException("The workbook part ${info.name} is corrupt or truncated.")
            return data
        } catch (error: XlsxException) {
            throw error
        } catch (error: IOException) {
            throw XlsxException("The workbook part ${info.name} is corrupt or truncated.")
        } catch (error: IllegalArgumentException) {
            throw XlsxException(INVALID_ARCHIVE)
        } catch (error: java.util.zip.DataFormatException) {
            throw XlsxException("The workbook part ${info.name} is corrupt or truncated.")
        }
    }

    private fun parseWorkbook(xml: ByteArray): List<Pair<String, String>> {
        val handler = WorkbookHandler()
        parseXml(xml, "workbook", handler)
        return handler.sheets
    }

    private fun parseRelationships(xml: ByteArray): Map<String, Relationship> {
        val handler = RelationshipsHandler()
        parseXml(xml, "workbook relationships", handler)
        return handler.relationships
    }

    private fun parseSharedStrings(xml: ByteArray): List<String> {
        val handler = SharedStringsHandler()
        parseXml(xml, "shared strings", handler)
        return handler.strings
    }

    private fun parseSheet(name: String, xml: ByteArray, shared: List<String>, limits: XlsxLimits): List<List<String>> {
        val handler = SheetHandler(name, shared, limits)
        parseXml(xml, "worksheet $name", handler)
        return handler.rows()
    }

    private fun parseXml(xml: ByteArray, part: String, handler: DefaultHandler) {
        try {
            val factory = SAXParserFactory.newInstance()
            factory.isNamespaceAware = true
            runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            val parser = factory.newSAXParser()
            parser.parse(InputSource(ByteArrayInputStream(xml)), handler)
        } catch (error: CancellationException) {
            throw error
        } catch (error: SAXException) {
            throw XlsxException("The workbook part $part is not valid XML (${error.message ?: "parse error"}).")
        } catch (error: IOException) {
            throw XlsxException("The workbook part $part could not be read.")
        } catch (error: Exception) {
            throw XlsxException("The workbook part $part could not be parsed.")
        }
    }

    private data class Relationship(val type: String, val target: String)

    private fun localName(localName: String?, qName: String?): String =
        localName?.takeIf { it.isNotEmpty() } ?: qName?.substringAfter(':') ?: ""

    private fun resolveTarget(baseDir: String, target: String): String {
        val raw = target.replace('\\', '/')
        val combined = if (raw.startsWith("/")) raw.trimStart('/') else baseDir.trimEnd('/') + "/" + raw
        val parts = ArrayList<String>()
        for (part in combined.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(part)
            }
        }
        return parts.joinToString("/")
    }

    private class WorkbookHandler : DefaultHandler() {
        val sheets = ArrayList<Pair<String, String>>()

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            if (localName(localName, qName) != "sheet") return
            val name = attributes.getValue("name")?.takeIf { it.isNotEmpty() } ?: return
            val relId = attributes.getValue(REL_NS, "id")
                ?: attributes.getValue("r:id")
                ?: attributes.getValue("id")
                ?: return
            sheets.add(name to relId)
        }
    }

    private class RelationshipsHandler : DefaultHandler() {
        val relationships = HashMap<String, Relationship>()

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            if (localName(localName, qName) != "Relationship") return
            val id = attributes.getValue("Id") ?: return
            val type = attributes.getValue("Type") ?: return
            val target = attributes.getValue("Target") ?: return
            relationships[id] = Relationship(type, target)
        }
    }

    private class SharedStringsHandler : DefaultHandler() {
        val strings = ArrayList<String>()
        private val current = StringBuilder()
        private var inItem = false
        private var inText = false
        private var phoneticDepth = 0

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            when (localName(localName, qName)) {
                "si" -> {
                    inItem = true
                    inText = false
                    phoneticDepth = 0
                    current.setLength(0)
                }
                "rPh" -> if (inItem) phoneticDepth += 1
                "t" -> if (inItem && phoneticDepth == 0) inText = true
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inItem && inText) current.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (localName(localName, qName)) {
                "t" -> inText = false
                "rPh" -> if (phoneticDepth > 0) phoneticDepth -= 1
                "si" -> {
                    if (inItem) strings.add(current.toString())
                    inItem = false
                    inText = false
                    phoneticDepth = 0
                    current.setLength(0)
                }
            }
        }
    }

    private class SheetHandler(
        private val sheetName: String,
        private val shared: List<String>,
        private val limits: XlsxLimits,
    ) : DefaultHandler() {
        private val rows = TreeMap<Int, MutableMap<Int, String>>()
        private var currentRow = -1
        private var inferredRow = -1
        private var inferredColumn = -1
        private var cellRow = -1
        private var cellColumn = -1
        private var cellType = ""
        private var inValue = false
        private var inInlineText = false
        private var inlinePhoneticDepth = 0
        private var cellValue: StringBuilder? = null
        private var cellInline: StringBuilder? = null

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            if (Thread.currentThread().isInterrupted) throw CancellationException()
            when (localName(localName, qName)) {
                "row" -> {
                    val declared = attributes.getValue("r")?.toIntOrNull()?.minus(1)
                    val rowIndex = declared ?: (inferredRow + 1)
                    checkRow(rowIndex)
                    inferredRow = rowIndex
                    currentRow = rowIndex
                    inferredColumn = -1
                    rows.getOrPut(rowIndex) { HashMap() }
                }
                "c" -> {
                    if (currentRow < 0) {
                        inferredRow += 1
                        checkRow(inferredRow)
                        currentRow = inferredRow
                        rows.getOrPut(currentRow) { HashMap() }
                    }
                    val reference = attributes.getValue("r")
                    if (reference != null) {
                        val parsed = parseReference(reference)
                        checkRow(parsed.first)
                        checkColumn(parsed.second)
                        cellRow = parsed.first
                        cellColumn = parsed.second
                        inferredColumn = parsed.second
                        rows.getOrPut(cellRow) { HashMap() }
                    } else {
                        val column = inferredColumn + 1
                        checkColumn(column)
                        cellRow = currentRow
                        cellColumn = column
                        inferredColumn = column
                    }
                    cellType = attributes.getValue("t")?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    cellValue = StringBuilder()
                    cellInline = StringBuilder()
                    inValue = false
                    inInlineText = false
                    inlinePhoneticDepth = 0
                }
                "v" -> inValue = true
                "is" -> Unit
                "rPh" -> if (cellType == "inlinestr" && cellColumn >= 0) inlinePhoneticDepth += 1
                "t" -> if (cellType == "inlinestr" && cellColumn >= 0 && inlinePhoneticDepth == 0) inInlineText = true
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inValue) cellValue?.append(ch, start, length)
            if (inInlineText) cellInline?.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (localName(localName, qName)) {
                "v" -> inValue = false
                "t" -> inInlineText = false
                "rPh" -> if (inlinePhoneticDepth > 0) inlinePhoneticDepth -= 1
                "is" -> {
                    inInlineText = false
                    inlinePhoneticDepth = 0
                }
                "c" -> finishCell()
                "row" -> {
                    currentRow = -1
                    inferredColumn = -1
                }
            }
        }

        private fun finishCell() {
            if (cellColumn < 0 || cellRow < 0) return
            val raw = cellValue?.toString().orEmpty()
            val value = when (cellType) {
                "inlinestr" -> cellInline?.toString().orEmpty()
                "s" -> {
                    if (raw.isEmpty()) "" else {
                        val index = raw.trim().toIntOrNull()
                            ?: throw XlsxException("The $sheetName sheet has an invalid shared string reference.")
                        shared.getOrNull(index)
                            ?: throw XlsxException("The $sheetName sheet references a missing shared string (index $index).")
                    }
                }
                "b" -> when (raw.trim().lowercase(Locale.ROOT)) {
                    "1", "true" -> "true"
                    "0", "false" -> "false"
                    else -> raw
                }
                "str", "e", "d" -> raw
                else -> raw
            }
            rows.getOrPut(cellRow) { HashMap() }[cellColumn] = value
            cellColumn = -1
            cellRow = -1
            cellType = ""
            cellValue = null
            cellInline = null
            inValue = false
            inInlineText = false
            inlinePhoneticDepth = 0
        }

        private fun checkRow(row: Int) {
            if (row < 0 || row >= limits.maxRows) {
                throw XlsxException("The $sheetName sheet exceeds the safe read size; no partial report was generated.")
            }
        }

        private fun checkColumn(column: Int) {
            if (column < 0 || column >= limits.maxColumns) {
                throw XlsxException("The $sheetName sheet has too many columns to read safely; no partial report was generated.")
            }
        }

        /** Returns zero-based (row, column) for an A1-style reference such as C12. */
        private fun parseReference(reference: String): Pair<Int, Int> {
            val trimmed = reference.trim()
            var index = 0
            var column = 0
            while (index < trimmed.length && trimmed[index].isLetter()) {
                val codepoint = trimmed[index].uppercaseChar()
                if (codepoint !in 'A'..'Z') throw XlsxException("The $sheetName sheet has an invalid cell reference ($reference).")
                column = column * 26 + (codepoint - 'A' + 1)
                index += 1
            }
            if (index == 0 || index >= trimmed.length) {
                throw XlsxException("The $sheetName sheet has an invalid cell reference ($reference).")
            }
            val rowDigits = trimmed.substring(index)
            if (rowDigits.any { !it.isDigit() }) {
                throw XlsxException("The $sheetName sheet has an invalid cell reference ($reference).")
            }
            val rowNumber = rowDigits.toIntOrNull()
                ?: throw XlsxException("The $sheetName sheet has an invalid cell reference ($reference).")
            return (rowNumber - 1) to (column - 1)
        }

        fun rows(): List<List<String>> {
            val dense = ArrayList<List<String>>(rows.size)
            var width = 0
            for (row in rows.values) {
                if (row.isEmpty()) continue
                for (column in row.keys) if (column + 1 > width) width = column + 1
            }
            for (row in rows.values) {
                if (row.isEmpty() || row.values.all { it.isEmpty() }) continue
                val cells = ArrayList<String>(width)
                for (column in 0 until width) cells.add(row[column] ?: "")
                dense.add(cells)
            }
            return dense
        }
    }
}
