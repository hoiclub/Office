package com.example.domain.model

import java.util.UUID

enum class DocType(val extension: String, val mimeType: String, val displayLabel: String) {
    WORD("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "Word"),
    EXCEL("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel"),
    PDF("pdf", "application/pdf", "PDF")
}

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "Word (.docx)"),
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel (.xlsx)"),
    PDF("pdf", "application/pdf", "Tài liệu PDF (.pdf)"),
    CSV("csv", "text/csv", "Bảng CSV (.csv)"),
    TXT("txt", "text/plain", "Văn bản thuần (.txt)")
}

enum class TextAlignType {
    LEFT, CENTER, RIGHT, JUSTIFY
}

enum class ParagraphStyleType(val label: String, val defaultFontSizeSp: Int) {
    NORMAL("Văn bản", 12),
    HEADING_1("Tiêu đề 1", 20),
    HEADING_2("Tiêu đề 2", 16),
    BULLET("Danh sách", 12)
}

data class WordRun(
    val text: String = "",
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val isStrikethrough: Boolean = false,
    val fontSizePt: Float? = null,
    val fontFamily: String? = null,
    val colorHex: String? = null,
    val highlightHex: String? = null,
    val isSuperscript: Boolean = false,
    val isSubscript: Boolean = false
)

data class WordParagraph(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "",
    val style: ParagraphStyleType = ParagraphStyleType.NORMAL,
    val align: TextAlignType = TextAlignType.LEFT,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val fontSizeSp: Int = style.defaultFontSizeSp,
    val runs: List<WordRun> = emptyList(),
    val spacingBeforePt: Float = 0f,
    val spacingAfterPt: Float = 6f,
    val lineSpacingMult: Float = 1.15f,
    val indentLeftPt: Float = 0f,
    val indentFirstLinePt: Float = 0f,
    val fontFamily: String? = null,
    val textColorHex: String? = null,
    val backgroundHex: String? = null,
    val bottomBorderHex: String? = null,
    val listMarker: String? = null
) {
    fun effectiveRuns(): List<WordRun> {
        if (runs.isNotEmpty()) return runs
        return listOf(
            WordRun(
                text = text,
                isBold = isBold,
                isItalic = isItalic,
                isUnderline = isUnderline,
                fontSizePt = fontSizeSp.toFloat(),
                fontFamily = fontFamily,
                colorHex = textColorHex
            )
        )
    }
}

data class WordTableCell(
    val text: String = "",
    val paragraphs: List<WordParagraph> = emptyList(),
    val nestedTables: List<WordTable> = emptyList(),
    val align: TextAlignType = TextAlignType.LEFT,
    val verticalAlign: String = "top",
    val backgroundHex: String? = null,
    val colSpan: Int = 1,
    val rowSpan: Int = 1,
    val isMergedContinuation: Boolean = false,
    val widthTwips: Float = 0f,
    val borderTop: Boolean = true,
    val borderBottom: Boolean = true,
    val borderLeft: Boolean = true,
    val borderRight: Boolean = true,
    val borderColorHex: String? = null
) {
    fun effectiveParagraphs(): List<WordParagraph> {
        if (paragraphs.isNotEmpty()) return paragraphs
        return listOf(WordParagraph(text = text, align = align))
    }
}

data class WordTable(
    val id: String = UUID.randomUUID().toString(),
    val rows: List<List<String>>,
    val richRows: List<List<WordTableCell>> = emptyList(),
    val columnWidthsPct: List<Float> = emptyList(),
    val hasBorders: Boolean = true,
    val borderColorHex: String? = null
) {
    fun effectiveRichRows(): List<List<WordTableCell>> {
        if (richRows.isNotEmpty()) return richRows
        return rows.mapIndexed { rIdx, row ->
            row.map { cellText ->
                WordTableCell(
                    text = cellText,
                    paragraphs = listOf(
                        WordParagraph(
                            text = cellText,
                            isBold = rIdx == 0,
                            fontSizeSp = 11
                        )
                    ),
                    backgroundHex = if (rIdx == 0) "#E9EEF7" else null,
                    borderTop = hasBorders,
                    borderBottom = hasBorders,
                    borderLeft = hasBorders,
                    borderRight = hasBorders,
                    borderColorHex = borderColorHex
                )
            }
        }
    }
}

