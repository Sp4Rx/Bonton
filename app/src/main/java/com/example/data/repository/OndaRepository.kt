package com.example.data.repository

import com.example.data.crdt.CrdtJsonCodec
import com.example.data.crdt.CrdtMergeEngine
import com.example.data.crdt.DeltaEnvelope
import com.example.data.crdt.ExpenseDeletePayload
import com.example.data.crdt.ExpenseUpsertPayload
import com.example.data.crdt.GroupUpsertPayload
import com.example.data.crdt.MemberUpsertPayload
import com.example.data.crdt.MergeReport
import com.example.data.crdt.PayerWireDto
import com.example.data.crdt.SettlementDeletePayload
import com.example.data.crdt.SettlementUpsertPayload
import com.example.data.crdt.ShareWireDto
import com.example.data.local.ConflictAuditEntity
import com.example.data.local.ExpenseEntity
import com.example.data.local.ExpensePayerEntity
import com.example.data.local.ExpenseShareEntity
import com.example.data.local.GroupEntity
import com.example.data.local.GroupMemberEntity
import com.example.data.local.LedgerOpEntity
import com.example.data.local.OndaDatabase
import com.example.data.local.SettlementEntity
import com.example.data.local.SyncPeerStateEntity
import com.example.data.local.VaultPreferencesStore
import com.example.domain.engine.BillPermissions
import com.example.domain.engine.ComputedShare
import com.example.domain.engine.CsvExpenseRow
import com.example.domain.engine.CsvSettlementRow
import com.example.domain.engine.LedgerCsvExporter
import com.example.domain.engine.PermissionMember
import com.example.domain.engine.UpiPaymentLink
import com.example.domain.engine.DebtSimplifier
import com.example.domain.engine.GroupBalanceReport
import com.example.domain.engine.LedgerExpenseInput
import com.example.domain.engine.LedgerSettlementInput
import com.example.domain.model.CurrencyFormatter
import com.example.domain.model.ExpenseCategory
import com.example.domain.model.GovernanceMode
import com.example.domain.model.GroupCategory
import com.example.domain.model.HlcClockSource
import com.example.domain.model.LedgerEntityType
import com.example.domain.model.LedgerOpType
import com.example.domain.model.MemberRole
import com.example.domain.model.SettlementMethod
import com.example.domain.model.SplitType
import com.example.domain.model.SyncTransportType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.security.SecureRandom
import java.util.UUID

data class ExpenseWithDetails(
    val expense: ExpenseEntity,
    val payers: List<ExpensePayerEntity>,
    val shares: List<ExpenseShareEntity>
)

data class GroupSummaryUi(
    val group: GroupEntity,
    val memberCount: Int,
    val shadowMemberCount: Int,
    val totalSpentMinor: Long,
    val myNetBalanceMinor: Long,
    val openTransferCount: Int,
    val unreviewedConflictCount: Int,
    val isCurrentUserTreasurer: Boolean
)

data class GroupDetailSnapshot(
    val group: GroupEntity,
    val members: List<GroupMemberEntity>,
    val expenses: List<ExpenseWithDetails>,
    val settlements: List<SettlementEntity>,
    val balanceReport: GroupBalanceReport,
    val conflicts: List<ConflictAuditEntity>,
    val syncPeers: List<SyncPeerStateEntity>,
    val unsyncedCloudOps: Int,
    val totalOpsCount: Int,
    val localMemberId: String?,
    val isLocalUserTreasurer: Boolean,
    /** False on non-leader phones when the group uses "Only one person manages bills". */
    val canManageBills: Boolean = true,
    val leaderDisplayName: String = ""
)

/** Thrown when a non-leader phone tries to change bills in a leader-managed group. */
class BillEditNotAllowedException(leaderName: String) :
    IllegalStateException("Only $leaderName can add or change bills in this group")

