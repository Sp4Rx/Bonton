package com.example.data.sync.mesh

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import com.example.data.repository.OndaRepository
import com.example.domain.model.SyncTransportType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Pure Android FOSS Multi-Transport P2P Mesh Sync Manager implementing an automatic fallback ladder:
 * 1. Wi-Fi Direct (WifiP2pManager + TCP Socket)
 * 2. Bluetooth Classic RFCOMM (BluetoothServerSocket / BluetoothSocket)
 * 3. Local Wi-Fi / Hotspot NSD (NsdManager mDNS + TCP Socket)
 * 4. Zero-Radio Signed Delta Snapshot (handled via OndaRepository)
 */
class MultiTransportMeshManager(
    private val context: Context,
    private val repository: OndaRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _selectedTransport = MutableStateFlow(SyncTransportType.WIFI_DIRECT)
    val selectedTransport: StateFlow<SyncTransportType> = _selectedTransport.asStateFlow()

    private val _status = MutableStateFlow<MeshSessionStatus>(MeshSessionStatus.Idle)
    val status: StateFlow<MeshSessionStatus> = _status.asStateFlow()

    private val _discoveredPeers = MutableStateFlow<List<DiscoveredMeshPeer>>(emptyList())
    val discoveredPeers: StateFlow<List<DiscoveredMeshPeer>> = _discoveredPeers.asStateFlow()

    private var activeGroupId: String? = null
    private var joiningDisplayName: String? = null
    private var serverJob: Job? = null
    private var tcpServerSocket: ServerSocket? = null
    private var btServerSocket: BluetoothServerSocket? = null

    // Wi-Fi Direct handles
    private val wifiP2pManager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var wifiP2pChannel: WifiP2pManager.Channel? = null
    private var wifiP2pReceiver: BroadcastReceiver? = null
    private var wifiP2pDevices: Map<String, WifiP2pDevice> = emptyMap()

    // Bluetooth handles
    private val bluetoothAdapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    // NSD handles
    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var nsdRegistrationListener: NsdManager.RegistrationListener? = null
    private var nsdDiscoveryListener: NsdManager.DiscoveryListener? = null

    fun selectTransport(transport: SyncTransportType) {
        stopActiveSession()
        _selectedTransport.value = transport
        _discoveredPeers.value = emptyList()
        _status.value = MeshSessionStatus.Idle
    }

    /**
     * Scans for nearby hosted groups — works both for existing groups (groupId != null)
     * and brand-new users joining an already-created nearby trip during onboarding (groupId == null).
     */
    fun startDiscovery(
        groupId: String?,
        transport: SyncTransportType = _selectedTransport.value,
        joinAsDisplayName: String? = null
    ) {
        stopActiveSession()
        activeGroupId = groupId
        joiningDisplayName = joinAsDisplayName
        _selectedTransport.value = transport
        _discoveredPeers.value = emptyList()

        when (transport) {
            SyncTransportType.WIFI_DIRECT -> {
                startNsdDiscovery(keepStatus = false)
                startWifiDirectDiscovery()
            }
            SyncTransportType.BLUETOOTH_RFCOMM -> startBluetoothDiscovery()
            SyncTransportType.LOCAL_NSD -> startNsdDiscovery(keepStatus = true)
            else -> _status.value = MeshSessionStatus.Idle
        }
    }

    fun startHosting(groupId: String, transport: SyncTransportType = _selectedTransport.value) {
        stopActiveSession()
        activeGroupId = groupId
        joiningDisplayName = null
        _selectedTransport.value = transport

        when (transport) {
            SyncTransportType.WIFI_DIRECT -> {
                startNsdHost(groupId, silentStatus = true)
                startWifiDirectHost(groupId)
            }
            SyncTransportType.BLUETOOTH_RFCOMM -> startBluetoothHost(groupId)
            SyncTransportType.LOCAL_NSD -> startNsdHost(groupId, silentStatus = false)
            else -> _status.value = MeshSessionStatus.Idle
        }
    }

    fun connectAndSync(groupId: String?, peer: DiscoveredMeshPeer, joinAsDisplayName: String? = null) {
        activeGroupId = groupId
        if (!joinAsDisplayName.isNullOrBlank()) {
            joiningDisplayName = joinAsDisplayName
        }
        when (peer.transport) {
            SyncTransportType.WIFI_DIRECT -> connectWifiDirectPeer(peer)
            SyncTransportType.BLUETOOTH_RFCOMM -> connectBluetoothPeer(groupId, peer)
            SyncTransportType.LOCAL_NSD -> connectTcpPeer(groupId, peer)
            else -> Unit
        }
    }

    fun stopActiveSession() {
        serverJob?.cancel()
        serverJob = null
        runCatching { tcpServerSocket?.close() }
        tcpServerSocket = null
        runCatching { btServerSocket?.close() }
        btServerSocket = null

        wifiP2pReceiver?.let { receiver ->
            runCatching { context.unregisterReceiver(receiver) }
        }
        wifiP2pReceiver = null
        wifiP2pChannel?.let { ch ->
            runCatching { wifiP2pManager?.stopPeerDiscovery(ch, null) }
        }

        nsdDiscoveryListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        nsdDiscoveryListener = null
        nsdRegistrationListener?.let { listener ->
            runCatching { nsdManager?.unregisterService(listener) }
        }
        nsdRegistrationListener = null

        _status.value = MeshSessionStatus.Idle
    }

    // =========================================================================
    // TIER 1: WI-FI DIRECT (P2P + TCP Socket)
    // =========================================================================

    @SuppressLint("MissingPermission")
    private fun startWifiDirectDiscovery() {
        val manager = wifiP2pManager
        if (manager == null) {
            _status.value = MeshSessionStatus.Error(
                SyncTransportType.WIFI_DIRECT,
                "Fast Nearby isn't supported on this phone — try Bluetooth or Share Code below."
            )
            return
        }
        val channel = manager.initialize(context, Looper.getMainLooper(), null)
        wifiP2pChannel = channel
        registerWifiP2pReceiver(manager, channel)

        _status.value = MeshSessionStatus.Scanning(
            SyncTransportType.WIFI_DIRECT,
            "Looking for friends nearby…"
        )
        try {
            manager.discoverPeers(channel, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _status.value = MeshSessionStatus.Scanning(
                        SyncTransportType.WIFI_DIRECT,
                        "Searching nearby phones… keep your friend's screen open"
                    )
                }

                override fun onFailure(reason: Int) {
                    _status.value = MeshSessionStatus.Error(
                        SyncTransportType.WIFI_DIRECT,
                        "Couldn't scan right now. Turn on Wi-Fi, or try Bluetooth or Share Code."
                    )
                }
            })
        } catch (se: SecurityException) {
            _status.value = MeshSessionStatus.Error(
                SyncTransportType.WIFI_DIRECT,
                "Allow Nearby Devices permission so Bonton can find friends next to you."
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun startWifiDirectHost(groupId: String) {
        val manager = wifiP2pManager
        if (manager == null) {
            _status.value = MeshSessionStatus.Error(
                SyncTransportType.WIFI_DIRECT,
                "Fast Nearby isn't available on this phone. Try Bluetooth or Share Code."
            )
            return
        }
        val channel = manager.initialize(context, Looper.getMainLooper(), null)
        wifiP2pChannel = channel
        registerWifiP2pReceiver(manager, channel)

        _status.value = MeshSessionStatus.Hosting(
            SyncTransportType.WIFI_DIRECT,
            "Ready! Ask nearby friends to tap 'Find Nearby' on their phone."
        )
        startTcpSyncServer(groupId, MeshConstants.WIFI_P2P_PORT, SyncTransportType.WIFI_DIRECT)
        try {
            manager.discoverPeers(channel, null)
        } catch (_: SecurityException) {
            _status.value = MeshSessionStatus.Error(
                SyncTransportType.WIFI_DIRECT,
                "Allow Nearby Devices permission so friends can see your group."
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerWifiP2pReceiver(manager: WifiP2pManager, channel: WifiP2pManager.Channel) {
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                        try {
                            manager.requestPeers(channel) { peerList ->
                                val list = peerList.deviceList.toList()
                                wifiP2pDevices = list.associateBy { it.deviceAddress }
                                val p2pPeers = list.map { dev ->
                                    DiscoveredMeshPeer(
                                        id = dev.deviceAddress,
                                        name = dev.deviceName.ifBlank { "Nearby Friend's Phone" },
                                        transport = SyncTransportType.WIFI_DIRECT,
                                        address = dev.deviceAddress,
                                        port = MeshConstants.WIFI_P2P_PORT,
                                        subtitle = "Ready to connect nearby"
                                    )
                                }
                                val nonP2p = _discoveredPeers.value.filter { it.transport != SyncTransportType.WIFI_DIRECT }
                                _discoveredPeers.value = p2pPeers + nonP2p
                            }
                        } catch (_: SecurityException) {
                            // Permission revoked mid-session
                        }
                    }

                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        manager.requestConnectionInfo(channel) { info: WifiP2pInfo? ->
                            val gId = activeGroupId
                            if (info != null && info.groupFormed) {
                                if (info.isGroupOwner && gId != null) {
                                    startTcpSyncServer(
                                        gId,
                                        MeshConstants.WIFI_P2P_PORT,
                                        SyncTransportType.WIFI_DIRECT
                                    )
                                } else if (info.groupOwnerAddress != null) {
                                    val hostAddress = info.groupOwnerAddress.hostAddress ?: return@requestConnectionInfo
                                    connectTcpPeer(
                                        gId,
                                        DiscoveredMeshPeer(
                                            id = hostAddress,
                                            name = "Nearby Friend",
                                            transport = SyncTransportType.WIFI_DIRECT,
                                            address = hostAddress,
                                            port = MeshConstants.WIFI_P2P_PORT
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        wifiP2pReceiver = receiver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectWifiDirectPeer(peer: DiscoveredMeshPeer) {
        val manager = wifiP2pManager ?: return
        val channel = wifiP2pChannel ?: return
        val config = WifiP2pConfig().apply {
            deviceAddress = peer.address
            wps.setup = WpsInfo.PBC
        }
        _status.value = MeshSessionStatus.Syncing(peer.name, SyncTransportType.WIFI_DIRECT)
        try {
            manager.connect(channel, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    // Connection broadcast triggers TCP delta exchange
                }

                override fun onFailure(reason: Int) {
                    _status.value = MeshSessionStatus.Error(
                        SyncTransportType.WIFI_DIRECT,
                        "Wi-Fi Direct pairing failed (code $reason). Try Bluetooth fallback."
                    )
                }
            })
        } catch (_: SecurityException) {
            _status.value = MeshSessionStatus.Error(
                SyncTransportType.WIFI_DIRECT,
                "Nearby Wi-Fi Devices permission required."
            )
        }
    }

    // =========================================================================
    // TIER 2: BLUETOOTH CLASSIC RFCOMM FALLBACK
    // =========================================================================

    @SuppressLint("MissingPermission")
    private fun startBluetoothDiscovery() {
        val adapter = bluetoothAdapter
        if (adapter == null) {
            _status.value = MeshSessionStatus.Error(
                SyncTransportType.BLUETOOTH_RFCOMM,
                "Bluetooth radio unavailable — use Local Hotspot NSD or Delta Code."
            )
            return
        }
        if (!adapter.isEnabled) {
            _status.value = MeshSessionStatus.Error(
                SyncTransportType.BLUETOOTH_RFCOMM,
                "Turn on Bluetooth in system settings to discover nearby group phones."
            )
            return
        }
        try {
            val bonded = adapter.bondedDevices.orEmpty().map { dev ->
                DiscoveredMeshPeer(
                    id = dev.address,
                    name = dev.name ?: "Bluetooth Device",
                    transport = SyncTransportType.BLUETOOTH_RFCOMM,
                    address = dev.address,
                    subtitle = "Paired Bluetooth · ${dev.address}"
                )
            }
            _discoveredPeers.value = bonded
            _status.value = MeshSessionStatus.Scanning(
                SyncTransportType.BLUETOOTH_RFCOMM,
                if (bonded.isEmpty()) "No paired Bluetooth phones found — pair or host via Bluetooth"
                else "Found ${bonded.size} paired Bluetooth device(s) — tap a friend running Bonton"
            )
        } catch (_: SecurityException) {
            _status.value = MeshSessionStatus.Error(
                SyncTransportType.BLUETOOTH_RFCOMM,
                "Grant Nearby Bluetooth permissions to sync over Bluetooth RFCOMM."
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun startBluetoothHost(groupId: String) {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _status.value = MeshSessionStatus.Error(
                SyncTransportType.BLUETOOTH_RFCOMM,
                "Enable Bluetooth to host a Bluetooth RFCOMM sync session."
            )
            return
        }
        serverJob = scope.launch {
            try {
                val server = adapter.listenUsingRfcommWithServiceRecord(
                    "BontonNearbySync",
                    MeshConstants.BLUETOOTH_SDP_UUID
                )
                btServerSocket = server
                _status.value = MeshSessionStatus.Hosting(
                    SyncTransportType.BLUETOOTH_RFCOMM,
                    "Listening over Bluetooth RFCOMM — waiting for a nearby peer…"
                )
                val socket: BluetoothSocket = server.accept()
                socket.use { conn ->
                    val peerName = conn.remoteDevice?.name ?: "Bluetooth Peer"
                    _status.value = MeshSessionStatus.Syncing(peerName, SyncTransportType.BLUETOOTH_RFCOMM)
                    performBidirectionalExchange(
                        groupId = groupId,
                        peerName = peerName,
                        transport = SyncTransportType.BLUETOOTH_RFCOMM,
                        isInitiator = false,
                        input = conn.inputStream,
                        output = conn.outputStream
                    )
                }
            } catch (_: SecurityException) {
                _status.value = MeshSessionStatus.Error(
                    SyncTransportType.BLUETOOTH_RFCOMM,
                    "Bluetooth Connect/Advertise permission required."
                )
            } catch (e: Exception) {
                if (_status.value !is MeshSessionStatus.Completed && _status.value !is MeshSessionStatus.Idle) {
                    _status.value = MeshSessionStatus.Error(
                        SyncTransportType.BLUETOOTH_RFCOMM,
                        e.message ?: "Bluetooth RFCOMM session closed"
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectBluetoothPeer(groupId: String?, peer: DiscoveredMeshPeer) {
        val adapter = bluetoothAdapter ?: return
        _status.value = MeshSessionStatus.Syncing(peer.name, SyncTransportType.BLUETOOTH_RFCOMM)
        serverJob = scope.launch {
            try {
                val device = adapter.getRemoteDevice(peer.address)
                val socket = device.createRfcommSocketToServiceRecord(MeshConstants.BLUETOOTH_SDP_UUID)
                socket.use { conn ->
                    conn.connect()
                    performBidirectionalExchange(
                        groupId = groupId,
                        peerName = peer.name,
                        transport = SyncTransportType.BLUETOOTH_RFCOMM,
                        isInitiator = true,
                        input = conn.inputStream,
                        output = conn.outputStream
                    )
                }
            } catch (_: SecurityException) {
                _status.value = MeshSessionStatus.Error(
                    SyncTransportType.BLUETOOTH_RFCOMM,
                    "Allow nearby Bluetooth permission to connect."
                )
            } catch (e: Exception) {
                _status.value = MeshSessionStatus.Error(
                    SyncTransportType.BLUETOOTH_RFCOMM,
                    "Couldn't reach ${peer.name}. Ask them to tap 'Share Group Nearby' first."
                )
            }
        }
    }

    // =========================================================================
    // TIER 3: LOCAL HOTSPOT / WI-FI LAN NSD (Zero extra permissions!)
    // =========================================================================

    private fun startNsdDiscovery(keepStatus: Boolean = true) {
        val manager = nsdManager ?: return
        if (keepStatus) {
            _status.value = MeshSessionStatus.Scanning(
                SyncTransportType.LOCAL_NSD,
                "Looking for friends on the same Wi-Fi or hotspot…"
            )
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (keepStatus) {
                    _status.value = MeshSessionStatus.Error(
                        SyncTransportType.LOCAL_NSD,
                        "Connect both phones to the same Wi-Fi or hotspot, or use Share Code."
                    )
                }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceName.startsWith(MeshConstants.NSD_SERVICE_PREFIX)) return
                @Suppress("DEPRECATION")
                manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val host = resolved.host?.hostAddress ?: return
                        val peer = DiscoveredMeshPeer(
                            id = "$host:${resolved.port}",
                            name = resolved.serviceName.removePrefix(MeshConstants.NSD_SERVICE_PREFIX),
                            transport = SyncTransportType.LOCAL_NSD,
                            address = host,
                            port = resolved.port,
                            subtitle = "Found on nearby hotspot"
                        )
                        val updated = (_discoveredPeers.value.filterNot { it.id == peer.id } + peer)
                        _discoveredPeers.value = updated
                    }
                })
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val stripped = serviceInfo.serviceName.removePrefix(MeshConstants.NSD_SERVICE_PREFIX)
                _discoveredPeers.value = _discoveredPeers.value.filterNot { it.name == stripped }
            }
        }
        nsdDiscoveryListener = listener
        runCatching {
            manager.discoverServices(
                MeshConstants.NSD_SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                listener
            )
        }
    }

    private fun startNsdHost(groupId: String, silentStatus: Boolean = false) {
        val manager = nsdManager ?: return
        scope.launch {
            try {
                val server = ServerSocket(0)
                if (!silentStatus) tcpServerSocket = server
                val boundPort = server.localPort
                val serviceInfo = NsdServiceInfo().apply {
                    serviceName = "${MeshConstants.NSD_SERVICE_PREFIX}${Build.MODEL.take(14)}"
                    serviceType = MeshConstants.NSD_SERVICE_TYPE
                    port = boundPort
                }
                val regListener = object : NsdManager.RegistrationListener {
                    override fun onServiceRegistered(info: NsdServiceInfo) {
                        if (!silentStatus) {
                            _status.value = MeshSessionStatus.Hosting(
                                SyncTransportType.LOCAL_NSD,
                                "Ready for nearby friends to join or sync…"
                            )
                        }
                    }

                    override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                        if (!silentStatus) {
                            _status.value = MeshSessionStatus.Error(
                                SyncTransportType.LOCAL_NSD,
                                "Turn on hotspot or Wi-Fi, or share a code instead."
                            )
                        }
                    }

                    override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
                    override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                }
                nsdRegistrationListener = regListener
                manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, regListener)

                val client = server.accept()
                client.use { conn ->
                    val peerLabel = "Nearby Friend"
                    _status.value = MeshSessionStatus.Syncing(peerLabel, SyncTransportType.LOCAL_NSD)
                    performBidirectionalExchange(
                        groupId = groupId,
                        peerName = peerLabel,
                        transport = SyncTransportType.LOCAL_NSD,
                        isInitiator = false,
                        input = conn.getInputStream(),
                        output = conn.getOutputStream()
                    )
                }
            } catch (e: Exception) {
                if (!silentStatus && _status.value !is MeshSessionStatus.Completed && _status.value !is MeshSessionStatus.Idle) {
                    _status.value = MeshSessionStatus.Error(
                        SyncTransportType.LOCAL_NSD,
                        "Nearby sharing stopped"
                    )
                }
            }
        }
    }

    // =========================================================================
    // SHARED TCP SERVER / CLIENT HANDSHAKE (Encrypted AES-256-GCM frames)
    // =========================================================================

    private fun startTcpSyncServer(groupId: String, port: Int, transport: SyncTransportType) {
        serverJob?.cancel()
        serverJob = scope.launch {
            try {
                val server = ServerSocket(port)
                tcpServerSocket = server
                val client = server.accept()
                client.use { conn ->
                    val peerLabel = "Nearby Friend"
                    _status.value = MeshSessionStatus.Syncing(peerLabel, transport)
                    performBidirectionalExchange(
                        groupId = groupId,
                        peerName = peerLabel,
                        transport = transport,
                        isInitiator = false,
                        input = conn.getInputStream(),
                        output = conn.getOutputStream()
                    )
                }
            } catch (e: Exception) {
                if (_status.value !is MeshSessionStatus.Completed && _status.value !is MeshSessionStatus.Idle) {
                    _status.value = MeshSessionStatus.Error(transport, "Nearby sharing paused")
                }
            }
        }
    }

    private fun connectTcpPeer(groupId: String?, peer: DiscoveredMeshPeer) {
        _status.value = MeshSessionStatus.Syncing(peer.name, peer.transport)
        serverJob?.cancel()
        serverJob = scope.launch {
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(peer.address, peer.port), 8000)
                    performBidirectionalExchange(
                        groupId = groupId,
                        peerName = peer.name,
                        transport = peer.transport,
                        isInitiator = true,
                        input = socket.getInputStream(),
                        output = socket.getOutputStream()
                    )
                }
            } catch (e: Exception) {
                _status.value = MeshSessionStatus.Error(
                    peer.transport,
                    "Couldn't reach ${peer.name}. Make sure they tapped 'Share Group Nearby'."
                )
            }
        }
    }

    private suspend fun performBidirectionalExchange(
        groupId: String?,
        peerName: String,
        transport: SyncTransportType,
        isInitiator: Boolean,
        input: java.io.InputStream,
        output: java.io.OutputStream
    ) = withContext(Dispatchers.IO) {
        val localEnvelope = if (groupId != null) {
            repository.buildGroupDeltaEnvelope(groupId)
                ?: throw IllegalStateException("Group not found")
        } else {
            repository.buildJoinHelloEnvelope(joiningDisplayName)
        }

        val remoteEnvelope = if (isInitiator) {
            MeshWireFraming.writeEnvelope(output, localEnvelope)
            MeshWireFraming.readEnvelope(input)
        } else {
            val incoming = MeshWireFraming.readEnvelope(input)
            MeshWireFraming.writeEnvelope(output, localEnvelope)
            incoming
        } ?: throw IllegalStateException("Could not verify encrypted data from friend")

        val report = repository.importDeltaEnvelope(
            envelope = remoteEnvelope,
            transport = transport,
            joiningDisplayName = if (groupId == null) joiningDisplayName else null
        )
        _status.value = MeshSessionStatus.Completed(
            peerName = remoteEnvelope.senderName.ifBlank { peerName },
            transport = transport,
            appliedOps = report.appliedOps,
            conflictsResolved = report.conflictsResolved,
            duplicateSkipped = report.duplicateOpsSkipped,
            joinedGroupId = if (groupId == null && !remoteEnvelope.isJoinHello) remoteEnvelope.groupId else null,
            joinedGroupName = if (groupId == null && !remoteEnvelope.isJoinHello) remoteEnvelope.groupName else null
        )
    }
}