data class WordImage(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String = "image.png",
    val bytes: ByteArray = ByteArray(0),
    val widthPt: Float = 240f,
    val heightPt: Float = 160f,
    val align: TextAlignType = TextAlignType.CENTER
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WordImage) return false
        return id == other.id && fileName == other.fileName && bytes.contentEquals(other.bytes) &&
            widthPt == other.widthPt && heightPt == other.heightPt && align == other.align
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + fileName.hashCode()
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + widthPt.hashCode()
        result = 31 * result + heightPt.hashCode()
        result = 31 * result + align.hashCode()
        return result
    }
}

data class WordPageSetup(
    val pageWidthPt: Float = 595.3f,
    val pageHeightPt: Float = 841.9f,
    val marginTopPt: Float = 56f,
    val marginBottomPt: Float = 56f,
    val marginLeftPt: Float = 64f,
    val marginRightPt: Float = 64f
) {
    val contentWidthPt: Float get() = (pageWidthPt - marginLeftPt - marginRightPt).coerceAtLeast(180f)
}

sealed interface WordBlock {
    val id: String

    data class Paragraph(val paragraph: WordParagraph) : WordBlock {
        override val id: String get() = paragraph.id
    }

    data class Table(val table: WordTable) : WordBlock {
        override val id: String get() = table.id
    }

    data class Image(val image: WordImage) : WordBlock {
        override val id: String get() = image.id
    }
}

data class WordDocumentModel(
    val title: String,
    val blocks: List<WordBlock>,
    val pageSetup: WordPageSetup = WordPageSetup(),
    val headerText: String = "",
    val footerText: String = "",
    val defaultFontFamily: String? = null,
    val defaultFontSizePt: Float = 11f
) {
    fun wordCount(): Int {
        val paraWords = blocks.filterIsInstance<WordBlock.Paragraph>()
            .sumOf { p ->
                p.paragraph.text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
            }
        val tableWords = blocks.filterIsInstance<WordBlock.Table>()
            .sumOf { t -> countTableWords(t.table) }
        return paraWords + tableWords
    }

    fun charCount(): Int {
        val paraChars = blocks.filterIsInstance<WordBlock.Paragraph>()
            .sumOf { it.paragraph.text.length }
        val tableChars = blocks.filterIsInstance<WordBlock.Table>()
            .sumOf { t -> countTableChars(t.table) }
        return paraChars + tableChars
    }

    private fun countTableWords(table: WordTable): Int {
        if (table.richRows.isNotEmpty()) {
            return table.richRows.sumOf { row ->
                row.sumOf { cell ->
                    val pWords = cell.effectiveParagraphs().sumOf { p ->
                        p.text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
                    }
                    val nestedWords = cell.nestedTables.sumOf { countTableWords(it) }
                    pWords + nestedWords
                }
            }
        }
        return table.rows.flatten().sumOf { cell ->
            cell.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
        }
    }

    private fun countTableChars(table: WordTable): Int {
        if (table.richRows.isNotEmpty()) {
            return table.richRows.sumOf { row ->
                row.sumOf { cell ->
                    val pChars = cell.effectiveParagraphs().sumOf { it.text.length }
                    val nestedChars = cell.nestedTables.sumOf { countTableChars(it) }
                    pChars + nestedChars
                }
            }
        }
        return table.rows.flatten().sumOf { it.length }
    }
}

enum class CellFormatType(val label: String, val xlsxFormatCode: String? = null) {
    GENERAL("Chung", null),
    NUMBER("Số (#,##0)", "#,##0.##"),
    CURRENCY_VND("Tiền tệ (₫)", "#,##0 \"₫\""),
    CURRENCY_USD("Đô la ($)", "$#,##0.00"),
    CURRENCY_EUR("Euro (€)", "€#,##0.00"),
    CURRENCY_JPY("Yên (¥)", "¥#,##0"),
    PERCENT("Phần trăm (%)", "0.##%"),
    DATE_DMY("Ngày (dd/MM/yyyy)", "dd/mm/yyyy"),
    DATE_MDY("Ngày (MM/dd/yyyy)", "mm/dd/yyyy"),
    DATE_YMD("Ngày (yyyy-MM-dd)", "yyyy-mm-dd"),
    DATETIME_DMY("Ngày & Giờ", "dd/mm/yyyy hh:mm"),
    TIME_HM("Giờ:Phút (HH:mm)", "hh:mm"),
    TIME_HMS("Giờ:Phút:Giây", "hh:mm:ss")
}

