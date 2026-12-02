package com.example.imports

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class SpreadsheetFormat(val extension: String, val mimeType: String, val labelAr: String) {
    XLSX(
        extension = "xlsx",
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        labelAr = "Excel (.xlsx)"
    ),
    CSV(
        extension = "csv",
        mimeType = "text/csv",
        labelAr = "CSV (UTF-8)"
    )
}

data class ParsedSpreadsheet(
    val format: SpreadsheetFormat,
    val headers: List<String>,
    val rows: List<List<String>>
)

object SpreadsheetCodec {

    fun detectFormat(fileName: String?, bytes: ByteArray): SpreadsheetFormat {
        val lower = fileName.orEmpty().lowercase()
        if (lower.endsWith(".xlsx")) return SpreadsheetFormat.XLSX
        if (lower.endsWith(".csv") || lower.endsWith(".txt")) return SpreadsheetFormat.CSV
        // OOXML .xlsx is a ZIP file starting with PK\x03\x04
        if (bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()
        ) {
            return SpreadsheetFormat.XLSX
        }
        return SpreadsheetFormat.CSV
    }

    fun read(bytes: ByteArray, fileName: String? = null): ParsedSpreadsheet {
        val format = detectFormat(fileName, bytes)
        return when (format) {
            SpreadsheetFormat.XLSX -> readXlsx(ByteArrayInputStream(bytes))
            SpreadsheetFormat.CSV -> readCsv(ByteArrayInputStream(bytes))
        }
    }

    fun readCsv(input: InputStream): ParsedSpreadsheet {
        val rawBytes = input.readBytes()
        var text = String(rawBytes, StandardCharsets.UTF_8)
        if (text.startsWith("\uFEFF")) {
            text = text.removePrefix("\uFEFF")
        }
        val records = parseCsvRecords(text)
            .filter { row -> row.any { it.isNotBlank() } }
        if (records.isEmpty()) {
            return ParsedSpreadsheet(SpreadsheetFormat.CSV, emptyList(), emptyList())
        }
        val headers = records.first().map { it.trim() }
        val maxCols = maxOf(headers.size, records.maxOfOrNull { it.size } ?: headers.size)
        val paddedHeaders = headers + List((maxCols - headers.size).coerceAtLeast(0)) { "عمود ${headers.size + it + 1}" }
        val dataRows = records.drop(1).map { row ->
            if (row.size >= maxCols) row.take(maxCols)
            else row + List(maxCols - row.size) { "" }
        }
        return ParsedSpreadsheet(SpreadsheetFormat.CSV, paddedHeaders, dataRows)
    }

    fun writeCsv(headers: List<String>, rows: List<List<String>>, out: OutputStream) {
        val sb = StringBuilder()
        sb.append('\uFEFF')
        appendCsvRow(sb, headers)
        for (row in rows) {
            appendCsvRow(sb, row)
        }
        out.write(sb.toString().toByteArray(StandardCharsets.UTF_8))
        out.flush()
    }

    fun readXlsx(input: InputStream): ParsedSpreadsheet {
        val zipEntries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    zipEntries[entry.name.trimStart('/')] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val sharedStrings = zipEntries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
        val sheetPath = resolveFirstWorksheetPath(zipEntries)
            ?: throw IllegalArgumentException("ملف Excel لا يحتوي على ورقة عمل صالحة (worksheet)")
        val sheetBytes = zipEntries[sheetPath]
            ?: throw IllegalArgumentException("تعذّر قراءة ورقة البيانات من ملف Excel")

        val rawRows = parseWorksheetRows(sheetBytes, sharedStrings)
            .filter { row -> row.any { it.isNotBlank() } }
        if (rawRows.isEmpty()) {
            return ParsedSpreadsheet(SpreadsheetFormat.XLSX, emptyList(), emptyList())
        }
        val headers = rawRows.first().map { it.trim() }
        val maxCols = maxOf(headers.size, rawRows.maxOfOrNull { it.size } ?: headers.size)
        val paddedHeaders = headers + List((maxCols - headers.size).coerceAtLeast(0)) { "عمود ${headers.size + it + 1}" }
        val dataRows = rawRows.drop(1).map { row ->
            if (row.size >= maxCols) row.take(maxCols)
            else row + List(maxCols - row.size) { "" }
        }
        return ParsedSpreadsheet(SpreadsheetFormat.XLSX, paddedHeaders, dataRows)
    }

