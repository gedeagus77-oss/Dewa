package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

@Keep
@IgnoreExtraProperties
data class ChangeNotification(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val message: String = "",
    val actionType: String = AuditActionType.UPDATE.name,
    val residentCode: String = "",
    val actorEmail: String = "",
    val seen: Boolean = false,
    val createdAt: Timestamp? = null
) {
    val actionEnum: AuditActionType
        get() = AuditActionType.fromRaw(actionType)

    companion object {
        fun createPayload(
            userId: String,
            title: String,
            message: String,
            actionType: AuditActionType,
            residentCode: String,
            actorEmail: String
        ): Map<String, Any> = mapOf(
            "userId" to userId,
            "title" to title.trim().take(120).ifEmpty { "Pembaruan Data" },
            "message" to message.trim().take(300).ifEmpty { "Ada perubahan data warga." },
            "actionType" to actionType.name,
            "residentCode" to residentCode.trim().take(32),
            "actorEmail" to actorEmail.trim().take(120).ifEmpty { "editor" },
            "seen" to false,
            "createdAt" to FieldValue.serverTimestamp()
        )
    }
}
