package com.example.engine

import com.example.domain.model.CellBorderSide
import com.example.domain.model.CellBorders
import com.example.domain.model.CellFormatType
import com.example.domain.model.CellVerticalAlign
import com.example.domain.model.ExcelCell
import com.example.domain.model.ExcelImage
import com.example.domain.model.ExcelSheet
import com.example.domain.model.ExcelWorkbookModel
import com.example.domain.model.MergedCellRange
import com.example.domain.model.TextAlignType
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import kotlin.math.abs

/**
 * Pure-Kotlin BIFF8 / BIFF5 (.xls) parser backed by [Ole2CompoundFile].
 * Extracts worksheets, SST shared strings (across CONTINUE records), numeric/RK/MULRK/formula values,
 * dates, number formats, fonts, alignments, wrapping, borders, fills, column widths, row heights,
 * and merged cells into [ExcelWorkbookModel].
 */
object Biff8XlsParser {

    private const val OP_BOF_BIFF5_8 = 0x0809
    private const val OP_BOF_BIFF4 = 0x0409
    private const val OP_BOF_BIFF3 = 0x0209
    private const val OP_EOF = 0x000A
    private const val OP_CONTINUE = 0x003C
    private const val OP_CODEPAGE = 0x0042
    private const val OP_DATE1904 = 0x0022
    private const val OP_FORMAT = 0x041E
    private const val OP_FORMAT_BIFF5 = 0x001E
    private const val OP_FONT = 0x0031
    private const val OP_PALETTE = 0x0092
    private const val OP_XF = 0x00E0
    private const val OP_BOUNDSHEET = 0x0085
    private const val OP_SST = 0x00FC
    private const val OP_DEFCOLWIDTH = 0x0055
    private const val OP_DEFAULTROWHEIGHT = 0x0225
    private const val OP_COLINFO = 0x007D
    private const val OP_ROW = 0x0208
    private const val OP_BLANK = 0x0201
    private const val OP_MULBLANK = 0x00BE
    private const val OP_LABEL = 0x0204
    private const val OP_RSTRING = 0x00D6
    private const val OP_LABELSST = 0x00FD
    private const val OP_NUMBER = 0x0203
    private const val OP_RK = 0x027E
    private const val OP_MULRK = 0x00BD
    private const val OP_BOOLERR = 0x0205
    private const val OP_FORMULA = 0x0006
    private const val OP_STRING = 0x0207
    private const val OP_MERGECELLS = 0x00E5
    private const val OP_WINDOW2 = 0x023E
    private const val OP_MSODRAWINGGROUP = 0x00EB
    private const val OP_MSODRAWING = 0x00EC

    private data class BiffRecord(
        val offset: Int,
        val opcode: Int,
        val payload: ByteArray
    )

    private data class BoundSheetInfo(
        val bofOffset: Int,
        val sheetType: Int,
        val name: String
    )

    private data class XlsFont(
        val sizePt: Float = 11f,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val strike: Boolean = false,
        val colorIdx: Int = 8,
        val fontName: String = "Arial"
    )

    private data class XlsXf(
        val fontIdx: Int = 0,
        val fmtIdx: Int = 0,
        val hAlign: TextAlignType? = null,
        val vAlign: CellVerticalAlign = CellVerticalAlign.BOTTOM,
        val wrapText: Boolean = false,
        val borderLeftStyle: Int = 0,
        val borderRightStyle: Int = 0,
        val borderTopStyle: Int = 0,
        val borderBottomStyle: Int = 0,
        val borderLeftColor: Int = 64,
        val borderRightColor: Int = 64,
        val borderTopColor: Int = 64,
        val borderBottomColor: Int = 64,
        val fillPattern: Int = 0,
        val fillFgColor: Int = 64
    )

    fun parse(ole2Bytes: ByteArray, fallbackTitle: String): ExcelWorkbookModel? {
        val cfb = Ole2CompoundFile.parse(ole2Bytes) ?: return null
        val book = cfb.getStream("Workbook", "Book") ?: return null
        return parseWorkbookStream(book, fallbackTitle)
    }

