package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import com.example.ui.theme.OfficeIcons as Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ai.configureAppCheck
import com.example.data.local.DocumentEntity
import com.example.domain.model.DocType
import com.example.domain.model.ThemePreference
import com.example.ui.components.CreateDocumentDialog
import com.example.ui.components.ExportDocumentDialog
import com.example.ui.components.PrintPreviewDialog
import com.example.ui.components.RenameDocumentDialog
import com.example.ui.screens.DocumentScannerScreen
import com.example.ui.screens.ExcelEditorScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PdfViewerScreen
import com.example.ui.screens.PinLockScreen
import com.example.ui.screens.PrintCenterScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WordEditorScreen
import com.example.ui.theme.OfficeTheme
import com.example.ui.viewmodel.OfficeViewModel

object OfficeRoutes {
    const val HOME = "home"
    const val FILES = "files"
    const val PRINT = "print"
    const val SECURITY = "security"
    const val SCANNER = "scanner"
    const val WORD_EDITOR = "word/{docId}?edit={edit}"
    const val EXCEL_EDITOR = "excel/{docId}?edit={edit}"
    const val PDF_VIEWER = "pdf/{docId}"

    fun word(docId: String, edit: Boolean = false) = "word/$docId?edit=$edit"
    fun excel(docId: String, edit: Boolean = false) = "excel/$docId?edit=$edit"
    fun pdf(docId: String) = "pdf/$docId"
}

private enum class MainTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    HOME(OfficeRoutes.HOME, "Trang chủ", Icons.Rounded.Home),
    FILES(OfficeRoutes.FILES, "Tài liệu", Icons.Rounded.Folder),
    SETTINGS(OfficeRoutes.SECURITY, "Cài đặt", Icons.Rounded.Settings)
}

data class ExternalOpenRequest(
    val uri: Uri,
    val mimeType: String?,
    val requestId: Long
)

