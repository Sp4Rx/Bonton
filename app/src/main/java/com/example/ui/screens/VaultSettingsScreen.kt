package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.ConflictAuditEntity
import com.example.data.local.VaultPreferences
import com.example.domain.engine.UpiPaymentLink
import com.example.domain.model.ThemeMode
import com.example.ui.components.EditorialCard
import com.example.ui.components.EncryptedNoticeRow
import com.example.ui.theme.LocalOndaColors

@Composable
fun VaultSettingsScreen(
    preferences: VaultPreferences,
    conflicts: List<ConflictAuditEntity>,
    onUpdateProfileName: (String) -> Unit,
    onUpdateTheme: (ThemeMode) -> Unit,
    onUpdateUpiId: (String) -> Unit = {}
) {
    val ondaColors = LocalOndaColors.current
    var nameInput by remember(preferences.displayName) { mutableStateOf(preferences.displayName) }
    var upiInput by remember(preferences.upiId) { mutableStateOf(preferences.upiId) }
    val upiLooksValid = upiInput.isBlank() || UpiPaymentLink.isValidVpa(upiInput)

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
                    text = "Profile",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Manage how friends see you and how Bonton looks.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Display Name Card (No currency picker here — fixed to ₹ at start, symbolic change only in Group Settings)
        item {
            EditorialCard(contentPadding = 20.dp) {
                Text(
                    text = "Your name",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Display name") },
                    leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_name_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "New groups start in ₹ (INR). You can switch the display symbol anytime inside a group's Settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = { onUpdateProfileName(nameInput) },
                    enabled = nameInput.trim().isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("settings_save_profile_button")
                ) {
                    Text("Save Name")
                }
            }
        }

        // UPI ID Card — lets friends pay you directly from "Who pays whom"
        item {
            EditorialCard(contentPadding = 20.dp) {
                Text(
                    text = "Your UPI ID (optional)",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Friends who owe you get a one-tap \"Pay via UPI\" button that opens GPay, PhonePe or Paytm with the exact amount.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = upiInput,
                    onValueChange = { upiInput = it.trim() },
                    label = { Text("UPI ID") },
                    placeholder = { Text("yourname@okaxis") },
                    leadingIcon = { Icon(Icons.Filled.AccountBalanceWallet, contentDescription = null) },
                    singleLine = true,
                    isError = !upiLooksValid,
                    supportingText = if (!upiLooksValid) {
                        { Text("Should look like name@bank") }
                    } else null,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        keyboardType = KeyboardType.Email
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_upi_input")
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { onUpdateUpiId(upiInput) },
                    enabled = upiLooksValid && upiInput != preferences.upiId,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("settings_save_upi_button")
                ) {
                    Text(if (upiInput.isBlank() && preferences.upiId.isNotBlank()) "Remove UPI ID" else "Save UPI ID")
                }
            }
        }

        // Appearance Card
        item {
            EditorialCard(contentPadding = 20.dp) {
                Text(
                    text = "Appearance",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = preferences.themeMode == mode,
                            onClick = { onUpdateTheme(mode) },
                            label = { Text(mode.label) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("theme_mode_${mode.name.lowercase()}")
                        )
                    }
                }
            }
        }

        // Quiet, reassuring Privacy & Encryption Card
        item {
            EditorialCard(contentPadding = 20.dp) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = ondaColors.owedMint,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Private & Open-Source",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "All your groups and bills are stored on your phone and locked with AES-256 end-to-end encryption before syncing nearby or backing up online.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                EncryptedNoticeRow("No ads · No tracking · Works offline")

                if (conflicts.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "${conflicts.size} overlapping offline edit(s) sorted automatically — review anytime inside your group's Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
