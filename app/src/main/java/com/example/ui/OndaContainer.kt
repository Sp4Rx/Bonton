package com.example.ui

import android.content.Context
import com.example.data.crdt.CrdtMergeEngine
import com.example.data.local.OndaDatabase
import com.example.data.local.VaultPreferencesStore
import com.example.data.repository.OndaRepository
import com.example.data.sync.cloud.BackgroundBackupScheduler
import com.example.data.sync.cloud.CloudflareSyncManager
import com.example.data.sync.mesh.MultiTransportMeshManager
import com.example.domain.model.HlcClockSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Process-wide dependency container. A single instance is shared by the Activity and
 * background workers so they use the same Hybrid Logical Clock and database.
 */
class OndaContainer private constructor(context: Context) {
    private val appContext = context.applicationContext

    val database: OndaDatabase = OndaDatabase.getInstance(appContext)
    val preferencesStore: VaultPreferencesStore = VaultPreferencesStore(appContext)

    val deviceNodeId: String = runBlocking { preferencesStore.ensureDeviceNodeId() }
    val clockSource: HlcClockSource = HlcClockSource(deviceNodeId)
    val mergeEngine: CrdtMergeEngine = CrdtMergeEngine(database, clockSource)

    val repository: OndaRepository = OndaRepository(
        database = database,
        preferencesStore = preferencesStore,
        clockSource = clockSource,
        mergeEngine = mergeEngine
    )

    val meshManager: MultiTransportMeshManager = MultiTransportMeshManager(
        context = appContext,
        repository = repository
    )

    val cloudSyncManager: CloudflareSyncManager = CloudflareSyncManager(
        database = database,
        preferencesStore = preferencesStore,
        mergeEngine = mergeEngine
    )

    /** (Re)schedules or cancels periodic background backup based on current preferences. */
    suspend fun scheduleBackgroundBackup() {
        val prefs = preferencesStore.preferencesFlow.first()
        BackgroundBackupScheduler.apply(
            context = appContext,
            enabled = prefs.autoBackupEnabled && prefs.cloudflareWorkerUrl.isNotBlank()
        )
    }

    companion object {
        @Volatile
        private var instance: OndaContainer? = null

        fun get(context: Context): OndaContainer =
            instance ?: synchronized(this) {
                instance ?: OndaContainer(context.applicationContext).also { instance = it }
            }
    }
}
