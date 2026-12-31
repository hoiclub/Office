package com.example.ui.components

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import com.example.ui.theme.OfficeIcons as Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.example.ai.AiTaskState
import com.example.ai.TargetLanguage
import kotlin.math.roundToInt

class OfficeTextToolbarController : TextToolbar {
    var isMenuVisible by mutableStateOf(false)
        private set
    var anchorRect by mutableStateOf(Rect.Zero)
        private set
    var onCopyAction by mutableStateOf<(() -> Unit)?>(null)
        private set
    var onCutAction by mutableStateOf<(() -> Unit)?>(null)
        private set
    var onPasteAction by mutableStateOf<(() -> Unit)?>(null)
        private set
    var onSelectAllAction by mutableStateOf<(() -> Unit)?>(null)
        private set

    override val status: TextToolbarStatus
        get() = if (isMenuVisible) TextToolbarStatus.Shown else TextToolbarStatus.Hidden

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {
        anchorRect = rect
        onCopyAction = onCopyRequested
        onPasteAction = onPasteRequested
        onCutAction = onCutRequested
        onSelectAllAction = onSelectAllRequested
        isMenuVisible = onCopyRequested != null || onCutRequested != null ||
            onPasteRequested != null || onSelectAllRequested != null
    }

    override fun hide() {
        isMenuVisible = false
    }

    /**
     * Reads the currently selected text without permanently clobbering the user's clipboard
     * when running non-copy actions (like Translate, Explain, Read Aloud, or Search).
     */
    fun extractSelectedText(clipboardManager: ClipboardManager): String {
        val copyFn = onCopyAction ?: return ""
        val previous = clipboardManager.getText()
        copyFn.invoke()
        val copied = clipboardManager.getText()?.text.orEmpty()
        if (previous != null && copied != previous.text) {
            clipboardManager.setText(previous)
        }
        return copied
    }
}

data class FloatingMenuAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val accentTint: Color? = null,
    val onClick: () -> Unit
)

