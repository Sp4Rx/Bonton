package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "groups")
data class GroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,
    val currencyCode: String,
    val governanceMode: String,
    val treasurerMemberId: String,
    val simplifyDebts: Boolean,
    val syncSecret: String,
    val inviteJoinKey: String,
    val lastCloudServerSeq: Long = 0L,
    val createdAtMillis: Long,
    val updatedAtHlc: String,
    val isArchived: Boolean = false
)

@Entity(
    tableName = "group_members",
    indices = [Index(value = ["groupId"])]
)
data class GroupMemberEntity(
    @PrimaryKey val id: String,
    val groupId: String,
    val displayName: String,
    val avatarColorIndex: Int,
    /** Null means a "Shadow Member" managed locally by the Treasurer without needing the app. */
    val deviceNodeId: String?,
    val role: String,
    val isArchived: Boolean = false,
    val updatedAtHlc: String,
    /** Optional UPI ID (VPA) so friends can pay this member directly, e.g. `priya@okaxis`. */
    val upiId: String? = null
)

@Entity(
    tableName = "expenses",
    indices = [Index(value = ["groupId", "expenseDateMillis"])]
)
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val groupId: String,
    val title: String,
    val category: String,
    val totalAmountMinor: Long,
    val currencyCode: String,
    val expenseDateMillis: Long,
    val notes: String,
    val splitType: String,
    val createdByMemberId: String,
    val isDeleted: Boolean = false,
    val titleHlc: String,
    val amountHlc: String,
    val categoryHlc: String,
    val notesHlc: String,
    val splitsHlc: String,
    val deletedHlc: String,
    val updatedAtHlc: String
)

@Entity(
    tableName = "expense_payers",
    primaryKeys = ["expenseId", "memberId"],
    indices = [Index(value = ["expenseId"])]
)
data class ExpensePayerEntity(
    val expenseId: String,
    val groupId: String,
    val memberId: String,
    val paidAmountMinor: Long
)

@Entity(
    tableName = "expense_shares",
    primaryKeys = ["expenseId", "memberId"],
    indices = [Index(value = ["expenseId"])]
)
data class ExpenseShareEntity(
    val expenseId: String,
    val groupId: String,
    val memberId: String,
    val owedAmountMinor: Long,
    val inputValue: Double
)

@Entity(
    tableName = "settlements",
    indices = [Index(value = ["groupId", "settledAtMillis"])]
)
data class SettlementEntity(
    @PrimaryKey val id: String,
    val groupId: String,
    val fromMemberId: String,
    val toMemberId: String,
    val amountMinor: Long,
    val method: String,
    val note: String,
    val settledAtMillis: Long,
    val isDeleted: Boolean = false,
    val updatedAtHlc: String
)

@Entity(
    tableName = "ledger_ops",
    indices = [
        Index(value = ["groupId", "hlcKey"]),
        Index(value = ["groupId", "syncedToCloud"])
    ]
)
data class LedgerOpEntity(
    @PrimaryKey val opId: String,
    val groupId: String,
    val entityType: String,
    val entityId: String,
    val opType: String,
    val payloadJson: String,
    val hlcPhysicalMs: Long,
    val hlcLogical: Int,
    val nodeId: String,
    val hlcKey: String,
    val authorMemberId: String,
    val syncedToCloud: Boolean = false,
    val cloudServerSeq: Long = 0L
)

@Entity(
    tableName = "conflict_audit_log",
    indices = [Index(value = ["groupId", "resolvedAtMillis"])]
)
data class ConflictAuditEntity(
    @PrimaryKey val id: String,
    val groupId: String,
    val entityType: String,
    val entityId: String,
    val entityLabel: String,
    val fieldName: String,
    val winningValue: String,
    val supersededValue: String,
    val resolutionReason: String,
    val winningNodeId: String,
    val supersededNodeId: String,
    val resolvedAtMillis: Long,
    val isReviewed: Boolean = false
)

@Entity(
    tableName = "sync_peer_state",
    primaryKeys = ["groupId", "peerNodeId"]
)
data class SyncPeerStateEntity(
    val groupId: String,
    val peerNodeId: String,
    val peerName: String,
    val lastTransport: String,
    val lastSyncedHlc: String,
    val lastSyncedAtMillis: Long,
    val totalOpsExchanged: Int
)
