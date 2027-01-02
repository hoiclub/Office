package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.ui.theme.OfficeIcons as Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.DefaultAppHelper
import com.example.data.local.DefaultDocCategory
import com.example.data.local.DefaultHandlerStatus
import com.example.data.local.DocumentEntity
import com.example.data.local.PrinterEntity
import com.example.data.local.SecuritySettings
import com.example.domain.model.DiscoveredPrinter
import com.example.domain.model.PaperSizeOption
import com.example.domain.model.PrinterProtocol
import com.example.domain.model.ThemePreference
import com.example.domain.model.WifiDirectPeer
import com.example.ui.theme.OfficeBlue
import com.example.ui.theme.OfficeEmerald
import com.example.ui.theme.OfficeRed

private enum class SettingsSubTab(val label: String) {
    GENERAL("Bảo mật & Chung"),
    PRINTER("Máy in LAN")
}

@Composable
fun SettingsScreen(
    settings: SecuritySettings,
    onSetPin: (String) -> Unit,
    onDisablePin: () -> Unit,
    onLockNow: () -> Unit,
    onDefaultReadOnlyChange: (Boolean) -> Unit,
    onThemeChange: (ThemePreference) -> Unit,
    onPaperSizeChange: (PaperSizeOption) -> Unit,
    onClearCache: () -> Unit,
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
    onNotifyMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var activeTab by rememberSaveable { mutableStateOf(SettingsSubTab.GENERAL) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 840.dp)
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Cài đặt",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SettingsSubTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        val icon = if (tab == SettingsSubTab.GENERAL) {
                            Icons.Rounded.Shield
                        } else {
                            Icons.Rounded.LocalPrintshop
                        }
                        Surface(
                            onClick = { activeTab = tab },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.surface
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                            },
                            shadowElevation = if (selected) 1.dp else 0.dp,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .testTag(
                                    if (tab == SettingsSubTab.GENERAL) {
                                        "settings_subtab_general"
                                    } else {
                                        "settings_subtab_printer"
                                    }
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = tab.label,
                                    tint = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        when (activeTab) {
            SettingsSubTab.GENERAL -> {
                SecuritySettingsScreen(
                    settings = settings,
                    onSetPin = onSetPin,
                    onDisablePin = onDisablePin,
                    onLockNow = onLockNow,
                    onDefaultReadOnlyChange = onDefaultReadOnlyChange,
                    onThemeChange = onThemeChange,
                    onPaperSizeChange = onPaperSizeChange,
                    onClearCache = onClearCache,
                    onNotifyMessage = onNotifyMessage,
                    applyStatusBarsPadding = false,
                    modifier = Modifier.weight(1f)
                )
            }

            SettingsSubTab.PRINTER -> {
                PrintCenterScreen(
                    documents = documents,
                    savedPrinters = savedPrinters,
                    discoveredLanPrinters = discoveredLanPrinters,
                    wifiDirectPeers = wifiDirectPeers,
                    wifiDirectStatus = wifiDirectStatus,
                    isScanningLan = isScanningLan,
                    isPrinterBusy = isPrinterBusy,
                    printerStatusMessage = printerStatusMessage,
                    onStartLanScan = onStartLanScan,
                    onStopLanScan = onStopLanScan,
                    onStartWifiDirectScan = onStartWifiDirectScan,
                    onConnectWifiDirectPeer = onConnectWifiDirectPeer,
                    onTestConnection = onTestConnection,
                    onSaveManualPrinter = onSaveManualPrinter,
                    onSaveDiscoveredPrinter = onSaveDiscoveredPrinter,
                    onSetDefaultPrinter = onSetDefaultPrinter,
                    onDeletePrinter = onDeletePrinter,
                    onSystemPrint = onSystemPrint,
                    onDirectPrintToSaved = onDirectPrintToSaved,
                    onOpenPrintPreview = onOpenPrintPreview,
                    applyStatusBarsPadding = false,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun SecuritySettingsScreen(
    settings: SecuritySettings,
    onSetPin: (String) -> Unit,
    onDisablePin: () -> Unit,
    onLockNow: () -> Unit,
    onDefaultReadOnlyChange: (Boolean) -> Unit,
    onThemeChange: (ThemePreference) -> Unit,
    onPaperSizeChange: (PaperSizeOption) -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier,
    onNotifyMessage: (String) -> Unit = {},
    applyStatusBarsPadding: Boolean = true
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showPinDialog by remember { mutableStateOf(false) }
    var defaultStatuses by remember {
        mutableStateOf(DefaultAppHelper.inspectDefaultStatuses(context))
    }
    var competitorGuidePair by remember {
        mutableStateOf<Pair<DefaultDocCategory, DefaultHandlerStatus.OtherAppIsDefault>?>(null)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                defaultStatuses = DefaultAppHelper.inspectDefaultStatuses(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = OfficeEmerald.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = OfficeEmerald,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(
                                text = "Hoạt động ngoại tuyến & Bảo mật cục bộ",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Không sử dụng máy chủ đám mây, không tài khoản trực tuyến, không theo dõi. Toàn bộ tệp Word, Excel và PDF được xử lý, lưu trữ an toàn ngay trên thiết bị của bạn.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = OfficeEmerald
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "Ứng dụng mở tệp mặc định",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Tự động mở Word, Excel và PDF bằng Office khi nhấn tệp từ Zalo, Trình quản lý tệp, Gmail hoặc ứng dụng khác.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        DefaultDocCategory.entries.forEachIndexed { idx, category ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            val status = defaultStatuses[category] ?: DefaultHandlerStatus.ChooserReady
                            val accent = when (category) {
                                DefaultDocCategory.WORD -> OfficeBlue
                                DefaultDocCategory.EXCEL -> OfficeEmerald
                                DefaultDocCategory.PDF -> OfficeRed
                            }
                            val catIcon = when (category) {
                                DefaultDocCategory.WORD -> Icons.Rounded.Description
                                DefaultDocCategory.EXCEL -> Icons.Rounded.TableChart
                                DefaultDocCategory.PDF -> Icons.Rounded.PictureAsPdf
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(accent.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(catIcon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(category.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    val (statusText, statusColor) = when (status) {
                                        is DefaultHandlerStatus.OfficeIsDefault ->
                                            "Office đang là ứng dụng mặc định" to OfficeEmerald
                                        is DefaultHandlerStatus.ChooserReady ->
                                            "Sẵn sàng chọn Office (nhấn Luôn luôn)" to MaterialTheme.colorScheme.onSurfaceVariant
                                        is DefaultHandlerStatus.OtherAppIsDefault ->
                                            "Đang mặc định: ${status.appLabel}" to MaterialTheme.colorScheme.error
                                    }
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = statusColor
                                    )
                                }
                                when (status) {
                                    is DefaultHandlerStatus.OfficeIsDefault -> {
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = "Đã đặt mặc định",
                                            tint = OfficeEmerald,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    is DefaultHandlerStatus.ChooserReady -> {
                                        OutlinedButton(
                                            onClick = { DefaultAppHelper.launchSystemDefaultChooser(context, category) },
                                            modifier = Modifier.testTag("set_default_${category.name.lowercase()}")
                                        ) {
                                            Text("Đặt mặc định")
                                        }
                                    }
                                    is DefaultHandlerStatus.OtherAppIsDefault -> {
                                        OutlinedButton(
                                            onClick = { competitorGuidePair = category to status },
                                            modifier = Modifier.testTag("change_default_${category.name.lowercase()}")
                                        ) {
                                            Text("Đổi")
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { DefaultAppHelper.openAppDefaultSettings(context) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("open_default_app_settings_btn")
                        ) {
                            Text("Mở cài đặt mặc định của Office trên máy")
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Khóa ứng dụng bằng mã PIN", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (settings.pinLockEnabled) "Đang bật (mã hóa băm SHA-256 cục bộ)" else "Chưa bật khóa PIN",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.pinLockEnabled,
                                onCheckedChange = { checked ->
                                    if (checked) showPinDialog = true else onDisablePin()
                                },
                                modifier = Modifier.testTag("pin_lock_switch")
                            )
                        }

                        if (settings.pinLockEnabled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { showPinDialog = true }) {
                                    Text("Đổi mã PIN")
                                }
                                Button(onClick = onLockNow) {
                                    Text("Khóa ngay")
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, tint = OfficeEmerald)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Mở tệp nhập vào ở chế độ Chỉ đọc", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Ngăn chỉnh sửa nhầm các tài liệu quan trọng khi mới nhập từ máy",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.defaultReadOnlyImport,
                                onCheckedChange = onDefaultReadOnlyChange,
                                modifier = Modifier.testTag("default_readonly_switch")
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Giao diện & Khổ giấy in mặc định", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemePreference.entries.forEach { theme ->
                                FilterChip(
                                    selected = settings.themePreference == theme,
                                    onClick = { onThemeChange(theme) },
                                    label = { Text(theme.label) }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PaperSizeOption.entries.forEach { paper ->
                                FilterChip(
                                    selected = settings.defaultPaperSize == paper,
                                    onClick = { onPaperSizeChange(paper) },
                                    label = { Text(paper.label) }
                                )
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Dọn dẹp bộ nhớ đệm", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Xóa tệp xuất tạm và ảnh nháp quét camera để tiết kiệm bộ nhớ",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = onClearCache,
                            modifier = Modifier.testTag("clear_cache_button")
                        ) {
                            Text("Dọn dẹp")
                        }
                    }
                }
            }

            item {
                val contactEmail = "hoiclub@gmail.com"
                val copyEmail: () -> Unit = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Email liên hệ", contactEmail))
                    onNotifyMessage("Đã sao chép email: $contactEmail")
                }
                val openEmail: () -> Unit = {
                    val intent = Intent(Intent.ACTION_SENDTO).apply {
                        data = Uri.parse("mailto:$contactEmail")
                        putExtra(Intent.EXTRA_SUBJECT, "Liên hệ ứng dụng Office")
                    }
                    runCatching { context.startActivity(intent) }.onFailure { copyEmail() }
                }

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("about_hoiclub_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = "Giới thiệu ứng dụng",
                                tint = OfficeBlue
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Giới thiệu ứng dụng",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Text(
                            text = "Ứng dụng văn phòng Office hỗ trợ đọc, chỉnh sửa Word/Excel, quét PDF và in mạng LAN hoàn toàn chủ động.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Phiên bản",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${com.example.BuildConfig.VERSION_NAME} (bản ${com.example.BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("app_version_text")
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Tạo bởi",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Hoiclub",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = openEmail)
                                .padding(vertical = 4.dp)
                                .testTag("contact_email_button"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Email,
                                contentDescription = "Thông tin liên hệ",
                                tint = OfficeBlue,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "Thông tin liên hệ",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = contactEmail,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = copyEmail,
                                modifier = Modifier.testTag("copy_contact_email_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Sao chép email liên hệ"
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    if (showPinDialog) {
        var newPin by remember { mutableStateOf("") }
        var pinError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Thiết lập mã PIN 4 số") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { input ->
                            newPin = input.filter { it.isDigit() }.take(4)
                            pinError = null
                        },
                        label = { Text("Nhập 4 chữ số") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("setup_pin_input")
                    )
                    if (pinError != null) {
                        Text(pinError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPin.length == 4) {
                            onSetPin(newPin)
                            showPinDialog = false
                        } else {
                            pinError = "Vui lòng nhập đủ 4 chữ số"
                        }
                    },
                    modifier = Modifier.testTag("confirm_setup_pin_btn")
                ) {
                    Text("Lưu PIN")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("Hủy") }
            }
        )
    }

    competitorGuidePair?.let { (category, competitor) ->
        AlertDialog(
            onDismissRequest = { competitorGuidePair = null },
            title = { Text("Đổi ứng dụng mặc định (${category.shortLabel})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${competitor.appLabel} đang được đặt làm ứng dụng mặc định để mở tệp ${category.shortLabel}.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Bước 1: Nhấn \"Xóa mặc định cũ\" -> chọn \"Mở theo mặc định\" -> \"Xóa giá trị mặc định\".\nBước 2: Quay lại đây nhấn \"Chọn Office\" và chọn \"Luôn luôn\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        competitorGuidePair = null
                        DefaultAppHelper.openAppDefaultSettings(context, competitor.packageName)
                    }
                ) {
                    Text("Xóa mặc định cũ")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            competitorGuidePair = null
                            DefaultAppHelper.launchSystemDefaultChooser(context, category)
                        }
                    ) {
                        Text("Thử chọn Office")
                    }
                    TextButton(onClick = { competitorGuidePair = null }) {
                        Text("Đóng")
                    }
                }
            }
        )
    }
}
