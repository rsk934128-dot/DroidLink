package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class CallMode {
    OFFLINE_GSM,
    ONLINE_VOIP,
    MANUAL_AUDIO
}

enum class SyncStatus {
    RECORDING,
    PENDING,
    UPLOADING,
    SYNCED,
    FAILED
}

@Entity(tableName = "call_recordings")
data class CallRecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val phoneNumber: String = "",
    val callMode: String = CallMode.OFFLINE_GSM.name,
    val filePath: String,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING.name,
    val remoteUrl: String? = null,
    val errorMessage: String? = null,
    val retryCount: Int = 0,
    val tags: String = "",
    val localPhoneNumber: String = "",
    val gpsLat: Double? = null,
    val gpsLon: Double? = null,
    val gpsAccuracyMeters: Float? = null,
    val gpsProvider: String = "",
    val locationLabel: String = "",
    val capturedAtLocationMs: Long = 0L,
    val notes: String = ""
) {
    fun tagList(): List<String> = decodeTags(tags)

    fun hasNotes(): Boolean = notes.isNotBlank()

    fun hasSavedLocation(): Boolean = gpsLat != null && gpsLon != null

    companion object {
        fun normalizeTags(raw: Iterable<String>): List<String> {
            val seen = LinkedHashSet<String>()
            val out = mutableListOf<String>()
            for (item in raw) {
                val clean = item
                    .replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(32)
                if (clean.isEmpty()) continue
                val key = clean.lowercase()
                if (seen.add(key)) {
                    out.add(clean)
                    if (out.size >= 12) break
                }
            }
            return out
        }

        fun decodeTags(raw: String?): List<String> {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return emptyList()
            if (trimmed.startsWith("[")) {
                val parsed = runCatching {
                    val arr = org.json.JSONArray(trimmed)
                    buildList {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                        }
                    }
                }.getOrNull()
                if (parsed != null) return normalizeTags(parsed)
            }
            return normalizeTags(trimmed.split(','))
        }

        fun encodeTags(tags: Iterable<String>): String {
            val clean = normalizeTags(tags)
            if (clean.isEmpty()) return ""
            val arr = org.json.JSONArray()
            clean.forEach { arr.put(it) }
            return arr.toString()
        }

        fun normalizeNotes(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            return raw
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]"), "")
                .trim()
                .take(4000)
        }
    }
}
