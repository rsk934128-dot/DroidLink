package com.example.data.remote

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure Kotlin helper for securing the Remote Controller partition PIN.
 * Stores only a random-salted SHA-256 hex digest (never plaintext) and uses
 * constant-time comparison to verify user input.
 */
object ControllerLockSecurity {
    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 6
    const val MAX_FAILED_ATTEMPTS = 5
    const val LOCKOUT_DURATION_MS = 30_000L

    private val secureRandom = SecureRandom()
    private val digitsOnlyRegex = Regex("^[0-9]{4,6}$")

    fun isValidPinFormat(pin: String): Boolean = digitsOnlyRegex.matches(pin.trim())

    fun generateSaltHex(byteLength: Int = 16): String {
        val bytes = ByteArray(byteLength.coerceAtLeast(16))
        secureRandom.nextBytes(bytes)
        return bytes.toHex()
    }

    fun hashPin(pin: String, saltHex: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = "${saltHex.trim()}:${pin.trim()}".toByteArray(Charsets.UTF_8)
        return digest.digest(input).toHex()
    }

    fun createPinCredential(pin: String): Pair<String, String>? {
        val cleaned = pin.trim()
        if (!isValidPinFormat(cleaned)) return null
        val salt = generateSaltHex()
        val hash = hashPin(cleaned, salt)
        return salt to hash
    }

    fun verifyPin(candidatePin: String, saltHex: String, expectedHashHex: String): Boolean {
        val cleaned = candidatePin.trim()
        val salt = saltHex.trim()
        val expected = expectedHashHex.trim().lowercase()
        if (cleaned.isEmpty() || salt.isEmpty() || expected.isEmpty()) return false
        val actual = hashPin(cleaned, salt).lowercase()
        return MessageDigest.isEqual(
            actual.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )
    }

    fun remainingCooldownSeconds(lockoutUntilMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        val diff = lockoutUntilMs - nowMs
        return if (diff <= 0L) 0 else ((diff + 999L) / 1000L).toInt()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
