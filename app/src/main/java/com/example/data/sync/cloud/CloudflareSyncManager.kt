package com.example.data.sync.cloud

import com.example.data.crdt.CrdtJsonCodec
import com.example.data.crdt.CrdtMergeEngine
import com.example.data.local.OndaDatabase
import com.example.data.local.SyncPeerStateEntity
import com.example.data.local.VaultPreferencesStore
import com.example.domain.model.SyncTransportType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

sealed class CloudSyncOutcome {
    data class Success(
        val groupsSynced: Int,
        val opsPushed: Int,
        val opsPulled: Int,
        val conflictsResolved: Int,
        val d1RowsRead: Int,
        val d1RowsWritten: Int
    ) : CloudSyncOutcome()

    data class NotConfigured(val message: String) : CloudSyncOutcome()
    data class QuotaPaused(val message: String) : CloudSyncOutcome()
    data class Failure(val message: String) : CloudSyncOutcome()
}

/**
 * Coordinates End-to-End Encrypted (AES-256-GCM) batched sync with a free-tier
 * Cloudflare Workers + D1 endpoint.
 *
 * Zero-Knowledge Guarantee:
 * Every operation payload is encrypted client-side with the group's 256-bit key BEFORE
 * leaving the phone, so Cloudflare D1 only ever stores opaque ciphertext ("E2EE1:...").
 */
