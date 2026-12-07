package com.example.syncpoc

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

data class LabPeer(val serviceName: String, val label: String, val host: String, val port: Int)
data class LabExpense(val id: String, val title: String, val amountMinor: Long, val deleted: Boolean)
data class LabGroup(val id: String, val name: String, val leaderIsMe: Boolean, val leaderWins: Boolean, val expenses: List<LabExpense>, val versions: String)
data class LabPairing(val code: String, val isHost: Boolean, val answer: CompletableDeferred<Boolean>)

/**
 * Real-device harness for the sync engine: phones on the same Wi-Fi or hotspot find each other
 * with NSD, pair with a 6-digit code, then sync every shared group automatically over TCP.
 * Separate from the app's own Room data on purpose. Its state lives in filesDir/synclab.
 */
class SyncLab(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = File(context.filesDir, "synclab").apply { mkdirs() }
    val nodeId: String = File(dir, "node").let { f ->
        if (f.exists()) f.readText() else UUID.randomUUID().toString().take(8).also { f.writeText(it) }
    }
    val deviceName: String = Build.MODEL
    private val replica = Replica(nodeId)
    private val lock = Any()

    val groups = MutableStateFlow<List<LabGroup>>(emptyList())
    val peers = MutableStateFlow<List<LabPeer>>(emptyList())
    val log = MutableStateFlow<List<String>>(emptyList())
    val pairing = MutableStateFlow<LabPairing?>(null)
    val invitingGroupId = MutableStateFlow<String?>(null)
    val autoSync = MutableStateFlow(true)

    private val nsd = context.getSystemService(NsdManager::class.java)
    private val serviceName = "BL-$nodeId-${deviceName.filter { it.isLetterOrDigit() }}".take(40)
    @Volatile private var registeredName = serviceName // NSD may rename us on a clash
    private var server: ServerSocket? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private val multicastLock = context.applicationContext.getSystemService(WifiManager::class.java)
        .createMulticastLock("synclab").apply { setReferenceCounted(false) }

    fun start() {
        dir.listFiles { f -> f.name.startsWith("g_") }?.forEach { f ->
            runCatching { replica.import(f.readBytes()) }.onFailure { say("Could not load ${f.name}: ${it.message}") }
        }
        publish()
        multicastLock.acquire()
        scope.launch { runServer() }
        scope.launch { autoSyncLoop() }
    }

    fun stop() {
        runCatching { registration?.let(nsd::unregisterService) }
        runCatching { discovery?.let(nsd::stopServiceDiscovery) }
        runCatching { server?.close() }
        runCatching { multicastLock.release() }
        scope.cancel()
    }

    // ------------------------------------------------------------ local edits

    fun createGroup(name: String, leaderWins: Boolean) = mutate {
        val id = UUID.randomUUID().toString().take(8)
        replica.createGroup(id, leaderWins)
        replica.edit(id, GROUP_ENTITY, "name" to name.ifBlank { "Group $id" })
        id
    }

    fun saveExpense(groupId: String, expenseId: String?, title: String, amountMinor: Long) = mutate {
        replica.edit(groupId, expenseId ?: UUID.randomUUID().toString().take(8), "title" to title, "amount" to amountMinor.toString(), DELETED to "false")
        groupId
    }

    fun deleteExpense(groupId: String, expenseId: String) = mutate { replica.delete(groupId, expenseId); groupId }

    fun syncNow() = scope.launch { peers.value.forEach { syncWith(it) } }

    // ------------------------------------------------------------ pairing

    /** Guest side: connect to a phone that is inviting, compare codes, receive the group key. */
    fun joinFrom(peer: LabPeer) = scope.launch {
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(peer.host, peer.port), 4000)
                s.soTimeout = 90_000
                val out = DataOutputStream(s.getOutputStream()); val inp = DataInputStream(s.getInputStream())
                out.writeByte(MODE_PAIR); out.flush()
                val commitment = inp.readBlob()
                if (commitment.isEmpty()) error("${peer.label} is not inviting. Tap Invite on that phone first.")
                val mine = Pairing.keyPair()
                out.writeBlob(mine.public.encoded); out.flush()
                val hostPub = inp.readBlob()
                check(Pairing.commit(hostPub).contentEquals(commitment)) { "Pairing commitment mismatch: possible attack" }
                val shared = Pairing.shared(mine, hostPub)
                val ui = LabPairing(Pairing.sas(shared), isHost = false, CompletableDeferred())
                pairing.value = ui
                val sealed = inp.readBlob()
                pairing.value = null
                if (sealed.isEmpty()) error("The other phone rejected the code")
                val invite = Pairing.openInvite(shared, sealed)
                synchronized(lock) { replica.join(invite); save(invite.groupId); publish() }
                say("Joined group from ${peer.label}")
            }
            syncWith(peer)
        }.onFailure { pairing.value = null; say("Join failed: ${it.message}") }
    }

    private fun hostPairing(inp: DataInputStream, out: DataOutputStream) {
        val groupId = invitingGroupId.value
        if (groupId == null) { out.writeBlob(ByteArray(0)); out.flush(); return }
        val mine = Pairing.keyPair()
        out.writeBlob(Pairing.commit(mine.public.encoded)); out.flush()
        val guestPub = inp.readBlob()
        out.writeBlob(mine.public.encoded); out.flush()
        val shared = Pairing.shared(mine, guestPub)
        val ui = LabPairing(Pairing.sas(shared), isHost = true, CompletableDeferred())
        pairing.value = ui
        val ok = kotlinx.coroutines.runBlocking { withTimeoutOrNull(90_000) { ui.answer.await() } } == true
        pairing.value = null
        if (!ok) { out.writeBlob(ByteArray(0)); out.flush(); say("Pairing rejected"); return }
        val g = synchronized(lock) { replica.groups.getValue(groupId) }
        out.writeBlob(Pairing.sealInvite(shared, Invite(g.id, g.key, g.leader, g.leaderWins))); out.flush()
        invitingGroupId.value = null
        say("Shared group with a new phone")
    }

    // ------------------------------------------------------------ sync over TCP

    private suspend fun autoSyncLoop() {
        while (scope.isActive) {
            if (autoSync.value) peers.value.forEach { syncWith(it) }
            delay(4000)
        }
    }

    /** One bidirectional session: send batches until this side has nothing more to say. */
    private fun syncWith(peer: LabPeer) {
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(peer.host, peer.port), 3000)
                s.soTimeout = 10_000
                val out = DataOutputStream(s.getOutputStream()); val inp = DataInputStream(s.getInputStream())
                out.writeByte(MODE_SYNC)
                var outgoing = synchronized(lock) { replica.hello() }
                var received = 0
                while (true) {
                    out.writeBatch(outgoing)
                    if (outgoing.isEmpty()) break
                    val reply = inp.readBatch()
                    received += reply.size
                    outgoing = handle(reply)
                }
                if (received > 0) say("Synced with ${peer.label}")
            }
        }.onFailure { say("Sync with ${peer.label} failed: ${it.message}") }
    }

    private fun runServer() {
        val ss = ServerSocket(0).also { server = it }
        register(ss.localPort)
        discover()
        while (scope.isActive) {
            val s = runCatching { ss.accept() }.getOrNull() ?: break
            scope.launch {
                s.use {
                    runCatching {
                        s.soTimeout = 100_000
                        val inp = DataInputStream(s.getInputStream()); val out = DataOutputStream(s.getOutputStream())
                        when (inp.readByte().toInt()) {
                            MODE_SYNC -> while (true) {
                                val batch = inp.readBatch()
                                if (batch.isEmpty()) break
                                out.writeBatch(handle(batch))
                            }
                            MODE_PAIR -> hostPairing(inp, out)
                        }
                    }.onFailure { say("Incoming connection failed: ${it.message}") }
                }
            }
        }
    }

    private fun handle(frames: List<Frame>): List<Frame> = synchronized(lock) {
        val before = replica.groups.values.sumOf { g -> g.versionVector().values.sum() }
        val replies = frames.flatMap(replica::receive)
        if (replica.groups.values.sumOf { g -> g.versionVector().values.sum() } != before) {
            replica.groups.keys.forEach(::save)
            publish()
        }
        replies
    }

    // ------------------------------------------------------------ NSD discovery

    private fun register(port: Int) {
        val info = NsdServiceInfo().apply { serviceName = this@SyncLab.serviceName; serviceType = SERVICE_TYPE; setPort(port) }
        registration = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) { registeredName = i.serviceName; say("Visible on this network as ${i.serviceName}") }
            override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) = say("Could not advertise (error $code)")
            override fun onServiceUnregistered(i: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) = Unit
        }
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration)
    }

    private fun discover() {
        // shortcut: older Android allows one resolve at a time, so resolves run one by one through this queue
        val toResolve = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        scope.launch {
            for (info in toResolve) {
                val resolved = withTimeoutOrNull(5000) {
                    suspendCancellableCoroutine<NsdServiceInfo?> { cont ->
                        @Suppress("DEPRECATION")
                        nsd.resolveService(info, object : NsdManager.ResolveListener {
                            override fun onServiceResolved(r: NsdServiceInfo) { if (cont.isActive) cont.resume(r) }
                            override fun onResolveFailed(r: NsdServiceInfo, code: Int) { if (cont.isActive) cont.resume(null) }
                        })
                    }
                } ?: continue
                @Suppress("DEPRECATION")
                val host = resolved.host?.hostAddress ?: continue
                val label = resolved.serviceName.split('-').drop(2).joinToString("-").ifBlank { resolved.serviceName }
                peers.update { list -> list.filterNot { it.serviceName == resolved.serviceName } + LabPeer(resolved.serviceName, label, host, resolved.port) }
                say("Found $label")
            }
        }
        discovery = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) = say("Looking for other phones…")
            override fun onDiscoveryStopped(t: String) = Unit
            override fun onStartDiscoveryFailed(t: String, code: Int) = say("Discovery failed (error $code)")
            override fun onStopDiscoveryFailed(t: String, code: Int) = Unit
            override fun onServiceFound(i: NsdServiceInfo) { if (i.serviceName != registeredName) toResolve.trySend(i) }
            override fun onServiceLost(i: NsdServiceInfo) { peers.update { list -> list.filterNot { it.serviceName == i.serviceName } } }
        }
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery)
    }

    // ------------------------------------------------------------ state

    private fun mutate(block: () -> String) = scope.launch {
        runCatching {
            synchronized(lock) { save(block()); publish() }
            if (autoSync.value) peers.value.forEach { syncWith(it) }
        }.onFailure { say("Error: ${it.message}") }
    }

    private fun save(groupId: String) {
        val f = File(dir, "g_$groupId")
        File(dir, "g_$groupId.tmp").apply { writeBytes(replica.export(groupId)) }.renameTo(f)
    }

    private fun publish() {
        groups.value = synchronized(lock) {
            replica.groups.values.map { g ->
                val snap = g.snapshot()
                LabGroup(
                    id = g.id,
                    name = snap[GROUP_ENTITY]?.get("name") ?: g.id,
                    leaderIsMe = g.leader == nodeId,
                    leaderWins = g.leaderWins,
                    expenses = snap.filterKeys { it != GROUP_ENTITY }.map { (id, f) ->
                        LabExpense(id, f["title"].orEmpty(), f["amount"]?.toLongOrNull() ?: 0L, f[DELETED] == "true")
                    }.sortedBy { it.title },
                    versions = g.versionVector().entries.joinToString(" ") { "${it.key.take(4)}:${it.value}" }
                )
            }.sortedBy { it.name }
        }
    }

    private fun say(msg: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        log.update { (listOf("$t  $msg") + it).take(60) }
    }

    private companion object {
        const val SERVICE_TYPE = "_bontonlab._tcp."
        const val GROUP_ENTITY = "_group"
        const val MODE_SYNC = 1
        const val MODE_PAIR = 2
        const val MAX_BYTES = 8 * 1024 * 1024
    }

    private fun DataOutputStream.writeBlob(b: ByteArray) { writeInt(b.size); write(b) }

    private fun DataInputStream.readBlob(): ByteArray {
        val n = readInt()
        require(n in 0..MAX_BYTES) { "Frame too large" }
        return ByteArray(n).also { readFully(it) }
    }

    private fun DataOutputStream.writeBatch(frames: List<Frame>) {
        writeInt(frames.size); frames.forEach { writeBlob(it.encode()) }; flush()
    }

    private fun DataInputStream.readBatch(): List<Frame> {
        val n = readInt()
        require(n in 0..10_000) { "Bad batch" }
        return List(n) { Frame.decode(readBlob()) }
    }
}
