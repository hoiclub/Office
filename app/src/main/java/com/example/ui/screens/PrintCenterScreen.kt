package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.ui.theme.OfficeIcons as Icons
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.DocumentEntity
import com.example.data.local.PrinterEntity
import com.example.domain.model.DiscoveredPrinter
import com.example.domain.model.DocType
import com.example.domain.model.PrinterProtocol
import com.example.domain.model.WifiDirectPeer
import com.example.printing.LanPrinterManager
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.OfficeAmber
import com.example.ui.theme.OfficeBlue
import com.example.ui.theme.OfficeEmerald

@Composable
fun PrintCenterScreen(
    documents: List<DocumentEntity>,
    savedPrinters: List<PrinterEntity>,
    discoveredLanPrinters: List<DiscoveredPrinter>,
    wifiDirectPeers: List<WifiDirectPeer>,
    wifiDirectStatus: String,
    isScanningLan: Boolean,
    isPrinterBusy: Boolean,
    printerStatusMessage: String?,
    onStartLanScan: () -> Unit,
    onStopLanScan: () -> Unit,
    onStartWifiDirectScan: () -> Unit,
    onConnectWifiDirectPeer: (WifiDirectPeer) -> Unit,
    onTestConnection: (host: String, port: Int, protocol: PrinterProtocol) -> Unit,
    onSaveManualPrinter: (name: String, host: String, port: Int, protocol: PrinterProtocol) -> Unit,
    onSaveDiscoveredPrinter: (DiscoveredPrinter) -> Unit,
    onSetDefaultPrinter: (String) -> Unit,
    onDeletePrinter: (String) -> Unit,
    onSystemPrint: (DocumentEntity, Boolean) -> Unit,
    onDirectPrintToSaved: (DocumentEntity, PrinterEntity, Boolean) -> Unit,
    onOpenPrintPreview: ((DocumentEntity) -> Unit)? = null,
    modifier: Modifier = Modifier,
    applyStatusBarsPadding: Boolean = true,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var selectedDocId by remember(documents) {
        mutableStateOf(documents.firstOrNull()?.id)
    }
    var fitExcelToOnePage by remember { mutableStateOf(false) }
    val selectedDoc = documents.firstOrNull { it.id == selectedDocId } ?: documents.firstOrNull()

    var manualName by remember { mutableStateOf("Máy in văn phòng") }
    var manualHost by remember { mutableStateOf("192.168.1.50") }
    var manualProtocol by remember { mutableStateOf(PrinterProtocol.IPP) }
    var manualPort by remember { mutableStateOf("631") }
    var permissionNotice by remember { mutableStateOf<String?>(null) }

    val requiredP2pPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.NEARBY_WIFI_DEVICES
    } else {
        Manifest.permission.ACCESS_FINE_LOCATION
    }

    val p2pPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionNotice = null
            onStartWifiDirectScan()
        } else {
            permissionNotice = "Cần cấp quyền Thiết bị Wi-Fi lân cận để quét máy in Wi-Fi Direct."
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(if (applyStatusBarsPadding) Modifier.statusBarsPadding() else Modifier),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (onBack != null) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("print_center_back_btn")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Quay lại"
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Máy in LAN & Wi-Fi Direct",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column {
                        Image(
                            painter = painterResource(id = R.drawable.img_office_banner_1796551153316),
                            contentDescription = "In tài liệu qua mạng LAN và Wi-Fi Direct",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(146.dp),
                            contentScale = ContentScale.Crop
                        )
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "In trực tiếp LAN & Wi-Fi Direct",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Kết nối trực tiếp máy in trong mạng LAN nội bộ (IPP/RAW 9100), Wi-Fi Direct (P2P) hoặc Dịch vụ in Android mà không cần Internet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Document selector & quick system print
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("1. Chọn tài liệu cần in", style = MaterialTheme.typography.titleSmall)
                        if (documents.isEmpty()) {
                            Text(
                                text = "Chưa có tài liệu nào để in.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                documents.forEach { doc ->
                                    FilterChip(
                                        selected = selectedDoc?.id == doc.id,
                                        onClick = { selectedDocId = doc.id },
                                        label = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    )
                                }
                            }
                            if (selectedDoc?.type == DocType.EXCEL) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { fitExcelToOnePage = !fitExcelToOnePage }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Thu gọn Excel vào 1 trang giấy",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "Tự co tỷ lệ toàn bộ bảng tính vừa khít 1 trang",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Switch(
                                        checked = fitExcelToOnePage,
                                        onCheckedChange = { fitExcelToOnePage = it },
                                        modifier = Modifier.testTag("print_center_fit_one_page_switch")
                                    )
                                }
                            }
                            if (onOpenPrintPreview != null && selectedDoc != null) {
                                Button(
                                    onClick = { onOpenPrintPreview(selectedDoc) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("print_center_preview_btn")
                                ) {
                                    Icon(Icons.Rounded.Visibility, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Chọn vùng in & Xem trước bố cục")
                                }
                                OutlinedButton(
                                    onClick = {
                                        onSystemPrint(selectedDoc, selectedDoc.type == DocType.EXCEL && fitExcelToOnePage)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("print_center_system_print_btn")
                                ) {
                                    Icon(Icons.Rounded.LocalPrintshop, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("In nhanh qua Dịch vụ in Android")
                                }
                            } else {
                                Button(
                                    onClick = {
                                        selectedDoc?.let { doc ->
                                            onSystemPrint(doc, doc.type == DocType.EXCEL && fitExcelToOnePage)
                                        }
                                    },
                                    enabled = selectedDoc != null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("print_center_system_print_btn")
                                ) {
                                    Icon(Icons.Rounded.LocalPrintshop, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("In qua Dịch vụ in Android (Mopria / Wi-Fi)")
                                }
                            }
                        }
                    }
                }
            }

            // Status Banner
            if (isPrinterBusy || !printerStatusMessage.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isPrinterBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(
                                text = printerStatusMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }

            // LAN Discovery + Wi-Fi Direct Discovery
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("2. Quét máy in mạng LAN & Wi-Fi Direct", style = MaterialTheme.typography.titleSmall)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { if (isScanningLan) onStopLanScan() else onStartLanScan() },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("scan_lan_printers_btn")
                            ) {
                                Icon(Icons.Rounded.Lan, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(if (isScanningLan) "Dừng quét LAN" else "Quét LAN (mDNS)")
                            }
                            OutlinedButton(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        requiredP2pPermission
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        permissionNotice = null
                                        onStartWifiDirectScan()
                                    } else {
                                        p2pPermissionLauncher.launch(requiredP2pPermission)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("scan_wifi_direct_btn")
                            ) {
                                Icon(Icons.Rounded.WifiTethering, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Wi-Fi Direct")
                            }
                        }

                        Text(
                            text = "Trạng thái Wi-Fi Direct: $wifiDirectStatus",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (permissionNotice != null) {
                            Text(
                                text = permissionNotice!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        if (discoveredLanPrinters.isNotEmpty()) {
                            HorizontalDivider()
                            Text("Máy in tìm thấy qua mDNS / Wi-Fi Direct", style = MaterialTheme.typography.labelLarge)
                            discoveredLanPrinters.forEach { printer ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Wifi, contentDescription = null, tint = OfficeBlue)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(printer.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        Text(
                                            "${printer.host}:${printer.port} • ${printer.protocol.label}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMono
                                        )
                                    }
                                    OutlinedButton(onClick = { onSaveDiscoveredPrinter(printer) }) {
                                        Text("Lưu")
                                    }
                                }
                            }
                        }

                        if (wifiDirectPeers.isNotEmpty()) {
                            HorizontalDivider()
                            Text("Thiết bị Wi-Fi Direct gần đây", style = MaterialTheme.typography.labelLarge)
                            wifiDirectPeers.forEach { peer ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                        .clickable { onConnectWifiDirectPeer(peer) }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.Radar,
                                        contentDescription = null,
                                        tint = if (peer.isPrinterHint) OfficeEmerald else OfficeAmber
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(peer.deviceName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        Text(
                                            "${peer.deviceAddress} • ${LanPrinterManager.p2pStatusLabel(peer.status)}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    Text(
                                        text = "Kết nối",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Manual LAN Printer Setup
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("3. Kết nối thủ công qua IP mạng LAN", style = MaterialTheme.typography.titleSmall)
                        OutlinedTextField(
                            value = manualName,
                            onValueChange = { manualName = it },
                            label = { Text("Tên gợi nhớ") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = manualHost,
                                onValueChange = { manualHost = it },
                                label = { Text("Địa chỉ IP máy in") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(2f)
                                    .testTag("manual_printer_ip_input")
                            )
                            OutlinedTextField(
                                value = manualPort,
                                onValueChange = { manualPort = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Cổng") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = manualProtocol == PrinterProtocol.IPP,
                                onClick = {
                                    manualProtocol = PrinterProtocol.IPP
                                    manualPort = "631"
                                },
                                label = { Text("IPP (:631)") }
                            )
                            FilterChip(
                                selected = manualProtocol == PrinterProtocol.RAW_9100,
                                onClick = {
                                    manualProtocol = PrinterProtocol.RAW_9100
                                    manualPort = "9100"
                                },
                                label = { Text("RAW (:9100)") }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val port = manualPort.toIntOrNull() ?: manualProtocol.defaultPort
                                    onTestConnection(manualHost, port, manualProtocol)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("test_printer_conn_btn")
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Kiểm tra")
                            }
                            Button(
                                onClick = {
                                    val port = manualPort.toIntOrNull() ?: manualProtocol.defaultPort
                                    onSaveManualPrinter(manualName, manualHost, port, manualProtocol)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_printer_btn")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Lưu máy in")
                            }
                        }
                    }
                }
            }

            // Saved Printers List
            item {
                Text("Máy in đã lưu (${savedPrinters.size})", style = MaterialTheme.typography.titleMedium)
            }

            if (savedPrinters.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Chưa có máy in LAN nào được lưu. Quét mạng LAN hoặc nhập IP máy in ở trên để in trực tiếp.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(savedPrinters, key = { it.id }) { printer ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Print,
                                contentDescription = null,
                                tint = if (printer.isDefault) OfficeEmerald else MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = printer.name + if (printer.isDefault) " (Mặc định)" else "",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "${printer.host}:${printer.port} • ${printer.protocol.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMono,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (selectedDoc != null) {
                                Button(
                                    onClick = {
                                        onDirectPrintToSaved(
                                            selectedDoc,
                                            printer,
                                            selectedDoc.type == DocType.EXCEL && fitExcelToOnePage
                                        )
                                    },
                                    modifier = Modifier.testTag("direct_print_${printer.id}")
                                ) {
                                    Text("In")
                                }
                            }
                            IconButton(onClick = { onSetDefaultPrinter(printer.id) }) {
                                Icon(
                                    Icons.Rounded.Star,
                                    contentDescription = "Đặt làm mặc định",
                                    tint = if (printer.isDefault) OfficeAmber else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeletePrinter(printer.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Xóa máy in")
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(72.dp)) }
        }
    }
}