enum class CellVerticalAlign {
    TOP, CENTER, BOTTOM
}

data class CellBorderSide(
    val style: String = "none",
    val colorHex: String? = null
) {
    val isVisible: Boolean get() = style.isNotEmpty() && !style.equals("none", true)
}

data class CellBorders(
    val top: CellBorderSide = CellBorderSide(),
    val right: CellBorderSide = CellBorderSide(),
    val bottom: CellBorderSide = CellBorderSide(),
    val left: CellBorderSide = CellBorderSide()
) {
    val hasAnyBorder: Boolean
        get() = top.isVisible || right.isVisible || bottom.isVisible || left.isVisible
}

data class MergedCellRange(
    val startRow: Int,
    val startCol: Int,
    val endRow: Int,
    val endCol: Int
) {
    fun contains(row: Int, col: Int): Boolean =
        row in startRow..endRow && col in startCol..endCol

    fun isTopLeft(row: Int, col: Int): Boolean =
        row == startRow && col == startCol

    fun intersects(other: CellSelectionRange): Boolean {
        val n = other.normalized()
        return startRow <= n.endRow && endRow >= n.startRow &&
            startCol <= n.endCol && endCol >= n.startCol
    }
}

data class CellSelectionRange(
    val startRow: Int,
    val startCol: Int,
    val endRow: Int,
    val endCol: Int
) {
    fun normalized(): CellSelectionRange = CellSelectionRange(
        startRow = minOf(startRow, endRow),
        startCol = minOf(startCol, endCol),
        endRow = maxOf(startRow, endRow),
        endCol = maxOf(startCol, endCol)
    )

    val isSingleCell: Boolean get() = startRow == endRow && startCol == endCol

    val cellCount: Int
        get() {
            val n = normalized()
            return (n.endRow - n.startRow + 1) * (n.endCol - n.startCol + 1)
        }

    fun contains(row: Int, col: Int): Boolean {
        val n = normalized()
        return row in n.startRow..n.endRow && col in n.startCol..n.endCol
    }
}

data class ExcelImage(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String = "image.png",
    val bytes: ByteArray = ByteArray(0),
    val fromRow: Int = 0,
    val fromCol: Int = 0,
    val fromColOffDp: Float = 0f,
    val fromRowOffDp: Float = 0f,
    val toRow: Int? = null,
    val toCol: Int? = null,
    val toColOffDp: Float = 0f,
    val toRowOffDp: Float = 0f,
    val widthDp: Float? = null,
    val heightDp: Float? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExcelImage) return false
        return id == other.id &&
            fileName == other.fileName &&
            bytes.contentEquals(other.bytes) &&
            fromRow == other.fromRow &&
            fromCol == other.fromCol &&
            fromColOffDp == other.fromColOffDp &&
            fromRowOffDp == other.fromRowOffDp &&
            toRow == other.toRow &&
            toCol == other.toCol &&
            toColOffDp == other.toColOffDp &&
            toRowOffDp == other.toRowOffDp &&
            widthDp == other.widthDp &&
            heightDp == other.heightDp
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + fileName.hashCode()
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + fromRow
        result = 31 * result + fromCol
        result = 31 * result + fromColOffDp.hashCode()
        result = 31 * result + fromRowOffDp.hashCode()
        result = 31 * result + (toRow ?: 0)
        result = 31 * result + (toCol ?: 0)
        result = 31 * result + toColOffDp.hashCode()
        result = 31 * result + toRowOffDp.hashCode()
        result = 31 * result + (widthDp?.hashCode() ?: 0)
        result = 31 * result + (heightDp?.hashCode() ?: 0)
        return result
    }
}

