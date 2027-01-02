package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import com.example.ui.theme.OfficeIcons as Icons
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.GeminiDocumentTask
import com.example.ai.SpeechReader
import com.example.data.local.PrinterEntity
import com.example.domain.model.DocType
import com.example.domain.model.ExportFormat
import com.example.domain.model.PaperSizeOption
import com.example.domain.model.ParagraphStyleType
import com.example.domain.model.TextAlignType
import com.example.domain.model.WordBlock
import com.example.domain.model.WordImage
import com.example.domain.model.WordParagraph
import com.example.domain.model.WordTable
import com.example.domain.model.WordTableCell
import com.example.engine.PdfExporter
import com.example.ui.components.AiTranslateResultDialog
import com.example.ui.components.ExportDocumentDialog
import com.example.ui.components.FocalZoomTransform
import com.example.ui.components.OfficeTextToolbarController
import com.example.ui.components.PrintPreviewDialog
import com.example.ui.components.VisibleListItemSpan
import com.example.ui.components.WordTextToolbarOverlay
import com.example.ui.components.ZoomMath
import com.example.ui.components.ZoomPercentReadout
import com.example.ui.components.mapPcFontFamily
import com.example.ui.components.parseHexColorOrNull
import com.example.ui.components.twoFingerPinchZoom
import com.example.ui.theme.OfficeBlue
import com.example.ui.viewmodel.WordEditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val WORD_MIN_ZOOM = 0.35f
private const val WORD_MAX_ZOOM = 3.0f
private val PaperWhite = Color(0xFFFFFFFF)
private val PaperInk = Color(0xFF111827)