class OndaRepository(
    private val database: OndaDatabase,
    private val preferencesStore: VaultPreferencesStore,
    private val clockSource: HlcClockSource,
    private val mergeEngine: CrdtMergeEngine
) {
    private val dao = database.ondaDao()
    private val secureRandom = SecureRandom()

    val preferencesFlow = preferencesStore.preferencesFlow
    val totalUnsyncedCloudOpsFlow: Flow<Int> = dao.observeTotalUnsyncedCloudOpCount()
    val allConflictsFlow: Flow<List<ConflictAuditEntity>> = dao.observeAllConflicts()
    val allSyncPeersFlow: Flow<List<SyncPeerStateEntity>> = dao.observeAllSyncPeers()

    fun observeDashboardGroups(): Flow<List<GroupSummaryUi>> {
        val baseFlow = combine(
            dao.observeGroups(),
            dao.observeAllMembers(),
            dao.observeAllActiveExpenses(),
            dao.observeAllPayers(),
            dao.observeAllShares()
        ) { groups, members, expenses, payers, shares ->
            DashboardIntermediate(groups, members, expenses, payers, shares)
        }

        return combine(
            baseFlow,
            dao.observeAllActiveSettlements(),
            dao.observeAllConflicts(),
            preferencesStore.preferencesFlow
        ) { base, settlements, conflicts, prefs ->
            val membersByGroup = base.members.groupBy { it.groupId }
            val expensesByGroup = base.expenses.groupBy { it.groupId }
            val payersByExpense = base.payers.groupBy { it.expenseId }
            val sharesByExpense = base.shares.groupBy { it.expenseId }
            val settlementsByGroup = settlements.groupBy { it.groupId }
            val conflictsByGroup = conflicts.groupBy { it.groupId }

            base.groups.map { group ->
                val gMembers = membersByGroup[group.id].orEmpty()
                val gExpenses = expensesByGroup[group.id].orEmpty()
                val gSettlements = settlementsByGroup[group.id].orEmpty()
                val gConflicts = conflictsByGroup[group.id].orEmpty()

                val report = DebtSimplifier.computeReport(
                    memberIds = gMembers.map { it.id },
                    expenses = gExpenses.map { exp ->
                        LedgerExpenseInput(
                            expenseId = exp.id,
                            isDeleted = exp.isDeleted,
                            payers = payersByExpense[exp.id].orEmpty().map { it.memberId to it.paidAmountMinor },
                            shares = sharesByExpense[exp.id].orEmpty().map { it.memberId to it.owedAmountMinor }
                        )
                    },
                    settlements = gSettlements.map { s ->
                        LedgerSettlementInput(
                            settlementId = s.id,
                            isDeleted = s.isDeleted,
                            fromMemberId = s.fromMemberId,
                            toMemberId = s.toMemberId,
                            amountMinor = s.amountMinor
                        )
                    }
                )

                val myMember = gMembers.firstOrNull {
                    it.deviceNodeId != null && it.deviceNodeId == prefs.deviceNodeId
                } ?: gMembers.firstOrNull { it.id == group.treasurerMemberId }

                val myNet = myMember?.let { report.memberBalances[it.id]?.netMinor } ?: 0L
                val activeTransfers = report.activeTransfers(group.simplifyDebts)

                GroupSummaryUi(
                    group = group,
                    memberCount = gMembers.size,
                    shadowMemberCount = gMembers.count { it.deviceNodeId == null },
                    totalSpentMinor = report.totalSpentMinor,
                    myNetBalanceMinor = myNet,
                    openTransferCount = activeTransfers.size,
                    unreviewedConflictCount = gConflicts.count { !it.isReviewed },
                    isCurrentUserTreasurer = myMember?.id == group.treasurerMemberId
                )
            }
        }
    }

    private data class DashboardIntermediate(
        val groups: List<GroupEntity>,
        val members: List<GroupMemberEntity>,
        val expenses: List<ExpenseEntity>,
        val payers: List<ExpensePayerEntity>,
        val shares: List<ExpenseShareEntity>
    )

    fun observeGroupDetail(groupId: String): Flow<GroupDetailSnapshot?> {
        val coreFlow = combine(
            dao.observeGroup(groupId),
            dao.observeMembersForGroup(groupId),
            dao.observeExpensesForGroup(groupId),
            dao.observePayersForGroup(groupId),
            dao.observeSharesForGroup(groupId)
        ) { group, members, expenses, payers, shares ->
            GroupCoreIntermediate(group, members, expenses, payers, shares)
        }

        val auxFlow = combine(
            dao.observeSettlementsForGroup(groupId),
            dao.observeConflictsForGroup(groupId),
            dao.observeSyncPeersForGroup(groupId),
            dao.observeGroupUnsyncedCloudOpCount(groupId),
            dao.observeGroupOpCount(groupId)
        ) { settlements, conflicts, peers, unsynced, totalOps ->
            GroupAuxIntermediate(settlements, conflicts, peers, unsynced, totalOps)
        }

        return combine(coreFlow, auxFlow, preferencesStore.preferencesFlow) { core, aux, prefs ->
            val group = core.group ?: return@combine null
            val payersByExp = core.payers.groupBy { it.expenseId }
            val sharesByExp = core.shares.groupBy { it.expenseId }
            val expensesWithDetails = core.expenses.map { exp ->
                ExpenseWithDetails(
                    expense = exp,
                    payers = payersByExp[exp.id].orEmpty(),
                    shares = sharesByExp[exp.id].orEmpty()
                )
            }
            val report = DebtSimplifier.computeReport(
                memberIds = core.members.map { it.id },
                expenses = expensesWithDetails.map { item ->
                    LedgerExpenseInput(
                        expenseId = item.expense.id,
                        isDeleted = item.expense.isDeleted,
                        payers = item.payers.map { it.memberId to it.paidAmountMinor },
                        shares = item.shares.map { it.memberId to it.owedAmountMinor }
                    )
                },
                settlements = aux.settlements.map { s ->
                    LedgerSettlementInput(
                        settlementId = s.id,
                        isDeleted = s.isDeleted,
                        fromMemberId = s.fromMemberId,
                        toMemberId = s.toMemberId,
                        amountMinor = s.amountMinor
                    )
                }
            )
            val localMember = core.members.firstOrNull {
                it.deviceNodeId != null && it.deviceNodeId == prefs.deviceNodeId
            } ?: core.members.firstOrNull { it.id == group.treasurerMemberId }

            GroupDetailSnapshot(
                group = group,
                members = core.members,
                expenses = expensesWithDetails,
                settlements = aux.settlements,
                balanceReport = report,
                conflicts = aux.conflicts,
                syncPeers = aux.peers,
                unsyncedCloudOps = aux.unsynced,
                totalOpsCount = aux.totalOps,
                localMemberId = localMember?.id,
                isLocalUserTreasurer = localMember?.id == group.treasurerMemberId,
                canManageBills = BillPermissions.canManageBills(
                    governanceMode = group.governanceMode,
                    treasurerMemberId = group.treasurerMemberId,
                    members = core.members.map { PermissionMember(it.id, it.deviceNodeId) },
                    localDeviceNodeId = prefs.deviceNodeId
                ),
                leaderDisplayName = core.members.firstOrNull { it.id == group.treasurerMemberId }
                    ?.displayName ?: "the Group Leader"
            )
        }
    }

    private data class GroupCoreIntermediate(
        val group: GroupEntity?,
        val members: List<GroupMemberEntity>,
        val expenses: List<ExpenseEntity>,
        val payers: List<ExpensePayerEntity>,
        val shares: List<ExpenseShareEntity>
    )

    private data class GroupAuxIntermediate(
        val settlements: List<SettlementEntity>,
        val conflicts: List<ConflictAuditEntity>,
        val peers: List<SyncPeerStateEntity>,
        val unsynced: Int,
        val totalOps: Int
    )

    suspend fun createGroup(
        name: String,
        category: GroupCategory,
        currencyCode: String,
        governanceMode: GovernanceMode,
        simplifyDebts: Boolean,
        extraMemberNames: List<String>
    ): String {
        val nodeId = preferencesStore.ensureDeviceNodeId()
        val prefs = preferencesStore.preferencesFlow.first()
        val groupId = UUID.randomUUID().toString()
        val myMemberId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val secret = generateHexSecret(24)
        val joinKey = generateJoinKey()

        val ops = mutableListOf<LedgerOpEntity>()

        val groupHlc = clockSource.nextLocal()
        val groupPayload = GroupUpsertPayload(
            id = groupId,
            name = name.trim(),
            category = category.name,
            currencyCode = currencyCode.uppercase(),
            governanceMode = governanceMode.name,
            treasurerMemberId = myMemberId,
            simplifyDebts = simplifyDebts,
            syncSecret = secret,
            inviteJoinKey = joinKey,
            createdAtMillis = now
        )
        ops += LedgerOpEntity(
            opId = UUID.randomUUID().toString(),
            groupId = groupId,
            entityType = LedgerEntityType.GROUP.name,
            entityId = groupId,
            opType = LedgerOpType.UPSERT.name,
            payloadJson = CrdtJsonCodec.groupAdapter.toJson(groupPayload),
            hlcPhysicalMs = groupHlc.physicalMs,
            hlcLogical = groupHlc.logical,
            nodeId = nodeId,
            hlcKey = groupHlc.toWireString(),
            authorMemberId = myMemberId
        )

        val selfHlc = clockSource.nextLocal()
        val selfPayload = MemberUpsertPayload(
            id = myMemberId,
            groupId = groupId,
            displayName = prefs.displayName.ifBlank { "Me" },
            avatarColorIndex = 0,
            deviceNodeId = nodeId,
            role = MemberRole.TREASURER.name,
            upiId = prefs.upiId.takeIf { UpiPaymentLink.isValidVpa(it) }
        )
        ops += LedgerOpEntity(
            opId = UUID.randomUUID().toString(),
            groupId = groupId,
            entityType = LedgerEntityType.MEMBER.name,
            entityId = myMemberId,
            opType = LedgerOpType.UPSERT.name,
            payloadJson = CrdtJsonCodec.memberAdapter.toJson(selfPayload),
            hlcPhysicalMs = selfHlc.physicalMs,
            hlcLogical = selfHlc.logical,
            nodeId = nodeId,
            hlcKey = selfHlc.toWireString(),
            authorMemberId = myMemberId
        )

        extraMemberNames
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .forEachIndexed { idx, memberName ->
                val mId = UUID.randomUUID().toString()
                val mHlc = clockSource.nextLocal()
                val mPayload = MemberUpsertPayload(
                    id = mId,
                    groupId = groupId,
                    displayName = memberName,
                    avatarColorIndex = (idx + 1) % 6,
                    deviceNodeId = null, // Managed / Shadow member until they sync
                    role = MemberRole.MEMBER.name
                )
                ops += LedgerOpEntity(
                    opId = UUID.randomUUID().toString(),
                    groupId = groupId,
                    entityType = LedgerEntityType.MEMBER.name,
                    entityId = mId,
                    opType = LedgerOpType.UPSERT.name,
                    payloadJson = CrdtJsonCodec.memberAdapter.toJson(mPayload),
                    hlcPhysicalMs = mHlc.physicalMs,
                    hlcLogical = mHlc.logical,
                    nodeId = nodeId,
                    hlcKey = mHlc.toWireString(),
                    authorMemberId = myMemberId
                )
            }

        mergeEngine.applyIncomingOperations(ops)
        return groupId
    }

    suspend fun addMember(
        groupId: String,
        displayName: String,
        isShadowManaged: Boolean = true
    ) {
        val trimmed = displayName.trim()
        if (trimmed.isEmpty()) return
        val nodeId = preferencesStore.ensureDeviceNodeId()
        val existingMembers = dao.getMembersForGroup(groupId)
        val authorId = findLocalAuthorId(groupId, nodeId)
        val memberId = UUID.randomUUID().toString()
        val hlc = clockSource.nextLocal()
        val payload = MemberUpsertPayload(
            id = memberId,
            groupId = groupId,
            displayName = trimmed,
            avatarColorIndex = existingMembers.size % 6,
            deviceNodeId = if (isShadowManaged) null else nodeId,
            role = MemberRole.MEMBER.name
        )
        val op = LedgerOpEntity(
            opId = UUID.randomUUID().toString(),
            groupId = groupId,
            entityType = LedgerEntityType.MEMBER.name,
            entityId = memberId,
            opType = LedgerOpType.UPSERT.name,
            payloadJson = CrdtJsonCodec.memberAdapter.toJson(payload),
            hlcPhysicalMs = hlc.physicalMs,
            hlcLogical = hlc.logical,
            nodeId = nodeId,
            hlcKey = hlc.toWireString(),
            authorMemberId = authorId
        )
        mergeEngine.applyIncomingOperations(listOf(op))
    }

    suspend fun updateGroupSettings(
        groupId: String,
        governanceMode: GovernanceMode? = null,
        simplifyDebts: Boolean? = null,
        treasurerMemberId: String? = null,
        currencyCode: String? = null
    ) {
        val group = dao.getGroupById(groupId) ?: return
        val nodeId = preferencesStore.ensureDeviceNodeId()
        val authorId = findLocalAuthorId(groupId, nodeId)
        val hlc = clockSource.nextLocal()
        val payload = GroupUpsertPayload(
            id = group.id,
            name = group.name,
            category = group.category,
            currencyCode = currencyCode?.uppercase() ?: group.currencyCode,
            governanceMode = (governanceMode?.name) ?: group.governanceMode,
            treasurerMemberId = treasurerMemberId ?: group.treasurerMemberId,
            simplifyDebts = simplifyDebts ?: group.simplifyDebts,
            syncSecret = group.syncSecret,
            inviteJoinKey = group.inviteJoinKey,
            createdAtMillis = group.createdAtMillis,
            isArchived = group.isArchived
        )
        val op = LedgerOpEntity(
            opId = UUID.randomUUID().toString(),
            groupId = groupId,
            entityType = LedgerEntityType.GROUP.name,
            entityId = groupId,
            opType = LedgerOpType.UPSERT.name,
            payloadJson = CrdtJsonCodec.groupAdapter.toJson(payload),
            hlcPhysicalMs = hlc.physicalMs,
            hlcLogical = hlc.logical,
            nodeId = nodeId,
            hlcKey = hlc.toWireString(),
            authorMemberId = authorId
        )
        mergeEngine.applyIncomingOperations(listOf(op))
    }

    suspend fun saveExpense(
        groupId: String,
        existingExpenseId: String? = null,
        title: String,
        category: ExpenseCategory,
        totalAmountMinor: Long,
        currencyCode: String,
        notes: String,
        splitType: SplitType,
        payers: List<Pair<String, Long>>,
        shares: List<ComputedShare>,
        expenseDateMillis: Long = System.currentTimeMillis()
    ): String {
        requireCanManageBills(groupId)
        val nodeId = preferencesStore.ensureDeviceNodeId()
        val authorId = findLocalAuthorId(groupId, nodeId)
        val expenseId = existingExpenseId ?: UUID.randomUUID().toString()
        val hlc = clockSource.nextLocal()

        val payload = ExpenseUpsertPayload(
            id = expenseId,
            groupId = groupId,
            title = title.trim(),
            category = category.name,
            totalAmountMinor = totalAmountMinor,
            currencyCode = currencyCode,
            expenseDateMillis = expenseDateMillis,
            notes = notes.trim(),
            splitType = splitType.name,
            createdByMemberId = authorId,
            payers = payers.map { PayerWireDto(it.first, it.second) },
            shares = shares.map { ShareWireDto(it.memberId, it.owedMinor, it.inputValue) }
        )

        val op = LedgerOpEntity(
            opId = UUID.randomUUID().toString(),
            groupId = groupId,
            entityType = LedgerEntityType.EXPENSE.name,
            entityId = expenseId,
            opType = LedgerOpType.UPSERT.name,
            payloadJson = CrdtJsonCodec.expenseAdapter.toJson(payload),
            hlcPhysicalMs = hlc.physicalMs,
            hlcLogical = hlc.logical,
            nodeId = nodeId,
            hlcKey = hlc.toWireString(),
            authorMemberId = authorId
        )
        mergeEngine.applyIncomingOperations(listOf(op))
        return expenseId
    }

    suspend fun deleteExpense(groupId: String, expenseId: String) {
        requireCanManageBills(groupId)
        val nodeId = preferencesStore.ensureDeviceNodeId()
        val authorId = findLocalAuthorId(groupId, nodeId)
        val hlc = clockSource.nextLocal()
        val payload = ExpenseDeletePayload(id = expenseId, groupId = groupId)
        val op = LedgerOpEntity(
            opId = UUID.randomUUID().toString(),
            groupId = groupId,
            entityType = LedgerEntityType.EXPENSE.name,
            entityId = expenseId,
            opType = LedgerOpType.DELETE.name,
            payloadJson = CrdtJsonCodec.expenseDeleteAdapter.toJson(payload),
            hlcPhysicalMs = hlc.physicalMs,
            hlcLogical = hlc.logical,
            nodeId = nodeId,
            hlcKey = hlc.toWireString(),
            authorMemberId = authorId
        )
        mergeEngine.applyIncomingOperations(listOf(op))
    }

    suspend fun recordSettlement(
        groupId: String,
        fromMemberId: String,
        toMemberId: String,
        amountMinor: Long,
        method: SettlementMethod,
        note: String
    ): String {
        val nodeId = preferencesStore.ensureDeviceNodeId()
        val authorId = findLocalAuthorId(groupId, nodeId)
        val settlementId = UUID.randomUUID().toString()
        val hlc = clockSource.nextLocal()
        val payload = SettlementUpsertPayload(
            id = settlementId,
            groupId = groupId,
            fromMemberId = fromMemberId,
            toMemberId = toMemberId,
            amountMinor = amountMinor,
            method = method.name,
            note = note.trim(),
            settledAtMillis = System.currentTimeMillis()
        )
        val op = LedgerOpEntity(
            opId = UUID.randomUUID().toString(),
            groupId = groupId,
            entityType = LedgerEntityType.SETTLEMENT.name,
            entityId = settlementId,
            opType = LedgerOpType.UPSERT.name,
            payloadJson = CrdtJsonCodec.settlementAdapter.toJson(payload),
            hlcPhysicalMs = hlc.physicalMs,
            hlcLogical = hlc.logical,
            nodeId = nodeId,
            hlcKey = hlc.toWireString(),
            authorMemberId = authorId
        )
        mergeEngine.applyIncomingOperations(listOf(op))
        return settlementId
    }

    suspend fun deleteSettlement(groupId: String, settlementId: String) {
        val nodeId = preferencesStore.ensureDeviceNodeId()
        val authorId = findLocalAuthorId(groupId, nodeId)
        val hlc = clockSource.nextLocal()
        val payload = SettlementDeletePayload(id = settlementId, groupId = groupId)
        val op = LedgerOpEntity(
            opId = UUID.randomUUID().toString(),
            groupId = groupId,
            entityType = LedgerEntityType.SETTLEMENT.name,
            entityId = settlementId,
            opType = LedgerOpType.DELETE.name,
            payloadJson = CrdtJsonCodec.settlementDeleteAdapter.toJson(payload),
            hlcPhysicalMs = hlc.physicalMs,
            hlcLogical = hlc.logical,
            nodeId = nodeId,
            hlcKey = hlc.toWireString(),
            authorMemberId = authorId
        )
        mergeEngine.applyIncomingOperations(listOf(op))
    }

    suspend fun markConflictReviewed(conflictId: String) {
        dao.markConflictReviewed(conflictId)
    }

    /**
     * Reverts a superseded field value by emitting a fresh higher-HLC CRDT operation
     * so the revert propagates cleanly across P2P mesh and Cloudflare edge sync.
     */
    suspend fun revertConflict(conflictId: String): Boolean {
        val conflict = dao.getConflictById(conflictId) ?: return false
        val expense = dao.getExpenseById(conflict.entityId) ?: return false
        val payers = dao.getPayersForExpense(expense.id).map { it.memberId to it.paidAmountMinor }
        val shares = dao.getSharesForExpense(expense.id).map {
            ComputedShare(it.memberId, it.owedAmountMinor, it.inputValue)
        }
        val category = ExpenseCategory.entries.firstOrNull { it.name == expense.category }
            ?: ExpenseCategory.OTHER
        val splitType = SplitType.entries.firstOrNull { it.name == expense.splitType }
            ?: SplitType.EQUAL

        when (conflict.fieldName) {
            "title" -> saveExpense(
                groupId = expense.groupId,
                existingExpenseId = expense.id,
                title = conflict.supersededValue,
                category = category,
                totalAmountMinor = expense.totalAmountMinor,
                currencyCode = expense.currencyCode,
                notes = expense.notes,
                splitType = splitType,
                payers = payers,
                shares = shares,
                expenseDateMillis = expense.expenseDateMillis
            )
            "notes" -> saveExpense(
                groupId = expense.groupId,
                existingExpenseId = expense.id,
                title = expense.title,
                category = category,
                totalAmountMinor = expense.totalAmountMinor,
                currencyCode = expense.currencyCode,
                notes = conflict.supersededValue,
                splitType = splitType,
                payers = payers,
                shares = shares,
                expenseDateMillis = expense.expenseDateMillis
            )
            else -> return false
        }
        dao.markConflictReviewed(conflictId)
        return true
    }

    suspend fun buildGroupDeltaEnvelope(groupId: String): DeltaEnvelope? {
        val group = dao.getGroupById(groupId) ?: return null
        val prefs = preferencesStore.preferencesFlow.first()
        val nodeId = preferencesStore.ensureDeviceNodeId()
        val ops = dao.getOpsForGroup(groupId)
        return CrdtJsonCodec.buildEnvelope(
            groupId = group.id,
            groupName = group.name,
            senderNodeId = nodeId,
            senderName = prefs.displayName.ifBlank { "Friend" },
            ops = ops,
            groupSecret = group.syncSecret,
            includeKeyForNewPeer = true
        )
    }

    suspend fun buildJoinHelloEnvelope(displayNameOverride: String? = null): DeltaEnvelope {
        val prefs = preferencesStore.preferencesFlow.first()
        val nodeId = preferencesStore.ensureDeviceNodeId()
        val name = displayNameOverride?.trim()?.ifBlank { null } ?: prefs.displayName.ifBlank { "Friend" }
        return CrdtJsonCodec.buildJoinHelloEnvelope(nodeId, name)
    }

    suspend fun exportCompactDeltaCode(groupId: String): String? {
        val env = buildGroupDeltaEnvelope(groupId) ?: return null
        return CrdtJsonCodec.encodeCompactDeltaCode(env)
    }

    suspend fun importDeltaEnvelope(
        envelope: DeltaEnvelope,
        transport: SyncTransportType,
        joiningDisplayName: String? = null
    ): MergeReport {
        if (envelope.isJoinHello) {
            return MergeReport(0, 0, 0, 0, 0)
        }
        val existingGroup = dao.getGroupById(envelope.groupId)
        val secretToDecrypt = existingGroup?.syncSecret ?: envelope.inviteKeyMaterial
        val entities = envelope.ops.map { wire ->
            CrdtJsonCodec.fromWire(wire, decryptWithSecret = secretToDecrypt)
        }
        val report = mergeEngine.applyIncomingOperations(entities)
        val highestHlc = envelope.ops.maxOfOrNull { it.hlcKey } ?: ""
        dao.upsertSyncPeer(
            SyncPeerStateEntity(
                groupId = envelope.groupId,
                peerNodeId = envelope.senderNodeId,
                peerName = envelope.senderName,
                lastTransport = transport.name,
                lastSyncedHlc = highestHlc,
                lastSyncedAtMillis = System.currentTimeMillis(),
                totalOpsExchanged = envelope.ops.size
            )
        )
        // If joining a friend's group for the first time, link or add this device as a member
        if (!joiningDisplayName.isNullOrBlank()) {
            ensureLocalMemberLinked(envelope.groupId, joiningDisplayName)
        }
        return report
    }

    private suspend fun ensureLocalMemberLinked(groupId: String, displayName: String) {
        val nodeId = preferencesStore.ensureDeviceNodeId()
        val members = dao.getMembersForGroup(groupId)
        if (members.any { it.deviceNodeId == nodeId }) return

        // If the trip leader already added this friend as a shadow contact by name, link their phone!
        val matchingShadow = members.firstOrNull {
            it.deviceNodeId == null && it.displayName.equals(displayName.trim(), ignoreCase = true)
        }
        val hlc = clockSource.nextLocal()
        val targetId = matchingShadow?.id ?: UUID.randomUUID().toString()
        val payload = MemberUpsertPayload(
            id = targetId,
            groupId = groupId,
            displayName = matchingShadow?.displayName ?: displayName.trim(),
            avatarColorIndex = matchingShadow?.avatarColorIndex ?: (members.size % 6),
            deviceNodeId = nodeId,
            role = matchingShadow?.role ?: MemberRole.MEMBER.name,
            upiId = preferencesStore.preferencesFlow.first().upiId.takeIf { UpiPaymentLink.isValidVpa(it) }
        )
        val op = LedgerOpEntity(
            opId = UUID.randomUUID().toString(),
            groupId = groupId,
            entityType = LedgerEntityType.MEMBER.name,
            entityId = targetId,
            opType = LedgerOpType.UPSERT.name,
            payloadJson = CrdtJsonCodec.memberAdapter.toJson(payload),
            hlcPhysicalMs = hlc.physicalMs,
            hlcLogical = hlc.logical,
            nodeId = nodeId,
            hlcKey = hlc.toWireString(),
            authorMemberId = targetId
        )
        mergeEngine.applyIncomingOperations(listOf(op))
    }

    suspend fun importCompactDeltaCode(
        rawCode: String,
        joiningDisplayName: String? = null
    ): Result<Pair<String, MergeReport>> {
        val env = CrdtJsonCodec.decodeCompactDeltaCode(rawCode)
            ?: return Result.failure(IllegalArgumentException("That share code looks incomplete or invalid"))
        val report = importDeltaEnvelope(env, SyncTransportType.DELTA_SNAPSHOT, joiningDisplayName)
        return Result.success(env.groupId to report)
    }

    suspend fun buildShareableSettleText(groupId: String): String {
        val group = dao.getGroupById(groupId) ?: return ""
        val members = dao.getMembersForGroup(groupId).associateBy { it.id }
        val expenses = dao.observeExpensesForGroup(groupId).first()
        val payers = dao.observePayersForGroup(groupId).first().groupBy { it.expenseId }
        val shares = dao.observeSharesForGroup(groupId).first().groupBy { it.expenseId }
        val settlements = dao.observeSettlementsForGroup(groupId).first()

        val report = DebtSimplifier.computeReport(
            memberIds = members.keys.toList(),
            expenses = expenses.map { e ->
                LedgerExpenseInput(
                    expenseId = e.id,
                    isDeleted = e.isDeleted,
                    payers = payers[e.id].orEmpty().map { it.memberId to it.paidAmountMinor },
                    shares = shares[e.id].orEmpty().map { it.memberId to it.owedAmountMinor }
                )
            },
            settlements = settlements.map { s ->
                LedgerSettlementInput(s.id, s.isDeleted, s.fromMemberId, s.toMemberId, s.amountMinor)
            }
        )
        val transfers = report.activeTransfers(group.simplifyDebts)
        return buildString {
            appendLine("BONTON SETTLE SUMMARY — ${group.name}")
            appendLine("Total Spent: ${CurrencyFormatter.format(report.totalSpentMinor, group.currencyCode)}")
            if (group.governanceMode == GovernanceMode.TREASURER_LOCKED.name) {
                val leaderName = members[group.treasurerMemberId]?.displayName ?: "Group Leader"
                appendLine("Managed by: $leaderName")
            }
            appendLine("────────────────────────")
            if (transfers.isEmpty()) {
                appendLine("All balances are settled up!")
            } else {
                appendLine(if (group.simplifyDebts) "Who pays whom:" else "Open balances:")
                transfers.forEach { t ->
                    val from = members[t.fromMemberId]?.displayName ?: "Friend"
                    val to = members[t.toMemberId]?.displayName ?: "Friend"
                    val amt = CurrencyFormatter.format(t.amountMinor, group.currencyCode)
                    appendLine("• $from -> $to: $amt")
                }
            }
            appendLine("────────────────────────")
            append("Tracked offline on Bonton")
        }
    }

    suspend fun canLocalDeviceManageBills(groupId: String): Boolean {
        val group = dao.getGroupById(groupId) ?: return false
        val members = dao.getMembersForGroup(groupId)
        return BillPermissions.canManageBills(
            governanceMode = group.governanceMode,
            treasurerMemberId = group.treasurerMemberId,
            members = members.map { PermissionMember(it.id, it.deviceNodeId) },
            localDeviceNodeId = preferencesStore.ensureDeviceNodeId()
        )
    }

    private suspend fun requireCanManageBills(groupId: String) {
        if (canLocalDeviceManageBills(groupId)) return
        val group = dao.getGroupById(groupId)
        val leaderName = dao.getMembersForGroup(groupId)
            .firstOrNull { it.id == group?.treasurerMemberId }?.displayName ?: "the Group Leader"
        throw BillEditNotAllowedException(leaderName)
    }

    /**
     * Saves this phone owner's UPI ID and shares it with every group they belong to, so
     * friends see a "Pay via UPI" button when they owe them money. Pass blank to remove it.
     */
    suspend fun updateMyUpiId(rawUpiId: String): Int {
        val normalized = UpiPaymentLink.normalizeVpa(rawUpiId)
        require(normalized.isEmpty() || UpiPaymentLink.isValidVpa(normalized)) {
            "That doesn't look like a UPI ID (example: name@okaxis)"
        }
        preferencesStore.updateUpiId(normalized)
        val nodeId = preferencesStore.ensureDeviceNodeId()
        var updatedGroups = 0
        for (group in dao.getAllActiveGroups()) {
            val me = dao.getMembersForGroup(group.id).firstOrNull { it.deviceNodeId == nodeId } ?: continue
            if ((me.upiId ?: "") == normalized) continue
            val hlc = clockSource.nextLocal()
            val payload = MemberUpsertPayload(
                id = me.id,
                groupId = group.id,
                displayName = me.displayName,
                avatarColorIndex = me.avatarColorIndex,
                deviceNodeId = me.deviceNodeId,
                role = me.role,
                isArchived = me.isArchived,
                upiId = normalized // empty string clears it on every phone
            )
            val op = LedgerOpEntity(
                opId = UUID.randomUUID().toString(),
                groupId = group.id,
                entityType = LedgerEntityType.MEMBER.name,
                entityId = me.id,
                opType = LedgerOpType.UPSERT.name,
                payloadJson = CrdtJsonCodec.memberAdapter.toJson(payload),
                hlcPhysicalMs = hlc.physicalMs,
                hlcLogical = hlc.logical,
                nodeId = nodeId,
                hlcKey = hlc.toWireString(),
                authorMemberId = me.id
            )
            mergeEngine.applyIncomingOperations(listOf(op))
            updatedGroups += 1
        }
        return updatedGroups
    }

    /** Builds a spreadsheet-friendly CSV of all bills and payments in a group. */
    suspend fun buildLedgerCsv(groupId: String): Pair<String, String>? {
        val group = dao.getGroupById(groupId) ?: return null
        val names = dao.getMembersForGroup(groupId).associate { it.id to it.displayName }
        fun name(id: String) = names[id] ?: "Friend"
        val payers = dao.observePayersForGroup(groupId).first().groupBy { it.expenseId }
        val shares = dao.observeSharesForGroup(groupId).first().groupBy { it.expenseId }
        val expenses = dao.observeExpensesForGroup(groupId).first().filter { !it.isDeleted }
        val settlements = dao.observeSettlementsForGroup(groupId).first().filter { !it.isDeleted }
        val csv = LedgerCsvExporter.export(
            expenses = expenses.map { e ->
                CsvExpenseRow(
                    dateMillis = e.expenseDateMillis,
                    title = e.title,
                    category = runCatching { ExpenseCategory.valueOf(e.category).label }.getOrDefault(e.category),
                    totalMinor = e.totalAmountMinor,
                    paidBy = payers[e.id].orEmpty().map { name(it.memberId) to it.paidAmountMinor },
                    owedBy = shares[e.id].orEmpty().map { name(it.memberId) to it.owedAmountMinor },
                    notes = e.notes
                )
            },
            settlements = settlements.map { s ->
                CsvSettlementRow(
                    dateMillis = s.settledAtMillis,
                    fromName = name(s.fromMemberId),
                    toName = name(s.toMemberId),
                    amountMinor = s.amountMinor,
                    method = runCatching { SettlementMethod.valueOf(s.method).label }.getOrDefault(s.method),
                    note = s.note
                )
            },
            currencyCode = group.currencyCode
        )
        return LedgerCsvExporter.suggestedFileName(group.name) to csv
    }

    private suspend fun findLocalAuthorId(groupId: String, localNodeId: String): String {
        val members = dao.getMembersForGroup(groupId)
        val byNode = members.firstOrNull { it.deviceNodeId == localNodeId }
        if (byNode != null) return byNode.id
        val group = dao.getGroupById(groupId)
        return group?.treasurerMemberId ?: members.firstOrNull()?.id ?: localNodeId
    }

    private fun generateHexSecret(bytesCount: Int): String {
        val bytes = ByteArray(bytesCount)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun generateJoinKey(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val part1 = (1..4).map { alphabet[secureRandom.nextInt(alphabet.length)] }.joinToString("")
        val part2 = (1..4).map { alphabet[secureRandom.nextInt(alphabet.length)] }.joinToString("")
        return "BNTN-$part1-$part2"
    }
}
