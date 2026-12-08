package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.ConflictAuditEntity
import com.example.data.local.SyncPeerStateEntity
import com.example.data.local.VaultPreferences
import com.example.data.repository.GroupDetailSnapshot
import com.example.data.repository.GroupSummaryUi
import com.example.data.sync.cloud.CloudSyncOutcome
import com.example.data.sync.mesh.DiscoveredMeshPeer
import com.example.data.sync.mesh.MeshSessionStatus
import com.example.domain.engine.ComputedShare
import com.example.domain.model.CurrencyFormatter
import com.example.domain.model.ExpenseCategory
import com.example.domain.model.GovernanceMode
import com.example.domain.model.GroupCategory
import com.example.domain.model.SettlementMethod
import com.example.domain.model.SplitType
import com.example.domain.model.SyncTransportType
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CloudHubUiState(
    val isSyncing: Boolean = false,
    val isTestingHealth: Boolean = false,
    val healthBadge: String? = null,
    val lastOutcomeBanner: String? = null,
    val isQuotaPaused: Boolean = false,
    val lastRowsRead: Int = 0,
    val lastRowsWritten: Int = 0
)

@OptIn(ExperimentalCoroutinesApi::class)
class OndaViewModel(private val container: OndaContainer) : ViewModel() {

    private val repository = container.repository
    private val preferencesStore = container.preferencesStore
    private val meshManager = container.meshManager
    private val cloudSyncManager = container.cloudSyncManager

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents = _snackbarEvents.asSharedFlow()

