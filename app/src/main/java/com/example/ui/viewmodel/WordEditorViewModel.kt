package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiTaskState
import com.example.ai.GeminiAiService
import com.example.ai.GeminiDocumentTask
import com.example.ai.TargetLanguage
import com.example.ai.TranslationService
import com.example.data.local.DocumentEntity
import com.example.data.local.OfficeDatabase
import com.example.data.local.PrinterEntity
import com.example.data.repository.OfficeRepository
import com.example.data.repository.SaveDocumentResult
import com.example.domain.model.ExportFormat
import com.example.domain.model.ParagraphStyleType
import com.example.domain.model.PrintOptions
import com.example.domain.model.TextAlignType
import com.example.domain.model.WordBlock
import com.example.domain.model.WordDocumentModel
import com.example.domain.model.WordParagraph
import com.example.domain.model.WordTable
import com.example.engine.DocxEngine
import com.example.engine.PdfExporter
import com.example.printing.LanPrinterManager
import com.example.printing.OfficePrintAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WordEditorUiState(
    val isLoading: Boolean = true,
    val entity: DocumentEntity? = null,
    val document: WordDocumentModel = WordDocumentModel("Tài liệu", emptyList()),
    val selectedBlockId: String? = null,
    val isEditMode: Boolean = true,
    val hasUnsavedChanges: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val aiState: AiTaskState = AiTaskState.Idle,
    val targetLanguage: TargetLanguage = TargetLanguage.VIETNAMESE,
    val searchQuery: String = "",
    val wordCount: Int = 0,
    val charCount: Int = 0
)

class WordEditorViewModel(application: Application) : AndroidViewModel(application) {
    private val db = OfficeDatabase.getInstance(application)
    private val repository = OfficeRepository(application, db.documentDao(), db.printerDao())
    private val lanPrinterManager = LanPrinterManager(application)

    private val _uiState = MutableStateFlow(WordEditorUiState())
    val uiState: StateFlow<WordEditorUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<String>()
    val events = _events.asSharedFlow()

    private val _requestSaveLocation = MutableSharedFlow<Pair<String, Boolean>>()
    val requestSaveLocation = _requestSaveLocation.asSharedFlow()

    private val undoStack = ArrayDeque<WordDocumentModel>()
    private val redoStack = ArrayDeque<WordDocumentModel>()
    private var aiJob: Job? = null

