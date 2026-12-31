package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.domain.model.PaperSizeOption
import com.example.engine.DocumentScannerEngine
import com.example.engine.PaperCornerDetector
import com.example.engine.ScanFilterMode
import com.example.ui.theme.OfficeEmerald
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import com.example.ui.theme.OfficeIcons as Icons

private enum class ScannerStep {
    CAMERA,
    ADJUST_CORNERS,
    REVIEW_PAGES
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentScannerScreen(
    defaultPaperSize: PaperSizeOption,
    onBack: () -> Unit,
    onPdfSaved: (title: String, pdfBytes: ByteArray, pageCount: Int, destinationUri: Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val draftDir = remember { File(context.cacheDir, "scan_drafts").apply { mkdirs() } }
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var step by remember { mutableStateOf(ScannerStep.CAMERA) }
    var scannedPages by remember { mutableStateOf<List<ScannedPageDraft>>(emptyList()) }
    var paperSize by remember { mutableStateOf(defaultPaperSize) }
    var pdfTitle by remember {
        mutableStateOf("Tai_lieu_scan_${SimpleDateFormat("ddMMyy_HHmm", Locale.getDefault()).format(Date())}")
    }

    // Active crop / corner editing state
    var editingExistingIndex by remember { mutableIntStateOf(-1) }
    var activeSourceFile by remember { mutableStateOf<File?>(null) }
    var activeSourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var activeWarpedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var activeCorners by remember { mutableStateOf(PaperCornerDetector.defaultPointFs()) }
    var activeFilter by remember { mutableStateOf(ScanFilterMode.ENHANCED) }
    var activeRotationSteps by remember { mutableIntStateOf(0) }
    var isProcessingCapture by remember { mutableStateOf(false) }
    var isSavingPdf by remember { mutableStateOf(false) }
    var pendingPdfBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingPdfTitle by remember { mutableStateOf("") }
    var pendingPdfPageCount by remember { mutableIntStateOf(0) }

    // CameraX handles
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var isFlashOn by remember { mutableStateOf(false) }
    var liveCorners by remember { mutableStateOf(PaperCornerDetector.defaultPointFs()) }
    var liveFrameWidth by remember { mutableIntStateOf(3) }
    var liveFrameHeight by remember { mutableIntStateOf(4) }

    fun cleanupUnreferencedDraftFile(file: File?) {
        if (file == null) return
        if (scannedPages.none { it.sourceFile.absolutePath == file.absolutePath }) {
            runCatching { file.delete() }
        }
    }

    val savePdfLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        val bytes = pendingPdfBytes
        val title = pendingPdfTitle
        val count = pendingPdfPageCount
        pendingPdfBytes = null
        pendingPdfTitle = ""
        pendingPdfPageCount = 0
        isSavingPdf = false
        if (uri != null && bytes != null) {
            onPdfSaved(title, bytes, count, uri)
        } else if (bytes != null) {
            scope.launch {
                snackbarHostState.showSnackbar("Đã hủy chọn vị trí lưu — các trang quét vẫn được giữ lại.")
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
            draftDir.listFiles()?.forEach { it.delete() }
        }
    }

    fun recomputeWarpedPreview(
        src: Bitmap,
        corners: List<PointF>,
        filter: ScanFilterMode,
        rotSteps: Int
    ) {
        scope.launch {
            val warped = withContext(Dispatchers.Default) {
                DocumentScannerEngine.warpPerspectiveAndEnhance(src, corners, filter, rotSteps)
            }
            activeWarpedBitmap = warped
        }
    }

    fun openFileForCornerAdjust(
        file: File,
        existingIndex: Int = -1,
        presetCorners: List<PointF>? = null,
        presetFilter: ScanFilterMode = ScanFilterMode.ENHANCED,
        presetRot: Int = 0
    ) {
        scope.launch {
            isProcessingCapture = true
            val decoded = withContext(Dispatchers.IO) {
                DocumentScannerEngine.decodeOrientedBitmap(file, maxDim = 1900)
            }
            if (decoded == null) {
                isProcessingCapture = false
                snackbarHostState.showSnackbar("Không thể đọc ảnh đã chụp.")
                return@launch
            }
            val detected = presetCorners ?: withContext(Dispatchers.Default) {
                PaperCornerDetector.detectPaperCorners(decoded)
            }
            val warped = withContext(Dispatchers.Default) {
                DocumentScannerEngine.warpPerspectiveAndEnhance(decoded, detected, presetFilter, presetRot)
            }
            editingExistingIndex = existingIndex
            activeSourceFile = file
            activeSourceBitmap = decoded
            activeCorners = detected
            activeFilter = presetFilter
            activeRotationSteps = presetRot
            activeWarpedBitmap = warped
            isProcessingCapture = false
            step = ScannerStep.ADJUST_CORNERS
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val outFile = File(draftDir, "pick_${System.currentTimeMillis()}.jpg")
                val copied = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(outFile).use { output -> input.copyTo(output) }
                        }
                        outFile.exists() && outFile.length() > 0L
                    }.getOrDefault(false)
                }
                if (copied) {
                    openFileForCornerAdjust(outFile)
                } else {
                    snackbarHostState.showSnackbar("Không thể mở ảnh đã chọn.")
                }
            }
        }
    }

    fun commitActivePage(moveToReview: Boolean) {
        val file = activeSourceFile ?: return
        val srcBmp = activeSourceBitmap ?: return
        scope.launch {
            isProcessingCapture = true
            val finalBmp = withContext(Dispatchers.Default) {
                DocumentScannerEngine.warpPerspectiveAndEnhance(
                    srcBmp,
                    activeCorners,
                    activeFilter,
                    activeRotationSteps
                )
            }
            val draft = ScannedPageDraft(
                sourceFile = file,
                corners = activeCorners.map { PointF(it.x, it.y) },
                filter = activeFilter,
                rotationSteps90 = activeRotationSteps,
                previewBitmap = finalBmp
            )
            scannedPages = if (editingExistingIndex in scannedPages.indices) {
                scannedPages.toMutableList().apply { set(editingExistingIndex, draft) }
            } else {
                scannedPages + draft
            }
            editingExistingIndex = -1
            isProcessingCapture = false
            step = if (moveToReview) ScannerStep.REVIEW_PAGES else ScannerStep.CAMERA
        }
    }

    LaunchedEffect(boundCamera, isFlashOn, step) {
        val torchActive = isFlashOn && step == ScannerStep.CAMERA
        if (step != ScannerStep.CAMERA && isFlashOn) isFlashOn = false
        runCatching { boundCamera?.cameraControl?.enableTorch(torchActive) }
    }

    LaunchedEffect(hasCameraPermission, step, previewViewRef) {
        if (!hasCameraPermission || step != ScannerStep.CAMERA) return@LaunchedEffect
        val pv = previewViewRef ?: return@LaunchedEffect

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            runCatching {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(pv.surfaceProvider)
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .build()

                var lastAnalysisMs = 0L
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .apply {
                        setAnalyzer(cameraExecutor) { imageProxy ->
                            try {
                                val now = System.currentTimeMillis()
                                if (now - lastAnalysisMs >= 180L) {
                                    lastAnalysisMs = now
                                    val yPlane = imageProxy.planes[0]
                                    val buffer = yPlane.buffer
                                    val bytes = ByteArray(buffer.remaining())
                                    buffer.get(bytes)
                                    val result = PaperCornerDetector.detectPaperCornersFromYPlane(
                                        yBytes = bytes,
                                        rowStride = yPlane.rowStride,
                                        srcWidth = imageProxy.width,
                                        srcHeight = imageProxy.height,
                                        rotationDegrees = imageProxy.imageInfo.rotationDegrees
                                    )
                                    val smoothed = liveCorners.zip(result.corners) { prev, next ->
                                        PointF(prev.x * 0.4f + next.x * 0.6f, prev.y * 0.4f + next.y * 0.6f)
                                    }
                                    pv.post {
                                        liveCorners = smoothed
                                        liveFrameWidth = result.frameWidth
                                        liveFrameHeight = result.frameHeight
                                    }
                                }
                            } finally {
                                imageProxy.close()
                            }
                        }
                    }

                provider.unbindAll()
                val cam = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    capture,
                    analysis
                )
                imageCapture = capture
                boundCamera = cam
                cameraError = null
            }.onFailure { err ->
                cameraError = "Thiết bị không có camera khả dụng (${err.localizedMessage ?: "Lỗi camera"})."
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun handleAdjustBack() {
        if (editingExistingIndex < 0) {
            cleanupUnreferencedDraftFile(activeSourceFile)
        }
        activeSourceFile = null
        editingExistingIndex = -1
        step = if (scannedPages.isNotEmpty()) {
            ScannerStep.REVIEW_PAGES
        } else {
            ScannerStep.CAMERA
        }
    }

    BackHandler {
        when (step) {
            ScannerStep.ADJUST_CORNERS -> handleAdjustBack()
            ScannerStep.REVIEW_PAGES -> step = ScannerStep.CAMERA
            ScannerStep.CAMERA -> onBack()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (step) {
                            ScannerStep.CAMERA -> "Quét tài liệu thành PDF"
                            ScannerStep.ADJUST_CORNERS -> "Căn góc giấy"
                            ScannerStep.REVIEW_PAGES -> "Danh sách trang (${scannedPages.size})"
                        },
                        maxLines = 1
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            when (step) {
                                ScannerStep.CAMERA -> onBack()
                                ScannerStep.ADJUST_CORNERS -> handleAdjustBack()
                                ScannerStep.REVIEW_PAGES -> step = ScannerStep.CAMERA
                            }
                        },
                        modifier = Modifier.testTag("scanner_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                actions = {
                    if (step == ScannerStep.CAMERA && boundCamera != null) {
                        IconButton(
                            onClick = { isFlashOn = !isFlashOn },
                            modifier = Modifier.testTag("scanner_flash_button")
                        ) {
                            Icon(
                                if (isFlashOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                contentDescription = "Đèn flash"
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        modifier = modifier
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (step) {
                ScannerStep.CAMERA -> {
                    CameraCaptureStep(
                        hasPermission = hasCameraPermission,
                        cameraError = cameraError,
                        liveCorners = liveCorners,
                        liveFrameWidth = liveFrameWidth,
                        liveFrameHeight = liveFrameHeight,
                        pageCount = scannedPages.size,
                        isBusy = isProcessingCapture,
                        onPreviewReady = { previewViewRef = it },
                        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        onPickPhoto = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onShutter = {
                            val cap = imageCapture
                            if (cap == null || isProcessingCapture) return@CameraCaptureStep
                            isProcessingCapture = true
                            val outFile = File(draftDir, "scan_${System.currentTimeMillis()}.jpg")
                            val opts = ImageCapture.OutputFileOptions.Builder(outFile).build()
                            cap.takePicture(
                                opts,
                                cameraExecutor,
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                        openFileForCornerAdjust(outFile)
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        scope.launch {
                                            isProcessingCapture = false
                                            snackbarHostState.showSnackbar("Không thể chụp ảnh: ${exception.message}")
                                        }
                                    }
                                }
                            )
                        },
                        onOpenReview = {
                            if (scannedPages.isNotEmpty()) step = ScannerStep.REVIEW_PAGES
                        }
                    )
                }

                ScannerStep.ADJUST_CORNERS -> {
                    val src = activeSourceBitmap
                    if (src != null) {
                        CornerAdjustView(
                            sourceBitmap = src,
                            warpedPreview = activeWarpedBitmap,
                            corners = activeCorners,
                            filterMode = activeFilter,
                            existingPageCount = scannedPages.size,
                            isEditingExisting = editingExistingIndex >= 0,
                            isBusy = isProcessingCapture,
                            onCornerMove = { idx, pt ->
                                activeCorners = activeCorners.toMutableList().apply { set(idx, pt) }
                            },
                            onCornerDragFinished = {
                                recomputeWarpedPreview(src, activeCorners, activeFilter, activeRotationSteps)
                            },
                            onAutoDetectCorners = {
                                scope.launch {
                                    val detected = withContext(Dispatchers.Default) {
                                        PaperCornerDetector.detectPaperCorners(src)
                                    }
                                    activeCorners = detected
                                    recomputeWarpedPreview(src, detected, activeFilter, activeRotationSteps)
                                }
                            },
                            onRotate90 = {
                                activeRotationSteps = (activeRotationSteps + 1) % 4
                                recomputeWarpedPreview(src, activeCorners, activeFilter, activeRotationSteps)
                            },
                            onFilterChange = { mode ->
                                activeFilter = mode
                                recomputeWarpedPreview(src, activeCorners, mode, activeRotationSteps)
                            },
                            onRetakeOrCancel = {
                                handleAdjustBack()
                            },
                            onConfirmAndScanNext = { commitActivePage(moveToReview = false) },
                            onConfirmAndReview = { commitActivePage(moveToReview = true) }
                        )
                    }
                }

                ScannerStep.REVIEW_PAGES -> {
                    ScannedPagesReviewView(
                        pages = scannedPages,
                        pdfTitle = pdfTitle,
                        paperSize = paperSize,
                        isSaving = isSavingPdf,
                        onTitleChange = { pdfTitle = it },
                        onPaperSizeChange = { paperSize = it },
                        onMovePage = { from, to ->
                            if (from in scannedPages.indices && to in scannedPages.indices) {
                                val list = scannedPages.toMutableList()
                                val item = list.removeAt(from)
                                list.add(to, item)
                                scannedPages = list
                            }
                        },
                        onEditCorners = { index ->
                            val draft = scannedPages[index]
                            openFileForCornerAdjust(
                                file = draft.sourceFile,
                                existingIndex = index,
                                presetCorners = draft.corners,
                                presetFilter = draft.filter,
                                presetRot = draft.rotationSteps90
                            )
                        },
                        onRotatePage = { index ->
                            val draft = scannedPages[index]
                            scope.launch {
                                val decoded = withContext(Dispatchers.IO) {
                                    DocumentScannerEngine.decodeOrientedBitmap(draft.sourceFile, 1900)
                                } ?: return@launch
                                val nextRot = (draft.rotationSteps90 + 1) % 4
                                val warped = withContext(Dispatchers.Default) {
                                    DocumentScannerEngine.warpPerspectiveAndEnhance(
                                        decoded, draft.corners, draft.filter, nextRot
                                    )
                                }
                                decoded.recycle()
                                scannedPages = scannedPages.toMutableList().apply {
                                    set(index, draft.copy(rotationSteps90 = nextRot, previewBitmap = warped))
                                }
                            }
                        },
                        onDeletePage = { index ->
                            val removed = scannedPages.getOrNull(index)
                            scannedPages = scannedPages.toMutableList().apply { removeAt(index) }
                            if (removed != null) {
                                cleanupUnreferencedDraftFile(removed.sourceFile)
                            }
                            if (scannedPages.isEmpty()) step = ScannerStep.CAMERA
                        },
                        onScanMore = { step = ScannerStep.CAMERA },
                        onPickFromGallery = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onSavePdf = {
                            if (scannedPages.isEmpty() || isSavingPdf) return@ScannedPagesReviewView
                            scope.launch {
                                isSavingPdf = true
                                try {
                                    val cleanTitle = pdfTitle.trim().ifEmpty { "Tai_lieu_scan" }
                                    val safeFileName = cleanTitle
                                        .replace(Regex("[^a-zA-Z0-9\\p{L}_\\- ]"), "_")
                                        .replace(Regex("\\s+"), "_")
                                        .ifEmpty { "Tai_lieu_scan" }
                                    val bytes = withContext(Dispatchers.Default) {
                                        DocumentScannerEngine.createMultiPagePdfFromBitmaps(
                                            pages = scannedPages.map { it.previewBitmap },
                                            paperSize = paperSize
                                        )
                                    }
                                    pendingPdfBytes = bytes
                                    pendingPdfTitle = cleanTitle
                                    pendingPdfPageCount = scannedPages.size
                                    savePdfLocationLauncher.launch("$safeFileName.pdf")
                                } catch (e: Exception) {
                                    isSavingPdf = false
                                    snackbarHostState.showSnackbar("Không thể tạo PDF: ${e.localizedMessage ?: "Lỗi xử lý ảnh"}")
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraCaptureStep(
    hasPermission: Boolean,
    cameraError: String?,
    liveCorners: List<PointF>,
    liveFrameWidth: Int,
    liveFrameHeight: Int,
    pageCount: Int,
    isBusy: Boolean,
    onPreviewReady: (PreviewView) -> Unit,
    onRequestPermission: () -> Unit,
    onPickPhoto: () -> Unit,
    onShutter: () -> Unit,
    onOpenReview: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .navigationBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            if (hasPermission && cameraError == null) {
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            scaleType = PreviewView.ScaleType.FIT_CENTER
                            onPreviewReady(this)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (liveCorners.size == 4) {
                        val fw = liveFrameWidth.toFloat().coerceAtLeast(1f)
                        val fh = liveFrameHeight.toFloat().coerceAtLeast(1f)
                        val fitScale = minOf(size.width / fw, size.height / fh)
                        val drawW = fw * fitScale
                        val drawH = fh * fitScale
                        val left = (size.width - drawW) / 2f
                        val top = (size.height - drawH) / 2f

                        val mapped = liveCorners.map { Offset(left + it.x * drawW, top + it.y * drawH) }
                        val path = Path().apply {
                            moveTo(mapped[0].x, mapped[0].y)
                            lineTo(mapped[1].x, mapped[1].y)
                            lineTo(mapped[2].x, mapped[2].y)
                            lineTo(mapped[3].x, mapped[3].y)
                            close()
                        }
                        drawPath(
                            path = path,
                            color = OfficeEmerald.copy(alpha = 0.14f)
                        )
                        drawPath(
                            path = path,
                            color = OfficeEmerald,
                            style = Stroke(width = 2.5.dp.toPx())
                        )
                        mapped.forEach { pt ->
                            drawCircle(
                                color = OfficeEmerald,
                                radius = 6.dp.toPx(),
                                center = pt
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.58f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                ) {
                    Text(
                        text = "Tự động nhận diện 4 góc giấy • Có thể căn lại sau khi chụp",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                if (isBusy) {
                    CircularProgressIndicator(color = OfficeEmerald)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DocumentScanner,
                        contentDescription = null,
                        tint = OfficeEmerald,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = cameraError ?: "Cần quyền Camera để quét tài liệu thành PDF",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Ứng dụng hỗ trợ nhận diện góc giấy tự động và quét nhiều trang hoàn toàn ngoại tuyến.",
                        color = Color.White.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                    if (!hasPermission) {
                        Button(onClick = onRequestPermission, modifier = Modifier.testTag("grant_camera_button")) {
                            Text("Cấp quyền Camera")
                        }
                    }
                    OutlinedButton(onClick = onPickPhoto, modifier = Modifier.testTag("fallback_pick_photo_button")) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Chọn ảnh có sẵn để quét PDF")
                    }
                }
            }
        }

        // Bottom shutter control bar
        Surface(color = Color(0xFF111827)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onPickPhoto)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("scanner_pick_photo_button")
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Chọn ảnh", tint = Color.White)
                    Spacer(Modifier.height(2.dp))
                    Text("Chọn ảnh", color = Color.White, style = MaterialTheme.typography.labelSmall)
                }

                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(if (hasPermission && cameraError == null) OfficeEmerald else Color.Gray)
                        .clickable(enabled = hasPermission && cameraError == null && !isBusy, onClick = onShutter)
                        .testTag("scanner_shutter_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = "Chụp trang tài liệu", tint = Color.White)
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (pageCount > 0) OfficeEmerald else Color(0xFF1F2937))
                        .clickable(enabled = pageCount > 0, onClick = onOpenReview)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("scanner_review_badge"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (pageCount > 0) "Xem ($pageCount)" else "0 trang",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
