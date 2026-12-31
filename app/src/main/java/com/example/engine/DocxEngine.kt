package com.example.engine

import com.example.domain.model.ParagraphStyleType
import com.example.domain.model.TextAlignType
import com.example.domain.model.WordBlock
import com.example.domain.model.WordDocumentModel
import com.example.domain.model.WordImage
import com.example.domain.model.WordPageSetup
import com.example.domain.model.WordParagraph
import com.example.domain.model.WordRun
import com.example.domain.model.WordTable
import com.example.domain.model.WordTableCell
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

object DocxEngine {

    private data class ResolvedStyle(
        val styleId: String = "",
        val name: String = "",
        val basedOn: String? = null,
        val align: TextAlignType? = null,
        val spacingBeforePt: Float? = null,
        val spacingAfterPt: Float? = null,
        val lineSpacingMult: Float? = null,
        val indentLeftPt: Float? = null,
        val indentFirstLinePt: Float? = null,
        val isBold: Boolean? = null,
        val isItalic: Boolean? = null,
        val isUnderline: Boolean? = null,
        val fontSizePt: Float? = null,
        val fontFamily: String? = null,
        val colorHex: String? = null,
        val backgroundHex: String? = null,
        val bottomBorderHex: String? = null
    )

    private data class TableBorderSpec(
        val top: Boolean? = null,
        val bottom: Boolean? = null,
        val left: Boolean? = null,
        val right: Boolean? = null,
        val insideH: Boolean? = null,
        val insideV: Boolean? = null,
        val colorHex: String? = null
    ) {
        fun mergeOver(base: TableBorderSpec): TableBorderSpec = TableBorderSpec(
            top = top ?: base.top,
            bottom = bottom ?: base.bottom,
            left = left ?: base.left,
            right = right ?: base.right,
            insideH = insideH ?: base.insideH,
            insideV = insideV ?: base.insideV,
            colorHex = colorHex ?: base.colorHex
        )
    }

    private data class TableStyleSpec(
        val styleId: String = "",
        val name: String = "",
        val basedOn: String? = null,
        val borders: TableBorderSpec = TableBorderSpec(),
        val defaultCellBgHex: String? = null
    )

    private data class NumberingLevel(
        val format: String = "bullet",
        val lvlText: String = "•",
        val indentLeftPt: Float = 24f
    )

    private data class StylesContext(
        val defaultStyle: ResolvedStyle = ResolvedStyle(
            fontSizePt = 11f,
            spacingAfterPt = 6f,
            lineSpacingMult = 1.15f
        ),
        val defaultTableStyleId: String? = null,
        val stylesById: Map<String, ResolvedStyle> = emptyMap(),
        val tableStylesById: Map<String, TableStyleSpec> = emptyMap(),
        val relsById: Map<String, String> = emptyMap(),
        val numToAbstract: Map<String, String> = emptyMap(),
        val abstractLevels: Map<Pair<String, Int>, NumberingLevel> = emptyMap(),
        val mediaEntries: Map<String, ByteArray> = emptyMap()
    ) {
        fun resolveStyleChain(styleId: String?): ResolvedStyle {
            if (styleId.isNullOrBlank()) return defaultStyle
            val chain = mutableListOf<ResolvedStyle>()
            val seen = mutableSetOf<String>()
            var curId: String? = styleId
            while (!curId.isNullOrBlank() && seen.add(curId)) {
                val st = stylesById[curId] ?: break
                chain.add(st)
                curId = st.basedOn
            }
            var acc = defaultStyle
            for (st in chain.asReversed()) {
                acc = acc.copy(
                    styleId = st.styleId.ifEmpty { acc.styleId },
                    name = st.name.ifEmpty { acc.name },
                    align = st.align ?: acc.align,
                    spacingBeforePt = st.spacingBeforePt ?: acc.spacingBeforePt,
                    spacingAfterPt = st.spacingAfterPt ?: acc.spacingAfterPt,
                    lineSpacingMult = st.lineSpacingMult ?: acc.lineSpacingMult,
                    indentLeftPt = st.indentLeftPt ?: acc.indentLeftPt,
                    indentFirstLinePt = st.indentFirstLinePt ?: acc.indentFirstLinePt,
                    isBold = st.isBold ?: acc.isBold,
                    isItalic = st.isItalic ?: acc.isItalic,
                    isUnderline = st.isUnderline ?: acc.isUnderline,
                    fontSizePt = st.fontSizePt ?: acc.fontSizePt,
                    fontFamily = st.fontFamily ?: acc.fontFamily,
                    colorHex = st.colorHex ?: acc.colorHex,
                    backgroundHex = st.backgroundHex ?: acc.backgroundHex,
                    bottomBorderHex = st.bottomBorderHex ?: acc.bottomBorderHex
                )
            }
            return acc
        }

        fun resolveTableStyle(styleId: String?): TableStyleSpec? {
            if (styleId.isNullOrBlank()) return null
            val chain = mutableListOf<TableStyleSpec>()
            val seen = mutableSetOf<String>()
            var curId: String? = styleId
            while (!curId.isNullOrBlank() && seen.add(curId)) {
                val st = tableStylesById[curId] ?: break
                chain.add(st)
                curId = st.basedOn
            }
            if (chain.isEmpty()) {
                return when {
                    styleId.equals("TableNormal", true) || styleId.equals("NormalTable", true) ->
                        TableStyleSpec(
                            styleId = styleId,
                            borders = TableBorderSpec(false, false, false, false, false, false)
                        )
                    styleId.contains("Grid", true) ->
                        TableStyleSpec(
                            styleId = styleId,
                            borders = TableBorderSpec(true, true, true, true, true, true)
                        )
                    else -> null
                }
            }
            var acc = TableStyleSpec()
            for (st in chain.asReversed()) {
                acc = TableStyleSpec(
                    styleId = st.styleId.ifEmpty { acc.styleId },
                    name = st.name.ifEmpty { acc.name },
                    basedOn = st.basedOn ?: acc.basedOn,
                    borders = st.borders.mergeOver(acc.borders),
                    defaultCellBgHex = st.defaultCellBgHex ?: acc.defaultCellBgHex
                )
            }
            return acc
        }
    }

    private data class StylesParseResult(
        val defaultStyle: ResolvedStyle,
        val defaultTableStyleId: String?,
        val paraStylesById: Map<String, ResolvedStyle>,
        val tableStylesById: Map<String, TableStyleSpec>
    )

    fun parseDocx(inputStream: InputStream, fallbackTitle: String): WordDocumentModel {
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

        val documentXml = entries["word/document.xml"]
            ?: return WordDocumentModel(
                title = fallbackTitle,
                blocks = listOf(WordBlock.Paragraph(WordParagraph(text = "")))
            )

        val parsedStyles = entries["word/styles.xml"]?.let { parseStylesXml(it) }
            ?: StylesParseResult(
                defaultStyle = ResolvedStyle(fontSizePt = 11f, spacingAfterPt = 6f, lineSpacingMult = 1.15f),
                defaultTableStyleId = null,
                paraStylesById = emptyMap(),
                tableStylesById = emptyMap()
            )
        val relsById = entries["word/_rels/document.xml.rels"]?.let { parseRelsXml(it) } ?: emptyMap()
        val (numToAbstract, abstractLevels) = entries["word/numbering.xml"]?.let { parseNumberingXml(it) }
            ?: (emptyMap<String, String>() to emptyMap())

        val ctx = StylesContext(
            defaultStyle = parsedStyles.defaultStyle,
            defaultTableStyleId = parsedStyles.defaultTableStyleId,
            stylesById = parsedStyles.paraStylesById,
            tableStylesById = parsedStyles.tableStylesById,
            relsById = relsById,
            numToAbstract = numToAbstract,
            abstractLevels = abstractLevels,
            mediaEntries = entries
        )

        val headerText = entries.entries
            .filter { it.key.matches(Regex("^word/header[0-9]*\\.xml$")) }
            .sortedBy { it.key }
            .firstOrNull()
            ?.let { extractPlainHeaderFooterText(it.value) }
            .orEmpty()

        val footerText = entries.entries
            .filter { it.key.matches(Regex("^word/footer[0-9]*\\.xml$")) }
            .sortedBy { it.key }
            .firstOrNull()
            ?.let { extractPlainHeaderFooterText(it.value) }
            .orEmpty()

        val (blocks, pageSetup) = parseDocumentXml(documentXml, ctx)
        return WordDocumentModel(
            title = fallbackTitle,
            blocks = blocks.ifEmpty {
                listOf(WordBlock.Paragraph(WordParagraph(text = "")))
            },
            pageSetup = pageSetup,
            headerText = headerText,
            footerText = footerText,
            defaultFontFamily = parsedStyles.defaultStyle.fontFamily,
            defaultFontSizePt = parsedStyles.defaultStyle.fontSizePt ?: 11f
        )
    }

    /**
     * Parses single-file WordprocessingML XML (.doc exported in Word 2003 XML format).
     */
    fun parseWordprocessingMlXml(xmlBytes: ByteArray, fallbackTitle: String): WordDocumentModel {
        val parsedStyles = parseStylesXml(xmlBytes)
        val ctx = StylesContext(
            defaultStyle = parsedStyles.defaultStyle,
            defaultTableStyleId = parsedStyles.defaultTableStyleId,
            stylesById = parsedStyles.paraStylesById,
            tableStylesById = parsedStyles.tableStylesById
        )
        val (blocks, pageSetup) = parseDocumentXml(xmlBytes, ctx)
        return WordDocumentModel(
            title = fallbackTitle,
            blocks = blocks.ifEmpty {
                listOf(WordBlock.Paragraph(WordParagraph(text = "")))
            },
            pageSetup = pageSetup,
            defaultFontFamily = parsedStyles.defaultStyle.fontFamily,
            defaultFontSizePt = parsedStyles.defaultStyle.fontSizePt ?: 11f
        )
    }

    fun parsePlainText(inputStream: InputStream, fallbackTitle: String): WordDocumentModel {
        val text = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val lines = text.split("\n")
        val blocks = lines.map { line ->
            val trimmed = line.trimEnd('\r')
            when {
                trimmed.startsWith("# ") -> WordBlock.Paragraph(
                    WordParagraph(
                        text = trimmed.removePrefix("# "),
                        style = ParagraphStyleType.HEADING_1,
                        isBold = true,
                        fontSizeSp = ParagraphStyleType.HEADING_1.defaultFontSizeSp
                    )
                )
                trimmed.startsWith("## ") -> WordBlock.Paragraph(
                    WordParagraph(
                        text = trimmed.removePrefix("## "),
                        style = ParagraphStyleType.HEADING_2,
                        isBold = true,
                        fontSizeSp = ParagraphStyleType.HEADING_2.defaultFontSizeSp
                    )
                )
                trimmed.startsWith("- ") || trimmed.startsWith("• ") -> WordBlock.Paragraph(
                    WordParagraph(
                        text = trimmed.drop(2),
                        style = ParagraphStyleType.BULLET,
                        listMarker = "•"
                    )
                )
                else -> WordBlock.Paragraph(WordParagraph(text = trimmed))
            }
        }
        return WordDocumentModel(
            title = fallbackTitle,
            blocks = blocks.ifEmpty { listOf(WordBlock.Paragraph(WordParagraph())) }
        )
    }