    fun parseWorkbookStream(stream: ByteArray, fallbackTitle: String): ExcelWorkbookModel? {
        val records = scanRecords(stream)
        if (records.isEmpty()) return null

        var isBiff8 = true
        var charset: Charset = Charsets.ISO_8859_1
        var isDate1904 = false
        val formats = HashMap<Int, String>()
        val fonts = ArrayList<XlsFont>()
        val xfs = ArrayList<XlsXf>()
        val palette = defaultPalette()
        val boundSheets = ArrayList<BoundSheetInfo>()
        var sst: List<String> = emptyList()
        val blips = ArrayList<Pair<String, ByteArray>?>()

        // Parse Workbook Globals substream
        var idx = 0
        var depth = 0
        while (idx < records.size) {
            val rec = records[idx]
            if (isBof(rec.opcode)) {
                depth++
                if (depth == 1 && rec.payload.size >= 4) {
                    val ver = u16(rec.payload, 0)
                    isBiff8 = ver >= 0x0600
                }
                idx++
                continue
            }
            if (rec.opcode == OP_EOF) {
                depth--
                if (depth <= 0) break
                idx++
                continue
            }
            if (depth != 1) {
                idx++
                continue
            }

            when (rec.opcode) {
                OP_CODEPAGE -> if (rec.payload.size >= 2) {
                    charset = resolveCodepage(u16(rec.payload, 0))
                }
                OP_DATE1904 -> if (rec.payload.size >= 2) {
                    isDate1904 = u16(rec.payload, 0) != 0
                }
                OP_FORMAT, OP_FORMAT_BIFF5 -> if (rec.payload.size >= 3) {
                    val fmtId = u16(rec.payload, 0)
                    val code = if (rec.opcode == OP_FORMAT && isBiff8 && rec.payload.size >= 5) {
                        readXlUnicodeString16(rec.payload, 2).first
                    } else {
                        readShortByteString(rec.payload, 2, charset)
                    }
                    if (code.isNotEmpty()) formats[fmtId] = code
                }
                OP_FONT -> if (rec.payload.size >= 14) {
                    // BIFF spec reserves font index 4 (fonts 0,1,2,3 then 5...)
                    if (fonts.size == 4) fonts.add(XlsFont())
                    val heightTwips = u16(rec.payload, 0)
                    val grbit = u16(rec.payload, 2)
                    val colorIdx = u16(rec.payload, 4)
                    val boldWeight = u16(rec.payload, 6)
                    val underline = rec.payload[10].toInt() and 0xFF
                    val fontName = if (isBiff8 && rec.payload.size >= 16) {
                        readXlUnicodeString8(rec.payload, 14)
                    } else if (rec.payload.size >= 15) {
                        readShortByteString(rec.payload, 14, charset)
                    } else {
                        "Arial"
                    }
                    fonts.add(
                        XlsFont(
                            sizePt = (heightTwips / 20f).coerceIn(6f, 48f),
                            bold = boldWeight >= 700,
                            italic = (grbit and 0x0002) != 0,
                            underline = underline != 0,
                            strike = (grbit and 0x0008) != 0,
                            colorIdx = colorIdx,
                            fontName = fontName.ifEmpty { "Arial" }
                        )
                    )
                }
                OP_PALETTE -> if (rec.payload.size >= 2) {
                    val count = u16(rec.payload, 0)
                    var pos = 2
                    for (c in 0 until count) {
                        if (pos + 4 > rec.payload.size) break
                        val r = rec.payload[pos].toInt() and 0xFF
                        val g = rec.payload[pos + 1].toInt() and 0xFF
                        val b = rec.payload[pos + 2].toInt() and 0xFF
                        palette[8 + c] = String.format("#%02X%02X%02X", r, g, b)
                        pos += 4
                    }
                }
                OP_XF -> {
                    val xf = parseXfRecord(rec.payload, isBiff8)
                    if (xf != null) xfs.add(xf)
                }
                OP_BOUNDSHEET -> if (rec.payload.size >= 8) {
                    val bofOff = i32(rec.payload, 0)
                    val sheetType = rec.payload[5].toInt() and 0xFF
                    val name = if (isBiff8) {
                        readXlUnicodeString8(rec.payload, 6)
                    } else {
                        readShortByteString(rec.payload, 6, charset)
                    }
                    boundSheets.add(
                        BoundSheetInfo(
                            bofOffset = bofOff,
                            sheetType = sheetType,
                            name = name.ifBlank { "Trang tính ${boundSheets.size + 1}" }
                        )
                    )
                }
                OP_SST -> {
                    val sstChunks = ArrayList<ByteArray>()
                    sstChunks.add(rec.payload)
                    var look = idx + 1
                    while (look < records.size && records[look].opcode == OP_CONTINUE) {
                        sstChunks.add(records[look].payload)
                        look++
                    }
                    sst = parseSst(sstChunks)
                    idx = look - 1
                }
                OP_MSODRAWINGGROUP -> {
                    val buf = ByteArrayOutputStream()
                    buf.write(rec.payload)
                    var look = idx + 1
                    while (look < records.size && (records[look].opcode == OP_CONTINUE || records[look].opcode == OP_MSODRAWINGGROUP)) {
                        buf.write(records[look].payload)
                        look++
                    }
                    blips.addAll(parseEscherBlipStore(buf.toByteArray()))
                    idx = look - 1
                }
            }
            idx++
        }

        val offsetToIndex = HashMap<Int, Int>(records.size)
        records.forEachIndexed { i, r -> offsetToIndex[r.offset] = i }

        val sheets = ArrayList<ExcelSheet>()
        val worksheetEntries = boundSheets.filter { it.sheetType == 0x00 }
        worksheetEntries.forEachIndexed { sheetOrdinal, bs ->
            val startIdx = offsetToIndex[bs.bofOffset]
                ?: records.indexOfFirst { it.offset >= bs.bofOffset && isBof(it.opcode) }
            if (startIdx >= 0) {
                val parsed = parseWorksheetSubstream(
                    records = records,
                    startIdx = startIdx,
                    sheetName = bs.name,
                    isBiff8 = isBiff8,
                    charset = charset,
                    isDate1904 = isDate1904,
                    formats = formats,
                    fonts = fonts,
                    xfs = xfs,
                    palette = palette,
                    sst = sst,
                    blips = blips
                )
                if (parsed != null) sheets.add(parsed)
            }
        }

        if (sheets.isEmpty()) {
            // Fallback: find any worksheet BOF directly if BOUNDSHEET offsets were shifted
            var i = 0
            while (i < records.size) {
                val r = records[i]
                if (isBof(r.opcode) && r.payload.size >= 4 && u16(r.payload, 2) == 0x0010) {
                    val parsed = parseWorksheetSubstream(
                        records = records,
                        startIdx = i,
                        sheetName = boundSheets.getOrNull(sheets.size)?.name ?: "Trang tính ${sheets.size + 1}",
                        isBiff8 = isBiff8,
                        charset = charset,
                        isDate1904 = isDate1904,
                        formats = formats,
                        fonts = fonts,
                        xfs = xfs,
                        palette = palette,
                        sst = sst,
                        blips = blips
                    )
                    if (parsed != null) sheets.add(parsed)
                }
                i++
            }
        }

        if (sheets.isEmpty()) return null
        return FormulaEvaluator.evaluateWorkbook(ExcelWorkbookModel(title = fallbackTitle, sheets = sheets))
    }

