package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AuditActionType
import com.example.data.model.AuditLog
import com.example.data.model.ChangeNotification
import com.example.data.model.Resident
import com.example.data.model.ResidentStatus
import com.example.data.model.SheetConfig
import com.example.data.remote.GoogleWorkspaceService
import com.example.data.remote.SheetAuthExpiredException
import com.example.data.repository.WargaRepository
import com.example.data.util.CsvCodec
import com.example.data.util.ImageCompressionHelper
import com.example.ui.auth.GoogleWorkspaceAuthHelper
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class MapLayerMode(val label: String) {
    PETA_JALAN("Peta Jalan"),
    SATELIT("Satelit")
}

enum class MainTab(val label: String) {
    MAP("Peta"),
    LIST("Warga"),
    TABLE("Data_Warga"),
    SYNC_AUDIT("Sync & Audit")
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class MapCameraCommand(
    val id: Long = System.currentTimeMillis(),
    val targetLat: Double? = null,
    val targetLng: Double? = null,
    val targetZoom: Double? = null,
    val fitAllResidents: Boolean = false
)

sealed interface PendingConfirmation {
    val title: String
    val message: String
    val confirmLabel: String
    val isDestructive: Boolean

    data class SaveResident(
        val resident: Resident,
        val isEdit: Boolean,
        val pendingPhotoBytes: ByteArray?,
        val previousDriveFileId: String?
    ) : PendingConfirmation {
        override val title = if (isEdit) "Konfirmasi Ubah Data Warga" else "Konfirmasi Tambah Warga"
        override val message = if (isEdit) {
            "Simpan perubahan data ${resident.namaWarga} (${resident.code}) ke database & perbarui Google Sheets?"
        } else {
            "Tambahkan warga baru ${resident.namaWarga} (${resident.code}) ke database & perbarui Google Sheets?"
        }
        override val confirmLabel = "Simpan Data"
        override val isDestructive = false
    }

    data class DeleteResident(val resident: Resident) : PendingConfirmation {
        override val title = "Konfirmasi Hapus Data Warga"
        override val message = "Hapus permanen ${resident.namaWarga} (${resident.code}) dari peta, database, Google Sheets, serta foto Drive terkait?"
        override val confirmLabel = "Ya, Hapus"
        override val isDestructive = true
    }

    data class ImportCsv(val residents: List<Resident>, val sourceName: String) : PendingConfirmation {
        override val title = "Konfirmasi Impor Data_Warga"
        override val message = "Impor ${residents.size} baris warga dari $sourceName & sinkronkan ke Google Sheets? Data dengan ID sama akan diperbarui."
        override val confirmLabel = "Impor Sekarang"
        override val isDestructive = false
    }

    data class PullFromSheet(val urlOrId: String, val tabName: String) : PendingConfirmation {
        override val title = "Konfirmasi Tarik Data Google Sheets"
        override val message = "Tarik dan satukan data 8 kolom dari tab '$tabName' ke database aplikasi?"
        override val confirmLabel = "Tarik Data"
        override val isDestructive = false
    }

    data class PushToSheet(val spreadsheetId: String, val tabName: String) : PendingConfirmation {
        override val title = "Konfirmasi Kirim Data ke Google Sheets"
        override val message = "Timpa isi tab '$tabName' pada Google Sheets dengan seluruh data warga saat ini? Tindakan ini mengubah spreadsheet."
        override val confirmLabel = "Kirim ke Sheets"
        override val isDestructive = true
    }

    data class CreateWorkspace(val sheetTitle: String, val tabName: String) : PendingConfirmation {
        override val title = "Buat Spreadsheet & Folder Drive Baru"
        override val message = "Buat spreadsheet '$sheetTitle' (tab '$tabName' 8 kolom) dan folder Google Drive 'Foto_Peta_Warga'?"
        override val confirmLabel = "Buat Sekarang"
        override val isDestructive = false
    }

