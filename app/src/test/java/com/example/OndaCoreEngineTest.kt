package com.example

import com.example.data.crdt.EndToEndCrypto
import com.example.domain.engine.DebtSimplifier
import com.example.domain.engine.LedgerExpenseInput
import com.example.domain.engine.LedgerSettlementInput
import com.example.domain.engine.SplitCalculator
import com.example.domain.engine.SplitValidationResult
import com.example.domain.model.CurrencyFormatter
import com.example.domain.model.HlcClockSource
import com.example.domain.model.HybridLogicalClock
import com.example.domain.model.SplitType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OndaCoreEngineTest {

    @Test
    fun equalSplitDistributesRemainderDeterministicallyToExactCent() {
        val result = SplitCalculator.calculate(
            totalAmountMinor = 1000L, // ₹10.00 split 3 ways -> 334, 333, 333
            splitType = SplitType.EQUAL,
            participantIds = listOf("alice", "bob", "charlie")
        )
        assertTrue(result is SplitValidationResult.Valid)
        val shares = (result as SplitValidationResult.Valid).shares
        assertEquals(1000L, shares.sumOf { it.owedMinor })
        assertEquals(334L, shares[0].owedMinor)
        assertEquals(333L, shares[1].owedMinor)
        assertEquals(333L, shares[2].owedMinor)
    }

    @Test
    fun percentageAndSharesSplitConserveTotalMinorUnits() {
        val pctResult = SplitCalculator.calculate(
            totalAmountMinor = 999L,
            splitType = SplitType.PERCENT,
            participantIds = listOf("a", "b", "c"),
            percentages = mapOf("a" to 50.0, "b" to 25.0, "c" to 25.0)
        )
        assertTrue(pctResult is SplitValidationResult.Valid)
        assertEquals(999L, (pctResult as SplitValidationResult.Valid).shares.sumOf { it.owedMinor })

        val shareResult = SplitCalculator.calculate(
            totalAmountMinor = 1000L,
            splitType = SplitType.SHARES,
            participantIds = listOf("a", "b"),
            shareWeights = mapOf("a" to 2.0, "b" to 1.0)
        )
        assertTrue(shareResult is SplitValidationResult.Valid)
        val s = (shareResult as SplitValidationResult.Valid).shares
        assertEquals(1000L, s.sumOf { it.owedMinor })
        assertEquals(667L, s.first { it.memberId == "a" }.owedMinor)
        assertEquals(333L, s.first { it.memberId == "b" }.owedMinor)
    }

    @Test
    fun debtSimplifierReducesTransitiveChainWithoutAlteringNetBalances() {
        val report = DebtSimplifier.computeReport(
            memberIds = listOf("alice", "bob", "charlie"),
            expenses = listOf(
                LedgerExpenseInput(
                    expenseId = "e1",
                    isDeleted = false,
                    payers = listOf("bob" to 2000L),
                    shares = listOf("alice" to 2000L)
                ),
                LedgerExpenseInput(
                    expenseId = "e2",
                    isDeleted = false,
                    payers = listOf("charlie" to 2000L),
                    shares = listOf("bob" to 2000L)
                )
            ),
            settlements = emptyList()
        )

        assertEquals(2, report.directTransfers.size)
        assertEquals(1, report.simplifiedTransfers.size)
        val onlyTransfer = report.simplifiedTransfers.first()
        assertEquals("alice", onlyTransfer.fromMemberId)
        assertEquals("charlie", onlyTransfer.toMemberId)
        assertEquals(2000L, onlyTransfer.amountMinor)
        assertEquals(0L, report.memberBalances.values.sumOf { it.netMinor })
    }

    @Test
    fun settlementsClearBalancesCleanly() {
        val report = DebtSimplifier.computeReport(
            memberIds = listOf("alice", "bob"),
            expenses = listOf(
                LedgerExpenseInput(
                    expenseId = "e1",
                    isDeleted = false,
                    payers = listOf("alice" to 4000L),
                    shares = listOf("alice" to 2000L, "bob" to 2000L)
                )
            ),
            settlements = listOf(
                LedgerSettlementInput(
                    settlementId = "s1",
                    isDeleted = false,
                    fromMemberId = "bob",
                    toMemberId = "alice",
                    amountMinor = 2000L
                )
            )
        )

        assertTrue(report.simplifiedTransfers.isEmpty())
        assertEquals(0L, report.memberBalances["alice"]?.netMinor)
        assertEquals(0L, report.memberBalances["bob"]?.netMinor)
    }

    @Test
    fun hybridLogicalClockHandlesOfflineClockDriftMonotonically() {
        var localWallMs = 1_000_000L
        val clock = HlcClockSource("nodeA") { localWallMs }

        val t1 = clock.nextLocal()
        val remoteFuture = HybridLogicalClock(1_060_000L, 3, "nodeB")
        val merged = clock.observeRemote(remoteFuture)
        val t2 = clock.nextLocal()

        assertTrue(merged > remoteFuture)
        assertTrue(t2 > merged)
        assertTrue(t2.toWireString() > merged.toWireString())
        assertTrue(merged.toWireString() > t1.toWireString())
        assertEquals(t2, HybridLogicalClock.parse(t2.toWireString()))
    }

    @Test
    fun endToEndAesGcmEncryptsDecryptsAndRejectsTamperingOrWrongKey() {
        val secret = "goa-trip-secret-key-2026"
        val wrongSecret = "different-group-secret"
        val plaintext = """{"title":"Highway Dhaba Chai","totalAmountMinor":125000}"""

        val cipher1 = EndToEndCrypto.encrypt(plaintext, secret)
        val cipher2 = EndToEndCrypto.encrypt(plaintext, secret)

        assertTrue(EndToEndCrypto.isEncrypted(cipher1))
        assertNotEquals(plaintext, cipher1)
        assertNotEquals(cipher1, cipher2) // Unique 96-bit random IV per encryption
        assertEquals(plaintext, EndToEndCrypto.decrypt(cipher1, secret))
        assertEquals(plaintext, EndToEndCrypto.decrypt(cipher2, secret))

        // Wrong key must fail GCM authentication
        assertTrue(runCatching { EndToEndCrypto.decrypt(cipher1, wrongSecret) }.isFailure)

        // Tampered ciphertext must fail GCM authentication
        val tampered = cipher1.dropLast(2) + if (cipher1.endsWith("AA")) "BB" else "AA"
        assertTrue(runCatching { EndToEndCrypto.decrypt(tampered, secret) }.isFailure)
    }

    @Test
    fun currencyFormatterFormatsIndianLakhCroreAndSymbolicCurrencies() {
        assertEquals("₹500", CurrencyFormatter.format(50_000L, "INR"))
        assertEquals("₹1,250.50", CurrencyFormatter.format(125_050L, "INR"))
        assertEquals("₹1,25,000", CurrencyFormatter.format(12_500_000L, "INR"))
        assertEquals("₹1,23,45,678", CurrencyFormatter.format(1_234_567_800L, "INR"))
        // Symbolic change keeps exact number without rate conversion
        assertEquals("$125,000", CurrencyFormatter.format(12_500_000L, "USD"))
    }
}
