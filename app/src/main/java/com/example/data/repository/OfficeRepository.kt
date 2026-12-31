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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

sealed class SaveDocumentResult {
    data class Saved(val entity: DocumentEntity) : SaveDocumentResult()
    data class NeedsLocationPicker(val message: String) : SaveDocumentResult()
}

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

    private val scanDraftsDir: File by lazy {
        File(context.cacheDir, "scan_drafts").apply { mkdirs() }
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
        isPinned: Boolean = false,
        destinationUri: Uri? = null
    ): DocumentEntity = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val safeName = sanitizeFileName(title).ifEmpty { "Tai_lieu_Word" }
        val defaultFileName = "$safeName.docx"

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

        val entity = if (destinationUri != null) {
            tryTakePersistablePermission(destinationUri, needWrite = true)
            val bytes = ByteArrayOutputStream().use { out ->
                DocxEngine.writeDocx(model, out)
                out.toByteArray()
            }
            openOutputStreamForWrite(destinationUri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: error("Không thể ghi vào vị trí lưu đã chọn")

            val resolvedName = resolveFileName(destinationUri)?.takeIf { it.isNotBlank() } ?: defaultFileName
            val resolvedTitle = resolvedName.substringBeforeLast('.').ifBlank { title }
            DocumentEntity(
                id = id,
                title = resolvedTitle,
                fileName = resolvedName,
                type = DocType.WORD,
                localPath = "",
                externalUri = destinationUri.toString(),
                lastModified = System.currentTimeMillis(),
                sizeBytes = resolveUriSize(destinationUri, bytes.size.toLong()),
                isPinned = isPinned,
                summary = "${model.wordCount()} từ • DOCX"
            )
        } else {
            val file = File(docsDir, "${id}_$defaultFileName")
            FileOutputStream(file).use { DocxEngine.writeDocx(model, it) }
            DocumentEntity(
                id = id,
                title = title,
                fileName = defaultFileName,
                type = DocType.WORD,
                localPath = file.absolutePath,
                lastModified = System.currentTimeMillis(),
                sizeBytes = file.length(),
                isPinned = isPinned,
                summary = "${model.wordCount()} từ • DOCX"
            )
        }

        documentDao.upsert(entity)
        entity
    }

    suspend fun createExcelDocument(
        title: String,
        initialWorkbook: ExcelWorkbookModel? = null,
        isPinned: Boolean = false,
        destinationUri: Uri? = null
    ): DocumentEntity = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val safeName = sanitizeFileName(title).ifEmpty { "Bang_tinh" }
        val defaultFileName = "$safeName.xlsx"

        val model = initialWorkbook ?: ExcelWorkbookModel(
            title = title,
            sheets = listOf(ExcelSheet(name = "Trang tính 1", rowCount = 30, colCount = 12))
        )
        val nonEmptyCells = model.sheets.sumOf { it.cells.size }

        val entity = if (destinationUri != null) {
            tryTakePersistablePermission(destinationUri, needWrite = true)
            val bytes = ByteArrayOutputStream().use { out ->
                XlsxEngine.writeXlsx(model, out)
                out.toByteArray()
            }
            openOutputStreamForWrite(destinationUri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: error("Không thể ghi vào vị trí lưu đã chọn")

            val resolvedName = resolveFileName(destinationUri)?.takeIf { it.isNotBlank() } ?: defaultFileName
            val resolvedTitle = resolvedName.substringBeforeLast('.').ifBlank { title }
            DocumentEntity(
                id = id,
                title = resolvedTitle,
                fileName = resolvedName,
                type = DocType.EXCEL,
                localPath = "",
                externalUri = destinationUri.toString(),
                lastModified = System.currentTimeMillis(),
                sizeBytes = resolveUriSize(destinationUri, bytes.size.toLong()),
                isPinned = isPinned,
                summary = "${model.sheets.size} trang tính • $nonEmptyCells ô"
            )
        } else {
            val file = File(docsDir, "${id}_$defaultFileName")
            FileOutputStream(file).use { XlsxEngine.writeXlsx(model, it) }
            DocumentEntity(
                id = id,
                title = title,
                fileName = defaultFileName,
                type = DocType.EXCEL,
                localPath = file.absolutePath,
                lastModified = System.currentTimeMillis(),
                sizeBytes = file.length(),
                isPinned = isPinned,
                summary = "${model.sheets.size} trang tính • $nonEmptyCells ô"
            )
        }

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
                val hasPersistablePermission = tryTakePersistablePermission(uri, needWrite = !defaultReadOnly)
                val canReferenceDirectly = hasPersistablePermission || uri.scheme == "file"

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

                var storedLocalPath = ""
                var storedSizeBytes = resolveUriSize(uri, rawBytes.size.toLong())

                val summary: String = when (detected.containerKind) {
                    ExternalContainerKind.PDF -> {
                        if (canReferenceDirectly) {
                            val pageCount = countPdfPages(uri)
                            if (pageCount > 0) "$pageCount trang • PDF" else "Tài liệu PDF"
                        } else {
                            val destFile = File(docsDir, "${id}_$localFileName")
                            FileOutputStream(destFile).use { it.write(rawBytes) }
                            storedLocalPath = destFile.absolutePath
                            storedSizeBytes = destFile.length()
                            val pageCount = countPdfPages(destFile)
                            if (pageCount > 0) "$pageCount trang • PDF" else "Tài liệu PDF"
                        }
                    }
                    ExternalContainerKind.XLSX_ZIP -> {
                        val parsed = XlsxEngine.parseXlsx(rawBytes.inputStream(), title)
                        if (!canReferenceDirectly) {
                            val destFile = File(docsDir, "${id}_$localFileName")
                            FileOutputStream(destFile).use { it.write(rawBytes) }
                            storedLocalPath = destFile.absolutePath
                            storedSizeBytes = destFile.length()
                        }
                        val count = parsed.sheets.sumOf { it.cells.size }
                        "${parsed.sheets.size} trang tính • $count ô"
                    }
                    ExternalContainerKind.DOCX_ZIP -> {
                        val parsed = DocxEngine.parseDocx(rawBytes.inputStream(), title)
                        if (!canReferenceDirectly) {
                            val destFile = File(docsDir, "${id}_$localFileName")
                            FileOutputStream(destFile).use { it.write(rawBytes) }
                            storedLocalPath = destFile.absolutePath
                            storedSizeBytes = destFile.length()
                        }
                        "${parsed.wordCount()} từ • DOCX"
                    }
                    ExternalContainerKind.HTML_OR_XML_TABLE -> {
                        val destFile = File(docsDir, "${id}_$localFileName")
                        val desc = if (docType == DocType.EXCEL) {
                            val wb = ExternalFileHelper.parseHtmlOrXmlTableToWorkbook(rawBytes, title)
                            FileOutputStream(destFile).use { XlsxEngine.writeXlsx(wb, it) }
                            val count = wb.sheets.sumOf { it.cells.size }
                            "Nhập từ XLS • $count ô"
                        } else {
                            val doc = ExternalFileHelper.parseHtmlOrXmlToWord(rawBytes, title)
                            FileOutputStream(destFile).use { DocxEngine.writeDocx(doc, it) }
                            "${doc.wordCount()} từ • DOC"
                        }
                        storedLocalPath = destFile.absolutePath
                        storedSizeBytes = destFile.length()
                        desc
                    }
                    ExternalContainerKind.CSV_OR_TSV -> {
                        val destFile = File(docsDir, "${id}_$localFileName")
                        val wb = XlsxEngine.parseCsv(rawBytes.inputStream(), title)
                        FileOutputStream(destFile).use { XlsxEngine.writeXlsx(wb, it) }
                        storedLocalPath = destFile.absolutePath
                        storedSizeBytes = destFile.length()
                        "Nhập từ CSV • ${wb.sheets.firstOrNull()?.cells?.size ?: 0} ô"
                    }
                    ExternalContainerKind.LEGACY_OLE2 -> {
                        val destFile = File(docsDir, "${id}_$localFileName")
                        val desc = if (docType == DocType.EXCEL) {
                            val wb = ExternalFileHelper.extractLegacyOle2ToWorkbook(rawBytes, title)
                            FileOutputStream(destFile).use { XlsxEngine.writeXlsx(wb, it) }
                            "Nhập từ XLS cũ • ${wb.sheets.firstOrNull()?.cells?.size ?: 0} ô"
                        } else {
                            val doc = ExternalFileHelper.extractLegacyOle2ToWord(rawBytes, title)
                            FileOutputStream(destFile).use { DocxEngine.writeDocx(doc, it) }
                            "${doc.wordCount()} từ • Nhập từ DOC"
                        }
                        storedLocalPath = destFile.absolutePath
                        storedSizeBytes = destFile.length()
                        desc
                    }
                    else -> {
                        val destFile = File(docsDir, "${id}_$localFileName")
                        val doc = DocxEngine.parsePlainText(rawBytes.inputStream(), title)
                        FileOutputStream(destFile).use { DocxEngine.writeDocx(doc, it) }
                        storedLocalPath = destFile.absolutePath
                        storedSizeBytes = destFile.length()
                        "${doc.wordCount()} từ • Nhập từ văn bản"
                    }
                }

                val entity = DocumentEntity(
                    id = id,
                    title = title,
                    fileName = rawName.takeIf { storedLocalPath.isEmpty() } ?: localFileName,
                    type = docType,
                    localPath = storedLocalPath,
                    externalUri = uri.toString(),
                    lastModified = System.currentTimeMillis(),
                    sizeBytes = storedSizeBytes,
                    isReadOnly = defaultReadOnly,
                    summary = summary
                )
                documentDao.upsert(entity)
                entity
            }
        }

    private fun tryTakePersistablePermission(uri: Uri, needWrite: Boolean): Boolean {
        if (uri.scheme != "content") return false
        val resolver = context.contentResolver
        val flags = if (needWrite) {
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        } else {
            Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        val okCombined = runCatching {
            resolver.takePersistableUriPermission(uri, flags)
            true
        }.getOrDefault(false)
        if (!okCombined) {
            runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            if (needWrite) {
                runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            }
        }
        return runCatching {
            resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        }.getOrDefault(false)
    }

    private fun openUriStream(uri: Uri): InputStream? = runCatching {
        context.contentResolver.openInputStream(uri)
    }.getOrNull() ?: runCatching {
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            FileInputStream(File(uri.path!!))
        } else null
    }.getOrNull()

    private fun openOutputStreamForWrite(uri: Uri): OutputStream? {
        val resolver = context.contentResolver
        return runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: runCatching { resolver.openOutputStream(uri, "w") }.getOrNull()
            ?: runCatching { resolver.openOutputStream(uri) }.getOrNull()
            ?: runCatching {
                if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                    FileOutputStream(File(uri.path!!))
                } else null
            }.getOrNull()
    }

    private fun openDocumentInputStream(entity: DocumentEntity): InputStream? {
        val extUri = entity.externalUri?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (entity.localPath.isBlank() && extUri != null) {
            return openUriStream(extUri)
        }
        if (entity.localPath.isNotBlank()) {
            val file = File(entity.localPath)
            if (file.exists()) return runCatching { FileInputStream(file) }.getOrNull()
        }
        return extUri?.let { openUriStream(it) }
    }

    private fun countPdfPages(file: File): Int = runCatching {
        android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            android.graphics.pdf.PdfRenderer(pfd).use { renderer ->
                renderer.pageCount
            }
        }
    }.getOrDefault(0)

    private fun countPdfPages(uri: Uri): Int = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            android.graphics.pdf.PdfRenderer(pfd).use { renderer ->
                renderer.pageCount
            }
        } ?: 0
    }.getOrDefault(0)

    suspend fun loadPdfBytes(entity: DocumentEntity): ByteArray = withContext(Dispatchers.IO) {
        openDocumentInputStream(entity)?.use { it.readBytes() } ?: ByteArray(0)
    }

    suspend fun saveScannedPdf(
        title: String,
        pdfBytes: ByteArray,
        pageCount: Int,
        destinationUri: Uri? = null
    ): DocumentEntity = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim().ifEmpty { "Tai_lieu_scan_${System.currentTimeMillis()}" }
        val id = UUID.randomUUID().toString()
        val safeName = sanitizeFileName(cleanTitle).ifEmpty { "Tai_lieu_scan" }
        val defaultFileName = "$safeName.pdf"

        val entity = if (destinationUri != null) {
            tryTakePersistablePermission(destinationUri, needWrite = true)
            openOutputStreamForWrite(destinationUri)?.use { out ->
                out.write(pdfBytes)
                out.flush()
            } ?: error("Không thể ghi PDF vào vị trí lưu đã chọn")

            val resolvedName = resolveFileName(destinationUri)?.takeIf { it.isNotBlank() } ?: defaultFileName
            val resolvedTitle = resolvedName.substringBeforeLast('.').ifBlank { cleanTitle }
            DocumentEntity(
                id = id,
                title = resolvedTitle,
                fileName = resolvedName,
                type = DocType.PDF,
                localPath = "",
                externalUri = destinationUri.toString(),
                lastModified = System.currentTimeMillis(),
                sizeBytes = resolveUriSize(destinationUri, pdfBytes.size.toLong()),
                isPinned = false,
                summary = "$pageCount trang • Quét Camera PDF"
            )
        } else {
            val file = File(docsDir, "${id}_$defaultFileName")
            FileOutputStream(file).use { it.write(pdfBytes) }
            DocumentEntity(
                id = id,
                title = cleanTitle,
                fileName = defaultFileName,
                type = DocType.PDF,
                localPath = file.absolutePath,
                lastModified = System.currentTimeMillis(),
                sizeBytes = file.length(),
                isPinned = false,
                summary = "$pageCount trang • Quét Camera PDF"
            )
        }
        documentDao.upsert(entity)
        clearScanDrafts()
        entity
    }

    suspend fun exportPdfCopyToUri(entity: DocumentEntity, destinationUri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                openDocumentInputStream(entity)?.use { input ->
                    openOutputStreamForWrite(destinationUri)?.use { out ->
                        input.copyTo(out)
                        out.flush()
                    } ?: error("Không thể ghi tệp đích")
                } ?: error("Không tìm thấy tệp PDF gốc")
                Unit
            }
        }

    suspend fun getDocumentById(id: String): DocumentEntity? = withContext(Dispatchers.IO) {
        documentDao.getById(id)
    }

    suspend fun loadWordDocument(entity: DocumentEntity): WordDocumentModel = withContext(Dispatchers.IO) {
        openDocumentInputStream(entity)?.use { input ->
            DocxEngine.parseDocx(input, entity.title)
        } ?: WordDocumentModel(
            title = entity.title,
            blocks = listOf(WordBlock.Paragraph(WordParagraph(text = "")))
        )
    }

    suspend fun saveWordDocument(entity: DocumentEntity, model: WordDocumentModel): SaveDocumentResult =
        withContext(Dispatchers.IO) {
            val extUri = entity.externalUri?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (entity.localPath.isBlank() && extUri != null) {
                val bytes = ByteArrayOutputStream().use { out ->
                    DocxEngine.writeDocx(model, out)
                    out.toByteArray()
                }
                val wrote = runCatching {
                    openOutputStreamForWrite(extUri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                        true
                    } ?: false
                }.getOrDefault(false)
                if (!wrote) {
                    return@withContext SaveDocumentResult.NeedsLocationPicker(
                        "Không có quyền ghi đè tệp gốc. Vui lòng chọn nơi lưu mới."
                    )
                }
                val updated = entity.copy(
                    title = model.title,
                    lastModified = System.currentTimeMillis(),
                    sizeBytes = resolveUriSize(extUri, bytes.size.toLong()),
                    summary = "${model.wordCount()} từ • DOCX"
                )
                documentDao.upsert(updated)
                return@withContext SaveDocumentResult.Saved(updated)
            }

            return@withContext SaveDocumentResult.NeedsLocationPicker(
                "Chọn vị trí lưu tài liệu để tránh chiếm bộ nhớ đệm ứng dụng."
            )
        }

    suspend fun saveWordDocumentToUri(
        entity: DocumentEntity,
        model: WordDocumentModel,
        destinationUri: Uri
    ): DocumentEntity = withContext(Dispatchers.IO) {
        tryTakePersistablePermission(destinationUri, needWrite = true)
        val bytes = ByteArrayOutputStream().use { out ->
            DocxEngine.writeDocx(model, out)
            out.toByteArray()
        }
        openOutputStreamForWrite(destinationUri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: error("Không thể ghi tài liệu vào vị trí đã chọn")

        deleteInternalFileIfInsideDocsDir(entity.localPath)

        val resolvedName = resolveFileName(destinationUri)?.takeIf { it.isNotBlank() } ?: entity.fileName
        val resolvedTitle = resolvedName.substringBeforeLast('.').ifBlank { model.title }
        val updated = entity.copy(
            title = resolvedTitle,
            fileName = resolvedName,
            localPath = "",
            externalUri = destinationUri.toString(),
            lastModified = System.currentTimeMillis(),
            sizeBytes = resolveUriSize(destinationUri, bytes.size.toLong()),
            summary = "${model.wordCount()} từ • DOCX"
        )
        documentDao.upsert(updated)
        updated
    }

    suspend fun loadExcelWorkbook(entity: DocumentEntity): ExcelWorkbookModel = withContext(Dispatchers.IO) {
        openDocumentInputStream(entity)?.use { input ->
            XlsxEngine.parseXlsx(input, entity.title)
        } ?: ExcelWorkbookModel(
            title = entity.title,
            sheets = listOf(ExcelSheet(name = "Trang tính 1"))
        )
    }

    suspend fun saveExcelWorkbook(entity: DocumentEntity, workbook: ExcelWorkbookModel): SaveDocumentResult =
        withContext(Dispatchers.IO) {
            val cellCount = workbook.sheets.sumOf { it.cells.size }
            val extUri = entity.externalUri?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (entity.localPath.isBlank() && extUri != null) {
                val bytes = ByteArrayOutputStream().use { out ->
                    XlsxEngine.writeXlsx(workbook, out)
                    out.toByteArray()
                }
                val wrote = runCatching {
                    openOutputStreamForWrite(extUri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                        true
                    } ?: false
                }.getOrDefault(false)
                if (!wrote) {
                    return@withContext SaveDocumentResult.NeedsLocationPicker(
                        "Không có quyền ghi đè tệp gốc. Vui lòng chọn nơi lưu mới."
                    )
                }
                val updated = entity.copy(
                    title = workbook.title,
                    lastModified = System.currentTimeMillis(),
                    sizeBytes = resolveUriSize(extUri, bytes.size.toLong()),
                    summary = "${workbook.sheets.size} trang tính • $cellCount ô"
                )
                documentDao.upsert(updated)
                return@withContext SaveDocumentResult.Saved(updated)
            }

            return@withContext SaveDocumentResult.NeedsLocationPicker(
                "Chọn vị trí lưu bảng tính để tránh chiếm bộ nhớ đệm ứng dụng."
            )
        }

    suspend fun saveExcelWorkbookToUri(
        entity: DocumentEntity,
        workbook: ExcelWorkbookModel,
        destinationUri: Uri
    ): DocumentEntity = withContext(Dispatchers.IO) {
        tryTakePersistablePermission(destinationUri, needWrite = true)
        val bytes = ByteArrayOutputStream().use { out ->
            XlsxEngine.writeXlsx(workbook, out)
            out.toByteArray()
        }
        openOutputStreamForWrite(destinationUri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: error("Không thể ghi bảng tính vào vị trí đã chọn")

        deleteInternalFileIfInsideDocsDir(entity.localPath)

        val cellCount = workbook.sheets.sumOf { it.cells.size }
        val resolvedName = resolveFileName(destinationUri)?.takeIf { it.isNotBlank() } ?: entity.fileName
        val resolvedTitle = resolvedName.substringBeforeLast('.').ifBlank { workbook.title }
        val updated = entity.copy(
            title = resolvedTitle,
            fileName = resolvedName,
            localPath = "",
            externalUri = destinationUri.toString(),
            lastModified = System.currentTimeMillis(),
            sizeBytes = resolveUriSize(destinationUri, bytes.size.toLong()),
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
            openOutputStreamForWrite(destinationUri)?.use { out ->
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
            openOutputStreamForWrite(destinationUri)?.use { out ->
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
        pruneStaleExports()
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

    private fun pruneStaleExports() {
        val now = System.currentTimeMillis()
        val existing = exportsDir.listFiles() ?: return
        existing.forEach { file ->
            if (now - file.lastModified() > 2 * 60 * 1000L) {
                file.delete()
            }
        }
        val remaining = exportsDir.listFiles()?.sortedBy { it.lastModified() }.orEmpty()
        if (remaining.size > 2) {
            remaining.dropLast(2).forEach { it.delete() }
        }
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
        deleteInternalFileIfInsideDocsDir(entity.localPath)
        documentDao.deleteById(entity.id)
    }

    private fun deleteInternalFileIfInsideDocsDir(path: String) {
        if (path.isBlank()) return
        runCatching {
            val file = File(path)
            val docsRoot = docsDir.canonicalPath
            if (file.canonicalPath.startsWith(docsRoot) && file.exists()) {
                file.delete()
            }
        }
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

    fun clearScanDrafts(): Int {
        var deleted = 0
        scanDraftsDir.listFiles()?.forEach {
            if (it.delete()) deleted++
        }
        return deleted
    }

    fun clearTemporaryCache(): Pair<Int, Long> {
        var deletedCount = 0
        var freedBytes = 0L

        fun cleanFile(file: File) {
            if (!file.exists()) return
            val len = file.length()
            if (file.delete()) {
                deletedCount++
                freedBytes += len
            }
        }

        exportsDir.listFiles()?.forEach(::cleanFile)
        scanDraftsDir.listFiles()?.forEach(::cleanFile)
        context.cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith("pdf_preview_")) {
                cleanFile(file)
            }
        }
        docsDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".tmp")) {
                cleanFile(file)
            }
        }
        return deletedCount to freedBytes
    }

    fun clearExportCache(): Int = clearTemporaryCache().first

    private fun resolveFileName(uri: Uri): String? {
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIdx >= 0) {
                    return cursor.getString(nameIdx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun resolveUriSize(uri: Uri, fallback: Long): Long {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst() && sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    val value = cursor.getLong(sizeIdx)
                    if (value > 0L) return value
                }
            }
        }
        return fallback
    }

    private fun sanitizeFileName(raw: String): String =
        raw.trim().replace(Regex("[^a-zA-Z0-9\\p{L}_\\- ]"), "_").replace(Regex("\\s+"), "_")
}
