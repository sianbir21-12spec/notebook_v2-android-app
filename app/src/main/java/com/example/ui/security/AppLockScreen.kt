package com.example.ui.security

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.data.preferences.AppLockState
import com.example.data.preferences.PinVerifyResult
import com.example.data.preferences.PreferencesRepository
import com.example.ui.theme.LocalCampusPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

@Composable
fun AppLockScreen(
    appLockState: AppLockState,
    onVerifyPin: suspend (String) -> PinVerifyResult,
    onUnlocked: () -> Unit,
    onSignOutRequested: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val scope = rememberCoroutineScope()
    val palette = LocalCampusPalette.current

    var enteredPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var isVerifying by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val effectiveLockoutUntilMs = remember(appLockState.lockoutUntilMs, appLockState.failedAttempts) {
        PreferencesRepository.effectiveLockoutUntilMs(
            lockoutUntilMs = appLockState.lockoutUntilMs,
            failedAttempts = appLockState.failedAttempts,
            nowMs = SystemClock.elapsedRealtime()
        )
    }

    val lockoutRemainingSec = ((effectiveLockoutUntilMs - nowMs) / 1000L).coerceAtLeast(0L)
    val isLockedOut = lockoutRemainingSec > 0L

    LaunchedEffect(effectiveLockoutUntilMs) {
        while (SystemClock.elapsedRealtime() < effectiveLockoutUntilMs) {
            nowMs = SystemClock.elapsedRealtime()
            delay(500L)
        }
        nowMs = SystemClock.elapsedRealtime()
    }

    val biometricAvailable = remember(context) {
        val mgr = BiometricManager.from(context)
        mgr.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    fun launchBiometricPrompt() {
        if (activity == null || !biometricAvailable || !appLockState.biometricEnabled || isLockedOut) return
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onUnlocked()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_USER_CANCELED
                    ) {
                        errorMsg = errString.toString()
                    }
                }
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock CampusConnect")
            .setSubtitle("Verify your identity to access chats and sessions")
            .setNegativeButtonText("Use PIN")
            .build()
        prompt.authenticate(promptInfo)
    }

    LaunchedEffect(Unit) {
        if (appLockState.biometricEnabled && biometricAvailable && !isLockedOut) {
            launchBiometricPrompt()
        }
    }

    fun submitCandidate(pin: String) {
        if (isVerifying || isLockedOut || pin.length < 4) return
        isVerifying = true
        errorMsg = null
        scope.launch {
            val result = onVerifyPin(pin)
            isVerifying = false
            if (result.verified) {
                enteredPin = ""
                onUnlocked()
            } else {
                enteredPin = ""
                val remaining = ((result.lockoutUntilMs - SystemClock.elapsedRealtime()) / 1000L).coerceAtLeast(0L)
                errorMsg = if (remaining > 0L) {
                    "Too many failed attempts. Locked for ${remaining}s."
                } else {
                    "Incorrect PIN. ${result.failedAttempts} failed attempt(s)."
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = palette.surfaceElevated,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 380.dp)
                .border(1.dp, palette.borderSubtle, RoundedCornerShape(28.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "App Lock",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Text(
                    text = "CampusConnect Locked",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (isLockedOut) {
                        "Too many attempts. Try again in ${lockoutRemainingSec}s."
                    } else {
                        "Enter your 4–6 digit PIN to continue"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isLockedOut) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )

                // PIN Dots
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    repeat(6) { idx ->
                        val filled = idx < enteredPin.length
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    if (filled) MaterialTheme.colorScheme.primary
                                    else palette.surfaceCard
                                )
                                .border(1.dp, palette.borderSubtle, CircleShape)
                        )
                    }
                }

                if (!errorMsg.isNullOrBlank()) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9")
                )
                rows.forEach { rowDigits ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        rowDigits.forEach { d ->
                            KeypadButton(
                                label = d,
                                enabled = !isLockedOut && !isVerifying,
                                onClick = {
                                    if (enteredPin.length < 6) {
                                        enteredPin += d
                                        errorMsg = null
                                    }
                                }
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (appLockState.biometricEnabled && biometricAvailable) {
                        Surface(
                            color = palette.surfaceCard,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !isLockedOut) { launchBiometricPrompt() }
                                .testTag("applock_biometric_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Fingerprint,
                                    contentDescription = "Unlock with Biometrics",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.size(64.dp))
                    }

                    KeypadButton(
                        label = "0",
                        enabled = !isLockedOut && !isVerifying,
                        onClick = {
                            if (enteredPin.length < 6) {
                                enteredPin += "0"
                                errorMsg = null
                            }
                        }
                    )

                    Surface(
                        color = palette.surfaceCard,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .clickable(enabled = enteredPin.isNotEmpty()) {
                                enteredPin = enteredPin.dropLast(1)
                            }
                            .testTag("applock_backspace_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Backspace,
                                contentDescription = "Backspace",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                androidx.compose.material3.Button(
                    onClick = { submitCandidate(enteredPin) },
                    enabled = enteredPin.length >= 4 && !isLockedOut && !isVerifying,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("applock_unlock_button")
                ) {
                    Text(if (isVerifying) "Checking…" else "Unlock")
                }

                TextButton(onClick = onSignOutRequested) {
                    Text("Forgot PIN? Sign Out", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun KeypadButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalCampusPalette.current
    Surface(
        color = palette.surfaceCard,
        shape = CircleShape,
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .border(1.dp, palette.borderSubtle, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("applock_key_$label")
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            )
        }
    }
}
