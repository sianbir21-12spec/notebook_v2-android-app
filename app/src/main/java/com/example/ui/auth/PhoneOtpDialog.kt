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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.data.repository.linkPhoneCredentialToCurrentUser
import com.example.data.repository.sendPhoneOtp
import com.example.ui.theme.LocalCampusPalette
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class PhoneOtpMode {
    SIGN_IN,
    LINK_EXISTING_ACCOUNT
}

private val COUNTRY_CODES = listOf(
    "+1" to "US / Canada (+1)",
    "+91" to "India (+91)",
    "+44" to "UK (+44)",
    "+61" to "Australia (+61)",
    "+49" to "Germany (+49)",
    "+81" to "Japan (+81)"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneOtpDialog(
    mode: PhoneOtpMode,
    onDismiss: () -> Unit,
    onSuccess: (phoneNumber: String) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val palette = LocalCampusPalette.current

    var selectedCountryCode by remember { mutableStateOf("+1") }
    var countryDropdownExpanded by remember { mutableStateOf(false) }
    var nationalNumber by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var resendToken by remember { mutableStateOf<PhoneAuthProvider.ForceResendingToken?>(null) }
    var resendCooldownSec by remember { mutableIntStateOf(0) }
    var isBusy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(resendCooldownSec) {
        if (resendCooldownSec > 0) {
            delay(1000L)
            resendCooldownSec -= 1
        }
    }

    val fullE164 = remember(selectedCountryCode, nationalNumber) {
        PhoneAuthValidation.formatE164(selectedCountryCode, nationalNumber)
    }

    suspend fun processOutcome(outcome: PhoneCredentialOutcome) {
        isBusy = false
        when (outcome) {
            is PhoneCredentialOutcome.Success -> onSuccess(outcome.phoneNumber.ifBlank { fullE164 })
            is PhoneCredentialOutcome.AccountConflict -> errorMessage = outcome.message
            is PhoneCredentialOutcome.Error -> errorMessage = outcome.message
        }
    }

    fun triggerSend(isResend: Boolean) {
        if (activity == null) {
            errorMessage = "Activity context unavailable for Phone Auth."
            return
        }
        errorMessage = null
        infoMessage = null
        isBusy = true
        sendPhoneOtp(
            activity = activity,
            e164Phone = fullE164,
            resendToken = if (isResend) resendToken else null
        ) { result ->
            when (result) {
                is PhoneOtpSendResult.CodeSent -> {
                    isBusy = false
                    verificationId = result.verificationId
                    resendToken = result.resendToken
                    resendCooldownSec = 60
                    infoMessage = "6-digit SMS code sent to $fullE164."
                }
                is PhoneOtpSendResult.AutoVerified -> {
                    scope.launch {
                        val outcome = if (mode == PhoneOtpMode.LINK_EXISTING_ACCOUNT) {
                            linkPhoneCredentialToCurrentUser(result.credential)
                        } else {
                            completePhoneSignIn(result.credential)
                        }
                        processOutcome(outcome)
                    }
                }
                is PhoneOtpSendResult.Error -> {
                    isBusy = false
                    errorMessage = if (result.isConsoleConfigHint) {
                        "${result.message}\n\nNote: Ensure Phone Authentication & SHA-1/Play Integrity are enabled in Firebase Console."
                    } else {
                        result.message
                    }
                }
            }
        }
    }

    Dialog(onDismissRequest = { if (!isBusy) onDismiss() }) {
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
                            text = if (mode == PhoneOtpMode.LINK_EXISTING_ACCOUNT) {
                                "Link Phone Number"
                            } else {
                                "Phone OTP Sign-In"
                            },
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    IconButton(onClick = onDismiss, enabled = !isBusy) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close phone verification")
                    }
                }

                Text(
                    text = if (mode == PhoneOtpMode.LINK_EXISTING_ACCOUNT) {
                        "Verify a phone number via Firebase SMS OTP. Your existing Google UID, profile, and chats remain untouched."
                    } else {
                        "Sign in securely with a one-time SMS code via Firebase Phone Auth."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (verificationId == null) {
                    ExposedDropdownMenuBox(
                        expanded = countryDropdownExpanded,
                        onExpandedChange = { countryDropdownExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = COUNTRY_CODES.firstOrNull { it.first == selectedCountryCode }?.second
                                ?: selectedCountryCode,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Country / Region") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = countryDropdownExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = countryDropdownExpanded,
                            onDismissRequest = { countryDropdownExpanded = false }
                        ) {
                            COUNTRY_CODES.forEach { (code, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        selectedCountryCode = code
                                        countryDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = nationalNumber,
                        onValueChange = { input ->
                            nationalNumber = input.filter { it.isDigit() || it == ' ' || it == '-' }.take(18)
                        },
                        label = { Text("Phone Number") },
                        placeholder = { Text("555 123 4567") },
                        supportingText = {
                            if (fullE164.isNotBlank()) Text("E.164 format: $fullE164")
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("phone_number_input")
                    )

                    Button(
                        onClick = { triggerSend(isResend = false) },
                        enabled = !isBusy && PhoneAuthValidation.isValidE164(fullE164),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("send_otp_button")
                    ) {
                        if (isBusy) {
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
                        value = otpCode,
                        onValueChange = { input ->
                            otpCode = input.filter { it.isDigit() }.take(6)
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
                            val vid = verificationId ?: return@Button
                            errorMessage = null
                            isBusy = true
                            val cred = PhoneAuthProvider.getCredential(vid, otpCode)
                            scope.launch {
                                val outcome = if (mode == PhoneOtpMode.LINK_EXISTING_ACCOUNT) {
                                    linkPhoneCredentialToCurrentUser(cred)
                                } else {
                                    completePhoneSignIn(cred)
                                }
                                processOutcome(outcome)
                            }
                        },
                        enabled = !isBusy && PhoneAuthValidation.isValidOtpCode(otpCode),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("verify_otp_button")
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Verifying…")
                        } else {
                            Text(
                                if (mode == PhoneOtpMode.LINK_EXISTING_ACCOUNT) "Verify & Link Phone"
                                else "Verify & Sign In"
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
                                verificationId = null
                                otpCode = ""
                                errorMessage = null
                            },
                            enabled = !isBusy
                        ) {
                            Text("Change Number")
                        }
                        OutlinedButton(
                            onClick = { triggerSend(isResend = true) },
                            enabled = !isBusy && resendCooldownSec == 0
                        ) {
                            Text(
                                if (resendCooldownSec > 0) "Resend (${resendCooldownSec}s)"
                                else "Resend Code"
                            )
                        }
                    }
                }

                if (!infoMessage.isNullOrBlank()) {
                    Text(
                        text = infoMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage!!,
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