    val preferences: StateFlow<VaultPreferences> = repository.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = VaultPreferences(
            deviceNodeId = container.deviceNodeId,
            displayName = "",
            defaultCurrency = CurrencyFormatter.DEFAULT_CURRENCY_CODE,
            themeMode = ThemeMode.SYSTEM,
            cloudflareWorkerUrl = "",
            lastCloudSyncAtMillis = 0L,
            lastCloudStatus = "Saved safely on this phone",
            hasCompletedOnboarding = false
        )
    )

    val dashboardGroups: StateFlow<List<GroupSummaryUi>> = repository.observeDashboardGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalUnsyncedCloudOps: StateFlow<Int> = repository.totalUnsyncedCloudOpsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val allConflicts: StateFlow<List<ConflictAuditEntity>> = repository.allConflictsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allSyncPeers: StateFlow<List<SyncPeerStateEntity>> = repository.allSyncPeersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedGroupId = MutableStateFlow<String?>(null)
    val selectedGroupId: StateFlow<String?> = _selectedGroupId.asStateFlow()

    private val _pendingAutoOpenGroupId = MutableStateFlow<String?>(null)
    val pendingAutoOpenGroupId: StateFlow<String?> = _pendingAutoOpenGroupId.asStateFlow()

    val activeGroupDetail: StateFlow<GroupDetailSnapshot?> = _selectedGroupId
        .flatMapLatest { id ->
            if (id.isNullOrBlank()) flowOf(null) else repository.observeGroupDetail(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Nearby P2P reactive flows
    val selectedMeshTransport: StateFlow<SyncTransportType> = meshManager.selectedTransport
    val meshStatus: StateFlow<MeshSessionStatus> = meshManager.status
    val discoveredPeers: StateFlow<List<DiscoveredMeshPeer>> = meshManager.discoveredPeers

    private val _exportedDeltaCode = MutableStateFlow<String?>(null)
    val exportedDeltaCode: StateFlow<String?> = _exportedDeltaCode.asStateFlow()

    // Optional Online Backup state
    private val _cloudHubState = MutableStateFlow(CloudHubUiState())
    val cloudHubState: StateFlow<CloudHubUiState> = _cloudHubState.asStateFlow()

    fun selectGroup(groupId: String?) {
        _selectedGroupId.value = groupId
        _exportedDeltaCode.value = null
    }

    fun consumePendingAutoOpenGroup() {
        _pendingAutoOpenGroupId.value = null
    }

    fun completeOnboarding(displayName: String) {
        viewModelScope.launch {
            meshManager.stopActiveSession()
            preferencesStore.completeOnboarding(
                displayName = displayName.trim().ifBlank { "Me" },
                currencyCode = CurrencyFormatter.DEFAULT_CURRENCY_CODE
            )
        }
    }

    fun completeOnboardingAfterNearbyJoin(displayName: String, joinedGroupId: String, joinedGroupName: String?) {
        viewModelScope.launch {
            val cleanName = displayName.trim().ifBlank { "Me" }
            meshManager.stopActiveSession()
            preferencesStore.completeOnboarding(
                displayName = cleanName,
                currencyCode = CurrencyFormatter.DEFAULT_CURRENCY_CODE
            )
            _selectedGroupId.value = joinedGroupId
            _pendingAutoOpenGroupId.value = joinedGroupId
            _snackbarEvents.tryEmit(
                if (!joinedGroupName.isNullOrBlank()) "Joined \"$joinedGroupName\"!" else "Joined nearby group!"
            )
        }
    }

    fun updateProfileName(displayName: String) {
        viewModelScope.launch {
            preferencesStore.updateProfile(displayName, CurrencyFormatter.DEFAULT_CURRENCY_CODE)
            _snackbarEvents.tryEmit("Profile updated")
        }
    }

    fun updateUpiId(upiId: String) {
        viewModelScope.launch {
            runCatching { repository.updateMyUpiId(upiId) }
                .onSuccess { groups ->
                    _snackbarEvents.tryEmit(
                        when {
                            upiId.isBlank() -> "UPI ID removed"
                            groups > 0 -> "UPI ID saved · shared with $groups group(s) on next sync"
                            else -> "UPI ID saved"
                        }
                    )
                }
                .onFailure { _snackbarEvents.tryEmit(it.message ?: "Couldn't save UPI ID") }
        }
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesStore.updateAutoBackupEnabled(enabled)
            container.scheduleBackgroundBackup()
            _snackbarEvents.tryEmit(if (enabled) "Automatic backup on" else "Automatic backup off")
        }
    }

    /** Writes the group's ledger to a CSV in app cache and hands back (fileName, csvText). */
    fun exportGroupCsv(groupId: String, onReady: (fileName: String, csv: String) -> Unit) {
        viewModelScope.launch {
            val result = repository.buildLedgerCsv(groupId)
            if (result == null) {
                _snackbarEvents.tryEmit("Nothing to export yet")
            } else {
                onReady(result.first, result.second)
            }
        }
    }

    fun notify(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    fun updateThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesStore.updateThemeMode(mode)
        }
    }

    fun createGroup(
        name: String,
        category: GroupCategory,
        governanceMode: GovernanceMode,
        simplifyDebts: Boolean,
        extraMembers: List<String>,
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            val id = repository.createGroup(
                name = name,
                category = category,
                currencyCode = CurrencyFormatter.DEFAULT_CURRENCY_CODE,
                governanceMode = governanceMode,
                simplifyDebts = simplifyDebts,
                extraMemberNames = extraMembers
            )
            _selectedGroupId.value = id
            _snackbarEvents.tryEmit("Created \"$name\"")
            onCreated(id)
        }
    }

    fun addMember(groupId: String, displayName: String, isShadowManaged: Boolean) {
        viewModelScope.launch {
            repository.addMember(groupId, displayName, isShadowManaged)
            _snackbarEvents.tryEmit("Added $displayName")
        }
    }

    fun toggleSimplifyDebts(groupId: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.updateGroupSettings(groupId = groupId, simplifyDebts = enabled)
        }
    }

    fun toggleGovernanceMode(groupId: String, mode: GovernanceMode) {
        viewModelScope.launch {
            repository.updateGroupSettings(groupId = groupId, governanceMode = mode)
            val label = if (mode == GovernanceMode.TREASURER_LOCKED) {
                "Only you manage bills in this group"
            } else {
                "Everyone in the group can add bills"
            }
            _snackbarEvents.tryEmit(label)
        }
    }

    fun updateGroupCurrencySymbol(groupId: String, currencyCode: String) {
        viewModelScope.launch {
            repository.updateGroupSettings(groupId = groupId, currencyCode = currencyCode)
            val spec = CurrencyFormatter.specFor(currencyCode)
            _snackbarEvents.tryEmit("Display symbol changed to ${spec.symbol.trim()} (amounts not converted)")
        }
    }

    fun saveExpense(
        groupId: String,
        existingExpenseId: String?,
        title: String,
        category: ExpenseCategory,
        totalAmountMinor: Long,
        currencyCode: String,
        notes: String,
        splitType: SplitType,
        payers: List<Pair<String, Long>>,
        shares: List<ComputedShare>,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            val saved = runCatching {
                repository.saveExpense(
                groupId = groupId,
                existingExpenseId = existingExpenseId,
                title = title,
                category = category,
                totalAmountMinor = totalAmountMinor,
                currencyCode = currencyCode,
                notes = notes,
                splitType = splitType,
                payers = payers,
                shares = shares
                )
            }
            saved.onSuccess {
                _snackbarEvents.tryEmit(if (existingExpenseId == null) "Bill added" else "Bill updated")
                onSaved()
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.message ?: "Couldn't save this bill")
            }
        }
    }

    fun deleteExpense(groupId: String, expenseId: String) {
        viewModelScope.launch {
            runCatching { repository.deleteExpense(groupId, expenseId) }
                .onSuccess { _snackbarEvents.tryEmit("Bill removed") }
                .onFailure { _snackbarEvents.tryEmit(it.message ?: "Couldn't remove this bill") }
        }
    }

    fun recordSettlement(
        groupId: String,
        fromMemberId: String,
        toMemberId: String,
        amountMinor: Long,
        method: SettlementMethod,
        note: String,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            repository.recordSettlement(groupId, fromMemberId, toMemberId, amountMinor, method, note)
            _snackbarEvents.tryEmit("Payment recorded")
            onSaved()
        }
    }

    fun deleteSettlement(groupId: String, settlementId: String) {
        viewModelScope.launch {
            repository.deleteSettlement(groupId, settlementId)
            _snackbarEvents.tryEmit("Payment removed")
        }
    }

    fun markConflictReviewed(conflictId: String) {
        viewModelScope.launch {
            repository.markConflictReviewed(conflictId)
        }
    }

    fun revertConflict(conflictId: String) {
        viewModelScope.launch {
            val ok = repository.revertConflict(conflictId)
            _snackbarEvents.tryEmit(
                if (ok) "Restored previous edit"
                else "Please edit this bill directly to change it"
            )
        }
    }

    fun buildShareableSettleText(groupId: String, onReady: (String) -> Unit) {
        viewModelScope.launch {
            val text = repository.buildShareableSettleText(groupId)
            onReady(text)
        }
    }

    // --- Onboarding Nearby Discovery & Join ---

    fun startPassiveOnboardingScan(displayName: String) {
        meshManager.startDiscovery(
            groupId = null,
            transport = SyncTransportType.LOCAL_NSD,
            joinAsDisplayName = displayName.trim().ifBlank { "Me" }
        )
    }

    fun startOnboardingNearbyScan(
        displayName: String,
        transport: SyncTransportType = SyncTransportType.WIFI_DIRECT
    ) {
        meshManager.startDiscovery(
            groupId = null,
            transport = transport,
            joinAsDisplayName = displayName.trim().ifBlank { "Me" }
        )
    }

    fun connectOnboardingPeer(peer: DiscoveredMeshPeer, displayName: String) {
        meshManager.connectAndSync(
            groupId = null,
            peer = peer,
            joinAsDisplayName = displayName.trim().ifBlank { "Me" }
        )
    }

    fun joinWithShareCodeDuringOnboarding(
        displayName: String,
        rawCode: String,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            val cleanName = displayName.trim().ifBlank { "Me" }
            val result = repository.importCompactDeltaCode(rawCode, joiningDisplayName = cleanName)
            result.onSuccess { (joinedGroupId, _) ->
                completeOnboardingAfterNearbyJoin(cleanName, joinedGroupId, null)
            }.onFailure { err ->
                onError(err.message ?: "That share code doesn't look right. Ask your friend to copy it again.")
            }
        }
    }

    // --- Nearby Sync Actions ---

    fun selectMeshTransport(transport: SyncTransportType) {
        meshManager.selectTransport(transport)
    }

    fun startMeshDiscovery(groupId: String, transport: SyncTransportType = selectedMeshTransport.value) {
        meshManager.startDiscovery(groupId, transport)
    }

    fun startMeshHost(groupId: String, transport: SyncTransportType = selectedMeshTransport.value) {
        meshManager.startHosting(groupId, transport)
    }

    fun connectMeshPeer(groupId: String, peer: DiscoveredMeshPeer) {
        meshManager.connectAndSync(groupId, peer)
    }

    fun stopMeshSession() {
        meshManager.stopActiveSession()
    }

    fun generateDeltaCode(groupId: String) {
        viewModelScope.launch {
            val code = repository.exportCompactDeltaCode(groupId)
            _exportedDeltaCode.value = code
            if (code == null) {
                _snackbarEvents.tryEmit("Pick a group first to create a share code")
            }
        }
    }

    fun importDeltaCode(rawCode: String) {
        viewModelScope.launch {
            val result = repository.importCompactDeltaCode(
                rawCode = rawCode,
                joiningDisplayName = preferences.value.displayName
            )
            result.onSuccess { (groupId, report) ->
                _selectedGroupId.value = groupId
                val msg = when {
                    report.appliedOps == 0 -> "Already up to date!"
                    report.conflictsResolved > 0 -> "Synced ${report.appliedOps} update(s) and merged ${report.conflictsResolved} overlapping edit(s)"
                    else -> "Synced ${report.appliedOps} new update(s)!"
                }
                _snackbarEvents.tryEmit(msg)
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.message ?: "Couldn't read that share code")
            }
        }
    }

    // --- Optional Private Online Backup (Cloudflare Free Tier) ---

    fun saveCloudflareWorkerUrl(url: String) {
        viewModelScope.launch {
            preferencesStore.updateCloudflareWorkerUrl(url)
            container.scheduleBackgroundBackup()
            _cloudHubState.value = _cloudHubState.value.copy(
                healthBadge = null,
                lastOutcomeBanner = null,
                isQuotaPaused = false
            )
            _snackbarEvents.tryEmit("Backup link saved")
        }
    }

    fun testCloudflareHealth(url: String) {
        viewModelScope.launch {
            _cloudHubState.value = _cloudHubState.value.copy(isTestingHealth = true, healthBadge = null)
            val res = cloudSyncManager.testEndpointHealth(url)
            res.onSuccess { health ->
                val ready = if (health.d1Bound) "Connected & ready" else "Connected (database not linked yet)"
                _cloudHubState.value = _cloudHubState.value.copy(
                    isTestingHealth = false,
                    healthBadge = ready
                )
            }.onFailure { err ->
                _cloudHubState.value = _cloudHubState.value.copy(
                    isTestingHealth = false,
                    healthBadge = "Couldn't connect — check your link (${err.localizedMessage ?: "offline"})"
                )
            }
        }
    }

    fun syncCloudflareAllGroups() {
        viewModelScope.launch {
            _cloudHubState.value = _cloudHubState.value.copy(isSyncing = true)
            handleCloudOutcome(cloudSyncManager.syncAllGroups())
        }
    }

    fun syncCloudflareGroup(groupId: String) {
        viewModelScope.launch {
            _cloudHubState.value = _cloudHubState.value.copy(isSyncing = true)
            handleCloudOutcome(cloudSyncManager.syncSingleGroup(groupId))
        }
    }

    private fun handleCloudOutcome(outcome: CloudSyncOutcome) {
        when (outcome) {
            is CloudSyncOutcome.Success -> {
                val totalChanges = outcome.opsPushed + outcome.opsPulled
                val msg = if (totalChanges == 0) {
                    "Everything is backed up and up to date"
                } else {
                    "Backed up ${outcome.groupsSynced} group(s) · sent ${outcome.opsPushed}, got ${outcome.opsPulled}"
                }
                _cloudHubState.value = _cloudHubState.value.copy(
                    isSyncing = false,
                    isQuotaPaused = false,
                    lastOutcomeBanner = msg,
                    lastRowsRead = outcome.d1RowsRead,
                    lastRowsWritten = outcome.d1RowsWritten
                )
                _snackbarEvents.tryEmit(msg)
            }
            is CloudSyncOutcome.NotConfigured -> {
                _cloudHubState.value = _cloudHubState.value.copy(
                    isSyncing = false,
                    lastOutcomeBanner = "Add your free backup link below whenever you want cloud backup."
                )
                _snackbarEvents.tryEmit("Add a free backup link first")
            }
            is CloudSyncOutcome.QuotaPaused -> {
                _cloudHubState.value = _cloudHubState.value.copy(
                    isSyncing = false,
                    isQuotaPaused = true,
                    lastOutcomeBanner = "Today's free backup limit was reached. Your bills are safe on your phone — try again tomorrow."
                )
                _snackbarEvents.tryEmit("Daily free backup limit reached — offline mode stays active")
            }
            is CloudSyncOutcome.Failure -> {
                _cloudHubState.value = _cloudHubState.value.copy(
                    isSyncing = false,
                    lastOutcomeBanner = outcome.message
                )
                _snackbarEvents.tryEmit(outcome.message)
            }
        }
    }

    override fun onCleared() {
        meshManager.stopActiveSession()
        super.onCleared()
    }

    companion object {
        fun factory(container: OndaContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return OndaViewModel(container) as T
                }
            }
    }
}
