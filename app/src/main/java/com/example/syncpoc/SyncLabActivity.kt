package com.example.syncpoc

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.CurrencyFormatter
import com.example.ui.theme.OndaTheme
import java.math.BigDecimal

/** Separate launcher entry ("Bonton Sync Lab") for testing the new sync engine between real phones. */
class SyncLabActivity : ComponentActivity() {
    private lateinit var lab: SyncLab

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lab = SyncLab(applicationContext).also { it.start() }
        setContent { OndaTheme { Surface(Modifier.fillMaxSize()) { SyncLabScreen(lab) } } }
    }

    override fun onDestroy() {
        lab.stop()
        super.onDestroy()
    }
}

private data class EditTarget(val groupId: String, val expense: LabExpense?)

@Composable
private fun SyncLabScreen(lab: SyncLab) {
    val groups by lab.groups.collectAsStateWithLifecycle()
    val peers by lab.peers.collectAsStateWithLifecycle()
    val log by lab.log.collectAsStateWithLifecycle()
    val pairing by lab.pairing.collectAsStateWithLifecycle()
    val inviting by lab.invitingGroupId.collectAsStateWithLifecycle()
    val autoSync by lab.autoSync.collectAsStateWithLifecycle()
    var newGroupName by remember { mutableStateOf("") }
    var leaderWins by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<EditTarget?>(null) }

    LazyColumn(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Sync Lab", style = MaterialTheme.typography.headlineSmall)
            Text("This phone: ${lab.deviceName} · id ${lab.nodeId}", style = MaterialTheme.typography.bodySmall)
            Text("Put all phones on the same Wi-Fi or hotspot.", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Auto-sync every 4 s", Modifier.weight(1f))
                Switch(checked = autoSync, onCheckedChange = { lab.autoSync.value = it })
            }
            Button(onClick = { lab.syncNow() }, Modifier.fillMaxWidth()) { Text("Sync now with all nearby phones") }
        }

        item { Text("Nearby phones (${peers.size})", style = MaterialTheme.typography.titleMedium) }
        if (peers.isEmpty()) item { Text("None found yet.", style = MaterialTheme.typography.bodySmall) }
        items(peers, key = { it.serviceName }) { peer ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(peer.label)
                        Text("${peer.host}:${peer.port}", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = { lab.joinFrom(peer) }) { Text("Join its group") }
                }
            }
        }

        item {
            HorizontalDivider()
            Text("New group", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(newGroupName, { newGroupName = it }, Modifier.fillMaxWidth(), label = { Text("Group name") }, singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(leaderWins, { leaderWins = it })
                Text("My edits win conflicts (leader mode)")
            }
            Button(onClick = { lab.createGroup(newGroupName.trim(), leaderWins); newGroupName = "" }) { Text("Create group") }
        }

        items(groups, key = { it.id }) { g ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(g.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        (if (g.leaderIsMe) "You are leader" else "Member") + if (g.leaderWins) " · leader edits win" else " · latest edit wins",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Edits seen: ${g.versions}", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    g.expenses.forEach { e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (e.deleted) "🗑 ${e.title}" else e.title,
                                Modifier.weight(1f),
                                color = if (e.deleted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
                            )
                            Text(CurrencyFormatter.format(e.amountMinor))
                            TextButton(onClick = { editing = EditTarget(g.id, e) }) { Text("Edit") }
                            if (!e.deleted) TextButton(onClick = { lab.deleteExpense(g.id, e.id) }) { Text("Delete") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { editing = EditTarget(g.id, null) }) { Text("Add expense") }
                        if (inviting == g.id) {
                            OutlinedButton(onClick = { lab.invitingGroupId.value = null }) { Text("Stop inviting") }
                        } else {
                            OutlinedButton(onClick = { lab.invitingGroupId.value = g.id }) { Text("Invite a phone") }
                        }
                    }
                    if (inviting == g.id) {
                        Text("On the other phone, tap \"Join its group\" next to ${lab.deviceName}.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        item {
            HorizontalDivider()
            Text("Log", style = MaterialTheme.typography.titleMedium)
        }
        items(log) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
        item { Spacer(Modifier.padding(24.dp)) }
    }

    pairing?.let { p ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Compare this code") },
            text = {
                Column {
                    Text(p.code.chunked(3).joinToString(" "), style = MaterialTheme.typography.displaySmall, fontFamily = FontFamily.Monospace)
                    Text(if (p.isHost) "Does the other phone show the same code?" else "Waiting for the other phone to confirm…")
                }
            },
            confirmButton = { if (p.isHost) Button(onClick = { p.answer.complete(true) }) { Text("Codes match") } },
            dismissButton = { if (p.isHost) TextButton(onClick = { p.answer.complete(false) }) { Text("Don't match") } }
        )
    }

    editing?.let { target ->
        ExpenseDialog(
            initial = target.expense,
            onDismiss = { editing = null },
            onSave = { title, minor ->
                lab.saveExpense(target.groupId, target.expense?.id, title, minor)
                editing = null
            }
        )
    }
}

@Composable
private fun ExpenseDialog(initial: LabExpense?, onDismiss: () -> Unit, onSave: (String, Long) -> Unit) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var amount by remember { mutableStateOf(initial?.let { BigDecimal(it.amountMinor).movePointLeft(2).stripTrailingZeros().toPlainString() }.orEmpty()) }
    // Rupees text -> paise; null when not a valid amount with at most 2 decimals.
    val minor = amount.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 && it.scale() <= 2 }?.movePointRight(2)?.toLong()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add expense" else "Edit expense") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(
                    amount, { amount = it }, label = { Text("Amount (₹)") }, singleLine = true,
                    isError = amount.isNotEmpty() && minor == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        },
        confirmButton = { Button(onClick = { onSave(title.trim(), minor!!) }, enabled = title.isNotBlank() && minor != null) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
