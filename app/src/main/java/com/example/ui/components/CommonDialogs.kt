package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import com.example.ui.theme.OfficeIcons as Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.PrinterEntity
import com.example.domain.model.DocType
import com.example.domain.model.ExportFormat
import com.example.domain.model.PaperSizeOption
import com.example.domain.model.PrintOptions

@Composable
fun CreateDocumentDialog(
    docType: DocType,
    onDismiss: () -> Unit,
    onCreate: (title: String, templateId: String) -> Unit
) {
    val defaultTitle = if (docType == DocType.WORD) "Tài liệu Word mới" else "Bảng tính mới"
    var title by remember { mutableStateOf(defaultTitle) }
    var templateId by remember { mutableStateOf("blank") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = if (docType == DocType.WORD) Icons.Rounded.Description else Icons.Rounded.TableChart,
                contentDescription = null,
                tint = if (docType == DocType.WORD) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
            )
        },
        title = {
            Text(
                text = if (docType == DocType.WORD) "Tạo tài liệu Word (.docx)" else "Tạo bảng tính Excel (.xlsx)",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tên tài liệu") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_doc_title_input")
                )
                Text(
                    text = "Chọn mẫu khởi tạo",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = templateId == "blank",
                        onClick = { templateId = "blank" },
                        label = { Text("Trang trống") }
                    )
                    if (docType == DocType.WORD) {
                        FilterChip(
                            selected = templateId == "meeting",
                            onClick = { templateId = "meeting" },
                            label = { Text("Biên bản họp") }
                        )
                    } else {
                        FilterChip(
                            selected = templateId == "invoice",
                            onClick = { templateId = "invoice" },
                            label = { Text("Bảng báo giá") }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(title, templateId) },
                modifier = Modifier.testTag("confirm_create_doc_button")
            ) {
                Text("Tạo ngay")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}

@Composable
fun RenameDocumentDialog(
    currentTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var title by remember { mutableStateOf(currentTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Đổi tên tài liệu") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Tên mới") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename_doc_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { if (title.isNotBlank()) onConfirm(title) },
                modifier = Modifier.testTag("confirm_rename_button")
            ) {
                Text("Lưu tên")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

@Composable
fun ExportDocumentDialog(
    docType: DocType,
    onDismiss: () -> Unit,
    onExportSaveToDevice: (ExportFormat) -> Unit,
    onShareOffline: (ExportFormat) -> Unit,
    fitToOnePage: Boolean = false,
    onFitToOnePageChange: ((Boolean) -> Unit)? = null
) {
    val formats = remember(docType) {
        when (docType) {
            DocType.WORD -> listOf(ExportFormat.PDF, ExportFormat.DOCX, ExportFormat.TXT)
            DocType.EXCEL -> listOf(ExportFormat.PDF, ExportFormat.XLSX, ExportFormat.CSV)
            DocType.PDF -> listOf(ExportFormat.PDF)
        }
    }
    var selectedFormat by remember { mutableStateOf(formats.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null) },
        title = { Text("Xuất & Chia sẻ tài liệu") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Chọn định dạng xuất (xử lý ngoại tuyến 100%)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                formats.forEach { fmt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedFormat = fmt }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedFormat == fmt,
                            onClick = { selectedFormat = fmt }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(fmt.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                if (docType == DocType.EXCEL && selectedFormat == ExportFormat.PDF && onFitToOnePageChange != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onFitToOnePageChange(!fitToOnePage) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Thu gọn vào 1 trang PDF",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Tự co tỷ lệ toàn bộ bảng tính",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = fitToOnePage,
                            onCheckedChange = onFitToOnePageChange,
                            modifier = Modifier.testTag("export_fit_one_page_switch")
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onShareOffline(selectedFormat) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_share_button")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Chia sẻ")
                    }
                    Button(
                        onClick = { onExportSaveToDevice(selectedFormat) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_save_button")
                    ) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Lưu máy")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}

@Composable
fun DirectPrintDialog(
    docTitle: String,
    defaultLandscape: Boolean,
    defaultPaperSize: PaperSizeOption,
    savedPrinters: List<PrinterEntity>,
    onDismiss: () -> Unit,
    onPrintSystem: (PrintOptions) -> Unit,
    onPrintLanPrinter: (PrinterEntity, PrintOptions) -> Unit,
    onOpenPrintCenter: () -> Unit,
    showExcelFitOption: Boolean = false
) {
    var paperSize by remember { mutableStateOf(defaultPaperSize) }
    var landscape by remember { mutableStateOf(defaultLandscape) }
    var copies by remember { mutableIntStateOf(1) }
    var fitToOnePage by remember { mutableStateOf(false) }
    var selectedPrinter by remember(savedPrinters) {
        mutableStateOf(savedPrinters.firstOrNull { it.isDefault } ?: savedPrinters.firstOrNull())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.LocalPrintshop, contentDescription = null) },
        title = { Text("In: $docTitle", maxLines = 1) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Khổ giấy", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PaperSizeOption.entries.forEach { size ->
                        FilterChip(
                            selected = paperSize == size,
                            onClick = { paperSize = size },
                            label = { Text(if (size == PaperSizeOption.A4) "A4" else "Letter") }
                        )
                    }
                }

                Text("Hướng giấy & Số bản", style = MaterialTheme.typography.labelLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !landscape,
                        onClick = { landscape = false },
                        label = { Text("Dọc") }
                    )
                    FilterChip(
                        selected = landscape,
                        onClick = { landscape = true },
                        label = { Text("Ngang") }
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { if (copies > 1) copies-- }) { Text("-") }
                    Text("$copies bản", fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { if (copies < 20) copies++ }) { Text("+") }
                }

                if (showExcelFitOption) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { fitToOnePage = !fitToOnePage }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Thu gọn vào 1 trang giấy",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Tự co tỷ lệ toàn bộ bảng tính vừa 1 trang",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = fitToOnePage,
                            onCheckedChange = { fitToOnePage = it },
                            modifier = Modifier.testTag("print_fit_one_page_switch")
                        )
                    }
                }

                HorizontalDivider()
                Text("Máy in LAN / Wi-Fi Direct đã lưu", style = MaterialTheme.typography.labelLarge)
                if (savedPrinters.isEmpty()) {
                    Text(
                        text = "Chưa có máy in LAN nào được lưu. Bạn có thể in qua Dịch vụ in Android hoặc thiết lập máy in LAN.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = onOpenPrintCenter) {
                        Text("Quét máy in LAN / Wi-Fi Direct")
                    }
                } else {
                    savedPrinters.take(3).forEach { printer ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedPrinter = printer }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedPrinter?.id == printer.id,
                                onClick = { selectedPrinter = printer }
                            )
                            Column(Modifier.padding(start = 6.dp)) {
                                Text(printer.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    "${printer.host}:${printer.port} (${printer.protocol.label})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            onPrintSystem(PrintOptions(paperSize, landscape, copies, fitToOnePage = fitToOnePage))
                            onDismiss()
                        },
                        modifier = Modifier.testTag("print_system_button")
                    ) {
                        Text("In hệ thống")
                    }
                    if (selectedPrinter != null) {
                        Button(
                            onClick = {
                                onPrintLanPrinter(selectedPrinter!!, PrintOptions(paperSize, landscape, copies, fitToOnePage = fitToOnePage))
                                onDismiss()
                            },
                            modifier = Modifier.testTag("print_lan_button")
                        ) {
                            Text("In LAN")
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}
