package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.SpeechReader
import com.example.data.local.PrinterEntity
import com.example.domain.model.CellBorderSide
import com.example.domain.model.CellBorders
import com.example.domain.model.CellSelectionRange
import com.example.domain.model.CellVerticalAlign
import com.example.domain.model.DocType
import com.example.domain.model.ExcelCell
import com.example.domain.model.ExcelImage
import com.example.domain.model.ExcelSheet
import com.example.domain.model.ExportFormat
import com.example.domain.model.MergedCellRange
import com.example.domain.model.PaperSizeOption
import com.example.domain.model.PrintOptions
import com.example.domain.model.TextAlignType
import com.example.engine.FormulaEvaluator
import com.example.engine.PdfExporter
import com.example.ui.components.ExcelGridMath
import com.example.ui.components.ExportDocumentDialog
import com.example.ui.components.FloatingMenuAction
import com.example.ui.components.FloatingSelectionPopup
import com.example.ui.components.FocalZoomTransform
import com.example.ui.components.PrintPreviewDialog
import com.example.ui.components.SelectionHandleKind
import com.example.ui.components.ZoomMath
import com.example.ui.components.ZoomPercentReadout
import com.example.ui.components.mapPcFontFamily
import com.example.ui.components.parseHexColorOrNull
import com.example.ui.components.twoFingerPinchZoom
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.OfficeEmerald
import com.example.ui.viewmodel.ExcelEditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt
import com.example.ui.theme.OfficeIcons as Icons

private const val EXCEL_MIN_ZOOM = 0.30f
private const val EXCEL_MAX_ZOOM = 2.50f
private val SheetPaperWhite = Color(0xFFFFFFFF)
private val SheetInkDark = Color(0xFF111827)
private val SheetGridColor = Color(0xFFDCE3EC)
private val SheetHeaderBg = Color(0xFFF1F5F9)
private val SheetHeaderBorder = Color(0xFFCBD5E1)
private val DefaultBorderInk = Color(0xFF1E293B)
private val EmptyDefaultCell = ExcelCell(0, 0)

private enum class FormatTargetScope {
    SELECTION,
    COLUMN,
    ROW
}

private data class CellTextSpan(
    val cell: ExcelCell,
    val spanStartCol: Int,
    val spanEndCol: Int,
    val merged: MergedCellRange?
)

private data class ExcelImageLayout(
    val image: ExcelImage,
    val bitmap: ImageBitmap,
    val leftDp: Float,
    val topDp: Float,
    val widthDp: Float,
    val heightDp: Float
)

private fun cellPosKey(row: Int, col: Int): Long =
    (row.toLong() shl 32) or (col.toLong() and 0xFFFFFFFFL)

private fun buildMergedCellLookup(sheet: ExcelSheet): Map<Long, MergedCellRange> {
    if (sheet.mergedRanges.isEmpty()) return emptyMap()
    val map = HashMap<Long, MergedCellRange>(sheet.mergedRanges.size * 4)
    for (range in sheet.mergedRanges) {
        for (r in range.startRow..range.endRow) {
            for (c in range.startCol..range.endCol) {
                map[cellPosKey(r, c)] = range
            }
        }
    }
    return map
}

private fun buildColStartXFloat(sheet: ExcelSheet): FloatArray {
    val arr = FloatArray(sheet.colCount + 1)
    var acc = 0f
    for (c in 0 until sheet.colCount) {
        arr[c] = acc
        acc += sheet.getColumnWidthDp(c)
    }
    arr[sheet.colCount] = acc
    return arr
}

private fun computeAutoRowHeightsDp(
    sheet: ExcelSheet,
    mergedLookup: Map<Long, MergedCellRange>,
    colStartX: FloatArray,
    textMeasurer: TextMeasurer,
    density: Density
): FloatArray {
    val heights = FloatArray(sheet.rowCount) { r ->
        sheet.getRowHeightDp(r).coerceAtLeast(19f)
    }
    if (sheet.cells.isEmpty()) return heights

    sheet.cells.forEach { (pos, cell) ->
        val r = pos.first
        val c = pos.second
        if (r !in 0 until sheet.rowCount || c !in 0 until sheet.colCount) return@forEach
        val text = cell.evaluatedValue
        if (text.isEmpty()) return@forEach

        val merged = mergedLookup[cellPosKey(r, c)]
        if (merged != null && !merged.isTopLeft(r, c)) return@forEach

        val endCol = (merged?.endCol ?: c).coerceAtMost(sheet.colCount - 1)
        val isMultiRowMerge = merged != null && merged.endRow > merged.startRow
        val spanWidthDp = (colStartX[endCol + 1] - colStartX[c]).coerceAtLeast(24f)

        val style = TextStyle(
            fontFamily = mapPcFontFamily(cell.fontFamily),
            fontSize = cell.fontSizePt.sp,
            fontWeight = if (cell.isBold) FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (cell.isItalic) FontStyle.Italic else FontStyle.Normal,
            lineHeight = (cell.fontSizePt * 1.24f).sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false)
        )

        val singleLineH = cell.fontSizePt * 1.40f + 4f
        val requiredH = if (cell.wrapText || text.contains('\n')) {
            val maxWpx = with(density) { (spanWidthDp - 6f).coerceAtLeast(16f).dp.toPx() }.roundToInt().coerceAtLeast(16)
            val measured = textMeasurer.measure(
                text = AnnotatedString(text),
                style = style,
                constraints = Constraints(maxWidth = maxWpx)
            )
            with(density) { measured.size.height.toDp().value } + 6f
        } else {
            singleLineH
        }

        if (!isMultiRowMerge) {
            if (requiredH > heights[r]) heights[r] = requiredH.coerceAtMost(360f)
        } else {
            val mergeEndRow = merged.endRow.coerceAtMost(sheet.rowCount - 1)
            var currentSum = 0f
            for (mr in merged.startRow..mergeEndRow) currentSum += heights[mr]
            if (requiredH > currentSum) {
                heights[mergeEndRow] += (requiredH - currentSum).coerceAtMost(260f)
            }
        }
    }
    return heights
}

