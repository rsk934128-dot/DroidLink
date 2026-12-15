package com.example.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.data.local.CallRecordingDao
import com.example.data.model.CallRecordingEntity
import com.example.data.model.SyncStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

sealed class UploadResult {
    data class Success(val remoteUrl: String?, val responseCode: Int) : UploadResult()
    data class Failure(val reason: String) : UploadResult()
}

class WebsiteSyncManager(
    private val context: Context,
    private val dao: CallRecordingDao
) {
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

    suspend fun uploadRecording(
        recording: CallRecordingEntity,
        websiteUrl: String,
        token: String,
        accountEmail: String = "",
        deviceId: String = "",
        deviceName: String = ""
    ): UploadResult = withContext(Dispatchers.IO) {
        if (websiteUrl.isBlank()) {
            val updated = recording.copy(
                syncStatus = SyncStatus.PENDING.name,
                errorMessage = "Website upload URL not configured (available on Local Web Portal)"
            )
            dao.update(updated)
            return@withContext UploadResult.Failure("Website upload URL not configured")
        }

        if (!isNetworkAvailable()) {
            dao.update(
                recording.copy(
                    syncStatus = SyncStatus.PENDING.name,
                    errorMessage = "Offline — queued for automatic upload"
                )
            )
            return@withContext UploadResult.Failure("No active internet connection")
        }

        val audioFile = File(recording.filePath)
        if (!audioFile.exists() || audioFile.length() == 0L) {
            dao.update(
                recording.copy(
                    syncStatus = SyncStatus.FAILED.name,
                    errorMessage = "Audio file missing or empty"
                )
            )
            return@withContext UploadResult.Failure("Audio file missing")
        }

        dao.update(recording.copy(syncStatus = SyncStatus.UPLOADING.name, errorMessage = null))

        return@withContext try {
            val metadataJson = JSONObject().apply {
                put("id", recording.id)
                put("title", recording.title)
                put("phoneNumber", recording.phoneNumber)
                put("localPhoneNumber", recording.localPhoneNumber)
                if (recording.gpsLat != null && recording.gpsLon != null) {
                    put("gpsLat", recording.gpsLat)
                    put("gpsLon", recording.gpsLon)
                }
                if (recording.gpsAccuracyMeters != null) {
                    put("gpsAccuracyMeters", recording.gpsAccuracyMeters.toDouble())
                }
                if (recording.gpsProvider.isNotBlank()) put("gpsProvider", recording.gpsProvider)
                if (recording.locationLabel.isNotBlank()) put("locationLabel", recording.locationLabel)
                if (recording.capturedAtLocationMs > 0L) put("capturedAtLocationMs", recording.capturedAtLocationMs)
                put("callMode", recording.callMode)
                put("durationMs", recording.durationMs)
                put("fileSizeBytes", audioFile.length())
                put("createdAt", recording.createdAt)
                val tagList = recording.tagList()
                if (tagList.isNotEmpty()) {
                    put("tags", org.json.JSONArray(tagList))
                }
                if (recording.notes.isNotBlank()) {
                    put("notes", recording.notes)
                }
                if (deviceId.isNotBlank()) put("deviceId", deviceId)
                if (deviceName.isNotBlank()) put("deviceName", deviceName)
            }.toString()

            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("metadata", metadataJson)
                .addFormDataPart("callMode", recording.callMode)
                .addFormDataPart("phoneNumber", recording.phoneNumber)
                .addFormDataPart("durationMs", recording.durationMs.toString())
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
                    if (accountEmail.isNotBlank()) header("X-DroidLink-Email", accountEmail)
                    if (deviceId.isNotBlank()) header("X-DroidLink-Device-Id", deviceId)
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
                        recording.copy(
                            syncStatus = SyncStatus.SYNCED.name,
                            remoteUrl = parsedUrl ?: websiteUrl,
                            errorMessage = null
                        )
                    )
                    UploadResult.Success(parsedUrl ?: websiteUrl, response.code)
                } else {
                    val msg = "HTTP ${response.code}: ${rawBody.take(120).ifBlank { response.message }}"
                    dao.update(
                        recording.copy(
                            syncStatus = SyncStatus.FAILED.name,
                            errorMessage = msg,
                            retryCount = recording.retryCount + 1
                        )
                    )
                    UploadResult.Failure(msg)
                }
            }
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: "Network upload failed"
            dao.update(
                recording.copy(
                    syncStatus = SyncStatus.FAILED.name,
                    errorMessage = msg,
                    retryCount = recording.retryCount + 1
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
        deviceName: String = ""
    ): Int {
        if (websiteUrl.isBlank() || !isNetworkAvailable()) return 0
        val pending = dao.getPendingOrFailed()
        var syncedCount = 0
        for (item in pending) {
            if (uploadRecording(item, websiteUrl, token, accountEmail, deviceId, deviceName) is UploadResult.Success) {
                syncedCount++
            }
        }
        return syncedCount
    }

    private fun transportKey(cm: ConnectivityManager?, network: Network?): String {
        if (cm == null || network == null) return "none"
        val caps = cm.getNetworkCapabilities(network) ?: return "${network}:unknown"
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "eth"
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
