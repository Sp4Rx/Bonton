package com.example

import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.lifecycleScope
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.domain.engine.UpiPaymentLink
import java.io.File
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.repository.ExpenseWithDetails
import com.example.ui.OndaContainer
import com.example.ui.OndaViewModel
import com.example.ui.screens.AddExpenseSheet
import com.example.ui.screens.CloudflareSyncScreen
import com.example.ui.screens.CreateGroupSheet
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.GroupDetailScreen
import com.example.ui.screens.MeshSyncScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SettleUpSheet
import com.example.ui.screens.VaultSettingsScreen
import com.example.ui.theme.OndaTheme
import kotlinx.coroutines.launch

private const val ROUTE_DASHBOARD = "dashboard"
private const val ROUTE_MESH = "mesh"
private const val ROUTE_CLOUD = "cloud"
private const val ROUTE_VAULT = "vault"
private const val ROUTE_GROUP_DETAIL = "group/{groupId}"

private data class TopNavItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private data class SettleDraft(
    val fromMemberId: String,
    val toMemberId: String,
    val amountMinor: Long
)

class MainActivity : ComponentActivity() {

    private lateinit var container: OndaContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        container = OndaContainer.get(applicationContext)
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { container.scheduleBackgroundBackup() }
        }

        setContent {
            val viewModel: OndaViewModel = viewModel(factory = OndaViewModel.factory(container))
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            val meshStatus by viewModel.meshStatus.collectAsStateWithLifecycle()
            val discoveredPeers by viewModel.discoveredPeers.collectAsStateWithLifecycle()

            OndaTheme(themeMode = prefs.themeMode) {
                if (!prefs.hasCompletedOnboarding) {
                    OnboardingScreen(
                        initialName = prefs.displayName,
                        meshStatus = meshStatus,
                        discoveredPeers = discoveredPeers,
                        onStartPassiveScan = { name -> viewModel.startPassiveOnboardingScan(name) },
                        onStartFullNearbyScan = { name, transport ->
                            viewModel.startOnboardingNearbyScan(name, transport)
                        },
                        onConnectPeer = { peer, name -> viewModel.connectOnboardingPeer(peer, name) },
                        onStopScan = { viewModel.stopMeshSession() },
                        onJoinWithShareCode = { name, code, onErr ->
                            viewModel.joinWithShareCodeDuringOnboarding(name, code, onErr)
                        },
                        onJoinedNearbyGroup = { name, groupId, groupName ->
                            viewModel.completeOnboardingAfterNearbyJoin(name, groupId, groupName)
                        },
                        onCompleteFresh = { name -> viewModel.completeOnboarding(name) }
                    )
                } else {
                    OndaMainApp(viewModel = viewModel)
                }
            }
        }
    }
}

