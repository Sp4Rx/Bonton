package com.example.domain.model

import kotlin.math.max

/**
 * Hybrid Logical Clock (HLC) ensuring monotonic causal ordering across offline devices
 * even when device wall clocks drift in no-network zones.
 *
 * Wire format: "<15-digit physicalMs>:<4-digit logical>:<nodeId>"
 * Lexicographic order on [toWireString] matches [compareTo] exactly.
 */
data class HybridLogicalClock(
    val physicalMs: Long,
    val logical: Int,
    val nodeId: String
) : Comparable<HybridLogicalClock> {

    override fun compareTo(other: HybridLogicalClock): Int {
        val physCmp = physicalMs.compareTo(other.physicalMs)
        if (physCmp != 0) return physCmp
        val logCmp = logical.compareTo(other.logical)
        if (logCmp != 0) return logCmp
        return nodeId.compareTo(other.nodeId)
    }

    fun toWireString(): String {
        val safePhys = physicalMs.coerceAtLeast(0L)
        val safeLog = logical.coerceIn(0, 9999)
        return "%015d:%04d:%s".format(java.util.Locale.US, safePhys, safeLog, nodeId)
    }

    fun shortDisplay(): String {
        val shortNode = nodeId.take(6).uppercase(java.util.Locale.US)
        return "HLC-${physicalMs % 100000}:$logical@$shortNode"
    }

    companion object {
        val ZERO = HybridLogicalClock(0L, 0, "")

        fun parse(wire: String?): HybridLogicalClock {
            if (wire.isNullOrBlank()) return ZERO
            val firstColon = wire.indexOf(':')
            val secondColon = if (firstColon >= 0) wire.indexOf(':', firstColon + 1) else -1
            if (firstColon <= 0 || secondColon <= firstColon) return ZERO
            val phys = wire.substring(0, firstColon).toLongOrNull() ?: 0L
            val log = wire.substring(firstColon + 1, secondColon).toIntOrNull() ?: 0
            val node = wire.substring(secondColon + 1)
            return HybridLogicalClock(phys, log, node)
        }
    }
}

/**
 * Thread-safe HLC generator for a local device node.
 */
class HlcClockSource(
    private val localNodeId: String,
    private val wallClock: () -> Long = { System.currentTimeMillis() }
) {
    private var lastPhysicalMs: Long = 0L
    private var lastLogical: Int = 0

    @Synchronized
    fun nextLocal(): HybridLogicalClock {
        val now = wallClock()
        if (now > lastPhysicalMs) {
            lastPhysicalMs = now
            lastLogical = 0
        } else {
            lastLogical += 1
        }
        return HybridLogicalClock(lastPhysicalMs, lastLogical, localNodeId)
    }

    @Synchronized
    fun observeRemote(remote: HybridLogicalClock): HybridLogicalClock {
        val now = wallClock()
        val maxPhys = max(now, max(lastPhysicalMs, remote.physicalMs))
        lastLogical = when {
            maxPhys == lastPhysicalMs && maxPhys == remote.physicalMs ->
                max(lastLogical, remote.logical) + 1
            maxPhys == lastPhysicalMs -> lastLogical + 1
            maxPhys == remote.physicalMs -> remote.logical + 1
            else -> 0
        }
        lastPhysicalMs = maxPhys
        return HybridLogicalClock(lastPhysicalMs, lastLogical, localNodeId)
    }
}
