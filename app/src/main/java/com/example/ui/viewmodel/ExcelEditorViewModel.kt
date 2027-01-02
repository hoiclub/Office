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
import com.example.data.repository.OfficeRepository
import com.example.data.repository.SaveDocumentResult
import com.example.domain.model.CellFormatType
import com.example.domain.model.CellSelectionRange
import com.example.domain.model.ExcelCell
import com.example.domain.model.ExcelSheet
import com.example.domain.model.ExcelWorkbookModel
import com.example.domain.model.ExportFormat
import com.example.domain.model.MergedCellRange
import com.example.domain.model.PrintOptions
import com.example.domain.model.TextAlignType
import com.example.engine.FormulaEvaluator
import com.example.engine.PdfExporter
import com.example.printing.LanPrinterManager
import com.example.printing.OfficePrintAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ExcelEditorUiState(
    val isLoading: Boolean = true,
    val entity: DocumentEntity? = null,
    val workbook: ExcelWorkbookModel = ExcelWorkbookModel("Bảng tính", listOf(ExcelSheet("Trang tính 1"))),
    val activeSheetIndex: Int = 0,
    val selectedRow: Int = 0,
    val selectedCol: Int = 0,
    val selectionEndRow: Int = 0,
    val selectionEndCol: Int = 0,
    val isRangeSelectMode: Boolean = false,
    val formulaBarInput: String = "",
    val isEditMode: Boolean = true,
    val hasUnsavedChanges: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
) {
    val activeSheet: ExcelSheet
        get() = workbook.sheets.getOrElse(activeSheetIndex) { workbook.sheets.first() }

    val selectedCell: ExcelCell
        get() = activeSheet.getCell(selectedRow, selectedCol)

    val selectionRange: CellSelectionRange
        get() = CellSelectionRange(selectedRow, selectedCol, selectionEndRow, selectionEndCol).normalized()

    val isMultiCellSelected: Boolean
        get() = selectionRange.cellCount > 1

    val canMergeSelection: Boolean
        get() {
            val sel = selectionRange
            if (sel.cellCount <= 1) return false
            val exactSameMerge = activeSheet.mergedRanges.any {
                it.startRow == sel.startRow && it.startCol == sel.startCol &&
                    it.endRow == sel.endRow && it.endCol == sel.endCol
            }
            return !exactSameMerge
        }

    val canUnmergeSelection: Boolean
        get() {
            val sel = selectionRange
            return activeSheet.mergedRanges.any { it.intersects(sel) }
        }

    val selectedAddressLabel: String
        get() {
            val sel = selectionRange
            val start = FormulaEvaluator.formatAddress(sel.startRow, sel.startCol)
            return if (sel.isSingleCell) start else "$start:${FormulaEvaluator.formatAddress(sel.endRow, sel.endCol)}"
        }
}

class ExcelEditorViewModel(application: Application) : AndroidViewModel(application) {
    private val db = OfficeDatabase.getInstance(application)
    private val repository = OfficeRepository(application, db.documentDao(), db.printerDao())
    private val lanPrinterManager = LanPrinterManager(application)

    private val _uiState = MutableStateFlow(ExcelEditorUiState())
    val uiState: StateFlow<ExcelEditorUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<String>()
    val events = _events.asSharedFlow()

    private val _requestSaveLocation = MutableSharedFlow<Pair<String, Boolean>>()
    val requestSaveLocation = _requestSaveLocation.asSharedFlow()

    private val undoStack = ArrayDeque<ExcelWorkbookModel>()
    private val redoStack = ArrayDeque<ExcelWorkbookModel>()

