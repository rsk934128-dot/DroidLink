package com.example.data.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

internal const val GOOGLE_ERROR_REAUTH_FAILED = "GOOGLE_REAUTH_FAILED"
internal const val GOOGLE_ERROR_NO_CREDENTIAL = "GOOGLE_NO_CREDENTIAL"
internal const val REGISTERED_DEBUG_SHA1 = "33:CF:08:3E:AE:27:91:F0:99:85:C2:C8:CC:23:12:D7:FC:29:75:13"

internal fun isGoogleReauthError(message: String?): Boolean {
    if (message.isNullOrBlank()) return false
    val normalized = message.lowercase()
    return normalized.contains("[16]") ||
        normalized.contains("reauth") ||
        normalized.contains("cannot find a matching credential") ||
        normalized.contains("developer error") ||
        normalized.contains("[10]") ||
        normalized.contains("10:") ||
        normalized.contains("28444")
}

@Suppress("DEPRECATION")
internal fun getInstalledApkSha1(context: Context): String? = runCatching {
    val pm = context.packageManager
    val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signingInfo = info.signingInfo ?: return@runCatching null
        val sig = if (signingInfo.hasMultipleSigners()) {
            signingInfo.apkContentsSigners.firstOrNull()
        } else {
            signingInfo.signingCertificateHistory.firstOrNull()
        }
        sig?.toByteArray()
    } else {
        val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        info.signatures?.firstOrNull()?.toByteArray()
    } ?: return@runCatching null
    val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
    digest.joinToString(":") { byte -> "%02X".format(byte) }
}.getOrNull()

