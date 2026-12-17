package com.example.ui

import com.example.data.model.CallMode
import com.example.data.model.CallRecordingEntity
import com.example.data.model.SyncStatus
import java.util.Calendar
import java.util.Locale

enum class RecordingSortOrder {
    DATE_DESC,
    DATE_ASC,
    DURATION_DESC,
    DURATION_ASC,
    PHONE_MATCH
}

enum class RecordingDateFilter {
    ALL,
    TODAY,
    LAST_7_DAYS,
    LAST_30_DAYS
}

object RecordingFilterEngine {

    fun normalizeDigits(raw: String): String = raw.filter { it.isDigit() }

    fun phoneMatchScore(recording: CallRecordingEntity, rawQuery: String): Int {
        val query = rawQuery.trim().lowercase(Locale.ROOT)
        if (query.isEmpty()) return 0
        val queryDigits = normalizeDigits(query)
        val strippedQueryDigits = if (queryDigits.startsWith("0") && queryDigits.length >= 4) {
            queryDigits.trimStart('0')
        } else {
            ""
        }

        val candidates = listOf(recording.phoneNumber, recording.localPhoneNumber)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        var best = 0
        for (raw in candidates) {
            val lower = raw.lowercase(Locale.ROOT)
            val digits = normalizeDigits(raw)
            val score = when {
                lower == query -> 5
                queryDigits.length >= 3 && digits == queryDigits -> 5
                strippedQueryDigits.length >= 3 && digits.endsWith(strippedQueryDigits) -> 4
                lower.startsWith(query) -> 4
                queryDigits.length >= 3 && digits.startsWith(queryDigits) -> 4
                lower.contains(query) -> 3
                queryDigits.isNotEmpty() && digits.contains(queryDigits) -> 2
                strippedQueryDigits.length >= 3 && digits.contains(strippedQueryDigits) -> 1
                else -> 0
            }
            if (score > best) best = score
        }
        return best
    }

    fun matchesDateRange(
        createdAtMs: Long,
        dateFilter: RecordingDateFilter,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        return when (dateFilter) {
            RecordingDateFilter.ALL -> true
            RecordingDateFilter.TODAY -> {
                val cal = Calendar.getInstance().apply {
                    timeInMillis = nowMs
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                createdAtMs >= cal.timeInMillis
            }
            RecordingDateFilter.LAST_7_DAYS -> createdAtMs >= (nowMs - 7L * 24L * 60L * 60L * 1000L)
            RecordingDateFilter.LAST_30_DAYS -> createdAtMs >= (nowMs - 30L * 24L * 60L * 60L * 1000L)
        }
    }

    fun filterAndSort(
        recordings: List<CallRecordingEntity>,
        selectedFilter: RecordingFilter = RecordingFilter.ALL,
        selectedMinDuration: MinDurationFilter = MinDurationFilter.ALL,
        selectedDateFilter: RecordingDateFilter = RecordingDateFilter.ALL,
        sortOrder: RecordingSortOrder = RecordingSortOrder.DATE_DESC,
        searchQuery: String = "",
        phoneNumberOnly: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): List<CallRecordingEntity> {
        val byMode = when (selectedFilter) {
            RecordingFilter.ALL -> recordings
            RecordingFilter.OFFLINE_GSM -> recordings.filter { it.callMode == CallMode.OFFLINE_GSM.name }
            RecordingFilter.ONLINE_VOIP -> recordings.filter { it.callMode == CallMode.ONLINE_VOIP.name }
            RecordingFilter.PENDING -> recordings.filter {
                it.syncStatus == SyncStatus.PENDING.name || it.syncStatus == SyncStatus.FAILED.name
            }
            RecordingFilter.SYNCED -> recordings.filter { it.syncStatus == SyncStatus.SYNCED.name }
        }

        val byDate = if (selectedDateFilter == RecordingDateFilter.ALL) {
            byMode
        } else {
            byMode.filter { matchesDateRange(it.createdAt, selectedDateFilter, nowMs) }
        }

        val minMs = selectedMinDuration.minDurationMs
        val byDuration = if (minMs > 0L) {
            byDate.filter { it.durationMs > minMs }
        } else {
            byDate
        }

        val query = searchQuery.trim().lowercase(Locale.ROOT)
        val byQuery = if (query.isEmpty()) {
            byDuration
        } else {
            byDuration.filter { rec ->
                val phoneScore = phoneMatchScore(rec, query)
                if (phoneNumberOnly) {
                    phoneScore > 0
                } else {
                    phoneScore > 0 ||
                        rec.title.lowercase(Locale.ROOT).contains(query) ||
                        rec.callMode.lowercase(Locale.ROOT).contains(query) ||
                        rec.locationLabel.lowercase(Locale.ROOT).contains(query) ||
                        rec.tagList().any { it.lowercase(Locale.ROOT).contains(query) } ||
                        rec.notes.lowercase(Locale.ROOT).contains(query)
                }
            }
        }

        return when (sortOrder) {
            RecordingSortOrder.DATE_DESC -> byQuery.sortedWith(
                compareByDescending<CallRecordingEntity> { it.createdAt }.thenByDescending { it.id }
            )
            RecordingSortOrder.DATE_ASC -> byQuery.sortedWith(
                compareBy<CallRecordingEntity> { it.createdAt }.thenBy { it.id }
            )
            RecordingSortOrder.DURATION_DESC -> byQuery.sortedWith(
                compareByDescending<CallRecordingEntity> { it.durationMs }.thenByDescending { it.createdAt }
            )
            RecordingSortOrder.DURATION_ASC -> byQuery.sortedWith(
                compareBy<CallRecordingEntity> { it.durationMs }.thenByDescending { it.createdAt }
            )
            RecordingSortOrder.PHONE_MATCH -> byQuery.sortedWith(
                compareByDescending<CallRecordingEntity> {
                    if (query.isNotEmpty()) phoneMatchScore(it, query) else 0
                }.thenBy { rec ->
                    val primary = rec.phoneNumber.trim().ifBlank { rec.localPhoneNumber.trim() }
                    if (primary.isEmpty()) 1 else 0
                }.thenBy { rec ->
                    val primary = rec.phoneNumber.trim().ifBlank { rec.localPhoneNumber.trim() }
                    normalizeDigits(primary).ifEmpty { primary.lowercase(Locale.ROOT) }
                }.thenByDescending { it.createdAt }
            )
        }
    }
}