private enum class WordTranslateMode {
    NONE,
    TRANSLATE_SELECTION,
    TRANSLATE_DOC,
    GEMINI_TRANSLATE_SELECTION,
    GEMINI_TRANSLATE_DOC,
    GEMINI_SUMMARIZE_DOC,
    GEMINI_POLISH_DOC,
    GEMINI_EXPLAIN_SELECTION
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordEditorScreen(
    docId: String,
    savedPrinters: List<PrinterEntity>,
    defaultPaperSize: PaperSizeOption,
    onBack: () -> Unit,
    onOpenPrintCenter: () -> Unit,
    startInEditMode: Boolean? = null,
    viewModel: WordEditorViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showExportDialog by remember { mutableStateOf(false) }
    var showPrintDialog by remember { mutableStateOf(false) }
    var showUnsavedExitDialog by remember { mutableStateOf(false) }
    var pendingExportFormat by remember { mutableStateOf(ExportFormat.PDF) }
    var overflowMenu by remember { mutableStateOf(false) }
    var geminiMenu by remember { mutableStateOf(false) }

    var zoomScale by remember { mutableFloatStateOf(1.0f) }
    var focalZoom by remember { mutableStateOf(FocalZoomTransform.Identity) }
    var isPinching by remember { mutableStateOf(false) }
    var zoomAnimJob by remember { mutableStateOf<Job?>(null) }
    var viewportWidthPx by remember { mutableFloatStateOf(1080f) }
    var viewportHeightPx by remember { mutableFloatStateOf(1600f) }
    val horizontalScrollState = rememberScrollState()
    val listState = rememberLazyListState()
    var commitWordZoomCallback by remember { mutableStateOf<((Float, Float, Float) -> Unit)?>(null) }

    fun animateZoomTo(targetRaw: Float, focal: Offset? = null) {
        val target = targetRaw.coerceIn(WORD_MIN_ZOOM, WORD_MAX_ZOOM)
        zoomAnimJob?.cancel()
        zoomAnimJob = scope.launch {
            isPinching = true
            val startScale = (zoomScale * focalZoom.previewScale).coerceIn(WORD_MIN_ZOOM, WORD_MAX_ZOOM)
            val anim = Animatable(startScale)
            val cx = (focal?.x ?: (viewportWidthPx * 0.5f)).coerceIn(40f, viewportWidthPx.coerceAtLeast(120f))
            val cy = (focal?.y ?: (viewportHeightPx * 0.45f)).coerceIn(40f, viewportHeightPx.coerceAtLeast(160f))
            val startTx = focalZoom.tx
            val startTy = focalZoom.ty
            val ratioEnd = if (startScale > 0f) target / startScale else 1f
            val targetTx = cx + (startTx - cx) * ratioEnd
            val targetTy = cy + (startTy - cy) * ratioEnd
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
                val settle = commitWordZoomCallback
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

    var showSearchBar by remember { mutableStateOf(false) }
    var translateMode by remember { mutableStateOf(WordTranslateMode.NONE) }
    var selectedSourceText by remember { mutableStateOf("") }

    val textToolbarController = remember { OfficeTextToolbarController() }
    val speechReader = remember(context) { SpeechReader(context) }

    DisposableEffect(Unit) {
        onDispose {
            speechReader.release()
        }
    }

    var pendingExitAfterSave by remember { mutableStateOf(false) }

    val saveLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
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
            viewModel.exportToUri(uri, pendingExportFormat)
        }
    }

    LaunchedEffect(docId, startInEditMode) {
        viewModel.loadDocument(docId, startInEditMode)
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
        if (state.hasUnsavedChanges) {
            showUnsavedExitDialog = true
        } else {
            onBack()
        }
    }

    BackHandler { handleBack() }

    val selectedParagraph = remember(state.document.blocks, state.selectedBlockId) {
        state.document.blocks
            .filterIsInstance<WordBlock.Paragraph>()
            .firstOrNull { it.id == state.selectedBlockId }
            ?.paragraph
    }

    CompositionLocalProvider(LocalTextToolbar provides textToolbarController) {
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
                                modifier = Modifier.testTag("word_back_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại")
                            }
                        },
                        title = {
                            Column {
                                Text(
                                    text = state.document.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val statusLabel = buildString {
                                    append(if (state.isEditMode) "Đang sửa" else "Xem chuẩn PC")
                                    if (state.hasUnsavedChanges) append(" • Chưa lưu")
                                }
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (state.hasUnsavedChanges) OfficeBlue else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        actions = {
                            if (state.isEditMode) {
                                IconButton(
                                    onClick = { viewModel.undo() },
                                    enabled = state.canUndo,
                                    modifier = Modifier.testTag("word_undo_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Hoàn tác")
                                }
                                IconButton(
                                    onClick = { viewModel.redo() },
                                    enabled = state.canRedo,
                                    modifier = Modifier.testTag("word_redo_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Làm lại")
                                }
                            }
                            Box {
                                IconButton(
                                    onClick = { geminiMenu = true },
                                    modifier = Modifier.testTag("word_gemini_ai_button")
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = "Trợ lý Gemini AI")
                                }
                                DropdownMenu(
                                    expanded = geminiMenu,
                                    onDismissRequest = { geminiMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Dịch thông minh (Gemini AI)") },
                                        leadingIcon = { Icon(Icons.Rounded.Translate, contentDescription = null) },
                                        onClick = {
                                            geminiMenu = false
                                            translateMode = WordTranslateMode.GEMINI_TRANSLATE_DOC
                                            selectedSourceText = ""
                                            viewModel.runGeminiOnWholeDocument(GeminiDocumentTask.TRANSLATE)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Tóm tắt tài liệu (Gemini AI)") },
                                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                                        onClick = {
                                            geminiMenu = false
                                            translateMode = WordTranslateMode.GEMINI_SUMMARIZE_DOC
                                            selectedSourceText = ""
                                            viewModel.runGeminiOnWholeDocument(GeminiDocumentTask.SUMMARIZE)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Chuẩn hóa văn phong (Gemini AI)") },
                                        leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null) },
                                        onClick = {
                                            geminiMenu = false
                                            translateMode = WordTranslateMode.GEMINI_POLISH_DOC
                                            selectedSourceText = ""
                                            viewModel.runGeminiOnWholeDocument(GeminiDocumentTask.POLISH)
                                        }
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    translateMode = WordTranslateMode.TRANSLATE_DOC
                                    selectedSourceText = ""
                                    viewModel.translateWholeDocument()
                                },
                                modifier = Modifier.testTag("word_translate_button")
                            ) {
                                Icon(Icons.Rounded.Translate, contentDescription = "Dịch Anh ↔ Việt")
                            }
                            IconButton(
                                onClick = {
                                    textToolbarController.hide()
                                    viewModel.toggleEditMode()
                                },
                                modifier = Modifier.testTag("word_mode_toggle_button")
                            ) {
                                Icon(
                                    imageVector = if (state.isEditMode) Icons.Rounded.Visibility else Icons.Rounded.Edit,
                                    contentDescription = if (state.isEditMode) "Chế độ xem chuẩn PC" else "Chế độ sửa"
                                )
                            }
                            IconButton(
                                onClick = { viewModel.saveDocument() },
                                enabled = !state.isSaving,
                                modifier = Modifier.testTag("word_save_button")
                            ) {
                                Icon(
                                    Icons.Rounded.Save,
                                    contentDescription = "Lưu tài liệu",
                                    tint = if (state.hasUnsavedChanges) OfficeBlue else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { overflowMenu = true },
                                    modifier = Modifier.testTag("word_more_button")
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
                                        text = { Text("Tìm kiếm trong tài liệu") },
                                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                        onClick = { overflowMenu = false; showSearchBar = !showSearchBar }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Dịch tài liệu (Anh ↔ Việt)") },
                                        leadingIcon = { Icon(Icons.Rounded.Translate, contentDescription = null) },
                                        onClick = {
                                            overflowMenu = false
                                            translateMode = WordTranslateMode.TRANSLATE_DOC
                                            selectedSourceText = ""
                                            viewModel.translateWholeDocument()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("In trực tiếp") },
                                        leadingIcon = { Icon(Icons.Rounded.LocalPrintshop, contentDescription = null) },
                                        onClick = { overflowMenu = false; showPrintDialog = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Xuất / Chia sẻ (.docx, .pdf, .txt)") },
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
                        WordBottomBar(
                            isEditMode = state.isEditMode,
                            selectedParagraph = selectedParagraph,
                            wordCount = state.wordCount,
                            charCount = state.charCount,
                            zoomPercentProvider = {
                                ((zoomScale * focalZoom.previewScale).coerceIn(WORD_MIN_ZOOM, WORD_MAX_ZOOM) * 100f).roundToInt()
                            },
                            onZoomOut = { animateZoomTo(zoomScale * focalZoom.previewScale - 0.15f) },
                            onZoomIn = { animateZoomTo(zoomScale * focalZoom.previewScale + 0.15f) },
                            onResetZoom = { animateZoomTo(1.0f) },
                            canDeleteBlock = state.document.blocks.size > 1,
                            onStyleChange = viewModel::setSelectedStyle,
                            onToggleBold = viewModel::toggleSelectedBold,
                            onToggleItalic = viewModel::toggleSelectedItalic,
                            onToggleUnderline = viewModel::toggleSelectedUnderline,
                            onAlignChange = viewModel::setSelectedAlign,
                            onFontDelta = viewModel::adjustSelectedFontSize,
                            onAddParagraph = { viewModel.addParagraphAfterSelected(ParagraphStyleType.NORMAL) },
                            onAddTable = viewModel::addTableAfterSelected,
                            onDeleteSelected = {
                                state.selectedBlockId?.let(viewModel::deleteBlock)
                            }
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
                            CircularProgressIndicator()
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
                            if (showSearchBar || state.searchQuery.isNotBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    tonalElevation = 2.dp
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = state.searchQuery,
                                            onValueChange = viewModel::setSearchQuery,
                                            singleLine = true,
                                            placeholder = { Text("Tìm từ hoặc cụm từ...") },
                                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                            trailingIcon = {
                                                IconButton(onClick = {
                                                    viewModel.setSearchQuery("")
                                                    showSearchBar = false
                                                }) {
                                                    Icon(Icons.Rounded.Close, contentDescription = "Đóng tìm kiếm")
                                                }
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("word_search_input")
                                        )
                                    }
                                }
                                HorizontalDivider()
                            }

                            BoxWithConstraints(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.background)
                                    .clipToBounds()
                                    .onSizeChanged {
                                        viewportWidthPx = it.width.toFloat().coerceAtLeast(1f)
                                        viewportHeightPx = it.height.toFloat().coerceAtLeast(1f)
                                    }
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
                                                minZoom = WORD_MIN_ZOOM,
                                                maxZoom = WORD_MAX_ZOOM,
                                                viewportWidthPx = viewportWidthPx,
                                                viewportHeightPx = viewportHeightPx
                                            )
                                        },
                                        onPinchEnd = {
                                            isPinching = false
                                            val target = (zoomScale * focalZoom.previewScale).coerceIn(WORD_MIN_ZOOM, WORD_MAX_ZOOM)
                                            val commit = commitWordZoomCallback
                                            if (commit != null) {
                                                commit(target, focalZoom.tx, focalZoom.ty)
                                            } else {
                                                focalZoom = FocalZoomTransform.Identity
                                                zoomScale = target
                                            }
                                        }
                                    )
                                    .pointerInput(state.isEditMode) {
                                        if (!state.isEditMode) {
                                            detectTapGestures(
                                                onDoubleTap = { tapOffset ->
                                                    val curEffective = zoomScale * focalZoom.previewScale
                                                    animateZoomTo(
                                                        targetRaw = if (curEffective > 1.25f) 1.0f else 1.75f,
                                                        focal = tapOffset
                                                    )
                                                }
                                            )
                                        }
                                    }
                            ) {
                                val pageSetup = state.document.pageSetup
                                val viewportWidthDp = (maxWidth - 10.dp).coerceAtLeast(240.dp).coerceAtMost(860.dp)
                                val pageWidthDp = viewportWidthDp * zoomScale
                                val pageScale = if (state.isEditMode) {
                                    zoomScale
                                } else {
                                    (pageWidthDp.value / pageSetup.pageWidthPt.coerceAtLeast(360f))
                                }

                                val commitWordZoom: (Float, Float, Float) -> Unit = { targetZoom, tx, ty ->
                                    val committed = targetZoom.coerceIn(WORD_MIN_ZOOM, WORD_MAX_ZOOM)
                                    val oldZoom = zoomScale
                                    val factor = if (oldZoom > 0f) committed / oldZoom else 1f
                                    val oldContentW = with(density) { (viewportWidthDp * oldZoom + 10.dp).toPx() }
                                    val newContentW = with(density) { (viewportWidthDp * committed + 10.dp).toPx() }
                                    val newScrollX = ZoomMath.settleCenteredHorizontalScrollPx(
                                        oldScrollPx = horizontalScrollState.value.toFloat(),
                                        viewportWidthPx = viewportWidthPx,
                                        oldContentWidthPx = oldContentW,
                                        newContentWidthPx = newContentW,
                                        scaleFactor = factor,
                                        translationXPx = tx
                                    )
                                    val visibleSpans = listState.layoutInfo.visibleItemsInfo.map {
                                        VisibleListItemSpan(it.index, it.offset, it.size)
                                    }
                                    val anchor = ZoomMath.settleVerticalListAnchor(
                                        visibleItems = visibleSpans,
                                        fallbackIndex = listState.firstVisibleItemIndex,
                                        fallbackOffsetPx = listState.firstVisibleItemScrollOffset,
                                        scaleFactor = factor,
                                        translationYPx = ty
                                    )
                                    focalZoom = FocalZoomTransform.Identity
                                    zoomScale = committed
                                    scope.launch {
                                        horizontalScrollState.scrollTo(newScrollX)
                                        listState.scrollToItem(anchor.index, anchor.offsetPx)
                                        if (kotlin.math.abs(anchor.residualDeltaPx) > 0.5f) {
                                            listState.scrollBy(anchor.residualDeltaPx)
                                        }
                                    }
                                }
                                commitWordZoomCallback = commitWordZoom

                                val marginLeftDp = if (state.isEditMode) 16.dp * zoomScale else (pageSetup.marginLeftPt * pageScale).dp
                                val marginRightDp = if (state.isEditMode) 16.dp * zoomScale else (pageSetup.marginRightPt * pageScale).dp
                                val marginTopDp = if (state.isEditMode) 16.dp * zoomScale else (pageSetup.marginTopPt * pageScale).dp
                                val marginBottomDp = if (state.isEditMode) 20.dp * zoomScale else (pageSetup.marginBottomPt * pageScale).dp
                                val maxImgWidthDp = (pageWidthDp - marginLeftDp - marginRightDp).value.coerceAtLeast(80f)

                                val renderItems = remember(state.document.blocks) {
                                    buildWordRenderItems(state.document.blocks)
                                }

                                val paperListContent: @Composable () -> Unit = {
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier
                                            .width(pageWidthDp + 10.dp)
                                            .fillMaxSize(),
                                        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        item(key = "paper_top", contentType = "paper_cap") {
                                            Box(
                                                modifier = Modifier
                                                    .width(pageWidthDp)
                                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                                    .background(PaperWhite)
                                                    .padding(
                                                        start = marginLeftDp,
                                                        end = marginRightDp,
                                                        top = marginTopDp
                                                    )
                                            ) {
                                                if (state.document.headerText.isNotBlank()) {
                                                    Text(
                                                        text = state.document.headerText,
                                                        fontSize = (9f * pageScale).coerceIn(5f, 22f).sp,
                                                        color = Color(0xFF64748B),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(bottom = (10f * pageScale).dp),
                                                        textAlign = TextAlign.End
                                                    )
                                                } else {
                                                    Spacer(Modifier.height(1.dp))
                                                }
                                            }
                                        }

                                        items(
                                            items = renderItems,
                                            key = { it.key },
                                            contentType = { item ->
                                                when (item) {
                                                    is WordRenderItem.ParagraphItem -> if (state.isEditMode) "p_edit" else "p_view"
                                                    is WordRenderItem.TableBandItem -> "table_band"
                                                    is WordRenderItem.ImageItem -> "image"
                                                }
                                            }
                                        ) { item ->
                                            val isSelected = item.blockId == state.selectedBlockId
                                            Box(
                                                modifier = Modifier
                                                    .width(pageWidthDp)
                                                    .background(PaperWhite)
                                                    .padding(start = marginLeftDp, end = marginRightDp)
                                            ) {
                                                when (item) {
                                                    is WordRenderItem.ParagraphItem -> {
                                                        WordParagraphItem(
                                                            paragraph = item.paragraph,
                                                            pageScale = pageScale,
                                                            isSelected = isSelected,
                                                            isEditMode = state.isEditMode,
                                                            highlightQuery = state.searchQuery,
                                                            onFocusOrClick = { viewModel.selectBlock(item.blockId) },
                                                            onTextChange = { viewModel.updateParagraphText(item.blockId, it) }
                                                        )
                                                    }
                                                    is WordRenderItem.TableBandItem -> {
                                                        WordTableItem(
                                                            table = item.table,
                                                            pageScale = pageScale,
                                                            isSelected = isSelected,
                                                            isEditMode = state.isEditMode,
                                                            onSelect = { viewModel.selectBlock(item.blockId) },
                                                            onCellChange = { r, c, v ->
                                                                viewModel.updateTableCell(item.blockId, item.rowOffset + r, c, v)
                                                            },
                                                            onAddRow = { viewModel.addTableRow(item.blockId) },
                                                            bandRowsOverride = item.bandRows,
                                                            rowOffset = item.rowOffset,
                                                            maxColsOverride = item.maxCols,
                                                            normWeightsOverride = item.normWeights,
                                                            isFirstBand = item.isFirstBand,
                                                            isLastBand = item.isLastBand,
                                                            hasPrevBandBottomBorder = item.hasPrevBandBottomBorder
                                                        )
                                                    }
                                                    is WordRenderItem.ImageItem -> {
                                                        WordImageItem(
                                                            image = item.image,
                                                            pageScale = pageScale,
                                                            maxContentWidthDp = maxImgWidthDp
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        item(key = "paper_bottom", contentType = "paper_cap") {
                                            Column(
                                                modifier = Modifier
                                                    .width(pageWidthDp)
                                                    .clip(RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp))
                                                    .background(PaperWhite)
                                                    .padding(
                                                        start = marginLeftDp,
                                                        end = marginRightDp,
                                                        bottom = marginBottomDp
                                                    )
                                            ) {
                                                if (state.document.footerText.isNotBlank()) {
                                                    Spacer(Modifier.height((16f * pageScale).dp))
                                                    HorizontalDivider(color = Color(0xFFE2E8F0))
                                                    Spacer(Modifier.height((4f * pageScale).dp))
                                                    Text(
                                                        text = state.document.footerText,
                                                        fontSize = (9f * pageScale).coerceIn(5f, 22f).sp,
                                                        color = Color(0xFF64748B),
                                                        modifier = Modifier.fillMaxWidth(),
                                                        textAlign = TextAlign.Center
                                                    )
                                                }
                                                Spacer(Modifier.height(28.dp))
                                            }
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val fz = focalZoom
                                            scaleX = fz.previewScale
                                            scaleY = fz.previewScale
                                            translationX = fz.tx
                                            translationY = fz.ty
                                            transformOrigin = TransformOrigin(0f, 0f)
                                        }
                                        .horizontalScroll(horizontalScrollState, enabled = zoomScale > 1.02f),
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    if (!state.isEditMode) {
                                        SelectionContainer {
                                            paperListContent()
                                        }
                                    } else {
                                        paperListContent()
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
                                            zoomPercentProvider = {
                                                ((zoomScale * focalZoom.previewScale).coerceIn(WORD_MIN_ZOOM, WORD_MAX_ZOOM) * 100f).roundToInt()
                                            },
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            WordTextToolbarOverlay(
                controller = textToolbarController,
                isEditMode = state.isEditMode,
                onTranslateText = { selected ->
                    selectedSourceText = selected
                    translateMode = WordTranslateMode.TRANSLATE_SELECTION
                    viewModel.translateText(selected)
                },
                onSearchInDoc = { selected ->
                    val q = selected.trim().take(60)
                    viewModel.setSearchQuery(q)
                    showSearchBar = true
                },
                onReadAloud = { selected ->
                    speechReader.speak(selected)
                },
                onExplainWithGemini = { selected ->
                    selectedSourceText = selected
                    translateMode = WordTranslateMode.GEMINI_EXPLAIN_SELECTION
                    viewModel.runGeminiOnText(selected, GeminiDocumentTask.EXPLAIN)
                }
            )
        }
    }

    if (showExportDialog) {
        ExportDocumentDialog(
            docType = DocType.WORD,
            onDismiss = { showExportDialog = false },
            onExportSaveToDevice = { format ->
                pendingExportFormat = format
                showExportDialog = false
                createExportLauncher.launch("${state.document.title}.${format.extension}")
            },
            onShareOffline = { format ->
                showExportDialog = false
                viewModel.shareOffline(context, format)
            }
        )
    }

    if (showPrintDialog) {
        PrintPreviewDialog(
            docTitle = state.document.title,
            docType = DocType.WORD,
            defaultLandscape = false,
            defaultPaperSize = defaultPaperSize,
            savedPrinters = savedPrinters,
            previewPdfProvider = { opts ->
                withContext(Dispatchers.IO) {
                    PdfExporter.exportWordToPdfBytesWithRange(context, state.document, opts)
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

    if (translateMode != WordTranslateMode.NONE) {
        val isGeminiMode = translateMode != WordTranslateMode.TRANSLATE_SELECTION &&
            translateMode != WordTranslateMode.TRANSLATE_DOC
        val showLangChips = translateMode in setOf(
            WordTranslateMode.TRANSLATE_SELECTION,
            WordTranslateMode.TRANSLATE_DOC,
            WordTranslateMode.GEMINI_TRANSLATE_SELECTION,
            WordTranslateMode.GEMINI_TRANSLATE_DOC
        )
        AiTranslateResultDialog(
            title = when (translateMode) {
                WordTranslateMode.TRANSLATE_SELECTION -> "Dịch đoạn văn (Anh ↔ Việt)"
                WordTranslateMode.TRANSLATE_DOC -> "Dịch tài liệu (Anh ↔ Việt)"
                WordTranslateMode.GEMINI_TRANSLATE_SELECTION -> "Dịch đoạn văn (Gemini AI)"
                WordTranslateMode.GEMINI_TRANSLATE_DOC -> "Dịch thông minh (Gemini AI)"
                WordTranslateMode.GEMINI_SUMMARIZE_DOC -> "Tóm tắt tài liệu (Gemini AI)"
                WordTranslateMode.GEMINI_POLISH_DOC -> "Chuẩn hóa văn phong (Gemini AI)"
                WordTranslateMode.GEMINI_EXPLAIN_SELECTION -> "Phân tích đoạn văn (Gemini AI)"
                WordTranslateMode.NONE -> ""
            },
            sourcePreview = selectedSourceText.ifBlank { null },
            selectedTarget = state.targetLanguage,
            showLanguageSelector = showLangChips,
            aiState = state.aiState,
            canApplyToDocument = state.entity?.isReadOnly == false,
            applyButtonLabel = "Chèn vào tài liệu",
            headerIcon = if (isGeminiMode) Icons.Rounded.AutoAwesome else Icons.Rounded.Translate,
            loadingMessage = if (isGeminiMode) {
                "Đang xử lý bằng Gemini AI..."
            } else {
                "Đang dịch ngoại tuyến Anh ↔ Việt..."
            },
            onSelectLanguage = { lang ->
                viewModel.setTargetLanguage(lang)
                when (translateMode) {
                    WordTranslateMode.TRANSLATE_SELECTION -> viewModel.translateText(selectedSourceText, lang)
                    WordTranslateMode.TRANSLATE_DOC -> viewModel.translateWholeDocument(lang)
                    WordTranslateMode.GEMINI_TRANSLATE_SELECTION ->
                        viewModel.runGeminiOnText(selectedSourceText, GeminiDocumentTask.TRANSLATE, lang)
                    WordTranslateMode.GEMINI_TRANSLATE_DOC ->
                        viewModel.runGeminiOnWholeDocument(GeminiDocumentTask.TRANSLATE, lang)
                    else -> Unit
                }
            },
            onRetry = {
                when (translateMode) {
                    WordTranslateMode.TRANSLATE_SELECTION -> viewModel.translateText(selectedSourceText, state.targetLanguage)
                    WordTranslateMode.TRANSLATE_DOC -> viewModel.translateWholeDocument(state.targetLanguage)
                    WordTranslateMode.GEMINI_TRANSLATE_SELECTION ->
                        viewModel.runGeminiOnText(selectedSourceText, GeminiDocumentTask.TRANSLATE, state.targetLanguage)
                    WordTranslateMode.GEMINI_TRANSLATE_DOC ->
                        viewModel.runGeminiOnWholeDocument(GeminiDocumentTask.TRANSLATE, state.targetLanguage)
                    WordTranslateMode.GEMINI_SUMMARIZE_DOC ->
                        viewModel.runGeminiOnWholeDocument(GeminiDocumentTask.SUMMARIZE)
                    WordTranslateMode.GEMINI_POLISH_DOC ->
                        viewModel.runGeminiOnWholeDocument(GeminiDocumentTask.POLISH)
                    WordTranslateMode.GEMINI_EXPLAIN_SELECTION ->
                        viewModel.runGeminiOnText(selectedSourceText, GeminiDocumentTask.EXPLAIN)
                    WordTranslateMode.NONE -> Unit
                }
            },
            onReadAloud = { text -> speechReader.speak(text) },
            onApplyToDocument = { translated ->
                viewModel.insertTranslatedParagraphs(translated)
            },
            onDismiss = {
                speechReader.stop()
                viewModel.resetAiState()
                translateMode = WordTranslateMode.NONE
            }
        )
    }

    if (showUnsavedExitDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedExitDialog = false },
            title = { Text("Lưu thay đổi?") },
            text = { Text("Tài liệu \"${state.document.title}\" có nội dung chưa được lưu.") },
            confirmButton = {
                Button(onClick = {
                    showUnsavedExitDialog = false
                    viewModel.saveDocument(exitAfterSave = true) { onBack() }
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
private fun WordParagraphItem(
    paragraph: WordParagraph,
    pageScale: Float,
    isSelected: Boolean,
    isEditMode: Boolean,
    highlightQuery: String,
    onFocusOrClick: () -> Unit,
    onTextChange: (String) -> Unit
) {
    val textAlign = when (paragraph.align) {
        TextAlignType.CENTER -> TextAlign.Center
        TextAlignType.RIGHT -> TextAlign.End
        TextAlignType.JUSTIFY -> TextAlign.Justify
        TextAlignType.LEFT -> TextAlign.Start
    }
    val effectiveSize = (paragraph.fontSizeSp.toFloat() * pageScale).coerceIn(4f, 68f)
    val baseColor = parseHexColorOrNull(paragraph.textColorHex) ?: PaperInk
    val baseFont = mapPcFontFamily(paragraph.fontFamily)
    val paraBg = parseHexColorOrNull(paragraph.backgroundHex)
    val bottomBorder = parseHexColorOrNull(paragraph.bottomBorderHex)

    val style = TextStyle(
        fontFamily = baseFont,
        fontSize = effectiveSize.sp,
        fontWeight = if (paragraph.isBold || paragraph.style == ParagraphStyleType.HEADING_1 || paragraph.style == ParagraphStyleType.HEADING_2) {
            FontWeight.Bold
        } else {
            FontWeight.Normal
        },
        fontStyle = if (paragraph.isItalic) FontStyle.Italic else FontStyle.Normal,
        textDecoration = if (paragraph.isUnderline) TextDecoration.Underline else TextDecoration.None,
        color = baseColor,
        textAlign = textAlign,
        lineHeight = (effectiveSize * paragraph.lineSpacingMult).sp
    )

    val spacingBefore = (paragraph.spacingBeforePt * pageScale).coerceAtLeast(0f).dp
    val spacingAfter = (paragraph.spacingAfterPt * pageScale).coerceAtLeast(0f).dp
    val indentLeft = (paragraph.indentLeftPt * pageScale).coerceIn(0f, 160f).dp

    val containerMod = Modifier
        .fillMaxWidth()
        .padding(top = spacingBefore, bottom = spacingAfter, start = indentLeft)
        .then(
            if (paraBg != null) Modifier.background(paraBg, RoundedCornerShape(3.dp))
            else Modifier
        )
        .then(
            if (isEditMode && isSelected) Modifier.background(OfficeBlue.copy(alpha = 0.08f), RoundedCornerShape(4.dp))
            else Modifier
        )
        .then(
            if (bottomBorder != null) {
                Modifier
                    .drawBehind {
                        drawLine(
                            color = bottomBorder,
                            start = Offset(0f, size.height),
                            end = Offset(size.width, size.height),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    .padding(bottom = (3f * pageScale).dp)
            } else Modifier
        )
        .then(
            if (isEditMode) Modifier.clickable { onFocusOrClick() } else Modifier
        )
        .padding(horizontal = if (isEditMode) 4.dp else 0.dp, vertical = if (isEditMode) 2.dp else 0.dp)

    val marker = paragraph.listMarker ?: if (paragraph.style == ParagraphStyleType.BULLET) "•" else null

    Row(modifier = containerMod, verticalAlignment = Alignment.Top) {
        if (marker != null) {
            Text(
                text = marker,
                style = style,
                modifier = Modifier.padding(end = (6f * pageScale).coerceAtLeast(3f).dp)
            )
        }
        if (isEditMode) {
            BasicTextField(
                value = paragraph.text,
                onValueChange = onTextChange,
                textStyle = style,
                cursorBrush = SolidColor(OfficeBlue),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { if (it.isFocused) onFocusOrClick() }
                    .testTag("word_paragraph_input_${paragraph.id}"),
                decorationBox = { inner ->
                    Box {
                        if (paragraph.text.isEmpty()) {
                            Text(
                                text = when (paragraph.style) {
                                    ParagraphStyleType.HEADING_1 -> "Nhập tiêu đề lớn..."
                                    ParagraphStyleType.HEADING_2 -> "Nhập tiêu đề mục..."
                                    ParagraphStyleType.BULLET -> "Nhập mục danh sách..."
                                    ParagraphStyleType.NORMAL -> "Chạm để nhập nội dung..."
                                },
                                style = style.copy(color = Color(0xFF94A3B8))
                            )
                        }
                        inner()
                    }
                }
            )
        } else {
            val annotated: AnnotatedString = remember(paragraph, pageScale, highlightQuery) {
                val query = highlightQuery.trim()
                buildAnnotatedString {
                    val runs = paragraph.effectiveRuns()
                    if (runs.isEmpty() || runs.all { it.text.isEmpty() }) {
                        append(" ")
                    } else {
                        runs.forEach { run ->
                            val runSize = ((run.fontSizePt ?: paragraph.fontSizeSp.toFloat()) * pageScale).coerceIn(4f, 68f)
                            val deco = when {
                                run.isUnderline && run.isStrikethrough -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                                run.isUnderline -> TextDecoration.Underline
                                run.isStrikethrough -> TextDecoration.LineThrough
                                else -> TextDecoration.None
                            }
                            val baseSpan = SpanStyle(
                                fontFamily = mapPcFontFamily(run.fontFamily ?: paragraph.fontFamily),
                                fontSize = (if (run.isSuperscript || run.isSubscript) runSize * 0.72f else runSize).sp,
                                fontWeight = if (run.isBold) FontWeight.Bold else FontWeight.Normal,
                                fontStyle = if (run.isItalic) FontStyle.Italic else FontStyle.Normal,
                                textDecoration = deco,
                                color = parseHexColorOrNull(run.colorHex) ?: baseColor,
                                background = parseHexColorOrNull(run.highlightHex) ?: Color.Unspecified,
                                baselineShift = when {
                                    run.isSuperscript -> BaselineShift.Superscript
                                    run.isSubscript -> BaselineShift.Subscript
                                    else -> BaselineShift.None
                                }
                            )
                            if (query.isNotEmpty()) {
                                val text = run.text
                                var cursor = 0
                                while (cursor < text.length) {
                                    val matchIdx = text.indexOf(query, startIndex = cursor, ignoreCase = true)
                                    if (matchIdx < 0) {
                                        withStyle(baseSpan) { append(text.substring(cursor)) }
                                        break
                                    }
                                    if (matchIdx > cursor) {
                                        withStyle(baseSpan) { append(text.substring(cursor, matchIdx)) }
                                    }
                                    withStyle(baseSpan.copy(background = Color(0xFFFEF08A))) {
                                        append(text.substring(matchIdx, matchIdx + query.length))
                                    }
                                    cursor = matchIdx + query.length
                                }
                            } else {
                                withStyle(baseSpan) { append(run.text) }
                            }
                        }
                    }
                }
            }
            Text(
                text = annotated,
                style = style.copy(textAlign = textAlign),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

private sealed interface WordRenderItem {
    val key: String
    val blockId: String

    data class ParagraphItem(
        override val key: String,
        override val blockId: String,
        val paragraph: WordParagraph
    ) : WordRenderItem

    data class TableBandItem(
        override val key: String,
        override val blockId: String,
        val table: WordTable,
        val bandRows: List<List<WordTableCell>>,
        val rowOffset: Int,
        val maxCols: Int,
        val normWeights: List<Float>,
        val isFirstBand: Boolean,
        val isLastBand: Boolean,
        val hasPrevBandBottomBorder: Boolean
    ) : WordRenderItem

    data class ImageItem(
        override val key: String,
        override val blockId: String,
        val image: WordImage
    ) : WordRenderItem
}

private fun buildWordRenderItems(blocks: List<WordBlock>): List<WordRenderItem> {
    val out = ArrayList<WordRenderItem>(blocks.size + 32)
    for (block in blocks) {
        when (block) {
            is WordBlock.Paragraph -> out.add(
                WordRenderItem.ParagraphItem(key = block.id, blockId = block.id, paragraph = block.paragraph)
            )
            is WordBlock.Image -> out.add(
                WordRenderItem.ImageItem(key = block.id, blockId = block.id, image = block.image)
            )
            is WordBlock.Table -> {
                val table = block.table
                val richRows = table.effectiveRichRows()
                val rowCount = richRows.size
                if (rowCount == 0) continue
                val maxCols = maxOf(
                    richRows.maxOfOrNull { row -> row.sumOf { it.colSpan.coerceAtLeast(1) } } ?: 1,
                    table.columnWidthsPct.size
                ).coerceAtLeast(1)
                val normWeights = if (table.columnWidthsPct.size == maxCols) {
                    val sum = table.columnWidthsPct.sum()
                    if (sum > 0f) table.columnWidthsPct.map { (it / sum).coerceAtLeast(0.02f) }
                    else List(maxCols) { 1f / maxCols }
                } else {
                    List(maxCols) { 1f / maxCols }
                }

                var bandStart = 0
                var activeSpanUntil = -1
                for (r in 0 until rowCount) {
                    val row = richRows[r]
                    for (cell in row) {
                        if (!cell.isMergedContinuation) {
                            val spanR = cell.rowSpan.coerceAtLeast(1).coerceAtMost(rowCount - r)
                            activeSpanUntil = maxOf(activeSpanUntil, r + spanR - 1)
                        }
                    }
                    if (r >= activeSpanUntil) {
                        val hasPrevBottom = bandStart > 0 && richRows[bandStart - 1].any { it.borderBottom }
                        out.add(
                            WordRenderItem.TableBandItem(
                                key = "${block.id}_b_$bandStart",
                                blockId = block.id,
                                table = table,
                                bandRows = richRows.subList(bandStart, r + 1),
                                rowOffset = bandStart,
                                maxCols = maxCols,
                                normWeights = normWeights,
                                isFirstBand = bandStart == 0,
                                isLastBand = r == rowCount - 1,
                                hasPrevBandBottomBorder = hasPrevBottom
                            )
                        )
                        bandStart = r + 1
                    }
                }
                if (bandStart < rowCount) {
                    val hasPrevBottom = bandStart > 0 && richRows[bandStart - 1].any { it.borderBottom }
                    out.add(
                        WordRenderItem.TableBandItem(
                            key = "${block.id}_b_$bandStart",
                            blockId = block.id,
                            table = table,
                            bandRows = richRows.subList(bandStart, rowCount),
                            rowOffset = bandStart,
                            maxCols = maxCols,
                            normWeights = normWeights,
                            isFirstBand = bandStart == 0,
                            isLastBand = true,
                            hasPrevBandBottomBorder = hasPrevBottom
                        )
                    )
                }
            }
        }
    }
    return out
}

private data class WordGridCellMeta(
    val rowIdx: Int,
    val cellIdx: Int,
    val gridColStart: Int,
    val colSpan: Int,
    val rowSpan: Int,
    val cell: WordTableCell
)

private class RenderedWordCellRect(
    val rowIdx: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val cell: WordTableCell
)

private class WordTableGridGeometry {
    var rects: List<RenderedWordCellRect> = emptyList()
}

@Composable
private fun WordTableItem(
    table: WordTable,
    pageScale: Float,
    isSelected: Boolean,
    isEditMode: Boolean,
    onSelect: () -> Unit,
    onCellChange: (rowIdx: Int, colIdx: Int, value: String) -> Unit,
    onAddRow: () -> Unit,
    isNested: Boolean = false,
    bandRowsOverride: List<List<WordTableCell>>? = null,
    rowOffset: Int = 0,
    maxColsOverride: Int? = null,
    normWeightsOverride: List<Float>? = null,
    isFirstBand: Boolean = true,
    isLastBand: Boolean = true,
    hasPrevBandBottomBorder: Boolean = false
) {
    val richRows = remember(table, bandRowsOverride) { bandRowsOverride ?: table.effectiveRichRows() }
    val rowCount = richRows.size
    val maxCols = remember(richRows, table.columnWidthsPct, maxColsOverride) {
        maxColsOverride ?: maxOf(
            richRows.maxOfOrNull { row -> row.sumOf { it.colSpan.coerceAtLeast(1) } } ?: 1,
            table.columnWidthsPct.size
        ).coerceAtLeast(1)
    }
    val normWeights = remember(table.columnWidthsPct, maxCols, normWeightsOverride) {
        normWeightsOverride ?: if (table.columnWidthsPct.size == maxCols) {
            val sum = table.columnWidthsPct.sum()
            if (sum > 0f) table.columnWidthsPct.map { (it / sum).coerceAtLeast(0.02f) }
            else List(maxCols) { 1f / maxCols }
        } else {
            List(maxCols) { 1f / maxCols }
        }
    }
    val visibleCells = remember(richRows, rowCount) {
        val list = ArrayList<WordGridCellMeta>()
        richRows.forEachIndexed { rIdx, row ->
            var colCursor = 0
            row.forEachIndexed { cIdx, cell ->
                val spanC = cell.colSpan.coerceAtLeast(1)
                if (!cell.isMergedContinuation) {
                    val spanR = cell.rowSpan.coerceAtLeast(1).coerceAtMost((rowCount - rIdx).coerceAtLeast(1))
                    list.add(
                        WordGridCellMeta(
                            rowIdx = rIdx,
                            cellIdx = cIdx,
                            gridColStart = colCursor,
                            colSpan = spanC,
                            rowSpan = spanR,
                            cell = cell
                        )
                    )
                }
                colCursor += spanC
            }
        }
        list
    }

    val defaultBorderColor = parseHexColorOrNull(table.borderColorHex) ?: Color(0xFF334155)
    val density = LocalDensity.current
    val minRowHeightPx = with(density) { (15f * pageScale).coerceAtLeast(8f).dp.roundToPx() }
    val geometry = remember(visibleCells, pageScale) { WordTableGridGeometry() }
    val topPad = when {
        isNested -> (2f * pageScale).dp
        isFirstBand -> (6f * pageScale).coerceAtLeast(2f).dp
        else -> 0.dp
    }
    val bottomPad = when {
        isNested -> (2f * pageScale).dp
        isLastBand -> (6f * pageScale).coerceAtLeast(2f).dp
        else -> 0.dp
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPad, bottom = bottomPad)
            .then(
                if (isEditMode && isSelected && !isNested) {
                    Modifier.background(OfficeBlue.copy(alpha = 0.04f))
                } else Modifier
            )
            .then(
                if (isEditMode && !isNested) Modifier.clickable { onSelect() } else Modifier
            )
    ) {
        if (rowCount > 0 && visibleCells.isNotEmpty()) {
            Layout(
                content = {
                    visibleCells.forEach { entry ->
                        val cell = entry.cell
                        val rIdx = entry.rowIdx
                        val cIdx = entry.cellIdx
                        val hPad = if (maxCols >= 7) (2.2f * pageScale).coerceAtLeast(1.5f).dp else (5f * pageScale).coerceAtLeast(2f).dp
                        val vPad = if (maxCols >= 7) (2.6f * pageScale).coerceAtLeast(1.5f).dp else (4f * pageScale).coerceAtLeast(1.5f).dp
                        Box(
                            modifier = Modifier
                                .padding(horizontal = hPad, vertical = vPad)
                        ) {
                            if (isEditMode && !isNested) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    val firstPara = cell.effectiveParagraphs().firstOrNull()
                                    val cellStyle = TextStyle(
                                        fontFamily = mapPcFontFamily(firstPara?.fontFamily),
                                        fontSize = ((firstPara?.fontSizeSp ?: 11) * pageScale).coerceIn(5f, 36f).sp,
                                        fontWeight = if (firstPara?.isBold == true || (rowOffset + rIdx) == 0) FontWeight.Bold else FontWeight.Normal,
                                        color = parseHexColorOrNull(firstPara?.textColorHex) ?: PaperInk
                                    )
                                    BasicTextField(
                                        value = table.rows.getOrNull(rowOffset + rIdx)?.getOrNull(cIdx) ?: cell.text,
                                        onValueChange = { onCellChange(rIdx, cIdx, it) },
                                        textStyle = cellStyle,
                                        cursorBrush = SolidColor(OfficeBlue),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { if (it.isFocused) onSelect() }
                                    )
                                    cell.nestedTables.forEach { nestedTbl ->
                                        WordTableItem(
                                            table = nestedTbl,
                                            pageScale = pageScale,
                                            isSelected = false,
                                            isEditMode = false,
                                            onSelect = onSelect,
                                            onCellChange = { _, _, _ -> },
                                            onAddRow = {},
                                            isNested = true
                                        )
                                    }
                                }
                            } else {
                                WordCellRichContent(
                                    cell = cell,
                                    pageScale = pageScale,
                                    onSelect = onSelect
                                )
                            }
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val sw = (0.65f * pageScale).coerceIn(0.45f, 1.5f).dp.toPx()
                        val rects = geometry.rects
                        // Pass 1: cell backgrounds
                        for (rect in rects) {
                            val cellBg = parseHexColorOrNull(rect.cell.backgroundHex)
                            if (cellBg != null) {
                                drawRect(
                                    color = cellBg,
                                    topLeft = Offset(rect.x, rect.y),
                                    size = Size(rect.width, rect.height)
                                )
                            }
                        }
                        // Pass 2: crisp cell borders matching exact grid seams
                        for (rect in rects) {
                            val cell = rect.cell
                            val borderCol = parseHexColorOrNull(cell.borderColorHex) ?: defaultBorderColor
                            val x0 = rect.x
                            val x1 = rect.x + rect.width
                            val y0 = rect.y
                            val y1 = rect.y + rect.height
                            val drawTop = cell.borderTop && (isFirstBand || rect.rowIdx > 0 || !hasPrevBandBottomBorder)
                            if (drawTop) drawLine(borderCol, Offset(x0, y0), Offset(x1, y0), sw)
                            if (cell.borderBottom) drawLine(borderCol, Offset(x0, y1), Offset(x1, y1), sw)
                            if (cell.borderLeft) drawLine(borderCol, Offset(x0, y0), Offset(x0, y1), sw)
                            if (cell.borderRight) drawLine(borderCol, Offset(x1, y0), Offset(x1, y1), sw)
                        }
                    }
            ) { measurables, constraints ->
                val totalW = if (constraints.hasBoundedWidth && constraints.maxWidth > 0) {
                    constraints.maxWidth
                } else {
                    constraints.minWidth.coerceAtLeast(1)
                }
                val totalWeight = normWeights.sum().coerceAtLeast(0.01f)
                val colStartX = IntArray(maxCols + 1)
                var weightAcc = 0f
                for (c in 0 until maxCols) {
                    weightAcc += normWeights[c] / totalWeight
                    val remainingCols = maxCols - 1 - c
                    val maxAllowed = (totalW - remainingCols).coerceAtLeast(colStartX[c] + 1)
                    colStartX[c + 1] = (weightAcc * totalW).roundToInt().coerceIn(colStartX[c] + 1, maxAllowed)
                }
                colStartX[maxCols] = totalW

                val placeables = ArrayList<androidx.compose.ui.layout.Placeable>(measurables.size)
                val rowHeights = IntArray(rowCount) { minRowHeightPx }

                measurables.forEachIndexed { idx, measurable ->
                    val meta = visibleCells[idx]
                    val startC = meta.gridColStart.coerceIn(0, maxCols - 1)
                    val endC = (meta.gridColStart + meta.colSpan).coerceIn(startC + 1, maxCols)
                    val cellW = (colStartX[endC] - colStartX[startC]).coerceAtLeast(1)
                    val p = measurable.measure(
                        Constraints(
                            minWidth = cellW,
                            maxWidth = cellW,
                            minHeight = 0,
                            maxHeight = Constraints.Infinity
                        )
                    )
                    placeables.add(p)
                    if (meta.rowSpan == 1 && meta.rowIdx in 0 until rowCount) {
                        rowHeights[meta.rowIdx] = maxOf(rowHeights[meta.rowIdx], p.height)
                    }
                }

                // Expand spanned rows if a multi-row cell is taller than the sum of its spanned rows
                visibleCells.forEachIndexed { idx, meta ->
                    if (meta.rowSpan > 1) {
                        val rStart = meta.rowIdx.coerceIn(0, rowCount - 1)
                        val rEnd = (meta.rowIdx + meta.rowSpan).coerceIn(rStart + 1, rowCount)
                        var currentH = 0
                        for (r in rStart until rEnd) currentH += rowHeights[r]
                        val needed = placeables[idx].height - currentH
                        if (needed > 0) {
                            val spanCount = rEnd - rStart
                            val perRow = needed / spanCount
                            val rem = needed % spanCount
                            for (r in rStart until rEnd) {
                                rowHeights[r] += perRow + if (r == rEnd - 1) rem else 0
                            }
                        }
                    }
                }

                val rowTopY = IntArray(rowCount + 1)
                for (r in 0 until rowCount) {
                    rowTopY[r + 1] = rowTopY[r] + rowHeights[r]
                }
                val totalH = rowTopY[rowCount].coerceAtLeast(1)

                val newRects = ArrayList<RenderedWordCellRect>(visibleCells.size)
                visibleCells.forEachIndexed { idx, meta ->
                    val startC = meta.gridColStart.coerceIn(0, maxCols - 1)
                    val endC = (meta.gridColStart + meta.colSpan).coerceIn(startC + 1, maxCols)
                    val rStart = meta.rowIdx.coerceIn(0, rowCount - 1)
                    val rEnd = (meta.rowIdx + meta.rowSpan).coerceIn(rStart + 1, rowCount)
                    val x = colStartX[startC].toFloat()
                    val y = rowTopY[rStart].toFloat()
                    val w = (colStartX[endC] - colStartX[startC]).toFloat()
                    val h = (rowTopY[rEnd] - rowTopY[rStart]).toFloat()
                    newRects.add(RenderedWordCellRect(rStart, x, y, w, h, meta.cell))
                }
                geometry.rects = newRects

                layout(totalW, totalH) {
                    placeables.forEachIndexed { idx, placeable ->
                        val meta = visibleCells[idx]
                        val startC = meta.gridColStart.coerceIn(0, maxCols - 1)
                        val rStart = meta.rowIdx.coerceIn(0, rowCount - 1)
                        val rEnd = (meta.rowIdx + meta.rowSpan).coerceIn(rStart + 1, rowCount)
                        val cellH = rowTopY[rEnd] - rowTopY[rStart]
                        val vOffset = when (meta.cell.verticalAlign.lowercase()) {
                            "center" -> ((cellH - placeable.height) / 2).coerceAtLeast(0)
                            "bottom" -> (cellH - placeable.height).coerceAtLeast(0)
                            else -> 0
                        }
                        placeable.placeRelative(colStartX[startC], rowTopY[rStart] + vOffset)
                    }
                }
            }
        }
        if (isEditMode && !isNested && isLastBand) {
            TextButton(
                onClick = onAddRow,
                modifier = Modifier.align(Alignment.End)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Thêm hàng bảng")
            }
        }
    }
}

@Composable
private fun WordCellRichContent(
    cell: WordTableCell,
    pageScale: Float,
    onSelect: () -> Unit
) {
    val paras = cell.effectiveParagraphs()
    val singlePara = if (cell.nestedTables.isEmpty() && paras.size == 1) paras[0] else null
    val singleRun = singlePara?.runs?.singleOrNull()
    val canFastPlain = singlePara != null &&
        singlePara.listMarker == null &&
        (singlePara.runs.isEmpty() || (singleRun != null && !singleRun.isUnderline && !singleRun.isStrikethrough && !singleRun.isSuperscript && !singleRun.isSubscript && singleRun.highlightHex == null))

    if (canFastPlain) {
        val cellAlign = when (singlePara.align) {
            TextAlignType.CENTER -> TextAlign.Center
            TextAlignType.RIGHT -> TextAlign.End
            TextAlignType.JUSTIFY -> TextAlign.Justify
            TextAlignType.LEFT -> TextAlign.Start
        }
        val sz = ((singleRun?.fontSizePt ?: singlePara.fontSizeSp.toFloat()) * pageScale).coerceIn(4f, 36f)
        val col = parseHexColorOrNull(singleRun?.colorHex ?: singlePara.textColorHex) ?: PaperInk
        val bold = singleRun?.isBold ?: singlePara.isBold
        val italic = singleRun?.isItalic ?: singlePara.isItalic
        val ff = mapPcFontFamily(singleRun?.fontFamily ?: singlePara.fontFamily)
        val txt = (singleRun?.text ?: singlePara.text).ifEmpty { " " }
        Text(
            text = txt,
            fontFamily = ff,
            fontSize = sz.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            color = col,
            textAlign = cellAlign,
            lineHeight = (sz * singlePara.lineSpacingMult.coerceIn(1.02f, 1.35f)).coerceIn(5.5f, 44f).sp,
            modifier = Modifier.fillMaxWidth()
        )
        return
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        paras.forEach { cp ->
            val cellAlign = when (cp.align) {
                TextAlignType.CENTER -> TextAlign.Center
                TextAlignType.RIGHT -> TextAlign.End
                TextAlignType.JUSTIFY -> TextAlign.Justify
                TextAlignType.LEFT -> TextAlign.Start
            }
            val cpBaseColor = parseHexColorOrNull(cp.textColorHex) ?: PaperInk
            val annotated = remember(cp, pageScale) {
                buildAnnotatedString {
                    cp.listMarker?.let { marker ->
                        withStyle(
                            SpanStyle(
                                fontFamily = mapPcFontFamily(cp.fontFamily),
                                fontSize = (cp.fontSizeSp * pageScale).coerceIn(4f, 36f).sp,
                                color = cpBaseColor
                            )
                        ) {
                            append("$marker ")
                        }
                    }
                    val runs = cp.effectiveRuns()
                    if (runs.isEmpty() || runs.all { it.text.isEmpty() }) {
                        if (cp.listMarker == null) append(" ")
                    } else {
                        runs.forEach { run ->
                            val sz = ((run.fontSizePt ?: cp.fontSizeSp.toFloat()) * pageScale).coerceIn(4f, 36f)
                            val deco = when {
                                run.isUnderline && run.isStrikethrough ->
                                    TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                                run.isUnderline -> TextDecoration.Underline
                                run.isStrikethrough -> TextDecoration.LineThrough
                                else -> TextDecoration.None
                            }
                            withStyle(
                                SpanStyle(
                                    fontFamily = mapPcFontFamily(run.fontFamily ?: cp.fontFamily),
                                    fontSize = (if (run.isSuperscript || run.isSubscript) sz * 0.72f else sz).sp,
                                    fontWeight = if (run.isBold) FontWeight.Bold else FontWeight.Normal,
                                    fontStyle = if (run.isItalic) FontStyle.Italic else FontStyle.Normal,
                                    textDecoration = deco,
                                    color = parseHexColorOrNull(run.colorHex) ?: cpBaseColor,
                                    background = parseHexColorOrNull(run.highlightHex) ?: Color.Unspecified,
                                    baselineShift = when {
                                        run.isSuperscript -> BaselineShift.Superscript
                                        run.isSubscript -> BaselineShift.Subscript
                                        else -> BaselineShift.None
                                    }
                                )
                            ) {
                                append(run.text)
                            }
                        }
                    }
                }
            }
            val spaceAfter = (cp.spacingAfterPt * pageScale * 0.4f).coerceIn(0f, 8f).dp
            Text(
                text = annotated,
                textAlign = cellAlign,
                lineHeight = (cp.fontSizeSp * pageScale * cp.lineSpacingMult.coerceIn(1.05f, 1.5f)).coerceIn(6f, 44f).sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = spaceAfter)
            )
        }
        cell.nestedTables.forEach { nestedTbl ->
            WordTableItem(
                table = nestedTbl,
                pageScale = pageScale,
                isSelected = false,
                isEditMode = false,
                onSelect = onSelect,
                onCellChange = { _, _, _ -> },
                onAddRow = {},
                isNested = true
            )
        }
    }
}

@Composable
private fun WordImageItem(
    image: WordImage,
    pageScale: Float,
    maxContentWidthDp: Float
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = image.id) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size, bounds)
                var sample = 1
                val maxDim = 1200
                while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val bmp = bitmap ?: return

    val targetW = (image.widthPt * pageScale).coerceIn(20f, maxContentWidthDp)
    val aspect = if (image.widthPt > 0f) image.heightPt / image.widthPt else 0.75f
    val targetH = (targetW * aspect).coerceAtLeast(16f)
    val align = when (image.align) {
        TextAlignType.RIGHT -> Alignment.CenterEnd
        TextAlignType.LEFT -> Alignment.CenterStart
        else -> Alignment.Center
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = (6f * pageScale).coerceAtLeast(2f).dp),
        contentAlignment = align
    ) {
        Image(
            bitmap = bmp,
            contentDescription = image.fileName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .width(targetW.dp)
                .height(targetH.dp)
        )
    }
}

@Composable
private fun WordBottomBar(
    isEditMode: Boolean,
    selectedParagraph: WordParagraph?,
    wordCount: Int,
    charCount: Int,
    zoomPercentProvider: () -> Int,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onResetZoom: () -> Unit,
    canDeleteBlock: Boolean,
    onStyleChange: (ParagraphStyleType) -> Unit,
    onToggleBold: () -> Unit,
    onToggleItalic: () -> Unit,
    onToggleUnderline: () -> Unit,
    onAlignChange: (TextAlignType) -> Unit,
    onFontDelta: (Int) -> Unit,
    onAddParagraph: () -> Unit,
    onAddTable: () -> Unit,
    onDeleteSelected: () -> Unit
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
            if (isEditMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ParagraphStyleType.entries.forEach { st ->
                        FilterChip(
                            selected = selectedParagraph?.style == st,
                            onClick = { onStyleChange(st) },
                            label = { Text(st.label) }
                        )
                    }

                    FormatIconBtn(
                        icon = Icons.Rounded.FormatBold,
                        desc = "In đậm",
                        active = selectedParagraph?.isBold == true,
                        onClick = onToggleBold,
                        tag = "word_bold_btn"
                    )
                    FormatIconBtn(
                        icon = Icons.Rounded.FormatItalic,
                        desc = "In nghiêng",
                        active = selectedParagraph?.isItalic == true,
                        onClick = onToggleItalic,
                        tag = "word_italic_btn"
                    )
                    FormatIconBtn(
                        icon = Icons.Rounded.FormatUnderlined,
                        desc = "Gạch chân",
                        active = selectedParagraph?.isUnderline == true,
                        onClick = onToggleUnderline,
                        tag = "word_underline_btn"
                    )
                    FormatIconBtn(
                        icon = Icons.AutoMirrored.Rounded.FormatAlignLeft,
                        desc = "Căn trái",
                        active = selectedParagraph?.align == TextAlignType.LEFT,
                        onClick = { onAlignChange(TextAlignType.LEFT) }
                    )
                    FormatIconBtn(
                        icon = Icons.Rounded.FormatAlignCenter,
                        desc = "Căn giữa",
                        active = selectedParagraph?.align == TextAlignType.CENTER,
                        onClick = { onAlignChange(TextAlignType.CENTER) }
                    )
                    FormatIconBtn(
                        icon = Icons.AutoMirrored.Rounded.FormatAlignRight,
                        desc = "Căn phải",
                        active = selectedParagraph?.align == TextAlignType.RIGHT,
                        onClick = { onAlignChange(TextAlignType.RIGHT) }
                    )
                    FormatIconBtn(
                        icon = Icons.Rounded.FormatAlignJustify,
                        desc = "Căn đều",
                        active = selectedParagraph?.align == TextAlignType.JUSTIFY,
                        onClick = { onAlignChange(TextAlignType.JUSTIFY) }
                    )

                    TextButton(onClick = { onFontDelta(-1) }) { Text("A-") }
                    TextButton(onClick = { onFontDelta(1) }) { Text("A+") }

                    FilterChip(
                        selected = false,
                        onClick = onAddParagraph,
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Đoạn mới") },
                        modifier = Modifier.testTag("word_add_paragraph_btn")
                    )
                    FilterChip(
                        selected = false,
                        onClick = onAddTable,
                        leadingIcon = { Icon(Icons.Rounded.TableChart, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Chèn bảng") },
                        modifier = Modifier.testTag("word_add_table_btn")
                    )
                    if (canDeleteBlock) {
                        IconButton(onClick = onDeleteSelected) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Xóa đoạn",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                HorizontalDivider()
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$wordCount từ • $charCount ký tự",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onZoomOut,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("word_zoom_out_btn")
                    ) {
                        Icon(Icons.Rounded.ZoomOut, contentDescription = "Thu nhỏ", modifier = Modifier.size(18.dp))
                    }
                    TextButton(
                        onClick = onResetZoom,
                        modifier = Modifier.testTag("word_zoom_reset_btn")
                    ) {
                        ZoomPercentReadout(
                            zoomPercentProvider = zoomPercentProvider,
                            color = OfficeBlue
                        )
                    }
                    IconButton(
                        onClick = onZoomIn,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("word_zoom_in_btn")
                    ) {
                        Icon(Icons.Rounded.ZoomIn, contentDescription = "Phóng to", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatIconBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    active: Boolean,
    onClick: () -> Unit,
    tag: String? = null
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) OfficeBlue.copy(alpha = 0.16f) else Color.Transparent)
            .let { if (tag != null) it.testTag(tag) else it }
    ) {
        Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = if (active) OfficeBlue else MaterialTheme.colorScheme.onSurface
        )
    }
}
