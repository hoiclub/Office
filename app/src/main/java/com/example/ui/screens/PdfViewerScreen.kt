package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.ui.theme.OfficeIcons as Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.ai.AiTaskState
import com.example.ai.GeminiAiService
import com.example.ai.GeminiDocumentTask
import com.example.ai.SpeechReader
import com.example.ai.TargetLanguage
import com.example.ai.TranslationService
import com.example.data.local.DocumentEntity
import com.example.data.local.OfficeDatabase
import com.example.data.local.PrinterEntity
import com.example.data.repository.OfficeRepository
import com.example.domain.model.DocType
import com.example.domain.model.ExportFormat
import com.example.domain.model.PaperSizeOption
import com.example.engine.PdfExporter
import com.example.printing.LanPrinterManager
import com.example.printing.OfficePrintAdapter
import com.example.ui.components.AiTranslateResultDialog
import com.example.ui.components.FloatingMenuAction
import com.example.ui.components.FloatingSelectionPopup
import com.example.ui.components.FocalZoomTransform
import com.example.ui.components.PrintPreviewDialog
import com.example.ui.components.VisibleListItemSpan
import com.example.ui.components.ZoomMath
import com.example.ui.components.ZoomPercentReadout
import com.example.ui.components.twoFingerPinchZoom
import com.example.ui.theme.OfficeBlue
import com.example.ui.theme.OfficeRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private const val PDF_MIN_ZOOM = 0.35f
private const val PDF_MAX_ZOOM = 3.50f
private const val MAX_CACHED_PDF_PAGES = 8

private class PdfPageCoordsHolder {
    var coords: LayoutCoordinates? = null
}

private data class PdfRegionSelection(
    val pageIndex: Int,
    val start: Offset,
    val end: Offset,
    val viewSize: IntSize,
    val pageBoundsInRoot: Rect,
    val isMenuOpen: Boolean = false
) {
    fun localRect(): Rect {
        val left = minOf(start.x, end.x).coerceIn(0f, viewSize.width.toFloat())
        val top = minOf(start.y, end.y).coerceIn(0f, viewSize.height.toFloat())
        val right = maxOf(start.x, end.x).coerceIn(0f, viewSize.width.toFloat())
        val bottom = maxOf(start.y, end.y).coerceIn(0f, viewSize.height.toFloat())
        return Rect(left, top, right, bottom)
    }

    fun rootRect(): Rect {
        val local = localRect()
        return Rect(
            left = pageBoundsInRoot.left + local.left,
            top = pageBoundsInRoot.top + local.top,
            right = pageBoundsInRoot.left + local.right,
            bottom = pageBoundsInRoot.top + local.bottom
        )
    }

    fun ensureMinimumSelectionRect(): PdfRegionSelection {
        val local = localRect()
        if (local.width >= 40f && local.height >= 26f) return this
        val w = viewSize.width.toFloat().coerceAtLeast(100f)
        val h = viewSize.height.toFloat().coerceAtLeast(100f)
        val cx = local.center.x
        val cy = local.center.y
        val halfW = (w * 0.34f).coerceAtLeast(90f)
        val halfH = 38f
        return copy(
            start = Offset((cx - halfW).coerceAtLeast(8f), (cy - halfH).coerceAtLeast(8f)),
            end = Offset((cx + halfW).coerceAtMost(w - 8f), (cy + halfH).coerceAtMost(h - 8f))
        )
    }
}

private enum class PdfTranslateMode {
    NONE,
    TRANSLATE_REGION,
    EXTRACT_TEXT,
    TRANSLATE_PAGE,
    TRANSLATE_FULL_PDF,
    GEMINI_TRANSLATE_PAGE,
    GEMINI_SUMMARIZE_PAGE,
    GEMINI_EXPLAIN_PAGE,
    GEMINI_EXPLAIN_REGION
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    docId: String,
    savedPrinters: List<PrinterEntity>,
    defaultPaperSize: PaperSizeOption,
    onBack: () -> Unit,
    onOpenPrintCenter: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val repository = remember(context) {
        val db = OfficeDatabase.getInstance(context)
        OfficeRepository(context, db.documentDao(), db.printerDao())
    }
    val lanPrinterManager = remember(context) { LanPrinterManager(context) }
    val speechReader = remember(context) { SpeechReader(context) }

