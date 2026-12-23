package com.example.data.remote

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Lightweight direct Wi-Fi / Hotspot LAN client for ultra-smooth live viewing,
 * instant touch gestures, recording playback URLs, and full binary file downloads.
 * Automatically falls back to Firestore Direct Mode whenever LAN is unreachable.
 */
object DirectLanFastClient {

    data class LanSession(
        val baseUrl: String,
        val token: String,
        val transport: String = "LAN",
        val latencyMs: Long = 0L
    )

    private fun normalizeBaseUrl(rawIpOrUrl: String, port: Int = 8080): String {
        val trimmed = rawIpOrUrl.trim().trimEnd('/')
        if (trimmed.isBlank() || trimmed == "0.0.0.0") return ""
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.contains(":") -> "http://$trimmed"
            else -> "http://$trimmed:$port"
        }
    }

    suspend fun authenticateByPin(
        hostIpOrUrl: String,
        pin: String,
        port: Int = 8080,
        timeoutMs: Int = 900,
        transport: String = "LAN"
    ): LanSession? = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(hostIpOrUrl, port)
        val cleanPin = pin.filter { it.isDigit() }
        if (baseUrl.isBlank() || cleanPin.length < 4) return@withContext null
        var conn: HttpURLConnection? = null
        val startNs = System.nanoTime()
        try {
            conn = (URL("$baseUrl/api/auth/pin").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs + 500
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val body = JSONObject().put("pin", cleanPin).toString().toByteArray(Charsets.UTF_8)
            conn.outputStream.use { it.write(body) }
            if (conn.responseCode !in 200..299) return@withContext null
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(text)
            val token = json.optString("token", "").trim()
            val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            if (token.isBlank()) null else LanSession(
                baseUrl = baseUrl,
                token = token,
                transport = transport,
                latencyMs = rttMs
            )
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun fetchFrameTimed(
        session: LanSession,
        isScreen: Boolean,
        highQuality: Boolean = false
    ): Pair<ByteArray, Long>? = withContext(Dispatchers.IO) {
        val path = if (isScreen) {
            if (highQuality) "/api/screen/frame?hq=1" else "/api/screen/frame"
        } else {
            "/api/camera/snapshot"
        }
        var conn: HttpURLConnection? = null
        val startNs = System.nanoTime()
        try {
            conn = (URL("${session.baseUrl}$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 700
                readTimeout = 1400
                setRequestProperty("Authorization", "Bearer ${session.token}")
                setRequestProperty("Cache-Control", "no-store")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val bytes = conn.inputStream.use { it.readBytes() }
            val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            if (bytes.size > 64) bytes to rttMs else null
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun pingLatencyMs(session: LanSession, timeoutMs: Int = 900): Long? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        val startNs = System.nanoTime()
        try {
            conn = (URL("${session.baseUrl}/api/status").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs + 300
                setRequestProperty("Authorization", "Bearer ${session.token}")
                setRequestProperty("Cache-Control", "no-store")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            conn.inputStream.use { it.read() }
            ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun fetchFrame(
        session: LanSession,
        isScreen: Boolean,
        highQuality: Boolean = false
    ): ByteArray? = withContext(Dispatchers.IO) {
        val path = if (isScreen) {
            if (highQuality) "/api/screen/frame?hq=1" else "/api/screen/frame"
        } else {
            "/api/camera/snapshot"
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("${session.baseUrl}$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 700
                readTimeout = 1400
                setRequestProperty("Authorization", "Bearer ${session.token}")
                setRequestProperty("Cache-Control", "no-store")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size > 64) bytes else null
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun sendTap(session: LanSession, normX: Float, normY: Float): Boolean =
        postJson(
            session = session,
            path = "/api/control/tap",
            payload = JSONObject()
                .put("x", normX.coerceIn(0f, 1f).toDouble())
                .put("y", normY.coerceIn(0f, 1f).toDouble())
        )

    suspend fun sendSwipe(
        session: LanSession,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long = 280L
    ): Boolean = postJson(
        session = session,
        path = "/api/control/swipe",
        payload = JSONObject()
            .put("x1", x1.coerceIn(0f, 1f).toDouble())
            .put("y1", y1.coerceIn(0f, 1f).toDouble())
            .put("x2", x2.coerceIn(0f, 1f).toDouble())
            .put("y2", y2.coerceIn(0f, 1f).toDouble())
            .put("durationMs", durationMs.coerceIn(80L, 1200L))
    )

    fun buildRecordingAudioUrl(session: LanSession, recordingId: String): String {
        val encId = URLEncoder.encode(recordingId, "UTF-8")
        val encTok = URLEncoder.encode(session.token, "UTF-8")
        return "${session.baseUrl}/api/recordings/$encId/audio?token=$encTok"
    }

    suspend fun downloadFileToDownloads(
        context: Context,
        session: LanSession,
        treeUri: String,
        docId: String,
        fileName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val encTree = URLEncoder.encode(treeUri, "UTF-8")
            val encDoc = URLEncoder.encode(docId, "UTF-8")
            val url = "${session.baseUrl}/api/files/download?treeUri=$encTree&docId=$encDoc"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 15_000
                setRequestProperty("Authorization", "Bearer ${session.token}")
            }
            try {
                if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
                val mime = conn.contentType?.substringBefore(';')?.ifBlank { "application/octet-stream" }
                    ?: "application/octet-stream"
                val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "droidlink_file" }
                val bytes = conn.inputStream.use { it.readBytes() }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, mime)
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DroidLink")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("MediaStore Downloads insert failed")
                    resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Stream unavailable")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "Downloads/DroidLink/$safeName"
                } else {
                    val dir = File(
                        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
                        "DroidLink"
                    ).apply { mkdirs() }
                    val out = File(dir, safeName)
                    FileOutputStream(out).use { it.write(bytes) }
                    "DroidLink/$safeName"
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    private suspend fun postJson(
        session: LanSession,
        path: String,
        payload: JSONObject
    ): Boolean = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("${session.baseUrl}$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 900
                readTimeout = 1500
                doOutput = true
                setRequestProperty("Authorization", "Bearer ${session.token}")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            conn.responseCode in 200..299
        } catch (_: Throwable) {
            false
        } finally {
            conn?.disconnect()
        }
    }
}
