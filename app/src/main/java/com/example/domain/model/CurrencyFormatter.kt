package com.example.domain.model

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

data class CurrencySpec(
    val code: String,
    val symbol: String,
    val name: String,
    val minorDigits: Int = 2
)

/**
 * India-first exact minor-unit currency formatter.
 * Defaults to INR (₹) with natural Indian Lakh/Crore comma grouping (e.g. ₹1,25,000),
 * omitting trailing .00 for crisp whole-amount readability while keeping paise when non-zero.
 */
object CurrencyFormatter {

    const val DEFAULT_CURRENCY_CODE = "INR"

    val supportedCurrencies: List<CurrencySpec> = listOf(
        CurrencySpec("INR", "₹", "Indian Rupee", 2),
        CurrencySpec("USD", "$", "US Dollar", 2),
        CurrencySpec("EUR", "€", "Euro", 2),
        CurrencySpec("GBP", "£", "British Pound", 2),
        CurrencySpec("AED", "AED ", "UAE Dirham", 2),
        CurrencySpec("SGD", "S$", "Singapore Dollar", 2),
        CurrencySpec("THB", "฿", "Thai Baht", 2)
    )

    fun specFor(code: String): CurrencySpec =
        supportedCurrencies.firstOrNull { it.code.equals(code, ignoreCase = true) }
            ?: supportedCurrencies.first()

    fun format(amountMinor: Long, currencyCode: String = DEFAULT_CURRENCY_CODE, showPlus: Boolean = false): String {
        val spec = specFor(currencyCode)
        val sign = when {
            amountMinor < 0L -> "-"
            amountMinor > 0L && showPlus -> "+"
            else -> ""
        }
        val absMinor = abs(amountMinor)
        if (spec.minorDigits == 0) {
            return "$sign${spec.symbol}${formatGrouped(absMinor, spec.code)}"
        }
        val whole = absMinor / 100L
        val frac = absMinor % 100L
        val wholeStr = formatGrouped(whole, spec.code)
        return if (frac == 0L) {
            "$sign${spec.symbol}$wholeStr"
        } else {
            "$sign${spec.symbol}$wholeStr.%02d".format(Locale.US, frac)
        }
    }

    private fun formatGrouped(whole: Long, currencyCode: String): String {
        if (!currencyCode.equals("INR", ignoreCase = true)) {
            return NumberFormat.getIntegerInstance(Locale.US).format(whole)
        }
        // Indian numbering system: last 3 digits, then groups of 2 (e.g. 12,34,567)
        val digits = whole.toString()
        if (digits.length <= 3) return digits
        val lastThree = digits.takeLast(3)
        val leading = digits.dropLast(3)
        val sb = StringBuilder()
        var rem = leading.length % 2
        if (rem == 0) rem = 2
        var idx = 0
        while (idx < leading.length) {
            if (sb.isNotEmpty()) sb.append(',')
            val end = (idx + rem).coerceAtMost(leading.length)
            sb.append(leading.substring(idx, end))
            idx = end
            rem = 2
        }
        sb.append(',').append(lastThree)
        return sb.toString()
    }

    fun parseToMinorUnits(raw: String, currencyCode: String = DEFAULT_CURRENCY_CODE): Long? {
        val cleaned = raw.trim().replace(",", "").replace("₹", "").trim()
        if (cleaned.isEmpty()) return null
        val spec = specFor(currencyCode)
        val value = cleaned.toDoubleOrNull() ?: return null
        if (value < 0.0) return null
        return if (spec.minorDigits == 0) {
            value.roundToLong()
        } else {
            (value * 100.0).roundToLong()
        }
    }

    fun minorToEditableString(amountMinor: Long, currencyCode: String = DEFAULT_CURRENCY_CODE): String {
        if (amountMinor <= 0L) return ""
        val spec = specFor(currencyCode)
        if (spec.minorDigits == 0) return amountMinor.toString()
        val whole = amountMinor / 100L
        val frac = amountMinor % 100L
        return if (frac == 0L) whole.toString() else "%d.%02d".format(Locale.US, whole, frac)
    }
}
