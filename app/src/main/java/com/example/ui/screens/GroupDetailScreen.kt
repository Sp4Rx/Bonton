package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.ConflictAuditEntity
import com.example.data.local.GroupMemberEntity
import com.example.data.local.SettlementEntity
import com.example.data.repository.ExpenseWithDetails
import com.example.data.repository.GroupDetailSnapshot
import com.example.domain.engine.CategorySpend
import com.example.domain.engine.CategorySpending
import com.example.domain.engine.UpiPaymentLink
import com.example.domain.model.CurrencyFormatter
import com.example.domain.model.ExpenseCategory
import com.example.domain.model.GovernanceMode
import com.example.domain.model.SettlementMethod
import com.example.domain.model.SyncTransportType
import com.example.ui.components.AmountText
import com.example.ui.components.EditorialCard
import com.example.ui.components.EncryptedNoticeRow
import com.example.ui.components.MemberAvatar
import com.example.ui.components.SectionHeader
import com.example.ui.components.expenseCategoryIcon
import com.example.ui.theme.LocalOndaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupDetailScreen(
    snapshot: GroupDetailSnapshot,
    onBack: () -> Unit,
    onAddExpenseClick: () -> Unit,
    onEditExpenseClick: (ExpenseWithDetails) -> Unit,
    onDeleteExpense: (String) -> Unit,
    onSettleTransferClick: (fromId: String, toId: String, amountMinor: Long) -> Unit,
    onDeleteSettlement: (String) -> Unit,
    onToggleSimplifyDebts: (Boolean) -> Unit,
    onToggleGovernanceMode: (GovernanceMode) -> Unit,
    onChangeCurrencySymbol: (String) -> Unit,
    onAddMember: (name: String, isShadow: Boolean) -> Unit,
    onOpenMeshSync: () -> Unit,
    onShareSettleCard: () -> Unit,
    onMarkConflictReviewed: (String) -> Unit,
    onRevertConflict: (String) -> Unit,
    onPayViaUpi: (payee: GroupMemberEntity, fromId: String, toId: String, amountMinor: Long) -> Unit = { _, _, _, _ -> },
    onExportCsv: () -> Unit = {}
) {
    val ondaColors = LocalOndaColors.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddMemberDialog by remember { mutableStateOf(false) }
    var newMemberName by remember { mutableStateOf("") }

    val memberById = remember(snapshot.members) { snapshot.members.associateBy { it.id } }
    val currency = snapshot.group.currencyCode
    val isLeaderOnly = snapshot.group.governanceMode == GovernanceMode.TREASURER_LOCKED.name
    val myNetMinor = snapshot.balanceReport.memberBalances[snapshot.localMemberId]?.netMinor ?: 0L
    val activeTransfers = snapshot.balanceReport.activeTransfers(snapshot.group.simplifyDebts)
    val dateFormat = remember { SimpleDateFormat("dd MMM", Locale.getDefault()) }
    val canManageBills = snapshot.canManageBills
    val categorySpend = remember(snapshot.expenses) {
        CategorySpending.breakdown(
            snapshot.expenses.map {
                CategorySpending.Input(it.expense.category, it.expense.totalAmountMinor, it.expense.isDeleted)
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Clean Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("group_detail_back")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = snapshot.group.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append("${snapshot.members.size} ${if (snapshot.members.size == 1) "person" else "people"}")
                        if (isLeaderOnly) append(" · Leader manages bills")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onShareSettleCard,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("group_detail_share_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = stringResource(R.string.cd_share_settle_card),
                    tint = ondaColors.brandTerracotta
                )
            }
        }

        // Clean 3-tab bar
        val tabs = listOf("Bills", "Balances", "Settings")
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.background
        ) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label) },
                    modifier = Modifier.testTag("group_tab_${label.lowercase()}")
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Compact editorial summary banner on Bills & Balances tabs
            if (selectedTab != 2) {
                item {
                    EditorialCard(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentPadding = 18.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Total group spend",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                AmountText(
                                    text = CurrencyFormatter.format(snapshot.balanceReport.totalSpentMinor, currency),
                                    fontSize = 24.sp
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = when {
                                        myNetMinor > 0L -> "You get back"
                                        myNetMinor < 0L -> "You owe"
                                        else -> "Your status"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                AmountText(
                                    text = if (myNetMinor == 0L) "Settled"
                                    else CurrencyFormatter.format(kotlin.math.abs(myNetMinor), currency),
                                    color = when {
                                        myNetMinor > 0L -> ondaColors.owedMint
                                        myNetMinor < 0L -> ondaColors.debtCoral
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    fontSize = 20.sp
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                onClick = onOpenMeshSync,
                                color = ondaColors.brandTerracottaContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .testTag("group_detail_sync_nearby")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.WifiTethering,
                                        contentDescription = null,
                                        tint = ondaColors.brandTerracotta,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Sync Nearby",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ondaColors.brandTerracotta
                                    )
                                }
                            }

                            Surface(
                                onClick = onShareSettleCard,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .testTag("group_detail_share_summary")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Share,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Share Summary",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            when (selectedTab) {
                // TAB 0: BILLS
                0 -> {
                    if (!canManageBills) {
                        item {
                            EditorialCard(
                                containerColor = ondaColors.brandTerracottaContainer,
                                contentPadding = 16.dp
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Lock,
                                        contentDescription = null,
                                        tint = ondaColors.brandTerracotta,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "${snapshot.leaderDisplayName} manages bills in this group. You can still view bills, record payments and sync.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.testTag("group_leader_only_banner")
                                    )
                                }
                            }
                        }
                    }
                    if (snapshot.expenses.isEmpty() && snapshot.settlements.isEmpty()) {
                        item {
                            EditorialCard(contentPadding = 22.dp) {
                                Text(
                                    text = "No bills added yet",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Add chai, petrol, hotel stays, or groceries — even when you have zero mobile signal.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (canManageBills) {
                                    Spacer(modifier = Modifier.height(14.dp))
                                    Button(
                                        onClick = onAddExpenseClick,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Add First Bill")
                                    }
                                }
                            }
                        }
                    } else {
                        if (categorySpend.size > 1) {
                            item {
                                SpendingBreakdownCard(categorySpend = categorySpend, currency = currency)
                            }
                        }
                        if (snapshot.expenses.isNotEmpty()) {
                            item { SectionHeader(title = "Shared bills") }
                            items(snapshot.expenses, key = { it.expense.id }) { item ->
                                ExpenseRowCard(
                                    item = item,
                                    memberById = memberById,
                                    currency = currency,
                                    dateText = dateFormat.format(Date(item.expense.expenseDateMillis)),
                                    canEdit = canManageBills,
                                    onEdit = { onEditExpenseClick(item) },
                                    onDelete = { onDeleteExpense(item.expense.id) }
                                )
                            }
                        }
                        if (snapshot.settlements.isNotEmpty()) {
                            item { SectionHeader(title = "Payments recorded") }
                            items(snapshot.settlements, key = { it.id }) { settlement ->
                                SettlementRowCard(
                                    settlement = settlement,
                                    memberById = memberById,
                                    currency = currency,
                                    dateText = dateFormat.format(Date(settlement.settledAtMillis)),
                                    onDelete = { onDeleteSettlement(settlement.id) }
                                )
                            }
                        }
                    }
                }

                // TAB 1: BALANCES & SETTLE UP
                1 -> {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, ondaColors.subtleBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Fewest payments",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "Combine debts so fewer UPI transfers are needed",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = snapshot.group.simplifyDebts,
                                    onCheckedChange = onToggleSimplifyDebts,
                                    modifier = Modifier.testTag("group_simplify_debts_switch")
                                )
                            }
                        }
                    }

                    if (activeTransfers.isEmpty()) {
                        item {
                            EditorialCard(contentPadding = 22.dp) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.img_onda_all_settled_1796499624311),
                                        contentDescription = stringResource(R.string.cd_all_settled_art),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(150.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                    )
                                    Text(
                                        text = "Everyone is all settled up!",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = ondaColors.owedMint
                                    )
                                    Text(
                                        text = "Nobody owes anything in ${snapshot.group.name}.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        item { SectionHeader(title = "Who pays whom") }
                        items(
                            activeTransfers,
                            key = { "${it.fromMemberId}_${it.toMemberId}" }
                        ) { transfer ->
                            val from = memberById[transfer.fromMemberId]
                            val to = memberById[transfer.toMemberId]
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(20.dp),
                                border = BorderStroke(1.dp, ondaColors.subtleBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    MemberAvatar(
                                        name = from?.displayName ?: "?",
                                        colorIndex = from?.avatarColorIndex ?: 0,
                                        size = 36.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = from?.displayName ?: "Friend",
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                                contentDescription = "pays",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = to?.displayName ?: "Friend",
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                        }
                                        AmountText(
                                            text = CurrencyFormatter.format(transfer.amountMinor, currency),
                                            color = ondaColors.brandTerracotta,
                                            fontSize = 18.sp
                                        )
                                        val payeeUpi = to?.upiId
                                        val iAmPayer = transfer.fromMemberId == snapshot.localMemberId
                                        if (iAmPayer && to != null && !payeeUpi.isNullOrBlank() &&
                                            UpiPaymentLink.isValidVpa(payeeUpi) && currency == "INR"
                                        ) {
                                            TextButton(
                                                onClick = {
                                                    onPayViaUpi(to, transfer.fromMemberId, transfer.toMemberId, transfer.amountMinor)
                                                },
                                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                                                modifier = Modifier
                                                    .height(32.dp)
                                                    .testTag("pay_upi_${transfer.fromMemberId}_${transfer.toMemberId}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.CurrencyRupee,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Pay via UPI", style = MaterialTheme.typography.labelLarge)
                                            }
                                        }
                                    }
                                    Button(
                                        onClick = {
                                            onSettleTransferClick(
                                                transfer.fromMemberId,
                                                transfer.toMemberId,
                                                transfer.amountMinor
                                            )
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = ondaColors.owedMint,
                                            contentColor = MaterialTheme.colorScheme.onSecondary
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(42.dp)
                                            .testTag("settle_transfer_${transfer.fromMemberId}_${transfer.toMemberId}")
                                    ) {
                                        Text("Mark Paid")
                                    }
                                }
                            }
                        }
                    }

                    item { SectionHeader(title = "Everyone's balance") }
                    items(snapshot.members, key = { it.id }) { member ->
                        val net = snapshot.balanceReport.memberBalances[member.id]?.netMinor ?: 0L
                        val isShadow = member.deviceNodeId == null
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, ondaColors.subtleBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                MemberAvatar(
                                    name = member.displayName,
                                    colorIndex = member.avatarColorIndex,
                                    size = 38.dp,
                                    isShadow = isShadow
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = member.displayName + if (member.id == snapshot.localMemberId) " (You)" else "",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    if (isShadow) {
                                        Text(
                                            text = "Added by group · hasn't synced app yet",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                AmountText(
                                    text = when {
                                        net > 0L -> "+${CurrencyFormatter.format(net, currency)}"
                                        net < 0L -> "-${CurrencyFormatter.format(-net, currency)}"
                                        else -> "Settled"
                                    },
                                    color = when {
                                        net > 0L -> ondaColors.owedMint
                                        net < 0L -> ondaColors.debtCoral
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }
                }

                // TAB 2: GROUP SETTINGS (People, Solo Leader, Symbolic Currency, Edit History)
                2 -> {
                    item {
                        EditorialCard(contentPadding = 18.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "People in this group",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                TextButton(
                                    onClick = { showAddMemberDialog = true },
                                    modifier = Modifier.testTag("group_add_member_button")
                                ) {
                                    Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add Friend")
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            snapshot.members.forEach { member ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    MemberAvatar(
                                        name = member.displayName,
                                        colorIndex = member.avatarColorIndex,
                                        size = 34.dp,
                                        isShadow = member.deviceNodeId == null
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = member.displayName + if (member.id == snapshot.localMemberId) " (You)" else "",
                                            style = MaterialTheme.typography.bodyLarge
                                        )
                                        if (member.id == snapshot.group.treasurerMemberId && isLeaderOnly) {
                                            Text(
                                                text = "Group Leader",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ondaColors.treasurerAmber
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Export ledger as CSV (opens in Excel / Google Sheets)
                    item {
                        OutlinedButton(
                            onClick = onExportCsv,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("group_export_csv")
                        ) {
                            Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Export bills as spreadsheet (CSV)")
                        }
                    }

                    // Single-person management toggle
                    item {
                        EditorialCard(contentPadding = 18.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Only one person manages bills",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "When enabled, the Group Leader's edits always take priority during offline sync.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Switch(
                                    checked = isLeaderOnly,
                                    enabled = canManageBills,
                                    onCheckedChange = { checked ->
                                        onToggleGovernanceMode(
                                            if (checked) GovernanceMode.TREASURER_LOCKED else GovernanceMode.COLLABORATIVE
                                        )
                                    },
                                    modifier = Modifier.testTag("group_leader_mode_switch")
                                )
                            }
                        }
                    }

                    // Symbolic Currency Symbol Picker (ONLY in Group Settings!)
                    item {
                        EditorialCard(contentPadding = 18.dp) {
                            Text(
                                text = "Group currency symbol",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Changes the symbol only — numbers are never converted, so there are no exchange-rate surprises. Everyone in this group follows it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CurrencyFormatter.supportedCurrencies.forEach { spec ->
                                    FilterChip(
                                        selected = currency.equals(spec.code, ignoreCase = true),
                                        onClick = { onChangeCurrencySymbol(spec.code) },
                                        label = { Text("${spec.symbol.trim()} ${spec.code}") },
                                        modifier = Modifier.testTag("group_currency_${spec.code.lowercase()}")
                                    )
                                }
                            }
                        }
                    }

                    // Privacy notice
                    item {
                        EditorialCard(contentPadding = 18.dp) {
                            EncryptedNoticeRow("End-to-end encrypted group")
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Every bill in ${snapshot.group.name} is locked with a private group key before syncing nearby or backing up online.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Overlapping Offline Edit History (layman conflict audit)
                    if (snapshot.conflicts.isNotEmpty()) {
                        item { SectionHeader(title = "Overlapping offline edits") }
                        items(snapshot.conflicts, key = { it.id }) { conflict ->
                            ConflictHistoryCard(
                                conflict = conflict,
                                onKeep = { onMarkConflictReviewed(conflict.id) },
                                onRestore = { onRevertConflict(conflict.id) }
                            )
                        }
                    }

                    // Recent Syncs
                    if (snapshot.syncPeers.isNotEmpty()) {
                        item { SectionHeader(title = "Recent syncs") }
                        items(snapshot.syncPeers, key = { "${it.groupId}_${it.peerNodeId}" }) { peer ->
                            val transportLabel = SyncTransportType.entries
                                .firstOrNull { it.name == peer.lastTransport }?.label ?: "Nearby"
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, ondaColors.subtleBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.History,
                                            contentDescription = null,
                                            tint = ondaColors.owedMint,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column {
                                            Text(
                                                text = peer.peerName,
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Text(
                                                text = "$transportLabel · ${dateFormat.format(Date(peer.lastSyncedAtMillis))}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${peer.totalOpsExchanged} updates",
                                        style = MaterialTheme.typography.labelMedium,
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

    if (showAddMemberDialog) {
        AlertDialog(
            onDismissRequest = { showAddMemberDialog = false },
            title = { Text("Add a friend") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Add anyone to split bills with. If they join later with the same name, their phone links automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = newMemberName,
                        onValueChange = { newMemberName = it },
                        label = { Text("Friend's name") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_member_dialog_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newMemberName.isNotBlank()) {
                            onAddMember(newMemberName.trim(), true)
                            newMemberName = ""
                            showAddMemberDialog = false
                        }
                    },
                    modifier = Modifier.testTag("add_member_dialog_confirm")
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddMemberDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ExpenseRowCard(
    item: ExpenseWithDetails,
    memberById: Map<String, GroupMemberEntity>,
    currency: String,
    dateText: String,
    canEdit: Boolean = true,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val ondaColors = LocalOndaColors.current
    val payerSummary = when {
        item.payers.isEmpty() -> "Paid"
        item.payers.size == 1 -> "Paid by ${memberById[item.payers.first().memberId]?.displayName ?: "Friend"}"
        else -> "Paid by ${item.payers.size} people"
    }

    Surface(
        onClick = { if (canEdit) onEdit() },
        enabled = canEdit,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, ondaColors.subtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("expense_card_${item.expense.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = expenseCategoryIcon(item.expense.category),
                    contentDescription = item.expense.title,
                    tint = ondaColors.brandTerracotta,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.expense.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$payerSummary · $dateText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                AmountText(
                    text = CurrencyFormatter.format(item.expense.totalAmountMinor, currency),
                    fontSize = 16.sp
                )
                if (canEdit) Row {
                    IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Edit bill",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Delete bill",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettlementRowCard(
    settlement: SettlementEntity,
    memberById: Map<String, GroupMemberEntity>,
    currency: String,
    dateText: String,
    onDelete: () -> Unit
) {
    val ondaColors = LocalOndaColors.current
    val fromName = memberById[settlement.fromMemberId]?.displayName ?: "Friend"
    val toName = memberById[settlement.toMemberId]?.displayName ?: "Friend"
    val methodLabel = SettlementMethod.entries
        .firstOrNull { it.name == settlement.method }?.label ?: "Payment"

    Surface(
        color = ondaColors.owedMintContainer.copy(alpha = 0.45f),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, ondaColors.owedMint.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = ondaColors.owedMint,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$fromName paid $toName",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = "$methodLabel · $dateText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AmountText(
                text = CurrencyFormatter.format(settlement.amountMinor, currency),
                color = ondaColors.owedMint,
                fontSize = 15.sp
            )
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Remove payment",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun ConflictHistoryCard(
    conflict: ConflictAuditEntity,
    onKeep: () -> Unit,
    onRestore: () -> Unit
) {
    val ondaColors = LocalOndaColors.current
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, ondaColors.treasurerAmber.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Two edits happened offline on \"${conflict.entityLabel}\"",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Kept: ${conflict.winningValue}\nReplaced: ${conflict.supersededValue}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!conflict.isReviewed) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onRestore,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(40.dp)
                    ) {
                        Icon(Icons.Filled.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restore old")
                    }
                    TextButton(
                        onClick = onKeep,
                        modifier = Modifier.height(40.dp)
                    ) {
                        Text("Looks good")
                    }
                }
            }
        }
    }
}

@Composable
private fun SpendingBreakdownCard(categorySpend: List<CategorySpend>, currency: String) {
    val ondaColors = LocalOndaColors.current
    EditorialCard(contentPadding = 18.dp, modifier = Modifier.testTag("group_spending_breakdown")) {
        Text(text = "Where the money went", style = MaterialTheme.typography.titleSmall)
        Spacer(modifier = Modifier.height(10.dp))
        categorySpend.take(6).forEach { spend ->
            val label = runCatching { ExpenseCategory.valueOf(spend.category).label }.getOrDefault(spend.category)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$label · ${spend.billCount}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = CurrencyFormatter.format(spend.totalMinor, currency),
                    style = MaterialTheme.typography.labelLarge
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { spend.fraction },
                color = ondaColors.brandTerracotta,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
