package se.farmfield.weightline.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class XlsxReaderTest {
    private fun sheetXml(body: String): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
            "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>$body</sheetData></worksheet>"

    private fun workbookBytes(
        sheets: List<Pair<String, String>>,
        relTargets: List<String>? = null,
        entriesOverride: Map<String, String>? = null,
    ): ByteArray {
        val entries = LinkedHashMap<String, String>()
        entries["[Content_Types].xml"] = XlsxTestSupport.contentTypes(sheets.size)
        entries["xl/workbook.xml"] = XlsxTestSupport.workbookXml(sheets.map { it.first })
        entries["xl/_rels/workbook.xml.rels"] = XlsxTestSupport.relsXml(sheets.size, relTargets)
        sheets.forEachIndexed { index, (_, xml) ->
            val target = relTargets?.getOrNull(index) ?: "worksheets/sheet${index + 1}.xml"
            val path = if (target.startsWith("/")) target.trimStart('/') else "xl/" + target.removePrefix("../")
            entries[path] = xml
        }
        entriesOverride?.forEach { (key, value) -> entries[key] = value }
        return XlsxTestSupport.zipStrings(entries.map { it.key to it.value })
    }

    @Test
    fun sheetLookupUsesWorkbookOrderAndOnlyParsesRequestedSheets() {
        val bytes = XlsxTestSupport.workbookBytes(
            listOf(
                XlsxTestSupport.Sheet("Daily", listOf(listOf("date", "sleep_min"), listOf("2026-12-12", 420.0))),
                XlsxTestSupport.Sheet("Weekly", listOf(listOf("iso_week", "days_with_data"))),
                XlsxTestSupport.Sheet("Measurements", listOf(listOf("record_id", "local_date"))),
                XlsxTestSupport.Sheet("Workouts", listOf(listOf("record_id", "local_date"))),
                XlsxTestSupport.Sheet("Read Me", listOf(listOf("Tab", "Column", "Note"))),
            )
        )
        val all = XlsxReader.read(bytes)
        assertEquals(listOf("Daily", "Weekly", "Measurements", "Workouts", "Read Me"), all.sheetNames)
        assertEquals(listOf("date", "sleep_min"), all.requireSheet("Daily")[0])
        assertEquals(listOf("2026-12-12", "420"), all.requireSheet("Daily")[1])
        assertTrue(all.hasSheet("Read Me"))
        val missing = assertThrows(XlsxException::class.java) { all.requireSheet("Lab Results") }
        assertTrue(missing.message!!.contains("Required Lab Results sheet is missing"))

        val partial = XlsxReader.read(bytes, setOf("Daily", "Workouts"))
        assertEquals(listOf("Daily", "Weekly", "Measurements", "Workouts", "Read Me"), partial.sheetNames)
        assertNotNull(partial.sheet("Daily"))
        assertNotNull(partial.sheet("Workouts"))
        assertNull(partial.sheet("Measurements"))
        assertTrue(partial.hasSheet("Measurements"))
        assertNull(partial.sheet("Weekly"))
        val notParsed = assertThrows(XlsxException::class.java) { partial.requireSheet("Weekly") }
        assertTrue(notParsed.message!!.contains("was not parsed"))
    }

    @Test
    fun readsInlineStringsNumbersBooleansEmptyAndSparseCells() {
        val body = """
            <row r="1"><c r="A1" t="inlineStr"><is><t>date</t></is></c><c r="C1" t="inlineStr"><is><t>score</t></is></c></row>
            <row r="3"><c r="A3" t="inlineStr"><is><t>2026-12-12</t></is></c><c r="B3"/><c r="C3"><v>24.667</v></c><c r="D3" t="b"><v>1</v></c><c r="E3" t="b"><v>0</v></c></row>
            <row r="4"><c t="inlineStr"><is><t>no-ref</t></is></c><c><v>7</v></c></row>
            <row r="5"><c r="A5"/><c r="B5" t="inlineStr"><is><t/></is></c></row>
        """.trimIndent()
        val workbook = XlsxReader.read(
            workbookBytes(listOf("Daily" to sheetXml(body))),
            setOf("Daily"),
        )
        val rows = workbook.requireSheet("Daily")
        assertEquals(3, rows.size)
        assertEquals(listOf("date", "", "score", "", ""), rows[0])
        assertEquals(listOf("2026-12-12", "", "24.667", "true", "false"), rows[1])
        assertEquals(listOf("no-ref", "7", "", "", ""), rows[2])
    }

    @Test
    fun readsSharedStringsRichTextRunsAndFormulaValues() {
        val shared = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="4" uniqueCount="4">
              <si><t>Plain &amp; simple</t></si>
              <si><r><t>Rich </t></r><r><t>text &lt;ok&gt;</t></r></si>
              <si><t>Phonetic</t><rPh sb="0" eb="1"><t>ignored</t></rPh></si>
              <si><t xml:space="preserve">  spaced  </t></si>
            </sst>
        """.trimIndent()
        val body = """
            <row r="1">
              <c r="A1" t="s"><v>0</v></c>
              <c r="B1" t="s"><v>1</v></c>
              <c r="C1" t="s"><v>2</v></c>
              <c r="D1" t="s"><v>3</v></c>
              <c r="E1" t="str"><f>1+1</f><v>calc &amp; result</v></c>
              <c r="F1" t="e"><v>#DIV/0!</v></c>
            </row>
        """.trimIndent()
        val bytes = XlsxTestSupport.zipStrings(
            listOf(
                "xl/workbook.xml" to XlsxTestSupport.workbookXml(listOf("Measurements")),
                "xl/_rels/workbook.xml.rels" to XlsxTestSupport.relsXml(1),
                "xl/worksheets/sheet1.xml" to sheetXml(body),
                "xl/sharedStrings.xml" to shared,
            )
        )
        val rows = XlsxReader.read(bytes, setOf("Measurements")).requireSheet("Measurements")
        assertEquals(
            listOf("Plain & simple", "Rich text <ok>", "Phonetic", "  spaced  ", "calc & result", "#DIV/0!"),
            rows.single(),
        )
    }

    @Test
    fun inlineStringsDecodeXmlEntitiesAndPreserveWhitespace() {
        val body = """
            <row r="1"><c r="A1" t="inlineStr"><is><t xml:space="preserve"> a &lt; b &amp; &quot;c&quot; &gt; d &apos;q&apos; &#229; </t></is></c></row>
        """.trimIndent()
        val rows = XlsxReader.read(workbookBytes(listOf("Daily" to sheetXml(body))), setOf("Daily")).requireSheet("Daily")
        assertEquals(listOf(" a < b & \"c\" > d 'q' å "), rows.single())
    }

    @Test
    fun invalidOrMissingSharedStringsFailClearly() {
        val missingShared = workbookBytes(
            listOf("Daily" to sheetXml("""<row r="1"><c r="A1" t="s"><v>0</v></c></row>""")),
        )
        val error = assertThrows(XlsxException::class.java) {
            XlsxReader.read(missingShared, setOf("Daily"))
        }
        assertTrue(error.message!!.contains("missing shared string"))

        val outOfRange = workbookBytes(
            listOf("Daily" to sheetXml("""<row r="1"><c r="A1" t="s"><v>9</v></c></row>""")),
            entriesOverride = mapOf("xl/sharedStrings.xml" to XlsxTestSupport.sharedStringsXml(listOf("only"))),
        )
        assertTrue(assertThrows(XlsxException::class.java) { XlsxReader.read(outOfRange, setOf("Daily")) }
            .message!!.contains("missing shared string"))

        val invalidIndex = workbookBytes(
            listOf("Daily" to sheetXml("""<row r="1"><c r="A1" t="s"><v>abc</v></c></row>""")),
            entriesOverride = mapOf("xl/sharedStrings.xml" to XlsxTestSupport.sharedStringsXml(listOf("only"))),
        )
        assertTrue(assertThrows(XlsxException::class.java) { XlsxReader.read(invalidIndex, setOf("Daily")) }
            .message!!.contains("invalid shared string reference"))
    }

    @Test
    fun corruptTruncatedOrIncompleteArchivesFailClearly() {
        val random = XlsxReader.readTestBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        assertTrue(random.contains("not a valid .xlsx"))

        val valid = XlsxTestSupport.workbookBytes(
            listOf(XlsxTestSupport.Sheet("Daily", listOf(listOf("date"), listOf("2026-12-12")))),
        )
        val truncated = assertThrows(XlsxException::class.java) {
            XlsxReader.read(valid.copyOf(valid.size - 12))
        }
        assertTrue(truncated.message!!.isNotBlank())

        val missingWorkbook = XlsxTestSupport.zipStrings(listOf("notes.txt" to "not a workbook"))
        assertTrue(assertThrows(XlsxException::class.java) { XlsxReader.read(missingWorkbook) }
            .message!!.contains("missing xl/workbook.xml"))

        val missingRels = XlsxTestSupport.zipStrings(
            listOf("xl/workbook.xml" to XlsxTestSupport.workbookXml(listOf("Daily"))),
        )
        assertTrue(assertThrows(XlsxException::class.java) { XlsxReader.read(missingRels) }
            .message!!.contains("missing xl/_rels/workbook.xml.rels"))

        val missingSheetPart = XlsxTestSupport.zipStrings(
            listOf(
                "xl/workbook.xml" to XlsxTestSupport.workbookXml(listOf("Daily")),
                "xl/_rels/workbook.xml.rels" to XlsxTestSupport.relsXml(1),
            ),
        )
        assertTrue(assertThrows(XlsxException::class.java) { XlsxReader.read(missingSheetPart) }
            .message!!.contains("worksheet part for Daily is missing"))

        val badXml = workbookBytes(listOf("Daily" to sheetXml("""<row r="1"><c r="A1" t="inlineStr"><is><t>cut""").dropLast(20)))
        assertTrue(assertThrows(XlsxException::class.java) { XlsxReader.read(badXml) }
            .message!!.contains("not valid XML"))

        val noSheets = XlsxTestSupport.zipStrings(
            listOf(
                "xl/workbook.xml" to XlsxTestSupport.workbookXml(emptyList()),
                "xl/_rels/workbook.xml.rels" to XlsxTestSupport.relsXml(0),
            ),
        )
        assertTrue(assertThrows(XlsxException::class.java) { XlsxReader.read(noSheets) }
            .message!!.contains("contains no sheets"))

        val badReference = workbookBytes(listOf("Daily" to sheetXml("""<row r="1"><c r="1A"><v>1</v></c></row>""")))
        assertTrue(assertThrows(XlsxException::class.java) { XlsxReader.read(badReference) }
            .message!!.contains("invalid cell reference"))
    }

    @Test
    fun sizeAndLimitGuardsRejectOversizedInput() {
        val bytes = XlsxTestSupport.workbookBytes(
            listOf(
                XlsxTestSupport.Sheet("Daily", listOf(listOf("date", "value"), listOf("2026-12-12", 1.0))),
                XlsxTestSupport.Sheet("Read Me", listOf(listOf("Tab"))),
            )
        )
        assertTrue(assertThrows(XlsxException::class.java) {
            XlsxReader.read(bytes, limits = XlsxLimits(maxFileBytes = 32))
        }.message!!.contains("too large"))

        assertTrue(assertThrows(XlsxException::class.java) {
            XlsxReader.read(bytes, limits = XlsxLimits(maxEntries = 1))
        }.message!!.contains("too many parts"))

        assertTrue(assertThrows(XlsxException::class.java) {
            XlsxReader.read(bytes, limits = XlsxLimits(maxEntryBytes = 64))
        }.message!!.contains("too large to read safely"))

        assertTrue(assertThrows(XlsxException::class.java) {
            XlsxReader.read(bytes, limits = XlsxLimits(maxTotalUncompressedBytes = 200))
        }.message!!.contains("expands beyond"))

        val rowLimit = XlsxTestSupport.workbookBytes(
            listOf(XlsxTestSupport.Sheet("Daily", listOf(listOf("date"), listOf("a"), listOf("b")))),
        )
        assertTrue(assertThrows(XlsxException::class.java) {
            XlsxReader.read(rowLimit, limits = XlsxLimits(maxRows = 2))
        }.message!!.contains("exceeds the safe read size"))

        val columnLimit = XlsxTestSupport.workbookBytes(
            listOf(XlsxTestSupport.Sheet("Daily", listOf(listOf("a", "b", "c")))),
        )
        assertTrue(assertThrows(XlsxException::class.java) {
            XlsxReader.read(columnLimit, limits = XlsxLimits(maxColumns = 2))
        }.message!!.contains("too many columns"))

        val overLimit = XlsxTestSupport.workbookBytes(
            listOf(XlsxTestSupport.Sheet("Daily", listOf(listOf("date")))),
        )
        assertTrue(assertThrows(XlsxException::class.java) {
            XlsxReader.read(overLimit, setOf("Daily"), XlsxLimits(maxFileBytes = overLimit.size - 1))
        }.message!!.contains("too large"))
    }

    @Test
    fun worksheetRelationshipsResolveAbsoluteAndParentRelativeTargets() {
        val bytes = XlsxTestSupport.zipStrings(
            listOf(
                "xl/workbook.xml" to XlsxTestSupport.workbookXml(listOf("Daily", "Other")),
                "xl/_rels/workbook.xml.rels" to XlsxTestSupport.relsXml(2, listOf("/xl/worksheets/data1.xml", "../xl/worksheets/sheet2.xml")),
                "xl/worksheets/data1.xml" to sheetXml("""<row r="1"><c r="A1" t="inlineStr"><is><t>date</t></is></c></row>"""),
                "xl/worksheets/sheet2.xml" to sheetXml("""<row r="1"><c r="A1" t="inlineStr"><is><t>other</t></is></c></row>"""),
            )
        )
        val workbook = XlsxReader.read(bytes)
        assertEquals(listOf("date"), workbook.requireSheet("Daily").single())
        assertEquals(listOf("other"), workbook.requireSheet("Other").single())
    }

    @Test
    fun corruptCompressedEntryFailsCrcOrSizeCheck() {
        val raw = XlsxTestSupport.zipStrings(
            listOf(
                "xl/workbook.xml" to XlsxTestSupport.workbookXml(listOf("Daily")),
                "xl/_rels/workbook.xml.rels" to XlsxTestSupport.relsXml(1),
                "xl/worksheets/sheet1.xml" to sheetXml("""<row r="1"><c r="A1" t="inlineStr"><is><t>date</t></is></c></row>"""),
            )
        )
        val corrupted = raw.copyOf()
        // First local entry: 30-byte header + 15-byte name; flip a compressed payload byte.
        corrupted[46] = (corrupted[46].toInt() xor 0xFF).toByte()
        val error = assertThrows(XlsxException::class.java) { XlsxReader.read(corrupted) }
        assertTrue(error.message!!.contains("corrupt or truncated"))
    }

    @Test
    fun xlsxMimeIsStandard() {
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", XlsxReader.MIME)
        assertFalse(XlsxReader.MIME.contains("text/"))
    }
}

private fun XlsxReader.readTestBytes(bytes: ByteArray): String =
    assertThrows(XlsxException::class.java) { XlsxReader.read(bytes) }.message.orEmpty()
