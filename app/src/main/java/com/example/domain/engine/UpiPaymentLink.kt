package com.example.domain.engine

import java.net.URLEncoder

/**
 * Builds standard NPCI `upi://pay` deep links that GPay, PhonePe, Paytm, BHIM and other
 * UPI apps understand, so a member can pay a friend the exact settle-up amount in one tap.
 */
object UpiPaymentLink {

    // VPA format: handle@psp — letters, digits, dot, hyphen, underscore; PSP is letters/digits.
    private val VPA_REGEX = Regex("^[a-zA-Z0-9._-]{2,256}@[a-zA-Z][a-zA-Z0-9.-]{1,63}$")

    fun normalizeVpa(raw: String): String = raw.trim().lowercase()

    fun isValidVpa(raw: String): Boolean = VPA_REGEX.matches(normalizeVpa(raw))

    /** Formats paise as a rupee string with exactly two decimals, e.g. 12550 -> "125.50". */
    fun formatAmount(amountMinor: Long): String {
        require(amountMinor > 0) { "UPI amount must be positive" }
        val rupees = amountMinor / 100
        val paise = amountMinor % 100
        return "$rupees.${paise.toString().padStart(2, '0')}"
    }

    /**
     * @param payeeVpa UPI ID of the person receiving money (e.g. `priya@okaxis`).
     * @param payeeName Display name shown in the UPI app.
     * @param amountMinor Amount in paise.
     * @param note Short transaction note (UPI apps truncate long notes; we cap at 50 chars).
     */
    fun build(
        payeeVpa: String,
        payeeName: String,
        amountMinor: Long,
        note: String,
        currencyCode: String = "INR"
    ): String {
        val vpa = normalizeVpa(payeeVpa)
        require(isValidVpa(vpa)) { "Invalid UPI ID" }
        val params = linkedMapOf(
            "pa" to vpa,
            "pn" to payeeName.trim().ifBlank { "Friend" }.take(40),
            "am" to formatAmount(amountMinor),
            "cu" to currencyCode.uppercase(),
            "tn" to note.trim().take(50)
        )
        return "upi://pay?" + params.entries.joinToString("&") { (k, v) -> "$k=${encode(v)}" }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
