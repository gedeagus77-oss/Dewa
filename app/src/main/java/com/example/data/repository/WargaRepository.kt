package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AuditActionType
import com.example.data.model.AuditLog
import com.example.data.model.ChangeNotification
import com.example.data.model.Resident
import com.example.data.model.SheetConfig
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.data.util.CsvCodec
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.UUID

data class SyncReconcileReport(
    val created: Int,
    val updated: Int,
    val deleted: Int
) {
    val totalChanged: Int get() = created + updated + deleted
}

class WargaRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Pengguna harus masuk dengan akun Google terlebih dahulu.")
    }

    private fun currentActorEmail(): String {
        return auth.currentUser?.email?.ifBlank { null } ?: "editor@petawarga.id"
    }

    fun observeResidents(userId: String): Flow<List<Resident>> = flow {
        val path = "users/$userId/residents"
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("users").document(userId).collection("residents")
                .orderBy("code", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Resident::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getAllResidentsOnce(): List<Resident> {
        val uid = auth.currentUser?.uid ?: return emptyList()
        val snap = db.collection("users").document(uid).collection("residents")
            .orderBy("code", Query.Direction.ASCENDING)
            .get()
            .await()
        return snap.toObjects(
            Resident::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )
    }

    fun observeAuditLogs(userId: String): Flow<List<AuditLog>> = flow {
        val path = "users/$userId/auditLogs"
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("users").document(userId).collection("auditLogs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AuditLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeNotifications(userId: String): Flow<List<ChangeNotification>> = flow {
        val path = "users/$userId/notifications"
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("users").document(userId).collection("notifications")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChangeNotification::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeSheetConfig(userId: String): Flow<SheetConfig?> = flow {
        val path = "users/$userId/settings/sheet_config"
        if (userId.isBlank()) {
            emit(null)
            return@flow
        }
        emitAll(
            db.collection("users").document(userId)
                .collection("settings").document("sheet_config")
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            SheetConfig::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun seedInitialCsvIfEmpty(context: Context): Result<Int> {
        val uid = auth.currentUser?.uid ?: return Result.success(0)
        val path = "users/$uid/residents"
        return try {
            val csvText = withContext(Dispatchers.IO) {
                context.assets.open("database_peta_warga.csv").bufferedReader().use { it.readText() }
            }
            val csvHash = csvText.hashCode().toString()
            val prefs = context.applicationContext.getSharedPreferences("peta_warga_seed_prefs", Context.MODE_PRIVATE)
            val prefKey = "synced_csv_hash_$uid"

            val existingSnap = db.collection("users").document(uid).collection("residents").get().await()
            val alreadySyncedThisHash = prefs.getString(prefKey, null) == csvHash && !existingSnap.isEmpty
            if (alreadySyncedThisHash) {
                return Result.success(0)
            }

            val residents = CsvCodec.parseCsv(csvText)
            if (residents.isEmpty()) return Result.success(0)

            val existingDocs = existingSnap.documents.mapNotNull { doc ->
                doc.toObject(Resident::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.associateBy { it.id }

            val actorEmail = currentActorEmail()
            val operations = mutableListOf<Pair<String, Resident>>()
            residents.forEach { r ->
                val docId = CsvCodec.sanitizeDocumentId(r.code)
                val existing = existingDocs[docId]
                if (existing == null) {
                    operations.add("CREATE" to r)
                } else if (!existing.hasSameSheetFields(r)) {
                    val merged = if (r.driveFileId.isBlank() && existing.fotoWarga == r.fotoWarga) {
                        r.copy(driveFileId = existing.driveFileId)
                    } else r
                    operations.add("UPDATE" to merged)
                }
            }

            if (operations.isEmpty()) {
                prefs.edit().putString(prefKey, csvHash).apply()
                return Result.success(0)
            }

            operations.chunked(350).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { (op, r) ->
                    val docId = CsvCodec.sanitizeDocumentId(r.code)
                    val ref = db.collection("users").document(uid).collection("residents").document(docId)
                    if (op == "CREATE") {
                        batch.set(ref, r.toCreateMap(uid, actorEmail))
                    } else {
                        batch.update(
                            ref,
                            r.toUpdateMap(
                                actorEmail = actorEmail,
                                includeThumbnail = r.photoThumbnailBase64.isNotBlank()
                            )
                        )
                    }
                }
                batch.commit().await()
            }

            val isInitialSeed = existingDocs.isEmpty()
            val auditBatch = db.batch()
            val logId = "seed_${UUID.randomUUID().toString().take(12)}"
            val logRef = db.collection("users").document(uid).collection("auditLogs").document(logId)
            auditBatch.set(
                logRef,
                AuditLog.createPayload(
                    userId = uid,
                    action = AuditActionType.IMPORT,
                    residentCode = "BATCH",
                    residentName = "Database Peta Warga",
                    summary = if (isInitialSeed) {
                        "Inisialisasi otomatis ${residents.size} data warga dari Database_Peta_Warga."
                    } else {
                        "Penyatuan otomatis ${operations.size} perubahan warga dengan lampiran Database_Peta_Warga terbaru."
                    },
                    actorEmail = actorEmail,
                    actorUid = uid
                )
            )

            val notifId = "notif_${UUID.randomUUID().toString().take(12)}"
            val notifRef = db.collection("users").document(uid).collection("notifications").document(notifId)
            auditBatch.set(
                notifRef,
                ChangeNotification.createPayload(
                    userId = uid,
                    title = "Database Warga Disinkronkan",
                    message = "${residents.size} data warga disatukan dengan Database_Peta_Warga.",
                    actionType = AuditActionType.IMPORT,
                    residentCode = "BATCH",
                    actorEmail = actorEmail
                )
            )

            auditBatch.commit().await()
            prefs.edit().putString(prefKey, csvHash).apply()
            Result.success(operations.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertResident(
        resident: Resident,
        isEdit: Boolean
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/residents"
        return try {
            val uid = requireUserId()
            val actorEmail = currentActorEmail()
            val cleanCode = resident.code.trim().take(32)
            val cleanName = resident.namaWarga.trim().take(120)
            require(cleanCode.isNotEmpty()) { "ID warga tidak boleh kosong." }
            require(cleanName.isNotEmpty()) { "Nama warga tidak boleh kosong." }
            require(resident.latitude in -90.0..90.0) { "Latitude harus antara -90 dan 90." }
            require(resident.longitude in -180.0..180.0) { "Longitude harus antara -180 dan 180." }

            val docId = if (isEdit && resident.id.isNotBlank()) {
                CsvCodec.sanitizeDocumentId(resident.id)
            } else {
                CsvCodec.sanitizeDocumentId(cleanCode)
            }
            val residentRef = db.collection("users").document(uid).collection("residents").document(docId)
            docPath = residentRef.path

            val existingDoc = if (isEdit) residentRef.get().await() else null
            val batch = db.batch()
            if (isEdit && existingDoc != null && existingDoc.exists()) {
                batch.update(residentRef, resident.toUpdateMap(actorEmail))
            } else {
                batch.set(residentRef, resident.toCreateMap(uid, actorEmail))
            }

            val action = if (isEdit) AuditActionType.UPDATE else AuditActionType.CREATE
            val summary = if (isEdit) {
                "Memperbarui warga $cleanCode ($cleanName) • Status: ${resident.statusEnum.label}, Alamat: ${resident.alamat}"
            } else {
                "Menambahkan warga baru $cleanCode ($cleanName) • Status: ${resident.statusEnum.label}, Alamat: ${resident.alamat}"
            }

            val logRef = db.collection("users").document(uid).collection("auditLogs")
                .document("log_${UUID.randomUUID().toString().take(12)}")
            batch.set(
                logRef,
                AuditLog.createPayload(
                    userId = uid,
                    action = action,
                    residentCode = cleanCode,
                    residentName = cleanName,
                    summary = summary,
                    actorEmail = actorEmail,
                    actorUid = uid
                )
            )

            val notifRef = db.collection("users").document(uid).collection("notifications")
                .document("notif_${UUID.randomUUID().toString().take(12)}")
            batch.set(
                notifRef,
                ChangeNotification.createPayload(
                    userId = uid,
                    title = if (isEdit) "Data Warga Diperbarui" else "Warga Baru Ditambahkan",
                    message = "$cleanName ($cleanCode) — ${resident.statusEnum.label}",
                    actionType = action,
                    residentCode = cleanCode,
                    actorEmail = actorEmail
                )
            )

            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (isEdit) OperationType.UPDATE else OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteResident(resident: Resident): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/residents/${resident.id}"
        return try {
            val uid = requireUserId()
            val actorEmail = currentActorEmail()
            val docId = CsvCodec.sanitizeDocumentId(resident.id.ifBlank { resident.code })
            val residentRef = db.collection("users").document(uid).collection("residents").document(docId)
            docPath = residentRef.path

            val batch = db.batch()
            batch.delete(residentRef)

            val logRef = db.collection("users").document(uid).collection("auditLogs")
                .document("log_${UUID.randomUUID().toString().take(12)}")
            batch.set(
                logRef,
                AuditLog.createPayload(
                    userId = uid,
                    action = AuditActionType.DELETE,
                    residentCode = resident.code,
                    residentName = resident.namaWarga,
                    summary = "Menghapus data warga ${resident.code} (${resident.namaWarga}) dari peta & database.",
                    actorEmail = actorEmail,
                    actorUid = uid
                )
            )

            val notifRef = db.collection("users").document(uid).collection("notifications")
                .document("notif_${UUID.randomUUID().toString().take(12)}")
            batch.set(
                notifRef,
                ChangeNotification.createPayload(
                    userId = uid,
                    title = "Data Warga Dihapus",
                    message = "${resident.namaWarga} (${resident.code}) telah dihapus oleh admin.",
                    actionType = AuditActionType.DELETE,
                    residentCode = resident.code,
                    actorEmail = actorEmail
                )
            )

            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun importResidentsBatch(
        residents: List<Resident>,
        sourceLabel: String
    ): Result<Int> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/residents"
        return try {
            val uid = requireUserId()
            val actorEmail = currentActorEmail()
            require(residents.isNotEmpty()) { "Data impor kosong." }
            path = "users/$uid/residents"

            val existingIds = db.collection("users").document(uid).collection("residents")
                .get().await().documents.map { it.id }.toSet()

            // Process in chunks of 350 to respect Firestore 500-op batch ceiling
            residents.chunked(350).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { r ->
                    val docId = CsvCodec.sanitizeDocumentId(r.code)
                    val ref = db.collection("users").document(uid).collection("residents").document(docId)
                    if (existingIds.contains(docId)) {
                        batch.update(
                            ref,
                            r.toUpdateMap(
                                actorEmail = actorEmail,
                                includeThumbnail = r.photoThumbnailBase64.isNotBlank()
                            )
                        )
                    } else {
                        batch.set(ref, r.toCreateMap(uid, actorEmail))
                    }
                }
                batch.commit().await()
            }

            val auditBatch = db.batch()
            val logRef = db.collection("users").document(uid).collection("auditLogs")
                .document("log_${UUID.randomUUID().toString().take(12)}")
            auditBatch.set(
                logRef,
                AuditLog.createPayload(
                    userId = uid,
                    action = AuditActionType.IMPORT,
                    residentCode = "BATCH",
                    residentName = sourceLabel,
                    summary = "Mengimpor ${residents.size} data warga dari $sourceLabel.",
                    actorEmail = actorEmail,
                    actorUid = uid
                )
            )

            val notifRef = db.collection("users").document(uid).collection("notifications")
                .document("notif_${UUID.randomUUID().toString().take(12)}")
            auditBatch.set(
                notifRef,
                ChangeNotification.createPayload(
                    userId = uid,
                    title = "Impor Data Selesai",
                    message = "${residents.size} data warga berhasil diimpor dari $sourceLabel.",
                    actionType = AuditActionType.IMPORT,
                    residentCode = "BATCH",
                    actorEmail = actorEmail
                )
            )
            auditBatch.commit().await()

            Result.success(residents.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun reconcileWithSheetRows(
        incomingResidents: List<Resident>,
        sourceLabel: String,
        mirrorDeletions: Boolean = true
    ): Result<SyncReconcileReport> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/residents"
        return try {
            val uid = requireUserId()
            if (incomingResidents.isEmpty()) {
                return Result.success(SyncReconcileReport(0, 0, 0))
            }
            val actorEmail = currentActorEmail()
            path = "users/$uid/residents"

            val existingSnap = db.collection("users").document(uid).collection("residents").get().await()
            val existingById = existingSnap.documents.mapNotNull { doc ->
                doc.toObject(Resident::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.associateBy { it.id }

            val incomingById = LinkedHashMap<String, Resident>()
            incomingResidents.forEach { r ->
                val docId = CsvCodec.sanitizeDocumentId(r.code)
                if (docId.isNotBlank()) {
                    incomingById[docId] = r
                }
            }

            val toCreate = mutableListOf<Pair<String, Resident>>()
            val toUpdate = mutableListOf<Pair<String, Resident>>()
            val toDelete = mutableListOf<String>()

            incomingById.forEach { (docId, incoming) ->
                val existing = existingById[docId]
                if (existing == null) {
                    toCreate.add(docId to incoming)
                } else if (!existing.hasSameSheetFields(incoming)) {
                    val merged = if (incoming.driveFileId.isBlank() && existing.fotoWarga == incoming.fotoWarga) {
                        incoming.copy(driveFileId = existing.driveFileId)
                    } else {
                        incoming
                    }
                    toUpdate.add(docId to merged)
                }
            }

            if (mirrorDeletions) {
                existingById.keys.forEach { existingId ->
                    if (!incomingById.containsKey(existingId)) {
                        toDelete.add(existingId)
                    }
                }
            }

            if (toCreate.isEmpty() && toUpdate.isEmpty() && toDelete.isEmpty()) {
                return Result.success(SyncReconcileReport(0, 0, 0))
            }

            val writeActions = mutableListOf<Triple<String, String, Resident?>>()
            toCreate.forEach { (docId, r) -> writeActions.add(Triple("CREATE", docId, r)) }
            toUpdate.forEach { (docId, r) -> writeActions.add(Triple("UPDATE", docId, r)) }
            toDelete.forEach { docId -> writeActions.add(Triple("DELETE", docId, null)) }

            writeActions.chunked(350).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { (kind, docId, r) ->
                    val ref = db.collection("users").document(uid).collection("residents").document(docId)
                    when (kind) {
                        "CREATE" -> if (r != null) batch.set(ref, r.toCreateMap(uid, actorEmail))
                        "UPDATE" -> if (r != null) {
                            batch.update(
                                ref,
                                r.toUpdateMap(
                                    actorEmail = actorEmail,
                                    includeThumbnail = r.photoThumbnailBase64.isNotBlank()
                                )
                            )
                        }
                        "DELETE" -> batch.delete(ref)
                    }
                }
                batch.commit().await()
            }

            val auditBatch = db.batch()
            val summaryText = "Sinkronisasi otomatis $sourceLabel: +${toCreate.size} baru, ~${toUpdate.size} diubah, -${toDelete.size} dihapus."
            val logRef = db.collection("users").document(uid).collection("auditLogs")
                .document("log_${UUID.randomUUID().toString().take(12)}")
            auditBatch.set(
                logRef,
                AuditLog.createPayload(
                    userId = uid,
                    action = AuditActionType.SYNC_SHEET,
                    residentCode = "SYNC",
                    residentName = sourceLabel.take(120),
                    summary = summaryText.take(400),
                    actorEmail = actorEmail,
                    actorUid = uid
                )
            )

            val notifRef = db.collection("users").document(uid).collection("notifications")
                .document("notif_${UUID.randomUUID().toString().take(12)}")
            auditBatch.set(
                notifRef,
                ChangeNotification.createPayload(
                    userId = uid,
                    title = "Data Real-Time Disinkronkan",
                    message = "+${toCreate.size} baru, ~${toUpdate.size} diubah, -${toDelete.size} dihapus ($sourceLabel).",
                    actionType = AuditActionType.SYNC_SHEET,
                    residentCode = "SYNC",
                    actorEmail = actorEmail
                )
            )
            auditBatch.commit().await()

            Result.success(SyncReconcileReport(toCreate.size, toUpdate.size, toDelete.size))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveSheetConfig(config: SheetConfig): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/sheet_config"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid).collection("settings").document("sheet_config")
            docPath = ref.path
            ref.set(config.toPayload(uid)).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun logExternalAction(
        action: AuditActionType,
        residentCode: String,
        residentName: String,
        summary: String,
        notifTitle: String,
        notifMessage: String
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/auditLogs"
        return try {
            val uid = requireUserId()
            val actorEmail = currentActorEmail()
            path = "users/$uid/auditLogs"
            val batch = db.batch()

            val logRef = db.collection("users").document(uid).collection("auditLogs")
                .document("log_${UUID.randomUUID().toString().take(12)}")
            batch.set(
                logRef,
                AuditLog.createPayload(
                    userId = uid,
                    action = action,
                    residentCode = residentCode,
                    residentName = residentName,
                    summary = summary,
                    actorEmail = actorEmail,
                    actorUid = uid
                )
            )

            val notifRef = db.collection("users").document(uid).collection("notifications")
                .document("notif_${UUID.randomUUID().toString().take(12)}")
            batch.set(
                notifRef,
                ChangeNotification.createPayload(
                    userId = uid,
                    title = notifTitle,
                    message = notifMessage,
                    actionType = action,
                    residentCode = residentCode,
                    actorEmail = actorEmail
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun markNotificationSeen(notifId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/notifications/$notifId"
        return try {
            val uid = requireUserId()
            if (notifId.isBlank()) return Result.success(Unit)
            val ref = db.collection("users").document(uid).collection("notifications").document(notifId)
            docPath = ref.path
            ref.update(mapOf("seen" to true)).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markAllNotificationsSeen(unreadIds: List<String>): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/notifications"
        return try {
            val uid = requireUserId()
            if (unreadIds.isEmpty()) return Result.success(Unit)
            path = "users/$uid/notifications"
            val batch = db.batch()
            unreadIds.take(400).forEach { id ->
                val ref = db.collection("users").document(uid).collection("notifications").document(id)
                batch.update(ref, mapOf("seen" to true))
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }
}
