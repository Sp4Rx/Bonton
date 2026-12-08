package com.example.data.share

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Turns a `BONTON:` share code into a QR module matrix (true = dark module) so a friend can
 * scan it with any QR scanner / camera app and paste it into "Use Code" — no typing, Wi-Fi
 * or Bluetooth needed.
 */
object QrMatrixEncoder {

    /**
     * A QR code at the lowest error-correction level holds at most 2,953 bytes. Longer share
     * codes (big groups) don't fit; the UI falls back to copy/send/file sharing for those.
     */
    const val MAX_QR_BYTES = 2_900

    fun fits(text: String): Boolean = text.toByteArray(Charsets.UTF_8).size <= MAX_QR_BYTES

    fun encode(text: String): Array<BooleanArray>? {
        if (text.isBlank() || !fits(text)) return null
        val level = if (text.length <= 1_200) ErrorCorrectionLevel.M else ErrorCorrectionLevel.L
        return try {
            val matrix = QRCodeWriter().encode(
                text,
                BarcodeFormat.QR_CODE,
                0,
                0,
                mapOf(
                    EncodeHintType.ERROR_CORRECTION to level,
                    EncodeHintType.MARGIN to 1,
                    EncodeHintType.CHARACTER_SET to "UTF-8"
                )
            )
            Array(matrix.height) { y -> BooleanArray(matrix.width) { x -> matrix.get(x, y) } }
        } catch (e: WriterException) {
            null
        }
    }
}
