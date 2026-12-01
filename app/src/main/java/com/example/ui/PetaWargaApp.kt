package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.model.ResidentStatus
import com.example.data.remote.GoogleWorkspaceService
import com.example.data.repository.WargaRepository
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOut
import com.example.ui.components.DataTableScreen
import com.example.ui.components.FullScreenPhotoDialog
import com.example.ui.components.InteractiveMapCanvas
import com.example.ui.components.ResidentDetailCard
import com.example.ui.components.ResidentFormDialog
import com.example.ui.components.SyncAndAuditScreen
import com.example.ui.components.WargaListScreen
import com.example.ui.viewmodel.MainTab
import com.example.ui.viewmodel.PetaWargaViewModel
import com.example.ui.viewmodel.UiState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
fun AppNavigation(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            PetaWargaRootScreen(
                currentUserId = user.uid,
                currentUserEmail = user.email?.ifBlank { null } ?: "editor@petawarga.id"
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PetaWargaRootScreen(
    currentUserId: String,
    currentUserEmail: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: PetaWargaViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                PetaWargaViewModel(
                    appContext = app.applicationContext,
                    repository = WargaRepository(db),
                    workspaceService = GoogleWorkspaceService(),
                    currentUserId = currentUserId,
                    currentUserEmail = currentUserEmail
                )
            }
        }
    )

    val uiModel by viewModel.uiModel.collectAsStateWithLifecycle()
    val residentsState by viewModel.residentsState.collectAsStateWithLifecycle()
    val filteredResidents by viewModel.filteredResidents.collectAsStateWithLifecycle()
    val statusCounts by viewModel.statusCounts.collectAsStateWithLifecycle()
    val auditLogsState by viewModel.auditLogsState.collectAsStateWithLifecycle()
    val notificationsState by viewModel.notificationsState.collectAsStateWithLifecycle()
    val sheetConfig by viewModel.sheetConfigState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(currentUserId) {
        viewModel.ensureInitialDatasetLoaded(context)
    }

    LaunchedEffect(uiModel.statusBanner) {
        val msg = uiModel.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissStatusBanner()
    }

    // BackHandler returns from secondary tabs or map-pick mode to Map
    BackHandler(enabled = uiModel.activeTab != MainTab.MAP || uiModel.isPickingLocationOnMap) {
        if (uiModel.isPickingLocationOnMap) {
            viewModel.cancelPickLocationOnMap()
        } else {
            viewModel.selectTab(MainTab.MAP)
        }
    }

    val notifications = (notificationsState as? UiState.Success)?.data ?: emptyList()
    val unreadCount = notifications.count { !it.seen }
    val allResidentsCount = (residentsState as? UiState.Success)?.data?.size ?: 0

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedWidth = maxWidth >= 720.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                )
            },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars),
                    title = {
                        Column {
                            Text(
                                text = "Peta Warga Banjar",
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val syncSuffix = when {
                                uiModel.isAutoSyncing -> " • Sync..."
                                uiModel.hasPendingSheetPush -> " • Menunggu Kirim Sheet"
                                (sheetConfig?.spreadsheetId?.isNotBlank() == true || uiModel.appsScriptUrl.isNotBlank()) && uiModel.autoSyncEnabled -> " • Live 2-Arah"
                                else -> " • 1 Data"
                            }
                            Text(
                                text = if (uiModel.isPublicMode) {
                                    "Mode Publik • $allResidentsCount Rumah$syncSuffix"
                                } else {
                                    "Mode Editor • $allResidentsCount Rumah$syncSuffix"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiModel.isPublicMode) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                    },
                    actions = {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (uiModel.isPublicMode) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { viewModel.togglePublicMode() }
                                .testTag("top_mode_toggle")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = if (uiModel.isPublicMode) Icons.Filled.Public else Icons.Filled.Lock,
                                    contentDescription = "Ganti Mode Publik/Editor",
                                    tint = if (uiModel.isPublicMode) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (uiModel.isPublicMode) "Publik" else "Editor",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        IconButton(
                            onClick = { viewModel.selectTab(MainTab.SYNC_AUDIT) },
                            modifier = Modifier.testTag("notifications_bell_button")
                        ) {
                            BadgedBox(
                                badge = {
                                    if (unreadCount > 0) {
                                        Badge { Text(unreadCount.coerceAtMost(99).toString()) }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Notifications,
                                    contentDescription = "Notifikasi Real-Time & Log Audit"
                                )
                            }
                        }
                    }
                )
            },
            floatingActionButton = {
                if (!uiModel.isPublicMode && !uiModel.isPickingLocationOnMap &&
                    (uiModel.activeTab == MainTab.MAP || uiModel.activeTab == MainTab.LIST)
                ) {
                    FloatingActionButton(
                        onClick = { viewModel.openCreateForm() },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .then(
                                if (isExpandedWidth) Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                                else Modifier
                            )
                            .testTag("add_resident_fab")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Tambah Data Warga")
                    }
                }
            },
            bottomBar = {
                if (!isExpandedWidth) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = uiModel.activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    val icon = tabIcon(tab, selected)
                                    if (tab == MainTab.SYNC_AUDIT && unreadCount > 0) {
                                        BadgedBox(badge = { Badge { Text(unreadCount.toString()) } }) {
                                            Icon(icon, contentDescription = tab.label)
                                        }
                                    } else {
                                        Icon(icon, contentDescription = tab.label)
                                    }
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_${tab.name}")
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
                if (isExpandedWidth) {
                    NavigationRail(
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = uiModel.activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(tabIcon(tab, selected), contentDescription = tab.label) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (uiModel.isBusy) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        // Real-Time Notification Banner on live admin updates
                        AnimatedVisibility(
                            visible = uiModel.liveNotificationBanner != null,
                            enter = slideInVertically() + fadeIn(),
                            exit = slideOutVertically() + fadeOut()
                        ) {
                            uiModel.liveNotificationBanner?.let { live ->
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.markNotificationSeen(live.id)
                                            viewModel.dismissLiveNotificationBanner()
                                            viewModel.selectTab(MainTab.SYNC_AUDIT)
                                        }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Notifications,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = live.title,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            Text(
                                                text = "${live.message} (${live.actorEmail})",
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.dismissLiveNotificationBanner() },
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(Icons.Filled.Close, contentDescription = "Tutup Notifikasi")
                                        }
                                    }
                                }
                            }
                        }

                        when (val state = residentsState) {
                            is UiState.Loading -> {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        CircularProgressIndicator()
                                        Spacer(modifier = Modifier.size(12.dp))
                                        Text("Memuat Database Peta Warga...")
                                    }
                                }
                            }
                            is UiState.Error -> {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(24.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.errorContainer
                                    ) {
                                        Text(
                                            text = "Terjadi kendala sinkronisasi: ${state.message}",
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(16.dp)
                                        )
                                    }
                                }
                            }
                            is UiState.Success -> {
                                when (uiModel.activeTab) {
                                    MainTab.MAP -> {
                                        MapTabScreen(
                                            filteredResidents = filteredResidents,
                                            totalCount = state.data.size,
                                            statusCounts = statusCounts,
                                            uiModel = uiModel,
                                            viewModel = viewModel
                                        )
                                    }
                                    MainTab.LIST -> {
                                        WargaListScreen(
                                            residents = filteredResidents,
                                            totalCount = state.data.size,
                                            statusCounts = statusCounts,
                                            searchQuery = uiModel.searchQuery,
                                            selectedStatus = uiModel.selectedStatusFilter,
                                            isPublicMode = uiModel.isPublicMode,
                                            onSearchChange = viewModel::updateSearchQuery,
                                            onToggleStatus = viewModel::toggleStatusFilter,
                                            onSelectResidentOnMap = { viewModel.focusResidentOnMap(it) },
                                            onEditResident = { viewModel.openEditForm(it) }
                                        )
                                    }
                                    MainTab.TABLE -> {
                                        DataTableScreen(
                                            residents = filteredResidents,
                                            isPublicMode = uiModel.isPublicMode,
                                            onJumpToMap = { viewModel.focusResidentOnMap(it) },
                                            onOpenFullPhoto = { viewModel.openFullScreenPhoto(it) },
                                            onImportCsvUri = { uri -> viewModel.requestCsvImport(context, uri) },
                                            onExportCsvUri = { uri -> viewModel.exportCsvToUri(context, uri) }
                                        )
                                    }
                                    MainTab.SYNC_AUDIT -> {
                                        SyncAndAuditScreen(
                                            userEmail = currentUserEmail,
                                            isPublicMode = uiModel.isPublicMode,
                                            sheetConfig = sheetConfig,
                                            oauthToken = uiModel.oauthAccessToken,
                                            appsScriptUrl = uiModel.appsScriptUrl,
                                            hasPendingSheetPush = uiModel.hasPendingSheetPush,
                                            lastSyncError = uiModel.lastSyncError,
                                            autoSyncEnabled = uiModel.autoSyncEnabled,
                                            isAutoSyncing = uiModel.isAutoSyncing,
                                            lastAutoSyncLabel = uiModel.lastAutoSyncLabel,
                                            notificationsState = notificationsState,
                                            auditLogsState = auditLogsState,
                                            publicShareLink = viewModel.buildPublicShareLink(),
                                            onTogglePublicMode = viewModel::togglePublicMode,
                                            onToggleAutoSync = viewModel::toggleAutoSync,
                                            onSyncNow = { viewModel.syncNowWithSheetOrBundled(context) },
                                            onWorkspaceTokenAuthorized = viewModel::onWorkspaceTokenAuthorized,
                                            onUpdateOAuthToken = viewModel::updateOAuthAccessToken,
                                            onSaveAppsScriptUrl = viewModel::saveAppsScriptWebhookUrl,
                                            onShowMessage = viewModel::showBanner,
                                            onSaveSheetLink = viewModel::linkExistingSpreadsheetLocally,
                                            onRequestCreateWorkspace = viewModel::requestCreateWorkspace,
                                            onRequestCreateTab = viewModel::requestCreateSheetTab,
                                            onRequestPullSheet = viewModel::requestPullFromSheet,
                                            onRequestPushSheet = viewModel::requestPushToSheet,
                                            onMarkNotificationSeen = viewModel::markNotificationSeen,
                                            onMarkAllNotificationsSeen = viewModel::markAllNotificationsSeen,
                                            onSignOut = {
                                                signOut(
                                                    credentialManager = credentialManager,
                                                    scope = scope
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Add / Edit Resident Modal
    if (uiModel.isFormOpen && uiModel.editingResident != null) {
        val draft = uiModel.editingResident!!
        val isEdit = draft.id.isNotBlank()
        ResidentFormDialog(
            initialResident = draft,
            isEdit = isEdit,
            pickedCoordinate = uiModel.pickedCoordinate,
            onDismiss = viewModel::closeForm,
            onPickLocationOnMap = viewModel::startPickLocationOnMap,
            onRequestSave = viewModel::requestSaveResident
        )
    }

    // Full-Screen Photo Modal
    uiModel.fullScreenPhotoResident?.let { res ->
        FullScreenPhotoDialog(
            resident = res,
            onDismiss = { viewModel.openFullScreenPhoto(null) }
        )
    }

    // Mandatory Confirmation Dialog for all Firestore / Sheets / Drive writes & deletes
    uiModel.pendingConfirmation?.let { pending ->
        AlertDialog(
            onDismissRequest = viewModel::dismissConfirmation,
            title = { Text(pending.title) },
            text = { Text(pending.message) },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmPendingAction,
                    colors = if (pending.isDestructive) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier.testTag("confirm_action_button")
                ) {
                    Text(pending.confirmLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissConfirmation) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun MapTabScreen(
    filteredResidents: List<com.example.data.model.Resident>,
    totalCount: Int,
    statusCounts: Map<ResidentStatus, Int>,
    uiModel: com.example.ui.viewmodel.PetaWargaUiModel,
    viewModel: PetaWargaViewModel
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Quick Search & Status Filter Bar on Map
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = uiModel.searchQuery,
                    onValueChange = viewModel::updateSearchQuery,
                    placeholder = { Text("Cari nama, gang/banjar, atau ID warga...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (uiModel.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                Icon(Icons.Filled.Close, contentDescription = "Hapus pencarian")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("map_search_input")
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    FilterChip(
                        selected = uiModel.selectedStatusFilter == null,
                        onClick = { viewModel.toggleStatusFilter(null) },
                        label = { Text("Semua ($totalCount)") }
                    )
                    ResidentStatus.entries.forEach { st ->
                        FilterChip(
                            selected = uiModel.selectedStatusFilter == st,
                            onClick = { viewModel.toggleStatusFilter(st) },
                            label = { Text("${st.shortLabel} (${statusCounts[st] ?: 0})") },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(st.markerColor)
                                )
                            }
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            InteractiveMapCanvas(
                residents = filteredResidents,
                selectedResident = uiModel.selectedResident,
                layerMode = uiModel.mapLayerMode,
                showPermanentLabels = uiModel.showPermanentLabels,
                isPickingLocation = uiModel.isPickingLocationOnMap,
                cameraCommand = uiModel.cameraCommand,
                onToggleLayer = viewModel::toggleMapLayer,
                onToggleLabels = viewModel::togglePermanentLabels,
                onCenterAll = viewModel::centerMapOnAllResidents,
                onSelectResident = { viewModel.selectResident(it) },
                onPickCoordinate = { lat, lng -> viewModel.onMapCoordinatePicked(lat, lng) },
                onCancelPick = viewModel::cancelPickLocationOnMap
            )

            // Selected Resident Detail Popup Overlay
            val selected = uiModel.selectedResident
            if (selected != null && !uiModel.isPickingLocationOnMap) {
                ResidentDetailCard(
                    resident = selected,
                    isPublicMode = uiModel.isPublicMode,
                    onDismiss = { viewModel.selectResident(null) },
                    onEdit = { viewModel.openEditForm(selected) },
                    onDelete = { viewModel.requestDeleteResident(selected) },
                    onOpenFullPhoto = { viewModel.openFullScreenPhoto(selected) },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}

private fun tabIcon(tab: MainTab, selected: Boolean) = when (tab) {
    MainTab.MAP -> if (selected) Icons.Filled.Map else Icons.Outlined.Map
    MainTab.LIST -> if (selected) Icons.Filled.People else Icons.Outlined.People
    MainTab.TABLE -> if (selected) Icons.Filled.TableChart else Icons.Outlined.TableChart
    MainTab.SYNC_AUDIT -> if (selected) Icons.Filled.Sync else Icons.Outlined.Sync
}