data class ExcelCell(
    val row: Int,
    val col: Int,
    val rawInput: String = "",
    val evaluatedValue: String = "",
    val isBold: Boolean = false,
    val align: TextAlignType = TextAlignType.LEFT,
    val formatType: CellFormatType = CellFormatType.GENERAL,
    val hasError: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val isStrikethrough: Boolean = false,
    val fontSizePt: Float = 11f,
    val fontFamily: String? = null,
    val textColorHex: String? = null,
    val backgroundColorHex: String? = null,
    val verticalAlign: CellVerticalAlign = CellVerticalAlign.BOTTOM,
    val wrapText: Boolean = false,
    val borders: CellBorders = CellBorders(),
    val numberFormatCode: String? = null,
    val cachedFormulaValue: String? = null
)

data class ExcelSheet(
    val name: String,
    val rowCount: Int = 30,
    val colCount: Int = 12,
    val cells: Map<Pair<Int, Int>, ExcelCell> = emptyMap(),
    val columnWidthsDp: Map<Int, Int> = emptyMap(),
    val rowHeightsDp: Map<Int, Float> = emptyMap(),
    val mergedRanges: List<MergedCellRange> = emptyList(),
    val showGridLines: Boolean = true,
    val defaultColWidthDp: Float = 90f,
    val defaultRowHeightDp: Float = 26f,
    val images: List<ExcelImage> = emptyList()
) {
    fun getCell(row: Int, col: Int): ExcelCell =
        cells[row to col] ?: ExcelCell(row = row, col = col)

    fun getColumnWidthDp(col: Int): Float =
        columnWidthsDp[col]?.toFloat() ?: defaultColWidthDp

    fun getRowHeightDp(row: Int): Float =
        rowHeightsDp[row] ?: defaultRowHeightDp

    fun findMergedRangeAt(row: Int, col: Int): MergedCellRange? =
        mergedRanges.firstOrNull { it.contains(row, col) }
}

data class ExcelWorkbookModel(
    val title: String,
    val sheets: List<ExcelSheet>
)

enum class PrinterProtocol(val label: String, val defaultPort: Int) {
    SYSTEM_PRINT("Dịch vụ in Android", 0),
    IPP("IPP / AirPrint (LAN)", 631),
    RAW_9100("RAW / JetDirect (Port 9100)", 9100),
    WIFI_DIRECT("Wi-Fi Direct (P2P)", 9100)
}

data class DiscoveredPrinter(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val protocol: PrinterProtocol,
    val serviceType: String = "",
    val isSaved: Boolean = false
)

data class WifiDirectPeer(
    val deviceName: String,
    val deviceAddress: String,
    val status: Int,
    val isPrinterHint: Boolean
)

enum class PaperSizeOption(val label: String, val widthPt: Int, val heightPt: Int) {
    A4("A4 (210 × 297 mm)", 595, 842),
    LETTER("Letter (8.5 × 11 in)", 612, 792)
}

enum class PrintMargin(val label: String, val excelPt: Float, val wordScale: Float) {
    NARROW("Hẹp", 18f, 0.55f),
    NORMAL("Vừa", 34f, 1.0f),
    WIDE("Rộng", 54f, 1.35f)
}

enum class ExcelPrintScaleMode(val label: String) {
    NORMAL("Bình thường"),
    FIT_WIDTH("Vừa bề rộng"),
    FIT_ONE_PAGE("Vừa 1 trang")
}

data class PrintOptions(
    val paperSize: PaperSizeOption = PaperSizeOption.A4,
    val landscape: Boolean = false,
    val copies: Int = 1,
    val showGridlines: Boolean = true,
    val fitToOnePage: Boolean = false,
    val margin: PrintMargin = PrintMargin.NORMAL,
    val showColumnHeaders: Boolean = true,
    val showFooter: Boolean = true,
    val excelScaleMode: ExcelPrintScaleMode = if (fitToOnePage) ExcelPrintScaleMode.FIT_ONE_PAGE else ExcelPrintScaleMode.NORMAL,
    val excelSheetIndices: List<Int>? = null,
    val excelPrintArea: CellSelectionRange? = null,
    val pageRangeText: String = ""
) {
    val effectiveScaleMode: ExcelPrintScaleMode
        get() = when {
            excelScaleMode != ExcelPrintScaleMode.NORMAL -> excelScaleMode
            fitToOnePage -> ExcelPrintScaleMode.FIT_ONE_PAGE
            else -> ExcelPrintScaleMode.NORMAL
        }
}

enum class ThemePreference(val label: String) {
    SYSTEM("Theo hệ thống"),
    LIGHT("Sáng"),
    DARK("Tối")
}
