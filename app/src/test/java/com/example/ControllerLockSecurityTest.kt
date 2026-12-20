package com.example

import com.example.data.remote.ControllerLockSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerLockSecurityTest {

    @Test
    fun isValidPinFormat_acceptsFourToSixDigitsOnly() {
        assertTrue(ControllerLockSecurity.isValidPinFormat("1234"))
        assertTrue(ControllerLockSecurity.isValidPinFormat("123456"))
        assertFalse(ControllerLockSecurity.isValidPinFormat("123"))
        assertFalse(ControllerLockSecurity.isValidPinFormat("1234567"))
        assertFalse(ControllerLockSecurity.isValidPinFormat("12ab"))
        assertFalse(ControllerLockSecurity.isValidPinFormat(""))
    }

    @Test
    fun createAndVerifyPin_usesSaltedHashAndRejectsWrongPin() {
        val cred1 = ControllerLockSecurity.createPinCredential("4829")
        val cred2 = ControllerLockSecurity.createPinCredential("4829")
        assertNotNull(cred1)
        assertNotNull(cred2)
        val (salt1, hash1) = cred1!!
        val (salt2, hash2) = cred2!!

        assertNotEquals(salt1, salt2)
        assertNotEquals(hash1, hash2)
        assertNotEquals("4829", hash1)

        assertTrue(ControllerLockSecurity.verifyPin("4829", salt1, hash1))
        assertFalse(ControllerLockSecurity.verifyPin("4828", salt1, hash1))
        assertFalse(ControllerLockSecurity.verifyPin("4829", salt2, hash1))
        assertNull(ControllerLockSecurity.createPinCredential("99"))
    }

    @Test
    fun remainingCooldownSeconds_roundsUpAndClampsToZero() {
        val now = 10_000L
        assertEquals(0, ControllerLockSecurity.remainingCooldownSeconds(now - 500L, now))
        assertEquals(0, ControllerLockSecurity.remainingCooldownSeconds(now, now))
        assertEquals(1, ControllerLockSecurity.remainingCooldownSeconds(now + 100L, now))
        assertEquals(30, ControllerLockSecurity.remainingCooldownSeconds(now + 30_000L, now))
    }
}
