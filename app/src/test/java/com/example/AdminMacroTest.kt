package com.example

import com.example.service.AdminMacroStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdminMacroTest {

    @Test
    fun sanitizeMacro_rejectsBlankAndTrimsControlCharsAndCapsAtSix() {
        assertNull(AdminMacroStore.sanitizeMacro(null, "", listOf("status")))
        assertNull(AdminMacroStore.sanitizeMacro(null, "Empty", listOf("   ", "\u0007bad")))

        val valid = AdminMacroStore.sanitizeMacro(
            id = "bad id!@#",
            name = "  Night   Check  ",
            commands = listOf("status", "battery", "network", "dpm", "apps", "top", "extra")
        )
        assertNotNull(valid)
        assertEquals("badid", valid!!.id)
        assertEquals("Night Check", valid.name)
        assertEquals(6, valid.commands.size)
        assertFalse(valid.commands.contains("extra"))
    }

    @Test
    fun parseFromJson_fallsBackToStarterMacrosAndRoundTrips() {
        val fallback = AdminMacroStore.parseFromJson("")
        assertEquals(AdminMacroStore.STARTER_MACROS.size, fallback.size)

        val custom = AdminMacroStore.sanitizeMacro(
            id = "m_sync_1",
            name = "Audit Lock",
            commands = listOf("status", "lock"),
            updatedAt = 123456L
        )!!
        assertTrue(custom.hasSensitiveCommand)

        val list = AdminMacroStore.upsert(fallback, custom)
        val json = AdminMacroStore.toJsonString(list)
        val restored = AdminMacroStore.parseFromJson(json)
        assertEquals("m_sync_1", restored.first().id)
        assertEquals("Audit Lock", restored.first().name)
        assertEquals(listOf("status", "lock"), restored.first().commands)

        val removed = AdminMacroStore.remove(restored, "m_sync_1")
        assertTrue(removed.none { it.id == "m_sync_1" })
    }

    @Test
    fun starterMacroSensitiveFlagMatchesCommands() {
        val health = AdminMacroStore.STARTER_MACROS.first { it.id == "preset_health" }
        val stealth = AdminMacroStore.STARTER_MACROS.first { it.id == "preset_stealth_lock" }
        assertFalse(health.hasSensitiveCommand)
        assertTrue(stealth.hasSensitiveCommand)
    }
}
