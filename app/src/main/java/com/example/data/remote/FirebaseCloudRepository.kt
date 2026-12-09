package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.model.CallRecordingEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FirebaseCloudRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth? = runCatching { Firebase.auth }.getOrNull()
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth?.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun sanitizeDocId(raw: String, fallbackPrefix: String): String {
        val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        return if (cleaned.isNotBlank()) cleaned.take(128) else "${fallbackPrefix}_default"
    }

    fun observeDevices(userId: String): Flow<List<CloudDeviceRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Authenticated user mismatch" }
        val path = "users/$uid/devices"
        emitAll(
            db.collection("users").document(uid).collection("devices")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudDeviceRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeRecordingLogs(userId: String): Flow<List<CloudRecordingLog>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Authenticated user mismatch" }
        val path = "users/$uid/recordings"
        emitAll(
            db.collection("users").document(uid).collection("recordings")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudRecordingLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertDevice(
        deviceId: String,
        deviceName: String,
        deviceModel: String,
        androidVersion: String,
        online: Boolean,
        batteryPercent: Int,
        accessibilityReady: Boolean,
        vercelUrl: String
    ): Result<Unit> {
        val safeId = sanitizeDocId(deviceId, "dl")
        var docPath = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/devices/$safeId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("devices").document(safeId)
            docPath = docRef.path

            val cleanName = deviceName.trim().ifBlank { "DroidLink Phone" }.take(80)
            val cleanModel = deviceModel.trim().ifBlank { "Android" }.take(100)
            val cleanOs = androidVersion.trim().ifBlank { "Android" }.take(40)
            val cleanVercel = vercelUrl.trim().take(300)
            val clampedBattery = batteryPercent.coerceIn(0, 100).toLong()

            val snap = docRef.get().await()
            if (!snap.exists()) {
                val createPayload = buildMap<String, Any> {
                    put("userId", uid)
                    put("deviceName", cleanName)
                    put("deviceModel", cleanModel)
                    put("androidVersion", cleanOs)
                    put("online", online)
                    put("batteryPercent", clampedBattery)
                    put("accessibilityReady", accessibilityReady)
                    if (cleanVercel.isNotBlank()) put("vercelUrl", cleanVercel)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(createPayload).await()
            } else {
                val updatePayload = buildMap<String, Any> {
                    put("deviceName", cleanName)
                    put("deviceModel", cleanModel)
                    put("androidVersion", cleanOs)
                    put("online", online)
                    put("batteryPercent", clampedBattery)
                    put("accessibilityReady", accessibilityReady)
                    if (cleanVercel.isNotBlank()) put("vercelUrl", cleanVercel)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertRecordingLog(
        recording: CallRecordingEntity,
        deviceId: String,
        deviceName: String
    ): Result<Unit> {
        val safeRecId = sanitizeDocId("rec_${recording.id}", "rec")
        val safeDevId = sanitizeDocId(deviceId, "dl")
        var docPath = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/recordings/$safeRecId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("recordings").document(safeRecId)
            docPath = docRef.path

            val cleanDevName = deviceName.trim().ifBlank { "DroidLink Phone" }.take(80)
            val cleanTitle = recording.title.trim().ifBlank { "Call Recording" }.take(160)
            val callMode = if (recording.callMode in listOf("OFFLINE_GSM", "ONLINE_VOIP")) {
                recording.callMode
            } else {
                "OFFLINE_GSM"
            }
            val syncStatus = if (recording.syncStatus in listOf("PENDING", "SYNCED", "FAILED")) {
                recording.syncStatus
            } else {
                "PENDING"
            }
            val durationMs = recording.durationMs.coerceIn(0L, 86_400_000L)
            val fileSizeBytes = recording.fileSizeBytes.coerceIn(0L, 1_073_741_824L)

            val snap = docRef.get().await()
            if (!snap.exists()) {
                val createPayload = mapOf(
                    "userId" to uid,
                    "deviceId" to safeDevId,
                    "deviceName" to cleanDevName,
                    "title" to cleanTitle,
                    "callMode" to callMode,
                    "durationMs" to durationMs,
                    "fileSizeBytes" to fileSizeBytes,
                    "syncStatus" to syncStatus,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createPayload).await()
            } else {
                val updatePayload = mapOf(
                    "deviceName" to cleanDevName,
                    "title" to cleanTitle,
                    "syncStatus" to syncStatus,
                    "durationMs" to durationMs,
                    "fileSizeBytes" to fileSizeBytes,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteDevice(deviceId: String): Result<Unit> {
        val safeId = sanitizeDocId(deviceId, "dl")
        var docPath = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/devices/$safeId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("devices").document(safeId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteRecordingLog(recordingId: String): Result<Unit> {
        val safeId = sanitizeDocId(recordingId, "rec")
        var docPath = "users/${auth?.currentUser?.uid ?: "unauthenticated"}/recordings/$safeId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("recordings").document(safeId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
