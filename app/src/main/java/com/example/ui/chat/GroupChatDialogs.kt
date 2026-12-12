package com.example.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.model.GroupChat
import com.example.data.model.GroupValidation
import com.example.data.model.LastSeenRecord
import com.example.data.model.MAX_GROUP_MEMBERS
import com.example.data.model.PresenceRecord
import com.example.data.model.PresenceState
import com.example.data.model.UserProfile
import com.example.data.model.resolveEffectivePresence
import com.example.ui.components.CampusAvatar
import com.example.ui.theme.LocalCampusPalette

private val SUGGESTED_GROUP_EMOJIS = listOf(
    "👥", "📚", "☕", "🔬", "💻", "🎨", "🍕", "🎯", "🚀", "💡", "🏕️", "🎵"
)

@Composable
fun CreateGroupDialog(
    currentUser: UserProfile?,
    classmates: List<UserProfile>,
    onDismiss: () -> Unit,
    onCreateGroup: (name: String, icon: String, topic: String, selectedMemberUids: List<String>) -> Unit
) {
    val palette = LocalCampusPalette.current
    var name by remember { mutableStateOf("") }
    var selectedEmoji by remember { mutableStateOf("👥") }
    var topic by remember { mutableStateOf("") }
    var memberSearchQuery by remember { mutableStateOf("") }
    val selectedUids = remember { mutableStateListOf<String>() }

    val nameError = remember(name) {
        if (name.isBlank()) null else GroupValidation.validateName(name.trim())
    }
    val topicError = remember(topic) {
        if (topic.isBlank()) null else GroupValidation.validateTopic(topic.trim())
    }

    val availableClassmates = remember(classmates, currentUser?.uid) {
        classmates.filter { it.uid != currentUser?.uid && !it.banned }
    }

    val filteredClassmates = remember(availableClassmates, memberSearchQuery) {
        val q = memberSearchQuery.trim()
        if (q.isBlank()) availableClassmates
        else availableClassmates.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.major.contains(q, ignoreCase = true) ||
                it.studyGroup.contains(q, ignoreCase = true)
        }
    }

    val canSubmit = name.trim().length in 2..40 &&
        nameError == null &&
        topicError == null &&
        (selectedUids.size + 1) in 2..MAX_GROUP_MEMBERS

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = palette.surfaceElevated,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .testTag("create_group_dialog")
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .fillMaxHeight()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Group,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "New Group Chat",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("create_group_close_button")) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(SUGGESTED_GROUP_EMOJIS) { emoji ->
                        val isSelected = selectedEmoji == emoji
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                    else palette.surfaceCard
                                )
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else palette.borderSubtle,
                                    shape = CircleShape
                                )
                                .clickable { selectedEmoji = emoji }
                                .testTag("group_emoji_option_$emoji"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = emoji, fontSize = 20.sp)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 40) name = it },
                    label = { Text("Group Name") },
                    placeholder = { Text("e.g. Bio 101 Study Pod") },
                    isError = nameError != null,
                    supportingText = {
                        Text(nameError ?: "${name.length}/40 characters")
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_name_input")
                )

                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = topic,
                    onValueChange = { if (it.length <= 120) topic = it },
                    label = { Text("Topic or Purpose (optional)") },
                    placeholder = { Text("e.g. Final exam prep and lab partner check-ins") },
                    isError = topicError != null,
                    supportingText = {
                        Text(topicError ?: "${topic.length}/120 characters")
                    },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_topic_input")
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Select Classmates (${selectedUids.size + 1}/$MAX_GROUP_MEMBERS including you)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = memberSearchQuery,
                    onValueChange = { memberSearchQuery = it },
                    placeholder = { Text("Search classmates by name, major…") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_member_search_input")
                )

                Spacer(modifier = Modifier.height(6.dp))

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (filteredClassmates.isEmpty()) {
                        item {
                            Text(
                                text = "No classmates found.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    } else {
                        items(filteredClassmates, key = { it.uid }) { mate ->
                            val isChecked = selectedUids.contains(mate.uid)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        if (isChecked) {
                                            selectedUids.remove(mate.uid)
                                        } else if (selectedUids.size + 1 < MAX_GROUP_MEMBERS) {
                                            selectedUids.add(mate.uid)
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("group_classmate_row_${mate.uid}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CampusAvatar(
                                    name = mate.name,
                                    pictureUrl = mate.picture,
                                    presenceState = PresenceState.OFFLINE,
                                    size = 36.dp
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = mate.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subtitle = mate.studyGroup.ifBlank { mate.major }
                                    if (subtitle.isNotBlank()) {
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        if (checked) {
                                            if (selectedUids.size + 1 < MAX_GROUP_MEMBERS) {
                                                selectedUids.add(mate.uid)
                                            }
                                        } else {
                                            selectedUids.remove(mate.uid)
                                        }
                                    },
                                    enabled = isChecked || (selectedUids.size + 1 < MAX_GROUP_MEMBERS),
                                    modifier = Modifier.testTag("group_member_checkbox_${mate.uid}")
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("create_group_cancel_button")) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            onCreateGroup(
                                name.trim(),
                                selectedEmoji,
                                topic.trim(),
                                selectedUids.toList()
                            )
                        },
                        enabled = canSubmit,
                        modifier = Modifier.testTag("create_group_submit_button")
                    ) {
                        Text("Create Group")
                    }
                }
            }
        }
    }
}

