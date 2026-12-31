package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.DocumentDao
import com.example.data.local.DocumentEntity
import com.example.data.local.PrinterDao
import com.example.data.local.PrinterEntity
import com.example.domain.model.CellFormatType
import com.example.domain.model.DocType
import com.example.domain.model.ExcelCell
import com.example.domain.model.ExcelSheet
import com.example.domain.model.ExcelWorkbookModel
import com.example.domain.model.ExportFormat
import com.example.domain.model.ParagraphStyleType
import com.example.domain.model.PrintOptions
import com.example.domain.model.PrinterProtocol
import com.example.domain.model.TextAlignType
import com.example.domain.model.WordBlock
import com.example.domain.model.WordDocumentModel
import com.example.domain.model.WordParagraph
import com.example.domain.model.WordTable
import com.example.engine.DocxEngine
import com.example.engine.ExternalContainerKind
import com.example.engine.ExternalFileHelper
import com.example.engine.FormulaEvaluator
import com.example.engine.PdfExporter
import com.example.engine.XlsxEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

class OfficeRepository(
    private val context: Context,
    private val documentDao: DocumentDao,
    private val printerDao: PrinterDao
) {
    private val docsDir: File by lazy {
        File(context.filesDir, "documents").apply { mkdirs() }
    }

    private val exportsDir: File by lazy {
        File(context.cacheDir, "exports").apply { mkdirs() }
    }

    val documentsFlow: Flow<List<DocumentEntity>> = documentDao.observeAll()
    val printersFlow: Flow<List<PrinterEntity>> = printerDao.observeAll()

    suspend fun ensureStarterTemplatesIfEmpty() = withContext(Dispatchers.IO) {
        if (documentDao.count() > 0) return@withContext

        val sampleWord = WordDocumentModel(
            title = "Kế hoạch công việc",
            blocks = listOf(
                WordBlock.Paragraph(
                    WordParagraph(
                        text = "KẾ HOẠCH CÔNG VIỆC TUẦN",
                        style = ParagraphStyleType.HEADING_1,
                        align = TextAlignType.CENTER,
                        isBold = true,
                        fontSizeSp = 22
                    )
                ),
                WordBlock.Paragraph(
                    WordParagraph(
                        text = "Tài liệu được lưu hoàn toàn ngoại tuyến trên thiết bị — không đồng bộ đám mây.",
                        style = ParagraphStyleType.NORMAL,
                        align = TextAlignType.CENTER,
                        isItalic = true,
                        fontSizeSp = 13
                    )
                ),
                WordBlock.Paragraph(
                    WordParagraph(
                        text = "1. Mục tiêu trọng tâm",
                        style = ParagraphStyleType.HEADING_2,
                        isBold = true,
                        fontSizeSp = 18
                    )
                ),
                WordBlock.Paragraph(
                    WordParagraph(
                        text = "Hoàn thiện báo cáo doanh thu tháng và rà soát chi phí vận hành.",
                        style = ParagraphStyleType.BULLET
                    )
                ),
                WordBlock.Paragraph(
                    WordParagraph(
                        text = "In tài liệu hợp đồng trực tiếp qua máy in mạng LAN văn phòng.",
                        style = ParagraphStyleType.BULLET
                    )
                ),
                WordBlock.Table(
                    WordTable(
                        rows = listOf(
                            listOf("Hạng mục", "Phụ trách", "Trạng thái"),
                            listOf("Soạn thảo đề xuất", "Minh Anh", "Hoàn thành"),
                            listOf("Kiểm tra số liệu Excel", "Hoàng Nam", "Đang thực hiện")
                        )
                    )
                )
            )
        )
        createWordDocument("Kế hoạch công việc", sampleWord, isPinned = true)

        val rawCells = mapOf(
            (0 to 0) to ExcelCell(0, 0, "Khoản mục", isBold = true),
            (0 to 1) to ExcelCell(0, 1, "Số lượng", isBold = true, align = TextAlignType.RIGHT),
            (0 to 2) to ExcelCell(0, 2, "Đơn giá", isBold = true, align = TextAlignType.RIGHT),
            (0 to 3) to ExcelCell(0, 3, "Thành tiền", isBold = true, align = TextAlignType.RIGHT),

            (1 to 0) to ExcelCell(1, 0, "Giấy in A4"),
            (1 to 1) to ExcelCell(1, 1, "5", align = TextAlignType.RIGHT),
            (1 to 2) to ExcelCell(1, 2, "85000", align = TextAlignType.RIGHT, formatType = CellFormatType.CURRENCY_VND),
            (1 to 3) to ExcelCell(1, 3, "=B2*C2", align = TextAlignType.RIGHT, formatType = CellFormatType.CURRENCY_VND),

            (2 to 0) to ExcelCell(2, 0, "Mực in laser"),
            (2 to 1) to ExcelCell(2, 1, "2", align = TextAlignType.RIGHT),
            (2 to 2) to ExcelCell(2, 2, "420000", align = TextAlignType.RIGHT, formatType = CellFormatType.CURRENCY_VND),
            (2 to 3) to ExcelCell(2, 3, "=B3*C3", align = TextAlignType.RIGHT, formatType = CellFormatType.CURRENCY_VND),

            (3 to 0) to ExcelCell(3, 0, "Văn phòng phẩm"),
            (3 to 1) to ExcelCell(3, 1, "10", align = TextAlignType.RIGHT),
            (3 to 2) to ExcelCell(3, 2, "25000", align = TextAlignType.RIGHT, formatType = CellFormatType.CURRENCY_VND),
            (3 to 3) to ExcelCell(3, 3, "=B4*C4", align = TextAlignType.RIGHT, formatType = CellFormatType.CURRENCY_VND),

            (4 to 0) to ExcelCell(4, 0, "Tổng cộng", isBold = true),
            (4 to 3) to ExcelCell(4, 3, "=SUM(D2:D4)", isBold = true, align = TextAlignType.RIGHT, formatType = CellFormatType.CURRENCY_VND)
        )
        val sheet = FormulaEvaluator.evaluateSheet(
            ExcelSheet(name = "Chi phí", rowCount = 25, colCount = 10, cells = rawCells)
        )
        createExcelDocument(
            title = "Bảng tính ngân sách",
            initialWorkbook = ExcelWorkbookModel("Bảng tính ngân sách", listOf(sheet)),
            isPinned = false
        )
    }

    suspend fun createWordDocument(
        title: String,
        initialModel: WordDocumentModel? = null,
        isPinned: Boolean = false
    ): DocumentEntity = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val safeName = sanitizeFileName(title).ifEmpty { "Tai_lieu_Word" }
        val fileName = "$safeName.docx"
        val file = File(docsDir, "${id}_$fileName")

        val model = initialModel ?: WordDocumentModel(
            title = title,
            blocks = listOf(
                WordBlock.Paragraph(
                    WordParagraph(
                        text = title,
                        style = ParagraphStyleType.HEADING_1,
                        isBold = true,
                        fontSizeSp = 22
                    )
                ),
                WordBlock.Paragraph(WordParagraph(text = ""))
            )
        )

        FileOutputStream(file).use { DocxEngine.writeDocx(model, it) }

        val entity = DocumentEntity(
            id = id,
            title = title,
            fileName = fileName,
            type = DocType.WORD,
            localPath = file.absolutePath,
            lastModified = System.currentTimeMillis(),
            sizeBytes = file.length(),
            isPinned = isPinned,
            summary = "${model.wordCount()} từ • DOCX"
        )
        documentDao.upsert(entity)
        entity
    }

    suspend fun createExcelDocument(
        title: String,
        initialWorkbook: ExcelWorkbookModel? = null,
        isPinned: Boolean = false
    ): DocumentEntity = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val safeName = sanitizeFileName(title).ifEmpty { "Bang_tinh" }
        val fileName = "$safeName.xlsx"
        val file = File(docsDir, "${id}_$fileName")

        val model = initialWorkbook ?: ExcelWorkbookModel(
            title = title,
            sheets = listOf(ExcelSheet(name = "Trang tính 1", rowCount = 30, colCount = 12))
        )

        FileOutputStream(file).use { XlsxEngine.writeXlsx(model, it) }

        val nonEmptyCells = model.sheets.sumOf { it.cells.size }
        val entity = DocumentEntity(
            id = id,
            title = title,
            fileName = fileName,
            type = DocType.EXCEL,
            localPath = file.absolutePath,
            lastModified = System.currentTimeMillis(),
            sizeBytes = file.length(),
            isPinned = isPinned,
            summary = "${model.sheets.size} trang tính • $nonEmptyCells ô"
        )
        documentDao.upsert(entity)
        entity
    }

    suspend fun importFromUri(
        uri: Uri,
        defaultReadOnly: Boolean,
        hintMimeType: String? = null
    ): Result<DocumentEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                }

                val rawBytes = openUriStream(uri)?.use { it.readBytes() }
                    ?: error("Không thể đọc tệp đã chọn")
                require(rawBytes.isNotEmpty()) { "Tệp rỗng hoặc không đọc được dữ liệu" }

                val mimeType = hintMimeType?.takeIf { it.isNotBlank() && it != "*/*" }
                    ?: context.contentResolver.getType(uri)
                val resolvedName = resolveFileName(uri)
                val detected = ExternalFileHelper.detectFileType(resolvedName, mimeType, rawBytes)
                val docType = detected.docType

                val fallbackBaseName = when (docType) {
                    DocType.PDF -> "Tai_lieu_PDF_${System.currentTimeMillis()}"
                    DocType.EXCEL -> "Bang_tinh_${System.currentTimeMillis()}"
                    DocType.WORD -> "Tai_lieu_Word_${System.currentTimeMillis()}"
                }
                val rawName = resolvedName?.takeIf { it.isNotBlank() } ?: fallbackBaseName
                val title = rawName.substringBeforeLast('.').ifBlank { rawName }
                val id = UUID.randomUUID().toString()
                val targetExt = docType.extension
                val localFileName = "${sanitizeFileName(title)}.$targetExt"
                val destFile = File(docsDir, "${id}_$localFileName")

                val summary: String = when (detected.containerKind) {
                    ExternalContainerKind.PDF -> {
                        FileOutputStream(destFile).use { it.write(rawBytes) }
                        val pageCount = countPdfPages(destFile)
                        if (pageCount > 0) "$pageCount trang • PDF" else "Tài liệu PDF"
                    }
                    ExternalContainerKind.XLSX_ZIP -> {
                        val parsed = XlsxEngine.parseXlsx(rawBytes.inputStream(), title)
                        FileOutputStream(destFile).use { it.write(rawBytes) }
                        val count = parsed.sheets.sumOf { it.cells.size }
                        "${parsed.sheets.size} trang tính • $count ô"
                    }
                    ExternalContainerKind.HTML_OR_XML_TABLE -> {
                        if (docType == DocType.EXCEL) {
                            val wb = ExternalFileHelper.parseHtmlOrXmlTableToWorkbook(rawBytes, title)
                            FileOutputStream(destFile).use { XlsxEngine.writeXlsx(wb, it) }
                            val count = wb.sheets.sumOf { it.cells.size }
                            "Nhập từ XLS • $count ô"
                        } else {
                            val doc = ExternalFileHelper.parseHtmlOrXmlToWord(rawBytes, title)
                            FileOutputStream(destFile).use { DocxEngine.writeDocx(doc, it) }
                            "${doc.wordCount()} từ • DOC"
                        }
                    }
                    ExternalContainerKind.CSV_OR_TSV -> {
                        val wb = XlsxEngine.parseCsv(rawBytes.inputStream(), title)
                        FileOutputStream(destFile).use { XlsxEngine.writeXlsx(wb, it) }
                        "Nhập từ CSV • ${wb.sheets.firstOrNull()?.cells?.size ?: 0} ô"
                    }
                    ExternalContainerKind.DOCX_ZIP -> {
                        val parsed = DocxEngine.parseDocx(rawBytes.inputStream(), title)
                        FileOutputStream(destFile).use { it.write(rawBytes) }
                        "${parsed.wordCount()} từ • DOCX"
                    }
                    ExternalContainerKind.LEGACY_OLE2 -> {
                        if (docType == DocType.EXCEL) {
                            val wb = ExternalFileHelper.extractLegacyOle2ToWorkbook(rawBytes, title)
                            FileOutputStream(destFile).use { XlsxEngine.writeXlsx(wb, it) }
                            "Nhập từ XLS cũ • ${wb.sheets.firstOrNull()?.cells?.size ?: 0} ô"
                        } else {
                            val doc = ExternalFileHelper.extractLegacyOle2ToWord(rawBytes, title)
                            FileOutputStream(destFile).use { DocxEngine.writeDocx(doc, it) }
                            "${doc.wordCount()} từ • Nhập từ DOC"
                        }
                    }
                    else -> {
                        val doc = DocxEngine.parsePlainText(rawBytes.inputStream(), title)
                        FileOutputStream(destFile).use { DocxEngine.writeDocx(doc, it) }
                        "${doc.wordCount()} từ • Nhập từ văn bản"
                    }
                }

                val entity = DocumentEntity(
                    id = id,
                    title = title,
                    fileName = localFileName,
                    type = docType,
                    localPath = destFile.absolutePath,
                    externalUri = uri.toString(),
                    lastModified = System.currentTimeMillis(),
                    sizeBytes = destFile.length(),
                    isReadOnly = defaultReadOnly,
                    summary = summary
                )
                documentDao.upsert(entity)
                entity
            }
        }

    private fun openUriStream(uri: Uri) = runCatching {
        context.contentResolver.openInputStream(uri)
    }.getOrNull() ?: runCatching {
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            FileInputStream(File(uri.path!!))
        } else null
    }.getOrNull()

    private fun countPdfPages(file: File): Int = runCatching {
        android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            android.graphics.pdf.PdfRenderer(pfd).use { renderer ->
                renderer.pageCount
            }
        }
    }.getOrDefault(0)

    suspend fun loadPdfBytes(entity: DocumentEntity): ByteArray = withContext(Dispatchers.IO) {
        val file = File(entity.localPath)
        if (file.exists()) file.readBytes() else ByteArray(0)
    }

    suspend fun saveScannedPdf(
        title: String,
        pdfBytes: ByteArray,
        pageCount: Int
    ): DocumentEntity = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim().ifEmpty { "Tai_lieu_scan_${System.currentTimeMillis()}" }
        val id = UUID.randomUUID().toString()
        val safeName = sanitizeFileName(cleanTitle).ifEmpty { "Tai_lieu_scan" }
        val fileName = "$safeName.pdf"
        val file = File(docsDir, "${id}_$fileName")
        FileOutputStream(file).use { it.write(pdfBytes) }

        val entity = DocumentEntity(
            id = id,
            title = cleanTitle,
            fileName = fileName,
            type = DocType.PDF,
            localPath = file.absolutePath,
            lastModified = System.currentTimeMillis(),
            sizeBytes = file.length(),
            isPinned = false,
            summary = "$pageCount trang • Quét Camera PDF"
        )
        documentDao.upsert(entity)
        entity
    }

    suspend fun exportPdfCopyToUri(entity: DocumentEntity, destinationUri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(entity.localPath)
                require(file.exists()) { "Không tìm thấy tệp PDF gốc" }
                context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                    FileInputStream(file).use { input -> input.copyTo(out) }
                } ?: error("Không thể ghi tệp đích")
                Unit
            }
        }

    suspend fun getDocumentById(id: String): DocumentEntity? = withContext(Dispatchers.IO) {
        documentDao.getById(id)
    }

    suspend fun loadWordDocument(entity: DocumentEntity): WordDocumentModel = withContext(Dispatchers.IO) {
        val file = File(entity.localPath)
        if (!file.exists()) {
            return@withContext WordDocumentModel(
                title = entity.title,
                blocks = listOf(WordBlock.Paragraph(WordParagraph(text = "")))
            )
        }
        FileInputStream(file).use { DocxEngine.parseDocx(it, entity.title) }
    }

    suspend fun saveWordDocument(entity: DocumentEntity, model: WordDocumentModel): DocumentEntity =
        withContext(Dispatchers.IO) {
            val file = File(entity.localPath)
            val tmp = File(docsDir, "${entity.id}.tmp")
            FileOutputStream(tmp).use { DocxEngine.writeDocx(model, it) }
            tmp.copyTo(file, overwrite = true)
            tmp.delete()

            val updated = entity.copy(
                title = model.title,
                lastModified = System.currentTimeMillis(),
                sizeBytes = file.length(),
                summary = "${model.wordCount()} từ • DOCX"
            )
            documentDao.upsert(updated)
            updated
        }

    suspend fun loadExcelWorkbook(entity: DocumentEntity): ExcelWorkbookModel = withContext(Dispatchers.IO) {
        val file = File(entity.localPath)
        if (!file.exists()) {
            return@withContext ExcelWorkbookModel(
                title = entity.title,
                sheets = listOf(ExcelSheet(name = "Trang tính 1"))
            )
        }
        FileInputStream(file).use { XlsxEngine.parseXlsx(it, entity.title) }
    }

    suspend fun saveExcelWorkbook(entity: DocumentEntity, workbook: ExcelWorkbookModel): DocumentEntity =
        withContext(Dispatchers.IO) {
            val file = File(entity.localPath)
            val tmp = File(docsDir, "${entity.id}.tmp")
            FileOutputStream(tmp).use { XlsxEngine.writeXlsx(workbook, it) }
            tmp.copyTo(file, overwrite = true)
            tmp.delete()

            val cellCount = workbook.sheets.sumOf { it.cells.size }
            val updated = entity.copy(
                title = workbook.title,
                lastModified = System.currentTimeMillis(),
                sizeBytes = file.length(),
                summary = "${workbook.sheets.size} trang tính • $cellCount ô"
            )
            documentDao.upsert(updated)
            updated
        }

    suspend fun exportWordToUri(
        model: WordDocumentModel,
        format: ExportFormat,
        destinationUri: Uri,
        printOptions: PrintOptions = PrintOptions()
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                when (format) {
                    ExportFormat.DOCX -> DocxEngine.writeDocx(model, out)
                    ExportFormat.PDF -> PdfExporter.exportWordToPdf(model, out, printOptions)
                    ExportFormat.TXT -> out.write(DocxEngine.exportToPlainText(model).toByteArray(Charsets.UTF_8))
                    else -> DocxEngine.writeDocx(model, out)
                }
            } ?: error("Không thể ghi tệp đích")
        }
    }

    suspend fun exportExcelToUri(
        workbook: ExcelWorkbookModel,
        format: ExportFormat,
        destinationUri: Uri,
        printOptions: PrintOptions = PrintOptions(landscape = true)
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                when (format) {
                    ExportFormat.XLSX -> XlsxEngine.writeXlsx(workbook, out)
                    ExportFormat.PDF -> PdfExporter.exportExcelToPdf(workbook, out, printOptions)
                    ExportFormat.CSV -> {
                        val csv = workbook.sheets.firstOrNull()?.let { XlsxEngine.exportToCsv(it) } ?: ""
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    }
                    else -> XlsxEngine.writeXlsx(workbook, out)
                }
            } ?: error("Không thể ghi tệp đích")
        }
    }

    suspend fun createShareableExportFile(
        title: String,
        format: ExportFormat,
        wordModel: WordDocumentModel? = null,
        excelModel: ExcelWorkbookModel? = null,
        pdfBytes: ByteArray? = null
    ): File = withContext(Dispatchers.IO) {
        val safeTitle = sanitizeFileName(title).ifEmpty { "Office_Export" }
        val file = File(exportsDir, "$safeTitle.${format.extension}")
        FileOutputStream(file).use { out ->
            if (pdfBytes != null) {
                out.write(pdfBytes)
            } else if (wordModel != null) {
                when (format) {
                    ExportFormat.DOCX -> DocxEngine.writeDocx(wordModel, out)
                    ExportFormat.PDF -> PdfExporter.exportWordToPdf(wordModel, out)
                    ExportFormat.TXT -> out.write(DocxEngine.exportToPlainText(wordModel).toByteArray(Charsets.UTF_8))
                    else -> DocxEngine.writeDocx(wordModel, out)
                }
            } else if (excelModel != null) {
                when (format) {
                    ExportFormat.XLSX -> XlsxEngine.writeXlsx(excelModel, out)
                    ExportFormat.PDF -> PdfExporter.exportExcelToPdf(excelModel, out)
                    ExportFormat.CSV -> {
                        val csv = excelModel.sheets.firstOrNull()?.let { XlsxEngine.exportToCsv(it) } ?: ""
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    }
                    else -> XlsxEngine.writeXlsx(excelModel, out)
                }
            }
        }
        file
    }

    suspend fun renameDocument(entity: DocumentEntity, newTitle: String) = withContext(Dispatchers.IO) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return@withContext
        val newFileName = "${sanitizeFileName(trimmed)}.${entity.type.extension}"
        val updated = entity.copy(
            title = trimmed,
            fileName = newFileName,
            lastModified = System.currentTimeMillis()
        )
        documentDao.upsert(updated)
    }

    suspend fun togglePin(entity: DocumentEntity) = withContext(Dispatchers.IO) {
        documentDao.setPinned(entity.id, !entity.isPinned)
    }

    suspend fun toggleReadOnly(entity: DocumentEntity) = withContext(Dispatchers.IO) {
        documentDao.setReadOnly(entity.id, !entity.isReadOnly)
    }

    suspend fun deleteDocument(entity: DocumentEntity) = withContext(Dispatchers.IO) {
        File(entity.localPath).delete()
        documentDao.deleteById(entity.id)
    }

    suspend fun savePrinter(printer: PrinterEntity) = withContext(Dispatchers.IO) {
        printerDao.upsert(printer)
    }

    suspend fun deletePrinter(id: String) = withContext(Dispatchers.IO) {
        printerDao.deleteById(id)
    }

    suspend fun setDefaultPrinter(id: String) = withContext(Dispatchers.IO) {
        printerDao.setDefault(id)
    }

    fun clearExportCache(): Int {
        val files = exportsDir.listFiles() ?: return 0
        var deleted = 0
        files.forEach {
            if (it.delete()) deleted++
        }
        return deleted
    }

    private fun resolveFileName(uri: Uri): String? {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && nameIdx >= 0) {
                return cursor.getString(nameIdx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun sanitizeFileName(raw: String): String =
        raw.trim().replace(Regex("[^a-zA-Z0-9\\p{L}_\\- ]"), "_").replace(Regex("\\s+"), "_")
}
