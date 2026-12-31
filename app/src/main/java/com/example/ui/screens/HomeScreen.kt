package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.ui.theme.OfficeIcons as Icons
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DocumentEntity
import com.example.domain.model.DocType
import com.example.ui.theme.OfficeAmber
import com.example.ui.theme.OfficeBlue
import com.example.ui.theme.OfficeEmerald
import com.example.ui.theme.OfficeRed
import com.example.ui.viewmodel.DocFilter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ItemDateFormatter = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
}

@Composable
fun HomeScreen(
    documents: List<DocumentEntity>,
    searchQuery: String,
    selectedFilter: DocFilter,
    isHomeMode: Boolean,
    onSearchChange: (String) -> Unit,
    onFilterChange: (DocFilter) -> Unit,
    onNewWord: () -> Unit,
    onNewExcel: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenDeviceFile: () -> Unit,
    onOpenDocument: (DocumentEntity) -> Unit,
    onPrintDocument: (DocumentEntity) -> Unit,
    onExportDocument: (DocumentEntity) -> Unit,
    onRenameDocument: (DocumentEntity) -> Unit,
    onTogglePin: (DocumentEntity) -> Unit,
    onToggleReadOnly: (DocumentEntity) -> Unit,
    onDeleteDocument: (DocumentEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isHomeMode) {
                item {
                    QuickActionGrid(
                        onOpenScanner = onOpenScanner,
                        onOpenDeviceFile = onOpenDeviceFile
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Tìm tài liệu Word, Excel, PDF...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Tìm kiếm") },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Xóa tìm kiếm")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_documents_input")
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DocFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { onFilterChange(filter) },
                            label = { Text(filter.label) },
                            modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isHomeMode) "Tài liệu gần đây" else "Tất cả tệp cục bộ",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "${documents.size} tệp",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (documents.isEmpty()) {
                item {
                    EmptyDocumentsState(
                        onNewWord = onNewWord,
                        onNewExcel = onNewExcel
                    )
                }
            } else {
                items(documents, key = { it.id }) { doc ->
                    DocumentListItem(
                        doc = doc,
                        onClick = { onOpenDocument(doc) },
                        onPrint = { onPrintDocument(doc) },
                        onExport = { onExportDocument(doc) },
                        onRename = { onRenameDocument(doc) },
                        onTogglePin = { onTogglePin(doc) },
                        onToggleReadOnly = { onToggleReadOnly(doc) },
                        onDelete = { onDeleteDocument(doc) }
                    )
                }
            }

            item { Spacer(Modifier.height(72.dp)) }
        }
    }
}

@Composable
private fun QuickActionGrid(
    onOpenScanner: () -> Unit,
    onOpenDeviceFile: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        QuickActionTile(
            title = "Mở từ máy",
            subtitle = "DOCX, XLSX, PDF, CSV",
            icon = Icons.Rounded.FolderOpen,
            accentColor = Color(0xFF4F46E5),
            onClick = onOpenDeviceFile,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("quick_open_file_button")
        )
        QuickActionTile(
            title = "Quét tài liệu PDF bằng Camera",
            subtitle = "Nhận diện góc giấy • Căn thẳng • Scan nhiều trang",
            icon = Icons.Rounded.DocumentScanner,
            accentColor = OfficeRed,
            onClick = onOpenScanner,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("quick_scan_pdf_button")
        )
    }
}

@Composable
private fun QuickActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DocumentListItem(
    doc: DocumentEntity,
    onClick: () -> Unit,
    onPrint: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleReadOnly: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val badgeColor = when (doc.type) {
        DocType.WORD -> OfficeBlue
        DocType.EXCEL -> OfficeEmerald
        DocType.PDF -> OfficeRed
    }
    val badgeLetter = when (doc.type) {
        DocType.WORD -> "W"
        DocType.EXCEL -> "X"
        DocType.PDF -> "PDF"
    }
    val formattedDate = remember(doc.lastModified) {
        ItemDateFormatter.get()?.format(Date(doc.lastModified)) ?: ""
    }
    val sizeText = remember(doc.sizeBytes) {
        if (doc.sizeBytes < 1024) "${doc.sizeBytes} B" else "${(doc.sizeBytes / 1024).coerceAtLeast(1)} KB"
    }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.5.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("doc_item_${doc.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(badgeColor),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeLetter,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = if (doc.type == DocType.PDF) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleLarge
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = doc.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (doc.isPinned) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.PushPin,
                            contentDescription = "Đã ghim",
                            tint = OfficeAmber,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    if (doc.isReadOnly) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Chỉ đọc",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${doc.fileName} • $sizeText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${doc.summary.ifEmpty { doc.type.displayLabel }} • $formattedDate",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("doc_menu_${doc.id}")
                ) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Tùy chọn tài liệu")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("In trực tiếp") },
                        leadingIcon = { Icon(Icons.Rounded.LocalPrintshop, contentDescription = null) },
                        onClick = { menuExpanded = false; onPrint() }
                    )
                    DropdownMenuItem(
                        text = { Text("Xuất / Chia sẻ") },
                        leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                        onClick = { menuExpanded = false; onExport() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (doc.isPinned) "Bỏ ghim" else "Ghim lên đầu") },
                        leadingIcon = { Icon(Icons.Rounded.PushPin, contentDescription = null) },
                        onClick = { menuExpanded = false; onTogglePin() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (doc.isReadOnly) "Cho phép sửa" else "Bảo vệ chỉ đọc") },
                        leadingIcon = {
                            Icon(
                                if (doc.isReadOnly) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                                contentDescription = null
                            )
                        },
                        onClick = { menuExpanded = false; onToggleReadOnly() }
                    )
                    DropdownMenuItem(
                        text = { Text("Đổi tên") },
                        leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
                        onClick = { menuExpanded = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text("Xóa tài liệu", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyDocumentsState(
    onNewWord: () -> Unit,
    onNewExcel: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Không có tài liệu phù hợp",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Tạo tài liệu Word, bảng tính Excel mới hoặc mở tệp Word, Excel, PDF có sẵn trên máy.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(
                    selected = true,
                    onClick = onNewWord,
                    label = { Text("+ Word") }
                )
                FilterChip(
                    selected = true,
                    onClick = onNewExcel,
                    label = { Text("+ Excel") }
                )
            }
        }
    }
}
