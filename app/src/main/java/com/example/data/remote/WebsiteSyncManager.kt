package com.example.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.data.local.CallRecordingDao
import com.example.data.model.CallRecordingEntity
import com.example.data.model.SyncStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed class UploadResult {
    data class Success(val remoteUrl: String?, val responseCode: Int) : UploadResult()
    data class Failure(val reason: String) : UploadResult()
}

class WebsiteSyncManager(
    private val context: Context,
    private val dao: CallRecordingDao
) {
    private val syncMutex = Mutex()

    private val client: OkHttpClient by lazy {
        CloudHttpClient.fallbackDohClient.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    fun isNetworkAvailable(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching false
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    suspend fun testEndpoint(url: String, token: String): Result<String> = withContext(Dispatchers.IO) {
        if (url.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Website URL is empty"))
        }
        return@withContext try {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("X-DroidLink-Probe", "1")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                Result.success("HTTP ${response.code} ${response.message}")
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun recoverStuckRecordings(isCurrentlyRecording: Boolean, nowMs: Long = System.currentTimeMillis()): Int =
        withContext(Dispatchers.IO) {
            var recovered = 0
            // Reset stale UPLOADING entries only when not actively uploading (callers should hold syncMutex or be at startup)
            val pendingOrUploading = dao.getPendingOrFailed()
            for (row in pendingOrUploading) {
                if (row.syncStatus == SyncStatus.UPLOADING.name) {
                    dao.update(
                        row.copy(
                            syncStatus = SyncStatus.PENDING.name,
                            errorMessage = row.errorMessage ?: "Queued for automatic upload"
                        )
                    )
                    recovered++
                }
            }
            if (!isCurrentlyRecording) {
                val stuck = dao.getStuckRecordingRows()
                for (row in stuck) {
                    if (nowMs - row.createdAt < 4_000L) continue
                    val file = File(row.filePath)
                    if (file.exists() && file.length() > 0L) {
                        val estimatedDuration = row.durationMs.takeIf { it > 0L }
                            ?: (file.lastModified() - row.createdAt).coerceAtLeast(1000L)
                        dao.update(
                            row.copy(
                                syncStatus = SyncStatus.PENDING.name,
                                fileSizeBytes = file.length(),
                                durationMs = estimatedDuration,
                                errorMessage = "Recovered offline recording — queued for upload"
                            )
                        )
                        recovered++
                    } else if (nowMs - row.createdAt > 120_000L) {
                        dao.update(
                            row.copy(
                                syncStatus = SyncStatus.FAILED.name,
                                errorMessage = "Audio file missing or empty"
                            )
                        )
                    }
                }
            }
            recovered
        }

    suspend fun uploadRecording(
        recording: CallRecordingEntity,
        websiteUrl: String,
        token: String,
        accountEmail: String = "",
        deviceId: String = "",
        deviceName: String = "",
        accountProof: String = ""
    ): UploadResult = syncMutex.withLock {
        uploadRecordingLocked(
            recording = recording,
            websiteUrl = websiteUrl,
            token = token,
            accountEmail = accountEmail,
            deviceId = deviceId,
            deviceName = deviceName,
            accountProof = accountProof
        )
    }

    private suspend fun uploadRecordingLocked(
        recording: CallRecordingEntity,
        websiteUrl: String,
        token: String,
        accountEmail: String = "",
        deviceId: String = "",
        deviceName: String = "",
        accountProof: String = ""
    ): UploadResult = withContext(Dispatchers.IO) {
        val current = dao.getById(recording.id) ?: recording
        if (current.syncStatus == SyncStatus.SYNCED.name) {
            return@withContext UploadResult.Success(current.remoteUrl, 200)
        }

        if (websiteUrl.isBlank()) {
            val updated = current.copy(
                syncStatus = SyncStatus.PENDING.name,
                errorMessage = "Website upload URL not configured (queued locally)"
            )
            dao.update(updated)
            return@withContext UploadResult.Failure("Website upload URL not configured")
        }

        if (!isNetworkAvailable()) {
            dao.update(
                current.copy(
                    syncStatus = SyncStatus.PENDING.name,
                    errorMessage = "Offline — queued for automatic upload"
                )
            )
            return@withContext UploadResult.Failure("No active internet connection")
        }

        val audioFile = File(current.filePath)
        if (!audioFile.exists() || audioFile.length() == 0L) {
            dao.update(
                current.copy(
                    syncStatus = SyncStatus.FAILED.name,
                    errorMessage = "Audio file missing or empty"
                )
            )
            return@withContext UploadResult.Failure("Audio file missing")
        }

        dao.update(current.copy(syncStatus = SyncStatus.UPLOADING.name, errorMessage = null))

        return@withContext try {
            val metadataJson = JSONObject().apply {
                put("id", current.id)
                put("title", current.title)
                put("phoneNumber", current.phoneNumber)
                put("localPhoneNumber", current.localPhoneNumber)
                if (current.gpsLat != null && current.gpsLon != null) {
                    put("gpsLat", current.gpsLat)
                    put("gpsLon", current.gpsLon)
                }
                if (current.gpsAccuracyMeters != null) {
                    put("gpsAccuracyMeters", current.gpsAccuracyMeters.toDouble())
                }
                if (current.gpsProvider.isNotBlank()) put("gpsProvider", current.gpsProvider)
                if (current.locationLabel.isNotBlank()) put("locationLabel", current.locationLabel)
                if (current.capturedAtLocationMs > 0L) put("capturedAtLocationMs", current.capturedAtLocationMs)
                put("callMode", current.callMode)
                put("durationMs", current.durationMs)
                put("fileSizeBytes", audioFile.length())
                put("createdAt", current.createdAt)
                val tagList = current.tagList()
                if (tagList.isNotEmpty()) {
                    put("tags", org.json.JSONArray(tagList))
                }
                if (current.notes.isNotBlank()) {
                    put("notes", current.notes)
                }
                if (deviceId.isNotBlank()) put("deviceId", deviceId)
                if (deviceName.isNotBlank()) put("deviceName", deviceName)
            }.toString()

            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("metadata", metadataJson)
                .addFormDataPart("callMode", current.callMode)
                .addFormDataPart("phoneNumber", current.phoneNumber)
                .addFormDataPart("durationMs", current.durationMs.toString())
                .addFormDataPart(
                    "audio",
                    audioFile.name,
                    audioFile.asRequestBody("audio/mp4".toMediaType())
                )
                .build()

            val request = Request.Builder()
                .url(websiteUrl)
                .header("Authorization", "Bearer $token")
                .apply {
                    if (accountEmail.isNotBlank()) header("X-DroidLink-Email", accountEmail.trim().lowercase())
                    if (deviceId.isNotBlank()) header("X-DroidLink-Device-Id", deviceId)
                    if (accountProof.isNotBlank()) header("X-DroidLink-Account-Proof", accountProof.trim())
                }
                .post(body)
                .build()

            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val parsedUrl = try {
                        JSONObject(rawBody).optString("url").takeIf { it.isNotBlank() }
                    } catch (_: Exception) {
                        null
                    }
                    dao.update(
                        current.copy(
                            syncStatus = SyncStatus.SYNCED.name,
                            fileSizeBytes = audioFile.length(),
                            remoteUrl = parsedUrl ?: websiteUrl,
                            errorMessage = null
                        )
                    )
                    UploadResult.Success(parsedUrl ?: websiteUrl, response.code)
                } else {
                    val msg = "HTTP ${response.code}: ${rawBody.take(120).ifBlank { response.message }}"
                    val isRetryableServerErr = response.code >= 500 || response.code == 408 || response.code == 429
                    dao.update(
                        current.copy(
                            syncStatus = if (isRetryableServerErr) SyncStatus.PENDING.name else SyncStatus.FAILED.name,
                            errorMessage = if (isRetryableServerErr) "Server busy ($msg) — will retry" else msg,
                            retryCount = current.retryCount + 1
                        )
                    )
                    UploadResult.Failure(msg)
                }
            }
        } catch (e: IOException) {
            val msg = e.localizedMessage ?: "Network unavailable"
            dao.update(
                current.copy(
                    syncStatus = SyncStatus.PENDING.name,
                    errorMessage = "Waiting for internet ($msg) — queued for retry",
                    retryCount = current.retryCount + 1
                )
            )
            UploadResult.Failure(msg)
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: "Upload failed"
            dao.update(
                current.copy(
                    syncStatus = SyncStatus.FAILED.name,
                    errorMessage = msg,
                    retryCount = current.retryCount + 1
                )
            )
            UploadResult.Failure(msg)
        }
    }

    suspend fun syncPendingQueue(
        websiteUrl: String,
        token: String,
        accountEmail: String = "",
        deviceId: String = "",
        deviceName: String = "",
        accountProof: String = "",
        isCurrentlyRecording: Boolean = false
    ): Int = syncMutex.withLock {
        recoverStuckRecordings(isCurrentlyRecording = isCurrentlyRecording)
        if (websiteUrl.isBlank() || !isNetworkAvailable()) return@withLock 0
        val pending = dao.getPendingOrFailed()
        var syncedCount = 0
        for (item in pending) {
            if (item.syncStatus == SyncStatus.FAILED.name &&
                item.errorMessage == "Audio file missing or empty"
            ) {
                continue
            }
            if (!isNetworkAvailable()) break
            if (uploadRecordingLocked(
                    recording = item,
                    websiteUrl = websiteUrl,
                    token = token,
                    accountEmail = accountEmail,
                    deviceId = deviceId,
                    deviceName = deviceName,
                    accountProof = accountProof
                ) is UploadResult.Success
            ) {
                syncedCount++
            }
        }
        syncedCount
    }

    private fun transportKey(cm: ConnectivityManager?, network: Network?): String {
        if (cm == null || network == null) return "none"
        val caps = cm.getNetworkCapabilities(network) ?: return "${network}:unknown"
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "eth"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "bt"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            else -> "other"
        }
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return "${network}:$transport:$validated"
    }

    fun registerNetworkAutoSync(onNetworkAvailable: () -> Unit): ConnectivityManager.NetworkCallback {
        val cm = runCatching {
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        }.getOrNull()
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        var lastKey = transportKey(cm, cm?.activeNetwork)
        var pendingNotify: Runnable? = null

        fun scheduleNotify(nextKey: String, force: Boolean) {
            mainHandler.post {
                if (!force && nextKey == lastKey) return@post
                lastKey = nextKey
                pendingNotify?.let { mainHandler.removeCallbacks(it) }
                val task = Runnable { onNetworkAvailable() }
                pendingNotify = task
                mainHandler.postDelayed(task, 250L)
            }
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scheduleNotify(transportKey(cm, network), force = true)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val transport = when {
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "eth"
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "bt"
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
                    else -> "other"
                }
                val validated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                scheduleNotify("${network}:$transport:$validated", force = false)
            }

            override fun onLost(network: Network) {
                scheduleNotify("lost:${network}", force = true)
            }
        }
        runCatching {
            cm?.registerDefaultNetworkCallback(callback)
        }
        return callback
    }
}
