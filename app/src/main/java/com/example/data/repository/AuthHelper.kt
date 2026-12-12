package com.example.data.repository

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
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthMissingActivityForRecaptchaException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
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

tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

object PhoneAuthValidation {
    private val E164_REGEX = Regex("^\\+[1-9][0-9]{6,14}$")

    private val COUNTRY_NATIONAL_LENGTHS: Map<String, IntRange> = mapOf(
        "1" to 10..10,
        "33" to 9..9,
        "44" to 9..10,
        "49" to 5..11,
        "61" to 9..9,
        "81" to 9..10,
        "91" to 10..10
    )

    private val TRUNK_ZERO_COUNTRIES = setOf("33", "44", "49", "61", "81", "91")

    fun maxNationalDigits(countryCode: String): Int {
        val ccDigits = countryCode.filter { it.isDigit() }
        if (ccDigits.isEmpty()) return 15
        COUNTRY_NATIONAL_LENGTHS[ccDigits]?.let { return it.last }
        return (15 - ccDigits.length).coerceIn(1, 14)
    }

    fun splitPastedE164(rawInput: String, knownCodes: List<String>): Pair<String, String>? {
        val trimmed = rawInput.trim()
        if (!trimmed.startsWith("+")) return null
        val allDigits = trimmed.filter { it.isDigit() }
        if (allDigits.isEmpty()) return null

        val knownDigitCodes = knownCodes
            .map { it to it.filter { ch -> ch.isDigit() } }
            .filter { it.second.isNotEmpty() }
            .sortedByDescending { it.second.length }

        for ((code, digits) in knownDigitCodes) {
            if (allDigits.startsWith(digits) && allDigits.length > digits.length) {
                val national = stripTrunkZero(digits, allDigits.drop(digits.length))
                return code to national
            }
        }

        val spacedPrefix = Regex("^\\+(\\d{1,3})[\\s\\-()]+(.+)$").matchEntire(trimmed)
        if (spacedPrefix != null) {
            val cc = spacedPrefix.groupValues[1]
            val restDigits = stripTrunkZero(cc, spacedPrefix.groupValues[2].filter { it.isDigit() })
            return "+$cc" to restDigits
        }
        return null
    }

    private fun stripTrunkZero(ccDigits: String, nationalDigits: String): String {
        val minLen = COUNTRY_NATIONAL_LENGTHS[ccDigits]?.first ?: 7
        if (ccDigits in TRUNK_ZERO_COUNTRIES && nationalDigits.startsWith("0")) {
            val stripped = nationalDigits.trimStart('0')
            if (stripped.length >= minLen) return stripped
        }
        return nationalDigits
    }

    fun formatE164(countryCode: String, nationalNumber: String): String {
        val ccDigits = countryCode.filter { it.isDigit() }
        if (ccDigits.isEmpty()) return ""

        val trimmed = nationalNumber.trim()
        var numDigits = if (trimmed.startsWith("+")) {
            val fullDigits = trimmed.filter { it.isDigit() }
            if (fullDigits.isEmpty()) return ""
            if (!fullDigits.startsWith(ccDigits)) return "+$fullDigits"
            fullDigits.drop(ccDigits.length)
        } else {
            nationalNumber.filter { it.isDigit() }
        }
        if (numDigits.isEmpty()) return ""

        numDigits = stripTrunkZero(ccDigits, numDigits)

        val expectedRange = COUNTRY_NATIONAL_LENGTHS[ccDigits]
        val maxLen = expectedRange?.last ?: (15 - ccDigits.length)
        val minLen = expectedRange?.first ?: 7
        if (numDigits.startsWith(ccDigits) && numDigits.length > maxLen) {
            val afterDrop = stripTrunkZero(ccDigits, numDigits.drop(ccDigits.length))
            val validStripped = if (expectedRange != null) {
                afterDrop.length in expectedRange
            } else {
                afterDrop.length >= minLen
            }
            if (validStripped) {
                numDigits = afterDrop
            }
        }

        return if (numDigits.isEmpty()) "" else "+$ccDigits$numDigits"
    }

