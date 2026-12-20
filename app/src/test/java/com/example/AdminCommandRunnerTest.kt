package com.example

import com.example.service.AdminCommandRunner
import com.example.shizuku.ShizukuUserService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdminCommandRunnerTest {

    @Test
    fun parseCommand_mapsKnownAliasesAndParameters() {
        assertEquals("status", AdminCommandRunner.parseCommand("  STATUS ")?.key)
        assertEquals("device", AdminCommandRunner.parseCommand("info")?.key)
        assertEquals("battery", AdminCommandRunner.parseCommand("bat")?.key)
        assertEquals("network", AdminCommandRunner.parseCommand("ip")?.key)
        assertEquals("dpm", AdminCommandRunner.parseCommand("admin")?.key)
        assertEquals("apps", AdminCommandRunner.parseCommand("packages")?.key)
        assertEquals("grant_all", AdminCommandRunner.parseCommand("grant all")?.key)
        assertEquals("siren_on", AdminCommandRunner.parseCommand("siren on")?.key)
        assertEquals("siren_off", AdminCommandRunner.parseCommand("siren stop")?.key)

        val bright = AdminCommandRunner.parseCommand("brightness 75")
        assertEquals("brightness", bright?.key)
        assertEquals("75", bright?.arg)

        val launch = AdminCommandRunner.parseCommand("launch com.android.settings")
        assertEquals("launch", launch?.key)
        assertEquals("com.android.settings", launch?.arg)

        assertNull(AdminCommandRunner.parseCommand("   "))
    }

    @Test
    fun parseCommand_rejectsArbitraryShellAsUnknown() {
        assertEquals("unknown", AdminCommandRunner.parseCommand("rm -rf /")?.key)
        assertEquals("unknown", AdminCommandRunner.parseCommand("sh -c id")?.key)
        assertEquals("unknown", AdminCommandRunner.parseCommand("reboot")?.key)
    }

    @Test
    fun isSensitive_flagsHighImpactCommandsOnly() {
        assertTrue(AdminCommandRunner.isSensitive("lock"))
        assertTrue(AdminCommandRunner.isSensitive("grant all"))
        assertTrue(AdminCommandRunner.isSensitive("siren on"))
        assertTrue(AdminCommandRunner.isSensitive("launch com.android.settings"))
        assertFalse(AdminCommandRunner.isSensitive("status"))
        assertFalse(AdminCommandRunner.isSensitive("battery"))
        assertFalse(AdminCommandRunner.isSensitive("help"))
    }

    @Test
    fun shizukuUserService_rejectsDisallowedDiagnosticKey() {
        val svc = ShizukuUserService()
        val res = svc.runSafeDiagnostic("rm_all", "")
        assertTrue(res.startsWith("ERROR: disallowed command key"))
    }
}
