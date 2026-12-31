package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import com.example.domain.model.ExcelWorkbookModel
import com.example.domain.model.ParagraphStyleType
import com.example.domain.model.PrintOptions
import com.example.domain.model.TextAlignType
import com.example.domain.model.WordBlock
import com.example.domain.model.WordDocumentModel
import com.example.domain.model.WordParagraph
import com.example.domain.model.WordTable
import com.example.domain.model.WordTableCell
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Locale
import kotlin.math.ceil

object PdfExporter {

    fun exportWordToPdfBytes(
        document: WordDocumentModel,
        options: PrintOptions = PrintOptions()
    ): ByteArray {
        val out = ByteArrayOutputStream()
        exportWordToPdf(document, out, options)
        return out.toByteArray()
    }

    fun exportWordToPdf(
        document: WordDocumentModel,
        outputStream: OutputStream,
        options: PrintOptions = PrintOptions()
    ) {
        val pageWidth = if (options.landscape) options.paperSize.heightPt else options.paperSize.widthPt
        val pageHeight = if (options.landscape) options.paperSize.widthPt else options.paperSize.heightPt
        val marginLeft = document.pageSetup.marginLeftPt.coerceIn(28f, 110f)
        val marginRight = document.pageSetup.marginRightPt.coerceIn(28f, 110f)
        val marginTop = document.pageSetup.marginTopPt.coerceIn(32f, 110f)
        val marginBottom = document.pageSetup.marginBottomPt.coerceIn(32f, 110f)
        val contentWidth = (pageWidth - marginLeft - marginRight).toInt().coerceAtLeast(100)
        val maxY = pageHeight - marginBottom

        val pdf = PdfDocument()
        var pageNumber = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas = page.canvas
        var currentY = marginTop

        fun newPage() {
            drawFooter(canvas, pageWidth, pageHeight, pageNumber, document.footerText)
            pdf.finishPage(page)
            pageNumber++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = page.canvas
            currentY = marginTop
        }

        document.blocks.forEach { block ->
            when (block) {
                is WordBlock.Paragraph -> {
                    val p = block.paragraph
                    val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = parseAndroidColor(p.textColorHex, Color.parseColor("#111827"))
                        textSize = p.fontSizeSp.toFloat() * 0.92f
                        typeface = resolveTypeface(p.fontFamily, p.isBold, p.isItalic)
                        isUnderlineText = p.isUnderline
                    }
                    val alignment = when (p.align) {
                        TextAlignType.CENTER -> Layout.Alignment.ALIGN_CENTER
                        TextAlignType.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                        else -> Layout.Alignment.ALIGN_NORMAL
                    }
                    val indentPx = p.indentLeftPt.coerceIn(0f, 120f)
                    val availWidth = (contentWidth - indentPx.toInt()).coerceAtLeast(80)
                    val spanned = buildSpannedParagraph(p)
                    val layout = StaticLayout.Builder.obtain(spanned, 0, spanned.length, basePaint, availWidth)
                        .setAlignment(alignment)
                        .setLineSpacing(2f, p.lineSpacingMult)
                        .build()

                    val blockHeight = layout.height.toFloat()
                    currentY += p.spacingBeforePt.coerceAtLeast(0f)
                    if (currentY + blockHeight > maxY && currentY > marginTop + 10f) {
                        newPage()
                    }
                    canvas.save()
                    canvas.translate(marginLeft + indentPx, currentY)
                    layout.draw(canvas)
                    canvas.restore()
                    currentY += blockHeight + p.spacingAfterPt.coerceAtLeast(3f)
                }
                is WordBlock.Table -> {
                    currentY = drawPdfWordTable(
                        table = block.table,
                        startX = marginLeft,
                        tableWidth = contentWidth.toFloat(),
                        startY = currentY,
                        maxY = maxY,
                        allowPageBreaks = true,
                        canvasProvider = { canvas },
                        onNewPage = {
                            newPage()
                            canvas
                        }
                    ) + 10f
                }
                is WordBlock.Image -> {
                    val bmp: Bitmap? = runCatching {
                        BitmapFactory.decodeByteArray(block.image.bytes, 0, block.image.bytes.size)
                    }.getOrNull()
                    if (bmp != null) {
                        val drawW = block.image.widthPt.coerceIn(24f, contentWidth.toFloat())
                        val aspect = if (block.image.widthPt > 0f) block.image.heightPt / block.image.widthPt else 0.75f
                        val drawH = (drawW * aspect).coerceAtMost(maxY - marginTop)
                        if (currentY + drawH > maxY && currentY > marginTop + 10f) {
                            newPage()
                        }
                        val left = when (block.image.align) {
                            TextAlignType.RIGHT -> marginLeft + contentWidth - drawW
                            TextAlignType.CENTER -> marginLeft + (contentWidth - drawW) / 2f
                            else -> marginLeft
                        }
                        canvas.drawBitmap(bmp, null, RectF(left, currentY, left + drawW, currentY + drawH), null)
                        currentY += drawH + 8f
                    }
                }
            }
        }