    fun validatePhoneInput(countryCode: String, nationalNumber: String): String? {
        val ccDigits = countryCode.filter { it.isDigit() }
        if (ccDigits.isEmpty() || ccDigits.startsWith("0")) {
            return "Enter a valid country calling code (e.g. +1 or +91)."
        }
        if (nationalNumber.none { it.isDigit() }) return null

        val e164 = formatE164(countryCode, nationalNumber)
        if (e164.isEmpty()) return null

        val expectedRange = COUNTRY_NATIONAL_LENGTHS[ccDigits]
        if (expectedRange != null && e164.startsWith("+$ccDigits")) {
            val nationalDigits = e164.drop(1 + ccDigits.length)
            val nationalLen = nationalDigits.length
            if (nationalLen < expectedRange.first) {
                val expectedText = if (expectedRange.first == expectedRange.last) {
                    "${expectedRange.first}"
                } else {
                    "${expectedRange.first}–${expectedRange.last}"
                }
                return "Too short for +$ccDigits (expected $expectedText digits, got $nationalLen)."
            }
            if (nationalLen > expectedRange.last) {
                val strippedLen = if (nationalDigits.startsWith(ccDigits)) {
                    nationalDigits.length - ccDigits.length
                } else {
                    -1
                }
                return if (strippedLen in expectedRange) {
                    "Too many digits for +$ccDigits (max ${expectedRange.last} local digits, got $nationalLen). Do not repeat the country code."
                } else {
                    "Too many digits for +$ccDigits (max ${expectedRange.last} local digits, got $nationalLen). Please check your number."
                }
            }
        } else {
            val totalDigits = e164.removePrefix("+").length
            if (totalDigits < 7) {
                return "Phone number is too short (minimum 7 digits including country code)."
            }
            if (totalDigits > 15) {
                return "Phone number is too long (maximum 15 digits including country code)."
            }
        }

        return if (isValidE164(e164)) null else "Enter a valid E.164 phone number."
    }

    fun isValidForCountry(countryCode: String, nationalNumber: String): Boolean {
        if (nationalNumber.none { it.isDigit() }) return false
        if (validatePhoneInput(countryCode, nationalNumber) != null) return false
        return isValidE164(formatE164(countryCode, nationalNumber))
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

internal fun classifyPhoneVerificationFailure(
    rawMessage: String?,
    errorCode: String? = null,
    isInvalidCredentials: Boolean = false,
    isTooManyRequests: Boolean = false,
    isMissingActivity: Boolean = false
): PhoneOtpSendResult.Error {
    val msg = rawMessage.orEmpty()
    val code = errorCode.orEmpty()
    val isTooLong = msg.contains("TOO_LONG", ignoreCase = true)
    val isTooShort = msg.contains("TOO_SHORT", ignoreCase = true)
    val isInvalidPhoneNumber = msg.contains("INVALID_PHONE_NUMBER", ignoreCase = true)
    val isNumberFormatError = isTooLong || isTooShort || isInvalidPhoneNumber
    val isWebCanceled =
        code == "ERROR_WEB_CONTEXT_CANCELED" ||
            msg.contains("web operation was canceled", ignoreCase = true) ||
            msg.contains("canceled by the user", ignoreCase = true)
    val isPlayIntegrityOrRecaptcha =
        isMissingActivity ||
            isWebCanceled ||
            msg.contains("Integrity", ignoreCase = true) ||
            msg.contains("Play Store", ignoreCase = true) ||
            msg.contains("CANNOT_BIND_TO_SERVICE", ignoreCase = true) ||
            msg.contains("reCAPTCHA", ignoreCase = true) ||
            msg.contains("siteKey", ignoreCase = true) ||
            code == "ERROR_CAPTCHA_CHECK_FAILED" ||
            code == "ERROR_MISSING_CLIENT_IDENTIFIER"
    val isConsoleNotConfigured =
        msg.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
            msg.contains("app-not-authorized", ignoreCase = true) ||
            msg.contains("missing", ignoreCase = true) ||
            code == "ERROR_OPERATION_NOT_ALLOWED" ||
            code == "ERROR_APP_NOT_AUTHORIZED" ||
            code == "ERROR_INVALID_APP_CREDENTIAL"

    val userMessage = when {
        isTooLong ->
            "Phone number is too long for the selected country code. Enter only your local number without repeating the country code."
        isTooShort ->
            "Phone number is too short. Enter all digits of your local phone number."
        isInvalidPhoneNumber ->
            "Phone number format is invalid. Check the selected country code and digits."
        isTooManyRequests ->
            "SMS quota exceeded for this device/number. Please wait before retrying."
        isWebCanceled ->
            "reCAPTCHA verification was canceled before completion. Please finish the browser check or use Google Sign-In."
        isPlayIntegrityOrRecaptcha ->
            "App verification (Play Integrity / reCAPTCHA) could not complete on this emulator or Play Store build."
        isInvalidCredentials ->
            "Invalid phone number or Firebase Phone Auth configuration error: $msg"
        else -> msg.ifBlank { "Phone verification failed." }
    }
    return PhoneOtpSendResult.Error(
        message = userMessage,
        isConsoleConfigHint = !isNumberFormatError &&
            (isPlayIntegrityOrRecaptcha || isConsoleNotConfigured || isInvalidCredentials)
    )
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
            onResult(
                classifyPhoneVerificationFailure(
                    rawMessage = e.localizedMessage,
                    errorCode = (e as? FirebaseAuthException)?.errorCode,
                    isInvalidCredentials = e is FirebaseAuthInvalidCredentialsException,
                    isTooManyRequests = e is FirebaseTooManyRequestsException,
                    isMissingActivity = e is FirebaseAuthMissingActivityForRecaptchaException
                )
            )
        }

        override fun onCodeSent(
            verificationId: String,
            token: PhoneAuthProvider.ForceResendingToken
        ) {
            onResult(PhoneOtpSendResult.CodeSent(verificationId, token))
        }
    }

