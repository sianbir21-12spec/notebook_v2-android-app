package com.example.ui.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.BroadcastPriority
import com.example.data.model.Channel
import com.example.data.model.LastSeenRecord
import com.example.data.model.PresenceRecord
import com.example.data.model.PresenceState
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.model.resolveEffectivePresence
import com.example.ui.chat.ChatUiEvent
import com.example.ui.chat.ChatViewModel
import com.example.ui.components.CampusAvatar
import com.example.ui.components.RoleBadge
import com.example.ui.components.formatPresenceSubtitle
import com.example.ui.theme.LocalCampusPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ADMIN_TABS = listOf("Overview", "Members", "Channels", "Messages", "Broadcast", "Audit Log")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminConsoleScreen(
    viewModel: ChatViewModel,
    onBackToChat: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }

    val currentUser by viewModel.currentUserProfile.collectAsStateWithLifecycle()
    val channelsState by viewModel.channelsState.collectAsStateWithLifecycle()
    val classmatesState by viewModel.classmatesState.collectAsStateWithLifecycle()
    val presenceMap by viewModel.presenceMap.collectAsStateWithLifecycle()
    val lastSeenMap by viewModel.lastSeenMap.collectAsStateWithLifecycle()
    val channelMessagesMap by viewModel.channelMessagesMap.collectAsStateWithLifecycle()
    val activeBroadcast by viewModel.activeBroadcast.collectAsStateWithLifecycle()
    val auditLogsState by viewModel.auditLogsState.collectAsStateWithLifecycle()

    val channels = (channelsState as? UiState.Success)?.data ?: emptyList()
    val members = (classmatesState as? UiState.Success)?.data ?: emptyList()
    val allMessages = remember(channelMessagesMap) {
        channelMessagesMap.values.flatten().sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
    }

    var selectedTab by remember { mutableIntStateOf(0) }

    BackHandler(enabled = true) { onBackToChat() }

    LaunchedEffect(currentUser?.parsedRole) {
        val profile = currentUser
        if (profile != null && !profile.parsedRole.isStaff) {
            onBackToChat()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { ev ->
            if (ev is ChatUiEvent.ShowMessage) {
                snackbarHostState.showSnackbar(ev.text)
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                navigationIcon = {
                    IconButton(
                        onClick = onBackToChat,
                        modifier = Modifier.testTag("admin_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to chat")
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.admin_console_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                edgePadding = 12.dp
            ) {
                ADMIN_TABS.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(label) },
                        modifier = Modifier.testTag("admin_tab_${label.lowercase().replace(" ", "_")}")
                    )
                }
            }

            when (selectedTab) {
                0 -> OverviewTab(
                    members = members,
                    presenceMap = presenceMap,
                    lastSeenMap = lastSeenMap,
                    channels = channels,
                    totalMessages = allMessages.size,
                    onToggleGlobalLock = viewModel::adminToggleGlobalLockdown,
                    onJumpTab = { selectedTab = it }
                )

                1 -> MembersTab(
                    currentUser = currentUser,
                    members = members,
                    presenceMap = presenceMap,
                    lastSeenMap = lastSeenMap,
                    onUpdateRole = viewModel::adminUpdateRole,
                    onToggleMute = viewModel::adminToggleMute,
                    onToggleBan = viewModel::adminToggleBan
                )

                2 -> ChannelsTab(
                    channels = channels,
                    onCreateChannel = viewModel::adminCreateChannel,
                    onUpdateChannel = viewModel::adminUpdateChannel,
                    onPurgeChannel = viewModel::adminPurgeChannel,
                    onDeleteChannel = viewModel::adminDeleteChannel
                )

                3 -> MessagesTab(
                    channels = channels,
                    channelMessagesMap = channelMessagesMap,
                    onTogglePin = viewModel::adminTogglePin,
                    onDeleteMessage = viewModel::adminDeleteMessage
                )

                4 -> BroadcastTab(
                    activeTitle = activeBroadcast?.title ?: "",
                    activeMessage = activeBroadcast?.message ?: "",
                    activePriority = activeBroadcast?.parsedPriority ?: BroadcastPriority.INFO,
                    hasActive = activeBroadcast?.active == true,
                    onPublish = viewModel::adminPublishBroadcast,
                    onClear = viewModel::adminClearBroadcast
                )

                5 -> AuditLogTab(auditLogsState = auditLogsState)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverviewTab(
    members: List<UserProfile>,
    presenceMap: Map<String, PresenceRecord>,
    lastSeenMap: Map<String, LastSeenRecord>,
    channels: List<Channel>,
    totalMessages: Int,
    onToggleGlobalLock: (Boolean) -> Unit,
    onJumpTab: (Int) -> Unit
) {
    val palette = LocalCampusPalette.current
    val onlineCount = members.count { m ->
        val resolved = resolveEffectivePresence(presenceMap[m.uid], lastSeenMap[m.uid], m)
        !m.banned && (resolved.state == PresenceState.ONLINE || resolved.state == PresenceState.INACTIVE)
    }
    val mutedCount = members.count { it.muted }
    val bannedCount = members.count { it.banned }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Campus Telemetry", style = MaterialTheme.typography.titleLarge)

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            StatTile("Members", members.size.toString(), Modifier.width(155.dp))
            StatTile("Active Now", onlineCount.toString(), Modifier.width(155.dp))
            StatTile("Channels", channels.size.toString(), Modifier.width(155.dp))
            StatTile("Messages", totalMessages.toString(), Modifier.width(155.dp))
            StatTile("Muted", mutedCount.toString(), Modifier.width(155.dp))
            StatTile("Banned", bannedCount.toString(), Modifier.width(155.dp))
        }

        Surface(
            color = palette.surfaceElevated,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.borderSubtle, RoundedCornerShape(18.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Emergency Campus Lockdown", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Set all campus channels to read-only for students during assemblies or moderation reviews.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { onToggleGlobalLock(true) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.dangerRose),
                        modifier = Modifier.weight(1f).testTag("admin_lockdown_all_button")
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Lock All")
                    }
                    OutlinedButton(
                        onClick = { onToggleGlobalLock(false) },
                        modifier = Modifier.weight(1f).testTag("admin_unlock_all_button")
                    ) {
                        Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Unlock All")
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { onJumpTab(1) }, modifier = Modifier.weight(1f)) {
                Text("Manage Members")
            }
            OutlinedButton(onClick = { onJumpTab(4) }, modifier = Modifier.weight(1f)) {
                Text("Post Broadcast")
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalCampusPalette.current
    Surface(
        color = palette.surfaceElevated,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(text = value, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MembersTab(
    currentUser: UserProfile?,
    members: List<UserProfile>,
    presenceMap: Map<String, PresenceRecord>,
    lastSeenMap: Map<String, LastSeenRecord>,
    onUpdateRole: (UserProfile, UserRole) -> Unit,
    onToggleMute: (UserProfile) -> Unit,
    onToggleBan: (UserProfile) -> Unit
) {
    val palette = LocalCampusPalette.current
    var query by remember { mutableStateOf("") }
    val isAdmin = currentUser?.parsedRole == UserRole.ADMIN
    val filtered = members.filter {
        query.isBlank() || it.name.contains(query, ignoreCase = true)
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            placeholder = { Text("Search classmates…") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(filtered, key = { it.uid }) { member ->
                val isSelf = member.uid == currentUser?.uid
                val canModThisMember = !isSelf && (isAdmin || member.parsedRole == UserRole.STUDENT)
                val resolved = resolveEffectivePresence(presenceMap[member.uid], lastSeenMap[member.uid], member)

                Surface(
                    color = palette.surfaceElevated,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CampusAvatar(
                                name = member.name,
                                pictureUrl = member.picture,
                                presenceState = resolved.state,
                                size = 40.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(member.name, style = MaterialTheme.typography.titleMedium)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    RoleBadge(member.parsedRole)
                                }
                                Text(
                                    text = buildString {
                                        append(formatPresenceSubtitle(resolved))
                                        if (member.muted) append(" • MUTED")
                                        if (member.banned) append(" • BANNED")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (member.banned || member.muted) palette.dangerRose
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (canModThisMember) {
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isAdmin) {
                                    UserRole.entries.forEach { roleOpt ->
                                        FilterChip(
                                            selected = member.parsedRole == roleOpt,
                                            onClick = {
                                                if (member.parsedRole != roleOpt) onUpdateRole(member, roleOpt)
                                            },
                                            label = { Text(roleOpt.label) }
                                        )
                                    }
                                }
                                OutlinedButton(onClick = { onToggleMute(member) }) {
                                    Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (member.muted) "Unmute" else "Mute")
                                }
                                OutlinedButton(
                                    onClick = { onToggleBan(member) },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = if (member.banned) MaterialTheme.colorScheme.primary else palette.dangerRose
                                    )
                                ) {
                                    Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (member.banned) "Unban" else "Ban")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelsTab(
    channels: List<Channel>,
    onCreateChannel: (slug: String, topic: String, icon: String) -> Unit,
    onUpdateChannel: (Channel, String, Boolean) -> Unit,
    onPurgeChannel: (String) -> Unit,
    onDeleteChannel: (String) -> Unit
) {
    val palette = LocalCampusPalette.current
    var newSlug by remember { mutableStateOf("") }
    var newTopic by remember { mutableStateOf("") }
    var newIcon by remember { mutableStateOf("💬") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                color = palette.surfaceElevated,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(18.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Create New Channel", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newIcon,
                            onValueChange = { if (it.length <= 4) newIcon = it },
                            label = { Text("Icon") },
                            singleLine = true,
                            modifier = Modifier.width(84.dp)
                        )
                        OutlinedTextField(
                            value = newSlug,
                            onValueChange = { if (it.length <= 40) newSlug = it },
                            label = { Text("Channel slug (e.g. study-lab)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = newTopic,
                        onValueChange = { if (it.length <= 180) newTopic = it },
                        label = { Text("Topic") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onCreateChannel(newSlug, newTopic, newIcon)
                            newSlug = ""
                            newTopic = ""
                        },
                        enabled = newSlug.trim().length >= 2,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Create Channel")
                    }
                }
            }
        }

        items(channels, key = { it.slug }) { ch ->
            var topicDraft by remember(ch.slug, ch.topic) { mutableStateOf(ch.topic) }
            Surface(
                color = palette.surfaceElevated,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${ch.icon} #${ch.name}", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (ch.locked) "LOCKED" else "OPEN",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (ch.locked) palette.studyingAmber else palette.onlineGreen
                        )
                    }
                    OutlinedTextField(
                        value = topicDraft,
                        onValueChange = { if (it.length <= 180) topicDraft = it },
                        label = { Text("Topic") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onUpdateChannel(ch, topicDraft, ch.locked) },
                            modifier = Modifier.weight(1f)
                        ) { Text("Save Topic") }
                        OutlinedButton(
                            onClick = { onUpdateChannel(ch, topicDraft, !ch.locked) },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (ch.locked) "Unlock" else "Lock") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = { onPurgeChannel(ch.slug) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Purge Messages")
                        }
                        if (ch.slug != "general") {
                            TextButton(
                                onClick = { onDeleteChannel(ch.slug) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = null,
                                    tint = palette.dangerRose,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Delete Channel", color = palette.dangerRose)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessagesTab(
    channels: List<Channel>,
    channelMessagesMap: Map<String, List<com.example.data.model.ChatMessage>>,
    onTogglePin: (String, com.example.data.model.ChatMessage) -> Unit,
    onDeleteMessage: (String, String) -> Unit
) {
    val palette = LocalCampusPalette.current
    var selectedChannelSlug by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }

    val messages = remember(selectedChannelSlug, query, channelMessagesMap) {
        val base = if (selectedChannelSlug == "all") {
            channelMessagesMap.values.flatten()
        } else {
            channelMessagesMap[selectedChannelSlug].orEmpty()
        }
        base.filter {
            query.isBlank() ||
                it.content.contains(query, ignoreCase = true) ||
                it.senderName.contains(query, ignoreCase = true)
        }.sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            placeholder = { Text("Search messages or senders…") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = selectedChannelSlug == "all",
                    onClick = { selectedChannelSlug = "all" },
                    label = { Text("All") }
                )
            }
            items(channels, key = { it.slug }) { ch ->
                FilterChip(
                    selected = selectedChannelSlug == ch.slug,
                    onClick = { selectedChannelSlug = ch.slug },
                    label = { Text("#${ch.name}") }
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages, key = { "${it.roomId}_${it.id}" }) { msg ->
                Surface(
                    color = palette.surfaceElevated,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "#${msg.roomId} • ${msg.senderName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = msg.content.ifBlank { "[Photo attachment]" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = { onTogglePin(msg.roomId, msg) }) {
                            Icon(
                                Icons.Rounded.PushPin,
                                contentDescription = "Pin",
                                tint = if (msg.pinned) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteMessage(msg.roomId, msg.id) }) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "Delete",
                                tint = palette.dangerRose
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BroadcastTab(
    activeTitle: String,
    activeMessage: String,
    activePriority: BroadcastPriority,
    hasActive: Boolean,
    onPublish: (title: String, message: String, priority: BroadcastPriority) -> Unit,
    onClear: () -> Unit
) {
    val palette = LocalCampusPalette.current
    var title by remember { mutableStateOf(activeTitle) }
    var message by remember { mutableStateOf(activeMessage) }
    var priority by remember { mutableStateOf(activePriority) }
    var isDirty by remember { mutableStateOf(false) }

    LaunchedEffect(activeTitle, activeMessage, activePriority) {
        if (!isDirty) {
            title = activeTitle
            message = activeMessage
            priority = activePriority
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Live Campus Announcement", style = MaterialTheme.typography.titleLarge)
        Text(
            "Displays a pinned banner across every student's screen in real time.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = title,
            onValueChange = {
                if (it.length <= 120) {
                    isDirty = true
                    title = it
                }
            },
            label = { Text("Announcement Title (Optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("broadcast_title_input")
        )

        OutlinedTextField(
            value = message,
            onValueChange = {
                if (it.length <= 500) {
                    isDirty = true
                    message = it
                }
            },
            label = { Text("Announcement Message") },
            minLines = 3,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth().testTag("broadcast_message_input")
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BroadcastPriority.entries.forEach { p ->
                FilterChip(
                    selected = priority == p,
                    onClick = {
                        isDirty = true
                        priority = p
                    },
                    label = { Text(p.label) }
                )
            }
        }

        Surface(
            color = palette.surfaceElevated,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Campaign, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = title.ifBlank { "Live Preview (${priority.label})" },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = message.ifBlank { "Your announcement text will appear here." },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    isDirty = false
                    onPublish(title, message, priority)
                },
                enabled = message.isNotBlank(),
                modifier = Modifier.weight(1f).height(48.dp).testTag("publish_broadcast_button")
            ) {
                Text("Publish Banner")
            }
            if (hasActive) {
                OutlinedButton(
                    onClick = {
                        isDirty = false
                        onClear()
                    },
                    modifier = Modifier.height(48.dp).testTag("clear_broadcast_button")
                ) {
                    Text("Clear")
                }
            }
        }
    }
}

@Composable
private fun AuditLogTab(auditLogsState: UiState<List<com.example.data.model.AuditLog>>) {
    val palette = LocalCampusPalette.current
    val fmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }

    Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        when (auditLogsState) {
            UiState.Loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            is UiState.Error -> Text(
                text = auditLogsState.message,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.align(Alignment.Center)
            )
            is UiState.Success -> {
                if (auditLogsState.data.isEmpty()) {
                    Text(
                        text = "No moderation actions recorded yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(auditLogsState.data, key = { it.id }) { entry ->
                            Surface(
                                color = palette.surfaceElevated,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${entry.action} • ${entry.targetName}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = fmt.format(entry.createdAt?.toDate() ?: Date()),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (entry.details.isNotBlank()) {
                                        Text(
                                            text = entry.details,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "By ${entry.actorName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