private fun computeRowOverflowSpans(
    rowIdx: Int,
    sheet: ExcelSheet,
    mergedLookup: Map<Long, MergedCellRange>
): List<CellTextSpan> {
    val spans = ArrayList<CellTextSpan>(sheet.colCount)
    fun isEmptyForOverflow(col: Int): Boolean {
        if (col !in 0 until sheet.colCount) return false
        if (mergedLookup[cellPosKey(rowIdx, col)] != null) return false
        val c = sheet.cells[rowIdx to col] ?: return true
        return c.evaluatedValue.isEmpty() && c.rawInput.isEmpty() && c.backgroundColorHex == null
    }

    var colIdx = 0
    while (colIdx < sheet.colCount) {
        val merged = mergedLookup[cellPosKey(rowIdx, colIdx)]
        if (merged != null && colIdx > merged.startCol) {
            colIdx++
            continue
        }
        val targetRow = merged?.startRow ?: rowIdx
        val targetCol = merged?.startCol ?: colIdx
        val cell = sheet.cells[targetRow to targetCol] ?: EmptyDefaultCell
        val baseEndCol = (merged?.endCol ?: colIdx).coerceAtMost(sheet.colCount - 1)
        val isMergedAnchorCol = merged == null || colIdx == merged.startCol

        if (isMergedAnchorCol && cell.evaluatedValue.isNotEmpty()) {
            var spanStart = colIdx
            var spanEnd = baseEndCol
            if (!cell.wrapText && merged == null) {
                when (cell.align) {
                    TextAlignType.LEFT, TextAlignType.JUSTIFY -> {
                        while (spanEnd + 1 < sheet.colCount && isEmptyForOverflow(spanEnd + 1)) {
                            spanEnd++
                        }
                    }
                    TextAlignType.RIGHT -> {
                        while (spanStart - 1 >= 0 && isEmptyForOverflow(spanStart - 1)) {
                            spanStart--
                        }
                    }
                    TextAlignType.CENTER -> {
                        while (spanStart - 1 >= 0 && isEmptyForOverflow(spanStart - 1)) {
                            spanStart--
                        }
                        while (spanEnd + 1 < sheet.colCount && isEmptyForOverflow(spanEnd + 1)) {
                            spanEnd++
                        }
                        // Balance center overflow around colIdx so centered text aligns around its center
                        val leftReach = colIdx - spanStart
                        val rightReach = spanEnd - colIdx
                        val symReach = minOf(leftReach, rightReach)
                        spanStart = colIdx - symReach
                        spanEnd = colIdx + symReach
                    }
                }
            }
            spans.add(CellTextSpan(cell = cell, spanStartCol = spanStart, spanEndCol = spanEnd, merged = merged))
        }
        colIdx = baseEndCol + 1
    }
    return spans
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ExcelEditorScreen(
    docId: String,
    savedPrinters: List<PrinterEntity>,
    defaultPaperSize: PaperSizeOption,
    onBack: () -> Unit,
    onOpenPrintCenter: () -> Unit,
    startInEditMode: Boolean? = null,
    viewModel: ExcelEditorViewModel = viewModel()
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val speechReader = remember(context) { SpeechReader(context) }

    DisposableEffect(Unit) {
        onDispose { speechReader.release() }
    }

    var showExportDialog by remember { mutableStateOf(false) }
    var showPrintDialog by remember { mutableStateOf(false) }
    var showUnsavedExitDialog by remember { mutableStateOf(false) }
    var pendingExportFormat by remember { mutableStateOf(ExportFormat.PDF) }
    var exportFitToOnePage by remember { mutableStateOf(false) }
    var overflowMenu by remember { mutableStateOf(false) }

    var showRowColAdjustDialog by remember { mutableStateOf(false) }
    var adjustInitialTab by remember { mutableIntStateOf(0) } // 0 = Column, 1 = Row
    var showFormatPickerDialog by remember { mutableStateOf(false) }
    var formatTargetScope by remember { mutableStateOf(FormatTargetScope.SELECTION) }
    var formatTargetIndex by remember { mutableIntStateOf(0) }

    var cellMenuVisible by remember { mutableStateOf(false) }
    var cellMenuAnchorRect by remember { mutableStateOf(Rect.Zero) }

    var pendingExitAfterSave by remember { mutableStateOf(false) }

    val saveLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        )
    ) { uri ->
        val exitAfter = pendingExitAfterSave
        pendingExitAfterSave = false
        if (uri != null) {
            viewModel.saveToUri(uri) {
                if (exitAfter) onBack()
            }
        }
    }

    val createExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri != null) {
            viewModel.exportToUri(
                uri,
                pendingExportFormat,
                PrintOptions(
                    paperSize = defaultPaperSize,
                    landscape = true,
                    fitToOnePage = exportFitToOnePage
                )
            )
        }
    }

    LaunchedEffect(docId, startInEditMode) {
        viewModel.loadWorkbook(docId, startInEditMode)
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.requestSaveLocation.collect { (suggestedName, exitAfter) ->
            pendingExitAfterSave = exitAfter
            saveLocationLauncher.launch(suggestedName)
        }
    }

    fun handleBack() {
        if (cellMenuVisible) {
            cellMenuVisible = false
            return
        }
        if (state.isRangeSelectMode) {
            viewModel.cancelRangeSelectMode()
            return
        }
        if (state.hasUnsavedChanges) {
            showUnsavedExitDialog = true
        } else {
            onBack()
        }
    }

    BackHandler { handleBack() }

    val horizontalScrollState = rememberScrollState()
    val gridListState = rememberLazyListState()
    var zoomScale by remember { mutableFloatStateOf(1.0f) }
    var focalZoom by remember { mutableStateOf(FocalZoomTransform.Identity) }
    var isPinching by remember { mutableStateOf(false) }
    var isSweepSelecting by remember { mutableStateOf(false) }
    var zoomAnimJob by remember { mutableStateOf<Job?>(null) }
    var viewportWidthPx by remember { mutableFloatStateOf(1080f) }
    var viewportHeightPx by remember { mutableFloatStateOf(1600f) }
    var cellViewportCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var settleZoomCallback by remember { mutableStateOf<((Float, Float, Float) -> Unit)?>(null) }

    fun animateZoomTo(targetRaw: Float) {
        val target = targetRaw.coerceIn(EXCEL_MIN_ZOOM, EXCEL_MAX_ZOOM)
        zoomAnimJob?.cancel()
        zoomAnimJob = scope.launch {
            isPinching = true
            val startScale = (zoomScale * focalZoom.previewScale).coerceIn(EXCEL_MIN_ZOOM, EXCEL_MAX_ZOOM)
            val anim = Animatable(startScale)
            val cx = (viewportWidthPx * 0.5f).coerceAtLeast(120f)
            val cy = (viewportHeightPx * 0.45f).coerceAtLeast(160f)
            val startTx = focalZoom.tx
            val startTy = focalZoom.ty
            val scaleRatioEnd = if (startScale > 0f) target / startScale else 1f
            val targetTx = cx + (startTx - cx) * scaleRatioEnd
            val targetTy = cy + (startTy - cy) * scaleRatioEnd
            try {
                anim.animateTo(
                    targetValue = target,
                    animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing)
                ) {
                    val t = if (kotlin.math.abs(target - startScale) > 1e-4f) {
                        ((value - startScale) / (target - startScale)).coerceIn(0f, 1f)
                    } else 1f
                    focalZoom = FocalZoomTransform(
                        previewScale = value / zoomScale,
                        tx = startTx + (targetTx - startTx) * t,
                        ty = startTy + (targetTy - startTy) * t
                    )
                }
                val settle = settleZoomCallback
                if (settle != null) {
                    settle(target, focalZoom.tx, focalZoom.ty)
                } else {
                    focalZoom = FocalZoomTransform.Identity
                    zoomScale = target
                }
            } finally {
                isPinching = false
            }
        }
    }

    val rowHeaderWidth = (36.dp * zoomScale).coerceAtLeast(24.dp)
    val colHeaderHeight = (28.dp * zoomScale).coerceAtLeast(20.dp)

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = { handleBack() },
                            modifier = Modifier.testTag("excel_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = state.workbook.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitle = buildString {
                                append(if (state.isEditMode) "Đang sửa" else "Xem chuẩn PC")
                                if (state.hasUnsavedChanges) append(" • Chưa lưu")
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.hasUnsavedChanges) OfficeEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        if (state.isEditMode) {
                            IconButton(
                                onClick = { viewModel.undo() },
                                enabled = state.canUndo,
                                modifier = Modifier.testTag("excel_undo_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Hoàn tác")
                            }
                            IconButton(
                                onClick = { viewModel.redo() },
                                enabled = state.canRedo,
                                modifier = Modifier.testTag("excel_redo_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Làm lại")
                            }
                        }
                        IconButton(
                            onClick = {
                                adjustInitialTab = 0
                                showRowColAdjustDialog = true
                            },
                            modifier = Modifier.testTag("excel_row_col_adjust_btn")
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = "Điều chỉnh & định dạng hàng cột")
                        }
                        IconButton(
                            onClick = { viewModel.toggleEditMode() },
                            modifier = Modifier.testTag("excel_mode_toggle_button")
                        ) {
                            Icon(
                                if (state.isEditMode) Icons.Rounded.Visibility else Icons.Rounded.Edit,
                                contentDescription = "Chế độ đọc hoặc sửa"
                            )
                        }
                        IconButton(
                            onClick = { viewModel.saveWorkbook() },
                            enabled = !state.isSaving,
                            modifier = Modifier.testTag("excel_save_button")
                        ) {
                            Icon(
                                Icons.Rounded.Save,
                                contentDescription = "Lưu bảng tính",
                                tint = if (state.hasUnsavedChanges) OfficeEmerald else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { overflowMenu = true },
                                modifier = Modifier.testTag("excel_more_button")
                            ) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "Thêm tùy chọn")
                            }
                            DropdownMenu(
                                expanded = overflowMenu,
                                onDismissRequest = { overflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Lưu sang vị trí khác...") },
                                    leadingIcon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                                    onClick = { overflowMenu = false; viewModel.requestSaveAs() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Định dạng tiền tệ / ngày giờ") },
                                    leadingIcon = { Icon(Icons.Rounded.AttachMoney, contentDescription = null) },
                                    onClick = {
                                        overflowMenu = false
                                        formatTargetScope = FormatTargetScope.SELECTION
                                        showFormatPickerDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Điều chỉnh & định dạng hàng/cột") },
                                    leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                                    onClick = {
                                        overflowMenu = false
                                        adjustInitialTab = 0
                                        showRowColAdjustDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("In trực tiếp") },
                                    leadingIcon = { Icon(Icons.Rounded.LocalPrintshop, contentDescription = null) },
                                    onClick = { overflowMenu = false; showPrintDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Xuất / Chia sẻ (.xlsx, .pdf, .csv)") },
                                    leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                    onClick = { overflowMenu = false; showExportDialog = true }
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!state.isLoading && state.errorMessage == null) {
                    ExcelBottomBar(
                        sheets = state.workbook.sheets.map { it.name },
                        activeSheetIndex = state.activeSheetIndex,
                        isEditMode = state.isEditMode,
                        isReadOnly = state.entity?.isReadOnly == true,
                        selectedCellBold = state.selectedCell.isBold,
                        selectedCellWrap = state.selectedCell.wrapText,
                        selectedCellAlign = state.selectedCell.align,
                        selectedFormatLabel = state.selectedCell.formatType.label,
                        isRangeSelectMode = state.isRangeSelectMode,
                        isMultiCellSelected = state.isMultiCellSelected,
                        canMerge = state.canMergeSelection,
                        canUnmerge = state.canUnmergeSelection,
                        selectedAddressLabel = state.selectedAddressLabel,
                        zoomPercentProvider = {
                            ((zoomScale * focalZoom.previewScale).coerceIn(EXCEL_MIN_ZOOM, EXCEL_MAX_ZOOM) * 100f).roundToInt()
                        },
                        onZoomOut = { animateZoomTo(zoomScale * focalZoom.previewScale - 0.15f) },
                        onZoomIn = { animateZoomTo(zoomScale * focalZoom.previewScale + 0.15f) },
                        onResetZoom = { animateZoomTo(1.0f) },
                        onSelectSheet = viewModel::selectSheet,
                        onAddSheet = viewModel::addSheet,
                        onToggleBold = viewModel::toggleSelectedBold,
                        onToggleWrap = viewModel::toggleSelectedWrapText,
                        onCycleAlign = viewModel::cycleSelectedAlign,
                        onOpenFormatPicker = {
                            formatTargetScope = FormatTargetScope.SELECTION
                            showFormatPickerDialog = true
                        },
                        onToggleRangeSelect = viewModel::toggleRangeSelectMode,
                        onMerge = viewModel::mergeSelectedRange,
                        onUnmerge = viewModel::unmergeSelectedRange,
                        onOpenRowColAdjust = {
                            adjustInitialTab = 0
                            showRowColAdjustDialog = true
                        },
                        onAddRows = { viewModel.addRows(5) },
                        onAddCols = { viewModel.addColumns(2) }
                    )
                }
            }
        ) { innerPadding ->
            when {
                state.isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = OfficeEmerald)
                    }
                }
                state.errorMessage != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(state.errorMessage!!, color = MaterialTheme.colorScheme.error)
                    }
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (state.isRangeSelectMode) {
                            Surface(color = OfficeEmerald.copy(alpha = 0.14f)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Chạm vào ô cuối để chọn vùng từ ${state.selectedAddressLabel}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = OfficeEmerald,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = viewModel::cancelRangeSelectMode) {
                                        Text("Hủy")
                                    }
                                }
                            }
                        }

                        if (state.isEditMode) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 1.dp
                            ) {
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(OfficeEmerald.copy(alpha = 0.14f))
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = state.selectedAddressLabel,
                                                fontFamily = JetBrainsMono,
                                                fontWeight = FontWeight.Bold,
                                                color = OfficeEmerald,
                                                fontSize = 13.sp
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Icon(
                                            Icons.Rounded.Functions,
                                            contentDescription = "Công thức",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        BasicTextField(
                                            value = state.formulaBarInput,
                                            onValueChange = viewModel::onFormulaInputChanged,
                                            singleLine = true,
                                            textStyle = TextStyle(
                                                fontFamily = JetBrainsMono,
                                                fontSize = 14.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            ),
                                            cursorBrush = SolidColor(OfficeEmerald),
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                            keyboardActions = KeyboardActions(onDone = { viewModel.commitFormulaBarInput() }),
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                                .testTag("excel_formula_input"),
                                            decorationBox = { inner ->
                                                Box {
                                                    if (state.formulaBarInput.isEmpty()) {
                                                        Text(
                                                            text = "Nhập giá trị hoặc =SUM(...)",
                                                            fontSize = 13.sp,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                                        )
                                                    }
                                                    inner()
                                                }
                                            }
                                        )
                                        IconButton(
                                            onClick = { viewModel.commitFormulaBarInput() },
                                            modifier = Modifier.testTag("excel_commit_cell_btn")
                                        ) {
                                            Icon(Icons.Rounded.Check, contentDescription = "Áp dụng", tint = OfficeEmerald)
                                        }
                                        IconButton(
                                            onClick = { viewModel.clearSelectedCell() },
                                            modifier = Modifier.testTag("excel_clear_cell_btn")
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = "Xóa ô")
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = 10.dp, vertical = 2.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf("SUM", "AVERAGE", "MIN", "MAX", "COUNT", "TODAY", "NOW").forEach { fn ->
                                            FilterChip(
                                                selected = false,
                                                onClick = { viewModel.insertQuickFormula(fn) },
                                                label = { Text("=$fn", fontFamily = JetBrainsMono, fontSize = 12.sp) }
                                            )
                                        }
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }

                        val sheet = state.activeSheet
                        val sel = state.selectionRange
                        val mergedLookup = remember(sheet) { buildMergedCellLookup(sheet) }
                        val colStartXFloat = remember(sheet.columnWidthsDp, sheet.colCount, sheet.defaultColWidthDp) {
                            buildColStartXFloat(sheet)
                        }
                        val colWidthsDp = remember(sheet.columnWidthsDp, sheet.colCount, zoomScale) {
                            List(sheet.colCount) { c -> sheet.getColumnWidthDp(c).dp * zoomScale }
                        }
                        val colLetters = remember(sheet.colCount) {
                            List(sheet.colCount) { c -> FormulaEvaluator.colIndexToName(c) }
                        }
                        val rowHeightsDpFloat = remember(sheet, mergedLookup, colStartXFloat, density) {
                            computeAutoRowHeightsDp(sheet, mergedLookup, colStartXFloat, textMeasurer, density)
                        }
                        val rowTopYFloat = remember(rowHeightsDpFloat) {
                            FloatArray(rowHeightsDpFloat.size + 1).also { arr ->
                                var acc = 0f
                                for (i in rowHeightsDpFloat.indices) {
                                    arr[i] = acc
                                    acc += rowHeightsDpFloat[i]
                                }
                                arr[rowHeightsDpFloat.size] = acc
                            }
                        }
                        val totalColsWidthDp = (colStartXFloat[sheet.colCount]).dp * zoomScale
                        val decodedImageBitmaps = remember(sheet.images) {
                            buildMap<String, ImageBitmap> {
                                sheet.images.forEach { img ->
                                    if (img.bytes.isNotEmpty()) {
                                        runCatching {
                                            BitmapFactory.decodeByteArray(img.bytes, 0, img.bytes.size)?.asImageBitmap()
                                        }.getOrNull()?.let { put(img.id, it) }
                                    }
                                }
                            }
                        }
                        val imageLayouts = remember(sheet.images, colStartXFloat, rowTopYFloat, decodedImageBitmaps) {
                            sheet.images.mapNotNull { img ->
                                val bmp = decodedImageBitmaps[img.id] ?: return@mapNotNull null
                                val fromColIdx = img.fromCol.coerceIn(0, (sheet.colCount - 1).coerceAtLeast(0))
                                val fromRowIdx = img.fromRow.coerceIn(0, (sheet.rowCount - 1).coerceAtLeast(0))
                                val leftDp = colStartXFloat[fromColIdx] + img.fromColOffDp
                                val topDp = rowTopYFloat[fromRowIdx] + img.fromRowOffDp
                                val widthDp: Float
                                val heightDp: Float
                                if (img.toCol != null && img.toRow != null) {
                                    val toC = img.toCol.coerceIn(0, colStartXFloat.lastIndex)
                                    val toR = img.toRow.coerceIn(0, rowTopYFloat.lastIndex)
                                    val rightDp = (colStartXFloat[toC] + img.toColOffDp).coerceAtLeast(leftDp + 16f)
                                    val bottomDp = (rowTopYFloat[toR] + img.toRowOffDp).coerceAtLeast(topDp + 16f)
                                    widthDp = rightDp - leftDp
                                    heightDp = bottomDp - topDp
                                } else {
                                    widthDp = (img.widthDp ?: 120f).coerceAtLeast(16f)
                                    heightDp = (img.heightDp ?: 140f).coerceAtLeast(16f)
                                }
                                ExcelImageLayout(
                                    image = img,
                                    bitmap = bmp,
                                    leftDp = leftDp,
                                    topDp = topDp,
                                    widthDp = widthDp,
                                    heightDp = heightDp
                                )
                            }
                        }

                        val commitExcelZoom: (Float, Float, Float) -> Unit = { targetRaw, tx, ty ->
                            val oldZoom = zoomScale
                            val committed = targetRaw.coerceIn(EXCEL_MIN_ZOOM, EXCEL_MAX_ZOOM)
                            val factor = if (oldZoom > 0f) committed / oldZoom else 1f
                            val oldRowHeaderPx = (36f * oldZoom).coerceAtLeast(24f) * density.density
                            val newRowHeaderPx = (36f * committed).coerceAtLeast(24f) * density.density
                            val oldColHeaderPx = (28f * oldZoom).coerceAtLeast(20f) * density.density
                            val newColHeaderPx = (28f * committed).coerceAtLeast(20f) * density.density

                            val newScrollXPx = ZoomMath.settleScrollOffset(
                                oldScrollPx = horizontalScrollState.value.toFloat(),
                                scaleFactor = factor,
                                translationPx = tx,
                                stickyHeaderCorrectionPx = newRowHeaderPx - oldRowHeaderPx * factor
                            ).roundToInt()

                            val fi = gridListState.layoutInfo.visibleItemsInfo.firstOrNull()
                            val oldScrollYPx = if (fi != null && fi.index in 0 until rowTopYFloat.size - 1) {
                                (rowTopYFloat[fi.index] * oldZoom * density.density - fi.offset).coerceAtLeast(0f)
                            } else 0f
                            val newScrollYPx = ZoomMath.settleScrollOffset(
                                oldScrollPx = oldScrollYPx,
                                scaleFactor = factor,
                                translationPx = ty,
                                stickyHeaderCorrectionPx = newColHeaderPx - oldColHeaderPx * factor
                            )
                            val newScrollYDp = newScrollYPx / (committed * density.density)
                            val targetRow = ExcelGridMath.findIndexForCoord(rowTopYFloat, newScrollYDp)
                            val targetRowOffsetPx = ((newScrollYDp - rowTopYFloat[targetRow]) * committed * density.density)
                                .roundToInt()
                                .coerceAtLeast(0)

                            focalZoom = FocalZoomTransform.Identity
                            zoomScale = committed
                            scope.launch {
                                horizontalScrollState.scrollTo(newScrollXPx)
                                gridListState.scrollToItem(targetRow, targetRowOffsetPx)
                            }
                        }
                        settleZoomCallback = commitExcelZoom

                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .background(SheetPaperWhite)
                                .clipToBounds()
                                .onSizeChanged {
                                    viewportWidthPx = it.width.toFloat().coerceAtLeast(1f)
                                    viewportHeightPx = it.height.toFloat().coerceAtLeast(1f)
                                }
                        ) {
                            val gridViewportWidthPx = with(density) { maxWidth.toPx() }
                            val fitScaleCandidate = remember(colStartXFloat, gridViewportWidthPx, density) {
                                val rawTotalPx = with(density) { (colStartXFloat[sheet.colCount] + 36f).dp.toPx() }
                                if (rawTotalPx > 1f) (gridViewportWidthPx / rawTotalPx).coerceIn(EXCEL_MIN_ZOOM, 1.0f) else 1f
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(SheetPaperWhite)
                                    .twoFingerPinchZoom(
                                        onZoomChange = { zoomFactor, centroid, panDelta ->
                                            zoomAnimJob?.cancel()
                                            isPinching = true
                                            focalZoom = ZoomMath.stepFocalPreview(
                                                current = focalZoom,
                                                baseZoom = zoomScale,
                                                zoomFactor = zoomFactor,
                                                centroid = centroid,
                                                panDelta = panDelta,
                                                minZoom = EXCEL_MIN_ZOOM,
                                                maxZoom = EXCEL_MAX_ZOOM,
                                                viewportWidthPx = viewportWidthPx,
                                                viewportHeightPx = viewportHeightPx
                                            )
                                        },
                                        onPinchEnd = {
                                            isPinching = false
                                            val target = (zoomScale * focalZoom.previewScale).coerceIn(EXCEL_MIN_ZOOM, EXCEL_MAX_ZOOM)
                                            commitExcelZoom(target, focalZoom.tx, focalZoom.ty)
                                        }
                                    )
                                    .graphicsLayer {
                                        val fz = focalZoom
                                        scaleX = fz.previewScale
                                        scaleY = fz.previewScale
                                        translationX = fz.tx
                                        translationY = fz.ty
                                        transformOrigin = TransformOrigin(0f, 0f)
                                    }
                            ) {
                                // Sticky Column Headers (A, B, C...)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(SheetHeaderBg)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(rowHeaderWidth)
                                            .height(colHeaderHeight)
                                            .border(0.5.dp, SheetHeaderBorder)
                                            .clickable {
                                                val target = if (kotlin.math.abs(zoomScale - 1.0f) < 0.05f) {
                                                    fitScaleCandidate
                                                } else {
                                                    1.0f
                                                }
                                                animateZoomTo(target)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Rounded.Tune,
                                            contentDescription = "Thu vừa / Mặc định 100%",
                                            tint = OfficeEmerald,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .horizontalScroll(horizontalScrollState)
                                    ) {
                                        for (c in 0 until sheet.colCount) {
                                            val isColInSelection = c in sel.startCol..sel.endCol
                                            val cw = colWidthsDp[c]
                                            Box(
                                                modifier = Modifier
                                                    .width(cw)
                                                    .height(colHeaderHeight)
                                                    .background(
                                                        if (isColInSelection) OfficeEmerald.copy(alpha = 0.16f)
                                                        else SheetHeaderBg
                                                    )
                                                    .border(0.5.dp, SheetHeaderBorder)
                                                    .combinedClickable(
                                                        onClick = {
                                                            cellMenuVisible = false
                                                            if (c == sel.startCol && c == sel.endCol && sel.endRow == sheet.rowCount - 1) {
                                                                adjustInitialTab = 0
                                                                showRowColAdjustDialog = true
                                                            } else {
                                                                viewModel.selectEntireColumn(c)
                                                            }
                                                        },
                                                        onLongClick = {
                                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            viewModel.selectEntireColumn(c)
                                                            adjustInitialTab = 0
                                                            showRowColAdjustDialog = true
                                                        }
                                                    )
                                                    .testTag("excel_col_header_$c"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = colLetters[c],
                                                    style = TextStyle(
                                                        fontSize = (10.5f * zoomScale).coerceIn(4.5f, 18f).sp,
                                                        fontWeight = if (isColInSelection) FontWeight.Bold else FontWeight.Medium,
                                                        color = if (isColInSelection) OfficeEmerald else Color(0xFF475569),
                                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                                    ),
                                                    maxLines = 1
                                                )
                                                if (c == sel.startCol && state.entity?.isReadOnly != true) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.CenterEnd)
                                                            .width(12.dp)
                                                            .fillMaxHeight()
                                                            .background(OfficeEmerald.copy(alpha = 0.25f))
                                                            .pointerInput(c, zoomScale) {
                                                                var dragWidthAcc = sheet.getColumnWidthDp(c)
                                                                detectHorizontalDragGestures(
                                                                    onDragStart = {
                                                                        dragWidthAcc = sheet.getColumnWidthDp(c)
                                                                    },
                                                                    onHorizontalDrag = { change, dragAmount ->
                                                                        change.consume()
                                                                        val deltaDp = with(density) { dragAmount.toDp().value } / zoomScale
                                                                        dragWidthAcc = (dragWidthAcc + deltaDp).coerceIn(44f, 360f)
                                                                        viewModel.setColumnWidth(c, dragWidthAcc.roundToInt(), pushUndoSnapshot = false)
                                                                    }
                                                                )
                                                            },
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .width(2.dp)
                                                                .height(12.dp)
                                                                .background(OfficeEmerald, RoundedCornerShape(2.dp))
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // Spreadsheet Rows + Non-Clipped Selection Handle Overlay
                                val latestZoomForGrid by rememberUpdatedState(zoomScale)
                                val latestSelForGrid by rememberUpdatedState(sel)
                                val latestMergedForGrid by rememberUpdatedState(mergedLookup)
                                val latestColStartXForGrid by rememberUpdatedState(colStartXFloat)
                                val latestRowTopYForGrid by rememberUpdatedState(rowTopYFloat)

                                fun computePopupAnchorForCell(targetRow: Int, targetCol: Int): Rect {
                                    val rootPos = cellViewportCoords?.let {
                                        if (it.isAttached) it.positionInRoot() else Offset.Zero
                                    } ?: Offset.Zero
                                    val fi = gridListState.layoutInfo.visibleItemsInfo.firstOrNull()
                                    val scrollYPx = if (fi != null && fi.index in 0 until rowTopYFloat.size - 1) {
                                        (rowTopYFloat[fi.index] * zoomScale * density.density - fi.offset).coerceAtLeast(0f)
                                    } else 0f
                                    val merged = mergedLookup[cellPosKey(targetRow, targetCol)]
                                    val cellRange = if (sel.contains(targetRow, targetCol) && !sel.isSingleCell) {
                                        sel.normalized()
                                    } else if (merged != null) {
                                        CellSelectionRange(merged.startRow, merged.startCol, merged.endRow, merged.endCol)
                                    } else {
                                        CellSelectionRange(targetRow, targetCol, targetRow, targetCol)
                                    }
                                    val vpRect = ExcelGridMath.computeSelectionViewportRectPx(
                                        sel = cellRange,
                                        colStartXFloat = colStartXFloat,
                                        rowTopYFloat = rowTopYFloat,
                                        zoomScale = zoomScale,
                                        densityPx = density.density,
                                        scrollXPx = horizontalScrollState.value.toFloat(),
                                        scrollYPx = scrollYPx
                                    )
                                    val vpW = (cellViewportCoords?.size?.width?.toFloat() ?: viewportWidthPx).coerceAtLeast(1f)
                                    val vpH = (cellViewportCoords?.size?.height?.toFloat() ?: viewportHeightPx).coerceAtLeast(1f)
                                    return ExcelGridMath.computeAnchorRectInRoot(vpRect, rootPos.x, rootPos.y, vpW, vpH)
                                }

                                ExcelGridWithSelectionHandles(
                                    sel = sel,
                                    selectedAddressLabel = state.selectedAddressLabel,
                                    colStartXFloat = colStartXFloat,
                                    rowTopYFloat = rowTopYFloat,
                                    zoomScale = zoomScale,
                                    rowHeaderWidth = rowHeaderWidth,
                                    horizontalScrollState = horizontalScrollState,
                                    gridListState = gridListState,
                                    isSweepActive = isSweepSelecting,
                                    isPinching = isPinching,
                                    zoomPercentProvider = {
                                        ((zoomScale * focalZoom.previewScale).coerceIn(EXCEL_MIN_ZOOM, EXCEL_MAX_ZOOM) * 100f).roundToInt()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .background(SheetPaperWhite),
                                    onCellViewportPositioned = { cellViewportCoords = it },
                                    onRangeUpdate = { r1, c1, r2, c2 ->
                                        cellMenuVisible = false
                                        viewModel.setSelectionRange(r1, c1, r2, c2)
                                    }
                                ) {
                                    LazyColumn(
                                        state = gridListState,
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        items(
                                            count = sheet.rowCount,
                                            key = { it }
                                        ) { rowIdx ->
                                            val isRowInSelection = rowIdx in sel.startRow..sel.endRow
                                            val rowHFloat = rowHeightsDpFloat[rowIdx]
                                            val rh = rowHFloat.dp * zoomScale
                                            val rowTextSpans = remember(sheet, rowIdx, mergedLookup) {
                                                computeRowOverflowSpans(rowIdx, sheet, mergedLookup)
                                            }

                                            Row(modifier = Modifier.fillMaxWidth()) {
                                                // Sticky row number header
                                                Box(
                                                    modifier = Modifier
                                                        .width(rowHeaderWidth)
                                                        .height(rh)
                                                        .background(
                                                            if (isRowInSelection) OfficeEmerald.copy(alpha = 0.16f)
                                                            else SheetHeaderBg
                                                        )
                                                        .border(0.5.dp, SheetHeaderBorder)
                                                        .combinedClickable(
                                                            onClick = {
                                                                cellMenuVisible = false
                                                                if (rowIdx == sel.startRow && rowIdx == sel.endRow && sel.endCol == sheet.colCount - 1) {
                                                                    adjustInitialTab = 1
                                                                    showRowColAdjustDialog = true
                                                                } else {
                                                                    viewModel.selectEntireRow(rowIdx)
                                                                }
                                                            },
                                                            onLongClick = {
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                viewModel.selectEntireRow(rowIdx)
                                                                adjustInitialTab = 1
                                                                showRowColAdjustDialog = true
                                                            }
                                                        )
                                                        .testTag("excel_row_header_$rowIdx"),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = "${rowIdx + 1}",
                                                        style = TextStyle(
                                                            fontSize = (9.5f * zoomScale).coerceIn(4f, 16f).sp,
                                                            fontWeight = if (isRowInSelection) FontWeight.Bold else FontWeight.Normal,
                                                            color = if (isRowInSelection) OfficeEmerald else Color(0xFF475569),
                                                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                                                        ),
                                                        maxLines = 1
                                                    )
                                                    if (rowIdx == sel.startRow && state.entity?.isReadOnly != true) {
                                                        Box(
                                                            modifier = Modifier
                                                                .align(Alignment.BottomCenter)
                                                                .fillMaxWidth()
                                                                .height(7.dp)
                                                                .background(OfficeEmerald.copy(alpha = 0.22f))
                                                                .pointerInput(rowIdx, zoomScale) {
                                                                    var dragHeightAcc = sheet.getRowHeightDp(rowIdx)
                                                                    detectVerticalDragGestures(
                                                                        onDragStart = {
                                                                            dragHeightAcc = sheet.getRowHeightDp(rowIdx)
                                                                        },
                                                                        onVerticalDrag = { change, dragAmount ->
                                                                            change.consume()
                                                                            val deltaDp = with(density) { dragAmount.toDp().value } / zoomScale
                                                                            dragHeightAcc = (dragHeightAcc + deltaDp).coerceIn(22f, 260f)
                                                                            viewModel.setRowHeight(rowIdx, dragHeightAcc, pushUndoSnapshot = false)
                                                                        }
                                                                    )
                                                                },
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .width(12.dp)
                                                                    .height(2.dp)
                                                                    .background(OfficeEmerald, RoundedCornerShape(2.dp))
                                                            )
                                                        }
                                                    }
                                                }

                                                // Horizontally scrollable cells: Layer 1 (Single-Canvas + Row Pointer), Layer 2 (Text), Layer 2.5 (Images), Layer 3 (Selection Border)
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .horizontalScroll(horizontalScrollState)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(totalColsWidthDp)
                                                            .height(rh)
                                                    ) {
                                                        // LAYER 1: Single Canvas drawBehind + single row pointerInput
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .drawBehind {
                                                                    val scalePx = zoomScale * density.density
                                                                    val hPx = size.height
                                                                    val gridStroke = 0.75.dp.toPx()
                                                                    val thinStroke = 1.0.dp.toPx()
                                                                    val mediumStroke = 1.7.dp.toPx()
                                                                    val thickStroke = 2.4.dp.toPx()
                                                                    val doubleStroke = 1.8.dp.toPx()

                                                                    fun strokeWidthFor(side: CellBorderSide): Float = when (side.style.lowercase(Locale.US)) {
                                                                        "thick" -> thickStroke
                                                                        "medium", "mediumdashed" -> mediumStroke
                                                                        "double" -> doubleStroke
                                                                        else -> thinStroke
                                                                    }

                                                                    var colIdx = 0
                                                                    while (colIdx < sheet.colCount) {
                                                                        val merged = mergedLookup[cellPosKey(rowIdx, colIdx)]
                                                                        if (merged != null && colIdx > merged.startCol) {
                                                                            colIdx++
                                                                            continue
                                                                        }
                                                                        val spanEndCol = (merged?.endCol ?: colIdx).coerceAtMost(sheet.colCount - 1)
                                                                        val xPx = colStartXFloat[colIdx] * scalePx
                                                                        val wPx = (colStartXFloat[spanEndCol + 1] - colStartXFloat[colIdx]) * scalePx

                                                                        val targetRow = merged?.startRow ?: rowIdx
                                                                        val targetCol = merged?.startCol ?: colIdx
                                                                        val cell = sheet.cells[targetRow to targetCol] ?: EmptyDefaultCell
                                                                        val isCellInSelection = if (merged != null) {
                                                                            merged.intersects(sel)
                                                                        } else {
                                                                            sel.contains(rowIdx, colIdx)
                                                                        }

                                                                        if (isCellInSelection) {
                                                                            drawRect(
                                                                                color = OfficeEmerald.copy(alpha = 0.12f),
                                                                                topLeft = Offset(xPx, 0f),
                                                                                size = Size(wPx, hPx)
                                                                            )
                                                                        } else {
                                                                            val customBg = parseHexColorOrNull(cell.backgroundColorHex)
                                                                            if (customBg != null && customBg != SheetPaperWhite) {
                                                                                drawRect(
                                                                                    color = customBg,
                                                                                    topLeft = Offset(xPx, 0f),
                                                                                    size = Size(wPx, hPx)
                                                                                )
                                                                            }
                                                                        }

                                                                        val showDefaultGrid = sheet.showGridLines &&
                                                                            cell.backgroundColorHex == null &&
                                                                            (merged == null || rowIdx == merged.endRow)
                                                                        if (showDefaultGrid) {
                                                                            drawLine(SheetGridColor, Offset(xPx + wPx, 0f), Offset(xPx + wPx, hPx), gridStroke)
                                                                            drawLine(SheetGridColor, Offset(xPx, hPx), Offset(xPx + wPx, hPx), gridStroke)
                                                                        }

                                                                        val topSide = if (merged != null && rowIdx != merged.startRow) CellBorderSide() else cell.borders.top
                                                                        val bottomSide = if (merged != null) {
                                                                            if (rowIdx == merged.endRow) {
                                                                                val bottomCell = sheet.cells[merged.endRow to merged.endCol] ?: EmptyDefaultCell
                                                                                bottomCell.borders.bottom.let { if (it.isVisible) it else cell.borders.bottom }
                                                                            } else CellBorderSide()
                                                                        } else cell.borders.bottom

                                                                        if (topSide.isVisible) {
                                                                            val col = parseHexColorOrNull(topSide.colorHex) ?: DefaultBorderInk
                                                                            drawLine(col, Offset(xPx, 0f), Offset(xPx + wPx, 0f), strokeWidthFor(topSide))
                                                                        }
                                                                        if (bottomSide.isVisible) {
                                                                            val col = parseHexColorOrNull(bottomSide.colorHex) ?: DefaultBorderInk
                                                                            val sw = strokeWidthFor(bottomSide)
                                                                            drawLine(col, Offset(xPx, hPx - sw / 2f), Offset(xPx + wPx, hPx - sw / 2f), sw)
                                                                        }
                                                                        if (cell.borders.left.isVisible) {
                                                                            val col = parseHexColorOrNull(cell.borders.left.colorHex) ?: DefaultBorderInk
                                                                            drawLine(col, Offset(xPx, 0f), Offset(xPx, hPx), strokeWidthFor(cell.borders.left))
                                                                        }
                                                                        if (cell.borders.right.isVisible) {
                                                                            val col = parseHexColorOrNull(cell.borders.right.colorHex) ?: DefaultBorderInk
                                                                            val sw = strokeWidthFor(cell.borders.right)
                                                                            drawLine(col, Offset(xPx + wPx - sw / 2f, 0f), Offset(xPx + wPx - sw / 2f, hPx), sw)
                                                                        }

                                                                        colIdx = spanEndCol + 1
                                                                    }
                                                                }
                                                                .pointerInput(rowIdx) {
                                                                    awaitEachGesture {
                                                                        val down = awaitFirstDown(requireUnconsumed = false)
                                                                        if (down.isConsumed) return@awaitEachGesture

                                                                        val z = latestZoomForGrid
                                                                        val scalePx = z * density.density
                                                                        val colBounds = latestColStartXForGrid
                                                                        val rowBounds = latestRowTopYForGrid
                                                                        val tappedCol = ExcelGridMath.findIndexForCoord(colBounds, down.position.x / scalePx)
                                                                        val merged = latestMergedForGrid[cellPosKey(rowIdx, tappedCol)]
                                                                        val targetRow = merged?.startRow ?: rowIdx
                                                                        val targetCol = merged?.startCol ?: tappedCol
                                                                        val touchSlop = viewConfiguration.touchSlop

                                                                        val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                                                            while (true) {
                                                                                val event = awaitPointerEvent(PointerEventPass.Main)
                                                                                val ch = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "CANCEL"
                                                                                if (!ch.pressed) {
                                                                                    return@withTimeoutOrNull if (ch.isConsumed) "CANCEL" else "TAP"
                                                                                }
                                                                                if (ch.isConsumed) return@withTimeoutOrNull "CANCEL"
                                                                                if ((ch.position - down.position).getDistance() > touchSlop) {
                                                                                    return@withTimeoutOrNull "SCROLL"
                                                                                }
                                                                            }
                                                                        }

                                                                        when (outcome) {
                                                                            "TAP" -> {
                                                                                cellMenuVisible = false
                                                                                viewModel.commitFormulaBarInput()
                                                                                viewModel.selectCell(rowIdx, tappedCol)
                                                                            }
                                                                            null -> {
                                                                                // Long-press fired: hold & drag sweeps range; lift opens floating menu
                                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                                viewModel.commitFormulaBarInput()
                                                                                val curSel = latestSelForGrid
                                                                                val alreadySelected = if (merged != null) {
                                                                                    merged.intersects(curSel)
                                                                                } else {
                                                                                    curSel.contains(rowIdx, tappedCol)
                                                                                }
                                                                                if (!alreadySelected) {
                                                                                    viewModel.selectCell(targetRow, targetCol)
                                                                                }

                                                                                var didSweep = false
                                                                                var prevSweepRow = targetRow
                                                                                var prevSweepCol = targetCol
                                                                                val baseRowYUnscaled = rowBounds[rowIdx]

                                                                                while (true) {
                                                                                    val ev = awaitPointerEvent(PointerEventPass.Main)
                                                                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                                                                    if (!ch.pressed) break
                                                                                    if (!didSweep && (ch.position - down.position).getDistance() > touchSlop) {
                                                                                        didSweep = true
                                                                                        isSweepSelecting = true
                                                                                    }
                                                                                    if (didSweep) {
                                                                                        ch.consume()
                                                                                        val curXUnscaled = (ch.position.x / scalePx).coerceIn(0f, colBounds.last())
                                                                                        val curYUnscaled = (baseRowYUnscaled + ch.position.y / scalePx).coerceIn(0f, rowBounds.last())
                                                                                        val sweepCol = ExcelGridMath.findIndexForCoord(colBounds, curXUnscaled)
                                                                                        val sweepRow = ExcelGridMath.findIndexForCoord(rowBounds, curYUnscaled)
                                                                                        if (sweepRow != prevSweepRow || sweepCol != prevSweepCol) {
                                                                                            prevSweepRow = sweepRow
                                                                                            prevSweepCol = sweepCol
                                                                                            viewModel.setSelectionRange(targetRow, targetCol, sweepRow, sweepCol)
                                                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                                        }
                                                                                    }
                                                                                }

                                                                                isSweepSelecting = false
                                                                                cellMenuAnchorRect = computePopupAnchorForCell(targetRow, targetCol)
                                                                                cellMenuVisible = true
                                                                            }
                                                                        }
                                                                    }
                                                                }
                                                        )

                                                        // LAYER 2: Text with true horizontal overflow across empty neighbors & unclipped line height
                                                        rowTextSpans.forEach { span ->
                                                            val cell = span.cell
                                                            val xDp = colStartXFloat[span.spanStartCol].dp * zoomScale
                                                            val spanWidthDp = (colStartXFloat[span.spanEndCol + 1] - colStartXFloat[span.spanStartCol]).dp * zoomScale
                                                            val isMultiRowMerge = span.merged != null && span.merged.endRow > span.merged.startRow
                                                            val spanHeightDp = if (isMultiRowMerge) {
                                                                val endR = span.merged.endRow.coerceAtMost(sheet.rowCount - 1)
                                                                (rowTopYFloat[endR + 1] - rowTopYFloat[span.merged.startRow]).dp * zoomScale
                                                            } else {
                                                                rh
                                                            }

                                                            val hAlign = when (cell.align) {
                                                                TextAlignType.RIGHT -> Alignment.End
                                                                TextAlignType.CENTER -> Alignment.CenterHorizontally
                                                                else -> Alignment.Start
                                                            }
                                                            val vAlign = when (cell.verticalAlign) {
                                                                CellVerticalAlign.TOP -> Alignment.Top
                                                                CellVerticalAlign.CENTER -> Alignment.CenterVertically
                                                                CellVerticalAlign.BOTTOM -> Alignment.Bottom
                                                            }
                                                            val contentAlign = when {
                                                                vAlign == Alignment.Top && hAlign == Alignment.Start -> Alignment.TopStart
                                                                vAlign == Alignment.Top && hAlign == Alignment.CenterHorizontally -> Alignment.TopCenter
                                                                vAlign == Alignment.Top && hAlign == Alignment.End -> Alignment.TopEnd
                                                                vAlign == Alignment.CenterVertically && hAlign == Alignment.Start -> Alignment.CenterStart
                                                                vAlign == Alignment.CenterVertically && hAlign == Alignment.CenterHorizontally -> Alignment.Center
                                                                vAlign == Alignment.CenterVertically && hAlign == Alignment.End -> Alignment.CenterEnd
                                                                vAlign == Alignment.Bottom && hAlign == Alignment.CenterHorizontally -> Alignment.BottomCenter
                                                                vAlign == Alignment.Bottom && hAlign == Alignment.End -> Alignment.BottomEnd
                                                                else -> Alignment.BottomStart
                                                            }
                                                            val textAlign = when (cell.align) {
                                                                TextAlignType.RIGHT -> TextAlign.End
                                                                TextAlignType.CENTER -> TextAlign.Center
                                                                else -> TextAlign.Start
                                                            }
                                                            val textColor = if (cell.hasError) {
                                                                Color(0xFFDC2626)
                                                            } else {
                                                                parseHexColorOrNull(cell.textColorHex) ?: SheetInkDark
                                                            }
                                                            val textDeco = when {
                                                                cell.isUnderline && cell.isStrikethrough ->
                                                                    TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                                                                cell.isUnderline -> TextDecoration.Underline
                                                                cell.isStrikethrough -> TextDecoration.LineThrough
                                                                else -> TextDecoration.None
                                                            }

                                                            val isWrapped = cell.wrapText || cell.evaluatedValue.contains('\n')
                                                            val hPad = (3.dp * zoomScale).coerceAtLeast(1.dp)
                                                            val vPad = (1.dp * zoomScale).coerceAtLeast(0.5.dp)
                                                            val verticalOffsetInMergeDp = if (isMultiRowMerge) {
                                                                -(rowTopYFloat[rowIdx] - rowTopYFloat[span.merged.startRow]).dp * zoomScale
                                                            } else {
                                                                0.dp
                                                            }
                                                            val cellTextStyle = TextStyle(
                                                                fontFamily = mapPcFontFamily(cell.fontFamily),
                                                                fontSize = (cell.fontSizePt * zoomScale).coerceAtLeast(3.2f).sp,
                                                                lineHeight = (cell.fontSizePt * 1.24f * zoomScale).coerceAtLeast(3.8f).sp,
                                                                fontWeight = if (cell.isBold) FontWeight.Bold else FontWeight.Normal,
                                                                fontStyle = if (cell.isItalic) FontStyle.Italic else FontStyle.Normal,
                                                                textDecoration = textDeco,
                                                                color = textColor,
                                                                textAlign = textAlign,
                                                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                                                            )

                                                            if (isMultiRowMerge) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .offset(x = xDp)
                                                                        .width(spanWidthDp)
                                                                        .height(rh)
                                                                        .clipToBounds(),
                                                                    contentAlignment = Alignment.TopStart
                                                                ) {
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .width(spanWidthDp)
                                                                            .wrapContentHeight(unbounded = true, align = Alignment.Top)
                                                                            .offset(y = verticalOffsetInMergeDp)
                                                                            .height(spanHeightDp)
                                                                            .padding(horizontal = hPad, vertical = vPad),
                                                                        contentAlignment = contentAlign
                                                                    ) {
                                                                        Text(
                                                                            text = cell.evaluatedValue,
                                                                            style = cellTextStyle,
                                                                            softWrap = isWrapped,
                                                                            maxLines = if (isWrapped) Int.MAX_VALUE else 1,
                                                                            overflow = TextOverflow.Clip,
                                                                            modifier = Modifier.fillMaxWidth()
                                                                        )
                                                                    }
                                                                }
                                                            } else {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .offset(x = xDp)
                                                                        .width(spanWidthDp)
                                                                        .height(rh)
                                                                        .clipToBounds()
                                                                        .padding(horizontal = hPad, vertical = vPad),
                                                                    contentAlignment = contentAlign
                                                                ) {
                                                                    Text(
                                                                        text = cell.evaluatedValue,
                                                                        style = cellTextStyle,
                                                                        softWrap = isWrapped,
                                                                        maxLines = if (isWrapped) Int.MAX_VALUE else 1,
                                                                        overflow = TextOverflow.Clip,
                                                                        modifier = Modifier.fillMaxWidth()
                                                                    )
                                                                }
                                                            }
                                                        }

                                                        // LAYER 2.5: Embedded floating/anchored images clipped neatly to row bounds
                                                        val rowTopUnscaled = rowTopYFloat[rowIdx]
                                                        val rowBottomUnscaled = rowTopYFloat[rowIdx + 1]
                                                        imageLayouts.forEach { layout ->
                                                            val imgBottomUnscaled = layout.topDp + layout.heightDp
                                                            if (layout.topDp < rowBottomUnscaled && imgBottomUnscaled > rowTopUnscaled) {
                                                                val leftScaledDp = (layout.leftDp * zoomScale).dp
                                                                val widthScaledDp = (layout.widthDp * zoomScale).dp
                                                                val heightScaledDp = (layout.heightDp * zoomScale).dp
                                                                val yOffsetInRowDp = ((layout.topDp - rowTopUnscaled) * zoomScale).dp
                                                                Box(
                                                                    modifier = Modifier
                                                                        .offset(x = leftScaledDp)
                                                                        .width(widthScaledDp)
                                                                        .height(rh)
                                                                        .clipToBounds(),
                                                                    contentAlignment = Alignment.TopStart
                                                                ) {
                                                                    Image(
                                                                        bitmap = layout.bitmap,
                                                                        contentDescription = layout.image.fileName,
                                                                        contentScale = ContentScale.Fit,
                                                                        modifier = Modifier
                                                                            .width(widthScaledDp)
                                                                            .wrapContentHeight(unbounded = true, align = Alignment.Top)
                                                                            .offset(y = yOffsetInRowDp)
                                                                            .height(heightScaledDp)
                                                                    )
                                                                }
                                                            }
                                                        }

                                                        // LAYER 3: Selection range border (corner handles sit in persistent overlay above LazyColumn)
                                                        if (rowIdx in sel.startRow..sel.endRow) {
                                                            val selLeftDp = colStartXFloat[sel.startCol].dp * zoomScale
                                                            val selRightCol = (sel.endCol + 1).coerceAtMost(sheet.colCount)
                                                            val selWidthDp = (colStartXFloat[selRightCol] - colStartXFloat[sel.startCol]).dp * zoomScale
                                                            val isTopSelRow = rowIdx == sel.startRow
                                                            val isBotSelRow = rowIdx == sel.endRow

                                                            Box(
                                                                modifier = Modifier
                                                                    .offset(x = selLeftDp)
                                                                    .width(selWidthDp)
                                                                    .height(rh)
                                                                    .drawBehind {
                                                                        val sw = 2.dp.toPx()
                                                                        val half = sw / 2f
                                                                        if (isTopSelRow) {
                                                                            drawLine(OfficeEmerald, Offset(0f, half), Offset(size.width, half), sw)
                                                                        }
                                                                        if (isBotSelRow) {
                                                                            drawLine(OfficeEmerald, Offset(0f, size.height - half), Offset(size.width, size.height - half), sw)
                                                                        }
                                                                        drawLine(OfficeEmerald, Offset(half, 0f), Offset(half, size.height), sw)
                                                                        drawLine(OfficeEmerald, Offset(size.width - half, 0f), Offset(size.width - half, size.height), sw)
                                                                    }
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingSelectionPopup(
            visible = cellMenuVisible,
            anchorRectInRoot = cellMenuAnchorRect,
            onDismiss = { cellMenuVisible = false },
            actions = buildList {
                val copyText = viewModel.getSelectionCopyText()
                add(
                    FloatingMenuAction(
                        id = "excel_copy_cell",
                        label = if (state.isMultiCellSelected) "Sao chép vùng" else "Sao chép",
                        icon = Icons.Rounded.ContentCopy,
                        onClick = {
                            clipboard.setText(AnnotatedString(copyText))
                            cellMenuVisible = false
                            scope.launch { snackbarHostState.showSnackbar("Đã sao chép ${state.selectedAddressLabel}") }
                        }
                    )
                )
                if (state.entity?.isReadOnly != true) {
                    add(
                        FloatingMenuAction(
                            id = "excel_paste_cell",
                            label = "Dán",
                            icon = Icons.Rounded.ContentPaste,
                            onClick = {
                                val clip = clipboard.getText()?.text.orEmpty()
                                cellMenuVisible = false
                                if (clip.isNotEmpty()) viewModel.pasteTextToSelectedCell(clip)
                            }
                        )
                    )
                }
                add(
                    FloatingMenuAction(
                        id = "excel_select_range",
                        label = "Chọn nhiều ô",
                        icon = Icons.Rounded.SelectAll,
                        accentTint = Color(0xFF93C5FD),
                        onClick = {
                            cellMenuVisible = false
                            viewModel.toggleRangeSelectMode()
                        }
                    )
                )
                if (state.canMergeSelection && state.entity?.isReadOnly != true) {
                    add(
                        FloatingMenuAction(
                            id = "excel_merge_cells",
                            label = "Gộp ô",
                            icon = Icons.Rounded.CallMerge,
                            accentTint = Color(0xFF6EE7B7),
                            onClick = {
                                cellMenuVisible = false
                                viewModel.mergeSelectedRange()
                            }
                        )
                    )
                }
                if (state.canUnmergeSelection && state.entity?.isReadOnly != true) {
                    add(
                        FloatingMenuAction(
                            id = "excel_unmerge_cells",
                            label = "Bỏ gộp",
                            icon = Icons.Rounded.CallSplit,
                            accentTint = Color(0xFFFCD34D),
                            onClick = {
                                cellMenuVisible = false
                                viewModel.unmergeSelectedRange()
                            }
                        )
                    )
                }
                if (state.entity?.isReadOnly != true) {
                    add(
                        FloatingMenuAction(
                            id = "excel_format_cells",
                            label = "Định dạng",
                            icon = Icons.Rounded.AttachMoney,
                            accentTint = Color(0xFFA7F3D0),
                            onClick = {
                                cellMenuVisible = false
                                formatTargetScope = FormatTargetScope.SELECTION
                                showFormatPickerDialog = true
                            }
                        )
                    )
                }
                add(
                    FloatingMenuAction(
                        id = "excel_adjust_rc",
                        label = "Hàng/Cột",
                        icon = Icons.Rounded.Tune,
                        onClick = {
                            cellMenuVisible = false
                            adjustInitialTab = 0
                            showRowColAdjustDialog = true
                        }
                    )
                )
                if (copyText.isNotBlank()) {
                    add(
                        FloatingMenuAction(
                            id = "excel_speak_cell",
                            label = "Đọc to",
                            icon = Icons.AutoMirrored.Rounded.VolumeUp,
                            onClick = {
                                cellMenuVisible = false
                                speechReader.speak(copyText)
                            }
                        )
                    )
                }
                if (state.isEditMode) {
                    add(
                        FloatingMenuAction(
                            id = "excel_clear_cell",
                            label = if (state.isMultiCellSelected) "Xóa vùng" else "Xóa ô",
                            icon = Icons.Rounded.DeleteOutline,
                            onClick = {
                                cellMenuVisible = false
                                viewModel.clearSelectedCell()
                            }
                        )
                    )
                }
            }
        )
    }

    if (showExportDialog) {
        ExportDocumentDialog(
            docType = DocType.EXCEL,
            fitToOnePage = exportFitToOnePage,
            onFitToOnePageChange = { exportFitToOnePage = it },
            onDismiss = { showExportDialog = false },
            onExportSaveToDevice = { format ->
                pendingExportFormat = format
                showExportDialog = false
                createExportLauncher.launch("${state.workbook.title}.${format.extension}")
            },
            onShareOffline = { format ->
                showExportDialog = false
                viewModel.shareOffline(context, format)
            }
        )
    }

    if (showPrintDialog) {
        PrintPreviewDialog(
            docTitle = state.workbook.title,
            docType = DocType.EXCEL,
            defaultLandscape = true,
            defaultPaperSize = defaultPaperSize,
            savedPrinters = savedPrinters,
            excelSheetNames = state.workbook.sheets.map { it.name },
            initialSheetIndex = state.activeSheetIndex,
            activeSelection = state.selectionRange,
            previewPdfProvider = { opts ->
                withContext(Dispatchers.IO) {
                    PdfExporter.exportExcelToPdfBytes(state.workbook, opts)
                }
            },
            onDismiss = { showPrintDialog = false },
            onPrintSystem = { opts -> viewModel.printWithSystem(context, opts) },
            onPrintLanPrinter = { printer, opts -> viewModel.printToLanPrinter(printer, opts) },
            onOpenPrintCenter = {
                showPrintDialog = false
                onOpenPrintCenter()
            }
        )
    }

    if (showFormatPickerDialog) {
        val label = when (formatTargetScope) {
            FormatTargetScope.SELECTION -> state.selectedAddressLabel
            FormatTargetScope.COLUMN -> "Cột ${FormulaEvaluator.colIndexToName(formatTargetIndex)}"
            FormatTargetScope.ROW -> "Hàng ${formatTargetIndex + 1}"
        }
        CellFormatPickerDialog(
            targetLabel = label,
            sampleRawInput = state.selectedCell.rawInput,
            currentFormat = state.selectedCell.formatType,
            onSelectFormat = { fmt ->
                when (formatTargetScope) {
                    FormatTargetScope.SELECTION -> viewModel.applyFormatToSelection(fmt)
                    FormatTargetScope.COLUMN -> viewModel.applyFormatToColumn(formatTargetIndex, fmt)
                    FormatTargetScope.ROW -> viewModel.applyFormatToRow(formatTargetIndex, fmt)
                }
            },
            onDismiss = { showFormatPickerDialog = false }
        )
    }

    if (showRowColAdjustDialog) {
        RowColumnAdjustDialog(
            initialTab = adjustInitialTab,
            sheet = state.activeSheet,
            selectedRow = state.selectedRow,
            selectedCol = state.selectedCol,
            isReadOnly = state.entity?.isReadOnly == true,
            onSetColWidth = { col, w -> viewModel.setColumnWidth(col, w) },
            onAutoFitCol = { col -> viewModel.autoFitColumnWidth(col) },
            onResetColWidth = { col -> viewModel.resetColumnWidth(col) },
            onFormatCol = { col, fmt -> viewModel.applyFormatToColumn(col, fmt) },
            onInsertColLeft = { col -> viewModel.insertColumnAt(col) },
            onInsertColRight = { col -> viewModel.insertColumnAt(col + 1) },
            onDeleteCol = { col -> viewModel.deleteColumnAt(col) },
            onSetRowHeight = { row, h -> viewModel.setRowHeight(row, h) },
            onAutoFitRow = { row -> viewModel.autoFitRowHeight(row) },
            onResetRowHeight = { row -> viewModel.resetRowHeight(row) },
            onFormatRow = { row, fmt -> viewModel.applyFormatToRow(row, fmt) },
            onInsertRowAbove = { row -> viewModel.insertRowAt(row) },
            onInsertRowBelow = { row -> viewModel.insertRowAt(row + 1) },
            onDeleteRow = { row -> viewModel.deleteRowAt(row) },
            onOpenFullFormatPickerForCol = { col ->
                formatTargetScope = FormatTargetScope.COLUMN
                formatTargetIndex = col
                showFormatPickerDialog = true
            },
            onOpenFullFormatPickerForRow = { row ->
                formatTargetScope = FormatTargetScope.ROW
                formatTargetIndex = row
                showFormatPickerDialog = true
            },
            onDismiss = { showRowColAdjustDialog = false }
        )
    }

    if (showUnsavedExitDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedExitDialog = false },
            title = { Text("Lưu bảng tính?") },
            text = { Text("Bảng tính \"${state.workbook.title}\" có thay đổi chưa được lưu.") },
            confirmButton = {
                Button(onClick = {
                    showUnsavedExitDialog = false
                    viewModel.saveWorkbook(exitAfterSave = true) { onBack() }
                }) {
                    Text("Lưu & Thoát")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showUnsavedExitDialog = false
                        onBack()
                    }) {
                        Text("Không lưu")
                    }
                    TextButton(onClick = { showUnsavedExitDialog = false }) {
                        Text("Ở lại")
                    }
                }
            }
        )
    }
}

