package com.example.service

/**
 * Curated one-tap macro templates shared by Host AdminMacrosCard and Remote Controller.
 * Commands reuse AdminCommandRunner's allowlisted commands for safe execution.
 */
data class MacroTemplate(
    val id: String,
    val nameBn: String,
    val nameEn: String,
    val descBn: String,
    val descEn: String,
    val commands: List<String>,
    val isSensitive: Boolean = false
)

object MacroTemplates {
    val ALL: List<MacroTemplate> = listOf(
        MacroTemplate(
            id = "tpl_health_check",
            nameBn = "হেলথ চেক",
            nameEn = "Health Check",
            descBn = "স্ট্যাটাস, ব্যাটারি ও নেটওয়ার্ক চেক",
            descEn = "Status, battery & network check",
            commands = listOf("status", "battery", "network", "sync")
        ),
        MacroTemplate(
            id = "tpl_eco_save",
            nameBn = "ইকো ব্যাটারি সেভ",
            nameEn = "Eco Battery Save",
            descBn = "সব মিডিয়া বন্ধ ও ডেটা সিঙ্ক",
            descEn = "Stop streams & sync safely",
            commands = listOf("status", "battery", "sync")
        ),
        MacroTemplate(
            id = "tpl_find_ring",
            nameBn = "ফোন খুঁজুন",
            nameEn = "Find & Ring",
            descBn = "লোকেশন রিফ্রেশ ও সাইরেন বাজান",
            descEn = "Refresh GPS & sound siren",
            commands = listOf("status", "network", "siren start"),
            isSensitive = true
        ),
        MacroTemplate(
            id = "tpl_lock_sync",
            nameBn = "লক ও সিঙ্ক",
            nameEn = "Lock & Sync",
            descBn = "ডেটা সিঙ্ক করে স্ক্রিন লক করুন",
            descEn = "Sync pending logs & lock screen",
            commands = listOf("sync", "lock"),
            isSensitive = true
        )
    )
}
