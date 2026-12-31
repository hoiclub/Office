package com.example.engine

import com.example.domain.model.DocType
import com.example.domain.model.ExcelCell
import com.example.domain.model.ExcelSheet
import com.example.domain.model.ExcelWorkbookModel
import com.example.domain.model.ParagraphStyleType
import com.example.domain.model.TextAlignType
import com.example.domain.model.WordBlock
import com.example.domain.model.WordDocumentModel
import com.example.domain.model.WordPageSetup
import com.example.domain.model.WordParagraph
import com.example.domain.model.WordRun
import com.example.domain.model.WordTable
import com.example.domain.model.WordTableCell
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.ZipInputStream

enum class ExternalContainerKind {
    PDF,
    DOCX_ZIP,
    XLSX_ZIP,
    HTML_OR_XML_TABLE,
    CSV_OR_TSV,
    PLAIN_TEXT,
    LEGACY_OLE2,
    UNKNOWN
}

data class DetectedExternalFile(
    val docType: DocType,
    val containerKind: ExternalContainerKind,
    val extension: String
)

object ExternalFileHelper {

    fun detectFileType(
        displayName: String?,
        mimeType: String?,
        bytes: ByteArray
    ): DetectedExternalFile {
        val lowerName = displayName.orEmpty().trim().lowercase()
        val ext = lowerName.substringAfterLast('.', "")
        val lowerMime = mimeType.orEmpty().trim().lowercase()

        // 1. PDF magic signature (%PDF-)
        if (bytes.size >= 5 && isPdfBytes(bytes)) {
            return DetectedExternalFile(DocType.PDF, ExternalContainerKind.PDF, "pdf")
        }

        // 2. OOXML ZIP signature (PK\u0003\u0004)
        if (bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()
        ) {
            val zipKind = inspectZipContainer(bytes)
            if (zipKind != null) return zipKind
        }

        // 3. Legacy OLE2 Binary (.doc / .xls): D0 CF 11 E0 A1 B1 1A E1
        if (isOle2Bytes(bytes)) {
            val cfb = Ole2CompoundFile.parse(bytes)
            val hasWorkbook = cfb?.getStream("Workbook", "Book") != null
            val hasWordDoc = cfb?.getStream("WordDocument") != null
            val isExcel = when {
                hasWorkbook -> true
                hasWordDoc -> false
                else -> ext == "xls" || ext == "xlt" ||
                    lowerMime.contains("excel") || lowerMime.contains("msexcel") || lowerMime.contains("xls")
            }
            return if (isExcel) {
                DetectedExternalFile(DocType.EXCEL, ExternalContainerKind.LEGACY_OLE2, "xls")
            } else {
                DetectedExternalFile(DocType.WORD, ExternalContainerKind.LEGACY_OLE2, "doc")
            }
        }

        // 4. HTML / WordprocessingML 2003 / SpreadsheetML XML exported as .xls or .doc
        val headText = bytes.copyOfRange(0, minOf(bytes.size, 2048))
            .toString(Charsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            .lowercase()

        if (headText.contains("progid=\"word.document\"") ||
            headText.contains("<w:worddocument") ||
            headText.contains("schemas.microsoft.com/office/word/2003/wordml") ||
            headText.contains("schemas-microsoft-com:office:word")
        ) {
            return DetectedExternalFile(DocType.WORD, ExternalContainerKind.HTML_OR_XML_TABLE, "doc")
        }

        if (headText.startsWith("<html") ||
            headText.startsWith("<!doctype") ||
            headText.startsWith("<table") ||
            headText.contains("schemas-microsoft-com:office:spreadsheet") ||
            headText.contains("<workbook") ||
            headText.contains("<worksheet")
        ) {
            val isWordDoc = ext == "doc" || lowerMime.contains("msword") || lowerMime.contains("word")
            return if (isWordDoc && !headText.contains("<worksheet") && !headText.contains("<workbook")) {
                DetectedExternalFile(DocType.WORD, ExternalContainerKind.HTML_OR_XML_TABLE, "doc")
            } else {
                DetectedExternalFile(DocType.EXCEL, ExternalContainerKind.HTML_OR_XML_TABLE, "xls")
            }
        }

        // 5. CSV / TSV
        if (ext == "csv" || ext == "tsv" ||
            lowerMime.contains("csv") || lowerMime.contains("tab-separated-values")
        ) {
            return DetectedExternalFile(DocType.EXCEL, ExternalContainerKind.CSV_OR_TSV, "csv")
        }

        // 6. Extension fallback
        when (ext) {
            "pdf" -> return DetectedExternalFile(DocType.PDF, ExternalContainerKind.PDF, "pdf")
            "xlsx", "xlsm", "xltx" ->
                return DetectedExternalFile(DocType.EXCEL, ExternalContainerKind.XLSX_ZIP, "xlsx")
            "xls" ->
                return DetectedExternalFile(DocType.EXCEL, ExternalContainerKind.CSV_OR_TSV, "xls")
            "docx", "docm", "dotx" ->
                return DetectedExternalFile(DocType.WORD, ExternalContainerKind.DOCX_ZIP, "docx")
            "doc", "txt", "md", "rtf", "log" ->
                return DetectedExternalFile(DocType.WORD, ExternalContainerKind.PLAIN_TEXT, ext)
        }

        // 7. MIME fallback
        return when {
            lowerMime.contains("pdf") ->
                DetectedExternalFile(DocType.PDF, ExternalContainerKind.PDF, "pdf")
            lowerMime.contains("spreadsheet") ||
                lowerMime.contains("excel") ||
                lowerMime.contains("msexcel") ||
                lowerMime.contains("xls") ->
                DetectedExternalFile(DocType.EXCEL, ExternalContainerKind.XLSX_ZIP, "xlsx")
            lowerMime.contains("word") ||
                lowerMime.contains("msword") ->
                DetectedExternalFile(DocType.WORD, ExternalContainerKind.DOCX_ZIP, "docx")
            else ->
                DetectedExternalFile(DocType.WORD, ExternalContainerKind.PLAIN_TEXT, "txt")
        }
    }

    private fun isPdfBytes(bytes: ByteArray): Boolean {
        val limit = minOf(bytes.size - 5, 1024)
        for (i in 0..limit) {
            if (bytes[i] == '%'.code.toByte() &&
                bytes[i + 1] == 'P'.code.toByte() &&
                bytes[i + 2] == 'D'.code.toByte() &&
                bytes[i + 3] == 'F'.code.toByte() &&
                bytes[i + 4] == '-'.code.toByte()
            ) {
                return true
            }
        }
        return false
    }

    private fun isOle2Bytes(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        return bytes[0] == 0xD0.toByte() &&
            bytes[1] == 0xCF.toByte() &&
            bytes[2] == 0x11.toByte() &&
            bytes[3] == 0xE0.toByte() &&
            bytes[4] == 0xA1.toByte() &&
            bytes[5] == 0xB1.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0xE1.toByte()
    }

    private fun inspectZipContainer(bytes: ByteArray): DetectedExternalFile? {
        return runCatching {
            var hasWord = false
            var hasExcel = false
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.lowercase()
                    if (name.startsWith("xl/") || name == "xl/workbook.xml") {
                        hasExcel = true
                        break
                    }
                    if (name.startsWith("word/") || name == "word/document.xml") {
                        hasWord = true
                        break
                    }
                    entry = zis.nextEntry
                }
            }
            when {
                hasExcel -> DetectedExternalFile(DocType.EXCEL, ExternalContainerKind.XLSX_ZIP, "xlsx")
                hasWord -> DetectedExternalFile(DocType.WORD, ExternalContainerKind.DOCX_ZIP, "docx")
                else -> null
            }
        }.getOrNull()
    }

    /**
     * Parses HTML <table> or SpreadsheetML XML (.xls web exports) into an ExcelWorkbookModel.
     */
    fun parseHtmlOrXmlTableToWorkbook(bytes: ByteArray, title: String): ExcelWorkbookModel {
        val raw = bytes.toString(Charsets.UTF_8)
        val rows = ArrayList<List<String>>()
        val trRegex = Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val tdRegex = Regex("<t[dh][^>]*>(.*?)</t[dh]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val xmlRowRegex = Regex("<(?:ss:)?Row[^>]*>(.*?)</(?:ss:)?Row>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val xmlDataRegex = Regex("<(?:ss:)?Data[^>]*>(.*?)</(?:ss:)?Data>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

        val xmlMatches = xmlRowRegex.findAll(raw).toList()
        if (xmlMatches.isNotEmpty()) {
            for (rowMatch in xmlMatches) {
                val rowVals = xmlDataRegex.findAll(rowMatch.groupValues[1])
                    .map { decodeHtmlEntities(stripHtmlTags(it.groupValues[1])).trim() }
                    .toList()
                if (rowVals.isNotEmpty()) rows.add(rowVals)
            }
        } else {
            for (trMatch in trRegex.findAll(raw)) {
                val rowVals = tdRegex.findAll(trMatch.groupValues[1])
                    .map { decodeHtmlEntities(stripHtmlTags(it.groupValues[1])).trim() }
                    .toList()
                if (rowVals.isNotEmpty()) rows.add(rowVals)
            }
        }

        if (rows.isEmpty()) {
            return XlsxEngine.parseCsv(ByteArrayInputStream(bytes), title)
        }

        val cells = LinkedHashMap<Pair<Int, Int>, ExcelCell>()
        var maxCol = 0
        rows.forEachIndexed { r, rowList ->
            rowList.forEachIndexed { c, value ->
                maxCol = maxOf(maxCol, c)
                if (value.isNotEmpty()) {
                    cells[r to c] = ExcelCell(
                        row = r,
                        col = c,
                        rawInput = value,
                        isBold = r == 0
                    )
                }
            }
        }
        val sheet = FormulaEvaluator.evaluateSheet(
            ExcelSheet(
                name = "Trang tính 1",
                rowCount = maxOf(rows.size + 10, 30),
                colCount = maxOf(maxCol + 4, 10),
                cells = cells
            )
        )
        return ExcelWorkbookModel(title = title, sheets = listOf(sheet))
    }

    /**
     * Parses Word 2003 WordprocessingML XML (.doc) or HTML (.doc) while preserving full table
     * row/column structure, colspan/rowspan, borders, and nested tables.
     */
    fun parseHtmlOrXmlToWord(bytes: ByteArray, title: String): WordDocumentModel {
        val raw = bytes.toString(Charsets.UTF_8)
        val head = raw.trimStart('\uFEFF', ' ', '\t', '\r', '\n').take(2048).lowercase(Locale.US)
        if (head.contains("<w:worddocument") ||
            head.contains("schemas.microsoft.com/office/word/2003/wordml") ||
            head.contains("<w:body")
        ) {
            val xmlDoc = runCatching { DocxEngine.parseWordprocessingMlXml(bytes, title) }.getOrNull()
            if (xmlDoc != null && xmlDoc.blocks.isNotEmpty()) {
                return xmlDoc
            }
        }

        val blocks = parseHtmlDocumentToWordBlocks(raw)
        return if (blocks.isNotEmpty()) {
            WordDocumentModel(title = title, blocks = blocks)
        } else {
            val cleaned = decodeHtmlEntities(stripHtmlTags(raw))
            DocxEngine.parsePlainText(ByteArrayInputStream(cleaned.toByteArray(Charsets.UTF_8)), title)
        }
    }

    private class HtmlCellDraft(
        val isHeader: Boolean,
        val colSpan: Int,
        val rowSpan: Int,
        val align: TextAlignType,
        val bgHex: String?,
        val paragraphs: MutableList<WordParagraph> = mutableListOf(),
        val nestedTables: MutableList<WordTable> = mutableListOf(),
        val currentRuns: MutableList<WordRun> = mutableListOf(),
        var currentParaAlign: TextAlignType = align
    )

    private class HtmlRowDraft {
        val cells = mutableListOf<HtmlCellDraft>()
        var currentCell: HtmlCellDraft? = null
    }

    private class HtmlTableDraft(val hasBorders: Boolean) {
        val rows = mutableListOf<HtmlRowDraft>()
        var currentRow: HtmlRowDraft? = null
    }

    private fun parseHtmlDocumentToWordBlocks(rawHtml: String): List<WordBlock> {
        val cleaned = rawHtml
            .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("<(head|style|script|xml)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")

        val blocks = mutableListOf<WordBlock>()
        val tableStack = ArrayDeque<HtmlTableDraft>()
        val activeParagraphRuns = mutableListOf<WordRun>()
        var inParagraphTag = false
        var activeParaStyle = ParagraphStyleType.NORMAL
        var activeParaAlign = TextAlignType.LEFT

        var boldDepth = 0
        var italicDepth = 0
        var underlineDepth = 0

        fun flushOutsideParagraph(forceEmpty: Boolean = false) {
            val text = activeParagraphRuns.joinToString("") { it.text }.trim()
            if (text.isNotEmpty() || forceEmpty) {
                if (text.isNotEmpty()) {
                    blocks.add(
                        WordBlock.Paragraph(
                            WordParagraph(
                                text = text,
                                style = activeParaStyle,
                                align = activeParaAlign,
                                isBold = activeParagraphRuns.any { it.isBold } || activeParaStyle == ParagraphStyleType.HEADING_1 || activeParaStyle == ParagraphStyleType.HEADING_2,
                                isItalic = activeParagraphRuns.any { it.isItalic },
                                isUnderline = activeParagraphRuns.any { it.isUnderline },
                                fontSizeSp = activeParaStyle.defaultFontSizeSp,
                                runs = activeParagraphRuns.toList(),
                                listMarker = if (activeParaStyle == ParagraphStyleType.BULLET) "•" else null
                            )
                        )
                    )
                }
            }
            activeParagraphRuns.clear()
            inParagraphTag = false
            activeParaStyle = ParagraphStyleType.NORMAL
            activeParaAlign = TextAlignType.LEFT
        }

        fun flushCellParagraph(cell: HtmlCellDraft) {
            val rawRuns = cell.currentRuns.toList()
            cell.currentRuns.clear()
            val text = rawRuns.joinToString("") { it.text }.trim()
            if (text.isNotEmpty()) {
                cell.paragraphs.add(
                    WordParagraph(
                        text = text,
                        align = cell.currentParaAlign,
                        isBold = rawRuns.any { it.isBold } || cell.isHeader,
                        isItalic = rawRuns.any { it.isItalic },
                        isUnderline = rawRuns.any { it.isUnderline },
                        fontSizeSp = 11,
                        runs = if (cell.isHeader) rawRuns.map { it.copy(isBold = true) } else rawRuns
                    )
                )
            }
            cell.currentParaAlign = cell.align
        }

        fun appendText(rawText: String) {
            val normalized = decodeHtmlEntities(rawText)
                .replace(Regex("[\\r\\n\\t ]+"), " ")
            if (normalized.isEmpty()) return
            val curCell = tableStack.lastOrNull()?.currentRow?.currentCell
            val targetRuns = curCell?.currentRuns ?: activeParagraphRuns
            if (targetRuns.isEmpty() && normalized.isBlank()) return
            val run = WordRun(
                text = normalized,
                isBold = boldDepth > 0 || (curCell?.isHeader == true),
                isItalic = italicDepth > 0,
                isUnderline = underlineDepth > 0
            )
            val prev = targetRuns.lastOrNull()
            if (prev != null && prev.copy(text = "") == run.copy(text = "")) {
                targetRuns[targetRuns.lastIndex] = prev.copy(text = prev.text + normalized)
            } else {
                targetRuns.add(run)
            }
        }

        val tokenRegex = Regex("(<[^>]+>)|([^<]+)")
        for (match in tokenRegex.findAll(cleaned)) {
            val tagToken = match.groups[1]?.value
            val textToken = match.groups[2]?.value
            if (textToken != null) {
                appendText(textToken)
                continue
            }
            if (tagToken == null) continue

            val inner = tagToken.removePrefix("<").removeSuffix(">").trim()
            if (inner.isEmpty() || inner.startsWith("!") || inner.startsWith("?")) continue
            val isClosing = inner.startsWith("/")
            val tagBody = if (isClosing) inner.drop(1).trim() else inner
            val tagName = tagBody.substringBefore(' ').substringBefore('/').lowercase(Locale.US)

            if (isClosing) {
                when (tagName) {
                    "b", "strong" -> if (boldDepth > 0) boldDepth--
                    "i", "em" -> if (italicDepth > 0) italicDepth--
                    "u" -> if (underlineDepth > 0) underlineDepth--
                    "p", "div", "li", "h1", "h2", "h3", "h4", "h5", "h6" -> {
                        val curCell = tableStack.lastOrNull()?.currentRow?.currentCell
                        if (curCell != null) {
                            flushCellParagraph(curCell)
                        } else {
                            flushOutsideParagraph()
                        }
                    }
                    "td", "th" -> {
                        val curRow = tableStack.lastOrNull()?.currentRow
                        val curCell = curRow?.currentCell
                        if (curCell != null) {
                            flushCellParagraph(curCell)
                            curRow.cells.add(curCell)
                            curRow.currentCell = null
                        }
                    }
                    "tr" -> {
                        val curTbl = tableStack.lastOrNull()
                        val curRow = curTbl?.currentRow
                        if (curRow != null) {
                            curRow.currentCell?.let { cell ->
                                flushCellParagraph(cell)
                                curRow.cells.add(cell)
                                curRow.currentCell = null
                            }
                            if (curRow.cells.isNotEmpty()) curTbl.rows.add(curRow)
                            curTbl.currentRow = null
                        }
                    }
                    "table" -> {
                        val finished = tableStack.removeLastOrNull() ?: continue
                        finished.currentRow?.let { row ->
                            row.currentCell?.let { c ->
                                flushCellParagraph(c)
                                row.cells.add(c)
                            }
                            if (row.cells.isNotEmpty()) finished.rows.add(row)
                        }
                        val wordTable = buildWordTableFromHtml(finished) ?: continue
                        val parentCell = tableStack.lastOrNull()?.currentRow?.currentCell
                        if (parentCell != null) {
                            parentCell.nestedTables.add(wordTable)
                        } else {
                            flushOutsideParagraph()
                            blocks.add(WordBlock.Table(wordTable))
                        }
                    }
                }
            } else {
                when (tagName) {
                    "b", "strong" -> boldDepth++
                    "i", "em" -> italicDepth++
                    "u" -> underlineDepth++
                    "br" -> {
                        val curCell = tableStack.lastOrNull()?.currentRow?.currentCell
                        if (curCell != null) {
                            flushCellParagraph(curCell)
                        } else {
                            val targetRuns = activeParagraphRuns
                            targetRuns.add(WordRun(text = "\n", isBold = boldDepth > 0, isItalic = italicDepth > 0, isUnderline = underlineDepth > 0))
                        }
                    }
                    "table" -> {
                        if (tableStack.isEmpty()) flushOutsideParagraph()
                        val borderAttr = extractHtmlAttr(tagBody, "border")
                        val styleAttr = extractHtmlAttr(tagBody, "style").lowercase(Locale.US)
                        val hasBorders = when {
                            borderAttr == "0" -> styleAttr.contains("border:") && !styleAttr.contains("border:none") && !styleAttr.contains("border: 0")
                            else -> true
                        }
                        tableStack.addLast(HtmlTableDraft(hasBorders = hasBorders))
                    }
                    "tr" -> {
                        val curTbl = tableStack.lastOrNull() ?: continue
                        curTbl.currentRow?.let { prev ->
                            if (prev.cells.isNotEmpty()) curTbl.rows.add(prev)
                        }
                        curTbl.currentRow = HtmlRowDraft()
                    }
                    "td", "th" -> {
                        val curTbl = tableStack.lastOrNull() ?: continue
                        if (curTbl.currentRow == null) curTbl.currentRow = HtmlRowDraft()
                        val curRow = curTbl.currentRow!!
                        val colSpan = extractHtmlAttr(tagBody, "colspan").toIntOrNull()?.coerceAtLeast(1) ?: 1
                        val rowSpan = extractHtmlAttr(tagBody, "rowspan").toIntOrNull()?.coerceAtLeast(1) ?: 1
                        val align = parseHtmlAlign(tagBody) ?: if (tagName == "th") TextAlignType.CENTER else TextAlignType.LEFT
                        val bg = extractHtmlBgHex(tagBody) ?: if (tagName == "th") "#E9EEF7" else null
                        curRow.currentCell = HtmlCellDraft(
                            isHeader = tagName == "th",
                            colSpan = colSpan,
                            rowSpan = rowSpan,
                            align = align,
                            bgHex = bg
                        )
                    }
                    "h1", "h2", "h3", "h4", "h5", "h6", "p", "div", "li" -> {
                        val curCell = tableStack.lastOrNull()?.currentRow?.currentCell
                        val align = parseHtmlAlign(tagBody)
                        if (curCell != null) {
                            flushCellParagraph(curCell)
                            if (align != null) curCell.currentParaAlign = align
                        } else {
                            if (inParagraphTag || activeParagraphRuns.isNotEmpty()) flushOutsideParagraph()
                            inParagraphTag = true
                            activeParaAlign = align ?: TextAlignType.LEFT
                            activeParaStyle = when (tagName) {
                                "h1" -> ParagraphStyleType.HEADING_1
                                "h2", "h3" -> ParagraphStyleType.HEADING_2
                                "li" -> ParagraphStyleType.BULLET
                                else -> ParagraphStyleType.NORMAL
                            }
                        }
                    }
                }
            }
        }
        flushOutsideParagraph()
        return blocks
    }

    private fun buildWordTableFromHtml(draft: HtmlTableDraft): WordTable? {
        val rawRows = draft.rows.filter { it.cells.isNotEmpty() }
        if (rawRows.isEmpty()) return null

        val gridSlots = mutableListOf<MutableList<WordTableCell?>>()
        var maxCols = 1

        rawRows.forEachIndexed { rIdx, row ->
            while (gridSlots.size <= rIdx) gridSlots.add(mutableListOf())
            var colCursor = 0
            row.cells.forEach { cell ->
                val curRowSlots = gridSlots[rIdx]
                while (colCursor < curRowSlots.size && curRowSlots[colCursor] != null) {
                    colCursor++
                }
                val spanC = cell.colSpan.coerceAtLeast(1)
                val spanR = cell.rowSpan.coerceAtLeast(1)
                maxCols = maxOf(maxCols, colCursor + spanC)

                val plain = buildString {
                    append(cell.paragraphs.joinToString("\n") { it.text }.trimEnd())
                    if (cell.nestedTables.isNotEmpty()) {
                        val ntText = cell.nestedTables.joinToString("\n") { nt ->
                            nt.rows.joinToString("\n") { nr -> nr.joinToString(" | ") }
                        }
                        if (ntText.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append(ntText)
                        }
                    }
                }

                val anchorCell = WordTableCell(
                    text = plain,
                    paragraphs = cell.paragraphs.ifEmpty { listOf(WordParagraph(text = plain, align = cell.align, isBold = cell.isHeader)) },
                    nestedTables = cell.nestedTables.toList(),
                    align = cell.align,
                    backgroundHex = cell.bgHex,
                    colSpan = spanC,
                    rowSpan = spanR,
                    isMergedContinuation = false,
                    borderTop = draft.hasBorders,
                    borderBottom = draft.hasBorders,
                    borderLeft = draft.hasBorders,
                    borderRight = draft.hasBorders
                )

                while (curRowSlots.size < colCursor + spanC) curRowSlots.add(null)
                curRowSlots[colCursor] = anchorCell
                for (k in 1 until spanC) {
                    // Place dummy sentinel in curRowSlots only during grid occupation check (not emitted)
                    curRowSlots[colCursor + k] = SENTINEL_COLSPAN_OCCUPIED
                }

                // Reserve rowspan continuation cells in rows below
                for (rOff in 1 until spanR) {
                    val rr = rIdx + rOff
                    while (gridSlots.size <= rr) gridSlots.add(mutableListOf())
                    val targetRow = gridSlots[rr]
                    while (targetRow.size < colCursor + spanC) targetRow.add(null)
                    targetRow[colCursor] = WordTableCell(
                        text = "",
                        colSpan = spanC,
                        rowSpan = 1,
                        isMergedContinuation = true,
                        borderTop = false,
                        borderBottom = draft.hasBorders && (rOff == spanR - 1),
                        borderLeft = draft.hasBorders,
                        borderRight = draft.hasBorders
                    )
                    for (k in 1 until spanC) {
                        targetRow[colCursor + k] = SENTINEL_COLSPAN_OCCUPIED
                    }
                }

                colCursor += spanC
            }
        }

        val richRows = gridSlots.map { slots ->
            val out = mutableListOf<WordTableCell>()
            var c = 0
            while (c < maxCols) {
                val item = slots.getOrNull(c)
                if (item === SENTINEL_COLSPAN_OCCUPIED) {
                    c++
                    continue
                }
                if (item != null) {
                    out.add(item)
                    c += item.colSpan.coerceAtLeast(1)
                } else {
                    out.add(
                        WordTableCell(
                            text = "",
                            borderTop = draft.hasBorders,
                            borderBottom = draft.hasBorders,
                            borderLeft = draft.hasBorders,
                            borderRight = draft.hasBorders
                        )
                    )
                    c++
                }
            }
            out
        }

        val plainRows = richRows.map { row -> row.map { it.text } }
        return WordTable(
            rows = plainRows,
            richRows = richRows,
            hasBorders = draft.hasBorders
        )
    }

    private val SENTINEL_COLSPAN_OCCUPIED = WordTableCell(text = "__COLSPAN_SENTINEL__")

    private fun extractHtmlAttr(tagBody: String, attrName: String): String {
        val regex = Regex("""\b$attrName\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
        val m = regex.find(tagBody) ?: return ""
        return (m.groups[1]?.value ?: m.groups[2]?.value ?: m.groups[3]?.value).orEmpty().trim()
    }

    private fun parseHtmlAlign(tagBody: String): TextAlignType? {
        val attr = extractHtmlAttr(tagBody, "align").lowercase(Locale.US)
        val style = extractHtmlAttr(tagBody, "style").lowercase(Locale.US)
        val raw = when {
            attr.isNotEmpty() -> attr
            style.contains("text-align:") -> style.substringAfter("text-align:").substringBefore(';').trim()
            else -> ""
        }
        return when (raw) {
            "center" -> TextAlignType.CENTER
            "right", "end" -> TextAlignType.RIGHT
            "justify" -> TextAlignType.JUSTIFY
            "left", "start" -> TextAlignType.LEFT
            else -> null
        }
    }

    private fun extractHtmlBgHex(tagBody: String): String? {
        val bg = extractHtmlAttr(tagBody, "bgcolor")
        if (bg.isNotEmpty()) {
            DocxEngine.normalizeColorHex(bg)?.let { return it }
        }
        val style = extractHtmlAttr(tagBody, "style").lowercase(Locale.US)
        if (style.contains("background-color:")) {
            val raw = style.substringAfter("background-color:").substringBefore(';').trim()
            DocxEngine.normalizeColorHex(raw)?.let { return it }
        }
        return null
    }

    private data class Ole2DocPiece(
        val text: String,
        val isCompressed: Boolean,
        val startByteFc: Int
    ) {
        fun fcForIndex(idx: Int): Int = if (isCompressed) startByteFc + idx else startByteFc + idx * 2
    }

    private data class Ole2TableBorders(
        val top: Boolean? = null,
        val left: Boolean? = null,
        val bottom: Boolean? = null,
        val right: Boolean? = null,
        val insideH: Boolean? = null,
        val insideV: Boolean? = null
    )

    private data class Ole2TcDef(
        val fFirstMerged: Boolean = false,
        val fMerged: Boolean = false,
        val fVertMerge: Boolean = false,
        val fVertRestart: Boolean = false,
        val verticalAlign: String = "top",
        val borderTop: Boolean? = null,
        val borderLeft: Boolean? = null,
        val borderBottom: Boolean? = null,
        val borderRight: Boolean? = null
    )

    private data class Ole2ChpProps(
        val isBold: Boolean = false,
        val isItalic: Boolean = false,
        val isUnderline: Boolean = false,
        val fontSizePt: Float? = null
    )

    private data class Ole2ChpRun(
        val fcStart: Int,
        val fcEnd: Int,
        val props: Ole2ChpProps
    )

    private data class Ole2PapxProps(
        val inTable: Boolean = false,
        val isTtp: Boolean = false,
        val hasTableRowSprm: Boolean = false,
        val tableDepth: Int = 0,
        val isInnerCell: Boolean = false,
        val isInnerTtp: Boolean = false,
        val align: TextAlignType? = null,
        val spacingBeforePt: Float? = null,
        val spacingAfterPt: Float? = null,
        val centersTwips: List<Int> = emptyList(),
        val colWidthsTwips: List<Int> = emptyList(),
        val tcDefs: List<Ole2TcDef> = emptyList(),
        val tableBorders: Ole2TableBorders? = null
    )

    private data class Ole2PapxRun(
        val fcStart: Int,
        val fcEnd: Int,
        val props: Ole2PapxProps
    )

    private data class Ole2DocSegment(
        val text: String,
        val markChar: Char,
        val props: Ole2PapxProps,
        val runs: List<WordRun> = emptyList()
    )

    private data class Ole2RawCell(
        val paragraphs: List<WordParagraph>,
        val nestedTables: List<WordTable> = emptyList()
    )

    private data class Ole2RawRow(
        val cells: List<Ole2RawCell>,
        val ttpProps: Ole2PapxProps
    )

    /**
     * Parses legacy binary .doc (Word 97-2003 OLE2 FIB + PieceTable + PlcfBtePapx/Chpx + PlcfSed)
     * preserving page setup, paragraphs, character styles, alignment, table rows/columns,
     * horizontal/vertical cell merges, and borders.
     */
    fun extractLegacyOle2ToWord(bytes: ByteArray, title: String): WordDocumentModel {
        val cfb = Ole2CompoundFile.parse(bytes)
        val parsed = cfb?.let { parseOle2WordDocumentBlocks(it) }
        if (parsed != null && parsed.first.isNotEmpty()) {
            return WordDocumentModel(
                title = title,
                blocks = parsed.first,
                pageSetup = parsed.second
            )
        }

        val wordDocOnly = cfb?.getStream("WordDocument") ?: bytes
        val fallbackLines = extractReadableOle2Lines(wordDocOnly)
        val blocks = if (fallbackLines.isEmpty()) {
            listOf(
                WordBlock.Paragraph(
                    WordParagraph(
                        text = title,
                        style = ParagraphStyleType.HEADING_1,
                        isBold = true
                    )
                ),
                WordBlock.Paragraph(
                    WordParagraph(
                        text = "Tệp định dạng nhị phân cũ (.doc). Không đọc được cấu trúc văn bản."
                    )
                )
            )
        } else {
            fallbackLines.map { line -> WordBlock.Paragraph(WordParagraph(text = line)) }
        }
        return WordDocumentModel(title = title, blocks = blocks)
    }

    private fun parseOle2WordDocumentBlocks(cfb: Ole2CompoundFile): Pair<List<WordBlock>, WordPageSetup>? {
        val wordDoc = cfb.getStream("WordDocument") ?: return null
        if (wordDoc.size < 0x1AC) return null
        val bb = ByteBuffer.wrap(wordDoc).order(ByteOrder.LITTLE_ENDIAN)
        val flags = bb.getShort(0x000A).toInt() and 0xFFFF
        val tableStreamName = if ((flags and 0x0200) != 0) "1Table" else "0Table"
        val tableStream = cfb.getStream(tableStreamName)

        val pageSetup = if (tableStream != null) parseOle2PageSetup(wordDoc, bb, tableStream) else WordPageSetup()
        val ccpText = bb.getInt(0x004C)
        val pieces = if (tableStream != null) extractWordPieces(wordDoc, bb, tableStream) else emptyList()

        if (pieces.isEmpty()) {
            val fcMin = bb.getInt(0x0018)
            val fcMac = bb.getInt(0x001C)
            if (fcMin in 512 until fcMac && fcMac <= wordDoc.size) {
                val raw = String(wordDoc, fcMin, fcMac - fcMin, Charsets.ISO_8859_1)
                return buildWordBlocksFromHeuristicOle2Text(raw) to pageSetup
            }
            return null
        }

        val dataStream = cfb.getStream("Data")
        val papxRuns = if (tableStream != null) parsePlcfBtePapx(wordDoc, bb, tableStream, dataStream) else emptyList()
        val chpxRuns = if (tableStream != null) parsePlcfBteChpx(wordDoc, bb, tableStream) else emptyList()

        // Walk pieces up to ccpText (main document body, excluding header/footer/footnotes tail)
        val maxChars = if (ccpText > 0) ccpText else Int.MAX_VALUE
        val segments = mutableListOf<Ole2DocSegment>()
        val curText = StringBuilder()
        val curRuns = mutableListOf<WordRun>()
        val curRunText = StringBuilder()
        var curRunChp: Ole2ChpProps? = null
        var cachedChpRun: Ole2ChpRun? = null
        var fieldDepth = 0
        var inFieldCode = false
        var totalCp = 0

        fun chpAtFc(fc: Int): Ole2ChpProps {
            if (chpxRuns.isEmpty()) return Ole2ChpProps()
            val c = cachedChpRun
            if (c != null && fc in c.fcStart until c.fcEnd) return c.props
            val found = findChpRunAtFc(chpxRuns, fc)
            cachedChpRun = found
            return found?.props ?: Ole2ChpProps()
        }

        fun flushCurRun() {
            if (curRunText.isEmpty()) return
            val sanitized = curRunText.toString()
                .replace(Regex("[\\u0000-\\u0008\\u000B-\\u001F]"), " ")
            if (sanitized.isNotEmpty()) {
                val p = curRunChp ?: Ole2ChpProps()
                val prev = curRuns.lastOrNull()
                if (prev != null &&
                    prev.isBold == p.isBold &&
                    prev.isItalic == p.isItalic &&
                    prev.isUnderline == p.isUnderline &&
                    prev.fontSizePt == p.fontSizePt
                ) {
                    curRuns[curRuns.lastIndex] = prev.copy(text = prev.text + sanitized)
                } else {
                    curRuns.add(
                        WordRun(
                            text = sanitized,
                            isBold = p.isBold,
                            isItalic = p.isItalic,
                            isUnderline = p.isUnderline,
                            fontSizePt = p.fontSizePt
                        )
                    )
                }
            }
            curRunText.clear()
        }

        fun finalizeRuns(): List<WordRun> {
            flushCurRun()
            if (curRuns.isEmpty()) return emptyList()
            val list = curRuns.toMutableList()
            val firstTrim = list.first().text.trimStart()
            list[0] = list.first().copy(text = firstTrim)
            val lastTrim = list.last().text.trimEnd()
            list[list.lastIndex] = list.last().copy(text = lastTrim)
            val nonEmpty = list.filter { it.text.isNotEmpty() }
            curRuns.clear()
            curRunChp = null
            return nonEmpty
        }

        for (piece in pieces) {
            if (totalCp >= maxChars) break
            val str = piece.text
            for (idx in str.indices) {
                if (totalCp >= maxChars) break
                totalCp++
                val ch = str[idx]
                when (ch) {
                    '\u0013' -> {
                        fieldDepth++
                        inFieldCode = true
                    }
                    '\u0014' -> {
                        if (fieldDepth > 0) inFieldCode = false
                    }
                    '\u0015' -> {
                        if (fieldDepth > 0) fieldDepth--
                        inFieldCode = false
                    }
                    '\r', '\u0007', '\u000C' -> {
                        val fc = piece.fcForIndex(idx)
                        val props = findPapxPropsAtFc(papxRuns, fc)
                        val runs = if (chpxRuns.isNotEmpty()) finalizeRuns() else emptyList()
                        val cleanText = cleanOle2VisibleText(curText.toString())
                        segments.add(
                            Ole2DocSegment(
                                text = cleanText,
                                markChar = ch,
                                props = props,
                                runs = if (cleanText.isEmpty()) emptyList() else runs
                            )
                        )
                        curText.clear()
                        curRunText.clear()
                        curRuns.clear()
                        curRunChp = null
                    }
                    '\u000B' -> if (!inFieldCode) {
                        curText.append('\n')
                        if (chpxRuns.isNotEmpty()) {
                            val chp = chpAtFc(piece.fcForIndex(idx))
                            if (curRunChp != null && curRunChp != chp) flushCurRun()
                            curRunChp = chp
                            curRunText.append('\n')
                        }
                    }
                    else -> {
                        if (!inFieldCode) {
                            curText.append(ch)
                            if (chpxRuns.isNotEmpty()) {
                                val chp = chpAtFc(piece.fcForIndex(idx))
                                if (curRunChp != null && curRunChp != chp) flushCurRun()
                                curRunChp = chp
                                curRunText.append(ch)
                            }
                        }
                    }
                }
            }
        }
        if (curText.isNotEmpty()) {
            val tail = cleanOle2VisibleText(curText.toString())
            val runs = if (chpxRuns.isNotEmpty()) finalizeRuns() else emptyList()
            if (tail.isNotEmpty()) {
                segments.add(Ole2DocSegment(text = tail, markChar = '\r', props = Ole2PapxProps(), runs = runs))
            }
        }

        if (segments.isEmpty()) return null

        val hasPapxTableSignals = segments.any {
            it.props.inTable || it.props.isTtp || it.props.hasTableRowSprm || it.props.tableDepth >= 1
        }
        val blocks = if (hasPapxTableSignals) {
            assembleOle2BlocksWithPapx(segments)
        } else {
            val rawRebuilt = segments.joinToString("") { it.text + it.markChar }
            buildWordBlocksFromHeuristicOle2Text(rawRebuilt)
        }
        return blocks to pageSetup
    }

    private fun parseOle2PageSetup(
        wordDoc: ByteArray,
        bb: ByteBuffer,
        tableStream: ByteArray
    ): WordPageSetup {
        val fcPlcfSed = bb.getInt(0x00CA)
        val lcbPlcfSed = bb.getInt(0x00CE)
        if (fcPlcfSed < 0 || lcbPlcfSed < 16 || fcPlcfSed + lcbPlcfSed > tableStream.size) {
            return WordPageSetup()
        }
        val n = (lcbPlcfSed - 4) / 16
        if (n <= 0) return WordPageSetup()
        val tbb = ByteBuffer.wrap(tableStream).order(ByteOrder.LITTLE_ENDIAN)
        val sedBase = fcPlcfSed + (n + 1) * 4
        if (sedBase + 6 > tableStream.size) return WordPageSetup()
        val fcSepx = tbb.getInt(sedBase + 2)
        if (fcSepx <= 0 || fcSepx + 2 > wordDoc.size) return WordPageSetup()

        val cb = bb.getShort(fcSepx).toInt() and 0xFFFF
        val start = fcSepx + 2
        val end = minOf(start + cb, wordDoc.size)
        if (start >= end) return WordPageSetup()

        var xaPage = 11906
        var yaPage = 16838
        var dxaLeft = 1134
        var dxaRight = 1134
        var dyaTop = 1134
        var dyaBottom = 1134

        var pos = start
        while (pos + 2 <= end) {
            val sprm = (wordDoc[pos].toInt() and 0xFF) or ((wordDoc[pos + 1].toInt() and 0xFF) shl 8)
            pos += 2
            val spra = (sprm ushr 13) and 0x7
            val opSize = when (spra) {
                0, 1 -> 1
                2, 4, 5 -> 2
                3 -> 4
                7 -> 3
                6 -> {
                    if (pos >= end) break
                    val len = wordDoc[pos].toInt() and 0xFF
                    pos += 1
                    len
                }
                else -> 1
            }
            if (pos + opSize > end) break
            when (sprm) {
                0xB01F -> if (opSize >= 2) {
                    val v = (wordDoc[pos].toInt() and 0xFF) or ((wordDoc[pos + 1].toInt() and 0xFF) shl 8)
                    if (v in 4000..30000) xaPage = v
                }
                0xB020 -> if (opSize >= 2) {
                    val v = (wordDoc[pos].toInt() and 0xFF) or ((wordDoc[pos + 1].toInt() and 0xFF) shl 8)
                    if (v in 4000..30000) yaPage = v
                }
                0xB021 -> if (opSize >= 2) {
                    val v = (wordDoc[pos].toInt() and 0xFF) or ((wordDoc[pos + 1].toInt() and 0xFF) shl 8)
                    if (v in 200..6000) dxaLeft = v
                }
                0xB022 -> if (opSize >= 2) {
                    val v = (wordDoc[pos].toInt() and 0xFF) or ((wordDoc[pos + 1].toInt() and 0xFF) shl 8)
                    if (v in 200..6000) dxaRight = v
                }
                0x9023 -> if (opSize >= 2) {
                    val v = bb.getShort(pos).toInt()
                    if (v in 200..6000) dyaTop = v
                }
                0x9024 -> if (opSize >= 2) {
                    val v = bb.getShort(pos).toInt()
                    if (v in 200..6000) dyaBottom = v
                }
            }
            pos += opSize
        }

        val wPt = (xaPage / 20f).coerceIn(360f, 1200f)
        val hPt = (yaPage / 20f).coerceIn(360f, 1600f)
        return WordPageSetup(
            pageWidthPt = wPt,
            pageHeightPt = hPt,
            marginLeftPt = (dxaLeft / 20f).coerceIn(18f, wPt * 0.25f),
            marginRightPt = (dxaRight / 20f).coerceIn(18f, wPt * 0.25f),
            marginTopPt = (dyaTop / 20f).coerceIn(18f, hPt * 0.2f),
            marginBottomPt = (dyaBottom / 20f).coerceIn(18f, hPt * 0.2f)
        )
    }

    private fun parsePlcfBteChpx(
        wordDoc: ByteArray,
        bb: ByteBuffer,
        tableStream: ByteArray
    ): List<Ole2ChpRun> {
        val nFib = bb.getShort(0x0002).toInt() and 0xFFFF
        val fcPlcf = bb.getInt(0x00FA)
        val lcbPlcf = bb.getInt(0x00FE)
        if (fcPlcf < 0 || lcbPlcf < 10 || fcPlcf + lcbPlcf > tableStream.size) return emptyList()

        val tbb = ByteBuffer.wrap(tableStream).order(ByteOrder.LITTLE_ENDIAN)
        val runs = ArrayList<Ole2ChpRun>(128)

        if (nFib in 0x0060 until 0x00C0 && (lcbPlcf - 4) % 6 == 0) {
            val n = (lcbPlcf - 4) / 6
            if (n <= 0) return emptyList()
            val pnBase = fcPlcf + (n + 1) * 4
            for (i in 0 until n) {
                val pn = tbb.getShort(pnBase + i * 2).toInt() and 0xFFFF
                parseChpxFkpPage(wordDoc, bb, pn, runs)
            }
        } else {
            val n = (lcbPlcf - 4) / 8
            if (n <= 0) return emptyList()
            val pnBase = fcPlcf + (n + 1) * 4
            for (i in 0 until n) {
                val pn = tbb.getInt(pnBase + i * 4) and 0x3FFFFF
                parseChpxFkpPage(wordDoc, bb, pn, runs)
            }
        }
        runs.sortBy { it.fcStart }
        return runs
    }

    private fun parseChpxFkpPage(
        wordDoc: ByteArray,
        bb: ByteBuffer,
        pn: Int,
        runs: MutableList<Ole2ChpRun>
    ) {
        val pageOff = pn * 512
        if (pageOff < 0 || pageOff + 512 > wordDoc.size) return

        val crun = wordDoc[pageOff + 511].toInt() and 0xFF
        if (crun <= 0 || (crun + 1) * 4 + crun > 511) return
        val rgbBase = pageOff + (crun + 1) * 4

        for (j in 0 until crun) {
            val fcStart = bb.getInt(pageOff + j * 4)
            val fcEnd = bb.getInt(pageOff + (j + 1) * 4)
            if (fcEnd <= fcStart) continue

            val bOffset = wordDoc[rgbBase + j].toInt() and 0xFF
            var props = Ole2ChpProps()
            if (bOffset > 0) {
                val chpxOff = pageOff + bOffset * 2
                if (chpxOff + 1 <= pageOff + 511) {
                    val cb = wordDoc[chpxOff].toInt() and 0xFF
                    val grpStart = chpxOff + 1
                    val grpEnd = minOf(grpStart + cb, pageOff + 511)
                    if (grpStart < grpEnd) {
                        props = parseChpxGrpPrl(wordDoc, grpStart, grpEnd)
                    }
                }
            }
            runs.add(Ole2ChpRun(fcStart, fcEnd, props))
        }
    }

    private fun parseChpxGrpPrl(data: ByteArray, start: Int, end: Int): Ole2ChpProps {
        var isBold = false
        var isItalic = false
        var isUnderline = false
        var fontSizePt: Float? = null
        var pos = start
        while (pos + 2 <= end) {
            val sprm = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
            pos += 2
            val spra = (sprm ushr 13) and 0x7
            val opSize = when (spra) {
                0, 1 -> 1
                2, 4, 5 -> 2
                3 -> 4
                7 -> 3
                6 -> {
                    if (pos >= end) break
                    val len = data[pos].toInt() and 0xFF
                    pos += 1
                    len
                }
                else -> 1
            }
            if (pos + opSize > end) break
            when (sprm) {
                0x0835 -> if (opSize >= 1) isBold = ((data[pos].toInt() and 0xFF) and 0x01) != 0
                0x0836 -> if (opSize >= 1) isItalic = ((data[pos].toInt() and 0xFF) and 0x01) != 0
                0x2A3E -> if (opSize >= 1) isUnderline = (data[pos].toInt() and 0xFF) != 0
                0x4A43 -> if (opSize >= 2) {
                    val hps = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
                    if (hps in 12..144) fontSizePt = hps / 2f
                }
            }
            pos += opSize
        }
        return Ole2ChpProps(
            isBold = isBold,
            isItalic = isItalic,
            isUnderline = isUnderline,
            fontSizePt = fontSizePt
        )
    }

    private fun findChpRunAtFc(runs: List<Ole2ChpRun>, fc: Int): Ole2ChpRun? {
        if (runs.isEmpty()) return null
        var lo = 0
        var hi = runs.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val r = runs[mid]
            when {
                fc < r.fcStart -> hi = mid - 1
                fc >= r.fcEnd -> lo = mid + 1
                else -> return r
            }
        }
        return null
    }

    private fun extractWordPieces(
        wordDoc: ByteArray,
        bb: ByteBuffer,
        tableStream: ByteArray
    ): List<Ole2DocPiece> {
        val fcClx = bb.getInt(0x01A2)
        val lcbClx = bb.getInt(0x01A6)
        if (fcClx < 0 || lcbClx <= 4 || fcClx + lcbClx > tableStream.size) return emptyList()

        var pos = fcClx
        val endClx = fcClx + lcbClx
        val cp1252 = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)
        val pieces = mutableListOf<Ole2DocPiece>()

        while (pos < endClx) {
            val clxt = tableStream[pos].toInt() and 0xFF
            if (clxt == 1) {
                if (pos + 3 > endClx) break
                val cbGrp = (tableStream[pos + 1].toInt() and 0xFF) or ((tableStream[pos + 2].toInt() and 0xFF) shl 8)
                pos += 3 + cbGrp
            } else if (clxt == 2) {
                if (pos + 5 > endClx) break
                val tbb = ByteBuffer.wrap(tableStream).order(ByteOrder.LITTLE_ENDIAN)
                val lcb = tbb.getInt(pos + 1)
                val plcStart = pos + 5
                val pieceCount = (lcb - 4) / 12
                if (pieceCount > 0 && plcStart + lcb <= endClx) {
                    val cpBase = plcStart
                    val pcdBase = plcStart + (pieceCount + 1) * 4
                    for (i in 0 until pieceCount) {
                        val cpStart = tbb.getInt(cpBase + i * 4)
                        val cpEnd = tbb.getInt(cpBase + (i + 1) * 4)
                        val charCount = cpEnd - cpStart
                        if (charCount <= 0) continue
                        val fcRaw = tbb.getInt(pcdBase + i * 8 + 2)
                        val isCompressed = (fcRaw and 0x40000000) != 0
                        val fcOffset = fcRaw and 0x3FFFFFFF
                        if (isCompressed) {
                            val byteOff = fcOffset / 2
                            if (byteOff in 0 until wordDoc.size) {
                                val take = minOf(charCount, wordDoc.size - byteOff)
                                pieces.add(
                                    Ole2DocPiece(
                                        text = String(wordDoc, byteOff, take, cp1252),
                                        isCompressed = true,
                                        startByteFc = byteOff
                                    )
                                )
                            }
                        } else {
                            if (fcOffset in 0 until wordDoc.size) {
                                val byteLen = minOf(charCount * 2, wordDoc.size - fcOffset)
                                val aligned = byteLen - (byteLen % 2)
                                pieces.add(
                                    Ole2DocPiece(
                                        text = String(wordDoc, fcOffset, aligned, Charsets.UTF_16LE),
                                        isCompressed = false,
                                        startByteFc = fcOffset
                                    )
                                )
                            }
                        }
                    }
                }
                break
            } else {
                break
            }
        }
        return pieces
    }

    private fun parsePlcfBtePapx(
        wordDoc: ByteArray,
        bb: ByteBuffer,
        tableStream: ByteArray,
        dataStream: ByteArray? = null
    ): List<Ole2PapxRun> {
        val nFib = bb.getShort(0x0002).toInt() and 0xFFFF
        val fcPlcf = bb.getInt(0x0102)
        val lcbPlcf = bb.getInt(0x0106)
        if (fcPlcf < 0 || lcbPlcf < 10 || fcPlcf + lcbPlcf > tableStream.size) return emptyList()

        val tbb = ByteBuffer.wrap(tableStream).order(ByteOrder.LITTLE_ENDIAN)
        val runs = ArrayList<Ole2PapxRun>(64)

        if (nFib in 0x0060 until 0x00C0 && (lcbPlcf - 4) % 6 == 0) {
            // Word 6.0 / 95 2-byte PnFkp
            val n = (lcbPlcf - 4) / 6
            if (n <= 0) return emptyList()
            val pnBase = fcPlcf + (n + 1) * 4
            for (i in 0 until n) {
                val pn = tbb.getShort(pnBase + i * 2).toInt() and 0xFFFF
                parsePapxFkpPage(wordDoc, bb, pn, bxStride = 7, dataStream = dataStream, runs = runs)
            }
        } else {
            val n = (lcbPlcf - 4) / 8
            if (n <= 0) return emptyList()
            val pnBase = fcPlcf + (n + 1) * 4
            for (i in 0 until n) {
                val pn = tbb.getInt(pnBase + i * 4) and 0x3FFFFF
                parsePapxFkpPage(wordDoc, bb, pn, bxStride = 13, dataStream = dataStream, runs = runs)
            }
        }
        runs.sortBy { it.fcStart }
        return runs
    }

    private fun parsePapxFkpPage(
        wordDoc: ByteArray,
        bb: ByteBuffer,
        pn: Int,
        bxStride: Int,
        dataStream: ByteArray?,
        runs: MutableList<Ole2PapxRun>
    ) {
        val pageOff = pn * 512
        if (pageOff < 0 || pageOff + 512 > wordDoc.size) return

        val crun = wordDoc[pageOff + 511].toInt() and 0xFF
        if (crun <= 0 || (crun + 1) * 4 + crun * bxStride > 511) return
        val bxBase = pageOff + (crun + 1) * 4

        for (j in 0 until crun) {
            val fcStart = bb.getInt(pageOff + j * 4)
            val fcEnd = bb.getInt(pageOff + (j + 1) * 4)
            if (fcEnd <= fcStart) continue

            val bOffset = wordDoc[bxBase + j * bxStride].toInt() and 0xFF
            var props = Ole2PapxProps()
            if (bOffset > 0) {
                val papxOff = pageOff + bOffset * 2
                if (papxOff + 2 <= pageOff + 511) {
                    val cb = wordDoc[papxOff].toInt() and 0xFF
                    val grpStart: Int
                    val grpEnd: Int
                    if (cb == 0 && papxOff + 4 <= pageOff + 511) {
                        val cb2 = wordDoc[papxOff + 1].toInt() and 0xFF
                        grpStart = papxOff + 4
                        grpEnd = minOf(papxOff + 2 + cb2 * 2, pageOff + 511)
                    } else {
                        grpStart = papxOff + 3
                        grpEnd = minOf(papxOff + cb * 2, pageOff + 511)
                    }
                    if (grpStart < grpEnd) {
                        props = parsePapxGrpPrl(wordDoc, grpStart, grpEnd, dataStream)
                    }
                }
            }
            runs.add(Ole2PapxRun(fcStart, fcEnd, props))
        }
    }

    private fun parseBrc80Visibility(data: ByteArray, off: Int): Boolean? {
        if (off + 4 > data.size) return null
        val dptLineWidth = data[off].toInt() and 0xFF
        val brcType = data[off + 1].toInt() and 0xFF
        return when {
            brcType == 0xFF -> null
            brcType == 0 || dptLineWidth == 0 -> false
            else -> true
        }
    }

    private fun parseBrc97Visibility(data: ByteArray, off: Int): Boolean? {
        if (off + 8 > data.size) return null
        val dptLineWidth = data[off + 4].toInt() and 0xFF
        val brcType = data[off + 5].toInt() and 0xFF
        return when {
            brcType == 0xFF -> null
            brcType == 0 || dptLineWidth == 0 -> false
            else -> true
        }
    }

    private fun parsePapxGrpPrl(
        data: ByteArray,
        start: Int,
        end: Int,
        dataStream: ByteArray? = null,
        depth: Int = 0
    ): Ole2PapxProps {
        var inTable = false
        var isTtp = false
        var hasTableRowSprm = false
        var tableDepth = 0
        var isInnerCell = false
        var isInnerTtp = false
        var align: TextAlignType? = null
        var spacingBeforePt: Float? = null
        var spacingAfterPt: Float? = null
        var centersTwips = emptyList<Int>()
        var colWidthsTwips = emptyList<Int>()
        var tcDefs = mutableListOf<Ole2TcDef>()
        var tableBorders: Ole2TableBorders? = null

        var pos = start
        while (pos + 2 <= end) {
            val sprm = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
            pos += 2
            val sgc = (sprm ushr 10) and 0x7
            if (sgc == 5) hasTableRowSprm = true
            val spra = (sprm ushr 13) and 0x7
            val opSize: Int = when (spra) {
                0, 1 -> 1
                2, 4, 5 -> 2
                3 -> 4
                7 -> 3
                6 -> {
                    if (pos >= end) break
                    when {
                        sprm == 0xD608 || sprm == 0xD606 -> {
                            if (pos + 2 > end) break
                            val len = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
                            pos += 2
                            val itcPeek = if (pos < end) data[pos].toInt() and 0xFF else 0
                            val exactFull = if (sprm == 0xD608 && itcPeek in 1..63) {
                                1 + (itcPeek + 1) * 2 + itcPeek * 20
                            } else -1
                            if (len == exactFull) len else (len - 1).coerceAtLeast(0)
                        }
                        sprm == 0xC615 -> {
                            val cb = data[pos].toInt() and 0xFF
                            pos += 1
                            if (cb != 255) {
                                cb
                            } else {
                                if (pos >= end) break
                                val cDel = data[pos].toInt() and 0xFF
                                pos += 1
                                val delBytes = cDel * 4
                                if (pos + delBytes >= end) break
                                pos += delBytes
                                val cAdd = data[pos].toInt() and 0xFF
                                pos += 1
                                cAdd * 3
                            }
                        }
                        else -> {
                            val len = data[pos].toInt() and 0xFF
                            pos += 1
                            len
                        }
                    }
                }
                else -> 1
            }
            if (opSize < 0) break
            val opEnd = minOf(pos + opSize, end)
            if (pos + opSize > end && sprm != 0xD608) break

            when (sprm) {
                0x2416 -> if (pos < opEnd) inTable = (data[pos].toInt() and 0xFF) != 0
                0x2417 -> if (pos < opEnd) isTtp = (data[pos].toInt() and 0xFF) != 0
                0x244B -> if (pos < opEnd) isInnerCell = (data[pos].toInt() and 0xFF) != 0
                0x244C -> if (pos < opEnd) isInnerTtp = (data[pos].toInt() and 0xFF) != 0
                0x6645, 0x6646 -> if (depth < 2 && dataStream != null && pos + 4 <= opEnd) {
                    val fcData = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    if (fcData >= 0 && fcData + 2 <= dataStream.size) {
                        val hugeCb = (dataStream[fcData].toInt() and 0xFF) or
                            ((dataStream[fcData + 1].toInt() and 0xFF) shl 8)
                        val hugeStart = fcData + 2
                        val hugeEnd = minOf(hugeStart + hugeCb, dataStream.size)
                        if (hugeStart < hugeEnd) {
                            val sub = parsePapxGrpPrl(dataStream, hugeStart, hugeEnd, dataStream, depth + 1)
                            if (sub.inTable) inTable = true
                            if (sub.isTtp) isTtp = true
                            if (sub.hasTableRowSprm) hasTableRowSprm = true
                            if (sub.tableDepth > 0) tableDepth = sub.tableDepth
                            if (sub.isInnerCell) isInnerCell = true
                            if (sub.isInnerTtp) isInnerTtp = true
                            if (sub.align != null) align = sub.align
                            if (sub.spacingBeforePt != null) spacingBeforePt = sub.spacingBeforePt
                            if (sub.spacingAfterPt != null) spacingAfterPt = sub.spacingAfterPt
                            if (sub.centersTwips.isNotEmpty()) centersTwips = sub.centersTwips
                            if (sub.colWidthsTwips.isNotEmpty()) colWidthsTwips = sub.colWidthsTwips
                            if (sub.tcDefs.isNotEmpty()) tcDefs = sub.tcDefs.toMutableList()
                            if (sub.tableBorders != null) tableBorders = sub.tableBorders
                        }
                    }
                }
                0x6649 -> if (pos + 4 <= opEnd) {
                    val d = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    if (d in 0..8) tableDepth = d
                }
                0x2403, 0x2461 -> if (pos < opEnd) {
                    align = when (data[pos].toInt() and 0xFF) {
                        1 -> TextAlignType.CENTER
                        2 -> TextAlignType.RIGHT
                        3 -> TextAlignType.JUSTIFY
                        else -> TextAlignType.LEFT
                    }
                }
                0xA413 -> if (pos + 2 <= opEnd) {
                    val tw = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
                    if (tw in 0..2400) spacingBeforePt = tw / 20f
                }
                0xA414 -> if (pos + 2 <= opEnd) {
                    val tw = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
                    if (tw in 0..2400) spacingAfterPt = tw / 20f
                }
                0xD608 -> if (pos + 1 <= opEnd) {
                    val itcMac = data[pos].toInt() and 0xFF
                    val centersOff = pos + 1
                    val centersBytes = (itcMac + 1) * 2
                    if (itcMac in 1..63 && centersOff + centersBytes <= opEnd) {
                        val b = ByteBuffer.wrap(data, centersOff, centersBytes).order(ByteOrder.LITTLE_ENDIAN)
                        val centers = IntArray(itcMac + 1) { b.short.toInt() }
                        centersTwips = centers.toList()
                        colWidthsTwips = (0 until itcMac).map { idx -> (centers[idx + 1] - centers[idx]).coerceAtLeast(120) }

                        val tcBase = centersOff + centersBytes
                        val parsedTcs = ArrayList<Ole2TcDef>(itcMac)
                        for (c in 0 until itcMac) {
                            val tcOff = tcBase + c * 20
                            if (tcOff + 20 <= opEnd) {
                                val grf = (data[tcOff].toInt() and 0xFF) or ((data[tcOff + 1].toInt() and 0xFF) shl 8)
                                val fFirstMerged = (grf and 0x0001) != 0
                                val fMerged = (grf and 0x0002) != 0
                                val fVertMerge = (grf and 0x0020) != 0
                                val fVertRestart = (grf and 0x0040) != 0
                                val vAlign = when ((grf ushr 7) and 0x03) {
                                    1 -> "center"
                                    2 -> "bottom"
                                    else -> "top"
                                }
                                parsedTcs.add(
                                    Ole2TcDef(
                                        fFirstMerged = fFirstMerged,
                                        fMerged = fMerged,
                                        fVertMerge = fVertMerge,
                                        fVertRestart = fVertRestart,
                                        verticalAlign = vAlign,
                                        borderTop = parseBrc80Visibility(data, tcOff + 4),
                                        borderLeft = parseBrc80Visibility(data, tcOff + 8),
                                        borderBottom = parseBrc80Visibility(data, tcOff + 12),
                                        borderRight = parseBrc80Visibility(data, tcOff + 16)
                                    )
                                )
                            } else {
                                parsedTcs.add(Ole2TcDef())
                            }
                        }
                        tcDefs = parsedTcs
                    }
                }
                0xD605 -> if (pos + 24 <= opEnd) {
                    tableBorders = Ole2TableBorders(
                        top = parseBrc80Visibility(data, pos),
                        left = parseBrc80Visibility(data, pos + 4),
                        bottom = parseBrc80Visibility(data, pos + 8),
                        right = parseBrc80Visibility(data, pos + 12),
                        insideH = parseBrc80Visibility(data, pos + 16),
                        insideV = parseBrc80Visibility(data, pos + 20)
                    )
                }
                0xD613 -> if (pos + 48 <= opEnd) {
                    tableBorders = Ole2TableBorders(
                        top = parseBrc97Visibility(data, pos),
                        left = parseBrc97Visibility(data, pos + 8),
                        bottom = parseBrc97Visibility(data, pos + 16),
                        right = parseBrc97Visibility(data, pos + 24),
                        insideH = parseBrc97Visibility(data, pos + 32),
                        insideV = parseBrc97Visibility(data, pos + 40)
                    )
                }
                0xD620 -> if (pos + 7 <= opEnd && tcDefs.isNotEmpty()) {
                    val itcFirst = data[pos].toInt() and 0xFF
                    val itcLim = (data[pos + 1].toInt() and 0xFF).coerceAtMost(tcDefs.size)
                    val grfBrc = data[pos + 2].toInt() and 0xFF
                    val vis = parseBrc80Visibility(data, pos + 3)
                    for (c in itcFirst until itcLim) {
                        val cur = tcDefs[c]
                        tcDefs[c] = cur.copy(
                            borderTop = if ((grfBrc and 0x01) != 0) vis else cur.borderTop,
                            borderLeft = if ((grfBrc and 0x02) != 0) vis else cur.borderLeft,
                            borderBottom = if ((grfBrc and 0x04) != 0) vis else cur.borderBottom,
                            borderRight = if ((grfBrc and 0x08) != 0) vis else cur.borderRight
                        )
                    }
                }
                0xD634 -> if (pos + 11 <= opEnd && tcDefs.isNotEmpty()) {
                    val itcFirst = data[pos].toInt() and 0xFF
                    val itcLim = (data[pos + 1].toInt() and 0xFF).coerceAtMost(tcDefs.size)
                    val grfBrc = data[pos + 2].toInt() and 0xFF
                    val vis = parseBrc97Visibility(data, pos + 3)
                    for (c in itcFirst until itcLim) {
                        val cur = tcDefs[c]
                        tcDefs[c] = cur.copy(
                            borderTop = if ((grfBrc and 0x01) != 0) vis else cur.borderTop,
                            borderLeft = if ((grfBrc and 0x02) != 0) vis else cur.borderLeft,
                            borderBottom = if ((grfBrc and 0x04) != 0) vis else cur.borderBottom,
                            borderRight = if ((grfBrc and 0x08) != 0) vis else cur.borderRight
                        )
                    }
                }
            }
            pos = opEnd
        }

        if ((inTable || isTtp || hasTableRowSprm) && tableDepth == 0) tableDepth = 1
        return Ole2PapxProps(
            inTable = inTable,
            isTtp = isTtp,
            hasTableRowSprm = hasTableRowSprm,
            tableDepth = tableDepth,
            isInnerCell = isInnerCell,
            isInnerTtp = isInnerTtp,
            align = align,
            spacingBeforePt = spacingBeforePt,
            spacingAfterPt = spacingAfterPt,
            centersTwips = centersTwips,
            colWidthsTwips = colWidthsTwips,
            tcDefs = tcDefs,
            tableBorders = tableBorders
        )
    }

    private fun findPapxPropsAtFc(runs: List<Ole2PapxRun>, fc: Int): Ole2PapxProps {
        if (runs.isEmpty()) return Ole2PapxProps()
        var lo = 0
        var hi = runs.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val r = runs[mid]
            when {
                fc < r.fcStart -> hi = mid - 1
                fc >= r.fcEnd -> lo = mid + 1
                else -> return r.props
            }
        }
        return Ole2PapxProps()
    }

    private fun assembleOle2BlocksWithPapx(segments: List<Ole2DocSegment>): List<WordBlock> {
        val blocks = mutableListOf<WordBlock>()
        val activeRows = mutableListOf<Ole2RawRow>()
        var currentRowCells = mutableListOf<Ole2RawCell>()
        var currentCellParagraphs = mutableListOf<WordParagraph>()
        val currentInnerRows = mutableListOf<Ole2RawRow>()
        val currentInnerRowCells = mutableListOf<Ole2RawCell>()
        val currentInnerCellParagraphs = mutableListOf<WordParagraph>()
        var currentTableHasExplicitTtp = false

        fun finalizeNestedTable(): WordTable? {
            if (currentInnerCellParagraphs.isNotEmpty()) {
                currentInnerRowCells.add(Ole2RawCell(currentInnerCellParagraphs.toList()))
                currentInnerCellParagraphs.clear()
            }
            if (currentInnerRowCells.isNotEmpty()) {
                currentInnerRows.add(Ole2RawRow(currentInnerRowCells.toList(), Ole2PapxProps()))
                currentInnerRowCells.clear()
            }
            if (currentInnerRows.isEmpty()) return null
            val tbl = buildOle2WordTable(currentInnerRows.toList())
            currentInnerRows.clear()
            return tbl
        }

        fun flushTable() {
            finalizeNestedTable()?.let { nt ->
                currentCellParagraphs.let { paras ->
                    currentRowCells.add(Ole2RawCell(paras.toList(), listOf(nt)))
                    currentCellParagraphs = mutableListOf()
                }
            }
            if (currentCellParagraphs.isNotEmpty()) {
                currentRowCells.add(Ole2RawCell(currentCellParagraphs.toList()))
                currentCellParagraphs = mutableListOf()
            }
            if (currentRowCells.isNotEmpty()) {
                activeRows.add(Ole2RawRow(currentRowCells.toList(), Ole2PapxProps()))
                currentRowCells = mutableListOf()
            }
            if (activeRows.isEmpty()) {
                currentTableHasExplicitTtp = false
                return
            }
            blocks.add(WordBlock.Table(buildOle2WordTable(activeRows)))
            activeRows.clear()
            currentTableHasExplicitTtp = false
        }

        fun buildSegmentParagraph(seg: Ole2DocSegment, inTableCell: Boolean): WordParagraph {
            val props = seg.props
            val runs = seg.runs
            val nonBlankRuns = runs.filter { it.text.isNotBlank() }
            val allBold = nonBlankRuns.isNotEmpty() && nonBlankRuns.all { it.isBold }
            val allItalic = nonBlankRuns.isNotEmpty() && nonBlankRuns.all { it.isItalic }
            val allUnderline = nonBlankRuns.isNotEmpty() && nonBlankRuns.all { it.isUnderline }
            val dominantSizePt = nonBlankRuns.firstNotNullOfOrNull { it.fontSizePt }
                ?: (if (inTableCell) 11f else 12f)
            return WordParagraph(
                text = seg.text,
                align = props.align ?: TextAlignType.LEFT,
                isBold = allBold,
                isItalic = allItalic,
                isUnderline = allUnderline,
                fontSizeSp = kotlin.math.round(dominantSizePt).toInt().coerceIn(8, 36),
                runs = runs,
                spacingBeforePt = props.spacingBeforePt ?: 0f,
                spacingAfterPt = props.spacingAfterPt ?: (if (inTableCell) 1.5f else 3f)
            )
        }

        for (idx in segments.indices) {
            val seg = segments[idx]
            val props = seg.props
            val isTableSeg = props.inTable || props.isTtp || props.hasTableRowSprm ||
                props.tableDepth >= 1 || props.isInnerCell || props.isInnerTtp || seg.markChar == '\u0007'

            if (!isTableSeg) {
                flushTable()
                if (seg.text.isNotEmpty()) {
                    blocks.add(WordBlock.Paragraph(buildSegmentParagraph(seg, inTableCell = false)))
                }
                continue
            }

            // Detect whether this contiguous table block contains any explicit TTP signals
            if (activeRows.isEmpty() && currentRowCells.isEmpty() && currentCellParagraphs.isEmpty()) {
                currentTableHasExplicitTtp = scanAheadForExplicitTtp(segments, idx)
            }

            val isOuterTtp = (props.isTtp || (props.hasTableRowSprm && seg.markChar == '\u0007' && seg.text.isEmpty())) &&
                props.tableDepth <= 1
            val isInnerTtpMark = props.isInnerTtp ||
                (props.tableDepth >= 2 && (props.isTtp || props.hasTableRowSprm) && seg.text.isEmpty())
            val isInnerCellEnd = (props.isInnerCell || props.tableDepth >= 2) && !isInnerTtpMark

            when {
                isInnerTtpMark -> {
                    if (currentInnerRowCells.isNotEmpty() || currentInnerCellParagraphs.isNotEmpty()) {
                        if (currentInnerCellParagraphs.isNotEmpty()) {
                            currentInnerRowCells.add(Ole2RawCell(currentInnerCellParagraphs.toList()))
                            currentInnerCellParagraphs.clear()
                        }
                        if (currentInnerRowCells.isNotEmpty()) {
                            currentInnerRows.add(Ole2RawRow(currentInnerRowCells.toList(), props))
                            currentInnerRowCells.clear()
                        }
                    }
                }
                isInnerCellEnd -> {
                    if (seg.text.isNotEmpty() || currentInnerCellParagraphs.isEmpty()) {
                        currentInnerCellParagraphs.add(buildSegmentParagraph(seg, inTableCell = true))
                    }
                    if (seg.markChar == '\r' || props.isInnerCell) {
                        currentInnerRowCells.add(Ole2RawCell(currentInnerCellParagraphs.toList()))
                        currentInnerCellParagraphs.clear()
                    }
                }
                isOuterTtp -> {
                    val nested = finalizeNestedTable()
                    if (currentCellParagraphs.isNotEmpty() || seg.text.isNotEmpty() || nested != null) {
                        if (seg.text.isNotEmpty()) {
                            currentCellParagraphs.add(buildSegmentParagraph(seg, inTableCell = true))
                        }
                        if (currentRowCells.isEmpty() && (currentCellParagraphs.isNotEmpty() || nested != null)) {
                            currentRowCells.add(
                                Ole2RawCell(
                                    paragraphs = currentCellParagraphs.toList(),
                                    nestedTables = if (nested != null) listOf(nested) else emptyList()
                                )
                            )
                        }
                        currentCellParagraphs = mutableListOf()
                    }
                    if (currentRowCells.isNotEmpty()) {
                        activeRows.add(Ole2RawRow(currentRowCells.toList(), props))
                        currentRowCells = mutableListOf()
                    }
                }
                !currentTableHasExplicitTtp &&
                    seg.markChar == '\u0007' &&
                    seg.text.isEmpty() &&
                    currentCellParagraphs.isEmpty() &&
                    currentRowCells.isNotEmpty() -> {
                    // Fallback row break when PAPX lacks explicit TTP SPRMs on consecutive \u0007 marks
                    val nested = finalizeNestedTable()
                    if (nested != null) {
                        currentRowCells.add(Ole2RawCell(emptyList(), listOf(nested)))
                    }
                    val hasAnyContent = currentRowCells.any { c ->
                        c.nestedTables.isNotEmpty() || c.paragraphs.any { it.text.isNotBlank() }
                    }
                    if (hasAnyContent || currentRowCells.size >= 2) {
                        activeRows.add(Ole2RawRow(currentRowCells.toList(), props))
                    }
                    currentRowCells = mutableListOf()
                }
                seg.markChar == '\u0007' -> {
                    val nested = finalizeNestedTable()
                    if (seg.text.isNotEmpty() || (currentCellParagraphs.isEmpty() && nested == null)) {
                        currentCellParagraphs.add(buildSegmentParagraph(seg, inTableCell = true))
                    }
                    currentRowCells.add(
                        Ole2RawCell(
                            paragraphs = currentCellParagraphs.toList(),
                            nestedTables = if (nested != null) listOf(nested) else emptyList()
                        )
                    )
                    currentCellParagraphs = mutableListOf()
                }
                else -> {
                    if (seg.text.isNotEmpty()) {
                        currentCellParagraphs.add(buildSegmentParagraph(seg, inTableCell = true))
                    }
                }
            }
        }
        flushTable()
        return blocks
    }

    private fun scanAheadForExplicitTtp(segments: List<Ole2DocSegment>, startIndex: Int): Boolean {
        for (i in startIndex until segments.size) {
            val s = segments[i]
            val p = s.props
            val inTbl = p.inTable || p.isTtp || p.hasTableRowSprm || p.isInnerCell || p.isInnerTtp || s.markChar == '\u0007'
            if (!inTbl) break
            if ((p.isTtp || (p.hasTableRowSprm && s.markChar == '\u0007' && s.text.isEmpty())) && p.tableDepth <= 1) {
                return true
            }
        }
        return false
    }

    private fun buildOle2WordTable(rawRows: List<Ole2RawRow>): WordTable {
        // 1. Collect all grid X-boundaries from sprmTDefTable centersTwips across rows,
        // clustering minor row-to-row jitter (<= 90 twips = 4.5pt) to their median boundary.
        val allBounds = mutableListOf<Int>()
        rawRows.forEach { row ->
            val centers = row.ttpProps.centersTwips
            if (centers.size >= 2) allBounds.addAll(centers)
        }
        val gridBounds = mutableListOf<Int>()
        if (allBounds.isNotEmpty()) {
            allBounds.sort()
            val clusters = mutableListOf<MutableList<Int>>()
            for (b in allBounds) {
                if (clusters.isEmpty() || kotlin.math.abs(b - clusters.last().first()) > 90) {
                    clusters.add(mutableListOf(b))
                } else {
                    clusters.last().add(b)
                }
            }
            for (cluster in clusters) {
                gridBounds.add(cluster[cluster.size / 2])
            }
        }

        val gridColsFromBounds = (gridBounds.size - 1).coerceAtLeast(0)
        val gridColWidths = if (gridColsFromBounds >= 1) {
            (0 until gridColsFromBounds).map { idx -> (gridBounds[idx + 1] - gridBounds[idx]).coerceAtLeast(120) }
        } else {
            rawRows.firstOrNull { it.ttpProps.colWidthsTwips.isNotEmpty() }?.ttpProps?.colWidthsTwips.orEmpty()
        }

        // Resolve logical cells per row (combining fFirstMerged/fMerged horizontal merges)
        data class LogicalCellDraft(
            val colStart: Int,
            var colSpan: Int,
            val paragraphs: MutableList<WordParagraph>,
            val nestedTables: MutableList<WordTable>,
            val vAlign: String,
            val vMergeRestart: Boolean,
            val vMergeCont: Boolean,
            var rowSpan: Int = 1,
            var isMergedContinuation: Boolean = false,
            val tcBorderTop: Boolean?,
            val tcBorderLeft: Boolean?,
            var tcBorderBottom: Boolean?,
            var tcBorderRight: Boolean?
        )

        var maxCols = gridColsFromBounds.coerceAtLeast(1)
        val rowDrafts = rawRows.map { rawRow ->
            val ttp = rawRow.ttpProps
            val centers = ttp.centersTwips
            val tcDefs = ttp.tcDefs
            val rowLogical = mutableListOf<LogicalCellDraft>()

            val expectedPhysCount = if (centers.size >= 2) (centers.size - 1) else rawRow.cells.size
            val effectiveCells = if (centers.size >= 2 && rawRow.cells.size > expectedPhysCount) {
                val trimmed = rawRow.cells.toMutableList()
                while (trimmed.size > expectedPhysCount) {
                    val last = trimmed.last()
                    val isEmptyCell = last.nestedTables.isEmpty() && last.paragraphs.all { it.text.isBlank() }
                    if (isEmptyCell) trimmed.removeAt(trimmed.lastIndex) else break
                }
                trimmed
            } else {
                rawRow.cells
            }

            effectiveCells.forEachIndexed { physIdx, rawCell ->
                val tc = tcDefs.getOrNull(physIdx)
                val isHorizCont = tc != null && tc.fMerged && !tc.fFirstMerged
                val hasGridSlot = gridBounds.size >= 2 && physIdx + 1 < centers.size
                val curCol = rowLogical.sumOf { it.colSpan }

                if (isHorizCont && rowLogical.isNotEmpty()) {
                    val prev = rowLogical.last()
                    if (hasGridSlot) {
                        val slotEnd = nearestGridIndex(gridBounds, centers[physIdx + 1])
                            .coerceIn(prev.colStart + 1, gridBounds.size - 1)
                        prev.colSpan = (slotEnd - prev.colStart).coerceAtLeast(1)
                    } else {
                        prev.colSpan += 1
                    }
                    if (tc.borderRight != null) prev.tcBorderRight = tc.borderRight
                    rawCell.paragraphs.filter { it.text.isNotBlank() }.forEach { p ->
                        val t = p.text.trim()
                        if (prev.paragraphs.none { it.text.trim() == t }) {
                            prev.paragraphs.add(p)
                        }
                    }
                    if (rawCell.nestedTables.isNotEmpty()) prev.nestedTables.addAll(rawCell.nestedTables)
                } else {
                    val slotStart: Int
                    val slotEnd: Int
                    if (hasGridSlot && curCol < gridBounds.size - 1) {
                        slotStart = nearestGridIndex(gridBounds, centers[physIdx])
                            .coerceIn(curCol, gridBounds.size - 2)
                        slotEnd = nearestGridIndex(gridBounds, centers[physIdx + 1])
                            .coerceIn(slotStart + 1, gridBounds.size - 1)
                    } else {
                        slotStart = curCol
                        slotEnd = curCol + 1
                    }
                    val spanFromGrid = (slotEnd - slotStart).coerceAtLeast(1)

                    var padCol = curCol
                    if (hasGridSlot && slotStart > padCol) {
                        while (padCol < slotStart) {
                            rowLogical.add(
                                LogicalCellDraft(
                                    colStart = padCol,
                                    colSpan = 1,
                                    paragraphs = mutableListOf(),
                                    nestedTables = mutableListOf(),
                                    vAlign = "top",
                                    vMergeRestart = false,
                                    vMergeCont = false,
                                    tcBorderTop = null,
                                    tcBorderLeft = null,
                                    tcBorderBottom = null,
                                    tcBorderRight = null
                                )
                            )
                            padCol++
                        }
                    }
                    rowLogical.add(
                        LogicalCellDraft(
                            colStart = slotStart,
                            colSpan = spanFromGrid,
                            paragraphs = rawCell.paragraphs.toMutableList(),
                            nestedTables = rawCell.nestedTables.toMutableList(),
                            vAlign = tc?.verticalAlign ?: "top",
                            vMergeRestart = tc?.fVertRestart == true,
                            vMergeCont = tc != null && tc.fVertMerge && !tc.fVertRestart,
                            tcBorderTop = tc?.borderTop,
                            tcBorderLeft = tc?.borderLeft,
                            tcBorderBottom = tc?.borderBottom,
                            tcBorderRight = tc?.borderRight
                        )
                    )
                }
            }
            val rowWidthCols = rowLogical.sumOf { it.colSpan }.coerceAtLeast(1)
            maxCols = maxOf(maxCols, rowWidthCols)
            rowLogical
        }

        // Pad any missing trailing columns so grid geometry stays consistent
        rowDrafts.forEach { row ->
            var curCols = row.sumOf { it.colSpan }
            while (curCols < maxCols) {
                row.add(
                    LogicalCellDraft(
                        colStart = curCols,
                        colSpan = 1,
                        paragraphs = mutableListOf(),
                        nestedTables = mutableListOf(),
                        vAlign = "top",
                        vMergeRestart = false,
                        vMergeCont = false,
                        tcBorderTop = null,
                        tcBorderLeft = null,
                        tcBorderBottom = null,
                        tcBorderRight = null
                    )
                )
                curCols++
            }
        }

        // Resolve vertical merges (rowSpan) across rows
        val activeAnchors = arrayOfNulls<Pair<Int, Int>>(maxCols)
        for (rIdx in rowDrafts.indices) {
            val row = rowDrafts[rIdx]
            row.forEachIndexed { cIdx, cell ->
                val sCol = cell.colStart.coerceIn(0, maxCols - 1)
                val eCol = (sCol + cell.colSpan).coerceAtMost(maxCols)
                when {
                    cell.vMergeCont && !cell.vMergeRestart -> {
                        val anchor = activeAnchors.getOrNull(sCol)
                        if (anchor != null) {
                            val (ar, ac) = anchor
                            val anchorCell = rowDrafts[ar][ac]
                            anchorCell.rowSpan = (rIdx - ar + 1).coerceAtLeast(anchorCell.rowSpan)
                            if (cell.tcBorderBottom != null) anchorCell.tcBorderBottom = cell.tcBorderBottom
                            cell.paragraphs.filter { it.text.isNotBlank() }.forEach { p ->
                                val t = p.text.trim()
                                if (anchorCell.paragraphs.none { it.text.trim() == t }) {
                                    anchorCell.paragraphs.add(p)
                                }
                            }
                            if (cell.nestedTables.isNotEmpty()) anchorCell.nestedTables.addAll(cell.nestedTables)
                        }
                        cell.isMergedContinuation = true
                    }
                    cell.vMergeRestart -> {
                        cell.isMergedContinuation = false
                        cell.rowSpan = 1
                        for (c in sCol until eCol) activeAnchors[c] = rIdx to cIdx
                    }
                    else -> {
                        cell.isMergedContinuation = false
                        cell.rowSpan = 1
                        for (c in sCol until eCol) activeAnchors[c] = null
                    }
                }
            }
        }

        // Determine border visibility from sprmTTableBorders / TC80 BRC metadata
        val hasAnyBorderMeta = rawRows.any { r ->
            r.ttpProps.tableBorders != null || r.ttpProps.tcDefs.any { tc ->
                tc.borderTop != null || tc.borderLeft != null || tc.borderBottom != null || tc.borderRight != null
            }
        }
        val rowCount = rowDrafts.size
        var anyVisibleBorder = false

        val richRows = rowDrafts.mapIndexed { rIdx, row ->
            val tb = rawRows[rIdx].ttpProps.tableBorders
            val fallbackBorder = !hasAnyBorderMeta && !(rowCount == 1 && maxCols == 2)
            row.map { cell ->
                val defTop = if (rIdx == 0) (tb?.top ?: fallbackBorder) else (tb?.insideH ?: tb?.top ?: fallbackBorder)
                val defBottom = if (rIdx == rowCount - 1) (tb?.bottom ?: fallbackBorder) else (tb?.insideH ?: tb?.bottom ?: fallbackBorder)
                val defLeft = if (cell.colStart == 0) (tb?.left ?: fallbackBorder) else (tb?.insideV ?: tb?.left ?: fallbackBorder)
                val defRight = if (cell.colStart + cell.colSpan >= maxCols) (tb?.right ?: fallbackBorder) else (tb?.insideV ?: tb?.right ?: fallbackBorder)

                val bTop = cell.tcBorderTop ?: defTop
                val bLeft = cell.tcBorderLeft ?: defLeft
                val bBottom = cell.tcBorderBottom ?: defBottom
                val bRight = cell.tcBorderRight ?: defRight
                if (bTop || bLeft || bBottom || bRight) anyVisibleBorder = true

                val effectiveParas = if (cell.isMergedContinuation) emptyList()
                else cell.paragraphs.ifEmpty { listOf(WordParagraph(text = "")) }
                val plain = if (cell.isMergedContinuation) "" else effectiveParas.joinToString("\n") { it.text }.trimEnd()

                WordTableCell(
                    text = plain,
                    paragraphs = effectiveParas,
                    nestedTables = if (cell.isMergedContinuation) emptyList() else cell.nestedTables.toList(),
                    align = effectiveParas.firstOrNull()?.align ?: TextAlignType.LEFT,
                    verticalAlign = cell.vAlign,
                    colSpan = cell.colSpan,
                    rowSpan = cell.rowSpan,
                    isMergedContinuation = cell.isMergedContinuation,
                    borderTop = bTop,
                    borderBottom = bBottom,
                    borderLeft = bLeft,
                    borderRight = bRight
                )
            }
        }

        val colPcts = if (gridColWidths.isNotEmpty() && gridColWidths.sum() > 0) {
            val aligned = when {
                gridColWidths.size == maxCols -> gridColWidths
                gridColWidths.size > maxCols -> gridColWidths.take(maxCols)
                else -> {
                    val avg = (gridColWidths.sum() / gridColWidths.size).coerceAtLeast(120)
                    gridColWidths + List(maxCols - gridColWidths.size) { avg }
                }
            }
            val total = aligned.sum().toFloat()
            aligned.map { it / total }
        } else {
            emptyList()
        }

        val plainRows = richRows.map { r -> r.map { it.text } }
        return WordTable(
            rows = plainRows,
            richRows = richRows,
            columnWidthsPct = colPcts,
            hasBorders = anyVisibleBorder
        )
    }

    private fun nearestGridIndex(gridBounds: List<Int>, target: Int): Int {
        var bestIdx = 0
        var bestDiff = Int.MAX_VALUE
        for (i in gridBounds.indices) {
            val diff = kotlin.math.abs(gridBounds[i] - target)
            if (diff < bestDiff) {
                bestDiff = diff
                bestIdx = i
            }
        }
        return bestIdx
    }

    /**
     * Heuristic fallback when PAPX metadata is absent in a legacy .doc:
     * reconstructs rows/columns from MS-DOC \u0007 cell marks (\u0007\u0007 = row terminator).
     */
    internal fun buildWordBlocksFromHeuristicOle2Text(rawText: String): List<WordBlock> {
        val normalized = rawText.replace("\r\n", "\n").replace('\r', '\n')
        val blocks = mutableListOf<WordBlock>()
        val tableRows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val curCell = StringBuilder()

        fun flushTableIfAny() {
            if (currentRow.isNotEmpty()) {
                tableRows.add(currentRow.toList())
                currentRow = mutableListOf()
            }
            if (tableRows.isEmpty()) return
            val maxCols = tableRows.maxOf { it.size }.coerceAtLeast(1)
            if (maxCols >= 2 || tableRows.size >= 2) {
                val padded = tableRows.map { row ->
                    if (row.size < maxCols) row + List(maxCols - row.size) { "" } else row.take(maxCols)
                }
                val rich = padded.map { row ->
                    row.map { txt ->
                        WordTableCell(
                            text = txt,
                            paragraphs = listOf(WordParagraph(text = txt)),
                            borderTop = true,
                            borderBottom = true,
                            borderLeft = true,
                            borderRight = true
                        )
                    }
                }
                blocks.add(WordBlock.Table(WordTable(rows = padded, richRows = rich, hasBorders = true)))
            } else {
                tableRows.flatten().filter { it.isNotBlank() }.forEach {
                    blocks.add(WordBlock.Paragraph(WordParagraph(text = it)))
                }
            }
            tableRows.clear()
        }

        var i = 0
        while (i < normalized.length) {
            val ch = normalized[i]
            when (ch) {
                '\u0007' -> {
                    if (curCell.isEmpty() && currentRow.isNotEmpty()) {
                        // Consecutive \u0007 after a cell mark signals TTP row end in MS-DOC
                        tableRows.add(currentRow.toList())
                        currentRow = mutableListOf()
                    } else {
                        currentRow.add(cleanOle2VisibleText(curCell.toString()))
                        curCell.clear()
                        if (i + 1 < normalized.length && normalized[i + 1] == '\u0007') {
                            tableRows.add(currentRow.toList())
                            currentRow = mutableListOf()
                            i++
                        }
                    }
                }
                '\n' -> {
                    if (currentRow.isNotEmpty() || tableRows.isNotEmpty()) {
                        // Paragraph break inside a table cell (or line after a row)
                        val piece = cleanOle2VisibleText(curCell.toString())
                        if (currentRow.isEmpty() && curCell.isEmpty()) {
                            // Ignore stray newline between rows
                        } else if (currentRow.isEmpty() && !normalized.substring(i + 1, minOf(normalized.length, i + 120)).contains('\u0007')) {
                            flushTableIfAny()
                            if (piece.isNotEmpty()) blocks.add(WordBlock.Paragraph(WordParagraph(text = piece)))
                            curCell.clear()
                        } else if (piece.isNotEmpty()) {
                            curCell.clear()
                            curCell.append(piece).append('\n')
                        }
                    } else {
                        val line = cleanOle2VisibleText(curCell.toString())
                        curCell.clear()
                        if (line.isNotEmpty()) blocks.add(WordBlock.Paragraph(WordParagraph(text = line)))
                    }
                }
                else -> curCell.append(ch)
            }
            i++
        }
        val tail = cleanOle2VisibleText(curCell.toString())
        if (currentRow.isNotEmpty() || tableRows.isNotEmpty()) {
            if (tail.isNotEmpty()) currentRow.add(tail)
            flushTableIfAny()
        } else if (tail.isNotEmpty()) {
            blocks.add(WordBlock.Paragraph(WordParagraph(text = tail)))
        }
        return blocks
    }

    private fun cleanOle2VisibleText(raw: String): String =
        raw.replace(Regex("[\\u0000-\\u0008\\u000B-\\u001F]"), " ")
            .replace(Regex(" {2,}"), " ")
            .trim()

    /**
     * Parses binary OLE2 Excel (.xls BIFF8/BIFF5) using [Biff8XlsParser], falling back safely
     * only if the workbook stream is unreadable or encrypted.
     */
    fun extractLegacyOle2ToWorkbook(bytes: ByteArray, title: String): ExcelWorkbookModel {
        val parsed = runCatching { Biff8XlsParser.parse(bytes, title) }.getOrNull()
        if (parsed != null && parsed.sheets.isNotEmpty()) {
            return parsed
        }
        val lines = extractReadableOle2Lines(bytes)
        val cells = LinkedHashMap<Pair<Int, Int>, ExcelCell>()
        if (lines.isEmpty()) {
            cells[0 to 0] = ExcelCell(0, 0, "Không đọc được nội dung tệp .xls (có thể bị mã hóa mật khẩu)", isBold = true)
        } else {
            lines.take(400).forEachIndexed { idx, line ->
                val parts = line.split('\t').filter { it.isNotBlank() }
                if (parts.isEmpty()) {
                    cells[idx to 0] = ExcelCell(idx, 0, line)
                } else {
                    parts.forEachIndexed { col, value ->
                        cells[idx to col] = ExcelCell(idx, col, value.trim())
                    }
                }
            }
        }
        val maxCol = (cells.keys.maxOfOrNull { it.second } ?: 0) + 2
        val sheet = FormulaEvaluator.evaluateSheet(
            ExcelSheet(
                name = "Trang tính 1",
                rowCount = maxOf(lines.size + 10, 30),
                colCount = maxOf(maxCol, 10),
                cells = cells
            )
        )
        return ExcelWorkbookModel(title = title, sheets = listOf(sheet))
    }

    fun extractReadableOle2Lines(bytes: ByteArray): List<String> {
        val result = LinkedHashSet<String>()
        val ignoredTokens = setOf(
            "Root Entry", "WordDocument", "1Table", "0Table", "SummaryInformation",
            "DocumentSummaryInformation", "Workbook", "CompObj", "Microsoft Word",
            "Microsoft Excel", "Normal.dot", "Times New Roman", "Calibri", "Arial"
        )

        // Scan UTF-16LE runs (where Word/Excel stores Unicode & Vietnamese text)
        val utf16Buf = StringBuilder()
        var i = 0
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        while (i + 1 < bytes.size) {
            val ch = bb.getShort(i).toInt() and 0xFFFF
            val char = ch.toChar()
            if (isPrintableDocChar(char)) {
                utf16Buf.append(char)
                i += 2
            } else {
                if (utf16Buf.length >= 4) {
                    val text = utf16Buf.toString().trim()
                    if (isMeaningfulExtract(text, ignoredTokens)) {
                        text.split('\r', '\n').map { it.trim() }.filter { it.length >= 2 }.forEach {
                            result.add(it)
                        }
                    }
                }
                utf16Buf.clear()
                i += 2
            }
        }

        // Also scan 8-bit ASCII runs in case a legacy document stores ANSI text
        if (result.size < 3) {
            val asciiBuf = StringBuilder()
            for (b in bytes) {
                val c = (b.toInt() and 0xFF).toChar()
                if (c in ' '..'~' || c == '\t' || c == '\r' || c == '\n') {
                    asciiBuf.append(c)
                } else {
                    if (asciiBuf.length >= 6) {
                        val text = asciiBuf.toString().trim()
                        if (isMeaningfulExtract(text, ignoredTokens)) {
                            text.split('\r', '\n').map { it.trim() }.filter { it.length >= 3 }.forEach {
                                result.add(it)
                            }
                        }
                    }
                    asciiBuf.clear()
                }
            }
        }

        return result.toList().take(300)
    }

    private fun isPrintableDocChar(c: Char): Boolean {
        if (c == '\r' || c == '\n' || c == '\t') return true
        if (c in ' '..'~') return true
        // Latin-1 Supplement, Latin Extended-A/B, Vietnamese Extended (U+00C0..U+1EF9)
        return c.code in 0x00C0..0x024F || c.code in 0x1E00..0x1EFF
    }

    private fun isMeaningfulExtract(text: String, ignoredTokens: Set<String>): Boolean {
        if (text.length < 3) return false
        if (ignoredTokens.any { text.contains(it, ignoreCase = true) }) return false
        val letterOrDigit = text.count { it.isLetterOrDigit() }
        return letterOrDigit >= 2 && letterOrDigit.toFloat() / text.length >= 0.45f
    }

    private fun stripHtmlTags(raw: String): String =
        raw.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("[ \\t]+"), " ")

    private fun decodeHtmlEntities(raw: String): String =
        raw.replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
}
