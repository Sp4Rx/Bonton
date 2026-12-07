package com.example.ui.screens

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.VaultPreferences
import com.example.data.repository.GroupSummaryUi
import com.example.domain.model.CurrencyFormatter
import com.example.domain.model.GovernanceMode
import com.example.ui.components.AmountText
import com.example.ui.components.EditorialCard
import com.example.ui.components.groupCategoryIcon
import com.example.ui.theme.LocalOndaColors

private enum class GroupFilter(val label: String) {
    ALL("All"),
    OWED_TO_ME("You get back"),
    I_OWE("You owe"),
    LEADER("Leader")
}

@Composable
fun DashboardScreen(
    preferences: VaultPreferences,
    groups: List<GroupSummaryUi>,
    unsyncedCloudOps: Int,
    onOpenGroup: (String) -> Unit,
    onCreateGroupClick: () -> Unit,
    onOpenMeshTab: () -> Unit,
    onOpenCloudTab: () -> Unit
) {
    val ondaColors = LocalOndaColors.current
    var selectedFilter by remember { mutableStateOf(GroupFilter.ALL) }

    val totalNetMinor = remember(groups) { groups.sumOf { it.myNetBalanceMinor } }
    val totalOwedToMe = remember(groups) { groups.filter { it.myNetBalanceMinor > 0L }.sumOf { it.myNetBalanceMinor } }
    val totalIOwe = remember(groups) { groups.filter { it.myNetBalanceMinor < 0L }.sumOf { -it.myNetBalanceMinor } }
    val primaryCurrency = groups.firstOrNull()?.group?.currencyCode ?: CurrencyFormatter.DEFAULT_CURRENCY_CODE

    val filteredGroups = remember(groups, selectedFilter) {
        when (selectedFilter) {
            GroupFilter.ALL -> groups
            GroupFilter.OWED_TO_ME -> groups.filter { it.myNetBalanceMinor > 0L }
            GroupFilter.I_OWE -> groups.filter { it.myNetBalanceMinor < 0L }
            GroupFilter.LEADER -> groups.filter {
                it.group.governanceMode == GovernanceMode.TREASURER_LOCKED.name
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Clean, uncluttered editorial greeting
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Hi, ${preferences.displayName.ifBlank { "there" }}",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (groups.isEmpty()) "Ready for your next trip or flat split"
                        else "${groups.size} active ${if (groups.size == 1) "group" else "groups"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Quiet lock indicator (no loud badge clutter)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "End-to-end encrypted",
                        tint = ondaColors.owedMint,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Private",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Warm Editorial Hero Balance Card
        item {
            EditorialCard(
                containerColor = MaterialTheme.colorScheme.surface,
                contentPadding = 22.dp,
                modifier = Modifier.testTag("dashboard_hero_balance_card")
            ) {
                val netLabel = when {
                    totalNetMinor > 0L -> "Overall, you get back"
                    totalNetMinor < 0L -> "Overall, you owe"
                    else -> "Overall balance"
                }
                val netColor = when {
                    totalNetMinor > 0L -> ondaColors.owedMint
                    totalNetMinor < 0L -> ondaColors.debtCoral
                    else -> MaterialTheme.colorScheme.onSurface
                }

                Text(
                    text = netLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                AmountText(
                    text = if (totalNetMinor == 0L) "All settled up"
                    else CurrencyFormatter.format(kotlin.math.abs(totalNetMinor), primaryCurrency),
                    color = netColor,
                    fontSize = if (totalNetMinor == 0L) 28.sp else 38.sp
                )

                if (totalOwedToMe > 0L || totalIOwe > 0L) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = ondaColors.subtleBorder)
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "You get back",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            AmountText(
                                text = CurrencyFormatter.format(totalOwedToMe, primaryCurrency),
                                color = ondaColors.owedMint,
                                fontSize = 18.sp
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "You owe",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            AmountText(
                                text = CurrencyFormatter.format(totalIOwe, primaryCurrency),
                                color = ondaColors.debtCoral,
                                fontSize = 18.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        onClick = onOpenMeshTab,
                        color = ondaColors.brandTerracottaContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("dashboard_quick_mesh_button")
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
                                modifier = Modifier.size(18.dp)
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
                        onClick = onOpenCloudTab,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("dashboard_quick_cloud_button")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudQueue,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (unsyncedCloudOps > 0 && preferences.cloudflareWorkerUrl.isNotBlank()) {
                                    "Backup ($unsyncedCloudOps)"
                                } else {
                                    "Backup"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Filter chips (only when user has multiple groups)
        if (groups.size > 1) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(GroupFilter.entries) { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter.label) },
                            modifier = Modifier.testTag("dashboard_filter_${filter.name.lowercase()}")
                        )
                    }
                }
            }
        }

        // Groups List or Empty State
        if (groups.isEmpty()) {
            item {
                EditorialCard(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentPadding = 24.dp
                ) {
                    Text(
                        text = "No groups yet",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Start a group for your Goa trip, flatmates, or weekend outing — or sync with a friend next to you.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onCreateGroupClick,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("dashboard_empty_create_group")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Create Group")
                        }
                        OutlinedButton(
                            onClick = onOpenMeshTab,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("dashboard_empty_join_nearby")
                        ) {
                            Text("Join Nearby")
                        }
                    }
                }
            }
        } else if (filteredGroups.isEmpty()) {
            item {
                Text(
                    text = "No groups match this filter.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        } else {
            items(filteredGroups, key = { it.group.id }) { summary ->
                GroupRowCard(
                    summary = summary,
                    onClick = { onOpenGroup(summary.group.id) }
                )
            }
        }
    }
}

@Composable
private fun GroupRowCard(
    summary: GroupSummaryUi,
    onClick: () -> Unit
) {
    val ondaColors = LocalOndaColors.current
    val isLeaderOnly = summary.group.governanceMode == GovernanceMode.TREASURER_LOCKED.name

    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, ondaColors.subtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("group_card_${summary.group.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(
                        if (isLeaderOnly) ondaColors.treasurerAmberContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = groupCategoryIcon(summary.group.category),
                    contentDescription = summary.group.name,
                    tint = if (isLeaderOnly) ondaColors.treasurerAmber else ondaColors.brandTerracotta,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = summary.group.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = buildString {
                    append("${summary.memberCount} ${if (summary.memberCount == 1) "person" else "people"}")
                    if (isLeaderOnly) append(" · Managed by leader")
                    if (summary.unreviewedConflictCount > 0) {
                        append(" · ${summary.unreviewedConflictCount} edit note")
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                when {
                    summary.myNetBalanceMinor > 0L -> {
                        Text(
                            text = "you get",
                            style = MaterialTheme.typography.labelSmall,
                            color = ondaColors.owedMint
                        )
                        AmountText(
                            text = CurrencyFormatter.format(summary.myNetBalanceMinor, summary.group.currencyCode),
                            color = ondaColors.owedMint,
                            fontSize = 17.sp
                        )
                    }
                    summary.myNetBalanceMinor < 0L -> {
                        Text(
                            text = "you owe",
                            style = MaterialTheme.typography.labelSmall,
                            color = ondaColors.debtCoral
                        )
                        AmountText(
                            text = CurrencyFormatter.format(-summary.myNetBalanceMinor, summary.group.currencyCode),
                            color = ondaColors.debtCoral,
                            fontSize = 17.sp
                        )
                    }
                    else -> {
                        Text(
                            text = "Settled",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
