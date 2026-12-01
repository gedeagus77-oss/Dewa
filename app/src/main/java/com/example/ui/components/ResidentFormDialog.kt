package com.example.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.model.Resident
import com.example.data.model.ResidentStatus
import com.example.data.util.CsvCodec
import com.example.data.util.ImageCompressionHelper
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResidentFormDialog(
    initialResident: Resident,
    isEdit: Boolean,
    pickedCoordinate: Pair<Double, Double>?,
    onDismiss: () -> Unit,
    onPickLocationOnMap: () -> Unit,
    onRequestSave: (
        resident: Resident,
        isEdit: Boolean,
        pendingPhotoBytes: ByteArray?,
        previousDriveFileId: String?
    ) -> Unit
) {
    val context = LocalContext.current

    var code by remember(initialResident.id, initialResident.code) {
        mutableStateOf(initialResident.code)
    }
    var namaWarga by remember(initialResident.id, initialResident.namaWarga) {
        mutableStateOf(initialResident.namaWarga)
    }
    var alamat by remember(initialResident.id, initialResident.alamat) {
        mutableStateOf(initialResident.alamat)
    }
    var latText by remember(initialResident.id, pickedCoordinate) {
        val lat = pickedCoordinate?.first ?: initialResident.latitude
        mutableStateOf(String.format(Locale.US, "%.6f", lat))
    }
    var lngText by remember(initialResident.id, pickedCoordinate) {
        val lng = pickedCoordinate?.second ?: initialResident.longitude
        mutableStateOf(String.format(Locale.US, "%.6f", lng))
    }
    var selectedStatus by remember(initialResident.id, initialResident.status) {
        mutableStateOf(initialResident.statusEnum)
    }
    var noHp by remember(initialResident.id, initialResident.noHp) {
        mutableStateOf(initialResident.noHp)
    }
    var fotoWargaUrl by remember(initialResident.id, initialResident.fotoWarga) {
        mutableStateOf(initialResident.fotoWarga)
    }
    var thumbBase64 by remember(initialResident.id, initialResident.photoThumbnailBase64) {
        mutableStateOf(initialResident.photoThumbnailBase64)
    }
    var pendingPhotoBytes by remember { mutableStateOf<ByteArray?>(null) }
    var gpsLoading by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(pickedCoordinate) {
        if (pickedCoordinate != null) {
            latText = String.format(Locale.US, "%.6f", pickedCoordinate.first)
            lngText = String.format(Locale.US, "%.6f", pickedCoordinate.second)
        }
    }

    @SuppressLint("MissingPermission")
    fun fetchCurrentGps() {
        gpsLoading = true
        formError = null
        val client = LocationServices.getFusedLocationProviderClient(context)
        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { location ->
                gpsLoading = false
                if (location != null) {
                    latText = String.format(Locale.US, "%.6f", location.latitude)
                    lngText = String.format(Locale.US, "%.6f", location.longitude)
                } else {
                    client.lastLocation.addOnSuccessListener { last ->
                        if (last != null) {
                            latText = String.format(Locale.US, "%.6f", last.latitude)
                            lngText = String.format(Locale.US, "%.6f", last.longitude)
                        } else {
                            formError = "GPS belum mengunci lokasi. Coba di area terbuka atau ketuk titik di peta."
                        }
                    }
                }
            }
            .addOnFailureListener { err ->
                gpsLoading = false
                formError = "Gagal mengambil GPS: ${err.localizedMessage}"
            }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            fetchCurrentGps()
        } else {
            formError = "Izin lokasi ditolak. Anda tetap dapat memilih titik rumah langsung di peta."
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val compressed = ImageCompressionHelper.compressFromUri(context, uri)
            if (compressed != null) {
                pendingPhotoBytes = compressed.uploadBytes
                thumbBase64 = compressed.thumbnailBase64
                formError = null
            } else {
                formError = "Gagal memproses & mengompresi foto dari galeri."
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = cameraUri
        if (success && uri != null) {
            val compressed = ImageCompressionHelper.compressFromUri(context, uri)
            if (compressed != null) {
                pendingPhotoBytes = compressed.uploadBytes
                thumbBase64 = compressed.thumbnailBase64
                formError = null
            } else {
                formError = "Gagal mengompresi foto hasil kamera."
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isEdit) "Ubah Data Warga" else "Tambah Warga Baru",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Tutup Formulir")
                    }
                }

                if (formError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = formError.orEmpty(),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        label = { Text("ID Warga") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(0.42f)
                            .testTag("form_code_input")
                    )
                    OutlinedTextField(
                        value = noHp,
                        onValueChange = { noHp = it },
                        label = { Text("No. HP / KK") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier
                            .weight(0.58f)
                            .testTag("form_phone_input")
                    )
                }

                OutlinedTextField(
                    value = namaWarga,
                    onValueChange = { namaWarga = it },
                    label = { Text("Nama Lengkap Warga") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("form_name_input")
                )

                OutlinedTextField(
                    value = alamat,
                    onValueChange = { alamat = it },
                    label = { Text("Alamat / Banjar / Gang / Blok") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("form_address_input")
                )

                Text(
                    text = "Status Hunian",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ResidentStatus.entries.forEach { st ->
                        val active = st == selectedStatus
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (active) st.markerColor.copy(alpha = 0.16f)
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .border(
                                    width = if (active) 1.5.dp else 1.dp,
                                    color = if (active) st.markerColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { selectedStatus = st }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(st.markerColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = st.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) st.markerColor else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // GPS Coordinates
                Text(
                    text = "Lokasi Rumah (Koordinat GPS)",
                    style = MaterialTheme.typography.titleSmall
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        label = { Text("Latitude") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("form_lat_input")
                    )
                    OutlinedTextField(
                        value = lngText,
                        onValueChange = { lngText = it },
                        label = { Text("Longitude") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("form_lng_input")
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onPickLocationOnMap,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("pick_on_map_button")
                    ) {
                        Icon(Icons.Filled.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pilih di Peta", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            val hasFine = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.ACCESS_FINE_LOCATION
                            ) == PackageManager.PERMISSION_GRANTED
                            val hasCoarse = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasFine || hasCoarse) {
                                fetchCurrentGps()
                            } else {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        },
                        enabled = !gpsLoading,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("gps_now_button")
                    ) {
                        if (gpsLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.GpsFixed, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("GPS Saat Ini", maxLines = 1)
                    }
                }

                // Photo capture / upload
                Text(
                    text = "Foto Rumah / Warga (Kompresi Otomatis & Drive)",
                    style = MaterialTheme.typography.titleSmall
                )

                val previewBmp = remember(thumbBase64) {
                    ImageCompressionHelper.decodeBase64ToBitmap(thumbBase64)?.asImageBitmap()
                }
                val previewUrl = remember(fotoWargaUrl) { CsvCodec.toDisplayImageUrl(fotoWargaUrl) }

                if (previewBmp != null || previewUrl.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        if (previewBmp != null) {
                            Image(
                                bitmap = previewBmp,
                                contentDescription = "Pratinjau foto survei",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            AsyncImage(
                                model = previewUrl,
                                contentDescription = "Foto Google Drive",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            val newUri = ImageCompressionHelper.createCameraPhotoUri(context)
                            cameraUri = newUri
                            cameraLauncher.launch(newUri)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("camera_photo_button")
                    ) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Kamera", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            galleryPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("gallery_photo_button")
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Galeri", maxLines = 1)
                    }
                }

                OutlinedTextField(
                    value = fotoWargaUrl,
                    onValueChange = { fotoWargaUrl = it },
                    label = { Text("Link Foto Google Drive (foto_warga)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        val parsedLat = CsvCodec.parseCoordinate(latText)
                        val parsedLng = CsvCodec.parseCoordinate(lngText)
                        if (code.isBlank() || namaWarga.isBlank()) {
                            formError = "ID Warga dan Nama Warga wajib diisi."
                            return@Button
                        }
                        if (parsedLat == null || parsedLng == null || parsedLat !in -90.0..90.0 || parsedLng !in -180.0..180.0) {
                            formError = "Koordinat Latitude/Longitude tidak valid."
                            return@Button
                        }
                        val driveId = CsvCodec.extractDriveFileId(fotoWargaUrl)
                            ?: initialResident.driveFileId
                        val updated = initialResident.copy(
                            code = code.trim(),
                            namaWarga = namaWarga.trim(),
                            alamat = alamat.trim(),
                            latitude = parsedLat,
                            longitude = parsedLng,
                            status = selectedStatus.label,
                            noHp = noHp.trim(),
                            fotoWarga = fotoWargaUrl.trim(),
                            driveFileId = driveId,
                            photoThumbnailBase64 = thumbBase64
                        )
                        onRequestSave(
                            updated,
                            isEdit,
                            pendingPhotoBytes,
                            initialResident.driveFileId.takeIf { pendingPhotoBytes != null && it.isNotBlank() }
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("form_save_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isEdit) "Simpan Perubahan" else "Simpan Warga Baru")
                }
            }
        }
    }
}
