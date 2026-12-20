package com.example.service

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class AdminMacro(
    val id: String,
    val name: String,
    val commands: List<String>,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val hasSensitiveCommand: Boolean
        get() = commands.any { AdminCommandRunner.isSensitive(it) }
}

object AdminMacroStore {
    const val MAX_MACROS = 20
    const val MAX_COMMANDS_PER_MACRO = 6
    const val MAX_NAME_LEN = 40
    const val MAX_CMD_LEN = 120

    val STARTER_MACROS: List<AdminMacro> = listOf(
        AdminMacro(
            id = "preset_health",
            name = "Health Check",
            commands = listOf("status", "battery", "network", "dpm"),
            updatedAt = 0L
        ),
        AdminMacro(
            id = "preset_boost_sync",
            name = "Boost & Sync",
            commands = listOf("boost", "sync"),
            updatedAt = 0L
        ),
        AdminMacro(
            id = "preset_stealth_lock",
            name = "Stealth Lock",
            commands = listOf("sleep", "lock"),
            updatedAt = 0L
        )
    )

    fun sanitizeCommand(raw: String): String? {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty() || cleaned.length > MAX_CMD_LEN) return null
        if (cleaned.any { it.code < 0x20 }) return null
        return cleaned
    }

    fun sanitizeMacro(
        id: String?,
        name: String,
        commands: List<String>,
        updatedAt: Long = System.currentTimeMillis()
    ): AdminMacro? {
        val cleanName = name.trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LEN)
        if (cleanName.isEmpty()) return null
        val cleanCmds = commands
            .mapNotNull { sanitizeCommand(it) }
            .take(MAX_COMMANDS_PER_MACRO)
        if (cleanCmds.isEmpty()) return null
        val cleanId = id?.trim()
            ?.replace(Regex("[^a-zA-Z0-9_-]"), "")
            ?.take(36)
            ?.takeIf { it.isNotEmpty() }
            ?: "mac_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        return AdminMacro(
            id = cleanId,
            name = cleanName,
            commands = cleanCmds,
            updatedAt = if (updatedAt > 0L) updatedAt else System.currentTimeMillis()
        )
    }

    fun parseFromJson(rawJson: String?): List<AdminMacro> {
        if (rawJson.isNullOrBlank()) return STARTER_MACROS
        return runCatching {
            val arr = JSONArray(rawJson)
            val parsed = mutableListOf<AdminMacro>()
            for (i in 0 until arr.length()) {
                if (parsed.size >= MAX_MACROS) break
                val obj = arr.optJSONObject(i) ?: continue
                val cmdArr = obj.optJSONArray("commands") ?: continue
                val cmds = mutableListOf<String>()
                for (j in 0 until cmdArr.length()) {
                    cmdArr.optString(j)?.let { cmds.add(it) }
                }
                sanitizeMacro(
                    id = obj.optString("id"),
                    name = obj.optString("name"),
                    commands = cmds,
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                )?.let { parsed.add(it) }
            }
            if (parsed.isEmpty()) STARTER_MACROS else parsed
        }.getOrDefault(STARTER_MACROS)
    }

    fun toJsonArray(macros: List<AdminMacro>): JSONArray {
        val arr = JSONArray()
        macros.take(MAX_MACROS).forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("name", m.name)
                    put("commands", JSONArray(m.commands.take(MAX_COMMANDS_PER_MACRO)))
                    put("updatedAt", m.updatedAt)
                }
            )
        }
        return arr
    }

    fun toJsonString(macros: List<AdminMacro>): String = toJsonArray(macros).toString()

    fun upsert(existing: List<AdminMacro>, incoming: AdminMacro): List<AdminMacro> {
        val filtered = existing.filterNot { it.id == incoming.id }
        return (listOf(incoming) + filtered).take(MAX_MACROS)
    }

    fun remove(existing: List<AdminMacro>, id: String): List<AdminMacro> =
        existing.filterNot { it.id == id }
}
