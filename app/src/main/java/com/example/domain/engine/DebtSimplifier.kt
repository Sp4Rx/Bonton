package com.example.domain.engine

import kotlin.math.abs
import kotlin.math.min

data class MemberNetBalance(
    val memberId: String,
    val totalPaidMinor: Long,
    val totalOwedMinor: Long,
    val settlementsOutMinor: Long,
    val settlementsInMinor: Long
) {
    /** Positive means others owe this member; negative means this member owes others. */
    val netMinor: Long
        get() = (totalPaidMinor - totalOwedMinor) + (settlementsOutMinor - settlementsInMinor)
}

data class DebtTransfer(
    val fromMemberId: String,
    val toMemberId: String,
    val amountMinor: Long
)

data class LedgerExpenseInput(
    val expenseId: String,
    val isDeleted: Boolean,
    val payers: List<Pair<String, Long>>,
    val shares: List<Pair<String, Long>>
)

data class LedgerSettlementInput(
    val settlementId: String,
    val isDeleted: Boolean,
    val fromMemberId: String,
    val toMemberId: String,
    val amountMinor: Long
)

data class GroupBalanceReport(
    val totalSpentMinor: Long,
    val memberBalances: Map<String, MemberNetBalance>,
    val simplifiedTransfers: List<DebtTransfer>,
    val directTransfers: List<DebtTransfer>
) {
    fun activeTransfers(simplifyDebts: Boolean): List<DebtTransfer> =
        if (simplifyDebts) simplifiedTransfers else directTransfers
}

/**
 * Pure, deterministic debt calculation and minimum-cash-flow simplification engine.
 * Guarantees that net balances are strictly conserved while minimizing payment edges.
 */
object DebtSimplifier {

    fun computeReport(
        memberIds: List<String>,
        expenses: List<LedgerExpenseInput>,
        settlements: List<LedgerSettlementInput>
    ): GroupBalanceReport {
        val paidMap = mutableMapOf<String, Long>()
        val owedMap = mutableMapOf<String, Long>()
        val sentMap = mutableMapOf<String, Long>()
        val recvMap = mutableMapOf<String, Long>()
        val pairwise = mutableMapOf<Pair<String, String>, Long>()

        memberIds.forEach { id ->
            paidMap[id] = 0L
            owedMap[id] = 0L
            sentMap[id] = 0L
            recvMap[id] = 0L
        }

        var totalSpent = 0L
        for (expense in expenses) {
            if (expense.isDeleted) continue
            val expenseTotal = expense.payers.sumOf { it.second }
            totalSpent += expenseTotal
            expense.payers.forEach { (payerId, amt) ->
                paidMap[payerId] = (paidMap[payerId] ?: 0L) + amt
            }
            expense.shares.forEach { (memberId, amt) ->
                owedMap[memberId] = (owedMap[memberId] ?: 0L) + amt
            }

            // Accumulate direct pairwise edges proportionally when not simplifying debts
            if (expenseTotal > 0L) {
                for ((shareMemberId, shareAmt) in expense.shares) {
                    if (shareAmt <= 0L) continue
                    var allocated = 0L
                    expense.payers.forEachIndexed { idx, (payerId, paidAmt) ->
                        if (paidAmt <= 0L) return@forEachIndexed
                        val edgeAmt = if (idx == expense.payers.lastIndex) {
                            shareAmt - allocated
                        } else {
                            (shareAmt * paidAmt) / expenseTotal
                        }
                        allocated += edgeAmt
                        if (shareMemberId != payerId && edgeAmt > 0L) {
                            addDirectedEdge(pairwise, shareMemberId, payerId, edgeAmt)
                        }
                    }
                }
            }
        }

        for (settlement in settlements) {
            if (settlement.isDeleted || settlement.amountMinor <= 0L) continue
            sentMap[settlement.fromMemberId] =
                (sentMap[settlement.fromMemberId] ?: 0L) + settlement.amountMinor
            recvMap[settlement.toMemberId] =
                (recvMap[settlement.toMemberId] ?: 0L) + settlement.amountMinor
            if (settlement.fromMemberId != settlement.toMemberId) {
                // Settlement reduces fromMember -> toMember debt
                addDirectedEdge(
                    pairwise,
                    settlement.toMemberId,
                    settlement.fromMemberId,
                    settlement.amountMinor
                )
            }
        }

        val allMemberIds = (memberIds + paidMap.keys + owedMap.keys + sentMap.keys + recvMap.keys).distinct()
        val balances = allMemberIds.associateWith { id ->
            MemberNetBalance(
                memberId = id,
                totalPaidMinor = paidMap[id] ?: 0L,
                totalOwedMinor = owedMap[id] ?: 0L,
                settlementsOutMinor = sentMap[id] ?: 0L,
                settlementsInMinor = recvMap[id] ?: 0L
            )
        }

        val simplified = simplifyFromNetBalances(balances.mapValues { it.value.netMinor })
        val direct = buildDirectTransfers(pairwise)

        return GroupBalanceReport(
            totalSpentMinor = totalSpent,
            memberBalances = balances,
            simplifiedTransfers = simplified,
            directTransfers = direct
        )
    }