    var entity by remember { mutableStateOf<DocumentEntity?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pageCount by remember { mutableStateOf(0) }
    var showPrintDialog by remember { mutableStateOf(false) }
    var overflowMenu by remember { mutableStateOf(false) }
    var geminiMenu by remember { mutableStateOf(false) }

    var zoomScale by remember { mutableFloatStateOf(1.0f) }
    var focalZoom by remember { mutableStateOf(FocalZoomTransform.Identity) }
    var isPinching by remember { mutableStateOf(false) }
    var zoomAnimJob by remember { mutableStateOf<Job?>(null) }
    var viewportWidthPx by remember { mutableFloatStateOf(1080f) }
    var viewportHeightPx by remember { mutableFloatStateOf(1600f) }

    val listState = rememberLazyListState()
    val horizontalScrollState = rememberScrollState()
    var commitPdfZoomCallback by remember { mutableStateOf<((Float, Float, Float) -> Unit)?>(null) }

    fun animateZoomTo(targetRaw: Float, focal: Offset? = null) {
        val target = targetRaw.coerceIn(PDF_MIN_ZOOM, PDF_MAX_ZOOM)
        zoomAnimJob?.cancel()
        zoomAnimJob = scope.launch {
            isPinching = true
            val startScale = (zoomScale * focalZoom.previewScale).coerceIn(PDF_MIN_ZOOM, PDF_MAX_ZOOM)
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
                val settle = commitPdfZoomCallback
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

    val pageCache = remember(docId) { mutableStateMapOf<Int, ImageBitmap>() }
    val pageAspects = remember(docId) { mutableStateMapOf<Int, Float>() }
    val renderMutex = remember(docId) { Mutex() }
    var pdfRenderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var fileDescriptor by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var tempPreviewFile by remember { mutableStateOf<File?>(null) }

    var selectionState by remember { mutableStateOf<PdfRegionSelection?>(null) }
    var translateMode by remember { mutableStateOf(PdfTranslateMode.NONE) }
    var aiState by remember { mutableStateOf<AiTaskState>(AiTaskState.Idle) }
    var targetLanguage by remember { mutableStateOf(TargetLanguage.VIETNAMESE) }
    var activeRegionBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var activePageIndexForTask by remember { mutableStateOf(0) }
    var activeTaskJob by remember { mutableStateOf<Job?>(null) }

    val savePdfCopyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val doc = entity
        if (uri != null && doc != null) {
            scope.launch {
                repository.exportPdfCopyToUri(doc, uri)
                    .onSuccess { snackbarHostState.showSnackbar("Đã lưu bản sao PDF thành công") }
                    .onFailure { snackbarHostState.showSnackbar("Lỗi lưu PDF: ${it.localizedMessage}") }
            }
        }
    }

    LaunchedEffect(docId) {
        isLoading = true
        errorMessage = null
        val loaded = repository.getDocumentById(docId)
        if (loaded == null) {
            errorMessage = "Không tìm thấy tệp PDF"
            isLoading = false
            return@LaunchedEffect
        }
        entity = loaded
        runCatching {
            withContext(Dispatchers.IO) {
                var openedPfd: ParcelFileDescriptor? = null
                var openedRenderer: PdfRenderer? = null
                var createdTemp: File? = null

                val extUri = loaded.externalUri?.takeIf { it.isNotBlank() }?.let {
                    runCatching { android.net.Uri.parse(it) }.getOrNull()
                }
                if (extUri != null) {
                    val tryDirect = runCatching {
                        val pfd = context.contentResolver.openFileDescriptor(extUri, "r")
                            ?: error("Không thể mở tệp PDF")
                        try {
                            pfd to PdfRenderer(pfd)
                        } catch (e: Exception) {
                            runCatching { pfd.close() }
                            throw e
                        }
                    }.getOrNull()
                    if (tryDirect != null) {
                        openedPfd = tryDirect.first
                        openedRenderer = tryDirect.second
                    }
                }

                if (openedRenderer == null && loaded.localPath.isNotBlank()) {
                    val file = File(loaded.localPath)
                    if (file.exists()) {
                        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                        openedPfd = pfd
                        openedRenderer = PdfRenderer(pfd)
                    }
                }

                if (openedRenderer == null && extUri != null) {
                    val fallbackFile = File(context.cacheDir, "pdf_preview_${loaded.id}.pdf")
                    try {
                        context.contentResolver.openInputStream(extUri)?.use { input ->
                            fallbackFile.outputStream().use { out -> input.copyTo(out) }
                        } ?: error("Tệp PDF không tồn tại hoặc đã bị di chuyển")
                        val pfd = ParcelFileDescriptor.open(fallbackFile, ParcelFileDescriptor.MODE_READ_ONLY)
                        openedPfd = pfd
                        openedRenderer = PdfRenderer(pfd)
                        createdTemp = fallbackFile
                    } catch (e: Exception) {
                        fallbackFile.delete()
                        throw e
                    }
                }

                val finalRenderer = openedRenderer ?: error("Tệp PDF không tồn tại trên thiết bị")
                fileDescriptor = openedPfd
                pdfRenderer = finalRenderer
                tempPreviewFile = createdTemp
                pageCount = finalRenderer.pageCount
            }
        }.onFailure { err ->
            errorMessage = "Không thể mở tệp PDF: ${err.localizedMessage ?: "Tệp bị hỏng hoặc có mật khẩu"}"
        }
        isLoading = false
    }

    DisposableEffect(docId) {
        onDispose {
            activeTaskJob?.cancel()
            speechReader.release()
            pageCache.clear()
            runCatching { pdfRenderer?.close() }
            runCatching { fileDescriptor?.close() }
            runCatching { tempPreviewFile?.delete() }
            lanPrinterManager.release()
        }
    }

    BackHandler {
        if (selectionState != null) {
            selectionState = null
        } else {
            onBack()
        }
    }

    val currentPageIndex by remember {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceAtMost(pageCount.coerceAtLeast(1)) }
    }

    fun cropSelectionBitmap(sel: PdfRegionSelection): Bitmap? {
        val img = pageCache[sel.pageIndex] ?: return null
        val fullBmp = img.asAndroidBitmap()
        if (sel.viewSize.width <= 0 || sel.viewSize.height <= 0) return fullBmp
        val local = sel.localRect()
        val x = ((local.left / sel.viewSize.width) * fullBmp.width).roundToInt().coerceIn(0, fullBmp.width - 1)
        val y = ((local.top / sel.viewSize.height) * fullBmp.height).roundToInt().coerceIn(0, fullBmp.height - 1)
        val maxW = (fullBmp.width - x).coerceAtLeast(1)
        val maxH = (fullBmp.height - y).coerceAtLeast(1)
        val w = (((local.width / sel.viewSize.width) * fullBmp.width).roundToInt())
            .coerceIn(minOf(16, maxW), maxW)
        val h = (((local.height / sel.viewSize.height) * fullBmp.height).roundToInt())
            .coerceIn(minOf(16, maxH), maxH)
        return runCatching { Bitmap.createBitmap(fullBmp, x, y, w, h) }.getOrDefault(fullBmp)
    }

    fun evictDistantPages(centerPage: Int) {
        if (pageCache.size <= MAX_CACHED_PDF_PAGES) return
        val keysToRemove = pageCache.keys
            .sortedByDescending { abs(it - centerPage) }
            .take(pageCache.size - MAX_CACHED_PDF_PAGES)
        for (k in keysToRemove) {
            pageCache.remove(k)
        }
    }

    fun runPdfTask(mode: PdfTranslateMode, lang: TargetLanguage? = null, pageIdx: Int = currentPageIndex - 1) {
        activeTaskJob?.cancel()
        translateMode = mode
        activePageIndexForTask = pageIdx
        aiState = AiTaskState.Loading

        activeTaskJob = scope.launch {
            when (mode) {
                PdfTranslateMode.TRANSLATE_REGION -> {
                    val bmp = activeRegionBitmap
                    if (bmp == null) {
                        aiState = AiTaskState.Error("Không thể đọc vùng đã chọn.")
                        return@launch
                    }
                    val extracted = TranslationService.extractTextFromBitmap(bmp)
                    if (extracted.isBlank()) {
                        aiState = AiTaskState.Error("Không nhận diện được chữ tiếng Anh/Việt trong vùng đã chọn.")
                        return@launch
                    }
                    val resolvedLang = lang ?: TranslationService.suggestedTargetFor(extracted)
                    targetLanguage = resolvedLang
                    TranslationService.translateTextStream(extracted, resolvedLang).collect { aiState = it }
                }
                PdfTranslateMode.EXTRACT_TEXT -> {
                    val bmp = activeRegionBitmap ?: pageCache[pageIdx]?.asAndroidBitmap()
                    if (bmp == null) {
                        aiState = AiTaskState.Error("Trang PDF chưa tải xong.")
                        return@launch
                    }
                    TranslationService.extractTextFromImageStream(bmp).collect { aiState = it }
                }
                PdfTranslateMode.TRANSLATE_PAGE -> {
                    val bmp = pageCache[pageIdx]?.asAndroidBitmap()
                    if (bmp == null) {
                        aiState = AiTaskState.Error("Trang PDF chưa tải xong để dịch.")
                        return@launch
                    }
                    val extracted = TranslationService.extractTextFromBitmap(bmp)
                    if (extracted.isBlank()) {
                        aiState = AiTaskState.Error("Không nhận diện được chữ tiếng Anh/Việt trên trang này.")
                        return@launch
                    }
                    val resolvedLang = lang ?: TranslationService.suggestedTargetFor(extracted)
                    targetLanguage = resolvedLang
                    TranslationService.translateTextStream(extracted, resolvedLang).collect { aiState = it }
                }
                PdfTranslateMode.TRANSLATE_FULL_PDF -> {
                    val doc = entity
                    if (doc == null) {
                        aiState = AiTaskState.Error("Không tìm thấy tệp PDF.")
                        return@launch
                    }
                    val resolvedLang = lang ?: targetLanguage
                    targetLanguage = resolvedLang
                    TranslationService.translatePdfFileStream(File(doc.localPath), resolvedLang)
                        .collect { aiState = it }
                }
                PdfTranslateMode.GEMINI_TRANSLATE_PAGE -> {
                    val bmp = pageCache[pageIdx]?.asAndroidBitmap()
                    if (bmp == null) {
                        aiState = AiTaskState.Error("Trang PDF chưa tải xong để Gemini xử lý.")
                        return@launch
                    }
                    val resolvedLang = lang ?: targetLanguage
                    targetLanguage = resolvedLang
                    GeminiAiService.analyzeBitmapStream(
                        bitmap = bmp,
                        task = GeminiDocumentTask.TRANSLATE,
                        target = resolvedLang
                    ).collect { aiState = it }
                }
                PdfTranslateMode.GEMINI_SUMMARIZE_PAGE -> {
                    val bmp = pageCache[pageIdx]?.asAndroidBitmap()
                    if (bmp == null) {
                        aiState = AiTaskState.Error("Trang PDF chưa tải xong để Gemini tóm tắt.")
                        return@launch
                    }
                    GeminiAiService.analyzeBitmapStream(
                        bitmap = bmp,
                        task = GeminiDocumentTask.SUMMARIZE
                    ).collect { aiState = it }
                }
                PdfTranslateMode.GEMINI_EXPLAIN_PAGE -> {
                    val bmp = pageCache[pageIdx]?.asAndroidBitmap()
                    if (bmp == null) {
                        aiState = AiTaskState.Error("Trang PDF chưa tải xong để Gemini phân tích.")
                        return@launch
                    }
                    GeminiAiService.analyzeBitmapStream(
                        bitmap = bmp,
                        task = GeminiDocumentTask.EXPLAIN
                    ).collect { aiState = it }
                }
                PdfTranslateMode.GEMINI_EXPLAIN_REGION -> {
                    val bmp = activeRegionBitmap
                    if (bmp == null) {
                        aiState = AiTaskState.Error("Không thể đọc vùng đã chọn.")
                        return@launch
                    }
                    GeminiAiService.analyzeBitmapStream(
                        bitmap = bmp,
                        task = GeminiDocumentTask.EXPLAIN
                    ).collect { aiState = it }
                }
                PdfTranslateMode.NONE -> Unit
            }
        }
    }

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
                            onClick = onBack,
                            modifier = Modifier.testTag("pdf_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = entity?.title ?: "Tài liệu PDF",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (pageCount > 0) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Trang $currentPageIndex / $pageCount • ",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OfficeRed
                                    )
                                    ZoomPercentReadout(
                                        zoomPercentProvider = {
                                            ((zoomScale * focalZoom.previewScale).coerceIn(PDF_MIN_ZOOM, PDF_MAX_ZOOM) * 100f).roundToInt()
                                        },
                                        color = OfficeRed
                                    )
                                }
                            } else {
                                Text(
                                    text = "PDF",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OfficeRed
                                )
                            }
                        }
                    },
                    actions = {
                        if (pageCount > 0) {
                            Box {
                                IconButton(
                                    onClick = { geminiMenu = true },
                                    modifier = Modifier.testTag("pdf_gemini_ai_button")
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = "Trợ lý Gemini AI")
                                }
                                DropdownMenu(
                                    expanded = geminiMenu,
                                    onDismissRequest = { geminiMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Dịch trang bằng Gemini AI") },
                                        leadingIcon = { Icon(Icons.Rounded.Translate, contentDescription = null) },
                                        onClick = {
                                            geminiMenu = false
                                            selectionState = null
                                            runPdfTask(PdfTranslateMode.GEMINI_TRANSLATE_PAGE, pageIdx = currentPageIndex - 1)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Tóm tắt trang (Gemini AI)") },
                                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                                        onClick = {
                                            geminiMenu = false
                                            selectionState = null
                                            runPdfTask(PdfTranslateMode.GEMINI_SUMMARIZE_PAGE, pageIdx = currentPageIndex - 1)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Phân tích trang (Gemini AI)") },
                                        leadingIcon = { Icon(Icons.Rounded.FindInPage, contentDescription = null) },
                                        onClick = {
                                            geminiMenu = false
                                            selectionState = null
                                            runPdfTask(PdfTranslateMode.GEMINI_EXPLAIN_PAGE, pageIdx = currentPageIndex - 1)
                                        }
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    selectionState = null
                                    runPdfTask(PdfTranslateMode.TRANSLATE_PAGE, pageIdx = currentPageIndex - 1)
                                },
                                modifier = Modifier.testTag("pdf_translate_button")
                            ) {
                                Icon(Icons.Rounded.Translate, contentDescription = "Dịch Anh ↔ Việt")
                            }
                        }
                        IconButton(
                            onClick = { showPrintDialog = true },
                            modifier = Modifier.testTag("pdf_print_button")
                        ) {
                            Icon(Icons.Rounded.LocalPrintshop, contentDescription = "In PDF")
                        }
                        Box {
                            IconButton(
                                onClick = { overflowMenu = true },
                                modifier = Modifier.testTag("pdf_more_button")
                            ) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "Thêm tùy chọn")
                            }
                            DropdownMenu(
                                expanded = overflowMenu,
                                onDismissRequest = { overflowMenu = false }
                            ) {
                                if (pageCount > 0) {
                                    DropdownMenuItem(
                                        text = { Text("Dịch trang hiện tại (Anh ↔ Việt)") },
                                        leadingIcon = { Icon(Icons.Rounded.Translate, contentDescription = null) },
                                        onClick = {
                                            overflowMenu = false
                                            runPdfTask(PdfTranslateMode.TRANSLATE_PAGE, pageIdx = currentPageIndex - 1)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Dịch toàn bộ tệp PDF (Ngoại tuyến)") },
                                        leadingIcon = { Icon(Icons.Rounded.Translate, contentDescription = null) },
                                        onClick = {
                                            overflowMenu = false
                                            runPdfTask(PdfTranslateMode.TRANSLATE_FULL_PDF, lang = targetLanguage)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Trích xuất văn bản trang $currentPageIndex") },
                                        leadingIcon = { Icon(Icons.Rounded.TextFields, contentDescription = null) },
                                        onClick = {
                                            overflowMenu = false
                                            activeRegionBitmap = pageCache[currentPageIndex - 1]?.asAndroidBitmap()
                                            runPdfTask(PdfTranslateMode.EXTRACT_TEXT, pageIdx = currentPageIndex - 1)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Lưu bản sao PDF") },
                                    leadingIcon = { Icon(Icons.Rounded.SaveAlt, contentDescription = null) },
                                    onClick = {
                                        overflowMenu = false
                                        val doc = entity ?: return@DropdownMenuItem
                                        savePdfCopyLauncher.launch("${doc.title}.pdf")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Chia sẻ PDF") },
                                    leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                    onClick = {
                                        overflowMenu = false
                                        val doc = entity ?: return@DropdownMenuItem
                                        scope.launch {
                                            runCatching {
                                                val bytes = repository.loadPdfBytes(doc)
                                                val file = repository.createShareableExportFile(
                                                    doc.title,
                                                    ExportFormat.PDF,
                                                    pdfBytes = bytes
                                                )
                                                val uri = FileProvider.getUriForFile(
                                                    context,
                                                    "${context.packageName}.fileprovider",
                                                    file
                                                )
                                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "application/pdf"
                                                    putExtra(Intent.EXTRA_STREAM, uri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(sendIntent, "Chia sẻ PDF"))
                                            }.onFailure { err ->
                                                snackbarHostState.showSnackbar("Không thể chia sẻ PDF: ${err.localizedMessage ?: "Lỗi xuất tệp"}")
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!isLoading && errorMessage == null && pageCount > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        Column {
                            HorizontalDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Giữ vào chữ để chọn • Trang $currentPageIndex/$pageCount",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { animateZoomTo(zoomScale * focalZoom.previewScale - 0.20f) },
                                        modifier = Modifier.testTag("pdf_zoom_out_btn")
                                    ) {
                                        Icon(Icons.Rounded.ZoomOut, contentDescription = "Thu nhỏ")
                                    }
                                    TextButton(
                                        onClick = { animateZoomTo(1.0f) },
                                        modifier = Modifier.testTag("pdf_zoom_reset_btn")
                                    ) {
                                        ZoomPercentReadout(
                                            zoomPercentProvider = {
                                                ((zoomScale * focalZoom.previewScale).coerceIn(PDF_MIN_ZOOM, PDF_MAX_ZOOM) * 100f).roundToInt()
                                            },
                                            color = OfficeBlue
                                        )
                                    }
                                    IconButton(
                                        onClick = { animateZoomTo(zoomScale * focalZoom.previewScale + 0.20f) },
                                        modifier = Modifier.testTag("pdf_zoom_in_btn")
                                    ) {
                                        Icon(Icons.Rounded.ZoomIn, contentDescription = "Phóng to")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = OfficeRed)
                    }
                }
                errorMessage != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(errorMessage!!, color = MaterialTheme.colorScheme.error)
                    }
                }
                else -> {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .background(MaterialTheme.colorScheme.background)
                            .clipToBounds()
                            .onSizeChanged {
                                viewportWidthPx = it.width.toFloat().coerceAtLeast(1f)
                                viewportHeightPx = it.height.toFloat().coerceAtLeast(1f)
                            }
                            .twoFingerPinchZoom(
                                onZoomChange = { zoomChange, centroid, panDelta ->
                                    zoomAnimJob?.cancel()
                                    isPinching = true
                                    if (selectionState != null) selectionState = null
                                    focalZoom = ZoomMath.stepFocalPreview(
                                        current = focalZoom,
                                        baseZoom = zoomScale,
                                        zoomFactor = zoomChange,
                                        centroid = centroid,
                                        panDelta = panDelta,
                                        minZoom = PDF_MIN_ZOOM,
                                        maxZoom = PDF_MAX_ZOOM,
                                        viewportWidthPx = viewportWidthPx,
                                        viewportHeightPx = viewportHeightPx
                                    )
                                },
                                onPinchEnd = {
                                    isPinching = false
                                    val target = (zoomScale * focalZoom.previewScale).coerceIn(PDF_MIN_ZOOM, PDF_MAX_ZOOM)
                                    val commit = commitPdfZoomCallback
                                    if (commit != null) {
                                        commit(target, focalZoom.tx, focalZoom.ty)
                                    } else {
                                        focalZoom = FocalZoomTransform.Identity
                                        zoomScale = target
                                    }
                                }
                            )
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onTap = {
                                        if (selectionState != null) selectionState = null
                                    },
                                    onDoubleTap = { tapOffset ->
                                        selectionState = null
                                        val curEffective = zoomScale * focalZoom.previewScale
                                        animateZoomTo(
                                            targetRaw = if (curEffective > 1.25f) 1.0f else 2.0f,
                                            focal = tapOffset
                                        )
                                    }
                                )
                            }
                    ) {
                        val density = LocalDensity.current
                        val basePageWidthDp = (maxWidth - 24.dp).coerceAtLeast(240.dp).coerceAtMost(820.dp)
                        val zoomedWidthDp = basePageWidthDp * zoomScale
                        val renderPixelWidth = with(density) {
                            (basePageWidthDp.toPx() * 1.45f).roundToInt().coerceIn(640, 1440)
                        }

                        val commitPdfZoom: (Float, Float, Float) -> Unit = { targetZoom, tx, ty ->
                            val committed = targetZoom.coerceIn(PDF_MIN_ZOOM, PDF_MAX_ZOOM)
                            val oldZoom = zoomScale
                            val factor = if (oldZoom > 0f) committed / oldZoom else 1f
                            val oldContentW = with(density) { (basePageWidthDp * oldZoom + 24.dp).toPx() }
                            val newContentW = with(density) { (basePageWidthDp * committed + 24.dp).toPx() }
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
                                if (abs(anchor.residualDeltaPx) > 0.5f) {
                                    listState.scrollBy(anchor.residualDeltaPx)
                                }
                            }
                        }
                        commitPdfZoomCallback = commitPdfZoom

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
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .width(zoomedWidthDp + 24.dp)
                                    .fillMaxSize(),
                                contentPadding = PaddingValues(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                items(
                                    count = pageCount,
                                    key = { it }
                                ) { pageIndex ->
                                    val bitmap = pageCache[pageIndex]
                                    LaunchedEffect(pageIndex, pdfRenderer) {
                                        val renderer = pdfRenderer ?: return@LaunchedEffect
                                        if (pageCache[pageIndex] == null) {
                                            val rendered = withContext(Dispatchers.IO) {
                                                ensureActive()
                                                renderMutex.withLock {
                                                    ensureActive()
                                                    runCatching {
                                                        renderer.openPage(pageIndex).use { page ->
                                                            val aspect = page.height.toFloat() / page.width.coerceAtLeast(1)
                                                            pageAspects[pageIndex] = aspect
                                                            val w = renderPixelWidth
                                                            val h = (w * aspect).roundToInt().coerceAtLeast(100)
                                                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                                            bmp.eraseColor(AndroidColor.WHITE)
                                                            page.render(
                                                                bmp,
                                                                null,
                                                                null,
                                                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                                                            )
                                                            bmp.asImageBitmap()
                                                        }
                                                    }.getOrNull()
                                                }
                                            }
                                            if (rendered != null) {
                                                pageCache[pageIndex] = rendered
                                                evictDistantPages(pageIndex)
                                            }
                                        }
                                    }

                                    val coordsHolder = remember { PdfPageCoordsHolder() }
                                    val pageAspect = pageAspects[pageIndex] ?: 1.414f

                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color.White,
                                        shadowElevation = 2.dp,
                                        modifier = Modifier.width(zoomedWidthDp)
                                    ) {
                                        if (bitmap != null) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .onGloballyPositioned { coordsHolder.coords = it }
                                                    .pointerInput(pageIndex, bitmap) {
                                                        detectDragGesturesAfterLongPress(
                                                            onDragStart = { offset ->
                                                                val coords = coordsHolder.coords
                                                                val pBounds = if (coords != null && coords.isAttached) coords.boundsInRoot() else Rect.Zero
                                                                val pSize = coords?.size ?: IntSize.Zero
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                selectionState = PdfRegionSelection(
                                                                    pageIndex = pageIndex,
                                                                    start = offset,
                                                                    end = offset,
                                                                    viewSize = pSize,
                                                                    pageBoundsInRoot = pBounds,
                                                                    isMenuOpen = false
                                                                )
                                                            },
                                                            onDrag = { change, _ ->
                                                                change.consume()
                                                                val cur = selectionState
                                                                if (cur != null && cur.pageIndex == pageIndex) {
                                                                    val coords = coordsHolder.coords
                                                                    val pSize = coords?.size ?: cur.viewSize
                                                                    val pBounds = if (coords != null && coords.isAttached) coords.boundsInRoot() else cur.pageBoundsInRoot
                                                                    val clamped = Offset(
                                                                        change.position.x.coerceIn(0f, pSize.width.toFloat()),
                                                                        change.position.y.coerceIn(0f, pSize.height.toFloat())
                                                                    )
                                                                    selectionState = cur.copy(
                                                                        end = clamped,
                                                                        viewSize = pSize,
                                                                        pageBoundsInRoot = pBounds
                                                                    )
                                                                }
                                                            },
                                                            onDragEnd = {
                                                                val cur = selectionState
                                                                if (cur != null && cur.pageIndex == pageIndex) {
                                                                    selectionState = cur
                                                                        .ensureMinimumSelectionRect()
                                                                        .copy(isMenuOpen = true)
                                                                }
                                                            },
                                                            onDragCancel = {
                                                                selectionState = null
                                                            }
                                                        )
                                                    }
                                            ) {
                                                Image(
                                                    bitmap = bitmap,
                                                    contentDescription = "Trang PDF ${pageIndex + 1}",
                                                    contentScale = ContentScale.FillWidth,
                                                    modifier = Modifier.fillMaxWidth()
                                                )

                                                val activeSel = selectionState
                                                if (activeSel != null && activeSel.pageIndex == pageIndex) {
                                                    val rect = activeSel.localRect()
                                                    Canvas(modifier = Modifier.matchParentSize()) {
                                                        drawRect(
                                                            color = OfficeBlue.copy(alpha = 0.22f),
                                                            topLeft = rect.topLeft,
                                                            size = Size(rect.width, rect.height)
                                                        )
                                                        drawRect(
                                                            color = OfficeBlue,
                                                            topLeft = rect.topLeft,
                                                            size = Size(rect.width, rect.height),
                                                            style = Stroke(width = 2.dp.toPx())
                                                        )
                                                        drawCircle(
                                                            color = OfficeBlue,
                                                            radius = 6.dp.toPx(),
                                                            center = rect.topLeft
                                                        )
                                                        drawCircle(
                                                            color = OfficeBlue,
                                                            radius = 6.dp.toPx(),
                                                            center = rect.bottomRight
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(zoomedWidthDp * pageAspect),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(28.dp),
                                                    strokeWidth = 2.5.dp
                                                )
                                            }
                                        }
                                    }
                                }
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
                                        ((zoomScale * focalZoom.previewScale).coerceIn(PDF_MIN_ZOOM, PDF_MAX_ZOOM) * 100f).roundToInt()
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

        val activeSel = selectionState
        FloatingSelectionPopup(
            visible = activeSel?.isMenuOpen == true,
            anchorRectInRoot = activeSel?.rootRect() ?: Rect.Zero,
            onDismiss = { selectionState = null },
            actions = if (activeSel != null) {
                listOf(
                    FloatingMenuAction(
                        id = "pdf_gemini_region",
                        label = "Gemini AI",
                        icon = Icons.Rounded.AutoAwesome,
                        accentTint = Color(0xFFFCD34D),
                        onClick = {
                            activeRegionBitmap = cropSelectionBitmap(activeSel)
                            val pIdx = activeSel.pageIndex
                            selectionState = null
                            runPdfTask(PdfTranslateMode.GEMINI_EXPLAIN_REGION, pageIdx = pIdx)
                        }
                    ),
                    FloatingMenuAction(
                        id = "pdf_translate_region",
                        label = "Dịch vùng",
                        icon = Icons.Rounded.Translate,
                        accentTint = Color(0xFF93C5FD),
                        onClick = {
                            activeRegionBitmap = cropSelectionBitmap(activeSel)
                            val pIdx = activeSel.pageIndex
                            selectionState = null
                            runPdfTask(PdfTranslateMode.TRANSLATE_REGION, pageIdx = pIdx)
                        }
                    ),
                    FloatingMenuAction(
                        id = "pdf_extract_copy",
                        label = "Trích chữ",
                        icon = Icons.Rounded.ContentCopy,
                        onClick = {
                            activeRegionBitmap = cropSelectionBitmap(activeSel)
                            val pIdx = activeSel.pageIndex
                            selectionState = null
                            runPdfTask(PdfTranslateMode.EXTRACT_TEXT, pageIdx = pIdx)
                        }
                    ),
                    FloatingMenuAction(
                        id = "pdf_speak_region",
                        label = "Đọc to",
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        onClick = {
                            val bmp = cropSelectionBitmap(activeSel)
                            selectionState = null
                            if (bmp != null) {
                                scope.launch {
                                    TranslationService.extractTextFromImageStream(bmp).collect { st ->
                                        if (st is AiTaskState.Success) {
                                            clipboard.setText(AnnotatedString(st.text))
                                            speechReader.speak(st.text)
                                        } else if (st is AiTaskState.Error) {
                                            snackbarHostState.showSnackbar(st.message)
                                        }
                                    }
                                }
                            }
                        }
                    ),
                    FloatingMenuAction(
                        id = "pdf_select_page",
                        label = "Cả trang",
                        icon = Icons.Rounded.SelectAll,
                        onClick = {
                            val pIdx = activeSel.pageIndex
                            activeRegionBitmap = pageCache[pIdx]?.asAndroidBitmap()
                            selectionState = null
                            runPdfTask(PdfTranslateMode.EXTRACT_TEXT, pageIdx = pIdx)
                        }
                    ),
                    FloatingMenuAction(
                        id = "pdf_close_sel",
                        label = "Bỏ chọn",
                        icon = Icons.Rounded.Close,
                        onClick = { selectionState = null }
                    )
                )
            } else emptyList()
        )
    }

    if (translateMode != PdfTranslateMode.NONE) {
        val isGeminiMode = translateMode in setOf(
            PdfTranslateMode.GEMINI_TRANSLATE_PAGE,
            PdfTranslateMode.GEMINI_SUMMARIZE_PAGE,
            PdfTranslateMode.GEMINI_EXPLAIN_PAGE,
            PdfTranslateMode.GEMINI_EXPLAIN_REGION
        )
        val showLangSelector = translateMode in setOf(
            PdfTranslateMode.TRANSLATE_REGION,
            PdfTranslateMode.TRANSLATE_PAGE,
            PdfTranslateMode.TRANSLATE_FULL_PDF,
            PdfTranslateMode.GEMINI_TRANSLATE_PAGE
        )
        AiTranslateResultDialog(
            title = when (translateMode) {
                PdfTranslateMode.TRANSLATE_REGION -> "Dịch vùng PDF (Anh ↔ Việt)"
                PdfTranslateMode.EXTRACT_TEXT -> "Văn bản trích xuất (Trang ${activePageIndexForTask + 1})"
                PdfTranslateMode.TRANSLATE_PAGE -> "Dịch trang ${activePageIndexForTask + 1} PDF (Anh ↔ Việt)"
                PdfTranslateMode.TRANSLATE_FULL_PDF -> "Dịch PDF ngoại tuyến (Anh ↔ Việt)"
                PdfTranslateMode.GEMINI_TRANSLATE_PAGE -> "Dịch trang ${activePageIndexForTask + 1} (Gemini AI)"
                PdfTranslateMode.GEMINI_SUMMARIZE_PAGE -> "Tóm tắt trang ${activePageIndexForTask + 1} (Gemini AI)"
                PdfTranslateMode.GEMINI_EXPLAIN_PAGE -> "Phân tích trang ${activePageIndexForTask + 1} (Gemini AI)"
                PdfTranslateMode.GEMINI_EXPLAIN_REGION -> "Phân tích vùng PDF (Gemini AI)"
                PdfTranslateMode.NONE -> ""
            },
            sourcePreview = null,
            selectedTarget = targetLanguage,
            showLanguageSelector = showLangSelector,
            aiState = aiState,
            canApplyToDocument = false,
            headerIcon = if (isGeminiMode) Icons.Rounded.AutoAwesome else Icons.Rounded.Translate,
            loadingMessage = if (isGeminiMode) {
                "Đang phân tích hình ảnh bằng Gemini AI..."
            } else {
                "Đang dịch ngoại tuyến Anh ↔ Việt..."
            },
            onSelectLanguage = { lang ->
                runPdfTask(translateMode, lang = lang, pageIdx = activePageIndexForTask)
            },
            onRetry = {
                runPdfTask(translateMode, lang = targetLanguage, pageIdx = activePageIndexForTask)
            },
            onReadAloud = { text -> speechReader.speak(text) },
            onDismiss = {
                activeTaskJob?.cancel()
                speechReader.stop()
                aiState = AiTaskState.Idle
                translateMode = PdfTranslateMode.NONE
            }
        )
    }

    if (showPrintDialog && entity != null) {
        val doc = entity ?: return
        PrintPreviewDialog(
            docTitle = doc.title,
            docType = DocType.PDF,
            defaultLandscape = false,
            defaultPaperSize = defaultPaperSize,
            savedPrinters = savedPrinters,
            previewPdfProvider = { opts ->
                withContext(Dispatchers.IO) {
                    val bytes = repository.loadPdfBytes(doc)
                    PdfExporter.applyPdfPrintLayout(context, bytes, opts)
                }
            },
            onDismiss = { showPrintDialog = false },
            onPrintSystem = { opts ->
                scope.launch {
                    val raw = repository.loadPdfBytes(doc)
                    val finalBytes = withContext(Dispatchers.IO) {
                        PdfExporter.applyPdfPrintLayout(context, raw, opts)
                    }
                    OfficePrintAdapter.startSystemPrint(
                        context,
                        doc.title,
                        landscape = opts.landscape,
                        paperSize = opts.paperSize
                    ) {
                        finalBytes
                    }
                }
            },
            onPrintLanPrinter = { printer, opts ->
                scope.launch {
                    val raw = repository.loadPdfBytes(doc)
                    val finalBytes = withContext(Dispatchers.IO) {
                        PdfExporter.applyPdfPrintLayout(context, raw, opts)
                    }
                    val (_, msg) = lanPrinterManager.sendDirectPrintJob(
                        host = printer.host,
                        port = printer.port,
                        protocol = printer.protocol,
                        jobName = doc.title,
                        copies = opts.copies,
                        pdfBytes = finalBytes
                    )
                    snackbarHostState.showSnackbar(msg)
                }
            },
            onOpenPrintCenter = {
                showPrintDialog = false
                onOpenPrintCenter()
            }
        )
    }
}
