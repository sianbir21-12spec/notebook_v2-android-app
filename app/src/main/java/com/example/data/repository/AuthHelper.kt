package com.example.data.repository

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

private const val AUTH_TAG = "Auth"

object PhoneAuthValidation {
    private val E164_REGEX = Regex("^\\+[1-9][0-9]{6,14}$")

    fun formatE164(countryCode: String, nationalNumber: String): String {
        val ccDigits = countryCode.filter { it.isDigit() }
        val numDigits = nationalNumber.filter { it.isDigit() }
        return if (ccDigits.isEmpty() || numDigits.isEmpty()) "" else "+$ccDigits$numDigits"
    }

    fun isValidE164(phone: String): Boolean = E164_REGEX.matches(phone.trim())

    fun isValidOtpCode(code: String): Boolean = code.length == 6 && code.all { it.isDigit() }
}

sealed interface PhoneOtpSendResult {
    data class CodeSent(
        val verificationId: String,
        val resendToken: PhoneAuthProvider.ForceResendingToken
    ) : PhoneOtpSendResult

    data class AutoVerified(val credential: PhoneAuthCredential) : PhoneOtpSendResult
    data class Error(val message: String, val isConsoleConfigHint: Boolean = false) : PhoneOtpSendResult
}

sealed interface PhoneCredentialOutcome {
    data class Success(val uid: String, val phoneNumber: String) : PhoneCredentialOutcome
    data class AccountConflict(val message: String) : PhoneCredentialOutcome
    data class Error(val message: String) : PhoneCredentialOutcome
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

fun sendPhoneOtp(
    activity: Activity,
    e164Phone: String,
    resendToken: PhoneAuthProvider.ForceResendingToken? = null,
    onResult: (PhoneOtpSendResult) -> Unit
) {
    if (!PhoneAuthValidation.isValidE164(e164Phone)) {
        onResult(PhoneOtpSendResult.Error("Enter a valid E.164 phone number (e.g. +15551234567)."))
        return
    }
    val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
        override fun onVerificationCompleted(credential: PhoneAuthCredential) {
            onResult(PhoneOtpSendResult.AutoVerified(credential))
        }

        override fun onVerificationFailed(e: FirebaseException) {
            Log.w(AUTH_TAG, "Phone OTP verification failed", e)
            val msg = when (e) {
                is FirebaseAuthInvalidCredentialsException ->
                    "Invalid phone number or Firebase Phone Auth configuration error: ${e.localizedMessage ?: ""}"
                is FirebaseTooManyRequestsException ->
                    "SMS quota exceeded for this device/number. Please wait before retrying."
                else -> e.localizedMessage ?: "Phone verification failed."
            }
            val configHint = msg.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
                msg.contains("app-not-authorized", ignoreCase = true) ||
                msg.contains("reCAPTCHA", ignoreCase = true) ||
                msg.contains("missing", ignoreCase = true)
            onResult(PhoneOtpSendResult.Error(msg, isConsoleConfigHint = configHint))
        }

        override fun onCodeSent(
            verificationId: String,
            token: PhoneAuthProvider.ForceResendingToken
        ) {
            onResult(PhoneOtpSendResult.CodeSent(verificationId, token))
        }
    }

    val builder = PhoneAuthOptions.newBuilder(Firebase.auth)
        .setPhoneNumber(e164Phone)
        .setTimeout(60L, TimeUnit.SECONDS)
        .setActivity(activity)
        .setCallbacks(callbacks)
    if (resendToken != null) {
        builder.setForceResendingToken(resendToken)
    }
    PhoneAuthProvider.verifyPhoneNumber(builder.build())
}

suspend fun completePhoneSignIn(credential: PhoneAuthCredential): PhoneCredentialOutcome {
    return try {
        val res = Firebase.auth.signInWithCredential(credential).await()
        val user = res.user ?: return PhoneCredentialOutcome.Error("Sign-in succeeded without user record.")
        PhoneCredentialOutcome.Success(user.uid, user.phoneNumber.orEmpty())
    } catch (e: FirebaseAuthUserCollisionException) {
        PhoneCredentialOutcome.AccountConflict(
            "This phone number is already associated with another CampusConnect account. Sign in with your original method instead."
        )
    } catch (e: FirebaseAuthInvalidCredentialsException) {
        PhoneCredentialOutcome.Error("Invalid or expired 6-digit verification code.")
    } catch (e: FirebaseAuthException) {
        PhoneCredentialOutcome.Error(e.localizedMessage ?: "Phone sign-in failed.")
    } catch (e: Exception) {
        PhoneCredentialOutcome.Error(e.localizedMessage ?: "Phone sign-in failed.")
    }
}

suspend fun linkPhoneCredentialToCurrentUser(credential: PhoneAuthCredential): PhoneCredentialOutcome {
    val currentUser = Firebase.auth.currentUser
        ?: return PhoneCredentialOutcome.Error("You must be signed in to link a phone number.")
    val expectedUid = currentUser.uid
    return try {
        val res = currentUser.linkWithCredential(credential).await()
        val updated = res.user ?: currentUser
        PhoneCredentialOutcome.Success(updated.uid.ifBlank { expectedUid }, updated.phoneNumber.orEmpty())
    } catch (e: FirebaseAuthUserCollisionException) {
        // Never auto-merge accounts on collision; keep original Google UID untouched.
        PhoneCredentialOutcome.AccountConflict(
            "Phone number already belongs to a different account. Your Google account was kept unchanged to protect your data."
        )
    } catch (e: FirebaseAuthInvalidCredentialsException) {
        PhoneCredentialOutcome.Error("Invalid or expired 6-digit verification code.")
    } catch (e: FirebaseAuthException) {
        if (e.errorCode == "ERROR_PROVIDER_ALREADY_LINKED") {
            PhoneCredentialOutcome.AccountConflict("A phone number is already linked to this account.")
        } else {
            PhoneCredentialOutcome.Error(e.localizedMessage ?: "Could not link phone number.")
        }
    } catch (e: Exception) {
        PhoneCredentialOutcome.Error(e.localizedMessage ?: "Could not link phone number.")
    }
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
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
            val cred = credentialManager.getCredential(context, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    val activity = context as? Activity
    if (activity == null) {
        onAuthError("Unable to find host activity for Google Sign-In")
        return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type returned by Credential Manager")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(AUTH_TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Sign in failed")
        }
    }
}

fun signOutCampusUser(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    beforeSignOut: suspend () -> Unit = {},
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                beforeSignOut()
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Pre-signout cleanup warning: ${e.message}")
            }
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}