class MainActivity : ComponentActivity() {
    private val pendingExternalOpen = mutableStateOf<ExternalOpenRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            extractExternalRequest(intent)?.let { pendingExternalOpen.value = it }
        }

        setContent {
            val viewModel: OfficeViewModel = viewModel()
            val securitySettings by viewModel.securitySettings.collectAsStateWithLifecycle()
            val isUnlocked by viewModel.isUnlocked.collectAsStateWithLifecycle()
            val pinError by viewModel.pinError.collectAsStateWithLifecycle()

            val darkTheme = when (securitySettings.themePreference) {
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }

            LaunchedEffect(darkTheme) {
                this@MainActivity.enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    },
                    navigationBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    }
                )
            }

            OfficeTheme(darkTheme = darkTheme) {
                if (securitySettings.pinLockEnabled && !isUnlocked) {
                    PinLockScreen(
                        errorText = pinError,
                        onPinEntered = { viewModel.verifyPin(it) }
                    )
                } else {
                    OfficeAppShell(
                        viewModel = viewModel,
                        externalOpenRequest = pendingExternalOpen.value,
                        onExternalOpenConsumed = { pendingExternalOpen.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractExternalRequest(intent)?.let { pendingExternalOpen.value = it }
    }

    private fun extractExternalRequest(intent: Intent?): ExternalOpenRequest? {
        if (intent == null) return null
        val action = intent.action
        if (action != Intent.ACTION_VIEW && action != Intent.ACTION_EDIT) return null
        val dataUri = intent.data ?: return null
        return ExternalOpenRequest(
            uri = dataUri,
            mimeType = intent.type,
            requestId = System.nanoTime()
        )
    }
}

@Composable
private fun OfficeAppShell(
    viewModel: OfficeViewModel,
    externalOpenRequest: ExternalOpenRequest?,
    onExternalOpenConsumed: () -> Unit
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: OfficeRoutes.HOME

    val allDocuments by viewModel.allDocuments.collectAsStateWithLifecycle()
    val filteredDocuments by viewModel.filteredDocuments.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val savedPrinters by viewModel.savedPrinters.collectAsStateWithLifecycle()
    val discoveredLanPrinters by viewModel.discoveredLanPrinters.collectAsStateWithLifecycle()
    val wifiDirectPeers by viewModel.wifiDirectPeers.collectAsStateWithLifecycle()
    val wifiDirectStatus by viewModel.wifiDirectStatus.collectAsStateWithLifecycle()
    val isScanningLan by viewModel.isScanningLan.collectAsStateWithLifecycle()
    val isPrinterBusy by viewModel.isPrinterBusy.collectAsStateWithLifecycle()
    val printerStatusMessage by viewModel.printerTestStatus.collectAsStateWithLifecycle()
    val securitySettings by viewModel.securitySettings.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    var createDocType by remember { mutableStateOf<DocType?>(null) }
    var showFabTypeChooser by remember { mutableStateOf(false) }
    var renameDocTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    var exportDocTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    var printDocTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    var pendingSafExportPair by remember { mutableStateOf<Pair<DocumentEntity, com.example.domain.model.ExportFormat>?>(null) }
    var exportFitToOnePage by remember { mutableStateOf(false) }
    var pendingCreateRequest by remember { mutableStateOf<Triple<DocType, String, String>?>(null) }

    fun navigateToEditor(
        entity: DocumentEntity,
        replaceExistingEditor: Boolean = false,
        startInEditMode: Boolean = false
    ) {
        val route = when (entity.type) {
            DocType.WORD -> OfficeRoutes.word(entity.id, edit = startInEditMode)
            DocType.EXCEL -> OfficeRoutes.excel(entity.id, edit = startInEditMode)
            DocType.PDF -> OfficeRoutes.pdf(entity.id)
        }
        if (replaceExistingEditor) {
            navController.navigate(route) {
                popUpTo(OfficeRoutes.HOME) { inclusive = false }
            }
        } else {
            navController.navigate(route)
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importFileFromUri(uri) { entity ->
                navigateToEditor(entity)
            }
        }
    }

    val createWordLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        )
    ) { uri ->
        val req = pendingCreateRequest
        pendingCreateRequest = null
        if (uri != null && req != null && req.first == DocType.WORD) {
            viewModel.createWordDocument(
                title = req.second,
                templateId = req.third,
                destinationUri = uri
            ) { entity ->
                navigateToEditor(entity, startInEditMode = true)
            }
        } else if (req != null) {
            viewModel.emitMessage("Đã hủy chọn vị trí lưu tài liệu")
        }
    }

    val createExcelLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        )
    ) { uri ->
        val req = pendingCreateRequest
        pendingCreateRequest = null
        if (uri != null && req != null && req.first == DocType.EXCEL) {
            viewModel.createExcelDocument(
                title = req.second,
                templateId = req.third,
                destinationUri = uri
            ) { entity ->
                navigateToEditor(entity, startInEditMode = true)
            }
        } else if (req != null) {
            viewModel.emitMessage("Đã hủy chọn vị trí lưu bảng tính")
        }
    }

    val exportCreateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val pair = pendingSafExportPair
        if (uri != null && pair != null) {
            val (doc, format) = pair
            when (doc.type) {
                DocType.WORD -> viewModel.exportWordDocumentToUri(doc, format, uri)
                DocType.EXCEL -> viewModel.exportExcelDocumentToUri(doc, format, uri, exportFitToOnePage)
                DocType.PDF -> viewModel.exportPdfDocumentToUri(doc, uri)
            }
        }
        pendingSafExportPair = null
    }

    LaunchedEffect(externalOpenRequest?.requestId) {
        val req = externalOpenRequest ?: return@LaunchedEffect
        onExternalOpenConsumed()
        val isOwnProbe = req.uri.authority == "${context.packageName}.fileprovider" &&
            (req.uri.lastPathSegment ?: "").startsWith("mac_dinh_")
        if (isOwnProbe) {
            viewModel.emitMessage("Đã đặt Office làm ứng dụng mở tệp mặc định")
            return@LaunchedEffect
        }
        viewModel.importFileFromUri(req.uri, req.mimeType) { entity ->
            navigateToEditor(entity, replaceExistingEditor = true)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val showMainChrome = currentRoute in setOf(
        OfficeRoutes.HOME,
        OfficeRoutes.FILES,
        OfficeRoutes.SECURITY
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showMainChrome && !useRail) {
                    NavigationBar {
                        MainTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(OfficeRoutes.HOME) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (showMainChrome && (currentRoute == OfficeRoutes.HOME || currentRoute == OfficeRoutes.FILES)) {
                    FloatingActionButton(
                        onClick = { showFabTypeChooser = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("fab_new_document")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Tạo tài liệu mới"
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showMainChrome && useRail) {
                    NavigationRail(modifier = Modifier.statusBarsPadding()) {
                        MainTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(OfficeRoutes.HOME) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = OfficeRoutes.HOME,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(OfficeRoutes.HOME) {
                        HomeScreen(
                            documents = filteredDocuments,
                            searchQuery = searchQuery,
                            selectedFilter = selectedFilter,
                            isHomeMode = true,
                            onSearchChange = viewModel::updateSearchQuery,
                            onFilterChange = viewModel::updateFilter,
                            onNewWord = { createDocType = DocType.WORD },
                            onNewExcel = { createDocType = DocType.EXCEL },
                            onOpenScanner = {
                                navController.navigate(OfficeRoutes.SCANNER) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenDeviceFile = {
                                openDocumentLauncher.launch(
                                    arrayOf(
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "application/pdf",
                                        "text/csv",
                                        "text/plain",
                                        "*/*"
                                    )
                                )
                            },
                            onOpenDocument = ::navigateToEditor,
                            onPrintDocument = { printDocTarget = it },
                            onExportDocument = { exportDocTarget = it },
                            onRenameDocument = { renameDocTarget = it },
                            onTogglePin = viewModel::togglePin,
                            onToggleReadOnly = viewModel::toggleReadOnly,
                            onDeleteDocument = viewModel::deleteDocument
                        )
                    }

                    composable(OfficeRoutes.FILES) {
                        HomeScreen(
                            documents = filteredDocuments,
                            searchQuery = searchQuery,
                            selectedFilter = selectedFilter,
                            isHomeMode = false,
                            onSearchChange = viewModel::updateSearchQuery,
                            onFilterChange = viewModel::updateFilter,
                            onNewWord = { createDocType = DocType.WORD },
                            onNewExcel = { createDocType = DocType.EXCEL },
                            onOpenScanner = {
                                navController.navigate(OfficeRoutes.SCANNER) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenDeviceFile = {
                                openDocumentLauncher.launch(arrayOf("*/*"))
                            },
                            onOpenDocument = ::navigateToEditor,
                            onPrintDocument = { printDocTarget = it },
                            onExportDocument = { exportDocTarget = it },
                            onRenameDocument = { renameDocTarget = it },
                            onTogglePin = viewModel::togglePin,
                            onToggleReadOnly = viewModel::toggleReadOnly,
                            onDeleteDocument = viewModel::deleteDocument
                        )
                    }

                    composable(OfficeRoutes.PRINT) {
                        PrintCenterScreen(
                            documents = allDocuments,
                            savedPrinters = savedPrinters,
                            discoveredLanPrinters = discoveredLanPrinters,
                            wifiDirectPeers = wifiDirectPeers,
                            wifiDirectStatus = wifiDirectStatus,
                            isScanningLan = isScanningLan,
                            isPrinterBusy = isPrinterBusy,
                            printerStatusMessage = printerStatusMessage,
                            onStartLanScan = viewModel::startLanScan,
                            onStopLanScan = viewModel::stopLanScan,
                            onStartWifiDirectScan = viewModel::startWifiDirectScan,
                            onConnectWifiDirectPeer = viewModel::connectWifiDirectPeer,
                            onTestConnection = viewModel::testPrinterConnection,
                            onSaveManualPrinter = viewModel::addOrSavePrinter,
                            onSaveDiscoveredPrinter = viewModel::saveDiscoveredPrinter,
                            onSetDefaultPrinter = viewModel::setDefaultPrinter,
                            onDeletePrinter = viewModel::deletePrinter,
                            onSystemPrint = { doc, fitOnePage ->
                                viewModel.printDocumentWithSystem(context, doc, fitToOnePage = fitOnePage)
                            },
                            onDirectPrintToSaved = { doc, printer, fitOnePage ->
                                viewModel.printDocumentToPrinter(doc, printer, fitToOnePage = fitOnePage)
                            },
                            onOpenPrintPreview = { doc -> printDocTarget = doc },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable(OfficeRoutes.SECURITY) {
                        SettingsScreen(
                            settings = securitySettings,
                            onSetPin = viewModel::setPin,
                            onDisablePin = viewModel::disablePin,
                            onLockNow = viewModel::lockNow,
                            onDefaultReadOnlyChange = viewModel::setDefaultReadOnlyImport,
                            onThemeChange = viewModel::setThemePreference,
                            onPaperSizeChange = viewModel::setDefaultPaperSize,
                            onClearCache = viewModel::clearExportCache,
                            documents = allDocuments,
                            savedPrinters = savedPrinters,
                            discoveredLanPrinters = discoveredLanPrinters,
                            wifiDirectPeers = wifiDirectPeers,
                            wifiDirectStatus = wifiDirectStatus,
                            isScanningLan = isScanningLan,
                            isPrinterBusy = isPrinterBusy,
                            printerStatusMessage = printerStatusMessage,
                            onStartLanScan = viewModel::startLanScan,
                            onStopLanScan = viewModel::stopLanScan,
                            onStartWifiDirectScan = viewModel::startWifiDirectScan,
                            onConnectWifiDirectPeer = viewModel::connectWifiDirectPeer,
                            onTestConnection = viewModel::testPrinterConnection,
                            onSaveManualPrinter = viewModel::addOrSavePrinter,
                            onSaveDiscoveredPrinter = viewModel::saveDiscoveredPrinter,
                            onSetDefaultPrinter = viewModel::setDefaultPrinter,
                            onDeletePrinter = viewModel::deletePrinter,
                            onSystemPrint = { doc, fitOnePage ->
                                viewModel.printDocumentWithSystem(context, doc, fitToOnePage = fitOnePage)
                            },
                            onDirectPrintToSaved = { doc, printer, fitOnePage ->
                                viewModel.printDocumentToPrinter(doc, printer, fitToOnePage = fitOnePage)
                            },
                            onOpenPrintPreview = { doc -> printDocTarget = doc },
                            onNotifyMessage = viewModel::emitMessage
                        )
                    }

                    composable(
                        route = OfficeRoutes.WORD_EDITOR,
                        arguments = listOf(
                            navArgument("docId") { type = NavType.StringType },
                            navArgument("edit") {
                                type = NavType.BoolType
                                defaultValue = false
                            }
                        )
                    ) { entry ->
                        val docId = entry.arguments?.getString("docId").orEmpty()
                        val openInEdit = entry.arguments?.getBoolean("edit") ?: false
                        WordEditorScreen(
                            docId = docId,
                            savedPrinters = savedPrinters,
                            defaultPaperSize = securitySettings.defaultPaperSize,
                            onBack = { navController.popBackStack() },
                            onOpenPrintCenter = { navController.navigate(OfficeRoutes.PRINT) },
                            startInEditMode = if (openInEdit) true else null
                        )
                    }

                    composable(
                        route = OfficeRoutes.EXCEL_EDITOR,
                        arguments = listOf(
                            navArgument("docId") { type = NavType.StringType },
                            navArgument("edit") {
                                type = NavType.BoolType
                                defaultValue = false
                            }
                        )
                    ) { entry ->
                        val docId = entry.arguments?.getString("docId").orEmpty()
                        val openInEdit = entry.arguments?.getBoolean("edit") ?: false
                        ExcelEditorScreen(
                            docId = docId,
                            savedPrinters = savedPrinters,
                            defaultPaperSize = securitySettings.defaultPaperSize,
                            onBack = { navController.popBackStack() },
                            onOpenPrintCenter = { navController.navigate(OfficeRoutes.PRINT) },
                            startInEditMode = if (openInEdit) true else null
                        )
                    }

                    composable(OfficeRoutes.SCANNER) {
                        DocumentScannerScreen(
                            defaultPaperSize = securitySettings.defaultPaperSize,
                            onBack = { navController.popBackStack() },
                            onPdfSaved = { title, pdfBytes, pageCount, destinationUri ->
                                viewModel.saveScannedPdf(title, pdfBytes, pageCount, destinationUri) { entity ->
                                    navController.navigate(OfficeRoutes.pdf(entity.id)) {
                                        popUpTo(OfficeRoutes.SCANNER) { inclusive = true }
                                    }
                                }
                            }
                        )
                    }

                    composable(
                        route = OfficeRoutes.PDF_VIEWER,
                        arguments = listOf(navArgument("docId") { type = NavType.StringType })
                    ) { entry ->
                        val docId = entry.arguments?.getString("docId").orEmpty()
                        PdfViewerScreen(
                            docId = docId,
                            savedPrinters = savedPrinters,
                            defaultPaperSize = securitySettings.defaultPaperSize,
                            onBack = { navController.popBackStack() },
                            onOpenPrintCenter = { navController.navigate(OfficeRoutes.PRINT) }
                        )
                    }
                }
            }
        }
    }

    if (showFabTypeChooser) {
        AlertDialog(
            onDismissRequest = { showFabTypeChooser = false },
            title = { Text("Tạo tài liệu mới") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            showFabTypeChooser = false
                            createDocType = DocType.WORD
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = com.example.ui.theme.OfficeBlue),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Description, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Tài liệu Word (.docx)")
                    }
                    Button(
                        onClick = {
                            showFabTypeChooser = false
                            createDocType = DocType.EXCEL
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = com.example.ui.theme.OfficeEmerald),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.TableChart, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Bảng tính Excel (.xlsx)")
                    }
                    Button(
                        onClick = {
                            showFabTypeChooser = false
                            navController.navigate(OfficeRoutes.SCANNER) {
                                launchSingleTop = true
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = com.example.ui.theme.OfficeRed),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.DocumentScanner, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Quét tài liệu PDF (Camera)")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showFabTypeChooser = false }) { Text("Đóng") }
            }
        )
    }

    createDocType?.let { type ->
        CreateDocumentDialog(
            docType = type,
            onDismiss = { createDocType = null },
            onCreate = { title, templateId ->
                createDocType = null
                val safeName = title.trim()
                    .replace(Regex("[^a-zA-Z0-9\\p{L}_\\- ]"), "_")
                    .replace(Regex("\\s+"), "_")
                    .ifEmpty { if (type == DocType.WORD) "Tai_lieu_Word" else "Bang_tinh" }
                pendingCreateRequest = Triple(type, title, templateId)
                if (type == DocType.WORD) {
                    createWordLocationLauncher.launch("$safeName.docx")
                } else {
                    createExcelLocationLauncher.launch("$safeName.xlsx")
                }
            }
        )
    }

    renameDocTarget?.let { target ->
        RenameDocumentDialog(
            currentTitle = target.title,
            onDismiss = { renameDocTarget = null },
            onConfirm = { newTitle ->
                renameDocTarget = null
                viewModel.renameDocument(target, newTitle)
            }
        )
    }

    exportDocTarget?.let { target ->
        ExportDocumentDialog(
            docType = target.type,
            fitToOnePage = exportFitToOnePage,
            onFitToOnePageChange = { exportFitToOnePage = it },
            onDismiss = { exportDocTarget = null },
            onExportSaveToDevice = { format ->
                exportDocTarget = null
                pendingSafExportPair = target to format
                exportCreateLauncher.launch("${target.title}.${format.extension}")
            },
            onShareOffline = { format ->
                exportDocTarget = null
                viewModel.shareDocumentOffline(context, target, format)
            }
        )
    }

    printDocTarget?.let { target ->
        var sheetNames by remember(target.id) { mutableStateOf<List<String>>(emptyList()) }
        LaunchedEffect(target.id) {
            if (target.type == DocType.EXCEL) {
                sheetNames = viewModel.loadExcelSheetNames(target)
            }
        }
        PrintPreviewDialog(
            docTitle = target.title,
            docType = target.type,
            defaultLandscape = target.type == DocType.EXCEL,
            defaultPaperSize = securitySettings.defaultPaperSize,
            savedPrinters = savedPrinters,
            excelSheetNames = sheetNames,
            previewPdfProvider = { opts -> viewModel.buildPrintPreviewPdf(context, target, opts) },
            onDismiss = { printDocTarget = null },
            onPrintSystem = { opts -> viewModel.printDocumentWithSystem(context, target, opts) },
            onPrintLanPrinter = { printer, opts ->
                viewModel.printDocumentToPrinter(target, printer, opts.copies, opts)
            },
            onOpenPrintCenter = {
                printDocTarget = null
                navController.navigate(OfficeRoutes.PRINT)
            }
        )
    }
}
