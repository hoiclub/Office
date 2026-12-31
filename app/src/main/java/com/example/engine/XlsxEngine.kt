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
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.SAXParserFactory
import kotlin.math.roundToInt
import kotlin.math.roundToLong

object XlsxEngine {

    private data class FontDef(
        val isBold: Boolean = false,
        val isItalic: Boolean = false,
        val isUnderline: Boolean = false,
        val isStrike: Boolean = false,
        val sizePt: Float = 11f,
        val fontName: String? = null,
        val colorHex: String? = null
    )

    private data class CellXfStyle(
        val font: FontDef = FontDef(),
        val bgColorHex: String? = null,
        val borders: CellBorders = CellBorders(),
        val align: TextAlignType? = null,
        val verticalAlign: CellVerticalAlign = CellVerticalAlign.BOTTOM,
        val wrapText: Boolean = false,
        val numberFormatCode: String? = null,
        val formatType: CellFormatType = CellFormatType.GENERAL
    )

    private val defaultThemePalette = listOf(
        "#FFFFFF", // 0 lt1
        "#000000", // 1 dk1
        "#E7E6E6", // 2 lt2
        "#44546A", // 3 dk2
        "#4472C4", // 4 accent1
        "#ED7D31", // 5 accent2
        "#A5A5A5", // 6 accent3
        "#FFC000", // 7 accent4
        "#5B9BD5", // 8 accent5
        "#70AD47"  // 9 accent6
    )

    internal val builtInNumFmts = mapOf(
        0 to "General",
        1 to "0",
        2 to "0.00",
        3 to "#,##0",
        4 to "#,##0.00",
        9 to "0%",
        10 to "0.00%",
        11 to "0.00E+00",
        14 to "dd/mm/yyyy",
        15 to "dd-mmm-yy",
        16 to "dd-mmm",
        17 to "mmm-yy",
        18 to "hh:mm",
        19 to "hh:mm:ss",
        20 to "hh:mm",
        21 to "hh:mm:ss",
        22 to "dd/mm/yyyy hh:mm",
        37 to "#,##0",
        38 to "#,##0",
        39 to "#,##0.00",
        40 to "#,##0.00",
        41 to "#,##0",
        42 to "#,##0",
        43 to "#,##0.00",
        44 to "#,##0.00",
        45 to "mm:ss",
        46 to "hh:mm:ss",
        47 to "mm:ss"
    )