internal fun formatGoogleReauthMessage(
    detail: String?,
    apkSha1: String?,
    useBengali: Boolean
): String {
    val cleanDetail = detail?.trim()?.takeIf { it.isNotBlank() }
    val detailSuffix = if (cleanDetail != null) " ($cleanDetail)" else ""
    val shaMatchesDebug = apkSha1 != null && apkSha1.equals(REGISTERED_DEBUG_SHA1, ignoreCase = true)

    return when {
        shaMatchesDebug && useBengali -> {
            "Google সাইন-ইন সম্পন্ন হয়নি$detailSuffix। এই APK-এর SHA-1 ($apkSha1) Firebase-এর debug key-এর সাথে মিলেছে, তবে Google Play Services অ্যাকাউন্টটি পুনরায় যাচাই করতে পারেনি। ইন্টারনেট ও Play Services চেক করে আবার চেষ্টা করুন, অথবা উপরের Gmail ও পাসওয়ার্ড দিয়ে সরাসরি প্রবেশ করুন।"
        }
        shaMatchesDebug -> {
            "Google Sign-In failed$detailSuffix. This APK's SHA-1 ($apkSha1) matches the registered debug key, so Play Services could not re-authenticate the account. Check your connection/Play Services and retry, or sign in above with Gmail & Password."
        }
        apkSha1 != null && useBengali -> {
            "Google সাইন-ইন সম্পন্ন হয়নি$detailSuffix। এই APK-এর সাইনিং SHA-1 ($apkSha1) Firebase-এ নিবন্ধিত debug key-এর সাথে মেলেনি। সমাধান: (১) GitHub Releases থেকে Debug APK ইনস্টল করুন, অথবা (২) Firebase Console → Android App-এ উপরের SHA-1 যোগ করুন, অথবা (৩) উপরের Gmail ও পাসওয়ার্ড দিয়ে সরাসরি লগইন করুন।"
        }
        apkSha1 != null -> {
            "Google Sign-In failed$detailSuffix. This APK's signing SHA-1 ($apkSha1) does not match the registered debug key. Fix: (1) install the Debug APK from GitHub Releases, (2) add this SHA-1 in Firebase Console → Android App, or (3) sign in above with Gmail & Password."
        }
        useBengali -> {
            "Google সাইন-ইন সম্পন্ন হয়নি$detailSuffix। আপনি যদি Release APK ব্যবহার করেন, তবে Debug APK ইনস্টল করুন অথবা Release কীস্টোরের SHA-1 Firebase-এ যোগ করুন। চাইলে উপরের Gmail ও পাসওয়ার্ড দিয়েও সরাসরি প্রবেশ করতে পারবেন।"
        }
        else -> {
            "Google Sign-In failed$detailSuffix. If using a Release APK, install the Debug APK or register the release keystore SHA-1 in Firebase Console. You can also sign in above with Gmail & Password."
        }
    }
}

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun safeAuth(): FirebaseAuth? = runCatching { Firebase.auth }.getOrNull()

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager?,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    val firebaseAuth = safeAuth()
    if (firebaseAuth?.currentUser != null) {
        onAuthSuccess()
        return
    }
    if (credentialManager == null || firebaseAuth == null) {
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    if (clientId.isBlank() || clientId.startsWith("000000000000-placeholder")) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val activityContext = context.findActivity() ?: context
            val cred = credentialManager.getCredential(activityContext, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                firebaseAuth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                if (firebaseAuth.currentUser != null) {
                    onAuthSuccess()
                } else {
                    onUnauthenticated()
                }
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

private suspend fun exchangeGoogleCredential(
    credential: Credential,
    firebaseAuth: FirebaseAuth,
    useBengali: Boolean,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit
) {
    if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
        val authResult = firebaseAuth
            .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
            .await()
        if (authResult.user != null || firebaseAuth.currentUser != null) {
            onAuthSuccess()
        } else {
            onAuthError(
                if (useBengali) {
                    "Firebase লগইন সেশন পাওয়া যায়নি। আবার চেষ্টা করুন।"
                } else {
                    "Firebase authentication returned no user session. Please try again."
                }
            )
        }
    } else {
        onAuthError(
            if (useBengali) {
                "অপ্রত্যাশিত Google ক্রেডেনশিয়াল পাওয়া গেছে।"
            } else {
                "Unexpected credential type returned"
            }
        )
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager?,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: (String?) -> Unit = {},
    useBengali: Boolean = true,
    onAuthErrorCode: ((String) -> Unit)? = null
) {
    if (credentialManager == null) {
        onAuthError(
            if (useBengali) {
                "এই ডিভাইসে Google Credential Manager পাওয়া যায়নি। উপরের Gmail ও পাসওয়ার্ড দিয়ে প্রবেশ করুন।"
            } else {
                "Google Credential Manager is unavailable on this device. Please sign in with Gmail & Password."
            }
        )
        return
    }
    val firebaseAuth = safeAuth()
    if (firebaseAuth == null) {
        onAuthError(
            if (useBengali) {
                "এই মুহূর্তে Firebase Authentication চালু নেই। উপরের Gmail ও পাসওয়ার্ড দিয়ে প্রবেশ করুন।"
            } else {
                "Firebase Authentication is unavailable right now. Please sign in with Gmail & Password."
            }
        )
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError(
            if (useBengali) {
                "Google সাইন-ইন কনফিগারেশন পাওয়া যায়নি (default_web_client_id অনুপস্থিত)।"
            } else {
                "Google Sign-In configuration missing: default_web_client_id not found"
            }
        )
        return
    }
    if (clientId.isBlank() || clientId.startsWith("000000000000-placeholder")) {
        onAuthError(
            if (useBengali) {
                "এই GitHub APK-তে লাইভ google-services.json নেই (AI Studio থেকে GitHub-এ push করার সময় ফাইলটি যায়নি)। GitHub Settings → Secrets → Actions-এ `GOOGLE_SERVICES_JSON` নামে `app/google-services.json`-এর লেখা পেস্ট করুন, তারপর নতুন Build দিয়ে `debug.apk` ইনস্টল করুন।"
            } else {
                "This GitHub APK was built without a live google-services.json. Add GOOGLE_SERVICES_JSON in GitHub Settings → Secrets → Actions, rebuild, and install debug.apk."
            }
        )
        return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val primaryRequest = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        val activityContext = context.findActivity()
            ?: run {
                onAuthError(
                    if (useBengali) {
                        "Activity context ছাড়া Google সাইন-ইন চালু করা যাচ্ছে না।"
                    } else {
                        "Unable to launch Google Sign-In without an Activity context"
                    }
                )
                return@launch
            }
        try {
            val cred = credentialManager.getCredential(activityContext, primaryRequest).credential
            exchangeGoogleCredential(cred, firebaseAuth, useBengali, onAuthSuccess, onAuthError)
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In cancelled or reauth failed: ${e.message}", e)
            val detail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.message
            if (!isGoogleReauthError(detail)) {
                onAuthCancelled(null)
                return@launch
            }

            // Clear stale Play Services credential cache and retry once with GetGoogleIdOption.
            runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
            val fallbackOption = GetGoogleIdOption.Builder()
                .setServerClientId(clientId)
                .setFilterByAuthorizedAccounts(false)
                .setAutoSelectEnabled(false)
                .build()
            val fallbackRequest = GetCredentialRequest.Builder()
                .addCredentialOption(fallbackOption)
                .build()
            try {
                val retryCred = credentialManager.getCredential(activityContext, fallbackRequest).credential
                exchangeGoogleCredential(retryCred, firebaseAuth, useBengali, onAuthSuccess, onAuthError)
            } catch (retryCancel: CancellationException) {
                throw retryCancel
            } catch (retryEx: GetCredentialCancellationException) {
                Log.w("Auth", "Fallback Google Sign-In cancelled or reauth failed: ${retryEx.message}", retryEx)
                val retryDetail = retryEx.localizedMessage?.takeIf { it.isNotBlank() } ?: retryEx.message
                if (!isGoogleReauthError(retryDetail)) {
                    onAuthCancelled(null)
                } else {
                    val apkSha1 = getInstalledApkSha1(context)
                    onAuthErrorCode?.invoke(GOOGLE_ERROR_REAUTH_FAILED)
                    onAuthError(formatGoogleReauthMessage(retryDetail ?: detail, apkSha1, useBengali))
                }
            } catch (retryNoCred: NoCredentialException) {
                Log.w("Auth", "Fallback Google Sign-In has no credential: ${retryNoCred.message}", retryNoCred)
                val apkSha1 = getInstalledApkSha1(context)
                onAuthErrorCode?.invoke(GOOGLE_ERROR_REAUTH_FAILED)
                onAuthError(formatGoogleReauthMessage(detail ?: retryNoCred.localizedMessage, apkSha1, useBengali))
            } catch (retryErr: Exception) {
                Log.e("Auth", "Fallback Google Sign-In failed", retryErr)
                val retryMsg = retryErr.localizedMessage?.takeIf { it.isNotBlank() } ?: retryErr.message
                if (isGoogleReauthError(retryMsg)) {
                    val apkSha1 = getInstalledApkSha1(context)
                    onAuthErrorCode?.invoke(GOOGLE_ERROR_REAUTH_FAILED)
                    onAuthError(formatGoogleReauthMessage(retryMsg, apkSha1, useBengali))
                } else {
                    onAuthError(retryMsg ?: if (useBengali) "Google সাইন-ইন ব্যর্থ হয়েছে" else "Sign in failed")
                }
            }
        } catch (e: NoCredentialException) {
            Log.w("Auth", "No Google credential available: ${e.message}", e)
            val apkSha1 = getInstalledApkSha1(context)
            onAuthErrorCode?.invoke(GOOGLE_ERROR_NO_CREDENTIAL)
            onAuthError(formatGoogleReauthMessage(e.localizedMessage ?: "NoCredentialException", apkSha1, useBengali))
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            val msg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.message
            if (isGoogleReauthError(msg)) {
                val apkSha1 = getInstalledApkSha1(context)
                onAuthErrorCode?.invoke(GOOGLE_ERROR_REAUTH_FAILED)
                onAuthError(formatGoogleReauthMessage(msg, apkSha1, useBengali))
            } else {
                onAuthError(msg ?: if (useBengali) "Google সাইন-ইন ব্যর্থ হয়েছে" else "Sign in failed")
            }
        }
    }
}

fun signOutFromGoogle(
    credentialManager: CredentialManager?,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager?.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                runCatching { safeAuth()?.signOut() }
                onSignOutComplete()
            }
        }
    }
}