@Composable
private fun ExcelGridWithSelectionHandles(
    sel: CellSelectionRange,
    selectedAddressLabel: String,
    colStartXFloat: FloatArray,
    rowTopYFloat: FloatArray,
    zoomScale: Float,
    rowHeaderWidth: Dp,
    horizontalScrollState: ScrollState,
    gridListState: LazyListState,
    isSweepActive: Boolean,
    isPinching: Boolean,
    zoomPercentProvider: () -> Int,
    modifier: Modifier = Modifier,
    onCellViewportPositioned: (LayoutCoordinates) -> Unit,
    onRangeUpdate: (Int, Int, Int, Int) -> Unit,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val latestSel by rememberUpdatedState(sel)
    val latestZoom by rememberUpdatedState(zoomScale)
    val latestRowHeaderWidth by rememberUpdatedState(rowHeaderWidth)
    val latestColBounds by rememberUpdatedState(colStartXFloat)
    val latestRowBounds by rememberUpdatedState(rowTopYFloat)
    val latestOnRangeUpdate by rememberUpdatedState(onRangeUpdate)

    var overlayW by remember { mutableFloatStateOf(0f) }
    var overlayH by remember { mutableFloatStateOf(0f) }
    var activeDragKind by remember { mutableStateOf<SelectionHandleKind?>(null) }
    var pointerVpPos by remember { mutableStateOf(Offset.Zero) }
    var grabOffset by remember { mutableStateOf(Offset.Zero) }
    var fixedRow by remember { mutableIntStateOf(0) }
    var fixedCol by remember { mutableIntStateOf(0) }

    fun currentScrollYPx(): Float {
        val fi = gridListState.layoutInfo.visibleItemsInfo.firstOrNull() ?: return 0f
        val rb = latestRowBounds
        val idx = fi.index.coerceIn(0, (rb.size - 2).coerceAtLeast(0))
        return (rb[idx] * latestZoom * density.density - fi.offset).coerceAtLeast(0f)
    }

    fun updateSelectionFromViewportPoint(vpPoint: Offset, prevRow: Int, prevCol: Int): Pair<Int, Int> {
        val scalePx = latestZoom * density.density
        val cb = latestColBounds
        val rb = latestRowBounds
        val ux = ((vpPoint.x + horizontalScrollState.value.toFloat()) / scalePx).coerceIn(0f, cb.last())
        val uy = ((vpPoint.y + currentScrollYPx()) / scalePx).coerceAtLeast(0f).coerceAtMost(rb.last())
        val c = ExcelGridMath.findIndexForCoord(cb, ux)
        val r = ExcelGridMath.findIndexForCoord(rb, uy)
        if (r != prevRow || c != prevCol) {
            latestOnRangeUpdate(fixedRow, fixedCol, r, c)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        return r to c
    }

    val selRectPx by remember(sel, colStartXFloat, rowTopYFloat, zoomScale) {
        derivedStateOf {
            ExcelGridMath.computeSelectionViewportRectPx(
                sel = latestSel,
                colStartXFloat = latestColBounds,
                rowTopYFloat = latestRowBounds,
                zoomScale = latestZoom,
                densityPx = density.density,
                scrollXPx = horizontalScrollState.value.toFloat(),
                scrollYPx = currentScrollYPx()
            )
        }
    }

    // Edge auto-scroll loop while dragging either corner handle near grid edges
    LaunchedEffect(activeDragKind) {
        if (activeDragKind == null) return@LaunchedEffect
        val edgePx = with(density) { 40.dp.toPx() }
        val maxStepPx = with(density) { 18.dp.toPx() }
        var lastR = -1
        var lastC = -1
        while (isActive && activeDragKind != null) {
            val dx = ExcelGridMath.computeEdgeAutoScrollDelta(pointerVpPos.x, overlayW, edgePx, maxStepPx)
            val dy = ExcelGridMath.computeEdgeAutoScrollDelta(pointerVpPos.y, overlayH, edgePx, maxStepPx)
            if (dx != 0f) {
                horizontalScrollState.scrollBy(dx)
            }
            if (dy != 0f) {
                gridListState.scrollBy(dy)
            }
            if (dx != 0f || dy != 0f) {
                val (r, c) = updateSelectionFromViewportPoint(pointerVpPos + grabOffset, lastR, lastC)
                lastR = r
                lastC = c
            }
            delay(16L)
        }
    }

    val handleVisualDiameter = 14.dp
    val handleTouchBoxSize = 36.dp
    val handleTouchHalfPx = with(density) { (handleTouchBoxSize / 2).toPx() }
    val hitRadiusPx = with(density) { 18.dp.toPx() }

    Box(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val rowHeaderPx = with(density) { latestRowHeaderWidth.toPx() }
                val tapX = down.position.x - rowHeaderPx
                val tapY = down.position.y
                if (tapX < 0f) return@awaitEachGesture

                val curRect = ExcelGridMath.computeSelectionViewportRectPx(
                    sel = latestSel,
                    colStartXFloat = latestColBounds,
                    rowTopYFloat = latestRowBounds,
                    zoomScale = latestZoom,
                    densityPx = density.density,
                    scrollXPx = horizontalScrollState.value.toFloat(),
                    scrollYPx = currentScrollYPx()
                )
                val kind = ExcelGridMath.pickNearestHandle(
                    tapX = tapX,
                    tapY = tapY,
                    rect = curRect,
                    hitRadiusPx = hitRadiusPx
                ) ?: return@awaitEachGesture

                down.consume()
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                val norm = latestSel.normalized()
                fixedRow = if (kind == SelectionHandleKind.TOP_LEFT) norm.endRow else norm.startRow
                fixedCol = if (kind == SelectionHandleKind.TOP_LEFT) norm.endCol else norm.startCol
                val cx = if (kind == SelectionHandleKind.TOP_LEFT) curRect.left else curRect.right
                val cy = if (kind == SelectionHandleKind.TOP_LEFT) curRect.top else curRect.bottom
                grabOffset = Offset(cx - tapX, cy - tapY)
                pointerVpPos = Offset(tapX, tapY)
                activeDragKind = kind

                var prevR = if (kind == SelectionHandleKind.TOP_LEFT) norm.startRow else norm.endRow
                var prevC = if (kind == SelectionHandleKind.TOP_LEFT) norm.startCol else norm.endCol
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        ch.consume()
                        val vpPos = Offset(ch.position.x - rowHeaderPx, ch.position.y)
                        pointerVpPos = vpPos
                        val (nr, nc) = updateSelectionFromViewportPoint(vpPos + grabOffset, prevR, prevC)
                        prevR = nr
                        prevC = nc
                    }
                } finally {
                    activeDragKind = null
                }
            }
        }
    ) {
        content()

        // Purely visual overlay (no pointerInput so it never intercepts taps or scrolls)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = rowHeaderWidth)
                .onGloballyPositioned(onCellViewportPositioned)
                .onSizeChanged {
                    overlayW = it.width.toFloat()
                    overlayH = it.height.toFloat()
                }
                .clipToBounds()
        ) {
            val marginPx = handleTouchHalfPx + 12f
            val showTl = selRectPx.left in -marginPx..(overlayW + marginPx) &&
                selRectPx.top in -marginPx..(overlayH + marginPx)
            val showBr = selRectPx.right in -marginPx..(overlayW + marginPx) &&
                selRectPx.bottom in -marginPx..(overlayH + marginPx)

        if (showTl) {
            val tlActive = activeDragKind == SelectionHandleKind.TOP_LEFT
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (selRectPx.left - handleTouchHalfPx).roundToInt(),
                            (selRectPx.top - handleTouchHalfPx).roundToInt()
                        )
                    }
                    .size(handleTouchBoxSize)
                    .testTag("selection_handle_tl"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(if (tlActive) 26.dp else 20.dp)
                        .clip(CircleShape)
                        .background(OfficeEmerald.copy(alpha = if (tlActive) 0.24f else 0.10f))
                )
                Box(
                    modifier = Modifier
                        .size(if (tlActive) 16.dp else handleVisualDiameter)
                        .clip(CircleShape)
                        .background(OfficeEmerald)
                        .border(2.dp, Color.White, CircleShape)
                )
            }
        }

        if (showBr) {
            val brActive = activeDragKind == SelectionHandleKind.BOTTOM_RIGHT
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (selRectPx.right - handleTouchHalfPx).roundToInt(),
                            (selRectPx.bottom - handleTouchHalfPx).roundToInt()
                        )
                    }
                    .size(handleTouchBoxSize)
                    .testTag("selection_handle_br"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(if (brActive) 26.dp else 20.dp)
                        .clip(CircleShape)
                        .background(OfficeEmerald.copy(alpha = if (brActive) 0.24f else 0.10f))
                )
                Box(
                    modifier = Modifier
                        .size(if (brActive) 16.dp else handleVisualDiameter)
                        .clip(CircleShape)
                        .background(OfficeEmerald)
                        .border(2.dp, Color.White, CircleShape)
                )
            }
        }

        if (activeDragKind != null || isSweepActive) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = OfficeEmerald,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
            ) {
                val count = sel.cellCount
                Text(
                    text = "Đang chọn: $selectedAddressLabel ($count ô)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        if (isPinching) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xCC0F172A),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp)
            ) {
                ZoomPercentReadout(
                    prefix = "Thu phóng ",
                    zoomPercentProvider = zoomPercentProvider,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
        }
    }
}

