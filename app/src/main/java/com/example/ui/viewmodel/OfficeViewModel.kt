package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.DocumentEntity
import com.example.data.local.OfficeDatabase
import com.example.data.local.PrinterEntity
import com.example.data.local.SecurityPreferences
import com.example.data.local.SecuritySettings
import com.example.data.repository.OfficeRepository
import com.example.domain.model.CellFormatType
import com.example.domain.model.DocType
import com.example.domain.model.DiscoveredPrinter
import com.example.domain.model.ExcelCell
import com.example.domain.model.ExcelSheet
import com.example.domain.model.ExcelWorkbookModel
import com.example.domain.model.ExportFormat
import com.example.domain.model.PaperSizeOption
import com.example.domain.model.ParagraphStyleType
import com.example.domain.model.PrintOptions
import com.example.domain.model.PrinterProtocol
import com.example.domain.model.TextAlignType
import com.example.domain.model.ThemePreference
import com.example.domain.model.WifiDirectPeer
import com.example.domain.model.WordBlock
import com.example.domain.model.WordDocumentModel
import com.example.domain.model.WordParagraph
import com.example.domain.model.WordTable
import com.example.engine.FormulaEvaluator
import com.example.engine.PdfExporter
import com.example.printing.LanPrinterManager
import com.example.printing.OfficePrintAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class DocFilter(val label: String) {
    ALL("Tất cả"),
    WORD("Word (.docx)"),
    EXCEL("Excel (.xlsx)"),
    PDF("PDF (.pdf)"),
    PINNED("Đã ghim")
}

class OfficeViewModel(application: Application) : AndroidViewModel(application) {

    private val db = OfficeDatabase.getInstance(application)
    val repository = OfficeRepository(application, db.documentDao(), db.printerDao())
    val securityPreferences = SecurityPreferences(application)
    val lanPrinterManager = LanPrinterManager(application)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedFilter = MutableStateFlow(DocFilter.ALL)
    val selectedFilter: StateFlow<DocFilter> = _selectedFilter.asStateFlow()

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _pinError = MutableStateFlow<String?>(null)
    val pinError: StateFlow<String?> = _pinError.asStateFlow()

    private val _printerTestStatus = MutableStateFlow<String?>(null)
    val printerTestStatus: StateFlow<String?> = _printerTestStatus.asStateFlow()

    private val _isPrinterBusy = MutableStateFlow(false)
    val isPrinterBusy: StateFlow<Boolean> = _isPrinterBusy.asStateFlow()

    private val _events = MutableSharedFlow<String>()
    val events = _events.asSharedFlow()

