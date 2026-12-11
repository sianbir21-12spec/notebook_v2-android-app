package com.example.ui.chat

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.ActiveRoom
import com.example.data.model.AuditLog
import com.example.data.model.BroadcastAnnouncement
import com.example.data.model.BroadcastPriority
import com.example.data.model.Channel
import com.example.data.model.ChatMessage
import com.example.data.model.DmThread
import com.example.data.model.OWNER_ADMIN_EMAIL
import com.example.data.model.ReadState
import com.example.data.model.TypingStatus
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.model.UserStatus
import com.example.data.model.buildDmRoomId
import com.example.data.preferences.ArcadeHighScores
import com.example.data.preferences.NotificationPreferences
import com.example.data.preferences.PreferencesRepository
import com.example.data.repository.AdminRepository
import com.example.data.repository.ChatRepository
import com.example.ui.theme.CampusThemeMode
import com.example.util.ImageUtils
import com.example.util.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val chatRepo: ChatRepository,
    private val adminRepo: AdminRepository,
    private val prefsRepo: PreferencesRepository,
    private val appContext: Context,
    val currentUserId: String
) : ViewModel() {

    private companion object {
        const val TAG = "ChatViewModel"
        const val STOP_TIMEOUT_MS = 5000L
    }

    private val _activeRoom = MutableStateFlow<ActiveRoom>(ActiveRoom.ChannelRoom("general"))
    val activeRoom: StateFlow<ActiveRoom> = _activeRoom.asStateFlow()

    private val _composerText = MutableStateFlow("")
    val composerText: StateFlow<String> = _composerText.asStateFlow()

    private val _stagedPhotoDataUri = MutableStateFlow<String?>(null)
    val stagedPhotoDataUri: StateFlow<String?> = _stagedPhotoDataUri.asStateFlow()

    private val _localClearedCutoff = MutableStateFlow<Map<String, Long>>(emptyMap())

    private val _events = MutableSharedFlow<ChatUiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<ChatUiEvent> = _events.asSharedFlow()

    private val _isSyncingUser = MutableStateFlow(true)
    val isSyncingUser: StateFlow<Boolean> = _isSyncingUser.asStateFlow()

    private val _syncError = MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError.asStateFlow()

    private val knownMessageIds = mutableSetOf<String>()
    private var initialMessagesPrimed = false
    private var typingStopJob: Job? = null

    val themeMode: StateFlow<CampusThemeMode> = prefsRepo.themeModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CampusThemeMode.MIDNIGHT)

    val notificationPrefs: StateFlow<NotificationPreferences> = prefsRepo.notificationPrefsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), NotificationPreferences())

    val arcadeHighScores: StateFlow<ArcadeHighScores> = prefsRepo.arcadeHighScoresFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ArcadeHighScores())

    val dismissedBroadcastSig: StateFlow<String> = prefsRepo.dismissedBroadcastSigFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), "")

    val currentUserProfile: StateFlow<UserProfile?> = chatRepo.observeCurrentUser(currentUserId)
        .catch { error ->
            unwrapFirestoreError(error, "currentUser")
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val channelsState: StateFlow<UiState<List<Channel>>> = chatRepo.observeChannels()
        .asUiState("Failed to load channels")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val classmatesState: StateFlow<UiState<List<UserProfile>>> = chatRepo.observeClassmates()
        .asUiState("Failed to load classmates")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val dmThreads: StateFlow<List<DmThread>> = chatRepo.observeDmThreads(currentUserId)
        .catch { error ->
            unwrapFirestoreError(error, "dmThreads")
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val readStates: StateFlow<Map<String, ReadState>> = chatRepo.observeReadStates(currentUserId)
        .catch { error ->
            unwrapFirestoreError(error, "readStates")
            emit(emptyMap())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val activeBroadcast: StateFlow<BroadcastAnnouncement?> = chatRepo.observeActiveBroadcast()
        .catch { error ->
            unwrapFirestoreError(error, "broadcast")
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val channelMessagesMap: StateFlow<Map<String, List<ChatMessage>>> = channelsState
        .flatMapLatest { state ->
            val channels = (state as? UiState.Success)?.data ?: emptyList()
            if (channels.isEmpty()) {
                flowOf(emptyMap())
            } else {
                val perChannelFlows = channels.map { ch ->
                    chatRepo.observeChannelMessages(ch.slug)
                        .map { msgs -> ch.slug to msgs }
                        .catch { error ->
                            unwrapFirestoreError(error, "channelMessages/${ch.slug}")
                            emit(ch.slug to emptyList())
                        }
                }
                combine(perChannelFlows) { pairs -> pairs.toMap() }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val activeMessagesState: StateFlow<UiState<List<ChatMessage>>> = combine(
        _activeRoom,
        channelMessagesMap,
        _localClearedCutoff
    ) { room, chMap, cutoffs -> Triple(room, chMap, cutoffs) }
        .flatMapLatest { (room, chMap, cutoffs) ->
            val cutoffMs = cutoffs[room.roomId] ?: 0L
            when (room) {
                is ActiveRoom.ChannelRoom -> {
                    val raw = chMap[room.channelId] ?: emptyList()
                    val filtered = if (cutoffMs > 0L) {
                        raw.filter { (it.createdAt?.toDate()?.time ?: 0L) > cutoffMs }
                    } else raw
                    flowOf(UiState.Success(filtered))
                }

                is ActiveRoom.DirectMessageRoom -> {
                    chatRepo.observeDmMessages(room.dmId)
                        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { msgs ->
                            val filtered = if (cutoffMs > 0L) {
                                msgs.filter { (it.createdAt?.toDate()?.time ?: 0L) > cutoffMs }
                            } else msgs
                            UiState.Success(filtered)
                        }
                        .catch { error ->
                            val msg = unwrapFirestoreError(error, "dmMessages/${room.dmId}")
                            emit(UiState.Error(msg))
                        }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val typingUsers: StateFlow<List<TypingStatus>> = _activeRoom
        .flatMapLatest { room ->
            when (room) {
                is ActiveRoom.ChannelRoom -> chatRepo.observeChannelTyping(room.channelId)
                    .catch { error ->
                        unwrapFirestoreError(error, "typing/${room.channelId}")
                        emit(emptyList())
                    }

                is ActiveRoom.DirectMessageRoom -> flowOf(emptyList())
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val channelUnreadCounts: StateFlow<Map<String, Int>> = combine(
        channelMessagesMap,
        readStates,
        _activeRoom
    ) { msgMap, reads, currentRoom ->
        msgMap.mapValues { (channelId, msgs) ->
            if (currentRoom is ActiveRoom.ChannelRoom && currentRoom.channelId == channelId) {
                0
            } else {
                val lastRead = reads[channelId]?.lastReadAt?.toDate()?.time ?: 0L
                msgs.count { m ->
                    m.senderUid != currentUserId &&
                        (m.createdAt?.toDate()?.time ?: Long.MAX_VALUE) > lastRead &&
                        currentUserId !in m.seenBy
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val dmUnreadCounts: StateFlow<Map<String, Int>> = combine(
        dmThreads,
        readStates,
        _activeRoom
    ) { threads, reads, currentRoom ->
        threads.associate { thread ->
            val dmId = thread.id
            val isOpen = currentRoom is ActiveRoom.DirectMessageRoom && currentRoom.dmId == dmId
            val count = if (isOpen) {
                0
            } else {
                val lastRead = reads[dmId]?.lastReadAt?.toDate()?.time ?: 0L
                val updated = thread.updatedAt?.toDate()?.time ?: 0L
                if (thread.lastSenderUid != currentUserId && updated > lastRead) 1 else 0
            }
            dmId to count
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val auditLogsState: StateFlow<UiState<List<AuditLog>>> = currentUserProfile
        .flatMapLatest { profile ->
            if (profile == null || !profile.parsedRole.isStaff) {
                flowOf(UiState.Success(emptyList()))
            } else {
                val user = Firebase.auth.currentUser
                val isOwner = user?.isEmailVerified == true && user.email == OWNER_ADMIN_EMAIL
                adminRepo.observeAuditLogs(currentUserId, isOwner)
                    .asUiState("Failed to load audit logs")
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    init {
        syncSignedInUser()
        observeInactiveChannelNotifications()
        observeActiveRoomSeenSync()
    }

    fun syncSignedInUser() {
        val user = Firebase.auth.currentUser ?: return
        viewModelScope.launch {
            _isSyncingUser.value = true
            _syncError.value = null
            val res = chatRepo.ensureSignedInUserSynced(user)
            if (res.isFailure) {
                _syncError.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to sync profile"
            } else {
                chatRepo.markRoomRead(user.uid, _activeRoom.value.roomId)
            }
            _isSyncingUser.value = false
        }
    }

    private fun observeInactiveChannelNotifications() {
        viewModelScope.launch {
            combine(channelMessagesMap, _activeRoom, notificationPrefs) { msgMap, active, prefs ->
                Triple(msgMap, active, prefs)
            }.collect { (msgMap, active, prefs) ->
                val allMsgs = msgMap.values.flatten()
                if (!initialMessagesPrimed) {
                    knownMessageIds.addAll(allMsgs.map { it.id })
                    initialMessagesPrimed = true
                    return@collect
                }
                val newOnes = allMsgs.filter { it.id.isNotBlank() && it.id !in knownMessageIds }
                knownMessageIds.addAll(newOnes.map { it.id })
                if (prefs.notifyInactiveChannels) {
                    for (msg in newOnes) {
                        if (msg.senderUid != currentUserId &&
                            (active !is ActiveRoom.ChannelRoom || active.channelId != msg.roomId)
                        ) {
                            NotificationHelper.postLocalAlert(
                                context = appContext,
                                title = "#${msg.roomId} • ${msg.senderName}",
                                body = msg.content.ifBlank { "📷 Sent a photo" },
                                notificationId = msg.id.hashCode()
                            )
                        }
                    }
                }
            }
        }
    }

    private fun observeActiveRoomSeenSync() {
        viewModelScope.launch {
            combine(activeMessagesState, _activeRoom) { state, room -> state to room }
                .collect { (state, room) ->
                    val msgs = (state as? UiState.Success)?.data ?: return@collect
                    if (msgs.any { it.senderUid != currentUserId && currentUserId !in it.seenBy }) {
                        chatRepo.markMessagesSeen(room.roomType, room.roomId, msgs)
                    }
                }
        }
    }

    fun selectChannel(channelId: String) {
        clearTypingImmediate()
        _activeRoom.value = ActiveRoom.ChannelRoom(channelId)
        viewModelScope.launch {
            chatRepo.markRoomRead(currentUserId, channelId)
        }
    }

    fun openDirectMessage(peerUid: String) {
        if (peerUid == currentUserId) return
        clearTypingImmediate()
        val dmId = buildDmRoomId(currentUserId, peerUid)
        _activeRoom.value = ActiveRoom.DirectMessageRoom(dmId, peerUid)
        viewModelScope.launch {
            chatRepo.markRoomRead(currentUserId, dmId)
        }
    }

    fun updateComposerText(newText: String) {
        _composerText.value = newText
        val room = _activeRoom.value
        val me = currentUserProfile.value ?: return
        if (room is ActiveRoom.ChannelRoom) {
            typingStopJob?.cancel()
            if (newText.isNotBlank() && !newText.startsWith("/")) {
                viewModelScope.launch {
                    chatRepo.setTypingStatus(room.channelId, currentUserId, me.name, true)
                }
                typingStopJob = viewModelScope.launch {
                    delay(2800L)
                    chatRepo.setTypingStatus(room.channelId, currentUserId, me.name, false)
                }
            } else {
                viewModelScope.launch {
                    chatRepo.setTypingStatus(room.channelId, currentUserId, me.name, false)
                }
            }
        }
    }

    private fun clearTypingImmediate() {
        typingStopJob?.cancel()
        val room = _activeRoom.value
        val me = currentUserProfile.value ?: return
        if (room is ActiveRoom.ChannelRoom) {
            viewModelScope.launch {
                chatRepo.setTypingStatus(room.channelId, currentUserId, me.name, false)
            }
        }
    }

    fun wrapComposerSelection(prefix: String, suffix: String = prefix) {
        val current = _composerText.value
        _composerText.value = if (current.isBlank()) {
            "$prefix$suffix"
        } else {
            "$current $prefix$suffix"
        }
    }

    fun insertEmojiToComposer(emoji: String) {
        _composerText.value = _composerText.value + emoji
    }

    fun stagePhotoFromUri(uri: Uri) {
        viewModelScope.launch {
            val dataUri = withContext(Dispatchers.IO) {
                ImageUtils.encodeUriToDataUri(appContext, uri)
            }
            if (dataUri != null) {
                _stagedPhotoDataUri.value = dataUri
            } else {
                _events.tryEmit(ChatUiEvent.ShowMessage("Unable to process photo or image is too large."))
            }
        }
    }

    fun clearStagedPhoto() {
        _stagedPhotoDataUri.value = null
    }

    fun sendMessageOrCommand() {
        val raw = _composerText.value.trim()
        val photo = _stagedPhotoDataUri.value
        if (raw.isEmpty() && photo == null) return

        val me = currentUserProfile.value ?: return
        if (me.banned) {
            _events.tryEmit(ChatUiEvent.ShowMessage("Your account is suspended from sending messages."))
            return
        }

        // Handle slash commands when no image is attached
        if (photo == null && raw.startsWith("/")) {
            val parts = raw.split(Regex("\\s+"), limit = 2)
            val cmd = parts[0].lowercase()
            val arg = parts.getOrNull(1)?.trim().orEmpty()
            when (cmd) {
                "/arcade", "/games" -> {
                    _composerText.value = ""
                    clearTypingImmediate()
                    _events.tryEmit(ChatUiEvent.OpenArcade)
                    return
                }

                "/clear" -> {
                    val roomId = _activeRoom.value.roomId
                    _localClearedCutoff.value = _localClearedCutoff.value + (roomId to System.currentTimeMillis())
                    _composerText.value = ""
                    clearTypingImmediate()
                    _events.tryEmit(ChatUiEvent.ShowMessage("Cleared messages from your local view."))
                    return
                }

                "/help" -> {
                    _composerText.value = ""
                    clearTypingImmediate()
                    _events.tryEmit(
                        ChatUiEvent.ShowMessage("Commands: /arcade, /roll, /flip, /gif [query], /clear")
                    )
                    return
                }

                "/roll" -> {
                    val roll = Random.nextInt(1, 101)
                    sendRawText("🎲 **${me.name} rolled a $roll** (1–100)")
                    return
                }

                "/flip" -> {
                    val side = if (Random.nextBoolean()) "Heads" else "Tails"
                    sendRawText("🪙 **${me.name} flipped $side!**")
                    return
                }

                "/gif" -> {
                    val label = arg.ifBlank { "celebration" }
                    sendRawText("🎞️ _[GIF: $label]_")
                    return
                }
            }
        }

        sendRawText(raw, photo)
    }

    fun shareArcadeScoreToChat(gameTitle: String, gameEmoji: String, score: Int, isNewBest: Boolean) {
        val suffix = if (isNewBest) " 🏆 NEW HIGH SCORE!" else ""
        val text = "$gameEmoji **$gameTitle** — Scored **$score** pts in Campus Arcade!$suffix"
        sendRawText(text, null)
    }

    private fun sendRawText(text: String, photo: String? = null) {
        val me = currentUserProfile.value ?: return
        val room = _activeRoom.value
        _composerText.value = ""
        _stagedPhotoDataUri.value = null
        clearTypingImmediate()

        viewModelScope.launch {
            val res = when (room) {
                is ActiveRoom.ChannelRoom ->
                    chatRepo.sendChannelMessage(room.channelId, me, text, photo)

                is ActiveRoom.DirectMessageRoom ->
                    chatRepo.sendDmMessage(room.peerUid, me, text, photo).map { }
            }
            if (res.isFailure) {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(
                        res.exceptionOrNull()?.localizedMessage ?: "Failed to send message"
                    )
                )
            }
        }
    }

    fun toggleReaction(message: ChatMessage, emoji: String) {
        val room = _activeRoom.value
        viewModelScope.launch {
            val res = chatRepo.toggleReaction(room.roomType, room.roomId, message, emoji)
            if (res.isFailure) {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Could not update reaction")
                )
            }
        }
    }

    fun deleteOwnMessage(message: ChatMessage) {
        val room = _activeRoom.value
        viewModelScope.launch {
            val res = chatRepo.deleteOwnMessage(room.roomType, room.roomId, message.id)
            if (res.isFailure) {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Could not delete message")
                )
            }
        }
    }

    fun updateMyProfile(name: String, status: UserStatus, picture: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val res = chatRepo.updateUserProfile(currentUserId, name, status, picture)
            if (res.isSuccess) {
                _events.tryEmit(ChatUiEvent.ShowMessage("Profile updated"))
                onDone(true)
            } else {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Profile update failed")
                )
                onDone(false)
            }
        }
    }

    fun setThemeMode(mode: CampusThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun cycleThemeMode() {
        setThemeMode(themeMode.value.next())
    }

    fun setNotificationPrefs(newPrefs: NotificationPreferences) {
        viewModelScope.launch { prefsRepo.setNotificationPrefs(newPrefs) }
    }

    fun dismissBroadcast(broadcast: BroadcastAnnouncement) {
        val sig = "${broadcast.title}|${broadcast.message}|${broadcast.updatedAt?.seconds ?: 0L}"
        viewModelScope.launch { prefsRepo.setDismissedBroadcastSignature(sig) }
    }

    fun recordArcadeScore(gameKey: String, score: Int) {
        viewModelScope.launch { prefsRepo.updateHighScoreIfBetter(gameKey, score) }
    }

    // --- STAFF ADMIN ACTIONS ---
    private fun currentStaffUids(): List<String> {
        val classmates = (classmatesState.value as? UiState.Success)?.data ?: emptyList()
        return classmates.filter { it.parsedRole.isStaff }.map { it.uid }
    }

    fun adminUpdateRole(target: UserProfile, newRole: UserRole) {
        val me = currentUserProfile.value ?: return
        viewModelScope.launch {
            val res = adminRepo.updateMemberRole(
                actorUid = me.uid,
                actorName = me.name,
                targetUid = target.uid,
                targetName = target.name,
                newRole = newRole,
                staffUids = currentStaffUids()
            )
            emitResultToast(res, "Updated ${target.name} to ${newRole.label}")
        }
    }

    fun adminToggleMute(target: UserProfile) {
        val me = currentUserProfile.value ?: return
        viewModelScope.launch {
            val next = !target.muted
            val res = adminRepo.toggleMemberMute(me.uid, me.name, target.uid, target.name, next, currentStaffUids())
            emitResultToast(res, if (next) "Muted ${target.name}" else "Unmuted ${target.name}")
        }
    }

    fun adminToggleBan(target: UserProfile) {
        val me = currentUserProfile.value ?: return
        viewModelScope.launch {
            val next = !target.banned
            val res = adminRepo.toggleMemberBan(me.uid, me.name, target.uid, target.name, next, currentStaffUids())
            emitResultToast(res, if (next) "Banned ${target.name}" else "Unbanned ${target.name}")
        }
    }

    fun adminCreateChannel(slug: String, topic: String, icon: String) {
        val me = currentUserProfile.value ?: return
        viewModelScope.launch {
            val res = adminRepo.createChannel(me.uid, me.name, slug, topic, icon, currentStaffUids())
            emitResultToast(res, "Created channel #$slug")
        }
    }

    fun adminUpdateChannel(channel: Channel, newTopic: String, locked: Boolean) {
        val me = currentUserProfile.value ?: return
        viewModelScope.launch {
            val res = adminRepo.updateChannel(me.uid, me.name, channel, newTopic, locked, currentStaffUids())
            emitResultToast(res, "Updated #${channel.slug}")
        }
    }

    fun adminDeleteChannel(channelId: String) {
        val me = currentUserProfile.value ?: return
        viewModelScope.launch {
            val res = adminRepo.deleteChannel(me.uid, me.name, channelId, currentStaffUids())
            if (res.isSuccess && (_activeRoom.value as? ActiveRoom.ChannelRoom)?.channelId == channelId) {
                selectChannel("general")
            }
            emitResultToast(res, "Deleted #$channelId")
        }
    }

    fun adminPurgeChannel(channelId: String) {
        val me = currentUserProfile.value ?: return
        viewModelScope.launch {
            val res = adminRepo.purgeChannelMessages(me.uid, me.name, channelId, currentStaffUids())
            if (res.isSuccess) {
                _events.tryEmit(ChatUiEvent.ShowMessage("Purged ${res.getOrDefault(0)} messages in #$channelId"))
            } else {
                _events.tryEmit(ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Purge failed"))
            }
        }
    }

    fun adminToggleGlobalLockdown(lockAll: Boolean) {
        val me = currentUserProfile.value ?: return
        val channels = (channelsState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            val res = adminRepo.toggleAllChannelsLockdown(me.uid, me.name, channels, lockAll, currentStaffUids())
            emitResultToast(res, if (lockAll) "All channels locked" else "All channels unlocked")
        }
    }

    fun adminTogglePin(channelId: String, message: ChatMessage) {
        val me = currentUserProfile.value ?: return
        viewModelScope.launch {
            val next = !message.pinned
            val res = adminRepo.togglePinMessage(me.uid, me.name, channelId, message.id, next, currentStaffUids())
            emitResultToast(res, if (next) "Message pinned" else "Message unpinned")
        }
    }

    fun adminDeleteMessage(channelId: String, messageId: String) {
        val me = currentUserProfile.value ?: return
        viewModelScope.launch {
            val res = adminRepo.deleteModeratedMessage(me.uid, me.name, channelId, messageId, currentStaffUids())
            emitResultToast(res, "Message deleted")
        }
    }

    fun adminPublishBroadcast(title: String, message: String, priority: BroadcastPriority) {
        val me = currentUserProfile.value ?: return
        viewModelScope.launch {
            val res = adminRepo.publishBroadcast(me.uid, me.name, title, message, priority, currentStaffUids())
            emitResultToast(res, "Campus announcement published")
        }
    }

    fun adminClearBroadcast() {
        val me = currentUserProfile.value ?: return
        viewModelScope.launch {
            val res = adminRepo.clearBroadcast(me.uid, me.name, currentStaffUids())
            emitResultToast(res, "Announcement cleared")
        }
    }

    suspend fun prepareForSignOut() {
        clearTypingImmediate()
    }

    private fun emitResultToast(res: Result<Unit>, successMsg: String) {
        if (res.isSuccess) {
            _events.tryEmit(ChatUiEvent.ShowMessage(successMsg))
        } else {
            _events.tryEmit(
                ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Action failed")
            )
        }
    }

    private fun <T> Flow<T>.asUiState(fallbackMsg: String): Flow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val msg = unwrapFirestoreError(error, fallbackMsg)
                emit(UiState.Error(msg))
            }

    private fun unwrapFirestoreError(error: Throwable, contextLabel: String): String {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error in $contextLabel", rootError)
        return rootError.message ?: "Operation failed"
    }
}

sealed interface ChatUiEvent {
    data class ShowMessage(val text: String) : ChatUiEvent
    data object OpenArcade : ChatUiEvent
}
