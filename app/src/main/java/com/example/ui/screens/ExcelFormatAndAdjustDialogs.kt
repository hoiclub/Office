package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.CellFormatType
import com.example.domain.model.ExcelSheet
import com.example.engine.FormulaEvaluator
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.OfficeEmerald
import kotlin.math.roundToInt
import com.example.ui.theme.OfficeIcons as Icons

@Composable
fun CellFormatPickerDialog(
    targetLabel: String,
    sampleRawInput: String,
    currentFormat: CellFormatType,
    onSelectFormat: (CellFormatType) -> Unit,
    onDismiss: () -> Unit
) {
    var categoryTab by remember { mutableIntStateOf(0) } // 0 = Currency, 1 = Date/Time, 2 = Number/General
    val sampleBase = remember(sampleRawInput, categoryTab) {
        when {
            sampleRawInput.isNotBlank() && sampleRawInput.toDoubleOrNull() != null -> sampleRawInput
            sampleRawInput.isNotBlank() && FormulaEvaluator.parseDateOrTimeToExcelSerial(sampleRawInput) != null -> sampleRawInput
            categoryTab == 1 -> "46367.78472" // 11/12/2026 18:50
            else -> "1500000"
        }
    }

    val items = when (categoryTab) {
        0 -> listOf(
            CellFormatType.CURRENCY_VND,
            CellFormatType.CURRENCY_USD,
            CellFormatType.CURRENCY_EUR,
            CellFormatType.CURRENCY_JPY
        )
        1 -> listOf(
            CellFormatType.DATE_DMY,
            CellFormatType.DATE_MDY,
            CellFormatType.DATE_YMD,
            CellFormatType.DATETIME_DMY,
            CellFormatType.TIME_HM,
            CellFormatType.TIME_HMS
        )
        else -> listOf(
            CellFormatType.GENERAL,
            CellFormatType.NUMBER,
            CellFormatType.PERCENT
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.AttachMoney, contentDescription = null, tint = OfficeEmerald) },
        title = { Text("Định dạng dữ liệu ($targetLabel)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = categoryTab == 0,
                        onClick = { categoryTab = 0 },
                        label = { Text("Tiền tệ", maxLines = 1) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("format_tab_currency")
                    )
                    FilterChip(
                        selected = categoryTab == 1,
                        onClick = { categoryTab = 1 },
                        label = { Text("Ngày giờ", maxLines = 1) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("format_tab_datetime")
                    )
                    FilterChip(
                        selected = categoryTab == 2,
                        onClick = { categoryTab = 2 },
                        label = { Text("Số / %", maxLines = 1) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("format_tab_number")
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items.forEach { fmt ->
                        val selected = fmt == currentFormat
                        val preview = FormulaEvaluator.formatDisplayValue(
                            raw = sampleBase,
                            formatType = fmt,
                            numberFormatCode = fmt.xlsxFormatCode
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) OfficeEmerald.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onSelectFormat(fmt)
                                    onDismiss()
                                }
                                .testTag("format_option_${fmt.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = fmt.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) OfficeEmerald else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = preview,
                                    fontFamily = JetBrainsMono,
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
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}

@Composable
fun RowColumnAdjustDialog(
    initialTab: Int,
    sheet: ExcelSheet,
    selectedRow: Int,
    selectedCol: Int,
    isReadOnly: Boolean,
    onSetColWidth: (Int, Int) -> Unit,
    onAutoFitCol: (Int) -> Unit,
    onResetColWidth: (Int) -> Unit,
    onFormatCol: (Int, CellFormatType) -> Unit,
    onInsertColLeft: (Int) -> Unit,
    onInsertColRight: (Int) -> Unit,
    onDeleteCol: (Int) -> Unit,
    onSetRowHeight: (Int, Float) -> Unit,
    onAutoFitRow: (Int) -> Unit,
    onResetRowHeight: (Int) -> Unit,
    onFormatRow: (Int, CellFormatType) -> Unit,
    onInsertRowAbove: (Int) -> Unit,
    onInsertRowBelow: (Int) -> Unit,
    onDeleteRow: (Int) -> Unit,
    onOpenFullFormatPickerForCol: (Int) -> Unit,
    onOpenFullFormatPickerForRow: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    val colName = FormulaEvaluator.colIndexToName(selectedCol)
    val rowNumber = selectedRow + 1

    var colWidthSlider by remember(selectedCol, sheet.getColumnWidthDp(selectedCol)) {
        mutableFloatStateOf(sheet.getColumnWidthDp(selectedCol))
    }
    var rowHeightSlider by remember(selectedRow, sheet.getRowHeightDp(selectedRow)) {
        mutableFloatStateOf(sheet.getRowHeightDp(selectedRow))
    }

    val quickFormats = remember {
        listOf(
            "Chung" to CellFormatType.GENERAL,
            "Số" to CellFormatType.NUMBER,
            "₫ VND" to CellFormatType.CURRENCY_VND,
            "$ USD" to CellFormatType.CURRENCY_USD,
            "€ EUR" to CellFormatType.CURRENCY_EUR,
            "¥ JPY" to CellFormatType.CURRENCY_JPY,
            "dd/MM/yyyy" to CellFormatType.DATE_DMY,
            "Ngày giờ" to CellFormatType.DATETIME_DMY,
            "HH:mm" to CellFormatType.TIME_HM,
            "%" to CellFormatType.PERCENT
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Tune, contentDescription = null, tint = OfficeEmerald) },
        title = { Text("Điều chỉnh & Định dạng Hàng / Cột") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        label = { Text("Cột $colName") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        label = { Text("Hàng $rowNumber") },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (isReadOnly) {
                    Text(
                        text = "Tệp đang ở chế độ Chỉ đọc. Tắt Chỉ đọc để chỉnh sửa kích thước hoặc định dạng hàng cột.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (activeTab == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Độ rộng cột $colName", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = "${colWidthSlider.roundToInt()} dp",
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            color = OfficeEmerald
                        )
                    }
                    Slider(
                        value = colWidthSlider,
                        onValueChange = { colWidthSlider = it },
                        onValueChangeFinished = { onSetColWidth(selectedCol, colWidthSlider.roundToInt()) },
                        valueRange = 44f..340f,
                        colors = SliderDefaults.colors(thumbColor = OfficeEmerald, activeTrackColor = OfficeEmerald)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onAutoFitCol(selectedCol) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Tự vừa chữ", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onResetColWidth(selectedCol) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Mặc định", maxLines = 1)
                        }
                    }

                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Định dạng dữ liệu cột $colName", style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = {
                            onDismiss()
                            onOpenFullFormatPickerForCol(selectedCol)
                        }) {
                            Text("Chi tiết")
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickFormats.forEach { (label, fmt) ->
                            FilterChip(
                                selected = false,
                                onClick = { onFormatCol(selectedCol, fmt) },
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                    }

                    HorizontalDivider()
                    Text("Thêm / Xóa cột", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onInsertColLeft(selectedCol) },
                            modifier = Modifier.weight(1f)
                        ) { Text("+ Chèn trái", maxLines = 1) }
                        OutlinedButton(
                            onClick = { onInsertColRight(selectedCol) },
                            modifier = Modifier.weight(1f)
                        ) { Text("+ Chèn phải", maxLines = 1) }
                    }
                    if (sheet.colCount > 1) {
                        OutlinedButton(
                            onClick = {
                                onDeleteCol(selectedCol)
                                onDismiss()
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Xóa cột $colName")
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Chiều cao hàng $rowNumber", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = "${rowHeightSlider.roundToInt()} dp",
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            color = OfficeEmerald
                        )
                    }
                    Slider(
                        value = rowHeightSlider,
                        onValueChange = { rowHeightSlider = it },
                        onValueChangeFinished = { onSetRowHeight(selectedRow, rowHeightSlider) },
                        valueRange = 22f..260f,
                        colors = SliderDefaults.colors(thumbColor = OfficeEmerald, activeTrackColor = OfficeEmerald)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onAutoFitRow(selectedRow) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Tự vừa dòng", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onResetRowHeight(selectedRow) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Mặc định", maxLines = 1)
                        }
                    }

                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Định dạng dữ liệu hàng $rowNumber", style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = {
                            onDismiss()
                            onOpenFullFormatPickerForRow(selectedRow)
                        }) {
                            Text("Chi tiết")
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickFormats.forEach { (label, fmt) ->
                            FilterChip(
                                selected = false,
                                onClick = { onFormatRow(selectedRow, fmt) },
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                    }

                    HorizontalDivider()
                    Text("Thêm / Xóa hàng", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onInsertRowAbove(selectedRow) },
                            modifier = Modifier.weight(1f)
                        ) { Text("+ Chèn trên", maxLines = 1) }
                        OutlinedButton(
                            onClick = { onInsertRowBelow(selectedRow) },
                            modifier = Modifier.weight(1f)
                        ) { Text("+ Chèn dưới", maxLines = 1) }
                    }
                    if (sheet.rowCount > 1) {
                        OutlinedButton(
                            onClick = {
                                onDeleteRow(selectedRow)
                                onDismiss()
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Xóa hàng $rowNumber")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Xong") }
        }
    )
}