fun verifyFirebaseSessionToken(
    context: Context,
    credentialManager: CredentialManager?,
    scope: CoroutineScope,
    onSessionValid: () -> Unit = {},
    onSessionInvalid: () -> Unit = {}
) {
    val firebaseAuth = safeAuth()
    val user = firebaseAuth?.currentUser
    if (firebaseAuth == null || user == null) {
        onSessionInvalid()
        return
    }
    scope.launch {
        try {
            val tokenResult = user.getIdToken(false).await()
            val expMs = tokenResult.expirationTimestamp * 1000L
            val needsForceRefresh = tokenResult.token.isNullOrBlank() ||
                (expMs > 0L && expMs - System.currentTimeMillis() < 5 * 60_000L)
            if (needsForceRefresh) {
                user.getIdToken(true).await()
            }
            onSessionValid()
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseAuthInvalidUserException) {
            Log.w("Auth", "Firebase user session invalidated, attempting re-auth: ${e.message}")
            withContext(NonCancellable) {
                runCatching { firebaseAuth.signOut() }
            }
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = onSessionValid,
                onUnauthenticated = onSessionInvalid,
                scope = scope
            )
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            Log.w("Auth", "Firebase credential token expired/invalid, attempting re-auth: ${e.message}")
            withContext(NonCancellable) {
                runCatching { firebaseAuth.signOut() }
            }
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = onSessionValid,
                onUnauthenticated = onSessionInvalid,
                scope = scope
            )
        } catch (e: Exception) {
            // Preserve offline sessions; do not force sign-out on transient network errors.
            Log.w("Auth", "Firebase token check deferred (offline or transient): ${e.message}")
            onSessionValid()
        }
    }
}