    try {
        val builder = PhoneAuthOptions.newBuilder(Firebase.auth)
            .setPhoneNumber(e164Phone)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
        if (resendToken != null) {
            builder.setForceResendingToken(resendToken)
        }
        PhoneAuthProvider.verifyPhoneNumber(builder.build())
    } catch (e: Exception) {
        Log.w(AUTH_TAG, "Phone OTP failed to start verification", e)
        onResult(
            classifyPhoneVerificationFailure(
                rawMessage = e.localizedMessage,
                errorCode = (e as? FirebaseAuthException)?.errorCode,
                isInvalidCredentials = e is FirebaseAuthInvalidCredentialsException,
                isTooManyRequests = e is FirebaseTooManyRequestsException,
                isMissingActivity = e is FirebaseAuthMissingActivityForRecaptchaException
            )
        )
    }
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

suspend fun updateLinkedPhoneCredential(credential: PhoneAuthCredential): PhoneCredentialOutcome {
    val currentUser = Firebase.auth.currentUser
        ?: return PhoneCredentialOutcome.Error("You must be signed in to update your phone number.")
    val expectedUid = currentUser.uid
    return try {
        currentUser.updatePhoneNumber(credential).await()
        currentUser.reload().await()
        val updated = Firebase.auth.currentUser ?: currentUser
        PhoneCredentialOutcome.Success(updated.uid.ifBlank { expectedUid }, updated.phoneNumber.orEmpty())
    } catch (e: FirebaseAuthUserCollisionException) {
        PhoneCredentialOutcome.AccountConflict(
            "Phone number already belongs to a different account. Your profile was kept unchanged."
        )
    } catch (e: FirebaseAuthInvalidCredentialsException) {
        PhoneCredentialOutcome.Error("Invalid or expired 6-digit verification code.")
    } catch (e: FirebaseAuthRecentLoginRequiredException) {
        PhoneCredentialOutcome.Error("Please sign out and sign back in recently before changing your phone number.")
    } catch (e: FirebaseAuthException) {
        PhoneCredentialOutcome.Error(e.localizedMessage ?: "Could not update phone number.")
    } catch (e: Exception) {
        PhoneCredentialOutcome.Error(e.localizedMessage ?: "Could not update phone number.")
    }
}

suspend fun unlinkPhoneCredential(): PhoneCredentialOutcome {
    val currentUser = Firebase.auth.currentUser
        ?: return PhoneCredentialOutcome.Error("You must be signed in to unlink a phone number.")
    val signInProviders = currentUser.providerData
        .map { it.providerId }
        .filter { it.isNotBlank() && it != "firebase" }
        .distinct()
    if (signInProviders.size <= 1 && signInProviders.contains(PhoneAuthProvider.PROVIDER_ID)) {
        return PhoneCredentialOutcome.Error(
            "Your account only uses Phone sign-in. Sign in with Google before unlinking your phone number."
        )
    }
    return try {
        val updatedUser = currentUser.unlink(PhoneAuthProvider.PROVIDER_ID).await().user ?: currentUser
        updatedUser.reload().await()
        PhoneCredentialOutcome.Success(updatedUser.uid, "")
    } catch (e: FirebaseAuthRecentLoginRequiredException) {
        PhoneCredentialOutcome.Error("Please sign out and sign back in recently before unlinking your phone number.")
    } catch (e: FirebaseAuthException) {
        PhoneCredentialOutcome.Error(e.localizedMessage ?: "Could not unlink phone number.")
    } catch (e: Exception) {
        PhoneCredentialOutcome.Error(e.localizedMessage ?: "Could not unlink phone number.")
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
    val activity = context.findHostActivity()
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
        } catch (e: NoCredentialException) {
            Log.w(AUTH_TAG, "No Google credential available on device: ${e.message}")
            onAuthError("No Google account is available on this device. Add one in Settings or use Phone OTP.")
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
