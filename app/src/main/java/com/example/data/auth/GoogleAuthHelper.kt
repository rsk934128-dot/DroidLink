package com.example.data.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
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

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager?,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: (String?) -> Unit = {}
) {
    if (credentialManager == null) {
        onAuthError("Google Credential Manager is unavailable on this device. Please sign in with Gmail & Password.")
        return
    }
    val firebaseAuth = safeAuth()
    if (firebaseAuth == null) {
        onAuthError("Firebase Authentication is unavailable right now. Please sign in with Gmail & Password.")
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    if (clientId.isBlank() || clientId.startsWith("000000000000-placeholder")) {
        onAuthError(
            "এই GitHub APK-তে লাইভ google-services.json নেই (AI Studio থেকে GitHub-এ push করার সময় ফাইলটি যায়নি)। GitHub Settings → Secrets → Actions-এ `GOOGLE_SERVICES_JSON` নামে `app/google-services.json`-এর লেখা পেস্ট করুন, তারপর নতুন Build দিয়ে `debug.apk` ইনস্টল করুন।"
        )
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()
    scope.launch {
        try {
            val activityContext = context.findActivity()
                ?: run {
                    onAuthError("Unable to launch Google Sign-In without an Activity context")
                    return@launch
                }
            val cred = credentialManager.getCredential(activityContext, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val authResult = firebaseAuth
                    .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                    .await()
                if (authResult.user != null || firebaseAuth.currentUser != null) {
                    onAuthSuccess()
                } else {
                    onAuthError("Firebase authentication returned no user session. Please try again.")
                }
            } else {
                onAuthError("Unexpected credential type returned")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            val detail = e.localizedMessage?.takeIf { it.isNotBlank() }
            onAuthCancelled(
                "Google সাইন-ইন সম্পন্ন হয়নি${if (detail != null) " ($detail)" else ""}। আপনি যদি অ্যাকাউন্ট সিলেক্ট করেও প্রবেশ না করতে পারেন, তবে GitHub Releases থেকে Debug APK ইনস্টল করুন (Release কীস্টোরের SHA-1 Firebase-এ নিবন্ধিত না থাকলে এটি হতে পারে)।"
            )
        } catch (e: NoCredentialException) {
            Log.w("Auth", "No Google credential available: ${e.message}", e)
            onAuthError(
                "ডিভাইসে কোনো সক্রিয় Google অ্যাকাউন্ট পাওয়া যায়নি বা SHA-1 কনফিগারেশন মেলেনি (${e.localizedMessage ?: "NoCredentialException"})।"
            )
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Sign in failed")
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
