package com.example.data.auth

import com.example.data.local.UserAccountDao
import com.example.data.model.UserAccountEntity
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class AuthSession(
    val token: String,
    val email: String,
    val displayName: String,
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = System.currentTimeMillis() + SESSION_TTL_MS
) {
    companion object {
        const val SESSION_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        const val SESSION_REFRESH_THRESHOLD_MS = 3L * 24L * 60L * 60L * 1000L
    }
}

sealed class AuthResult {
    data class Success(val session: AuthSession) : AuthResult()
    data class Error(val message: String, val errorCode: String = "") : AuthResult()
}

class AuthManager(private val accountDao: UserAccountDao) {
    private val random = SecureRandom()
    private val sessions = ConcurrentHashMap<String, AuthSession>()

    companion object {
        private const val PBKDF2_ITERATIONS = 65_536
        private const val KEY_LENGTH_BITS = 256
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }

    suspend fun register(rawEmail: String, password: String, rawName: String): AuthResult {
        val email = rawEmail.trim().lowercase()
        if (!EMAIL_REGEX.matches(email)) {
            return AuthResult.Error("Please enter a valid Gmail / email address", "INVALID_EMAIL")
        }
        if (password.length < 6) {
            return AuthResult.Error("Password must be at least 6 characters", "WEAK_PASSWORD")
        }
        if (accountDao.findByEmail(email) != null) {
            return AuthResult.Error("An account with this email already exists", "ACCOUNT_EXISTS")
        }

        val salt = ByteArray(16).also { random.nextBytes(it) }
        val saltHex = salt.toHex()
        val hashHex = pbkdf2Hash(password, salt)
        val displayName = rawName.trim().ifBlank { email.substringBefore('@') }

        accountDao.insert(
            UserAccountEntity(
                email = email,
                displayName = displayName,
                passwordHash = hashHex,
                saltHex = saltHex
            )
        )
        val session = createSession(email, displayName)
        return AuthResult.Success(session)
    }

    suspend fun login(rawEmail: String, password: String): AuthResult {
        val email = rawEmail.trim().lowercase()
        if (!EMAIL_REGEX.matches(email)) {
            return AuthResult.Error("Please enter a valid Gmail / email address", "INVALID_EMAIL")
        }
        if (password.isEmpty()) {
            return AuthResult.Error("Password is required", "MISSING_PASSWORD")
        }
        val user = accountDao.findByEmail(email)
            ?: return AuthResult.Error("No account found for this Gmail", "ACCOUNT_NOT_FOUND")

        val salt = user.saltHex.hexToBytes()
        val candidateHash = pbkdf2Hash(password, salt)
        val matches = MessageDigest.isEqual(
            candidateHash.toByteArray(Charsets.UTF_8),
            user.passwordHash.toByteArray(Charsets.UTF_8)
        )
        if (!matches) {
            return AuthResult.Error("Incorrect password for this Gmail", "WRONG_PASSWORD")
        }
        return AuthResult.Success(createSession(user.email, user.displayName))
    }

    fun createPinSession(pairedEmail: String): AuthSession {
        val email = pairedEmail.ifBlank { "pin-host@local" }
        return createSession(email, email.substringBefore('@'))
    }

    fun validateToken(token: String?): AuthSession? {
        if (token.isNullOrBlank()) return null
        val session = sessions[token] ?: return null
        if (System.currentTimeMillis() > session.expiresAt) {
            sessions.remove(token)
            return null
        }
        return session
    }

    fun refreshSessionIfNeeded(session: AuthSession): Pair<AuthSession, Boolean> {
        val now = System.currentTimeMillis()
        if (session.expiresAt - now >= AuthSession.SESSION_REFRESH_THRESHOLD_MS) {
            return session to false
        }
        val renewed = createSession(session.email, session.displayName)
        sessions.remove(session.token)
        return renewed to true
    }

    fun logout(token: String?) {
        if (!token.isNullOrBlank()) {
            sessions.remove(token)
        }
    }

    private fun createSession(email: String, displayName: String): AuthSession {
        val bytes = ByteArray(32).also { random.nextBytes(it) }
        val token = bytes.toHex()
        val now = System.currentTimeMillis()
        val session = AuthSession(
            token = token,
            email = email,
            displayName = displayName,
            createdAt = now,
            expiresAt = now + AuthSession.SESSION_TTL_MS
        )
        sessions[token] = session
        return session
    }

    private fun pbkdf2Hash(password: String, salt: ByteArray): String {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded.toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray {
        val len = length
        val out = ByteArray(len / 2)
        for (i in 0 until len step 2) {
            out[i / 2] = ((Character.digit(this[i], 16) shl 4) + Character.digit(this[i + 1], 16)).toByte()
        }
        return out
    }
}