    fun loadDocument(docId: String, startInEditMode: Boolean? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching {
                val entity = repository.getDocumentById(docId)
                if (entity == null) {
                    _uiState.update { it.copy(isLoading = false, errorMessage = "Không tìm thấy tài liệu") }
                    return@launch
                }
                val model = repository.loadWordDocument(entity)
                undoStack.clear()
                redoStack.clear()
                val openInPcView = when {
                    entity.isReadOnly -> true
                    startInEditMode != null -> !startInEditMode
                    else -> entity.externalUri != null
                }
                val (wc, cc) = computeFastStats(model)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        entity = entity,
                        document = model,
                        selectedBlockId = model.blocks.firstOrNull()?.id,
                        isEditMode = !openInPcView,
                        hasUnsavedChanges = false,
                        canUndo = false,
                        canRedo = false,
                        wordCount = wc,
                        charCount = cc
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Không thể mở tài liệu: ${err.localizedMessage ?: "Lỗi đọc tệp"}"
                    )
                }
            }
        }
    }

    fun toggleEditMode() {
        val entity = _uiState.value.entity ?: return
        if (entity.isReadOnly) {
            viewModelScope.launch { _events.emit("Tệp đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        _uiState.update { it.copy(isEditMode = !it.isEditMode) }
    }

    fun selectBlock(blockId: String) {
        _uiState.update { it.copy(selectedBlockId = blockId) }
    }

    private fun pushSnapshot(newDoc: WordDocumentModel) {
        val current = _uiState.value.document
        if (undoStack.size >= 30) undoStack.removeFirst()
        undoStack.addLast(current)
        redoStack.clear()
        val (wc, cc) = computeFastStats(newDoc)
        _uiState.update {
            it.copy(
                document = newDoc,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = false,
                wordCount = wc,
                charCount = cc
            )
        }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_uiState.value.document)
        val (wc, cc) = computeFastStats(prev)
        _uiState.update {
            it.copy(
                document = prev,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                wordCount = wc,
                charCount = cc
            )
        }
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_uiState.value.document)
        val (wc, cc) = computeFastStats(next)
        _uiState.update {
            it.copy(
                document = next,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                wordCount = wc,
                charCount = cc
            )
        }
    }

    fun updateParagraphText(blockId: String, newText: String) {
        if (!_uiState.value.isEditMode) return
        val blocks = _uiState.value.document.blocks.map { block ->
            if (block is WordBlock.Paragraph && block.id == blockId) {
                val p = block.paragraph
                val updatedRuns = if (p.runs.size == 1) {
                    listOf(p.runs[0].copy(text = newText))
                } else {
                    emptyList()
                }
                block.copy(paragraph = p.copy(text = newText, runs = updatedRuns))
            } else {
                block
            }
        }
        val newDoc = _uiState.value.document.copy(blocks = blocks)
        val (wc, cc) = computeFastStats(newDoc)
        // Keep typing responsive without spamming undo per char unless structure changes
        _uiState.update {
            it.copy(
                document = newDoc,
                hasUnsavedChanges = true,
                wordCount = wc,
                charCount = cc
            )
        }
    }

    fun toggleSelectedBold() {
        updateSelectedParagraph { p ->
            val next = !p.isBold
            p.copy(isBold = next, runs = p.runs.map { it.copy(isBold = next) })
        }
    }

    fun toggleSelectedItalic() {
        updateSelectedParagraph { p ->
            val next = !p.isItalic
            p.copy(isItalic = next, runs = p.runs.map { it.copy(isItalic = next) })
        }
    }

    fun toggleSelectedUnderline() {
        updateSelectedParagraph { p ->
            val next = !p.isUnderline
            p.copy(isUnderline = next, runs = p.runs.map { it.copy(isUnderline = next) })
        }
    }

    fun setSelectedStyle(style: ParagraphStyleType) {
        updateSelectedParagraph { p ->
            val headingBold = style == ParagraphStyleType.HEADING_1 || style == ParagraphStyleType.HEADING_2
            p.copy(
                style = style,
                fontSizeSp = style.defaultFontSizeSp,
                isBold = headingBold,
                runs = p.runs.map {
                    it.copy(
                        fontSizePt = style.defaultFontSizeSp.toFloat(),
                        isBold = headingBold
                    )
                }
            )
        }
    }

    fun setSelectedAlign(align: TextAlignType) {
        updateSelectedParagraph { p -> p.copy(align = align) }
    }

    fun adjustSelectedFontSize(delta: Int) {
        updateSelectedParagraph { p ->
            val nextSize = (p.fontSizeSp + delta).coerceIn(11, 32)
            p.copy(
                fontSizeSp = nextSize,
                runs = p.runs.map { it.copy(fontSizePt = nextSize.toFloat()) }
            )
        }
    }

    private fun updateSelectedParagraph(transform: (WordParagraph) -> WordParagraph) {
        if (!_uiState.value.isEditMode) return
        val targetId = _uiState.value.selectedBlockId ?: return
        var changed = false
        val newBlocks = _uiState.value.document.blocks.map { block ->
            if (block is WordBlock.Paragraph && block.id == targetId) {
                changed = true
                block.copy(paragraph = transform(block.paragraph))
            } else {
                block
            }
        }
        if (changed) {
            pushSnapshot(_uiState.value.document.copy(blocks = newBlocks))
        }
    }

    fun addParagraphAfterSelected(style: ParagraphStyleType = ParagraphStyleType.NORMAL) {
        if (!_uiState.value.isEditMode) return
        val currentBlocks = _uiState.value.document.blocks.toMutableList()
        val idx = currentBlocks.indexOfFirst { it.id == _uiState.value.selectedBlockId }
        val newPara = WordBlock.Paragraph(
            WordParagraph(
                text = "",
                style = style,
                fontSizeSp = style.defaultFontSizeSp,
                isBold = style == ParagraphStyleType.HEADING_1 || style == ParagraphStyleType.HEADING_2
            )
        )
        if (idx >= 0) currentBlocks.add(idx + 1, newPara) else currentBlocks.add(newPara)
        pushSnapshot(_uiState.value.document.copy(blocks = currentBlocks))
        _uiState.update { it.copy(selectedBlockId = newPara.id) }
    }

    fun addTableAfterSelected() {
        if (!_uiState.value.isEditMode) return
        val currentBlocks = _uiState.value.document.blocks.toMutableList()
        val idx = currentBlocks.indexOfFirst { it.id == _uiState.value.selectedBlockId }
        val newTable = WordBlock.Table(
            WordTable(
                rows = listOf(
                    listOf("Cột 1", "Cột 2", "Cột 3"),
                    listOf("", "", "")
                )
            )
        )
        if (idx >= 0) currentBlocks.add(idx + 1, newTable) else currentBlocks.add(newTable)
        pushSnapshot(_uiState.value.document.copy(blocks = currentBlocks))
        _uiState.update { it.copy(selectedBlockId = newTable.id) }
    }

    fun updateTableCell(tableId: String, rowIdx: Int, colIdx: Int, newValue: String) {
        if (!_uiState.value.isEditMode || _uiState.value.entity?.isReadOnly == true) return
        val newBlocks = _uiState.value.document.blocks.map { block ->
            if (block is WordBlock.Table && block.id == tableId) {
                val updatedRows = block.table.rows.mapIndexed { r, row ->
                    if (r == rowIdx) {
                        row.mapIndexed { c, cell -> if (c == colIdx) newValue else cell }
                    } else row
                }
                val updatedRichRows = if (block.table.richRows.isNotEmpty()) {
                    block.table.richRows.mapIndexed { r, row ->
                        if (r == rowIdx) {
                            row.mapIndexed { c, cell ->
                                if (c == colIdx) {
                                    val firstPara = cell.effectiveParagraphs().firstOrNull()
                                    val preservedRuns = if (firstPara?.runs?.size == 1) {
                                        listOf(firstPara.runs[0].copy(text = newValue))
                                    } else emptyList()
                                    val updatedPara = (firstPara ?: WordParagraph()).copy(text = newValue, runs = preservedRuns)
                                    cell.copy(text = newValue, paragraphs = listOf(updatedPara))
                                } else cell
                            }
                        } else row
                    }
                } else emptyList()
                block.copy(table = block.table.copy(rows = updatedRows, richRows = updatedRichRows))
            } else block
        }
        val newDoc = _uiState.value.document.copy(blocks = newBlocks)
        val (wc, cc) = computeFastStats(newDoc)
        _uiState.update {
            it.copy(
                document = newDoc,
                hasUnsavedChanges = true,
                wordCount = wc,
                charCount = cc
            )
        }
    }

    fun addTableRow(tableId: String) {
        if (!_uiState.value.isEditMode || _uiState.value.entity?.isReadOnly == true) return
        val newBlocks = _uiState.value.document.blocks.map { block ->
            if (block is WordBlock.Table && block.id == tableId) {
                val cols = block.table.richRows.maxOfOrNull { r -> r.sumOf { it.colSpan.coerceAtLeast(1) } }
                    ?: block.table.columnWidthsPct.size.takeIf { it > 0 }
                    ?: block.table.rows.maxOfOrNull { it.size }
                    ?: 3
                val newRich = if (block.table.richRows.isNotEmpty()) {
                    block.table.richRows + listOf(List(cols) { com.example.domain.model.WordTableCell() })
                } else emptyList()
                block.copy(
                    table = block.table.copy(
                        rows = block.table.rows + listOf(List(cols) { "" }),
                        richRows = newRich
                    )
                )
            } else block
        }
        pushSnapshot(_uiState.value.document.copy(blocks = newBlocks))
    }

    fun deleteBlock(blockId: String) {
        if (!_uiState.value.isEditMode) return
        val currentBlocks = _uiState.value.document.blocks
        if (currentBlocks.size <= 1) return
        val updated = currentBlocks.filterNot { it.id == blockId }
        pushSnapshot(_uiState.value.document.copy(blocks = updated))
        _uiState.update { it.copy(selectedBlockId = updated.firstOrNull()?.id) }
    }

    fun saveDocument(exitAfterSave: Boolean = false, onSaved: () -> Unit = {}) {
        val entity = _uiState.value.entity ?: return
        if (entity.isReadOnly) {
            viewModelScope.launch { _events.emit("Tệp đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            runCatching {
                repository.saveWordDocument(entity, _uiState.value.document)
            }.onSuccess { result ->
                when (result) {
                    is SaveDocumentResult.Saved -> {
                        _uiState.update {
                            it.copy(
                                isSaving = false,
                                entity = result.entity,
                                hasUnsavedChanges = false
                            )
                        }
                        _events.emit("Đã lưu tệp ${result.entity.fileName}")
                        onSaved()
                    }
                    is SaveDocumentResult.NeedsLocationPicker -> {
                        _uiState.update { it.copy(isSaving = false) }
                        _events.emit(result.message)
                        val suggested = if (entity.fileName.endsWith(".docx", ignoreCase = true)) {
                            entity.fileName
                        } else {
                            "${_uiState.value.document.title}.docx"
                        }
                        _requestSaveLocation.emit(suggested to exitAfterSave)
                    }
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isSaving = false) }
                _events.emit("Lỗi lưu tệp: ${err.localizedMessage ?: "Không thể ghi tệp"}")
            }
        }
    }

    fun requestSaveAs(exitAfterSave: Boolean = false) {
        val entity = _uiState.value.entity ?: return
        if (entity.isReadOnly) {
            viewModelScope.launch { _events.emit("Tệp đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        val suggested = if (entity.fileName.endsWith(".docx", ignoreCase = true)) {
            entity.fileName
        } else {
            "${_uiState.value.document.title}.docx"
        }
        viewModelScope.launch {
            _requestSaveLocation.emit(suggested to exitAfterSave)
        }
    }

    fun saveToUri(uri: Uri, onSaved: () -> Unit = {}) {
        val entity = _uiState.value.entity ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            runCatching {
                repository.saveWordDocumentToUri(entity, _uiState.value.document, uri)
            }.onSuccess { updatedEntity ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        entity = updatedEntity,
                        document = it.document.copy(title = updatedEntity.title),
                        hasUnsavedChanges = false
                    )
                }
                _events.emit("Đã lưu trực tiếp: ${updatedEntity.fileName}")
                onSaved()
            }.onFailure { err ->
                _uiState.update { it.copy(isSaving = false) }
                _events.emit("Không thể lưu tệp: ${err.localizedMessage ?: "Lỗi ghi tệp"}")
            }
        }
    }

    fun exportToUri(uri: Uri, format: ExportFormat) {
        viewModelScope.launch {
            val res = repository.exportWordToUri(_uiState.value.document, format, uri)
            res.onSuccess {
                _events.emit("Đã xuất tệp ${format.label} thành công")
            }.onFailure { err ->
                _events.emit("Lỗi xuất tệp: ${err.localizedMessage}")
            }
        }
    }

    fun shareOffline(context: Context, format: ExportFormat) {
        viewModelScope.launch {
            runCatching {
                val doc = _uiState.value.document
                val file = repository.createShareableExportFile(doc.title, format, wordModel = doc)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = format.mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(sendIntent, "Chia sẻ tài liệu"))
            }.onFailure { err ->
                _events.emit("Không thể chia sẻ tệp: ${err.localizedMessage ?: "Lỗi xuất tệp"}")
            }
        }
    }

    fun printWithSystem(context: Context, options: PrintOptions = PrintOptions()) {
        val doc = _uiState.value.document
        OfficePrintAdapter.startSystemPrint(
            context,
            doc.title,
            landscape = options.landscape,
            paperSize = options.paperSize
        ) {
            PdfExporter.exportWordToPdfBytesWithRange(context, doc, options)
        }
    }

    fun printToLanPrinter(printer: PrinterEntity, options: PrintOptions = PrintOptions()) {
        viewModelScope.launch {
            runCatching {
                val doc = _uiState.value.document
                val appContext = getApplication<Application>()
                val pdfBytes = withContext(Dispatchers.IO) {
                    PdfExporter.exportWordToPdfBytesWithRange(appContext, doc, options)
                }
                val (_, msg) = lanPrinterManager.sendDirectPrintJob(
                    host = printer.host,
                    port = printer.port,
                    protocol = printer.protocol,
                    jobName = doc.title,
                    copies = options.copies,
                    pdfBytes = pdfBytes
                )
                msg
            }.onSuccess { msg ->
                _events.emit(msg)
            }.onFailure { err ->
                _events.emit("Lỗi in trực tiếp: ${err.localizedMessage ?: "Không thể chuẩn bị bản in"}")
            }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setTargetLanguage(lang: TargetLanguage) {
        _uiState.update { it.copy(targetLanguage = lang) }
    }

    fun resetAiState() {
        aiJob?.cancel()
        _uiState.update { it.copy(aiState = AiTaskState.Idle) }
    }

    fun translateText(text: String, target: TargetLanguage? = null) {
        if (text.isBlank()) return
        aiJob?.cancel()
        val resolvedTarget = target ?: TranslationService.suggestedTargetFor(text)
        _uiState.update { it.copy(targetLanguage = resolvedTarget, aiState = AiTaskState.Loading) }
        aiJob = viewModelScope.launch {
            TranslationService.translateTextStream(text, resolvedTarget).collect { state ->
                _uiState.update { it.copy(aiState = state) }
            }
        }
    }

    fun translateWholeDocument(target: TargetLanguage? = null) {
        val fullText = DocxEngine.exportToPlainText(_uiState.value.document).trim()
        if (fullText.isBlank()) {
            _uiState.update { it.copy(aiState = AiTaskState.Error("Tài liệu chưa có nội dung để dịch.")) }
            return
        }
        translateText(fullText.take(20_000), target)
    }

    fun runGeminiOnText(
        text: String,
        task: GeminiDocumentTask,
        target: TargetLanguage? = null
    ) {
        if (text.isBlank()) {
            _uiState.update { it.copy(aiState = AiTaskState.Error("Không có nội dung để Gemini AI xử lý.")) }
            return
        }
        aiJob?.cancel()
        val resolvedTarget = target ?: TranslationService.suggestedTargetFor(text)
        _uiState.update { it.copy(targetLanguage = resolvedTarget, aiState = AiTaskState.Loading) }
        aiJob = viewModelScope.launch {
            GeminiAiService.runDocumentTaskStream(task, text, resolvedTarget).collect { state ->
                _uiState.update { it.copy(aiState = state) }
            }
        }
    }

    fun runGeminiOnWholeDocument(
        task: GeminiDocumentTask,
        target: TargetLanguage? = null
    ) {
        val fullText = DocxEngine.exportToPlainText(_uiState.value.document).trim()
        if (fullText.isBlank()) {
            _uiState.update { it.copy(aiState = AiTaskState.Error("Tài liệu chưa có nội dung để xử lý.")) }
            return
        }
        runGeminiOnText(fullText.take(24_000), task, target)
    }

    private fun computeFastStats(doc: WordDocumentModel): Pair<Int, Int> {
        var words = 0
        var chars = 0
        for (block in doc.blocks) {
            when (block) {
                is WordBlock.Paragraph -> {
                    val t = block.paragraph.text
                    chars += t.length
                    words += countWordsZeroAlloc(t)
                }
                is WordBlock.Table -> {
                    val (tw, tc) = countTableStats(block.table)
                    words += tw
                    chars += tc
                }
                is WordBlock.Image -> Unit
            }
        }
        return words to chars
    }

    private fun countTableStats(table: WordTable): Pair<Int, Int> {
        var words = 0
        var chars = 0
        if (table.richRows.isNotEmpty()) {
            for (row in table.richRows) {
                for (cell in row) {
                    if (!cell.isMergedContinuation) {
                        for (p in cell.effectiveParagraphs()) {
                            chars += p.text.length
                            words += countWordsZeroAlloc(p.text)
                        }
                        for (nt in cell.nestedTables) {
                            val (nw, nc) = countTableStats(nt)
                            words += nw
                            chars += nc
                        }
                    }
                }
            }
        } else {
            for (row in table.rows) {
                for (cell in row) {
                    chars += cell.length
                    words += countWordsZeroAlloc(cell)
                }
            }
        }
        return words to chars
    }

    private fun countWordsZeroAlloc(s: String): Int {
        var count = 0
        var inWord = false
        for (i in s.indices) {
            val isWs = s[i].isWhitespace()
            if (!isWs && !inWord) {
                count++
                inWord = true
            } else if (isWs) {
                inWord = false
            }
        }
        return count
    }

    fun insertTranslatedParagraphs(translatedText: String) {
        val entity = _uiState.value.entity ?: return
        if (entity.isReadOnly) {
            viewModelScope.launch { _events.emit("Tệp đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        val lines = translatedText.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return
        val newBlocks = lines.map { line ->
            WordBlock.Paragraph(WordParagraph(text = line.trim()))
        }
        val currentBlocks = _uiState.value.document.blocks.toMutableList()
        val idx = currentBlocks.indexOfFirst { it.id == _uiState.value.selectedBlockId }
        if (idx >= 0) {
            currentBlocks.addAll(idx + 1, newBlocks)
        } else {
            currentBlocks.addAll(newBlocks)
        }
        pushSnapshot(_uiState.value.document.copy(blocks = currentBlocks))
        _uiState.update { it.copy(isEditMode = true, selectedBlockId = newBlocks.first().id) }
        viewModelScope.launch { _events.emit("Đã chèn bản dịch vào tài liệu") }
    }

    override fun onCleared() {
        super.onCleared()
        aiJob?.cancel()
        lanPrinterManager.release()
    }
}
