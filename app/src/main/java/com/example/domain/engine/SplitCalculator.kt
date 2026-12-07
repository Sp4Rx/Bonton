package com.example.domain.engine

import com.example.domain.model.SplitType
import kotlin.math.abs

data class ComputedShare(
    val memberId: String,
    val owedMinor: Long,
    val inputValue: Double
)

sealed class SplitValidationResult {
    data class Valid(val shares: List<ComputedShare>) : SplitValidationResult()
    data class Invalid(val message: String, val remainingMinor: Long = 0L) : SplitValidationResult()
}

/**
 * Exact integer minor-unit split calculator supporting Equal, Exact, Percentage, and Shares.
 * Always guarantees sum(owedMinor) == totalAmountMinor with deterministic penny remainder distribution.
 */
object SplitCalculator {

    fun calculate(
        totalAmountMinor: Long,
        splitType: SplitType,
        participantIds: List<String>,
        exactAmountsMinor: Map<String, Long> = emptyMap(),
        percentages: Map<String, Double> = emptyMap(),
        shareWeights: Map<String, Double> = emptyMap()
    ): SplitValidationResult {
        if (totalAmountMinor <= 0L) {
            return SplitValidationResult.Invalid("Enter an amount greater than zero")
        }
        val orderedIds = participantIds.distinct()
        if (orderedIds.isEmpty()) {
            return SplitValidationResult.Invalid("Select at least one group member")
        }

        return when (splitType) {
            SplitType.EQUAL -> calculateEqual(totalAmountMinor, orderedIds)
            SplitType.EXACT -> calculateExact(totalAmountMinor, orderedIds, exactAmountsMinor)
            SplitType.PERCENT -> calculatePercent(totalAmountMinor, orderedIds, percentages)
            SplitType.SHARES -> calculateShares(totalAmountMinor, orderedIds, shareWeights)
        }
    }

    private fun calculateEqual(totalMinor: Long, ids: List<String>): SplitValidationResult {
        val count = ids.size.toLong()
        val base = totalMinor / count
        val remainder = (totalMinor % count).toInt()
        val shares = ids.mapIndexed { idx, id ->
            val extra = if (idx < remainder) 1L else 0L
            ComputedShare(
                memberId = id,
                owedMinor = base + extra,
                inputValue = 1.0
            )
        }
        return SplitValidationResult.Valid(shares)
    }

    private fun calculateExact(
        totalMinor: Long,
        ids: List<String>,
        exactAmounts: Map<String, Long>
    ): SplitValidationResult {
        val shares = ids.map { id ->
            val amt = (exactAmounts[id] ?: 0L).coerceAtLeast(0L)
            ComputedShare(memberId = id, owedMinor = amt, inputValue = amt.toDouble())
        }
        val sum = shares.sumOf { it.owedMinor }
        val diff = totalMinor - sum
        if (diff != 0L) {
            val msg = if (diff > 0L) "Split is short" else "Split exceeds total"
            return SplitValidationResult.Invalid(msg, remainingMinor = diff)
        }
        return SplitValidationResult.Valid(shares.filter { it.owedMinor > 0L })
    }

    private fun calculatePercent(
        totalMinor: Long,
        ids: List<String>,
        percentages: Map<String, Double>
    ): SplitValidationResult {
        val pctList = ids.map { id -> id to (percentages[id] ?: 0.0).coerceAtLeast(0.0) }
        val totalPct = pctList.sumOf { it.second }
        if (abs(totalPct - 100.0) > 0.01) {
            val remainingPct = 100.0 - totalPct
            val msg = if (remainingPct > 0) {
                "Percentages need %.1f%% more (currently %.1f%%)".format(java.util.Locale.US, remainingPct, totalPct)
            } else {
                "Percentages exceed 100%% by %.1f%%".format(java.util.Locale.US, abs(remainingPct))
            }
            return SplitValidationResult.Invalid(msg)
        }
        return distributeByWeights(totalMinor, pctList)
    }

    private fun calculateShares(
        totalMinor: Long,
        ids: List<String>,
        weights: Map<String, Double>
    ): SplitValidationResult {
        val weightList = ids.map { id -> id to (weights[id] ?: 1.0).coerceAtLeast(0.0) }
        val totalWeight = weightList.sumOf { it.second }
        if (totalWeight <= 0.0) {
            return SplitValidationResult.Invalid("Assign at least one positive share")
        }
        return distributeByWeights(totalMinor, weightList)
    }

    /**
     * Largest-remainder (Hamilton) method so weighted splits always sum strictly to [totalMinor].
     */
    private fun distributeByWeights(
        totalMinor: Long,
        weightedIds: List<Pair<String, Double>>
    ): SplitValidationResult {
        val active = weightedIds.filter { it.second > 0.0 }
        val sumWeights = active.sumOf { it.second }
        if (active.isEmpty() || sumWeights <= 0.0) {
            return SplitValidationResult.Invalid("Select at least one member with a positive weight")
        }

        data class Bucket(val id: String, val weight: Double, val floorMinor: Long, val frac: Double)

        val buckets = active.map { (id, weight) ->
            val exact = totalMinor.toDouble() * (weight / sumWeights)
            val floored = kotlin.math.floor(exact).toLong()
            Bucket(id, weight, floored, exact - floored)
        }
        var remainder = (totalMinor - buckets.sumOf { it.floorMinor }).toInt()
        val extraIds = buckets
            .sortedWith(compareByDescending<Bucket> { it.frac }.thenBy { it.id })
            .take(remainder.coerceAtLeast(0))
            .map { it.id }
            .toSet()

        val result = buckets.map { b ->
            val bonus = if (b.id in extraIds) 1L else 0L
            ComputedShare(
                memberId = b.id,
                owedMinor = b.floorMinor + bonus,
                inputValue = b.weight
            )
        }
        return SplitValidationResult.Valid(result)
    }
}
