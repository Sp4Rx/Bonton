package com.example.syncpoc

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// ---------------------------------------------------------------- clock

data class Hlc(val ms: Long, val counter: Int, val node: String) : Comparable<Hlc> {
    override fun compareTo(other: Hlc) = compareValuesBy(this, other, Hlc::ms, Hlc::counter, Hlc::node)
}

class Clock(private val node: String, private val wall: () -> Long = System::currentTimeMillis) {
    private var last = Hlc(0, 0, node)

    @Synchronized
    fun now(): Hlc {
        val t = wall()
        last = if (t > last.ms) Hlc(t, 0, node) else Hlc(last.ms, last.counter + 1, node)
        return last
    }

    @Synchronized
    fun observe(remote: Hlc) {
        val ms = maxOf(wall(), last.ms, remote.ms)
        val counter = when {
            ms == last.ms && ms == remote.ms -> maxOf(last.counter, remote.counter) + 1
            ms == last.ms -> last.counter + 1
            ms == remote.ms -> remote.counter + 1
            else -> 0
        }
        last = Hlc(ms, counter, node)
    }
}

// ---------------------------------------------------------------- CRDT

/** One edit by one device. `seq` is that device's own 1-based counter, so (node, seq) is the op id. */
data class Op(val node: String, val seq: Long, val hlc: Hlc, val entityId: String, val fields: Map<String, String>)

const val DELETED = "_deleted"

/**
 * A group's replicated state: an append-only op log per device plus a field-level LWW map.
 * Every field keeps the op with the highest rank, so merging is commutative, associative and
 * idempotent: any delivery order gives the same state. Deletes are just a `_deleted` field.
 */
class Group(val id: String, val key: ByteArray, val leader: String, val leaderWins: Boolean) {
    private val log = mutableMapOf<String, MutableList<Op>>()
    private val state = mutableMapOf<String, MutableMap<String, Pair<String, Op>>>()
    private val encKey = SecretKeySpec(hmac(key, "bonton-enc"), "AES")
    val tag: ByteArray = hmac(key, "bonton-tag").copyOf(16) // shortcut: static tag lets observers link sessions, rotate per epoch before shipping

    private val rank = compareBy<Op> { if (leaderWins && it.node == leader) 1 else 0 }.thenBy { it.hlc }

    fun versionVector(): Map<String, Long> = log.mapValues { it.value.size.toLong() }

    /** Accepts only the next op of each device, so logs never have gaps. Returns false for dupes/gaps. */
    fun apply(op: Op): Boolean {
        val ops = log.getOrPut(op.node) { mutableListOf() }
        if (op.seq != ops.size + 1L) return false
        ops += op
        val fields = state.getOrPut(op.entityId) { mutableMapOf() }
        op.fields.forEach { (k, v) ->
            val cur = fields[k]
            if (cur == null || rank.compare(op, cur.second) > 0) fields[k] = v to op
        }
        return true
    }

    fun opsMissingFrom(peer: Map<String, Long>): List<Op> =
        log.flatMap { (node, ops) -> ops.drop((peer[node] ?: 0L).toInt()) }

    fun snapshot(): Map<String, Map<String, String>> = state.mapValues { e -> e.value.mapValues { it.value.first } }

    fun seal(msg: Msg): Frame = Frame(tag, gcmSeal(encKey, tag, Wire.encode(msg)))

    /** Throws on a wrong key or any tampered byte (GCM tag check). */
    fun open(f: Frame): Msg = Wire.decode(gcmOpen(encKey, f.tag, f.body))
}

// ---------------------------------------------------------------- wire

sealed class Msg {
    data class Summary(val vv: Map<String, Long>) : Msg()
    data class Ops(val ops: List<Op>) : Msg()
}

/** What travels over any transport (socket, BLE, file, a blind relay): an opaque group tag + ciphertext. */
class Frame(val tag: ByteArray, val body: ByteArray) {
    fun encode(): ByteArray = ByteArrayOutputStream().also { b ->
        DataOutputStream(b).run { writeShort(tag.size); write(tag); writeInt(body.size); write(body) }
    }.toByteArray()

