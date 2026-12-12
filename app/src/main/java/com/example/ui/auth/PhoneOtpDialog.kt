package com.example.ui.auth

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.data.repository.PhoneAuthValidation
import com.example.data.repository.PhoneCredentialOutcome
import com.example.data.repository.PhoneOtpSendResult
import com.example.data.repository.completePhoneSignIn
import com.example.data.repository.findHostActivity
import com.example.data.repository.linkPhoneCredentialToCurrentUser
import com.example.data.repository.sendPhoneOtp
import com.example.data.repository.updateLinkedPhoneCredential
import com.example.ui.theme.LocalCampusPalette
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class PhoneOtpMode {
    SIGN_IN,
    LINK_EXISTING_ACCOUNT,
    UPDATE_LINKED_PHONE
}

@Immutable
private data class PhoneOtpUiState(
    val selectedCountryCode: String = "+1",
    val customCountryCode: String = "+",
    val countryDropdownExpanded: Boolean = false,
    val nationalNumber: String = "",
    val otpCode: String = "",
    val verificationId: String? = null,
    val resendCooldownSec: Int = 0,
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null
)

private const val CUSTOM_COUNTRY_KEY = "CUSTOM"

private val COUNTRY_CODES = listOf(
    "+1" to "US / Canada (+1)",
    "+91" to "India (+91)",
    "+44" to "UK (+44)",
    "+61" to "Australia (+61)",
    "+49" to "Germany (+49)",
    "+81" to "Japan (+81)",
    CUSTOM_COUNTRY_KEY to "Other country code (+…)"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneOtpDialog(
    mode: PhoneOtpMode,
    onDismiss: () -> Unit,
    onSuccess: (phoneNumber: String) -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findHostActivity() }
    val scope = rememberCoroutineScope()
    val palette = LocalCampusPalette.current

    var uiState by remember { mutableStateOf(PhoneOtpUiState()) }
    var resendToken by remember { mutableStateOf<PhoneAuthProvider.ForceResendingToken?>(null) }

    LaunchedEffect(uiState.resendCooldownSec) {
        if (uiState.resendCooldownSec > 0) {
            delay(1000L)
            uiState = uiState.copy(resendCooldownSec = (uiState.resendCooldownSec - 1).coerceAtLeast(0))
        }
    }

    LaunchedEffect(uiState.isBusy, uiState.verificationId) {
        if (uiState.isBusy && uiState.verificationId == null) {
            delay(65_000L)
            if (uiState.isBusy && uiState.verificationId == null) {
                uiState = uiState.copy(
                    isBusy = false,
                    errorMessage = "Verification timed out while waiting for Play Integrity / reCAPTCHA. Try Google Sign-In or test on a device with updated Google Play Services."
                )
            }
        }
    }

    val effectiveCountryCode = if (uiState.selectedCountryCode == CUSTOM_COUNTRY_KEY) {
        uiState.customCountryCode
    } else {
        uiState.selectedCountryCode
    }
    val fullE164 = remember(effectiveCountryCode, uiState.nationalNumber) {
        PhoneAuthValidation.formatE164(effectiveCountryCode, uiState.nationalNumber)
    }
    val phoneValidationError = remember(effectiveCountryCode, uiState.nationalNumber) {
        PhoneAuthValidation.validatePhoneInput(effectiveCountryCode, uiState.nationalNumber)
    }
    val canSendOtp = remember(effectiveCountryCode, uiState.nationalNumber, uiState.isBusy) {
        !uiState.isBusy && PhoneAuthValidation.isValidForCountry(effectiveCountryCode, uiState.nationalNumber)
    }

    suspend fun processOutcome(outcome: PhoneCredentialOutcome) {
        when (outcome) {
            is PhoneCredentialOutcome.Success -> {
                uiState = uiState.copy(isBusy = false)
                onSuccess(outcome.phoneNumber.ifBlank { fullE164 })
            }
            is PhoneCredentialOutcome.AccountConflict -> {
                uiState = uiState.copy(isBusy = false, errorMessage = outcome.message)
            }
            is PhoneCredentialOutcome.Error -> {
                uiState = uiState.copy(isBusy = false, errorMessage = outcome.message)
            }
        }
    }

    fun triggerSend(isResend: Boolean) {
        if (activity == null) {
            uiState = uiState.copy(errorMessage = "Activity context unavailable for Phone Auth.")
            return
        }
        val validationError = PhoneAuthValidation.validatePhoneInput(effectiveCountryCode, uiState.nationalNumber)
        if (validationError != null || !PhoneAuthValidation.isValidE164(fullE164)) {
            uiState = uiState.copy(
                errorMessage = validationError ?: "Enter a valid phone number before requesting an SMS code."
            )
            return
        }
        uiState = uiState.copy(errorMessage = null, infoMessage = null, isBusy = true)
        sendPhoneOtp(
            activity = activity,
            e164Phone = fullE164,
            resendToken = if (isResend) resendToken else null
        ) { result ->
            when (result) {
                is PhoneOtpSendResult.CodeSent -> {
                    resendToken = result.resendToken
                    uiState = uiState.copy(
                        isBusy = false,
                        verificationId = result.verificationId,
                        resendCooldownSec = 60,
                        infoMessage = "6-digit SMS code sent to $fullE164."
                    )
                }
                is PhoneOtpSendResult.AutoVerified -> {
                    scope.launch {
                        val outcome = when (mode) {
                            PhoneOtpMode.LINK_EXISTING_ACCOUNT -> linkPhoneCredentialToCurrentUser(result.credential)
                            PhoneOtpMode.UPDATE_LINKED_PHONE -> updateLinkedPhoneCredential(result.credential)
                            PhoneOtpMode.SIGN_IN -> completePhoneSignIn(result.credential)
                        }
                        processOutcome(outcome)
                    }
                }
                is PhoneOtpSendResult.Error -> {
                    val msg = if (result.isConsoleConfigHint) {
                        "${result.message}\n\nSetup note: Enable Phone Authentication + SHA-1/SHA-256 (or reCAPTCHA Enterprise) in Firebase Console, and test on a device with Google Play Store updated (emulators without Play Integrity fall back to browser reCAPTCHA). Google Sign-In works immediately."
                    } else {
                        result.message
                    }
                    uiState = uiState.copy(isBusy = false, errorMessage = msg)
                }
            }
        }
    }

    Dialog(onDismissRequest = { if (!uiState.isBusy) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = palette.surfaceElevated,
            tonalElevation = 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.PhoneAndroid,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when (mode) {
                                PhoneOtpMode.LINK_EXISTING_ACCOUNT -> "Link Phone Number"
                                PhoneOtpMode.UPDATE_LINKED_PHONE -> "Change Phone Number"
                                PhoneOtpMode.SIGN_IN -> "Phone OTP Sign-In"
                            },
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    IconButton(onClick = onDismiss, enabled = !uiState.isBusy) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close phone verification")
                    }
                }

                Text(
                    text = when (mode) {
                        PhoneOtpMode.LINK_EXISTING_ACCOUNT ->
                            "Verify a phone number via Firebase SMS OTP. Your existing Google UID, profile, and chats remain untouched."
                        PhoneOtpMode.UPDATE_LINKED_PHONE ->
                            "Verify your new phone number via Firebase SMS OTP to replace the currently linked number on this account."
                        PhoneOtpMode.SIGN_IN ->
                            "Sign in securely with a one-time SMS code via Firebase Phone Auth."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val currentVerificationId = uiState.verificationId
                if (currentVerificationId == null) {
                    ExposedDropdownMenuBox(
                        expanded = uiState.countryDropdownExpanded,
                        onExpandedChange = { expanded ->
                            uiState = uiState.copy(countryDropdownExpanded = expanded)
                        }
                    ) {
                        OutlinedTextField(
                            value = COUNTRY_CODES.firstOrNull { it.first == uiState.selectedCountryCode }?.second
                                ?: uiState.selectedCountryCode,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Country / Region") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = uiState.countryDropdownExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = uiState.countryDropdownExpanded,
                            onDismissRequest = { uiState = uiState.copy(countryDropdownExpanded = false) }
                        ) {
                            COUNTRY_CODES.forEach { (code, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        uiState = uiState.copy(
                                            selectedCountryCode = code,
                                            countryDropdownExpanded = false
                                        )
                                    }
                                )
                            }
                        }
                    }

                    if (uiState.selectedCountryCode == CUSTOM_COUNTRY_KEY) {
                        OutlinedTextField(
                            value = uiState.customCountryCode,
                            onValueChange = { input ->
                                val digits = input.filter { it.isDigit() }.take(3)
                                uiState = uiState.copy(customCountryCode = "+$digits")
                            },
                            label = { Text("Country Calling Code") },
                            placeholder = { Text("+33") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_country_code_input")
                        )
                    }

                    OutlinedTextField(
                        value = uiState.nationalNumber,
                        onValueChange = { input ->
                            val trimmedStart = input.trimStart()
                            if (trimmedStart.startsWith("+")) {
                                val knownCodes = COUNTRY_CODES.map { it.first }.filter { it != CUSTOM_COUNTRY_KEY }
                                val split = PhoneAuthValidation.splitPastedE164(trimmedStart, knownCodes)
                                if (split != null) {
                                    val (matchedCode, localDigits) = split
                                    val isKnown = matchedCode in knownCodes
                                    val cappedLocal = localDigits.take(PhoneAuthValidation.maxNationalDigits(matchedCode))
                                    uiState = if (isKnown) {
                                        uiState.copy(
                                            selectedCountryCode = matchedCode,
                                            nationalNumber = cappedLocal,
                                            errorMessage = null
                                        )
                                    } else {
                                        uiState.copy(
                                            selectedCountryCode = CUSTOM_COUNTRY_KEY,
                                            customCountryCode = matchedCode,
                                            nationalNumber = cappedLocal,
                                            errorMessage = null
                                        )
                                    }
                                    return@OutlinedTextField
                                }
                            }

                            val cleaned = input.filter { it.isDigit() || it == '+' || it == ' ' || it == '-' || it == '(' || it == ')' }
                            val rawDigits = cleaned.filter { it.isDigit() }
                            val ccDigits = effectiveCountryCode.filter { it.isDigit() }
                            val maxDigits = PhoneAuthValidation.maxNationalDigits(effectiveCountryCode)
                            val isPasteOrAutofill = input.length - uiState.nationalNumber.length > 1

                            val normalized = when {
                                cleaned.trimStart().startsWith("+") -> cleaned.take(18)
                                isPasteOrAutofill &&
                                    ccDigits.isNotEmpty() &&
                                    rawDigits.startsWith(ccDigits) &&
                                    rawDigits.length > maxDigits &&
                                    rawDigits.length - ccDigits.length <= maxDigits ->
                                    rawDigits.drop(ccDigits.length)
                                rawDigits.length > maxDigits -> {
                                    var seenDigits = 0
                                    buildString {
                                        for (ch in cleaned) {
                                            if (ch.isDigit()) {
                                                if (seenDigits < maxDigits) {
                                                    append(ch)
                                                    seenDigits++
                                                }
                                            } else if (ch != '+') {
                                                append(ch)
                                            }
                                        }
                                    }
                                }
                                else -> cleaned.replace("+", "")
                            }
                            uiState = uiState.copy(nationalNumber = normalized, errorMessage = null)
                        },
                        label = { Text("Phone Number") },
                        placeholder = { Text("555 123 4567") },
                        isError = phoneValidationError != null && uiState.nationalNumber.isNotBlank(),
                        supportingText = {
                            if (phoneValidationError != null && uiState.nationalNumber.isNotBlank()) {
                                Text(phoneValidationError, color = MaterialTheme.colorScheme.error)
                            } else if (fullE164.isNotBlank()) {
                                Text("E.164 format: $fullE164")
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("phone_number_input")
                    )

                    Button(
                        onClick = { triggerSend(isResend = false) },
                        enabled = canSendOtp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("send_otp_button")
                    ) {
                        if (uiState.isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sending SMS…")
                        } else {
                            Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Send Verification Code")
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = uiState.otpCode,
                        onValueChange = { input ->
                            uiState = uiState.copy(otpCode = input.filter { it.isDigit() }.take(6))
                        },
                        label = { Text("6-Digit Verification Code") },
                        placeholder = { Text("123456") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("otp_code_input")
                    )

                    Button(
                        onClick = {
                            val code = uiState.otpCode
                            uiState = uiState.copy(errorMessage = null, isBusy = true)
                            val cred = PhoneAuthProvider.getCredential(currentVerificationId, code)
                            scope.launch {
                                val outcome = when (mode) {
                                    PhoneOtpMode.LINK_EXISTING_ACCOUNT -> linkPhoneCredentialToCurrentUser(cred)
                                    PhoneOtpMode.UPDATE_LINKED_PHONE -> updateLinkedPhoneCredential(cred)
                                    PhoneOtpMode.SIGN_IN -> completePhoneSignIn(cred)
                                }
                                processOutcome(outcome)
                            }
                        },
                        enabled = !uiState.isBusy && PhoneAuthValidation.isValidOtpCode(uiState.otpCode),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("verify_otp_button")
                    ) {
                        if (uiState.isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Verifying…")
                        } else {
                            Text(
                                when (mode) {
                                    PhoneOtpMode.LINK_EXISTING_ACCOUNT -> "Verify & Link Phone"
                                    PhoneOtpMode.UPDATE_LINKED_PHONE -> "Verify & Update Phone"
                                    PhoneOtpMode.SIGN_IN -> "Verify & Sign In"
                                }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                uiState = uiState.copy(
                                    verificationId = null,
                                    otpCode = "",
                                    errorMessage = null
                                )
                            },
                            enabled = !uiState.isBusy
                        ) {
                            Text("Change Number")
                        }
                        OutlinedButton(
                            onClick = { triggerSend(isResend = true) },
                            enabled = !uiState.isBusy && uiState.resendCooldownSec == 0
                        ) {
                            Text(
                                if (uiState.resendCooldownSec > 0) "Resend (${uiState.resendCooldownSec}s)"
                                else "Resend Code"
                            )
                        }
                    }
                }

                val info = uiState.infoMessage
                if (!info.isNullOrBlank()) {
                    Text(
                        text = info,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                val err = uiState.errorMessage
                if (!err.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}
