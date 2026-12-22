package com.example.data.remote

import org.json.JSONObject

/**
 * Parses compact JSON responses returned by DirectHostToolHandlers inside DirectCommandRecord.result
 * into typed UI models for Direct Mode tools.
 */
internal object DirectCommandResultParser {

    fun parseVolume(raw: String?): DirectVolumeSnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val j = JSONObject(raw)
            if (!j.has("master") && !j.has("media")) null
            else DirectVolumeSnapshot(
                masterPercent = j.optInt("master", 50).coerceIn(0, 100),
                mediaPercent = j.optInt("media", 50).coerceIn(0, 100),
                notificationPercent = j.optInt("notification", 50).coerceIn(0, 100)
            )
        }.getOrNull()
    }

    fun parseApps(raw: String?): List<DirectAppItem>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("apps") ?: return null
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val pkg = o.optString("p").trim()
                    if (pkg.isBlank()) continue
                    add(DirectAppItem(label = o.optString("l", pkg).trim(), packageName = pkg))
                }
            }
        }.getOrNull()
    }

    fun parseFileRoots(raw: String?): List<DirectFileRoot>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("roots") ?: return null
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val tree = o.optString("t").trim()
                    if (tree.isBlank()) continue
                    add(
                        DirectFileRoot(
                            treeUri = tree,
                            docId = o.optString("d").trim(),
                            name = o.optString("n", "Folder").trim(),
                            writable = o.optBoolean("w", false)
                        )
                    )
                }
            }
        }.getOrNull()
    }

    fun parseFileItems(raw: String?): List<DirectFileItem>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("items") ?: return null
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val docId = o.optString("d").trim()
                    if (docId.isBlank()) continue
                    add(
                        DirectFileItem(
                            docId = docId,
                            name = o.optString("n", docId).trim(),
                            mimeType = o.optString("m").trim(),
                            isDir = o.optBoolean("dir", false),
                            sizeBytes = o.optLong("s", 0L).coerceAtLeast(0L)
                        )
                    )
                }
            }
        }.getOrNull()
    }

    fun parseRecordings(raw: String?): List<DirectRecordingItem>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("recordings") ?: return null
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isBlank()) continue
                    add(
                        DirectRecordingItem(
                            id = id,
                            title = o.optString("t", "Recording").trim(),
                            callMode = o.optString("m", "OFFLINE_GSM").trim(),
                            durationMs = o.optLong("dur", 0L).coerceAtLeast(0L),
                            fileSizeBytes = o.optLong("s", 0L).coerceAtLeast(0L)
                        )
                    )
                }
            }
        }.getOrNull()
    }

    fun parseMacros(raw: String?): List<DirectMacroItem>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("macros") ?: return null
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isBlank()) continue
                    val cmdsArr = o.optJSONArray("c")
                    val cmds = buildList {
                        if (cmdsArr != null) {
                            for (j in 0 until cmdsArr.length()) {
                                val c = cmdsArr.optString(j).trim()
                                if (c.isNotBlank()) add(c)
                            }
                        }
                    }
                    add(
                        DirectMacroItem(
                            id = id,
                            name = o.optString("n", "Macro").trim(),
                            commands = cmds
                        )
                    )
                }
            }
        }.getOrNull()
    }

    fun parseEmi(raw: String?): DirectEmiSnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val j = JSONObject(raw)
            if (!j.has("status") && !j.has("locked")) null
            else DirectEmiSnapshot(
                enabled = j.optBoolean("enabled", false),
                locked = j.optBoolean("locked", false),
                status = j.optString("status", "INACTIVE"),
                customerName = j.optString("customerName", ""),
                dueDate = j.optString("dueDate", ""),
                dueAmount = j.optString("dueAmount", "")
            )
        }.getOrNull()
    }
}