@Composable
fun GroupInfoDialog(
    group: GroupChat,
    currentUser: UserProfile?,
    classmates: List<UserProfile>,
    presenceMap: Map<String, PresenceRecord>,
    lastSeenMap: Map<String, LastSeenRecord>,
    onUpdateDetails: (name: String, icon: String, topic: String) -> Unit,
    onAddMembers: (List<String>) -> Unit,
    onToggleAdmin: (uid: String, makeAdmin: Boolean) -> Unit,
    onRemoveMember: (uid: String) -> Unit,
    onLeaveGroup: () -> Unit,
    onDisbandGroup: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalCampusPalette.current
    val currentUid = currentUser?.uid.orEmpty()
    val isCreator = group.createdBy == currentUid
    val isAdmin = group.adminUids.contains(currentUid)

    var isEditing by remember { mutableStateOf(false) }
    var editName by remember(group.name) { mutableStateOf(group.name) }
    var editIcon by remember(group.icon) { mutableStateOf(group.icon) }
    var editTopic by remember(group.topic) { mutableStateOf(group.topic) }

    var showAddMemberSheet by remember { mutableStateOf(false) }
    var showLeaveConfirm by remember { mutableStateOf(false) }
    var showDisbandConfirm by remember { mutableStateOf(false) }

    val resolvedClassmatesByUid = remember(classmates) {
        classmates.associateBy { it.uid }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = palette.surfaceElevated,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .testTag("group_info_dialog")
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .fillMaxHeight()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = editIcon.ifBlank { "👥" }, fontSize = 28.sp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = group.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${group.memberUids.size} / $MAX_GROUP_MEMBERS members",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("group_info_close_button")) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }

                if (group.topic.isNotBlank() && !isEditing) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = group.topic,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(modifier = Modifier.height(10.dp))

                if (isAdmin) {
                    if (isEditing) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(SUGGESTED_GROUP_EMOJIS) { emoji ->
                                    val isSelected = editIcon == emoji
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                                else palette.surfaceCard
                                            )
                                            .clickable { editIcon = emoji },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(text = emoji, fontSize = 18.sp)
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = editName,
                                onValueChange = { if (it.length <= 40) editName = it },
                                label = { Text("Group Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("edit_group_name_input")
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedTextField(
                                value = editTopic,
                                onValueChange = { if (it.length <= 120) editTopic = it },
                                label = { Text("Topic") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("edit_group_topic_input")
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = { isEditing = false }) { Text("Cancel") }
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = {
                                        onUpdateDetails(editName.trim(), editIcon, editTopic.trim())
                                        isEditing = false
                                    },
                                    enabled = editName.trim().length in 2..40,
                                    modifier = Modifier.testTag("save_group_details_button")
                                ) {
                                    Text("Save")
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Admin Controls",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            TextButton(
                                onClick = { isEditing = true },
                                modifier = Modifier.testTag("edit_group_button")
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Edit Info")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Members",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isAdmin && group.memberUids.size < MAX_GROUP_MEMBERS) {
                        TextButton(
                            onClick = { showAddMemberSheet = true },
                            modifier = Modifier.testTag("group_add_members_button")
                        ) {
                            Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(group.memberUids, key = { it }) { uid ->
                        val mate = resolvedClassmatesByUid[uid]
                        val displayName = mate?.name ?: if (uid == currentUid) currentUser?.name ?: "You" else "Classmate"
                        val isMemberAdmin = group.adminUids.contains(uid)
                        val isMemberCreator = group.createdBy == uid
                        val presence = resolveEffectivePresence(presenceMap[uid], lastSeenMap[uid], mate)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                .testTag("group_member_row_$uid"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CampusAvatar(
                                name = displayName,
                                pictureUrl = mate?.picture.orEmpty(),
                                presenceState = presence.state,
                                size = 36.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (uid == currentUid) {
                                        Text(
                                            text = " (You)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                val roleLabel = when {
                                    isMemberCreator -> "Creator"
                                    isMemberAdmin -> "Admin"
                                    else -> "Member"
                                }
                                Text(
                                    text = roleLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isMemberAdmin || isMemberCreator) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (isAdmin && uid != currentUid && !isMemberCreator) {
                                IconButton(
                                    onClick = { onToggleAdmin(uid, !isMemberAdmin) },
                                    modifier = Modifier.testTag("toggle_admin_button_$uid")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shield,
                                        contentDescription = if (isMemberAdmin) "Demote from admin" else "Promote to admin",
                                        tint = if (isMemberAdmin) MaterialTheme.colorScheme.primary else palette.borderSubtle
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveMember(uid) },
                                    modifier = Modifier.testTag("remove_member_button_$uid")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "Remove from group",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = palette.borderSubtle)
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isCreator) {
                        TextButton(
                            onClick = { showDisbandConfirm = true },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("disband_group_button")
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Disband Group")
                        }
                    } else {
                        TextButton(
                            onClick = { showLeaveConfirm = true },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("leave_group_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ExitToApp, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Leave Group")
                        }
                    }

                    Button(onClick = onDismiss, modifier = Modifier.testTag("group_info_done_button")) {
                        Text("Done")
                    }
                }
            }
        }
    }

    if (showAddMemberSheet) {
        val nonMembers = remember(classmates, group.memberUids) {
            classmates.filter { it.uid !in group.memberUids && !it.banned }
        }
        val addSelection = remember { mutableStateListOf<String>() }

        Dialog(onDismissRequest = { showAddMemberSheet = false }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = palette.surfaceElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.72f)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "Add Classmates to Group",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (nonMembers.isEmpty()) {
                            item {
                                Text(
                                    text = "All classmates are already members.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 12.dp)
                                )
                            }
                        } else {
                            items(nonMembers, key = { it.uid }) { mate ->
                                val isChecked = addSelection.contains(mate.uid)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (isChecked) addSelection.remove(mate.uid)
                                            else if (group.memberUids.size + addSelection.size < MAX_GROUP_MEMBERS) {
                                                addSelection.add(mate.uid)
                                            }
                                        }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CampusAvatar(name = mate.name, pictureUrl = mate.picture, size = 32.dp)
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(text = mate.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { chk ->
                                            if (chk) {
                                                if (group.memberUids.size + addSelection.size < MAX_GROUP_MEMBERS) {
                                                    addSelection.add(mate.uid)
                                                }
                                            } else addSelection.remove(mate.uid)
                                        }
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { showAddMemberSheet = false }) { Text("Cancel") }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                onAddMembers(addSelection.toList())
                                showAddMemberSheet = false
                            },
                            enabled = addSelection.isNotEmpty()
                        ) {
                            Text("Add (${addSelection.size})")
                        }
                    }
                }
            }
        }
    }

    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            title = { Text("Leave Group?") },
            text = { Text("You will no longer receive messages or notifications from this study group.") },
            confirmButton = {
                Button(
                    onClick = {
                        showLeaveConfirm = false
                        onLeaveGroup()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Leave")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showDisbandConfirm) {
        AlertDialog(
            onDismissRequest = { showDisbandConfirm = false },
            title = { Text("Disband Group?") },
            text = { Text("This will permanently delete the group for all members. This action cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDisbandConfirm = false
                        onDisbandGroup()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Disband")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisbandConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