@Composable
fun FloatingSelectionPopup(
    visible: Boolean,
    anchorRectInRoot: Rect,
    onDismiss: () -> Unit,
    actions: List<FloatingMenuAction>
) {
    if (!visible || actions.isEmpty()) return
    val density = LocalDensity.current

    val positionProvider = object : PopupPositionProvider {
        override fun calculatePosition(
            anchorBounds: IntRect,
            windowSize: IntSize,
            layoutDirection: LayoutDirection,
            popupContentSize: IntSize
        ): IntOffset {
            val marginPx = with(density) { 12.dp.roundToPx() }
            val topSafePx = with(density) { 56.dp.roundToPx() }
            val desiredX = (anchorRectInRoot.center.x - popupContentSize.width / 2f).roundToInt()
            val x = desiredX.coerceIn(
                marginPx,
                (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
            )
            val aboveY = (anchorRectInRoot.top - popupContentSize.height - with(density) { 10.dp.roundToPx() }).roundToInt()
            val belowY = (anchorRectInRoot.bottom + with(density) { 12.dp.roundToPx() }).roundToInt()
            val y = if (aboveY >= topSafePx) {
                aboveY
            } else {
                belowY.coerceAtMost((windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(topSafePx))
            }
            return IntOffset(x, y)
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = false)
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + scaleIn(initialScale = 0.92f),
            exit = fadeOut()
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 10.dp,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .testTag("floating_selection_menu")
            ) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    actions.forEach { action ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { action.onClick() }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("floating_action_${action.id}")
                        ) {
                            Icon(
                                imageVector = action.icon,
                                contentDescription = action.label,
                                tint = action.accentTint ?: MaterialTheme.colorScheme.inverseOnSurface,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = action.label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WordTextToolbarOverlay(
    controller: OfficeTextToolbarController,
    isEditMode: Boolean,
    onTranslateText: (String) -> Unit,
    onSearchInDoc: (String) -> Unit,
    onReadAloud: (String) -> Unit,
    onExplainWithGemini: ((String) -> Unit)? = null
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val actions = buildList {
        if (controller.onCopyAction != null) {
            if (onExplainWithGemini != null) {
                add(
                    FloatingMenuAction(
                        id = "gemini_ai",
                        label = "Gemini AI",
                        icon = Icons.Rounded.AutoAwesome,
                        accentTint = Color(0xFFFCD34D),
                        onClick = {
                            val txt = controller.extractSelectedText(clipboard)
                            controller.hide()
                            if (txt.isNotBlank()) onExplainWithGemini(txt)
                        }
                    )
                )
            }
            add(
                FloatingMenuAction(
                    id = "translate",
                    label = "Dịch",
                    icon = Icons.Rounded.Translate,
                    accentTint = Color(0xFF93C5FD),
                    onClick = {
                        val txt = controller.extractSelectedText(clipboard)
                        controller.hide()
                        if (txt.isNotBlank()) onTranslateText(txt)
                    }
                )
            )
            add(
                FloatingMenuAction(
                    id = "copy",
                    label = "Sao chép",
                    icon = Icons.Rounded.ContentCopy,
                    onClick = {
                        controller.onCopyAction?.invoke()
                        controller.hide()
                    }
                )
            )
        }
        if (isEditMode && controller.onCutAction != null) {
            add(
                FloatingMenuAction(
                    id = "cut",
                    label = "Cắt",
                    icon = Icons.Rounded.ContentCut,
                    onClick = {
                        controller.onCutAction?.invoke()
                        controller.hide()
                    }
                )
            )
        }
        if (isEditMode && controller.onPasteAction != null) {
            add(
                FloatingMenuAction(
                    id = "paste",
                    label = "Dán",
                    icon = Icons.Rounded.ContentPaste,
                    onClick = {
                        controller.onPasteAction?.invoke()
                        controller.hide()
                    }
                )
            )
        }
        if (controller.onCopyAction != null) {
            add(
                FloatingMenuAction(
                    id = "speak",
                    label = "Đọc to",
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    onClick = {
                        val txt = controller.extractSelectedText(clipboard)
                        controller.hide()
                        if (txt.isNotBlank()) onReadAloud(txt)
                    }
                )
            )
            add(
                FloatingMenuAction(
                    id = "search",
                    label = "Tìm trong tệp",
                    icon = Icons.Rounded.Search,
                    onClick = {
                        val txt = controller.extractSelectedText(clipboard)
                        controller.hide()
                        if (txt.isNotBlank()) onSearchInDoc(txt)
                    }
                )
            )
            add(
                FloatingMenuAction(
                    id = "share",
                    label = "Chia sẻ",
                    icon = Icons.Rounded.Share,
                    onClick = {
                        val txt = controller.extractSelectedText(clipboard)
                        controller.hide()
                        if (txt.isNotBlank()) {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, txt)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(intent, "Chia sẻ đoạn văn bản"))
                            }
                        }
                    }
                )
            )
        }
        if (controller.onSelectAllAction != null) {
            add(
                FloatingMenuAction(
                    id = "select_all",
                    label = "Chọn hết",
                    icon = Icons.Rounded.SelectAll,
                    onClick = {
                        controller.onSelectAllAction?.invoke()
                    }
                )
            )
        }
    }

    FloatingSelectionPopup(
        visible = controller.isMenuVisible,
        anchorRectInRoot = controller.anchorRect,
        onDismiss = { controller.hide() },
        actions = actions
    )
}

@Composable
fun AiTranslateResultDialog(
    title: String,
    sourcePreview: String?,
    selectedTarget: TargetLanguage,
    showLanguageSelector: Boolean,
    aiState: AiTaskState,
    canApplyToDocument: Boolean = false,
    applyButtonLabel: String = "Áp dụng vào tài liệu",
    headerIcon: ImageVector = Icons.Rounded.Translate,
    loadingMessage: String = "Đang dịch ngoại tuyến Anh ↔ Việt...",
    onSelectLanguage: (TargetLanguage) -> Unit,
    onRetry: () -> Unit,
    onReadAloud: (String) -> Unit,
    onApplyToDocument: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val resultText = when (aiState) {
        is AiTaskState.Streaming -> aiState.text
        is AiTaskState.Success -> aiState.text
        else -> ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = headerIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Đóng")
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (showLanguageSelector) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Dịch sang:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TargetLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = lang == selectedTarget,
                                onClick = { onSelectLanguage(lang) },
                                label = { Text(lang.label, fontSize = 12.sp) }
                            )
                        }
                    }
                }

                if (!sourcePreview.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "Nội dung gốc",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = sourcePreview,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                HorizontalDivider()

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 90.dp, max = 300.dp)
                ) {
                    when (aiState) {
                        AiTaskState.Idle, AiTaskState.Loading -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                Text(
                                    text = loadingMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        is AiTaskState.Error -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = aiState.message,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                OutlinedButton(onClick = onRetry) {
                                    Text("Thử lại")
                                }
                            }
                        }
                        is AiTaskState.Streaming, is AiTaskState.Success -> {
                            SelectionContainer {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        text = resultText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (resultText.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(resultText))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Sao chép", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onReadAloud(resultText) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Đọc to", maxLines = 1)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, resultText)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(intent, "Chia sẻ nội dung"))
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Chia sẻ", maxLines = 1)
                        }
                        if (canApplyToDocument && onApplyToDocument != null && aiState is AiTaskState.Success) {
                            Button(
                                onClick = {
                                    onApplyToDocument(resultText)
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.FindInPage, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(applyButtonLabel, maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {}
    )
}
