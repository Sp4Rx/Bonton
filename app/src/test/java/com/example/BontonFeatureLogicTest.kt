package com.example

import com.example.domain.engine.BillPermissions
import com.example.domain.engine.CategorySpending
import com.example.domain.engine.CsvExpenseRow
import com.example.domain.engine.CsvSettlementRow
import com.example.domain.engine.LedgerCsvExporter
import com.example.domain.engine.PermissionMember
import com.example.domain.engine.UpiPaymentLink
import com.example.domain.model.GovernanceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class BontonFeatureLogicTest {

    private val members = listOf(
        PermissionMember("leader", "nd_leader"),
        PermissionMember("friend", "nd_friend"),
        PermissionMember("shadow", null)
    )

    @Test
    fun everyoneCanManageBillsInCollaborativeGroups() {
        assertTrue(BillPermissions.canManageBills(GovernanceMode.COLLABORATIVE.name, "leader", members, "nd_friend"))
        assertTrue(BillPermissions.canManageBills(GovernanceMode.COLLABORATIVE.name, "leader", members, "nd_unknown"))
    }

    @Test
    fun onlyLeaderPhoneCanManageBillsWhenLocked() {
        val locked = GovernanceMode.TREASURER_LOCKED.name
        assertTrue(BillPermissions.canManageBills(locked, "leader", members, "nd_leader"))
        assertFalse(BillPermissions.canManageBills(locked, "leader", members, "nd_friend"))
        assertFalse(BillPermissions.canManageBills(locked, "leader", members, "nd_unknown"))
        // A shadow leader (no phone linked) means nobody's phone can claim to be the leader.
        assertFalse(BillPermissions.canManageBills(locked, "shadow", members, "nd_friend"))
        // Missing leader record fails closed.
        assertFalse(BillPermissions.canManageBills(locked, "ghost", members, "nd_leader"))
    }

    @Test
    fun upiLinkIsWellFormedAndEncoded() {
        val link = UpiPaymentLink.build(
            payeeVpa = " Priya.Sharma@okaxis ",
            payeeName = "Priya Sharma",
            amountMinor = 125050L,
            note = "Bonton: Goa Trip & stuff"
        )
        assertEquals(
            "upi://pay?pa=priya.sharma%40okaxis&pn=Priya%20Sharma&am=1250.50&cu=INR&tn=Bonton%3A%20Goa%20Trip%20%26%20stuff",
            link
        )
    }

    @Test
    fun upiAmountsAndVpaValidation() {
        assertEquals("0.05", UpiPaymentLink.formatAmount(5L))
        assertEquals("100.00", UpiPaymentLink.formatAmount(10000L))
        assertTrue(UpiPaymentLink.isValidVpa("rahul@ybl"))
        assertTrue(UpiPaymentLink.isValidVpa("9876543210@paytm"))
        assertFalse(UpiPaymentLink.isValidVpa("rahul"))
        assertFalse(UpiPaymentLink.isValidVpa("rahul@"))
        assertFalse(UpiPaymentLink.isValidVpa("ra hul@ybl"))
        assertFalse(UpiPaymentLink.isValidVpa("rahul@ybl&am=1"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun upiRejectsZeroAmount() {
        UpiPaymentLink.build("rahul@ybl", "Rahul", 0L, "x")
    }

    @Test
    fun csvExportEscapesAndSortsRows() {
        val csv = LedgerCsvExporter.export(
            expenses = listOf(
                CsvExpenseRow(
                    dateMillis = 86_400_000L * 2,
                    title = "Dinner, \"Fisherman's Wharf\"",
                    category = "FOOD",
                    totalMinor = 300000L,
                    paidBy = listOf("Asha" to 300000L),
                    owedBy = listOf("Asha" to 150000L, "Ravi" to 150000L),
                    notes = "=HYPERLINK(\"evil\")"
                )
            ),
            settlements = listOf(
                CsvSettlementRow(86_400_000L, "Ravi", "Asha", 5000L, "UPI", "")
            ),
            currencyCode = "INR",
            timeZone = TimeZone.getTimeZone("UTC")
        )
        val lines = csv.split("\r\n").filter { it.isNotEmpty() }
        assertEquals(3, lines.size)
        assertEquals(LedgerCsvExporter.HEADER.joinToString(","), lines[0])
        assertEquals("1970-01-02,Payment,Ravi paid Asha,UPI,50.00,INR,Ravi,Asha,", lines[1])
        assertTrue(lines[2].startsWith("1970-01-03,Bill,\"Dinner, \"\"Fisherman's Wharf\"\"\",FOOD,3000.00,INR,Asha 3000.00,Asha 1500.00; Ravi 1500.00,"))
        // Formula injection neutralised
        assertTrue(lines[2].endsWith("\"'=HYPERLINK(\"\"evil\"\")\""))
    }

    @Test
    fun csvFileNameIsSafe() {
        assertEquals("bonton_goa_trip_2026.csv", LedgerCsvExporter.suggestedFileName("Goa Trip / 2026!"))
        assertEquals("bonton_group.csv", LedgerCsvExporter.suggestedFileName("  ***  "))
    }

    @Test
    fun categoryBreakdownIgnoresDeletedAndSortsBySpend() {
        val result = CategorySpending.breakdown(
            listOf(
                CategorySpending.Input("FOOD", 3000L, false),
                CategorySpending.Input("STAY", 6000L, false),
                CategorySpending.Input("FOOD", 1000L, false),
                CategorySpending.Input("FUEL", 9999L, true)
            )
        )
        assertEquals(listOf("STAY", "FOOD"), result.map { it.category })
        assertEquals(4000L, result[1].totalMinor)
        assertEquals(2, result[1].billCount)
        assertEquals(0.6f, result[0].fraction, 0.0001f)
        assertTrue(CategorySpending.breakdown(emptyList()).isEmpty())
    }
}
