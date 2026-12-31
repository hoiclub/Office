package com.example.printing

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import com.example.domain.model.DiscoveredPrinter
import com.example.domain.model.PrinterProtocol
import com.example.domain.model.WifiDirectPeer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

class LanPrinterManager(private val context: Context) {

    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager

    private val wifiP2pManager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager

    private var wifiP2pChannel: WifiP2pManager.Channel? = null
    private var p2pReceiverRegistered = false

    private val _discoveredLanPrinters = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val discoveredLanPrinters: StateFlow<List<DiscoveredPrinter>> = _discoveredLanPrinters.asStateFlow()

    private val _wifiDirectPeers = MutableStateFlow<List<WifiDirectPeer>>(emptyList())
    val wifiDirectPeers: StateFlow<List<WifiDirectPeer>> = _wifiDirectPeers.asStateFlow()

    private val _wifiDirectStatus = MutableStateFlow<String>("Sẵn sàng quét Wi-Fi Direct")
    val wifiDirectStatus: StateFlow<String> = _wifiDirectStatus.asStateFlow()

    private val _isScanningLan = MutableStateFlow(false)
    val isScanningLan: StateFlow<Boolean> = _isScanningLan.asStateFlow()

    private val nsdLock = Any()
    private val activeNsdListeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val pendingResolveQueue = ArrayDeque<Pair<NsdServiceInfo, String>>()
    private var isResolvingNsd = false

