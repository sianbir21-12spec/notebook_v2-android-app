package com.example.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddReaction
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.ActiveRoom
import com.example.data.model.BroadcastAnnouncement
import com.example.data.model.BroadcastPriority
import com.example.data.model.Channel
import com.example.data.model.GroupChat
import com.example.data.model.ChatMessage
import com.example.data.model.PresenceState
import com.example.data.model.ResolvedPresence
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.model.resolveEffectivePresence
import com.example.ui.components.CampusAvatar
import com.example.ui.components.CampusImage
import com.example.ui.components.RoleBadge
import com.example.ui.components.formatPresenceSubtitle
import com.example.ui.theme.LocalCampusPalette
import com.example.util.ImageUtils
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val QUICK_EMOJIS = listOf("👍", "❤️", "😂", "🔥", "📚", "🚀")

private val EMOJI_CATEGORIES = linkedMapOf(
    "Smileys" to listOf("😀", "😂", "🥳", "😎", "🤔", "😭", "🤯", "🙌", "👏", "🔥", "💯", "✨"),
    "School" to listOf("📚", "📝", "🎓", "💻", "🧪", "📐", "🖊️", "📅", "⏰", "🏆", "💡", "🧠"),
    "Fun" to listOf("🎮", "🕹️", "🎲", "🍕", "☕", "🎧", "🚀", "⚡", "🌈", "🎉", "🎵", "⭐"),
    "Hands" to listOf("👍", "👎", "❤️", "🤝", "✌️", "🫶", "💪", "🙏", "👀", "🎯")
)