    private fun parseWorksheetSubstream(
        records: List<BiffRecord>,
        startIdx: Int,
        sheetName: String,
        isBiff8: Boolean,
        charset: Charset,
        isDate1904: Boolean,
        formats: Map<Int, String>,
        fonts: List<XlsFont>,
        xfs: List<XlsXf>,
        palette: Map<Int, String>,
        sst: List<String>,
        blips: List<Pair<String, ByteArray>?>
    ): ExcelSheet? {
        val cells = LinkedHashMap<Pair<Int, Int>, ExcelCell>()
        val colWidthsDp = HashMap<Int, Int>()
        val rowHeightsDp = HashMap<Int, Float>()
        val mergedRanges = ArrayList<MergedCellRange>()
        val drawingBytes = ByteArrayOutputStream()
        var defaultColWidthChars = 8.43f
        var defaultRowHeightDp = 21f
        var showGridLines = true
        var maxUsedRow = 0
        var maxUsedCol = 0

        var pendingFormulaRow = -1
        var pendingFormulaCol = -1
        var pendingFormulaXf = 0

        fun buildStyledCell(row: Int, col: Int, xfIdx: Int, rawInput: String, evaluatedValue: String? = null): ExcelCell? {
            if (row !in 0..5000 || col !in 0..128) return null
            val xf = xfs.getOrNull(xfIdx)
            val font = xf?.let { fonts.getOrNull(it.fontIdx) }
            val fmtCode = xf?.let { formats[it.fmtIdx] ?: XlsxEngine.builtInNumFmts[it.fmtIdx] }
            val borders = xf?.let { buildBorders(it, palette) } ?: CellBorders()
            val bgHex = xf?.let {
                if (it.fillPattern >= 1) resolveBgColorHex(it.fillFgColor, palette) else null
            }

            // Skip completely empty cells that carry no borders or fill
            val hasContent = rawInput.isNotEmpty() || !(evaluatedValue.isNullOrEmpty())
            if (!hasContent && !borders.hasAnyBorder && bgHex == null) return null

            maxUsedRow = maxOf(maxUsedRow, row)
            maxUsedCol = maxOf(maxUsedCol, col)

            val textColorHex = font?.let { resolveFontColorHex(it.colorIdx, palette) }
            val fmtType = detectCellFormatType(fmtCode)
            val numVal = rawInput.toDoubleOrNull()
            val defaultAlign = xf?.hAlign ?: if (numVal != null) TextAlignType.RIGHT else TextAlignType.LEFT

            return ExcelCell(
                row = row,
                col = col,
                rawInput = rawInput,
                evaluatedValue = evaluatedValue ?: rawInput,
                isBold = font?.bold == true,
                align = defaultAlign,
                formatType = fmtType,
                isItalic = font?.italic == true,
                isUnderline = font?.underline == true,
                isStrikethrough = font?.strike == true,
                textColorHex = textColorHex,
                backgroundColorHex = bgHex,
                borders = borders,
                verticalAlign = xf?.vAlign ?: CellVerticalAlign.BOTTOM,
                wrapText = xf?.wrapText == true,
                fontSizePt = font?.sizePt ?: 11f,
                fontFamily = font?.fontName,
                numberFormatCode = fmtCode
            )
        }

        fun normalizeNumberString(value: Double, xfIdx: Int): String {
            val xf = xfs.getOrNull(xfIdx)
            val fmtCode = xf?.let { formats[it.fmtIdx] ?: XlsxEngine.builtInNumFmts[it.fmtIdx] }
            val fmtType = detectCellFormatType(fmtCode)
            val adjusted = if (isDate1904 && isLikelyDateFormat(fmtType, fmtCode)) {
                value + 1462.0
            } else {
                value
            }
            return if (abs(adjusted - adjusted.toLong()) < 1e-9 && abs(adjusted) < 1e15) {
                adjusted.toLong().toString()
            } else {
                adjusted.toString()
            }
        }

        var idx = startIdx
        var depth = 0
        while (idx < records.size) {
            val rec = records[idx]
            if (isBof(rec.opcode)) {
                depth++
                idx++
                continue
            }
            if (rec.opcode == OP_EOF) {
                depth--
                if (depth <= 0) break
                idx++
                continue
            }
            if (depth != 1) {
                idx++
                continue
            }

            val p = rec.payload
            when (rec.opcode) {
                OP_DEFCOLWIDTH -> if (p.size >= 2) {
                    val chars = u16(p, 0)
                    if (chars in 1..100) defaultColWidthChars = chars.toFloat()
                }
                OP_DEFAULTROWHEIGHT -> if (p.size >= 4) {
                    val twips = u16(p, 2)
                    if (twips in 60..2000) defaultRowHeightDp = (twips / 20f * 1.45f).coerceIn(16f, 60f)
                }
                OP_COLINFO -> if (p.size >= 10) {
                    val firstCol = u16(p, 0)
                    val lastCol = u16(p, 2).coerceAtMost(128)
                    val width256 = u16(p, 4)
                    val flags = u16(p, 8)
                    val hidden = (flags and 0x0001) != 0
                    val widthChars = width256 / 256f
                    val widthDp = if (hidden || width256 == 0) {
                        12
                    } else {
                        (widthChars * 8.4f + 10f).toInt().coerceIn(12, 360)
                    }
                    for (c in firstCol..lastCol) {
                        colWidthsDp[c] = widthDp
                    }
                }
                OP_ROW -> if (p.size >= 16) {
                    val rowIdx = u16(p, 0)
                    val rawHeight = u16(p, 6)
                    val flags = u16(p, 12)
                    val hidden = (flags and 0x0020) != 0
                    if (rowIdx in 0..5000 && !hidden && (rawHeight and 0x8000) == 0) {
                        val heightPt = (rawHeight and 0x7FFF) / 20f
                        if (heightPt > 1f) {
                            rowHeightsDp[rowIdx] = (heightPt * 1.45f).coerceIn(14f, 360f)
                        }
                    }
                }
                OP_BLANK -> if (p.size >= 6) {
                    val r = u16(p, 0)
                    val c = u16(p, 2)
                    val xf = u16(p, 4)
                    buildStyledCell(r, c, xf, "")?.let { cells[r to c] = it }
                }
                OP_MULBLANK -> if (p.size >= 8) {
                    val r = u16(p, 0)
                    val firstCol = u16(p, 2)
                    val lastCol = u16(p, p.size - 2)
                    var col = firstCol
                    var pos = 4
                    while (col <= lastCol && pos + 2 <= p.size - 2) {
                        val xf = u16(p, pos)
                        buildStyledCell(r, col, xf, "")?.let { cells[r to col] = it }
                        col++
                        pos += 2
                    }
                }
                OP_LABELSST -> if (p.size >= 10) {
                    val r = u16(p, 0)
                    val c = u16(p, 2)
                    val xf = u16(p, 4)
                    val sstIdx = i32(p, 6)
                    val text = sst.getOrElse(sstIdx) { "" }
                    buildStyledCell(r, c, xf, text)?.let { cells[r to c] = it }
                }
                OP_LABEL, OP_RSTRING -> if (p.size >= 8) {
                    val r = u16(p, 0)
                    val c = u16(p, 2)
                    val xf = u16(p, 4)
                    val text = if (isBiff8) {
                        readXlUnicodeString16(p, 6).first
                    } else {
                        readByteString16(p, 6, charset)
                    }
                    buildStyledCell(r, c, xf, text)?.let { cells[r to c] = it }
                }
                OP_NUMBER -> if (p.size >= 14) {
                    val r = u16(p, 0)
                    val c = u16(p, 2)
                    val xf = u16(p, 4)
                    val value = f64(p, 6)
                    val numStr = normalizeNumberString(value, xf)
                    buildStyledCell(r, c, xf, numStr)?.let { cells[r to c] = it }
                }
                OP_RK -> if (p.size >= 10) {
                    val r = u16(p, 0)
                    val c = u16(p, 2)
                    val xf = u16(p, 4)
                    val rk = i32(p, 6)
                    val numStr = normalizeNumberString(decodeRk(rk), xf)
                    buildStyledCell(r, c, xf, numStr)?.let { cells[r to c] = it }
                }
                OP_MULRK -> if (p.size >= 12) {
                    val r = u16(p, 0)
                    val firstCol = u16(p, 2)
                    val lastCol = u16(p, p.size - 2)
                    var col = firstCol
                    var pos = 4
                    while (col <= lastCol && pos + 6 <= p.size - 2) {
                        val xf = u16(p, pos)
                        val rk = i32(p, pos + 2)
                        val numStr = normalizeNumberString(decodeRk(rk), xf)
                        buildStyledCell(r, col, xf, numStr)?.let { cells[r to col] = it }
                        col++
                        pos += 6
                    }
                }
                OP_BOOLERR -> if (p.size >= 8) {
                    val r = u16(p, 0)
                    val c = u16(p, 2)
                    val xf = u16(p, 4)
                    val v = p[6].toInt() and 0xFF
                    val isErr = (p[7].toInt() and 0xFF) != 0
                    val text = if (isErr) decodeBiffError(v) else if (v != 0) "TRUE" else "FALSE"
                    buildStyledCell(r, c, xf, text)?.let { cells[r to c] = it }
                }
                OP_FORMULA -> if (p.size >= 20) {
                    val r = u16(p, 0)
                    val c = u16(p, 2)
                    val xf = u16(p, 4)
                    val b12 = p[12].toInt() and 0xFF
                    val b13 = p[13].toInt() and 0xFF
                    if (b12 == 0xFF && b13 == 0xFF) {
                        val kind = p[6].toInt() and 0xFF
                        val valByte = p[8].toInt() and 0xFF
                        when (kind) {
                            0 -> {
                                // Cached string follows in immediate STRING (0x0207) record
                                pendingFormulaRow = r
                                pendingFormulaCol = c
                                pendingFormulaXf = xf
                            }
                            1 -> buildStyledCell(r, c, xf, if (valByte != 0) "TRUE" else "FALSE")?.let {
                                cells[r to c] = it
                            }
                            2 -> buildStyledCell(r, c, xf, decodeBiffError(valByte))?.let {
                                cells[r to c] = it
                            }
                            else -> buildStyledCell(r, c, xf, "")?.let { cells[r to c] = it }
                        }
                    } else {
                        val cachedNum = f64(p, 6)
                        if (!cachedNum.isNaN() && !cachedNum.isInfinite()) {
                            val numStr = normalizeNumberString(cachedNum, xf)
                            buildStyledCell(r, c, xf, numStr)?.let { cells[r to c] = it }
                        }
                    }
                }
                OP_STRING -> if (pendingFormulaRow >= 0) {
                    val text = if (isBiff8) {
                        readXlUnicodeString16(p, 0).first
                    } else {
                        readByteString16(p, 0, charset)
                    }
                    buildStyledCell(pendingFormulaRow, pendingFormulaCol, pendingFormulaXf, text)?.let {
                        cells[pendingFormulaRow to pendingFormulaCol] = it
                    }
                    pendingFormulaRow = -1
                    pendingFormulaCol = -1
                }
                OP_MERGECELLS -> if (p.size >= 2) {
                    val count = u16(p, 0)
                    var pos = 2
                    for (m in 0 until count) {
                        if (pos + 8 > p.size) break
                        val r1 = u16(p, pos)
                        val r2 = u16(p, pos + 2)
                        val c1 = u16(p, pos + 4)
                        val c2 = u16(p, pos + 6)
                        if (r1 in 0..5000 && c1 in 0..128 && r2 >= r1 && c2 >= c1) {
                            mergedRanges.add(
                                MergedCellRange(
                                    startRow = r1,
                                    startCol = c1,
                                    endRow = r2.coerceAtMost(5000),
                                    endCol = c2.coerceAtMost(128)
                                )
                            )
                            maxUsedRow = maxOf(maxUsedRow, r2.coerceAtMost(5000))
                            maxUsedCol = maxOf(maxUsedCol, c2.coerceAtMost(128))
                        }
                        pos += 8
                    }
                }
                OP_WINDOW2 -> if (p.size >= 2) {
                    val opts = u16(p, 0)
                    showGridLines = (opts and 0x0002) != 0
                }
                OP_MSODRAWING -> {
                    drawingBytes.write(p)
                    var look = idx + 1
                    while (look < records.size && records[look].opcode == OP_CONTINUE) {
                        drawingBytes.write(records[look].payload)
                        look++
                    }
                    idx = look - 1
                }
            }
            if (rec.opcode != OP_FORMULA) {
                pendingFormulaRow = -1
                pendingFormulaCol = -1
            }
            idx++
        }

        val defaultColDp = (defaultColWidthChars * 8.4f + 14f).coerceIn(72f, 160f)
        val sheetImages = if (blips.isNotEmpty() && drawingBytes.size() > 0) {
            parseSheetEscherImages(
                dgBytes = drawingBytes.toByteArray(),
                blips = blips,
                colWidthsDp = colWidthsDp,
                rowHeightsDp = rowHeightsDp,
                defaultColDp = defaultColDp,
                defaultRowDp = defaultRowHeightDp
            )
        } else {
            emptyList()
        }
        sheetImages.forEach { img ->
            val bottomRow = img.toRow ?: img.fromRow
            val rightCol = img.toCol ?: img.fromCol
            maxUsedRow = maxOf(maxUsedRow, bottomRow)
            maxUsedCol = maxOf(maxUsedCol, rightCol)
        }

        return ExcelSheet(
            name = sheetName,
            rowCount = maxOf(maxUsedRow + 15, 40),
            colCount = maxOf(maxUsedCol + 4, 12),
            cells = cells,
            columnWidthsDp = colWidthsDp,
            rowHeightsDp = rowHeightsDp,
            mergedRanges = mergedRanges,
            defaultColWidthDp = defaultColDp,
            defaultRowHeightDp = defaultRowHeightDp,
            showGridLines = showGridLines,
            images = sheetImages
        )
    }