    val securitySettings: StateFlow<SecuritySettings> = securityPreferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SecuritySettings())

    val allDocuments: StateFlow<List<DocumentEntity>> = repository.documentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredDocuments: StateFlow<List<DocumentEntity>> = combine(
        repository.documentsFlow,
        _searchQuery,
        _selectedFilter
    ) { docs, query, filter ->
        val q = query.trim().lowercase()
        docs.filter { doc ->
            val matchesFilter = when (filter) {
                DocFilter.ALL -> true
                DocFilter.WORD -> doc.type == DocType.WORD
                DocFilter.EXCEL -> doc.type == DocType.EXCEL
                DocFilter.PDF -> doc.type == DocType.PDF
                DocFilter.PINNED -> doc.isPinned
            }
            val matchesQuery = q.isEmpty() ||
                doc.title.lowercase().contains(q) ||
                doc.fileName.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedPrinters: StateFlow<List<PrinterEntity>> = repository.printersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val discoveredLanPrinters: StateFlow<List<DiscoveredPrinter>> = lanPrinterManager.discoveredLanPrinters
    val wifiDirectPeers: StateFlow<List<WifiDirectPeer>> = lanPrinterManager.wifiDirectPeers
    val wifiDirectStatus: StateFlow<String> = lanPrinterManager.wifiDirectStatus
    val isScanningLan: StateFlow<Boolean> = lanPrinterManager.isScanningLan

    init {
        viewModelScope.launch {
            repository.ensureStarterTemplatesIfEmpty()
            val currentSecurity = securityPreferences.settingsFlow.first()
            if (!currentSecurity.pinLockEnabled) {
                _isUnlocked.value = true
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateFilter(filter: DocFilter) {
        _selectedFilter.value = filter
    }

    fun verifyPin(pin: String) {
        viewModelScope.launch {
            val ok = securityPreferences.verifyPin(pin)
            if (ok) {
                _pinError.value = null
                _isUnlocked.value = true
            } else {
                _pinError.value = "Mã PIN không chính xác"
            }
        }
    }

    fun setPin(pin: String) {
        viewModelScope.launch {
            securityPreferences.setPin(pin)
            _isUnlocked.value = true
            _events.emit("Đã bật khóa bảo mật mã PIN cục bộ")
        }
    }

    fun disablePin() {
        viewModelScope.launch {
            securityPreferences.disablePin()
            _isUnlocked.value = true
            _events.emit("Đã tắt khóa mã PIN")
        }
    }

    fun lockNow() {
        if (securitySettings.value.pinLockEnabled) {
            _isUnlocked.value = false
        }
    }

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch {
            securityPreferences.setThemePreference(theme)
        }
    }

    fun setDefaultPaperSize(size: PaperSizeOption) {
        viewModelScope.launch {
            securityPreferences.setDefaultPaperSize(size)
        }
    }

    fun setDefaultReadOnlyImport(enabled: Boolean) {
        viewModelScope.launch {
            securityPreferences.setDefaultReadOnlyImport(enabled)
        }
    }

    fun createWordDocument(
        title: String,
        templateId: String = "blank",
        destinationUri: Uri? = null,
        onCreated: (DocumentEntity) -> Unit
    ) {
        viewModelScope.launch {
            runCatching {
                val cleanTitle = title.trim().ifEmpty { "Tài liệu Word mới" }
                val model = when (templateId) {
                    "meeting" -> WordDocumentModel(
                        title = cleanTitle,
                        blocks = listOf(
                            WordBlock.Paragraph(WordParagraph(text = cleanTitle.uppercase(), style = ParagraphStyleType.HEADING_1, align = TextAlignType.CENTER, isBold = true, fontSizeSp = 22)),
                            WordBlock.Paragraph(WordParagraph(text = "Ngày họp: .../.../2026  •  Địa điểm: Phòng họp A", style = ParagraphStyleType.NORMAL, align = TextAlignType.CENTER, isItalic = true)),
                            WordBlock.Paragraph(WordParagraph(text = "Nội dung chính", style = ParagraphStyleType.HEADING_2, isBold = true, fontSizeSp = 18)),
                            WordBlock.Paragraph(WordParagraph(text = "Thống nhất kế hoạch triển khai công việc quý mới.", style = ParagraphStyleType.BULLET)),
                            WordBlock.Table(WordTable(rows = listOf(listOf("Đầu việc", "Người phụ trách", "Thời hạn"), listOf("", "", ""))))
                        )
                    )
                    else -> null
                }
                repository.createWordDocument(cleanTitle, model, destinationUri = destinationUri)
            }.onSuccess { entity ->
                onCreated(entity)
            }.onFailure { err ->
                _events.emit("Không thể tạo tài liệu: ${err.localizedMessage ?: "Lỗi hệ thống"}")
            }
        }
    }

    fun createExcelDocument(
        title: String,
        templateId: String = "blank",
        destinationUri: Uri? = null,
        onCreated: (DocumentEntity) -> Unit
    ) {
        viewModelScope.launch {
            runCatching {
                val cleanTitle = title.trim().ifEmpty { "Bảng tính mới" }
                val model = when (templateId) {
                    "invoice" -> {
                        val cells = mapOf(
                            (0 to 0) to ExcelCell(0, 0, "Sản phẩm / Dịch vụ", isBold = true),
                            (0 to 1) to ExcelCell(0, 1, "SL", isBold = true, align = TextAlignType.RIGHT),
                            (0 to 2) to ExcelCell(0, 2, "Đơn giá", isBold = true, align = TextAlignType.RIGHT),
                            (0 to 3) to ExcelCell(0, 3, "Thành tiền", isBold = true, align = TextAlignType.RIGHT),
                            (1 to 0) to ExcelCell(1, 0, "Dịch vụ tư vấn"),
                            (1 to 1) to ExcelCell(1, 1, "1", align = TextAlignType.RIGHT),
                            (1 to 2) to ExcelCell(1, 2, "1500000", align = TextAlignType.RIGHT, formatType = CellFormatType.CURRENCY_VND),
                            (1 to 3) to ExcelCell(1, 3, "=B2*C2", align = TextAlignType.RIGHT, formatType = CellFormatType.CURRENCY_VND),
                            (2 to 0) to ExcelCell(2, 0, "Tổng thanh toán", isBold = true),
                            (2 to 3) to ExcelCell(2, 3, "=SUM(D2:D2)", isBold = true, align = TextAlignType.RIGHT, formatType = CellFormatType.CURRENCY_VND)
                        )
                        ExcelWorkbookModel(
                            title = cleanTitle,
                            sheets = listOf(FormulaEvaluator.evaluateSheet(ExcelSheet(name = "Hóa đơn", cells = cells)))
                        )
                    }
                    else -> null
                }
                repository.createExcelDocument(cleanTitle, model, destinationUri = destinationUri)
            }.onSuccess { entity ->
                onCreated(entity)
            }.onFailure { err ->
                _events.emit("Không thể tạo bảng tính: ${err.localizedMessage ?: "Lỗi hệ thống"}")
            }
        }
    }

    fun importFileFromUri(
        uri: Uri,
        hintMimeType: String? = null,
        onImported: (DocumentEntity) -> Unit
    ) {
        viewModelScope.launch {
            val defaultRo = securitySettings.value.defaultReadOnlyImport
            val result = repository.importFromUri(uri, defaultRo, hintMimeType)
            result.onSuccess { entity ->
                _events.emit("Đã mở tệp \"${entity.title}\"")
                onImported(entity)
            }.onFailure { err ->
                _events.emit("Không thể mở tệp: ${err.localizedMessage ?: "Định dạng không hỗ trợ"}")
            }
        }
    }

    fun emitMessage(message: String) {
        viewModelScope.launch {
            _events.emit(message)
        }
    }

    fun renameDocument(entity: DocumentEntity, newTitle: String) {
        viewModelScope.launch {
            runCatching {
                repository.renameDocument(entity, newTitle)
            }.onSuccess {
                _events.emit("Đã đổi tên thành \"$newTitle\"")
            }.onFailure { err ->
                _events.emit("Lỗi đổi tên: ${err.localizedMessage ?: "Không thể cập nhật"}")
            }
        }
    }

    fun togglePin(entity: DocumentEntity) {
        viewModelScope.launch {
            repository.togglePin(entity)
        }
    }

    fun toggleReadOnly(entity: DocumentEntity) {
        viewModelScope.launch {
            repository.toggleReadOnly(entity)
            val msg = if (!entity.isReadOnly) "Đã bật chế độ Chỉ đọc bảo vệ tệp" else "Đã cho phép chỉnh sửa tệp"
            _events.emit(msg)
        }
    }

    fun deleteDocument(entity: DocumentEntity) {
        viewModelScope.launch {
            repository.deleteDocument(entity)
            _events.emit("Đã xóa \"${entity.title}\"")
        }
    }

    fun shareDocumentOffline(context: Context, entity: DocumentEntity, format: ExportFormat) {
        viewModelScope.launch {
            runCatching {
                val effectiveFormat = if (entity.type == DocType.PDF) ExportFormat.PDF else format
                val file = when (entity.type) {
                    DocType.WORD -> {
                        val model = repository.loadWordDocument(entity)
                        repository.createShareableExportFile(entity.title, effectiveFormat, wordModel = model)
                    }
                    DocType.EXCEL -> {
                        val wb = repository.loadExcelWorkbook(entity)
                        repository.createShareableExportFile(entity.title, effectiveFormat, excelModel = wb)
                    }
                    DocType.PDF -> {
                        val bytes = repository.loadPdfBytes(entity)
                        repository.createShareableExportFile(entity.title, ExportFormat.PDF, pdfBytes = bytes)
                    }
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = effectiveFormat.mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(sendIntent, "Chia sẻ / Gửi tệp cục bộ"))
            }.onFailure { err ->
                _events.emit("Không thể chia sẻ tệp: ${err.localizedMessage ?: "Lỗi xuất tệp"}")
            }
        }
    }

    fun exportWordDocumentToUri(entity: DocumentEntity, format: ExportFormat, uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val model = repository.loadWordDocument(entity)
                val paper = securitySettings.value.defaultPaperSize
                repository.exportWordToUri(model, format, uri, PrintOptions(paperSize = paper)).getOrThrow()
            }.onSuccess {
                _events.emit("Đã xuất tệp ${format.label} thành công")
            }.onFailure {
                _events.emit("Lỗi xuất tệp: ${it.localizedMessage ?: "Không thể ghi tệp"}")
            }
        }
    }

    fun exportExcelDocumentToUri(
        entity: DocumentEntity,
        format: ExportFormat,
        uri: Uri,
        fitToOnePage: Boolean = false
    ) {
        viewModelScope.launch {
            runCatching {
                val wb = repository.loadExcelWorkbook(entity)
                val paper = securitySettings.value.defaultPaperSize
                repository.exportExcelToUri(
                    wb,
                    format,
                    uri,
                    PrintOptions(paperSize = paper, landscape = true, fitToOnePage = fitToOnePage)
                ).getOrThrow()
            }.onSuccess {
                _events.emit("Đã xuất tệp ${format.label} thành công")
            }.onFailure {
                _events.emit("Lỗi xuất tệp: ${it.localizedMessage ?: "Không thể ghi tệp"}")
            }
        }
    }

    fun exportPdfDocumentToUri(entity: DocumentEntity, uri: Uri) {
        viewModelScope.launch {
            repository.exportPdfCopyToUri(entity, uri)
                .onSuccess { _events.emit("Đã lưu tệp PDF thành công") }
                .onFailure { _events.emit("Lỗi lưu PDF: ${it.localizedMessage}") }
        }
    }

    fun saveScannedPdf(
        title: String,
        pdfBytes: ByteArray,
        pageCount: Int,
        destinationUri: Uri? = null,
        onSaved: (DocumentEntity) -> Unit
    ) {
        viewModelScope.launch {
            runCatching {
                repository.saveScannedPdf(title, pdfBytes, pageCount, destinationUri)
            }.onSuccess { entity ->
                _events.emit("Đã lưu PDF \"${entity.title}\" ($pageCount trang)")
                onSaved(entity)
            }.onFailure { err ->
                _events.emit("Không thể lưu PDF quét: ${err.localizedMessage ?: "Lỗi lưu trữ"}")
            }
        }
    }

    suspend fun loadExcelSheetNames(entity: DocumentEntity): List<String> = withContext(Dispatchers.IO) {
        if (entity.type != DocType.EXCEL) return@withContext emptyList()
        runCatching {
            repository.loadExcelWorkbook(entity).sheets.map { it.name }
        }.getOrDefault(emptyList())
    }

    suspend fun buildPrintPreviewPdf(
        context: Context,
        entity: DocumentEntity,
        options: PrintOptions
    ): ByteArray = withContext(Dispatchers.IO) {
        when (entity.type) {
            DocType.WORD -> {
                val model = repository.loadWordDocument(entity)
                PdfExporter.exportWordToPdfBytesWithRange(context, model, options)
            }
            DocType.EXCEL -> {
                val wb = repository.loadExcelWorkbook(entity)
                PdfExporter.exportExcelToPdfBytes(wb, options)
            }
            DocType.PDF -> {
                val pdfBytes = repository.loadPdfBytes(entity)
                PdfExporter.applyPdfPrintLayout(context, pdfBytes, options)
            }
        }
    }

    fun printDocumentWithSystem(
        context: Context,
        entity: DocumentEntity,
        options: PrintOptions? = null,
        fitToOnePage: Boolean = false
    ) {
        viewModelScope.launch {
            runCatching {
                val paper = securitySettings.value.defaultPaperSize
                when (entity.type) {
                    DocType.WORD -> {
                        val model = repository.loadWordDocument(entity)
                        val resolved = options ?: PrintOptions(paperSize = paper, landscape = false)
                        OfficePrintAdapter.startSystemPrint(
                            context,
                            entity.title,
                            landscape = resolved.landscape,
                            paperSize = resolved.paperSize
                        ) {
                            PdfExporter.exportWordToPdfBytesWithRange(context, model, resolved)
                        }
                    }
                    DocType.EXCEL -> {
                        val wb = repository.loadExcelWorkbook(entity)
                        val resolved = options ?: PrintOptions(
                            paperSize = paper,
                            landscape = true,
                            fitToOnePage = fitToOnePage
                        )
                        OfficePrintAdapter.startSystemPrint(
                            context,
                            entity.title,
                            landscape = resolved.landscape,
                            paperSize = resolved.paperSize
                        ) {
                            PdfExporter.exportExcelToPdfBytes(wb, resolved)
                        }
                    }
                    DocType.PDF -> {
                        val pdfBytes = repository.loadPdfBytes(entity)
                        val resolved = options ?: PrintOptions(paperSize = paper, landscape = false)
                        OfficePrintAdapter.startSystemPrint(
                            context,
                            entity.title,
                            landscape = resolved.landscape,
                            paperSize = resolved.paperSize
                        ) {
                            PdfExporter.applyPdfPrintLayout(context, pdfBytes, resolved)
                        }
                    }
                }
            }.onFailure { err ->
                _events.emit("Không thể chuẩn bị lệnh in: ${err.localizedMessage ?: "Lỗi đọc tệp"}")
            }
        }
    }

    fun printDocumentToPrinter(
        entity: DocumentEntity,
        printer: PrinterEntity,
        copies: Int = 1,
        options: PrintOptions? = null,
        fitToOnePage: Boolean = false
    ) {
        viewModelScope.launch {
            _isPrinterBusy.value = true
            _printerTestStatus.value = "Đang chuẩn bị bản in PDF và truyền tới ${printer.name}..."
            runCatching {
                val appContext = getApplication<Application>()
                val paper = securitySettings.value.defaultPaperSize
                val effectiveCopies = options?.copies ?: copies
                val pdfBytes = withContext(Dispatchers.IO) {
                    when (entity.type) {
                        DocType.WORD -> {
                            val model = repository.loadWordDocument(entity)
                            val resolved = options ?: PrintOptions(paperSize = paper, landscape = false, copies = effectiveCopies)
                            PdfExporter.exportWordToPdfBytesWithRange(appContext, model, resolved)
                        }
                        DocType.EXCEL -> {
                            val wb = repository.loadExcelWorkbook(entity)
                            val resolved = options ?: PrintOptions(
                                paperSize = paper,
                                landscape = true,
                                copies = effectiveCopies,
                                fitToOnePage = fitToOnePage
                            )
                            PdfExporter.exportExcelToPdfBytes(wb, resolved)
                        }
                        DocType.PDF -> {
                            val raw = repository.loadPdfBytes(entity)
                            val resolved = options ?: PrintOptions(paperSize = paper, landscape = false, copies = effectiveCopies)
                            PdfExporter.applyPdfPrintLayout(appContext, raw, resolved)
                        }
                    }
                }
                lanPrinterManager.sendDirectPrintJob(
                    host = printer.host,
                    port = printer.port,
                    protocol = printer.protocol,
                    jobName = entity.title,
                    copies = effectiveCopies,
                    pdfBytes = pdfBytes
                )
            }.onSuccess { (ok, msg) ->
                _isPrinterBusy.value = false
                _printerTestStatus.value = msg
                _events.emit(msg)
                if (ok) {
                    repository.savePrinter(printer.copy(lastUsedAt = System.currentTimeMillis()))
                }
            }.onFailure { err ->
                val msg = "Lỗi chuẩn bị bản in: ${err.localizedMessage ?: "Không thể đọc tài liệu"}"
                _isPrinterBusy.value = false
                _printerTestStatus.value = msg
                _events.emit(msg)
            }
        }
    }

    fun startLanScan() {
        lanPrinterManager.startLanDiscovery()
    }

    fun stopLanScan() {
        lanPrinterManager.stopLanDiscovery()
    }

    fun startWifiDirectScan() {
        lanPrinterManager.startWifiDirectDiscovery()
    }

    fun connectWifiDirectPeer(peer: WifiDirectPeer) {
        lanPrinterManager.connectWifiDirectPeer(peer)
    }

    fun addOrSavePrinter(name: String, host: String, port: Int, protocol: PrinterProtocol) {
        viewModelScope.launch {
            val cleanHost = host.trim()
            if (cleanHost.isEmpty()) {
                _events.emit("Vui lòng nhập địa chỉ IP máy in")
                return@launch
            }
            val entity = PrinterEntity(
                id = UUID.randomUUID().toString(),
                name = name.trim().ifEmpty { "Máy in ($cleanHost)" },
                host = cleanHost,
                port = port,
                protocol = protocol,
                isDefault = savedPrinters.value.isEmpty()
            )
            repository.savePrinter(entity)
            _events.emit("Đã lưu máy in \"${entity.name}\"")
        }
    }

    fun saveDiscoveredPrinter(printer: DiscoveredPrinter) {
        viewModelScope.launch {
            val entity = PrinterEntity(
                id = printer.id,
                name = printer.name,
                host = printer.host,
                port = printer.port,
                protocol = printer.protocol,
                isDefault = savedPrinters.value.isEmpty()
            )
            repository.savePrinter(entity)
            _events.emit("Đã lưu máy in \"${printer.name}\"")
        }
    }

    fun testPrinterConnection(host: String, port: Int, protocol: PrinterProtocol) {
        viewModelScope.launch {
            _isPrinterBusy.value = true
            _printerTestStatus.value = "Đang kiểm tra kết nối $host:$port..."
            val (_, msg) = lanPrinterManager.testConnection(host.trim(), port, protocol)
            _isPrinterBusy.value = false
            _printerTestStatus.value = msg
        }
    }

    fun setDefaultPrinter(id: String) {
        viewModelScope.launch {
            repository.setDefaultPrinter(id)
        }
    }

    fun deletePrinter(id: String) {
        viewModelScope.launch {
            repository.deletePrinter(id)
        }
    }

    fun clearExportCache() {
        viewModelScope.launch {
            val (count, freedBytes) = withContext(Dispatchers.IO) { repository.clearTemporaryCache() }
            if (count == 0) {
                _events.emit("Bộ nhớ đệm đang sạch")
            } else {
                val freedLabel = when {
                    freedBytes >= 1024L * 1024L -> String.format(java.util.Locale.getDefault(), "%.1f MB", freedBytes / (1024f * 1024f))
                    freedBytes >= 1024L -> "${freedBytes / 1024L} KB"
                    else -> "$freedBytes B"
                }
                _events.emit("Đã dọn dẹp $count tệp tạm (giải phóng $freedLabel)")
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        lanPrinterManager.release()
    }
}
