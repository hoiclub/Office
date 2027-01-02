package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import com.example.data.local.PrinterEntity
import com.example.domain.model.CellSelectionRange
import com.example.domain.model.DocType
import com.example.domain.model.ExcelPrintScaleMode
import com.example.domain.model.PaperSizeOption
import com.example.domain.model.PrintMargin
import com.example.domain.model.PrintOptions
import com.example.engine.PrintRangeParser
import com.example.ui.theme.OfficeIcons as Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

private enum class ExcelAreaChoice {
    ALL_DATA,
    ACTIVE_SELECTION,
    CUSTOM_RANGE
}

private enum class PageSubsetChoice {
    ALL_PAGES,
    CUSTOM_PAGES
}

@Composable
fun PrintPreviewDialog(
    docTitle: String,
    docType: DocType,
    defaultLandscape: Boolean,
    defaultPaperSize: PaperSizeOption,
    savedPrinters: List<PrinterEntity>,
    onDismiss: () -> Unit,
    onPrintSystem: (PrintOptions) -> Unit,
    onPrintLanPrinter: (PrinterEntity, PrintOptions) -> Unit,
    onOpenPrintCenter: () -> Unit,
    previewPdfProvider: (suspend (PrintOptions) -> ByteArray)? = null,
    excelSheetNames: List<String> = emptyList(),
    initialSheetIndex: Int = 0,
    activeSelection: CellSelectionRange? = null
) {
    val context = LocalContext.current

    var paperSize by remember { mutableStateOf(defaultPaperSize) }
    var landscape by remember { mutableStateOf(defaultLandscape) }
    var margin by remember { mutableStateOf(PrintMargin.NORMAL) }
    var copies by remember { mutableIntStateOf(1) }
    var showGridlines by remember { mutableStateOf(true) }
    var showColumnHeaders by remember { mutableStateOf(true) }
    var showFooter by remember { mutableStateOf(true) }

    // Excel-specific selection & scaling
    var scaleMode by remember {
        mutableStateOf(
            if (docType == DocType.EXCEL) ExcelPrintScaleMode.FIT_WIDTH else ExcelPrintScaleMode.NORMAL
        )
    }
    // null = all non-empty sheets; non-null = single sheet index
    var selectedSheetIndex by remember(excelSheetNames, initialSheetIndex) {
        mutableStateOf<Int?>(
            if (excelSheetNames.size > 1) initialSheetIndex.coerceIn(0, excelSheetNames.lastIndex) else null
        )
    }
    val hasMultiCellSelection = activeSelection != null && !activeSelection.isSingleCell
    var excelAreaChoice by remember { mutableStateOf(ExcelAreaChoice.ALL_DATA) }
    var customRangeText by remember {
        mutableStateOf(activeSelection?.let { PrintRangeParser.formatExcelRange(it) } ?: "A1:F15")
    }

    // Word / PDF page subset
    var pageSubsetChoice by remember { mutableStateOf(PageSubsetChoice.ALL_PAGES) }
    var pageRangeText by remember { mutableStateOf("") }

    // Printer selection
    var selectedPrinter by remember(savedPrinters) {
        mutableStateOf(savedPrinters.firstOrNull { it.isDefault } ?: savedPrinters.firstOrNull())
    }

    val parsedCustomRange = remember(customRangeText) {
        PrintRangeParser.parseExcelRange(customRangeText)
    }
    val isCustomRangeValid = excelAreaChoice != ExcelAreaChoice.CUSTOM_RANGE || parsedCustomRange != null
    val isPageRangeValid = pageSubsetChoice != PageSubsetChoice.CUSTOM_PAGES ||
        (pageRangeText.isNotBlank() && PrintRangeParser.isValidPageRangeSyntax(pageRangeText))

    val effectivePrintArea: CellSelectionRange? = when {
        docType != DocType.EXCEL -> null
        excelAreaChoice == ExcelAreaChoice.ACTIVE_SELECTION -> activeSelection
        excelAreaChoice == ExcelAreaChoice.CUSTOM_RANGE -> parsedCustomRange
        else -> null
    }
    val effectivePageRange: String = when {
        docType == DocType.EXCEL -> ""
        pageSubsetChoice == PageSubsetChoice.CUSTOM_PAGES && isPageRangeValid -> pageRangeText.trim()
        else -> ""
    }

    val currentOptions = remember(
        paperSize, landscape, copies, showGridlines, margin,
        showColumnHeaders, showFooter, scaleMode, selectedSheetIndex,
        effectivePrintArea, effectivePageRange
    ) {
        PrintOptions(
            paperSize = paperSize,
            landscape = landscape,
            copies = copies,
            showGridlines = showGridlines,
            fitToOnePage = scaleMode == ExcelPrintScaleMode.FIT_ONE_PAGE,
            margin = margin,
            showColumnHeaders = showColumnHeaders,
            showFooter = showFooter,
            excelScaleMode = scaleMode,
            excelSheetIndices = selectedSheetIndex?.let { listOf(it) },
            excelPrintArea = effectivePrintArea,
            pageRangeText = effectivePageRange
        )
    }

    // Preview rendering state
    var previewBytes by remember { mutableStateOf<ByteArray?>(null) }
    var previewPageIndex by remember { mutableIntStateOf(0) }
    var previewPageCount by remember { mutableIntStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingPreview by remember { mutableStateOf(false) }
    var previewError by remember { mutableStateOf<String?>(null) }

    val previewTempFile = remember {
        File(context.cacheDir, "pdf_preview_print_setup.pdf")
    }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.recycle()
            previewBitmap = null
            runCatching { previewTempFile.delete() }
        }
    }

    LaunchedEffect(currentOptions, previewPdfProvider) {
        val provider = previewPdfProvider ?: return@LaunchedEffect
        isRenderingPreview = true
        previewError = null
        delay(120)
        runCatching {
            val bytes = withContext(Dispatchers.IO) {
                provider(currentOptions)
            }
            val count = withContext(Dispatchers.IO) {
                previewTempFile.writeBytes(bytes)
                ParcelFileDescriptor.open(previewTempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { it.pageCount }
                }
            }
            bytes to count
        }.onSuccess { (bytes, count) ->
            previewBytes = bytes
            previewPageCount = count
            if (previewPageIndex >= count) previewPageIndex = (count - 1).coerceAtLeast(0)
            isRenderingPreview = false
        }.onFailure { err ->
            previewError = err.localizedMessage ?: "Không thể tạo xem trước"
            isRenderingPreview = false
        }
    }

    LaunchedEffect(previewBytes, previewPageIndex, previewPageCount) {
        if (previewBytes == null || previewPageCount <= 0) return@LaunchedEffect
        val safeIdx = previewPageIndex.coerceIn(0, previewPageCount - 1)
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(previewTempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        renderer.openPage(safeIdx).use { page ->
                            val maxDim = 920f
                            val scale = minOf(maxDim / page.width.coerceAtLeast(1), maxDim / page.height.coerceAtLeast(1))
                            val targetW = (page.width * scale).toInt().coerceAtLeast(120)
                            val targetH = (page.height * scale).toInt().coerceAtLeast(120)
                            Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).apply {
                                eraseColor(AndroidColor.WHITE)
                                page.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            }
                        }
                    }
                }
            }.getOrNull()
        }
        val old = previewBitmap
        previewBitmap = bmp
        if (old != null && old !== bmp && !old.isRecycled) {
            old.recycle()
        }
    }

    val canPrint = isCustomRangeValid && isPageRangeValid

    val useLightSystemBars = MaterialTheme.colorScheme.surface.luminance() > 0.5f

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow, useLightSystemBars) {
            dialogWindow?.let { window ->
                window.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
                window.setDimAmount(0f)
                val params = window.attributes
                params.width = ViewGroup.LayoutParams.MATCH_PARENT
                params.height = ViewGroup.LayoutParams.MATCH_PARENT
                params.gravity = Gravity.CENTER
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    params.fitInsetsTypes = 0
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    params.layoutInDisplayCutoutMode =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        } else {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                }
                window.attributes = params
                WindowCompat.setDecorFitsSystemWindows(window, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    window.statusBarColor = AndroidColor.TRANSPARENT
                    window.navigationBarColor = AndroidColor.TRANSPARENT
                }
                val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                insetsController.isAppearanceLightStatusBars = useLightSystemBars
                insetsController.isAppearanceLightNavigationBars = useLightSystemBars
                ViewCompat.requestApplyInsets(window.decorView)
            }
            onDispose { }
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Header Bar (surface extends behind status bar)
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(
                                WindowInsets.statusBars
                                    .union(WindowInsets.displayCutout)
                                    .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("print_preview_close_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Đóng")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Xem trước & Bố cục in",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = docTitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (previewPageCount > 0) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                Text(
                                    text = "$previewPageCount trang",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Live Preview Stage
                if (previewPdfProvider != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = previewBitmap
                        when {
                            bmp != null && !bmp.isRecycled -> {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Xem trước trang ${previewPageIndex + 1}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .shadow(6.dp, RoundedCornerShape(4.dp))
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color.White)
                                        .border(0.5.dp, Color(0xFFCBD5E1), RoundedCornerShape(4.dp))
                                )
                            }
                            previewError != null -> {
                                Text(
                                    text = previewError ?: "Không thể hiển thị xem trước",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            else -> {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            }
                        }

                        if (isRenderingPreview && bmp != null) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                tonalElevation = 3.dp,
                                modifier = Modifier.align(Alignment.TopEnd)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp)
                                    Text("Đang cập nhật...", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        if (previewPageCount > 1) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                                tonalElevation = 4.dp,
                                modifier = Modifier.align(Alignment.BottomCenter)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { if (previewPageIndex > 0) previewPageIndex-- },
                                        enabled = previewPageIndex > 0
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Trang trước")
                                    }
                                    Text(
                                        text = "Trang ${previewPageIndex + 1} / $previewPageCount",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp)
                                    )
                                    IconButton(
                                        onClick = { if (previewPageIndex < previewPageCount - 1) previewPageIndex++ },
                                        enabled = previewPageIndex < previewPageCount - 1
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Trang sau")
                                    }
                                }
                            }
                        }
                    }
                }

                // Controls Body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // SECTION 1: Print Area / What to print
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "1. Chọn phần cần in",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )

                                if (docType == DocType.EXCEL) {
                                    if (excelSheetNames.size > 1) {
                                        Text(
                                            text = "Trang tính",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            FilterChip(
                                                selected = selectedSheetIndex == null,
                                                onClick = { selectedSheetIndex = null },
                                                label = { Text("Tất cả (${excelSheetNames.size})") },
                                                modifier = Modifier.testTag("print_sheet_all_chip")
                                            )
                                            excelSheetNames.forEachIndexed { idx, name ->
                                                FilterChip(
                                                    selected = selectedSheetIndex == idx,
                                                    onClick = { selectedSheetIndex = idx },
                                                    label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                    modifier = Modifier.testTag("print_sheet_chip_$idx")
                                                )
                                            }
                                        }
                                    }

                                    Text(
                                        text = "Vùng in",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilterChip(
                                            selected = excelAreaChoice == ExcelAreaChoice.ALL_DATA,
                                            onClick = { excelAreaChoice = ExcelAreaChoice.ALL_DATA },
                                            label = { Text("Toàn bộ bảng") },
                                            modifier = Modifier.testTag("print_area_all_chip")
                                        )
                                        if (hasMultiCellSelection && activeSelection != null) {
                                            val selLabel = PrintRangeParser.formatExcelRange(activeSelection)
                                            FilterChip(
                                                selected = excelAreaChoice == ExcelAreaChoice.ACTIVE_SELECTION,
                                                onClick = {
                                                    excelAreaChoice = ExcelAreaChoice.ACTIVE_SELECTION
                                                    if (selectedSheetIndex == null && excelSheetNames.size > 1) {
                                                        selectedSheetIndex = initialSheetIndex.coerceIn(0, excelSheetNames.lastIndex)
                                                    }
                                                },
                                                label = { Text("Vùng chọn ($selLabel)") },
                                                modifier = Modifier.testTag("print_area_selection_chip")
                                            )
                                        }
                                        FilterChip(
                                            selected = excelAreaChoice == ExcelAreaChoice.CUSTOM_RANGE,
                                            onClick = { excelAreaChoice = ExcelAreaChoice.CUSTOM_RANGE },
                                            label = { Text("Tùy chỉnh vùng") },
                                            modifier = Modifier.testTag("print_area_custom_chip")
                                        )
                                    }

                                    if (excelAreaChoice == ExcelAreaChoice.CUSTOM_RANGE) {
                                        OutlinedTextField(
                                            value = customRangeText,
                                            onValueChange = { customRangeText = it },
                                            label = { Text("Nhập vùng ô (ví dụ: A1:F20)") },
                                            singleLine = true,
                                            isError = !isCustomRangeValid,
                                            supportingText = {
                                                Text(
                                                    if (isCustomRangeValid) "Chỉ in các ô trong vùng này"
                                                    else "Định dạng không hợp lệ. Ví dụ đúng: A1:D12"
                                                )
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("print_custom_range_input")
                                        )
                                    }
                                } else {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilterChip(
                                            selected = pageSubsetChoice == PageSubsetChoice.ALL_PAGES,
                                            onClick = { pageSubsetChoice = PageSubsetChoice.ALL_PAGES },
                                            label = { Text("Tất cả trang") },
                                            modifier = Modifier.testTag("print_pages_all_chip")
                                        )
                                        FilterChip(
                                            selected = pageSubsetChoice == PageSubsetChoice.CUSTOM_PAGES,
                                            onClick = { pageSubsetChoice = PageSubsetChoice.CUSTOM_PAGES },
                                            label = { Text("Chọn trang") },
                                            modifier = Modifier.testTag("print_pages_custom_chip")
                                        )
                                    }
                                    if (pageSubsetChoice == PageSubsetChoice.CUSTOM_PAGES) {
                                        OutlinedTextField(
                                            value = pageRangeText,
                                            onValueChange = { pageRangeText = it },
                                            label = { Text("Trang cần in (ví dụ: 1-3, 5)") },
                                            singleLine = true,
                                            isError = !isPageRangeValid,
                                            supportingText = {
                                                Text(
                                                    if (isPageRangeValid) "Để trống để in toàn bộ"
                                                    else "Ví dụ đúng: 1-3, 5"
                                                )
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("print_custom_pages_input")
                                        )
                                    }
                                }
                            }
                        }

                        // SECTION 2: Page Layout
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "2. Bố cục trang",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )

                                if (docType == DocType.EXCEL) {
                                    Text(
                                        text = "Tỷ lệ thu gọn",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(
                                            ExcelPrintScaleMode.FIT_ONE_PAGE,
                                            ExcelPrintScaleMode.FIT_WIDTH,
                                            ExcelPrintScaleMode.NORMAL
                                        ).forEach { mode ->
                                            FilterChip(
                                                selected = scaleMode == mode,
                                                onClick = { scaleMode = mode },
                                                label = { Text(mode.label) },
                                                modifier = Modifier.testTag("print_scale_${mode.name.lowercase()}")
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = "Hướng giấy & Khổ giấy",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = !landscape,
                                        onClick = { landscape = false },
                                        label = { Text("Dọc") },
                                        modifier = Modifier.testTag("print_orient_portrait")
                                    )
                                    FilterChip(
                                        selected = landscape,
                                        onClick = { landscape = true },
                                        label = { Text("Ngang") },
                                        modifier = Modifier.testTag("print_orient_landscape")
                                    )
                                    PaperSizeOption.entries.forEach { size ->
                                        FilterChip(
                                            selected = paperSize == size,
                                            onClick = { paperSize = size },
                                            label = { Text(if (size == PaperSizeOption.A4) "A4" else "Letter") },
                                            modifier = Modifier.testTag("print_paper_${size.name.lowercase()}")
                                        )
                                    }
                                }

                                Text(
                                    text = "Lề giấy",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PrintMargin.entries.forEach { m ->
                                        FilterChip(
                                            selected = margin == m,
                                            onClick = { margin = m },
                                            label = { Text(m.label) },
                                            modifier = Modifier.testTag("print_margin_${m.name.lowercase()}")
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Số bản in",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = { if (copies > 1) copies-- },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Text("-", style = MaterialTheme.typography.titleMedium)
                                    }
                                    Text(
                                        text = "$copies",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    )
                                    TextButton(
                                        onClick = { if (copies < 20) copies++ },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Text("+", style = MaterialTheme.typography.titleMedium)
                                    }
                                }

                                if (docType == DocType.EXCEL) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    PrintSwitchRow(
                                        title = "Hiện đường lưới",
                                        checked = showGridlines,
                                        onCheckedChange = { showGridlines = it },
                                        testTag = "print_gridlines_switch"
                                    )
                                    PrintSwitchRow(
                                        title = "Hiện tiêu đề cột (A, B, C...)",
                                        checked = showColumnHeaders,
                                        onCheckedChange = { showColumnHeaders = it },
                                        testTag = "print_headers_switch"
                                    )
                                }
                                if (docType != DocType.PDF) {
                                    PrintSwitchRow(
                                        title = "Hiện số trang / chân trang",
                                        checked = showFooter,
                                        onCheckedChange = { showFooter = it },
                                        testTag = "print_footer_switch"
                                    )
                                }
                            }
                        }

                        // SECTION 3: Printer Selection
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "3. Chọn máy in",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (savedPrinters.isEmpty()) {
                                    Text(
                                        text = "Bấm \"In hệ thống\" để chọn máy in Wi-Fi / Mopria hoặc Lưu PDF. Bạn cũng có thể thêm máy in LAN bên dưới.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    TextButton(onClick = onOpenPrintCenter) {
                                        Icon(Icons.Rounded.Lan, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Quét máy in LAN / Wi-Fi Direct")
                                    }
                                } else {
                                    savedPrinters.take(4).forEach { printer ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { selectedPrinter = printer }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            RadioButton(
                                                selected = selectedPrinter?.id == printer.id,
                                                onClick = { selectedPrinter = printer }
                                            )
                                            Column(Modifier.padding(start = 6.dp)) {
                                                Text(
                                                    text = printer.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    text = "${printer.host}:${printer.port} (${printer.protocol.label})",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Sticky Print Bar (surface extends behind navigation bar)
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(
                                WindowInsets.navigationBars
                                    .union(WindowInsets.ime)
                                    .union(WindowInsets.displayCutout)
                                    .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selectedPrinter != null) {
                            OutlinedButton(
                                onClick = {
                                    onPrintSystem(currentOptions)
                                    onDismiss()
                                },
                                enabled = canPrint,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("print_system_button")
                            ) {
                                Icon(Icons.Rounded.LocalPrintshop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("In hệ thống", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Button(
                                onClick = {
                                    selectedPrinter?.let { printer ->
                                        onPrintLanPrinter(printer, currentOptions)
                                        onDismiss()
                                    }
                                },
                                enabled = canPrint,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("print_lan_button")
                            ) {
                                Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("In LAN", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else {
                            Button(
                                onClick = {
                                    onPrintSystem(currentOptions)
                                    onDismiss()
                                },
                                enabled = canPrint,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("print_system_button")
                            ) {
                                Icon(Icons.Rounded.LocalPrintshop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("In ngay (Dịch vụ in Android)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrintSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
