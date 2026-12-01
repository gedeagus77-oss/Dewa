package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

enum class AuditActionType(val label: String) {
    CREATE("Tambah Data"),
    UPDATE("Ubah Data"),
    DELETE("Hapus Data"),
    IMPORT("Impor CSV"),
    SYNC_SHEET("Sinkronisasi Sheet"),
    DRIVE_UPLOAD("Unggah Foto Drive");

    companion object {
        fun fromRaw(raw: String?): AuditActionType =
            entries.firstOrNull { it.name == raw } ?: UPDATE
    }
}

@Keep
@IgnoreExtraProperties
data class AuditLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val action: String = AuditActionType.CREATE.name,
    val residentCode: String = "",
    val residentName: String = "",
    val summary: String = "",
    val actorEmail: String = "",
    val actorUid: String = "",
    val createdAt: Timestamp? = null
) {
    val actionEnum: AuditActionType
        get() = AuditActionType.fromRaw(action)

    companion object {
        fun createPayload(
            userId: String,
            action: AuditActionType,
            residentCode: String,
            residentName: String,
            summary: String,
            actorEmail: String,
            actorUid: String
        ): Map<String, Any> = mapOf(
            "userId" to userId,
            "action" to action.name,
            "residentCode" to residentCode.trim().take(32),
            "residentName" to residentName.trim().take(120),
            "summary" to summary.trim().take(400).ifEmpty { action.label },
            "actorEmail" to actorEmail.trim().take(120).ifEmpty { "editor" },
            "actorUid" to actorUid,
            "createdAt" to FieldValue.serverTimestamp()
        )
    }
}
