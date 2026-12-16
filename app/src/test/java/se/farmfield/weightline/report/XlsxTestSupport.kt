package se.farmfield.weightline.report

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Builds small synthetic OOXML archives for XlsxReader and workbook-mapping tests. */
internal object XlsxTestSupport {
    data class Sheet(val name: String, val rows: List<List<Any?>>)

    enum class StringMode { INLINE, SHARED }

    private const val FIXED_TIME = 315532800000L

    fun escape(value: String): String = buildString(value.length + 16) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    fun columnName(column: Int): String {
        var value = column
        val name = StringBuilder()
        while (value > 0) {
            val remainder = (value - 1) % 26
            name.insert(0, ('A' + remainder))
            value = (value - 1) / 26
        }
        return name.toString()
    }

    fun number(value: Double): String {
        if (value == 0.0) return "0"
        if (value == Math.rint(value) && kotlin.math.abs(value) < 1e15) return value.toLong().toString()
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }

    fun sheetXml(rows: List<List<Any?>>, mode: StringMode = StringMode.INLINE, shared: MutableList<String> = mutableListOf()): String {
        val xml = StringBuilder()
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        xml.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
        rows.forEachIndexed { rowIndex, row ->
            xml.append("<row r=\"").append(rowIndex + 1).append("\">")
            row.forEachIndexed { columnIndex, raw ->
                if (raw == null) return@forEachIndexed
                val ref = columnName(columnIndex + 1) + (rowIndex + 1)
                when (raw) {
                    is Number -> xml.append("<c r=\"").append(ref).append("\"><v>")
                        .append(number(raw.toDouble())).append("</v></c>")
                    is Boolean -> xml.append("<c r=\"").append(ref).append("\" t=\"b\"><v>")
                        .append(if (raw) "1" else "0").append("</v></c>")
                    else -> {
                        val text = raw.toString()
                        if (text.isEmpty()) {
                            xml.append("<c r=\"").append(ref).append("\"/>")
                        } else if (mode == StringMode.INLINE) {
                            xml.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                                .append(escape(text)).append("</t></is></c>")
                        } else {
                            var index = shared.indexOf(text)
                            if (index < 0) {
                                index = shared.size
                                shared.add(text)
                            }
                            xml.append("<c r=\"").append(ref).append("\" t=\"s\"><v>").append(index).append("</v></c>")
                        }
                    }
                }
            }
            xml.append("</row>")
        }
        xml.append("</sheetData></worksheet>")
        return xml.toString()
    }

    fun workbookXml(sheetNames: List<String>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        append("<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" ")
        append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>")
        sheetNames.forEachIndexed { index, name ->
            append("<sheet name=\"").append(escape(name)).append("\" sheetId=\"").append(index + 1)
                .append("\" r:id=\"rId").append(index + 1).append("\"/>")
        }
        append("</sheets></workbook>")
    }

    fun relsXml(sheetCount: Int, targets: List<String>? = null): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        for (index in 1..sheetCount) {
            val target = targets?.getOrNull(index - 1) ?: "worksheets/sheet$index.xml"
            append("<Relationship Id=\"rId").append(index)
                .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"")
                .append(escape(target)).append("\"/>")
        }
        append("</Relationships>")
    }

    fun sharedStringsXml(strings: List<String>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        append("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" count=\"").append(strings.size)
            .append("\" uniqueCount=\"").append(strings.size).append("\">")
        strings.forEach { append("<si><t xml:space=\"preserve\">").append(escape(it)).append("</t></si>") }
        append("</sst>")
    }

    fun contentTypes(sheetCount: Int): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
        append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        for (index in 1..sheetCount) {
            append("<Override PartName=\"/xl/worksheets/sheet").append(index)
                .append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
        }
        append("</Types>")
    }

    fun zipRaw(entries: List<Pair<String, ByteArray>>): ByteArray {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer, StandardCharsets.UTF_8).use { zip ->
            entries.forEach { (name, bytes) ->
                val entry = ZipEntry(name)
                entry.setTime(FIXED_TIME)
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return buffer.toByteArray()
    }

    fun zipStrings(entries: List<Pair<String, String>>): ByteArray =
        zipRaw(entries.map { (name, text) -> name to text.toByteArray(StandardCharsets.UTF_8) })

    fun workbookBytes(sheets: List<Sheet>, mode: StringMode = StringMode.INLINE): ByteArray {
        val shared = mutableListOf<String>()
        val entries = mutableListOf<Pair<String, String>>()
        entries += "[Content_Types].xml" to contentTypes(sheets.size)
        entries += "xl/workbook.xml" to workbookXml(sheets.map { it.name })
        entries += "xl/_rels/workbook.xml.rels" to relsXml(sheets.size)
        sheets.forEachIndexed { index, sheet ->
            entries += "xl/worksheets/sheet${index + 1}.xml" to sheetXml(sheet.rows, mode, shared)
        }
        if (mode == StringMode.SHARED) entries += "xl/sharedStrings.xml" to sharedStringsXml(shared)
        return zipStrings(entries)
    }
}