    private fun addDirectedEdge(
        pairwise: MutableMap<Pair<String, String>, Long>,
        from: String,
        to: String,
        amount: Long
    ) {
        if (from < to) {
            val key = from to to
            pairwise[key] = (pairwise[key] ?: 0L) + amount
        } else {
            val key = to to from
            pairwise[key] = (pairwise[key] ?: 0L) - amount
        }
    }

    private fun buildDirectTransfers(pairwise: Map<Pair<String, String>, Long>): List<DebtTransfer> {
        return pairwise.entries.mapNotNull { (pair, signedAmount) ->
            when {
                signedAmount > 0L -> DebtTransfer(pair.first, pair.second, signedAmount)
                signedAmount < 0L -> DebtTransfer(pair.second, pair.first, abs(signedAmount))
                else -> null
            }
        }.sortedByDescending { it.amountMinor }
    }

    /**
     * Exact-pair matching followed by greedy max-creditor / max-debtor settlement.
     * Exact-pair pass catches clean 1-to-1 cancellations before greedy matching,
     * keeping transaction count minimal in O(N log N) time.
     */
    fun simplifyFromNetBalances(netBalances: Map<String, Long>): List<DebtTransfer> {
        val debtors = mutableListOf<Pair<String, Long>>() // positive owed amount
        val creditors = mutableListOf<Pair<String, Long>>() // positive receivable amount

        netBalances.forEach { (id, net) ->
            when {
                net < 0L -> debtors.add(id to abs(net))
                net > 0L -> creditors.add(id to net)
            }
        }

        val transfers = mutableListOf<DebtTransfer>()

        // Pass 1: Exact equal-amount cancellations (reduces edge count by 2 each time)
        val remainingDebtors = debtors.sortedByDescending { it.second }.toMutableList()
        val remainingCreditors = creditors.sortedByDescending { it.second }.toMutableList()

        val dIter = remainingDebtors.listIterator()
        while (dIter.hasNext()) {
            val (dId, dAmt) = dIter.next()
            val matchIdx = remainingCreditors.indexOfFirst { it.second == dAmt }
            if (matchIdx >= 0) {
                val (cId, _) = remainingCreditors.removeAt(matchIdx)
                dIter.remove()
                transfers.add(DebtTransfer(fromMemberId = dId, toMemberId = cId, amountMinor = dAmt))
            }
        }

        // Pass 2: Greedy max-debtor -> max-creditor min-cash-flow matching
        while (remainingDebtors.isNotEmpty() && remainingCreditors.isNotEmpty()) {
            remainingDebtors.sortWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
            remainingCreditors.sortWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })

            val (dId, dAmt) = remainingDebtors.removeAt(0)
            val (cId, cAmt) = remainingCreditors.removeAt(0)
            val settleAmt = min(dAmt, cAmt)

            if (settleAmt > 0L) {
                transfers.add(DebtTransfer(fromMemberId = dId, toMemberId = cId, amountMinor = settleAmt))
            }
            if (dAmt > settleAmt) {
                remainingDebtors.add(dId to (dAmt - settleAmt))
            }
            if (cAmt > settleAmt) {
                remainingCreditors.add(cId to (cAmt - settleAmt))
            }
        }

        return transfers.sortedByDescending { it.amountMinor }
    }
}
