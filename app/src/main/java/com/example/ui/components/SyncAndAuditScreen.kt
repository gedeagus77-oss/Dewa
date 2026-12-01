package com.example.ui.components

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.model.AuditLog
import com.example.data.model.ChangeNotification
import com.example.data.model.SheetConfig
import com.example.data.remote.GoogleWorkspaceService
import com.example.ui.auth.GoogleWorkspaceAuthHelper
import com.example.ui.viewmodel.UiState
import com.google.firebase.Timestamp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun SyncAndAuditScreen(
    userEmail: String,
    isPublicMode: Boolean,
    sheetConfig: SheetConfig?,
    oauthToken: String,
    appsScriptUrl: String,
    hasPendingSheetPush: Boolean,
    lastSyncError: String?,
    autoSyncEnabled: Boolean,
    isAutoSyncing: Boolean,
    lastAutoSyncLabel: String?,
    notificationsState: UiState<List<ChangeNotification>>,
    auditLogsState: UiState<List<AuditLog>>,
    publicShareLink: String,
    onTogglePublicMode: () -> Unit,
    onToggleAutoSync: () -> Unit,
    onSyncNow: () -> Unit,
    onWorkspaceTokenAuthorized: (String) -> Unit,
    onUpdateOAuthToken: (String) -> Unit,
    onSaveAppsScriptUrl: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onSaveSheetLink: (urlOrId: String, tabName: String, driveFolderId: String) -> Unit,
    onRequestCreateWorkspace: (title: String, tabName: String) -> Unit,
    onRequestCreateTab: (urlOrId: String, newTabName: String) -> Unit,
    onRequestPullSheet: (urlOrId: String, tabName: String) -> Unit,
    onRequestPushSheet: (urlOrId: String, tabName: String) -> Unit,
    onMarkNotificationSeen: (String) -> Unit,
    onMarkAllNotificationsSeen: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sheetUrlInput by remember(sheetConfig?.spreadsheetUrl, sheetConfig?.spreadsheetId) {
        mutableStateOf(sheetConfig?.spreadsheetUrl?.ifBlank { sheetConfig.spreadsheetId } ?: "")
    }
    var tabNameInput by remember(sheetConfig?.sheetTabName) {
        mutableStateOf(sheetConfig?.sheetTabName ?: "Data_Warga")
    }
    var driveFolderIdInput by remember(sheetConfig?.driveFolderId) {
        mutableStateOf(sheetConfig?.driveFolderId ?: "")
    }
    var appsScriptInput by remember(appsScriptUrl) {
        mutableStateOf(appsScriptUrl)
    }
    var newTabNameInput by remember { mutableStateOf("") }
    var showAdvancedOAuth by remember { mutableStateOf(false) }
    var authBusy by remember { mutableStateOf(false) }

    val authResolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        authBusy = false
        if (result.resultCode == Activity.RESULT_OK) {
            GoogleWorkspaceAuthHelper.extractTokenFromIntent(context, result.data)
                .onSuccess { token -> onWorkspaceTokenAuthorized(token) }
                .onFailure { err -> onShowMessage("Gagal mengambil izin Google: ${err.localizedMessage}") }
        } else {
            onShowMessage("Otorisasi OAuth Google Cloud dibatalkan.")
        }
    }

    LaunchedEffect(sheetConfig) {
        if (sheetConfig != null) {
            if (sheetConfig.spreadsheetUrl.isNotBlank()) sheetUrlInput = sheetConfig.spreadsheetUrl
            if (sheetConfig.sheetTabName.isNotBlank()) tabNameInput = sheetConfig.sheetTabName
            if (sheetConfig.driveFolderId.isNotBlank()) driveFolderIdInput = sheetConfig.driveFolderId
        }
    }

    val notifications = (notificationsState as? UiState.Success)?.data ?: emptyList()
    val unreadCount = notifications.count { !it.seen }
    val auditLogs = (auditLogsState as? UiState.Success)?.data ?: emptyList()

    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 1. Mode Editor & Mode Publik Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isPublicMode) Icons.Filled.Public else Icons.Filled.Shield,
                            contentDescription = null,
                            tint = if (isPublicMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isPublicMode) "Mode Publik (Read-Only)" else "Mode Editor (Admin Google)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Akun: $userEmail",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isPublicMode,
                            onCheckedChange = { onTogglePublicMode() },
                            modifier = Modifier.testTag("public_mode_switch")
                        )
                    }

                    Text(
                        text = if (isPublicMode) {
                            "Privasi terjaga: kolom No. HP/KK disembunyikan dan seluruh aksi ubah/hapus dinonaktifkan."
                        } else {
                            "Anda dapat menambah/mengubah warga, unggah foto ke Drive, serta menyinkronkan Google Sheets 2 arah."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                NavigationUtils.copyToClipboard(
                                    context,
                                    "Link Peta Publik",
                                    publicShareLink
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("copy_public_link_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Salin Link Peta", maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = onSignOut,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(46.dp)
                                .testTag("sign_out_button")
                        ) {
                            Text("Keluar")
                        }
                    }
                }
            }
        }

        // 2. Google Sheets & Drive Integration Card
        if (!isPublicMode) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Integrasi Google Sheets & Drive",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Database 8 kolom (A–H) & folder Foto_Peta_Warga",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (sheetConfig != null && sheetConfig.spreadsheetUrl.isNotBlank()) {
                                TextButton(
                                    onClick = { NavigationUtils.openExternalUrl(context, sheetConfig.spreadsheetUrl) }
                                ) {
                                    Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Buka")
                                }
                            }
                        }

                        // Primary Unblocked Connection Card: Google Apps Script Web App
                        val hasWriteAuth = appsScriptUrl.isNotBlank() || oauthToken.isNotBlank()
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                    RoundedCornerShape(14.dp)
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isAutoSyncing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            Icons.Filled.Sync,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Satu Data Real-Time 2 Arah",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        val subtitle = when {
                                            isAutoSyncing -> "Sedang menyatukan data..."
                                            hasPendingSheetPush -> "Ada perubahan lokal siap dikirim ke Sheet"
                                            (sheetConfig?.spreadsheetId?.isNotBlank() == true || appsScriptUrl.isNotBlank()) && autoSyncEnabled ->
                                                "Aktif (tiap 8 dtk)" + (lastAutoSyncLabel?.let { " • Terakhir $it" } ?: "")
                                            sheetConfig?.spreadsheetId?.isNotBlank() == true ->
                                                "Dijeda • Tautan Google Sheets tersimpan"
                                            else ->
                                                "Sumber aktif: Lampiran Database_Peta_Warga" + (lastAutoSyncLabel?.let { " • $it" } ?: "")
                                        }
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = autoSyncEnabled,
                                        onCheckedChange = { onToggleAutoSync() },
                                        modifier = Modifier.testTag("auto_sync_switch")
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (hasWriteAuth) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (hasWriteAuth) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                                            contentDescription = null,
                                            tint = if (hasWriteAuth) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = when {
                                                appsScriptUrl.isNotBlank() -> "Terhubung 2 Arah via Web App Apps Script (Bebas Blokir Google)"
                                                oauthToken.isNotBlank() -> "Izin Tulis Google Sheets & Drive Aktif (OAuth)"
                                                else -> "Pasang URL Web App Apps Script di bawah agar aplikasi bebas blokir verifikasi Google"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (hasWriteAuth) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }

                                if (!lastSyncError.isNullOrBlank()) {
                                    Text(
                                        text = "Info terakhir: $lastSyncError",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }

                                Text(
                                    text = "Cara Koneksi Tanpa Diblokir Google (1x saja):\n" +
                                        "1. Buka Google Sheets Anda -> Ekstensi -> Apps Script.\n" +
                                        "2. Ketuk 'Salin Kode Skrip', tempel ke editor, lalu Simpan.\n" +
                                        "3. Klik Terapkan -> Deployment Baru -> Aplikasi Web -> Yang memiliki akses: Siapa saja -> salin URL (/exec).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                OutlinedTextField(
                                    value = appsScriptInput,
                                    onValueChange = { appsScriptInput = it },
                                    label = { Text("URL Web App Apps Script (.../exec)") },
                                    placeholder = { Text("https://script.google.com/macros/s/.../exec") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("apps_script_url_input")
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            NavigationUtils.copyToClipboard(
                                                context,
                                                "Kode Apps Script Peta Warga",
                                                GoogleWorkspaceService.APPS_SCRIPT_TEMPLATE
                                            )
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .testTag("copy_apps_script_button")
                                    ) {
                                        Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Salin Kode Skrip", maxLines = 1)
                                    }

                                    Button(
                                        onClick = { onSaveAppsScriptUrl(appsScriptInput) },
                                        enabled = !isAutoSyncing,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .testTag("connect_apps_script_button")
                                    ) {
                                        Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Hubungkan & Satukan", maxLines = 1)
                                    }
                                }

                                OutlinedButton(
                                    onClick = onSyncNow,
                                    enabled = !isAutoSyncing,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(42.dp)
                                        .testTag("sync_now_button")
                                ) {
                                    Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Satukan Sekarang", maxLines = 1)
                                }
                            }
                        }

                        OutlinedTextField(
                            value = sheetUrlInput,
                            onValueChange = { sheetUrlInput = it },
                            label = { Text("Link atau ID Google Sheets") },
                            placeholder = { Text("https://docs.google.com/spreadsheets/d/...") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sheet_url_input")
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = tabNameInput,
                                onValueChange = { tabNameInput = it },
                                label = { Text("Nama Tab") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = driveFolderIdInput,
                                onValueChange = { driveFolderIdInput = it },
                                label = { Text("ID Folder Foto_Peta_Warga") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onSaveSheetLink(sheetUrlInput, tabNameInput, driveFolderIdInput)
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                            ) {
                                Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Tautkan Link", maxLines = 1)
                            }

                            OutlinedButton(
                                onClick = {
                                    onRequestPullSheet(sheetUrlInput, tabNameInput)
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("pull_sheet_button")
                            ) {
                                Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Tarik Data", maxLines = 1)
                            }
                        }

                        Button(
                            onClick = {
                                onRequestPushSheet(sheetUrlInput, tabNameInput)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("push_sheet_button")
                        ) {
                            Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Kirim Semua Data ke Sheet", maxLines = 1)
                        }

                        // Collapsible Google Cloud OAuth section (for verified GCP projects)
                        TextButton(
                            onClick = { showAdvancedOAuth = !showAdvancedOAuth },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = if (showAdvancedOAuth) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Opsi Lanjutan: OAuth Google Cloud (Proyek Terverifikasi)")
                        }

                        AnimatedVisibility(visible = showAdvancedOAuth) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Gunakan bagian ini hanya jika akun Anda terdaftar sebagai Test User di Google Cloud Console atau proyek OAuth sudah terverifikasi Google (jika belum, gunakan Web App Apps Script di atas).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            authBusy = true
                                            scope.launch {
                                                when (val res = GoogleWorkspaceAuthHelper.authorizeWorkspace(context)) {
                                                    is GoogleWorkspaceAuthHelper.AuthCheckResult.Authorized -> {
                                                        authBusy = false
                                                        onWorkspaceTokenAuthorized(res.accessToken)
                                                    }
                                                    is GoogleWorkspaceAuthHelper.AuthCheckResult.NeedsConsent -> {
                                                        authResolutionLauncher.launch(
                                                            IntentSenderRequest.Builder(res.pendingIntent.intentSender).build()
                                                        )
                                                    }
                                                    is GoogleWorkspaceAuthHelper.AuthCheckResult.Failed -> {
                                                        authBusy = false
                                                        onShowMessage(res.message)
                                                    }
                                                }
                                            }
                                        },
                                        enabled = !authBusy,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .testTag("authorize_google_workspace_button")
                                    ) {
                                        if (authBusy) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                        }
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Otorisasi OAuth", maxLines = 1)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            onRequestCreateWorkspace("Database Peta Warga", tabNameInput.ifBlank { "Data_Warga" })
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .testTag("create_spreadsheet_button")
                                    ) {
                                        Icon(Icons.Filled.AddBox, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Buat Sheet Baru", maxLines = 1)
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = newTabNameInput,
                                        onValueChange = { newTabNameInput = it },
                                        label = { Text("Nama Tab Baru") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            onRequestCreateTab(sheetUrlInput, newTabNameInput)
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.height(52.dp)
                                    ) {
                                        Icon(Icons.Filled.Tab, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Buat Tab")
                                    }
                                }

                                OutlinedTextField(
                                    value = oauthToken,
                                    onValueChange = onUpdateOAuthToken,
                                    label = { Text("Token OAuth Manual (Opsional)") },
                                    placeholder = { Text("ya29....") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Icon(
                            Icons.Filled.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Pengaturan sinkronisasi Google Sheets & Drive dikunci saat Mode Publik aktif.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }

        // 3. Real-Time Notifications Section
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Filled.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Notifikasi Real-Time ($unreadCount baru)",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                if (unreadCount > 0) {
                    TextButton(onClick = onMarkAllNotificationsSeen) {
                        Icon(Icons.Filled.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Tandai Dibaca")
                    }
                }
            }
        }

        if (notifications.isEmpty()) {
            item {
                Text(
                    text = "Belum ada notifikasi perubahan admin.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(notifications.take(12), key = { "notif_${it.id}" }) { notif ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (!notif.seen) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                            RoundedCornerShape(14.dp)
                        )
                        .clickable {
                            if (!notif.seen) onMarkNotificationSeen(notif.id)
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 5.dp)
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    if (!notif.seen) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline
                                )
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = notif.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (!notif.seen) FontWeight.Bold else FontWeight.Medium
                                )
                                Text(
                                    text = formatTimestamp(notif.createdAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = notif.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Oleh: ${notif.actorEmail}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 4. Immutable Security Audit Log Section
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Log Histori Audit Keamanan",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Catatan perubahan permanen (append-only) untuk audit admin",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (auditLogs.isEmpty()) {
            item {
                Text(
                    text = "Belum ada catatan audit.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(auditLogs, key = { "audit_${it.id}" }) { log ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                            RoundedCornerShape(12.dp)
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "${log.actionEnum.label} • ${log.residentCode}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = formatTimestamp(log.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = log.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        Text(
                            text = "Admin: ${log.actorEmail}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private fun formatTimestamp(timestamp: Timestamp?): String {
    val date = (timestamp ?: Timestamp.now()).toDate()
    val formatter = SimpleDateFormat("dd MMM HH:mm", Locale("id", "ID"))
    return formatter.format(date)
}