    companion object {
        fun decode(bytes: ByteArray): Frame = DataInputStream(ByteArrayInputStream(bytes)).run {
            val tag = ByteArray(readUnsignedShort()).also { readFully(it) }
            Frame(tag, ByteArray(readInt()).also { readFully(it) })
        }
    }
}

internal object Wire {
    fun encode(m: Msg): ByteArray = ByteArrayOutputStream().also { b ->
        DataOutputStream(b).run {
            when (m) {
                is Msg.Summary -> {
                    writeByte(0); writeInt(m.vv.size)
                    m.vv.forEach { (n, s) -> writeUTF(n); writeLong(s) }
                }
                is Msg.Ops -> {
                    writeByte(1); writeInt(m.ops.size)
                    m.ops.forEach { op ->
                        writeUTF(op.node); writeLong(op.seq)
                        writeLong(op.hlc.ms); writeInt(op.hlc.counter)
                        writeUTF(op.entityId); writeInt(op.fields.size)
                        op.fields.forEach { (k, v) -> writeUTF(k); writeUTF(v) } // shortcut: writeUTF caps a value at 64 KB, fine for expense fields
                    }
                }
            }
        }
    }.toByteArray()

    fun decode(bytes: ByteArray): Msg = DataInputStream(ByteArrayInputStream(bytes)).run {
        when (readByte().toInt()) {
            0 -> Msg.Summary((1..readInt()).associate { readUTF() to readLong() })
            1 -> Msg.Ops((1..readInt()).map {
                val node = readUTF(); val seq = readLong()
                val hlc = Hlc(readLong(), readInt(), node)
                Op(node, seq, hlc, readUTF(), (1..readInt()).associate { readUTF() to readUTF() })
            })
            else -> error("unknown message type")
        }
    }
}

// ---------------------------------------------------------------- device

/** One phone. Holds any number of groups and syncs all shared ones with whichever peer it meets. */
class Replica(val node: String, wall: () -> Long = System::currentTimeMillis) {
    private val clock = Clock(node, wall)
    val groups = mutableMapOf<String, Group>()

    fun createGroup(id: String, leaderWins: Boolean = false): Group =
        Group(id, ByteArray(32).also(random::nextBytes), node, leaderWins).also { groups[id] = it }

    fun join(invite: Invite): Group =
        Group(invite.groupId, invite.key, invite.leader, invite.leaderWins).also { groups[it.id] = it }

    fun edit(groupId: String, entityId: String, vararg fields: Pair<String, String>) {
        val g = groups.getValue(groupId)
        val seq = (g.versionVector()[node] ?: 0L) + 1
        check(g.apply(Op(node, seq, clock.now(), entityId, fields.toMap())))
    }

    fun delete(groupId: String, entityId: String) = edit(groupId, entityId, DELETED to "true")

    /** Group key + full op log, for saving to disk. Keep it on the device: it contains the key. */
    fun export(groupId: String): ByteArray {
        val g = groups.getValue(groupId)
        val ops = Wire.encode(Msg.Ops(g.opsMissingFrom(emptyMap())))
        return ByteArrayOutputStream().also { b ->
            DataOutputStream(b).run { writeUTF(g.id); write(g.key); writeUTF(g.leader); writeBoolean(g.leaderWins); writeInt(ops.size); write(ops) }
        }.toByteArray()
    }

    fun import(bytes: ByteArray): Group = DataInputStream(ByteArrayInputStream(bytes)).run {
        val g = join(Invite(readUTF(), ByteArray(32).also { readFully(it) }, readUTF(), readBoolean()))
        val ops = (Wire.decode(ByteArray(readInt()).also { readFully(it) }) as Msg.Ops).ops
        ops.sortedWith(compareBy({ it.node }, { it.seq })).forEach { if (g.apply(it)) clock.observe(it.hlc) }
        g
    }

    /** Opening message of a session: one encrypted summary per group. Strangers see only random-looking tags. */
    fun hello(): List<Frame> = groups.values.map { it.seal(Msg.Summary(it.versionVector())) }

