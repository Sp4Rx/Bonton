package com.example.data.crdt

import com.example.data.local.LedgerOpEntity
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@JsonClass(generateAdapter = true)
data class GroupUpsertPayload(
    val id: String,
    val name: String,
    val category: String,
    val currencyCode: String,
    val governanceMode: String,
    val treasurerMemberId: String,
    val simplifyDebts: Boolean,
    val syncSecret: String,
    val inviteJoinKey: String,
    val createdAtMillis: Long,
    val isArchived: Boolean = false
)

@JsonClass(generateAdapter = true)
data class MemberUpsertPayload(
    val id: String,
    val groupId: String,
    val displayName: String,
    val avatarColorIndex: Int,
    val deviceNodeId: String?,
    val role: String,
    val isArchived: Boolean = false,
    /**
     * Optional UPI ID. `null` means "unchanged / unknown" (older app versions never send it),
     * an empty string clears it.
     */
    val upiId: String? = null
)

@JsonClass(generateAdapter = true)
data class PayerWireDto(
    val memberId: String,
    val paidAmountMinor: Long
)

@JsonClass(generateAdapter = true)
data class ShareWireDto(
    val memberId: String,
    val owedAmountMinor: Long,
    val inputValue: Double
)

@JsonClass(generateAdapter = true)
data class ExpenseUpsertPayload(
    val id: String,
    val groupId: String,
    val title: String,
    val category: String,
    val totalAmountMinor: Long,
    val currencyCode: String,
    val expenseDateMillis: Long,
    val notes: String,
    val splitType: String,
    val createdByMemberId: String,
    val payers: List<PayerWireDto>,
    val shares: List<ShareWireDto>
)

@JsonClass(generateAdapter = true)
data class ExpenseDeletePayload(
    val id: String,
    val groupId: String
)

@JsonClass(generateAdapter = true)
data class SettlementUpsertPayload(
    val id: String,
    val groupId: String,
    val fromMemberId: String,
    val toMemberId: String,
    val amountMinor: Long,
    val method: String,
    val note: String,
    val settledAtMillis: Long
)

@JsonClass(generateAdapter = true)
data class SettlementDeletePayload(
    val id: String,
    val groupId: String
)

@JsonClass(generateAdapter = true)
data class WireLedgerOp(
    val opId: String,
    val groupId: String,
    val entityType: String,
    val entityId: String,
    val opType: String,
    val payloadJson: String,
    val hlcPhysicalMs: Long,
    val hlcLogical: Int,
    val nodeId: String,
    val hlcKey: String,
    val authorMemberId: String
)

@JsonClass(generateAdapter = true)
data class DeltaEnvelope(
    val version: Int = 2,
    val groupId: String,
    val groupName: String,
    val senderNodeId: String,
    val senderName: String,
    val createdAtMillis: Long,
    val encrypted: Boolean = true,
    /** Included only on direct close-range / invite handshakes so new peers can unlock the group vault. */
    val inviteKeyMaterial: String? = null,
    val isJoinHello: Boolean = false,
    val ops: List<WireLedgerOp>,
    val checksumSha256: String
)

object CrdtJsonCodec {

    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val envelopeAdapter = moshi.adapter(DeltaEnvelope::class.java)
    val groupAdapter = moshi.adapter(GroupUpsertPayload::class.java)
    val memberAdapter = moshi.adapter(MemberUpsertPayload::class.java)
    val expenseAdapter = moshi.adapter(ExpenseUpsertPayload::class.java)
    val expenseDeleteAdapter = moshi.adapter(ExpenseDeletePayload::class.java)
    val settlementAdapter = moshi.adapter(SettlementUpsertPayload::class.java)
    val settlementDeleteAdapter = moshi.adapter(SettlementDeletePayload::class.java)

    const val DELTA_CODE_PREFIX = "BONTON:"
    const val LEGACY_CODE_PREFIX_V2 = "ONDA2:"
    const val LEGACY_CODE_PREFIX = "ONDA1:"

    fun toWire(op: LedgerOpEntity, encryptWithSecret: String? = null): WireLedgerOp {
        val wirePayload = if (!encryptWithSecret.isNullOrBlank()) {
            EndToEndCrypto.encrypt(op.payloadJson, encryptWithSecret)
        } else {
            op.payloadJson
        }
        return WireLedgerOp(
            opId = op.opId,
            groupId = op.groupId,
            entityType = op.entityType,
            entityId = op.entityId,
            opType = op.opType,
            payloadJson = wirePayload,
            hlcPhysicalMs = op.hlcPhysicalMs,
            hlcLogical = op.hlcLogical,
            nodeId = op.nodeId,
            hlcKey = op.hlcKey,
            authorMemberId = op.authorMemberId
        )
    }

