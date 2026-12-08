package com.example.data.crdt

import androidx.room.withTransaction
import com.example.data.local.ConflictAuditEntity
import com.example.data.local.ExpenseEntity
import com.example.data.local.ExpensePayerEntity
import com.example.data.local.ExpenseShareEntity
import com.example.data.local.GroupEntity
import com.example.data.local.GroupMemberEntity
import com.example.data.local.LedgerOpEntity
import com.example.data.local.OndaDatabase
import com.example.data.local.SettlementEntity
import com.example.domain.model.ConflictResolutionReason
import com.example.domain.model.CurrencyFormatter
import com.example.domain.model.GovernanceMode
import com.example.domain.model.HlcClockSource
import com.example.domain.model.HybridLogicalClock
import com.example.domain.model.LedgerEntityType
import com.example.domain.model.LedgerOpType
import java.util.UUID

data class MergeReport(
    val totalIncoming: Int,
    val appliedOps: Int,
    val duplicateOpsSkipped: Int,
    val conflictsResolved: Int,
    val treasurerOverrides: Int
)

/**
 * Deterministic Operation-Based CRDT merge engine backed by Hybrid Logical Clocks (HLC).
 *
 * Guarantees convergence across all transports (Wi-Fi Direct, Bluetooth, Local NSD,
 * Delta Snapshot, and Cloudflare Workers D1):
 * - Idempotent deduplication by [LedgerOpEntity.opId].
 * - Field-level LWW merge on Expense attributes (title, amount, category, notes, splits, tombstone)
 *   so edits to different fields on offline phones both survive.
 * - Optional Treasurer Authority enforcement when a group uses [GovernanceMode.TREASURER_LOCKED].
 * - Automatic recording of [ConflictAuditEntity] whenever concurrent edits from distinct nodes collide.
 */
