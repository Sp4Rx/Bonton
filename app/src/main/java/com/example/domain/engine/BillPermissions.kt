package com.example.domain.engine

import com.example.domain.model.GovernanceMode

/** Minimal view of a group member needed to decide who may manage bills. */
data class PermissionMember(
    val id: String,
    val deviceNodeId: String?
)

/**
 * Decides whether *this phone* may add, edit or delete bills in a group.
 *
 * When a group uses [GovernanceMode.TREASURER_LOCKED] ("Only one person manages bills"),
 * only the phone linked to the Group Leader's member record may change bills. Everyone
 * else can still view bills, record payments and sync.
 *
 * The CRDT merge engine already resolves conflicting edits in favour of the leader; this
 * check makes the rule visible and enforced in the UI so non-leaders aren't surprised
 * when their edits lose.
 */
object BillPermissions {

    fun canManageBills(
        governanceMode: String,
        treasurerMemberId: String,
        members: List<PermissionMember>,
        localDeviceNodeId: String
    ): Boolean {
        if (governanceMode != GovernanceMode.TREASURER_LOCKED.name) return true
        val leader = members.firstOrNull { it.id == treasurerMemberId } ?: return false
        return leader.deviceNodeId != null && leader.deviceNodeId == localDeviceNodeId
    }

}
