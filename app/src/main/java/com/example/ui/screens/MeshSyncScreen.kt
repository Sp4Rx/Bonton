package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.repository.GroupSummaryUi
import com.example.data.sync.mesh.DiscoveredMeshPeer
import com.example.data.sync.mesh.MeshSessionStatus
import com.example.domain.model.SyncTransportType
import com.example.ui.components.ShareCodeQr
import com.example.ui.components.EditorialCard
import com.example.ui.components.EncryptedNoticeRow
import com.example.ui.components.NearbyRippleCanvas
import com.example.ui.components.transportIcon
import com.example.ui.theme.LocalOndaColors

@Composable
fun MeshSyncScreen(
    groups: List<GroupSummaryUi>,
    selectedGroupId: String?,
    selectedTransport: SyncTransportType,
    meshStatus: MeshSessionStatus,
    discoveredPeers: List<DiscoveredMeshPeer>,
    exportedDeltaCode: String?,
    onSelectGroup: (String) -> Unit,
    onSelectTransport: (SyncTransportType) -> Unit,
    onStartDiscovery: (String?, SyncTransportType) -> Unit,
    onStartHosting: (String, SyncTransportType) -> Unit,
    onConnectPeer: (String?, DiscoveredMeshPeer) -> Unit,
    onStopSession: () -> Unit,
    onGenerateDeltaCode: (String) -> Unit,
    onImportDeltaCode: (String) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val ondaColors = LocalOndaColors.current
    val activeGroupId = selectedGroupId ?: groups.firstOrNull()?.group?.id
    val activeGroupName = groups.firstOrNull { it.group.id == activeGroupId }?.group?.name

    var showMoreWays by remember { mutableStateOf(false) }
    var importCodeInput by remember { mutableStateOf("") }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(groups, selectedGroupId) {
        if (selectedGroupId == null && groups.isNotEmpty()) {
            onSelectGroup(groups.first().group.id)
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopSession() }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) {
            pendingAction?.invoke()
        } else {
            onNotify("Allow Nearby Devices permission, or use Share Code below.")
        }
        pendingAction = null
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val code = exportedDeltaCode
        if (uri != null && !code.isNullOrBlank()) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(code.toByteArray(Charsets.UTF_8))
                }
                onNotify("Encrypted share file saved")
            }.onFailure {
                onNotify("Couldn't save file right now")
            }
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.readText().orEmpty()
                if (text.isNotBlank()) onImportDeltaCode(text)
            }.onFailure {
                onNotify("Couldn't read that file")
            }
        }
    }

    fun requiredPermissionsFor(transport: SyncTransportType): Array<String> = when (transport) {
        SyncTransportType.WIFI_DIRECT -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            } else {
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
        SyncTransportType.BLUETOOTH_RFCOMM -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE
                )
            } else {
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
        else -> emptyArray()
    }

    fun runWithPermission(transport: SyncTransportType, action: () -> Unit) {
        val perms = requiredPermissionsFor(transport)
        if (perms.isEmpty() || perms.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        ) {
            action()
        } else {
            pendingAction = action
            permissionLauncher.launch(perms)
        }
    }

    val isActiveSession = meshStatus is MeshSessionStatus.Scanning ||
        meshStatus is MeshSessionStatus.Hosting ||
        meshStatus is MeshSessionStatus.Syncing
    val isSuccess = meshStatus is MeshSessionStatus.Completed

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Simple Warm Header
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Sync Nearby",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Update bills directly with friends sitting next to you — no mobile network needed.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Group Picker (if user has groups)
        if (groups.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Group to sync",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(groups, key = { it.group.id }) { summary ->
                            FilterChip(
                                selected = summary.group.id == activeGroupId,
                                onClick = { onSelectGroup(summary.group.id) },
                                label = { Text(summary.group.name) }
                            )
                        }
                    }
                }
            }
        }

        // Primary Dead-Simple 2-Button Nearby Sync Card
        item {
            EditorialCard(
                containerColor = MaterialTheme.colorScheme.surface,
                contentPadding = 22.dp
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    NearbyRippleCanvas(
                        isActive = isActiveSession,
                        isSuccess = isSuccess,
                        transport = selectedTransport,
                        modifier = Modifier.size(164.dp)
                    )

                    // Friendly status message
                    val (statusTitle, statusBody) = when (meshStatus) {
                        is MeshSessionStatus.Idle -> {
                            "Ready to sync nearby" to
                                "One person taps \"Share Group\", everyone else taps \"Find Friend\"."
                        }
                        is MeshSessionStatus.Hosting -> {
                            "Waiting for friends…" to meshStatus.detail
                        }
                        is MeshSessionStatus.Scanning -> {
                            "Looking nearby…" to meshStatus.detail
                        }
                        is MeshSessionStatus.Syncing -> {
                            "Syncing with ${meshStatus.peerName}…" to "Exchanging encrypted bills"
                        }
                        is MeshSessionStatus.Completed -> {
                            "Synced with ${meshStatus.peerName}!" to
                                if (meshStatus.appliedOps == 0) "Everything was already up to date."
                                else "Updated ${meshStatus.appliedOps} bill(s) safely."
                        }
                        is MeshSessionStatus.Error -> {
                            "Let's try another way" to meshStatus.message
                        }
                    }

                    Text(
                        text = statusTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = if (isSuccess) ondaColors.owedMint else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = statusBody,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    EncryptedNoticeRow("End-to-end encrypted · Works without internet")

                    Spacer(modifier = Modifier.height(2.dp))

                    if (isActiveSession) {
                        OutlinedButton(
                            onClick = onStopSession,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("mesh_stop_button")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Stop")
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (activeGroupId != null) {
                                Button(
                                    onClick = {
                                        onSelectTransport(SyncTransportType.WIFI_DIRECT)
                                        runWithPermission(SyncTransportType.WIFI_DIRECT) {
                                            onStartHosting(activeGroupId, SyncTransportType.WIFI_DIRECT)
                                        }
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(54.dp)
                                        .testTag("mesh_host_button")
                                ) {
                                    Icon(Icons.Filled.WifiTethering, contentDescription = null, modifier = Modifier.size(19.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Share \"${activeGroupName ?: "Group"}\" Nearby")
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    onSelectTransport(SyncTransportType.WIFI_DIRECT)
                                    runWithPermission(SyncTransportType.WIFI_DIRECT) {
                                        onStartDiscovery(activeGroupId, SyncTransportType.WIFI_DIRECT)
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("mesh_scan_button")
                            ) {
                                Icon(Icons.Filled.Radar, contentDescription = null, modifier = Modifier.size(19.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if (activeGroupId == null) "Find & Join Nearby Group" else "Find Nearby Friend")
                            }
                        }
                    }
                }
            }
        }

        // Discovered nearby friends
        if (discoveredPeers.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Found nearby — tap to sync",
                        style = MaterialTheme.typography.titleMedium
                    )
                    discoveredPeers.forEach { peer ->
                        Surface(
                            onClick = { onConnectPeer(activeGroupId, peer) },
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, ondaColors.brandTerracotta.copy(alpha = 0.4f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mesh_peer_${peer.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(ondaColors.brandTerracottaContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = transportIcon(peer.transport),
                                        contentDescription = null,
                                        tint = ondaColors.brandTerracotta,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = peer.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = peer.subtitle.ifBlank { "Tap to sync" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "Sync",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ondaColors.brandTerracotta
                                )
                            }
                        }
                    }
                }
            }
        }

        // Collapsible Fallback Options (Bluetooth & Encrypted Share Code / File)
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, ondaColors.subtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        onClick = { showMoreWays = !showMoreWays },
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mesh_more_ways_toggle")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Need another way?",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Use Bluetooth or send an encrypted Share Code on WhatsApp",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = if (showMoreWays) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = "Toggle more sync options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AnimatedVisibility(visible = showMoreWays) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            HorizontalDivider(color = ondaColors.subtleBorder)

                            // Bluetooth fallback
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Bluetooth fallback",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Works on older phones when Wi-Fi is off.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (activeGroupId != null) {
                                        OutlinedButton(
                                            onClick = {
                                                onSelectTransport(SyncTransportType.BLUETOOTH_RFCOMM)
                                                runWithPermission(SyncTransportType.BLUETOOTH_RFCOMM) {
                                                    onStartHosting(activeGroupId, SyncTransportType.BLUETOOTH_RFCOMM)
                                                }
                                            },
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(46.dp)
                                        ) {
                                            Icon(Icons.Filled.Bluetooth, contentDescription = null, modifier = Modifier.size(17.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Share")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onSelectTransport(SyncTransportType.BLUETOOTH_RFCOMM)
                                            runWithPermission(SyncTransportType.BLUETOOTH_RFCOMM) {
                                                onStartDiscovery(activeGroupId, SyncTransportType.BLUETOOTH_RFCOMM)
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                    ) {
                                        Icon(Icons.Filled.Bluetooth, contentDescription = null, modifier = Modifier.size(17.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Find")
                                    }
                                }
                            }

                            HorizontalDivider(color = ondaColors.subtleBorder)

                            // Share Code / File fallback
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Encrypted Share Code or File",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Copy or send over WhatsApp, SMS, or Quick Share. Works across any distance.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (activeGroupId != null) {
                                    Button(
                                        onClick = { onGenerateDeltaCode(activeGroupId) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = ondaColors.owedMint,
                                            contentColor = MaterialTheme.colorScheme.onSecondary
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("mesh_generate_code_button")
                                    ) {
                                        Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Create Encrypted Share Code")
                                    }
                                }

                                if (!exportedDeltaCode.isNullOrBlank()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    Icons.Filled.CheckCircle,
                                                    contentDescription = null,
                                                    tint = ondaColors.owedMint,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = "Encrypted code ready",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = ondaColors.owedMint
                                                )
                                            }
                                            val shownQr = ShareCodeQr(code = exportedDeltaCode)
                                            Text(
                                                text = if (shownQr) {
                                                    "Friend can scan this QR with their camera, copy the text, and tap \"Use Code\" in Bonton."
                                                } else {
                                                    "This group is too big for a QR code — copy or send the code instead."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = {
                                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                        cm.setPrimaryClip(ClipData.newPlainText("Bonton Share Code", exportedDeltaCode))
                                                        onNotify("Share code copied")
                                                    },
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Copy")
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                                            type = "text/plain"
                                                            putExtra(Intent.EXTRA_TEXT, exportedDeltaCode)
                                                        }
                                                        context.startActivity(Intent.createChooser(intent, "Send Bonton Share Code"))
                                                    },
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Send")
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        exportFileLauncher.launch("${activeGroupName ?: "bonton"}_sync.bonton")
                                                    },
                                                    shape = RoundedCornerShape(12.dp)
                                                ) {
                                                    Icon(Icons.Filled.SaveAlt, contentDescription = "Save file", modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = importCodeInput,
                                    onValueChange = { importCodeInput = it },
                                    label = { Text("Paste friend's share code") },
                                    placeholder = { Text("BONTON:...") },
                                    maxLines = 3,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("mesh_import_code_input")
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            if (importCodeInput.isNotBlank()) {
                                                onImportDeltaCode(importCodeInput)
                                                importCodeInput = ""
                                            }
                                        },
                                        enabled = importCodeInput.isNotBlank(),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("mesh_import_code_submit")
                                    ) {
                                        Text("Sync Code")
                                    }
                                    TextButton(
                                        onClick = { importFileLauncher.launch(arrayOf("*/*")) },
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Open File")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
