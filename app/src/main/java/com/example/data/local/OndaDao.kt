package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OndaDao {

    // --- Groups ---
    @Query("SELECT * FROM groups WHERE isArchived = 0 ORDER BY createdAtMillis DESC")
    fun observeGroups(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM groups WHERE id = :groupId LIMIT 1")
    fun observeGroup(groupId: String): Flow<GroupEntity?>

    @Query("SELECT * FROM groups WHERE id = :groupId LIMIT 1")
    suspend fun getGroupById(groupId: String): GroupEntity?

    @Query("SELECT * FROM groups WHERE isArchived = 0")
    suspend fun getAllActiveGroups(): List<GroupEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGroup(group: GroupEntity)

    @Query("UPDATE groups SET lastCloudServerSeq = :seq WHERE id = :groupId")
    suspend fun updateCloudServerSeq(groupId: String, seq: Long)

    // --- Members ---
    @Query("SELECT * FROM group_members WHERE isArchived = 0")
    fun observeAllMembers(): Flow<List<GroupMemberEntity>>

    @Query("SELECT * FROM group_members WHERE groupId = :groupId AND isArchived = 0 ORDER BY role DESC, displayName ASC")
    fun observeMembersForGroup(groupId: String): Flow<List<GroupMemberEntity>>

    @Query("SELECT * FROM group_members WHERE groupId = :groupId")
    suspend fun getMembersForGroup(groupId: String): List<GroupMemberEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMember(member: GroupMemberEntity)

    // --- Expenses, Payers & Shares ---
    @Query("SELECT * FROM expenses WHERE isDeleted = 0 ORDER BY expenseDateMillis DESC")
    fun observeAllActiveExpenses(): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE groupId = :groupId AND isDeleted = 0 ORDER BY expenseDateMillis DESC")
    fun observeExpensesForGroup(groupId: String): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE id = :expenseId LIMIT 1")
    suspend fun getExpenseById(expenseId: String): ExpenseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExpense(expense: ExpenseEntity)

    @Query("SELECT * FROM expense_payers")
    fun observeAllPayers(): Flow<List<ExpensePayerEntity>>

    @Query("SELECT * FROM expense_payers WHERE groupId = :groupId")
    fun observePayersForGroup(groupId: String): Flow<List<ExpensePayerEntity>>

    @Query("SELECT * FROM expense_payers WHERE expenseId = :expenseId")
    suspend fun getPayersForExpense(expenseId: String): List<ExpensePayerEntity>

    @Query("DELETE FROM expense_payers WHERE expenseId = :expenseId")
    suspend fun deletePayersForExpense(expenseId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPayers(payers: List<ExpensePayerEntity>)

    @Query("SELECT * FROM expense_shares")
    fun observeAllShares(): Flow<List<ExpenseShareEntity>>

    @Query("SELECT * FROM expense_shares WHERE groupId = :groupId")
    fun observeSharesForGroup(groupId: String): Flow<List<ExpenseShareEntity>>

    @Query("SELECT * FROM expense_shares WHERE expenseId = :expenseId")
    suspend fun getSharesForExpense(expenseId: String): List<ExpenseShareEntity>

    @Query("DELETE FROM expense_shares WHERE expenseId = :expenseId")
    suspend fun deleteSharesForExpense(expenseId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertShares(shares: List<ExpenseShareEntity>)

    // --- Settlements ---
    @Query("SELECT * FROM settlements WHERE isDeleted = 0 ORDER BY settledAtMillis DESC")
    fun observeAllActiveSettlements(): Flow<List<SettlementEntity>>

    @Query("SELECT * FROM settlements WHERE groupId = :groupId AND isDeleted = 0 ORDER BY settledAtMillis DESC")
    fun observeSettlementsForGroup(groupId: String): Flow<List<SettlementEntity>>

    @Query("SELECT * FROM settlements WHERE id = :settlementId LIMIT 1")
    suspend fun getSettlementById(settlementId: String): SettlementEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettlement(settlement: SettlementEntity)

    // --- CRDT Ledger Operations ---
    @Query("SELECT * FROM ledger_ops WHERE groupId = :groupId ORDER BY hlcKey ASC")
    suspend fun getOpsForGroup(groupId: String): List<LedgerOpEntity>

    @Query("SELECT * FROM ledger_ops WHERE groupId = :groupId AND hlcKey > :afterHlc ORDER BY hlcKey ASC")
    suspend fun getOpsForGroupAfter(groupId: String, afterHlc: String): List<LedgerOpEntity>

    @Query("SELECT * FROM ledger_ops WHERE groupId = :groupId AND syncedToCloud = 0 ORDER BY hlcKey ASC LIMIT :limit")
    suspend fun getUnsyncedCloudOps(groupId: String, limit: Int = 200): List<LedgerOpEntity>

    @Query("SELECT COUNT(*) FROM ledger_ops WHERE syncedToCloud = 0")
    fun observeTotalUnsyncedCloudOpCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM ledger_ops WHERE groupId = :groupId AND syncedToCloud = 0")
    fun observeGroupUnsyncedCloudOpCount(groupId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM ledger_ops WHERE groupId = :groupId")
    fun observeGroupOpCount(groupId: String): Flow<Int>

    @Query("SELECT opId FROM ledger_ops WHERE opId IN (:opIds)")
    suspend fun getExistingOpIds(opIds: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOpIgnore(op: LedgerOpEntity): Long

    @Query("UPDATE ledger_ops SET syncedToCloud = 1, cloudServerSeq = :serverSeq WHERE opId IN (:opIds)")
    suspend fun markOpsCloudSynced(opIds: List<String>, serverSeq: Long)

    // --- Conflict Audit Log ---
    @Query("SELECT * FROM conflict_audit_log WHERE groupId = :groupId ORDER BY resolvedAtMillis DESC")
    fun observeConflictsForGroup(groupId: String): Flow<List<ConflictAuditEntity>>

    @Query("SELECT * FROM conflict_audit_log ORDER BY resolvedAtMillis DESC")
    fun observeAllConflicts(): Flow<List<ConflictAuditEntity>>

    @Query("SELECT * FROM conflict_audit_log WHERE id = :conflictId LIMIT 1")
    suspend fun getConflictById(conflictId: String): ConflictAuditEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConflict(conflict: ConflictAuditEntity)

    @Query("UPDATE conflict_audit_log SET isReviewed = 1 WHERE id = :conflictId")
    suspend fun markConflictReviewed(conflictId: String)

    // --- Sync Peers ---
    @Query("SELECT * FROM sync_peer_state WHERE groupId = :groupId ORDER BY lastSyncedAtMillis DESC")
    fun observeSyncPeersForGroup(groupId: String): Flow<List<SyncPeerStateEntity>>

    @Query("SELECT * FROM sync_peer_state ORDER BY lastSyncedAtMillis DESC")
    fun observeAllSyncPeers(): Flow<List<SyncPeerStateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncPeer(peer: SyncPeerStateEntity)
}