sealed class GoogleIdTokenResult {
    data class Success(val idToken: String) : GoogleIdTokenResult()
    data object Cancelled : GoogleIdTokenResult()
    data class Failure(val message: String, val errorCode: String = "") : GoogleIdTokenResult()
}

/**
 * Requests a Google ID token via Jetpack Credential Manager for backend OAuth verification
 * (e.g., Remote Controller partition talking to `/api/auth?action=google`).
 * Automatically clears stale Play Services credential cache and retries once with
 * [GetGoogleIdOption] when hitting [16] reauth or credential lookup errors.
 */
suspend fun requestGoogleIdToken(
    context: Context,
    credentialManager: CredentialManager?,
    serverClientId: String,
    useBengali: Boolean
): GoogleIdTokenResult {
    if (credentialManager == null) {
        return GoogleIdTokenResult.Failure(
            message = if (useBengali) {
                "এই ডিভাইসে Google Credential Manager পাওয়া যায়নি। Gmail ও পাসওয়ার্ড দিয়ে প্রবেশ করুন।"
            } else {
                "Google Credential Manager is unavailable on this device. Sign in with Gmail & Password."
            },
            errorCode = "CREDENTIAL_MANAGER_UNAVAILABLE"
        )
    }
    val clientId = serverClientId.trim()
    if (clientId.isBlank() || clientId.startsWith("000000000000-placeholder")) {
        return GoogleIdTokenResult.Failure(
            message = if (useBengali) {
                "Google OAuth Client ID কনফিগার করা নেই।"
            } else {
                "Google OAuth Client ID is not configured."
            },
            errorCode = "MISSING_CLIENT_ID"
        )
    }
    val activityContext = context.findActivity()
        ?: return GoogleIdTokenResult.Failure(
            message = if (useBengali) {
                "Activity context ছাড়া Google সাইন-ইন চালু করা যাচ্ছে না।"
            } else {
                "Unable to launch Google Sign-In without an Activity context."
            },
            errorCode = "NO_ACTIVITY"
        )

    fun extractToken(credential: Credential): String? {
        return if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            runCatching { GoogleIdTokenCredential.createFrom(credential.data).idToken }.getOrNull()
                ?.takeIf { it.isNotBlank() }
        } else {
            null
        }
    }

    suspend fun attemptFallback(primaryDetail: String?): GoogleIdTokenResult {
        runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
        val fallbackOption = GetGoogleIdOption.Builder()
            .setServerClientId(clientId)
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()
        val fallbackRequest = GetCredentialRequest.Builder()
            .addCredentialOption(fallbackOption)
            .build()
        return try {
            val retryCred = credentialManager.getCredential(activityContext, fallbackRequest).credential
            val token = extractToken(retryCred)
            if (token != null) {
                GoogleIdTokenResult.Success(token)
            } else {
                GoogleIdTokenResult.Failure(
                    message = if (useBengali) "বৈধ Google টোকেন পাওয়া যায়নি।" else "Invalid Google credential received.",
                    errorCode = "INVALID_CREDENTIAL"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (retryCancel: GetCredentialCancellationException) {
            val retryDetail = retryCancel.localizedMessage?.takeIf { it.isNotBlank() } ?: retryCancel.message
            if (!isGoogleReauthError(retryDetail)) {
                GoogleIdTokenResult.Cancelled
            } else {
                val apkSha1 = getInstalledApkSha1(context)
                GoogleIdTokenResult.Failure(
                    message = formatGoogleReauthMessage(retryDetail ?: primaryDetail, apkSha1, useBengali),
                    errorCode = GOOGLE_ERROR_REAUTH_FAILED
                )
            }
        } catch (retryNoCred: NoCredentialException) {
            val apkSha1 = getInstalledApkSha1(context)
            GoogleIdTokenResult.Failure(
                message = formatGoogleReauthMessage(primaryDetail ?: retryNoCred.localizedMessage, apkSha1, useBengali),
                errorCode = GOOGLE_ERROR_NO_CREDENTIAL
            )
        } catch (retryErr: Exception) {
            val retryMsg = retryErr.localizedMessage?.takeIf { it.isNotBlank() } ?: retryErr.message
            if (isGoogleReauthError(retryMsg)) {
                val apkSha1 = getInstalledApkSha1(context)
                GoogleIdTokenResult.Failure(
                    message = formatGoogleReauthMessage(retryMsg, apkSha1, useBengali),
                    errorCode = GOOGLE_ERROR_REAUTH_FAILED
                )
            } else {
                GoogleIdTokenResult.Failure(
                    message = retryMsg ?: if (useBengali) "Google সাইন-ইন ব্যর্থ হয়েছে" else "Google Sign-In failed"
                )
            }
        }
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val primaryRequest = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    return try {
        val cred = credentialManager.getCredential(activityContext, primaryRequest).credential
        val token = extractToken(cred)
        if (token != null) {
            GoogleIdTokenResult.Success(token)
        } else {
            GoogleIdTokenResult.Failure(
                message = if (useBengali) "বৈধ Google টোকেন পাওয়া যায়নি।" else "Invalid Google credential received.",
                errorCode = "INVALID_CREDENTIAL"
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: GetCredentialCancellationException) {
        val detail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.message
        if (!isGoogleReauthError(detail)) {
            GoogleIdTokenResult.Cancelled
        } else {
            attemptFallback(detail)
        }
    } catch (e: NoCredentialException) {
        attemptFallback(e.localizedMessage ?: "NoCredentialException")
    } catch (e: Exception) {
        val msg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.message
        if (isGoogleReauthError(msg)) {
            attemptFallback(msg)
        } else {
            GoogleIdTokenResult.Failure(
                message = msg ?: if (useBengali) "Google সাইন-ইন ব্যর্থ হয়েছে" else "Google Sign-In failed"
            )
        }
    }
}