@Composable
private fun OndaMainApp(viewModel: OndaViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val dashboardGroups by viewModel.dashboardGroups.collectAsStateWithLifecycle()
    val totalUnsyncedOps by viewModel.totalUnsyncedCloudOps.collectAsStateWithLifecycle()
    val allConflicts by viewModel.allConflicts.collectAsStateWithLifecycle()
    val activeGroupDetail by viewModel.activeGroupDetail.collectAsStateWithLifecycle()
    val selectedGroupId by viewModel.selectedGroupId.collectAsStateWithLifecycle()
    val pendingAutoOpenGroupId by viewModel.pendingAutoOpenGroupId.collectAsStateWithLifecycle()
    val selectedMeshTransport by viewModel.selectedMeshTransport.collectAsStateWithLifecycle()
    val meshStatus by viewModel.meshStatus.collectAsStateWithLifecycle()
    val discoveredPeers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
    val exportedDeltaCode by viewModel.exportedDeltaCode.collectAsStateWithLifecycle()
    val cloudHubState by viewModel.cloudHubState.collectAsStateWithLifecycle()

    var showCreateGroupSheet by remember { mutableStateOf(false) }
    var showAddExpenseSheet by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<ExpenseWithDetails?>(null) }
    var settleDraft by remember { mutableStateOf<SettleDraft?>(null) }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Automatically open a group if user just joined it during onboarding
    LaunchedEffect(pendingAutoOpenGroupId) {
        val targetId = pendingAutoOpenGroupId
        if (!targetId.isNullOrBlank()) {
            viewModel.consumePendingAutoOpenGroup()
            navController.navigate("group/$targetId")
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_DASHBOARD
    val isInGroupDetail = currentRoute == ROUTE_GROUP_DETAIL

    val topItems = remember {
        listOf(
            TopNavItem(ROUTE_DASHBOARD, R.string.nav_groups, Icons.Filled.Groups, Icons.Outlined.Groups),
            TopNavItem(ROUTE_MESH, R.string.nav_mesh, Icons.Filled.WifiTethering, Icons.Outlined.WifiTethering),
            TopNavItem(ROUTE_CLOUD, R.string.nav_cloud, Icons.Filled.CloudQueue, Icons.Outlined.CloudQueue),
            TopNavItem(ROUTE_VAULT, R.string.nav_settings, Icons.Filled.Person, Icons.Outlined.Person)
        )
    }

    fun navigateTop(route: String) {
        navController.navigate(route) {
            popUpTo(ROUTE_DASHBOARD) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail && !isInGroupDetail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        topItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTop(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag("nav_${item.route}")
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                when (currentRoute) {
                    ROUTE_DASHBOARD -> {
                        ExtendedFloatingActionButton(
                            onClick = { showCreateGroupSheet = true },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            icon = { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.cd_create_group)) },
                            text = { Text(stringResource(R.string.action_new_group)) },
                            modifier = Modifier.testTag("fab_new_group")
                        )
                    }
                    ROUTE_GROUP_DETAIL -> {
                        if (activeGroupDetail?.canManageBills == true) {
                            ExtendedFloatingActionButton(
                                onClick = {
                                    editingExpense = null
                                    showAddExpenseSheet = true
                                },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                icon = { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.cd_add_expense)) },
                                text = { Text(stringResource(R.string.action_add_expense)) },
                                modifier = Modifier.testTag("fab_add_expense")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        topItems.forEach { item ->
                            val selected = currentRoute == item.route ||
                                (isInGroupDetail && item.route == ROUTE_DASHBOARD)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTop(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) }
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_DASHBOARD,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)
                    ) {
                        composable(ROUTE_DASHBOARD) {
                            DashboardScreen(
                                preferences = prefs,
                                groups = dashboardGroups,
                                unsyncedCloudOps = totalUnsyncedOps,
                                onOpenGroup = { groupId ->
                                    viewModel.selectGroup(groupId)
                                    navController.navigate("group/$groupId")
                                },
                                onCreateGroupClick = { showCreateGroupSheet = true },
                                onOpenMeshTab = { navigateTop(ROUTE_MESH) },
                                onOpenCloudTab = { navigateTop(ROUTE_CLOUD) }
                            )
                        }

                        composable(
                            route = ROUTE_GROUP_DETAIL,
                            arguments = listOf(navArgument("groupId") { type = NavType.StringType })
                        ) { entry ->
                            val groupId = entry.arguments?.getString("groupId").orEmpty()
                            LaunchedEffect(groupId) {
                                viewModel.selectGroup(groupId)
                            }
                            val detail = activeGroupDetail
                            if (detail != null && detail.group.id == groupId) {
                                GroupDetailScreen(
                                    snapshot = detail,
                                    onBack = { navController.popBackStack() },
                                    onAddExpenseClick = {
                                        editingExpense = null
                                        showAddExpenseSheet = true
                                    },
                                    onEditExpenseClick = { exp ->
                                        editingExpense = exp
                                        showAddExpenseSheet = true
                                    },
                                    onDeleteExpense = { expId -> viewModel.deleteExpense(groupId, expId) },
                                    onSettleTransferClick = { fromId, toId, amountMinor ->
                                        settleDraft = SettleDraft(fromId, toId, amountMinor)
                                    },
                                    onDeleteSettlement = { sId -> viewModel.deleteSettlement(groupId, sId) },
                                    onToggleSimplifyDebts = { enabled ->
                                        viewModel.toggleSimplifyDebts(groupId, enabled)
                                    },
                                    onToggleGovernanceMode = { mode ->
                                        viewModel.toggleGovernanceMode(groupId, mode)
                                    },
                                    onChangeCurrencySymbol = { code ->
                                        viewModel.updateGroupCurrencySymbol(groupId, code)
                                    },
                                    onAddMember = { name, isShadow ->
                                        viewModel.addMember(groupId, name, isShadow)
                                    },
                                    onOpenMeshSync = {
                                        viewModel.selectGroup(groupId)
                                        navigateTop(ROUTE_MESH)
                                    },
                                    onShareSettleCard = {
                                        viewModel.buildShareableSettleText(groupId) { summaryText ->
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, summaryText)
                                            }
                                            context.startActivity(
                                                Intent.createChooser(shareIntent, "Share Group Summary")
                                            )
                                        }
                                    },
                                    onMarkConflictReviewed = { viewModel.markConflictReviewed(it) },
                                    onRevertConflict = { viewModel.revertConflict(it) },
                                    onPayViaUpi = { payee, fromId, toId, amountMinor ->
                                        val link = runCatching {
                                            UpiPaymentLink.build(
                                                payeeVpa = payee.upiId.orEmpty(),
                                                payeeName = payee.displayName,
                                                amountMinor = amountMinor,
                                                note = "Bonton: ${detail.group.name}"
                                            )
                                        }.getOrNull()
                                        if (link == null) {
                                            viewModel.notify("${payee.displayName}'s UPI ID looks invalid")
                                        } else {
                                            val upiIntent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
                                            try {
                                                context.startActivity(Intent.createChooser(upiIntent, "Pay with UPI app"))
                                                // Open "Mark Paid" so they can record it once the UPI app returns.
                                                settleDraft = SettleDraft(fromId, toId, amountMinor)
                                            } catch (e: ActivityNotFoundException) {
                                                viewModel.notify("No UPI app found on this phone")
                                            }
                                        }
                                    },
                                    onExportCsv = {
                                        viewModel.exportGroupCsv(groupId) { fileName, csv ->
                                            runCatching {
                                                val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                                                val file = File(dir, fileName)
                                                file.writeText(csv)
                                                val uri = FileProvider.getUriForFile(
                                                    context,
                                                    "${context.packageName}.fileprovider",
                                                    file
                                                )
                                                val share = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/csv"
                                                    putExtra(Intent.EXTRA_STREAM, uri)
                                                    putExtra(Intent.EXTRA_SUBJECT, fileName)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(share, "Export bills"))
                                            }.onFailure {
                                                viewModel.notify("Couldn't export: ${it.message ?: "unknown error"}")
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        composable(ROUTE_MESH) {
                            MeshSyncScreen(
                                groups = dashboardGroups,
                                selectedGroupId = selectedGroupId,
                                selectedTransport = selectedMeshTransport,
                                meshStatus = meshStatus,
                                discoveredPeers = discoveredPeers,
                                exportedDeltaCode = exportedDeltaCode,
                                onSelectGroup = { viewModel.selectGroup(it) },
                                onSelectTransport = { viewModel.selectMeshTransport(it) },
                                onStartDiscovery = { gId, transport ->
                                    if (gId != null) {
                                        viewModel.startMeshDiscovery(gId, transport)
                                    } else {
                                        viewModel.startOnboardingNearbyScan(prefs.displayName, transport)
                                    }
                                },
                                onStartHosting = { gId, transport ->
                                    viewModel.startMeshHost(gId, transport)
                                },
                                onConnectPeer = { gId, peer ->
                                    if (gId != null) {
                                        viewModel.connectMeshPeer(gId, peer)
                                    } else {
                                        viewModel.connectOnboardingPeer(peer, prefs.displayName)
                                    }
                                },
                                onStopSession = { viewModel.stopMeshSession() },
                                onGenerateDeltaCode = { viewModel.generateDeltaCode(it) },
                                onImportDeltaCode = { viewModel.importDeltaCode(it) },
                                onNotify = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                            )
                        }

                        composable(ROUTE_CLOUD) {
                            CloudflareSyncScreen(
                                preferences = prefs,
                                unsyncedOpsCount = totalUnsyncedOps,
                                groupCount = dashboardGroups.size,
                                cloudState = cloudHubState,
                                onSaveWorkerUrl = { viewModel.saveCloudflareWorkerUrl(it) },
                                onTestHealth = { viewModel.testCloudflareHealth(it) },
                                onSyncAllGroups = { viewModel.syncCloudflareAllGroups() },
                                onToggleAutoBackup = { viewModel.setAutoBackupEnabled(it) }
                            )
                        }

                        composable(ROUTE_VAULT) {
                            VaultSettingsScreen(
                                preferences = prefs,
                                conflicts = allConflicts,
                                onUpdateProfileName = { name -> viewModel.updateProfileName(name) },
                                onUpdateTheme = { viewModel.updateThemeMode(it) },
                                onUpdateUpiId = { viewModel.updateUpiId(it) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Modal Sheets
    if (showCreateGroupSheet) {
        CreateGroupSheet(
            ownerDisplayName = prefs.displayName,
            onDismiss = { showCreateGroupSheet = false },
            onCreate = { name, category, mode, simplify, extraMembers ->
                showCreateGroupSheet = false
                viewModel.createGroup(name, category, mode, simplify, extraMembers) { newId ->
                    navController.navigate("group/$newId")
                }
            }
        )
    }

    val currentDetail = activeGroupDetail
    if (showAddExpenseSheet && currentDetail != null) {
        AddExpenseSheet(
            currencyCode = currentDetail.group.currencyCode,
            members = currentDetail.members,
            defaultPayerId = currentDetail.localMemberId ?: currentDetail.group.treasurerMemberId,
            editingExpense = editingExpense,
            onDismiss = {
                showAddExpenseSheet = false
                editingExpense = null
            },
            onSave = { existingId, title, category, amountMinor, notes, splitType, payers, shares ->
                viewModel.saveExpense(
                    groupId = currentDetail.group.id,
                    existingExpenseId = existingId,
                    title = title,
                    category = category,
                    totalAmountMinor = amountMinor,
                    currencyCode = currentDetail.group.currencyCode,
                    notes = notes,
                    splitType = splitType,
                    payers = payers,
                    shares = shares
                ) {
                    showAddExpenseSheet = false
                    editingExpense = null
                }
            }
        )
    }

    val activeSettle = settleDraft
    if (activeSettle != null && currentDetail != null) {
        SettleUpSheet(
            currencyCode = currentDetail.group.currencyCode,
            members = currentDetail.members,
            initialFromMemberId = activeSettle.fromMemberId,
            initialToMemberId = activeSettle.toMemberId,
            initialAmountMinor = activeSettle.amountMinor,
            onDismiss = { settleDraft = null },
            onConfirm = { fromId, toId, amountMinor, method, note ->
                viewModel.recordSettlement(
                    groupId = currentDetail.group.id,
                    fromMemberId = fromId,
                    toMemberId = toId,
                    amountMinor = amountMinor,
                    method = method,
                    note = note
                ) {
                    settleDraft = null
                }
            }
        )
    }
}
