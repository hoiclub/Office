package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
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
import com.example.domain.model.ExcelPrintScaleMode
import com.example.domain.model.ExcelSheet
import com.example.domain.model.ExcelWorkbookModel
import com.example.domain.model.ParagraphStyleType
import com.example.domain.model.PrintMargin
import com.example.domain.model.PrintOptions
import com.example.domain.model.TextAlignType
import com.example.domain.model.WordBlock
import com.example.domain.model.WordDocumentModel
import com.example.domain.model.WordParagraph
import com.example.domain.model.WordTable
import com.example.domain.model.WordTableCell
import java.io.ByteArrayOutputStream
import java.io.File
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
        val marginScale = options.margin.wordScale
        val marginLeft = (document.pageSetup.marginLeftPt * marginScale).coerceIn(18f, 110f)
        val marginRight = (document.pageSetup.marginRightPt * marginScale).coerceIn(18f, 110f)
        val marginTop = (document.pageSetup.marginTopPt * marginScale).coerceIn(22f, 110f)
        val marginBottom = (document.pageSetup.marginBottomPt * marginScale).coerceIn(22f, 110f)
        val contentWidth = (pageWidth - marginLeft - marginRight).toInt().coerceAtLeast(100)
        val maxY = pageHeight - marginBottom

        val pdf = PdfDocument()
        var pageNumber = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas = page.canvas
        var currentY = marginTop

        fun newPage() {
            if (options.showFooter) {
                drawFooter(canvas, pageWidth, pageHeight, pageNumber, document.footerText)
            }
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

        if (options.showFooter) {
            drawFooter(canvas, pageWidth, pageHeight, pageNumber, document.footerText)
        }
        pdf.finishPage(page)
        pdf.writeTo(outputStream)
        pdf.close()
    }

    /**
     * Renders selected Word pages as a print-ready PDF. When [PrintOptions.pageRangeText] is blank,
     * returns the full vector PDF directly with zero rasterization.
     */
    fun exportWordToPdfBytesWithRange(
        context: Context,
        document: WordDocumentModel,
        options: PrintOptions = PrintOptions()
    ): ByteArray {
        val raw = exportWordToPdfBytes(document, options)
        return if (options.pageRangeText.isBlank()) {
            raw
        } else {
            filterAndReflowPdfBytes(context, raw, options, reflowPageSize = false)
        }
    }

    /**
     * Filters and/or lays out an existing PDF according to [options].
     * When all pages are requested with default layout (no custom range, portrait A4, normal margin),
     * returns [pdfBytes] untouched so vector quality is 100% preserved.
     */
    fun applyPdfPrintLayout(
        context: Context,
        pdfBytes: ByteArray,
        options: PrintOptions
    ): ByteArray {
        if (pdfBytes.isEmpty()) return pdfBytes
        val needsCustomFilterOrLayout = options.pageRangeText.isNotBlank() ||
            options.landscape ||
            options.margin != PrintMargin.NORMAL
        return if (!needsCustomFilterOrLayout) {
            pdfBytes
        } else {
            filterAndReflowPdfBytes(context, pdfBytes, options, reflowPageSize = true)
        }
    }

    fun countPdfPages(context: Context, pdfBytes: ByteArray): Int {
        if (pdfBytes.isEmpty()) return 0
        val tmp = File(context.cacheDir, "print_count_${System.nanoTime()}.pdf")
        return try {
            tmp.writeBytes(pdfBytes)
            ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            }
        } catch (_: Exception) {
            0
        } finally {
            tmp.delete()
        }
    }

    private fun filterAndReflowPdfBytes(
        context: Context,
        sourcePdfBytes: ByteArray,
        options: PrintOptions,
        reflowPageSize: Boolean
    ): ByteArray {
        val tmp = File(context.cacheDir, "print_filter_${System.nanoTime()}.pdf")
        return try {
            tmp.writeBytes(sourcePdfBytes)
            ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val total = renderer.pageCount
                    if (total <= 0) return sourcePdfBytes
                    val selectedIndices = PrintRangeParser.parsePageRanges(options.pageRangeText, total)
                        ?: (0 until total).toSet()
                    if (selectedIndices.isEmpty()) return sourcePdfBytes

                    val outDoc = PdfDocument()
                    val targetW = if (options.landscape) options.paperSize.heightPt else options.paperSize.widthPt
                    val targetH = if (options.landscape) options.paperSize.widthPt else options.paperSize.heightPt
                    val marginPt = if (reflowPageSize) options.margin.excelPt else 0f
                    var outNum = 1

                    selectedIndices.sorted().forEach { idx ->
                        renderer.openPage(idx).use { srcPage ->
                            val pageW = if (reflowPageSize) targetW else srcPage.width
                            val pageH = if (reflowPageSize) targetH else srcPage.height
                            val scaleFactor = 2f
                            val bmpW = (srcPage.width * scaleFactor).toInt().coerceIn(300, 2200)
                            val bmpH = (srcPage.height * scaleFactor).toInt().coerceIn(300, 2800)
                            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            try {
                                bmp.eraseColor(Color.WHITE)
                                val renderMatrix = Matrix().apply {
                                    setScale(bmpW.toFloat() / srcPage.width.coerceAtLeast(1), bmpH.toFloat() / srcPage.height.coerceAtLeast(1))
                                }
                                srcPage.render(bmp, null, renderMatrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val outPage = outDoc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, outNum).create())
                                val canvas = outPage.canvas
                                canvas.drawColor(Color.WHITE)
                                val availW = (pageW - marginPt * 2).coerceAtLeast(100f)
                                val availH = (pageH - marginPt * 2).coerceAtLeast(100f)
                                val fit = minOf(availW / bmpW, availH / bmpH)
                                val drawW = bmpW * fit
                                val drawH = bmpH * fit
                                val left = marginPt + (availW - drawW) / 2f
                                val top = marginPt + (availH - drawH) / 2f
                                canvas.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), Paint(Paint.FILTER_BITMAP_FLAG))
                                outDoc.finishPage(outPage)
                                outNum++
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }

                    val out = ByteArrayOutputStream()
                    outDoc.writeTo(out)
                    outDoc.close()
                    out.toByteArray()
                }
            }
        } catch (_: Exception) {
            sourcePdfBytes
        } finally {
            tmp.delete()
        }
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
        val margin = options.margin.excelPt
        val usableWidth = (pageWidth - margin * 2).coerceAtLeast(100f)
        val scaleMode = options.effectiveScaleMode
        val rowHeight = 20f
        val footerReserve = if (options.showFooter) 24f else 6f
        val headerBarH = if (options.showColumnHeaders) 20f else 0f
        val maxRowsPerPage = ((pageHeight - margin * 2 - 26f - headerBarH - footerReserve) / rowHeight).toInt().coerceAtLeast(4)

        val pdf = PdfDocument()
        var pageNumber = 1

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#123360")
            textSize = 12f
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

        val chosenByIndex = options.excelSheetIndices
            ?.mapNotNull { idx -> workbook.sheets.getOrNull(idx) }
            ?.takeIf { it.isNotEmpty() }

        val sheetsToPrint = chosenByIndex ?: if (scaleMode != ExcelPrintScaleMode.NORMAL) {
            val nonEmpty = workbook.sheets.filter { it.cells.isNotEmpty() || it.mergedRanges.isNotEmpty() }
            nonEmpty.ifEmpty { workbook.sheets.take(1) }
        } else {
            workbook.sheets
        }

        sheetsToPrint.forEach { sheet ->
            val area = options.excelPrintArea?.normalized()
            val sheetMaxRow = maxOf(
                sheet.cells.keys.maxOfOrNull { it.first } ?: 0,
                sheet.mergedRanges.maxOfOrNull { it.endRow } ?: 0
            ).coerceAtLeast(0)
            val sheetMaxCol = maxOf(
                sheet.cells.keys.maxOfOrNull { it.second } ?: 0,
                sheet.mergedRanges.maxOfOrNull { it.endCol } ?: 0
            ).coerceAtLeast(0)

            val minRow = area?.startRow?.coerceAtLeast(0) ?: 0
            val maxRow = area?.endRow?.coerceAtLeast(minRow) ?: sheetMaxRow
            val minCol = area?.startCol?.coerceAtLeast(0) ?: 0
            val maxCol = area?.endCol?.coerceAtLeast(minCol) ?: sheetMaxCol

            if (scaleMode == ExcelPrintScaleMode.FIT_ONE_PAGE) {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                drawExcelSheetFitToOnePage(
                    canvas = page.canvas,
                    workbookTitle = workbook.title,
                    sheet = sheet,
                    minRow = minRow,
                    maxRow = maxRow,
                    minCol = minCol,
                    maxCol = maxCol,
                    pageWidth = pageWidth,
                    pageHeight = pageHeight,
                    margin = margin,
                    options = options,
                    titlePaint = titlePaint,
                    headerBgPaint = headerBgPaint,
                    gridPaint = gridPaint
                )
                if (options.showFooter) {
                    drawFooter(page.canvas, pageWidth, pageHeight, pageNumber)
                }
                pdf.finishPage(page)
                pageNumber++
                return@forEach
            }

            if (scaleMode == ExcelPrintScaleMode.FIT_WIDTH) {
                pageNumber = drawExcelSheetFitToWidth(
                    pdf = pdf,
                    startPageNumber = pageNumber,
                    workbookTitle = workbook.title,
                    sheet = sheet,
                    minRow = minRow,
                    maxRow = maxRow,
                    minCol = minCol,
                    maxCol = maxCol,
                    pageWidth = pageWidth,
                    pageHeight = pageHeight,
                    margin = margin,
                    options = options,
                    titlePaint = titlePaint,
                    headerBgPaint = headerBgPaint,
                    gridPaint = gridPaint
                )
                return@forEach
            }

            val totalCols = (maxCol - minCol + 1).coerceAtLeast(1)
            val totalRows = (maxRow - minRow + 1).coerceAtLeast(1)
            val colsPerPage = 7
            val colPages = ceil(totalCols.toDouble() / colsPerPage).toInt().coerceAtLeast(1)
            val rowPages = ceil(totalRows.toDouble() / maxRowsPerPage).toInt().coerceAtLeast(1)

            for (cp in 0 until colPages) {
                val startCol = minCol + cp * colsPerPage
                val endCol = minOf(maxCol, startCol + colsPerPage - 1)
                val colWeights = (startCol..endCol).map { sheet.getColumnWidthDp(it) }
                val totalWeight = colWeights.sum().coerceAtLeast(1f)
                val colWidthsPt = colWeights.map { (it / totalWeight) * usableWidth }

                for (rp in 0 until rowPages) {
                    val startRow = minRow + rp * maxRowsPerPage
                    val endRow = minOf(maxRow, startRow + maxRowsPerPage - 1)

                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                    val canvas = page.canvas

                    canvas.drawText(
                        "${workbook.title} — ${sheet.name}",
                        margin,
                        margin + 12f,
                        titlePaint
                    )
                    var y = margin + 24f

                    if (options.showColumnHeaders) {
                        var hx = margin
                        for (c in startCol..endCol) {
                            val cw = colWidthsPt[c - startCol]
                            canvas.drawRect(hx, y, hx + cw, y + headerBarH, headerBgPaint)
                            if (options.showGridlines && sheet.showGridLines) {
                                canvas.drawRect(hx, y, hx + cw, y + headerBarH, gridPaint)
                            }
                            cellPaint.color = Color.parseColor("#111827")
                            cellPaint.textSize = 9.5f
                            cellPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                            canvas.drawText(FormulaEvaluator.colIndexToName(c), hx + 5f, y + 13.5f, cellPaint)
                            hx += cw
                        }
                        y += headerBarH
                    }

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

                    if (options.showFooter) {
                        drawFooter(canvas, pageWidth, pageHeight, pageNumber)
                    }
                    pdf.finishPage(page)
                    pageNumber++
                }
            }
        }

        pdf.writeTo(outputStream)
        pdf.close()
    }

    private fun drawExcelSheetFitToWidth(
        pdf: PdfDocument,
        startPageNumber: Int,
        workbookTitle: String,
        sheet: ExcelSheet,
        minRow: Int,
        maxRow: Int,
        minCol: Int,
        maxCol: Int,
        pageWidth: Int,
        pageHeight: Int,
        margin: Float,
        options: PrintOptions,
        titlePaint: Paint,
        headerBgPaint: Paint,
        gridPaint: Paint
    ): Int {
        val usableWidth = (pageWidth - margin * 2).coerceAtLeast(100f)
        val footerReserve = if (options.showFooter) 24f else 6f
        val startY = margin + 24f
        val usableHeight = (pageHeight - margin - footerReserve - startY).coerceAtLeast(80f)

        val colCount = (maxCol - minCol + 1).coerceAtLeast(1)
        val rowCount = (maxRow - minRow + 1).coerceAtLeast(1)

        val colWidths = FloatArray(colCount) { i -> sheet.getColumnWidthDp(minCol + i).coerceAtLeast(28f) }
        val colOffsets = FloatArray(colCount + 1)
        for (i in 0 until colCount) colOffsets[i + 1] = colOffsets[i] + colWidths[i]
        val naturalTableW = colOffsets[colCount].coerceAtLeast(1f)

        val headerRowH = if (options.showColumnHeaders) 20f else 0f
        val rowHeights = FloatArray(rowCount) { i -> sheet.getRowHeightDp(minRow + i).coerceAtLeast(19f) }

        val layoutCache = HashMap<Pair<Int, Int>, StaticLayout>()
        for (ri in 0 until rowCount) {
            val r = minRow + ri
            for (ci in 0 until colCount) {
                val c = minCol + ci
                val merged = sheet.findMergedRangeAt(r, c)
                if (merged != null && (r != maxOf(minRow, merged.startRow) || c != maxOf(minCol, merged.startCol))) continue
                val cell = if (merged != null) sheet.getCell(merged.startRow, merged.startCol) else sheet.getCell(r, c)
                val txt = cell.evaluatedValue
                if (txt.isEmpty()) continue
                if (cell.wrapText || txt.contains('\n')) {
                    val endCi = ((merged?.endCol ?: c).coerceAtMost(maxCol) - minCol).coerceIn(ci, colCount - 1)
                    val spanW = (colOffsets[endCi + 1] - colOffsets[ci] - 8f).toInt().coerceAtLeast(16)
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = parseAndroidColor(cell.textColorHex, Color.parseColor("#111827"))
                        textSize = (cell.fontSizePt * 0.85f).coerceIn(7f, 16f)
                        typeface = resolveTypeface(cell.fontFamily, cell.isBold, cell.isItalic)
                    }
                    val align = when (cell.align) {
                        TextAlignType.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                        TextAlignType.CENTER -> Layout.Alignment.ALIGN_CENTER
                        else -> Layout.Alignment.ALIGN_NORMAL
                    }
                    val layout = StaticLayout.Builder.obtain(txt, 0, txt.length, tp, spanW)
                        .setAlignment(align)
                        .setLineSpacing(1f, 1.08f)
                        .build()
                    layoutCache[r to c] = layout
                    val neededH = layout.height + 6f
                    val endRi = ((merged?.endRow ?: r).coerceAtMost(maxRow) - minRow).coerceIn(ri, rowCount - 1)
                    if (endRi == ri) {
                        if (neededH > rowHeights[ri]) rowHeights[ri] = neededH.coerceAtMost(320f)
                    } else {
                        val currentSum = (ri..endRi).sumOf { rowHeights[it].toDouble() }.toFloat()
                        if (neededH > currentSum) {
                            rowHeights[endRi] += (neededH - currentSum).coerceAtMost(240f)
                        }
                    }
                }
            }
        }

        val scale = minOf(usableWidth / naturalTableW, 1.25f)
        val drawX = margin + (usableWidth - naturalTableW * scale) / 2f
        val maxNaturalBodyH = ((usableHeight - headerRowH * scale) / scale).coerceAtLeast(40f)

        val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 9.5f
        }
        val borderPaint = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }

        var pageNumber = startPageNumber
        var rowCursor = 0
        while (rowCursor < rowCount) {
            var endRowIdx = rowCursor
            var bodyH = 0f
            while (endRowIdx < rowCount) {
                val h = rowHeights[endRowIdx]
                if (endRowIdx > rowCursor && bodyH + h > maxNaturalBodyH) break
                bodyH += h
                endRowIdx++
            }
            val sliceEndRi = endRowIdx - 1

            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            val canvas = page.canvas
            canvas.drawText("$workbookTitle — ${sheet.name}", margin, margin + 12f, titlePaint)

            canvas.save()
            canvas.translate(drawX, startY)
            canvas.scale(scale, scale)

            if (options.showColumnHeaders) {
                for (ci in 0 until colCount) {
                    val left = colOffsets[ci]
                    val right = colOffsets[ci + 1]
                    canvas.drawRect(left, 0f, right, headerRowH, headerBgPaint)
                    if (options.showGridlines && sheet.showGridLines) {
                        canvas.drawRect(left, 0f, right, headerRowH, gridPaint)
                    }
                    val label = FormulaEvaluator.colIndexToName(minCol + ci)
                    val tw = headerTextPaint.measureText(label)
                    canvas.drawText(label, left + ((right - left) - tw) / 2f, headerRowH - 6f, headerTextPaint)
                }
            }

            var yLocal = headerRowH
            for (ri in rowCursor..sliceEndRi) {
                val r = minRow + ri
                val rh = rowHeights[ri]
                var ci = 0
                while (ci < colCount) {
                    val c = minCol + ci
                    val merged = sheet.findMergedRangeAt(r, c)
                    val anchorC = if (merged != null) maxOf(minCol, merged.startCol) else c
                    val anchorR = if (merged != null) maxOf(minRow, merged.startRow) else r
                    if (merged != null && c > anchorC) {
                        ci++
                        continue
                    }
                    val endCi = ((merged?.endCol ?: c).coerceAtMost(maxCol) - minCol).coerceIn(ci, colCount - 1)
                    val endRiMerged = ((merged?.endRow ?: r).coerceAtMost(maxRow) - minRow).coerceIn(ri, sliceEndRi)
                    val left = colOffsets[ci]
                    val right = colOffsets[endCi + 1]
                    val cellBottom = if (merged != null && r == anchorR) {
                        yLocal + (ri..endRiMerged).sumOf { rowHeights[it].toDouble() }.toFloat()
                    } else {
                        yLocal + rh
                    }
                    val cw = right - left
                    val ch = cellBottom - yLocal

                    val cell = if (merged != null) sheet.getCell(merged.startRow, merged.startCol) else sheet.getCell(r, c)
                    parseAndroidColorOrNull(cell.backgroundColorHex)?.let { bg ->
                        val bgPaint = Paint().apply { color = bg; style = Paint.Style.FILL }
                        canvas.drawRect(left, yLocal, right, yLocal + rh, bgPaint)
                    }
                    if (options.showGridlines && sheet.showGridLines) {
                        canvas.drawRect(left, yLocal, right, yLocal + rh, gridPaint)
                    }
                    if (cell.borders.top.isVisible && (merged == null || r == merged.startRow || ri == rowCursor)) {
                        borderPaint.color = parseAndroidColor(cell.borders.top.colorHex, Color.parseColor("#1E293B"))
                        canvas.drawLine(left, yLocal, right, yLocal, borderPaint)
                    }
                    if (cell.borders.bottom.isVisible && (merged == null || r == merged.endRow || ri == sliceEndRi)) {
                        borderPaint.color = parseAndroidColor(cell.borders.bottom.colorHex, Color.parseColor("#1E293B"))
                        canvas.drawLine(left, yLocal + rh, right, yLocal + rh, borderPaint)
                    }
                    if (cell.borders.left.isVisible) {
                        borderPaint.color = parseAndroidColor(cell.borders.left.colorHex, Color.parseColor("#1E293B"))
                        canvas.drawLine(left, yLocal, left, yLocal + rh, borderPaint)
                    }
                    if (cell.borders.right.isVisible) {
                        borderPaint.color = parseAndroidColor(cell.borders.right.colorHex, Color.parseColor("#1E293B"))
                        canvas.drawLine(right, yLocal, right, yLocal + rh, borderPaint)
                    }

                    if (merged == null || r == anchorR || ri == rowCursor) {
                        val txt = cell.evaluatedValue
                        if (txt.isNotEmpty()) {
                            val cachedLayout = layoutCache[anchorR to anchorC]
                            if (cachedLayout != null && (r == anchorR)) {
                                val ty = yLocal + ((ch - cachedLayout.height) / 2f).coerceAtLeast(3f)
                                canvas.save()
                                canvas.translate(left + 4f, ty)
                                cachedLayout.draw(canvas)
                                canvas.restore()
                            } else if (r == anchorR || ri == rowCursor) {
                                cellPaint.typeface = resolveTypeface(cell.fontFamily, cell.isBold, cell.isItalic)
                                cellPaint.color = parseAndroidColor(cell.textColorHex, Color.parseColor("#111827"))
                                cellPaint.textSize = (cell.fontSizePt * 0.85f).coerceIn(7f, 16f)
                                val clipped = clipText(txt, cellPaint, (cw - 8f).coerceAtLeast(8f))
                                val tx = when (cell.align) {
                                    TextAlignType.RIGHT -> (right - 4f - cellPaint.measureText(clipped)).coerceAtLeast(left + 4f)
                                    TextAlignType.CENTER -> (left + (cw - cellPaint.measureText(clipped)) / 2f).coerceAtLeast(left + 4f)
                                    else -> left + 4f
                                }
                                val fm = cellPaint.fontMetrics
                                val ty = yLocal + (rh - (fm.descent - fm.ascent)) / 2f - fm.ascent
                                canvas.drawText(clipped, tx, ty, cellPaint)
                            }
                        }
                    }
                    ci = endCi + 1
                }
                yLocal += rh
            }

            canvas.restore()
            if (options.showFooter) {
                drawFooter(canvas, pageWidth, pageHeight, pageNumber)
            }
            pdf.finishPage(page)
            pageNumber++
            rowCursor = endRowIdx
        }
        return pageNumber
    }

    private fun drawExcelSheetFitToOnePage(
        canvas: Canvas,
        workbookTitle: String,
        sheet: ExcelSheet,
        minRow: Int,
        maxRow: Int,
        minCol: Int,
        maxCol: Int,
        pageWidth: Int,
        pageHeight: Int,
        margin: Float,
        options: PrintOptions,
        titlePaint: Paint,
        headerBgPaint: Paint,
        gridPaint: Paint
    ) {
        val usableWidth = (pageWidth - margin * 2).coerceAtLeast(100f)
        val footerReserve = if (options.showFooter) 24f else 6f
        val startY = margin + 24f
        val usableHeight = (pageHeight - margin - footerReserve - startY).coerceAtLeast(100f)

        canvas.drawText(
            "$workbookTitle — ${sheet.name}",
            margin,
            margin + 12f,
            titlePaint
        )

        val colCount = (maxCol - minCol + 1).coerceAtLeast(1)
        val rowCount = (maxRow - minRow + 1).coerceAtLeast(1)

        val colWidths = FloatArray(colCount) { i ->
            sheet.getColumnWidthDp(minCol + i).coerceAtLeast(28f)
        }
        val colOffsets = FloatArray(colCount + 1)
        for (i in 0 until colCount) colOffsets[i + 1] = colOffsets[i] + colWidths[i]
        val naturalTableW = colOffsets[colCount].coerceAtLeast(1f)

        val headerRowH = if (options.showColumnHeaders) 20f else 0f
        val rowHeights = FloatArray(rowCount) { i ->
            sheet.getRowHeightDp(minRow + i).coerceAtLeast(19f)
        }

        // Expand row heights for wrapped or multi-line text so cells do not clip vertically.
        val layoutCache = HashMap<Pair<Int, Int>, StaticLayout>()
        for (ri in 0 until rowCount) {
            val r = minRow + ri
            for (ci in 0 until colCount) {
                val c = minCol + ci
                val merged = sheet.findMergedRangeAt(r, c)
                if (merged != null && (r != maxOf(minRow, merged.startRow) || c != maxOf(minCol, merged.startCol))) continue
                val cell = if (merged != null) sheet.getCell(merged.startRow, merged.startCol) else sheet.getCell(r, c)
                val txt = cell.evaluatedValue
                if (txt.isEmpty()) continue
                if (cell.wrapText || txt.contains('\n')) {
                    val endCi = ((merged?.endCol ?: c).coerceAtMost(maxCol) - minCol).coerceIn(ci, colCount - 1)
                    val spanW = (colOffsets[endCi + 1] - colOffsets[ci] - 8f).toInt().coerceAtLeast(16)
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = parseAndroidColor(cell.textColorHex, Color.parseColor("#111827"))
                        textSize = (cell.fontSizePt * 0.85f).coerceIn(7f, 16f)
                        typeface = resolveTypeface(cell.fontFamily, cell.isBold, cell.isItalic)
                    }
                    val align = when (cell.align) {
                        TextAlignType.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                        TextAlignType.CENTER -> Layout.Alignment.ALIGN_CENTER
                        else -> Layout.Alignment.ALIGN_NORMAL
                    }
                    val layout = StaticLayout.Builder.obtain(txt, 0, txt.length, tp, spanW)
                        .setAlignment(align)
                        .setLineSpacing(1f, 1.08f)
                        .build()
                    layoutCache[r to c] = layout
                    val neededH = layout.height + 6f
                    val endRi = ((merged?.endRow ?: r).coerceAtMost(maxRow) - minRow).coerceIn(ri, rowCount - 1)
                    if (endRi == ri) {
                        if (neededH > rowHeights[ri]) rowHeights[ri] = neededH.coerceAtMost(320f)
                    } else {
                        val currentSum = (ri..endRi).sumOf { rowHeights[it].toDouble() }.toFloat()
                        if (neededH > currentSum) {
                            rowHeights[endRi] += (neededH - currentSum).coerceAtMost(240f)
                        }
                    }
                }
            }
        }

        val rowOffsets = FloatArray(rowCount + 1)
        for (i in 0 until rowCount) rowOffsets[i + 1] = rowOffsets[i] + rowHeights[i]
        val naturalTableH = (headerRowH + rowOffsets[rowCount]).coerceAtLeast(1f)

        val fitScale = minOf(usableWidth / naturalTableW, usableHeight / naturalTableH, 1.5f)
        val drawX = margin + (usableWidth - naturalTableW * fitScale) / 2f

        canvas.save()
        canvas.translate(drawX, startY)
        canvas.scale(fitScale, fitScale)

        val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 9.5f
        }
        val borderPaint = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }

        // Column header bar (A, B, C...)
        if (options.showColumnHeaders) {
            for (ci in 0 until colCount) {
                val left = colOffsets[ci]
                val right = colOffsets[ci + 1]
                canvas.drawRect(left, 0f, right, headerRowH, headerBgPaint)
                if (options.showGridlines && sheet.showGridLines) {
                    canvas.drawRect(left, 0f, right, headerRowH, gridPaint)
                }
                val label = FormulaEvaluator.colIndexToName(minCol + ci)
                val tw = headerTextPaint.measureText(label)
                canvas.drawText(label, left + ((right - left) - tw) / 2f, headerRowH - 6f, headerTextPaint)
            }
        }

        // Cells & full merged spans
        for (ri in 0 until rowCount) {
            val r = minRow + ri
            val rowTop = headerRowH + rowOffsets[ri]
            var ci = 0
            while (ci < colCount) {
                val c = minCol + ci
                val merged = sheet.findMergedRangeAt(r, c)
                val anchorR = if (merged != null) maxOf(minRow, merged.startRow) else r
                val anchorC = if (merged != null) maxOf(minCol, merged.startCol) else c
                if (merged != null && (r != anchorR || c != anchorC)) {
                    ci++
                    continue
                }
                val endRi = ((merged?.endRow ?: r).coerceAtMost(maxRow) - minRow).coerceIn(ri, rowCount - 1)
                val endCi = ((merged?.endCol ?: c).coerceAtMost(maxCol) - minCol).coerceIn(ci, colCount - 1)
                val left = colOffsets[ci]
                val right = colOffsets[endCi + 1]
                val bottom = headerRowH + rowOffsets[endRi + 1]
                val cw = right - left
                val ch = bottom - rowTop

                val cell = if (merged != null) sheet.getCell(merged.startRow, merged.startCol) else sheet.getCell(r, c)
                parseAndroidColorOrNull(cell.backgroundColorHex)?.let { bg ->
                    val bgPaint = Paint().apply { color = bg; style = Paint.Style.FILL }
                    canvas.drawRect(left, rowTop, right, bottom, bgPaint)
                }
                if (options.showGridlines && sheet.showGridLines) {
                    canvas.drawRect(left, rowTop, right, bottom, gridPaint)
                }
                if (cell.borders.top.isVisible) {
                    borderPaint.color = parseAndroidColor(cell.borders.top.colorHex, Color.parseColor("#1E293B"))
                    canvas.drawLine(left, rowTop, right, rowTop, borderPaint)
                }
                if (cell.borders.bottom.isVisible) {
                    borderPaint.color = parseAndroidColor(cell.borders.bottom.colorHex, Color.parseColor("#1E293B"))
                    canvas.drawLine(left, bottom, right, bottom, borderPaint)
                }
                if (cell.borders.left.isVisible) {
                    borderPaint.color = parseAndroidColor(cell.borders.left.colorHex, Color.parseColor("#1E293B"))
                    canvas.drawLine(left, rowTop, left, bottom, borderPaint)
                }
                if (cell.borders.right.isVisible) {
                    borderPaint.color = parseAndroidColor(cell.borders.right.colorHex, Color.parseColor("#1E293B"))
                    canvas.drawLine(right, rowTop, right, bottom, borderPaint)
                }

                val txt = cell.evaluatedValue
                if (txt.isNotEmpty()) {
                    val cachedLayout = layoutCache[anchorR to anchorC]
                    if (cachedLayout != null) {
                        val ty = rowTop + ((ch - cachedLayout.height) / 2f).coerceAtLeast(3f)
                        canvas.save()
                        canvas.translate(left + 4f, ty)
                        cachedLayout.draw(canvas)
                        canvas.restore()
                    } else {
                        cellPaint.typeface = resolveTypeface(cell.fontFamily, cell.isBold, cell.isItalic)
                        cellPaint.color = parseAndroidColor(cell.textColorHex, Color.parseColor("#111827"))
                        cellPaint.textSize = (cell.fontSizePt * 0.85f).coerceIn(7f, 16f)
                        val clipped = clipText(txt, cellPaint, (cw - 8f).coerceAtLeast(8f))
                        val tx = when (cell.align) {
                            TextAlignType.RIGHT -> (right - 4f - cellPaint.measureText(clipped)).coerceAtLeast(left + 4f)
                            TextAlignType.CENTER -> (left + (cw - cellPaint.measureText(clipped)) / 2f).coerceAtLeast(left + 4f)
                            else -> left + 4f
                        }
                        val fm = cellPaint.fontMetrics
                        val ty = rowTop + (ch - (fm.descent - fm.ascent)) / 2f - fm.ascent
                        canvas.drawText(clipped, tx, ty, cellPaint)
                    }
                }
                ci = endCi + 1
            }
        }

        canvas.restore()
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
