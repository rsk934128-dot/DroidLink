package com.example

import com.example.data.auth.REGISTERED_DEBUG_SHA1
import com.example.data.auth.formatGoogleReauthMessage
import com.example.data.auth.isGoogleReauthError
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleAuthHelperTest {

    @Test
    fun isGoogleReauthError_detectsReauthAndDeveloperErrors() {
        assertTrue(isGoogleReauthError("[16] Account reauth failed."))
        assertTrue(isGoogleReauthError("Cannot find a matching credential"))
        assertTrue(isGoogleReauthError("Developer error [10]"))
        assertTrue(isGoogleReauthError("28444: Developer console is not set up correctly"))
        assertFalse(isGoogleReauthError("User cancelled the selector"))
        assertFalse(isGoogleReauthError(null))
        assertFalse(isGoogleReauthError("   "))
    }

    @Test
    fun formatGoogleReauthMessage_distinguishesMatchingAndMismatchedSha1() {
        val mismatchBn = formatGoogleReauthMessage(
            detail = "[16] Account reauth failed.",
            apkSha1 = "AA:BB:CC:DD",
            useBengali = true
        )
        assertTrue(mismatchBn.contains("AA:BB:CC:DD"))
        assertTrue(mismatchBn.contains("Debug APK"))
        assertTrue(mismatchBn.contains("Gmail"))

        val matchEn = formatGoogleReauthMessage(
            detail = "[16] Account reauth failed.",
            apkSha1 = REGISTERED_DEBUG_SHA1,
            useBengali = false
        )
        assertTrue(matchEn.contains(REGISTERED_DEBUG_SHA1))
        assertTrue(matchEn.contains("matches the registered debug key"))
        assertTrue(matchEn.contains("Gmail & Password"))

        val unknownEn = formatGoogleReauthMessage(
            detail = "[16] Account reauth failed.",
            apkSha1 = null,
            useBengali = false
        )
        assertTrue(unknownEn.contains("[16] Account reauth failed."))
        assertTrue(unknownEn.contains("Debug APK"))
    }
}