    private fun parseEscherBlipStore(dggBytes: ByteArray): List<Pair<String, ByteArray>?> {
        val blips = ArrayList<Pair<String, ByteArray>?>()
        fun extractBlipRecord(buf: ByteArray, start: Int, end: Int): Pair<String, ByteArray>? {
            if (start + 8 > end) return null
            val verAndInst = u16(buf, start)
            val inst = (verAndInst ushr 4) and 0x0FFF
            val recType = u16(buf, start + 2)
            val recLen = i32(buf, start + 4)
            val dataStart = start + 8
            val dataEnd = minOf(dataStart + recLen.coerceAtLeast(0), end)
            if (recType !in 0xF01D..0xF01F) return null // JPEG (F01D), PNG (F01E), DIB (F01F)
            val headerSkip = if ((inst and 0x01) != 0) 33 else 17
            val imgStart = dataStart + headerSkip
            if (imgStart >= dataEnd) return null
            val raw = buf.copyOfRange(imgStart, dataEnd)
            return when (recType) {
                0xF01D -> "jpg" to raw
                0xF01E -> "png" to raw
                0xF01F -> "bmp" to wrapDibAsBmp(raw)
                else -> null
            }
        }

        fun walk(buf: ByteArray, start: Int, end: Int) {
            var pos = start
            while (pos + 8 <= end) {
                val verAndInst = u16(buf, pos)
                val ver = verAndInst and 0x0F
                val recType = u16(buf, pos + 2)
                val recLen = i32(buf, pos + 4)
                if (recLen < 0) break
                val childStart = pos + 8
                val childEnd = minOf(childStart + recLen, end)
                when {
                    recType == 0xF007 && childStart + 36 <= childEnd -> {
                        // BSE record: 36-byte fixed header + cbName (byte 33) followed by inline Blip record
                        val cbName = buf[childStart + 33].toInt() and 0xFF
                        val blipOff = childStart + 36 + cbName
                        blips.add(extractBlipRecord(buf, blipOff, childEnd))
                    }
                    ver == 0x0F -> walk(buf, childStart, childEnd)
                }
                if (childEnd <= pos) break
                pos = childEnd
            }
        }
        walk(dggBytes, 0, dggBytes.size)
        return blips
    }

