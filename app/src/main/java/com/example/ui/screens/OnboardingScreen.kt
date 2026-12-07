package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.sync.mesh.DiscoveredMeshPeer
import com.example.data.sync.mesh.MeshSessionStatus
import com.example.domain.model.SyncTransportType
import com.example.ui.components.EditorialCard
import com.example.ui.components.EncryptedNoticeRow
import com.example.ui.theme.LocalOndaColors

@Composable
fun OnboardingScreen(
    initialName: String,
    meshStatus: MeshSessionStatus,
    discoveredPeers: List<DiscoveredMeshPeer>,
    onStartPassiveScan: (String) -> Unit,
    onStartFullNearbyScan: (String, SyncTransportType) -> Unit,
    onConnectPeer: (DiscoveredMeshPeer, String) -> Unit,
    onStopScan: () -> Unit,
    onJoinWithShareCode: (displayName: String, rawCode: String, onError: (String) -> Unit) -> Unit,
    onJoinedNearbyGroup: (displayName: String, groupId: String, groupName: String?) -> Unit,
    onCompleteFresh: (String) -> Unit
) {
    val context = LocalContext.current
    val ondaColors = LocalOndaColors.current
    var name by remember { mutableStateOf(if (initialName == "Me") "" else initialName) }
    var showCodeJoin by remember { mutableStateOf(false) }
    var shareCodeInput by remember { mutableStateOf("") }
    var codeError by remember { mutableStateOf<String?>(null) }

    val cleanDisplayName = name.trim().ifBlank { "Me" }

    // Silently listen for an already-created trip on the same hotspot/Wi-Fi (zero permissions needed!)
    LaunchedEffect(Unit) {
        onStartPassiveScan(cleanDisplayName)
    }

    DisposableEffect(Unit) {
        onDispose { onStopScan() }
    }

    // Auto-enter the joined trip as soon as nearby sync succeeds
    LaunchedEffect(meshStatus) {
        if (meshStatus is MeshSessionStatus.Completed && !meshStatus.joinedGroupId.isNullOrBlank()) {
            onJoinedNearbyGroup(
                cleanDisplayName,
                meshStatus.joinedGroupId,
                meshStatus.joinedGroupName
            )
        }
    }

    val nearbyPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants.values.any { it }
        if (granted) {
            onStartFullNearbyScan(cleanDisplayName, SyncTransportType.WIFI_DIRECT)
        } else {
            onStartPassiveScan(cleanDisplayName)
        }
    }

    fun triggerFullNearbyScan() {
        val hasAll = nearbyPermissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (hasAll) {
            onStartFullNearbyScan(cleanDisplayName, SyncTransportType.WIFI_DIRECT)
        } else {
            permissionLauncher.launch(nearbyPermissions)
        }
    }

    val isScanning = meshStatus is MeshSessionStatus.Scanning
    val isSyncing = meshStatus is MeshSessionStatus.Syncing

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // Warm editorial hero artwork
                Image(
                    painter = painterResource(id = R.drawable.img_onda_india_trip_1796588703185),
                    contentDescription = stringResource(R.string.cd_onboarding_art),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(196.dp)
                        .clip(RoundedCornerShape(26.dp))
                )

                // Headline & quiet value prop (clean editorial hierarchy, no badge clutter)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Split trip & flat bills.\nEven without internet.",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Track expenses in rupees, settle on UPI, and sync with friends nearby when mobile network disappears.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    EncryptedNoticeRow("End-to-end encrypted · No sign-up needed")
                }

                // Name Input (Fixed ₹ INR — no confusing currency picker here)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("What should friends call you?") },
                        placeholder = { Text("e.g. Aarav, Priya, Kabir") },
                        leadingIcon = {
                            Icon(Icons.Filled.Person, contentDescription = null)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_name_input")
                    )
                    Text(
                        text = "Amounts start in ₹ (INR) so everyone stays on the same page. You can change the symbol anytime in Group Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Primary Action: Start Fresh
                Button(
                    onClick = { onCompleteFresh(cleanDisplayName) },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("onboarding_continue_button")
                ) {
                    Text(
                        text = "Start Fresh",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Secondary Flow: Join an already-created Nearby Group right during onboarding!
                EditorialCard(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentPadding = 18.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Friend already created a group?",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Scan nearby phones to join automatically",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isScanning || isSyncing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.5.dp,
                                color = ondaColors.brandTerracotta,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Discovered nearby friends ready to join in 1 tap
                    if (discoveredPeers.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            discoveredPeers.forEach { peer ->
                                Surface(
                                    onClick = { onConnectPeer(peer, cleanDisplayName) },
                                    color = ondaColors.brandTerracottaContainer.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, ondaColors.brandTerracotta.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("onboarding_join_peer_${peer.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(ondaColors.brandTerracotta),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.WifiTethering,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = peer.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = peer.subtitle.ifBlank { "Tap to join group" },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = "Join",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = ondaColors.brandTerracotta
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    } else if (meshStatus is MeshSessionStatus.Syncing) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 6.dp)
                        ) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = ondaColors.owedMint,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Connecting to ${meshStatus.peerName}…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ondaColors.owedMint
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    } else if (meshStatus is MeshSessionStatus.Error) {
                        Text(
                            text = meshStatus.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { triggerFullNearbyScan() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("onboarding_scan_nearby_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Radar,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isScanning) "Scan Again" else "Find Nearby")
                        }

                        TextButton(
                            onClick = { showCodeJoin = !showCodeJoin },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("onboarding_toggle_code_join")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Use Code")
                        }
                    }

                    AnimatedVisibility(visible = showCodeJoin) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HorizontalDivider(color = ondaColors.subtleBorder)
                            Spacer(modifier = Modifier.height(2.dp))
                            OutlinedTextField(
                                value = shareCodeInput,
                                onValueChange = {
                                    shareCodeInput = it
                                    codeError = null
                                },
                                label = { Text("Paste friend's share code") },
                                placeholder = { Text("BONTON:...") },
                                maxLines = 3,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("onboarding_share_code_input")
                            )
                            if (codeError != null) {
                                Text(
                                    text = codeError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ondaColors.debtCoral
                                )
                            }
                            Button(
                                onClick = {
                                    onJoinWithShareCode(cleanDisplayName, shareCodeInput) { err ->
                                        codeError = err
                                    }
                                },
                                enabled = shareCodeInput.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ondaColors.owedMint,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("onboarding_join_code_submit")
                            ) {
                                Text("Join Group", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