    fun writeXlsx(
        sheetTitle: String,
        headers: List<String>,
        rows: List<List<String>>,
        out: OutputStream
    ) {
        val cleanTitle = xmlEscape(sheetTitle.take(31).ifBlank { "Sheet1" })
        val allRows = buildList(rows.size + 1) {
            add(headers)
            addAll(rows)
        }
        val colCount = allRows.maxOfOrNull { it.size } ?: headers.size

        ZipOutputStream(out).use { zos ->
            writeZipEntry(
                zos,
                "[Content_Types].xml",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
                </Types>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            )

            writeZipEntry(
                zos,
                "_rels/.rels",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                </Relationships>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            )

            writeZipEntry(
                zos,
                "xl/_rels/workbook.xml.rels",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                </Relationships>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            )

            writeZipEntry(
                zos,
                "xl/workbook.xml",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets>
                    <sheet name="$cleanTitle" sheetId="1" r:id="rId1"/>
                  </sheets>
                </workbook>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            )

            writeZipEntry(
                zos,
                "xl/styles.xml",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <fonts count="2">
                    <font><sz val="11"/><name val="Arial"/></font>
                    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Arial"/></font>
                  </fonts>
                  <fills count="3">
                    <fill><patternFill patternType="none"/></fill>
                    <fill><patternFill patternType="gray125"/></fill>
                    <fill><patternFill patternType="solid"><fgColor rgb="FF1E292E"/></patternFill></fill>
                  </fills>
                  <borders count="1">
                    <border><left/><right/><top/><bottom/><diagonal/></border>
                  </borders>
                  <cellStyleXfs count="1">
                    <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
                  </cellStyleXfs>
                  <cellXfs count="2">
                    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
                    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
                  </cellXfs>
                </styleSheet>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            )

            zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            val writer = zos.bufferedWriter(StandardCharsets.UTF_8)
            writer.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            writer.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
            writer.append("""<sheetViews><sheetView workbookViewId="0" rightToLeft="1"/></sheetViews>""")
            writer.append("<sheetData>")

            allRows.forEachIndexed { rowIdx, row ->
                val rNum = rowIdx + 1
                writer.append("<row r=\"").append(rNum.toString()).append("\">")
                val styleAttr = if (rowIdx == 0) """ s="1"""" else ""
                for (cIdx in 0 until colCount) {
                    val value = row.getOrElse(cIdx) { "" }
                    if (value.isNotEmpty() || rowIdx == 0) {
                        val ref = "${columnIndexToLetters(cIdx)}$rNum"
                        val num = if (rowIdx > 0 && isStrictNumericCell(value)) value.trim() else null
                        if (num != null) {
                            writer.append("<c r=\"").append(ref).append("\"><v>").append(num).append("</v></c>")
                        } else {
                            writer.append("<c r=\"").append(ref).append("\"").append(styleAttr)
                                .append(""" t="inlineStr"><is><t xml:space="preserve">""")
                                .append(xmlEscape(value))
                                .append("</t></is></c>")
                        }
                    }
                }
                writer.append("</row>")
            }

            writer.append("</sheetData></worksheet>")
            writer.flush()
            zos.closeEntry()
        }
        out.flush()
    }