    private fun wrapDibAsBmp(dib: ByteArray): ByteArray {
        if (dib.size < 16) return dib
        val fileSize = 14 + dib.size
        val headerSize = i32(dib, 0).coerceAtLeast(40)
        val bpp = u16(dib, 14)
        val colorsUsed = if (dib.size >= 36) i32(dib, 32) else 0
        val paletteEntries = when {
            colorsUsed > 0 -> colorsUsed
            bpp in 1..8 -> 1 shl bpp
            else -> 0
        }
        val pixelOffset = 14 + headerSize + paletteEntries * 4
        val bmp = ByteArray(fileSize)
        val bb = ByteBuffer.wrap(bmp).order(ByteOrder.LITTLE_ENDIAN)
        bmp[0] = 'B'.code.toByte()
        bmp[1] = 'M'.code.toByte()
        bb.putInt(2, fileSize)
        bb.putInt(10, pixelOffset)
        System.arraycopy(dib, 0, bmp, 14, dib.size)
        return bmp
    }

    private fun parseSheetEscherImages(
        dgBytes: ByteArray,
        blips: List<Pair<String, ByteArray>?>,
        colWidthsDp: Map<Int, Int>,
        rowHeightsDp: Map<Int, Float>,
        defaultColDp: Float,
        defaultRowDp: Float
    ): List<ExcelImage> {
        val images = ArrayList<ExcelImage>()

        fun parseSpContainer(buf: ByteArray, start: Int, end: Int) {
            var pib = -1
            var anchorCols: IntArray? = null
            var pos = start
            while (pos + 8 <= end) {
                val verAndInst = u16(buf, pos)
                val inst = (verAndInst ushr 4) and 0x0FFF
                val recType = u16(buf, pos + 2)
                val recLen = i32(buf, pos + 4)
                if (recLen < 0) break
                val dStart = pos + 8
                val dEnd = minOf(dStart + recLen, end)
                if (recType == 0xF00B || recType == 0xF122) {
                    // Opt / TerOpt property table: inst = count, 6 bytes per property
                    var pOff = dStart
                    for (p in 0 until inst) {
                        if (pOff + 6 > dEnd) break
                        val propId = u16(buf, pOff) and 0x3FFF
                        val propVal = i32(buf, pOff + 2)
                        if (propId == 0x0104) pib = propVal
                        pOff += 6
                    }
                } else if (recType == 0xF010 && dStart + 18 <= dEnd) {
                    // Excel ClientAnchor (18 bytes)
                    anchorCols = intArrayOf(
                        u16(buf, dStart + 2),  // col1
                        u16(buf, dStart + 4),  // dx1 (1/1024)
                        u16(buf, dStart + 6),  // row1
                        u16(buf, dStart + 8),  // dy1 (1/256)
                        u16(buf, dStart + 10), // col2
                        u16(buf, dStart + 12), // dx2 (1/1024)
                        u16(buf, dStart + 14), // row2
                        u16(buf, dStart + 16)  // dy2 (1/256)
                    )
                }
                if (dEnd <= pos) break
                pos = dEnd
            }

            if (pib in 1..blips.size && anchorCols != null) {
                val blipEntry = blips[pib - 1] ?: return
                val (ext, bytes) = blipEntry
                val col1 = anchorCols[0].coerceIn(0, 128)
                val dx1 = (anchorCols[1] / 1024f).coerceIn(0f, 1f) * (colWidthsDp[col1]?.toFloat() ?: defaultColDp)
                val row1 = anchorCols[2].coerceIn(0, 5000)
                val dy1 = (anchorCols[3] / 256f).coerceIn(0f, 1f) * (rowHeightsDp[row1] ?: defaultRowDp)
                val col2 = anchorCols[4].coerceIn(col1, 128)
                val dx2 = (anchorCols[5] / 1024f).coerceIn(0f, 1f) * (colWidthsDp[col2]?.toFloat() ?: defaultColDp)
                val row2 = anchorCols[6].coerceIn(row1, 5000)
                val dy2 = (anchorCols[7] / 256f).coerceIn(0f, 1f) * (rowHeightsDp[row2] ?: defaultRowDp)
                images.add(
                    ExcelImage(
                        fileName = "image_${images.size + 1}.$ext",
                        bytes = bytes,
                        fromRow = row1,
                        fromCol = col1,
                        fromColOffDp = dx1,
                        fromRowOffDp = dy1,
                        toRow = row2,
                        toCol = col2,
                        toColOffDp = dx2,
                        toRowOffDp = dy2
                    )
                )
            }
        }

        fun walkDg(buf: ByteArray, start: Int, end: Int) {
            var pos = start
            while (pos + 8 <= end) {
                val verAndInst = u16(buf, pos)
                val ver = verAndInst and 0x0F
                val recType = u16(buf, pos + 2)
                val recLen = i32(buf, pos + 4)
                if (recLen < 0) break
                val childStart = pos + 8
                val childEnd = minOf(childStart + recLen, end)
                if (recType == 0xF004) {
                    parseSpContainer(buf, childStart, childEnd)
                } else if (ver == 0x0F || recType == 0xF002 || recType == 0xF003) {
                    walkDg(buf, childStart, childEnd)
                }
                if (childEnd <= pos) break
                pos = childEnd
            }
        }
        walkDg(dgBytes, 0, dgBytes.size)
        return images
    }

