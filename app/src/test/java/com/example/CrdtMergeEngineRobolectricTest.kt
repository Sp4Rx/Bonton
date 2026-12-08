package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.crdt.CrdtJsonCodec
import com.example.data.crdt.CrdtMergeEngine
import com.example.data.crdt.ExpenseUpsertPayload
import com.example.data.crdt.GroupUpsertPayload
import com.example.data.crdt.MemberUpsertPayload
import com.example.data.crdt.PayerWireDto
import com.example.data.crdt.ShareWireDto
import com.example.data.local.LedgerOpEntity
import com.example.data.local.OndaDatabase
import com.example.domain.model.ConflictResolutionReason
import com.example.domain.model.GovernanceMode
import com.example.domain.model.HlcClockSource
import com.example.domain.model.HybridLogicalClock
import com.example.domain.model.LedgerEntityType
import com.example.domain.model.LedgerOpType
import com.example.domain.model.MemberRole
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/**
 * Multi-device CRDT merge simulations against a real (in-memory) Room database.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrdtMergeEngineRobolectricTest {

    private lateinit var db: OndaDatabase
    private lateinit var engine: CrdtMergeEngine

    private val groupId = "grp_1"
    private val leaderId = "m_leader"
    private val friendId = "m_friend"
    private val leaderNode = "nd_leader"
    private val friendNode = "nd_friend"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, OndaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        engine = CrdtMergeEngine(db, HlcClockSource("nd_local"))
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun hlc(ms: Long, node: String, logical: Int = 0) = HybridLogicalClock(ms, logical, node)

    private fun op(
        entityType: LedgerEntityType,
        entityId: String,
        payloadJson: String,
        clock: HybridLogicalClock,
        author: String,
        opType: LedgerOpType = LedgerOpType.UPSERT,
        opId: String = UUID.randomUUID().toString()
    ) = LedgerOpEntity(
        opId = opId,
        groupId = groupId,
        entityType = entityType.name,
        entityId = entityId,
        opType = opType.name,
        payloadJson = payloadJson,
        hlcPhysicalMs = clock.physicalMs,
        hlcLogical = clock.logical,
        nodeId = clock.nodeId,
        hlcKey = clock.toWireString(),
        authorMemberId = author
    )

    private fun groupOp(mode: GovernanceMode, clock: HybridLogicalClock = hlc(1_000, leaderNode)) = op(
        LedgerEntityType.GROUP, groupId,
        CrdtJsonCodec.groupAdapter.toJson(
            GroupUpsertPayload(
                id = groupId, name = "Goa", category = "TRIP", currencyCode = "INR",
                governanceMode = mode.name, treasurerMemberId = leaderId, simplifyDebts = true,
                syncSecret = "s3cr3t", inviteJoinKey = "BNTN-AAAA-BBBB", createdAtMillis = 1_000
            )
        ),
        clock, leaderId
    )

    private fun memberOp(
        id: String,
        name: String,
        node: String?,
        clock: HybridLogicalClock,
        upiId: String? = null,
        role: MemberRole = MemberRole.MEMBER
    ) = op(
        LedgerEntityType.MEMBER, id,
        CrdtJsonCodec.memberAdapter.toJson(
            MemberUpsertPayload(
                id = id, groupId = groupId, displayName = name, avatarColorIndex = 0,
                deviceNodeId = node, role = role.name, upiId = upiId
            )
        ),
        clock, id
    )

    private fun expenseOp(
        title: String,
        amount: Long,
        notes: String,
        clock: HybridLogicalClock,
        author: String
    ) = op(
        LedgerEntityType.EXPENSE, "exp_1",
        CrdtJsonCodec.expenseAdapter.toJson(
            ExpenseUpsertPayload(
                id = "exp_1", groupId = groupId, title = title, category = "FOOD",
                totalAmountMinor = amount, currencyCode = "INR", expenseDateMillis = 5_000,
                notes = notes, splitType = "EQUAL", createdByMemberId = author,
                payers = listOf(PayerWireDto(leaderId, amount)),
                shares = listOf(
                    ShareWireDto(leaderId, amount / 2, 1.0),
                    ShareWireDto(friendId, amount - amount / 2, 1.0)
                )
            )
        ),
        clock, author
    )

    private fun seedGroup(mode: GovernanceMode) = runBlocking {
        engine.applyIncomingOperations(
            listOf(
                groupOp(mode),
                memberOp(leaderId, "Asha", leaderNode, hlc(1_001, leaderNode), role = MemberRole.TREASURER),
                memberOp(friendId, "Ravi", friendNode, hlc(1_002, friendNode))
            )
        )
    }

    @Test
    fun duplicateOpsAreIdempotent() = runBlocking {
        seedGroup(GovernanceMode.COLLABORATIVE)
        val create = expenseOp("Dinner", 1000, "", hlc(2_000, leaderNode), leaderId)
        val first = engine.applyIncomingOperations(listOf(create))
        val second = engine.applyIncomingOperations(listOf(create, create))
        assertEquals(1, first.appliedOps)
        assertEquals(0, second.appliedOps)
        assertEquals(2, second.duplicateOpsSkipped)
        assertEquals(1, db.ondaDao().observeExpensesForGroup(groupId).first().size)
    }

    @Test
    fun sequentialEditsToDifferentFieldsBothSurvive() = runBlocking {
        seedGroup(GovernanceMode.COLLABORATIVE)
        engine.applyIncomingOperations(listOf(expenseOp("Dinner", 1000, "", hlc(2_000, leaderNode), leaderId)))
        // Leader renames; friend syncs, then adds a note on top of the renamed bill.
        engine.applyIncomingOperations(listOf(expenseOp("Beach dinner", 1000, "", hlc(3_000, leaderNode), leaderId)))
        engine.applyIncomingOperations(listOf(expenseOp("Beach dinner", 1000, "paid by card", hlc(3_100, friendNode), friendId)))
        val expense = db.ondaDao().getExpenseById("exp_1")!!
        assertEquals("Beach dinner", expense.title)
        assertEquals("paid by card", expense.notes)
    }

    @Test
    fun concurrentFullStateEditsConvergeInEitherArrivalOrder() = runBlocking {
        val base = expenseOp("Dinner", 1000, "", hlc(2_000, leaderNode), leaderId)
        // Made offline at the same time on two phones, each from the same base version.
        val leaderEdit = expenseOp("Beach dinner", 1000, "", hlc(3_000, leaderNode), leaderId)
        val friendEdit = expenseOp("Dinner", 1000, "paid by card", hlc(3_100, friendNode), friendId)

        seedGroup(GovernanceMode.COLLABORATIVE)
        engine.applyIncomingOperations(listOf(base))
        engine.applyIncomingOperations(listOf(leaderEdit))
        engine.applyIncomingOperations(listOf(friendEdit))
        val deviceA = db.ondaDao().getExpenseById("exp_1")!!

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db2 = Room.inMemoryDatabaseBuilder(context, OndaDatabase::class.java).allowMainThreadQueries().build()
        try {
            val engine2 = CrdtMergeEngine(db2, HlcClockSource("nd_other"))
            engine2.applyIncomingOperations(
                listOf(
                    groupOp(GovernanceMode.COLLABORATIVE),
                    memberOp(leaderId, "Asha", leaderNode, hlc(1_001, leaderNode), role = MemberRole.TREASURER),
                    memberOp(friendId, "Ravi", friendNode, hlc(1_002, friendNode))
                )
            )
            engine2.applyIncomingOperations(listOf(base))
            engine2.applyIncomingOperations(listOf(friendEdit))
            engine2.applyIncomingOperations(listOf(leaderEdit))
            val deviceB = db2.ondaDao().getExpenseById("exp_1")!!
            assertEquals(deviceA.title, deviceB.title)
            assertEquals(deviceA.notes, deviceB.notes)
            assertEquals(deviceA.totalAmountMinor, deviceB.totalAmountMinor)
            // The newer write (friend's) wins each field it carries.
            assertEquals("Dinner", deviceB.title)
            assertEquals("paid by card", deviceB.notes)
        } finally {
            db2.close()
        }
    }

    @Test
    fun overlappingEditsConvergeRegardlessOfArrivalOrderAndAreAudited() = runBlocking {
        val a = expenseOp("Dinner", 1000, "", hlc(2_000, leaderNode), leaderId)
        val older = expenseOp("Dinner", 1500, "", hlc(3_000, friendNode), friendId)
        val newer = expenseOp("Dinner", 1800, "", hlc(3_500, leaderNode), leaderId)

        // Device 1 order
        seedGroup(GovernanceMode.COLLABORATIVE)
        engine.applyIncomingOperations(listOf(a))
        engine.applyIncomingOperations(listOf(older))
        engine.applyIncomingOperations(listOf(newer))
        assertEquals(1800L, db.ondaDao().getExpenseById("exp_1")!!.totalAmountMinor)
        val conflicts = db.ondaDao().observeConflictsForGroup(groupId).first()
        assertTrue(conflicts.any { it.fieldName == "amount" })

        // Device 2 sees the edits in the opposite order and must end up identical.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db2 = Room.inMemoryDatabaseBuilder(context, OndaDatabase::class.java).allowMainThreadQueries().build()
        try {
            val engine2 = CrdtMergeEngine(db2, HlcClockSource("nd_other"))
            engine2.applyIncomingOperations(
                listOf(
                    groupOp(GovernanceMode.COLLABORATIVE),
                    memberOp(leaderId, "Asha", leaderNode, hlc(1_001, leaderNode), role = MemberRole.TREASURER),
                    memberOp(friendId, "Ravi", friendNode, hlc(1_002, friendNode))
                )
            )
            engine2.applyIncomingOperations(listOf(a))
            engine2.applyIncomingOperations(listOf(newer))
            engine2.applyIncomingOperations(listOf(older))
            val e2 = db2.ondaDao().getExpenseById("exp_1")!!
            assertEquals(1800L, e2.totalAmountMinor)
            assertEquals(
                db.ondaDao().observeSharesForGroup(groupId).first().sortedBy { it.memberId }.map { it.owedAmountMinor },
                db2.ondaDao().observeSharesForGroup(groupId).first().sortedBy { it.memberId }.map { it.owedAmountMinor }
            )
        } finally {
            db2.close()
        }
    }

    @Test
    fun leaderEditWinsOverNewerMemberEditInLeaderManagedGroup() = runBlocking {
        seedGroup(GovernanceMode.TREASURER_LOCKED)
        engine.applyIncomingOperations(listOf(expenseOp("Dinner", 1000, "", hlc(2_000, leaderNode), leaderId)))
        engine.applyIncomingOperations(listOf(expenseOp("Dinner", 1200, "", hlc(3_000, leaderNode), leaderId)))
        // Friend's edit has a *newer* clock, but the leader manages bills.
        val report = engine.applyIncomingOperations(
            listOf(expenseOp("Dinner", 9999, "", hlc(4_000, friendNode), friendId))
        )
        assertEquals(1200L, db.ondaDao().getExpenseById("exp_1")!!.totalAmountMinor)
        assertEquals(1, report.treasurerOverrides)
        val conflict = db.ondaDao().observeConflictsForGroup(groupId).first().first { it.fieldName == "amount" }
        assertEquals(ConflictResolutionReason.TREASURER_AUTHORITY.name, conflict.resolutionReason)
    }

    @Test
    fun deleteTombstoneSticksAgainstOlderEdits() = runBlocking {
        seedGroup(GovernanceMode.COLLABORATIVE)
        engine.applyIncomingOperations(listOf(expenseOp("Dinner", 1000, "", hlc(2_000, leaderNode), leaderId)))
        val delete = op(
            LedgerEntityType.EXPENSE, "exp_1",
            CrdtJsonCodec.expenseDeleteAdapter.toJson(com.example.data.crdt.ExpenseDeletePayload("exp_1", groupId)),
            hlc(5_000, friendNode), friendId, opType = LedgerOpType.DELETE
        )
        engine.applyIncomingOperations(listOf(delete))
        engine.applyIncomingOperations(listOf(expenseOp("Dinner", 1100, "", hlc(3_000, leaderNode), leaderId)))
        assertTrue(db.ondaDao().getExpenseById("exp_1")!!.isDeleted)
    }

    @Test
    fun shadowMemberLinksToPhoneWithoutLosingRecord() = runBlocking {
        engine.applyIncomingOperations(
            listOf(
                groupOp(GovernanceMode.COLLABORATIVE),
                memberOp(leaderId, "Asha", leaderNode, hlc(1_001, leaderNode), role = MemberRole.TREASURER),
                memberOp(friendId, "Ravi", null, hlc(1_002, leaderNode)) // shadow member
            )
        )
        assertNull(db.ondaDao().getMembersForGroup(groupId).first { it.id == friendId }.deviceNodeId)
        // Ravi installs Bonton and links his phone to the same member id.
        engine.applyIncomingOperations(listOf(memberOp(friendId, "Ravi", friendNode, hlc(2_000, friendNode))))
        val members = db.ondaDao().getMembersForGroup(groupId)
        assertEquals(2, members.size)
        assertEquals(friendNode, members.first { it.id == friendId }.deviceNodeId)
        // A later update without a node id (e.g. rename by leader) keeps the link.
        engine.applyIncomingOperations(listOf(memberOp(friendId, "Ravi K", null, hlc(3_000, leaderNode))))
        val ravi = db.ondaDao().getMembersForGroup(groupId).first { it.id == friendId }
        assertEquals("Ravi K", ravi.displayName)
        assertEquals(friendNode, ravi.deviceNodeId)
    }

    @Test
    fun upiIdSyncsIsPreservedByOldClientsAndCanBeCleared() = runBlocking {
        seedGroup(GovernanceMode.COLLABORATIVE)
        engine.applyIncomingOperations(listOf(memberOp(leaderId, "Asha", leaderNode, hlc(2_000, leaderNode), upiId = "asha@okaxis")))
        assertEquals("asha@okaxis", db.ondaDao().getMembersForGroup(groupId).first { it.id == leaderId }.upiId)
        // An older app version sends a member update without the upiId field at all.
        val legacyJson = """{"id":"$leaderId","groupId":"$groupId","displayName":"Asha S","avatarColorIndex":0,"deviceNodeId":"$leaderNode","role":"TREASURER","isArchived":false}"""
        engine.applyIncomingOperations(listOf(op(LedgerEntityType.MEMBER, leaderId, legacyJson, hlc(3_000, friendNode), friendId)))
        val afterLegacy = db.ondaDao().getMembersForGroup(groupId).first { it.id == leaderId }
        assertEquals("Asha S", afterLegacy.displayName)
        assertEquals("asha@okaxis", afterLegacy.upiId)
        // Empty string clears it.
        engine.applyIncomingOperations(listOf(memberOp(leaderId, "Asha S", leaderNode, hlc(4_000, leaderNode), upiId = "")))
        assertNull(db.ondaDao().getMembersForGroup(groupId).first { it.id == leaderId }.upiId)
    }
}
