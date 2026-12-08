package com.example.domain.engine

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class CsvExpenseRow(
    val dateMillis: Long,
    val title: String,
    val category: String,
    val totalMinor: Long,
    val paidBy: List<Pair<String, Long>>,
    val owedBy: List<Pair<String, Long>>,
    val notes: String
)

data class CsvSettlementRow(
    val dateMillis: Long,
    val fromName: String,
    val toName: String,
    val amountMinor: Long,
    val method: String,
    val note: String
)

/**
 * Exports a group's ledger as RFC-4180 CSV that opens cleanly in Excel / Google Sheets.
 * Amounts are written as plain decimals (no currency symbol or lakh grouping) so they
 * stay numeric in spreadsheets.
 */
object LedgerCsvExporter {

    val HEADER = listOf("Date", "Type", "Description", "Category", "Amount", "Currency", "Paid by", "Split between", "Notes")

    fun export(
        expenses: List<CsvExpenseRow>,
        settlements: List<CsvSettlementRow>,
        currencyCode: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { this.timeZone = timeZone }
        val rows = mutableListOf<Pair<Long, List<String>>>()
        expenses.forEach { e ->
            rows += e.dateMillis to listOf(
                dateFormat.format(Date(e.dateMillis)),
                "Bill",
                e.title,
                e.category,
                plainAmount(e.totalMinor),
                currencyCode,
                e.paidBy.joinToString("; ") { (name, amt) -> "$name ${plainAmount(amt)}" },
                e.owedBy.joinToString("; ") { (name, amt) -> "$name ${plainAmount(amt)}" },
                e.notes
            )
        }
        settlements.forEach { s ->
            rows += s.dateMillis to listOf(
                dateFormat.format(Date(s.dateMillis)),
                "Payment",
                "${s.fromName} paid ${s.toName}",
                s.method,
                plainAmount(s.amountMinor),
                currencyCode,
                s.fromName,
                s.toName,
                s.note
            )
        }
        val sorted = rows.sortedBy { it.first }.map { it.second }
        return buildString {
            append(HEADER.joinToString(",") { escape(it) }).append("\r\n")
            sorted.forEach { cols -> append(cols.joinToString(",") { escape(it) }).append("\r\n") }
        }
    }

    fun plainAmount(amountMinor: Long): String {
        val negative = amountMinor < 0
        val abs = kotlin.math.abs(amountMinor)
        val text = "${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
        return if (negative) "-$text" else text
    }

    /** Quotes a field when needed and neutralises spreadsheet formula injection. */
    fun escape(raw: String): String {
        var value = raw
        if (value.isNotEmpty() && value[0] in "=+-@\t\r") value = "'$value"
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) "\"" + value.replace("\"", "\"\"") + "\"" else value
    }

    fun suggestedFileName(groupName: String): String {
        val safe = groupName.trim().replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').ifBlank { "group" }
        return "bonton_${safe.lowercase()}.csv"
    }
}