private val SLASH_COMMANDS = listOf(
    "/arcade" to "Open Campus Arcade (4 retro games)",
    "/roll" to "Roll a random number 1–100",
    "/flip" to "Flip a coin (Heads or Tails)",
    "/gif " to "Post a formatted GIF tag",
    "/clear" to "Clear current room view locally",
    "/help" to "List available slash commands"
)

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onOpenArcade: () -> Unit,
    onOpenAdmin: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalCampusPalette.current

    val currentUser by viewModel.currentUserProfile.collectAsStateWithLifecycle()
    val channelsState by viewModel.channelsState.collectAsStateWithLifecycle()
    val classmatesState by viewModel.classmatesState.collectAsStateWithLifecycle()
    val presenceMap by viewModel.presenceMap.collectAsStateWithLifecycle()
    val lastSeenMap by viewModel.lastSeenMap.collectAsStateWithLifecycle()
    val dmPoliciesMap by viewModel.dmPoliciesMap.collectAsStateWithLifecycle()
    val studyGroupFilter by viewModel.studyGroupFilter.collectAsStateWithLifecycle()
    val activeRoom by viewModel.activeRoom.collectAsStateWithLifecycle()
    val messagesState by viewModel.activeMessagesState.collectAsStateWithLifecycle()
    val channelUnreads by viewModel.channelUnreadCounts.collectAsStateWithLifecycle()
    val dmUnreads by viewModel.dmUnreadCounts.collectAsStateWithLifecycle()
    val groupChats by viewModel.groupChats.collectAsStateWithLifecycle()
    val groupUnreads by viewModel.groupUnreadCounts.collectAsStateWithLifecycle()
    val localBookmarks by viewModel.localBookmarks.collectAsStateWithLifecycle()
    val typingUsers by viewModel.typingUsers.collectAsStateWithLifecycle()
    val composerText by viewModel.composerText.collectAsStateWithLifecycle()
    val stagedPhoto by viewModel.stagedPhotoDataUri.collectAsStateWithLifecycle()
    val replyTarget by viewModel.replyTarget.collectAsStateWithLifecycle()
    val editingMessage by viewModel.editingMessage.collectAsStateWithLifecycle()
    val activeBroadcast by viewModel.activeBroadcast.collectAsStateWithLifecycle()
    val dismissedBroadcastSig by viewModel.dismissedBroadcastSig.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val unreadNotifCount by viewModel.unreadNotificationCount.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val currentSessionId by viewModel.currentSessionId.collectAsStateWithLifecycle()
    val activeRoomReactions by viewModel.activeRoomReactions.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    var showEmojiPicker by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showNotificationsDialog by remember { mutableStateOf(false) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var showGroupInfoDialog by remember { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }
    var lightboxImage by remember { mutableStateOf<String?>(null) }
    var actionTargetMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var scrollToMessageId by remember { mutableStateOf<String?>(null) }

    val channels = (channelsState as? UiState.Success)?.data ?: emptyList()
    val classmates = (classmatesState as? UiState.Success)?.data ?: emptyList()
    val currentRoom = activeRoom

    val activeChannel: Channel? = when (currentRoom) {
        is ActiveRoom.ChannelRoom ->
            channels.firstOrNull { it.slug == currentRoom.channelId }
        else -> null
    }
    val activeGroup: GroupChat? = when (currentRoom) {
        is ActiveRoom.GroupRoom ->
            groupChats.firstOrNull { it.id == currentRoom.groupId }
        else -> null
    }
    val dmPeer: UserProfile? = when (currentRoom) {
        is ActiveRoom.DirectMessageRoom ->
            classmates.firstOrNull { it.uid == currentRoom.peerUid }
        else -> null
    }
    val dmPeerPresence: ResolvedPresence? = dmPeer?.let { peer ->
        resolveEffectivePresence(presenceMap[peer.uid], lastSeenMap[peer.uid], peer)
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { ev ->
            when (ev) {
                is ChatUiEvent.ShowMessage -> snackbarHostState.showSnackbar(ev.text)
                ChatUiEvent.OpenArcade -> onOpenArcade()
                ChatUiEvent.OpenProfile -> onOpenProfile()
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.stagePhotoFromUri(uri)
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) viewModel.stagePhotoFromUri(uri)
        pendingCameraUri = null
    }

    fun launchCameraCapture() {
        val file = ImageUtils.createTempCameraFile(context)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pendingCameraUri = uri
        takePictureLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchCameraCapture()
        else scope.launch {
            snackbarHostState.showSnackbar("Camera permission is needed to take study snaps.")
        }
    }

    fun onCameraClicked() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) launchCameraCapture()
        else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.pressed }) {
                            viewModel.recordUserInteraction()
                        }
                    }
                }
            }
    ) {
        val isExpanded = maxWidth >= 840.dp

        val sidebarContent: @Composable () -> Unit = {
            ChatSidebar(
                currentUser = currentUser,
                channels = channels,
                classmates = classmates,
                presenceMap = presenceMap,
                lastSeenMap = lastSeenMap,
                dmPoliciesMap = dmPoliciesMap,
                studyGroupFilter = studyGroupFilter,
                activeRoom = activeRoom,
                channelUnreads = channelUnreads,
                dmUnreads = dmUnreads,
                groupChats = groupChats,
                groupUnreads = groupUnreads,
                onSelectStudyGroupFilter = viewModel::setStudyGroupFilter,
                onSelectChannel = { slug ->
                    viewModel.selectChannel(slug)
                    if (!isExpanded) scope.launch { drawerState.close() }
                },
                onSelectDmPeer = { peerUid ->
                    viewModel.openDirectMessage(peerUid)
                    if (!isExpanded) scope.launch { drawerState.close() }
                },
                onSelectGroup = { grpId ->
                    viewModel.selectGroupChat(grpId)
                    if (!isExpanded) scope.launch { drawerState.close() }
                },
                onCreateGroupClick = {
                    showCreateGroupDialog = true
                    if (!isExpanded) scope.launch { drawerState.close() }
                },
                onOpenBookmarks = {
                    showBookmarksDialog = true
                    if (!isExpanded) scope.launch { drawerState.close() }
                },
                onOpenArcade = {
                    if (!isExpanded) scope.launch { drawerState.close() }
                    onOpenArcade()
                },
                onOpenAdmin = {
                    if (!isExpanded) scope.launch { drawerState.close() }
                    onOpenAdmin()
                },
                onOpenProfile = {
                    if (!isExpanded) scope.launch { drawerState.close() }
                    onOpenProfile()
                },
                onOpenSettings = {
                    if (!isExpanded) scope.launch { drawerState.close() }
                    onOpenSettings()
                }
            )
        }

        val mainChatPane: @Composable () -> Unit = {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    ChatTopBar(
                        showMenuButton = !isExpanded,
                        activeChannel = activeChannel,
                        activeGroup = activeGroup,
                        dmPeer = dmPeer,
                        dmPeerPresence = dmPeerPresence,
                        currentUser = currentUser,
                        unreadNotificationCount = unreadNotifCount,
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenSearch = { showSearchDialog = true },
                        onOpenNotifications = { showNotificationsDialog = true },
                        onOpenGroupInfo = { showGroupInfoDialog = true },
                        onOpenBookmarks = { showBookmarksDialog = true },
                        onOpenArcade = onOpenArcade,
                        onOpenAdmin = onOpenAdmin,
                        onOpenSettings = onOpenSettings
                    )
                },
                bottomBar = {
                    val isStaff = currentUser?.parsedRole?.isStaff == true
                    val isLockedForUser = (activeChannel?.locked == true) && !isStaff
                    val isMuted = currentUser?.muted == true
                    val isBanned = currentUser?.banned == true
                    val isSessionPending = currentSessionId.isBlank()
                    val dmBlockedByOptOut = (activeRoom is ActiveRoom.DirectMessageRoom) &&
                        !isStaff &&
                        (dmPoliciesMap[(activeRoom as ActiveRoom.DirectMessageRoom).peerUid] == false)

                    ChatComposerSection(
                        composerText = composerText,
                        stagedPhoto = stagedPhoto,
                        replyTarget = replyTarget,
                        editingMessage = editingMessage,
                        placeholder = when {
                            editingMessage != null -> "Edit your message…"
                            activeChannel != null -> stringResource(R.string.message_placeholder, activeChannel.name)
                            dmPeer != null -> stringResource(R.string.dm_placeholder, dmPeer.name)
                            else -> "Type a message…"
                        },
                        isDisabled = isLockedForUser || isMuted || isBanned || dmBlockedByOptOut || isSessionPending,
                        disabledReason = when {
                            isBanned -> stringResource(R.string.banned_notice)
                            isMuted -> stringResource(R.string.muted_notice)
                            isLockedForUser -> stringResource(R.string.channel_locked_notice)
                            dmBlockedByOptOut -> "This classmate is not accepting new direct messages."
                            isSessionPending -> "Connecting secure session…"
                            else -> null
                        },
                        showEmojiPicker = showEmojiPicker,
                        onToggleEmojiPicker = { showEmojiPicker = !showEmojiPicker },
                        onCancelReplyOrEdit = viewModel::cancelReplyOrEdit,
                        onTextChange = viewModel::updateComposerText,
                        onWrapFormat = viewModel::wrapComposerSelection,
                        onInsertEmoji = viewModel::insertEmojiToComposer,
                        onCameraClick = ::onCameraClicked,
                        onGalleryClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onClearPhoto = viewModel::clearStagedPhoto,
                        onSend = viewModel::sendMessageOrCommand
                    )
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    val broadcast = activeBroadcast
                    val broadcastSig = broadcast?.let {
                        "${it.title}|${it.message}|${it.updatedAt?.seconds ?: 0L}"
                    } ?: ""
                    if (broadcast != null && broadcast.active && broadcast.message.isNotBlank() && broadcastSig != dismissedBroadcastSig) {
                        CampusBroadcastBanner(
                            broadcast = broadcast,
                            onDismiss = { viewModel.dismissBroadcast(broadcast) }
                        )
                    }

                    val messageListState = rememberLazyListState()
                    val msgs = (messagesState as? UiState.Success)?.data ?: emptyList()
                    var lastScrolledRoom by remember { mutableStateOf("") }
                    var lastKnownCount by remember(activeRoom.roomId) { mutableIntStateOf(0) }

                    LaunchedEffect(scrollToMessageId, messagesState, activeRoom.roomId) {
                        val jumpId = scrollToMessageId ?: return@LaunchedEffect
                        val loaded = (messagesState as? UiState.Success)?.data ?: return@LaunchedEffect
                        val idx = loaded.indexOfFirst { it.id == jumpId }
                        if (idx >= 0) {
                            lastScrolledRoom = activeRoom.roomId
                            lastKnownCount = loaded.size
                            messageListState.animateScrollToItem(idx + 1)
                            scrollToMessageId = null
                        } else {
                            scrollToMessageId = null
                            snackbarHostState.showSnackbar("Target message is outside the loaded window.")
                        }
                    }

                    LaunchedEffect(msgs.size, activeRoom.roomId) {
                        if (scrollToMessageId != null) return@LaunchedEffect
                        if (msgs.isNotEmpty()) {
                            if (lastScrolledRoom != activeRoom.roomId) {
                                lastScrolledRoom = activeRoom.roomId
                                lastKnownCount = msgs.size
                                messageListState.scrollToItem(msgs.size)
                            } else if (msgs.size > lastKnownCount) {
                                val lastVisible = messageListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                                val nearBottom = lastVisible >= (msgs.size - 3)
                                lastKnownCount = msgs.size
                                if (nearBottom) {
                                    messageListState.animateScrollToItem(msgs.size)
                                }
                            } else {
                                lastKnownCount = msgs.size
                            }
                        }
                    }

                    val pinnedMessages = remember(msgs) { msgs.filter { it.pinned } }
                    if (pinnedMessages.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { scrollToMessageId = pinnedMessages.last().id }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PushPin,
                                    contentDescription = "Pinned",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Pinned: ${pinnedMessages.last().content.ifBlank { "Photo attachment" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (val state = messagesState) {
                            UiState.Loading -> {
                                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                            }

                            is UiState.Error -> {
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = state.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }

                            is UiState.Success -> {
                                if (state.data.isEmpty()) {
                                    EmptyRoomPlaceholder(
                                        title = activeChannel?.let { "#${it.name}" }
                                            ?: dmPeer?.name
                                            ?: "Campus Chat",
                                        subtitle = activeChannel?.topic
                                            ?: "Start a private conversation with your classmate.",
                                        modifier = Modifier.align(Alignment.Center)
                                    )
                                } else {
                                    LazyColumn(
                                        state = messageListState,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        item { Spacer(modifier = Modifier.height(6.dp)) }
                                        items(state.data, key = { it.id }) { msg ->
                                            val senderProfile = classmates.firstOrNull { it.uid == msg.senderUid }
                                            val senderAvatarUrl = senderProfile?.picture?.takeIf { it.isNotBlank() } ?: msg.senderPicture
                                            val senderPresence = senderProfile?.let {
                                                resolveEffectivePresence(presenceMap[it.uid], lastSeenMap[it.uid], it)
                                            }
                                            val mergedReactions = activeRoomReactions[msg.id].orEmpty()
                                                .ifEmpty { msg.reactions }
                                            val actionsEnabled = currentSessionId.isNotBlank()
                                            ChatMessageCard(
                                                message = msg,
                                                senderAvatarUrl = senderAvatarUrl,
                                                reactions = mergedReactions,
                                                actionsEnabled = actionsEnabled,
                                                currentUser = currentUser,
                                                senderPresenceState = senderPresence?.state,
                                                palette = palette,
                                                onToggleReaction = { emoji -> viewModel.toggleReaction(msg, emoji) },
                                                onOpenActions = { actionTargetMessage = msg },
                                                onReplyQuoteClick = { targetId -> scrollToMessageId = targetId },
                                                onImageClick = { img -> lightboxImage = img },
                                                onAuthorClick = { uid ->
                                                    if (uid != currentUser?.uid) viewModel.openDirectMessage(uid)
                                                }
                                            )
                                        }
                                        item { Spacer(modifier = Modifier.height(6.dp)) }
                                    }
                                }
                            }
                        }
                    }

                    if (typingUsers.isNotEmpty()) {
                        val names = typingUsers.joinToString(", ") { it.name }
                        Text(
                            text = "$names ${if (typingUsers.size == 1) "is" else "are"} typing…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        if (isExpanded) {
            Row(modifier = Modifier.fillMaxSize()) {
                sidebarContent()
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    mainChatPane()
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = palette.sidebarBg,
                        modifier = Modifier.width(300.dp)
                    ) {
                        sidebarContent()
                    }
                }
            ) {
                mainChatPane()
            }
        }
    }

    val selectedMsg = actionTargetMessage
    if (selectedMsg != null) {
        val isStaff = currentUser?.parsedRole?.isStaff == true
        val isOwn = selectedMsg.senderUid == currentUser?.uid
        Dialog(onDismissRequest = { actionTargetMessage = null }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = palette.surfaceElevated,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "Message Actions",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val sessionActive = currentSessionId.isNotBlank()
                        QUICK_EMOJIS.forEach { emoji ->
                            Surface(
                                color = palette.surfaceCard,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = sessionActive) {
                                        viewModel.toggleReaction(selectedMsg, emoji)
                                        actionTargetMessage = null
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(text = emoji, fontSize = 20.sp)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    TextButton(
                        onClick = {
                            viewModel.startReply(selectedMsg)
                            actionTargetMessage = null
                        },
                        modifier = Modifier.fillMaxWidth().testTag("action_reply_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reply")
                    }

                    val isBookmarked = localBookmarks.any { it.messageId == selectedMsg.id }
                    TextButton(
                        onClick = {
                            viewModel.toggleLocalBookmark(selectedMsg)
                            actionTargetMessage = null
                        },
                        modifier = Modifier.fillMaxWidth().testTag("action_bookmark_button")
                    ) {
                        Icon(
                            if (isBookmarked) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkBorder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isBookmarked) "Remove Bookmark" else "Bookmark Message")
                    }

                    if (isOwn && selectedMsg.content.isNotBlank()) {
                        TextButton(
                            onClick = {
                                viewModel.startEdit(selectedMsg)
                                actionTargetMessage = null
                            },
                            modifier = Modifier.fillMaxWidth().testTag("action_edit_button")
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Edit Message")
                        }
                    }

                    if (isStaff && currentRoom is ActiveRoom.ChannelRoom) {
                        TextButton(
                            onClick = {
                                viewModel.adminTogglePin(currentRoom.roomId, selectedMsg)
                                actionTargetMessage = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.PushPin, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (selectedMsg.pinned) "Unpin Message" else "Pin to Channel")
                        }
                    }

                    val isGroupAdmin = activeGroup?.adminUids?.contains(currentUser?.uid) == true
                    if (isGroupAdmin && currentRoom is ActiveRoom.GroupRoom) {
                        TextButton(
                            onClick = {
                                viewModel.toggleGroupPin(currentRoom.groupId, selectedMsg)
                                actionTargetMessage = null
                            },
                            modifier = Modifier.fillMaxWidth().testTag("action_pin_group_button")
                        ) {
                            Icon(Icons.Rounded.PushPin, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (selectedMsg.pinned) "Unpin from Group" else "Pin to Group")
                        }
                    }

                    if (isOwn || (isStaff && currentRoom is ActiveRoom.ChannelRoom) || (isGroupAdmin && currentRoom is ActiveRoom.GroupRoom)) {
                        TextButton(
                            onClick = {
                                if (isOwn) {
                                    viewModel.deleteOwnMessage(selectedMsg)
                                } else if (currentRoom is ActiveRoom.ChannelRoom) {
                                    viewModel.adminDeleteMessage(currentRoom.roomId, selectedMsg.id)
                                } else if (currentRoom is ActiveRoom.GroupRoom) {
                                    viewModel.deleteGroupMessage(currentRoom.groupId, selectedMsg.id)
                                }
                                actionTargetMessage = null
                            },
                            modifier = Modifier.fillMaxWidth().testTag("action_delete_button")
                        ) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Delete Message", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    if (showSearchDialog) {
        BoundedSearchDialog(
            query = searchQuery,
            results = searchResults,
            onQueryChange = viewModel::updateSearchQuery,
            onSelectResult = { res ->
                if (res.roomType == "dm" && !res.peerUid.isNullOrBlank()) {
                    viewModel.openDirectMessage(res.peerUid)
                } else if (res.roomType == "group") {
                    viewModel.selectGroupChat(res.roomId)
                } else {
                    viewModel.selectChannel(res.roomId)
                }
                if (!res.messageId.isNullOrBlank()) {
                    scrollToMessageId = res.messageId
                }
            },
            onDismiss = {
                viewModel.updateSearchQuery("")
                showSearchDialog = false
            }
        )
    }

    if (showNotificationsDialog) {
        NotificationCenterDialog(
            notifications = notifications,
            onMarkRead = viewModel::markNotificationRead,
            onMarkAllRead = viewModel::markAllNotificationsRead,
            onClearAll = viewModel::clearNotifications,
            onNavigateDeepLink = viewModel::handleDeepLink,
            onDismiss = { showNotificationsDialog = false }
        )
    }

    if (showCreateGroupDialog) {
        CreateGroupDialog(
            currentUser = currentUser,
            classmates = classmates,
            onDismiss = { showCreateGroupDialog = false },
            onCreateGroup = { name, icon, topic, uids ->
                viewModel.createGroupChat(name, icon, topic, uids)
                showCreateGroupDialog = false
            }
        )
    }

    val grp = activeGroup
    if (showGroupInfoDialog && grp != null) {
        GroupInfoDialog(
            group = grp,
            currentUser = currentUser,
            classmates = classmates,
            presenceMap = presenceMap,
            lastSeenMap = lastSeenMap,
            onUpdateDetails = { name, icon, topic ->
                viewModel.updateGroupDetails(grp.id, name, icon, topic)
            },
            onAddMembers = { uids ->
                viewModel.addGroupMembers(grp.id, uids)
            },
            onToggleAdmin = { uid, makeAdmin ->
                viewModel.toggleGroupAdmin(grp.id, uid, makeAdmin)
            },
            onRemoveMember = { uid ->
                viewModel.removeGroupMember(grp.id, uid)
            },
            onLeaveGroup = {
                showGroupInfoDialog = false
                viewModel.leaveGroupChat(grp.id)
            },
            onDisbandGroup = {
                showGroupInfoDialog = false
                viewModel.deleteGroupChat(grp.id)
            },
            onDismiss = { showGroupInfoDialog = false }
        )
    }

    if (showBookmarksDialog) {
        LocalBookmarksDialog(
            bookmarks = localBookmarks,
            onOpenBookmark = { bookmark ->
                val targetMsgId = viewModel.jumpToBookmark(bookmark)
                scrollToMessageId = targetMsgId
                showBookmarksDialog = false
            },
            onRemoveBookmark = { key ->
                viewModel.removeLocalBookmark(key)
            },
            onClearAll = {
                viewModel.clearLocalBookmarks()
            },
            onDismiss = { showBookmarksDialog = false }
        )
    }

    val previewImg = lightboxImage
    if (previewImg != null) {
        Dialog(onDismissRequest = { lightboxImage = null }) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.Black,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    CampusImage(
                        source = previewImg,
                        contentDescription = "Full photo preview",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(440.dp),
                        contentScale = ContentScale.Fit
                    )
                    IconButton(
                        onClick = { lightboxImage = null },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close preview", tint = Color.White)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatTopBar(
    showMenuButton: Boolean,
    activeChannel: Channel?,
    activeGroup: GroupChat? = null,
    dmPeer: UserProfile?,
    dmPeerPresence: ResolvedPresence?,
    currentUser: UserProfile?,
    unreadNotificationCount: Int,
    onOpenDrawer: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenGroupInfo: (() -> Unit)? = null,
    onOpenBookmarks: () -> Unit = {},
    onOpenArcade: () -> Unit,
    onOpenAdmin: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val palette = LocalCampusPalette.current
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showMenuButton) {
                    IconButton(
                        onClick = onOpenDrawer,
                        modifier = Modifier.testTag("open_drawer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = stringResource(R.string.drawer_content_desc)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = when {
                                activeChannel != null -> "${activeChannel.icon} ${activeChannel.name}"
                                activeGroup != null -> "${activeGroup.icon} ${activeGroup.name}"
                                dmPeer != null -> "💬 ${dmPeer.name}"
                                else -> "CampusConnect"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (activeChannel?.locked == true) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Locked",
                                tint = palette.studyingAmber,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Text(
                        text = when {
                            activeChannel != null -> activeChannel.topic
                            activeGroup != null -> if (activeGroup.topic.isNotBlank()) activeGroup.topic else "${activeGroup.memberUids.size} members"
                            dmPeer != null && dmPeerPresence != null -> formatPresenceSubtitle(dmPeerPresence)
                            dmPeer != null -> "Direct Message"
                            else -> ""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onOpenSearch,
                    modifier = Modifier.testTag("topbar_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search rooms and messages"
                    )
                }

                IconButton(
                    onClick = onOpenBookmarks,
                    modifier = Modifier.testTag("topbar_bookmarks_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkBorder,
                        contentDescription = "Saved Bookmarks"
                    )
                }

                if (activeGroup != null && onOpenGroupInfo != null) {
                    IconButton(
                        onClick = onOpenGroupInfo,
                        modifier = Modifier.testTag("topbar_group_info_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Group Info",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                IconButton(
                    onClick = onOpenNotifications,
                    modifier = Modifier.testTag("topbar_notifications_button")
                ) {
                    BadgedBox(
                        badge = {
                            if (unreadNotificationCount > 0) {
                                Badge {
                                    Text(unreadNotificationCount.coerceAtMost(99).toString())
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Notifications,
                            contentDescription = "Open notification center"
                        )
                    }
                }

                IconButton(
                    onClick = onOpenArcade,
                    modifier = Modifier.testTag("topbar_arcade_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SportsEsports,
                        contentDescription = stringResource(R.string.arcade_content_desc),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                if (currentUser?.parsedRole?.isStaff == true) {
                    IconButton(
                        onClick = onOpenAdmin,
                        modifier = Modifier.testTag("topbar_admin_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = stringResource(R.string.admin_content_desc),
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("topbar_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.settings_content_desc)
                    )
                }
            }
            HorizontalDivider(color = palette.borderSubtle)
        }
    }
}

@Composable
private fun CampusBroadcastBanner(
    broadcast: BroadcastAnnouncement,
    onDismiss: () -> Unit
) {
    val palette = LocalCampusPalette.current
    val bannerColor = when (broadcast.parsedPriority) {
        BroadcastPriority.URGENT -> palette.dangerRose
        BroadcastPriority.WARNING -> palette.studyingAmber
        BroadcastPriority.CELEBRATION -> palette.celebrationViolet
        BroadcastPriority.INFO -> MaterialTheme.colorScheme.primary
    }
    Surface(
        color = bannerColor.copy(alpha = 0.16f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, bannerColor.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Campaign,
                contentDescription = "Announcement",
                tint = bannerColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (broadcast.title.isNotBlank()) {
                    Text(
                        text = broadcast.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = bannerColor
                    )
                }
                Text(
                    text = broadcast.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Dismiss announcement", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun EmptyRoomPlaceholder(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalCampusPalette.current
    Surface(
        color = palette.surfaceElevated,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .padding(24.dp)
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(20.dp))
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Welcome to $title",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatMessageCard(
    message: ChatMessage,
    senderAvatarUrl: String,
    reactions: Map<String, List<String>>,
    actionsEnabled: Boolean,
    currentUser: UserProfile?,
    senderPresenceState: PresenceState?,
    palette: com.example.ui.theme.CampusPalette,
    onToggleReaction: (String) -> Unit,
    onOpenActions: () -> Unit,
    onReplyQuoteClick: (String) -> Unit,
    onImageClick: (String) -> Unit,
    onAuthorClick: (String) -> Unit
) {
    val isMine = message.senderUid == currentUser?.uid
    val timeFormat = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    val timestampText = remember(message.createdAt) {
        val date = message.createdAt?.toDate() ?: Date()
        timeFormat.format(date)
    }

    Surface(
        color = if (isMine) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
        else palette.surfaceElevated.copy(alpha = 0.85f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (message.pinned) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                else palette.borderSubtle,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(enabled = actionsEnabled, onClick = onOpenActions)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            CampusAvatar(
                name = message.senderName,
                pictureUrl = senderAvatarUrl,
                presenceState = senderPresenceState,
                size = 38.dp,
                modifier = Modifier.clickable { onAuthorClick(message.senderUid) }
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = message.senderName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        RoleBadge(role = message.parsedSenderRole)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = timestampText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (message.editedAt != null) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "(edited)",
                                style = MaterialTheme.typography.labelSmall,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenActions,
                        enabled = actionsEnabled,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddReaction,
                            contentDescription = "Message actions",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                val quoteId = message.replyToId
                if (!quoteId.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        color = palette.surfaceCard,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .clickable { onReplyQuoteClick(quoteId) }
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(
                                text = "↩ ${message.replyToSenderName ?: "Reply"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = message.replyToPreview.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (message.content.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    val primaryColor = MaterialTheme.colorScheme.primary
                    val annotated = remember(message.content, currentUser?.name, palette, primaryColor) {
                        formatChatMessageText(
                            raw = message.content,
                            currentUserName = currentUser?.name ?: "",
                            primaryColor = primaryColor,
                            palette = palette
                        )
                    }
                    Text(
                        text = annotated,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                val attachment = message.image
                if (!attachment.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    CampusImage(
                        source = attachment,
                        contentDescription = "Shared photo",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onImageClick(attachment) },
                        contentScale = ContentScale.Crop
                    )
                }

                if (reactions.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        reactions.forEach { (emoji, uids) ->
                            val reactedByMe = currentUser?.uid in uids
                            Surface(
                                color = if (reactedByMe) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                else palette.surfaceCard,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(999.dp))
                                    .border(
                                        width = 1.dp,
                                        color = if (reactedByMe) MaterialTheme.colorScheme.primary else palette.borderSubtle,
                                        shape = RoundedCornerShape(999.dp)
                                    )
                                    .clickable(enabled = actionsEnabled) { onToggleReaction(emoji) }
                            ) {
                                Text(
                                    text = "$emoji ${uids.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                val readersCount = (message.seenBy.size - 1).coerceAtLeast(0)
                if (isMine && readersCount > 0) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Seen by $readersCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatComposerSection(
    composerText: String,
    stagedPhoto: String?,
    replyTarget: ChatMessage?,
    editingMessage: ChatMessage?,
    placeholder: String,
    isDisabled: Boolean,
    disabledReason: String?,
    showEmojiPicker: Boolean,
    onToggleEmojiPicker: () -> Unit,
    onCancelReplyOrEdit: () -> Unit,
    onTextChange: (String) -> Unit,
    onWrapFormat: (String, String) -> Unit,
    onInsertEmoji: (String) -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onClearPhoto: () -> Unit,
    onSend: () -> Unit
) {
    val palette = LocalCampusPalette.current
    val showSlashMenu = editingMessage == null && composerText.startsWith("/") && !composerText.contains(" ")

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = palette.borderSubtle)

            if (replyTarget != null || editingMessage != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surfaceElevated)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("reply_edit_banner"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (editingMessage != null) Icons.Rounded.Edit else Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (editingMessage != null) "Editing message"
                            else "Replying to ${replyTarget?.senderName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = (editingMessage?.content ?: replyTarget?.content).orEmpty()
                                .ifBlank { "Photo attachment" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onCancelReplyOrEdit, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel reply or edit", modifier = Modifier.size(20.dp))
                    }
                }
            }

            AnimatedVisibility(visible = showSlashMenu) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surfaceElevated)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    SLASH_COMMANDS
                        .filter { it.first.startsWith(composerText.lowercase()) }
                        .forEach { (cmd, desc) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        onTextChange(cmd)
                                        if (cmd == "/arcade") onSend()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = cmd.trim(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                }
            }

            AnimatedVisibility(visible = showEmojiPicker) {
                var selectedTab by remember { mutableStateOf("Smileys") }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.surfaceElevated)
                        .padding(12.dp)
                ) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(EMOJI_CATEGORIES.keys.toList()) { category ->
                            Surface(
                                color = if (selectedTab == category) MaterialTheme.colorScheme.primary
                                else palette.surfaceCard,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { selectedTab = category }
                            ) {
                                Text(
                                    text = category,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selectedTab == category) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EMOJI_CATEGORIES[selectedTab].orEmpty().forEach { emoji ->
                            Surface(
                                color = palette.surfaceCard,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onInsertEmoji(emoji) }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(text = emoji, fontSize = 20.sp)
                                }
                            }
                        }
                    }
                }
            }

            if (stagedPhoto != null && editingMessage == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CampusImage(
                        source = stagedPhoto,
                        contentDescription = "Staged attachment",
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Photo ready to send",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onClearPhoto) {
                        Icon(Icons.Rounded.Close, contentDescription = "Remove photo")
                    }
                }
            }

            if (disabledReason != null) {
                Text(
                    text = disabledReason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.studyingAmber,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FormatChip("B") { onWrapFormat("**", "**") }
                    FormatChip("I") { onWrapFormat("_", "_") }
                    FormatChip("S") { onWrapFormat("~", "~") }
                    FormatChip("</>") { onWrapFormat("`", "`") }

                    Spacer(modifier = Modifier.weight(1f))

                    IconButton(
                        onClick = onToggleEmojiPicker,
                        modifier = Modifier.testTag("composer_emoji_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EmojiEmotions,
                            contentDescription = stringResource(R.string.emoji_content_desc),
                            tint = if (showEmojiPicker) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (editingMessage == null) {
                        IconButton(
                            onClick = onCameraClick,
                            modifier = Modifier.testTag("composer_camera_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = stringResource(R.string.camera_content_desc),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onGalleryClick,
                            modifier = Modifier.testTag("composer_gallery_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = stringResource(R.string.photo_picker_content_desc),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = composerText,
                        onValueChange = { if (it.length <= 2000) onTextChange(it) },
                        placeholder = {
                            Text(
                                text = placeholder,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = palette.borderSubtle,
                            focusedContainerColor = palette.surfaceElevated,
                            unfocusedContainerColor = palette.surfaceElevated
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("message_input")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val canSend = !isDisabled && (composerText.isNotBlank() || (stagedPhoto != null && editingMessage == null))
                    Surface(
                        color = if (canSend) MaterialTheme.colorScheme.primary else palette.surfaceCard,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canSend, onClick = onSend)
                            .testTag("send_message_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = stringResource(R.string.send_content_desc),
                                tint = if (canSend) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatChip(label: String, onClick: () -> Unit) {
    val palette = LocalCampusPalette.current
    Surface(
        color = palette.surfaceCard,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .padding(horizontal = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}