    fun parseXlsx(inputStream: InputStream, fallbackTitle: String): ExcelWorkbookModel {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    entries[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val themePalette = entries["xl/theme/theme1.xml"]?.let { parseThemePalette(it) } ?: defaultThemePalette
        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
        val cellStyles = entries["xl/styles.xml"]?.let { parseStylesXml(it, themePalette) } ?: emptyList()
        val sheetInfos = parseWorkbookSheets(entries)

        val sheets = if (sheetInfos.isEmpty()) {
            val fallbackEntry = entries.entries.firstOrNull {
                it.key.startsWith("xl/worksheets/sheet") && it.key.endsWith(".xml")
            }
            if (fallbackEntry != null) {
                listOf(parseWorksheet("Trang 1", fallbackEntry.key, fallbackEntry.value, entries, sharedStrings, cellStyles))
            } else {
                listOf(ExcelSheet(name = "Trang 1"))
            }
        } else {
            sheetInfos.map { (name, path) ->
                val xml = entries[path]
                if (xml != null) {
                    parseWorksheet(name, path, xml, entries, sharedStrings, cellStyles)
                } else {
                    ExcelSheet(name = name)
                }
            }
        }

        return FormulaEvaluator.evaluateWorkbook(
            ExcelWorkbookModel(
                title = fallbackTitle,
                sheets = sheets
            )
        )
    }

    fun parseCsv(inputStream: InputStream, fallbackTitle: String): ExcelWorkbookModel {
        val content = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val lines = content.split("\n").filter { it.isNotEmpty() }
        val cells = mutableMapOf<Pair<Int, Int>, ExcelCell>()
        var maxCol = 8
        lines.forEachIndexed { rowIdx, rawLine ->
            val cols = parseCsvLine(rawLine.trimEnd('\r'))
            if (cols.size > maxCol) maxCol = cols.size
            cols.forEachIndexed { colIdx, value ->
                if (value.isNotEmpty()) {
                    cells[rowIdx to colIdx] = ExcelCell(
                        row = rowIdx,
                        col = colIdx,
                        rawInput = value,
                        isBold = rowIdx == 0
                    )
                }
            }
        }
        val sheet = FormulaEvaluator.evaluateSheet(
            ExcelSheet(
                name = "Dữ liệu CSV",
                rowCount = maxOf(25, lines.size + 5),
                colCount = maxOf(10, maxCol + 2),
                cells = cells
            )
        )
        return ExcelWorkbookModel(title = fallbackTitle, sheets = listOf(sheet))
    }

    fun exportToCsv(sheet: ExcelSheet): String {
        val maxRow = (sheet.cells.keys.maxOfOrNull { it.first } ?: 0)
        val maxCol = (sheet.cells.keys.maxOfOrNull { it.second } ?: 0)
        return buildString {
            for (r in 0..maxRow) {
                val rowValues = (0..maxCol).map { c ->
                    val v = sheet.getCell(r, c).evaluatedValue
                    if (v.contains(',') || v.contains('"') || v.contains('\n')) {
                        "\"${v.replace("\"", "\"\"")}\""
                    } else {
                        v
                    }
                }
                appendLine(rowValues.joinToString(","))
            }
        }.trimEnd()
    }

    fun writeXlsx(workbook: ExcelWorkbookModel, outputStream: OutputStream) {
        val sharedStringsList = mutableListOf<String>()
        val sharedStringsIndex = mutableMapOf<String, Int>()

        fun internString(s: String): Int {
            return sharedStringsIndex.getOrPut(s) {
                sharedStringsList.add(s)
                sharedStringsList.size - 1
            }
        }

        val styleRegistry = StyleWriterRegistry()
        val sheetsToWrite = workbook.sheets.ifEmpty { listOf(ExcelSheet(name = "Sheet1")) }
        val mediaFiles = mutableListOf<Pair<String, ByteArray>>()
        val drawingsToWrite = mutableListOf<Triple<Int, String, String>>() // (sheetNum1Based, drawingXml, drawingRelsXml)
        var nextMediaIdx = 1

        val sheetXmls = sheetsToWrite.mapIndexed { sIdx, sheet ->
            val sheetNum = sIdx + 1
            val hasImages = sheet.images.isNotEmpty()
            if (hasImages) {
                val drawingRels = mutableListOf<Pair<String, String>>() // (rId, targetRelative)
                val drawingXml = buildDrawingXml(sheet.images) { img ->
                    val ext = detectImageExtension(img.fileName, img.bytes)
                    val mediaPath = "xl/media/image${nextMediaIdx++}.$ext"
                    mediaFiles.add(mediaPath to img.bytes)
                    val rId = "rId${drawingRels.size + 1}"
                    drawingRels.add(rId to "../${mediaPath.removePrefix("xl/")}")
                    rId
                }
                val drawingRelsXml = buildRelationshipsXml(
                    drawingRels.map { (rId, target) ->
                        Triple(rId, "http://schemas.openxmlformats.org/officeDocument/2006/relationships/image", target)
                    }
                )
                drawingsToWrite.add(Triple(sheetNum, drawingXml, drawingRelsXml))
            }
            buildWorksheetXml(sheet, ::internString, styleRegistry, hasDrawing = hasImages)
        }

        ZipOutputStream(outputStream).use { zos ->
            writeZipEntry(zos, "[Content_Types].xml", buildContentTypesXml(sheetsToWrite.size, drawingsToWrite.map { it.first }))
            writeZipEntry(zos, "_rels/.rels", ROOT_RELS_XML)
            writeZipEntry(zos, "xl/workbook.xml", buildWorkbookXml(sheetsToWrite))
            writeZipEntry(zos, "xl/_rels/workbook.xml.rels", buildWorkbookRelsXml(sheetsToWrite.size))
            writeZipEntry(zos, "xl/styles.xml", styleRegistry.buildStylesXml())
            writeZipEntry(zos, "xl/sharedStrings.xml", buildSharedStringsXml(sharedStringsList))
            sheetXmls.forEachIndexed { idx, xml ->
                val sheetNum = idx + 1
                writeZipEntry(zos, "xl/worksheets/sheet$sheetNum.xml", xml)
            }
            drawingsToWrite.forEach { (sheetNum, drawingXml, drawingRelsXml) ->
                val sheetRelsXml = buildRelationshipsXml(
                    listOf(
                        Triple(
                            "rId1",
                            "http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing",
                            "../drawings/drawing$sheetNum.xml"
                        )
                    )
                )
                writeZipEntry(zos, "xl/worksheets/_rels/sheet$sheetNum.xml.rels", sheetRelsXml)
                writeZipEntry(zos, "xl/drawings/drawing$sheetNum.xml", drawingXml)
                writeZipEntry(zos, "xl/drawings/_rels/drawing$sheetNum.xml.rels", drawingRelsXml)
            }
            mediaFiles.forEach { (path, bytes) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    private fun parseWithSax(xmlBytes: ByteArray, handler: DefaultHandler) {
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = false }
        factory.newSAXParser().parse(ByteArrayInputStream(xmlBytes), handler)
    }

    private fun parseThemePalette(xmlBytes: ByteArray): List<String> {
        val palette = MutableList(10) { idx -> defaultThemePalette[idx] }
        val tagToIndex = mapOf(
            "lt1" to 0, "dk1" to 1, "lt2" to 2, "dk2" to 3,
            "accent1" to 4, "accent2" to 5, "accent3" to 6,
            "accent4" to 7, "accent5" to 8, "accent6" to 9
        )
        runCatching {
            parseWithSax(xmlBytes, object : DefaultHandler() {
                var currentIdx: Int? = null
                override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                    val tag = qName.substringAfter(':')
                    tagToIndex[tag]?.let { currentIdx = it }
                    val idx = currentIdx ?: return
                    if (tag == "srgbClr") {
                        val v = getSaxAttr(attributes, "val")
                        if (v.length == 6) palette[idx] = "#${v.uppercase(Locale.US)}"
                    } else if (tag == "sysClr") {
                        val lastClr = getSaxAttr(attributes, "lastClr")
                        if (lastClr.length == 6) palette[idx] = "#${lastClr.uppercase(Locale.US)}"
                    }
                }
                override fun endElement(uri: String?, localName: String?, qName: String) {
                    if (tagToIndex.containsKey(qName.substringAfter(':'))) currentIdx = null
                }
            })
        }
        return palette
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val list = mutableListOf<String>()
        parseWithSax(
            xmlBytes,
            object : DefaultHandler() {
                var inSi = false
                var inPhonetic = false
                var inT = false
                val sb = StringBuilder()

                override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                    when (qName.substringAfter(':')) {
                        "si" -> { inSi = true; sb.clear() }
                        "rPh" -> if (inSi) inPhonetic = true
                        "t" -> if (inSi && !inPhonetic) inT = true
                    }
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (inT) sb.append(ch, start, length)
                }

                override fun endElement(uri: String?, localName: String?, qName: String) {
                    when (qName.substringAfter(':')) {
                        "t" -> inT = false
                        "rPh" -> inPhonetic = false
                        "si" -> { list.add(sb.toString()); inSi = false }
                    }
                }
            }
        )
        return list
    }

    private fun parseStylesXml(xmlBytes: ByteArray, themePalette: List<String>): List<CellXfStyle> {
        val customNumFmts = mutableMapOf<Int, String>()
        val fonts = mutableListOf<FontDef>()
        val fills = mutableListOf<String?>()
        val borders = mutableListOf<CellBorders>()
        val cellXfs = mutableListOf<CellXfStyle>()

        runCatching {
            parseWithSax(xmlBytes, object : DefaultHandler() {
                var inFonts = false
                var inFont = false
                var curFont = FontDef()

                var inFills = false
                var inFill = false
                var curPattern = ""
                var curFillHex: String? = null

                var inBorders = false
                var inBorder = false
                var curBorder = CellBorders()
                var curSide: String? = null

                var inCellXfs = false
                var inXf = false
                var curNumFmtId = 0
                var curFontId = 0
                var curFillId = 0
                var curBorderId = 0
                var curAlign: TextAlignType? = null
                var curVAlign = CellVerticalAlign.BOTTOM
                var curWrap = false

                override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                    val tag = qName.substringAfter(':')
                    when (tag) {
                        "numFmt" -> {
                            val id = getSaxAttr(attributes, "numFmtId").toIntOrNull()
                            val code = getSaxAttr(attributes, "formatCode")
                            if (id != null && code.isNotEmpty()) customNumFmts[id] = code
                        }
                        "fonts" -> inFonts = true
                        "font" -> if (inFonts) {
                            inFont = true
                            curFont = FontDef()
                        }
                        "b" -> if (inFont) {
                            val v = getSaxAttr(attributes, "val")
                            curFont = curFont.copy(isBold = v != "0" && !v.equals("false", true))
                        }
                        "i" -> if (inFont) {
                            val v = getSaxAttr(attributes, "val")
                            curFont = curFont.copy(isItalic = v != "0" && !v.equals("false", true))
                        }
                        "u" -> if (inFont) {
                            val v = getSaxAttr(attributes, "val")
                            curFont = curFont.copy(isUnderline = !v.equals("none", true))
                        }
                        "strike" -> if (inFont) {
                            val v = getSaxAttr(attributes, "val")
                            curFont = curFont.copy(isStrike = v != "0" && !v.equals("false", true))
                        }
                        "sz" -> if (inFont) {
                            getSaxAttr(attributes, "val").toFloatOrNull()?.let {
                                curFont = curFont.copy(sizePt = it.coerceIn(8f, 36f))
                            }
                        }
                        "name" -> if (inFont) {
                            val n = getSaxAttr(attributes, "val")
                            if (n.isNotEmpty()) curFont = curFont.copy(fontName = n)
                        }
                        "color" -> if (inFont) {
                            curFont = curFont.copy(colorHex = resolveXlsxColor(attributes, themePalette))
                        }

                        "fills" -> inFills = true
                        "fill" -> if (inFills) {
                            inFill = true
                            curPattern = ""
                            curFillHex = null
                        }
                        "patternFill" -> if (inFill) {
                            curPattern = getSaxAttr(attributes, "patternType")
                        }
                        "fgColor" -> if (inFill && curPattern.equals("solid", true)) {
                            curFillHex = resolveXlsxColor(attributes, themePalette)
                        }

                        "borders" -> inBorders = true
                        "border" -> if (inBorders) {
                            inBorder = true
                            curBorder = CellBorders()
                            curSide = null
                        }
                        "top", "right", "bottom", "left" -> if (inBorder) {
                            curSide = tag
                            val st = getSaxAttr(attributes, "style")
                            if (st.isNotEmpty()) {
                                val sideObj = CellBorderSide(style = st, colorHex = "#1E293B")
                                curBorder = when (tag) {
                                    "top" -> curBorder.copy(top = sideObj)
                                    "right" -> curBorder.copy(right = sideObj)
                                    "bottom" -> curBorder.copy(bottom = sideObj)
                                    "left" -> curBorder.copy(left = sideObj)
                                    else -> curBorder
                                }
                            }
                        }
                        // Note: <color> inside border side updates that side's color
                        "cellXfs" -> inCellXfs = true
                        "xf" -> if (inCellXfs) {
                            inXf = true
                            curNumFmtId = getSaxAttr(attributes, "numFmtId").toIntOrNull() ?: 0
                            curFontId = getSaxAttr(attributes, "fontId").toIntOrNull() ?: 0
                            curFillId = getSaxAttr(attributes, "fillId").toIntOrNull() ?: 0
                            curBorderId = getSaxAttr(attributes, "borderId").toIntOrNull() ?: 0
                            curAlign = null
                            curVAlign = CellVerticalAlign.BOTTOM
                            curWrap = false
                        }
                        "alignment" -> if (inXf) {
                            curAlign = when (getSaxAttr(attributes, "horizontal").lowercase(Locale.US)) {
                                "center", "centercontinuous" -> TextAlignType.CENTER
                                "right" -> TextAlignType.RIGHT
                                "left" -> TextAlignType.LEFT
                                "justify" -> TextAlignType.JUSTIFY
                                else -> null
                            }
                            curVAlign = when (getSaxAttr(attributes, "vertical").lowercase(Locale.US)) {
                                "top" -> CellVerticalAlign.TOP
                                "center" -> CellVerticalAlign.CENTER
                                else -> CellVerticalAlign.BOTTOM
                            }
                            val wrap = getSaxAttr(attributes, "wrapText")
                            curWrap = wrap == "1" || wrap.equals("true", true)
                        }
                    }

                    if (tag == "color" && inBorder && curSide != null) {
                        val hex = resolveXlsxColor(attributes, themePalette)
                        if (hex != null) {
                            curBorder = when (curSide) {
                                "top" -> curBorder.copy(top = curBorder.top.copy(colorHex = hex))
                                "right" -> curBorder.copy(right = curBorder.right.copy(colorHex = hex))
                                "bottom" -> curBorder.copy(bottom = curBorder.bottom.copy(colorHex = hex))
                                "left" -> curBorder.copy(left = curBorder.left.copy(colorHex = hex))
                                else -> curBorder
                            }
                        }
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String) {
                    when (qName.substringAfter(':')) {
                        "font" -> if (inFont) { fonts.add(curFont); inFont = false }
                        "fonts" -> inFonts = false
                        "fill" -> if (inFill) {
                            fills.add(if (curPattern.equals("solid", true)) curFillHex else null)
                            inFill = false
                        }
                        "fills" -> inFills = false
                        "top", "right", "bottom", "left" -> if (inBorder) curSide = null
                        "border" -> if (inBorder) { borders.add(curBorder); inBorder = false }
                        "borders" -> inBorders = false
                        "xf" -> if (inXf) {
                            val fmtCode = customNumFmts[curNumFmtId] ?: builtInNumFmts[curNumFmtId]
                            val strippedFmt = fmtCode
                                ?.replace(Regex("""\[[^\]]*]"""), "")
                                ?.replace("\\", "")
                                ?.substringBefore(';')
                                ?.trim()
                                .orEmpty()
                            val lowerFmt = strippedFmt.lowercase(Locale.US)
                            val fmtType = when {
                                fmtCode == null || fmtCode.equals("General", true) -> CellFormatType.GENERAL
                                strippedFmt.contains("₫") || lowerFmt.contains("vnd") -> CellFormatType.CURRENCY_VND
                                strippedFmt.contains("$") -> CellFormatType.CURRENCY_USD
                                strippedFmt.contains("€") || lowerFmt.contains("eur") -> CellFormatType.CURRENCY_EUR
                                strippedFmt.contains("¥") || lowerFmt.contains("jpy") -> CellFormatType.CURRENCY_JPY
                                lowerFmt.contains("hh") && (lowerFmt.contains("yy") || lowerFmt.contains("dd")) -> CellFormatType.DATETIME_DMY
                                (lowerFmt.contains("hh") || lowerFmt.contains("h:")) && lowerFmt.contains("ss") -> CellFormatType.TIME_HMS
                                lowerFmt.contains("hh") || lowerFmt.contains("h:") -> CellFormatType.TIME_HM
                                lowerFmt.startsWith("yyyy") -> CellFormatType.DATE_YMD
                                lowerFmt.startsWith("mm/") || lowerFmt.startsWith("m/") || lowerFmt.startsWith("mm-") || lowerFmt.startsWith("mm.") -> CellFormatType.DATE_MDY
                                (lowerFmt.contains("dd") || lowerFmt.contains("yy")) && !lowerFmt.contains("#") -> CellFormatType.DATE_DMY
                                strippedFmt.contains("%") -> CellFormatType.PERCENT
                                else -> CellFormatType.GENERAL
                            }
                            cellXfs.add(
                                CellXfStyle(
                                    font = fonts.getOrElse(curFontId) { FontDef() },
                                    bgColorHex = fills.getOrNull(curFillId),
                                    borders = borders.getOrElse(curBorderId) { CellBorders() },
                                    align = curAlign,
                                    verticalAlign = curVAlign,
                                    wrapText = curWrap,
                                    numberFormatCode = fmtCode,
                                    formatType = fmtType
                                )
                            )
                            inXf = false
                        }
                        "cellXfs" -> inCellXfs = false
                    }
                }
            })
        }
        return cellXfs
    }

    private fun resolveXlsxColor(attributes: Attributes, themePalette: List<String>): String? {
        val rgb = getSaxAttr(attributes, "rgb")
        if (rgb.isNotEmpty()) {
            val cleaned = rgb.uppercase(Locale.US)
            return when (cleaned.length) {
                6 -> "#$cleaned"
                8 -> if (cleaned == "00000000") null else "#${cleaned.substring(2)}"
                else -> null
            }
        }
        val themeIdx = getSaxAttr(attributes, "theme").toIntOrNull()
        if (themeIdx != null && themeIdx in themePalette.indices) {
            val baseHex = themePalette[themeIdx]
            val tint = getSaxAttr(attributes, "tint").toDoubleOrNull() ?: 0.0
            return if (tint != 0.0) applyTint(baseHex, tint) else baseHex
        }
        val indexed = getSaxAttr(attributes, "indexed").toIntOrNull()
        if (indexed != null) {
            return when (indexed) {
                0, 8 -> "#000000"
                1, 9 -> "#FFFFFF"
                2, 10 -> "#FF0000"
                3, 11 -> "#00FF00"
                4, 12 -> "#0000FF"
                5, 13 -> "#FFFF00"
                6, 14 -> "#FF00FF"
                7, 15 -> "#00FFFF"
                64 -> null // System foreground
                else -> null
            }
        }
        return null
    }

    private fun applyTint(hex: String, tint: Double): String {
        val clean = hex.removePrefix("#")
        if (clean.length != 6) return hex
        val r = clean.substring(0, 2).toInt(16)
        val g = clean.substring(2, 4).toInt(16)
        val b = clean.substring(4, 6).toInt(16)
        fun tintCh(c: Int): Int {
            val res = if (tint < 0) c * (1.0 + tint) else c + (255.0 - c) * tint
            return res.roundToInt().coerceIn(0, 255)
        }
        return "#%02X%02X%02X".format(tintCh(r), tintCh(g), tintCh(b))
    }

    private fun parseWorkbookSheets(entries: Map<String, ByteArray>): List<Pair<String, String>> {
        val wbXml = entries["xl/workbook.xml"] ?: return emptyList()
        val relsMap = mutableMapOf<String, String>()
        entries["xl/_rels/workbook.xml.rels"]?.let { relsBytes ->
            parseWithSax(
                relsBytes,
                object : DefaultHandler() {
                    override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                        if (qName.substringAfter(':') == "Relationship") {
                            val id = getSaxAttr(attributes, "Id")
                            val target = getSaxAttr(attributes, "Target").trimStart('/')
                            val normalized = if (target.startsWith("xl/")) target else "xl/$target"
                            if (id.isNotEmpty()) relsMap[id] = normalized
                        }
                    }
                }
            )
        }

        val sheets = mutableListOf<Pair<String, String>>()
        var sheetIdx = 1
        parseWithSax(
            wbXml,
            object : DefaultHandler() {
                override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                    if (qName.substringAfter(':') == "sheet") {
                        val name = getSaxAttr(attributes, "name").ifEmpty { "Trang $sheetIdx" }
                        val rId = getSaxAttr(attributes, "id")
                        val path = relsMap[rId] ?: "xl/worksheets/sheet$sheetIdx.xml"
                        sheets.add(name to path)
                        sheetIdx++
                    }
                }
            }
        )
        return sheets
    }

    private fun parseWorksheet(
        sheetName: String,
        sheetPath: String,
        xmlBytes: ByteArray,
        entries: Map<String, ByteArray>,
        sharedStrings: List<String>,
        cellStyles: List<CellXfStyle>
    ): ExcelSheet {
        val cells = mutableMapOf<Pair<Int, Int>, ExcelCell>()
        val colWidths = mutableMapOf<Int, Int>()
        val rowHeights = mutableMapOf<Int, Float>()
        val mergedRanges = mutableListOf<MergedCellRange>()
        val drawingRelIds = mutableListOf<String>()
        var showGridLines = true
        var defaultColWidthDp = 90f
        var defaultRowHeightDp = 26f
        var maxRow = 29
        var maxCol = 11

        parseWithSax(
            xmlBytes,
            object : DefaultHandler() {
                var currentRef = ""
                var currentType = ""
                var currentStyle = 0
                var inCell = false
                var inV = false
                var inF = false
                var inIsT = false
                val valueBuf = StringBuilder()
                val formulaBuf = StringBuilder()

                override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                    when (qName.substringAfter(':')) {
                        "sheetView" -> {
                            val gl = getSaxAttr(attributes, "showGridLines")
                            if (gl == "0" || gl.equals("false", true)) showGridLines = false
                        }
                        "sheetFormatPr" -> {
                            getSaxAttr(attributes, "defaultColWidth").toFloatOrNull()?.let { w ->
                                if (w > 0f) defaultColWidthDp = (w * 8.4f + 14f).coerceIn(38f, 460f)
                            }
                            getSaxAttr(attributes, "defaultRowHeight").toFloatOrNull()?.let { h ->
                                if (h > 0f) defaultRowHeightDp = (h * 1.45f).coerceIn(21f, 200f)
                            }
                        }
                        "col" -> {
                            val minC = (getSaxAttr(attributes, "min").toIntOrNull() ?: 1) - 1
                            val maxC = (getSaxAttr(attributes, "max").toIntOrNull() ?: (minC + 1)) - 1
                            val widthChars = getSaxAttr(attributes, "width").toFloatOrNull()
                            if (widthChars != null && widthChars > 0f && minC >= 0) {
                                val dpWidth = (widthChars * 8.4f + 14f).roundToInt().coerceIn(32, 480)
                                for (c in minC..maxC.coerceAtMost(minC + 50)) {
                                    colWidths[c] = dpWidth
                                    if (c + 1 > maxCol) maxCol = c + 1
                                }
                            }
                        }
                        "row" -> {
                            val r = (getSaxAttr(attributes, "r").toIntOrNull() ?: 0) - 1
                            val ht = getSaxAttr(attributes, "ht").toFloatOrNull()
                            if (r >= 0 && ht != null && ht > 0f) {
                                rowHeights[r] = (ht * 1.45f).coerceIn(21f, 280f)
                            }
                        }
                        "mergeCell" -> {
                            val ref = getSaxAttr(attributes, "ref")
                            val parts = ref.split(":")
                            if (parts.size == 2) {
                                val start = FormulaEvaluator.parseCellAddress(parts[0])
                                val end = FormulaEvaluator.parseCellAddress(parts[1])
                                if (start != null && end != null) {
                                    val r1 = minOf(start.first, end.first)
                                    val c1 = minOf(start.second, end.second)
                                    val r2 = maxOf(start.first, end.first)
                                    val c2 = maxOf(start.second, end.second)
                                    mergedRanges.add(MergedCellRange(r1, c1, r2, c2))
                                    if (r2 + 4 > maxRow) maxRow = r2 + 4
                                    if (c2 + 2 > maxCol) maxCol = c2 + 2
                                }
                            }
                        }
                        "drawing" -> {
                            val relId = getSaxAttr(attributes, "id")
                            if (relId.isNotEmpty()) drawingRelIds.add(relId)
                        }
                        "c" -> {
                            inCell = true
                            currentRef = getSaxAttr(attributes, "r")
                            currentType = getSaxAttr(attributes, "t")
                            currentStyle = getSaxAttr(attributes, "s").toIntOrNull() ?: 0
                            valueBuf.clear()
                            formulaBuf.clear()
                        }
                        "v" -> if (inCell) inV = true
                        "f" -> if (inCell) inF = true
                        "t" -> if (inCell) inIsT = true
                    }
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (inV || inIsT) valueBuf.append(ch, start, length)
                    if (inF) formulaBuf.append(ch, start, length)
                }

                override fun endElement(uri: String?, localName: String?, qName: String) {
                    when (qName.substringAfter(':')) {
                        "v" -> inV = false
                        "f" -> inF = false
                        "t" -> inIsT = false
                        "c" -> {
                            if (inCell && currentRef.isNotEmpty()) {
                                val addr = FormulaEvaluator.parseCellAddress(currentRef)
                                if (addr != null) {
                                    if (addr.first + 5 > maxRow) maxRow = addr.first + 5
                                    if (addr.second + 2 > maxCol) maxCol = addr.second + 2
                                    val formula = formulaBuf.toString().trim()
                                    val rawVal = valueBuf.toString()
                                    val resolvedValue = when {
                                        currentType == "s" -> {
                                            val idx = rawVal.toIntOrNull()
                                            if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else rawVal
                                        }
                                        currentType == "b" -> if (rawVal == "1") "TRUE" else "FALSE"
                                        else -> rawVal
                                    }
                                    val resolvedInput = if (formula.isNotEmpty()) "=$formula" else resolvedValue
                                    val cachedFormulaVal = if (formula.isNotEmpty() && resolvedValue.isNotEmpty()) resolvedValue else null
                                    val xf = cellStyles.getOrNull(currentStyle)
                                    val hasVisualStyle = xf != null && (
                                        xf.bgColorHex != null || xf.borders.hasAnyBorder || xf.font.isBold ||
                                            xf.font.isItalic || xf.font.colorHex != null
                                        )
                                    if (resolvedInput.isNotEmpty() || hasVisualStyle) {
                                        val isNum = resolvedInput.toDoubleOrNull() != null
                                        val defaultAlign = if (isNum || resolvedInput.startsWith("=")) TextAlignType.RIGHT else TextAlignType.LEFT
                                        cells[addr] = ExcelCell(
                                            row = addr.first,
                                            col = addr.second,
                                            rawInput = resolvedInput,
                                            isBold = xf?.font?.isBold ?: false,
                                            align = xf?.align ?: defaultAlign,
                                            formatType = xf?.formatType ?: CellFormatType.GENERAL,
                                            isItalic = xf?.font?.isItalic ?: false,
                                            isUnderline = xf?.font?.isUnderline ?: false,
                                            isStrikethrough = xf?.font?.isStrike ?: false,
                                            fontSizePt = xf?.font?.sizePt ?: 11f,
                                            fontFamily = xf?.font?.fontName,
                                            textColorHex = xf?.font?.colorHex,
                                            backgroundColorHex = xf?.bgColorHex,
                                            verticalAlign = xf?.verticalAlign ?: CellVerticalAlign.BOTTOM,
                                            wrapText = xf?.wrapText ?: false,
                                            borders = xf?.borders ?: CellBorders(),
                                            numberFormatCode = xf?.numberFormatCode,
                                            cachedFormulaValue = cachedFormulaVal
                                        )
                                    }
                                }
                            }
                            inCell = false
                        }
                    }
                }
            }
        )

        val images = parseSheetImages(sheetPath, drawingRelIds, entries)
        images.forEach { img ->
            val bottomRow = img.toRow ?: img.fromRow
            val rightCol = img.toCol ?: img.fromCol
            if (bottomRow + 3 > maxRow) maxRow = bottomRow + 3
            if (rightCol + 2 > maxCol) maxCol = rightCol + 2
        }

        return ExcelSheet(
            name = sheetName,
            rowCount = maxRow + 1,
            colCount = maxCol + 1,
            cells = cells,
            columnWidthsDp = colWidths,
            rowHeightsDp = rowHeights,
            mergedRanges = mergedRanges,
            showGridLines = showGridLines,
            defaultColWidthDp = defaultColWidthDp,
            defaultRowHeightDp = defaultRowHeightDp,
            images = images
        )
    }

    private fun parseRelationshipsMap(relsBytes: ByteArray, basePartPath: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        runCatching {
            parseWithSax(
                relsBytes,
                object : DefaultHandler() {
                    override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                        if (qName.substringAfter(':') == "Relationship") {
                            val id = getSaxAttr(attributes, "Id")
                            val target = getSaxAttr(attributes, "Target")
                            val mode = getSaxAttr(attributes, "TargetMode")
                            if (id.isNotEmpty() && target.isNotEmpty() && !mode.equals("External", true)) {
                                map[id] = resolveZipRelTarget(basePartPath, target)
                            }
                        }
                    }
                }
            )
        }
        return map
    }

    private fun relsPathForPart(partPath: String): String {
        val dir = partPath.substringBeforeLast('/', "")
        val file = partPath.substringAfterLast('/')
        return if (dir.isEmpty()) "_rels/$file.rels" else "$dir/_rels/$file.rels"
    }

    private fun resolveZipRelTarget(basePartPath: String, target: String): String {
        if (target.startsWith("/")) return target.trimStart('/')
        val baseDir = basePartPath.substringBeforeLast('/', "")
        val segments = ArrayList<String>()
        if (baseDir.isNotEmpty()) {
            baseDir.split('/').filter { it.isNotEmpty() }.forEach { segments.add(it) }
        }
        for (part in target.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
                else -> segments.add(part)
            }
        }
        return segments.joinToString("/")
    }

    private fun parseSheetImages(
        sheetPath: String,
        drawingRelIds: List<String>,
        entries: Map<String, ByteArray>
    ): List<ExcelImage> {
        if (drawingRelIds.isEmpty()) return emptyList()
        val sheetRelsBytes = entries[relsPathForPart(sheetPath)] ?: return emptyList()
        val sheetRels = parseRelationshipsMap(sheetRelsBytes, sheetPath)
        val result = mutableListOf<ExcelImage>()
        for (relId in drawingRelIds) {
            val drawingPath = sheetRels[relId] ?: continue
            val drawingBytes = entries[drawingPath] ?: continue
            result.addAll(parseDrawingXmlImages(drawingPath, drawingBytes, entries))
        }
        return result
    }

    private fun parseDrawingXmlImages(
        drawingPath: String,
        drawingBytes: ByteArray,
        entries: Map<String, ByteArray>
    ): List<ExcelImage> {
        val drawingRels = entries[relsPathForPart(drawingPath)]
            ?.let { parseRelationshipsMap(it, drawingPath) }
            ?: return emptyList()

        val images = mutableListOf<ExcelImage>()
        runCatching {
            parseWithSax(
                drawingBytes,
                object : DefaultHandler() {
                    var fallbackDepth = 0
                    var inAnchor = false
                    var isTwoCell = false
                    var inFrom = false
                    var inTo = false
                    var currentLeafTag = ""
                    val leafText = StringBuilder()

                    var fromCol = 0
                    var fromRow = 0
                    var fromColOffEmu = 0L
                    var fromRowOffEmu = 0L
                    var toCol = 0
                    var toRow = 0
                    var toColOffEmu = 0L
                    var toRowOffEmu = 0L
                    var extCxEmu = 0L
                    var extCyEmu = 0L
                    var embedRelId = ""
                    var picName = ""

                    override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                        val tag = qName.substringAfter(':')
                        if (tag == "Fallback") {
                            fallbackDepth++
                            return
                        }
                        if (fallbackDepth > 0) return

                        when (tag) {
                            "twoCellAnchor", "oneCellAnchor", "absoluteAnchor" -> {
                                inAnchor = true
                                isTwoCell = tag == "twoCellAnchor"
                                inFrom = false
                                inTo = false
                                fromCol = 0; fromRow = 0; fromColOffEmu = 0L; fromRowOffEmu = 0L
                                toCol = 0; toRow = 0; toColOffEmu = 0L; toRowOffEmu = 0L
                                extCxEmu = 0L; extCyEmu = 0L
                                embedRelId = ""; picName = ""
                            }
                            "from" -> if (inAnchor) inFrom = true
                            "to" -> if (inAnchor) inTo = true
                            "col", "colOff", "row", "rowOff" -> if (inAnchor && (inFrom || inTo)) {
                                currentLeafTag = tag
                                leafText.clear()
                            }
                            "ext" -> if (inAnchor) {
                                val cx = getSaxAttr(attributes, "cx").toLongOrNull()
                                val cy = getSaxAttr(attributes, "cy").toLongOrNull()
                                if (cx != null && cx > 0L && extCxEmu == 0L) extCxEmu = cx
                                if (cy != null && cy > 0L && extCyEmu == 0L) extCyEmu = cy
                            }
                            "cNvPr" -> if (inAnchor && picName.isEmpty()) {
                                picName = getSaxAttr(attributes, "name")
                            }
                            "blip" -> if (inAnchor && embedRelId.isEmpty()) {
                                embedRelId = getSaxAttr(attributes, "embed")
                            }
                        }
                    }

                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        if (fallbackDepth == 0 && currentLeafTag.isNotEmpty()) {
                            leafText.append(ch, start, length)
                        }
                    }

                    override fun endElement(uri: String?, localName: String?, qName: String) {
                        val tag = qName.substringAfter(':')
                        if (tag == "Fallback") {
                            fallbackDepth = (fallbackDepth - 1).coerceAtLeast(0)
                            return
                        }
                        if (fallbackDepth > 0) return

                        when (tag) {
                            "col", "colOff", "row", "rowOff" -> {
                                if (currentLeafTag == tag) {
                                    val v = leafText.toString().trim().toLongOrNull() ?: 0L
                                    if (inFrom) {
                                        when (tag) {
                                            "col" -> fromCol = v.toInt().coerceAtLeast(0)
                                            "row" -> fromRow = v.toInt().coerceAtLeast(0)
                                            "colOff" -> fromColOffEmu = v.coerceAtLeast(0L)
                                            "rowOff" -> fromRowOffEmu = v.coerceAtLeast(0L)
                                        }
                                    } else if (inTo) {
                                        when (tag) {
                                            "col" -> toCol = v.toInt().coerceAtLeast(0)
                                            "row" -> toRow = v.toInt().coerceAtLeast(0)
                                            "colOff" -> toColOffEmu = v.coerceAtLeast(0L)
                                            "rowOff" -> toRowOffEmu = v.coerceAtLeast(0L)
                                        }
                                    }
                                    currentLeafTag = ""
                                }
                            }
                            "from" -> inFrom = false
                            "to" -> inTo = false
                            "twoCellAnchor", "oneCellAnchor", "absoluteAnchor" -> {
                                if (inAnchor && embedRelId.isNotEmpty()) {
                                    val mediaPath = drawingRels[embedRelId]
                                    val mediaBytes = mediaPath?.let { entries[it] }
                                    if (mediaBytes != null && mediaBytes.isNotEmpty()) {
                                        val fileName = mediaPath.substringAfterLast('/')
                                            .ifBlank { picName.ifBlank { "image.png" } }
                                        val wDp = if (extCxEmu > 0L) (extCxEmu / 9525f).coerceIn(16f, 1800f) else null
                                        val hDp = if (extCyEmu > 0L) (extCyEmu / 9525f).coerceIn(16f, 1800f) else null
                                        images.add(
                                            ExcelImage(
                                                fileName = fileName,
                                                bytes = mediaBytes,
                                                fromRow = fromRow,
                                                fromCol = fromCol,
                                                fromColOffDp = (fromColOffEmu / 9525f).coerceAtLeast(0f),
                                                fromRowOffDp = (fromRowOffEmu / 9525f).coerceAtLeast(0f),
                                                toRow = if (isTwoCell) toRow.coerceAtLeast(fromRow) else null,
                                                toCol = if (isTwoCell) toCol.coerceAtLeast(fromCol) else null,
                                                toColOffDp = (toColOffEmu / 9525f).coerceAtLeast(0f),
                                                toRowOffDp = (toRowOffEmu / 9525f).coerceAtLeast(0f),
                                                widthDp = wDp,
                                                heightDp = hDp
                                            )
                                        )
                                    }
                                }
                                inAnchor = false
                            }
                        }
                    }
                }
            )
        }
        return images
    }

    private class StyleWriterRegistry {
        private val customNumFmtList = mutableListOf<Pair<Int, String>>()
        private val customNumFmtMap = mutableMapOf<String, Int>()
        private var nextCustomFmtId = 164

        private val fontList = mutableListOf(FontDef())
        private val fontMap = mutableMapOf(FontDef() to 0)

        private val fillList = mutableListOf<String?>(null, "#GRAY125")
        private val fillMap = mutableMapOf<String?, Int>(null to 0)

        private val borderList = mutableListOf(CellBorders())
        private val borderMap = mutableMapOf(CellBorders() to 0)

        private data class XfKey(
            val numFmtId: Int,
            val fontId: Int,
            val fillId: Int,
            val borderId: Int,
            val align: TextAlignType,
            val vAlign: CellVerticalAlign,
            val wrapText: Boolean
        )

        private val xfList = mutableListOf(XfKey(0, 0, 0, 0, TextAlignType.LEFT, CellVerticalAlign.BOTTOM, false))
        private val xfMap = mutableMapOf(xfList[0] to 0)

        fun styleIndexFor(cell: ExcelCell): Int {
            val effectiveFmtCode = cell.numberFormatCode?.takeIf { it.isNotBlank() }
                ?: if (cell.formatType != CellFormatType.GENERAL) {
                    cell.formatType.xlsxFormatCode
                } else {
                    null
                }
            val numFmtId = if (effectiveFmtCode.isNullOrBlank() || effectiveFmtCode.equals("General", true)) {
                0
            } else {
                customNumFmtMap.getOrPut(effectiveFmtCode) {
                    val id = nextCustomFmtId++
                    customNumFmtList.add(id to effectiveFmtCode)
                    id
                }
            }
            val font = FontDef(
                isBold = cell.isBold,
                isItalic = cell.isItalic,
                isUnderline = cell.isUnderline,
                isStrike = cell.isStrikethrough,
                sizePt = cell.fontSizePt,
                fontName = cell.fontFamily,
                colorHex = cell.textColorHex
            )
            val fontId = fontMap.getOrPut(font) {
                fontList.add(font)
                fontList.size - 1
            }
            val fillHex = cell.backgroundColorHex
            val fillId = if (fillHex == null) 0 else fillMap.getOrPut(fillHex) {
                fillList.add(fillHex)
                fillList.size - 1
            }
            val borderId = borderMap.getOrPut(cell.borders) {
                borderList.add(cell.borders)
                borderList.size - 1
            }
            val key = XfKey(numFmtId, fontId, fillId, borderId, cell.align, cell.verticalAlign, cell.wrapText)
            return xfMap.getOrPut(key) {
                xfList.add(key)
                xfList.size - 1
            }
        }

        fun buildStylesXml(): String = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
            if (customNumFmtList.isNotEmpty()) {
                append("""<numFmts count="${customNumFmtList.size}">""")
                customNumFmtList.forEach { (id, code) ->
                    append("""<numFmt numFmtId="$id" formatCode="${DocxEngine.escapeXml(code)}"/>""")
                }
                append("</numFmts>")
            }
            append("""<fonts count="${fontList.size}">""")
            fontList.forEach { f ->
                append("<font>")
                if (f.isBold) append("<b/>")
                if (f.isItalic) append("<i/>")
                if (f.isUnderline) append("<u/>")
                if (f.isStrike) append("<strike/>")
                append("""<sz val="${f.sizePt.roundToInt()}"/>""")
                f.colorHex?.removePrefix("#")?.let { hex ->
                    append("""<color rgb="FF$hex"/>""")
                }
                append("""<name val="${DocxEngine.escapeXml(f.fontName ?: "Calibri")}"/>""")
                append("</font>")
            }
            append("</fonts>")

            append("""<fills count="${fillList.size}">""")
            fillList.forEachIndexed { idx, hex ->
                when {
                    idx == 0 -> append("""<fill><patternFill patternType="none"/></fill>""")
                    hex == "#GRAY125" -> append("""<fill><patternFill patternType="gray125"/></fill>""")
                    hex != null -> {
                        val rgb = hex.removePrefix("#")
                        append("""<fill><patternFill patternType="solid"><fgColor rgb="FF$rgb"/><bgColor indexed="64"/></patternFill></fill>""")
                    }
                    else -> append("""<fill><patternFill patternType="none"/></fill>""")
                }
            }
            append("</fills>")

            append("""<borders count="${borderList.size}">""")
            borderList.forEach { b ->
                append("<border>")
                appendSide("left", b.left)
                appendSide("right", b.right)
                appendSide("top", b.top)
                appendSide("bottom", b.bottom)
                append("<diagonal/></border>")
            }
            append("</borders>")

            append("""<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""")
            append("""<cellXfs count="${xfList.size}">""")
            xfList.forEach { xf ->
                val h = when (xf.align) {
                    TextAlignType.CENTER -> "center"
                    TextAlignType.RIGHT -> "right"
                    TextAlignType.JUSTIFY -> "justify"
                    TextAlignType.LEFT -> "left"
                }
                val v = when (xf.vAlign) {
                    CellVerticalAlign.TOP -> "top"
                    CellVerticalAlign.CENTER -> "center"
                    CellVerticalAlign.BOTTOM -> "bottom"
                }
                val wrapAttr = if (xf.wrapText) """ wrapText="1"""" else ""
                val applyNumFmt = if (xf.numFmtId != 0) """ applyNumberFormat="1"""" else ""
                append("""<xf numFmtId="${xf.numFmtId}" fontId="${xf.fontId}" fillId="${xf.fillId}" borderId="${xf.borderId}" xfId="0"$applyNumFmt applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1">""")
                append("""<alignment horizontal="$h" vertical="$v"$wrapAttr/>""")
                append("</xf>")
            }
            append("</cellXfs></styleSheet>")
        }

        private fun StringBuilder.appendSide(tag: String, side: CellBorderSide) {
            if (!side.isVisible) {
                append("<$tag/>")
            } else {
                val col = side.colorHex?.removePrefix("#") ?: "1E293B"
                append("""<$tag style="${DocxEngine.escapeXml(side.style)}"><color rgb="FF$col"/></$tag>""")
            }
        }
    }

    private fun buildWorksheetXml(
        sheet: ExcelSheet,
        internString: (String) -> Int,
        styleRegistry: StyleWriterRegistry,
        hasDrawing: Boolean = false
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        val gl = if (sheet.showGridLines) "1" else "0"
        sb.append("""<sheetViews><sheetView tabSelected="1" workbookViewId="0" showGridLines="$gl"/></sheetViews>""")
        if (sheet.columnWidthsDp.isNotEmpty()) {
            sb.append("<cols>")
            sheet.columnWidthsDp.toSortedMap().forEach { (colIdx, dpWidth) ->
                val widthChars = ((dpWidth - 14f) / 8.4f).coerceIn(4f, 65f)
                sb.append("""<col min="${colIdx + 1}" max="${colIdx + 1}" width="$widthChars" customWidth="1"/>""")
            }
            sb.append("</cols>")
        }
        sb.append("<sheetData>")

        val rowsMap = sheet.cells.values
            .filter {
                it.rawInput.isNotEmpty() || it.backgroundColorHex != null || it.borders.hasAnyBorder ||
                    it.formatType != CellFormatType.GENERAL || it.numberFormatCode != null
            }
            .groupBy { it.row }
            .toSortedMap()
        val allRowIndices = (rowsMap.keys + sheet.rowHeightsDp.keys).toSortedSet()

        for (rowIdx in allRowIndices) {
            val rowCells = rowsMap[rowIdx].orEmpty()
            val htAttr = sheet.rowHeightsDp[rowIdx]?.let { dpH ->
                val pt = (dpH / 1.45f).coerceIn(14f, 220f)
                """ ht="$pt" customHeight="1""""
            }.orEmpty()
            sb.append("""<row r="${rowIdx + 1}"$htAttr>""")
            rowCells.sortedBy { it.col }.forEach { cell ->
                val ref = FormulaEvaluator.formatAddress(cell.row, cell.col)
                val styleIdx = styleRegistry.styleIndexFor(cell)
                val styleAttr = if (styleIdx > 0) """ s="$styleIdx"""" else ""
                val raw = cell.rawInput.trim()
                if (raw.startsWith("=")) {
                    val formula = raw.substring(1)
                    val numericCached = cell.evaluatedValue
                        .replace("₫", "")
                        .replace("$", "")
                        .replace("€", "")
                        .replace("¥", "")
                        .replace("%", "")
                        .replace(",", "")
                        .trim()
                        .toDoubleOrNull()
                    if (numericCached != null) {
                        sb.append("""<c r="$ref"$styleAttr><f>${DocxEngine.escapeXml(formula)}</f><v>$numericCached</v></c>""")
                    } else {
                        sb.append("""<c r="$ref" t="str"$styleAttr><f>${DocxEngine.escapeXml(formula)}</f><v>${DocxEngine.escapeXml(cell.evaluatedValue)}</v></c>""")
                    }
                } else if (raw.isEmpty()) {
                    sb.append("""<c r="$ref"$styleAttr/>""")
                } else {
                    val num = raw.toDoubleOrNull()
                    if (num != null) {
                        sb.append("""<c r="$ref"$styleAttr><v>$num</v></c>""")
                    } else {
                        val sIdx = internString(raw)
                        sb.append("""<c r="$ref" t="s"$styleAttr><v>$sIdx</v></c>""")
                    }
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData>")

        if (sheet.mergedRanges.isNotEmpty()) {
            sb.append("""<mergeCells count="${sheet.mergedRanges.size}">""")
            sheet.mergedRanges.forEach { m ->
                val r1 = FormulaEvaluator.formatAddress(m.startRow, m.startCol)
                val r2 = FormulaEvaluator.formatAddress(m.endRow, m.endCol)
                sb.append("""<mergeCell ref="$r1:$r2"/>""")
            }
            sb.append("</mergeCells>")
        }
        if (hasDrawing) {
            sb.append("""<drawing r:id="rId1"/>""")
        }
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildDrawingXml(
        images: List<ExcelImage>,
        registerMedia: (ExcelImage) -> String
    ): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        images.forEachIndexed { idx, img ->
            val rId = registerMedia(img)
            val fromColOff = (img.fromColOffDp * 9525f).roundToLong().coerceAtLeast(0L)
            val fromRowOff = (img.fromRowOffDp * 9525f).roundToLong().coerceAtLeast(0L)
            val useTwoCell = img.toRow != null && img.toCol != null
            if (useTwoCell) {
                val toColOff = (img.toColOffDp * 9525f).roundToLong().coerceAtLeast(0L)
                val toRowOff = (img.toRowOffDp * 9525f).roundToLong().coerceAtLeast(0L)
                append("""<xdr:twoCellAnchor editAs="oneCell">""")
                append("""<xdr:from><xdr:col>${img.fromCol}</xdr:col><xdr:colOff>$fromColOff</xdr:colOff><xdr:row>${img.fromRow}</xdr:row><xdr:rowOff>$fromRowOff</xdr:rowOff></xdr:from>""")
                append("""<xdr:to><xdr:col>${img.toCol}</xdr:col><xdr:colOff>$toColOff</xdr:colOff><xdr:row>${img.toRow}</xdr:row><xdr:rowOff>$toRowOff</xdr:rowOff></xdr:to>""")
            } else {
                val cx = ((img.widthDp ?: 120f) * 9525f).roundToLong().coerceAtLeast(95250L)
                val cy = ((img.heightDp ?: 140f) * 9525f).roundToLong().coerceAtLeast(95250L)
                append("""<xdr:oneCellAnchor>""")
                append("""<xdr:from><xdr:col>${img.fromCol}</xdr:col><xdr:colOff>$fromColOff</xdr:colOff><xdr:row>${img.fromRow}</xdr:row><xdr:rowOff>$fromRowOff</xdr:rowOff></xdr:from>""")
                append("""<xdr:ext cx="$cx" cy="$cy"/>""")
            }
            val safeName = DocxEngine.escapeXml(img.fileName)
            append("""<xdr:pic><xdr:nvPicPr><xdr:cNvPr id="${idx + 2}" name="$safeName"/><xdr:cNvPicPr><a:picLocks noChangeAspect="1"/></xdr:cNvPicPr></xdr:nvPicPr>""")
            append("""<xdr:blipFill><a:blip r:embed="$rId"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill>""")
            append("""<xdr:spPr><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic>""")
            append("""<xdr:clientData/>""")
            append(if (useTwoCell) "</xdr:twoCellAnchor>" else "</xdr:oneCellAnchor>")
        }
        append("</xdr:wsDr>")
    }

    private fun buildRelationshipsXml(rels: List<Triple<String, String, String>>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        rels.forEach { (id, type, target) ->
            append("""<Relationship Id="$id" Type="$type" Target="${DocxEngine.escapeXml(target)}"/>""")
        }
        append("</Relationships>")
    }

    private fun detectImageExtension(fileName: String, bytes: ByteArray): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")) return ext
        if (bytes.size >= 4) {
            if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) return "png"
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) return "jpg"
            if (bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()) return "bmp"
            if (bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte()) return "gif"
        }
        return "png"
    }

    private fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    result.add(cur.toString())
                    cur.clear()
                }
                else -> cur.append(ch)
            }
            i++
        }
        result.add(cur.toString())
        return result
    }

    private fun buildContentTypesXml(sheetCount: Int, drawingSheetNums: List<Int> = emptyList()): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        append("""<Default Extension="png" ContentType="image/png"/>""")
        append("""<Default Extension="jpg" ContentType="image/jpeg"/>""")
        append("""<Default Extension="jpeg" ContentType="image/jpeg"/>""")
        append("""<Default Extension="gif" ContentType="image/gif"/>""")
        append("""<Default Extension="webp" ContentType="image/webp"/>""")
        append("""<Default Extension="bmp" ContentType="image/bmp"/>""")
        append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
        append("""<Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>""")
        for (i in 1..sheetCount) {
            append("""<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
        }
        for (d in drawingSheetNums) {
            append("""<Override PartName="/xl/drawings/drawing$d.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>""")
        }
        append("</Types>")
    }

    private fun buildWorkbookXml(sheets: List<ExcelSheet>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        append("<sheets>")
        sheets.forEachIndexed { idx, sheet ->
            append("""<sheet name="${DocxEngine.escapeXml(sheet.name)}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>""")
        }
        append("</sheets></workbook>")
    }

    private fun buildWorkbookRelsXml(sheetCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        for (i in 1..sheetCount) {
            append("""<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>""")
        }
        append("""<Relationship Id="rId${sheetCount + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        append("""<Relationship Id="rId${sheetCount + 2}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>""")
        append("</Relationships>")
    }

    private fun buildSharedStringsXml(strings: List<String>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="${strings.size}" uniqueCount="${strings.size}">""")
        strings.forEach { s ->
            append("""<si><t xml:space="preserve">${DocxEngine.escapeXml(s)}</t></si>""")
        }
        append("</sst>")
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun getSaxAttr(attributes: Attributes, localName: String): String {
        for (i in 0 until attributes.length) {
            if (attributes.getQName(i).substringAfter(':') == localName) {
                return attributes.getValue(i) ?: ""
            }
        }
        return ""
    }

    private const val ROOT_RELS_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
}
