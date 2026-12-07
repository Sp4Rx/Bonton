package com.example.data.crdt

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * End-to-End Encryption (AES-256-GCM) for Onda group ledgers.
 *
 * - Derives a 256-bit AES key from each group's shared secret (which never leaves group members' devices).
 * - Uses a fresh 96-bit random IV per encrypted payload and a 128-bit GCM authentication tag.
 * - Used for both Cloudflare Workers + D1 edge backup (zero-knowledge server storage) and
 *   local P2P transport framing.
 */
object EndToEndCrypto {

    const val CIPHER_PREFIX = "E2EE1:"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val secureRandom = SecureRandom()

    fun isEncrypted(value: String): Boolean = value.startsWith(CIPHER_PREFIX)

    fun encrypt(plaintext: String, groupSecret: String): String {
        val keySpec = deriveAesKey(groupSecret)
        val iv = ByteArray(IV_BYTES)
        secureRandom.nextBytes(iv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)

        return CIPHER_PREFIX + PortableBase64.encode(combined)
    }

    fun decrypt(payload: String, groupSecret: String): String {
        if (!isEncrypted(payload)) return payload
        val raw = PortableBase64.decode(payload.removePrefix(CIPHER_PREFIX))
        require(raw.size > IV_BYTES + 16) { "Corrupted encrypted payload" }

        val iv = raw.copyOfRange(0, IV_BYTES)
        val ciphertext = raw.copyOfRange(IV_BYTES, raw.size)

        val keySpec = deriveAesKey(groupSecret)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, iv))
        val plainBytes = cipher.doFinal(ciphertext)
        return String(plainBytes, Charsets.UTF_8)
    }

    private fun deriveAesKey(groupSecret: String): SecretKeySpec {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(("onda-e2ee-v1:$groupSecret").toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }
}

/**
 * Pure Kotlin RFC-4648 Base64 codec so E2EE works identically on Android API 24+ and JVM unit tests.
 */
internal object PortableBase64 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val DECODE_TABLE = IntArray(128) { -1 }.apply {
        ALPHABET.forEachIndexed { i, c -> this[c.code] = i }
    }

    fun encode(data: ByteArray): String {
        val out = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i++].toInt() and 0xFF
            val hasB1 = i < data.size
            val b1 = if (hasB1) data[i++].toInt() and 0xFF else 0
            val hasB2 = i < data.size
            val b2 = if (hasB2) data[i++].toInt() and 0xFF else 0

            out.append(ALPHABET[b0 ushr 2])
            out.append(ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            out.append(if (hasB1) ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
            out.append(if (hasB2) ALPHABET[b2 and 0x3F] else '=')
        }
        return out.toString()
    }

    fun decode(input: String): ByteArray {
        val clean = input.trim().filter { it != '\n' && it != '\r' && it != ' ' }
        require(clean.length % 4 == 0) { "Invalid Base64 length" }
        val padding = when {
            clean.endsWith("==") -> 2
            clean.endsWith("=") -> 1
            else -> 0
        }
        val outLen = (clean.length / 4) * 3 - padding
        val out = ByteArray(outLen)
        var outIdx = 0
        var i = 0
        while (i < clean.length) {
            val c0 = decodeChar(clean[i++])
            val c1 = decodeChar(clean[i++])
            val c2Char = clean[i++]
            val c3Char = clean[i++]
            val c2 = if (c2Char == '=') 0 else decodeChar(c2Char)
            val c3 = if (c3Char == '=') 0 else decodeChar(c3Char)

            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            if (outIdx < outLen) out[outIdx++] = ((triple ushr 16) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = ((triple ushr 8) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = (triple and 0xFF).toByte()
        }
        return out
    }

    private fun decodeChar(c: Char): Int {
        val v = if (c.code in 0..127) DECODE_TABLE[c.code] else -1
        require(v >= 0) { "Invalid Base64 character: $c" }
        return v
    }
}
