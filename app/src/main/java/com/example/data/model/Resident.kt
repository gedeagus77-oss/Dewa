package com.example.data.model

import androidx.annotation.Keep
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.StatusKramaBanjarColor
import com.example.ui.theme.StatusMengontrakColor
import com.example.ui.theme.StatusPenerimaBantuanColor
import com.example.ui.theme.StatusUsahaColor
import com.example.ui.theme.StatusWargaTetapColor
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

enum class ResidentStatus(
    val label: String,
    val shortLabel: String,
    val description: String,
    val markerColor: Color
) {
    KRAMA_BANJAR(
        label = "Krama Banjar",
        shortLabel = "Krama Banjar",
        description = "Warga asli banjar",
        markerColor = StatusKramaBanjarColor
    ),
    WARGA_TETAP(
        label = "Warga Tetap",
        shortLabel = "Warga Tetap",
        description = "Penduduk menetap tetap",
        markerColor = StatusWargaTetapColor
    ),
    MENGONTRAK(
        label = "Mengontrak / Kost",
        shortLabel = "Kontrak/Kost",
        description = "Penghuni kontrak atau kost",
        markerColor = StatusMengontrakColor
    ),
    PENERIMA_BANTUAN(
        label = "Penerima Bantuan",
        shortLabel = "Bantuan",
        description = "Keluarga penerima bantuan sosial",
        markerColor = StatusPenerimaBantuanColor
    ),
    USAHA(
        label = "Usaha",
        shortLabel = "Usaha",
        description = "Pengusaha / pedagang",
        markerColor = StatusUsahaColor
    );

    companion object {
        fun fromRaw(raw: String?): ResidentStatus {
            val normalized = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.label.equals(normalized, ignoreCase = true) ||
                    it.name.equals(normalized, ignoreCase = true) ||
                    (normalized.contains("kontrak", ignoreCase = true) || normalized.contains("kost", ignoreCase = true)) && it == MENGONTRAK ||
                    normalized.contains("bantuan", ignoreCase = true) && it == PENERIMA_BANTUAN ||
                    normalized.contains("usaha", ignoreCase = true) && it == USAHA ||
                    normalized.contains("tetap", ignoreCase = true) && it == WARGA_TETAP
            } ?: KRAMA_BANJAR
        }
    }
}

@Keep
@IgnoreExtraProperties
data class Resident(
    @DocumentId val id: String = "",
    val userId: String = "",
    val code: String = "",
    val namaWarga: String = "",
    val alamat: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val status: String = ResidentStatus.KRAMA_BANJAR.label,
    val noHp: String = "",
    val fotoWarga: String = "",
    val driveFileId: String = "",
    val photoThumbnailBase64: String = "",
    val updatedByEmail: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val statusEnum: ResidentStatus
        get() = ResidentStatus.fromRaw(status)

    fun toCreateMap(ownerUid: String, actorEmail: String): Map<String, Any> {
        val raw = mapOf<String, Any?>(
            "userId" to ownerUid,
            "code" to code.trim().take(32),
            "namaWarga" to namaWarga.trim().take(120),
            "alamat" to alamat.trim().take(200),
            "latitude" to latitude.coerceIn(-90.0, 90.0),
            "longitude" to longitude.coerceIn(-180.0, 180.0),
            "status" to statusEnum.label,
            "noHp" to noHp.trim().take(40).ifEmpty { null },
            "fotoWarga" to fotoWarga.trim().take(1500).ifEmpty { null },
            "driveFileId" to driveFileId.trim().take(200).ifEmpty { null },
            "photoThumbnailBase64" to photoThumbnailBase64.trim().take(245000).ifEmpty { null },
            "updatedByEmail" to actorEmail.trim().take(120).ifEmpty { null },
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun toUpdateMap(actorEmail: String, includeThumbnail: Boolean = true): Map<String, Any> {
        val map = mutableMapOf<String, Any>(
            "code" to code.trim().take(32),
            "namaWarga" to namaWarga.trim().take(120),
            "alamat" to alamat.trim().take(200),
            "latitude" to latitude.coerceIn(-90.0, 90.0),
            "longitude" to longitude.coerceIn(-180.0, 180.0),
            "status" to statusEnum.label,
            "noHp" to noHp.trim().take(40),
            "fotoWarga" to fotoWarga.trim().take(1500),
            "driveFileId" to driveFileId.trim().take(200),
            "updatedByEmail" to actorEmail.trim().take(120),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (includeThumbnail) {
            map["photoThumbnailBase64"] = photoThumbnailBase64.trim().take(245000)
        }
        return map
    }

    fun hasSameSheetFields(other: Resident): Boolean {
        return code.trim() == other.code.trim() &&
            namaWarga.trim() == other.namaWarga.trim() &&
            alamat.trim() == other.alamat.trim() &&
            kotlin.math.abs(latitude - other.latitude) < 1e-6 &&
            kotlin.math.abs(longitude - other.longitude) < 1e-6 &&
            statusEnum == other.statusEnum &&
            noHp.trim() == other.noHp.trim() &&
            fotoWarga.trim() == other.fotoWarga.trim() &&
            (other.driveFileId.isBlank() || driveFileId.trim() == other.driveFileId.trim())
    }
}