        drawFooter(canvas, pageWidth, pageHeight, pageNumber, document.footerText)
        pdf.finishPage(page)
        pdf.writeTo(outputStream)
        pdf.close()
    }

    private data class PdfGridCell(
        val rowIdx: Int,
        val colStart: Int,
        val colSpan: Int,
        val rowSpan: Int,
        val relX: Float,
        val width: Float,
        val cell: WordTableCell,
        val paraLayouts: List<Pair<StaticLayout, Float>>,
        val nestedTableHeights: List<Float>,
        val contentHeight: Float
    )

    private fun measurePdfCell(
        cell: WordTableCell,
        relX: Float,
        cellW: Float,
        rowIdx: Int,
        colStart: Int,
        rowCount: Int,
        cellPadding: Float
    ): PdfGridCell {
        val innerW = (cellW - cellPadding * 2).toInt().coerceAtLeast(18)
        val paraLayouts = mutableListOf<Pair<StaticLayout, Float>>()
        var contentH = 0f
        if (!cell.isMergedContinuation) {
            val paras = cell.effectiveParagraphs()
            paras.forEach { p ->
                val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = parseAndroidColor(p.textColorHex, Color.parseColor("#111827"))
                    textSize = (p.fontSizeSp * 0.9f).coerceIn(6f, 30f)
                    typeface = resolveTypeface(
                        p.fontFamily,
                        p.isBold || (rowIdx == 0 && p.runs.none { !it.isBold }),
                        p.isItalic
                    )
                }
                val spanned = buildSpannedParagraph(p)
                val align = when (p.align) {
                    TextAlignType.CENTER -> Layout.Alignment.ALIGN_CENTER
                    TextAlignType.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                    else -> Layout.Alignment.ALIGN_NORMAL
                }
                val layout = StaticLayout.Builder.obtain(spanned, 0, spanned.length, basePaint, innerW)
                    .setAlignment(align)
                    .setLineSpacing(1f, p.lineSpacingMult.coerceIn(1.0f, 1.5f))
                    .build()
                val after = (p.spacingAfterPt * 0.4f).coerceIn(0f, 6f)
                paraLayouts.add(layout to after)
                contentH += layout.height + after
            }
        }
        val nestedHeights = if (!cell.isMergedContinuation && cell.nestedTables.isNotEmpty()) {
            cell.nestedTables.map { nt ->
                val h = measurePdfTableHeight(nt, (cellW - cellPadding * 2).coerceAtLeast(36f))
                contentH += h + 3f
                h
            }
        } else emptyList()

        return PdfGridCell(
            rowIdx = rowIdx,
            colStart = colStart,
            colSpan = cell.colSpan.coerceAtLeast(1),
            rowSpan = cell.rowSpan.coerceAtLeast(1).coerceAtMost((rowCount - rowIdx).coerceAtLeast(1)),
            relX = relX,
            width = cellW,
            cell = cell,
            paraLayouts = paraLayouts,
            nestedTableHeights = nestedHeights,
            contentHeight = contentH
        )
    }

    private fun measurePdfTableHeight(table: WordTable, tableWidth: Float): Float {
        val richRows = table.effectiveRichRows()
        if (richRows.isEmpty()) return 0f
        val rowCount = richRows.size
        val colCount = maxOf(
            richRows.maxOf { r -> r.sumOf { it.colSpan.coerceAtLeast(1) } },
            table.columnWidthsPct.size
        ).coerceAtLeast(1)
        val colPcts = if (table.columnWidthsPct.size == colCount && table.columnWidthsPct.sum() > 0f) {
            val s = table.columnWidthsPct.sum()
            table.columnWidthsPct.map { it / s }
        } else {
            List(colCount) { 1f / colCount }
        }
        val cellPadding = 4f
        val allCells = ArrayList<PdfGridCell>()
        val rowHeights = FloatArray(rowCount) { 14f + cellPadding * 2 }

        richRows.forEachIndexed { rIdx, row ->
            var xCursor = 0f
            var colIdx = 0
            row.forEach { cell ->
                val span = cell.colSpan.coerceAtLeast(1)
                val cellW = (0 until span).sumOf { off ->
                    colPcts.getOrElse(colIdx + off) { 1f / colCount }.toDouble()
                }.toFloat() * tableWidth
                val measured = measurePdfCell(cell, xCursor, cellW, rIdx, colIdx, rowCount, cellPadding)
                allCells.add(measured)
                if (!cell.isMergedContinuation && measured.rowSpan == 1) {
                    rowHeights[rIdx] = maxOf(rowHeights[rIdx], measured.contentHeight + cellPadding * 2)
                }
                xCursor += cellW
                colIdx += span
            }
        }
        allCells.forEach { mc ->
            if (!mc.cell.isMergedContinuation && mc.rowSpan > 1) {
                val rEnd = (mc.rowIdx + mc.rowSpan).coerceAtMost(rowCount)
                val curH = (mc.rowIdx until rEnd).sumOf { rowHeights[it].toDouble() }.toFloat()
                val extra = mc.contentHeight + cellPadding * 2 - curH
                if (extra > 0f) {
                    val add = extra / (rEnd - mc.rowIdx)
                    for (r in mc.rowIdx until rEnd) rowHeights[r] += add
                }
            }
        }
        return rowHeights.sum()
    }

    private fun drawPdfWordTable(
        table: WordTable,
        startX: Float,
        tableWidth: Float,
        startY: Float,
        maxY: Float,
        allowPageBreaks: Boolean,
        canvasProvider: () -> Canvas,
        onNewPage: () -> Canvas
    ): Float {
        val richRows = table.effectiveRichRows()
        if (richRows.isEmpty()) return startY
        val rowCount = richRows.size
        val colCount = maxOf(
            richRows.maxOf { r -> r.sumOf { it.colSpan.coerceAtLeast(1) } },
            table.columnWidthsPct.size
        ).coerceAtLeast(1)
        val colPcts = if (table.columnWidthsPct.size == colCount && table.columnWidthsPct.sum() > 0f) {
            val s = table.columnWidthsPct.sum()
            table.columnWidthsPct.map { it / s }
        } else {
            List(colCount) { 1f / colCount }
        }

        val cellPadding = 5f
        val rowsMeasured = ArrayList<List<PdfGridCell>>(rowCount)
        val rowHeights = FloatArray(rowCount) { 14f + cellPadding * 2 }

        richRows.forEachIndexed { rIdx, row ->
            var xCursor = 0f
            var colIdx = 0
            val rowList = ArrayList<PdfGridCell>(row.size)
            row.forEach { cell ->
                val span = cell.colSpan.coerceAtLeast(1)
                val cellW = (0 until span).sumOf { off ->
                    colPcts.getOrElse(colIdx + off) { 1f / colCount }.toDouble()
                }.toFloat() * tableWidth
                val measured = measurePdfCell(cell, xCursor, cellW, rIdx, colIdx, rowCount, cellPadding)
                rowList.add(measured)
                if (!cell.isMergedContinuation && measured.rowSpan == 1) {
                    rowHeights[rIdx] = maxOf(rowHeights[rIdx], measured.contentHeight + cellPadding * 2)
                }
                xCursor += cellW
                colIdx += span
            }
            rowsMeasured.add(rowList)
        }

        rowsMeasured.flatten().forEach { mc ->
            if (!mc.cell.isMergedContinuation && mc.rowSpan > 1) {
                val rEnd = (mc.rowIdx + mc.rowSpan).coerceAtMost(rowCount)
                val curH = (mc.rowIdx until rEnd).sumOf { rowHeights[it].toDouble() }.toFloat()
                val extra = mc.contentHeight + cellPadding * 2 - curH
                if (extra > 0f) {
                    val add = extra / (rEnd - mc.rowIdx)
                    for (r in mc.rowIdx until rEnd) rowHeights[r] += add
                }
            }
        }

        // Track anchor cell by (rowIdx, colStart) so continuation slices match anchor background & side borders
        val anchorLookup = HashMap<Pair<Int, Int>, PdfGridCell>()
        rowsMeasured.forEach { rList ->
            rList.forEach { mc ->
                if (!mc.cell.isMergedContinuation) {
                    for (rOff in 0 until mc.rowSpan) {
                        anchorLookup[(mc.rowIdx + rOff) to mc.colStart] = mc
                    }
                }
            }
        }

        var currentY = startY
        var canvas = canvasProvider()
        val startMinTop = 36f

        for (rIdx in 0 until rowCount) {
            val rowH = rowHeights[rIdx]
            if (allowPageBreaks && currentY + rowH > maxY && currentY > startMinTop + 20f) {
                canvas = onNewPage()
                currentY = startMinTop
            }

            rowsMeasured[rIdx].forEach { mc ->
                val cell = mc.cell
                val left = startX + mc.relX
                val cellW = mc.width
                val anchor = if (cell.isMergedContinuation) anchorLookup[rIdx to mc.colStart] else mc
                val effectiveBg = anchor?.cell?.backgroundHex ?: cell.backgroundHex
                val effectiveBorderCol = anchor?.cell?.borderColorHex ?: cell.borderColorHex ?: table.borderColorHex

                parseAndroidColorOrNull(effectiveBg)?.let { bg ->
                    val fillPaint = Paint().apply { color = bg; style = Paint.Style.FILL }
                    canvas.drawRect(left, currentY, left + cellW, currentY + rowH, fillPaint)
                }

                val bPaint = Paint().apply {
                    color = parseAndroidColor(effectiveBorderCol, Color.parseColor("#94A3B8"))
                    style = Paint.Style.STROKE
                    strokeWidth = 0.7f
                }

                val isFirstMergedRow = !cell.isMergedContinuation
                val isLastMergedRow = if (anchor != null) (rIdx == anchor.rowIdx + anchor.rowSpan - 1) else true

                if (isFirstMergedRow && cell.borderTop) {
                    canvas.drawLine(left, currentY, left + cellW, currentY, bPaint)
                }
                if (isLastMergedRow && (anchor?.cell?.borderBottom ?: cell.borderBottom)) {
                    canvas.drawLine(left, currentY + rowH, left + cellW, currentY + rowH, bPaint)
                }
                if (anchor?.cell?.borderLeft ?: cell.borderLeft) {
                    canvas.drawLine(left, currentY, left, currentY + rowH, bPaint)
                }
                if (anchor?.cell?.borderRight ?: cell.borderRight) {
                    canvas.drawLine(left + cellW, currentY, left + cellW, currentY + rowH, bPaint)
                }

                if (!cell.isMergedContinuation) {
                    val totalSpanH = (rIdx until (rIdx + mc.rowSpan).coerceAtMost(rowCount))
                        .sumOf { rowHeights[it].toDouble() }.toFloat()
                    val vOffset = when (cell.verticalAlign.lowercase(Locale.US)) {
                        "center" -> ((totalSpanH - cellPadding * 2 - mc.contentHeight) / 2f).coerceAtLeast(0f)
                        "bottom" -> (totalSpanH - cellPadding * 2 - mc.contentHeight).coerceAtLeast(0f)
                        else -> 0f
                    }
                    var innerY = currentY + cellPadding + vOffset
                    mc.paraLayouts.forEach { (layout, after) ->
                        canvas.save()
                        canvas.translate(left + cellPadding, innerY)
                        layout.draw(canvas)
                        canvas.restore()
                        innerY += layout.height + after
                    }
                    cell.nestedTables.forEach { nestedTbl ->
                        innerY = drawPdfWordTable(
                            table = nestedTbl,
                            startX = left + cellPadding,
                            tableWidth = (cellW - cellPadding * 2).coerceAtLeast(36f),
                            startY = innerY,
                            maxY = maxY,
                            allowPageBreaks = false,
                            canvasProvider = { canvas },
                            onNewPage = { canvas }
                        ) + 3f
                    }
                }
            }
            currentY += rowH
        }
        return currentY
    }

    private fun buildSpannedParagraph(p: WordParagraph): CharSequence {
        val sb = SpannableStringBuilder()
        val marker = p.listMarker ?: if (p.style == ParagraphStyleType.BULLET) "•" else null
        if (marker != null) {
            sb.append("$marker  ")
        }
        val runs = p.effectiveRuns()
        if (runs.isEmpty() || runs.all { it.text.isEmpty() }) {
            sb.append(" ")
            return sb
        }
        runs.forEach { run ->
            val start = sb.length
            sb.append(run.text)
            val end = sb.length
            if (end > start) {
                val styleFlag = when {
                    run.isBold && run.isItalic -> Typeface.BOLD_ITALIC
                    run.isBold -> Typeface.BOLD
                    run.isItalic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
                sb.setSpan(StyleSpan(styleFlag), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (run.isUnderline) sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (run.isStrikethrough) sb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                run.fontSizePt?.let { sz ->
                    sb.setSpan(AbsoluteSizeSpan((sz * 0.92f).toInt().coerceAtLeast(6), false), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                parseAndroidColorOrNull(run.colorHex)?.let { col ->
                    sb.setSpan(ForegroundColorSpan(col), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                parseAndroidColorOrNull(run.highlightHex)?.let { bg ->
                    sb.setSpan(BackgroundColorSpan(bg), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                val ffLower = (run.fontFamily ?: p.fontFamily)?.lowercase(Locale.US).orEmpty()
                if (ffLower.contains("times") || ffLower.contains("georgia") || ffLower.contains("cambria")) {
                    sb.setSpan(TypefaceSpan("serif"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else if (ffLower.contains("consolas") || ffLower.contains("courier")) {
                    sb.setSpan(TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
        return sb
    }

    fun exportExcelToPdfBytes(
        workbook: ExcelWorkbookModel,
        options: PrintOptions = PrintOptions(landscape = true)
    ): ByteArray {
        val out = ByteArrayOutputStream()
        exportExcelToPdf(workbook, out, options)
        return out.toByteArray()
    }

    fun exportExcelToPdf(
        workbook: ExcelWorkbookModel,
        outputStream: OutputStream,
        options: PrintOptions = PrintOptions(landscape = true)
    ) {
        val pageWidth = if (options.landscape) options.paperSize.heightPt else options.paperSize.widthPt
        val pageHeight = if (options.landscape) options.paperSize.widthPt else options.paperSize.heightPt
        val margin = 34f
        val usableWidth = pageWidth - margin * 2
        val rowHeight = 20f
        val maxRowsPerPage = ((pageHeight - margin * 2 - 48f) / rowHeight).toInt().coerceAtLeast(5)

        val pdf = PdfDocument()
        var pageNumber = 1

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#123360")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headerBgPaint = Paint().apply {
            color = Color.parseColor("#E6F4EE")
            style = Paint.Style.FILL
        }
        val gridPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 0.6f
        }
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 9.5f
        }

        workbook.sheets.forEach { sheet ->
            val maxRow = maxOf(
                sheet.cells.keys.maxOfOrNull { it.first } ?: 0,
                sheet.mergedRanges.maxOfOrNull { it.endRow } ?: 0
            ).coerceAtLeast(0)
            val maxCol = maxOf(
                sheet.cells.keys.maxOfOrNull { it.second } ?: 0,
                sheet.mergedRanges.maxOfOrNull { it.endCol } ?: 0
            ).coerceAtLeast(0)
            val colsPerPage = 7
            val colPages = ceil((maxCol + 1).toDouble() / colsPerPage).toInt().coerceAtLeast(1)
            val rowPages = ceil((maxRow + 1).toDouble() / maxRowsPerPage).toInt().coerceAtLeast(1)

            for (cp in 0 until colPages) {
                val startCol = cp * colsPerPage
                val endCol = minOf(maxCol, startCol + colsPerPage - 1)
                val colWeights = (startCol..endCol).map { sheet.getColumnWidthDp(it) }
                val totalWeight = colWeights.sum().coerceAtLeast(1f)
                val colWidthsPt = colWeights.map { (it / totalWeight) * usableWidth }

                for (rp in 0 until rowPages) {
                    val startRow = rp * maxRowsPerPage
                    val endRow = minOf(maxRow, startRow + maxRowsPerPage - 1)

                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                    val canvas = page.canvas

                    canvas.drawText(
                        "${workbook.title} — ${sheet.name}",
                        margin,
                        margin + 12f,
                        titlePaint
                    )
                    var y = margin + 26f

                    // Column header bar (A, B, C...)
                    var hx = margin
                    for (c in startCol..endCol) {
                        val cw = colWidthsPt[c - startCol]
                        canvas.drawRect(hx, y, hx + cw, y + rowHeight, headerBgPaint)
                        if (options.showGridlines && sheet.showGridLines) {
                            canvas.drawRect(hx, y, hx + cw, y + rowHeight, gridPaint)
                        }
                        cellPaint.color = Color.parseColor("#111827")
                        cellPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        canvas.drawText(FormulaEvaluator.colIndexToName(c), hx + 5f, y + 13.5f, cellPaint)
                        hx += cw
                    }
                    y += rowHeight

                    for (r in startRow..endRow) {
                        var rx = margin
                        var c = startCol
                        while (c <= endCol) {
                            val merged = sheet.findMergedRangeAt(r, c)
                            if (merged != null && c > merged.startCol && merged.startCol >= startCol) {
                                c++
                                continue
                            }
                            val spanEnd = if (merged != null) minOf(endCol, merged.endCol) else c
                            val cw = (c..spanEnd).sumOf { colWidthsPt[it - startCol].toDouble() }.toFloat()

                            val cell = if (merged != null) sheet.getCell(merged.startRow, merged.startCol) else sheet.getCell(r, c)
                            parseAndroidColorOrNull(cell.backgroundColorHex)?.let { bg ->
                                val bgPaint = Paint().apply { color = bg; style = Paint.Style.FILL }
                                canvas.drawRect(rx, y, rx + cw, y + rowHeight, bgPaint)
                            }
                            if (options.showGridlines && sheet.showGridLines) {
                                canvas.drawRect(rx, y, rx + cw, y + rowHeight, gridPaint)
                            }
                            val borderPaint = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.8f }
                            if (cell.borders.top.isVisible && (merged == null || r == merged.startRow)) {
                                borderPaint.color = parseAndroidColor(cell.borders.top.colorHex, Color.parseColor("#1E293B"))
                                canvas.drawLine(rx, y, rx + cw, y, borderPaint)
                            }
                            if (cell.borders.bottom.isVisible && (merged == null || r == merged.endRow)) {
                                borderPaint.color = parseAndroidColor(cell.borders.bottom.colorHex, Color.parseColor("#1E293B"))
                                canvas.drawLine(rx, y + rowHeight, rx + cw, y + rowHeight, borderPaint)
                            }
                            if (cell.borders.left.isVisible) {
                                borderPaint.color = parseAndroidColor(cell.borders.left.colorHex, Color.parseColor("#1E293B"))
                                canvas.drawLine(rx, y, rx, y + rowHeight, borderPaint)
                            }
                            if (cell.borders.right.isVisible) {
                                borderPaint.color = parseAndroidColor(cell.borders.right.colorHex, Color.parseColor("#1E293B"))
                                canvas.drawLine(rx + cw, y, rx + cw, y + rowHeight, borderPaint)
                            }

                            if (merged == null || r == merged.startRow) {
                                cellPaint.typeface = resolveTypeface(cell.fontFamily, cell.isBold, cell.isItalic)
                                cellPaint.color = parseAndroidColor(cell.textColorHex, Color.parseColor("#111827"))
                                cellPaint.textSize = (cell.fontSizePt * 0.85f).coerceIn(7f, 16f)
                                val txt = cell.evaluatedValue
                                val clipped = clipText(txt, cellPaint, cw - 8f)
                                val tx = when (cell.align) {
                                    TextAlignType.RIGHT -> (rx + cw - 4f - cellPaint.measureText(clipped)).coerceAtLeast(rx + 4f)
                                    TextAlignType.CENTER -> (rx + (cw - cellPaint.measureText(clipped)) / 2f).coerceAtLeast(rx + 4f)
                                    else -> rx + 4f
                                }
                                canvas.drawText(clipped, tx, y + 13.5f, cellPaint)
                            }
                            rx += cw
                            c = spanEnd + 1
                        }
                        y += rowHeight
                    }

                    drawFooter(canvas, pageWidth, pageHeight, pageNumber)
                    pdf.finishPage(page)
                    pageNumber++
                }
            }
        }

        pdf.writeTo(outputStream)
        pdf.close()
    }

    private fun resolveTypeface(fontName: String?, bold: Boolean, italic: Boolean): Typeface {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val lower = fontName?.lowercase(Locale.US).orEmpty()
        val family = when {
            lower.contains("times") || lower.contains("georgia") || lower.contains("cambria") -> Typeface.SERIF
            lower.contains("consolas") || lower.contains("courier") -> Typeface.MONOSPACE
            else -> Typeface.SANS_SERIF
        }
        return Typeface.create(family, style)
    }

    private fun parseAndroidColor(hex: String?, fallback: Int): Int =
        parseAndroidColorOrNull(hex) ?: fallback

    private fun parseAndroidColorOrNull(hex: String?): Int? {
        if (hex.isNullOrBlank()) return null
        return runCatching { Color.parseColor(hex) }.getOrNull()
    }

    private fun clipText(text: String, paint: Paint, maxWidth: Float): String {
        if (text.isEmpty() || paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    private fun drawFooter(canvas: Canvas, width: Int, height: Int, pageNum: Int, customFooter: String = "") {
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 9f
            textAlign = Paint.Align.CENTER
        }
        val label = if (customFooter.isNotBlank()) "$customFooter — Trang $pageNum" else "Office (Ngoại tuyến) — Trang $pageNum"
        canvas.drawText(label, width / 2f, height - 18f, footerPaint)
    }
}
