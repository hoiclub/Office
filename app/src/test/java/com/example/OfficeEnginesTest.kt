package com.example

import com.example.domain.model.CellBorderSide
import com.example.domain.model.CellBorders
import com.example.domain.model.CellFormatType
import com.example.domain.model.CellVerticalAlign
import com.example.domain.model.ExcelCell
import com.example.domain.model.ExcelSheet
import com.example.domain.model.ExcelWorkbookModel
import com.example.domain.model.MergedCellRange
import com.example.domain.model.ParagraphStyleType
import com.example.domain.model.TextAlignType
import com.example.domain.model.WordBlock
import com.example.domain.model.WordDocumentModel
import com.example.domain.model.WordPageSetup
import com.example.domain.model.WordParagraph
import com.example.domain.model.WordRun
import com.example.domain.model.WordTable
import com.example.domain.model.WordTableCell
import com.example.ai.OfflineEnViFallbackTranslator
import com.example.ai.TargetLanguage
import com.example.ai.TranslationService
import com.example.engine.CornerPoint
import com.example.engine.DocxEngine
import com.example.engine.FormulaEvaluator
import com.example.engine.PaperCornerDetector
import com.example.engine.XlsxEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class OfficeEnginesTest {

    @Test
    fun `docx roundtrip preserves headings formatting and tables`() {
        val doc = WordDocumentModel(
            title = "Hợp đồng thử nghiệm",
            blocks = listOf(
                WordBlock.Paragraph(
                    WordParagraph(
                        text = "BÁO CÁO QUÝ IV",
                        style = ParagraphStyleType.HEADING_1,
                        align = TextAlignType.CENTER,
                        isBold = true
                    )
                ),
                WordBlock.Paragraph(
                    WordParagraph(
                        text = "Nội dung chi tiết tiếng Việt có dấu",
                        style = ParagraphStyleType.NORMAL,
                        isItalic = true,
                        isUnderline = true
                    )
                ),
                WordBlock.Table(
                    WordTable(
                        rows = listOf(
                            listOf("Mục", "Giá trị"),
                            listOf("Doanh thu", "15000000")
                        )
                    )
                )
            )
        )

        val baos = ByteArrayOutputStream()
        DocxEngine.writeDocx(doc, baos)
        val parsed = DocxEngine.parseDocx(ByteArrayInputStream(baos.toByteArray()), doc.title)

        assertEquals(3, parsed.blocks.size)
        val firstPara = (parsed.blocks[0] as WordBlock.Paragraph).paragraph
        assertEquals("BÁO CÁO QUÝ IV", firstPara.text)
        assertEquals(ParagraphStyleType.HEADING_1, firstPara.style)
        assertEquals(TextAlignType.CENTER, firstPara.align)

        val secondPara = (parsed.blocks[1] as WordBlock.Paragraph).paragraph
        assertEquals("Nội dung chi tiết tiếng Việt có dấu", secondPara.text)
        assertTrue(secondPara.isItalic)
        assertTrue(secondPara.isUnderline)

        val table = (parsed.blocks[2] as WordBlock.Table).table
        assertEquals("Doanh thu", table.rows[1][0])
        assertEquals("15000000", table.rows[1][1])
    }

    @Test
    fun `docx preserves rich PC runs colors margins and borderless tables`() {
        val doc = WordDocumentModel(
            title = "Công văn Windows",
            pageSetup = WordPageSetup(marginLeftPt = 85f, marginRightPt = 57f),
            blocks = listOf(
                WordBlock.Paragraph(
                    WordParagraph(
                        text = "Phần thường Phần đỏ đậm",
                        runs = listOf(
                            WordRun(text = "Phần thường ", fontFamily = "Times New Roman", fontSizePt = 13f),
                            WordRun(text = "Phần đỏ đậm", isBold = true, colorHex = "#DC2626", fontFamily = "Times New Roman", fontSizePt = 14f)
                        ),
                        spacingAfterPt = 10f
                    )
                ),
                WordBlock.Table(
                    WordTable(
                        rows = listOf(listOf("Cơ quan chủ quản", "CỘNG HÒA XÃ HỘI")),
                        richRows = listOf(
                            listOf(
                                WordTableCell(
                                    text = "Cơ quan chủ quản",
                                    backgroundHex = "#F1F5F9",
                                    borderTop = false,
                                    borderBottom = false,
                                    borderLeft = false,
                                    borderRight = false
                                ),
                                WordTableCell(
                                    text = "CỘNG HÒA XÃ HỘI",
                                    borderTop = false,
                                    borderBottom = false,
                                    borderLeft = false,
                                    borderRight = false
                                )
                            )
                        ),
                        columnWidthsPct = listOf(0.4f, 0.6f),
                        hasBorders = false
                    )
                )
            )
        )

        val baos = ByteArrayOutputStream()
        DocxEngine.writeDocx(doc, baos)
        val parsed = DocxEngine.parseDocx(ByteArrayInputStream(baos.toByteArray()), doc.title)

        assertEquals(85f, parsed.pageSetup.marginLeftPt, 1.5f)
        val para = (parsed.blocks[0] as WordBlock.Paragraph).paragraph
        assertEquals(2, para.runs.size)
        assertEquals("#DC2626", para.runs[1].colorHex)
        assertEquals("Times New Roman", para.runs[1].fontFamily)

        val tbl = (parsed.blocks[1] as WordBlock.Table).table
        assertFalse(tbl.hasBorders)
        assertEquals(2, tbl.columnWidthsPct.size)
        assertEquals(0.4f, tbl.columnWidthsPct[0], 0.05f)
        assertEquals("#F1F5F9", tbl.richRows[0][0].backgroundHex)
    }

    @Test
    fun `xlsx roundtrip and formula evaluation work offline`() {
        val cells = mapOf(
            (0 to 0) to ExcelCell(0, 0, "Số lượng", isBold = true),
            (0 to 1) to ExcelCell(0, 1, "Đơn giá", isBold = true),
            (0 to 2) to ExcelCell(0, 2, "Thành tiền", isBold = true),
            (1 to 0) to ExcelCell(1, 0, "3"),
            (1 to 1) to ExcelCell(1, 1, "50000"),
            (1 to 2) to ExcelCell(1, 2, "=A2*B2"),
            (2 to 0) to ExcelCell(2, 0, "2"),
            (2 to 1) to ExcelCell(2, 1, "25000"),
            (2 to 2) to ExcelCell(2, 2, "=A3*B3"),
            (3 to 2) to ExcelCell(3, 2, "=SUM(C2:C3)")
        )
        val evaluatedSheet = FormulaEvaluator.evaluateSheet(ExcelSheet(name = "Chi phí", cells = cells))
        assertEquals("150000", evaluatedSheet.getCell(1, 2).evaluatedValue)
        assertEquals("50000", evaluatedSheet.getCell(2, 2).evaluatedValue)
        assertEquals("200000", evaluatedSheet.getCell(3, 2).evaluatedValue)

        val wb = ExcelWorkbookModel(title = "Ngân sách", sheets = listOf(evaluatedSheet))
        val baos = ByteArrayOutputStream()
        XlsxEngine.writeXlsx(wb, baos)
        val parsed = XlsxEngine.parseXlsx(ByteArrayInputStream(baos.toByteArray()), wb.title)

        assertEquals(1, parsed.sheets.size)
        assertEquals("Chi phí", parsed.sheets[0].name)
        assertEquals("=SUM(C2:C3)", parsed.sheets[0].getCell(3, 2).rawInput)
        assertEquals("200000", parsed.sheets[0].getCell(3, 2).evaluatedValue)
    }

    @Test
    fun `xlsx preserves merged cells fills borders widths and vertical alignment`() {
        val headerBorder = CellBorders(
            bottom = CellBorderSide(style = "medium", colorHex = "#0F172A")
        )
        val cells = mapOf(
            (0 to 0) to ExcelCell(
                row = 0,
                col = 0,
                rawInput = "BẢNG TỔNG HỢP",
                isBold = true,
                align = TextAlignType.CENTER,
                verticalAlign = CellVerticalAlign.CENTER,
                textColorHex = "#FFFFFF",
                backgroundColorHex = "#1E40AF",
                borders = headerBorder,
                fontSizePt = 14f
            )
        )
        val sheet = ExcelSheet(
            name = "Báo cáo",
            cells = cells,
            columnWidthsDp = mapOf(0 to 180, 1 to 120),
            rowHeightsDp = mapOf(0 to 42f, 4 to 56f),
            mergedRanges = listOf(MergedCellRange(0, 0, 0, 2)),
            showGridLines = false
        )
        val wb = ExcelWorkbookModel("Báo cáo", listOf(FormulaEvaluator.evaluateSheet(sheet)))
        val baos = ByteArrayOutputStream()
        XlsxEngine.writeXlsx(wb, baos)
        val parsed = XlsxEngine.parseXlsx(ByteArrayInputStream(baos.toByteArray()), wb.title)

        val s = parsed.sheets[0]
        assertFalse(s.showGridLines)
        assertEquals(1, s.mergedRanges.size)
        assertEquals(MergedCellRange(0, 0, 0, 2), s.mergedRanges[0])
        assertEquals(180, s.columnWidthsDp[0])
        assertEquals(42f, s.rowHeightsDp[0] ?: 0f, 1.5f)
        assertEquals(56f, s.rowHeightsDp[4] ?: 0f, 1.5f)
        val c0 = s.getCell(0, 0)
        assertEquals("#1E40AF", c0.backgroundColorHex)
        assertEquals("#FFFFFF", c0.textColorHex)
        assertEquals(TextAlignType.CENTER, c0.align)
        assertEquals(CellVerticalAlign.CENTER, c0.verticalAlign)
        assertTrue(c0.borders.bottom.isVisible)
        assertEquals(14f, c0.fontSizePt, 0.5f)
    }

    @Test
    fun `formula evaluator handles cycle average currency and excel serial dates`() {
        val cells = mapOf(
            (0 to 0) to ExcelCell(0, 0, "10"),
            (1 to 0) to ExcelCell(1, 0, "20"),
            (2 to 0) to ExcelCell(2, 0, "=AVERAGE(A1:A2)"),
            (3 to 0) to ExcelCell(3, 0, "=A5"),
            (4 to 0) to ExcelCell(4, 0, "=A4"),
            (5 to 0) to ExcelCell(5, 0, "100000", formatType = CellFormatType.CURRENCY_VND),
            (6 to 0) to ExcelCell(6, 0, "=IF(A1<A2, 100, 0)"),
            (7 to 0) to ExcelCell(7, 0, "46000", numberFormatCode = "dd/mm/yyyy")
        )
        val evaluated = FormulaEvaluator.evaluateSheet(ExcelSheet("Test", cells = cells))
        assertEquals("15", evaluated.getCell(2, 0).evaluatedValue)
        assertEquals("#CYCLE!", evaluated.getCell(3, 0).evaluatedValue)
        assertEquals("100,000 ₫", evaluated.getCell(5, 0).evaluatedValue)
        assertEquals("100", evaluated.getCell(6, 0).evaluatedValue)
        assertEquals("09/12/2025", evaluated.getCell(7, 0).evaluatedValue)
    }

    @Test
    fun `offline translation supports only English and Vietnamese with language detection`() {
        assertEquals(listOf(TargetLanguage.VIETNAMESE, TargetLanguage.ENGLISH), TargetLanguage.entries)
        assertEquals(TargetLanguage.VIETNAMESE, TranslationService.detectSourceLanguage("Kế hoạch công việc và ngân sách"))
        assertEquals(TargetLanguage.ENGLISH, TranslationService.detectSourceLanguage("Work plan and budget report"))
        assertEquals(TargetLanguage.ENGLISH, TranslationService.suggestedTargetFor("Tài liệu văn phòng"))
        assertEquals(TargetLanguage.VIETNAMESE, TranslationService.suggestedTargetFor("Office document"))

        val enToVi = OfflineEnViFallbackTranslator.translate("budget report", TargetLanguage.ENGLISH, TargetLanguage.VIETNAMESE)
        assertTrue(enToVi.contains("ngân sách"))
        assertTrue(enToVi.contains("báo cáo"))

        val viToEn = OfflineEnViFallbackTranslator.translate("kế hoạch công việc", TargetLanguage.VIETNAMESE, TargetLanguage.ENGLISH)
        assertTrue(viToEn.contains("work plan"))
    }

    @Test
    fun `paper corner detector accurately finds tilted white sheet with printed text inside`() {
        val w = 160
        val h = 120
        val luma = IntArray(w * h) { 35 }

        // Draw a slightly skewed trapezoidal white sheet inside the dark desk frame:
        // TL=(0.16, 0.12), TR=(0.84, 0.16), BR=(0.88, 0.88), BL=(0.12, 0.84)
        for (y in 0 until h) {
            val ny = y.toFloat() / (h - 1)
            if (ny in 0.13f..0.86f) {
                val t = (ny - 0.13f) / (0.86f - 0.13f)
                val leftEdge = 0.16f + (0.12f - 0.16f) * t
                val rightEdge = 0.84f + (0.88f - 0.84f) * t
                for (x in 0 until w) {
                    val nx = x.toFloat() / (w - 1)
                    if (nx in leftEdge..rightEdge) {
                        // Add simulated dark horizontal printed text bands near the middle
                        val isTextLine = (ny in 0.35f..0.65f) && (y % 7 == 0) && (nx in 0.25f..0.75f)
                        luma[y * w + x] = if (isTextLine) 60 else 235
                    }
                }
            }
        }

        val detected = PaperCornerDetector.detectCornersFromLuma(luma, w, h)
        assertEquals(4, detected.size)
        assertTrue(PaperCornerDetector.isValidQuad(detected))
        // TL, TR, BR, BL should be close to the paper corners (within 6% tolerance)
        assertEquals(0.16f, detected[0].x, 0.06f)
        assertEquals(0.13f, detected[0].y, 0.06f)
        assertEquals(0.84f, detected[1].x, 0.06f)
        assertEquals(0.15f, detected[1].y, 0.06f)
        assertEquals(0.88f, detected[2].x, 0.06f)
        assertEquals(0.86f, detected[2].y, 0.06f)
        assertEquals(0.12f, detected[3].x, 0.06f)
        assertEquals(0.84f, detected[3].y, 0.06f)
    }

    @Test
    fun `paper corner detector returns clean default quad on blank uniform frame`() {
        val w = 120
        val h = 90
        val uniform = IntArray(w * h) { 128 }
        val detected = PaperCornerDetector.detectCornersFromLuma(uniform, w, h)
        assertEquals(PaperCornerDetector.DEFAULT_CORNERS, detected)
        assertTrue(PaperCornerDetector.isValidQuad(detected))
        assertFalse(
            PaperCornerDetector.isValidQuad(
                listOf(CornerPoint(0.1f, 0.1f), CornerPoint(0.2f, 0.1f))
            )
        )
    }

    @Test
    fun `paper corner detector ignores desk clutter and locates rotated document`() {
        val w = 180
        val h = 140
        val luma = IntArray(w * h) { 42 }

        // Add bright desk clutter near border (a pen / sticky note strip) separated from the sheet
        for (y in 4 until 16) {
            for (x in 10 until 55) {
                luma[y * w + x] = 220
            }
        }
        for (y in 90 until 132) {
            for (x in 4 until 12) {
                luma[y * w + x] = 210
            }
        }

        // Draw a rotated rectangular document (~22 degrees) centered near the middle
        val cx = w * 0.52f
        val cy = h * 0.50f
        val halfW = w * 0.25f
        val halfH = h * 0.30f
        val rad = Math.toRadians(22.0)
        val cosA = kotlin.math.cos(rad).toFloat()
        val sinA = kotlin.math.sin(rad).toFloat()

        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = x - cx
                val dy = y - cy
                val lx = dx * cosA + dy * sinA
                val ly = -dx * sinA + dy * cosA
                if (kotlin.math.abs(lx) <= halfW && kotlin.math.abs(ly) <= halfH) {
                    val isText = kotlin.math.abs(lx) <= halfW * 0.72f && (ly.toInt() % 6 == 0)
                    luma[y * w + x] = if (isText) 65 else 232
                }
            }
        }

        fun rotatedCorner(sx: Float, sy: Float): CornerPoint {
            val rx = cx + sx * halfW * cosA - sy * halfH * sinA
            val ry = cy + sx * halfW * sinA + sy * halfH * cosA
            return CornerPoint(rx / (w - 1), ry / (h - 1))
        }
        val expected = listOf(
            rotatedCorner(-1f, -1f),
            rotatedCorner(1f, -1f),
            rotatedCorner(1f, 1f),
            rotatedCorner(-1f, 1f)
        )

        val detected = PaperCornerDetector.detectCornersFromLuma(luma, w, h)
        assertEquals(4, detected.size)
        assertTrue(PaperCornerDetector.isValidQuad(detected))
        for (exp in expected) {
            val minDist = detected.minOf {
                kotlin.math.hypot((it.x - exp.x).toDouble(), (it.y - exp.y).toDouble())
            }
            assertTrue("Expected rotated corner $exp near $detected (dist=$minDist)", minDist < 0.08)
        }
    }

    @Test
    fun `paper corner detector handles uneven lighting shadow gradient across sheet`() {
        val w = 160
        val h = 120
        val luma = IntArray(w * h)
        for (y in 0 until h) {
            val ny = y.toFloat() / (h - 1)
            for (x in 0 until w) {
                val nx = x.toFloat() / (w - 1)
                val shade = (nx * 40f).toInt()
                val isPaper = nx in 0.18f..0.82f && ny in 0.15f..0.85f
                luma[y * w + x] = if (isPaper) {
                    (235 - shade).coerceIn(150, 255)
                } else {
                    (65 - shade / 2).coerceIn(20, 90)
                }
            }
        }

        val detected = PaperCornerDetector.detectCornersFromLuma(luma, w, h)
        assertEquals(4, detected.size)
        assertTrue(PaperCornerDetector.isValidQuad(detected))
        assertEquals(0.18f, detected[0].x, 0.06f)
        assertEquals(0.15f, detected[0].y, 0.06f)
        assertEquals(0.82f, detected[1].x, 0.06f)
        assertEquals(0.15f, detected[1].y, 0.06f)
        assertEquals(0.82f, detected[2].x, 0.06f)
        assertEquals(0.85f, detected[2].y, 0.06f)
        assertEquals(0.18f, detected[3].x, 0.06f)
        assertEquals(0.85f, detected[3].y, 0.06f)
    }

    @Test
    fun `formula evaluator supports currencies date time formats date parsing and zero padded numbers`() {
        val cells = mapOf(
            (0 to 0) to ExcelCell(0, 0, "1250.5", formatType = CellFormatType.CURRENCY_USD),
            (1 to 0) to ExcelCell(1, 0, "980", formatType = CellFormatType.CURRENCY_EUR),
            (2 to 0) to ExcelCell(2, 0, "15000", formatType = CellFormatType.CURRENCY_JPY),
            (3 to 0) to ExcelCell(3, 0, "788574666", numberFormatCode = "0000000000"),
            (4 to 0) to ExcelCell(4, 0, "46000.625", formatType = CellFormatType.DATETIME_DMY),
            (5 to 0) to ExcelCell(5, 0, "0.625", formatType = CellFormatType.TIME_HM),
            (6 to 0) to ExcelCell(6, 0, "09/12/2025", formatType = CellFormatType.DATE_YMD),
            (7 to 0) to ExcelCell(7, 0, "2025-12-09", formatType = CellFormatType.DATE_MDY),
            (8 to 0) to ExcelCell(8, 0, "14:30:05", formatType = CellFormatType.TIME_HMS)
        )
        val evaluated = FormulaEvaluator.evaluateSheet(ExcelSheet("Formats", cells = cells))
        assertEquals("$1,250.50", evaluated.getCell(0, 0).evaluatedValue)
        assertEquals("€980.00", evaluated.getCell(1, 0).evaluatedValue)
        assertEquals("¥15,000", evaluated.getCell(2, 0).evaluatedValue)
        assertEquals("0788574666", evaluated.getCell(3, 0).evaluatedValue)
        assertEquals("09/12/2025 15:00", evaluated.getCell(4, 0).evaluatedValue)
        assertEquals("15:00", evaluated.getCell(5, 0).evaluatedValue)
        assertEquals("2025-12-09", evaluated.getCell(6, 0).evaluatedValue)
        assertEquals("12/09/2025", evaluated.getCell(7, 0).evaluatedValue)
        assertEquals("14:30:05", evaluated.getCell(8, 0).evaluatedValue)
    }

    @Test
    fun `xlsx roundtrip preserves currency and date time cell formats and selection range helpers`() {
        val sheet = ExcelSheet(
            name = "Tài chính",
            cells = mapOf(
                (0 to 0) to ExcelCell(0, 0, "2500000", formatType = CellFormatType.CURRENCY_VND),
                (0 to 1) to ExcelCell(0, 1, "199.95", formatType = CellFormatType.CURRENCY_USD),
                (1 to 0) to ExcelCell(1, 0, "46000", formatType = CellFormatType.DATE_DMY),
                (1 to 1) to ExcelCell(1, 1, "0.375", formatType = CellFormatType.TIME_HM)
            )
        )
        val wb = ExcelWorkbookModel("Roundtrip", listOf(FormulaEvaluator.evaluateSheet(sheet)))
        val baos = ByteArrayOutputStream()
        XlsxEngine.writeXlsx(wb, baos)
        val parsed = XlsxEngine.parseXlsx(ByteArrayInputStream(baos.toByteArray()), wb.title)
        val s = parsed.sheets[0]

        assertEquals(CellFormatType.CURRENCY_VND, s.getCell(0, 0).formatType)
        assertEquals(CellFormatType.CURRENCY_USD, s.getCell(0, 1).formatType)
        assertEquals(CellFormatType.DATE_DMY, s.getCell(1, 0).formatType)
        assertEquals(CellFormatType.TIME_HM, s.getCell(1, 1).formatType)
        assertEquals("2,500,000 ₫", s.getCell(0, 0).evaluatedValue)
        assertEquals("$199.95", s.getCell(0, 1).evaluatedValue)
        assertEquals("09/12/2025", s.getCell(1, 0).evaluatedValue)
        assertEquals("09:00", s.getCell(1, 1).evaluatedValue)

        val norm = com.example.domain.model.CellSelectionRange(5, 3, 2, 1).normalized()
        assertEquals(2, norm.startRow)
        assertEquals(5, norm.endRow)
        assertEquals(1, norm.startCol)
        assertEquals(3, norm.endCol)
        assertFalse(norm.isSingleCell)
        assertEquals(12, norm.cellCount)
        assertTrue(MergedCellRange(3, 2, 4, 2).intersects(norm))
        assertFalse(MergedCellRange(0, 0, 1, 1).intersects(norm))
    }

    @Test
    fun `external file helper detects pdf docx xlsx without filename extension and parses xls html tables`() {
        val pdfBytes = "%PDF-1.4\n%fake pdf bytes".toByteArray()
        val pdfDetected = com.example.engine.ExternalFileHelper.detectFileType("12345", "application/octet-stream", pdfBytes)
        assertEquals(com.example.domain.model.DocType.PDF, pdfDetected.docType)
        assertEquals(com.example.engine.ExternalContainerKind.PDF, pdfDetected.containerKind)

        val wordStream = ByteArrayOutputStream()
        DocxEngine.writeDocx(
            WordDocumentModel("Test", listOf(WordBlock.Paragraph(WordParagraph(text = "Xin chào")))),
            wordStream
        )
        val docxDetected = com.example.engine.ExternalFileHelper.detectFileType("document", null, wordStream.toByteArray())
        assertEquals(com.example.domain.model.DocType.WORD, docxDetected.docType)
        assertEquals(com.example.engine.ExternalContainerKind.DOCX_ZIP, docxDetected.containerKind)

        val excelStream = ByteArrayOutputStream()
        XlsxEngine.writeXlsx(
            ExcelWorkbookModel("TestXlsx", listOf(ExcelSheet(name = "S1", cells = mapOf((0 to 0) to ExcelCell(0, 0, "100"))))),
            excelStream
        )
        val xlsxDetected = com.example.engine.ExternalFileHelper.detectFileType("attachment", "application/octet-stream", excelStream.toByteArray())
        assertEquals(com.example.domain.model.DocType.EXCEL, xlsxDetected.docType)
        assertEquals(com.example.engine.ExternalContainerKind.XLSX_ZIP, xlsxDetected.containerKind)

        val htmlXls = "<html><body><table><tr><th>Họ tên</th><th>Số tiền</th></tr><tr><td>Nguyễn An</td><td>500000</td></tr></table></body></html>".toByteArray()
        val htmlDetected = com.example.engine.ExternalFileHelper.detectFileType("SaoKe.xls", "application/vnd.ms-excel", htmlXls)
        assertEquals(com.example.domain.model.DocType.EXCEL, htmlDetected.docType)
        assertEquals(com.example.engine.ExternalContainerKind.HTML_OR_XML_TABLE, htmlDetected.containerKind)
        val wb = com.example.engine.ExternalFileHelper.parseHtmlOrXmlTableToWorkbook(htmlXls, "SaoKe")
        assertEquals("Họ tên", wb.sheets[0].getCell(0, 0).evaluatedValue)
        assertEquals("Nguyễn An", wb.sheets[0].getCell(1, 0).evaluatedValue)
        assertEquals("500000", wb.sheets[0].getCell(1, 1).evaluatedValue)
    }

    @Test
    fun `biff8 xls binary parser reads OLE2 workbook streams sheets merged cells sst continue and borders`() {
        fun u16(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte())
        fun i32(v: Int) = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 24) and 0xFF).toByte()
        )
        fun rec(op: Int, payload: ByteArray): ByteArray = u16(op) + u16(payload.size) + payload
        fun xlStr16(s: String): ByteArray {
            val bytes = s.toByteArray(Charsets.UTF_16LE)
            return u16(s.length) + byteArrayOf(0x01) + bytes
        }
        fun xlStr8(s: String): ByteArray {
            val bytes = s.toByteArray(Charsets.UTF_16LE)
            return byteArrayOf(s.length.toByte(), 0x01) + bytes
        }

        // Build Workbook stream: Globals BOF -> FONT -> XF -> BOUNDSHEET -> SST -> CONTINUE -> EOF -> Sheet BOF -> MERGECELLS -> LABELSST -> RK -> EOF
        val globalsPrefix = ByteArrayOutputStream()
        globalsPrefix.write(rec(0x0809, u16(0x0600) + u16(0x0005) + ByteArray(12)))
        // FONT (bold Arial 12pt) - noise name "MingLiU" must NEVER appear as a cell!
        val fontPayload = u16(240) + u16(0) + u16(8) + u16(700) + ByteArray(6) + xlStr8("MingLiU")
        globalsPrefix.write(rec(0x0031, fontPayload))
        // XF[0]: bold + center + thin borders on all 4 sides
        val xfPayload = u16(0) + u16(0) + u16(0) + byteArrayOf(0x12.toByte(), 0, 0, 0) +
            i32(0x00001111) + i32(0) + u16(0)
        globalsPrefix.write(rec(0x00E0, xfPayload))

        // Reserve BOUNDSHEET offset placeholder
        val bsOffsetPos = globalsPrefix.size()
        val sheetName = "CREW LIST"
        val placeholderBs = rec(0x0085, i32(0) + u16(0) + xlStr8(sheetName))
        globalsPrefix.write(placeholderBs)

        // SST with 2 strings split across SST + CONTINUE to exercise continuation boundary
        val s0 = "NGUYỄN MINH TRÍ"
        val s1 = "MASTER"
        val sstPayload = i32(2) + i32(2) + xlStr16(s0)
        globalsPrefix.write(rec(0x00FC, sstPayload))
        // CONTINUE starts with second string cleanly
        globalsPrefix.write(rec(0x003C, xlStr16(s1)))
        globalsPrefix.write(rec(0x000A, ByteArray(0))) // EOF Globals

        val sheetStartOffset = globalsPrefix.size()
        val sheetBuf = ByteArrayOutputStream()
        sheetBuf.write(globalsPrefix.toByteArray())
        sheetBuf.write(rec(0x0809, u16(0x0600) + u16(0x0010) + ByteArray(12)))
        sheetBuf.write(rec(0x007D, u16(0) + u16(0) + u16(20 * 256) + u16(0) + u16(0) + u16(0)))
        sheetBuf.write(rec(0x0208, u16(0) + u16(0) + u16(2) + u16(480) + ByteArray(8)))
        sheetBuf.write(rec(0x00FD, u16(0) + u16(0) + u16(0) + i32(0))) // (0,0) = NGUYỄN MINH TRÍ
        sheetBuf.write(rec(0x00FD, u16(0) + u16(1) + u16(0) + i32(1))) // (0,1) = MASTER
        sheetBuf.write(rec(0x027E, u16(1) + u16(0) + u16(0) + i32((22 shl 2) or 0x02))) // (1,0) = 22 via RK
        sheetBuf.write(rec(0x00E5, u16(1) + u16(0) + u16(0) + u16(1) + u16(2))) // MERGECELLS (0,1..0,2)
        sheetBuf.write(rec(0x000A, ByteArray(0))) // EOF Sheet

        val workbookBytes = sheetBuf.toByteArray()
        // Patch BOUNDSHEET bofOffset
        val offBytes = i32(sheetStartOffset)
        System.arraycopy(offBytes, 0, workbookBytes, bsOffsetPos + 4, 4)

        // Wrap Workbook stream inside a valid 512-byte-sector OLE2 Compound File
        // Layout: Header (512B), Sector 0 = FAT, Sector 1 = Directory, Sector 2+ = Workbook (size padded >= 4096)
        val paddedWorkbook = workbookBytes.copyOf(maxOf(4096, ((workbookBytes.size + 511) / 512) * 512))
        val wbSectors = paddedWorkbook.size / 512
        val totalSectors = 2 + wbSectors
        val ole = ByteArray((1 + totalSectors) * 512)
        val ob = java.nio.ByteBuffer.wrap(ole).order(java.nio.ByteOrder.LITTLE_ENDIAN)

        // OLE2 Header
        val magic = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte())
        System.arraycopy(magic, 0, ole, 0, 8)
        ob.putShort(0x18, 0x003E) // minor version
        ob.putShort(0x1A, 0x0003) // major version 3
        ob.putShort(0x1C, 0xFFFE.toShort()) // byte order
        ob.putShort(0x1E, 9) // sector shift 512
        ob.putShort(0x20, 6) // mini sector shift 64
        ob.putInt(0x2C, 1) // 1 FAT sector
        ob.putInt(0x30, 1) // first Dir sector = 1
        ob.putInt(0x38, 4096) // mini cutoff
        ob.putInt(0x3C, -2) // no miniFAT
        ob.putInt(0x44, -2) // no DIFAT
        ob.putInt(0x4C, 0) // FAT[0] = sector 0
        for (i in 1 until 109) ob.putInt(0x4C + i * 4, -1)

        // Sector 0: FAT
        val fatOff = 512
        ob.putInt(fatOff + 0 * 4, -3) // FATSECT
        ob.putInt(fatOff + 1 * 4, -2) // Dir ENDOFCHAIN
        for (s in 0 until wbSectors) {
            val sid = 2 + s
            ob.putInt(fatOff + sid * 4, if (s == wbSectors - 1) -2 else sid + 1)
        }
        for (s in totalSectors until 128) ob.putInt(fatOff + s * 4, -1)

        // Sector 1: Directory (Entry 0 = Root Entry, Entry 1 = Workbook)
        val dirOff = 512 + 512
        val rootName = "Root Entry\u0000".toByteArray(Charsets.UTF_16LE)
        System.arraycopy(rootName, 0, ole, dirOff, rootName.size)
        ob.putShort(dirOff + 0x40, rootName.size.toShort())
        ole[dirOff + 0x42] = 5 // Root Storage
        ob.putInt(dirOff + 0x74, -2)

        val e1 = dirOff + 128
        val wbName = "Workbook\u0000".toByteArray(Charsets.UTF_16LE)
        System.arraycopy(wbName, 0, ole, e1, wbName.size)
        ob.putShort(e1 + 0x40, wbName.size.toShort())
        ole[e1 + 0x42] = 2 // Stream
        ob.putInt(e1 + 0x74, 2) // start sector = 2
        ob.putInt(e1 + 0x78, workbookBytes.size)

        // Sector 2+: Workbook stream
        System.arraycopy(paddedWorkbook, 0, ole, 512 + 2 * 512, paddedWorkbook.size)

        // Verify detection even with extensionless Zalo-like filename + octet-stream MIME
        val detected = com.example.engine.ExternalFileHelper.detectFileType(
            "e029113a9713d30fea",
            "application/octet-stream",
            ole
        )
        assertEquals(com.example.domain.model.DocType.EXCEL, detected.docType)
        assertEquals(com.example.engine.ExternalContainerKind.LEGACY_OLE2, detected.containerKind)

        val wb = com.example.engine.ExternalFileHelper.extractLegacyOle2ToWorkbook(ole, "Crew")
        assertEquals(1, wb.sheets.size)
        val s = wb.sheets[0]
        assertEquals("CREW LIST", s.name)
        assertEquals("NGUYỄN MINH TRÍ", s.getCell(0, 0).evaluatedValue)
        assertEquals("MASTER", s.getCell(0, 1).evaluatedValue)
        assertEquals("22", s.getCell(1, 0).evaluatedValue)
        assertTrue(s.getCell(0, 0).isBold)
        assertTrue(s.getCell(0, 0).borders.hasAnyBorder)
        assertEquals(MergedCellRange(0, 1, 0, 2), s.mergedRanges.first())
    }

    @Test
    fun `biff8 xls with codepage 1200 decodes compressed latin strings mid-string continue switches rich runs and dot dates cleanly`() {
        fun u16(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte())
        fun i32(v: Int) = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 24) and 0xFF).toByte()
        )
        fun f64(v: Double): ByteArray = java.nio.ByteBuffer.allocate(8)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putDouble(v)
            .array()
        fun rec(op: Int, payload: ByteArray): ByteArray = u16(op) + u16(payload.size) + payload
        fun xlStr16Compressed(s: String): ByteArray {
            val bytes = s.toByteArray(Charsets.ISO_8859_1)
            return u16(s.length) + byteArrayOf(0x00) + bytes
        }
        fun xlStr8Compressed(s: String): ByteArray {
            val bytes = s.toByteArray(Charsets.ISO_8859_1)
            return byteArrayOf(s.length.toByte(), 0x00) + bytes
        }

        // Regression test: real Excel BIFF8 files set CODEPAGE=1200 (0x04B0) while storing ASCII/Latin strings
        // as compressed 1-byte-per-char (flags=0x00). Previously CODEPAGE=1200 wrongly used UTF-16LE, producing CJK + U+FFFD!
        val globalsPrefix = ByteArrayOutputStream()
        globalsPrefix.write(rec(0x0809, u16(0x0600) + u16(0x0005) + ByteArray(12)))
        globalsPrefix.write(rec(0x0042, u16(1200))) // OP_CODEPAGE = 1200 (0x04B0)
        globalsPrefix.write(rec(0x0031, u16(200) + u16(0) + u16(8) + u16(400) + ByteArray(6) + xlStr8Compressed("Arial")))
        globalsPrefix.write(rec(0x041E, u16(164) + xlStr16Compressed("dd.mm.yyyy")))
        globalsPrefix.write(rec(0x041E, u16(165) + xlStr16Compressed("[$-409]dd-mmm-yy;@")))

        // XF[0]: General align (alc=0), no borders -> numbers RIGHT, text LEFT
        globalsPrefix.write(rec(0x00E0, u16(0) + u16(0) + u16(0) + byteArrayOf(0x00, 0, 0, 0) + i32(0) + i32(0) + u16(0)))
        // XF[1]: Date fmt 164 ("dd.mm.yyyy"), Center align (alc=2), thin borders
        globalsPrefix.write(rec(0x00E0, u16(0) + u16(164) + u16(0) + byteArrayOf(0x12, 0, 0, 0) + i32(0x00001111) + i32(0) + u16(0)))
        // XF[2]: Center Across Selection (alc=6)
        globalsPrefix.write(rec(0x00E0, u16(0) + u16(0) + u16(0) + byteArrayOf(0x06, 0, 0, 0) + i32(0) + i32(0) + u16(0)))

        val bsOffsetPos = globalsPrefix.size()
        globalsPrefix.write(rec(0x0085, i32(0) + u16(0) + xlStr8Compressed("CREW LIST")))

        // SST (7 unique strings) exercising compressed, empty, rich+ext metadata, and CONTINUE compression flag switch:
        // s0="CREW LIST" (compressed), s1="M" (1-byte odd!), s2="VNM" (3-byte odd!),
        // s3="NGUYEN MINH TRI" (compressed), s4="" (empty),
        // s5="CAPTAIN " + "THỦY THỦ" split mid-string across CONTINUE (compressed -> UTF-16LE!),
        // s6="MASTER" (compressed with cRun=2 and cbExtRst=6), followed cleanly by s7="OK"
        val s5Part1 = "CAPTAIN "
        val s5Part2 = "THỦY THỦ"
        val sstChunk0 = ByteArrayOutputStream().apply {
            write(i32(8))
            write(i32(8))
            write(xlStr16Compressed("CREW LIST"))
            write(xlStr16Compressed("M"))
            write(xlStr16Compressed("VNM"))
            write(xlStr16Compressed("NGUYEN MINH TRI"))
            write(xlStr16Compressed(""))
            // s5 starts compressed in chunk 0, total 16 chars
            write(u16(s5Part1.length + s5Part2.length))
            write(0x00)
            write(s5Part1.toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()

        val sstChunk1 = ByteArrayOutputStream().apply {
            // Continuation flag byte = 0x01 (switches mid-string from compressed to UTF-16LE!)
            write(0x01)
            write(s5Part2.toByteArray(Charsets.UTF_16LE))
            // s6: rich + asian ext ("MASTER", cRun=2 -> 8 bytes, cbExt=6 -> 6 bytes)
            write(u16(6))
            write(0x0C) // flags: compressed + hasAsianExt (0x04) + hasRich (0x08)
            write(u16(2))
            write(i32(6))
            write("MASTER".toByteArray(Charsets.ISO_8859_1))
            write(ByteArray(8)) // 2 * 4B formatting runs
            write(ByteArray(6)) // 6B phonetic ExtRst
            // s7: trailing compressed string after metadata
            write(xlStr16Compressed("OK"))
        }.toByteArray()

        globalsPrefix.write(rec(0x00FC, sstChunk0))
        globalsPrefix.write(rec(0x003C, sstChunk1))
        globalsPrefix.write(rec(0x000A, ByteArray(0)))

        val sheetStartOffset = globalsPrefix.size()
        val sheetBuf = ByteArrayOutputStream()
        sheetBuf.write(globalsPrefix.toByteArray())
        sheetBuf.write(rec(0x0809, u16(0x0600) + u16(0x0010) + ByteArray(12)))
        sheetBuf.write(rec(0x00FD, u16(0) + u16(0) + u16(2) + i32(0))) // A1 = "CREW LIST" (XF 2)
        sheetBuf.write(rec(0x00FD, u16(1) + u16(0) + u16(0) + i32(3))) // A2 = "NGUYEN MINH TRI"
        sheetBuf.write(rec(0x00FD, u16(1) + u16(1) + u16(0) + i32(2))) // B2 = "VNM"
        sheetBuf.write(rec(0x00FD, u16(1) + u16(2) + u16(0) + i32(1))) // C2 = "M"
        sheetBuf.write(rec(0x00FD, u16(1) + u16(3) + u16(0) + i32(5))) // D2 = "CAPTAIN THỦY THỦ"
        sheetBuf.write(rec(0x00FD, u16(1) + u16(4) + u16(0) + i32(6))) // E2 = "MASTER"
        sheetBuf.write(rec(0x00FD, u16(1) + u16(5) + u16(0) + i32(7))) // F2 = "OK"
        sheetBuf.write(rec(0x00FD, u16(1) + u16(6) + u16(0) + i32(4))) // G2 = ""
        sheetBuf.write(rec(0x0204, u16(2) + u16(0) + u16(0) + xlStr16Compressed("PORT ENTRY"))) // OP_LABEL
        // Cached string FORMULA + OP_STRING (XF 0)
        val formulaPayload = ByteArray(20).apply {
            System.arraycopy(u16(2), 0, this, 0, 2)
            System.arraycopy(u16(1), 0, this, 2, 2)
            System.arraycopy(u16(0), 0, this, 4, 2)
            this[6] = 0
            this[12] = 0xFF.toByte()
            this[13] = 0xFF.toByte()
        }
        sheetBuf.write(rec(0x0006, formulaPayload))
        sheetBuf.write(rec(0x0207, xlStr16Compressed("22 CREW")))
        // Number: serial 30018 (08.03.1982) with XF[1] ("dd.mm.yyyy") + XF[0] plain number 15
        sheetBuf.write(rec(0x0203, u16(2) + u16(2) + u16(1) + f64(30018.0)))
        sheetBuf.write(rec(0x027E, u16(2) + u16(3) + u16(0) + i32((15 shl 2) or 0x02)))
        sheetBuf.write(rec(0x000A, ByteArray(0)))

        val workbookBytes = sheetBuf.toByteArray()
        System.arraycopy(i32(sheetStartOffset), 0, workbookBytes, bsOffsetPos + 4, 4)

        val wb = com.example.engine.Biff8XlsParser.parseWorkbookStream(workbookBytes, "CREW LIST")!!
        val s = wb.sheets[0]
        assertEquals("CREW LIST", s.name)
        assertEquals("CREW LIST", s.getCell(0, 0).evaluatedValue)
        assertEquals(TextAlignType.CENTER, s.getCell(0, 0).align)
        assertEquals("NGUYEN MINH TRI", s.getCell(1, 0).evaluatedValue)
        assertEquals("VNM", s.getCell(1, 1).evaluatedValue)
        assertEquals("M", s.getCell(1, 2).evaluatedValue)
        assertEquals("CAPTAIN THỦY THỦ", s.getCell(1, 3).evaluatedValue)
        assertEquals("MASTER", s.getCell(1, 4).evaluatedValue)
        assertEquals("OK", s.getCell(1, 5).evaluatedValue)
        assertEquals("", s.getCell(1, 6).evaluatedValue)
        assertEquals("PORT ENTRY", s.getCell(2, 0).evaluatedValue)
        assertEquals("22 CREW", s.getCell(2, 1).evaluatedValue)
        assertEquals("08.03.1982", s.getCell(2, 2).evaluatedValue)
        assertEquals("15", s.getCell(2, 3).evaluatedValue)
        assertEquals(TextAlignType.RIGHT, s.getCell(2, 3).align) // General numeric aligns RIGHT

        // Verify .xls -> .xlsx -> parseXlsx roundtrip keeps strings & dot-separated date format intact
        val xlsxOut = ByteArrayOutputStream()
        XlsxEngine.writeXlsx(wb, xlsxOut)
        val roundtripped = XlsxEngine.parseXlsx(ByteArrayInputStream(xlsxOut.toByteArray()), wb.title).sheets[0]
        assertEquals("CREW LIST", roundtripped.name)
        assertEquals("M", roundtripped.getCell(1, 2).evaluatedValue)
        assertEquals("CAPTAIN THỦY THỦ", roundtripped.getCell(1, 3).evaluatedValue)
        assertEquals("08.03.1982", roundtripped.getCell(2, 2).evaluatedValue)
        assertEquals("dd.mm.yyyy", roundtripped.getCell(2, 2).numberFormatCode)

        // Verify FormulaEvaluator dot & month-name date patterns directly
        val dateFormats = FormulaEvaluator.evaluateSheet(
            ExcelSheet(
                name = "Dates",
                cells = mapOf(
                    (0 to 0) to ExcelCell(0, 0, "30018", formatType = CellFormatType.DATE_DMY, numberFormatCode = "[$-409]dd\\.mm\\.yyyy;@"),
                    (1 to 0) to ExcelCell(1, 0, "30018", formatType = CellFormatType.DATE_DMY, numberFormatCode = "dd-mmm-yy")
                )
            )
        )
        assertEquals("08.03.1982", dateFormats.getCell(0, 0).evaluatedValue)
        assertEquals("08-Mar-82", dateFormats.getCell(1, 0).evaluatedValue)
    }

    @Test
    fun `formula evaluator evaluates cross sheet refs quoted sheet names dollar refs concat and cached fallback`() {
        val cvSheet = ExcelSheet(
            name = "CV",
            cells = mapOf(
                (0 to 1) to ExcelCell(0, 1, "VŨ KHÁNH HỘI"),
                (1 to 1) to ExcelCell(1, 1, "2/O"),
                (2 to 1) to ExcelCell(2, 1, "100"),
                (3 to 1) to ExcelCell(3, 1, "250"),
                (4 to 1) to ExcelCell(4, 1, "46000", formatType = CellFormatType.DATE_DMY)
            )
        )
        val cardSheet = ExcelSheet(
            name = "Card in dán hồ sơ",
            cells = mapOf(
                (0 to 1) to ExcelCell(0, 1, "=CV!B1"),
                (1 to 1) to ExcelCell(1, 1, "=CV!\$B\$2"),
                (2 to 1) to ExcelCell(2, 1, "=CV!B1&\" - \"&CV!B2"),
                (3 to 1) to ExcelCell(3, 1, "=SUM(CV!B3:B4)"),
                (4 to 1) to ExcelCell(4, 1, "=CV!B5"),
                (5 to 1) to ExcelCell(5, 1, "=CV!Z99"),
                (6 to 1) to ExcelCell(6, 1, "=IFERROR(1/0, \"AN TOÀN\")"),
                (7 to 1) to ExcelCell(7, 1, "=VLOOKUP(B1, CV!A1:B5, 2, FALSE)", cachedFormulaValue = "CACHED_OK")
            )
        )
        val thirdSheet = ExcelSheet(
            name = "HỒ SƠ",
            cells = mapOf(
                (0 to 0) to ExcelCell(0, 0, "='Card in dán hồ sơ'!\$B\$1"),
                (1 to 0) to ExcelCell(1, 0, "='HỒ SƠ'!A3"),
                (2 to 0) to ExcelCell(2, 0, "='HỒ SƠ'!A2")
            )
        )

        val evaluated = FormulaEvaluator.evaluateWorkbook(
            ExcelWorkbookModel("Seaman CV", listOf(cardSheet, cvSheet, thirdSheet))
        )
        val outCard = evaluated.sheets[0]
        val outThird = evaluated.sheets[2]

        assertEquals("VŨ KHÁNH HỘI", outCard.getCell(0, 1).evaluatedValue)
        assertFalse(outCard.getCell(0, 1).hasError)
        assertEquals("2/O", outCard.getCell(1, 1).evaluatedValue)
        assertEquals("VŨ KHÁNH HỘI - 2/O", outCard.getCell(2, 1).evaluatedValue)
        assertEquals("350", outCard.getCell(3, 1).evaluatedValue)
        assertEquals("09/12/2025", outCard.getCell(4, 1).evaluatedValue)
        assertEquals("", outCard.getCell(5, 1).evaluatedValue)
        assertEquals("AN TOÀN", outCard.getCell(6, 1).evaluatedValue)
        assertEquals("CACHED_OK", outCard.getCell(7, 1).evaluatedValue)
        assertFalse(outCard.getCell(7, 1).hasError)

        assertEquals("VŨ KHÁNH HỘI", outThird.getCell(0, 0).evaluatedValue)
        assertEquals("#CYCLE!", outThird.getCell(1, 0).evaluatedValue)
        assertTrue(outThird.getCell(1, 0).hasError)
    }

    @Test
    fun `xlsx roundtrip preserves embedded drawing images and cross sheet formulas`() {
        val samplePng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        )
        val cvSheet = ExcelSheet(
            name = "CV",
            cells = mapOf(
                (0 to 1) to ExcelCell(0, 1, "VŨ KHÁNH HỘI")
            ),
            images = listOf(
                com.example.domain.model.ExcelImage(
                    fileName = "portrait.png",
                    bytes = samplePng,
                    fromRow = 0,
                    fromCol = 9,
                    fromColOffDp = 4f,
                    fromRowOffDp = 2f,
                    toRow = 4,
                    toCol = 9,
                    toColOffDp = 80f,
                    toRowOffDp = 120f
                ),
                com.example.domain.model.ExcelImage(
                    fileName = "stamp.png",
                    bytes = samplePng,
                    fromRow = 10,
                    fromCol = 1,
                    widthDp = 96f,
                    heightDp = 48f
                )
            )
        )
        val cardSheet = ExcelSheet(
            name = "Card in dán hồ sơ",
            cells = mapOf(
                (0 to 1) to ExcelCell(0, 1, "=CV!B1")
            )
        )

        val evaluated = FormulaEvaluator.evaluateWorkbook(
            ExcelWorkbookModel("Seaman", listOf(cardSheet, cvSheet))
        )
        val baos = ByteArrayOutputStream()
        XlsxEngine.writeXlsx(evaluated, baos)
        val reparsed = XlsxEngine.parseXlsx(ByteArrayInputStream(baos.toByteArray()), "Seaman")

        assertEquals(2, reparsed.sheets.size)
        assertEquals("VŨ KHÁNH HỘI", reparsed.sheets[0].getCell(0, 1).evaluatedValue)
        assertFalse(reparsed.sheets[0].getCell(0, 1).hasError)

        val parsedCv = reparsed.sheets[1]
        assertEquals(2, parsedCv.images.size)
        assertEquals(0, parsedCv.images[0].fromRow)
        assertEquals(9, parsedCv.images[0].fromCol)
        assertEquals(4, parsedCv.images[0].toRow)
        assertEquals(9, parsedCv.images[0].toCol)
        assertTrue(parsedCv.images[0].bytes.contentEquals(samplePng))
        assertEquals(10, parsedCv.images[1].fromRow)
        assertEquals(1, parsedCv.images[1].fromCol)
        assertEquals(96f, parsedCv.images[1].widthDp ?: 0f, 1.0f)
        assertEquals(48f, parsedCv.images[1].heightDp ?: 0f, 1.0f)
    }

    @Test
    fun `biff8 xls parser extracts embedded escher png images with cell anchors`() {
        fun u16(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte())
        fun i32(v: Int) = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 24) and 0xFF).toByte()
        )
        fun rec(op: Int, payload: ByteArray): ByteArray = u16(op) + u16(payload.size) + payload
        fun escherRec(verAndInst: Int, type: Int, payload: ByteArray): ByteArray =
            u16(verAndInst) + u16(type) + i32(payload.size) + payload
        fun xlStr8(s: String): ByteArray = byteArrayOf(s.length.toByte(), 0x00) + s.toByteArray(Charsets.ISO_8859_1)

        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02, 0x03, 0x04)
        // Blip PNG (0xF01E), inst=0x6E0 (bit 0 = 0 -> 17-byte header before raw PNG bytes)
        val blipPayload = ByteArray(17) + fakePng
        val blipRecord = escherRec((0x6E0 shl 4) or 0x00, 0xF01E, blipPayload)
        // BSE (0xF007): 36-byte fixed header + inline blipRecord
        val bsePayload = ByteArray(36) + blipRecord
        val bseRecord = escherRec((6 shl 4) or 0x02, 0xF007, bsePayload)
        val bStore = escherRec((1 shl 4) or 0x0F, 0xF001, bseRecord)
        val dggContainer = escherRec(0x000F, 0xF000, bStore)

        // Sheet Escher SpContainer with Opt (pib=1) and ClientAnchor (col1=9, row1=0 .. col2=9, row2=4)
        val optPayload = u16(0x0104) + i32(1)
        val optRec = escherRec((1 shl 4) or 0x03, 0xF00B, optPayload)
        val anchorPayload = u16(0) + u16(9) + u16(0) + u16(0) + u16(0) + u16(9) + u16(1024) + u16(4) + u16(256)
        val anchorRec = escherRec(0x0000, 0xF010, anchorPayload)
        val spContainer = escherRec(0x000F, 0xF004, optRec + anchorRec)
        val dgContainer = escherRec(0x000F, 0xF002, spContainer)

        val globalsPrefix = ByteArrayOutputStream()
        globalsPrefix.write(rec(0x0809, u16(0x0600) + u16(0x0005) + ByteArray(12)))
        val bsOffsetPos = globalsPrefix.size()
        globalsPrefix.write(rec(0x0085, i32(0) + u16(0) + xlStr8("CV")))
        globalsPrefix.write(rec(0x00EB, dggContainer)) // OP_MSODRAWINGGROUP
        globalsPrefix.write(rec(0x000A, ByteArray(0)))

        val sheetStartOffset = globalsPrefix.size()
        val sheetBuf = ByteArrayOutputStream()
        sheetBuf.write(globalsPrefix.toByteArray())
        sheetBuf.write(rec(0x0809, u16(0x0600) + u16(0x0010) + ByteArray(12)))
        sheetBuf.write(rec(0x00EC, dgContainer)) // OP_MSODRAWING
        sheetBuf.write(rec(0x000A, ByteArray(0)))

        val workbookBytes = sheetBuf.toByteArray()
        System.arraycopy(i32(sheetStartOffset), 0, workbookBytes, bsOffsetPos + 4, 4)

        val wb = com.example.engine.Biff8XlsParser.parseWorkbookStream(workbookBytes, "CV")!!
        val s = wb.sheets[0]
        assertEquals(1, s.images.size)
        val img = s.images[0]
        assertEquals(0, img.fromRow)
        assertEquals(9, img.fromCol)
        assertEquals(4, img.toRow)
        assertEquals(9, img.toCol)
        assertTrue(img.fileName.endsWith(".png"))
        assertTrue(img.bytes.contentEquals(fakePng))
    }

    @Test
    fun `zoom math keeps focal point invariant during pinch and settles centered horizontal and vertical anchors`() {
        val focal = androidx.compose.ui.geometry.Offset(320f, 480f)
        val step1 = com.example.ui.components.ZoomMath.stepFocalPreview(
            current = com.example.ui.components.FocalZoomTransform.Identity,
            baseZoom = 1.0f,
            zoomFactor = 1.5f,
            centroid = focal,
            panDelta = androidx.compose.ui.geometry.Offset.Zero,
            minZoom = 0.30f,
            maxZoom = 3.0f,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1800f
        )
        assertEquals(1.5f, step1.previewScale, 0.001f)
        // Point (focal.x, focal.y) before transform maps to focal.x * scale + tx == focal.x
        assertEquals(focal.x, focal.x * step1.previewScale + step1.tx, 0.01f)
        assertEquals(focal.y, focal.y * step1.previewScale + step1.ty, 0.01f)

        // Clamps to maxZoom when zooming further
        val clampedMax = com.example.ui.components.ZoomMath.stepFocalPreview(
            current = step1,
            baseZoom = 1.0f,
            zoomFactor = 4.0f,
            centroid = focal,
            panDelta = androidx.compose.ui.geometry.Offset(12f, -18f),
            minZoom = 0.30f,
            maxZoom = 3.0f,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1800f
        )
        assertEquals(3.0f, clampedMax.previewScale, 0.001f)

        // Centered page (1040px inside 1080px viewport -> 20px left margin) zoomed 2x around x=800 (tx=-800)
        // Point u=780 inside page was at 20 + 780 = 800; after 2x, u_new=1560 -> scrollX = 760 keeps it at x=800
        val settledX = com.example.ui.components.ZoomMath.settleCenteredHorizontalScrollPx(
            oldScrollPx = 0f,
            viewportWidthPx = 1080f,
            oldContentWidthPx = 1040f,
            newContentWidthPx = 2080f,
            scaleFactor = 2.0f,
            translationXPx = -800f
        )
        assertEquals(760, settledX)

        // Vertical list anchor settles exact item and sub-offset so focal point stays anchored
        val spans = listOf(
            com.example.ui.components.VisibleListItemSpan(index = 0, offsetPx = -20, sizePx = 100),
            com.example.ui.components.VisibleListItemSpan(index = 1, offsetPx = 80, sizePx = 120),
            com.example.ui.components.VisibleListItemSpan(index = 2, offsetPx = 200, sizePx = 150)
        )
        val anchor = com.example.ui.components.ZoomMath.settleVerticalListAnchor(
            visibleItems = spans,
            fallbackIndex = 0,
            fallbackOffsetPx = 20,
            scaleFactor = 2.0f,
            translationYPx = -250f
        )
        assertEquals(1, anchor.index)
        assertEquals(90, anchor.offsetPx)
        assertEquals(0f, anchor.residualDeltaPx, 0.01f)
    }

    @Test
    fun `excel grid math resolves binary search bounds handle picking and edge auto scroll`() {
        val colBounds = floatArrayOf(0f, 80f, 180f, 280f, 400f)
        val rowBounds = floatArrayOf(0f, 30f, 60f, 100f, 140f)

        assertEquals(0, com.example.ui.components.ExcelGridMath.findIndexForCoord(colBounds, -10f))
        assertEquals(0, com.example.ui.components.ExcelGridMath.findIndexForCoord(colBounds, 79.9f))
        assertEquals(1, com.example.ui.components.ExcelGridMath.findIndexForCoord(colBounds, 80f))
        assertEquals(2, com.example.ui.components.ExcelGridMath.findIndexForCoord(colBounds, 250f))
        assertEquals(3, com.example.ui.components.ExcelGridMath.findIndexForCoord(colBounds, 999f))

        // Un-normalized selection range normalizes cleanly into viewport coordinates
        val rect = com.example.ui.components.ExcelGridMath.computeSelectionViewportRectPx(
            sel = com.example.domain.model.CellSelectionRange(2, 3, 1, 1),
            colStartXFloat = colBounds,
            rowTopYFloat = rowBounds,
            zoomScale = 1.0f,
            densityPx = 2.0f,
            scrollXPx = 60f,
            scrollYPx = 20f
        )
        // cols 1..3 => dp [80..400] * 2 - 60 = [100..740]; rows 1..2 => dp [30..100] * 2 - 20 = [40..180]
        assertEquals(100f, rect.left, 0.01f)
        assertEquals(40f, rect.top, 0.01f)
        assertEquals(740f, rect.right, 0.01f)
        assertEquals(180f, rect.bottom, 0.01f)

        // Pick handles cleanly on large range and prefer BOTTOM_RIGHT on overlapping single cell
        assertEquals(
            com.example.ui.components.SelectionHandleKind.TOP_LEFT,
            com.example.ui.components.ExcelGridMath.pickNearestHandle(108f, 44f, rect, hitRadiusPx = 50f)
        )
        assertEquals(
            com.example.ui.components.SelectionHandleKind.BOTTOM_RIGHT,
            com.example.ui.components.ExcelGridMath.pickNearestHandle(735f, 176f, rect, hitRadiusPx = 50f)
        )
        assertEquals(
            null,
            com.example.ui.components.ExcelGridMath.pickNearestHandle(400f, 110f, rect, hitRadiusPx = 50f)
        )

        val tinyCell = com.example.ui.components.GridViewportRectPx(100f, 100f, 120f, 116f)
        assertEquals(
            com.example.ui.components.SelectionHandleKind.BOTTOM_RIGHT,
            com.example.ui.components.ExcelGridMath.pickNearestHandle(112f, 109f, tinyCell, hitRadiusPx = 60f)
        )

        // Progressive edge auto-scroll: deadzone = 0, near start < 0, near end > 0
        assertEquals(0f, com.example.ui.components.ExcelGridMath.computeEdgeAutoScrollDelta(400f, 1000f, 80f, 24f), 0.01f)
        assertTrue(com.example.ui.components.ExcelGridMath.computeEdgeAutoScrollDelta(20f, 1000f, 80f, 24f) < -10f)
        assertTrue(com.example.ui.components.ExcelGridMath.computeEdgeAutoScrollDelta(980f, 1000f, 80f, 24f) > 10f)
    }

    @Test
    fun `docx preserves nested tables vMerge rowSpan tcW column widths tblStyle borders and alternateContent`() {
        val stylesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:style w:type="table" w:styleId="HorizontalRuleTable">
    <w:name w:val="Horizontal Rule Table"/>
    <w:tblPr>
      <w:tblBorders>
        <w:top w:val="single" w:sz="6" w:color="1E293B"/>
        <w:bottom w:val="single" w:sz="6" w:color="1E293B"/>
        <w:left w:val="none"/>
        <w:right w:val="none"/>
        <w:insideH w:val="single" w:sz="4" w:color="94A3B8"/>
        <w:insideV w:val="none"/>
      </w:tblBorders>
    </w:tblPr>
  </w:style>
</w:styles>"""

        val docXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
            xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006">
  <w:body>
    <w:p>
      <w:r>
        <mc:AlternateContent>
          <mc:Choice Requires="wps">
            <w:drawing>
              <w:txbxContent>
                <w:p><w:r><w:t>HỘP VĂN BẢN CHUẨN</w:t></w:r></w:p>
              </w:txbxContent>
            </w:drawing>
          </mc:Choice>
          <mc:Fallback>
            <w:pict>
              <w:textbox><w:txbxContent><w:p><w:r><w:t>DUPLICATE FALLBACK</w:t></w:r></w:p></w:txbxContent></w:textbox>
            </w:pict>
          </mc:Fallback>
        </mc:AlternateContent>
        <w:t>Đoạn ngoài chính</w:t>
      </w:r>
    </w:p>
    <w:tbl>
      <w:tblPr>
        <w:tblStyle w:val="HorizontalRuleTable"/>
      </w:tblPr>
      <w:tr>
        <w:tc>
          <w:tcPr><w:tcW w:w="1800" w:type="dxa"/><w:vMerge w:val="restart"/><w:vAlign w:val="center"/></w:tcPr>
          <w:p><w:r><w:t>Nhóm A</w:t></w:r></w:p>
        </w:tc>
        <w:tc>
          <w:tcPr><w:tcW w:w="7200" w:type="dxa"/><w:gridSpan w:val="2"/></w:tcPr>
          <w:p><w:r><w:t>Chi tiết gộp 2 cột</w:t></w:r></w:p>
          <w:tbl>
            <w:tblPr><w:tblBorders><w:top w:val="single"/><w:bottom w:val="single"/><w:left w:val="single"/><w:right w:val="single"/><w:insideH w:val="single"/><w:insideV w:val="single"/></w:tblBorders></w:tblPr>
            <w:tr>
              <w:tc><w:p><w:r><w:t>Con 1</w:t></w:r></w:p></w:tc>
              <w:tc><w:p><w:r><w:t>Con 2</w:t></w:r></w:p></w:tc>
            </w:tr>
          </w:tbl>
          <w:p/>
        </w:tc>
      </w:tr>
      <w:tr>
        <w:tc>
          <w:tcPr><w:tcW w:w="1800" w:type="dxa"/><w:vMerge/></w:tcPr>
          <w:p/>
        </w:tc>
        <w:tc>
          <w:tcPr><w:tcW w:w="3600" w:type="dxa"/></w:tcPr>
          <w:p><w:r><w:t>Cột 2 hàng 2</w:t></w:r></w:p>
        </w:tc>
        <w:tc>
          <w:tcPr><w:tcW w:w="3600" w:type="dxa"/></w:tcPr>
          <w:p><w:r><w:t>Cột 3 hàng 2</w:t></w:r></w:p>
        </w:tc>
      </w:tr>
    </w:tbl>
    <w:p><w:r><w:t>Đoạn sau bảng</w:t></w:r></w:p>
  </w:body>
</w:document>"""

        val baos = ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            fun put(name: String, xml: String) {
                zos.putNextEntry(java.util.zip.ZipEntry(name))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            put("word/styles.xml", stylesXml)
            put("word/document.xml", docXml)
        }

        val parsed = DocxEngine.parseDocx(ByteArrayInputStream(baos.toByteArray()), "Complex Table")
        val paraTexts = parsed.blocks.filterIsInstance<WordBlock.Paragraph>().map { it.paragraph.text }
        assertTrue(paraTexts.contains("Đoạn ngoài chính"))
        assertTrue(paraTexts.contains("HỘP VĂN BẢN CHUẨN"))
        assertFalse(paraTexts.contains("DUPLICATE FALLBACK"))
        assertTrue(paraTexts.contains("Đoạn sau bảng"))

        val tables = parsed.blocks.filterIsInstance<WordBlock.Table>().map { it.table }
        assertEquals(1, tables.size)
        val outer = tables[0]
        assertEquals(2, outer.richRows.size)
        // Column widths synthesized from tcW: [1800, 3600, 3600] -> [0.2, 0.4, 0.4]
        assertEquals(3, outer.columnWidthsPct.size)
        assertEquals(0.2f, outer.columnWidthsPct[0], 0.02f)
        assertEquals(0.4f, outer.columnWidthsPct[1], 0.02f)
        assertEquals(0.4f, outer.columnWidthsPct[2], 0.02f)

        // Row 0, Cell 0: vMerge restart -> rowSpan=2, center vAlign, horizontal border only (no left/right)
        val r0c0 = outer.richRows[0][0]
        assertEquals("Nhóm A", r0c0.text)
        assertEquals(2, r0c0.rowSpan)
        assertFalse(r0c0.isMergedContinuation)
        assertEquals("center", r0c0.verticalAlign)
        assertTrue(r0c0.borderTop)
        assertTrue(r0c0.borderBottom)
        assertFalse(r0c0.borderLeft)
        assertFalse(r0c0.borderRight)

        // Row 0, Cell 1: colSpan=2 + nested 1x2 table must NOT split outer table!
        val r0c1 = outer.richRows[0][1]
        assertEquals(2, r0c1.colSpan)
        assertEquals(1, r0c1.nestedTables.size)
        assertEquals("Con 1", r0c1.nestedTables[0].richRows[0][0].text)
        assertEquals("Con 2", r0c1.nestedTables[0].richRows[0][1].text)

        // Row 1: continuation cell + two columns intact
        assertTrue(outer.richRows[1][0].isMergedContinuation)
        assertEquals("Cột 2 hàng 2", outer.richRows[1][1].text)
        assertEquals("Cột 3 hàng 2", outer.richRows[1][2].text)

        // Verify writeDocx -> parseDocx roundtrip preserves vMerge, colSpan, and nested table
        val rtOut = ByteArrayOutputStream()
        DocxEngine.writeDocx(parsed, rtOut)
        val roundtripped = DocxEngine.parseDocx(ByteArrayInputStream(rtOut.toByteArray()), "Complex Table")
        val rtTable = roundtripped.blocks.filterIsInstance<WordBlock.Table>().single().table
        assertEquals(2, rtTable.richRows.size)
        assertEquals(2, rtTable.richRows[0][0].rowSpan)
        assertTrue(rtTable.richRows[1][0].isMergedContinuation)
        assertEquals(1, rtTable.richRows[0][1].nestedTables.size)
        assertEquals("Con 2", rtTable.richRows[0][1].nestedTables[0].richRows[0][1].text)
    }

    @Test
    fun `external file helper preserves html colspan rowspan tables and word 2003 xml tables`() {
        val htmlDoc = """
            <html><body>
              <h1>DANH SÁCH THUYỀN VIÊN</h1>
              <table border="1">
                <tr><th>STT</th><th colspan="2">Họ tên &amp; Chức danh</th></tr>
                <tr><td rowspan="2">1</td><td>Nguyễn Văn A</td><td>Thuyền trưởng</td></tr>
                <tr><td>Hộ chiếu</td><td>C123456</td></tr>
              </table>
            </body></html>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val detectedHtml = com.example.engine.ExternalFileHelper.detectFileType("crew.doc", "application/msword", htmlDoc)
        assertEquals(com.example.domain.model.DocType.WORD, detectedHtml.docType)
        assertEquals(com.example.engine.ExternalContainerKind.HTML_OR_XML_TABLE, detectedHtml.containerKind)

        val parsedHtml = com.example.engine.ExternalFileHelper.parseHtmlOrXmlToWord(htmlDoc, "Crew")
        assertEquals(2, parsedHtml.blocks.size)
        assertTrue(parsedHtml.blocks[0] is WordBlock.Paragraph)
        val htmlTbl = (parsedHtml.blocks[1] as WordBlock.Table).table
        assertEquals(3, htmlTbl.richRows.size)
        assertEquals(2, htmlTbl.richRows[0][1].colSpan)
        assertEquals(2, htmlTbl.richRows[1][0].rowSpan)
        assertTrue(htmlTbl.richRows[2][0].isMergedContinuation)
        assertEquals("Hộ chiếu", htmlTbl.richRows[2][1].text)
        assertEquals("C123456", htmlTbl.richRows[2][2].text)

        val word2003Xml = """<?xml version="1.0" encoding="UTF-8"?>
            <?mso-application progid="Word.Document"?>
            <w:wordDocument xmlns:w="http://schemas.microsoft.com/office/word/2003/wordml">
              <w:body>
                <w:p><w:r><w:t>BẢNG 2003 XML</w:t></w:r></w:p>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Cột 1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Cột 2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:wordDocument>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val detectedXml = com.example.engine.ExternalFileHelper.detectFileType("stcw.doc", "application/octet-stream", word2003Xml)
        assertEquals(com.example.domain.model.DocType.WORD, detectedXml.docType)
        assertEquals(com.example.engine.ExternalContainerKind.HTML_OR_XML_TABLE, detectedXml.containerKind)

        val parsedXml = com.example.engine.ExternalFileHelper.parseHtmlOrXmlToWord(word2003Xml, "STCW")
        val xmlTbl = parsedXml.blocks.filterIsInstance<WordBlock.Table>().single().table
        assertEquals("Cột 1", xmlTbl.richRows[0][0].text)
        assertEquals("Cột 2", xmlTbl.richRows[0][1].text)
    }

    @Test
    fun `legacy binary ole2 doc reconstructs table rows and columns cleanly`() {
        // Build minimal OLE2 compound file with WordDocument + 1Table containing header paragraph,
        // 2x3 table with an empty middle cell, and trailing paragraph + field code.
        val bodyText = "Tài liệu STCW\r" +
            "STT\u0007Họ tên\u0007Cấp bậc\u0007\u0007" +
            "1\u0007\u0007Thuyền trưởng\u0007\u0007" +
            "\u0013 PAGE \u0014Trang 1\u0015\r"

        val textStartFc = 512
        val textBytes = bodyText.toByteArray(Charsets.UTF_16LE)
        val papxPageOffset = 512 + ((textBytes.size + 511) / 512) * 512
        val wordDocSize = papxPageOffset + 512
        val wordDoc = ByteArray(wordDocSize)
        val wbb = java.nio.ByteBuffer.wrap(wordDoc).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        wbb.putShort(0x0002, 0x00C1.toShort()) // nFib Word 97+
        wbb.putShort(0x000A, 0x0200.toShort()) // fWhichTblStm = 1Table
        wbb.putInt(0x0018, textStartFc)
        wbb.putInt(0x001C, textStartFc + textBytes.size)
        wbb.putInt(0x004C, bodyText.length) // ccpText
        System.arraycopy(textBytes, 0, wordDoc, textStartFc, textBytes.size)

        // Build 1 PapxFkp at papxPageOffset marking each paragraph mark FC with inTable / isTtp
        // Find mark indices in bodyText
        val markOffsets = mutableListOf<Pair<Int, Char>>()
        bodyText.forEachIndexed { idx, ch ->
            if (ch == '\r' || ch == '\u0007') markOffsets.add((textStartFc + idx * 2) to ch)
        }
        // Track exact TTP positions (index 4 and 8 in markOffsets)
        val ttpIndices = setOf(4, 8)
        val crun = markOffsets.size
        wbb.putInt(papxPageOffset, textStartFc)
        var papxCursor = papxPageOffset + 511
        markOffsets.forEachIndexed { idx, (markFc, ch) ->
            wbb.putInt(papxPageOffset + (idx + 1) * 4, markFc + 2)
            val isTbl = ch == '\u0007'
            val isTtp = idx in ttpIndices
            // Write compact PAPX: [cb=3 words = 6 bytes] [istd:2B] [sprmPFInTable 0x2416: 1B] [sprmPFTtp 0x2417: 1B] -> padded
            if (isTbl) {
                papxCursor -= 10
                val bOff = (papxCursor - papxPageOffset) / 2
                wordDoc[papxCursor] = 5 // cb = 5 => grpprlInPapx is 2*5 - 1 = 9 bytes (istd 2B + two 3B sprms + 1B pad)
                wordDoc[papxCursor + 1] = 0
                wordDoc[papxCursor + 2] = 0
                // sprmPFInTable (0x2416) = 1
                wordDoc[papxCursor + 3] = 0x16
                wordDoc[papxCursor + 4] = 0x24
                wordDoc[papxCursor + 5] = 1
                // sprmPFTtp (0x2417) = 1 or 0
                wordDoc[papxCursor + 6] = 0x17
                wordDoc[papxCursor + 7] = 0x24
                wordDoc[papxCursor + 8] = if (isTtp) 1 else 0
                wordDoc[papxPageOffset + (crun + 1) * 4 + idx * 13] = bOff.toByte()
            }
        }
        wordDoc[papxPageOffset + 511] = crun.toByte()

        // Build 1Table stream: PlcfBtePapx at 0, Clx (PlcfPcd) right after
        val plcfBteSize = 12
        val clxOffset = plcfBteSize
        val pcdBlock = ByteArray(5 + 8 + 8) // clxt=2, lcb=16, 2 CPs (8B) + 1 PCD (8B)
        val tStream = ByteArray(plcfBteSize + pcdBlock.size)
        val tbb = java.nio.ByteBuffer.wrap(tStream).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        tbb.putInt(0, textStartFc)
        tbb.putInt(4, textStartFc + textBytes.size)
        tbb.putInt(8, papxPageOffset / 512) // pn

        tStream[clxOffset] = 2
        tbb.putInt(clxOffset + 1, 16)
        tbb.putInt(clxOffset + 5, 0)
        tbb.putInt(clxOffset + 9, bodyText.length)
        tbb.putInt(clxOffset + 13 + 2, textStartFc) // UTF-16LE, bit 30 = 0

        wbb.putInt(0x0102, 0)
        wbb.putInt(0x0106, plcfBteSize)
        wbb.putInt(0x01A2, clxOffset)
        wbb.putInt(0x01A6, pcdBlock.size)

        val ole = wrapWordOle2ForTest(wordDoc, tStream)

        val doc = com.example.engine.ExternalFileHelper.extractLegacyOle2ToWord(ole, "STCW")
        assertEquals(3, doc.blocks.size)
        assertEquals("Tài liệu STCW", (doc.blocks[0] as WordBlock.Paragraph).paragraph.text)
        val tbl = (doc.blocks[1] as WordBlock.Table).table
        assertEquals(2, tbl.richRows.size)
        assertEquals(listOf("STT", "Họ tên", "Cấp bậc"), tbl.rows[0])
        assertEquals(listOf("1", "", "Thuyền trưởng"), tbl.rows[1])
        // Field code PAGE stripped, displayed value preserved
        assertEquals("Trang 1", (doc.blocks[2] as WordBlock.Paragraph).paragraph.text)
    }

    @Test
    fun `legacy binary ole2 doc handles sprmC615 tabs, borderless header table, horizontal and vertical merges`() {
        // Table 0: 1x2 borderless layout table ("Nơi nhận" | "KT. BỘ TRƯỞNG")
        // Paragraph: "1. Danh mục thuốc"
        // Table 1: 3-col table with sprmC615 before sprmPFTtp, cb=0 long PAPX for sprmTDefTable + sprmTTableBorders,
        //          Row 0: "Mục" | colSpan=2 "Tàu biển"
        //          Row 1: rowSpan=2 "I" | "Paracetamol" | "500mg"
        //          Row 2: (vMerge cont) "" | "Oresol" | "4,1g"
        val bodyText =
            "Nơi nhận\u0007KT. BỘ TRƯỞNG\u0007\u0007" +
            "1. Danh mục thuốc\r" +
            "Mục\u0007Tàu biển\u0007\u0007\u0007" +
            "I\u0007Paracetamol\u0007500mg\u0007\u0007" +
            "\u0007Oresol\u00074,1g\u0007\u0007"

        val textStartFc = 512
        val textBytes = bodyText.toByteArray(Charsets.UTF_16LE)
        val fkpPage0 = 512 + ((textBytes.size + 511) / 512) * 512
        val fkpPage1 = fkpPage0 + 512
        val fkpPage2 = fkpPage1 + 512
        val wordDoc = ByteArray(fkpPage2 + 512)
        val wbb = java.nio.ByteBuffer.wrap(wordDoc).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        wbb.putShort(0x0002, 0x00C1.toShort())
        wbb.putShort(0x000A, 0x0200.toShort())
        wbb.putInt(0x0018, textStartFc)
        wbb.putInt(0x001C, textStartFc + textBytes.size)
        wbb.putInt(0x004C, bodyText.length)
        System.arraycopy(textBytes, 0, wordDoc, textStartFc, textBytes.size)

        val marks = mutableListOf<Pair<Int, Char>>()
        bodyText.forEachIndexed { idx, ch ->
            if (ch == '\r' || ch == '\u0007') marks.add((textStartFc + idx * 2) to ch)
        }

        fun buildTDefTableSprm(centers: IntArray, tcGrfs: IntArray, bordered: Boolean): ByteArray {
            val itcMac = tcGrfs.size
            val payloadSize = 1 + (itcMac + 1) * 2 + itcMac * 20
            val out = ByteArray(4 + payloadSize)
            val b = java.nio.ByteBuffer.wrap(out).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.putShort(0, 0xD608.toShort())
            b.putShort(2, (payloadSize + 1).toShort()) // cb = remaining + 1
            out[4] = itcMac.toByte()
            var cur = 5
            centers.forEach { c ->
                b.putShort(cur, c.toShort())
                cur += 2
            }
            tcGrfs.forEach { grf ->
                b.putShort(cur, grf.toShort())
                b.putShort(cur + 2, 1000.toShort())
                val brcWidth = if (bordered) 4 else 0
                val brcType = if (bordered) 1 else 0
                for (side in 0 until 4) {
                    val bOff = cur + 4 + side * 4
                    out[bOff] = brcWidth.toByte()
                    out[bOff + 1] = brcType.toByte()
                }
                cur += 20
            }
            return out
        }

        fun buildTableBordersSprm(bordered: Boolean): ByteArray {
            val out = ByteArray(3 + 48)
            out[0] = 0x13
            out[1] = 0xD6.toByte()
            out[2] = 48
            for (side in 0 until 6) {
                val off = 3 + side * 8
                out[off + 4] = (if (bordered) 4 else 0).toByte()
                out[off + 5] = (if (bordered) 1 else 0).toByte()
            }
            return out
        }

        // Put marks 0..3 in fkpPage0, marks 4..7 in fkpPage1, marks 8..15 in fkpPage2
        val sprmInTbl = byteArrayOf(0x16, 0x24, 1)
        // Include sprmPChgTabs (0xC615, cb=3) BEFORE sprmPFTtp (0x2417) to verify our C615 fix!
        val sprmC615ThenTtp = byteArrayOf(0x15, 0xC6.toByte(), 3, 1, 2, 3, 0x16, 0x24, 1, 0x17, 0x24, 1)
        val tDefBorderless = buildTDefTableSprm(intArrayOf(0, 4500, 9000), intArrayOf(0, 0), bordered = false)
        val tBdrBorderless = buildTableBordersSprm(bordered = false)
        val tDefRow0 = buildTDefTableSprm(intArrayOf(0, 1500, 5500, 9000), intArrayOf(0, 0x0001, 0x0002), bordered = true)
        val tDefRow1 = buildTDefTableSprm(intArrayOf(0, 1500, 5500, 9000), intArrayOf(0x0040 or (1 shl 7), 0, 0), bordered = true)
        val tDefRow2 = buildTDefTableSprm(intArrayOf(0, 1500, 5500, 9000), intArrayOf(0x0020, 0, 0), bordered = true)
        val tBdrBordered = buildTableBordersSprm(bordered = true)

        fun populateFkpSlice(pageOff: Int, startIdx: Int, endIdxExclusive: Int) {
            val count = endIdxExclusive - startIdx
            var cursor = pageOff + 511
            wbb.putInt(pageOff, marks[startIdx].first)
            for (k in 0 until count) {
                val mIdx = startIdx + k
                val (fc, ch) = marks[mIdx]
                wbb.putInt(pageOff + (k + 1) * 4, fc + 2)
                val grp: ByteArray? = when (mIdx) {
                    2 -> sprmC615ThenTtp + tDefBorderless + tBdrBorderless
                    7 -> sprmC615ThenTtp + tDefRow0 + tBdrBordered
                    11 -> sprmC615ThenTtp + tDefRow1 + tBdrBordered
                    15 -> sprmC615ThenTtp + tDefRow2 + tBdrBordered
                    else -> if (ch == '\u0007') sprmInTbl else null
                }
                if (grp != null) {
                    val isLong = grp.size + 3 > 240
                    val sizeNeeded = if (isLong) 4 + grp.size else 3 + grp.size
                    cursor = ((cursor - sizeNeeded - 1) and 0xFFFFFFFE.toInt())
                    if (isLong) {
                        val words = (2 + grp.size + 1) / 2
                        wordDoc[cursor] = 0
                        wordDoc[cursor + 1] = words.toByte()
                        wordDoc[cursor + 2] = 0
                        wordDoc[cursor + 3] = 0
                        grp.copyInto(wordDoc, cursor + 4)
                    } else {
                        val cb = (2 + grp.size + 2) / 2
                        wordDoc[cursor] = cb.toByte()
                        wordDoc[cursor + 1] = 0
                        wordDoc[cursor + 2] = 0
                        grp.copyInto(wordDoc, cursor + 3)
                    }
                    wordDoc[pageOff + (count + 1) * 4 + k * 13] = ((cursor - pageOff) / 2).toByte()
                }
            }
            wordDoc[pageOff + 511] = count.toByte()
        }

        populateFkpSlice(fkpPage0, 0, 4)
        populateFkpSlice(fkpPage1, 4, 8)
        populateFkpSlice(fkpPage2, 8, marks.size)

        // PlcfBtePapx with 3 FKP entries
        val plcfBteSize = 4 + 3 * 4 + 3 * 4
        val clxOffset = plcfBteSize
        val pcdBlock = ByteArray(5 + 8 + 8)
        val tStream = ByteArray(plcfBteSize + pcdBlock.size)
        val tbb = java.nio.ByteBuffer.wrap(tStream).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        tbb.putInt(0, marks[0].first)
        tbb.putInt(4, marks[4].first)
        tbb.putInt(8, marks[8].first)
        tbb.putInt(12, marks.last().first + 2)
        tbb.putInt(16, fkpPage0 / 512)
        tbb.putInt(20, fkpPage1 / 512)
        tbb.putInt(24, fkpPage2 / 512)

        tStream[clxOffset] = 2
        tbb.putInt(clxOffset + 1, 16)
        tbb.putInt(clxOffset + 5, 0)
        tbb.putInt(clxOffset + 9, bodyText.length)
        tbb.putInt(clxOffset + 13 + 2, textStartFc)

        wbb.putInt(0x0102, 0)
        wbb.putInt(0x0106, plcfBteSize)
        wbb.putInt(0x01A2, clxOffset)
        wbb.putInt(0x01A6, pcdBlock.size)

        val ole = wrapWordOle2ForTest(wordDoc, tStream)
        val doc = com.example.engine.ExternalFileHelper.extractLegacyOle2ToWord(ole, "BYT")

        assertEquals(3, doc.blocks.size)
        // Table 0: 1x2 layout table MUST be borderless!
        val layoutTbl = (doc.blocks[0] as WordBlock.Table).table
        assertFalse(layoutTbl.hasBorders)
        assertEquals(1, layoutTbl.richRows.size)
        assertEquals(2, layoutTbl.richRows[0].size)
        assertEquals("Nơi nhận", layoutTbl.richRows[0][0].text)
        assertEquals("KT. BỘ TRƯỞNG", layoutTbl.richRows[0][1].text)
        assertFalse(layoutTbl.richRows[0][0].borderRight)

        // Paragraph between tables
        assertEquals("1. Danh mục thuốc", (doc.blocks[1] as WordBlock.Paragraph).paragraph.text)

        // Table 1: bordered 3-row x 3-col table with colSpan=2 and rowSpan=2
        val dataTbl = (doc.blocks[2] as WordBlock.Table).table
        assertTrue(dataTbl.hasBorders)
        assertEquals(3, dataTbl.richRows.size)
        assertEquals(3, dataTbl.columnWidthsPct.size)
        // Row 0: "Mục" | colSpan=2 "Tàu biển"
        assertEquals(2, dataTbl.richRows[0].size)
        assertEquals("Mục", dataTbl.richRows[0][0].text)
        assertEquals("Tàu biển", dataTbl.richRows[0][1].text)
        assertEquals(2, dataTbl.richRows[0][1].colSpan)
        // Row 1: "I" has rowSpan=2 & verticalAlign=center
        assertEquals("I", dataTbl.richRows[1][0].text)
        assertEquals(2, dataTbl.richRows[1][0].rowSpan)
        assertEquals("center", dataTbl.richRows[1][0].verticalAlign)
        assertEquals("Paracetamol", dataTbl.richRows[1][1].text)
        assertEquals("500mg", dataTbl.richRows[1][2].text)
        // Row 2: continuation cell + Oresol + 4,1g
        assertTrue(dataTbl.richRows[2][0].isMergedContinuation)
        assertEquals("Oresol", dataTbl.richRows[2][1].text)
        assertEquals("4,1g", dataTbl.richRows[2][2].text)
    }

    @Test
    fun `legacy binary ole2 doc splits rows on consecutive 0x07 fallback when sprmPFTtp is absent`() {
        val bodyText =
            "TT\u0007Tên thuốc\u0007Đvt\u0007Hàm lượng\u0007\u0007" +
            "1\u0007Furosemid\u0007Ống\u000720mg/2ml\u0007\u0007" +
            "2\u0007Glucose\u0007Lọ\u000730%\u0007\u0007"

        val textStartFc = 512
        val textBytes = bodyText.toByteArray(Charsets.UTF_16LE)
        val papxPageOffset = 512 + ((textBytes.size + 511) / 512) * 512
        val wordDoc = ByteArray(papxPageOffset + 512)
        val wbb = java.nio.ByteBuffer.wrap(wordDoc).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        wbb.putShort(0x0002, 0x00C1.toShort())
        wbb.putShort(0x000A, 0x0200.toShort())
        wbb.putInt(0x0018, textStartFc)
        wbb.putInt(0x001C, textStartFc + textBytes.size)
        wbb.putInt(0x004C, bodyText.length)
        System.arraycopy(textBytes, 0, wordDoc, textStartFc, textBytes.size)

        val marks = mutableListOf<Int>()
        bodyText.forEachIndexed { idx, ch ->
            if (ch == '\u0007') marks.add(textStartFc + idx * 2)
        }
        val crun = marks.size
        wbb.putInt(papxPageOffset, textStartFc)
        var cursor = papxPageOffset + 511
        marks.forEachIndexed { idx, fc ->
            wbb.putInt(papxPageOffset + (idx + 1) * 4, fc + 2)
            // Only sprmPFInTable=1, NO sprmPFTtp!
            cursor -= 8
            val bOff = (cursor - papxPageOffset) / 2
            wordDoc[cursor] = 3 // cb=3 => 2*3 - 1 = 5 bytes: istd(2B) + 0x2416(3B)
            wordDoc[cursor + 1] = 0
            wordDoc[cursor + 2] = 0
            wordDoc[cursor + 3] = 0x16
            wordDoc[cursor + 4] = 0x24
            wordDoc[cursor + 5] = 1
            wordDoc[papxPageOffset + (crun + 1) * 4 + idx * 13] = bOff.toByte()
        }
        wordDoc[papxPageOffset + 511] = crun.toByte()

        val plcfBteSize = 12
        val clxOffset = plcfBteSize
        val pcdBlock = ByteArray(5 + 8 + 8)
        val tStream = ByteArray(plcfBteSize + pcdBlock.size)
        val tbb = java.nio.ByteBuffer.wrap(tStream).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        tbb.putInt(0, textStartFc)
        tbb.putInt(4, textStartFc + textBytes.size)
        tbb.putInt(8, papxPageOffset / 512)
        tStream[clxOffset] = 2
        tbb.putInt(clxOffset + 1, 16)
        tbb.putInt(clxOffset + 5, 0)
        tbb.putInt(clxOffset + 9, bodyText.length)
        tbb.putInt(clxOffset + 13 + 2, textStartFc)

        wbb.putInt(0x0102, 0)
        wbb.putInt(0x0106, plcfBteSize)
        wbb.putInt(0x01A2, clxOffset)
        wbb.putInt(0x01A6, pcdBlock.size)

        val doc = com.example.engine.ExternalFileHelper.extractLegacyOle2ToWord(wrapWordOle2ForTest(wordDoc, tStream), "NoTTP")
        val tbl = doc.blocks.filterIsInstance<WordBlock.Table>().single().table
        assertEquals(3, tbl.richRows.size)
        assertEquals(listOf("TT", "Tên thuốc", "Đvt", "Hàm lượng"), tbl.rows[0])
        assertEquals(listOf("1", "Furosemid", "Ống", "20mg/2ml"), tbl.rows[1])
        assertEquals(listOf("2", "Glucose", "Lọ", "30%"), tbl.rows[2])
    }

    @Test
    fun `legacy binary ole2 doc parses 11-column sprmPHugePapx from Data stream and deduplicates merged cells`() {
        val bodyText =
            "Mục\u0007Loại thuốc\u0007Loại thuốc\u0007TT\u0007Tên hoạt chất\u0007Đơn vị tính\u0007Nồng độ- Hàm lượng\u0007Tàu biển\u0007Tàu biển\u0007Tàu biển\u0007Tàu biển\u0007\u0007" +
            "\u0007\u0007\u0007\u0007\u0007\u0007\u0007Loại A\u0007Loại B\u0007Loại C\u0007Loại D\u0007\u0007" +
            "I\u0007Hạ sốt, giảm đau\u0007Hạ sốt, giảm đau\u00071\u0007Paracetamol\u0007Viên nén\u0007500mg\u0007300\u0007200\u0007200\u000750\u0007\u0007"

        val textStartFc = 512
        val textBytes = bodyText.toByteArray(Charsets.UTF_16LE)
        val marks = mutableListOf<Int>()
        bodyText.forEachIndexed { idx, ch ->
            if (ch == '\u0007') marks.add(textStartFc + idx * 2)
        }
        // 12 marks per row * 3 rows = 36 marks; split across 2 FKP pages (18 marks each)
        val fkpPage0 = 512 + ((textBytes.size + 511) / 512) * 512
        val fkpPage1 = fkpPage0 + 512
        val wordDoc = ByteArray(fkpPage1 + 512)
        val wbb = java.nio.ByteBuffer.wrap(wordDoc).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        wbb.putShort(0x0002, 0x00C1.toShort())
        wbb.putShort(0x000A, 0x0200.toShort())
        wbb.putInt(0x0018, textStartFc)
        wbb.putInt(0x001C, textStartFc + textBytes.size)
        wbb.putInt(0x004C, bodyText.length)
        System.arraycopy(textBytes, 0, wordDoc, textStartFc, textBytes.size)

        // Build 11-column centers & TDefTable SPRMs to store inside the Data stream via sprmPHugePapx (0x6645)
        val widths11 = intArrayOf(500, 900, 900, 500, 1800, 800, 1000, 650, 650, 650, 650)
        val centers11 = IntArray(12)
        for (i in 0 until 11) centers11[i + 1] = centers11[i] + widths11[i]

        fun buildHugeTtpGrpPrl(tcGrfs: IntArray): ByteArray {
            val itcMac = tcGrfs.size
            val payloadSize = 1 + (itcMac + 1) * 2 + itcMac * 20
            val out = ByteArray(6 + 4 + payloadSize + 51)
            val b = java.nio.ByteBuffer.wrap(out).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            // sprmPFInTable(1) + sprmPFTtp(1)
            out[0] = 0x16; out[1] = 0x24; out[2] = 1
            out[3] = 0x17; out[4] = 0x24; out[5] = 1
            // sprmTDefTable (0xD608)
            var p = 6
            b.putShort(p, 0xD608.toShort())
            b.putShort(p + 2, (payloadSize + 1).toShort())
            out[p + 4] = itcMac.toByte()
            var cur = p + 5
            centers11.forEach { c -> b.putShort(cur, c.toShort()); cur += 2 }
            tcGrfs.forEach { grf ->
                b.putShort(cur, grf.toShort())
                b.putShort(cur + 2, 1000.toShort())
                for (side in 0 until 4) {
                    out[cur + 4 + side * 4] = 4
                    out[cur + 4 + side * 4 + 1] = 1
                }
                cur += 20
            }
            // sprmTTableBorders (0xD613)
            out[cur] = 0x13; out[cur + 1] = 0xD6.toByte(); out[cur + 2] = 48
            for (side in 0 until 6) {
                out[cur + 3 + side * 8 + 4] = 4
                out[cur + 3 + side * 8 + 5] = 1
            }
            return out
        }

        val row0Grf = intArrayOf(0x0040, 0x0001, 0x0002, 0x0040, 0x0040, 0x0040, 0x0040, 0x0001, 0x0002, 0x0002, 0x0002)
        val row1Grf = intArrayOf(0x0020, 0x0020, 0x0020, 0x0020, 0x0020, 0x0020, 0x0020, 0, 0, 0, 0)
        val row2Grf = intArrayOf(0, 0x0001, 0x0002, 0, 0, 0, 0, 0, 0, 0, 0)

        val huge0 = buildHugeTtpGrpPrl(row0Grf)
        val huge1 = buildHugeTtpGrpPrl(row1Grf)
        val huge2 = buildHugeTtpGrpPrl(row2Grf)

        val dataBuf = java.io.ByteArrayOutputStream()
        fun writeHugeBlock(grp: ByteArray): Int {
            val off = dataBuf.size()
            dataBuf.write(byteArrayOf((grp.size and 0xFF).toByte(), ((grp.size ushr 8) and 0xFF).toByte()))
            dataBuf.write(grp)
            return off
        }
        val fcHuge0 = writeHugeBlock(huge0)
        val fcHuge1 = writeHugeBlock(huge1)
        val fcHuge2 = writeHugeBlock(huge2)
        val dataStream = dataBuf.toByteArray()

        fun sprmHugePapx(fcData: Int): ByteArray {
            val arr = ByteArray(9)
            val b = java.nio.ByteBuffer.wrap(arr).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            arr[0] = 0x16; arr[1] = 0x24; arr[2] = 1 // sprmPFInTable=1
            b.putShort(3, 0x6645.toShort())          // sprmPHugePapx
            b.putInt(5, fcData)
            return arr
        }
        val sprmInTbl = byteArrayOf(0x16, 0x24, 1)

        fun populateFkpSlice(pageOff: Int, startIdx: Int, endIdxExclusive: Int) {
            val count = endIdxExclusive - startIdx
            var cursor = pageOff + 511
            wbb.putInt(pageOff, marks[startIdx])
            for (k in 0 until count) {
                val mIdx = startIdx + k
                val fc = marks[mIdx]
                wbb.putInt(pageOff + (k + 1) * 4, fc + 2)
                val grp = when (mIdx) {
                    11 -> sprmHugePapx(fcHuge0)
                    23 -> sprmHugePapx(fcHuge1)
                    35 -> sprmHugePapx(fcHuge2)
                    else -> sprmInTbl
                }
                cursor = ((cursor - (3 + grp.size) - 1) and 0xFFFFFFFE.toInt())
                val cb = (2 + grp.size + 2) / 2
                wordDoc[cursor] = cb.toByte()
                wordDoc[cursor + 1] = 0
                wordDoc[cursor + 2] = 0
                grp.copyInto(wordDoc, cursor + 3)
                wordDoc[pageOff + (count + 1) * 4 + k * 13] = ((cursor - pageOff) / 2).toByte()
            }
            wordDoc[pageOff + 511] = count.toByte()
        }

        populateFkpSlice(fkpPage0, 0, 18)
        populateFkpSlice(fkpPage1, 18, marks.size)

        val plcfBteSize = 4 + 2 * 4 + 2 * 4
        val clxOffset = plcfBteSize
        val pcdBlock = ByteArray(5 + 8 + 8)
        val tStream = ByteArray(plcfBteSize + pcdBlock.size)
        val tbb = java.nio.ByteBuffer.wrap(tStream).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        tbb.putInt(0, marks[0])
        tbb.putInt(4, marks[18])
        tbb.putInt(8, marks.last() + 2)
        tbb.putInt(12, fkpPage0 / 512)
        tbb.putInt(16, fkpPage1 / 512)

        tStream[clxOffset] = 2
        tbb.putInt(clxOffset + 1, 16)
        tbb.putInt(clxOffset + 5, 0)
        tbb.putInt(clxOffset + 9, bodyText.length)
        tbb.putInt(clxOffset + 13 + 2, textStartFc)

        wbb.putInt(0x0102, 0)
        wbb.putInt(0x0106, plcfBteSize)
        wbb.putInt(0x01A2, clxOffset)
        wbb.putInt(0x01A6, pcdBlock.size)

        val ole = wrapWordOle2ForTest(wordDoc, tStream, dataStream)
        val doc = com.example.engine.ExternalFileHelper.extractLegacyOle2ToWord(ole, "BYT_11Col")
        val tbl = doc.blocks.filterIsInstance<WordBlock.Table>().single().table

        assertTrue(tbl.hasBorders)
        assertEquals(3, tbl.richRows.size)
        assertEquals(11, tbl.columnWidthsPct.size)
        assertTrue(tbl.columnWidthsPct[4] > tbl.columnWidthsPct[0] * 2f)

        // Row 0: Mục(r2), Loại thuốc(c2), TT(r2), Tên hoạt chất(r2), Đơn vị tính(r2), Nồng độ- Hàm lượng(r2), Tàu biển(c4)
        assertEquals(7, tbl.richRows[0].size)
        assertEquals("Mục", tbl.richRows[0][0].text)
        assertEquals(2, tbl.richRows[0][0].rowSpan)
        assertEquals("Loại thuốc", tbl.richRows[0][1].text)
        assertEquals(2, tbl.richRows[0][1].colSpan)
        assertEquals("Tàu biển", tbl.richRows[0][6].text)
        assertEquals(4, tbl.richRows[0][6].colSpan)

        // Row 1: 7 vertical continuations + Loại A..D in columns 7..10
        assertEquals(11, tbl.richRows[1].size)
        for (c in 0 until 7) assertTrue(tbl.richRows[1][c].isMergedContinuation)
        assertEquals("Loại A", tbl.richRows[1][7].text)
        assertEquals("Loại B", tbl.richRows[1][8].text)
        assertEquals("Loại C", tbl.richRows[1][9].text)
        assertEquals("Loại D", tbl.richRows[1][10].text)

        // Row 2: Hạ sốt, giảm đau has colSpan=2 without duplicate line
        assertEquals("I", tbl.richRows[2][0].text)
        assertEquals("Hạ sốt, giảm đau", tbl.richRows[2][1].text)
        assertEquals(2, tbl.richRows[2][1].colSpan)
        assertEquals("Paracetamol", tbl.richRows[2][3].text)
        assertEquals("50", tbl.richRows[2][9].text)
    }

    @Test
    fun `legacy binary ole2 doc handles jittered centers without colSpan inflation and extracts page setup and chpx styles`() {
        val bodyText =
            "PHỤ LỤC SỐ 1\r" +
            "(Ban hành kèm theo)\r" +
            "Mục\u0007Tàu biển\u0007\u0007\u0007\u0007\u0007" +
            "\u0007Loại A\u0007Loại B\u0007Loại C\u0007Loại D\u0007\u0007"

        val textStartFc = 512
        val textBytes = bodyText.toByteArray(Charsets.UTF_16LE)
        val marks = mutableListOf<Pair<Int, Char>>()
        bodyText.forEachIndexed { idx, ch ->
            if (ch == '\r' || ch == '\u0007') marks.add((textStartFc + idx * 2) to ch)
        }
        val fkpPapx0 = 512 + ((textBytes.size + 511) / 512) * 512
        val fkpChpx0 = fkpPapx0 + 512
        val sepxOff = fkpChpx0 + 512
        val wordDoc = ByteArray(sepxOff + 512)
        val wbb = java.nio.ByteBuffer.wrap(wordDoc).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        wbb.putShort(0x0002, 0x00C1.toShort())
        wbb.putShort(0x000A, 0x0200.toShort())
        wbb.putInt(0x0018, textStartFc)
        wbb.putInt(0x001C, textStartFc + textBytes.size)
        wbb.putInt(0x004C, bodyText.length)
        System.arraycopy(textBytes, 0, wordDoc, textStartFc, textBytes.size)

        // SEPX: A4 width (11906 twips), narrow 800 twips left/right margins (40pt)
        val sepxSprms = byteArrayOf(
            0x1F, 0xB0.toByte(), (11906 and 0xFF).toByte(), (11906 ushr 8).toByte(),
            0x20, 0xB0.toByte(), (16838 and 0xFF).toByte(), (16838 ushr 8).toByte(),
            0x21, 0xB0.toByte(), (800 and 0xFF).toByte(), (800 ushr 8).toByte(),
            0x22, 0xB0.toByte(), (800 and 0xFF).toByte(), (800 ushr 8).toByte()
        )
        wbb.putShort(sepxOff, sepxSprms.size.toShort())
        sepxSprms.copyInto(wordDoc, sepxOff + 2)

        // Row 0 centers shifted by +55 twips inside Tàu biển vs Row 1 (simulating Word jitter <= 90 twips)
        fun build5ColTtp(centers: IntArray, tcGrfs: IntArray): ByteArray {
            val itcMac = tcGrfs.size
            val payloadSize = 1 + (itcMac + 1) * 2 + itcMac * 20
            val out = ByteArray(6 + 4 + payloadSize)
            val b = java.nio.ByteBuffer.wrap(out).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            out[0] = 0x16; out[1] = 0x24; out[2] = 1
            out[3] = 0x17; out[4] = 0x24; out[5] = 1
            b.putShort(6, 0xD608.toShort())
            b.putShort(8, (payloadSize + 1).toShort())
            out[10] = itcMac.toByte()
            var cur = 11
            centers.forEach { c -> b.putShort(cur, c.toShort()); cur += 2 }
            tcGrfs.forEach { grf ->
                b.putShort(cur, grf.toShort())
                b.putShort(cur + 2, 1000.toShort())
                for (side in 0 until 4) {
                    out[cur + 4 + side * 4] = 4
                    out[cur + 4 + side * 4 + 1] = 1
                }
                cur += 20
            }
            return out
        }

        val ttp0 = build5ColTtp(
            intArrayOf(0, 1000, 3055, 5055, 7055, 9000),
            intArrayOf(0x0040, 0x0001, 0x0002, 0x0002, 0x0002)
        )
        val ttp1 = build5ColTtp(
            intArrayOf(0, 1000, 3000, 5000, 7000, 9000),
            intArrayOf(0x0020, 0, 0, 0, 0)
        )
        val sprmInTbl = byteArrayOf(0x16, 0x24, 1)
        val sprmCenter = byteArrayOf(0x03, 0x24, 1)

        var pCursor = fkpPapx0 + 511
        wbb.putInt(fkpPapx0, textStartFc)
        marks.forEachIndexed { idx, (fc, _) ->
            wbb.putInt(fkpPapx0 + (idx + 1) * 4, fc + 2)
            val grp = when (idx) {
                0, 1 -> sprmCenter
                7 -> ttp0
                13 -> ttp1
                else -> sprmInTbl
            }
            pCursor = ((pCursor - (3 + grp.size) - 1) and 0xFFFFFFFE.toInt())
            val cb = (2 + grp.size + 2) / 2
            wordDoc[pCursor] = cb.toByte()
            wordDoc[pCursor + 1] = 0
            wordDoc[pCursor + 2] = 0
            grp.copyInto(wordDoc, pCursor + 3)
            wordDoc[fkpPapx0 + (marks.size + 1) * 4 + idx * 13] = ((pCursor - fkpPapx0) / 2).toByte()
        }
        wordDoc[fkpPapx0 + 511] = marks.size.toByte()

        // CHPX FKP: run 0 (PHỤ LỤC SỐ 1) bold + 14pt, run 1 ((Ban hành kèm theo)) italic + 11pt
        val p0EndFc = marks[0].first + 2
        val p1EndFc = marks[1].first + 2
        wbb.putInt(fkpChpx0, textStartFc)
        wbb.putInt(fkpChpx0 + 4, p0EndFc)
        wbb.putInt(fkpChpx0 + 8, p1EndFc)
        var cCursor = fkpChpx0 + 511
        val chpBold14 = byteArrayOf(0x35, 0x08, 1, 0x43, 0x4A, 28, 0)
        cCursor = (cCursor - (1 + chpBold14.size)) and 0xFFFFFFFE.toInt()
        wordDoc[cCursor] = chpBold14.size.toByte()
        chpBold14.copyInto(wordDoc, cCursor + 1)
        wordDoc[fkpChpx0 + 12] = ((cCursor - fkpChpx0) / 2).toByte()

        val chpItalic11 = byteArrayOf(0x36, 0x08, 1, 0x43, 0x4A, 22, 0)
        cCursor = (cCursor - (1 + chpItalic11.size)) and 0xFFFFFFFE.toInt()
        wordDoc[cCursor] = chpItalic11.size.toByte()
        chpItalic11.copyInto(wordDoc, cCursor + 1)
        wordDoc[fkpChpx0 + 13] = ((cCursor - fkpChpx0) / 2).toByte()
        wordDoc[fkpChpx0 + 511] = 2

        val plcfPapxSize = 12
        val plcfChpxSize = 12
        val plcfSedSize = 4 + 2 * 4 + 12
        val clxOffset = plcfPapxSize + plcfChpxSize + plcfSedSize
        val pcdBlock = ByteArray(5 + 8 + 8)
        val tStream = ByteArray(clxOffset + pcdBlock.size)
        val tbb = java.nio.ByteBuffer.wrap(tStream).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        // PlcfBtePapx
        tbb.putInt(0, textStartFc)
        tbb.putInt(4, marks.last().first + 2)
        tbb.putInt(8, fkpPapx0 / 512)
        // PlcfBteChpx
        tbb.putInt(12, textStartFc)
        tbb.putInt(16, p1EndFc)
        tbb.putInt(20, fkpChpx0 / 512)
        // PlcfSed
        val sedOff = 24
        tbb.putInt(sedOff, 0)
        tbb.putInt(sedOff + 4, bodyText.length)
        tbb.putInt(sedOff + 8 + 2, sepxOff)
        // Clx
        tStream[clxOffset] = 2
        tbb.putInt(clxOffset + 1, 16)
        tbb.putInt(clxOffset + 5, 0)
        tbb.putInt(clxOffset + 9, bodyText.length)
        tbb.putInt(clxOffset + 13 + 2, textStartFc)

        wbb.putInt(0x00FA, 12)
        wbb.putInt(0x00FE, plcfChpxSize)
        wbb.putInt(0x0102, 0)
        wbb.putInt(0x0106, plcfPapxSize)
        wbb.putInt(0x00CA, sedOff)
        wbb.putInt(0x00CE, plcfSedSize)
        wbb.putInt(0x01A2, clxOffset)
        wbb.putInt(0x01A6, pcdBlock.size)

        val doc = com.example.engine.ExternalFileHelper.extractLegacyOle2ToWord(wrapWordOle2ForTest(wordDoc, tStream), "JitterAndStyle")
        assertEquals(40f, doc.pageSetup.marginLeftPt, 0.5f)
        assertEquals(40f, doc.pageSetup.marginRightPt, 0.5f)

        val p0 = (doc.blocks[0] as WordBlock.Paragraph).paragraph
        assertTrue(p0.isBold)
        assertEquals(14, p0.fontSizeSp)
        assertEquals(TextAlignType.CENTER, p0.align)

        val p1 = (doc.blocks[1] as WordBlock.Paragraph).paragraph
        assertTrue(p1.isItalic)
        assertEquals(11, p1.fontSizeSp)

        val tbl = (doc.blocks[2] as WordBlock.Table).table
        assertEquals(5, tbl.columnWidthsPct.size)
        assertEquals(2, tbl.richRows.size)
        assertEquals(4, tbl.richRows[0][1].colSpan)
        assertEquals(5, tbl.richRows[1].size)
        assertTrue(tbl.columnWidthsPct[1] > tbl.columnWidthsPct[0] * 1.5f)
    }

    private fun wrapWordOle2ForTest(
        wordDoc: ByteArray,
        tStream: ByteArray,
        dataStream: ByteArray? = null
    ): ByteArray {
        val wdSectors = (wordDoc.size + 511) / 512
        val tSectors = (tStream.size + 511) / 512
        val dSectors = if (dataStream != null && dataStream.isNotEmpty()) (dataStream.size + 511) / 512 else 0
        val totalSectors = 2 + wdSectors + tSectors + dSectors
        val ole = ByteArray((1 + totalSectors) * 512)
        val ob = java.nio.ByteBuffer.wrap(ole).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
            .copyInto(ole, 0)
        ob.putShort(0x1E, 9)
        ob.putShort(0x20, 6)
        ob.putInt(0x2C, 1)
        ob.putInt(0x30, 1)
        ob.putInt(0x38, 0x1000)
        ob.putInt(0x3C, -2)
        ob.putInt(0x44, -2)
        ob.putInt(0x4C, 0)
        for (i in 1 until 109) ob.putInt(0x4C + i * 4, -1)

        val fatOff = 512
        ob.putInt(fatOff, -3)
        ob.putInt(fatOff + 4, -2)
        for (s in 0 until wdSectors) {
            ob.putInt(fatOff + (2 + s) * 4, if (s == wdSectors - 1) -2 else 2 + s + 1)
        }
        val tStart = 2 + wdSectors
        for (s in 0 until tSectors) {
            ob.putInt(fatOff + (tStart + s) * 4, if (s == tSectors - 1) -2 else tStart + s + 1)
        }
        val dStart = tStart + tSectors
        for (s in 0 until dSectors) {
            ob.putInt(fatOff + (dStart + s) * 4, if (s == dSectors - 1) -2 else dStart + s + 1)
        }
        for (s in totalSectors until 128) ob.putInt(fatOff + s * 4, -1)

        val dirOff = 512 + 512
        val rootName = "Root Entry\u0000".toByteArray(Charsets.UTF_16LE)
        rootName.copyInto(ole, dirOff)
        ob.putShort(dirOff + 0x40, rootName.size.toShort())
        ole[dirOff + 0x42] = 5
        ob.putInt(dirOff + 0x74, -2)

        val e1 = dirOff + 128
        val wdName = "WordDocument\u0000".toByteArray(Charsets.UTF_16LE)
        wdName.copyInto(ole, e1)
        ob.putShort(e1 + 0x40, wdName.size.toShort())
        ole[e1 + 0x42] = 2
        ob.putInt(e1 + 0x74, 2)
        ob.putInt(e1 + 0x78, wordDoc.size)

        val e2 = dirOff + 256
        val tName = "1Table\u0000".toByteArray(Charsets.UTF_16LE)
        tName.copyInto(ole, e2)
        ob.putShort(e2 + 0x40, tName.size.toShort())
        ole[e2 + 0x42] = 2
        ob.putInt(e2 + 0x74, tStart)
        ob.putInt(e2 + 0x78, tStream.size)

        if (dataStream != null && dataStream.isNotEmpty()) {
            val e3 = dirOff + 384
            val dName = "Data\u0000".toByteArray(Charsets.UTF_16LE)
            dName.copyInto(ole, e3)
            ob.putShort(e3 + 0x40, dName.size.toShort())
            ole[e3 + 0x42] = 2
            ob.putInt(e3 + 0x74, dStart)
            ob.putInt(e3 + 0x78, dataStream.size)
            dataStream.copyInto(ole, 512 + dStart * 512)
        }

        wordDoc.copyInto(ole, 512 + 2 * 512)
        tStream.copyInto(ole, 512 + tStart * 512)
        return ole
    }

    @Test
    fun `formula evaluator supports IF and IFERROR inside compound arithmetic expressions`() {
        val cells = mapOf(
            (0 to 0) to ExcelCell(0, 0, "5"),
            (0 to 1) to ExcelCell(0, 1, "-2"),
            (1 to 0) to ExcelCell(1, 0, "=IF(A1>0,10,20)+IF(B1>0,5,0)"),
            (1 to 1) to ExcelCell(1, 1, "=IF(A1>0,10,20)*2"),
            (1 to 2) to ExcelCell(1, 2, "=IFERROR(1/0,50)+10")
        )
        val evaluated = FormulaEvaluator.evaluateSheet(ExcelSheet("CompoundIf", cells = cells))
        assertEquals("10", evaluated.getCell(1, 0).evaluatedValue)
        assertEquals("20", evaluated.getCell(1, 1).evaluatedValue)
        assertEquals("60", evaluated.getCell(1, 2).evaluatedValue)
    }
}