    private fun scanRecords(stream: ByteArray): List<BiffRecord> {
        val out = ArrayList<BiffRecord>()
        var pos = 0
        while (pos + 4 <= stream.size) {
            val opcode = u16(stream, pos)
            val len = u16(stream, pos + 2)
            val start = pos + 4
            if (start + len > stream.size) {
                val clipped = stream.copyOfRange(start, stream.size)
                out.add(BiffRecord(pos, opcode, clipped))
                break
            }
            out.add(BiffRecord(pos, opcode, stream.copyOfRange(start, start + len)))
            pos = start + len
        }
        return out
    }

    private fun parseXfRecord(p: ByteArray, isBiff8: Boolean): XlsXf? {
        if (p.size < 16) return null
        val fontIdx = u16(p, 0)
        val fmtIdx = u16(p, 2)
        val alignByte = p[6].toInt() and 0xFF
        val hAlign = when (alignByte and 0x07) {
            1, 4 -> TextAlignType.LEFT
            2, 6, 7 -> TextAlignType.CENTER
            3 -> TextAlignType.RIGHT
            5 -> TextAlignType.JUSTIFY
            else -> null
        }
        val wrapText = (alignByte and 0x08) != 0
        val vAlign = when ((alignByte ushr 4) and 0x07) {
            0 -> CellVerticalAlign.TOP
            1 -> CellVerticalAlign.CENTER
            else -> CellVerticalAlign.BOTTOM
        }

        if (!isBiff8 || p.size < 20) {
            return XlsXf(fontIdx = fontIdx, fmtIdx = fmtIdx, hAlign = hAlign, vAlign = vAlign, wrapText = wrapText)
        }

        val border1 = i32(p, 10)
        val border2 = i32(p, 14)
        val fillWord = u16(p, 18)

        return XlsXf(
            fontIdx = fontIdx,
            fmtIdx = fmtIdx,
            hAlign = hAlign,
            vAlign = vAlign,
            wrapText = wrapText,
            borderLeftStyle = border1 and 0x0F,
            borderRightStyle = (border1 ushr 4) and 0x0F,
            borderTopStyle = (border1 ushr 8) and 0x0F,
            borderBottomStyle = (border1 ushr 12) and 0x0F,
            borderLeftColor = (border1 ushr 16) and 0x7F,
            borderRightColor = (border1 ushr 23) and 0x7F,
            borderTopColor = border2 and 0x7F,
            borderBottomColor = (border2 ushr 7) and 0x7F,
            fillPattern = (border2 ushr 26) and 0x3F,
            fillFgColor = fillWord and 0x7F
        )
    }

    private fun buildBorders(xf: XlsXf, palette: Map<Int, String>): CellBorders = CellBorders(
        top = biffBorderSide(xf.borderTopStyle, xf.borderTopColor, palette),
        right = biffBorderSide(xf.borderRightStyle, xf.borderRightColor, palette),
        bottom = biffBorderSide(xf.borderBottomStyle, xf.borderBottomColor, palette),
        left = biffBorderSide(xf.borderLeftStyle, xf.borderLeftColor, palette)
    )

    private fun biffBorderSide(styleCode: Int, colorIdx: Int, palette: Map<Int, String>): CellBorderSide {
        if (styleCode == 0) return CellBorderSide()
        val style = when (styleCode) {
            2 -> "medium"
            5 -> "thick"
            6 -> "double"
            4, 7 -> "dotted"
            3, 8, 9, 10, 11, 12, 13 -> "dashed"
            else -> "thin"
        }
        val colorHex = resolveFontColorHex(colorIdx, palette) ?: "#1F2937"
        return CellBorderSide(style = style, colorHex = colorHex)
    }