    private fun parseStylesXml(xmlBytes: ByteArray): StylesParseResult {
        var defaultStyle = ResolvedStyle(fontSizePt = 11f, spacingAfterPt = 6f, lineSpacingMult = 1.15f)
        var defaultTableStyleId: String? = null
        val stylesMap = mutableMapOf<String, ResolvedStyle>()
        val tableStylesMap = mutableMapOf<String, TableStyleSpec>()

        runCatching {
            val saxParser = SAXParserFactory.newInstance().apply { isNamespaceAware = false }.newSAXParser()
            saxParser.parse(ByteArrayInputStream(xmlBytes), object : DefaultHandler() {
                var inStylesSection = false
                var hasBodySeen = false
                var inDocDefaults = false
                var inRPrDefault = false
                var inPPrDefault = false
                var inStyle = false
                var inTableStyle = false
                var inTblStylePr = false
                var inTblPr = false
                var inTblBorders = false
                var inTcPr = false
                var inPPr = false
                var inRPr = false
                var inPBdr = false
                var currentStyle = ResolvedStyle()
                var currentTableStyle = TableStyleSpec()

                override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                    val tag = qName.substringAfter(':')
                    if (tag == "body") {
                        hasBodySeen = true
                        return
                    }
                    if (hasBodySeen) return
                    when (tag) {
                        "styles" -> inStylesSection = true
                        "docDefaults" -> inDocDefaults = true
                        "rPrDefault" -> if (inDocDefaults) inRPrDefault = true
                        "pPrDefault" -> if (inDocDefaults) inPPrDefault = true
                        "style" -> {
                            val type = getSaxAttr(attributes, "type")
                            val styleId = getSaxAttr(attributes, "styleId")
                            val isDefault = getSaxAttr(attributes, "default").let { it == "1" || it.equals("true", true) }
                            when {
                                type == "table" -> {
                                    inTableStyle = true
                                    currentTableStyle = TableStyleSpec(styleId = styleId)
                                    if (isDefault && styleId.isNotEmpty()) defaultTableStyleId = styleId
                                }
                                type.isEmpty() || type == "paragraph" || type == "character" -> {
                                    inStyle = true
                                    currentStyle = ResolvedStyle(styleId = styleId)
                                }
                            }
                        }
                        "tblStylePr" -> if (inTableStyle) inTblStylePr = true
                        "name" -> {
                            val v = getSaxAttr(attributes, "val")
                            if (inStyle) currentStyle = currentStyle.copy(name = v)
                            else if (inTableStyle && !inTblStylePr) currentTableStyle = currentTableStyle.copy(name = v)
                        }
                        "basedOn" -> {
                            val v = getSaxAttr(attributes, "val")
                            if (inStyle) currentStyle = currentStyle.copy(basedOn = v)
                            else if (inTableStyle && !inTblStylePr) currentTableStyle = currentTableStyle.copy(basedOn = v)
                        }
                        "tblPr" -> if (inTableStyle && !inTblStylePr) inTblPr = true
                        "tblBorders" -> if (inTblPr && inTableStyle && !inTblStylePr) inTblBorders = true
                        "tcPr" -> if (inTableStyle && !inTblStylePr) inTcPr = true
                        "pPr" -> if (inStyle || inPPrDefault) inPPr = true
                        "rPr" -> if (inStyle || inRPrDefault) inRPr = true
                        "pBdr" -> if (inPPr) inPBdr = true
                        "top", "bottom", "left", "right", "insideH", "insideV", "start", "end" -> {
                            val v = getSaxAttr(attributes, "val")
                            val colHex = normalizeColorHex(getSaxAttr(attributes, "color"))
                            val isVisible = !v.equals("none", true) && !v.equals("nil", true)
                            if (inTblBorders && inTableStyle && !inTblStylePr) {
                                val old = currentTableStyle.borders
                                currentTableStyle = currentTableStyle.copy(
                                    borders = when (tag) {
                                        "top" -> old.copy(top = isVisible, colorHex = colHex ?: old.colorHex)
                                        "bottom" -> old.copy(bottom = isVisible, colorHex = colHex ?: old.colorHex)
                                        "left", "start" -> old.copy(left = isVisible, colorHex = colHex ?: old.colorHex)
                                        "right", "end" -> old.copy(right = isVisible, colorHex = colHex ?: old.colorHex)
                                        "insideH" -> old.copy(insideH = isVisible, colorHex = colHex ?: old.colorHex)
                                        "insideV" -> old.copy(insideV = isVisible, colorHex = colHex ?: old.colorHex)
                                        else -> old
                                    }
                                )
                            } else if (inPBdr && inStyle && tag == "bottom" && isVisible) {
                                currentStyle = currentStyle.copy(
                                    bottomBorderHex = colHex ?: "#334155"
                                )
                            }
                        }
                        "jc" -> if (inPPr) {
                            val align = parseAlignAttr(getSaxAttr(attributes, "val"))
                            if (inStyle) currentStyle = currentStyle.copy(align = align)
                            else if (inPPrDefault) defaultStyle = defaultStyle.copy(align = align)
                        }
                        "spacing" -> if (inPPr) {
                            val before = getSaxAttr(attributes, "before").toFloatOrNull()?.div(20f)
                            val after = getSaxAttr(attributes, "after").toFloatOrNull()?.div(20f)
                            val lineVal = getSaxAttr(attributes, "line").toFloatOrNull()
                            val lineRule = getSaxAttr(attributes, "lineRule")
                            val mult = if (lineVal != null && lineVal > 0f && (lineRule.isEmpty() || lineRule == "auto")) {
                                (lineVal / 240f).coerceIn(1.0f, 2.5f)
                            } else null
                            if (inStyle) {
                                currentStyle = currentStyle.copy(
                                    spacingBeforePt = before ?: currentStyle.spacingBeforePt,
                                    spacingAfterPt = after ?: currentStyle.spacingAfterPt,
                                    lineSpacingMult = mult ?: currentStyle.lineSpacingMult
                                )
                            } else if (inPPrDefault) {
                                defaultStyle = defaultStyle.copy(
                                    spacingBeforePt = before ?: defaultStyle.spacingBeforePt,
                                    spacingAfterPt = after ?: defaultStyle.spacingAfterPt,
                                    lineSpacingMult = mult ?: defaultStyle.lineSpacingMult
                                )
                            }
                        }
                        "ind" -> if (inPPr) {
                            val left = getSaxAttr(attributes, "left").toFloatOrNull()?.div(20f)
                                ?: getSaxAttr(attributes, "start").toFloatOrNull()?.div(20f)
                            val first = getSaxAttr(attributes, "firstLine").toFloatOrNull()?.div(20f)
                            if (inStyle) {
                                currentStyle = currentStyle.copy(
                                    indentLeftPt = left ?: currentStyle.indentLeftPt,
                                    indentFirstLinePt = first ?: currentStyle.indentFirstLinePt
                                )
                            }
                        }
                        "shd" -> {
                            val fill = normalizeColorHex(getSaxAttr(attributes, "fill"))
                            if (fill != null) {
                                if (inPPr && inStyle) {
                                    currentStyle = currentStyle.copy(backgroundHex = fill)
                                } else if (inTcPr && inTableStyle && !inTblStylePr) {
                                    currentTableStyle = currentTableStyle.copy(defaultCellBgHex = fill)
                                }
                            }
                        }
                        "b" -> if (inRPr && inStyle) {
                            val v = getSaxAttr(attributes, "val")
                            currentStyle = currentStyle.copy(isBold = v != "0" && !v.equals("false", true))
                        }
                        "i" -> if (inRPr && inStyle) {
                            val v = getSaxAttr(attributes, "val")
                            currentStyle = currentStyle.copy(isItalic = v != "0" && !v.equals("false", true))
                        }
                        "u" -> if (inRPr && inStyle) {
                            val v = getSaxAttr(attributes, "val")
                            currentStyle = currentStyle.copy(isUnderline = v.isEmpty() || !v.equals("none", true))
                        }
                        "sz" -> if (inRPr) {
                            val halfPts = getSaxAttr(attributes, "val").toFloatOrNull()
                            if (halfPts != null && halfPts > 0f) {
                                val pt = (halfPts / 2f).coerceIn(8f, 72f)
                                if (inStyle) currentStyle = currentStyle.copy(fontSizePt = pt)
                                else if (inRPrDefault) defaultStyle = defaultStyle.copy(fontSizePt = pt)
                            }
                        }
                        "color" -> if (inRPr) {
                            val hex = normalizeColorHex(getSaxAttr(attributes, "val"))
                            if (hex != null) {
                                if (inStyle) currentStyle = currentStyle.copy(colorHex = hex)
                                else if (inRPrDefault) defaultStyle = defaultStyle.copy(colorHex = hex)
                            }
                        }
                        "rFonts" -> if (inRPr) {
                            val font = getSaxAttr(attributes, "ascii")
                                .ifEmpty { getSaxAttr(attributes, "hAnsi") }
                                .ifEmpty { getSaxAttr(attributes, "cs") }
                            if (font.isNotEmpty()) {
                                if (inStyle) currentStyle = currentStyle.copy(fontFamily = font)
                                else if (inRPrDefault) defaultStyle = defaultStyle.copy(fontFamily = font)
                            }
                        }
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String) {
                    if (hasBodySeen) return
                    when (qName.substringAfter(':')) {
                        "styles" -> inStylesSection = false
                        "docDefaults" -> { inDocDefaults = false; inRPrDefault = false; inPPrDefault = false }
                        "rPrDefault" -> inRPrDefault = false
                        "pPrDefault" -> inPPrDefault = false
                        "tblBorders" -> inTblBorders = false
                        "tblPr" -> inTblPr = false
                        "tcPr" -> inTcPr = false
                        "tblStylePr" -> inTblStylePr = false
                        "pBdr" -> inPBdr = false
                        "pPr" -> inPPr = false
                        "rPr" -> inRPr = false
                        "style" -> {
                            if (inStyle && currentStyle.styleId.isNotEmpty()) {
                                stylesMap[currentStyle.styleId] = currentStyle
                            }
                            if (inTableStyle && currentTableStyle.styleId.isNotEmpty()) {
                                tableStylesMap[currentTableStyle.styleId] = currentTableStyle
                            }
                            inStyle = false
                            inTableStyle = false
                            inTblStylePr = false
                        }
                    }
                }
            })
        }
        return StylesParseResult(defaultStyle, defaultTableStyleId, stylesMap, tableStylesMap)
    }

