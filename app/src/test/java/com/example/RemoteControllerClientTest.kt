package com.example

import com.example.data.remote.ControllerLiveSubTab
import com.example.data.remote.ControllerMapFilesSubTab
import com.example.data.remote.ControllerTab
import com.example.data.remote.RemoteControllerClient
import com.example.data.remote.RemoteControllerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RemoteControllerClientTest {

    @Test
    fun normalizeOriginUrl_addsHttpsAndStripsPathsAndTrailingSlashes() {
        assertEquals(
            "https://my-droidlink.vercel.app",
            RemoteControllerClient.normalizeOriginUrl("my-droidlink.vercel.app/api/recordings/")
        )
        assertEquals(
            "https://my-droidlink.vercel.app",
            RemoteControllerClient.normalizeOriginUrl("  https://my-droidlink.vercel.app/dashboard?foo=1  ")
        )
        assertEquals(
            "http://192.168.1.50:8080",
            RemoteControllerClient.normalizeOriginUrl("http://192.168.1.50:8080/portal")
        )
    }

    @Test
    fun normalizeOriginUrl_rejectsBlankAndUnsafeSchemes() {
        assertEquals("", RemoteControllerClient.normalizeOriginUrl(""))
        assertEquals("", RemoteControllerClient.normalizeOriginUrl("   "))
        assertEquals("", RemoteControllerClient.normalizeOriginUrl("javascript:alert(1)"))
        assertEquals("", RemoteControllerClient.normalizeOriginUrl("file:///etc/passwd"))
    }

    @Test
    fun defaultControllerUiState_startsUnauthenticatedOnFleetTab() {
        val state = RemoteControllerUiState()
        assertFalse(state.isAuthenticated)
        assertFalse(state.dataSaverMode)
        assertFalse(state.livePaused)
        assertFalse(state.googleSignInReady)
        assertEquals(0, state.savedFramesSkipped)
        assertEquals(ControllerTab.FLEET, state.activeTab)
        assertEquals(ControllerLiveSubTab.SCREEN, state.liveSubTab)
        assertEquals(ControllerMapFilesSubTab.MAP_SIM, state.mapFilesSubTab)
    }

    @Test
    fun googleConfig_holdsExpectedDefaults() {
        val cfg = com.example.data.remote.RemoteGoogleConfig(
            enabled = true,
            clientId = "example.apps.googleusercontent.com",
            source = "env"
        )
        assertEquals(true, cfg.enabled)
        assertEquals(true, cfg.reachable)
        assertEquals("env", cfg.source)
    }
}