class CloudflareSyncManager(
    private val database: OndaDatabase,
    private val preferencesStore: VaultPreferencesStore,
    private val mergeEngine: CrdtMergeEngine
) {
    private val dao = database.ondaDao()

    suspend fun testEndpointHealth(rawUrl: String): Result<CloudflareHealthResponse> =
        withContext(Dispatchers.IO) {
            val normalized = rawUrl.trim().trimEnd('/')
            if (!normalized.startsWith("https://") && !normalized.startsWith("http://")) {
                return@withContext Result.failure(
                    IllegalArgumentException("Enter a valid https:// backup link")
                )
            }
            runCatching {
                val api = CloudflareApiFactory.create(normalized)
                val response = api.checkHealth()
                if (!response.isSuccessful) {
                    throw IllegalStateException("Server returned HTTP ${response.code()}")
                }
                response.body() ?: throw IllegalStateException("Empty response from backup server")
            }
        }

    suspend fun syncAllGroups(): CloudSyncOutcome = withContext(Dispatchers.IO) {
        val prefs = preferencesStore.preferencesFlow.first()
        val workerUrl = prefs.cloudflareWorkerUrl.trim()
        if (workerUrl.isBlank()) {
            return@withContext CloudSyncOutcome.NotConfigured(
                "Online backup is optional — your expenses are safely saved on this phone."
            )
        }
        val groups = dao.getAllActiveGroups()
        if (groups.isEmpty()) {
            return@withContext CloudSyncOutcome.Success(0, 0, 0, 0, 0, 0)
        }

        var totalPushed = 0
        var totalPulled = 0
        var totalConflicts = 0
        var totalRowsRead = 0
        var totalRowsWritten = 0
        var syncedCount = 0

        for (group in groups) {
            when (val res = syncSingleGroup(group.id)) {
                is CloudSyncOutcome.Success -> {
                    syncedCount += 1
                    totalPushed += res.opsPushed
                    totalPulled += res.opsPulled
                    totalConflicts += res.conflictsResolved
                    totalRowsRead += res.d1RowsRead
                    totalRowsWritten += res.d1RowsWritten
                }
                is CloudSyncOutcome.QuotaPaused -> return@withContext res
                is CloudSyncOutcome.NotConfigured -> return@withContext res
                is CloudSyncOutcome.Failure -> return@withContext res
            }
        }

        val summary = "Encrypted backup done for $syncedCount group(s)"
        preferencesStore.recordCloudSyncResult(System.currentTimeMillis(), summary)
        CloudSyncOutcome.Success(
            groupsSynced = syncedCount,
            opsPushed = totalPushed,
            opsPulled = totalPulled,
            conflictsResolved = totalConflicts,
            d1RowsRead = totalRowsRead,
            d1RowsWritten = totalRowsWritten
        )
    }

    suspend fun syncSingleGroup(groupId: String): CloudSyncOutcome = withContext(Dispatchers.IO) {
        val prefs = preferencesStore.preferencesFlow.first()
        val workerUrl = prefs.cloudflareWorkerUrl.trim()
        if (workerUrl.isBlank()) {
            return@withContext CloudSyncOutcome.NotConfigured(
                "Add your backup link in the Backup tab to save copies online."
            )
        }
        val group = dao.getGroupById(groupId)
            ?: return@withContext CloudSyncOutcome.Failure("Group not found")
        val nodeId = preferencesStore.ensureDeviceNodeId()

        return@withContext try {
            val api = CloudflareApiFactory.create(workerUrl)
            val unsyncedOps = dao.getUnsyncedCloudOps(groupId, limit = 200)
            // End-to-End Encrypt every payload with the group's secret before upload!
            val encryptedWireOps = unsyncedOps.map { op ->
                CrdtJsonCodec.toWire(op, encryptWithSecret = group.syncSecret)
            }
            val secretHash = CrdtJsonCodec.sha256Hex(group.syncSecret)
            val authToken = CloudflareRequestSigner.deriveAuthToken(group.syncSecret)
            val timestamp = System.currentTimeMillis().toString()

            val request = CloudflareSyncRequest(
                groupId = group.id,
                deviceNodeId = nodeId,
                sinceSeq = group.lastCloudServerSeq,
                groupSecretHash = secretHash,
                authToken = authToken,
                ops = encryptedWireOps
            )
            val rawBody = CloudflareApiFactory.serializeSyncRequest(request)
            val signature = CloudflareRequestSigner.sign(
                authToken = authToken,
                method = "POST",
                path = CloudflareRequestSigner.syncPath(group.id),
                timestamp = timestamp,
                rawBody = rawBody
            )

            val response = api.syncGroupBatch(
                groupId = group.id,
                timestampHeader = timestamp,
                signatureHeader = signature,
                body = CloudflareApiFactory.jsonBody(rawBody)
            )

            if (response.code() == 429 && response.headers()["Retry-After"] != null) {
                val msg = "Backup server is busy — we'll try again in a minute. Your bills are safe on this phone."
                preferencesStore.recordCloudSyncResult(0L, msg)
                return@withContext CloudSyncOutcome.QuotaPaused(msg)
            }
            if (response.code() == 401 || response.code() == 403) {
                val errBody = runCatching { response.errorBody()?.string() }.getOrNull().orEmpty()
                val msg = if (errBody.contains("clock_skew")) {
                    "Backup refused: your phone's date & time look wrong. Turn on automatic time and retry."
                } else {
                    "Backup server didn't accept this group (HTTP ${response.code()}). Update the backup Worker or check the link."
                }
                preferencesStore.recordCloudSyncResult(0L, msg)
                return@withContext CloudSyncOutcome.Failure(msg)
            }
            if (response.code() == 429) {
                val msg = "Daily free backup limit reached — your phone & nearby sync still work 100%."
                preferencesStore.recordCloudSyncResult(0L, msg)
                return@withContext CloudSyncOutcome.QuotaPaused(msg)
            }
            if (!response.isSuccessful) {
                val err = "Couldn't reach backup server (HTTP ${response.code()})"
                preferencesStore.recordCloudSyncResult(0L, err)
                return@withContext CloudSyncOutcome.Failure(err)
            }

            val body = response.body()
                ?: return@withContext CloudSyncOutcome.Failure("Empty backup response")

            // Decrypt incoming remote ops using our local group secret
            val remoteEntities = body.remoteOps.map { wire ->
                CrdtJsonCodec.fromWire(
                    wire = wire,
                    decryptWithSecret = group.syncSecret,
                    syncedToCloud = true,
                    serverSeq = body.latestSeq
                )
            }
            val mergeReport = mergeEngine.applyIncomingOperations(remoteEntities)

            val acceptedIds = if (body.acceptedOpIds.isNotEmpty()) {
                body.acceptedOpIds
            } else {
                unsyncedOps.map { it.opId }
            }
            if (acceptedIds.isNotEmpty()) {
                dao.markOpsCloudSynced(acceptedIds, body.latestSeq)
            }
            if (body.latestSeq > group.lastCloudServerSeq) {
                dao.updateCloudServerSeq(group.id, body.latestSeq)
            }

            dao.upsertSyncPeer(
                SyncPeerStateEntity(
                    groupId = group.id,
                    peerNodeId = "cloudflare-d1",
                    peerName = "Online Backup (Encrypted)",
                    lastTransport = SyncTransportType.CLOUDFLARE_EDGE.name,
                    lastSyncedHlc = "seq:${body.latestSeq}",
                    lastSyncedAtMillis = System.currentTimeMillis(),
                    totalOpsExchanged = acceptedIds.size + body.remoteOps.size
                )
            )

            val summary = "Encrypted backup up to date"
            preferencesStore.recordCloudSyncResult(System.currentTimeMillis(), summary)

            CloudSyncOutcome.Success(
                groupsSynced = 1,
                opsPushed = acceptedIds.size,
                opsPulled = mergeReport.appliedOps,
                conflictsResolved = mergeReport.conflictsResolved,
                d1RowsRead = body.quotaMeta?.rowsRead ?: 0,
                d1RowsWritten = body.quotaMeta?.rowsWritten ?: 0
            )
        } catch (e: Exception) {
            val msg = "No internet or backup link unreachable — everything stays safe offline."
            preferencesStore.recordCloudSyncResult(0L, msg)
            CloudSyncOutcome.Failure(msg)
        }
    }
}
