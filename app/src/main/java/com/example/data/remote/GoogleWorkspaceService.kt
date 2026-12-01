package com.example.data.remote

import android.net.Uri
import android.util.Base64
import com.example.data.model.Resident
import com.example.data.util.CsvCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class CreatedWorkspaceResult(
    val spreadsheetId: String,
    val spreadsheetUrl: String,
    val driveFolderId: String
)

data class DriveUploadResult(
    val fileId: String,
    val viewUrl: String
)

data class AppsScriptFetchResult(
    val spreadsheetId: String,
    val spreadsheetUrl: String,
    val tabName: String,
    val residents: List<Resident>
)

class SheetAuthExpiredException(message: String) : IllegalStateException(message)

class GoogleWorkspaceService {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun extractSpreadsheetId(urlOrId: String): String? {
        val trimmed = urlOrId.trim()
        if (trimmed.isEmpty()) return null
        val regex = Regex("/spreadsheets/d/([a-zA-Z0-9_\\-]+)")
        regex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        return if (trimmed.matches(Regex("^[a-zA-Z0-9_\\-]{15,}$"))) trimmed else null
    }

    fun validateAppsScriptUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return null
        return when {
            !trimmed.startsWith("https://script.google.com/") -> {
                "URL harus berasal dari Google Apps Script (https://script.google.com/macros/s/.../exec)."
            }
            trimmed.endsWith("/edit") -> {
                "Ini URL editor skrip (/edit). Terapkan sebagai 'Aplikasi Web' terlebih dahulu lalu salin URL yang berakhiran /exec."
            }
            !trimmed.contains("/exec") && !trimmed.contains("/dev") -> {
                "Pastikan URL Web App Apps Script berakhiran /exec."
            }
            else -> null
        }
    }

    private fun rawSheetRange(tabName: String, cells: String): String {
        val safeTab = tabName.ifBlank { "Data_Warga" }.replace("'", "''")
        return "'$safeTab'!$cells"
    }

    suspend fun fetchSheetResidents(
        spreadsheetId: String,
        tabName: String = "Data_Warga",
        accessToken: String = "",
        webhookUrl: String = ""
    ): Result<List<Resident>> {
        if (webhookUrl.isNotBlank()) {
            val webhookRes = fetchSheetViaAppsScript(webhookUrl, tabName)
            if (webhookRes.isSuccess) {
                return Result.success(webhookRes.getOrThrow().residents)
            }
        }
        if (accessToken.isNotBlank() && spreadsheetId.isNotBlank()) {
            val apiRes = fetchSheetViaApi(accessToken, spreadsheetId, tabName)
            if (apiRes.isSuccess) return apiRes
            val err = apiRes.exceptionOrNull()
            if (err is SheetAuthExpiredException) {
                return apiRes
            }
        }
        if (spreadsheetId.isBlank()) {
            return Result.failure(IllegalStateException("Link Google Sheets atau URL Apps Script belum diatur."))
        }
        return fetchPublicSheetCsv(spreadsheetId, tabName)
    }

    suspend fun fetchSheetViaApi(
        accessToken: String,
        spreadsheetId: String,
        tabName: String = "Data_Warga"
    ): Result<List<Resident>> = withContext(Dispatchers.IO) {
        try {
            val range = rawSheetRange(tabName, "A:H")
            val url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${Uri.encode(range)}?valueRenderOption=UNFORMATTED_VALUE"
            val req = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
                .addHeader("Cache-Control", "no-cache")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) {
                    return@withContext Result.failure(
                        SheetAuthExpiredException("Token OAuth Google kedaluwarsa.")
                    )
                }
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Gagal membaca Google Sheets (${resp.code}): $raw")
                    )
                }
                val json = JSONObject(raw)
                val valuesArr = json.optJSONArray("values") ?: JSONArray()
                val rows = jsonToRows(valuesArr)
                val parsed = CsvCodec.parseTableRows(rows)
                if (parsed.isEmpty()) {
                    return@withContext Result.failure(
                        IllegalStateException("Tab '$tabName' tidak berisi baris warga yang valid.")
                    )
                }
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchPublicSheetCsv(
        spreadsheetId: String,
        tabName: String = "Data_Warga"
    ): Result<List<Resident>> = withContext(Dispatchers.IO) {
        try {
            val encodedTab = Uri.encode(tabName.ifBlank { "Data_Warga" })
            val ts = System.currentTimeMillis()
            val url = "https://docs.google.com/spreadsheets/d/$spreadsheetId/gviz/tq?tqx=out:csv&sheet=$encodedTab&_ts=$ts"
            val request = Request.Builder()
                .url(url)
                .addHeader("Cache-Control", "no-cache, no-store, must-revalidate")
                .addHeader("Pragma", "no-cache")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Gagal menarik data Google Sheets (HTTP ${response.code}). Pastikan link disetel 'Siapa saja yang memiliki link dapat melihat'.")
                    )
                }
                val body = response.body?.string().orEmpty()
                if (body.trimStart().startsWith("<!DOCTYPE html", ignoreCase = true)) {
                    return@withContext Result.failure(
                        IllegalStateException("Spreadsheet belum disetel publik ('Anyone with the link can view') atau tab '$tabName' tidak ditemukan.")
                    )
                }
                val parsed = CsvCodec.parseCsv(body)
                if (parsed.isEmpty()) {
                    return@withContext Result.failure(
                        IllegalStateException("Tidak ada baris warga valid pada tab '$tabName'.")
                    )
                }
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchSheetViaAppsScript(
        webhookUrl: String,
        tabName: String
    ): Result<AppsScriptFetchResult> = withContext(Dispatchers.IO) {
        try {
            val cleanUrl = webhookUrl.trim()
            val validationError = validateAppsScriptUrl(cleanUrl)
            if (validationError != null) {
                return@withContext Result.failure(IllegalStateException(validationError))
            }
            val sep = if (cleanUrl.contains("?")) "&" else "?"
            val url = "$cleanUrl${sep}tab=${Uri.encode(tabName.ifBlank { "Data_Warga" })}&_ts=${System.currentTimeMillis()}"
            val req = Request.Builder()
                .url(url)
                .addHeader("Cache-Control", "no-cache")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Apps Script gagal merespons (HTTP ${resp.code}).")
                    )
                }
                if (raw.trimStart().startsWith("<!DOCTYPE html", ignoreCase = true)) {
                    return@withContext Result.failure(
                        IllegalStateException("Apps Script meminta login. Pada menu Terapkan -> Kelola deployment, ubah 'Yang memiliki akses' menjadi 'Siapa saja'.")
                    )
                }
                val trimmed = raw.trim()
                if (trimmed.startsWith("{")) {
                    val json = JSONObject(trimmed)
                    if (json.has("ok") && !json.optBoolean("ok", true)) {
                        return@withContext Result.failure(
                            IllegalStateException(json.optString("error", "Apps Script mengembalikan error."))
                        )
                    }
                    val rowsArr = json.optJSONArray("rows") ?: JSONArray()
                    val parsed = CsvCodec.parseTableRows(jsonToRows(rowsArr))
                    Result.success(
                        AppsScriptFetchResult(
                            spreadsheetId = json.optString("spreadsheetId", ""),
                            spreadsheetUrl = json.optString("spreadsheetUrl", ""),
                            tabName = json.optString("tabName", tabName.ifBlank { "Data_Warga" }),
                            residents = parsed
                        )
                    )
                } else {
                    val parsed = CsvCodec.parseCsv(raw)
                    Result.success(
                        AppsScriptFetchResult(
                            spreadsheetId = "",
                            spreadsheetUrl = "",
                            tabName = tabName.ifBlank { "Data_Warga" },
                            residents = parsed
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createSpreadsheetAndDriveFolder(
        accessToken: String,
        title: String = "Database Peta Warga",
        tabName: String = "Data_Warga"
    ): Result<CreatedWorkspaceResult> = withContext(Dispatchers.IO) {
        try {
            require(accessToken.isNotBlank()) { "Izin OAuth belum aktif." }

            val sheetBody = JSONObject().apply {
                put("properties", JSONObject().put("title", title))
                put(
                    "sheets",
                    JSONArray().put(
                        JSONObject().put(
                            "properties",
                            JSONObject().put("title", tabName)
                        )
                    )
                )
            }
            val createSheetReq = Request.Builder()
                .url("https://sheets.googleapis.com/v4/spreadsheets")
                .addHeader("Authorization", "Bearer $accessToken")
                .post(sheetBody.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val spreadsheetId: String
            val spreadsheetUrl: String
            client.newCall(createSheetReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) {
                    return@withContext Result.failure(SheetAuthExpiredException("Token OAuth Google kedaluwarsa."))
                }
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Gagal membuat Spreadsheet (${resp.code}): $raw")
                    )
                }
                val json = JSONObject(raw)
                spreadsheetId = json.getString("spreadsheetId")
                spreadsheetUrl = json.optString(
                    "spreadsheetUrl",
                    "https://docs.google.com/spreadsheets/d/$spreadsheetId/edit"
                )
            }

            val headerRange = rawSheetRange(tabName, "A1:H1")
            val headerPayload = JSONObject().apply {
                put("range", headerRange)
                put("majorDimension", "ROWS")
                put(
                    "values",
                    JSONArray().put(
                        JSONArray(
                            listOf(
                                "id", "nama_warga", "alamat", "latitude",
                                "longitude", "status", "no_hp", "foto_warga"
                            )
                        )
                    )
                )
            }
            val headerReq = Request.Builder()
                .url("https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${Uri.encode(headerRange)}?valueInputOption=RAW")
                .addHeader("Authorization", "Bearer $accessToken")
                .put(headerPayload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(headerReq).execute().close()

            val folderMeta = JSONObject().apply {
                put("name", "Foto_Peta_Warga")
                put("mimeType", "application/vnd.google-apps.folder")
            }
            val folderReq = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files")
                .addHeader("Authorization", "Bearer $accessToken")
                .post(folderMeta.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val driveFolderId: String
            client.newCall(folderReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Spreadsheet dibuat, tetapi gagal membuat folder Foto_Peta_Warga (${resp.code}): $raw")
                    )
                }
                driveFolderId = JSONObject(raw).getString("id")
            }

            Result.success(
                CreatedWorkspaceResult(
                    spreadsheetId = spreadsheetId,
                    spreadsheetUrl = spreadsheetUrl,
                    driveFolderId = driveFolderId
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createNewSheetTab(
        accessToken: String,
        spreadsheetId: String,
        tabName: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            require(accessToken.isNotBlank()) { "Izin OAuth belum aktif." }
            val body = JSONObject().apply {
                put(
                    "requests",
                    JSONArray().put(
                        JSONObject().put(
                            "addSheet",
                            JSONObject().put(
                                "properties",
                                JSONObject().put("title", tabName)
                            )
                        )
                    )
                )
            }
            val req = Request.Builder()
                .url("https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId:batchUpdate")
                .addHeader("Authorization", "Bearer $accessToken")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) {
                    return@withContext Result.failure(SheetAuthExpiredException("Token OAuth Google kedaluwarsa."))
                }
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Gagal membuat tab '$tabName' (${resp.code}): $raw")
                    )
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pushResidentsToSheet(
        accessToken: String,
        spreadsheetId: String,
        tabName: String,
        residents: List<Resident>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            require(accessToken.isNotBlank()) { "Izin OAuth belum aktif." }
            val effectiveTab = tabName.ifBlank { "Data_Warga" }

            val clearRange = rawSheetRange(effectiveTab, "A:H")
            val clearReq = Request.Builder()
                .url("https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${Uri.encode(clearRange)}:clear")
                .addHeader("Authorization", "Bearer $accessToken")
                .post("{}".toRequestBody("application/json".toMediaType()))
                .build()

            var needsTabCreation = false
            client.newCall(clearReq).execute().use { clearResp ->
                val errBody = clearResp.body?.string().orEmpty()
                when (clearResp.code) {
                    in 200..299 -> Unit
                    401 -> return@withContext Result.failure(
                        SheetAuthExpiredException("Token OAuth Google kedaluwarsa.")
                    )
                    403 -> return@withContext Result.failure(
                        IllegalStateException("Akses ditolak (403). Pastikan akun Google Anda memiliki izin Editor pada Spreadsheet ini.")
                    )
                    400 -> needsTabCreation = true
                    else -> return@withContext Result.failure(
                        IllegalStateException("Gagal membersihkan tab '$effectiveTab' (${clearResp.code}): $errBody")
                    )
                }
            }

            if (needsTabCreation) {
                val createTabRes = createNewSheetTab(accessToken, spreadsheetId, effectiveTab)
                if (createTabRes.isFailure) {
                    val msg = createTabRes.exceptionOrNull()?.message.orEmpty()
                    if (!msg.contains("already exists", ignoreCase = true)) {
                        return@withContext Result.failure(
                            IllegalStateException("Tab '$effectiveTab' tidak ditemukan dan gagal dibuat: $msg")
                        )
                    }
                }
            }

            val valuesArray = residentsToJsonRows(residents)
            val writeRange = rawSheetRange(effectiveTab, "A1:H${residents.size + 1}")
            val updateBody = JSONObject().apply {
                put("range", writeRange)
                put("majorDimension", "ROWS")
                put("values", valuesArray)
            }
            val updateReq = Request.Builder()
                .url("https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${Uri.encode(writeRange)}?valueInputOption=RAW")
                .addHeader("Authorization", "Bearer $accessToken")
                .put(updateBody.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(updateReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) {
                    return@withContext Result.failure(
                        SheetAuthExpiredException("Token OAuth Google kedaluwarsa.")
                    )
                }
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Gagal mengirim data ke Google Sheets (${resp.code}): $raw")
                    )
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pushResidentsViaAppsScript(
        webhookUrl: String,
        tabName: String,
        residents: List<Resident>
    ): Result<AppsScriptFetchResult?> = withContext(Dispatchers.IO) {
        try {
            val cleanUrl = webhookUrl.trim()
            val validationError = validateAppsScriptUrl(cleanUrl)
            if (validationError != null) {
                return@withContext Result.failure(IllegalStateException(validationError))
            }

            val payload = JSONObject().apply {
                put("action", "syncAll")
                put("tabName", tabName.ifBlank { "Data_Warga" })
                put("rows", residentsToJsonRows(residents))
            }

            val req = Request.Builder()
                .url(cleanUrl)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Apps Script gagal menulis (HTTP ${resp.code}).")
                    )
                }
                if (raw.trimStart().startsWith("<!DOCTYPE html", ignoreCase = true)) {
                    return@withContext Result.failure(
                        IllegalStateException("Apps Script meminta login. Setel 'Yang memiliki akses' ke 'Siapa saja' saat deployment Web App.")
                    )
                }
                if (raw.trimStart().startsWith("{")) {
                    val json = JSONObject(raw)
                    if (json.has("ok") && !json.optBoolean("ok", true)) {
                        return@withContext Result.failure(
                            IllegalStateException(json.optString("error", "Apps Script menolak pembaruan."))
                        )
                    }
                    return@withContext Result.success(
                        AppsScriptFetchResult(
                            spreadsheetId = json.optString("spreadsheetId", ""),
                            spreadsheetUrl = json.optString("spreadsheetUrl", ""),
                            tabName = json.optString("tabName", tabName.ifBlank { "Data_Warga" }),
                            residents = emptyList()
                        )
                    )
                }
            }
            Result.success(null)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadPhotoViaAppsScript(
        webhookUrl: String,
        fileName: String,
        jpegBytes: ByteArray,
        previousFileId: String? = null
    ): Result<DriveUploadResult> = withContext(Dispatchers.IO) {
        try {
            val cleanUrl = webhookUrl.trim()
            val validationError = validateAppsScriptUrl(cleanUrl)
            if (validationError != null) {
                return@withContext Result.failure(IllegalStateException(validationError))
            }
            val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            val payload = JSONObject().apply {
                put("action", "uploadPhoto")
                put("fileName", fileName)
                put("base64", b64)
                put("previousFileId", previousFileId.orEmpty())
            }
            val req = Request.Builder()
                .url(cleanUrl)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || raw.trimStart().startsWith("<!DOCTYPE html", ignoreCase = true)) {
                    return@withContext Result.failure(
                        IllegalStateException("Gagal unggah foto via Apps Script (${resp.code}).")
                    )
                }
                val json = JSONObject(raw)
                if (!json.optBoolean("ok", false)) {
                    return@withContext Result.failure(
                        IllegalStateException(json.optString("error", "Apps Script gagal menyimpan foto ke Drive."))
                    )
                }
                val fileId = json.getString("fileId")
                val viewUrl = json.optString(
                    "viewUrl",
                    "https://drive.google.com/file/d/$fileId/view?usp=drivesdk"
                )
                Result.success(DriveUploadResult(fileId = fileId, viewUrl = viewUrl))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteDriveFileViaAppsScript(
        webhookUrl: String,
        fileId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (webhookUrl.isBlank() || fileId.isBlank()) return@withContext Result.success(Unit)
            val payload = JSONObject().apply {
                put("action", "deletePhoto")
                put("fileId", fileId)
            }
            val req = Request.Builder()
                .url(webhookUrl.trim())
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().close()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadPhotoToDrive(
        accessToken: String,
        folderId: String,
        fileName: String,
        jpegBytes: ByteArray
    ): Result<DriveUploadResult> = withContext(Dispatchers.IO) {
        try {
            require(accessToken.isNotBlank()) { "Izin Google Drive belum dihubungkan." }
            val boundary = "petawarga_boundary_${System.currentTimeMillis()}"
            val metadataJson = JSONObject().apply {
                put("name", fileName)
                if (folderId.isNotBlank()) {
                    put("parents", JSONArray().put(folderId))
                }
            }.toString()

            val prefix = "--$boundary\r\n" +
                "Content-Type: application/json; charset=UTF-8\r\n\r\n" +
                "$metadataJson\r\n" +
                "--$boundary\r\n" +
                "Content-Type: image/jpeg\r\n\r\n"
            val suffix = "\r\n--$boundary--"

            val bodyBytes = prefix.toByteArray(Charsets.UTF_8) +
                jpegBytes +
                suffix.toByteArray(Charsets.UTF_8)

            val uploadReq = Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,webViewLink")
                .addHeader("Authorization", "Bearer $accessToken")
                .post(bodyBytes.toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
                .build()

            val fileId: String
            client.newCall(uploadReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) {
                    return@withContext Result.failure(SheetAuthExpiredException("Token OAuth Google kedaluwarsa."))
                }
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Gagal unggah foto ke Drive (${resp.code}): $raw")
                    )
                }
                fileId = JSONObject(raw).getString("id")
            }

            val permBody = JSONObject().apply {
                put("role", "reader")
                put("type", "anyone")
            }
            val permReq = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$fileId/permissions")
                .addHeader("Authorization", "Bearer $accessToken")
                .post(permBody.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(permReq).execute().close()

            Result.success(
                DriveUploadResult(
                    fileId = fileId,
                    viewUrl = "https://drive.google.com/file/d/$fileId/view?usp=drivesdk"
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteDriveFile(
        accessToken: String,
        fileId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (accessToken.isBlank() || fileId.isBlank()) return@withContext Result.success(Unit)
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$fileId")
                .addHeader("Authorization", "Bearer $accessToken")
                .delete()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 401) {
                    return@withContext Result.failure(SheetAuthExpiredException("Token OAuth Google kedaluwarsa."))
                }
                if (!resp.isSuccessful && resp.code != 404) {
                    return@withContext Result.failure(
                        IllegalStateException("Gagal menghapus foto lama di Drive (${resp.code})")
                    )
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun jsonToRows(valuesArr: JSONArray): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        for (i in 0 until valuesArr.length()) {
            val rowArr = valuesArr.optJSONArray(i) ?: continue
            val cells = mutableListOf<String>()
            for (j in 0 until rowArr.length()) {
                val v = rowArr.opt(j)
                cells.add(if (v == null || v == JSONObject.NULL) "" else v.toString())
            }
            rows.add(cells)
        }
        return rows
    }

    private fun residentsToJsonRows(residents: List<Resident>): JSONArray {
        return JSONArray().apply {
            put(
                JSONArray(
                    listOf(
                        "id", "nama_warga", "alamat", "latitude",
                        "longitude", "status", "no_hp", "foto_warga"
                    )
                )
            )
            residents.sortedBy { it.code }.forEach { r ->
                put(
                    JSONArray().apply {
                        put(r.code)
                        put(r.namaWarga)
                        put(r.alamat)
                        put(r.latitude)
                        put(r.longitude)
                        put(r.statusEnum.label)
                        put(r.noHp)
                        put(r.fotoWarga)
                    }
                )
            }
        }
    }

    companion object {
        val APPS_SCRIPT_TEMPLATE = """
            function doGet(e) {
              var tab = (e && e.parameter && e.parameter.tab) || 'Data_Warga';
              var ss = SpreadsheetApp.getActiveSpreadsheet();
              var sheet = ss.getSheetByName(tab) || ss.getSheets()[0];
              var rows = sheet.getDataRange().getValues();
              return ContentService.createTextOutput(JSON.stringify({
                ok: true,
                spreadsheetId: ss.getId(),
                spreadsheetUrl: ss.getUrl(),
                tabName: sheet.getName(),
                rows: rows
              })).setMimeType(ContentService.MimeType.JSON);
            }

            function doPost(e) {
              var body = JSON.parse(e.postData.contents);
              var ss = SpreadsheetApp.getActiveSpreadsheet();
              if (body.action === 'uploadPhoto') {
                var folders = DriveApp.getFoldersByName('Foto_Peta_Warga');
                var folder = folders.hasNext() ? folders.next() : DriveApp.createFolder('Foto_Peta_Warga');
                if (body.previousFileId) {
                  try { DriveApp.getFileById(body.previousFileId).setTrashed(true); } catch (err) {}
                }
                var bytes = Utilities.base64Decode(body.base64);
                var blob = Utilities.newBlob(bytes, 'image/jpeg', body.fileName || ('warga_' + Date.now() + '.jpg'));
                var file = folder.createFile(blob);
                file.setSharing(DriveApp.Access.ANYONE_WITH_LINK, DriveApp.Permission.VIEW);
                return ContentService.createTextOutput(JSON.stringify({
                  ok: true,
                  fileId: file.getId(),
                  viewUrl: 'https://drive.google.com/file/d/' + file.getId() + '/view?usp=drivesdk'
                })).setMimeType(ContentService.MimeType.JSON);
              }
              if (body.action === 'deletePhoto') {
                if (body.fileId) {
                  try { DriveApp.getFileById(body.fileId).setTrashed(true); } catch (err) {}
                }
                return ContentService.createTextOutput(JSON.stringify({ ok: true }))
                  .setMimeType(ContentService.MimeType.JSON);
              }
              var tab = body.tabName || 'Data_Warga';
              var sheet = ss.getSheetByName(tab) || ss.insertSheet(tab);
              var rows = body.rows || [];
              sheet.clearContents();
              if (rows.length > 0) {
                sheet.getRange(1, 7, rows.length, 1).setNumberFormat('@');
                sheet.getRange(1, 1, rows.length, rows[0].length).setValues(rows);
              }
              return ContentService.createTextOutput(JSON.stringify({
                ok: true,
                spreadsheetId: ss.getId(),
                spreadsheetUrl: ss.getUrl(),
                tabName: sheet.getName(),
                updated: rows.length
              })).setMimeType(ContentService.MimeType.JSON);
            }
        """.trimIndent()
    }
}
