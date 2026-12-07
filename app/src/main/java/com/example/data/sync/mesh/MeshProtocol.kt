package com.example.data.sync.mesh

import com.example.data.crdt.CrdtJsonCodec
import com.example.data.crdt.DeltaEnvelope
import com.example.data.crdt.EndToEndCrypto
import com.example.domain.model.SyncTransportType
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

object MeshConstants {
    const val WIFI_P2P_PORT = 48721
    const val NSD_SERVICE_TYPE = "_bonton-sync._tcp."
    const val NSD_SERVICE_PREFIX = "Bonton-"
    val BLUETOOTH_SDP_UUID: UUID = UUID.fromString("8a61e2b4-4f19-4c9c-a3e8-1d5a9f0c4821")
    const val MAX_FRAME_BYTES = 4 * 1024 * 1024
    /** Transport-layer link secret ensuring even Wi-Fi/Hotspot socket frames are encrypted in transit. */
    private const val LINK_FRAME_SALT = "onda-nearby-p2p-link-v2"

    fun linkKey(): String = LINK_FRAME_SALT
}

data class DiscoveredMeshPeer(
    val id: String,
    val name: String,
    val transport: SyncTransportType,
    val address: String,
    val port: Int = MeshConstants.WIFI_P2P_PORT,
    val subtitle: String = ""
)

sealed class MeshSessionStatus {
    data object Idle : MeshSessionStatus()
    data class Scanning(val transport: SyncTransportType, val detail: String) : MeshSessionStatus()
    data class Hosting(val transport: SyncTransportType, val detail: String) : MeshSessionStatus()
    data class Syncing(val peerName: String, val transport: SyncTransportType) : MeshSessionStatus()
    data class Completed(
        val peerName: String,
        val transport: SyncTransportType,
        val appliedOps: Int,
        val conflictsResolved: Int,
        val duplicateSkipped: Int,
        val joinedGroupId: String? = null,
        val joinedGroupName: String? = null
    ) : MeshSessionStatus()
    data class Error(val transport: SyncTransportType, val message: String) : MeshSessionStatus()
}

/**
 * AES-256-GCM encrypted, length-prefixed framing used over Wi-Fi Direct, Bluetooth RFCOMM, and Hotspot NSD.
 */
object MeshWireFraming {

    fun writeEnvelope(output: OutputStream, envelope: DeltaEnvelope) {
        val plainJson = CrdtJsonCodec.serializeEnvelopeJson(envelope)
        val encryptedFrame = EndToEndCrypto.encrypt(plainJson, MeshConstants.linkKey())
        val bytes = encryptedFrame.toByteArray(Charsets.UTF_8)
        val dos = DataOutputStream(output)
        dos.writeInt(bytes.size)
        dos.write(bytes)
        dos.flush()
    }

    fun readEnvelope(input: InputStream): DeltaEnvelope? {
        val dis = DataInputStream(input)
        val length = dis.readInt()
        if (length <= 0 || length > MeshConstants.MAX_FRAME_BYTES) return null
        val buffer = ByteArray(length)
        dis.readFully(buffer)
        val frameText = String(buffer, Charsets.UTF_8)
        val plainJson = runCatching {
            EndToEndCrypto.decrypt(frameText, MeshConstants.linkKey())
        }.getOrNull() ?: return null
        return CrdtJsonCodec.parseEnvelopeJson(plainJson)?.takeIf { CrdtJsonCodec.verifyEnvelope(it) }
    }
}
