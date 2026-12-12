package com.example.ui.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.model.DeviceSession
import com.example.data.model.PRESET_AVATARS
import com.example.data.model.PresenceState
import com.example.data.model.UserAvailability
import com.example.data.model.UserPrivacyPreferences
import com.example.data.model.UserPrivateInfo
import com.example.data.model.UserProfile
import com.example.data.repository.PhoneCredentialOutcome
import com.example.data.repository.unlinkPhoneCredential
import com.example.ui.auth.PhoneOtpDialog
import com.example.ui.auth.PhoneOtpMode
import com.example.ui.components.CampusAvatar
import com.example.ui.components.CampusImage
import com.example.ui.components.RoleBadge
import com.example.ui.theme.LocalCampusPalette
import com.example.util.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileDialog(
    profile: UserProfile,
    privateInfo: UserPrivateInfo?,
    privacyPreferences: UserPrivacyPreferences,
    sessions: List<DeviceSession>,
    currentSessionId: String,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        bio: String,
        classYear: String,
        major: String,
        studyGroup: String,
        availability: UserAvailability,
        availabilityNote: String,
        picture: String,
        privacy: UserPrivacyPreferences,
        onDone: (Boolean) -> Unit
    ) -> Unit,
    onPhoneLinked: (String) -> Unit,
    onPhoneUnlinked: () -> Unit = {},
    onRevokeSession: (String) -> Unit,
    onRevokeAllOtherSessions: () -> Unit,
    onRevokeAllSessions: () -> Unit = {},
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalCampusPalette.current

    var name by remember(profile.uid) { mutableStateOf(profile.name) }
    var bio by remember(profile.uid) { mutableStateOf(profile.bio) }
    var classYear by remember(profile.uid) { mutableStateOf(profile.classYear) }
    var major by remember(profile.uid) { mutableStateOf(profile.major) }
    var studyGroup by remember(profile.uid) { mutableStateOf(profile.studyGroup) }
    var availability by remember(profile.uid) { mutableStateOf(profile.parsedAvailability) }
    var availabilityNote by remember(profile.uid) { mutableStateOf(profile.availabilityNote) }
    var picture by remember(profile.uid) { mutableStateOf(profile.picture) }

    var privacyDirty by remember(profile.uid) { mutableStateOf(false) }
    var showOnlineStatus by remember(profile.uid) { mutableStateOf(privacyPreferences.showOnlineStatus) }
    var showLastSeen by remember(profile.uid) { mutableStateOf(privacyPreferences.showLastSeen) }
    var allowDms by remember(profile.uid) { mutableStateOf(privacyPreferences.allowDmFromClassmates) }

    LaunchedEffect(privacyPreferences) {
        if (!privacyDirty) {
            showOnlineStatus = privacyPreferences.showOnlineStatus
            showLastSeen = privacyPreferences.showLastSeen
            allowDms = privacyPreferences.allowDmFromClassmates
        }
    }

    var isSaving by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var phoneActionError by remember { mutableStateOf<String?>(null) }
    var isUnlinkingPhone by remember { mutableStateOf(false) }
    var showLinkPhoneDialog by remember { mutableStateOf(false) }
    var linkPhoneMode by remember { mutableStateOf(PhoneOtpMode.LINK_EXISTING_ACCOUNT) }
    var showUnlinkPhoneConfirm by remember { mutableStateOf(false) }
    var showRevokeAllConfirm by remember { mutableStateOf(false) }

    val fmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            uploadError = null
            scope.launch {
                val encoded = withContext(Dispatchers.IO) {
                    ImageUtils.encodeUriToDataUri(context, uri, maxDimPx = 320, maxBase64Bytes = 120_000)
                }
                if (encoded != null) picture = encoded
                else uploadError = "Could not process selected photo. Try a smaller image."
            }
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.profile_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        RoleBadge(role = profile.parsedRole)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close profile dialog")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CampusAvatar(
                        name = name,
                        pictureUrl = picture,
                        presenceState = if (showOnlineStatus) PresenceState.ONLINE else PresenceState.OFFLINE,
                        size = 64.dp
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    OutlinedButton(
                        onClick = {
                            avatarPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("pick_custom_avatar_button")
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Upload Photo")
                    }
                }
                if (!uploadError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(uploadError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text("Preset Student Avatars", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PRESET_AVATARS.forEach { preset ->
                        val selected = picture == preset
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else palette.borderSubtle,
                                    shape = CircleShape
                                )
                                .clickable { picture = preset }
                        ) {
                            CampusImage(
                                source = preset,
                                contentDescription = "Preset avatar",
                                modifier = Modifier.size(48.dp).clip(CircleShape)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 60) name = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("profile_name_input")
                )

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = bio,
                    onValueChange = { if (it.length <= 240) bio = it },
                    label = { Text("Bio") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = classYear,
                        onValueChange = { if (it.length <= 32) classYear = it },
                        label = { Text("Class Year") },
                        placeholder = { Text("2027") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = major,
                        onValueChange = { if (it.length <= 80) major = it },
                        label = { Text("Major") },
                        placeholder = { Text("CS") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = studyGroup,
                    onValueChange = { if (it.length <= 80) studyGroup = it },
                    label = { Text("Study Class / Group") },
                    placeholder = { Text("CS-101 / Calculus Lab") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(14.dp))
                Text("Availability Status", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    UserAvailability.entries.forEach { option ->
                        FilterChip(
                            selected = availability == option,
                            onClick = { availability = option },
                            label = { Text("${option.emoji} ${option.label}") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(
                    value = availabilityNote,
                    onValueChange = { if (it.length <= 80) availabilityNote = it },
                    label = { Text("Status Note (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(modifier = Modifier.height(12.dp))

                Text("Database-Enforced Privacy", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                PrivacySwitchRow(
                    title = "Show Online Status",
                    subtitle = "Hide from campus presence directory when disabled",
                    checked = showOnlineStatus,
                    onCheckedChange = {
                        privacyDirty = true
                        showOnlineStatus = it
                    }
                )
                PrivacySwitchRow(
                    title = "Show Last Seen Time",
                    subtitle = "Stops publishing /last_seen visibility to classmates",
                    checked = showLastSeen,
                    onCheckedChange = {
                        privacyDirty = true
                        showLastSeen = it
                    }
                )
                PrivacySwitchRow(
                    title = "Allow Classmate DMs",
                    subtitle = "Let classmates initiate private threads",
                    checked = allowDms,
                    onCheckedChange = {
                        privacyDirty = true
                        allowDms = it
                    }
                )

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(modifier = Modifier.height(12.dp))

                Text("Account Security & Phone OTP", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(6.dp))
                val linkedPhone = privateInfo?.phoneNumber.orEmpty()
                if (linkedPhone.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Verified, contentDescription = null, tint = palette.onlineGreen, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Verified: $linkedPhone", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = {
                                    phoneActionError = null
                                    linkPhoneMode = PhoneOtpMode.UPDATE_LINKED_PHONE
                                    showLinkPhoneDialog = true
                                },
                                enabled = !isUnlinkingPhone,
                                modifier = Modifier.testTag("change_phone_button")
                            ) {
                                Text("Change")
                            }
                            TextButton(
                                onClick = {
                                    phoneActionError = null
                                    showUnlinkPhoneConfirm = true
                                },
                                enabled = !isUnlinkingPhone,
                                modifier = Modifier.testTag("unlink_phone_button")
                            ) {
                                Text("Unlink", color = palette.dangerRose)
                            }
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            phoneActionError = null
                            linkPhoneMode = PhoneOtpMode.LINK_EXISTING_ACCOUNT
                            showLinkPhoneDialog = true
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("link_phone_button")
                    ) {
                        Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Link Phone Number (SMS OTP)")
                    }
                }
                if (!phoneActionError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = phoneActionError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Devices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Device Sessions (${sessions.size})", style = MaterialTheme.typography.labelMedium)
                    }
                    if (sessions.count { !it.revoked && it.sessionId != currentSessionId } > 0) {
                        TextButton(onClick = onRevokeAllOtherSessions) {
                            Text("Revoke Others")
                        }
                    }
                }
                Text(
                    text = "Revoking an app session blocks writes from that session via Firestore Rules and signs out active listeners; instant pre-1h Auth token revocation requires Cloud Functions + Admin SDK.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))

                sessions.take(5).forEach { sess ->
                    val isCurrent = sess.sessionId == currentSessionId
                    Surface(
                        color = palette.surfaceCard,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(12.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = buildString {
                                        append(sess.deviceName.ifBlank { "Android Device" })
                                        if (isCurrent) append(" (This device)")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (sess.revoked) "REVOKED"
                                    else "Active • ${fmt.format(sess.lastActiveAt?.toDate() ?: Date())}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (sess.revoked) palette.dangerRose else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!sess.revoked && !isCurrent) {
                                TextButton(onClick = { onRevokeSession(sess.sessionId) }) {
                                    Text("Revoke", color = palette.dangerRose)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Button(
                    onClick = {
                        isSaving = true
                        onSave(
                            name,
                            bio,
                            classYear,
                            major,
                            studyGroup,
                            availability,
                            availabilityNote,
                            picture,
                            privacyPreferences.copy(
                                showOnlineStatus = showOnlineStatus,
                                showLastSeen = showLastSeen,
                                allowDmFromClassmates = allowDms
                            )
                        ) {
                            isSaving = false
                            if (it) onDismiss()
                        }
                    },
                    enabled = !isSaving && name.trim().length >= 2,
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_profile_button")
                ) {
                    Text(if (isSaving) "Saving…" else "Save Profile & Privacy")
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = { showRevokeAllConfirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.dangerRose),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("revoke_all_sessions_button")
                ) {
                    Text("Revoke All & Sign Out Everywhere")
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = onSignOut,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sign Out")
                }
            }
        }
    }

    if (showLinkPhoneDialog) {
        PhoneOtpDialog(
            mode = linkPhoneMode,
            onDismiss = { showLinkPhoneDialog = false },
            onSuccess = { phone ->
                showLinkPhoneDialog = false
                onPhoneLinked(phone)
            }
        )
    }

    if (showUnlinkPhoneConfirm) {
        AlertDialog(
            onDismissRequest = { if (!isUnlinkingPhone) showUnlinkPhoneConfirm = false },
            title = { Text("Unlink Phone Number?") },
            text = {
                Text("This removes SMS OTP login from your account. Your profile, Google sign-in, and chats stay intact.")
            },
            confirmButton = {
                TextButton(
                    enabled = !isUnlinkingPhone,
                    onClick = {
                        isUnlinkingPhone = true
                        scope.launch {
                            when (val outcome = unlinkPhoneCredential()) {
                                is PhoneCredentialOutcome.Success -> {
                                    isUnlinkingPhone = false
                                    showUnlinkPhoneConfirm = false
                                    onPhoneUnlinked()
                                }
                                is PhoneCredentialOutcome.AccountConflict -> {
                                    isUnlinkingPhone = false
                                    showUnlinkPhoneConfirm = false
                                    phoneActionError = outcome.message
                                }
                                is PhoneCredentialOutcome.Error -> {
                                    isUnlinkingPhone = false
                                    showUnlinkPhoneConfirm = false
                                    phoneActionError = outcome.message
                                }
                            }
                        }
                    }
                ) {
                    Text("Unlink", color = palette.dangerRose)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isUnlinkingPhone,
                    onClick = { showUnlinkPhoneConfirm = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showRevokeAllConfirm) {
        AlertDialog(
            onDismissRequest = { showRevokeAllConfirm = false },
            title = { Text("Sign Out Everywhere?") },
            text = {
                Text("All active CampusConnect sessions—including this device—will be revoked immediately and refresh tokens invalidated.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRevokeAllConfirm = false
                        onDismiss()
                        onRevokeAllSessions()
                    }
                ) {
                    Text("Sign Out Everywhere", color = palette.dangerRose)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRevokeAllConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun PrivacySwitchRow(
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
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