    /** Handles one frame and returns the frames to send back. Unknown groups and tampered frames are dropped. */
    fun receive(f: Frame): List<Frame> {
        val g = groups.values.firstOrNull { it.tag.contentEquals(f.tag) } ?: return emptyList()
        val msg = runCatching { g.open(f) }.getOrNull() ?: return emptyList()
        return when (msg) {
            is Msg.Summary -> buildList {
                val missing = g.opsMissingFrom(msg.vv)
                if (missing.isNotEmpty()) add(g.seal(Msg.Ops(missing)))
                val mine = g.versionVector()
                if (msg.vv.any { (n, s) -> s > (mine[n] ?: 0L) }) add(g.seal(Msg.Summary(mine)))
            }
            is Msg.Ops -> {
                msg.ops.sortedWith(compareBy({ it.node }, { it.seq })).forEach { if (g.apply(it)) clock.observe(it.hlc) }
                emptyList()
            }
        }
    }
}

/** Runs a full bidirectional session between two devices over serialized bytes. Returns frames exchanged. */
fun syncPair(a: Replica, b: Replica): Int {
    val queue = ArrayDeque(a.hello().map { b to it.encode() })
    var count = 0
    while (queue.isNotEmpty()) {
        val (to, bytes) = queue.removeFirst()
        count++
        val from = if (to === a) b else a
        to.receive(Frame.decode(bytes)).forEach { queue += from to it.encode() }
    }
    return count
}

// ---------------------------------------------------------------- pairing

data class Invite(val groupId: String, val key: ByteArray, val leader: String, val leaderWins: Boolean)

/**
 * Nearby pairing without sending the group key in the clear.
 * Flow: host sends commit(hostPub) -> guest sends guestPub -> host reveals hostPub -> both show sas().
 * The commitment stops a man-in-the-middle from grinding keys to match the 6-digit code.
 * Users compare the code; only then does the host send sealInvite().
 */
object Pairing {
    fun keyPair(): KeyPair = KeyPairGenerator.getInstance("X25519").generateKeyPair()

    fun commit(pub: ByteArray): ByteArray = sha256(pub)

    fun shared(mine: KeyPair, theirPub: ByteArray): ByteArray {
        val ka = KeyAgreement.getInstance("X25519")
        ka.init(mine.private)
        ka.doPhase(KeyFactory.getInstance("X25519").generatePublic(X509EncodedKeySpec(theirPub)), true)
        return sha256(ka.generateSecret())
    }

    fun sas(shared: ByteArray): String =
        "%06d".format(ByteBuffer.wrap(hmac(shared, "bonton-sas")).int.toLong().and(0xffffffffL) % 1_000_000)

    fun sealInvite(shared: ByteArray, inv: Invite): ByteArray = gcmSeal(
        SecretKeySpec(shared, "AES"), INVITE_AAD,
        ByteArrayOutputStream().also { b ->
            DataOutputStream(b).run { writeUTF(inv.groupId); write(inv.key); writeUTF(inv.leader); writeBoolean(inv.leaderWins) }
        }.toByteArray()
    )

    fun openInvite(shared: ByteArray, sealed: ByteArray): Invite =
        DataInputStream(ByteArrayInputStream(gcmOpen(SecretKeySpec(shared, "AES"), INVITE_AAD, sealed))).run {
            Invite(readUTF(), ByteArray(32).also { readFully(it) }, readUTF(), readBoolean())
        }

    private val INVITE_AAD = "bonton-invite".toByteArray()
}

// ---------------------------------------------------------------- helpers

private val random = SecureRandom()

private fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

private fun gcmSeal(key: SecretKeySpec, aad: ByteArray, plain: ByteArray): ByteArray {
    val iv = ByteArray(12).also(random::nextBytes)
    val c = Cipher.getInstance("AES/GCM/NoPadding")
    c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
    c.updateAAD(aad)
    return iv + c.doFinal(plain)
}

private fun gcmOpen(key: SecretKeySpec, aad: ByteArray, sealed: ByteArray): ByteArray {
    val c = Cipher.getInstance("AES/GCM/NoPadding")
    c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12))
    c.updateAAD(aad)
    return c.doFinal(sealed, 12, sealed.size - 12)
}

private fun hmac(key: ByteArray, label: String): ByteArray =
    Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(label.toByteArray()) }