    private val p2pReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    if (state != WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                        _wifiDirectStatus.value = "Wi-Fi đang tắt — hãy bật Wi-Fi để dùng Wi-Fi Direct"
                    }
                }
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    val channel = wifiP2pChannel ?: return
                    runCatching {
                        wifiP2pManager?.requestPeers(channel) { peerList ->
                            val mapped = peerList.deviceList.map { device ->
                                WifiDirectPeer(
                                    deviceName = device.deviceName.ifBlank { device.deviceAddress },
                                    deviceAddress = device.deviceAddress,
                                    status = device.status,
                                    isPrinterHint = device.primaryDeviceType?.startsWith("3-") == true ||
                                        device.deviceName.contains("print", ignoreCase = true) ||
                                        device.deviceName.contains("hp", ignoreCase = true) ||
                                        device.deviceName.contains("canon", ignoreCase = true) ||
                                        device.deviceName.contains("epson", ignoreCase = true) ||
                                        device.deviceName.contains("brother", ignoreCase = true)
                                )
                            }
                            _wifiDirectPeers.value = mapped
                            _wifiDirectStatus.value = if (mapped.isEmpty()) {
                                "Không tìm thấy thiết bị Wi-Fi Direct gần đây"
                            } else {
                                "Tìm thấy ${mapped.size} thiết bị Wi-Fi Direct"
                            }
                        }
                    }
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    val channel = wifiP2pChannel ?: return
                    runCatching {
                        wifiP2pManager?.requestConnectionInfo(channel) { info ->
                            if (info.groupFormed) {
                                val groupOwnerHost = info.groupOwnerAddress?.hostAddress
                                if (!groupOwnerHost.isNullOrBlank()) {
                                    _wifiDirectStatus.value = "Đã kết nối Wi-Fi Direct ($groupOwnerHost)"
                                    val p2pPrinter = DiscoveredPrinter(
                                        id = "p2p_$groupOwnerHost",
                                        name = "Máy in Wi-Fi Direct ($groupOwnerHost)",
                                        host = groupOwnerHost,
                                        port = 9100,
                                        protocol = PrinterProtocol.WIFI_DIRECT,
                                        serviceType = "Wi-Fi Direct"
                                    )
                                    _discoveredLanPrinters.update { list ->
                                        listOf(p2pPrinter) + list.filterNot { it.id == p2pPrinter.id }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun isLocalWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun enqueueNsdResolve(mgr: NsdManager, serviceInfo: NsdServiceInfo, serviceType: String) {
        val nextItem: Pair<NsdServiceInfo, String>? = synchronized(nsdLock) {
            pendingResolveQueue.addLast(serviceInfo to serviceType)
            if (isResolvingNsd) null else {
                isResolvingNsd = true
                pendingResolveQueue.removeFirstOrNull()
            }
        }
        if (nextItem != null) {
            resolveSingleNsdService(mgr, nextItem.first, nextItem.second)
        }
    }

    private fun resolveSingleNsdService(mgr: NsdManager, serviceInfo: NsdServiceInfo, serviceType: String) {
        val started = runCatching {
            @Suppress("DEPRECATION")
            mgr.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    scheduleNextNsdResolve(mgr)
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    val host = resolved.host?.hostAddress
                    if (!host.isNullOrBlank()) {
                        val port = resolved.port.takeIf { it > 0 } ?: 631
                        val protocol = when {
                            serviceType.contains("ipp") -> PrinterProtocol.IPP
                            port == 9100 || serviceType.contains("pdl") -> PrinterProtocol.RAW_9100
                            else -> PrinterProtocol.IPP
                        }
                        val item = DiscoveredPrinter(
                            id = "${host}_$port",
                            name = resolved.serviceName.ifBlank { "Máy in LAN ($host)" },
                            host = host,
                            port = port,
                            protocol = protocol,
                            serviceType = serviceType.trimEnd('.')
                        )
                        _discoveredLanPrinters.update { list ->
                            list.filterNot { it.id == item.id } + item
                        }
                    }
                    scheduleNextNsdResolve(mgr)
                }
            })
        }.isSuccess
        if (!started) {
            scheduleNextNsdResolve(mgr)
        }
    }

    private fun scheduleNextNsdResolve(mgr: NsdManager) {
        val nextItem: Pair<NsdServiceInfo, String>? = synchronized(nsdLock) {
            val next = pendingResolveQueue.removeFirstOrNull()
            if (next == null) isResolvingNsd = false
            next
        }
        if (nextItem != null) {
            resolveSingleNsdService(mgr, nextItem.first, nextItem.second)
        }
    }

    fun startLanDiscovery() {
        val mgr = nsdManager ?: return
        stopLanDiscovery()
        _isScanningLan.value = true

        val serviceTypes = listOf(
            "_ipp._tcp.",
            "_ipps._tcp.",
            "_pdl-datastream._tcp.",
            "_printer._tcp."
        )

        var startedAny = false
        serviceTypes.forEach { serviceType ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    enqueueNsdResolve(mgr, serviceInfo, serviceType)
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {
                    synchronized(nsdLock) {
                        activeNsdListeners.remove(this)
                        if (activeNsdListeners.isEmpty()) {
                            _isScanningLan.value = false
                        }
                    }
                }
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    runCatching { mgr.stopServiceDiscovery(this) }
                    synchronized(nsdLock) {
                        activeNsdListeners.remove(this)
                        if (activeNsdListeners.isEmpty()) {
                            _isScanningLan.value = false
                        }
                    }
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }

            runCatching {
                mgr.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                synchronized(nsdLock) { activeNsdListeners.add(listener) }
                startedAny = true
            }
        }
        if (!startedAny) {
            _isScanningLan.value = false
        }
    }

    fun stopLanDiscovery() {
        val mgr = nsdManager ?: return
        val listenersCopy = synchronized(nsdLock) {
            pendingResolveQueue.clear()
            isResolvingNsd = false
            val copy = activeNsdListeners.toList()
            activeNsdListeners.clear()
            copy
        }
        listenersCopy.forEach { listener ->
            runCatching { mgr.stopServiceDiscovery(listener) }
        }
        _isScanningLan.value = false
    }

    @SuppressLint("MissingPermission")
    fun startWifiDirectDiscovery() {
        val mgr = wifiP2pManager
        if (mgr == null) {
            _wifiDirectStatus.value = "Thiết bị không hỗ trợ phần cứng Wi-Fi Direct"
            return
        }
        if (wifiP2pChannel == null) {
            wifiP2pChannel = mgr.initialize(context, Looper.getMainLooper(), null)
        }
        registerP2pReceiverIfNeeded()
        val channel = wifiP2pChannel ?: return
        _wifiDirectStatus.value = "Đang quét máy in Wi-Fi Direct..."
        mgr.discoverPeers(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _wifiDirectStatus.value = "Đang tìm thiết bị Wi-Fi Direct xung quanh..."
            }
            override fun onFailure(reason: Int) {
                _wifiDirectStatus.value = when (reason) {
                    WifiP2pManager.P2P_UNSUPPORTED -> "Thiết bị không hỗ trợ Wi-Fi Direct"
                    WifiP2pManager.BUSY -> "Wi-Fi Direct đang bận, hãy thử lại"
                    else -> "Hãy bật Wi-Fi để quét Wi-Fi Direct (mã $reason)"
                }
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun connectWifiDirectPeer(peer: WifiDirectPeer) {
        val mgr = wifiP2pManager ?: return
        val channel = wifiP2pChannel ?: return
        val config = WifiP2pConfig().apply {
            deviceAddress = peer.deviceAddress
        }
        _wifiDirectStatus.value = "Đang kết nối tới ${peer.deviceName}..."
        mgr.connect(channel, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _wifiDirectStatus.value = "Đã gửi yêu cầu kết nối tới ${peer.deviceName}"
            }
            override fun onFailure(reason: Int) {
                _wifiDirectStatus.value = "Không thể kết nối Wi-Fi Direct (mã $reason)"
            }
        })
    }

    suspend fun testConnection(host: String, port: Int, protocol: PrinterProtocol): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            when (protocol) {
                PrinterProtocol.IPP -> {
                    val res = IppClient.testPrinterConnection(host, port)
                    res.success to res.message
                }
                PrinterProtocol.RAW_9100, PrinterProtocol.WIFI_DIRECT -> {
                    runCatching {
                        Socket().use { socket ->
                            socket.connect(InetSocketAddress(host, port), 3500)
                        }
                        true to "Kết nối TCP cổng $port thành công ($host)"
                    }.getOrElse { e ->
                        false to "Không thể kết nối $host:$port (${e.localizedMessage ?: "Timeout"})"
                    }
                }
                PrinterProtocol.SYSTEM_PRINT -> true to "Dịch vụ in hệ thống sẵn sàng"
            }
        }

    suspend fun sendDirectPrintJob(
        host: String,
        port: Int,
        protocol: PrinterProtocol,
        jobName: String,
        copies: Int,
        pdfBytes: ByteArray
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        when (protocol) {
            PrinterProtocol.IPP -> {
                val res = IppClient.printPdfJob(host, port, jobName, copies, pdfBytes)
                res.success to if (res.success) {
                    "Đã gửi lệnh in \"$jobName\" ($copies bản) tới $host:$port"
                } else {
                    res.message
                }
            }
            PrinterProtocol.RAW_9100, PrinterProtocol.WIFI_DIRECT -> {
                runCatching {
                    repeat(copies.coerceIn(1, 20)) {
                        Socket().use { socket ->
                            socket.connect(InetSocketAddress(host, port), 4500)
                            socket.soTimeout = 8000
                            socket.getOutputStream().use { out ->
                                out.write(pdfBytes)
                                out.flush()
                            }
                        }
                    }
                    true to "Đã truyền dữ liệu in trực tiếp ($copies bản) tới $host:$port"
                }.getOrElse { e ->
                    false to "Lỗi truyền in tới $host:$port: ${e.localizedMessage ?: "Mất kết nối"}"
                }
            }
            PrinterProtocol.SYSTEM_PRINT -> false to "Hãy dùng nút In hệ thống"
        }
    }

    private fun registerP2pReceiverIfNeeded() {
        if (p2pReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(p2pReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(p2pReceiver, filter)
        }
        p2pReceiverRegistered = true
    }

    fun release() {
        stopLanDiscovery()
        if (p2pReceiverRegistered) {
            runCatching { context.unregisterReceiver(p2pReceiver) }
            p2pReceiverRegistered = false
        }
    }

    companion object {
        fun p2pStatusLabel(status: Int): String = when (status) {
            WifiP2pDevice.CONNECTED -> "Đã kết nối"
            WifiP2pDevice.INVITED -> "Đang mời"
            WifiP2pDevice.FAILED -> "Thất bại"
            WifiP2pDevice.AVAILABLE -> "Sẵn sàng"
            WifiP2pDevice.UNAVAILABLE -> "Không khả dụng"
            else -> "Khác"
        }
    }
}
