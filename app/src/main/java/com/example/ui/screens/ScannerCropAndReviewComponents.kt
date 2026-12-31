package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.PaperSizeOption
import com.example.engine.ScanFilterMode
import com.example.ui.theme.OfficeEmerald
import java.io.File
import java.util.UUID
import kotlin.math.hypot
import com.example.ui.theme.OfficeIcons as Icons

data class ScannedPageDraft(
    val id: String = UUID.randomUUID().toString(),
    val sourceFile: File,
    val corners: List<PointF>,
    val filter: ScanFilterMode = ScanFilterMode.ENHANCED,
    val rotationSteps90: Int = 0,
    val previewBitmap: Bitmap
)

@Composable
fun CornerAdjustView(
    sourceBitmap: Bitmap,
    warpedPreview: Bitmap?,
    corners: List<PointF>,
    filterMode: ScanFilterMode,
    existingPageCount: Int,
    isEditingExisting: Boolean,
    isBusy: Boolean,
    onCornerMove: (Int, PointF) -> Unit,
    onCornerDragFinished: () -> Unit,
    onAutoDetectCorners: () -> Unit,
    onRotate90: () -> Unit,
    onFilterChange: (ScanFilterMode) -> Unit,
    onRetakeOrCancel: () -> Unit,
    onConfirmAndScanNext: () -> Unit,
    onConfirmAndReview: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showFlattenedPreview by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0B1120))
            .navigationBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            if (showFlattenedPreview && warpedPreview != null) {
                Image(
                    bitmap = warpedPreview.asImageBitmap(),
                    contentDescription = "Xem trước trang sau khi căn phẳng",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                InteractiveCornerOverlay(
                    bitmap = sourceBitmap,
                    corners = corners,
                    onCornerMove = onCornerMove,
                    onCornerDragFinished = onCornerDragFinished
                )
            }

            if (isBusy) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.72f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = OfficeEmerald)
                        Text("Đang căn chỉnh trang...", color = Color.White, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = showFlattenedPreview,
                        onClick = { showFlattenedPreview = !showFlattenedPreview },
                        leadingIcon = { Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(if (showFlattenedPreview) "Đang xem phẳng" else "Xem phẳng") },
                        modifier = Modifier.testTag("toggle_flat_preview_chip")
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            showFlattenedPreview = false
                            onAutoDetectCorners()
                        },
                        leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Tự nhận góc") },
                        modifier = Modifier.testTag("auto_detect_corners_chip")
                    )
                    FilterChip(
                        selected = false,
                        onClick = onRotate90,
                        leadingIcon = { Icon(Icons.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Xoay 90°") },
                        modifier = Modifier.testTag("rotate_scan_chip")
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScanFilterMode.entries.forEach { mode ->
                        FilterChip(
                            selected = filterMode == mode,
                            onClick = { onFilterChange(mode) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("scan_filter_${mode.name.lowercase()}")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRetakeOrCancel,
                        enabled = !isBusy,
                        modifier = Modifier.weight(0.9f)
                    ) {
                        Text(if (isEditingExisting) "Hủy" else "Chụp lại", maxLines = 1)
                    }
                    if (!isEditingExisting) {
                        OutlinedButton(
                            onClick = onConfirmAndScanNext,
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1.15f)
                                .testTag("add_and_scan_next_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Trang tiếp", maxLines = 1)
                        }
                    }
                    Button(
                        onClick = onConfirmAndReview,
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = OfficeEmerald),
                        modifier = Modifier
                            .weight(1.25f)
                            .testTag("confirm_page_review_button")
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (isEditingExisting) "Cập nhật" else "Xong (${existingPageCount + 1})",
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveCornerOverlay(
    bitmap: Bitmap,
    corners: List<PointF>,
    onCornerMove: (Int, PointF) -> Unit,
    onCornerDragFinished: () -> Unit
) {
    val density = LocalDensity.current
    val touchRadiusPx = with(density) { 52.dp.toPx() }
    var activeHandle by remember { mutableIntStateOf(-1) }
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val latestCorners by rememberUpdatedState(corners)
    val latestOnCornerMove by rememberUpdatedState(onCornerMove)
    val latestOnDragFinished by rememberUpdatedState(onCornerDragFinished)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val cw = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val ch = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val bw = bitmap.width.toFloat().coerceAtLeast(1f)
        val bh = bitmap.height.toFloat().coerceAtLeast(1f)

        val fitScale = minOf(cw / bw, ch / bh)
        val drawW = bw * fitScale
        val drawH = bh * fitScale
        val left = (cw - drawW) / 2f
        val top = (ch - drawH) / 2f

        Image(
            bitmap = imageBitmap,
            contentDescription = "Ảnh tài liệu để chỉnh 4 góc",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(drawW, drawH, left, top) {
                    var dragDeltaFromCorner = Offset.Zero
                    detectDragGestures(
                        onDragStart = { startOffset ->
                            var closestIdx = -1
                            var minDist = touchRadiusPx
                            var bestDelta = Offset.Zero
                            latestCorners.forEachIndexed { idx, p ->
                                val px = left + p.x * drawW
                                val py = top + p.y * drawH
                                val d = hypot(startOffset.x - px, startOffset.y - py)
                                if (d < minDist) {
                                    minDist = d
                                    closestIdx = idx
                                    bestDelta = Offset(px - startOffset.x, py - startOffset.y)
                                }
                            }
                            dragDeltaFromCorner = bestDelta
                            activeHandle = closestIdx
                        },
                        onDragEnd = {
                            if (activeHandle in 0..3) {
                                latestOnDragFinished()
                            }
                            activeHandle = -1
                        },
                        onDragCancel = {
                            if (activeHandle in 0..3) {
                                latestOnDragFinished()
                            }
                            activeHandle = -1
                        },
                        onDrag = { change, _ ->
                            val idx = activeHandle
                            if (idx in 0..3) {
                                change.consume()
                                val targetX = change.position.x + dragDeltaFromCorner.x
                                val targetY = change.position.y + dragDeltaFromCorner.y
                                val nx = ((targetX - left) / drawW).coerceIn(0.01f, 0.99f)
                                val ny = ((targetY - top) / drawH).coerceIn(0.01f, 0.99f)
                                latestOnCornerMove(idx, PointF(nx, ny))
                            }
                        }
                    )
                }
        ) {
            if (corners.size == 4) {
                val screenPts = corners.map { Offset(left + it.x * drawW, top + it.y * drawH) }
                val quadPath = Path().apply {
                    moveTo(screenPts[0].x, screenPts[0].y)
                    lineTo(screenPts[1].x, screenPts[1].y)
                    lineTo(screenPts[2].x, screenPts[2].y)
                    lineTo(screenPts[3].x, screenPts[3].y)
                    close()
                }
                val outerPath = Path().apply {
                    addRect(Rect(left, top, left + drawW, top + drawH))
                }
                val maskPath = Path.combine(PathOperation.Difference, outerPath, quadPath)
                drawPath(maskPath, color = Color.Black.copy(alpha = 0.45f))

                drawPath(
                    path = quadPath,
                    color = OfficeEmerald,
                    style = Stroke(width = 2.8.dp.toPx())
                )

                screenPts.forEachIndexed { idx, pt ->
                    val isDragging = idx == activeHandle
                    val haloRadius = if (isDragging) 22.dp.toPx() else 14.dp.toPx()
                    drawCircle(
                        color = OfficeEmerald.copy(alpha = 0.32f),
                        radius = haloRadius,
                        center = pt
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 9.dp.toPx(),
                        center = pt
                    )
                    drawCircle(
                        color = OfficeEmerald,
                        radius = 6.dp.toPx(),
                        center = pt
                    )
                }
            }
        }

        // Magnifier loupe circle pinned to top-left (or top-right if dragging top-left)
        val draggedCorner = corners.getOrNull(activeHandle)
        if (draggedCorner != null && corners.size == 4) {
            val placeOnRight = draggedCorner.x < 0.48f && draggedCorner.y < 0.48f
            CornerMagnifierLoupe(
                imageBitmap = imageBitmap,
                bitmapWidth = bw,
                bitmapHeight = bh,
                baseFitScale = fitScale,
                corners = corners,
                cornerIndex = activeHandle,
                modifier = Modifier
                    .align(if (placeOnRight) Alignment.TopEnd else Alignment.TopStart)
                    .padding(10.dp)
                    .testTag("corner_magnifier_loupe")
            )
        }
    }
}

@Composable
private fun CornerMagnifierLoupe(
    imageBitmap: ImageBitmap,
    bitmapWidth: Float,
    bitmapHeight: Float,
    baseFitScale: Float,
    corners: List<PointF>,
    cornerIndex: Int,
    modifier: Modifier = Modifier
) {
    val focus = corners[cornerIndex]
    val prevCorner = corners[(cornerIndex + 3) % 4]
    val nextCorner = corners[(cornerIndex + 1) % 4]

    Box(
        modifier = modifier
            .size(120.dp)
            .shadow(10.dp, CircleShape)
            .clip(CircleShape)
            .background(Color(0xFF0F172A))
            .border(2.5.dp, OfficeEmerald, CircleShape)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val zoomScale = (baseFitScale * 2.8f).coerceAtLeast(1.4f)
            val focusPxX = focus.x * bitmapWidth
            val focusPxY = focus.y * bitmapHeight

            drawRect(color = Color(0xFF0F172A))

            translate(
                left = radius - focusPxX * zoomScale,
                top = radius - focusPxY * zoomScale
            ) {
                scale(scaleX = zoomScale, scaleY = zoomScale, pivot = Offset.Zero) {
                    drawImage(image = imageBitmap)
                }
            }

            // Draw zoomed corner lines meeting at center of loupe
            val center = Offset(radius, radius)
            val prevOffset = Offset(
                radius + (prevCorner.x - focus.x) * bitmapWidth * zoomScale,
                radius + (prevCorner.y - focus.y) * bitmapHeight * zoomScale
            )
            val nextOffset = Offset(
                radius + (nextCorner.x - focus.x) * bitmapWidth * zoomScale,
                radius + (nextCorner.y - focus.y) * bitmapHeight * zoomScale
            )
            drawLine(
                color = OfficeEmerald.copy(alpha = 0.9f),
                start = prevOffset,
                end = center,
                strokeWidth = 2.dp.toPx()
            )
            drawLine(
                color = OfficeEmerald.copy(alpha = 0.9f),
                start = center,
                end = nextOffset,
                strokeWidth = 2.dp.toPx()
            )

            // Crisp crosshair target reticle at loupe center
            val arm = 12.dp.toPx()
            drawCircle(
                color = Color.White,
                radius = 16.dp.toPx(),
                center = center,
                style = Stroke(width = 1.6.dp.toPx())
            )
            drawLine(
                color = Color.White,
                start = Offset(center.x - arm, center.y),
                end = Offset(center.x + arm, center.y),
                strokeWidth = 1.6.dp.toPx()
            )
            drawLine(
                color = Color.White,
                start = Offset(center.x, center.y - arm),
                end = Offset(center.x, center.y + arm),
                strokeWidth = 1.6.dp.toPx()
            )
            drawCircle(
                color = OfficeEmerald,
                radius = 3.5.dp.toPx(),
                center = center
            )
        }
    }
}

@Composable
fun ScannedPagesReviewView(
    pages: List<ScannedPageDraft>,
    pdfTitle: String,
    paperSize: PaperSizeOption,
    isSaving: Boolean,
    onTitleChange: (String) -> Unit,
    onPaperSizeChange: (PaperSizeOption) -> Unit,
    onMovePage: (Int, Int) -> Unit,
    onEditCorners: (Int) -> Unit,
    onRotatePage: (Int) -> Unit,
    onDeletePage: (Int) -> Unit,
    onScanMore: () -> Unit,
    onPickFromGallery: () -> Unit,
    onSavePdf: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = pdfTitle,
                            onValueChange = onTitleChange,
                            label = { Text("Tên tệp PDF") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scanned_pdf_title_input")
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Khổ giấy:", style = MaterialTheme.typography.labelLarge)
                            listOf(PaperSizeOption.A4, PaperSizeOption.LETTER).forEach { sizeOpt ->
                                FilterChip(
                                    selected = paperSize == sizeOpt,
                                    onClick = { onPaperSizeChange(sizeOpt) },
                                    label = { Text(sizeOpt.label) }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onScanMore,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("review_scan_more_button")
                            ) {
                                Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Quét thêm trang", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onPickFromGallery,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("review_pick_photo_button")
                            ) {
                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Thêm từ ảnh", maxLines = 1)
                            }
                        }
                    }
                }
            }

            itemsIndexed(pages, key = { _, p -> p.id }) { index, page ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.testTag("scanned_page_card_$index")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            bitmap = page.previewBitmap.asImageBitmap(),
                            contentDescription = "Trang ${index + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(width = 82.dp, height = 112.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Trang ${index + 1}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${page.previewBitmap.width} × ${page.previewBitmap.height} px • ${page.filter.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { onEditCorners(index) }) {
                                    Icon(Icons.Rounded.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Căn góc")
                                }
                                TextButton(onClick = { onRotatePage(index) }) {
                                    Icon(Icons.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Xoay")
                                }
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = { onMovePage(index, index - 1) },
                                enabled = index > 0
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Đưa lên trước")
                            }
                            IconButton(
                                onClick = { onMovePage(index, index + 1) },
                                enabled = index < pages.lastIndex
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Đưa xuống sau")
                            }
                            IconButton(onClick = { onDeletePage(index) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Xóa trang",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        Surface(shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Lưu thẳng vào thư mục bạn chọn — không tốn bộ nhớ đệm",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onSavePdf,
                    enabled = pages.isNotEmpty() && !isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = OfficeEmerald),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("save_scanned_pdf_button")
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Đang chuẩn bị PDF...")
                    } else {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Chọn nơi lưu PDF (${pages.size} trang)")
                    }
                }
            }
        }
    }
}
