package com.example.ui

import android.content.Context
import com.example.data.crdt.CrdtMergeEngine
import com.example.data.local.OndaDatabase
import com.example.data.local.VaultPreferencesStore
import com.example.data.repository.OndaRepository
import com.example.data.sync.cloud.CloudflareSyncManager
import com.example.data.sync.mesh.MultiTransportMeshManager
import com.example.domain.model.HlcClockSource
import kotlinx.coroutines.runBlocking

class OndaContainer(context: Context) {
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
}