    data class CreateSheetTab(val spreadsheetId: String, val newTabName: String) : PendingConfirmation {
        override val title = "Buat Tab Baru di Spreadsheet"
        override val message = "Tambahkan tab '$newTabName' pada Google Spreadsheet tertaut?"
        override val confirmLabel = "Buat Tab"
        override val isDestructive = false
    }
}

data class PetaWargaUiModel(
    val activeTab: MainTab = MainTab.MAP,
    val searchQuery: String = "",
    val selectedStatusFilter: ResidentStatus? = null,
    val mapLayerMode: MapLayerMode = MapLayerMode.PETA_JALAN,
    val showPermanentLabels: Boolean = false,
    val isPublicMode: Boolean = false,
    val isPickingLocationOnMap: Boolean = false,
    val pickedCoordinate: Pair<Double, Double>? = null,
    val selectedResident: Resident? = null,
    val editingResident: Resident? = null,
    val isFormOpen: Boolean = false,
    val fullScreenPhotoResident: Resident? = null,
    val pendingConfirmation: PendingConfirmation? = null,
    val isBusy: Boolean = false,
    val statusBanner: String? = null,
    val liveNotificationBanner: ChangeNotification? = null,
    val cameraCommand: MapCameraCommand? = null,
    val oauthAccessToken: String = "",
    val appsScriptUrl: String = "",
    val hasPendingSheetPush: Boolean = false,
    val lastSyncError: String? = null,
    val autoSyncEnabled: Boolean = true,
    val isAutoSyncing: Boolean = false,
    val lastAutoSyncLabel: String? = null
)

class PetaWargaViewModel(
    private val appContext: Context,
    private val repository: WargaRepository,
    private val workspaceService: GoogleWorkspaceService,
    private val currentUserId: String,
    private val currentUserEmail: String
) : ViewModel() {

    private val workspacePrefs = appContext.getSharedPreferences(
        "peta_warga_workspace_$currentUserId",
        Context.MODE_PRIVATE
    )

    private val _uiModel = MutableStateFlow(
        PetaWargaUiModel(
            appsScriptUrl = workspacePrefs.getString(KEY_APPS_SCRIPT_URL, "").orEmpty(),
            hasPendingSheetPush = workspacePrefs.getBoolean(KEY_PENDING_PUSH, false)
        )
    )
    val uiModel: StateFlow<PetaWargaUiModel> = _uiModel.asStateFlow()

    private val syncMutex = Mutex()
    private val _seenNotifIds = mutableSetOf<String>()
    private var hasLoadedInitialNotifs = false

    val residentsState: StateFlow<UiState<List<Resident>>> = repository.observeResidents(currentUserId)
        .map<List<Resident>, UiState<List<Resident>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing residents", rootError)
            emit(UiState.Error(rootError.message ?: "Gagal memuat data warga"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val filteredResidents: StateFlow<List<Resident>> = combine(
        residentsState,
        _uiModel
    ) { state, ui ->
        val all = (state as? UiState.Success)?.data ?: emptyList()
        val q = ui.searchQuery.trim().lowercase()
        all.filter { resident ->
            val matchesStatus = ui.selectedStatusFilter == null || resident.statusEnum == ui.selectedStatusFilter
            val matchesQuery = q.isEmpty() ||
                resident.namaWarga.lowercase().contains(q) ||
                resident.alamat.lowercase().contains(q) ||
                resident.code.lowercase().contains(q)
            matchesStatus && matchesQuery
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = emptyList()
    )

    val statusCounts: StateFlow<Map<ResidentStatus, Int>> = residentsState.map { state ->
        val all = (state as? UiState.Success)?.data ?: emptyList()
        ResidentStatus.entries.associateWith { status ->
            all.count { it.statusEnum == status }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = emptyMap()
    )

    val auditLogsState: StateFlow<UiState<List<AuditLog>>> = repository.observeAuditLogs(currentUserId)
        .map<List<AuditLog>, UiState<List<AuditLog>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing audit logs", rootError)
            emit(UiState.Error(rootError.message ?: "Gagal memuat log audit"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val notificationsState: StateFlow<UiState<List<ChangeNotification>>> = repository.observeNotifications(currentUserId)
        .map<List<ChangeNotification>, UiState<List<ChangeNotification>>> { list ->
            if (!hasLoadedInitialNotifs) {
                hasLoadedInitialNotifs = true
                _seenNotifIds.addAll(list.map { it.id })
            } else {
                val newestUnseen = list.firstOrNull { !it.seen && it.id !in _seenNotifIds }
                _seenNotifIds.addAll(list.map { it.id })
                if (newestUnseen != null) {
                    _uiModel.update { it.copy(liveNotificationBanner = newestUnseen) }
                }
            }
            UiState.Success(list)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing notifications", rootError)
            emit(UiState.Error(rootError.message ?: "Gagal memuat notifikasi"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val sheetConfigState: StateFlow<SheetConfig?> = repository.observeSheetConfig(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing sheet config", error)
            emit(null)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = null
        )

    init {
        refreshWorkspaceTokenSilently()
        observeAutoSheetSync()
    }

    private fun refreshWorkspaceTokenSilently() {
        viewModelScope.launch {
            val token = GoogleWorkspaceAuthHelper.silentRefreshToken(appContext)
            if (!token.isNullOrBlank()) {
                _uiModel.update { it.copy(oauthAccessToken = token, lastSyncError = null) }
            }
        }
    }

    private fun setPendingSheetPush(pending: Boolean) {
        workspacePrefs.edit().putBoolean(KEY_PENDING_PUSH, pending).apply()
        _uiModel.update { it.copy(hasPendingSheetPush = pending) }
    }

    private suspend fun resolveFreshOAuthToken(forceRefresh: Boolean = false): String {
        val current = _uiModel.value.oauthAccessToken
        if (!forceRefresh && current.isNotBlank()) return current
        val refreshed = GoogleWorkspaceAuthHelper.silentRefreshToken(appContext)
        if (!refreshed.isNullOrBlank()) {
            _uiModel.update { it.copy(oauthAccessToken = refreshed) }
            return refreshed
        }
        return if (forceRefresh) "" else current
    }

    private suspend fun pushAllResidentsToConnectedSheet(
        spreadsheetId: String,
        tabName: String
    ): Result<Int> {
        val latestResidents = repository.getAllResidentsOnce()
        val webhook = _uiModel.value.appsScriptUrl.trim()
        var token = resolveFreshOAuthToken(forceRefresh = false)

        if (token.isNotBlank() && spreadsheetId.isNotBlank()) {
            var res = workspaceService.pushResidentsToSheet(token, spreadsheetId, tabName, latestResidents)
            if (res.exceptionOrNull() is SheetAuthExpiredException) {
                token = resolveFreshOAuthToken(forceRefresh = true)
                if (token.isNotBlank()) {
                    res = workspaceService.pushResidentsToSheet(token, spreadsheetId, tabName, latestResidents)
                }
            }
            if (res.isSuccess) {
                return Result.success(latestResidents.size)
            }
            if (webhook.isNotBlank()) {
                val hookRes = workspaceService.pushResidentsViaAppsScript(webhook, tabName, latestResidents)
                if (hookRes.isSuccess) return Result.success(latestResidents.size)
            }
            return Result.failure(res.exceptionOrNull() ?: IllegalStateException("Gagal memperbarui Google Sheets."))
        }

        if (webhook.isNotBlank()) {
            val hookRes = workspaceService.pushResidentsViaAppsScript(webhook, tabName, latestResidents)
            return if (hookRes.isSuccess) {
                Result.success(latestResidents.size)
            } else {
                Result.failure(hookRes.exceptionOrNull() ?: IllegalStateException("Gagal mengirim via Apps Script."))
            }
        }

        return Result.failure(
            IllegalStateException("Ketuk 'Hubungkan Akun Google' atau isi URL Apps Script di Sync & Audit agar perubahan otomatis masuk ke Sheet.")
        )
    }

    private suspend fun fetchLiveSheetWithTokenRefresh(
        spreadsheetId: String,
        tabName: String
    ): Result<List<Resident>> {
        var token = resolveFreshOAuthToken(forceRefresh = false)
        val webhook = _uiModel.value.appsScriptUrl.trim()
        var res = workspaceService.fetchSheetResidents(spreadsheetId, tabName, token, webhook)
        if (res.exceptionOrNull() is SheetAuthExpiredException) {
            token = resolveFreshOAuthToken(forceRefresh = true)
            res = workspaceService.fetchSheetResidents(spreadsheetId, tabName, token, webhook)
        }
        return res
    }

    private fun observeAutoSheetSync() {
        viewModelScope.launch {
            combine(
                sheetConfigState,
                _uiModel.map { Triple(it.autoSyncEnabled, it.appsScriptUrl, it.oauthAccessToken.isNotBlank()) }
                    .distinctUntilChanged()
            ) { cfg, settings ->
                cfg to settings
            }.collectLatest { (cfg, settings) ->
                val (enabled, webhookUrl, _) = settings
                val hasSheet = cfg != null && cfg.spreadsheetId.isNotBlank()
                if (!enabled || (!hasSheet && webhookUrl.isBlank())) {
                    return@collectLatest
                }
                while (isActive) {
                    if (!_uiModel.value.isBusy && _uiModel.value.pendingConfirmation == null) {
                        syncMutex.withLock {
                            _uiModel.update { it.copy(isAutoSyncing = true) }
                            try {
                                val targetSheetId = cfg?.spreadsheetId.orEmpty()
                                val targetTab = cfg?.sheetTabName ?: "Data_Warga"

                                if (_uiModel.value.hasPendingSheetPush) {
                                    // Push pending app changes BEFORE pulling so local edits are never overwritten!
                                    val pushRes = pushAllResidentsToConnectedSheet(targetSheetId, targetTab)
                                    pushRes.onSuccess { count ->
                                        setPendingSheetPush(false)
                                        _uiModel.update {
                                            it.copy(
                                                lastAutoSyncLabel = formatNowTime(),
                                                lastSyncError = null,
                                                statusBanner = "Pembaruan lokal ($count data) otomatis terkirim ke Google Sheets."
                                            )
                                        }
                                    }.onFailure { err ->
                                        _uiModel.update { it.copy(lastSyncError = err.localizedMessage) }
                                    }
                                } else if (targetSheetId.isNotBlank()) {
                                    val fetchRes = fetchLiveSheetWithTokenRefresh(targetSheetId, targetTab)
                                    fetchRes.onSuccess { rows ->
                                        val syncRes = repository.reconcileWithSheetRows(
                                            incomingResidents = rows,
                                            sourceLabel = "Google Sheets ($targetTab)",
                                            mirrorDeletions = true
                                        )
                                        syncRes.onSuccess { report ->
                                            _uiModel.update {
                                                it.copy(
                                                    lastAutoSyncLabel = formatNowTime(),
                                                    lastSyncError = null,
                                                    statusBanner = if (report.totalChanged > 0) {
                                                        "Real-time sync: +${report.created} baru, ~${report.updated} diubah, -${report.deleted} dihapus."
                                                    } else {
                                                        it.statusBanner
                                                    }
                                                )
                                            }
                                        }
                                    }.onFailure { err ->
                                        _uiModel.update { it.copy(lastSyncError = err.localizedMessage) }
                                    }
                                }
                            } finally {
                                _uiModel.update { it.copy(isAutoSyncing = false) }
                            }
                        }
                    }
                    delay(AUTO_SYNC_INTERVAL_MILLIS)
                }
            }
        }
    }

    fun ensureInitialDatasetLoaded(context: Context) {
        viewModelScope.launch {
            repository.seedInitialCsvIfEmpty(context)
        }
    }

    fun toggleAutoSync() {
        _uiModel.update { current ->
            val next = !current.autoSyncEnabled
            current.copy(
                autoSyncEnabled = next,
                statusBanner = if (next) {
                    "Sinkronisasi real-time otomatis diaktifkan."
                } else {
                    "Sinkronisasi real-time otomatis dijeda."
                }
            )
        }
    }

    fun onWorkspaceTokenAuthorized(token: String) {
        _uiModel.update {
            it.copy(
                oauthAccessToken = token.trim(),
                lastSyncError = null,
                statusBanner = "Izin Google Sheets & Drive aktif! Perubahan aplikasi akan otomatis memperbarui Sheet."
            )
        }
        // Immediately flush any pending local changes to Google Sheets
        if (_uiModel.value.hasPendingSheetPush) {
            syncNowWithSheetOrBundled(appContext)
        }
    }

    fun saveAppsScriptWebhookUrl(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) {
            workspacePrefs.edit().putString(KEY_APPS_SCRIPT_URL, "").apply()
            _uiModel.update {
                it.copy(
                    appsScriptUrl = "",
                    lastSyncError = null,
                    statusBanner = "URL Web App Apps Script dihapus."
                )
            }
            return
        }

        val validationError = workspaceService.validateAppsScriptUrl(clean)
        if (validationError != null) {
            _uiModel.update { it.copy(lastSyncError = validationError) }
            showBanner(validationError)
            return
        }

        workspacePrefs.edit().putString(KEY_APPS_SCRIPT_URL, clean).apply()
        _uiModel.update { it.copy(appsScriptUrl = clean, lastSyncError = null, isAutoSyncing = true) }

        viewModelScope.launch {
            syncMutex.withLock {
                try {
                    val currentCfg = sheetConfigState.value
                    val tabName = currentCfg?.sheetTabName?.ifBlank { "Data_Warga" } ?: "Data_Warga"
                    val fetchRes = workspaceService.fetchSheetViaAppsScript(clean, tabName)
                    fetchRes.onSuccess { fetched ->
                        val resolvedSheetId = fetched.spreadsheetId.ifBlank { currentCfg?.spreadsheetId.orEmpty() }
                        val resolvedSheetUrl = fetched.spreadsheetUrl.ifBlank {
                            if (resolvedSheetId.isNotBlank()) "https://docs.google.com/spreadsheets/d/$resolvedSheetId/edit"
                            else currentCfg?.spreadsheetUrl.orEmpty()
                        }
                        val resolvedTab = fetched.tabName.ifBlank { tabName }

                        if (resolvedSheetId.isNotBlank()) {
                            repository.saveSheetConfig(
                                SheetConfig(
                                    spreadsheetId = resolvedSheetId,
                                    spreadsheetUrl = resolvedSheetUrl,
                                    sheetTabName = resolvedTab,
                                    driveFolderId = currentCfg?.driveFolderId.orEmpty(),
                                    driveFolderName = currentCfg?.driveFolderName ?: "Foto_Peta_Warga",
                                    publicShareEnabled = currentCfg?.publicShareEnabled ?: true
                                )
                            )
                        }

                        if (_uiModel.value.hasPendingSheetPush || fetched.residents.isEmpty()) {
                            val pushRes = pushAllResidentsToConnectedSheet(resolvedSheetId, resolvedTab)
                            pushRes.onSuccess { count ->
                                setPendingSheetPush(false)
                                _uiModel.update {
                                    it.copy(
                                        lastAutoSyncLabel = formatNowTime(),
                                        lastSyncError = null,
                                        statusBanner = "Terhubung! $count data warga langsung disatukan ke Google Sheets ($resolvedTab)."
                                    )
                                }
                            }.onFailure { err ->
                                _uiModel.update { it.copy(lastSyncError = err.localizedMessage) }
                                showBanner("URL disimpan, gagal kirim awal ke Sheet: ${err.localizedMessage}")
                            }
                        } else {
                            val syncRes = repository.reconcileWithSheetRows(
                                incomingResidents = fetched.residents,
                                sourceLabel = "Apps Script ($resolvedTab)",
                                mirrorDeletions = true
                            )
                            syncRes.onSuccess { report ->
                                setPendingSheetPush(false)
                                _uiModel.update {
                                    it.copy(
                                        lastAutoSyncLabel = formatNowTime(),
                                        lastSyncError = null,
                                        statusBanner = if (report.totalChanged > 0) {
                                            "Terhubung! Disatukan: +${report.created} baru, ~${report.updated} diubah, -${report.deleted} dihapus."
                                        } else {
                                            "Terhubung Real-Time 2 Arah! ${fetched.residents.size} data sudah selaras."
                                        }
                                    )
                                }
                            }.onFailure { err ->
                                showBanner("Terhubung ke Sheet, gagal menyatukan: ${err.localizedMessage}")
                            }
                        }
                    }.onFailure { err ->
                        _uiModel.update { it.copy(lastSyncError = err.localizedMessage) }
                        showBanner(err.localizedMessage ?: "Gagal menghubungi URL Web App Apps Script.")
                    }
                } finally {
                    _uiModel.update { it.copy(isAutoSyncing = false) }
                }
            }
        }
    }

    fun syncNowWithSheetOrBundled(context: Context) {
        if (_uiModel.value.isAutoSyncing || _uiModel.value.isBusy) return
        viewModelScope.launch {
            syncMutex.withLock {
                _uiModel.update { it.copy(isAutoSyncing = true) }
                try {
                    val cfg = sheetConfigState.value
                    val hasSheet = cfg != null && cfg.spreadsheetId.isNotBlank()
                    val hasWebhook = _uiModel.value.appsScriptUrl.isNotBlank()

                    if (hasSheet || hasWebhook) {
                        val sheetId = cfg?.spreadsheetId.orEmpty()
                        val tabName = cfg?.sheetTabName ?: "Data_Warga"

                        if (_uiModel.value.hasPendingSheetPush) {
                            val pushRes = pushAllResidentsToConnectedSheet(sheetId, tabName)
                            pushRes.onSuccess { count ->
                                setPendingSheetPush(false)
                                repository.logExternalAction(
                                    action = AuditActionType.SYNC_SHEET,
                                    residentCode = "SYNC",
                                    residentName = tabName,
                                    summary = "Menyatukan $count baris perubahan aplikasi ke Google Sheets ($tabName).",
                                    notifTitle = "Data Disatukan ke Sheets",
                                    notifMessage = "$count data warga berhasil diperbarui di Google Sheets."
                                )
                                _uiModel.update {
                                    it.copy(
                                        lastAutoSyncLabel = formatNowTime(),
                                        lastSyncError = null,
                                        statusBanner = "Berhasil memperbarui Google Sheets ($count data disatukan)."
                                    )
                                }
                            }.onFailure { err ->
                                _uiModel.update { it.copy(lastSyncError = err.localizedMessage) }
                                showBanner("Gagal kirim ke Sheet: ${err.localizedMessage}")
                            }
                        } else if (hasSheet) {
                            val fetchRes = fetchLiveSheetWithTokenRefresh(sheetId, tabName)
                            fetchRes.onSuccess { rows ->
                                val syncRes = repository.reconcileWithSheetRows(
                                    incomingResidents = rows,
                                    sourceLabel = "Google Sheets ($tabName)",
                                    mirrorDeletions = true
                                )
                                syncRes.onSuccess { report ->
                                    _uiModel.update {
                                        it.copy(
                                            lastAutoSyncLabel = formatNowTime(),
                                            lastSyncError = null,
                                            statusBanner = if (report.totalChanged > 0) {
                                                "Data disatukan: +${report.created} baru, ~${report.updated} diubah, -${report.deleted} dihapus."
                                            } else {
                                                "Database sudah 100% selaras dengan Google Sheets (${rows.size} warga)."
                                            }
                                        )
                                    }
                                }.onFailure { err ->
                                    showBanner("Gagal menyatukan data: ${err.localizedMessage}")
                                }
                            }.onFailure { err ->
                                _uiModel.update { it.copy(lastSyncError = err.localizedMessage) }
                                showBanner(err.localizedMessage ?: "Gagal terhubung ke Google Sheets.")
                            }
                        }
                    } else {
                        val csvText = withContext(Dispatchers.IO) {
                            context.assets.open("database_peta_warga.csv").bufferedReader().use { it.readText() }
                        }
                        val parsed = CsvCodec.parseCsv(csvText)
                        val syncRes = repository.reconcileWithSheetRows(
                            incomingResidents = parsed,
                            sourceLabel = "Lampiran Database_Peta_Warga",
                            mirrorDeletions = true
                        )
                        syncRes.onSuccess { report ->
                            _uiModel.update {
                                it.copy(
                                    lastAutoSyncLabel = formatNowTime(),
                                    lastSyncError = null,
                                    statusBanner = if (report.totalChanged > 0) {
                                        "1 data disatukan: +${report.created} baru, ~${report.updated} diubah, -${report.deleted} dihapus."
                                    } else {
                                        "Database sudah 100% sama dengan lampiran Database_Peta_Warga (${parsed.size} warga)."
                                    }
                                )
                            }
                        }.onFailure { err ->
                            showBanner("Gagal menyatukan lampiran: ${err.localizedMessage}")
                        }
                    }
                } finally {
                    _uiModel.update { it.copy(isAutoSyncing = false) }
                }
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _uiModel.update { it.copy(activeTab = tab) }
    }

    fun updateSearchQuery(query: String) {
        _uiModel.update { it.copy(searchQuery = query) }
    }

    fun toggleStatusFilter(status: ResidentStatus?) {
        _uiModel.update { current ->
            val next = if (current.selectedStatusFilter == status) null else status
            current.copy(selectedStatusFilter = next)
        }
    }

    fun toggleMapLayer() {
        _uiModel.update {
            val next = if (it.mapLayerMode == MapLayerMode.PETA_JALAN) MapLayerMode.SATELIT else MapLayerMode.PETA_JALAN
            it.copy(mapLayerMode = next)
        }
    }

    fun togglePermanentLabels() {
        _uiModel.update { it.copy(showPermanentLabels = !it.showPermanentLabels) }
    }

    fun togglePublicMode() {
        _uiModel.update {
            val nextPublic = !it.isPublicMode
            it.copy(
                isPublicMode = nextPublic,
                isFormOpen = if (nextPublic) false else it.isFormOpen,
                isPickingLocationOnMap = if (nextPublic) false else it.isPickingLocationOnMap,
                statusBanner = if (nextPublic) {
                    "Mode Publik aktif — data No. HP/KK disembunyikan & pengeditan dikunci."
                } else {
                    "Mode Editor aktif — Anda dapat menambah, mengubah, dan menyinkronkan data."
                }
            )
        }
    }

    fun centerMapOnAllResidents() {
        _uiModel.update {
            it.copy(
                activeTab = MainTab.MAP,
                cameraCommand = MapCameraCommand(fitAllResidents = true)
            )
        }
    }

    fun focusResidentOnMap(resident: Resident, openPopup: Boolean = true) {
        _uiModel.update {
            it.copy(
                activeTab = MainTab.MAP,
                selectedResident = if (openPopup) resident else it.selectedResident,
                cameraCommand = MapCameraCommand(
                    targetLat = resident.latitude,
                    targetLng = resident.longitude,
                    targetZoom = 20.2
                )
            )
        }
    }

    fun selectResident(resident: Resident?) {
        _uiModel.update { it.copy(selectedResident = resident) }
    }

    fun openFullScreenPhoto(resident: Resident?) {
        _uiModel.update { it.copy(fullScreenPhotoResident = resident) }
    }

    fun openCreateForm(initialLat: Double? = null, initialLng: Double? = null) {
        if (_uiModel.value.isPublicMode) {
            showBanner("Nonaktifkan Mode Publik untuk menambah atau mengubah data.")
            return
        }
        val all = (residentsState.value as? UiState.Success)?.data ?: emptyList()
        val nextNum = all.mapNotNull {
            Regex("(\\d+)$").find(it.code)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }.maxOrNull()?.plus(1) ?: (all.size + 1)
        val generatedCode = "WRG-${nextNum.toString().padStart(3, '0')}"

        val draft = Resident(
            code = generatedCode,
            latitude = initialLat ?: -8.5275,
            longitude = initialLng ?: 115.3180,
            status = ResidentStatus.KRAMA_BANJAR.label
        )
        _uiModel.update {
            it.copy(
                editingResident = draft,
                pickedCoordinate = if (initialLat != null && initialLng != null) initialLat to initialLng else null,
                isFormOpen = true
            )
        }
    }

    fun openEditForm(resident: Resident) {
        if (_uiModel.value.isPublicMode) {
            showBanner("Mode Publik bersifat baca-saja.")
            return
        }
        _uiModel.update {
            it.copy(
                editingResident = resident,
                pickedCoordinate = resident.latitude to resident.longitude,
                isFormOpen = true
            )
        }
    }

    fun closeForm() {
        _uiModel.update {
            it.copy(
                isFormOpen = false,
                editingResident = null,
                isPickingLocationOnMap = false
            )
        }
    }

    fun startPickLocationOnMap() {
        _uiModel.update { current ->
            val draft = current.editingResident
            val hasValidDraftCoord = draft != null && (draft.latitude != 0.0 || draft.longitude != 0.0)
            current.copy(
                activeTab = MainTab.MAP,
                isFormOpen = false,
                isPickingLocationOnMap = true,
                cameraCommand = if (hasValidDraftCoord && draft != null) {
                    MapCameraCommand(
                        targetLat = draft.latitude,
                        targetLng = draft.longitude,
                        targetZoom = 20.5
                    )
                } else {
                    current.cameraCommand
                },
                statusBanner = "Perbesar peta hingga atap rumah terlihat jelas, lalu ketuk titik rumah atau tekan 'Gunakan (+)'."
            )
        }
    }

    fun onMapCoordinatePicked(lat: Double, lng: Double) {
        if (!_uiModel.value.isPickingLocationOnMap) return
        _uiModel.update { current ->
            val updatedDraft = current.editingResident?.copy(latitude = lat, longitude = lng)
            current.copy(
                isPickingLocationOnMap = false,
                pickedCoordinate = lat to lng,
                editingResident = updatedDraft,
                isFormOpen = updatedDraft != null,
                statusBanner = "Koordinat dipilih: %.6f, %.6f".format(lat, lng)
            )
        }
    }

    fun cancelPickLocationOnMap() {
        _uiModel.update {
            it.copy(
                isPickingLocationOnMap = false,
                isFormOpen = it.editingResident != null
            )
        }
    }

    fun requestSaveResident(
        resident: Resident,
        isEdit: Boolean,
        pendingPhotoBytes: ByteArray?,
        previousDriveFileId: String?
    ) {
        _uiModel.update {
            it.copy(
                pendingConfirmation = PendingConfirmation.SaveResident(
                    resident = resident,
                    isEdit = isEdit,
                    pendingPhotoBytes = pendingPhotoBytes,
                    previousDriveFileId = previousDriveFileId
                )
            )
        }
    }

    fun requestDeleteResident(resident: Resident) {
        if (_uiModel.value.isPublicMode) return
        _uiModel.update {
            it.copy(pendingConfirmation = PendingConfirmation.DeleteResident(resident))
        }
    }

    fun requestCsvImport(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val parsed = CsvCodec.parseCsv(text)
                if (parsed.isEmpty()) {
                    showBanner("File CSV tidak berisi baris warga yang valid.")
                } else {
                    _uiModel.update {
                        it.copy(pendingConfirmation = PendingConfirmation.ImportCsv(parsed, "File CSV"))
                    }
                }
            } catch (e: Exception) {
                showBanner("Gagal membaca file CSV: ${e.localizedMessage}")
            }
        }
    }

    fun requestPullFromSheet(urlOrId: String, tabName: String) {
        val sheetId = workspaceService.extractSpreadsheetId(urlOrId)
        if (sheetId == null) {
            showBanner("Link atau ID Google Sheets tidak valid.")
            return
        }
        _uiModel.update {
            it.copy(pendingConfirmation = PendingConfirmation.PullFromSheet(sheetId, tabName.ifBlank { "Data_Warga" }))
        }
    }

    fun requestPushToSheet(urlOrId: String, tabName: String) {
        val sheetId = workspaceService.extractSpreadsheetId(urlOrId)
        val hasWebhook = _uiModel.value.appsScriptUrl.isNotBlank()
        if (sheetId == null && !hasWebhook) {
            showBanner("Tautkan link Google Sheets atau URL Apps Script terlebih dahulu.")
            return
        }
        _uiModel.update {
            it.copy(
                pendingConfirmation = PendingConfirmation.PushToSheet(
                    spreadsheetId = sheetId.orEmpty(),
                    tabName = tabName.ifBlank { "Data_Warga" }
                )
            )
        }
    }

    fun requestCreateWorkspace(title: String, tabName: String) {
        _uiModel.update {
            it.copy(
                pendingConfirmation = PendingConfirmation.CreateWorkspace(
                    sheetTitle = title.ifBlank { "Database Peta Warga" },
                    tabName = tabName.ifBlank { "Data_Warga" }
                )
            )
        }
    }

    fun requestCreateSheetTab(urlOrId: String, newTabName: String) {
        val sheetId = workspaceService.extractSpreadsheetId(urlOrId)
        if (sheetId == null || newTabName.isBlank()) {
            showBanner("Masukkan link Spreadsheet dan nama tab baru.")
            return
        }
        _uiModel.update {
            it.copy(pendingConfirmation = PendingConfirmation.CreateSheetTab(sheetId, newTabName.trim()))
        }
    }

    fun dismissConfirmation() {
        _uiModel.update { it.copy(pendingConfirmation = null) }
    }

    fun confirmPendingAction() {
        val pending = _uiModel.value.pendingConfirmation ?: return
        _uiModel.update { it.copy(pendingConfirmation = null, isBusy = true) }

        viewModelScope.launch {
            try {
                when (pending) {
                    is PendingConfirmation.SaveResident -> executeSaveResident(pending)
                    is PendingConfirmation.DeleteResident -> executeDeleteResident(pending)
                    is PendingConfirmation.ImportCsv -> executeImportCsv(pending)
                    is PendingConfirmation.PullFromSheet -> executePullFromSheet(pending)
                    is PendingConfirmation.PushToSheet -> executePushToSheet(pending)
                    is PendingConfirmation.CreateWorkspace -> executeCreateWorkspace(pending)
                    is PendingConfirmation.CreateSheetTab -> executeCreateSheetTab(pending)
                }
            } finally {
                _uiModel.update { it.copy(isBusy = false) }
            }
        }
    }

    private suspend fun executeSaveResident(cmd: PendingConfirmation.SaveResident) {
        var finalResident = cmd.resident
        val config = sheetConfigState.value
        val webhook = _uiModel.value.appsScriptUrl.trim()
        var token = resolveFreshOAuthToken(forceRefresh = false)

        if (cmd.pendingPhotoBytes != null) {
            val fileName = "${finalResident.code}_${System.currentTimeMillis()}.jpg"
            val uploadRes = if (token.isNotBlank()) {
                var oauthRes = workspaceService.uploadPhotoToDrive(
                    accessToken = token,
                    folderId = config?.driveFolderId.orEmpty(),
                    fileName = fileName,
                    jpegBytes = cmd.pendingPhotoBytes
                )
                if (oauthRes.exceptionOrNull() is SheetAuthExpiredException) {
                    token = resolveFreshOAuthToken(forceRefresh = true)
                    if (token.isNotBlank()) {
                        oauthRes = workspaceService.uploadPhotoToDrive(
                            accessToken = token,
                            folderId = config?.driveFolderId.orEmpty(),
                            fileName = fileName,
                            jpegBytes = cmd.pendingPhotoBytes
                        )
                    }
                }
                if (oauthRes.isFailure && webhook.isNotBlank()) {
                    workspaceService.uploadPhotoViaAppsScript(
                        webhookUrl = webhook,
                        fileName = fileName,
                        jpegBytes = cmd.pendingPhotoBytes,
                        previousFileId = cmd.previousDriveFileId
                    )
                } else {
                    oauthRes
                }
            } else if (webhook.isNotBlank()) {
                workspaceService.uploadPhotoViaAppsScript(
                    webhookUrl = webhook,
                    fileName = fileName,
                    jpegBytes = cmd.pendingPhotoBytes,
                    previousFileId = cmd.previousDriveFileId
                )
            } else {
                null
            }

            uploadRes?.onSuccess { uploaded ->
                if (token.isNotBlank() && !cmd.previousDriveFileId.isNullOrBlank() && cmd.previousDriveFileId != uploaded.fileId) {
                    workspaceService.deleteDriveFile(token, cmd.previousDriveFileId)
                }
                finalResident = finalResident.copy(
                    fotoWarga = uploaded.viewUrl,
                    driveFileId = uploaded.fileId
                )
                repository.logExternalAction(
                    action = AuditActionType.DRIVE_UPLOAD,
                    residentCode = finalResident.code,
                    residentName = finalResident.namaWarga,
                    summary = "Mengunggah foto baru ke folder Foto_Peta_Warga dan membersihkan foto lama di Drive.",
                    notifTitle = "Foto Rumah Diunggah ke Drive",
                    notifMessage = "Foto ${finalResident.namaWarga} tersimpan di Foto_Peta_Warga."
                )
            }?.onFailure { err ->
                showBanner("Foto tersimpan di aplikasi; unggah Drive tertunda: ${err.localizedMessage}")
            }
        }

        val res = repository.upsertResident(finalResident, cmd.isEdit)
        res.onSuccess {
            val hasLinkedTarget = (config != null && config.spreadsheetId.isNotBlank()) ||
                webhook.isNotBlank()
            var sheetSyncMsg = ""
            if (hasLinkedTarget) {
                setPendingSheetPush(true)
                syncMutex.withLock {
                    val pushRes = pushAllResidentsToConnectedSheet(
                        spreadsheetId = config?.spreadsheetId.orEmpty(),
                        tabName = config?.sheetTabName ?: "Data_Warga"
                    )
                    pushRes.onSuccess {
                        setPendingSheetPush(false)
                        _uiModel.update { s -> s.copy(lastAutoSyncLabel = formatNowTime(), lastSyncError = null) }
                        sheetSyncMsg = " & langsung diperbarui di Google Sheets!"
                    }.onFailure { err ->
                        _uiModel.update { s -> s.copy(lastSyncError = err.localizedMessage) }
                        sheetSyncMsg = " (Sheet tertunda: ${err.localizedMessage})"
                    }
                }
            }
            _uiModel.update {
                it.copy(
                    isFormOpen = false,
                    editingResident = null,
                    selectedResident = finalResident,
                    statusBanner = (if (cmd.isEdit) "Data ${finalResident.namaWarga} diperbarui" else "Warga ${finalResident.namaWarga} ditambahkan") + sheetSyncMsg
                )
            }
        }.onFailure { err ->
            showBanner("Gagal menyimpan data: ${err.localizedMessage}")
        }
    }

    private suspend fun executeDeleteResident(cmd: PendingConfirmation.DeleteResident) {
        val config = sheetConfigState.value
        val webhook = _uiModel.value.appsScriptUrl.trim()
        val token = resolveFreshOAuthToken(forceRefresh = false)
        val driveId = cmd.resident.driveFileId.ifBlank {
            CsvCodec.extractDriveFileId(cmd.resident.fotoWarga).orEmpty()
        }
        if (driveId.isNotBlank()) {
            if (token.isNotBlank()) {
                workspaceService.deleteDriveFile(token, driveId)
            } else if (webhook.isNotBlank()) {
                workspaceService.deleteDriveFileViaAppsScript(webhook, driveId)
            }
        }
        val res = repository.deleteResident(cmd.resident)
        res.onSuccess {
            val hasLinkedTarget = (config != null && config.spreadsheetId.isNotBlank()) ||
                webhook.isNotBlank()
            var sheetSyncMsg = ""
            if (hasLinkedTarget) {
                setPendingSheetPush(true)
                syncMutex.withLock {
                    val pushRes = pushAllResidentsToConnectedSheet(
                        spreadsheetId = config?.spreadsheetId.orEmpty(),
                        tabName = config?.sheetTabName ?: "Data_Warga"
                    )
                    pushRes.onSuccess {
                        setPendingSheetPush(false)
                        _uiModel.update { s -> s.copy(lastAutoSyncLabel = formatNowTime(), lastSyncError = null) }
                        sheetSyncMsg = " & dihapus dari Google Sheets!"
                    }.onFailure { err ->
                        _uiModel.update { s -> s.copy(lastSyncError = err.localizedMessage) }
                        sheetSyncMsg = " (Sheet tertunda: ${err.localizedMessage})"
                    }
                }
            }
            _uiModel.update {
                it.copy(
                    selectedResident = null,
                    statusBanner = "Data ${cmd.resident.namaWarga} (${cmd.resident.code}) berhasil dihapus$sheetSyncMsg"
                )
            }
        }.onFailure { err ->
            showBanner("Gagal menghapus: ${err.localizedMessage}")
        }
    }

    private suspend fun executeImportCsv(cmd: PendingConfirmation.ImportCsv) {
        val res = repository.importResidentsBatch(cmd.residents, cmd.sourceName)
        res.onSuccess { count ->
            val config = sheetConfigState.value
            val hasLinkedTarget = (config != null && config.spreadsheetId.isNotBlank()) ||
                _uiModel.value.appsScriptUrl.isNotBlank()
            if (hasLinkedTarget) {
                setPendingSheetPush(true)
                syncMutex.withLock {
                    pushAllResidentsToConnectedSheet(
                        spreadsheetId = config?.spreadsheetId.orEmpty(),
                        tabName = config?.sheetTabName ?: "Data_Warga"
                    ).onSuccess {
                        setPendingSheetPush(false)
                        _uiModel.update { s -> s.copy(lastAutoSyncLabel = formatNowTime(), lastSyncError = null) }
                        showBanner("Berhasil mengimpor $count data warga & memperbarui Google Sheets!")
                        return
                    }.onFailure { err ->
                        _uiModel.update { s -> s.copy(lastSyncError = err.localizedMessage) }
                        showBanner("Berhasil mengimpor $count data ke aplikasi (Sheet tertunda: ${err.localizedMessage}).")
                        return
                    }
                }
            }
            showBanner("Berhasil mengimpor $count data warga dari ${cmd.sourceName}.")
        }.onFailure { err ->
            showBanner("Gagal impor CSV: ${err.localizedMessage}")
        }
    }

    private suspend fun executePullFromSheet(cmd: PendingConfirmation.PullFromSheet) {
        syncMutex.withLock {
            val fetchRes = fetchLiveSheetWithTokenRefresh(cmd.urlOrId, cmd.tabName)
            fetchRes.onSuccess { residents ->
                val syncRes = repository.reconcileWithSheetRows(
                    incomingResidents = residents,
                    sourceLabel = "Google Sheets (${cmd.tabName})",
                    mirrorDeletions = true
                )
                setPendingSheetPush(false)
                val currentCfg = sheetConfigState.value
                repository.saveSheetConfig(
                    SheetConfig(
                        spreadsheetId = cmd.urlOrId,
                        spreadsheetUrl = "https://docs.google.com/spreadsheets/d/${cmd.urlOrId}/edit",
                        sheetTabName = cmd.tabName,
                        driveFolderId = currentCfg?.driveFolderId.orEmpty(),
                        driveFolderName = currentCfg?.driveFolderName ?: "Foto_Peta_Warga",
                        publicShareEnabled = currentCfg?.publicShareEnabled ?: true
                    )
                )
                val report = syncRes.getOrNull()
                _uiModel.update {
                    it.copy(
                        lastAutoSyncLabel = formatNowTime(),
                        lastSyncError = null,
                        statusBanner = if (report != null && report.totalChanged > 0) {
                            "Disatukan (${residents.size} baris): +${report.created} baru, ~${report.updated} diubah, -${report.deleted} dihapus."
                        } else {
                            "Berhasil terhubung & selaras (${residents.size} data dari Google Sheets)."
                        }
                    )
                }
            }.onFailure { err ->
                _uiModel.update { it.copy(lastSyncError = err.localizedMessage) }
                showBanner(err.localizedMessage ?: "Gagal menarik data dari Google Sheets.")
            }
        }
    }

    private suspend fun executePushToSheet(cmd: PendingConfirmation.PushToSheet) {
        syncMutex.withLock {
            val pushRes = pushAllResidentsToConnectedSheet(cmd.spreadsheetId, cmd.tabName)
            pushRes.onSuccess { count ->
                setPendingSheetPush(false)
                if (cmd.spreadsheetId.isNotBlank()) {
                    val currentCfg = sheetConfigState.value
                    repository.saveSheetConfig(
                        SheetConfig(
                            spreadsheetId = cmd.spreadsheetId,
                            spreadsheetUrl = "https://docs.google.com/spreadsheets/d/${cmd.spreadsheetId}/edit",
                            sheetTabName = cmd.tabName,
                            driveFolderId = currentCfg?.driveFolderId.orEmpty(),
                            driveFolderName = currentCfg?.driveFolderName ?: "Foto_Peta_Warga",
                            publicShareEnabled = currentCfg?.publicShareEnabled ?: true
                        )
                    )
                }
                repository.logExternalAction(
                    action = AuditActionType.SYNC_SHEET,
                    residentCode = "SHEET",
                    residentName = cmd.tabName,
                    summary = "Mengirim $count baris Data_Warga ke Google Sheets (${cmd.spreadsheetId.ifBlank { "Webhook" }}).",
                    notifTitle = "Sinkronisasi Google Sheets",
                    notifMessage = "$count data warga diperbarui pada tab ${cmd.tabName}."
                )
                _uiModel.update { it.copy(lastAutoSyncLabel = formatNowTime(), lastSyncError = null) }
                showBanner("Berhasil mengirim $count data ke Google Sheets!")
            }.onFailure { err ->
                _uiModel.update { it.copy(lastSyncError = err.localizedMessage) }
                showBanner(err.localizedMessage ?: "Gagal mengirim ke Google Sheets.")
            }
        }
    }

    private suspend fun executeCreateWorkspace(cmd: PendingConfirmation.CreateWorkspace) {
        var token = resolveFreshOAuthToken(forceRefresh = false)
        if (token.isBlank()) {
            showBanner("Ketuk 'Hubungkan Akun Google (Sheets & Drive)' terlebih dahulu untuk membuat Spreadsheet baru.")
            return
        }
        var createRes = workspaceService.createSpreadsheetAndDriveFolder(token, cmd.sheetTitle, cmd.tabName)
        if (createRes.exceptionOrNull() is SheetAuthExpiredException) {
            token = resolveFreshOAuthToken(forceRefresh = true)
            if (token.isNotBlank()) {
                createRes = workspaceService.createSpreadsheetAndDriveFolder(token, cmd.sheetTitle, cmd.tabName)
            }
        }
        createRes.onSuccess { created ->
            repository.saveSheetConfig(
                SheetConfig(
                    spreadsheetId = created.spreadsheetId,
                    spreadsheetUrl = created.spreadsheetUrl,
                    sheetTabName = cmd.tabName,
                    driveFolderId = created.driveFolderId,
                    driveFolderName = "Foto_Peta_Warga",
                    publicShareEnabled = true
                )
            )
            val residents = repository.getAllResidentsOnce()
            if (residents.isNotEmpty()) {
                workspaceService.pushResidentsToSheet(token, created.spreadsheetId, cmd.tabName, residents)
            }
            setPendingSheetPush(false)
            repository.logExternalAction(
                action = AuditActionType.SYNC_SHEET,
                residentCode = "SETUP",
                residentName = cmd.sheetTitle,
                summary = "Membuat Spreadsheet '${cmd.sheetTitle}' & folder Drive 'Foto_Peta_Warga' (${residents.size} data disinkronkan).",
                notifTitle = "Workspace Sheets & Drive Siap",
                notifMessage = "Spreadsheet & folder Foto_Peta_Warga berhasil dibuat."
            )
            _uiModel.update { it.copy(lastAutoSyncLabel = formatNowTime(), lastSyncError = null) }
            showBanner("Spreadsheet & folder Foto_Peta_Warga berhasil dibuat dan disinkronkan!")
        }.onFailure { err ->
            showBanner(err.localizedMessage ?: "Gagal membuat Spreadsheet baru.")
        }
    }

    private suspend fun executeCreateSheetTab(cmd: PendingConfirmation.CreateSheetTab) {
        var token = resolveFreshOAuthToken(forceRefresh = false)
        if (token.isBlank()) {
            showBanner("Ketuk 'Hubungkan Akun Google (Sheets & Drive)' terlebih dahulu.")
            return
        }
        var res = workspaceService.createNewSheetTab(token, cmd.spreadsheetId, cmd.newTabName)
        if (res.exceptionOrNull() is SheetAuthExpiredException) {
            token = resolveFreshOAuthToken(forceRefresh = true)
            if (token.isNotBlank()) {
                res = workspaceService.createNewSheetTab(token, cmd.spreadsheetId, cmd.newTabName)
            }
        }
        res.onSuccess {
            val currentCfg = sheetConfigState.value
            repository.saveSheetConfig(
                SheetConfig(
                    spreadsheetId = cmd.spreadsheetId,
                    spreadsheetUrl = "https://docs.google.com/spreadsheets/d/${cmd.spreadsheetId}/edit",
                    sheetTabName = cmd.newTabName,
                    driveFolderId = currentCfg?.driveFolderId.orEmpty(),
                    driveFolderName = currentCfg?.driveFolderName ?: "Foto_Peta_Warga",
                    publicShareEnabled = currentCfg?.publicShareEnabled ?: true
                )
            )
            showBanner("Tab '${cmd.newTabName}' berhasil dibuat pada Spreadsheet.")
        }.onFailure { err ->
            showBanner(err.localizedMessage ?: "Gagal membuat tab baru.")
        }
    }

    fun linkExistingSpreadsheetLocally(urlOrId: String, tabName: String, driveFolderId: String) {
        val sheetId = workspaceService.extractSpreadsheetId(urlOrId)
        if (sheetId == null) {
            showBanner("URL atau ID Google Sheets tidak valid.")
            return
        }
        viewModelScope.launch {
            repository.saveSheetConfig(
                SheetConfig(
                    spreadsheetId = sheetId,
                    spreadsheetUrl = "https://docs.google.com/spreadsheets/d/$sheetId/edit",
                    sheetTabName = tabName.ifBlank { "Data_Warga" },
                    driveFolderId = driveFolderId.trim(),
                    driveFolderName = "Foto_Peta_Warga",
                    publicShareEnabled = true
                )
            )
            showBanner("Tautan Google Sheets disimpan. Sinkronisasi real-time aktif!")
        }
    }

    fun updateOAuthAccessToken(token: String) {
        _uiModel.update { it.copy(oauthAccessToken = token.trim(), lastSyncError = null) }
    }

    fun buildPublicShareLink(): String {
        val cfg = sheetConfigState.value
        val sheetParam = cfg?.spreadsheetId?.takeIf { it.isNotBlank() }
        return if (sheetParam != null) {
            "https://docs.google.com/spreadsheets/d/$sheetParam/edit?usp=sharing"
        } else {
            "https://petawarga.banjar.app/map?mode=publik&workspace=$currentUserId"
        }
    }

    fun exportCsvToUri(context: Context, uri: Uri) {
        val residents = (residentsState.value as? UiState.Success)?.data ?: emptyList()
        val includePhone = !_uiModel.value.isPublicMode
        val csvContent = CsvCodec.exportCsv(residents, includePhone = includePhone)
        viewModelScope.launch {
            try {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                    writer.write(csvContent)
                }
                showBanner("Unduhan CSV Data_Warga (${residents.size} baris) selesai.")
            } catch (e: Exception) {
                showBanner("Gagal menyimpan CSV: ${e.localizedMessage}")
            }
        }
    }

    fun markNotificationSeen(notifId: String) {
        viewModelScope.launch {
            repository.markNotificationSeen(notifId)
        }
    }

    fun markAllNotificationsSeen() {
        val list = (notificationsState.value as? UiState.Success)?.data ?: return
        val unreadIds = list.filter { !it.seen }.map { it.id }
        if (unreadIds.isEmpty()) return
        viewModelScope.launch {
            repository.markAllNotificationsSeen(unreadIds)
        }
    }

    fun dismissLiveNotificationBanner() {
        _uiModel.update { it.copy(liveNotificationBanner = null) }
    }

    fun dismissStatusBanner() {
        _uiModel.update { it.copy(statusBanner = null) }
    }

    fun showBanner(message: String) {
        _uiModel.update { it.copy(statusBanner = message) }
    }

    fun compressSurveyPhoto(context: Context, uri: Uri) =
        ImageCompressionHelper.compressFromUri(context, uri)

    fun currentActorEmail(): String = currentUserEmail

    private fun formatNowTime(): String {
        return SimpleDateFormat("HH:mm:ss", Locale("id", "ID")).format(Date())
    }

    private companion object {
        const val TAG = "PetaWargaVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val AUTO_SYNC_INTERVAL_MILLIS = 8_000L
        const val KEY_APPS_SCRIPT_URL = "apps_script_url"
        const val KEY_PENDING_PUSH = "pending_sheet_push"
    }
}