    fun writeXlsxToByteArray(sheetTitle: String, headers: List<String>, rows: List<List<String>>): ByteArray {
        val baos = ByteArrayOutputStream()
        writeXlsx(sheetTitle, headers, rows, baos)
        return baos.toByteArray()
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, bytes: ByteArray) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun resolveFirstWorksheetPath(entries: Map<String, ByteArray>): String? {
        if (entries.containsKey("xl/worksheets/sheet1.xml")) return "xl/worksheets/sheet1.xml"
        return entries.keys
            .filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
            .sorted()
            .firstOrNull()
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val list = ArrayList<String>(256)
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var inSi = false
        val current = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "si" -> {
                            inSi = true
                            current.setLength(0)
                        }
                        "t" -> if (inSi) {
                            current.append(parser.nextText())
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "si" && inSi) {
                        list.add(current.toString())
                        inSi = false
                    }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun parseWorksheetRows(bytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = ArrayList<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")

        var currentRow: MutableList<String>? = null
        var currentColIdx = -1
        var currentCellType = ""
        var inInlineString = false
        val cellBuffer = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> {
                            currentRow = ArrayList(12)
                        }
                        "c" -> {
                            val ref = parser.getAttributeValue(null, "r").orEmpty()
                            currentColIdx = parseColumnIndexFromRef(ref).takeIf { it >= 0 }
                                ?: ((currentRow?.size ?: 0))
                            currentCellType = parser.getAttributeValue(null, "t").orEmpty()
                            inInlineString = false
                            cellBuffer.setLength(0)
                        }
                        "is" -> inInlineString = true
                        "v", "t" -> {
                            val txt = parser.nextText()
                            if (inInlineString || currentCellType == "inlineStr" || parser.name == "v") {
                                cellBuffer.append(txt)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "is" -> inInlineString = false
                        "c" -> {
                            val row = currentRow
                            if (row != null && currentColIdx >= 0) {
                                while (row.size <= currentColIdx) row.add("")
                                val rawVal = cellBuffer.toString()
                                val resolved = when (currentCellType) {
                                    "s" -> {
                                        val idx = rawVal.trim().toIntOrNull()
                                        if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                                    }
                                    "b" -> if (rawVal.trim() == "1") "TRUE" else "FALSE"
                                    "e" -> ""
                                    else -> rawVal
                                }
                                row[currentColIdx] = resolved
                            }
                            currentColIdx = -1
                            currentCellType = ""
                        }
                        "row" -> {
                            val row = currentRow
                            if (row != null) {
                                rows.add(row)
                            }
                            currentRow = null
                        }
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun parseCsvRecords(input: String): List<List<String>> {
        val result = ArrayList<List<String>>()
        val currentRow = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\r' -> {
                        if (i + 1 < input.length && input[i + 1] == '\n') i++
                        currentRow.add(field.toString())
                        field.setLength(0)
                        result.add(currentRow.toList())
                        currentRow.clear()
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        result.add(currentRow.toList())
                        currentRow.clear()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            result.add(currentRow.toList())
        }
        return result
    }

    private fun appendCsvRow(sb: StringBuilder, row: List<String>) {
        row.forEachIndexed { idx, value ->
            if (idx > 0) sb.append(',')
            val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
            if (needsQuotes) {
                sb.append('"').append(value.replace("\"", "\"\"")).append('"')
            } else {
                sb.append(value)
            }
        }
        sb.append('\n')
    }

    private fun parseColumnIndexFromRef(ref: String): Int {
        if (ref.isBlank()) return -1
        var col = 0
        var foundLetter = false
        for (ch in ref) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
                foundLetter = true
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
                foundLetter = true
            } else if (ch in '0'..'9') {
                break
            }
        }
        return if (foundLetter) col - 1 else -1
    }

    private fun columnIndexToLetters(index: Int): String {
        var idx = index + 1
        val sb = StringBuilder()
        while (idx > 0) {
            val rem = (idx - 1) % 26
            sb.insert(0, ('A'.code + rem).toChar())
            idx = (idx - 1) / 26
        }
        return sb.toString()
    }

    private fun isStrictNumericCell(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("0") && trimmed.length > 1 && !trimmed.startsWith("0.")) return false
        return trimmed.toDoubleOrNull() != null &&
            !trimmed.equals("nan", ignoreCase = true) &&
            !trimmed.contains("e", ignoreCase = true)
    }

    private fun xmlEscape(text: String): String {
        val sb = StringBuilder(text.length + 16)
        for (ch in text) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> if (ch == '\t' || ch == '\n' || ch == '\r' || ch.code >= 0x20) sb.append(ch)
            }
        }
        return sb.toString()
    }
}