    private fun parseSst(chunks: List<ByteArray>): List<String> {
        if (chunks.isEmpty() || chunks[0].size < 8) return emptyList()
        var chunkIdx = 0
        var offset = 8 // skip cstTotal (4) + cstUnique (4)
        val uniqueCount = i32(chunks[0], 4).coerceIn(0, 100_000)
        val out = ArrayList<String>(uniqueCount)

        fun ensureBytes(needed: Int): Boolean {
            while (chunkIdx < chunks.size && offset >= chunks[chunkIdx].size) {
                chunkIdx++
                offset = 0
            }
            return chunkIdx < chunks.size && offset + needed <= chunks[chunkIdx].size
        }

        fun readU8(): Int {
            if (!ensureBytes(1)) return 0
            return chunks[chunkIdx][offset++].toInt() and 0xFF
        }

        fun readU16Val(): Int {
            if (!ensureBytes(2)) {
                val lo = readU8()
                val hi = readU8()
                return lo or (hi shl 8)
            }
            val v = u16(chunks[chunkIdx], offset)
            offset += 2
            return v
        }

        fun readI32Val(): Int {
            if (!ensureBytes(4)) {
                val b0 = readU8()
                val b1 = readU8()
                val b2 = readU8()
                val b3 = readU8()
                return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
            }
            val v = i32(chunks[chunkIdx], offset)
            offset += 4
            return v
        }

        fun skipBytes(count: Int) {
            var rem = count
            while (rem > 0 && chunkIdx < chunks.size) {
                val avail = chunks[chunkIdx].size - offset
                if (avail <= 0) {
                    chunkIdx++
                    offset = 0
                } else {
                    val step = minOf(rem, avail)
                    offset += step
                    rem -= step
                }
            }
        }

        for (s in 0 until uniqueCount) {
            if (!ensureBytes(1)) break
            val cch = readU16Val()
            val flags = readU8()
            var isUnicode = (flags and 0x01) != 0
            val hasAsianExt = (flags and 0x04) != 0
            val hasRich = (flags and 0x08) != 0
            val cRun = if (hasRich) readU16Val() else 0
            val cbExt = if (hasAsianExt) readI32Val().coerceAtLeast(0) else 0

            val sb = StringBuilder(cch)
            var remChars = cch
            while (remChars > 0 && chunkIdx < chunks.size) {
                val availBytes = chunks[chunkIdx].size - offset
                if (availBytes <= 0) {
                    chunkIdx++
                    offset = 0
                    if (chunkIdx < chunks.size && chunks[chunkIdx].isNotEmpty()) {
                        // First byte of CONTINUE record when continuing string characters is new compression flag
                        val contFlag = chunks[chunkIdx][offset++].toInt() and 0xFF
                        isUnicode = (contFlag and 0x01) != 0
                    }
                    continue
                }
                val charWidth = if (isUnicode) 2 else 1
                val takeChars = minOf(remChars, availBytes / charWidth)
                if (takeChars <= 0) {
                    skipBytes(availBytes)
                    continue
                }
                val byteCount = takeChars * charWidth
                // In BIFF8, fHighByte=0 strictly means compressed Unicode (high byte 0x00 = ISO-8859-1)
                val seg = if (isUnicode) {
                    String(chunks[chunkIdx], offset, byteCount, Charsets.UTF_16LE)
                } else {
                    String(chunks[chunkIdx], offset, byteCount, Charsets.ISO_8859_1)
                }
                sb.append(seg)
                offset += byteCount
                remChars -= takeChars
            }

            if (cRun > 0) skipBytes(cRun * 4)
            if (cbExt > 0) skipBytes(cbExt)
            out.add(sb.toString())
        }
        return out
    }

    private fun readXlUnicodeString16(p: ByteArray, offset: Int): Pair<String, Int> {
        if (offset + 3 > p.size) return "" to offset
        val cch = u16(p, offset)
        val flags = p[offset + 2].toInt() and 0xFF
        val isUnicode = (flags and 0x01) != 0
        var pos = offset + 3
        val cRun = if ((flags and 0x08) != 0 && pos + 2 <= p.size) {
            u16(p, pos).also { pos += 2 }
        } else {
            0
        }
        val cbExt = if ((flags and 0x04) != 0 && pos + 4 <= p.size) {
            i32(p, pos).coerceAtLeast(0).also { pos += 4 }
        } else {
            0
        }
        val avail = (p.size - pos).coerceAtLeast(0)
        val byteLen = minOf(cch * (if (isUnicode) 2 else 1), avail)
        val text = if (byteLen <= 0) {
            ""
        } else if (isUnicode) {
            String(p, pos, byteLen - (byteLen % 2), Charsets.UTF_16LE)
        } else {
            String(p, pos, byteLen, Charsets.ISO_8859_1)
        }
        val nextOffset = (pos + byteLen + cRun * 4 + cbExt).coerceAtMost(p.size)
        return text to nextOffset
    }

    private fun readXlUnicodeString8(p: ByteArray, offset: Int): String {
        if (offset + 2 > p.size) return ""
        val cch = p[offset].toInt() and 0xFF
        val flags = p[offset + 1].toInt() and 0xFF
        val isUnicode = (flags and 0x01) != 0
        val pos = offset + 2
        val byteLen = minOf(cch * (if (isUnicode) 2 else 1), (p.size - pos).coerceAtLeast(0))
        if (byteLen <= 0) return ""
        return if (isUnicode) {
            String(p, pos, byteLen - (byteLen % 2), Charsets.UTF_16LE)
        } else {
            String(p, pos, byteLen, Charsets.ISO_8859_1)
        }
    }

    private fun readShortByteString(p: ByteArray, offset: Int, charset: Charset): String {
        if (offset + 1 > p.size) return ""
        val len = p[offset].toInt() and 0xFF
        val pos = offset + 1
        val take = minOf(len, (p.size - pos).coerceAtLeast(0))
        return if (take > 0) String(p, pos, take, charset) else ""
    }

    private fun readByteString16(p: ByteArray, offset: Int, charset: Charset): String {
        if (offset + 2 > p.size) return ""
        val len = u16(p, offset)
        val pos = offset + 2
        val take = minOf(len, (p.size - pos).coerceAtLeast(0))
        return if (take > 0) String(p, pos, take, charset) else ""
    }

    private fun detectCellFormatType(fmtCode: String?): CellFormatType {
        if (fmtCode.isNullOrBlank() || fmtCode.equals("General", true)) return CellFormatType.GENERAL
        val stripped = fmtCode
            .replace(Regex("""\[[^\]]*]"""), "")
            .replace("\\", "")
            .substringBefore(';')
            .trim()
        val lower = stripped.lowercase()
        return when {
            stripped.contains("₫") || lower.contains("vnd") -> CellFormatType.CURRENCY_VND
            stripped.contains("$") -> CellFormatType.CURRENCY_USD
            stripped.contains("€") || lower.contains("eur") -> CellFormatType.CURRENCY_EUR
            stripped.contains("¥") || lower.contains("jpy") -> CellFormatType.CURRENCY_JPY
            lower.contains("hh") && (lower.contains("yy") || lower.contains("dd")) -> CellFormatType.DATETIME_DMY
            (lower.contains("hh") || lower.contains("h:")) && lower.contains("ss") -> CellFormatType.TIME_HMS
            lower.contains("hh") || lower.contains("h:") -> CellFormatType.TIME_HM
            lower.startsWith("yyyy") -> CellFormatType.DATE_YMD
            lower.startsWith("mm/") || lower.startsWith("m/") || lower.startsWith("mm-") || lower.startsWith("mm.") -> CellFormatType.DATE_MDY
            (lower.contains("dd") || lower.contains("yy")) && !lower.contains("#") -> CellFormatType.DATE_DMY
            stripped.contains("%") -> CellFormatType.PERCENT
            stripped.contains("#,##0") -> CellFormatType.NUMBER
            else -> CellFormatType.GENERAL
        }
    }

