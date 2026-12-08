package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.VaultPreferences
import com.example.ui.CloudHubUiState
import com.example.ui.components.EditorialCard
import com.example.ui.components.EncryptedNoticeRow
import com.example.ui.theme.LocalOndaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CloudflareSyncScreen(
    preferences: VaultPreferences,
    unsyncedOpsCount: Int,
    groupCount: Int,
    cloudState: CloudHubUiState,
    onSaveWorkerUrl: (String) -> Unit,
    onTestHealth: (String) -> Unit,
    onSyncAllGroups: () -> Unit,
    onToggleAutoBackup: (Boolean) -> Unit = {}
) {
    val ondaColors = LocalOndaColors.current
    var urlInput by remember(preferences.cloudflareWorkerUrl) {
        mutableStateOf(preferences.cloudflareWorkerUrl)
    }
    var showServerSetup by remember { mutableStateOf(preferences.cloudflareWorkerUrl.isBlank()) }
    val isConfigured = preferences.cloudflareWorkerUrl.isNotBlank()
    val timeFormat = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Online Backup",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Optional cloud backup on your own free Cloudflare server. Bonton works 100% offline even without this.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Main Backup Status Card
        item {
            EditorialCard(
                containerColor = MaterialTheme.colorScheme.surface,
                contentPadding = 22.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = if (isConfigured && unsyncedOpsCount == 0) Icons.Filled.CloudDone else Icons.Filled.CloudUpload,
                        contentDescription = null,
                        tint = if (isConfigured) ondaColors.owedMint else ondaColors.brandTerracotta,
                        modifier = Modifier.size(28.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                !isConfigured -> "Phone-only mode"
                                unsyncedOpsCount == 0 -> "All groups backed up"
                                else -> "$unsyncedOpsCount update(s) ready to back up"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        val sub = when {
                            !isConfigured -> "Your bills live safely on this phone"
                            preferences.lastCloudSyncAtMillis > 0L ->
                                "Last backed up ${timeFormat.format(Date(preferences.lastCloudSyncAtMillis))}"
                            else -> "Ready to back up $groupCount group(s)"
                        }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                EncryptedNoticeRow("End-to-end encrypted — even the server cannot read your bills")

                if (!cloudState.lastOutcomeBanner.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        color = if (cloudState.isQuotaPaused) ondaColors.treasurerAmberContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = cloudState.lastOutcomeBanner,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Button(
                    onClick = onSyncAllGroups,
                    enabled = isConfigured && !cloudState.isSyncing && groupCount > 0,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("cloud_sync_now_button")
                ) {
                    if (cloudState.isSyncing) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Backing up…")
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Back Up & Sync Now")
                    }
                }
            }
        }

        // Automatic background backup (WorkManager)
        if (preferences.cloudflareWorkerUrl.isNotBlank()) {
            item {
                EditorialCard(contentPadding = 18.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Back up automatically",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "About every 6 hours when you're online and battery isn't low.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = preferences.autoBackupEnabled,
                            onCheckedChange = onToggleAutoBackup,
                            modifier = Modifier.testTag("cloud_auto_backup_switch")
                        )
                    }
                }
            }
        }

        // Collapsible Free Cloudflare Server Setup
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, ondaColors.subtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        onClick = { showServerSetup = !showServerSetup },
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth()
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
                                    text = "Connect free Cloudflare backup",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = if (isConfigured) preferences.cloudflareWorkerUrl
                                    else "Self-hosted on Cloudflare Free Tier (₹0/month)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            Icon(
                                imageVector = if (showServerSetup) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = "Toggle server setup",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AnimatedVisibility(visible = showServerSetup) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            HorizontalDivider(color = ondaColors.subtleBorder)
                            OutlinedTextField(
                                value = urlInput,
                                onValueChange = { urlInput = it },
                                label = { Text("Cloudflare Worker link") },
                                placeholder = { Text("https://bonton-sync.yourname.workers.dev") },
                                leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("cloud_worker_url_input")
                            )

                            if (!cloudState.healthBadge.isNullOrBlank()) {
                                Text(
                                    text = cloudState.healthBadge,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (cloudState.healthBadge.startsWith("Connected")) ondaColors.owedMint else ondaColors.debtCoral,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { onSaveWorkerUrl(urlInput) },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("cloud_save_url_button")
                                ) {
                                    Text("Save Link")
                                }
                                OutlinedButton(
                                    onClick = { onTestHealth(urlInput) },
                                    enabled = urlInput.isNotBlank() && !cloudState.isTestingHealth,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("cloud_test_health_button")
                                ) {
                                    Text(if (cloudState.isTestingHealth) "Checking…" else "Test Link")
                                }
                            }

                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "How to deploy your free server (open-source)",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        text = "1. Open the included cloudflare-worker/ folder\n" +
                                            "2. Run wrangler d1 create bonton-ledger & apply schema.sql\n" +
                                            "3. Run wrangler deploy and paste your workers.dev link above",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
