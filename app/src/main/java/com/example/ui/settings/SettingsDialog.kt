package com.example.ui.settings

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.preferences.AppLockState
import com.example.data.preferences.NotificationPreferences
import com.example.data.preferences.PinVerifyResult
import com.example.ui.theme.CampusBrightnessMode
import com.example.ui.theme.CampusThemeMode
import com.example.ui.theme.LocalCampusPalette
import com.example.util.NotificationHelper
import kotlinx.coroutines.launch

@Composable
fun SettingsDialog(
    currentTheme: CampusThemeMode,
    currentBrightness: CampusBrightnessMode,
    notificationPrefs: NotificationPreferences,
    appLockState: AppLockState,
    onSelectTheme: (CampusThemeMode) -> Unit,
    onSelectBrightness: (CampusBrightnessMode) -> Unit,
    onUpdateNotificationPrefs: (NotificationPreferences) -> Unit,
    onConfigureAppLock: (pin: String, biometricEnabled: Boolean) -> Unit,
    onDisableAppLock: () -> Unit,
    onVerifyCurrentPin: suspend (String) -> PinVerifyResult = { PinVerifyResult(true, 0, 0L) },
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalCampusPalette.current
    var hasNotifPermission by remember { mutableStateOf(NotificationHelper.hasNotificationPermission(context)) }
    var showPinSetup by remember { mutableStateOf(false) }
    var showDisablePinConfirm by remember { mutableStateOf(false) }
    var pinDraft by remember { mutableStateOf("") }
    var disablePinDraft by remember { mutableStateOf("") }
    var disablePinError by remember { mutableStateOf<String?>(null) }
    var isVerifyingDisablePin by remember { mutableStateOf(false) }
    var bioEnabledDraft by remember(appLockState.biometricEnabled) { mutableStateOf(appLockState.biometricEnabled) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted
        if (granted) {
            NotificationHelper.postLocalAlert(
                context = context,
                title = "CampusConnect Alerts Enabled",
                body = "You'll receive alerts when classmates message inactive rooms."
            )
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = palette.surfaceElevated,
            tonalElevation = 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close settings dialog")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Appearance Mode",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CampusBrightnessMode.entries.forEach { bMode ->
                        FilterChip(
                            selected = bMode == currentBrightness,
                            onClick = { onSelectBrightness(bMode) },
                            label = { Text(bMode.label) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("brightness_option_${bMode.key}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Color Theme",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))

                CampusThemeMode.entries.forEach { mode ->
                    val isSelected = mode == currentTheme
                    Surface(
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        else palette.surfaceCard,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else palette.borderSubtle,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { onSelectTheme(mode) }
                            .testTag("theme_option_${mode.key}")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(text = mode.emoji, style = MaterialTheme.typography.titleLarge)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = mode.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected theme",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "App Lock & Biometrics",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (appLockState.enabled) "Protected with PBKDF2 PIN + Keystore"
                    else "Require a 4–6 digit PIN or biometrics when opening CampusConnect",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))

                if (showDisablePinConfirm) {
                    OutlinedTextField(
                        value = disablePinDraft,
                        onValueChange = { input ->
                            disablePinDraft = input.filter { it.isDigit() }.take(6)
                            disablePinError = null
                        },
                        label = { Text("Confirm Current PIN to Disable") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("confirm_disable_pin_input")
                    )
                    if (!disablePinError.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = disablePinError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                showDisablePinConfirm = false
                                disablePinDraft = ""
                                disablePinError = null
                            },
                            enabled = !isVerifyingDisablePin,
                            modifier = Modifier.weight(1f)
                        ) { Text("Cancel") }
                        Button(
                            onClick = {
                                isVerifyingDisablePin = true
                                disablePinError = null
                                scope.launch {
                                    val res = onVerifyCurrentPin(disablePinDraft)
                                    isVerifyingDisablePin = false
                                    if (res.verified) {
                                        showDisablePinConfirm = false
                                        disablePinDraft = ""
                                        onDisableAppLock()
                                    } else {
                                        disablePinDraft = ""
                                        val rem = ((res.lockoutUntilMs - SystemClock.elapsedRealtime()) / 1000L).coerceAtLeast(0L)
                                        disablePinError = if (rem > 0L) {
                                            "Too many attempts. Locked for ${rem}s."
                                        } else {
                                            "Incorrect PIN. ${res.failedAttempts} failed attempt(s)."
                                        }
                                    }
                                }
                            },
                            enabled = !isVerifyingDisablePin && disablePinDraft.length in 4..6,
                            modifier = Modifier.weight(1f).testTag("confirm_disable_applock_button")
                        ) { Text(if (isVerifyingDisablePin) "Verifying…" else "Confirm Disable") }
                    }
                } else if (showPinSetup) {
                    OutlinedTextField(
                        value = pinDraft,
                        onValueChange = { input -> pinDraft = input.filter { it.isDigit() }.take(6) },
                        label = { Text("Enter 4–6 Digit PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("applock_setup_pin_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Allow Biometric Unlock", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = bioEnabledDraft, onCheckedChange = { bioEnabledDraft = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                showPinSetup = false
                                pinDraft = ""
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Cancel") }
                        Button(
                            onClick = {
                                onConfigureAppLock(pinDraft, bioEnabledDraft)
                                showPinSetup = false
                                pinDraft = ""
                            },
                            enabled = pinDraft.length in 4..6,
                            modifier = Modifier.weight(1f).testTag("save_applock_pin_button")
                        ) { Text("Save PIN") }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { showPinSetup = true },
                            modifier = Modifier.weight(1f).testTag("configure_applock_button")
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (appLockState.enabled) "Change PIN" else "Enable App Lock")
                        }
                        if (appLockState.enabled) {
                            OutlinedButton(
                                onClick = {
                                    disablePinError = null
                                    disablePinDraft = ""
                                    showDisablePinConfirm = true
                                },
                                modifier = Modifier.testTag("disable_applock_button")
                            ) {
                                Text("Disable", color = palette.dangerRose)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Categorized Notification Alerts",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))

                NotifToggleRow(
                    title = "Inactive Channel Alerts",
                    subtitle = "Messages in other channels",
                    checked = notificationPrefs.notifyInactiveChannels
                ) { onUpdateNotificationPrefs(notificationPrefs.copy(notifyInactiveChannels = it)) }

                NotifToggleRow(
                    title = "Direct Message Alerts",
                    subtitle = "Private classmate messages",
                    checked = notificationPrefs.notifyDirectMessages
                ) { onUpdateNotificationPrefs(notificationPrefs.copy(notifyDirectMessages = it)) }

                NotifToggleRow(
                    title = "Campus Broadcasts",
                    subtitle = "Announcements from campus staff",
                    checked = notificationPrefs.notifyBroadcasts
                ) { onUpdateNotificationPrefs(notificationPrefs.copy(notifyBroadcasts = it)) }

                NotifToggleRow(
                    title = "Arcade Records",
                    subtitle = "Classic game high-score alerts",
                    checked = notificationPrefs.notifyArcade
                ) { onUpdateNotificationPrefs(notificationPrefs.copy(notifyArcade = it)) }

                NotifToggleRow(
                    title = "Security Alerts",
                    subtitle = "Phone linking & session changes",
                    checked = notificationPrefs.notifySecurity
                ) { onUpdateNotificationPrefs(notificationPrefs.copy(notifySecurity = it)) }

                Spacer(modifier = Modifier.height(12.dp))

                if (!hasNotifPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Button(
                        onClick = { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("enable_notifications_button")
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Allow Device Notifications")
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            NotificationHelper.postLocalAlert(
                                context = context,
                                title = "CampusConnect Test Alert",
                                body = "Categorized notifications are working smoothly!"
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("test_notification_button")
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Send Test Notification")
                    }
                }
            }
        }
    }
}

@Composable
private fun NotifToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