    fun loadWorkbook(docId: String, startInEditMode: Boolean? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching {
                val entity = repository.getDocumentById(docId)
                if (entity == null) {
                    _uiState.update { it.copy(isLoading = false, errorMessage = "Không tìm thấy bảng tính") }
                    return@launch
                }
                val wb = repository.loadExcelWorkbook(entity)
                undoStack.clear()
                redoStack.clear()
                val firstCellRaw = wb.sheets.firstOrNull()?.getCell(0, 0)?.rawInput.orEmpty()
                val openInPcView = when {
                    entity.isReadOnly -> true
                    startInEditMode != null -> !startInEditMode
                    else -> entity.externalUri != null
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        entity = entity,
                        workbook = wb,
                        activeSheetIndex = 0,
                        selectedRow = 0,
                        selectedCol = 0,
                        selectionEndRow = 0,
                        selectionEndCol = 0,
                        isRangeSelectMode = false,
                        formulaBarInput = firstCellRaw,
                        isEditMode = !openInPcView,
                        hasUnsavedChanges = false,
                        canUndo = false,
                        canRedo = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Không thể mở bảng tính: ${err.localizedMessage ?: "Lỗi đọc tệp"}"
                    )
                }
            }
        }
    }

    fun selectCell(row: Int, col: Int) {
        val state = _uiState.value
        val maxR = (state.activeSheet.rowCount - 1).coerceAtLeast(0)
        val maxC = (state.activeSheet.colCount - 1).coerceAtLeast(0)
        val clampedR = row.coerceIn(0, maxR)
        val clampedC = col.coerceIn(0, maxC)

        val merged = state.activeSheet.findMergedRangeAt(clampedR, clampedC)
        if (state.isRangeSelectMode) {
            val endR = if (merged != null) {
                if (clampedR >= state.selectedRow) merged.endRow else merged.startRow
            } else clampedR
            val endC = if (merged != null) {
                if (clampedC >= state.selectedCol) merged.endCol else merged.startCol
            } else clampedC
            _uiState.update {
                it.copy(
                    selectionEndRow = endR,
                    selectionEndCol = endC,
                    isRangeSelectMode = false
                )
            }
            return
        }
        val targetR = merged?.startRow ?: clampedR
        val targetC = merged?.startCol ?: clampedC
        val endR = merged?.endRow ?: clampedR
        val endC = merged?.endCol ?: clampedC
        val cell = state.activeSheet.getCell(targetR, targetC)
        _uiState.update {
            it.copy(
                selectedRow = targetR,
                selectedCol = targetC,
                selectionEndRow = endR,
                selectionEndCol = endC,
                formulaBarInput = cell.rawInput
            )
        }
    }

    fun setSelectionRange(startRow: Int, startCol: Int, endRow: Int, endCol: Int) {
        val sheet = _uiState.value.activeSheet
        val maxR = (sheet.rowCount - 1).coerceAtLeast(0)
        val maxC = (sheet.colCount - 1).coerceAtLeast(0)
        val sr = startRow.coerceIn(0, maxR)
        val sc = startCol.coerceIn(0, maxC)
        val er = endRow.coerceIn(0, maxR)
        val ec = endCol.coerceIn(0, maxC)
        val anchorCell = sheet.getCell(minOf(sr, er), minOf(sc, ec))
        _uiState.update {
            it.copy(
                selectedRow = sr,
                selectedCol = sc,
                selectionEndRow = er,
                selectionEndCol = ec,
                isRangeSelectMode = false,
                formulaBarInput = anchorCell.rawInput
            )
        }
    }

    fun toggleRangeSelectMode() {
        _uiState.update { it.copy(isRangeSelectMode = !it.isRangeSelectMode) }
    }

    fun cancelRangeSelectMode() {
        _uiState.update { it.copy(isRangeSelectMode = false) }
    }

    fun selectEntireColumn(col: Int) {
        val sheet = _uiState.value.activeSheet
        val clampedC = col.coerceIn(0, (sheet.colCount - 1).coerceAtLeast(0))
        val cell = sheet.getCell(0, clampedC)
        _uiState.update {
            it.copy(
                selectedRow = 0,
                selectedCol = clampedC,
                selectionEndRow = (sheet.rowCount - 1).coerceAtLeast(0),
                selectionEndCol = clampedC,
                isRangeSelectMode = false,
                formulaBarInput = cell.rawInput
            )
        }
    }

    fun selectEntireRow(row: Int) {
        val sheet = _uiState.value.activeSheet
        val clampedR = row.coerceIn(0, (sheet.rowCount - 1).coerceAtLeast(0))
        val cell = sheet.getCell(clampedR, 0)
        _uiState.update {
            it.copy(
                selectedRow = clampedR,
                selectedCol = 0,
                selectionEndRow = clampedR,
                selectionEndCol = (sheet.colCount - 1).coerceAtLeast(0),
                isRangeSelectMode = false,
                formulaBarInput = cell.rawInput
            )
        }
    }

    fun onFormulaInputChanged(value: String) {
        if (!_uiState.value.isEditMode) return
        _uiState.update { it.copy(formulaBarInput = value) }
    }

    fun commitFormulaBarInput() {
        if (!_uiState.value.isEditMode) return
        val state = _uiState.value
        val r = state.selectedRow
        val c = state.selectedCol
        val raw = state.formulaBarInput
        val existing = state.activeSheet.getCell(r, c)
        if (existing.rawInput == raw) return

        updateActiveSheet { sheet ->
            val updatedMap = sheet.cells.toMutableMap()
            if (raw.isEmpty() && !existing.isBold && existing.formatType == CellFormatType.GENERAL &&
                existing.backgroundColorHex == null && !existing.borders.hasAnyBorder
            ) {
                updatedMap.remove(r to c)
            } else {
                val autoAlign = if (existing.rawInput.isEmpty() && (raw.toDoubleOrNull() != null || raw.startsWith("="))) {
                    TextAlignType.RIGHT
                } else {
                    existing.align
                }
                updatedMap[r to c] = existing.copy(rawInput = raw, align = autoAlign)
            }
            FormulaEvaluator.evaluateSheet(sheet.copy(cells = updatedMap))
        }
    }

    fun insertQuickFormula(template: String) {
        if (!_uiState.value.isEditMode) return
        val row = _uiState.value.selectedRow
        val col = _uiState.value.selectedCol
        val colLetter = FormulaEvaluator.colIndexToName(col)
        val endRow = row.coerceAtLeast(1)
        val suggestion = when (template) {
            "SUM" -> "=SUM(${colLetter}1:${colLetter}$endRow)"
            "AVERAGE" -> "=AVERAGE(${colLetter}1:${colLetter}$endRow)"
            "MIN" -> "=MIN(${colLetter}1:${colLetter}$endRow)"
            "MAX" -> "=MAX(${colLetter}1:${colLetter}$endRow)"
            "COUNT" -> "=COUNT(${colLetter}1:${colLetter}$endRow)"
            "TODAY" -> "=TODAY()"
            "NOW" -> "=NOW()"
            else -> "=$template()"
        }
        _uiState.update { it.copy(formulaBarInput = suggestion) }
        commitFormulaBarInput()
    }

    fun toggleSelectedBold() {
        if (!_uiState.value.isEditMode) return
        val state = _uiState.value
        val sel = state.selectionRange
        val newBold = !state.activeSheet.getCell(sel.startRow, sel.startCol).isBold
        updateActiveSheet { sheet ->
            val updated = sheet.cells.toMutableMap()
            for (r in sel.startRow..sel.endRow) {
                for (c in sel.startCol..sel.endCol) {
                    val cell = sheet.getCell(r, c)
                    updated[r to c] = cell.copy(isBold = newBold)
                }
            }
            FormulaEvaluator.evaluateSheet(sheet.copy(cells = updated))
        }
    }

    fun toggleSelectedWrapText() {
        if (!_uiState.value.isEditMode) return
        val state = _uiState.value
        val sel = state.selectionRange
        val newWrap = !state.activeSheet.getCell(sel.startRow, sel.startCol).wrapText
        updateActiveSheet { sheet ->
            val updated = sheet.cells.toMutableMap()
            for (r in sel.startRow..sel.endRow) {
                for (c in sel.startCol..sel.endCol) {
                    val cell = sheet.getCell(r, c)
                    updated[r to c] = cell.copy(wrapText = newWrap)
                }
            }
            FormulaEvaluator.evaluateSheet(sheet.copy(cells = updated))
        }
    }

    fun cycleSelectedAlign() {
        if (!_uiState.value.isEditMode) return
        val state = _uiState.value
        val sel = state.selectionRange
        val existing = state.activeSheet.getCell(sel.startRow, sel.startCol)
        val nextAlign = when (existing.align) {
            TextAlignType.LEFT -> TextAlignType.CENTER
            TextAlignType.CENTER -> TextAlignType.RIGHT
            else -> TextAlignType.LEFT
        }
        updateActiveSheet { sheet ->
            val updated = sheet.cells.toMutableMap()
            for (r in sel.startRow..sel.endRow) {
                for (c in sel.startCol..sel.endCol) {
                    val cell = sheet.getCell(r, c)
                    updated[r to c] = cell.copy(align = nextAlign)
                }
            }
            FormulaEvaluator.evaluateSheet(sheet.copy(cells = updated))
        }
    }

    fun cycleSelectedFormat() {
        if (!_uiState.value.isEditMode) return
        val current = _uiState.value.selectedCell.formatType
        val entries = CellFormatType.entries
        val nextFmt = entries[(entries.indexOf(current) + 1) % entries.size]
        applyFormatToSelection(nextFmt)
    }

    fun applyFormatToSelection(formatType: CellFormatType) {
        if (_uiState.value.entity?.isReadOnly == true) {
            viewModelScope.launch { _events.emit("Bảng tính đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        val sel = _uiState.value.selectionRange
        updateActiveSheet { sheet ->
            val updated = sheet.cells.toMutableMap()
            for (r in sel.startRow..sel.endRow) {
                for (c in sel.startCol..sel.endCol) {
                    val cell = sheet.getCell(r, c)
                    val shouldAlignRight = formatType != CellFormatType.GENERAL &&
                        cell.align == TextAlignType.LEFT &&
                        (cell.rawInput.toDoubleOrNull() != null || FormulaEvaluator.parseDateOrTimeToExcelSerial(cell.rawInput) != null)
                    updated[r to c] = cell.copy(
                        formatType = formatType,
                        numberFormatCode = formatType.xlsxFormatCode,
                        align = if (shouldAlignRight) TextAlignType.RIGHT else cell.align
                    )
                }
            }
            FormulaEvaluator.evaluateSheet(sheet.copy(cells = updated))
        }
    }

    fun applyFormatToColumn(col: Int, formatType: CellFormatType) {
        if (_uiState.value.entity?.isReadOnly == true) {
            viewModelScope.launch { _events.emit("Bảng tính đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        updateActiveSheet { sheet ->
            val updated = sheet.cells.toMutableMap()
            for (r in 0 until sheet.rowCount) {
                val existing = sheet.cells[r to col]
                if (existing != null) {
                    updated[r to col] = existing.copy(
                        formatType = formatType,
                        numberFormatCode = formatType.xlsxFormatCode
                    )
                }
            }
            FormulaEvaluator.evaluateSheet(sheet.copy(cells = updated))
        }
        viewModelScope.launch { _events.emit("Đã định dạng cột ${FormulaEvaluator.colIndexToName(col)}: ${formatType.label}") }
    }

    fun applyFormatToRow(row: Int, formatType: CellFormatType) {
        if (_uiState.value.entity?.isReadOnly == true) {
            viewModelScope.launch { _events.emit("Bảng tính đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        updateActiveSheet { sheet ->
            val updated = sheet.cells.toMutableMap()
            for (c in 0 until sheet.colCount) {
                val existing = sheet.cells[row to c]
                if (existing != null) {
                    updated[row to c] = existing.copy(
                        formatType = formatType,
                        numberFormatCode = formatType.xlsxFormatCode
                    )
                }
            }
            FormulaEvaluator.evaluateSheet(sheet.copy(cells = updated))
        }
        viewModelScope.launch { _events.emit("Đã định dạng hàng ${row + 1}: ${formatType.label}") }
    }

    fun mergeSelectedRange() {
        if (_uiState.value.entity?.isReadOnly == true) {
            viewModelScope.launch { _events.emit("Bảng tính đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        val sel = _uiState.value.selectionRange
        if (sel.cellCount <= 1) return

        updateActiveSheet { sheet ->
            // Pick first non-empty content in selection to keep at top-left
            var anchorText = ""
            var styleSource = sheet.getCell(sel.startRow, sel.startCol)
            loop@ for (r in sel.startRow..sel.endRow) {
                for (c in sel.startCol..sel.endCol) {
                    val cell = sheet.getCell(r, c)
                    if (cell.rawInput.isNotEmpty()) {
                        anchorText = cell.rawInput
                        styleSource = cell
                        break@loop
                    }
                }
            }

            val newCells = sheet.cells.toMutableMap()
            for (r in sel.startRow..sel.endRow) {
                for (c in sel.startCol..sel.endCol) {
                    if (r == sel.startRow && c == sel.startCol) {
                        newCells[r to c] = styleSource.copy(
                            row = r,
                            col = c,
                            rawInput = anchorText
                        )
                    } else {
                        val existing = sheet.cells[r to c]
                        if (existing != null && (existing.backgroundColorHex != null || existing.borders.hasAnyBorder)) {
                            newCells[r to c] = existing.copy(rawInput = "", evaluatedValue = "")
                        } else {
                            newCells.remove(r to c)
                        }
                    }
                }
            }

            val remainingMerges = sheet.mergedRanges.filterNot { it.intersects(sel) }
            val merged = MergedCellRange(sel.startRow, sel.startCol, sel.endRow, sel.endCol)
            FormulaEvaluator.evaluateSheet(
                sheet.copy(
                    cells = newCells,
                    mergedRanges = remainingMerges + merged
                )
            )
        }
        val mergedAnchorRaw = _uiState.value.activeSheet.getCell(sel.startRow, sel.startCol).rawInput
        _uiState.update {
            it.copy(
                selectedRow = sel.startRow,
                selectedCol = sel.startCol,
                selectionEndRow = sel.endRow,
                selectionEndCol = sel.endCol,
                formulaBarInput = mergedAnchorRaw,
                isEditMode = true
            )
        }
        viewModelScope.launch { _events.emit("Đã gộp vùng ${ _uiState.value.selectedAddressLabel }") }
    }

    fun unmergeSelectedRange() {
        if (_uiState.value.entity?.isReadOnly == true) {
            viewModelScope.launch { _events.emit("Bảng tính đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        val sel = _uiState.value.selectionRange
        val intersecting = _uiState.value.activeSheet.mergedRanges.filter { it.intersects(sel) }
        if (intersecting.isEmpty()) return

        updateActiveSheet { sheet ->
            sheet.copy(mergedRanges = sheet.mergedRanges.filterNot { it.intersects(sel) })
        }
        val first = intersecting.first()
        _uiState.update {
            it.copy(
                selectedRow = first.startRow,
                selectedCol = first.startCol,
                selectionEndRow = first.endRow,
                selectionEndCol = first.endCol
            )
        }
        viewModelScope.launch { _events.emit("Đã bỏ gộp ô") }
    }

    fun clearSelectedCell() {
        if (!_uiState.value.isEditMode) return
        val sel = _uiState.value.selectionRange
        updateActiveSheet { sheet ->
            val updated = sheet.cells.toMutableMap()
            for (r in sel.startRow..sel.endRow) {
                for (c in sel.startCol..sel.endCol) {
                    val existing = sheet.getCell(r, c)
                    if (existing.backgroundColorHex != null || existing.borders.hasAnyBorder) {
                        updated[r to c] = existing.copy(rawInput = "", evaluatedValue = "")
                    } else {
                        updated.remove(r to c)
                    }
                }
            }
            FormulaEvaluator.evaluateSheet(sheet.copy(cells = updated))
        }
        _uiState.update { it.copy(formulaBarInput = "") }
    }

    fun getSelectionCopyText(): String {
        val state = _uiState.value
        val sheet = state.activeSheet
        val sel = state.selectionRange
        if (sel.isSingleCell) {
            return state.selectedCell.evaluatedValue.ifEmpty { state.selectedCell.rawInput }
        }
        return buildString {
            for (r in sel.startRow..sel.endRow) {
                val rowVals = (sel.startCol..sel.endCol).map { c ->
                    sheet.getCell(r, c).let { it.evaluatedValue.ifEmpty { it.rawInput } }
                }
                append(rowVals.joinToString("\t"))
                if (r < sel.endRow) append('\n')
            }
        }
    }

    fun addRows(count: Int = 5) {
        if (!_uiState.value.isEditMode) return
        updateActiveSheet { sheet ->
            sheet.copy(rowCount = sheet.rowCount + count)
        }
    }

    fun addColumns(count: Int = 2) {
        if (!_uiState.value.isEditMode) return
        updateActiveSheet { sheet ->
            sheet.copy(colCount = sheet.colCount + count)
        }
    }

    fun pasteTextToSelectedCell(text: String) {
        if (_uiState.value.entity?.isReadOnly == true) {
            viewModelScope.launch { _events.emit("Bảng tính đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        if (!_uiState.value.isEditMode) {
            _uiState.update { it.copy(isEditMode = true) }
        }
        _uiState.update { it.copy(formulaBarInput = text) }
        commitFormulaBarInput()
    }

    fun setColumnWidth(col: Int, widthDp: Int, pushUndoSnapshot: Boolean = true) {
        if (_uiState.value.entity?.isReadOnly == true) {
            viewModelScope.launch { _events.emit("Bảng tính đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        val clamped = widthDp.coerceIn(44, 340)
        val transform: (ExcelSheet) -> ExcelSheet = { sheet ->
            val widths = sheet.columnWidthsDp.toMutableMap()
            widths[col] = clamped
            sheet.copy(columnWidthsDp = widths)
        }
        if (pushUndoSnapshot) {
            updateActiveSheet(transform)
        } else {
            val state = _uiState.value
            val idx = state.activeSheetIndex
            val newSheets = state.workbook.sheets.mapIndexed { i, s -> if (i == idx) transform(s) else s }
            _uiState.update { it.copy(workbook = state.workbook.copy(sheets = newSheets), hasUnsavedChanges = true) }
        }
    }

    fun resetColumnWidth(col: Int) {
        if (_uiState.value.entity?.isReadOnly == true) return
        updateActiveSheet { sheet ->
            val widths = sheet.columnWidthsDp.toMutableMap()
            widths.remove(col)
            sheet.copy(columnWidthsDp = widths)
        }
    }

    fun autoFitColumnWidth(col: Int) {
        if (_uiState.value.entity?.isReadOnly == true) return
        val sheet = _uiState.value.activeSheet
        var maxChars = 4f
        for (r in 0 until sheet.rowCount) {
            val cell = sheet.getCell(r, col)
            val txt = cell.evaluatedValue.ifEmpty { cell.rawInput }
            if (txt.isNotEmpty()) {
                val weight = (cell.fontSizePt / 11f) * (if (cell.isBold) 1.12f else 1.0f)
                val firstLineLen = txt.lines().maxOfOrNull { it.length } ?: txt.length
                maxChars = maxOf(maxChars, firstLineLen * weight)
            }
        }
        val targetDp = (maxChars * 8.2f + 22f).toInt().coerceIn(58, 320)
        setColumnWidth(col, targetDp)
    }

    fun setRowHeight(row: Int, heightDp: Float, pushUndoSnapshot: Boolean = true) {
        if (_uiState.value.entity?.isReadOnly == true) {
            viewModelScope.launch { _events.emit("Bảng tính đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        val clamped = heightDp.coerceIn(24f, 220f)
        val transform: (ExcelSheet) -> ExcelSheet = { sheet ->
            val heights = sheet.rowHeightsDp.toMutableMap()
            heights[row] = clamped
            sheet.copy(rowHeightsDp = heights)
        }
        if (pushUndoSnapshot) {
            updateActiveSheet(transform)
        } else {
            val state = _uiState.value
            val idx = state.activeSheetIndex
            val newSheets = state.workbook.sheets.mapIndexed { i, s -> if (i == idx) transform(s) else s }
            _uiState.update { it.copy(workbook = state.workbook.copy(sheets = newSheets), hasUnsavedChanges = true) }
        }
    }

    fun resetRowHeight(row: Int) {
        if (_uiState.value.entity?.isReadOnly == true) return
        updateActiveSheet { sheet ->
            val heights = sheet.rowHeightsDp.toMutableMap()
            heights.remove(row)
            sheet.copy(rowHeightsDp = heights)
        }
    }

    fun autoFitRowHeight(row: Int) {
        if (_uiState.value.entity?.isReadOnly == true) return
        val sheet = _uiState.value.activeSheet
        var maxHeight = sheet.defaultRowHeightDp
        for (c in 0 until sheet.colCount) {
            val cell = sheet.getCell(row, c)
            val txt = cell.evaluatedValue.ifEmpty { cell.rawInput }
            if (txt.isNotEmpty()) {
                val colW = sheet.getColumnWidthDp(c)
                val charsPerLine = ((colW - 12f) / (cell.fontSizePt * 0.6f)).coerceAtLeast(4f)
                val explicitLines = txt.lines()
                val totalLines = explicitLines.sumOf { line ->
                    if (cell.wrapText) kotlin.math.ceil(line.length.coerceAtLeast(1) / charsPerLine.toDouble()).toInt() else 1
                }.coerceAtLeast(1)
                val h = totalLines * (cell.fontSizePt * 1.45f) + 12f
                maxHeight = maxOf(maxHeight, h)
            }
        }
        setRowHeight(row, maxHeight.coerceIn(26f, 220f))
    }

    fun insertRowAt(rowIndex: Int) {
        if (_uiState.value.entity?.isReadOnly == true) return
        updateActiveSheet { sheet ->
            val newCells = mutableMapOf<Pair<Int, Int>, ExcelCell>()
            sheet.cells.forEach { (pos, cell) ->
                val newR = if (pos.first >= rowIndex) pos.first + 1 else pos.first
                newCells[newR to pos.second] = cell.copy(row = newR)
            }
            val newHeights = mutableMapOf<Int, Float>()
            sheet.rowHeightsDp.forEach { (r, h) ->
                newHeights[if (r >= rowIndex) r + 1 else r] = h
            }
            val newMerges = sheet.mergedRanges.map { m ->
                com.example.domain.model.MergedCellRange(
                    startRow = if (m.startRow >= rowIndex) m.startRow + 1 else m.startRow,
                    startCol = m.startCol,
                    endRow = if (m.endRow >= rowIndex) m.endRow + 1 else m.endRow,
                    endCol = m.endCol
                )
            }
            val newImages = sheet.images.map { img ->
                img.copy(
                    fromRow = if (img.fromRow >= rowIndex) img.fromRow + 1 else img.fromRow,
                    toRow = img.toRow?.let { if (it >= rowIndex) it + 1 else it }
                )
            }
            FormulaEvaluator.evaluateSheet(
                sheet.copy(
                    rowCount = sheet.rowCount + 1,
                    cells = newCells,
                    rowHeightsDp = newHeights,
                    mergedRanges = newMerges,
                    images = newImages
                )
            )
        }
        _uiState.update {
            it.copy(
                selectedRow = rowIndex,
                selectionEndRow = rowIndex,
                selectionEndCol = it.selectedCol
            )
        }
    }

    fun deleteRowAt(rowIndex: Int) {
        if (_uiState.value.entity?.isReadOnly == true) return
        if (_uiState.value.activeSheet.rowCount <= 1) return
        updateActiveSheet { sheet ->
            val newCells = mutableMapOf<Pair<Int, Int>, ExcelCell>()
            sheet.cells.forEach { (pos, cell) ->
                when {
                    pos.first < rowIndex -> newCells[pos] = cell
                    pos.first > rowIndex -> newCells[(pos.first - 1) to pos.second] = cell.copy(row = pos.first - 1)
                }
            }
            sheet.mergedRanges.forEach { m ->
                if (m.startRow == rowIndex && m.endRow > rowIndex) {
                    val anchor = sheet.cells[m.startRow to m.startCol]
                    if (anchor != null && (m.startRow to m.startCol) !in newCells) {
                        newCells[m.startRow to m.startCol] = anchor.copy(row = m.startRow)
                    }
                }
            }
            val newHeights = mutableMapOf<Int, Float>()
            sheet.rowHeightsDp.forEach { (r, h) ->
                when {
                    r < rowIndex -> newHeights[r] = h
                    r > rowIndex -> newHeights[r - 1] = h
                }
            }
            val newMerges = sheet.mergedRanges.mapNotNull { m ->
                when {
                    m.endRow < rowIndex -> m
                    m.startRow > rowIndex -> m.copy(startRow = m.startRow - 1, endRow = m.endRow - 1)
                    m.startRow == rowIndex && m.endRow == rowIndex -> null
                    else -> m.copy(endRow = (m.endRow - 1).coerceAtLeast(m.startRow))
                }
            }
            val newImages = sheet.images.map { img ->
                img.copy(
                    fromRow = if (img.fromRow > rowIndex) img.fromRow - 1 else img.fromRow,
                    toRow = img.toRow?.let { if (it > rowIndex) it - 1 else it }
                )
            }
            FormulaEvaluator.evaluateSheet(
                sheet.copy(
                    rowCount = (sheet.rowCount - 1).coerceAtLeast(1),
                    cells = newCells,
                    rowHeightsDp = newHeights,
                    mergedRanges = newMerges,
                    images = newImages
                )
            )
        }
        val clampedRow = rowIndex.coerceAtMost((_uiState.value.activeSheet.rowCount - 1).coerceAtLeast(0))
        selectCell(clampedRow, _uiState.value.selectedCol)
    }

    fun insertColumnAt(colIndex: Int) {
        if (_uiState.value.entity?.isReadOnly == true) return
        updateActiveSheet { sheet ->
            val newCells = mutableMapOf<Pair<Int, Int>, ExcelCell>()
            sheet.cells.forEach { (pos, cell) ->
                val newC = if (pos.second >= colIndex) pos.second + 1 else pos.second
                newCells[pos.first to newC] = cell.copy(col = newC)
            }
            val newWidths = mutableMapOf<Int, Int>()
            sheet.columnWidthsDp.forEach { (c, w) ->
                newWidths[if (c >= colIndex) c + 1 else c] = w
            }
            val newMerges = sheet.mergedRanges.map { m ->
                com.example.domain.model.MergedCellRange(
                    startRow = m.startRow,
                    startCol = if (m.startCol >= colIndex) m.startCol + 1 else m.startCol,
                    endRow = m.endRow,
                    endCol = if (m.endCol >= colIndex) m.endCol + 1 else m.endCol
                )
            }
            val newImages = sheet.images.map { img ->
                img.copy(
                    fromCol = if (img.fromCol >= colIndex) img.fromCol + 1 else img.fromCol,
                    toCol = img.toCol?.let { if (it >= colIndex) it + 1 else it }
                )
            }
            FormulaEvaluator.evaluateSheet(
                sheet.copy(
                    colCount = sheet.colCount + 1,
                    cells = newCells,
                    columnWidthsDp = newWidths,
                    mergedRanges = newMerges,
                    images = newImages
                )
            )
        }
        _uiState.update {
            it.copy(
                selectedCol = colIndex,
                selectionEndRow = it.selectedRow,
                selectionEndCol = colIndex
            )
        }
    }

    fun deleteColumnAt(colIndex: Int) {
        if (_uiState.value.entity?.isReadOnly == true) return
        if (_uiState.value.activeSheet.colCount <= 1) return
        updateActiveSheet { sheet ->
            val newCells = mutableMapOf<Pair<Int, Int>, ExcelCell>()
            sheet.cells.forEach { (pos, cell) ->
                when {
                    pos.second < colIndex -> newCells[pos] = cell
                    pos.second > colIndex -> newCells[pos.first to (pos.second - 1)] = cell.copy(col = pos.second - 1)
                }
            }
            sheet.mergedRanges.forEach { m ->
                if (m.startCol == colIndex && m.endCol > colIndex) {
                    val anchor = sheet.cells[m.startRow to m.startCol]
                    if (anchor != null && (m.startRow to m.startCol) !in newCells) {
                        newCells[m.startRow to m.startCol] = anchor.copy(col = m.startCol)
                    }
                }
            }
            val newWidths = mutableMapOf<Int, Int>()
            sheet.columnWidthsDp.forEach { (c, w) ->
                when {
                    c < colIndex -> newWidths[c] = w
                    c > colIndex -> newWidths[c - 1] = w
                }
            }
            val newMerges = sheet.mergedRanges.mapNotNull { m ->
                when {
                    m.endCol < colIndex -> m
                    m.startCol > colIndex -> m.copy(startCol = m.startCol - 1, endCol = m.endCol - 1)
                    m.startCol == colIndex && m.endCol == colIndex -> null
                    else -> m.copy(endCol = (m.endCol - 1).coerceAtLeast(m.startCol))
                }
            }
            val newImages = sheet.images.map { img ->
                img.copy(
                    fromCol = if (img.fromCol > colIndex) img.fromCol - 1 else img.fromCol,
                    toCol = img.toCol?.let { if (it > colIndex) it - 1 else it }
                )
            }
            FormulaEvaluator.evaluateSheet(
                sheet.copy(
                    colCount = (sheet.colCount - 1).coerceAtLeast(1),
                    cells = newCells,
                    columnWidthsDp = newWidths,
                    mergedRanges = newMerges,
                    images = newImages
                )
            )
        }
        val clampedCol = colIndex.coerceAtMost((_uiState.value.activeSheet.colCount - 1).coerceAtLeast(0))
        selectCell(_uiState.value.selectedRow, clampedCol)
    }

    fun selectSheet(index: Int) {
        val sheets = _uiState.value.workbook.sheets
        if (index !in sheets.indices) return
        val cell = sheets[index].getCell(0, 0)
        _uiState.update {
            it.copy(
                activeSheetIndex = index,
                selectedRow = 0,
                selectedCol = 0,
                selectionEndRow = 0,
                selectionEndCol = 0,
                isRangeSelectMode = false,
                formulaBarInput = cell.rawInput
            )
        }
    }

    fun addSheet() {
        if (!_uiState.value.isEditMode) return
        val wb = _uiState.value.workbook
        val newName = "Trang tính ${wb.sheets.size + 1}"
        val newWb = wb.copy(sheets = wb.sheets + ExcelSheet(name = newName))
        pushSnapshot(newWb)
        selectSheet(newWb.sheets.lastIndex)
    }

    fun toggleEditMode() {
        val entity = _uiState.value.entity ?: return
        if (entity.isReadOnly) {
            viewModelScope.launch { _events.emit("Bảng tính đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        _uiState.update { it.copy(isEditMode = !it.isEditMode) }
    }

    private fun updateActiveSheet(transform: (ExcelSheet) -> ExcelSheet) {
        val state = _uiState.value
        val idx = state.activeSheetIndex
        val newSheets = state.workbook.sheets.mapIndexed { i, s ->
            if (i == idx) transform(s) else s
        }
        val evaluatedWb = FormulaEvaluator.evaluateWorkbook(state.workbook.copy(sheets = newSheets))
        pushSnapshot(evaluatedWb)
    }

    private fun pushSnapshot(newWb: ExcelWorkbookModel) {
        val current = _uiState.value.workbook
        if (undoStack.size >= 30) undoStack.removeFirst()
        undoStack.addLast(current)
        redoStack.clear()
        _uiState.update {
            it.copy(
                workbook = newWb,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = false
            )
        }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_uiState.value.workbook)
        val idx = _uiState.value.activeSheetIndex.coerceAtMost(prev.sheets.lastIndex)
        val cellRaw = prev.sheets[idx].getCell(_uiState.value.selectedRow, _uiState.value.selectedCol).rawInput
        _uiState.update {
            it.copy(
                workbook = prev,
                activeSheetIndex = idx,
                formulaBarInput = cellRaw,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_uiState.value.workbook)
        val idx = _uiState.value.activeSheetIndex.coerceAtMost(next.sheets.lastIndex)
        val cellRaw = next.sheets[idx].getCell(_uiState.value.selectedRow, _uiState.value.selectedCol).rawInput
        _uiState.update {
            it.copy(
                workbook = next,
                activeSheetIndex = idx,
                formulaBarInput = cellRaw,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    fun saveWorkbook(exitAfterSave: Boolean = false, onSaved: () -> Unit = {}) {
        commitFormulaBarInput()
        val entity = _uiState.value.entity ?: return
        if (entity.isReadOnly) {
            viewModelScope.launch { _events.emit("Bảng tính đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            runCatching {
                repository.saveExcelWorkbook(entity, _uiState.value.workbook)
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
                        val suggested = if (entity.fileName.endsWith(".xlsx", ignoreCase = true)) {
                            entity.fileName
                        } else {
                            "${_uiState.value.workbook.title}.xlsx"
                        }
                        _requestSaveLocation.emit(suggested to exitAfterSave)
                    }
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isSaving = false) }
                _events.emit("Lỗi lưu bảng tính: ${err.localizedMessage ?: "Không thể ghi tệp"}")
            }
        }
    }

    fun requestSaveAs(exitAfterSave: Boolean = false) {
        commitFormulaBarInput()
        val entity = _uiState.value.entity ?: return
        if (entity.isReadOnly) {
            viewModelScope.launch { _events.emit("Bảng tính đang ở chế độ Chỉ đọc bảo vệ") }
            return
        }
        val suggested = if (entity.fileName.endsWith(".xlsx", ignoreCase = true)) {
            entity.fileName
        } else {
            "${_uiState.value.workbook.title}.xlsx"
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
                repository.saveExcelWorkbookToUri(entity, _uiState.value.workbook, uri)
            }.onSuccess { updated ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        entity = updated,
                        workbook = it.workbook.copy(title = updated.title),
                        hasUnsavedChanges = false
                    )
                }
                _events.emit("Đã lưu trực tiếp: ${updated.fileName}")
                onSaved()
            }.onFailure { err ->
                _uiState.update { it.copy(isSaving = false) }
                _events.emit("Không thể lưu bảng tính: ${err.localizedMessage ?: "Lỗi ghi tệp"}")
            }
        }
    }

    fun exportToUri(
        uri: Uri,
        format: ExportFormat,
        options: PrintOptions = PrintOptions(landscape = true)
    ) {
        commitFormulaBarInput()
        viewModelScope.launch {
            val res = repository.exportExcelToUri(_uiState.value.workbook, format, uri, options)
            res.onSuccess {
                _events.emit("Đã xuất tệp ${format.label} thành công")
            }.onFailure { err ->
                _events.emit("Lỗi xuất tệp: ${err.localizedMessage}")
            }
        }
    }

    fun shareOffline(context: Context, format: ExportFormat) {
        commitFormulaBarInput()
        viewModelScope.launch {
            runCatching {
                val wb = _uiState.value.workbook
                val file = repository.createShareableExportFile(wb.title, format, excelModel = wb)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = format.mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(sendIntent, "Chia sẻ bảng tính"))
            }.onFailure { err ->
                _events.emit("Không thể chia sẻ bảng tính: ${err.localizedMessage ?: "Lỗi xuất tệp"}")
            }
        }
    }

    fun printWithSystem(context: Context, options: PrintOptions = PrintOptions(landscape = true)) {
        commitFormulaBarInput()
        val wb = _uiState.value.workbook
        OfficePrintAdapter.startSystemPrint(
            context,
            wb.title,
            landscape = options.landscape,
            paperSize = options.paperSize
        ) {
            PdfExporter.exportExcelToPdfBytes(wb, options)
        }
    }

    fun printToLanPrinter(printer: PrinterEntity, options: PrintOptions = PrintOptions(landscape = true)) {
        commitFormulaBarInput()
        viewModelScope.launch {
            runCatching {
                val wb = _uiState.value.workbook
                val pdfBytes = withContext(Dispatchers.IO) {
                    PdfExporter.exportExcelToPdfBytes(wb, options)
                }
                val (_, msg) = lanPrinterManager.sendDirectPrintJob(
                    host = printer.host,
                    port = printer.port,
                    protocol = printer.protocol,
                    jobName = wb.title,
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

    override fun onCleared() {
        super.onCleared()
        lanPrinterManager.release()
    }
}