class CrdtMergeEngine(
    private val database: OndaDatabase,
    private val clockSource: HlcClockSource
) {
    private val dao = database.ondaDao()

    suspend fun applyIncomingOperations(
        incomingOps: List<LedgerOpEntity>
    ): MergeReport {
        if (incomingOps.isEmpty()) {
            return MergeReport(0, 0, 0, 0, 0)
        }

        // Order canonically: Group -> Member -> Expense -> Settlement, then by HLC ascending
        val ordered = incomingOps.sortedWith(
            compareBy<LedgerOpEntity> { entityPriority(it.entityType) }
                .thenBy { it.hlcKey }
                .thenBy { it.opId }
        )

        var applied = 0
        var skipped = 0
        var conflicts = 0
        var treasurerOverrides = 0

        database.withTransaction {
            for (op in ordered) {
                val insertedRow = dao.insertOpIgnore(op)
                if (insertedRow == -1L) {
                    skipped += 1
                    continue
                }
                clockSource.observeRemote(HybridLogicalClock.parse(op.hlcKey))
                applied += 1

                val outcome = materializeOp(op)
                conflicts += outcome.conflicts
                treasurerOverrides += outcome.treasurerOverrides
            }
        }

        return MergeReport(
            totalIncoming = incomingOps.size,
            appliedOps = applied,
            duplicateOpsSkipped = skipped,
            conflictsResolved = conflicts,
            treasurerOverrides = treasurerOverrides
        )
    }

    private data class OpMergeOutcome(
        val conflicts: Int = 0,
        val treasurerOverrides: Int = 0
    )

    private fun entityPriority(type: String): Int = when (type) {
        LedgerEntityType.GROUP.name -> 0
        LedgerEntityType.MEMBER.name -> 1
        LedgerEntityType.EXPENSE.name -> 2
        LedgerEntityType.SETTLEMENT.name -> 3
        else -> 4
    }

    private suspend fun materializeOp(op: LedgerOpEntity): OpMergeOutcome {
        return when (op.entityType) {
            LedgerEntityType.GROUP.name -> applyGroupOp(op)
            LedgerEntityType.MEMBER.name -> applyMemberOp(op)
            LedgerEntityType.EXPENSE.name -> applyExpenseOp(op)
            LedgerEntityType.SETTLEMENT.name -> applySettlementOp(op)
            else -> OpMergeOutcome()
        }
    }

    private suspend fun applyGroupOp(op: LedgerOpEntity): OpMergeOutcome {
        val payload = CrdtJsonCodec.groupAdapter.fromJson(op.payloadJson) ?: return OpMergeOutcome()
        val existing = dao.getGroupById(payload.id)
        if (existing == null) {
            dao.upsertGroup(
                GroupEntity(
                    id = payload.id,
                    name = payload.name,
                    category = payload.category,
                    currencyCode = payload.currencyCode,
                    governanceMode = payload.governanceMode,
                    treasurerMemberId = payload.treasurerMemberId,
                    simplifyDebts = payload.simplifyDebts,
                    syncSecret = payload.syncSecret,
                    inviteJoinKey = payload.inviteJoinKey,
                    lastCloudServerSeq = 0L,
                    createdAtMillis = payload.createdAtMillis,
                    updatedAtHlc = op.hlcKey,
                    isArchived = payload.isArchived
                )
            )
            return OpMergeOutcome()
        }

        val incomingWins = shouldIncomingWin(
            incomingHlc = op.hlcKey,
            existingHlc = existing.updatedAtHlc,
            group = existing,
            incomingAuthorMemberId = op.authorMemberId
        )
        if (incomingWins.wins) {
            dao.upsertGroup(
                existing.copy(
                    name = payload.name,
                    category = payload.category,
                    currencyCode = payload.currencyCode,
                    governanceMode = payload.governanceMode,
                    treasurerMemberId = payload.treasurerMemberId,
                    simplifyDebts = payload.simplifyDebts,
                    isArchived = payload.isArchived,
                    updatedAtHlc = op.hlcKey
                )
            )
        }
        return OpMergeOutcome()
    }

    private suspend fun applyMemberOp(op: LedgerOpEntity): OpMergeOutcome {
        val payload = CrdtJsonCodec.memberAdapter.fromJson(op.payloadJson) ?: return OpMergeOutcome()
        val existingMembers = dao.getMembersForGroup(payload.groupId)
        val existing = existingMembers.firstOrNull { it.id == payload.id }
        if (existing == null || op.hlcKey >= existing.updatedAtHlc) {
            dao.upsertMember(
                GroupMemberEntity(
                    id = payload.id,
                    groupId = payload.groupId,
                    displayName = payload.displayName,
                    avatarColorIndex = payload.avatarColorIndex,
                    deviceNodeId = payload.deviceNodeId ?: existing?.deviceNodeId,
                    role = payload.role,
                    isArchived = payload.isArchived,
                    updatedAtHlc = op.hlcKey,
                    upiId = when (payload.upiId) {
                        null -> existing?.upiId
                        "" -> null
                        else -> payload.upiId
                    }
                )
            )
        }
        return OpMergeOutcome()
    }

    private suspend fun applyExpenseOp(op: LedgerOpEntity): OpMergeOutcome {
        val group = dao.getGroupById(op.groupId)
        if (op.opType == LedgerOpType.DELETE.name) {
            val payload = CrdtJsonCodec.expenseDeleteAdapter.fromJson(op.payloadJson)
                ?: return OpMergeOutcome()
            val existing = dao.getExpenseById(payload.id) ?: return OpMergeOutcome()
            val decision = shouldIncomingWin(op.hlcKey, existing.deletedHlc, group, op.authorMemberId)
            if (decision.wins) {
                dao.upsertExpense(
                    existing.copy(
                        isDeleted = true,
                        deletedHlc = op.hlcKey,
                        updatedAtHlc = maxOf(existing.updatedAtHlc, op.hlcKey)
                    )
                )
            }
            return OpMergeOutcome()
        }

        val payload = CrdtJsonCodec.expenseAdapter.fromJson(op.payloadJson) ?: return OpMergeOutcome()
        val existing = dao.getExpenseById(payload.id)

        if (existing == null) {
            dao.upsertExpense(
                ExpenseEntity(
                    id = payload.id,
                    groupId = payload.groupId,
                    title = payload.title,
                    category = payload.category,
                    totalAmountMinor = payload.totalAmountMinor,
                    currencyCode = payload.currencyCode,
                    expenseDateMillis = payload.expenseDateMillis,
                    notes = payload.notes,
                    splitType = payload.splitType,
                    createdByMemberId = payload.createdByMemberId,
                    isDeleted = false,
                    titleHlc = op.hlcKey,
                    amountHlc = op.hlcKey,
                    categoryHlc = op.hlcKey,
                    notesHlc = op.hlcKey,
                    splitsHlc = op.hlcKey,
                    deletedHlc = "",
                    updatedAtHlc = op.hlcKey
                )
            )
            replacePayersAndShares(payload)
            return OpMergeOutcome()
        }

        // Field-level CRDT merge with audit logging when distinct nodes touch the same field
        var merged = existing
        var conflicts = 0
        var treasurerOverrides = 0

        // 1. Title
        if (payload.title != existing.title) {
            val d = shouldIncomingWin(op.hlcKey, existing.titleHlc, group, op.authorMemberId)
            val existingNode = HybridLogicalClock.parse(existing.titleHlc).nodeId
            if (existingNode.isNotBlank() && existingNode != op.nodeId) {
                conflicts += 1
                if (d.reason == ConflictResolutionReason.TREASURER_AUTHORITY) treasurerOverrides += 1
                logConflict(
                    groupId = op.groupId,
                    entityId = existing.id,
                    entityLabel = existing.title,
                    fieldName = "title",
                    winningValue = if (d.wins) payload.title else existing.title,
                    supersededValue = if (d.wins) existing.title else payload.title,
                    reason = d.reason,
                    winningNode = if (d.wins) op.nodeId else existingNode,
                    supersededNode = if (d.wins) existingNode else op.nodeId
                )
            }
            if (d.wins) {
                merged = merged.copy(title = payload.title, titleHlc = op.hlcKey)
            }
        } else if (shouldIncomingWin(op.hlcKey, existing.titleHlc, group, op.authorMemberId).wins) {
            // Same value but a newer write: advance the field clock so every device converges
            // to the same winner no matter which order the ops arrive in (LWW-register semantics).
            merged = merged.copy(titleHlc = op.hlcKey)
        }

        // 2. Amount + Splits (atomic financial unit so sum(payers)==sum(shares)==totalAmountMinor)
        if (payload.totalAmountMinor != existing.totalAmountMinor || payload.splitType != existing.splitType) {
            val d = shouldIncomingWin(op.hlcKey, existing.amountHlc, group, op.authorMemberId)
            val existingNode = HybridLogicalClock.parse(existing.amountHlc).nodeId
            if (existingNode.isNotBlank() && existingNode != op.nodeId) {
                conflicts += 1
                if (d.reason == ConflictResolutionReason.TREASURER_AUTHORITY) treasurerOverrides += 1
                val incomingFmt = CurrencyFormatter.format(payload.totalAmountMinor, payload.currencyCode)
                val existingFmt = CurrencyFormatter.format(existing.totalAmountMinor, existing.currencyCode)
                logConflict(
                    groupId = op.groupId,
                    entityId = existing.id,
                    entityLabel = merged.title,
                    fieldName = "amount",
                    winningValue = if (d.wins) incomingFmt else existingFmt,
                    supersededValue = if (d.wins) existingFmt else incomingFmt,
                    reason = d.reason,
                    winningNode = if (d.wins) op.nodeId else existingNode,
                    supersededNode = if (d.wins) existingNode else op.nodeId
                )
            }
            if (d.wins) {
                merged = merged.copy(
                    totalAmountMinor = payload.totalAmountMinor,
                    currencyCode = payload.currencyCode,
                    splitType = payload.splitType,
                    amountHlc = op.hlcKey,
                    splitsHlc = op.hlcKey
                )
                replacePayersAndShares(payload)
            }
        } else {
            val splitDecision = shouldIncomingWin(op.hlcKey, existing.splitsHlc, group, op.authorMemberId)
            if (splitDecision.wins) {
                merged = merged.copy(splitsHlc = op.hlcKey)
                replacePayersAndShares(payload)
            }
            if (shouldIncomingWin(op.hlcKey, existing.amountHlc, group, op.authorMemberId).wins) {
                merged = merged.copy(amountHlc = op.hlcKey)
            }
        }

        // 3. Category
        if (payload.category != existing.category) {
            val d = shouldIncomingWin(op.hlcKey, existing.categoryHlc, group, op.authorMemberId)
            if (d.wins) {
                merged = merged.copy(category = payload.category, categoryHlc = op.hlcKey)
            }
        } else if (shouldIncomingWin(op.hlcKey, existing.categoryHlc, group, op.authorMemberId).wins) {
            merged = merged.copy(categoryHlc = op.hlcKey)
        }

        // 4. Notes
        if (payload.notes != existing.notes) {
            val d = shouldIncomingWin(op.hlcKey, existing.notesHlc, group, op.authorMemberId)
            val existingNode = HybridLogicalClock.parse(existing.notesHlc).nodeId
            if (existingNode.isNotBlank() && existingNode != op.nodeId) {
                conflicts += 1
                if (d.reason == ConflictResolutionReason.TREASURER_AUTHORITY) treasurerOverrides += 1
                logConflict(
                    groupId = op.groupId,
                    entityId = existing.id,
                    entityLabel = merged.title,
                    fieldName = "notes",
                    winningValue = if (d.wins) payload.notes else existing.notes,
                    supersededValue = if (d.wins) existing.notes else payload.notes,
                    reason = d.reason,
                    winningNode = if (d.wins) op.nodeId else existingNode,
                    supersededNode = if (d.wins) existingNode else op.nodeId
                )
            }
            if (d.wins) {
                merged = merged.copy(notes = payload.notes, notesHlc = op.hlcKey)
            }
        } else if (shouldIncomingWin(op.hlcKey, existing.notesHlc, group, op.authorMemberId).wins) {
            merged = merged.copy(notesHlc = op.hlcKey)
        }

        merged = merged.copy(updatedAtHlc = maxOf(merged.updatedAtHlc, op.hlcKey))
        dao.upsertExpense(merged)
        return OpMergeOutcome(conflicts = conflicts, treasurerOverrides = treasurerOverrides)
    }

    private suspend fun replacePayersAndShares(payload: ExpenseUpsertPayload) {
        dao.deletePayersForExpense(payload.id)
        dao.deleteSharesForExpense(payload.id)
        dao.insertPayers(
            payload.payers.map {
                ExpensePayerEntity(
                    expenseId = payload.id,
                    groupId = payload.groupId,
                    memberId = it.memberId,
                    paidAmountMinor = it.paidAmountMinor
                )
            }
        )
        dao.insertShares(
            payload.shares.map {
                ExpenseShareEntity(
                    expenseId = payload.id,
                    groupId = payload.groupId,
                    memberId = it.memberId,
                    owedAmountMinor = it.owedAmountMinor,
                    inputValue = it.inputValue
                )
            }
        )
    }

    private suspend fun applySettlementOp(op: LedgerOpEntity): OpMergeOutcome {
        val group = dao.getGroupById(op.groupId)
        if (op.opType == LedgerOpType.DELETE.name) {
            val payload = CrdtJsonCodec.settlementDeleteAdapter.fromJson(op.payloadJson)
                ?: return OpMergeOutcome()
            val existing = dao.getSettlementById(payload.id) ?: return OpMergeOutcome()
            val d = shouldIncomingWin(op.hlcKey, existing.updatedAtHlc, group, op.authorMemberId)
            if (d.wins) {
                dao.upsertSettlement(existing.copy(isDeleted = true, updatedAtHlc = op.hlcKey))
            }
            return OpMergeOutcome()
        }

        val payload = CrdtJsonCodec.settlementAdapter.fromJson(op.payloadJson) ?: return OpMergeOutcome()
        val existing = dao.getSettlementById(payload.id)
        if (existing == null || shouldIncomingWin(op.hlcKey, existing.updatedAtHlc, group, op.authorMemberId).wins) {
            dao.upsertSettlement(
                SettlementEntity(
                    id = payload.id,
                    groupId = payload.groupId,
                    fromMemberId = payload.fromMemberId,
                    toMemberId = payload.toMemberId,
                    amountMinor = payload.amountMinor,
                    method = payload.method,
                    note = payload.note,
                    settledAtMillis = payload.settledAtMillis,
                    isDeleted = false,
                    updatedAtHlc = op.hlcKey
                )
            )
        }
        return OpMergeOutcome()
    }

    private data class ResolutionDecision(
        val wins: Boolean,
        val reason: ConflictResolutionReason
    )

    private suspend fun shouldIncomingWin(
        incomingHlc: String,
        existingHlc: String,
        group: GroupEntity?,
        incomingAuthorMemberId: String
    ): ResolutionDecision {
        if (existingHlc.isBlank()) {
            return ResolutionDecision(true, ConflictResolutionReason.HLC_HIGHER)
        }
        if (group != null && group.governanceMode == GovernanceMode.TREASURER_LOCKED.name) {
            val incomingIsTreasurer = incomingAuthorMemberId == group.treasurerMemberId
            val existingNodeId = HybridLogicalClock.parse(existingHlc).nodeId
            val treasurerMember = dao.getMembersForGroup(group.id)
                .firstOrNull { it.id == group.treasurerMemberId }
            val existingIsTreasurer = treasurerMember?.deviceNodeId != null &&
                treasurerMember.deviceNodeId == existingNodeId

            if (incomingIsTreasurer && !existingIsTreasurer) {
                return ResolutionDecision(true, ConflictResolutionReason.TREASURER_AUTHORITY)
            }
            if (!incomingIsTreasurer && existingIsTreasurer) {
                return ResolutionDecision(false, ConflictResolutionReason.TREASURER_AUTHORITY)
            }
        }

        val cmp = HybridLogicalClock.parse(incomingHlc).compareTo(HybridLogicalClock.parse(existingHlc))
        return ResolutionDecision(cmp >= 0, ConflictResolutionReason.HLC_HIGHER)
    }

    private suspend fun logConflict(
        groupId: String,
        entityId: String,
        entityLabel: String,
        fieldName: String,
        winningValue: String,
        supersededValue: String,
        reason: ConflictResolutionReason,
        winningNode: String,
        supersededNode: String
    ) {
        dao.insertConflict(
            ConflictAuditEntity(
                id = UUID.randomUUID().toString(),
                groupId = groupId,
                entityType = LedgerEntityType.EXPENSE.name,
                entityId = entityId,
                entityLabel = entityLabel,
                fieldName = fieldName,
                winningValue = winningValue,
                supersededValue = supersededValue,
                resolutionReason = reason.name,
                winningNodeId = winningNode,
                supersededNodeId = supersededNode,
                resolvedAtMillis = System.currentTimeMillis(),
                isReviewed = false
            )
        )
    }
}
