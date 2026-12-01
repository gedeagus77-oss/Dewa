package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

@Keep
@IgnoreExtraProperties
data class SheetConfig(
    @DocumentId val id: String = "",
    val userId: String = "",
    val spreadsheetId: String = "",
    val spreadsheetUrl: String = "",
    val sheetTabName: String = "Data_Warga",
    val driveFolderId: String = "",
    val driveFolderName: String = "Foto_Peta_Warga",
    val publicShareEnabled: Boolean = true,
    val updatedAt: Timestamp? = null
) {
    fun toPayload(ownerUid: String): Map<String, Any> = mapOf(
        "userId" to ownerUid,
        "spreadsheetId" to spreadsheetId.trim().take(200),
        "spreadsheetUrl" to spreadsheetUrl.trim().take(500),
        "sheetTabName" to sheetTabName.trim().take(80).ifEmpty { "Data_Warga" },
        "driveFolderId" to driveFolderId.trim().take(200),
        "driveFolderName" to driveFolderName.trim().take(100).ifEmpty { "Foto_Peta_Warga" },
        "publicShareEnabled" to publicShareEnabled,
        "updatedAt" to FieldValue.serverTimestamp()
    )
}