    private fun isLikelyDateFormat(fmtType: CellFormatType, fmtCode: String?): Boolean {
        if (fmtType in setOf(
                CellFormatType.DATE_DMY,
                CellFormatType.DATE_MDY,
                CellFormatType.DATE_YMD,
                CellFormatType.DATETIME_DMY
            )
        ) return true
        val lower = fmtCode.orEmpty().lowercase()
        return (lower.contains("yy") || lower.contains("dd")) && !lower.contains("#")
    }

    private fun decodeRk(rk: Int): Double {
        val isInt = (rk and 0x02) != 0
        val div100 = (rk and 0x01) != 0
        val raw = if (isInt) {
            (rk shr 2).toDouble()
        } else {
            val bits = (rk and 0xFFFFFFFC.toInt()).toLong() shl 32
            java.lang.Double.longBitsToDouble(bits)
        }
        return if (div100) raw / 100.0 else raw
    }

    private fun decodeBiffError(code: Int): String = when (code) {
        0x00 -> "#NULL!"
        0x07 -> "#DIV/0!"
        0x0F -> "#VALUE!"
        0x17 -> "#REF!"
        0x1D -> "#NAME?"
        0x24 -> "#NUM!"
        0x2A -> "#N/A"
        else -> "#VALUE!"
    }

    private fun resolveFontColorHex(colorIdx: Int, palette: Map<Int, String>): String? {
        if (colorIdx == 0 || colorIdx == 8 || colorIdx == 64 || colorIdx == 0x7FFF) return null
        return palette[colorIdx]
    }

    private fun resolveBgColorHex(colorIdx: Int, palette: Map<Int, String>): String? {
        if (colorIdx == 64 || colorIdx == 65 || colorIdx == 9 || colorIdx == 0x7FFF) return null
        val hex = palette[colorIdx] ?: return null
        return if (hex.equals("#FFFFFF", ignoreCase = true)) null else hex
    }

    private fun resolveCodepage(cp: Int): Charset = when (cp) {
        65001 -> Charsets.UTF_8
        // BIFF8 CODEPAGE 1200 (0x04B0) indicates Unicode workbook; 8-bit/compressed strings are NEVER UTF-16LE
        1200, 1252 -> runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)
        1250 -> runCatching { Charset.forName("windows-1250") }.getOrDefault(Charsets.ISO_8859_1)
        1251 -> runCatching { Charset.forName("windows-1251") }.getOrDefault(Charsets.ISO_8859_1)
        1254 -> runCatching { Charset.forName("windows-1254") }.getOrDefault(Charsets.ISO_8859_1)
        1258 -> runCatching { Charset.forName("windows-1258") }.getOrDefault(Charsets.ISO_8859_1)
        874 -> runCatching { Charset.forName("windows-874") }.getOrDefault(Charsets.ISO_8859_1)
        932 -> runCatching { Charset.forName("Shift_JIS") }.getOrDefault(Charsets.ISO_8859_1)
        936 -> runCatching { Charset.forName("GBK") }.getOrDefault(Charsets.ISO_8859_1)
        949 -> runCatching { Charset.forName("EUC-KR") }.getOrDefault(Charsets.ISO_8859_1)
        950 -> runCatching { Charset.forName("Big5") }.getOrDefault(Charsets.ISO_8859_1)
        else -> Charsets.ISO_8859_1
    }

    private fun isBof(opcode: Int): Boolean =
        opcode == OP_BOF_BIFF5_8 || opcode == OP_BOF_BIFF4 || opcode == OP_BOF_BIFF3

    private fun u16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun i32(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun f64(b: ByteArray, off: Int): Double =
        ByteBuffer.wrap(b, off, 8).order(ByteOrder.LITTLE_ENDIAN).double

    private fun defaultPalette(): MutableMap<Int, String> = hashMapOf(
        0 to "#000000", 1 to "#FFFFFF", 2 to "#FF0000", 3 to "#00FF00",
        4 to "#0000FF", 5 to "#FFFF00", 6 to "#FF00FF", 7 to "#00FFFF",
        8 to "#000000", 9 to "#FFFFFF", 10 to "#FF0000", 11 to "#00FF00",
        12 to "#0000FF", 13 to "#FFFF00", 14 to "#FF00FF", 15 to "#00FFFF",
        16 to "#800000", 17 to "#008000", 18 to "#000080", 19 to "#808000",
        20 to "#800080", 21 to "#008080", 22 to "#C0C0C0", 23 to "#808080",
        24 to "#9999FF", 25 to "#993366", 26 to "#FFFFCC", 27 to "#CCFFFF",
        28 to "#660066", 29 to "#FF8080", 30 to "#0066CC", 31 to "#CCCCFF",
        32 to "#000080", 33 to "#FF00FF", 34 to "#FFFF00", 35 to "#00FFFF",
        36 to "#800080", 37 to "#800000", 38 to "#008080", 39 to "#0000FF",
        40 to "#00CCFF", 41 to "#CCFFFF", 42 to "#CCFFCC", 43 to "#FFFF99",
        44 to "#99CCFF", 45 to "#FF99CC", 46 to "#CC99FF", 47 to "#FFCC99",
        48 to "#3366FF", 49 to "#33CCCC", 50 to "#99CC00", 51 to "#FFCC00",
        52 to "#FF9900", 53 to "#FF6600", 54 to "#666699", 55 to "#969696",
        56 to "#003366", 57 to "#339966", 58 to "#003300", 59 to "#333300",
        60 to "#993300", 61 to "#993366", 62 to "#333399", 63 to "#333333"
    )
}