    fun fromWire(
        wire: WireLedgerOp,
        decryptWithSecret: String? = null,
        syncedToCloud: Boolean = false,
        serverSeq: Long = 0L
    ): LedgerOpEntity {
        val plainPayload = if (!decryptWithSecret.isNullOrBlank() && EndToEndCrypto.isEncrypted(wire.payloadJson)) {
            EndToEndCrypto.decrypt(wire.payloadJson, decryptWithSecret)
        } else {
            wire.payloadJson
        }
        return LedgerOpEntity(
            opId = wire.opId,
            groupId = wire.groupId,
            entityType = wire.entityType,
            entityId = wire.entityId,
            opType = wire.opType,
            payloadJson = plainPayload,
            hlcPhysicalMs = wire.hlcPhysicalMs,
            hlcLogical = wire.hlcLogical,
            nodeId = wire.nodeId,
            hlcKey = wire.hlcKey,
            authorMemberId = wire.authorMemberId,
            syncedToCloud = syncedToCloud,
            cloudServerSeq = serverSeq
        )
    }

    fun buildEnvelope(
        groupId: String,
        groupName: String,
        senderNodeId: String,
        senderName: String,
        ops: List<LedgerOpEntity>,
        groupSecret: String,
        includeKeyForNewPeer: Boolean = true
    ): DeltaEnvelope {
        val wireOps = ops.map { toWire(it, encryptWithSecret = groupSecret) }
        val digestInput = buildDigestInput(groupId, wireOps)
        return DeltaEnvelope(
            version = 2,
            groupId = groupId,
            groupName = groupName,
            senderNodeId = senderNodeId,
            senderName = senderName,
            createdAtMillis = System.currentTimeMillis(),
            encrypted = true,
            inviteKeyMaterial = if (includeKeyForNewPeer) groupSecret else null,
            isJoinHello = false,
            ops = wireOps,
            checksumSha256 = sha256Hex(digestInput)
        )
    }

    fun buildJoinHelloEnvelope(senderNodeId: String, senderName: String): DeltaEnvelope {
        val digestInput = buildDigestInput("JOIN_HELLO", emptyList())
        return DeltaEnvelope(
            version = 2,
            groupId = "JOIN_HELLO",
            groupName = "",
            senderNodeId = senderNodeId,
            senderName = senderName,
            createdAtMillis = System.currentTimeMillis(),
            encrypted = false,
            inviteKeyMaterial = null,
            isJoinHello = true,
            ops = emptyList(),
            checksumSha256 = sha256Hex(digestInput)
        )
    }

    fun verifyEnvelope(envelope: DeltaEnvelope): Boolean {
        val digestInput = buildDigestInput(envelope.groupId, envelope.ops)
        return sha256Hex(digestInput).equals(envelope.checksumSha256, ignoreCase = true)
    }

    private fun buildDigestInput(groupId: String, ops: List<WireLedgerOp>): String = buildString {
        append(groupId).append('|')
        ops.forEach { append(it.opId).append(':').append(it.hlcKey).append(';') }
    }

    fun serializeEnvelopeJson(envelope: DeltaEnvelope): String = envelopeAdapter.toJson(envelope)

    fun parseEnvelopeJson(json: String): DeltaEnvelope? = runCatching {
        envelopeAdapter.fromJson(json)
    }.getOrNull()

    fun encodeCompactDeltaCode(envelope: DeltaEnvelope): String {
        val jsonBytes = serializeEnvelopeJson(envelope).toByteArray(Charsets.UTF_8)
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(jsonBytes) }
        return DELTA_CODE_PREFIX + PortableBase64.encode(baos.toByteArray())
    }

    fun decodeCompactDeltaCode(rawText: String): DeltaEnvelope? = runCatching {
        val trimmed = rawText.trim()
        val json = when {
            trimmed.startsWith(DELTA_CODE_PREFIX) -> {
                val compressed = PortableBase64.decode(trimmed.removePrefix(DELTA_CODE_PREFIX))
                GZIPInputStream(ByteArrayInputStream(compressed)).bufferedReader(Charsets.UTF_8).readText()
            }
            trimmed.startsWith(LEGACY_CODE_PREFIX_V2) -> {
                val compressed = PortableBase64.decode(trimmed.removePrefix(LEGACY_CODE_PREFIX_V2))
                GZIPInputStream(ByteArrayInputStream(compressed)).bufferedReader(Charsets.UTF_8).readText()
            }
            trimmed.startsWith(LEGACY_CODE_PREFIX) -> {
                val compressed = PortableBase64.decode(trimmed.removePrefix(LEGACY_CODE_PREFIX))
                GZIPInputStream(ByteArrayInputStream(compressed)).bufferedReader(Charsets.UTF_8).readText()
            }
            else -> trimmed
        }
        parseEnvelopeJson(json)?.takeIf { verifyEnvelope(it) }
    }.getOrNull()

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun hmacSha256Hex(secret: String, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256")
        mac.init(keySpec)
        val bytes = mac.doFinal(message.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
