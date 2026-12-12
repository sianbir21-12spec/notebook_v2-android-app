package com.example.ui.chat

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import com.example.R
import com.example.data.model.ActiveRoom
import com.example.data.model.Channel
import com.example.data.model.GroupChat
import com.example.data.model.LastSeenRecord
import com.example.data.model.PresenceRecord
import com.example.data.model.PresenceState
import com.example.data.model.UserProfile
import com.example.data.model.buildDmRoomId
import com.example.data.model.resolveEffectivePresence
import com.example.ui.components.CampusAvatar
import com.example.ui.components.RoleBadge
import com.example.ui.components.formatPresenceSubtitle
import com.example.ui.theme.LocalCampusPalette

@Composable
fun ChatSidebar(
    currentUser: UserProfile?,
    channels: List<Channel>,
    classmates: List<UserProfile>,
    presenceMap: Map<String, PresenceRecord>,
    lastSeenMap: Map<String, LastSeenRecord>,
    dmPoliciesMap: Map<String, Boolean> = emptyMap(),
    studyGroupFilter: String?,
    activeRoom: ActiveRoom,
    channelUnreads: Map<String, Int>,
    dmUnreads: Map<String, Int>,
    groupChats: List<GroupChat> = emptyList(),
    groupUnreads: Map<String, Int> = emptyMap(),
    onSelectStudyGroupFilter: (String?) -> Unit,
    onSelectChannel: (String) -> Unit,
    onSelectDmPeer: (String) -> Unit,
    onSelectGroup: (String) -> Unit = {},
    onCreateGroupClick: () -> Unit = {},
    onOpenBookmarks: () -> Unit = {},
    onOpenArcade: () -> Unit,
    onOpenAdmin: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalCampusPalette.current

    val studyGroups = remember(classmates) {
        classmates.mapNotNull { it.studyGroup.trim().takeIf { g -> g.isNotBlank() } }
            .distinct()
            .sorted()
    }

    val resolvedByUid = remember(classmates, presenceMap, lastSeenMap) {
        classmates.associate { mate ->
            mate.uid to resolveEffectivePresence(
                presence = presenceMap[mate.uid],
                lastSeen = lastSeenMap[mate.uid],
                legacyProfile = mate
            )
        }
    }

    val otherClassmates = remember(classmates, currentUser?.uid, studyGroupFilter, resolvedByUid) {
        classmates
            .filter { it.uid != currentUser?.uid }
            .filter { studyGroupFilter == null || it.studyGroup.equals(studyGroupFilter, ignoreCase = true) }
            .sortedWith(
                compareBy<UserProfile> {
                    when (resolvedByUid[it.uid]?.state ?: PresenceState.OFFLINE) {
                        PresenceState.ONLINE -> 0
                        PresenceState.INACTIVE -> 1
                        PresenceState.AWAY -> 2
                        PresenceState.OFFLINE -> 3
                    }
                }.thenBy { it.name.lowercase() }
            )
    }

    val onlineCount = classmates.count { mate ->
        val state = resolvedByUid[mate.uid]?.state ?: PresenceState.OFFLINE
        !mate.banned && (state == PresenceState.ONLINE || state == PresenceState.INACTIVE)
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(palette.sidebarBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "$onlineCount classmates active",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onlineGreen
                )
            }
            if (currentUser?.parsedRole?.isStaff == true) {
                IconButton(
                    onClick = onOpenAdmin,
                    modifier = Modifier.testTag("sidebar_admin_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = stringResource(R.string.admin_content_desc),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        HorizontalDivider(color = palette.borderSubtle)

        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onOpenArcade)
                .testTag("sidebar_arcade_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.SportsEsports,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.campus_arcade_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "4 classic games • Global Top 10",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onOpenBookmarks)
                .testTag("sidebar_bookmarks_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.BookmarkBorder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Saved Bookmarks",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "Device-local saved study notes",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item {
                Text(
                    text = stringResource(R.string.channels_header).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }

            items(channels, key = { it.slug }) { channel ->
                val selected = activeRoom is ActiveRoom.ChannelRoom && activeRoom.channelId == channel.slug
                val unread = channelUnreads[channel.slug] ?: 0
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                    else androidx.compose.ui.graphics.Color.Transparent,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectChannel(channel.slug) }
                        .testTag("channel_item_${channel.slug}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = channel.icon,
                            fontSize = 16.sp,
                            modifier = Modifier.width(24.dp)
                        )
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (channel.locked) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Channel locked",
                                tint = palette.studyingAmber,
                                modifier = Modifier
                                    .size(16.dp)
                                    .padding(end = 2.dp)
                            )
                        }
                        if (unread > 0) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = unread.coerceAtMost(99).toString(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "STUDY GROUPS (${groupChats.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(
                        onClick = onCreateGroupClick,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("sidebar_create_group_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Create Group Chat",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (groupChats.isEmpty()) {
                item {
                    Text(
                        text = "No study groups yet. Tap + to start one!",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            } else {
                items(groupChats, key = { it.id }) { grp ->
                    val selected = activeRoom is ActiveRoom.GroupRoom && activeRoom.groupId == grp.id
                    val unread = groupUnreads[grp.id] ?: 0
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                        else Color.Transparent,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectGroup(grp.id) }
                            .testTag("group_item_${grp.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = grp.icon.ifBlank { "👥" },
                                fontSize = 16.sp,
                                modifier = Modifier.width(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = grp.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (grp.lastMessagePreview.isNotBlank()) {
                                    Text(
                                        text = grp.lastMessagePreview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (unread > 0) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "${stringResource(R.string.classmates_header).uppercase()} (${otherClassmates.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }

            if (studyGroups.isNotEmpty()) {
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        item {
                            FilterChip(
                                selected = studyGroupFilter == null,
                                onClick = { onSelectStudyGroupFilter(null) },
                                label = { Text("All") }
                            )
                        }
                        items(studyGroups) { grp ->
                            FilterChip(
                                selected = studyGroupFilter.equals(grp, ignoreCase = true),
                                onClick = {
                                    onSelectStudyGroupFilter(
                                        if (studyGroupFilter.equals(grp, ignoreCase = true)) null else grp
                                    )
                                },
                                label = { Text(grp) }
                            )
                        }
                    }
                }
            }

            if (otherClassmates.isEmpty()) {
                item {
                    Text(
                        text = if (studyGroupFilter != null) "No classmates in '$studyGroupFilter'."
                        else "No other classmates registered yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            } else {
                items(otherClassmates, key = { it.uid }) { peer ->
                    val dmId = currentUser?.uid?.let { buildDmRoomId(it, peer.uid) } ?: ""
                    val selected = activeRoom is ActiveRoom.DirectMessageRoom && activeRoom.peerUid == peer.uid
                    val unread = dmUnreads[dmId] ?: 0
                    val resolved = resolvedByUid[peer.uid]
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                        else androidx.compose.ui.graphics.Color.Transparent,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectDmPeer(peer.uid) }
                            .testTag("classmate_item_${peer.uid}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CampusAvatar(
                                name = peer.name,
                                pictureUrl = peer.picture,
                                presenceState = resolved?.state ?: PresenceState.OFFLINE,
                                size = 34.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = peer.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (peer.parsedRole.isStaff) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        RoleBadge(role = peer.parsedRole)
                                    }
                                }
                                val dmsDisabled = currentUser?.parsedRole?.isStaff != true &&
                                    dmPoliciesMap[peer.uid] == false
                                val subtitle = when {
                                    peer.banned -> "Suspended"
                                    peer.muted -> "Muted"
                                    resolved != null -> buildString {
                                        append(formatPresenceSubtitle(resolved))
                                        val classTag = peer.studyGroup.ifBlank { peer.major }
                                        if (classTag.isNotBlank()) append(" • $classTag")
                                        if (dmsDisabled) append(" • DMs off")
                                    }
                                    else -> peer.parsedStatus.label
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (unread > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = palette.borderSubtle)

        if (currentUser != null) {
            val myPresence = resolvedByUid[currentUser.uid]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onOpenProfile)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("sidebar_profile_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CampusAvatar(
                    name = currentUser.name,
                    pictureUrl = currentUser.picture,
                    presenceState = myPresence?.state ?: PresenceState.ONLINE,
                    size = 40.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = currentUser.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (currentUser.parsedRole.isStaff) {
                            Spacer(modifier = Modifier.width(6.dp))
                            RoleBadge(role = currentUser.parsedRole)
                        }
                    }
                    Text(
                        text = "${myPresence?.let { formatPresenceSubtitle(it) } ?: "Online"} • Tap to edit",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("sidebar_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.settings_content_desc),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