@Composable
private fun ExcelBottomBar(
    sheets: List<String>,
    activeSheetIndex: Int,
    isEditMode: Boolean,
    isReadOnly: Boolean,
    selectedCellBold: Boolean,
    selectedCellWrap: Boolean,
    selectedCellAlign: TextAlignType,
    selectedFormatLabel: String,
    isRangeSelectMode: Boolean,
    isMultiCellSelected: Boolean,
    canMerge: Boolean,
    canUnmerge: Boolean,
    selectedAddressLabel: String,
    zoomPercentProvider: () -> Int,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onResetZoom: () -> Unit,
    onSelectSheet: (Int) -> Unit,
    onAddSheet: () -> Unit,
    onToggleBold: () -> Unit,
    onToggleWrap: () -> Unit,
    onCycleAlign: () -> Unit,
    onOpenFormatPicker: () -> Unit,
    onToggleRangeSelect: () -> Unit,
    onMerge: () -> Unit,
    onUnmerge: () -> Unit,
    onOpenRowColAdjust: () -> Unit,
    onAddRows: () -> Unit,
    onAddCols: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column {
            HorizontalDivider()
            if (isEditMode || isMultiCellSelected || canUnmerge) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isEditMode) {
                        IconButton(
                            onClick = onToggleBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selectedCellBold) OfficeEmerald.copy(alpha = 0.16f) else Color.Transparent)
                                .testTag("excel_bold_btn")
                        ) {
                            Icon(
                                Icons.Rounded.FormatBold,
                                contentDescription = "In đậm",
                                tint = if (selectedCellBold) OfficeEmerald else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = onCycleAlign, modifier = Modifier.testTag("excel_align_btn")) {
                            Icon(
                                imageVector = when (selectedCellAlign) {
                                    TextAlignType.CENTER -> Icons.Rounded.FormatAlignCenter
                                    TextAlignType.RIGHT -> Icons.AutoMirrored.Rounded.FormatAlignRight
                                    else -> Icons.AutoMirrored.Rounded.FormatAlignLeft
                                },
                                contentDescription = "Căn lề"
                            )
                        }
                        IconButton(
                            onClick = onToggleWrap,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selectedCellWrap) OfficeEmerald.copy(alpha = 0.16f) else Color.Transparent)
                                .testTag("excel_wrap_btn")
                        ) {
                            Icon(
                                Icons.Rounded.WrapText,
                                contentDescription = "Xuống dòng tự động",
                                tint = if (selectedCellWrap) OfficeEmerald else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    FilterChip(
                        selected = isRangeSelectMode,
                        onClick = onToggleRangeSelect,
                        leadingIcon = { Icon(Icons.Rounded.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(if (isMultiCellSelected) "Vùng $selectedAddressLabel" else "Chọn nhiều ô") },
                        modifier = Modifier.testTag("excel_range_select_chip")
                    )

                    if (canMerge && !isReadOnly) {
                        FilterChip(
                            selected = true,
                            onClick = onMerge,
                            leadingIcon = { Icon(Icons.Rounded.CallMerge, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Gộp ô") },
                            modifier = Modifier.testTag("excel_merge_chip")
                        )
                    }

                    if (canUnmerge && !isReadOnly) {
                        FilterChip(
                            selected = false,
                            onClick = onUnmerge,
                            leadingIcon = { Icon(Icons.Rounded.CallSplit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Bỏ gộp") },
                            modifier = Modifier.testTag("excel_unmerge_chip")
                        )
                    }

                    if (!isReadOnly) {
                        FilterChip(
                            selected = false,
                            onClick = onOpenFormatPicker,
                            leadingIcon = { Icon(Icons.Rounded.AttachMoney, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Định dạng: $selectedFormatLabel") },
                            modifier = Modifier.testTag("excel_format_btn")
                        )
                    }

                    if (isEditMode) {
                        FilterChip(
                            selected = false,
                            onClick = onOpenRowColAdjust,
                            leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Hàng / Cột") },
                            modifier = Modifier.testTag("excel_row_col_chip")
                        )
                        FilterChip(
                            selected = false,
                            onClick = onAddRows,
                            label = { Text("+5 Hàng") }
                        )
                        FilterChip(
                            selected = false,
                            onClick = onAddCols,
                            label = { Text("+2 Cột") }
                        )
                    }
                }
                HorizontalDivider()
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sheets.forEachIndexed { idx, name ->
                        FilterChip(
                            selected = idx == activeSheetIndex,
                            onClick = { onSelectSheet(idx) },
                            label = { Text(name) },
                            modifier = Modifier.testTag("excel_sheet_tab_$idx")
                        )
                    }
                    if (isEditMode) {
                        IconButton(
                            onClick = onAddSheet,
                            modifier = Modifier.testTag("excel_add_sheet_btn")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Thêm trang tính")
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onZoomOut,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("excel_zoom_out_btn")
                    ) {
                        Icon(Icons.Rounded.ZoomOut, contentDescription = "Thu nhỏ", modifier = Modifier.size(18.dp))
                    }
                    TextButton(
                        onClick = onResetZoom,
                        modifier = Modifier.testTag("excel_zoom_reset_btn")
                    ) {
                        ZoomPercentReadout(
                            zoomPercentProvider = zoomPercentProvider,
                            color = OfficeEmerald
                        )
                    }
                    IconButton(
                        onClick = onZoomIn,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("excel_zoom_in_btn")
                    ) {
                        Icon(Icons.Rounded.ZoomIn, contentDescription = "Phóng to", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
