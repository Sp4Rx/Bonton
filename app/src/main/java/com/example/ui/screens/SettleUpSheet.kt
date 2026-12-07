package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.GroupMemberEntity
import com.example.domain.model.CurrencyFormatter
import com.example.domain.model.SettlementMethod
import com.example.ui.components.MemberAvatar
import com.example.ui.theme.LocalOndaColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettleUpSheet(
    currencyCode: String,
    members: List<GroupMemberEntity>,
    initialFromMemberId: String,
    initialToMemberId: String,
    initialAmountMinor: Long,
    onDismiss: () -> Unit,
    onConfirm: (
        fromMemberId: String,
        toMemberId: String,
        amountMinor: Long,
        method: SettlementMethod,
        note: String
    ) -> Unit
) {
    val ondaColors = LocalOndaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currencySpec = CurrencyFormatter.specFor(currencyCode)

    val fromMember = members.firstOrNull { it.id == initialFromMemberId }
    val toMember = members.firstOrNull { it.id == initialToMemberId }

    var amountText by remember {
        mutableStateOf(CurrencyFormatter.minorToEditableString(initialAmountMinor, currencyCode))
    }
    var method by remember { mutableStateOf(SettlementMethod.DIGITAL) }
    var note by remember { mutableStateOf("") }

    val parsedAmountMinor = CurrencyFormatter.parseToMinorUnits(amountText, currencyCode) ?: 0L

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = "Record payment",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Clean From -> To visual strip
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, ondaColors.subtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        MemberAvatar(
                            name = fromMember?.displayName ?: "?",
                            colorIndex = fromMember?.avatarColorIndex ?: 0,
                            size = 36.dp
                        )
                        Text(
                            text = fromMember?.displayName ?: "Friend",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }

                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "pays",
                        tint = ondaColors.owedMint,
                        modifier = Modifier.size(20.dp)
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = toMember?.displayName ?: "Friend",
                            style = MaterialTheme.typography.titleSmall
                        )
                        MemberAvatar(
                            name = toMember?.displayName ?: "?",
                            colorIndex = toMember?.avatarColorIndex ?: 1,
                            size = 36.dp
                        )
                    }
                }
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount paid (${currencySpec.symbol.trim()})") },
                prefix = {
                    Text(
                        text = currencySpec.symbol,
                        style = MaterialTheme.typography.titleLarge,
                        color = ondaColors.owedMint
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settle_amount_input")
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "How was it paid?",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SettlementMethod.entries.forEach { m ->
                        FilterChip(
                            selected = method == m,
                            onClick = { method = m },
                            label = { Text(m.label) }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note (optional)") },
                placeholder = { Text("e.g. Paid on GPay") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    onConfirm(initialFromMemberId, initialToMemberId, parsedAmountMinor, method, note.trim())
                },
                enabled = parsedAmountMinor > 0L,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ondaColors.owedMint,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("settle_confirm_button")
            ) {
                Text("Mark as Paid")
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