    private fun parseRelsXml(xmlBytes: ByteArray): Map<String, String> {
        val map = mutableMapOf<String, String>()
        runCatching {
            val saxParser = SAXParserFactory.newInstance().apply { isNamespaceAware = false }.newSAXParser()
            saxParser.parse(ByteArrayInputStream(xmlBytes), object : DefaultHandler() {
                override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                    if (qName.substringAfter(':') == "Relationship") {
                        val id = getSaxAttr(attributes, "Id")
                        val target = getSaxAttr(attributes, "Target").trimStart('/')
                        if (id.isNotEmpty() && target.isNotEmpty()) {
                            map[id] = if (target.startsWith("word/")) target else "word/$target"
                        }
                    }
                }
            })
        }
        return map
    }

    private fun parseNumberingXml(xmlBytes: ByteArray): Pair<Map<String, String>, Map<Pair<String, Int>, NumberingLevel>> {
        val numToAbstract = mutableMapOf<String, String>()
        val abstractLevels = mutableMapOf<Pair<String, Int>, NumberingLevel>()
        runCatching {
            val saxParser = SAXParserFactory.newInstance().apply { isNamespaceAware = false }.newSAXParser()
            saxParser.parse(ByteArrayInputStream(xmlBytes), object : DefaultHandler() {
                var curAbstractId: String? = null
                var curIlvl: Int? = null
                var curFormat = "bullet"
                var curLvlText = "•"
                var curIndent = 24f
                var curNumId: String? = null

                override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                    when (qName.substringAfter(':')) {
                        "abstractNum" -> curAbstractId = getSaxAttr(attributes, "abstractNumId")
                        "lvl" -> if (curAbstractId != null) {
                            curIlvl = getSaxAttr(attributes, "ilvl").toIntOrNull() ?: 0
                            curFormat = "bullet"
                            curLvlText = "•"
                            curIndent = 24f * ((curIlvl ?: 0) + 1)
                        }
                        "numFmt" -> if (curIlvl != null) {
                            curFormat = getSaxAttr(attributes, "val").ifEmpty { "bullet" }
                        }
                        "lvlText" -> if (curIlvl != null) {
                            curLvlText = getSaxAttr(attributes, "val").ifEmpty { "•" }
                        }
                        "ind" -> if (curIlvl != null) {
                            getSaxAttr(attributes, "left").toFloatOrNull()?.let {
                                curIndent = (it / 20f).coerceIn(12f, 140f)
                            }
                        }
                        "num" -> curNumId = getSaxAttr(attributes, "numId")
                        "abstractNumId" -> if (curNumId != null) {
                            val absId = getSaxAttr(attributes, "val")
                            if (absId.isNotEmpty()) numToAbstract[curNumId!!] = absId
                        }
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String) {
                    when (qName.substringAfter(':')) {
                        "lvl" -> {
                            val a = curAbstractId
                            val l = curIlvl
                            if (a != null && l != null) {
                                abstractLevels[a to l] = NumberingLevel(curFormat, curLvlText, curIndent)
                            }
                            curIlvl = null
                        }
                        "abstractNum" -> curAbstractId = null
                        "num" -> curNumId = null
                    }
                }
            })
        }
        return numToAbstract to abstractLevels
    }

    private fun extractPlainHeaderFooterText(xmlBytes: ByteArray): String {
        val sb = StringBuilder()
        runCatching {
            val saxParser = SAXParserFactory.newInstance().apply { isNamespaceAware = false }.newSAXParser()
            saxParser.parse(ByteArrayInputStream(xmlBytes), object : DefaultHandler() {
                var inT = false
                override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                    when (qName.substringAfter(':')) {
                        "t" -> inT = true
                        "p" -> if (sb.isNotEmpty()) sb.append(" • ")
                    }
                }
                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (inT) sb.append(ch, start, length)
                }
                override fun endElement(uri: String?, localName: String?, qName: String) {
                    if (qName.substringAfter(':') == "t") inT = false
                }
            })
        }
        return sb.toString().trim()
    }

    private class AltContentState(var choiceSeen: Boolean = false)

    private class ParaParseState {
        var inPPr = false
        var inPBdr = false
        var inNumPr = false
        var inRun = false
        var inRPr = false
        var inText = false
        var inDrawing = false

        var styleId: String? = null
        var style = ParagraphStyleType.NORMAL
        var align: TextAlignType? = null
        var spacingBeforePt: Float? = null
        var spacingAfterPt: Float? = null
        var lineSpacingMult: Float? = null
        var indentLeftPt: Float? = null
        var indentFirstLinePt: Float? = null
        var bgHex: String? = null
        var bottomBorderHex: String? = null
        var numId: String? = null
        var ilvl = 0
        val runs = mutableListOf<WordRun>()

        val rText = StringBuilder()
        var rBold: Boolean? = null
        var rItalic: Boolean? = null
        var rUnderline: Boolean? = null
        var rStrike: Boolean? = null
        var rSizePt: Float? = null
        var rFont: String? = null
        var rColorHex: String? = null
        var rHighlightHex: String? = null
        var rSuper = false
        var rSub = false

        var pendingImgWidthPt = 240f
        var pendingImgHeightPt = 160f
        var pendingImgRelId: String? = null
        val images = mutableListOf<WordImage>()

        // Nested textbox blocks encountered inside drawings/shapes in this paragraph
        val nestedBlocks = mutableListOf<WordBlock>()
    }

    private class CellParseState(
        val isSpacer: Boolean = false
    ) {
        var inTcPr = false
        var inTcBorders = false
        val paragraphs = mutableListOf<WordParagraph>()
        val nestedTables = mutableListOf<WordTable>()
        var bgHex: String? = null
        var vAlign = "top"
        var gridSpan = 1
        var vMergeRestart = false
        var vMergeCont = false
        var widthTwips = 0f
        var borderTop: Boolean? = null
        var borderBottom: Boolean? = null
        var borderLeft: Boolean? = null
        var borderRight: Boolean? = null
        var borderColorHex: String? = null
    }

    private class RowParseState {
        var inTrPr = false
        var gridBefore = 0
        var gridAfter = 0
        val cells = mutableListOf<CellParseState>()
        var currentCell: CellParseState? = null
    }

    private class TableParseState(
        val openedAtParaDepth: Int
    ) {
        var inTblPr = false
        var inTblBorders = false
        var inTblGrid = false
        val tblColWidthsTwips = mutableListOf<Float>()
        var tblStyleId: String? = null
        var tblBgHex: String? = null
        var borderTop: Boolean? = null
        var borderBottom: Boolean? = null
        var borderLeft: Boolean? = null
        var borderRight: Boolean? = null
        var borderInsideH: Boolean? = null
        var borderInsideV: Boolean? = null
        var borderColorHex: String? = null
        val completedRows = mutableListOf<RowParseState>()
        var currentRow: RowParseState? = null
    }

    private data class CellDraft(
        val colStart: Int,
        val colSpan: Int,
        val isSpacer: Boolean,
        val paragraphs: MutableList<WordParagraph>,
        val nestedTables: MutableList<WordTable>,
        val bgHex: String?,
        val vAlign: String,
        val widthTwips: Float,
        val vMergeRestart: Boolean,
        val vMergeCont: Boolean,
        var rowSpan: Int = 1,
        var isMergedContinuation: Boolean = false,
        val borderTop: Boolean,
        var borderBottom: Boolean,
        val borderLeft: Boolean,
        val borderRight: Boolean,
        val borderColorHex: String?
    )

    private fun parseDocumentXml(xmlBytes: ByteArray, ctx: StylesContext): Pair<List<WordBlock>, WordPageSetup> {
        val blocks = mutableListOf<WordBlock>()
        var pageSetup = WordPageSetup()
        val listCounters = mutableMapOf<Pair<String, Int>, Int>()

        val saxFactory = SAXParserFactory.newInstance().apply { isNamespaceAware = false }
        val saxParser = saxFactory.newSAXParser()

        val handler = object : DefaultHandler() {
            var inBody = false
            var inSectPr = false
            var skipDepth = 0
            val altStack = ArrayDeque<AltContentState>()
            val paraStack = ArrayDeque<ParaParseState>()
            val tableStack = ArrayDeque<TableParseState>()

            override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
                if (skipDepth > 0) {
                    skipDepth++
                    return
                }
                val tag = qName.substringAfter(':')
                when (tag) {
                    "AlternateContent" -> {
                        altStack.addLast(AltContentState())
                        return
                    }
                    "Choice" -> {
                        altStack.lastOrNull()?.choiceSeen = true
                        return
                    }
                    "Fallback" -> {
                        if (altStack.lastOrNull()?.choiceSeen == true) {
                            skipDepth = 1
                            return
                        }
                        return
                    }
                    "body" -> inBody = true
                    "sectPr" -> if (inBody) inSectPr = true
                    "pgSz" -> if (inSectPr) {
                        val w = getSaxAttr(attributes, "w").toFloatOrNull()?.div(20f) ?: 595.3f
                        val h = getSaxAttr(attributes, "h").toFloatOrNull()?.div(20f) ?: 841.9f
                        pageSetup = pageSetup.copy(pageWidthPt = w, pageHeightPt = h)
                    }
                    "pgMar" -> if (inSectPr) {
                        val top = getSaxAttr(attributes, "top").toFloatOrNull()?.div(20f) ?: pageSetup.marginTopPt
                        val right = getSaxAttr(attributes, "right").toFloatOrNull()?.div(20f) ?: pageSetup.marginRightPt
                        val bottom = getSaxAttr(attributes, "bottom").toFloatOrNull()?.div(20f) ?: pageSetup.marginBottomPt
                        val left = getSaxAttr(attributes, "left").toFloatOrNull()?.div(20f) ?: pageSetup.marginLeftPt
                        pageSetup = pageSetup.copy(
                            marginTopPt = top,
                            marginRightPt = right,
                            marginBottomPt = bottom,
                            marginLeftPt = left
                        )
                    }

                    // Tables (arbitrary nesting depth supported via tableStack)
                    "tbl" -> if (inBody && !inSectPr) {
                        tableStack.addLast(TableParseState(openedAtParaDepth = paraStack.size))
                    }
                    "tblPr" -> {
                        val curTbl = tableStack.lastOrNull()
                        if (curTbl != null && curTbl.currentRow == null && paraStack.size <= curTbl.openedAtParaDepth) {
                            curTbl.inTblPr = true
                        }
                    }
                    "tblStyle" -> {
                        val curTbl = tableStack.lastOrNull()
                        if (curTbl != null && curTbl.inTblPr) {
                            curTbl.tblStyleId = getSaxAttr(attributes, "val")
                        }
                    }
                    "tblBorders" -> {
                        val curTbl = tableStack.lastOrNull()
                        if (curTbl != null && curTbl.inTblPr) curTbl.inTblBorders = true
                    }
                    "tblGrid" -> {
                        val curTbl = tableStack.lastOrNull()
                        if (curTbl != null && curTbl.currentRow == null) curTbl.inTblGrid = true
                    }
                    "gridCol" -> {
                        val curTbl = tableStack.lastOrNull()
                        if (curTbl != null && curTbl.inTblGrid) {
                            val w = getSaxAttr(attributes, "w").toFloatOrNull()
                            if (w != null && w > 0f) curTbl.tblColWidthsTwips.add(w)
                        }
                    }
                    "tr" -> {
                        val curTbl = tableStack.lastOrNull()
                        if (curTbl != null && paraStack.size <= curTbl.openedAtParaDepth) {
                            curTbl.currentRow = RowParseState()
                        }
                    }
                    "trPr" -> {
                        val curTbl = tableStack.lastOrNull()
                        val curRow = curTbl?.currentRow
                        if (curRow != null && curRow.currentCell == null && paraStack.size <= curTbl.openedAtParaDepth) {
                            curRow.inTrPr = true
                        }
                    }
                    "gridBefore" -> {
                        val curRow = tableStack.lastOrNull()?.currentRow
                        if (curRow != null && curRow.inTrPr) {
                            curRow.gridBefore = (getSaxAttr(attributes, "val").toIntOrNull() ?: 0).coerceAtLeast(0)
                        }
                    }
                    "gridAfter" -> {
                        val curRow = tableStack.lastOrNull()?.currentRow
                        if (curRow != null && curRow.inTrPr) {
                            curRow.gridAfter = (getSaxAttr(attributes, "val").toIntOrNull() ?: 0).coerceAtLeast(0)
                        }
                    }
                    "tc" -> {
                        val curTbl = tableStack.lastOrNull()
                        val curRow = curTbl?.currentRow
                        if (curRow != null && paraStack.size <= curTbl.openedAtParaDepth) {
                            curRow.currentCell = CellParseState()
                        }
                    }
                    "tcPr" -> {
                        val curTbl = tableStack.lastOrNull()
                        val curCell = curTbl?.currentRow?.currentCell
                        if (curCell != null && paraStack.size <= curTbl.openedAtParaDepth) {
                            curCell.inTcPr = true
                        }
                    }
                    "tcBorders" -> {
                        val curCell = tableStack.lastOrNull()?.currentRow?.currentCell
                        if (curCell != null && curCell.inTcPr) curCell.inTcBorders = true
                    }
                    "tcW" -> {
                        val curCell = tableStack.lastOrNull()?.currentRow?.currentCell
                        if (curCell != null && curCell.inTcPr) {
                            val w = getSaxAttr(attributes, "w").toFloatOrNull() ?: 0f
                            val type = getSaxAttr(attributes, "type")
                            if (w > 0f) {
                                curCell.widthTwips = when {
                                    type.equals("pct", true) -> w * 1.8f
                                    type.equals("nil", true) || type.equals("auto", true) -> curCell.widthTwips
                                    else -> w
                                }
                            }
                        }
                    }
                    "gridSpan" -> {
                        val curCell = tableStack.lastOrNull()?.currentRow?.currentCell
                        if (curCell != null && curCell.inTcPr) {
                            curCell.gridSpan = (getSaxAttr(attributes, "val").toIntOrNull() ?: 1).coerceAtLeast(1)
                        }
                    }
                    "vMerge" -> {
                        val curCell = tableStack.lastOrNull()?.currentRow?.currentCell
                        if (curCell != null && curCell.inTcPr) {
                            val v = getSaxAttr(attributes, "val")
                            if (v.equals("restart", true)) curCell.vMergeRestart = true else curCell.vMergeCont = true
                        }
                    }
                    "vAlign" -> {
                        val curCell = tableStack.lastOrNull()?.currentRow?.currentCell
                        if (curCell != null && curCell.inTcPr) {
                            curCell.vAlign = getSaxAttr(attributes, "val").ifEmpty { "top" }
                        }
                    }

                    // Borders shared across tblBorders, tcBorders, pBdr
                    "top", "bottom", "left", "right", "insideH", "insideV", "start", "end" -> {
                        val valAttr = getSaxAttr(attributes, "val")
                        val colHex = normalizeColorHex(getSaxAttr(attributes, "color"))
                        val isVisible = !valAttr.equals("none", true) && !valAttr.equals("nil", true)
                        val curPara = paraStack.lastOrNull()
                        val curTbl = tableStack.lastOrNull()
                        val curCell = curTbl?.currentRow?.currentCell
                        when {
                            curPara != null && curPara.inPBdr && tag == "bottom" && isVisible -> {
                                curPara.bottomBorderHex = colHex ?: "#334155"
                            }
                            curCell != null && curCell.inTcBorders && (curPara == null || curTbl.openedAtParaDepth >= paraStack.size) -> {
                                when (tag) {
                                    "top" -> curCell.borderTop = isVisible
                                    "bottom" -> curCell.borderBottom = isVisible
                                    "left", "start" -> curCell.borderLeft = isVisible
                                    "right", "end" -> curCell.borderRight = isVisible
                                }
                                if (colHex != null && curCell.borderColorHex == null) curCell.borderColorHex = colHex
                            }
                            curTbl != null && curTbl.inTblBorders && (curPara == null || curTbl.openedAtParaDepth >= paraStack.size) -> {
                                when (tag) {
                                    "top" -> curTbl.borderTop = isVisible
                                    "bottom" -> curTbl.borderBottom = isVisible
                                    "left", "start" -> curTbl.borderLeft = isVisible
                                    "right", "end" -> curTbl.borderRight = isVisible
                                    "insideH" -> curTbl.borderInsideH = isVisible
                                    "insideV" -> curTbl.borderInsideV = isVisible
                                }
                                if (colHex != null && curTbl.borderColorHex == null) curTbl.borderColorHex = colHex
                            }
                        }
                    }

                    // Paragraphs
                    "p" -> if (inBody && !inSectPr) {
                        paraStack.addLast(ParaParseState())
                    }
                    "pPr" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && !curPara.inRun) curPara.inPPr = true
                    }
                    "pBdr" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inPPr) curPara.inPBdr = true
                    }
                    "numPr" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inPPr) {
                            curPara.inNumPr = true
                            if (curPara.style == ParagraphStyleType.NORMAL) curPara.style = ParagraphStyleType.BULLET
                        }
                    }
                    "ilvl" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inNumPr) {
                            curPara.ilvl = getSaxAttr(attributes, "val").toIntOrNull() ?: 0
                        }
                    }
                    "numId" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inNumPr) {
                            curPara.numId = getSaxAttr(attributes, "val")
                        }
                    }
                    "pStyle" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inPPr) {
                            val valAttr = getSaxAttr(attributes, "val")
                            curPara.styleId = valAttr
                            when {
                                valAttr.equals("Heading1", true) || valAttr.equals("Title", true) ->
                                    curPara.style = ParagraphStyleType.HEADING_1
                                valAttr.equals("Heading2", true) || valAttr.equals("Heading3", true) || valAttr.equals("Subtitle", true) ->
                                    curPara.style = ParagraphStyleType.HEADING_2
                                valAttr.contains("List", true) ->
                                    curPara.style = ParagraphStyleType.BULLET
                            }
                        }
                    }
                    "jc" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inPPr) {
                            curPara.align = parseAlignAttr(getSaxAttr(attributes, "val"))
                        }
                    }
                    "spacing" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inPPr) {
                            getSaxAttr(attributes, "before").toFloatOrNull()?.let { curPara.spacingBeforePt = it / 20f }
                            getSaxAttr(attributes, "after").toFloatOrNull()?.let { curPara.spacingAfterPt = it / 20f }
                            val lineVal = getSaxAttr(attributes, "line").toFloatOrNull()
                            val lineRule = getSaxAttr(attributes, "lineRule")
                            if (lineVal != null && lineVal > 0f && (lineRule.isEmpty() || lineRule == "auto")) {
                                curPara.lineSpacingMult = (lineVal / 240f).coerceIn(1.0f, 2.5f)
                            }
                        }
                    }
                    "ind" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inPPr) {
                            (getSaxAttr(attributes, "left").toFloatOrNull() ?: getSaxAttr(attributes, "start").toFloatOrNull())
                                ?.let { curPara.indentLeftPt = it / 20f }
                            getSaxAttr(attributes, "firstLine").toFloatOrNull()?.let { curPara.indentFirstLinePt = it / 20f }
                        }
                    }
                    "shd" -> {
                        val fill = normalizeColorHex(getSaxAttr(attributes, "fill"))
                        if (fill != null) {
                            val curPara = paraStack.lastOrNull()
                            val curTbl = tableStack.lastOrNull()
                            val curCell = curTbl?.currentRow?.currentCell
                            when {
                                curPara != null && curPara.inRPr -> curPara.rHighlightHex = fill
                                curPara != null && curPara.inPPr -> curPara.bgHex = fill
                                curCell != null && curCell.inTcPr && (curPara == null || curTbl.openedAtParaDepth >= paraStack.size) ->
                                    curCell.bgHex = fill
                                curTbl != null && curTbl.inTblPr && (curPara == null || curTbl.openedAtParaDepth >= paraStack.size) ->
                                    curTbl.tblBgHex = fill
                            }
                        }
                    }

                    // Runs
                    "r" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null) {
                            curPara.inRun = true
                            curPara.rText.clear()
                            curPara.rBold = null
                            curPara.rItalic = null
                            curPara.rUnderline = null
                            curPara.rStrike = null
                            curPara.rSizePt = null
                            curPara.rFont = null
                            curPara.rColorHex = null
                            curPara.rHighlightHex = null
                            curPara.rSuper = false
                            curPara.rSub = false
                        }
                    }
                    "rPr" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRun) curPara.inRPr = true
                    }
                    "b" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRPr) {
                            val v = getSaxAttr(attributes, "val")
                            curPara.rBold = v != "0" && !v.equals("false", true)
                        }
                    }
                    "i" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRPr) {
                            val v = getSaxAttr(attributes, "val")
                            curPara.rItalic = v != "0" && !v.equals("false", true)
                        }
                    }
                    "u" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRPr) {
                            val v = getSaxAttr(attributes, "val")
                            curPara.rUnderline = v.isEmpty() || !v.equals("none", true)
                        }
                    }
                    "strike", "dstrike" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRPr) {
                            val v = getSaxAttr(attributes, "val")
                            curPara.rStrike = v != "0" && !v.equals("false", true)
                        }
                    }
                    "sz" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRPr) {
                            val halfPts = getSaxAttr(attributes, "val").toFloatOrNull()
                            if (halfPts != null && halfPts > 0f) {
                                curPara.rSizePt = (halfPts / 2f).coerceIn(7f, 72f)
                            }
                        }
                    }
                    "color" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRPr) {
                            curPara.rColorHex = normalizeColorHex(getSaxAttr(attributes, "val")) ?: curPara.rColorHex
                        }
                    }
                    "highlight" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRPr) {
                            curPara.rHighlightHex = wordHighlightToHex(getSaxAttr(attributes, "val")) ?: curPara.rHighlightHex
                        }
                    }
                    "rFonts" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRPr) {
                            val f = getSaxAttr(attributes, "ascii")
                                .ifEmpty { getSaxAttr(attributes, "hAnsi") }
                                .ifEmpty { getSaxAttr(attributes, "cs") }
                            if (f.isNotEmpty()) curPara.rFont = f
                        }
                    }
                    "vertAlign" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRPr) {
                            val v = getSaxAttr(attributes, "val").lowercase(Locale.US)
                            curPara.rSuper = v == "superscript"
                            curPara.rSub = v == "subscript"
                        }
                    }
                    "t" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRun) curPara.inText = true
                    }
                    "tab" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRun) curPara.rText.append("    ")
                    }
                    "br" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRun) curPara.rText.append("\n")
                    }

                    // Embedded images (DrawingML / VML)
                    "drawing", "pict" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRun) {
                            curPara.inDrawing = true
                            curPara.pendingImgWidthPt = 240f
                            curPara.pendingImgHeightPt = 160f
                            curPara.pendingImgRelId = null
                        }
                    }
                    "extent", "ext" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inDrawing) {
                            val cx = getSaxAttr(attributes, "cx").toFloatOrNull()
                            val cy = getSaxAttr(attributes, "cy").toFloatOrNull()
                            if (cx != null && cx > 0f) curPara.pendingImgWidthPt = (cx / 12700f).coerceIn(24f, 520f)
                            if (cy != null && cy > 0f) curPara.pendingImgHeightPt = (cy / 12700f).coerceIn(24f, 680f)
                        }
                    }
                    "blip" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inDrawing) {
                            val embed = getSaxAttr(attributes, "embed").ifEmpty { getSaxAttr(attributes, "link") }
                            if (embed.isNotEmpty()) curPara.pendingImgRelId = embed
                        }
                    }
                    "imagedata" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inDrawing) {
                            val id = getSaxAttr(attributes, "id").ifEmpty { getSaxAttr(attributes, "relid") }
                            if (id.isNotEmpty()) curPara.pendingImgRelId = id
                        }
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (skipDepth > 0) return
                val curPara = paraStack.lastOrNull()
                if (curPara != null && curPara.inText && curPara.inRun) {
                    curPara.rText.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                if (skipDepth > 0) {
                    skipDepth--
                    return
                }
                val tag = qName.substringAfter(':')
                when (tag) {
                    "AlternateContent" -> {
                        if (altStack.isNotEmpty()) altStack.removeLast()
                    }
                    "sectPr" -> inSectPr = false
                    "tblBorders" -> tableStack.lastOrNull()?.inTblBorders = false
                    "tblPr" -> tableStack.lastOrNull()?.inTblPr = false
                    "tblGrid" -> tableStack.lastOrNull()?.inTblGrid = false
                    "trPr" -> tableStack.lastOrNull()?.currentRow?.inTrPr = false
                    "tcBorders" -> tableStack.lastOrNull()?.currentRow?.currentCell?.inTcBorders = false
                    "tcPr" -> tableStack.lastOrNull()?.currentRow?.currentCell?.inTcPr = false
                    "pBdr" -> paraStack.lastOrNull()?.inPBdr = false
                    "numPr" -> paraStack.lastOrNull()?.inNumPr = false
                    "pPr" -> paraStack.lastOrNull()?.inPPr = false
                    "rPr" -> paraStack.lastOrNull()?.inRPr = false
                    "t" -> paraStack.lastOrNull()?.inText = false
                    "drawing", "pict" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inDrawing) {
                            val relId = curPara.pendingImgRelId
                            if (relId != null && tableStack.isEmpty()) {
                                val targetPath = ctx.relsById[relId]
                                val imgBytes = targetPath?.let { ctx.mediaEntries[it] }
                                if (imgBytes != null && imgBytes.isNotEmpty()) {
                                    curPara.images.add(
                                        WordImage(
                                            fileName = targetPath.substringAfterLast('/'),
                                            bytes = imgBytes,
                                            widthPt = curPara.pendingImgWidthPt,
                                            heightPt = curPara.pendingImgHeightPt,
                                            align = curPara.align ?: TextAlignType.CENTER
                                        )
                                    )
                                }
                            }
                            curPara.inDrawing = false
                        }
                    }
                    "r" -> {
                        val curPara = paraStack.lastOrNull()
                        if (curPara != null && curPara.inRun) {
                            val resolvedStyle = ctx.resolveStyleChain(curPara.styleId)
                            val txt = curPara.rText.toString()
                            if (txt.isNotEmpty()) {
                                val effectiveBold = curPara.rBold ?: resolvedStyle.isBold
                                    ?: (curPara.style == ParagraphStyleType.HEADING_1 || curPara.style == ParagraphStyleType.HEADING_2)
                                val effectiveItalic = curPara.rItalic ?: resolvedStyle.isItalic ?: false
                                val effectiveUnderline = curPara.rUnderline ?: resolvedStyle.isUnderline ?: false
                                val effectiveSize = curPara.rSizePt ?: resolvedStyle.fontSizePt ?: curPara.style.defaultFontSizeSp.toFloat()
                                val effectiveColor = curPara.rColorHex ?: resolvedStyle.colorHex
                                val effectiveFont = curPara.rFont ?: resolvedStyle.fontFamily
                                val newRun = WordRun(
                                    text = txt,
                                    isBold = effectiveBold,
                                    isItalic = effectiveItalic,
                                    isUnderline = effectiveUnderline,
                                    isStrikethrough = curPara.rStrike ?: false,
                                    fontSizePt = effectiveSize,
                                    fontFamily = effectiveFont,
                                    colorHex = effectiveColor,
                                    highlightHex = curPara.rHighlightHex,
                                    isSuperscript = curPara.rSuper,
                                    isSubscript = curPara.rSub
                                )
                                val last = curPara.runs.lastOrNull()
                                if (last != null && last.copy(text = "") == newRun.copy(text = "")) {
                                    curPara.runs[curPara.runs.lastIndex] = last.copy(text = last.text + txt)
                                } else {
                                    curPara.runs.add(newRun)
                                }
                            }
                            curPara.inRun = false
                        }
                    }
                    "p" -> {
                        val pState = paraStack.removeLastOrNull() ?: return
                        val resolvedStyle = ctx.resolveStyleChain(pState.styleId)
                        val finalStyle = when {
                            pState.style != ParagraphStyleType.NORMAL -> pState.style
                            resolvedStyle.name.contains("heading 1", true) || resolvedStyle.name.equals("title", true) ->
                                ParagraphStyleType.HEADING_1
                            resolvedStyle.name.contains("heading 2", true) || resolvedStyle.name.contains("heading 3", true) || resolvedStyle.name.equals("subtitle", true) ->
                                ParagraphStyleType.HEADING_2
                            resolvedStyle.name.contains("list", true) -> ParagraphStyleType.BULLET
                            else -> ParagraphStyleType.NORMAL
                        }

                        var listMarker: String? = null
                        var listIndent: Float? = null
                        val numId = pState.numId
                        if (numId != null && numId != "0") {
                            val absId = ctx.numToAbstract[numId]
                            val lvl = if (absId != null) ctx.abstractLevels[absId to pState.ilvl] else null
                            val key = numId to pState.ilvl
                            val nextCount = (listCounters[key] ?: 0) + 1
                            listCounters[key] = nextCount
                            listMarker = formatListMarker(lvl?.format ?: "bullet", nextCount, pState.ilvl)
                            listIndent = lvl?.indentLeftPt ?: (20f * (pState.ilvl + 1))
                        } else if (finalStyle == ParagraphStyleType.BULLET) {
                            listMarker = "•"
                        }

                        val fullText = pState.runs.joinToString("") { it.text }
                        val firstRun = pState.runs.firstOrNull()
                        val pFontSize = (firstRun?.fontSizePt ?: resolvedStyle.fontSizePt ?: finalStyle.defaultFontSizeSp.toFloat())
                            .toInt().coerceIn(8, 72)

                        val para = WordParagraph(
                            text = fullText,
                            style = finalStyle,
                            align = pState.align ?: resolvedStyle.align ?: TextAlignType.LEFT,
                            isBold = pState.runs.any { it.isBold } || (pState.runs.isEmpty() && (resolvedStyle.isBold == true || finalStyle == ParagraphStyleType.HEADING_1 || finalStyle == ParagraphStyleType.HEADING_2)),
                            isItalic = pState.runs.any { it.isItalic } || (pState.runs.isEmpty() && resolvedStyle.isItalic == true),
                            isUnderline = pState.runs.any { it.isUnderline } || (pState.runs.isEmpty() && resolvedStyle.isUnderline == true),
                            fontSizeSp = pFontSize,
                            runs = pState.runs.toList(),
                            spacingBeforePt = pState.spacingBeforePt ?: resolvedStyle.spacingBeforePt ?: 0f,
                            spacingAfterPt = pState.spacingAfterPt ?: resolvedStyle.spacingAfterPt ?: 6f,
                            lineSpacingMult = pState.lineSpacingMult ?: resolvedStyle.lineSpacingMult ?: 1.15f,
                            indentLeftPt = pState.indentLeftPt ?: listIndent ?: resolvedStyle.indentLeftPt ?: 0f,
                            indentFirstLinePt = pState.indentFirstLinePt ?: resolvedStyle.indentFirstLinePt ?: 0f,
                            fontFamily = firstRun?.fontFamily ?: resolvedStyle.fontFamily,
                            textColorHex = firstRun?.colorHex ?: resolvedStyle.colorHex,
                            backgroundHex = pState.bgHex ?: resolvedStyle.backgroundHex,
                            bottomBorderHex = pState.bottomBorderHex ?: resolvedStyle.bottomBorderHex,
                            listMarker = listMarker
                        )

                        val curTbl = tableStack.lastOrNull()
                        val curCell = curTbl?.currentRow?.currentCell
                        val parentPara = paraStack.lastOrNull()
                        when {
                            curCell != null && (parentPara == null || curTbl.openedAtParaDepth >= paraStack.size) -> {
                                if (fullText.isNotEmpty() || (curCell.paragraphs.isEmpty() && curCell.nestedTables.isEmpty() && pState.nestedBlocks.isEmpty())) {
                                    curCell.paragraphs.add(para)
                                }
                                pState.nestedBlocks.forEach { nb ->
                                    when (nb) {
                                        is WordBlock.Paragraph -> if (nb.paragraph.text.isNotEmpty()) curCell.paragraphs.add(nb.paragraph)
                                        is WordBlock.Table -> curCell.nestedTables.add(nb.table)
                                        is WordBlock.Image -> Unit
                                    }
                                }
                            }
                            parentPara != null -> {
                                if (fullText.isNotEmpty()) {
                                    parentPara.nestedBlocks.add(WordBlock.Paragraph(para))
                                }
                                pState.nestedBlocks.forEach { parentPara.nestedBlocks.add(it) }
                                pState.images.forEach { parentPara.nestedBlocks.add(WordBlock.Image(it)) }
                            }
                            else -> {
                                if (fullText.isNotEmpty() || (pState.images.isEmpty() && pState.nestedBlocks.isEmpty())) {
                                    blocks.add(WordBlock.Paragraph(para))
                                }
                                pState.nestedBlocks.forEach { blocks.add(it) }
                                pState.images.forEach { img -> blocks.add(WordBlock.Image(img)) }
                            }
                        }
                    }
                    "tc" -> {
                        val curRow = tableStack.lastOrNull()?.currentRow
                        val curCell = curRow?.currentCell
                        if (curCell != null) {
                            curRow.cells.add(curCell)
                            curRow.currentCell = null
                        }
                    }
                    "tr" -> {
                        val curTbl = tableStack.lastOrNull()
                        val curRow = curTbl?.currentRow
                        if (curRow != null) {
                            if (curRow.cells.isNotEmpty()) {
                                val padded = mutableListOf<CellParseState>()
                                repeat(curRow.gridBefore) { padded.add(CellParseState(isSpacer = true)) }
                                padded.addAll(curRow.cells)
                                repeat(curRow.gridAfter) { padded.add(CellParseState(isSpacer = true)) }
                                curRow.cells.clear()
                                curRow.cells.addAll(padded)
                                curTbl.completedRows.add(curRow)
                            }
                            curTbl.currentRow = null
                        }
                    }
                    "tbl" -> {
                        val finishedTbl = tableStack.removeLastOrNull() ?: return
                        val builtTable = finalizeTable(finishedTbl, ctx) ?: return
                        val parentTbl = tableStack.lastOrNull()
                        val parentCell = parentTbl?.currentRow?.currentCell
                        val parentPara = paraStack.lastOrNull()
                        when {
                            parentCell != null && (parentPara == null || parentTbl.openedAtParaDepth >= paraStack.size) -> {
                                parentCell.nestedTables.add(builtTable)
                            }
                            parentPara != null -> {
                                parentPara.nestedBlocks.add(WordBlock.Table(builtTable))
                            }
                            else -> {
                                blocks.add(WordBlock.Table(builtTable))
                            }
                        }
                    }
                    "body" -> inBody = false
                }
            }
        }

        saxParser.parse(ByteArrayInputStream(xmlBytes), handler)
        return blocks to pageSetup
    }

    private fun finalizeTable(tbl: TableParseState, ctx: StylesContext): WordTable? {
        val rawRows = tbl.completedRows.filter { it.cells.isNotEmpty() }
        if (rawRows.isEmpty()) return null

        val maxCols = maxOf(
            tbl.tblColWidthsTwips.size,
            rawRows.maxOf { row -> row.cells.sumOf { it.gridSpan.coerceAtLeast(1) } }
        ).coerceAtLeast(1)

        // Resolve table borders from explicit <w:tblBorders> -> <w:tblStyle> -> default table style
        val effectiveStyleId = tbl.tblStyleId ?: ctx.defaultTableStyleId
        val styleSpec = ctx.resolveTableStyle(effectiveStyleId)
        val hasAnyExplicitBorder = tbl.borderTop != null || tbl.borderBottom != null ||
            tbl.borderLeft != null || tbl.borderRight != null ||
            tbl.borderInsideH != null || tbl.borderInsideV != null
        val fallbackBorder = when {
            effectiveStyleId.equals("TableNormal", true) || effectiveStyleId.equals("NormalTable", true) -> false
            else -> true
        }
        val sb = styleSpec?.borders ?: TableBorderSpec()
        val effTop = tbl.borderTop ?: sb.top ?: fallbackBorder
        val effBottom = tbl.borderBottom ?: sb.bottom ?: fallbackBorder
        val effLeft = tbl.borderLeft ?: sb.left ?: fallbackBorder
        val effRight = tbl.borderRight ?: sb.right ?: fallbackBorder
        val effInsideH = tbl.borderInsideH ?: sb.insideH ?: fallbackBorder
        val effInsideV = tbl.borderInsideV ?: sb.insideV ?: fallbackBorder
        val tableHasBorders = effTop || effBottom || effLeft || effRight || effInsideH || effInsideV ||
            rawRows.any { r -> r.cells.any { c -> c.borderTop == true || c.borderBottom == true || c.borderLeft == true || c.borderRight == true } }
        val tableBorderColor = tbl.borderColorHex ?: sb.colorHex
        val defaultCellBg = tbl.tblBgHex ?: styleSpec?.defaultCellBgHex

        // Compute columnWidthsPct: prefer <w:tblGrid>, fallback to cell <w:tcW> synthesis
        val colWidthsPct = computeTableColumnWidthsPct(
            tblGridTwips = tbl.tblColWidthsTwips,
            rawRows = rawRows,
            maxCols = maxCols
        )

        val rowCount = rawRows.size
        val draftRows = rawRows.mapIndexed { rIdx, row ->
            val drafts = mutableListOf<CellDraft>()
            var colCursor = 0
            row.cells.forEach { cell ->
                val span = cell.gridSpan.coerceAtLeast(1)
                val colStart = colCursor
                colCursor += span
                if (cell.isSpacer) {
                    drafts.add(
                        CellDraft(
                            colStart = colStart,
                            colSpan = span,
                            isSpacer = true,
                            paragraphs = mutableListOf(),
                            nestedTables = mutableListOf(),
                            bgHex = null,
                            vAlign = "top",
                            widthTwips = cell.widthTwips,
                            vMergeRestart = false,
                            vMergeCont = false,
                            borderTop = false,
                            borderBottom = false,
                            borderLeft = false,
                            borderRight = false,
                            borderColorHex = null
                        )
                    )
                } else {
                    val defTop = if (rIdx == 0) effTop else effInsideH
                    val defBottom = if (rIdx == rowCount - 1) effBottom else effInsideH
                    val defLeft = if (colStart == 0) effLeft else effInsideV
                    val defRight = if (colStart + span >= maxCols) effRight else effInsideV
                    drafts.add(
                        CellDraft(
                            colStart = colStart,
                            colSpan = span,
                            isSpacer = false,
                            paragraphs = cell.paragraphs.toMutableList(),
                            nestedTables = cell.nestedTables.toMutableList(),
                            bgHex = cell.bgHex ?: defaultCellBg,
                            vAlign = cell.vAlign,
                            widthTwips = cell.widthTwips,
                            vMergeRestart = cell.vMergeRestart,
                            vMergeCont = cell.vMergeCont,
                            borderTop = cell.borderTop ?: defTop,
                            borderBottom = cell.borderBottom ?: defBottom,
                            borderLeft = cell.borderLeft ?: defLeft,
                            borderRight = cell.borderRight ?: defRight,
                            borderColorHex = cell.borderColorHex ?: tableBorderColor
                        )
                    )
                }
            }
            // Pad missing trailing columns so rows never collapse visually
            while (colCursor < maxCols) {
                val colStart = colCursor
                colCursor += 1
                val defTop = if (rIdx == 0) effTop else effInsideH
                val defBottom = if (rIdx == rowCount - 1) effBottom else effInsideH
                val defLeft = if (colStart == 0) effLeft else effInsideV
                val defRight = if (colStart + 1 >= maxCols) effRight else effInsideV
                drafts.add(
                    CellDraft(
                        colStart = colStart,
                        colSpan = 1,
                        isSpacer = false,
                        paragraphs = mutableListOf(),
                        nestedTables = mutableListOf(),
                        bgHex = defaultCellBg,
                        vAlign = "top",
                        widthTwips = 0f,
                        vMergeRestart = false,
                        vMergeCont = false,
                        borderTop = defTop,
                        borderBottom = defBottom,
                        borderLeft = defLeft,
                        borderRight = defRight,
                        borderColorHex = tableBorderColor
                    )
                )
            }
            drafts
        }

        // Resolve vertical merges (vMerge) -> anchor cell gets accurate rowSpan & bottom border
        val activeAnchors = arrayOfNulls<Pair<Int, Int>>(maxCols)
        for (rIdx in draftRows.indices) {
            val row = draftRows[rIdx]
            row.forEachIndexed { cIdx, cell ->
                val startCol = cell.colStart
                val endCol = (cell.colStart + cell.colSpan).coerceAtMost(maxCols)
                when {
                    cell.vMergeCont && !cell.vMergeRestart -> {
                        val anchor = activeAnchors.getOrNull(startCol)
                        if (anchor != null) {
                            val (ar, ac) = anchor
                            val anchorCell = draftRows[ar][ac]
                            anchorCell.rowSpan = (rIdx - ar + 1).coerceAtLeast(anchorCell.rowSpan)
                            anchorCell.borderBottom = cell.borderBottom
                            // If a continuation cell unexpectedly contains non-blank text or nested tables, preserve them
                            cell.paragraphs.filter { it.text.isNotBlank() }.forEach { extraP ->
                                val trimmed = extraP.text.trim()
                                if (anchorCell.paragraphs.none { it.text.trim() == trimmed }) {
                                    anchorCell.paragraphs.add(extraP)
                                }
                            }
                            if (cell.nestedTables.isNotEmpty()) {
                                anchorCell.nestedTables.addAll(cell.nestedTables)
                            }
                        }
                        cell.isMergedContinuation = true
                    }
                    cell.vMergeRestart -> {
                        cell.isMergedContinuation = false
                        cell.rowSpan = 1
                        for (c in startCol until endCol) {
                            activeAnchors[c] = rIdx to cIdx
                        }
                    }
                    else -> {
                        cell.isMergedContinuation = false
                        cell.rowSpan = 1
                        for (c in startCol until endCol) {
                            activeAnchors[c] = null
                        }
                    }
                }
            }
        }

        val richRows = draftRows.map { row ->
            row.map { d ->
                val plain = buildString {
                    val pText = d.paragraphs.joinToString("\n") { it.text }.trimEnd()
                    append(pText)
                    if (d.nestedTables.isNotEmpty()) {
                        val nestedSummary = d.nestedTables.joinToString("\n") { nt ->
                            nt.rows.joinToString("\n") { nr -> nr.joinToString(" | ") }
                        }
                        if (nestedSummary.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append(nestedSummary)
                        }
                    }
                }
                WordTableCell(
                    text = if (d.isMergedContinuation) "" else plain,
                    paragraphs = if (d.isMergedContinuation) emptyList() else d.paragraphs.toList(),
                    nestedTables = if (d.isMergedContinuation) emptyList() else d.nestedTables.toList(),
                    align = d.paragraphs.firstOrNull()?.align ?: TextAlignType.LEFT,
                    verticalAlign = d.vAlign,
                    backgroundHex = d.bgHex,
                    colSpan = d.colSpan,
                    rowSpan = d.rowSpan,
                    isMergedContinuation = d.isMergedContinuation,
                    widthTwips = d.widthTwips,
                    borderTop = d.borderTop,
                    borderBottom = d.borderBottom,
                    borderLeft = d.borderLeft,
                    borderRight = d.borderRight,
                    borderColorHex = d.borderColorHex
                )
            }
        }

        val plainRows = richRows.map { row ->
            val texts = row.map { it.text }
            if (texts.size >= maxCols) texts.take(maxCols)
            else texts + List(maxCols - texts.size) { "" }
        }

        // Preserve tblHasBorders accuracy even when explicit borders were absent
        val finalHasBorders = if (hasAnyExplicitBorder) {
            effTop || effBottom || effLeft || effRight || effInsideH || effInsideV
        } else {
            tableHasBorders
        }

        return WordTable(
            rows = plainRows,
            richRows = richRows,
            columnWidthsPct = colWidthsPct,
            hasBorders = finalHasBorders,
            borderColorHex = tableBorderColor
        )
    }

    private fun computeTableColumnWidthsPct(
        tblGridTwips: List<Float>,
        rawRows: List<RowParseState>,
        maxCols: Int
    ): List<Float> {
        if (tblGridTwips.size == maxCols) {
            val sum = tblGridTwips.sum()
            if (sum > 0f) return tblGridTwips.map { it / sum }
        }

        val colSum = FloatArray(maxCols)
        val colCount = IntArray(maxCols)

        // Pass 1: use exact unspanned <w:tcW> cells
        rawRows.forEach { row ->
            var col = 0
            row.cells.forEach { cell ->
                val span = cell.gridSpan.coerceAtLeast(1)
                if (span == 1 && cell.widthTwips > 0f && col < maxCols) {
                    colSum[col] += cell.widthTwips
                    colCount[col]++
                }
                col += span
            }
        }

        val resolved = FloatArray(maxCols) { idx ->
            if (colCount[idx] > 0) colSum[idx] / colCount[idx] else 0f
        }

        // Pass 2: distribute spanned <w:tcW> into columns still at 0
        rawRows.forEach { row ->
            var col = 0
            row.cells.forEach { cell ->
                val span = cell.gridSpan.coerceAtLeast(1)
                if (span > 1 && cell.widthTwips > 0f && col < maxCols) {
                    val end = (col + span).coerceAtMost(maxCols)
                    var knownSum = 0f
                    var unknownCols = 0
                    for (c in col until end) {
                        if (resolved[c] > 0f) knownSum += resolved[c] else unknownCols++
                    }
                    if (unknownCols > 0) {
                        val rem = (cell.widthTwips - knownSum).coerceAtLeast(cell.widthTwips * 0.25f)
                        val share = rem / unknownCols
                        for (c in col until end) {
                            if (resolved[c] <= 0f) resolved[c] = share
                        }
                    }
                }
                col += span
            }
        }

        val positive = resolved.filter { it > 0f }
        if (positive.isEmpty()) return emptyList()
        val avg = positive.average().toFloat().coerceAtLeast(400f)
        for (i in resolved.indices) {
            if (resolved[i] <= 0f) resolved[i] = avg
        }
        val total = resolved.sum()
        return if (total > 0f) resolved.map { it / total } else emptyList()
    }

    private fun formatListMarker(format: String, index: Int, level: Int): String {
        return when (format.lowercase(Locale.US)) {
            "decimal" -> "$index."
            "lowerletter" -> "${('a' + ((index - 1) % 26))}."
            "upperletter" -> "${('A' + ((index - 1) % 26))}."
            "lowerroman" -> "${toRoman(index).lowercase(Locale.US)}."
            "upperroman" -> "${toRoman(index)}."
            else -> when (level % 3) {
                0 -> "•"
                1 -> "◦"
                else -> "▪"
            }
        }
    }

    private fun toRoman(num: Int): String {
        val values = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val syms = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        var n = num.coerceIn(1, 3999)
        val sb = StringBuilder()
        for (i in values.indices) {
            while (n >= values[i]) {
                n -= values[i]
                sb.append(syms[i])
            }
        }
        return sb.toString()
    }

    private fun parseAlignAttr(value: String): TextAlignType = when (value.lowercase(Locale.US)) {
        "center" -> TextAlignType.CENTER
        "right", "end" -> TextAlignType.RIGHT
        "both", "distribute" -> TextAlignType.JUSTIFY
        else -> TextAlignType.LEFT
    }

    internal fun normalizeColorHex(raw: String): String? {
        val cleaned = raw.trim().removePrefix("#").uppercase(Locale.US)
        if (cleaned.isEmpty() || cleaned == "AUTO" || cleaned == "TRANSPARENT" || cleaned == "NONE") return null
        return when (cleaned.length) {
            6 -> if (cleaned.all { it in '0'..'9' || it in 'A'..'F' }) "#$cleaned" else null
            8 -> if (cleaned.all { it in '0'..'9' || it in 'A'..'F' }) "#${cleaned.substring(2)}" else null
            else -> null
        }
    }

    private fun wordHighlightToHex(name: String): String? = when (name.lowercase(Locale.US)) {
        "yellow" -> "#FEF08A"
        "green" -> "#BBF7D0"
        "cyan" -> "#A5F3FC"
        "magenta" -> "#F5D0FE"
        "blue" -> "#BFDBFE"
        "red" -> "#FECACA"
        "lightgray" -> "#E2E8F0"
        "darkyellow" -> "#FDE047"
        else -> null
    }

    private fun getSaxAttr(attributes: Attributes, localName: String): String {
        for (i in 0 until attributes.length) {
            if (attributes.getQName(i).substringAfter(':') == localName) {
                return attributes.getValue(i) ?: ""
            }
        }
        return ""
    }

    fun writeDocx(document: WordDocumentModel, outputStream: OutputStream) {
        val images = document.blocks.filterIsInstance<WordBlock.Image>().map { it.image }
        val imageRels = mutableListOf<Pair<String, WordImage>>()
        images.forEachIndexed { idx, img ->
            val ext = img.fileName.substringAfterLast('.', "png").lowercase(Locale.US).ifEmpty { "png" }
            val mediaName = "media/image${idx + 1}.$ext"
            imageRels.add("rImg${idx + 1}" to img.copy(fileName = mediaName))
        }

        ZipOutputStream(outputStream).use { zos ->
            writeZipEntry(zos, "[Content_Types].xml", CONTENT_TYPES_XML)
            writeZipEntry(zos, "_rels/.rels", ROOT_RELS_XML)
            writeZipEntry(zos, "word/_rels/document.xml.rels", buildWordRelsXml(imageRels))
            writeZipEntry(zos, "word/styles.xml", STYLES_XML)
            imageRels.forEach { (_, img) ->
                if (img.bytes.isNotEmpty()) {
                    zos.putNextEntry(ZipEntry("word/${img.fileName}"))
                    zos.write(img.bytes)
                    zos.closeEntry()
                }
            }
            writeZipEntry(zos, "word/document.xml", buildDocumentXml(document, imageRels))
        }
    }

    fun exportToPlainText(document: WordDocumentModel): String {
        return buildString {
            document.blocks.forEach { block ->
                when (block) {
                    is WordBlock.Paragraph -> {
                        val p = block.paragraph
                        when (p.style) {
                            ParagraphStyleType.HEADING_1 -> appendLine("# ${p.text}")
                            ParagraphStyleType.HEADING_2 -> appendLine("## ${p.text}")
                            ParagraphStyleType.BULLET -> appendLine("${p.listMarker ?: "•"} ${p.text}")
                            ParagraphStyleType.NORMAL -> appendLine(p.text)
                        }
                    }
                    is WordBlock.Table -> appendTablePlainText(this, block.table)
                    is WordBlock.Image -> appendLine("[Hình ảnh: ${block.image.fileName}]")
                }
            }
        }.trimEnd()
    }

    private fun appendTablePlainText(sb: StringBuilder, table: WordTable) {
        val rich = table.effectiveRichRows()
        if (rich.isNotEmpty()) {
            rich.forEach { row ->
                val parts = row.filterNot { it.isMergedContinuation }.map { cell ->
                    val nested = cell.nestedTables.joinToString(" ; ") { nt ->
                        nt.rows.joinToString(" / ") { nr -> nr.joinToString(" | ") }
                    }
                    if (nested.isNotEmpty() && cell.text.isNotEmpty()) "${cell.text} [$nested]"
                    else if (nested.isNotEmpty()) nested
                    else cell.text
                }
                sb.appendLine(parts.joinToString(" | "))
            }
        } else {
            table.rows.forEach { row ->
                sb.appendLine(row.joinToString(" | "))
            }
        }
    }

    private fun buildDocumentXml(
        document: WordDocumentModel,
        imageRels: List<Pair<String, WordImage>>
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append(
            """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" """ +
                """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" """ +
                """xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" """ +
                """xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" """ +
                """xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">"""
        )
        sb.append("<w:body>")

        var imgCursor = 0
        document.blocks.forEach { block ->
            when (block) {
                is WordBlock.Paragraph -> appendParagraphXml(sb, block.paragraph)
                is WordBlock.Table -> appendTableXml(sb, block.table)
                is WordBlock.Image -> {
                    val relPair = imageRels.getOrNull(imgCursor++)
                    if (relPair != null) {
                        appendImageXml(sb, relPair.first, block.image, imgCursor)
                    }
                }
            }
        }

        val ps = document.pageSetup
        val wTwips = (ps.pageWidthPt * 20f).toInt().coerceAtLeast(3000)
        val hTwips = (ps.pageHeightPt * 20f).toInt().coerceAtLeast(3000)
        val mTop = (ps.marginTopPt * 20f).toInt()
        val mRight = (ps.marginRightPt * 20f).toInt()
        val mBottom = (ps.marginBottomPt * 20f).toInt()
        val mLeft = (ps.marginLeftPt * 20f).toInt()
        sb.append(
            """<w:sectPr><w:pgSz w:w="$wTwips" w:h="$hTwips"/><w:pgMar w:top="$mTop" w:right="$mRight" w:bottom="$mBottom" w:left="$mLeft"/></w:sectPr>"""
        )
        sb.append("</w:body></w:document>")
        return sb.toString()
    }

    private fun appendParagraphXml(sb: StringBuilder, p: WordParagraph) {
        sb.append("<w:p>")
        sb.append("<w:pPr>")
        when (p.style) {
            ParagraphStyleType.HEADING_1 -> sb.append("""<w:pStyle w:val="Heading1"/>""")
            ParagraphStyleType.HEADING_2 -> sb.append("""<w:pStyle w:val="Heading2"/>""")
            ParagraphStyleType.BULLET -> sb.append("""<w:pStyle w:val="ListParagraph"/>""")
            ParagraphStyleType.NORMAL -> Unit
        }
        val jcVal = when (p.align) {
            TextAlignType.LEFT -> "left"
            TextAlignType.CENTER -> "center"
            TextAlignType.RIGHT -> "right"
            TextAlignType.JUSTIFY -> "both"
        }
        sb.append("""<w:jc w:val="$jcVal"/>""")
        val beforeTwips = (p.spacingBeforePt * 20f).toInt().coerceAtLeast(0)
        val afterTwips = (p.spacingAfterPt * 20f).toInt().coerceAtLeast(0)
        val lineAuto = (p.lineSpacingMult * 240f).toInt().coerceIn(240, 600)
        sb.append("""<w:spacing w:before="$beforeTwips" w:after="$afterTwips" w:line="$lineAuto" w:lineRule="auto"/>""")
        if (p.indentLeftPt > 0f || p.indentFirstLinePt > 0f) {
            val lTw = (p.indentLeftPt * 20f).toInt()
            val fTw = (p.indentFirstLinePt * 20f).toInt()
            sb.append("""<w:ind w:left="$lTw" w:firstLine="$fTw"/>""")
        }
        p.backgroundHex?.removePrefix("#")?.let { fill ->
            sb.append("""<w:shd w:val="clear" w:color="auto" w:fill="$fill"/>""")
        }
        p.bottomBorderHex?.removePrefix("#")?.let { col ->
            sb.append("""<w:pBdr><w:bottom w:val="single" w:sz="6" w:space="4" w:color="$col"/></w:pBdr>""")
        }
        sb.append("</w:pPr>")

        val runsToWrite = if (p.runs.isNotEmpty() && p.runs.joinToString("") { it.text } == p.text) {
            p.runs
        } else {
            p.effectiveRuns()
        }

        runsToWrite.forEachIndexed { rIndex, run ->
            val prefix = if (rIndex == 0 && p.style == ParagraphStyleType.BULLET && !run.text.startsWith("• ")) "• " else ""
            sb.append("<w:r><w:rPr>")
            run.fontFamily?.let { ff ->
                sb.append("""<w:rFonts w:ascii="${escapeXml(ff)}" w:hAnsi="${escapeXml(ff)}"/>""")
            }
            if (run.isBold || p.style == ParagraphStyleType.HEADING_1 || p.style == ParagraphStyleType.HEADING_2) sb.append("<w:b/>")
            if (run.isItalic) sb.append("<w:i/>")
            if (run.isUnderline) sb.append("""<w:u w:val="single"/>""")
            if (run.isStrikethrough) sb.append("<w:strike/>")
            run.colorHex?.removePrefix("#")?.let { hex -> sb.append("""<w:color w:val="$hex"/>""") }
            run.highlightHex?.removePrefix("#")?.let { hex -> sb.append("""<w:shd w:val="clear" w:color="auto" w:fill="$hex"/>""") }
            val halfPt = ((run.fontSizePt ?: p.fontSizeSp.toFloat()).coerceIn(8f, 72f) * 2f).toInt()
            sb.append("""<w:sz w:val="$halfPt"/><w:szCs w:val="$halfPt"/>""")
            sb.append("</w:rPr>")

            val lines = (prefix + run.text).split("\n")
            lines.forEachIndexed { idx, line ->
                if (idx > 0) sb.append("<w:br/>")
                sb.append("""<w:t xml:space="preserve">""").append(escapeXml(line)).append("</w:t>")
            }
            sb.append("</w:r>")
        }
        sb.append("</w:p>")
    }

    private fun appendTableXml(sb: StringBuilder, table: WordTable, tableWidthTwips: Int = 9000) {
        sb.append("<w:tbl>")
        val borderColor = table.borderColorHex?.removePrefix("#") ?: "CBD5E1"
        val richRows = table.effectiveRichRows()
        val hasTop = table.hasBorders && (richRows.firstOrNull()?.any { it.borderTop } ?: true)
        val hasBottom = table.hasBorders && (richRows.lastOrNull()?.any { it.borderBottom } ?: true)
        val hasLeft = table.hasBorders && (richRows.any { it.firstOrNull()?.borderLeft == true })
        val hasRight = table.hasBorders && (richRows.any { it.lastOrNull()?.borderRight == true })
        val hasInsideH = table.hasBorders && (richRows.size <= 1 || richRows.dropLast(1).any { row -> row.any { it.borderBottom } })
        val hasInsideV = table.hasBorders && (richRows.any { row -> row.size <= 1 || row.dropLast(1).any { it.borderRight } })

        fun bVal(on: Boolean) = if (on) "single" else "none"
        sb.append(
            """<w:tblPr><w:tblW w:w="$tableWidthTwips" w:type="dxa"/><w:tblBorders>""" +
                """<w:top w:val="${bVal(hasTop)}" w:sz="4" w:space="0" w:color="$borderColor"/>""" +
                """<w:left w:val="${bVal(hasLeft)}" w:sz="4" w:space="0" w:color="$borderColor"/>""" +
                """<w:bottom w:val="${bVal(hasBottom)}" w:sz="4" w:space="0" w:color="$borderColor"/>""" +
                """<w:right w:val="${bVal(hasRight)}" w:sz="4" w:space="0" w:color="$borderColor"/>""" +
                """<w:insideH w:val="${bVal(hasInsideH)}" w:sz="4" w:space="0" w:color="$borderColor"/>""" +
                """<w:insideV w:val="${bVal(hasInsideV)}" w:sz="4" w:space="0" w:color="$borderColor"/>""" +
                """</w:tblBorders></w:tblPr>"""
        )
        if (table.columnWidthsPct.isNotEmpty()) {
            sb.append("<w:tblGrid>")
            table.columnWidthsPct.forEach { pct ->
                sb.append("""<w:gridCol w:w="${(pct * tableWidthTwips).toInt().coerceAtLeast(300)}"/>""")
            }
            sb.append("</w:tblGrid>")
        }

        richRows.forEach { row ->
            sb.append("<w:tr>")
            row.forEach { cell ->
                sb.append("<w:tc><w:tcPr>")
                if (cell.widthTwips > 0f) {
                    sb.append("""<w:tcW w:w="${cell.widthTwips.toInt()}" w:type="dxa"/>""")
                }
                if (cell.colSpan > 1) sb.append("""<w:gridSpan w:val="${cell.colSpan}"/>""")
                if (cell.isMergedContinuation) {
                    sb.append("""<w:vMerge/>""")
                } else if (cell.rowSpan > 1) {
                    sb.append("""<w:vMerge w:val="restart"/>""")
                }
                if (!cell.verticalAlign.equals("top", true)) {
                    sb.append("""<w:vAlign w:val="${escapeXml(cell.verticalAlign)}"/>""")
                }
                val cellBordersNeedOverride = !cell.borderTop || !cell.borderBottom || !cell.borderLeft || !cell.borderRight
                if (table.hasBorders && cellBordersNeedOverride || cell.borderColorHex != null) {
                    val cCol = cell.borderColorHex?.removePrefix("#") ?: borderColor
                    sb.append("<w:tcBorders>")
                    sb.append("""<w:top w:val="${bVal(cell.borderTop)}" w:sz="4" w:space="0" w:color="$cCol"/>""")
                    sb.append("""<w:left w:val="${bVal(cell.borderLeft)}" w:sz="4" w:space="0" w:color="$cCol"/>""")
                    sb.append("""<w:bottom w:val="${bVal(cell.borderBottom)}" w:sz="4" w:space="0" w:color="$cCol"/>""")
                    sb.append("""<w:right w:val="${bVal(cell.borderRight)}" w:sz="4" w:space="0" w:color="$cCol"/>""")
                    sb.append("</w:tcBorders>")
                }
                cell.backgroundHex?.removePrefix("#")?.let { fill ->
                    sb.append("""<w:shd w:val="clear" w:color="auto" w:fill="$fill"/>""")
                }
                sb.append("</w:tcPr>")
                if (cell.isMergedContinuation) {
                    sb.append("<w:p/>")
                } else {
                    cell.effectiveParagraphs().forEach { cp ->
                        appendParagraphXml(sb, cp)
                    }
                    if (cell.nestedTables.isNotEmpty()) {
                        cell.nestedTables.forEach { nt ->
                            appendTableXml(sb, nt, (tableWidthTwips / 2).coerceAtLeast(2400))
                        }
                        // Word requires a trailing <w:p> inside <w:tc> after nested <w:tbl>
                        sb.append("<w:p/>")
                    }
                }
                sb.append("</w:tc>")
            }
            sb.append("</w:tr>")
        }
        sb.append("</w:tbl>")
    }

    private fun appendImageXml(sb: StringBuilder, relId: String, image: WordImage, idNum: Int) {
        val cx = (image.widthPt * 12700f).toLong().coerceAtLeast(127000L)
        val cy = (image.heightPt * 12700f).toLong().coerceAtLeast(127000L)
        val jc = when (image.align) {
            TextAlignType.CENTER -> "center"
            TextAlignType.RIGHT -> "right"
            else -> "left"
        }
        sb.append("""<w:p><w:pPr><w:jc w:val="$jc"/></w:pPr><w:r><w:drawing>""")
        sb.append("""<wp:inline><wp:extent cx="$cx" cy="$cy"/><wp:docPr id="$idNum" name="Picture $idNum"/>""")
        sb.append("""<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">""")
        sb.append("""<pic:pic><pic:nvPicPr><pic:cNvPr id="$idNum" name="Picture $idNum"/><pic:cNvPicPr/></pic:nvPicPr>""")
        sb.append("""<pic:blipFill><a:blip r:embed="$relId"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>""")
        sb.append("""<pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>""")
        sb.append("""</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>""")
    }

    private fun buildWordRelsXml(imageRels: List<Pair<String, WordImage>>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        append("""<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        imageRels.forEach { (rId, img) ->
            append("""<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="${img.fileName}"/>""")
        }
        append("</Relationships>")
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    internal fun escapeXml(text: String): String = buildString(text.length) {
        for (ch in text) {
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

    private const val CONTENT_TYPES_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Default Extension="png" ContentType="image/png"/>
  <Default Extension="jpg" ContentType="image/jpeg"/>
  <Default Extension="jpeg" ContentType="image/jpeg"/>
  <Default Extension="webp" ContentType="image/webp"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>"""

    private const val ROOT_RELS_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

    private const val STYLES_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
    <w:name w:val="Normal"/>
    <w:rPr><w:sz w:val="24"/><w:szCs w:val="24"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading1">
    <w:name w:val="heading 1"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr><w:spacing w:before="240" w:after="120"/></w:pPr>
    <w:rPr><w:b/><w:sz w:val="40"/><w:szCs w:val="40"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading2">
    <w:name w:val="heading 2"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr><w:spacing w:before="200" w:after="80"/></w:pPr>
    <w:rPr><w:b/><w:sz w:val="32"/><w:szCs w:val="32"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="ListParagraph">
    <w:name w:val="List Paragraph"/>
    <w:basedOn w:val="Normal"/>
    <w:pPr><w:ind w:left="720"/></w:pPr>
  </w:style>
</w:styles>"""
}
