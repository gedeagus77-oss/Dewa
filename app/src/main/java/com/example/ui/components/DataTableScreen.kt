package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.Resident
import com.example.data.util.CsvCodec
import com.example.data.util.ImageCompressionHelper
import java.util.Locale

@Composable
fun DataTableScreen(
    residents: List<Resident>,
    isPublicMode: Boolean,
    onJumpToMap: (Resident) -> Unit,
    onOpenFullPhoto: (Resident) -> Unit,
    onImportCsvUri: (android.net.Uri) -> Unit,
    onExportCsvUri: (android.net.Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val horizontalScroll = rememberScrollState()

    val importCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(onImportCsvUri)
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        uri?.let(onExportCsvUri)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // CSV Import/Export Action Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tabel Data_Warga (8 Kolom A–H)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "${residents.size} baris • Format standar Google Sheets",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isPublicMode) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Privasi HP Aktif",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (!isPublicMode) {
                        OutlinedButton(
                            onClick = {
                                importCsvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "*/*"))
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("import_csv_button")
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Impor CSV", maxLines = 1)
                        }
                    }

                    Button(
                        onClick = {
                            exportCsvLauncher.launch("Data_Warga.csv")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("export_csv_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Unduh CSV", maxLines = 1)
                    }
                }
            }
        }

        HorizontalDivider()

        // Scrollable 8-Column Data Table
        Box(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(horizontalScroll)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header Row (A - H + Aksi)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    TableHeaderCell("A: id", 92.dp)
                    TableHeaderCell("B: nama_warga", 190.dp)
                    TableHeaderCell("C: alamat", 120.dp)
                    TableHeaderCell("D: latitude", 104.dp)
                    TableHeaderCell("E: longitude", 108.dp)
                    TableHeaderCell("F: status", 136.dp)
                    TableHeaderCell("G: no_hp", 126.dp)
                    TableHeaderCell("H: foto_warga", 130.dp)
                    TableHeaderCell("Aksi Peta", 108.dp)
                }
                HorizontalDivider()

                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(residents, key = { _, r -> r.id.ifBlank { r.code } }) { index, r ->
                        val rowBg = if (index % 2 == 0) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        }
                        val displayUrl = remember(r.fotoWarga) { CsvCodec.toDisplayImageUrl(r.fotoWarga) }
                        val localThumb = remember(r.photoThumbnailBase64) {
                            ImageCompressionHelper.decodeBase64ToBitmap(r.photoThumbnailBase64)?.asImageBitmap()
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .background(rowBg)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = r.code,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = r.statusEnum.markerColor,
                                modifier = Modifier.width(92.dp)
                            )
                            Text(
                                text = r.namaWarga,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .width(190.dp)
                                    .padding(end = 8.dp)
                            )
                            Text(
                                text = r.alamat.ifBlank { "-" },
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(120.dp)
                            )
                            Text(
                                text = String.format(Locale.US, "%.6f", r.latitude),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.width(104.dp)
                            )
                            Text(
                                text = String.format(Locale.US, "%.6f", r.longitude),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.width(108.dp)
                            )
                            Box(modifier = Modifier.width(136.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = r.statusEnum.markerColor.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = r.statusEnum.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = r.statusEnum.markerColor,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                text = if (isPublicMode) "••••••" else r.noHp.ifBlank { "-" },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isPublicMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.width(126.dp)
                            )

                            // H: foto_warga thumbnail + Drive link
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.width(130.dp)
                            ) {
                                if (localThumb != null || displayUrl.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                                            .clickable { onOpenFullPhoto(r) }
                                    ) {
                                        if (localThumb != null) {
                                            Image(
                                                bitmap = localThumb,
                                                contentDescription = "Foto ${r.namaWarga}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            AsyncImage(
                                                model = displayUrl,
                                                contentDescription = "Foto ${r.namaWarga}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                    if (r.fotoWarga.isNotBlank()) {
                                        IconButton(
                                            onClick = { NavigationUtils.openExternalUrl(context, r.fotoWarga) },
                                            modifier = Modifier.size(38.dp)
                                        ) {
                                            Icon(
                                                Icons.Filled.OpenInNew,
                                                contentDescription = "Buka foto di Google Drive",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                } else {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Filled.Photo,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "-",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // Action buttons: Jump to Map + Navigate
                            Row(modifier = Modifier.width(108.dp)) {
                                IconButton(
                                    onClick = { onJumpToMap(r) },
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Map,
                                        contentDescription = "Lihat lokasi di peta",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        NavigationUtils.openGoogleMapsNavigation(
                                            context = context,
                                            latitude = r.latitude,
                                            longitude = r.longitude,
                                            label = r.namaWarga
                                        )
                                    },
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Directions,
                                        contentDescription = "Navigasi Google Maps",
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    }
                }
            }
        }
    }
}

@Composable
private fun TableHeaderCell(label: String, width: Dp) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.width(width)
    )
}
