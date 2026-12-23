package com.example.data.remote

import android.content.Context
import com.example.R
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
import java.security.MessageDigest
import java.util.UUID

class DirectPairRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth? = runCatching { Firebase.auth }.getOrNull()
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    companion object {
        private val PIN_DIGITS_RE = Regex("^[0-9]{4,8}$")

        fun normalizePin(raw: String): String = raw.filter { it.isDigit() }.take(8)

        fun isValidPin(raw: String): Boolean = PIN_DIGITS_RE.matches(raw.trim())

        fun hashPairingPin(pin: String): String {
            val clean = normalizePin(pin)
            require(isValidPin(clean)) { "Pairing PIN must be 4-8 digits." }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("droidlink-pair:$clean".toByteArray(Charsets.UTF_8))
            return buildString(digest.size * 2) {
                for (b in digest) {
                    val v = b.toInt() and 0xFF
                    append("0123456789abcdef"[v ushr 4])
                    append("0123456789abcdef"[v and 0x0F])
                }
            }
        }
    }

    fun currentUserId(): String? = auth?.currentUser?.uid
    fun currentUserEmail(): String = auth?.currentUser?.email.orEmpty()
    fun currentUserName(): String =
        auth?.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: currentUserEmail().substringBefore("@").ifBlank { "DroidLink User" }

    private fun requireUserId(): String = currentUserId()
        ?: throw IllegalStateException("Please sign in with Google first.")

    private fun sanitizeDocId(raw: String, fallbackPrefix: String): String {
        val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        return if (cleaned.isNotBlank()) cleaned.take(128) else "${fallbackPrefix}_default"
    }

    suspend fun publishHostPairLink(
        pin: String,
        ownerEmail: String,
        ownerName: String,
        active: Boolean = true
    ): Result<PairLinkRecord> {
        val cleanPin = normalizePin(pin)
        if (!isValidPin(cleanPin)) {
            return Result.failure(IllegalArgumentException("Pairing PIN must be 4-8 digits."))
        }
        val pinHash = hashPairingPin(cleanPin)
        val docPath = "pairLinks/$pinHash"
        return try {
            val uid = requireUserId()
            val ref = db.collection("pairLinks").document(pinHash)
            val snap = ref.get().await()
            val cleanName = ownerName.trim().ifBlank { currentUserName() }.take(80)
            val cleanEmail = ownerEmail.trim().take(160)

            val controllers: List<String> = if (!snap.exists()) {
                val payload = buildMap<String, Any> {
                    put("ownerUid", uid)
                    put("ownerName", cleanName)
                    if (cleanEmail.isNotBlank()) put("ownerEmail", cleanEmail)
                    put("pinHash", pinHash)
                    put("controllerUids", emptyList<String>())
                    put("active", active)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                ref.set(payload).await()
                emptyList()
            } else {
                val existingOwner = snap.getString("ownerUid").orEmpty()
                if (existingOwner.isNotBlank() && existingOwner != uid) {
                    return Result.failure(
                        IllegalStateException("PIN_ALREADY_IN_USE")
                    )
                }
                val existingControllers = (snap.get("controllerUids") as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?.take(20)
                    ?: emptyList()
                val updatePayload = buildMap<String, Any> {
                    put("ownerName", cleanName)
                    if (cleanEmail.isNotBlank()) put("ownerEmail", cleanEmail)
                    put("active", active)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                ref.update(updatePayload).await()
                existingControllers
            }
            Result.success(
                PairLinkRecord(
                    id = pinHash,
                    ownerUid = uid,
                    ownerEmail = cleanEmail.ifBlank { null },
                    ownerName = cleanName,
                    pinHash = pinHash,
                    controllerUids = controllers,
                    active = active
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun revokePairLinkControllers(
        pin: String,
        keepActive: Boolean = true
    ): Result<Unit> {
        val cleanPin = normalizePin(pin)
        if (!isValidPin(cleanPin)) return Result.failure(IllegalArgumentException("Invalid PIN"))
        val pinHash = hashPairingPin(cleanPin)
        val docPath = "pairLinks/$pinHash"
        return try {
            val uid = requireUserId()
            val ref = db.collection("pairLinks").document(pinHash)
            val snap = ref.get().await()
            if (!snap.exists()) return Result.success(Unit)
            if (snap.getString("ownerUid") != uid) {
                return Result.failure(IllegalStateException("Not owner of this Pairing PIN."))
            }
            ref.update(
                mapOf(
                    "controllerUids" to emptyList<String>(),
                    "active" to keepActive,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeSingleController(
        pin: String,
        targetUid: String
    ): Result<Unit> {
        val cleanPin = normalizePin(pin)
        if (!isValidPin(cleanPin) || targetUid.isBlank()) {
            return Result.failure(IllegalArgumentException("Invalid PIN or controller ID"))
        }
        val pinHash = hashPairingPin(cleanPin)
        val docPath = "pairLinks/$pinHash"
        return try {
            val uid = requireUserId()
            val ref = db.collection("pairLinks").document(pinHash)
            val snap = ref.get().await()
            if (!snap.exists()) return Result.success(Unit)
            if (snap.getString("ownerUid") != uid) {
                return Result.failure(IllegalStateException("Not owner of this Pairing PIN."))
            }
            @Suppress("UNCHECKED_CAST")
            val current = (snap.get("controllerUids") as? List<String>).orEmpty()
            val updated = current.filter { it != targetUid }
            ref.update(
                mapOf(
                    "controllerUids" to updated,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deactivatePairLinkByHash(pinHash: String): Result<Unit> {
        if (pinHash.length != 64) return Result.success(Unit)
        val docPath = "pairLinks/$pinHash"
        return try {
            val uid = requireUserId()
            val ref = db.collection("pairLinks").document(pinHash)
            val snap = ref.get().await()
            if (!snap.exists() || snap.getString("ownerUid") != uid) return Result.success(Unit)
            ref.update(
                mapOf(
                    "controllerUids" to emptyList<String>(),
                    "active" to false,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeHostPairLink(pinHash: String): Flow<PairLinkRecord?> = flow {
        val uid = requireUserId()
        val path = "pairLinks/$pinHash"
        emitAll(
            db.collection("pairLinks").document(pinHash)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(
                        PairLinkRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logFlowError(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    suspend fun syncHostDeviceTelemetry(t: DirectDeviceTelemetry): Result<Unit> {
        val safeId = sanitizeDocId(t.deviceId, "dl")
        var docPath = "users/${currentUserId() ?: "unauth"}/devices/$safeId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("devices").document(safeId)
            docPath = docRef.path

            val cleanName = t.deviceName.trim().ifBlank { "DroidLink Phone" }.take(80)
            val cleanModel = t.deviceModel.trim().ifBlank { "Android" }.take(100)
            val cleanOs = t.androidVersion.trim().ifBlank { "Android" }.take(40)
            val cleanVercel = t.vercelUrl.trim().take(300)
            val cleanIp = t.localIp.trim().take(64)
            val cleanTailscaleIp = t.tailscaleIp.trim().take(64)
            val cleanEvent = t.lastEvent.trim().take(200)
            val safeControllers = t.controllerUids.distinct().filter { it.isNotBlank() && it != uid }.take(20)
            val clampedBattery = t.batteryPercent.coerceIn(0, 100).toLong()
            val validLat = t.gpsLat?.takeIf { it.isFinite() && it in -90.0..90.0 }
            val validLon = t.gpsLon?.takeIf { it.isFinite() && it in -180.0..180.0 }

            val snap = docRef.get().await()
            val baseFields = buildMap<String, Any> {
                put("deviceName", cleanName)
                put("deviceModel", cleanModel)
                put("androidVersion", cleanOs)
                put("online", t.online)
                put("batteryPercent", clampedBattery)
                put("accessibilityReady", t.accessibilityReady)
                if (cleanVercel.isNotBlank()) put("vercelUrl", cleanVercel)
                put("controllerUids", safeControllers)
                if (cleanIp.isNotBlank()) put("localIp", cleanIp)
                if (cleanTailscaleIp.isNotBlank()) put("tailscaleIp", cleanTailscaleIp)
                if (cleanEvent.isNotBlank()) put("lastEvent", cleanEvent)
                put("sirenActive", t.sirenActive)
                put("cameraStreaming", t.cameraStreaming)
                put("screenMonitoring", t.screenMonitoring)
                put("micActive", t.micActive)
                put("emiLocked", t.emiLocked)
                put("shizukuReady", t.shizukuReady)
                if (validLat != null && validLon != null) {
                    put("gpsLat", validLat)
                    put("gpsLon", validLon)
                }
                put("updatedAt", FieldValue.serverTimestamp())
            }
            if (!snap.exists()) {
                val createPayload = baseFields.toMutableMap().apply {
                    put("userId", uid)
                    put("createdAt", FieldValue.serverTimestamp())
                }
                docRef.set(createPayload).await()
            } else {
                docRef.update(baseFields).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun joinHostByPin(pin: String): Result<PairedHostRecord> {
        val cleanPin = normalizePin(pin)
        if (!isValidPin(cleanPin)) {
            return Result.failure(IllegalArgumentException("INVALID_PIN"))
        }
        val pinHash = hashPairingPin(cleanPin)
        val linkPath = "pairLinks/$pinHash"
        return try {
            val myUid = requireUserId()
            val linkRef = db.collection("pairLinks").document(pinHash)

            val linkRecord = db.runTransaction { tx ->
                val snap = tx.get(linkRef)
                if (!snap.exists()) {
                    throw IllegalStateException("PIN_NOT_FOUND")
                }
                val ownerUid = snap.getString("ownerUid").orEmpty()
                val active = snap.getBoolean("active") ?: false
                if (!active) {
                    throw IllegalStateException("PIN_INACTIVE")
                }
                val ownerName = snap.getString("ownerName").orEmpty().ifBlank { "DroidLink Host" }
                val ownerEmail = snap.getString("ownerEmail")
                val existingControllers = (snap.get("controllerUids") as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?: emptyList()

                if (ownerUid != myUid && myUid !in existingControllers) {
                    if (existingControllers.size >= 20) {
                        throw IllegalStateException("PAIR_LIMIT_REACHED")
                    }
                    val updated = existingControllers + myUid
                    tx.update(
                        linkRef,
                        mapOf(
                            "controllerUids" to updated,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                PairLinkRecord(
                    id = pinHash,
                    ownerUid = ownerUid,
                    ownerEmail = ownerEmail,
                    ownerName = ownerName,
                    pinHash = pinHash,
                    controllerUids = existingControllers,
                    active = true
                )
            }.await()

            val safeHostUid = sanitizeDocId(linkRecord.ownerUid, "host")
            val savedRef = db.collection("users")
                .document(myUid)
                .collection("pairedHosts")
                .document(safeHostUid)
            val savedSnap = savedRef.get().await()
            val cleanHostName = linkRecord.ownerName.trim().ifBlank { "DroidLink Host" }.take(80)
            val cleanHostEmail = linkRecord.ownerEmail.orEmpty().trim().take(160)

            if (!savedSnap.exists()) {
                val createMap = buildMap<String, Any> {
                    put("userId", myUid)
                    put("hostUid", safeHostUid)
                    put("hostName", cleanHostName)
                    if (cleanHostEmail.isNotBlank()) put("hostEmail", cleanHostEmail)
                    put("pinHash", pinHash)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                savedRef.set(createMap).await()
            } else {
                val updateMap = buildMap<String, Any> {
                    put("hostName", cleanHostName)
                    if (cleanHostEmail.isNotBlank()) put("hostEmail", cleanHostEmail)
                    put("pinHash", pinHash)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                savedRef.update(updateMap).await()
            }

            Result.success(
                PairedHostRecord(
                    id = safeHostUid,
                    userId = myUid,
                    hostUid = safeHostUid,
                    hostEmail = cleanHostEmail.ifBlank { null },
                    hostName = cleanHostName,
                    pinHash = pinHash
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, linkPath)
            Result.failure(e)
        }
    }

    suspend fun removePairedHost(hostUid: String): Result<Unit> {
        val safeHostUid = sanitizeDocId(hostUid, "host")
        var docPath = "users/${currentUserId() ?: "unauth"}/pairedHosts/$safeHostUid"
        return try {
            val myUid = requireUserId()
            val ref = db.collection("users").document(myUid).collection("pairedHosts").document(safeHostUid)
            docPath = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    fun observePairedHosts(myUid: String): Flow<List<PairedHostRecord>> = flow {
        val uid = requireUserId()
        check(uid == myUid) { "Authenticated user mismatch" }
        val path = "users/$uid/pairedHosts"
        emitAll(
            db.collection("users").document(uid).collection("pairedHosts")
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        PairedHostRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeHostDevices(hostUid: String, myUid: String): Flow<List<CloudDeviceRecord>> = flow {
        val uid = requireUserId()
        check(uid == myUid) { "Authenticated user mismatch" }
        val safeHostUid = sanitizeDocId(hostUid, "host")
        val path = "users/$safeHostUid/devices"
        val query = if (safeHostUid == uid) {
            db.collection("users").document(safeHostUid).collection("devices")
        } else {
            db.collection("users").document(safeHostUid).collection("devices")
                .whereArrayContains("controllerUids", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(
                        CloudDeviceRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun sendDirectCommand(
        hostUid: String,
        pinHash: String,
        deviceId: String,
        type: String,
        commandText: String = ""
    ): Result<String> {
        val safeHostUid = sanitizeDocId(hostUid, "host")
        val safeDeviceId = sanitizeDocId(deviceId.ifBlank { "ALL" }, "ALL")
        val cmdId = "cmd_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val docPath = "users/$safeHostUid/commands/$cmdId"
        return try {
            val myUid = requireUserId()
            val cleanType = type.trim().take(64).ifBlank { "status" }
            val cleanCmdText = commandText.trim().take(400)
            val cleanPinHash = if (safeHostUid == myUid) "" else pinHash.trim().lowercase()
            val cleanEmail = currentUserEmail().trim().take(160)

            val payload = buildMap<String, Any> {
                put("hostUid", safeHostUid)
                put("senderUid", myUid)
                if (cleanEmail.isNotBlank()) put("senderEmail", cleanEmail)
                put("deviceId", safeDeviceId)
                if (cleanPinHash.isNotBlank()) put("pinHash", cleanPinHash)
                put("type", cleanType)
                if (cleanCmdText.isNotBlank()) put("commandText", cleanCmdText)
                put("status", "PENDING")
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            db.collection("users").document(safeHostUid).collection("commands").document(cmdId)
                .set(payload)
                .await()
            Result.success(cmdId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    fun observePendingCommands(hostUid: String): Flow<List<DirectCommandRecord>> = flow {
        val uid = requireUserId()
        check(uid == hostUid) { "Only host owner can listen to pending commands." }
        val path = "users/$uid/commands"
        emitAll(
            db.collection("users").document(uid).collection("commands")
                .whereEqualTo("status", "PENDING")
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        DirectCommandRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeSentCommands(hostUid: String, myUid: String): Flow<List<DirectCommandRecord>> = flow {
        val uid = requireUserId()
        check(uid == myUid) { "Authenticated user mismatch" }
        val safeHostUid = sanitizeDocId(hostUid, "host")
        val path = "users/$safeHostUid/commands"
        val query = if (safeHostUid == uid) {
            db.collection("users").document(safeHostUid).collection("commands")
        } else {
            db.collection("users").document(safeHostUid).collection("commands")
                .whereEqualTo("senderUid", uid)
        }
        emitAll(
            query.snapshots()
                .map { snap ->
                    snap.toObjects(
                        DirectCommandRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: it.createdAt?.seconds ?: 0L }
                        .take(25)
                }
                .catch { error ->
                    logFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun completeCommand(
        hostUid: String,
        cmdId: String,
        ok: Boolean,
        result: String
    ): Result<Unit> {
        val safeCmdId = sanitizeDocId(cmdId, "cmd")
        val docPath = "users/$hostUid/commands/$safeCmdId"
        return try {
            val uid = requireUserId()
            check(uid == hostUid) { "Only host owner can complete commands." }
            db.collection("users").document(uid).collection("commands").document(safeCmdId)
                .update(
                    mapOf(
                        "status" to if (ok) "DONE" else "FAILED",
                        "result" to result.trim().take(1500),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun pushLiveFrame(
        deviceId: String,
        channel: String,
        frameBase64: String,
        width: Int,
        height: Int,
        seq: Long,
        ts: Long,
        lens: String = "",
        source: String = "",
        active: Boolean = true
    ): Result<Unit> {
        val safeChannel = when (channel) {
            "camera" -> "camera"
            "mic" -> "mic"
            else -> "screen"
        }
        val safeDeviceId = sanitizeDocId(deviceId, "dl")
        val docPath = "users/${currentUserId() ?: "unauth"}/devices/$safeDeviceId/live/$safeChannel"
        return try {
            val uid = requireUserId()
            val safeB64 = if (frameBase64.length <= 350_000) frameBase64 else return Result.failure(
                IllegalArgumentException("Frame payload exceeds limit")
            )
            val payload = mapOf<String, Any>(
                "channel" to safeChannel,
                "frameBase64" to safeB64,
                "width" to width.coerceIn(0, 4096).toLong(),
                "height" to height.coerceIn(0, 48000).toLong(),
                "seq" to seq.coerceAtLeast(0L),
                "ts" to ts.coerceAtLeast(0L),
                "lens" to lens.trim().take(16),
                "source" to source.trim().take(40),
                "active" to active,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users")
                .document(uid)
                .collection("devices")
                .document(safeDeviceId)
                .collection("live")
                .document(safeChannel)
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    fun observeLiveFrame(
        hostUid: String,
        deviceId: String,
        channel: String,
        myUid: String
    ): Flow<DirectLiveFrameRecord?> = flow {
        val uid = requireUserId()
        check(uid == myUid) { "Authenticated user mismatch" }
        val safeHostUid = sanitizeDocId(hostUid, "host")
        val safeDeviceId = sanitizeDocId(deviceId, "dl")
        val safeChannel = when (channel) {
            "camera" -> "camera"
            "mic" -> "mic"
            else -> "screen"
        }
        val path = "users/$safeHostUid/devices/$safeDeviceId/live/$safeChannel"
        emitAll(
            db.collection("users")
                .document(safeHostUid)
                .collection("devices")
                .document(safeDeviceId)
                .collection("live")
                .document(safeChannel)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(
                        DirectLiveFrameRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logFlowError(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    suspend fun pushAlert(
        deviceId: String,
        category: String,
        severity: String,
        title: String,
        message: String,
        ts: Long = System.currentTimeMillis()
    ): Result<Unit> {
        val safeDeviceId = sanitizeDocId(deviceId, "dl")
        val alertId = "al_${ts}_${UUID.randomUUID().toString().replace("-", "").take(6)}"
        val safeCategory = if (category in setOf("sim", "geofence", "battery", "emi", "siren", "system")) category else "system"
        val safeSeverity = if (severity in setOf("info", "warning", "critical")) severity else "info"
        val docPath = "users/${currentUserId() ?: "unauth"}/devices/$safeDeviceId/alerts/$alertId"
        return try {
            val uid = requireUserId()
            val payload = mapOf<String, Any>(
                "category" to safeCategory,
                "severity" to safeSeverity,
                "title" to title.trim().ifBlank { "Alert" }.take(80),
                "message" to message.trim().ifBlank { "Host status changed." }.take(300),
                "ts" to ts.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users")
                .document(uid)
                .collection("devices")
                .document(safeDeviceId)
                .collection("alerts")
                .document(alertId)
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    fun observeAlerts(
        hostUid: String,
        deviceId: String,
        myUid: String
    ): Flow<List<DirectAlertRecord>> = flow {
        val uid = requireUserId()
        check(uid == myUid) { "Authenticated user mismatch" }
        val safeHostUid = sanitizeDocId(hostUid, "host")
        val safeDeviceId = sanitizeDocId(deviceId, "dl")
        val path = "users/$safeHostUid/devices/$safeDeviceId/alerts"
        emitAll(
            db.collection("users")
                .document(safeHostUid)
                .collection("devices")
                .document(safeDeviceId)
                .collection("alerts")
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        DirectAlertRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.ts }.take(30)
                }
                .catch { error ->
                    logFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    suspend fun clearAlerts(deviceId: String): Result<Unit> {
        val safeDeviceId = sanitizeDocId(deviceId, "dl")
        val docPath = "users/${currentUserId() ?: "unauth"}/devices/$safeDeviceId/alerts"
        return try {
            val uid = requireUserId()
            val col = db.collection("users").document(uid)
                .collection("devices").document(safeDeviceId)
                .collection("alerts")
            val snap = col.get().await()
            for (doc in snap.documents) {
                runCatching { doc.reference.delete().await() }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private fun logFlowError(
        error: Throwable,
        op: OperationType,
        path: String,
        expectedUid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth?.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
    }
}
