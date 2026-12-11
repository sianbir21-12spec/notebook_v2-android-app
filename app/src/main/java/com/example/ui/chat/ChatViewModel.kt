package com.example.ui.chat

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.ActiveRoom
import com.example.data.model.ArcadeScoreEntry
import com.example.data.model.AuditLog
import com.example.data.model.BroadcastAnnouncement
import com.example.data.model.BroadcastPriority
import com.example.data.model.Channel
import com.example.data.model.ChatMessage
import com.example.data.model.DeviceSession
import com.example.data.model.DmThread
import com.example.data.model.GlobalSearchResult
import com.example.data.model.INACTIVE_IDLE_THRESHOLD_MS
import com.example.data.model.LastSeenRecord
import com.example.data.model.NotificationCategory
import com.example.data.model.NotificationItem
import com.example.data.model.OWNER_ADMIN_EMAIL
import com.example.data.model.PresenceRecord
import com.example.data.model.PresenceState
import com.example.data.model.ReadState
import com.example.data.model.ResolvedPresence
import com.example.data.model.TypingStatus
import com.example.data.model.UiState
import com.example.data.model.UserAvailability
import com.example.data.model.UserPrivacyPreferences
import com.example.data.model.UserPrivateInfo
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.model.buildDmRoomId
import com.example.data.model.resolveEffectivePresence
import com.example.data.preferences.AppLockState
import com.example.data.preferences.ArcadeHighScores
import com.example.data.preferences.NotificationPreferences
import com.example.data.preferences.PreferencesRepository
import com.example.data.repository.AdminRepository
import com.example.data.repository.ChatRepository
import com.example.data.repository.PresenceLifecycleTracker
import com.example.data.repository.PresenceRepository
import com.example.data.repository.SessionRepository
import com.example.ui.theme.CampusBrightnessMode
import com.example.ui.theme.CampusThemeMode
import com.example.util.ImageUtils
import com.example.util.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val chatRepo: ChatRepository,
    private val adminRepo: AdminRepository,
    private val prefsRepo: PreferencesRepository,
    private val appContext: Context,
    val currentUserId: String,
    private val presenceRepo: PresenceRepository = PresenceRepository(
        FirebaseFirestore.getInstance(appContext.getString(com.example.R.string.firestore_database_id)),
        appContext
    ),
    private val sessionRepo: SessionRepository = SessionRepository(
        FirebaseFirestore.getInstance(appContext.getString(com.example.R.string.firestore_database_id))
    ),
    val presenceTracker: PresenceLifecycleTracker = PresenceLifecycleTracker()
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

    private val _replyTarget = MutableStateFlow<ChatMessage?>(null)
    val replyTarget: StateFlow<ChatMessage?> = _replyTarget.asStateFlow()

    private val _editingMessage = MutableStateFlow<ChatMessage?>(null)
    val editingMessage: StateFlow<ChatMessage?> = _editingMessage.asStateFlow()

    private val _studyGroupFilter = MutableStateFlow<String?>(null)
    val studyGroupFilter: StateFlow<String?> = _studyGroupFilter.asStateFlow()

    private val _localClearedCutoff = MutableStateFlow<Map<String, Long>>(emptyMap())

    private val _events = MutableSharedFlow<ChatUiEvent>(extraBufferCapacity = 24)
    val events: SharedFlow<ChatUiEvent> = _events.asSharedFlow()

    private val _isSyncingUser = MutableStateFlow(true)
    val isSyncingUser: StateFlow<Boolean> = _isSyncingUser.asStateFlow()

    private val _syncError = MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError.asStateFlow()

    private val _currentSessionId = MutableStateFlow("")
    val currentSessionId: StateFlow<String> = _currentSessionId.asStateFlow()

    private val _sessionRevoked = MutableStateFlow(false)
    val sessionRevoked: StateFlow<Boolean> = _sessionRevoked.asStateFlow()

    private val _activeDmMessagesCache = MutableStateFlow<List<ChatMessage>>(emptyList())

    private val knownMessageIds = mutableSetOf<String>()
    private var initialMessagesPrimed = false
    private val knownDmSignatures = mutableMapOf<String, Long>()
    private var initialDmsPrimed = false
    private var lastBroadcastSigSeen: String = ""
    private var initialBroadcastPrimed = false
    private var typingStopJob: Job? = null
    private var lastPublishedDeviceState: PresenceState? = null

    val themeMode: StateFlow<CampusThemeMode> = prefsRepo.themeModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CampusThemeMode.MIDNIGHT)

    val brightnessMode: StateFlow<CampusBrightnessMode> = prefsRepo.brightnessModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CampusBrightnessMode.DARK)

    val notificationPrefs: StateFlow<NotificationPreferences> = prefsRepo.notificationPrefsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), NotificationPreferences())

    val appLockState: StateFlow<AppLockState> = prefsRepo.appLockStateFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AppLockState())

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

    val privateInfo: StateFlow<UserPrivateInfo?> = chatRepo.observePrivateInfo(currentUserId)
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val privacyPreferences: StateFlow<UserPrivacyPreferences> = presenceRepo.observePrivacyPreferences(currentUserId)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            UserPrivacyPreferences(uid = currentUserId)
        )

    val presenceMap: StateFlow<Map<String, PresenceRecord>> = presenceRepo.observeCampusPresence()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val lastSeenMap: StateFlow<Map<String, LastSeenRecord>> = presenceRepo.observeCampusLastSeen()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val userSessions: StateFlow<List<DeviceSession>> = sessionRepo.observeUserSessions(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val notifications: StateFlow<List<NotificationItem>> = chatRepo.observeNotifications(currentUserId)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val unreadNotificationCount: StateFlow<Int> = notifications
        .map { items -> items.count { !it.read } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), 0)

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
                            _activeDmMessagesCache.value = msgs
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

                is ActiveRoom.DirectMessageRoom -> chatRepo.observeDmTyping(room.dmId)
                    .catch { emit(emptyList()) }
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

    val arcadeLeaderboards: StateFlow<Map<String, List<ArcadeScoreEntry>>> = combine(
        chatRepo.observeArcadeLeaderboard("snake").catch { emit(emptyList()) },
        chatRepo.observeArcadeLeaderboard("space").catch { emit(emptyList()) },
        chatRepo.observeArcadeLeaderboard("flappy").catch { emit(emptyList()) },
        chatRepo.observeArcadeLeaderboard("brick").catch { emit(emptyList()) }
    ) { snake, space, flappy, brick ->
        mapOf("snake" to snake, "space" to space, "flappy" to flappy, "brick" to brick)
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
        observeDirectMessageNotifications()
        observeBroadcastNotifications()
        observeActiveRoomSeenSync()
        startPresenceLoop()
    }

    fun syncSignedInUser() {
        val user = Firebase.auth.currentUser ?: return
        viewModelScope.launch {
            _isSyncingUser.value = true
            _syncError.value = null
            var sid = prefsRepo.getOrCreateDeviceSessionId()
            var regRes = sessionRepo.registerOrHeartbeatSession(user.uid, sid, prefsRepo.getFcmToken())
            if (regRes.getOrNull() == true) {
                // Previously revoked local session ID on re-sign-in: rotate to fresh session
                sid = prefsRepo.rotateDeviceSessionId()
                regRes = sessionRepo.registerOrHeartbeatSession(user.uid, sid, prefsRepo.getFcmToken())
            }
            _currentSessionId.value = sid
            observeSessionRevocation(user.uid, sid)

            val res = chatRepo.ensureSignedInUserSynced(user, sid)
            if (res.isFailure) {
                _syncError.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to sync profile"
            } else {
                chatRepo.markRoomRead(user.uid, _activeRoom.value.roomId)
                presenceRepo.startRtdbConnectionTracking(user.uid, sid, presenceTracker.computeDeviceState())
                publishPresenceSnapshot()
            }
            _isSyncingUser.value = false
        }
    }

    private fun observeSessionRevocation(uid: String, sid: String) {
        viewModelScope.launch {
            sessionRepo.observeIsCurrentSessionRevoked(uid, sid).collect { revoked ->
                if (revoked) {
                    _sessionRevoked.value = true
                    _events.tryEmit(
                        ChatUiEvent.ShowMessage("This device session was revoked. Signing out…")
                    )
                }
            }
        }
    }

    private fun startPresenceLoop() {
        viewModelScope.launch {
            combine(
                presenceTracker.isForeground,
                currentUserProfile.map { it?.parsedAvailability ?: UserAvailability.AVAILABLE },
                privacyPreferences
            ) { fg, avail, priv -> Triple(fg, avail, priv) }
                .collect {
                    publishPresenceSnapshot()
                }
        }

        // Periodic check for idle inactivity (90s) and connection lease renewal (45s)
        viewModelScope.launch {
            while (isActive) {
                delay(15_000L)
                val sid = _currentSessionId.value
                if (sid.isNotBlank() && !_sessionRevoked.value) {
                    val computed = presenceTracker.computeDeviceState()
                    if (computed != lastPublishedDeviceState ||
                        (System.currentTimeMillis() - presenceTracker.lastInteractionMs.value) < INACTIVE_IDLE_THRESHOLD_MS + 16_000L
                    ) {
                        publishPresenceSnapshot()
                    }
                }
            }
        }
    }

    fun recordUserInteraction() {
        presenceTracker.recordUserInteraction()
        if (lastPublishedDeviceState == PresenceState.INACTIVE) {
            viewModelScope.launch { publishPresenceSnapshot() }
        }
    }

    private suspend fun publishPresenceSnapshot() {
        val sid = _currentSessionId.value
        if (sid.isBlank() || _sessionRevoked.value) return
        val deviceState = presenceTracker.computeDeviceState()
        lastPublishedDeviceState = deviceState
        val availability = currentUserProfile.value?.parsedAvailability ?: UserAvailability.AVAILABLE
        val privacy = privacyPreferences.value
        presenceRepo.publishDevicePresence(
            uid = currentUserId,
            sessionId = sid,
            deviceState = deviceState,
            availability = availability,
            privacy = privacy
        )
    }

    fun resolvePresenceFor(profile: UserProfile): ResolvedPresence {
        val pRecord = presenceMap.value[profile.uid]
        val lRecord = lastSeenMap.value[profile.uid]
        return resolveEffectivePresence(
            presence = pRecord,
            lastSeen = lRecord,
            legacyProfile = profile
        )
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
                for (msg in newOnes) {
                    if (msg.senderUid != currentUserId &&
                        (active !is ActiveRoom.ChannelRoom || active.channelId != msg.roomId)
                    ) {
                        val title = "#${msg.roomId} • ${msg.senderName}"
                        val body = msg.content.ifBlank { "📷 Sent a photo" }
                        chatRepo.recordNotificationIfNew(
                            uid = currentUserId,
                            notificationId = "ch_${msg.id}",
                            category = NotificationCategory.MESSAGE,
                            title = title,
                            body = body,
                            deepLinkType = "channel",
                            deepLinkRoomId = msg.roomId
                        )
                        if (prefs.notifyInactiveChannels) {
                            NotificationHelper.postLocalAlert(
                                context = appContext,
                                title = title,
                                body = body,
                                notificationId = msg.id.hashCode(),
                                category = NotificationCategory.MESSAGE,
                                deepLinkType = "channel",
                                deepLinkRoomId = msg.roomId
                            )
                        }
                    }
                }
            }
        }
    }

    private fun observeDirectMessageNotifications() {
        viewModelScope.launch {
            combine(dmThreads, classmatesState, _activeRoom, notificationPrefs) { threads, matesState, active, prefs ->
                val mates = (matesState as? UiState.Success)?.data.orEmpty().associateBy { it.uid }
                Triple(threads, mates, active to prefs)
            }.collect { (threads, mates, activeAndPrefs) ->
                val (active, prefs) = activeAndPrefs
                if (!initialDmsPrimed) {
                    threads.forEach { t ->
                        knownDmSignatures[t.id] = t.updatedAt?.toDate()?.time ?: 0L
                    }
                    initialDmsPrimed = true
                    return@collect
                }
                for (thread in threads) {
                    val updatedMs = thread.updatedAt?.toDate()?.time ?: 0L
                    val prevMs = knownDmSignatures[thread.id] ?: 0L
                    if (updatedMs > prevMs) {
                        knownDmSignatures[thread.id] = updatedMs
                        val isOpen = active is ActiveRoom.DirectMessageRoom && active.dmId == thread.id
                        if (thread.lastSenderUid.isNotBlank() &&
                            thread.lastSenderUid != currentUserId &&
                            !isOpen
                        ) {
                            val senderName = mates[thread.lastSenderUid]?.name ?: "Classmate"
                            val title = "DM • $senderName"
                            val body = thread.lastMessagePreview.ifBlank { "New direct message" }
                            chatRepo.recordNotificationIfNew(
                                uid = currentUserId,
                                notificationId = "dm_${thread.id}_$updatedMs",
                                category = NotificationCategory.DM,
                                title = title,
                                body = body,
                                deepLinkType = "dm",
                                deepLinkRoomId = thread.lastSenderUid
                            )
                            if (prefs.notifyDirectMessages) {
                                NotificationHelper.postLocalAlert(
                                    context = appContext,
                                    title = title,
                                    body = body,
                                    notificationId = thread.id.hashCode(),
                                    category = NotificationCategory.DM,
                                    deepLinkType = "dm",
                                    deepLinkRoomId = thread.lastSenderUid
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun observeBroadcastNotifications() {
        viewModelScope.launch {
            combine(activeBroadcast, notificationPrefs) { b, prefs -> b to prefs }
                .collect { (b, prefs) ->
                    val sig = b?.let { "${it.title}|${it.message}|${it.updatedAt?.seconds ?: 0L}" }.orEmpty()
                    if (!initialBroadcastPrimed) {
                        lastBroadcastSigSeen = sig
                        initialBroadcastPrimed = true
                        return@collect
                    }
                    if (b != null && b.active && sig.isNotBlank() && sig != lastBroadcastSigSeen) {
                        lastBroadcastSigSeen = sig
                        if (b.updatedByUid != currentUserId) {
                            val title = b.title.ifBlank { "Campus Broadcast" }
                            chatRepo.recordNotificationIfNew(
                                uid = currentUserId,
                                notificationId = "bc_${sig.hashCode()}",
                                category = NotificationCategory.BROADCAST,
                                title = title,
                                body = b.message,
                                deepLinkType = "broadcast",
                                deepLinkRoomId = "general"
                            )
                            if (prefs.notifyBroadcasts) {
                                NotificationHelper.postLocalAlert(
                                    context = appContext,
                                    title = title,
                                    body = b.message,
                                    notificationId = sig.hashCode(),
                                    category = NotificationCategory.BROADCAST,
                                    deepLinkType = "broadcast",
                                    deepLinkRoomId = "general"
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
        _replyTarget.value = null
        _editingMessage.value = null
        _activeRoom.value = ActiveRoom.ChannelRoom(channelId)
        viewModelScope.launch {
            chatRepo.markRoomRead(currentUserId, channelId)
        }
    }

    fun openDirectMessage(peerUid: String) {
        if (peerUid == currentUserId) return
        clearTypingImmediate()
        _replyTarget.value = null
        _editingMessage.value = null
        val dmId = buildDmRoomId(currentUserId, peerUid)
        _activeRoom.value = ActiveRoom.DirectMessageRoom(dmId, peerUid)
        viewModelScope.launch {
            chatRepo.markRoomRead(currentUserId, dmId)
        }
    }

    fun handleDeepLink(type: String?, roomId: String?) {
        if (type.isNullOrBlank()) return
        when (type) {
            "channel", "broadcast" -> {
                val slug = roomId?.takeIf { it.isNotBlank() } ?: "general"
                selectChannel(slug)
            }
            "dm" -> {
                val targetUid = roomId?.takeIf { it.isNotBlank() && it != currentUserId }
                if (targetUid != null) openDirectMessage(targetUid)
            }
            "arcade" -> _events.tryEmit(ChatUiEvent.OpenArcade)
            "security" -> _events.tryEmit(ChatUiEvent.OpenProfile)
        }
    }

    fun setStudyGroupFilter(group: String?) {
        _studyGroupFilter.value = group?.takeIf { it.isNotBlank() }
    }

    fun startReply(message: ChatMessage) {
        _editingMessage.value = null
        _replyTarget.value = message
    }

    fun startEdit(message: ChatMessage) {
        if (message.senderUid != currentUserId) return
        _replyTarget.value = null
        _editingMessage.value = message
        _composerText.value = message.content
    }

    fun cancelReplyOrEdit() {
        val wasEditing = _editingMessage.value != null
        _replyTarget.value = null
        _editingMessage.value = null
        if (wasEditing) {
            _composerText.value = ""
        }
    }

    fun updateComposerText(newText: String) {
        recordUserInteraction()
        _composerText.value = newText
        val room = _activeRoom.value
        val me = currentUserProfile.value ?: return
        typingStopJob?.cancel()
        val isTyping = newText.isNotBlank() && !newText.startsWith("/") && _editingMessage.value == null
        when (room) {
            is ActiveRoom.ChannelRoom -> {
                viewModelScope.launch {
                    chatRepo.setTypingStatus(room.channelId, currentUserId, me.name, isTyping)
                }
                if (isTyping) {
                    typingStopJob = viewModelScope.launch {
                        delay(2800L)
                        chatRepo.setTypingStatus(room.channelId, currentUserId, me.name, false)
                    }
                }
            }

            is ActiveRoom.DirectMessageRoom -> {
                val participants = listOf(currentUserId, room.peerUid).sorted()
                viewModelScope.launch {
                    chatRepo.setDmTypingStatus(room.dmId, participants, currentUserId, me.name, isTyping)
                }
                if (isTyping) {
                    typingStopJob = viewModelScope.launch {
                        delay(2800L)
                        chatRepo.setDmTypingStatus(room.dmId, participants, currentUserId, me.name, false)
                    }
                }
            }
        }
    }

    private fun clearTypingImmediate() {
        typingStopJob?.cancel()
        val room = _activeRoom.value
        val me = currentUserProfile.value ?: return
        when (room) {
            is ActiveRoom.ChannelRoom -> viewModelScope.launch {
                chatRepo.setTypingStatus(room.channelId, currentUserId, me.name, false)
            }
            is ActiveRoom.DirectMessageRoom -> {
                val participants = listOf(currentUserId, room.peerUid).sorted()
                viewModelScope.launch {
                    chatRepo.setDmTypingStatus(room.dmId, participants, currentUserId, me.name, false)
                }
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
        recordUserInteraction()
        val raw = _composerText.value.trim()
        val photo = _stagedPhotoDataUri.value
        val editing = _editingMessage.value

        if (editing != null) {
            if (raw.isEmpty()) {
                _events.tryEmit(ChatUiEvent.ShowMessage("Edited message cannot be empty."))
                return
            }
            val room = _activeRoom.value
            val sid = _currentSessionId.value.ifBlank { null }
            _composerText.value = ""
            _editingMessage.value = null
            viewModelScope.launch {
                val res = chatRepo.editMessage(room.roomType, room.roomId, editing.id, raw, sid)
                if (res.isFailure) {
                    _events.tryEmit(
                        ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Failed to edit message")
                    )
                }
            }
            return
        }

        if (raw.isEmpty() && photo == null) return

        val me = currentUserProfile.value ?: return
        if (me.banned) {
            _events.tryEmit(ChatUiEvent.ShowMessage("Your account is suspended from sending messages."))
            return
        }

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
        val reply = _replyTarget.value
        val sid = _currentSessionId.value.ifBlank { null }
        _composerText.value = ""
        _stagedPhotoDataUri.value = null
        _replyTarget.value = null
        clearTypingImmediate()

        viewModelScope.launch {
            val res = when (room) {
                is ActiveRoom.ChannelRoom ->
                    chatRepo.sendChannelMessage(room.channelId, me, text, photo, reply, sid)

                is ActiveRoom.DirectMessageRoom ->
                    chatRepo.sendDmMessage(room.peerUid, me, text, photo, reply, sid).map { }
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

    /**
     * Bounded search across loaded channel message windows (<=150 msgs/channel),
     * active loaded DM window, channels list, and classmates directory.
     */
    fun searchLoadedScope(rawQuery: String): List<GlobalSearchResult> {
        val q = rawQuery.trim()
        if (q.length < 2) return emptyList()
        val results = mutableListOf<GlobalSearchResult>()

        val channels = (channelsState.value as? UiState.Success)?.data.orEmpty()
        channels.filter {
            it.name.contains(q, ignoreCase = true) || it.topic.contains(q, ignoreCase = true)
        }.forEach { ch ->
            results.add(
                GlobalSearchResult(
                    id = "ch_${ch.slug}",
                    title = "${ch.icon} #${ch.name}",
                    subtitle = ch.topic.ifBlank { "Channel" },
                    roomId = ch.slug,
                    roomType = "channel"
                )
            )
        }

        val mates = (classmatesState.value as? UiState.Success)?.data.orEmpty()
        mates.filter {
            it.uid != currentUserId && (
                it.name.contains(q, ignoreCase = true) ||
                    it.major.contains(q, ignoreCase = true) ||
                    it.studyGroup.contains(q, ignoreCase = true)
                )
        }.forEach { m ->
            val subtitle = listOfNotNull(
                m.major.takeIf { it.isNotBlank() },
                m.studyGroup.takeIf { it.isNotBlank() }
            ).joinToString(" • ").ifBlank { "Classmate" }
            results.add(
                GlobalSearchResult(
                    id = "mate_${m.uid}",
                    title = m.name,
                    subtitle = subtitle,
                    roomId = buildDmRoomId(currentUserId, m.uid),
                    roomType = "dm",
                    peerUid = m.uid
                )
            )
        }

        channelMessagesMap.value.forEach { (channelId, msgs) ->
            msgs.filter {
                it.content.contains(q, ignoreCase = true) || it.senderName.contains(q, ignoreCase = true)
            }.takeLast(15).reversed().forEach { msg ->
                results.add(
                    GlobalSearchResult(
                        id = "cmsg_${channelId}_${msg.id}",
                        title = "#$channelId • ${msg.senderName}",
                        subtitle = msg.content.take(110),
                        roomId = channelId,
                        roomType = "channel",
                        messageId = msg.id
                    )
                )
            }
        }

        val currentDm = _activeRoom.value as? ActiveRoom.DirectMessageRoom
        if (currentDm != null) {
            _activeDmMessagesCache.value.filter {
                it.content.contains(q, ignoreCase = true) || it.senderName.contains(q, ignoreCase = true)
            }.takeLast(15).reversed().forEach { msg ->
                results.add(
                    GlobalSearchResult(
                        id = "dmsg_${currentDm.dmId}_${msg.id}",
                        title = "DM • ${msg.senderName}",
                        subtitle = msg.content.take(110),
                        roomId = currentDm.dmId,
                        roomType = "dm",
                        peerUid = currentDm.peerUid,
                        messageId = msg.id
                    )
                )
            }
        }

        return results.take(40)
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

    fun updateMyFullProfile(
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
    ) {
        viewModelScope.launch {
            val res = chatRepo.updateFullUserProfile(
                uid = currentUserId,
                name = name,
                bio = bio,
                classYear = classYear,
                major = major,
                studyGroup = studyGroup,
                availability = availability,
                availabilityNote = availabilityNote,
                picture = picture
            )
            if (res.isSuccess) {
                presenceRepo.savePrivacyPreferences(currentUserId, privacy)
                publishPresenceSnapshot()
                _events.tryEmit(ChatUiEvent.ShowMessage("Profile & privacy saved"))
                onDone(true)
            } else {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Profile update failed")
                )
                onDone(false)
            }
        }
    }

    fun onPhoneNumberLinked(phoneNumber: String) {
        viewModelScope.launch {
            chatRepo.syncLinkedPhoneToPrivateInfo(currentUserId, phoneNumber)
            chatRepo.recordNotificationIfNew(
                uid = currentUserId,
                notificationId = "phone_linked_${System.currentTimeMillis()}",
                category = NotificationCategory.SECURITY,
                title = "Phone Number Verified",
                body = "Linked $phoneNumber to your account without changing your UID or chat history.",
                deepLinkType = "security",
                deepLinkRoomId = currentUserId
            )
            _events.tryEmit(ChatUiEvent.ShowMessage("Phone number linked to your account"))
        }
    }

    fun revokeSession(sessionId: String) {
        viewModelScope.launch {
            val res = sessionRepo.revokeSession(currentUserId, sessionId)
            if (res.isSuccess) {
                _events.tryEmit(ChatUiEvent.ShowMessage("App session revoked. Firestore rules now block writes from that session."))
            } else {
                _events.tryEmit(ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Failed to revoke session"))
            }
        }
    }

    fun revokeAllOtherSessions() {
        val currentSid = _currentSessionId.value
        viewModelScope.launch {
            val res = sessionRepo.revokeAllOtherSessions(currentUserId, currentSid)
            if (res.isSuccess) {
                val count = res.getOrDefault(0)
                _events.tryEmit(ChatUiEvent.ShowMessage("Revoked $count other app session(s)."))
            } else {
                _events.tryEmit(ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Failed to revoke sessions"))
            }
        }
    }

    fun markNotificationRead(item: NotificationItem) {
        viewModelScope.launch { chatRepo.markNotificationRead(currentUserId, item.id) }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch { chatRepo.markAllNotificationsRead(currentUserId, notifications.value) }
    }

    fun clearNotifications() {
        viewModelScope.launch { chatRepo.clearNotifications(currentUserId, notifications.value) }
    }

    fun setThemeMode(mode: CampusThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun setBrightnessMode(mode: CampusBrightnessMode) {
        viewModelScope.launch { prefsRepo.setBrightnessMode(mode) }
    }

    fun cycleThemeMode() {
        setThemeMode(themeMode.value.next())
    }

    fun setNotificationPrefs(newPrefs: NotificationPreferences) {
        viewModelScope.launch {
            prefsRepo.setNotificationPrefs(newPrefs)
            val currentPriv = privacyPreferences.value
            presenceRepo.savePrivacyPreferences(
                currentUserId,
                currentPriv.copy(
                    notifyInactiveChannels = newPrefs.notifyInactiveChannels,
                    notifyDirectMessages = newPrefs.notifyDirectMessages,
                    notifyBroadcasts = newPrefs.notifyBroadcasts,
                    notifyArcade = newPrefs.notifyArcade,
                    notifySecurity = newPrefs.notifySecurity
                )
            )
        }
    }

    fun configureAppLockPin(pin: String, biometricEnabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.configureAppLockPin(pin, biometricEnabled)
            _events.tryEmit(ChatUiEvent.ShowMessage("App Lock PIN enabled"))
        }
    }

    fun disableAppLock() {
        viewModelScope.launch {
            prefsRepo.disableAppLock()
            _events.tryEmit(ChatUiEvent.ShowMessage("App Lock disabled"))
        }
    }

    fun dismissBroadcast(broadcast: BroadcastAnnouncement) {
        val sig = "${broadcast.title}|${broadcast.message}|${broadcast.updatedAt?.seconds ?: 0L}"
        viewModelScope.launch { prefsRepo.setDismissedBroadcastSignature(sig) }
    }

    fun recordArcadeScore(gameKey: String, score: Int, durationMs: Long = 10_000L) {
        viewModelScope.launch {
            prefsRepo.updateHighScoreIfBetter(gameKey, score)
            val me = currentUserProfile.value ?: return@launch
            val sid = _currentSessionId.value.ifBlank { prefsRepo.getOrCreateDeviceSessionId() }
            val res = chatRepo.submitArcadeScore(
                uid = currentUserId,
                playerName = me.name,
                playerPicture = me.picture,
                gameKey = gameKey,
                score = score,
                durationMs = durationMs,
                sessionId = sid
            )
            if (res.getOrNull() == true && notificationPrefs.value.notifyArcade) {
                chatRepo.recordNotificationIfNew(
                    uid = currentUserId,
                    notificationId = "arcade_${gameKey}_$score",
                    category = NotificationCategory.ARCADE,
                    title = "New Campus Arcade Record!",
                    body = "You posted $score pts in $gameKey.",
                    deepLinkType = "arcade",
                    deepLinkRoomId = gameKey
                )
            }
        }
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
        val sid = _currentSessionId.value
        if (sid.isNotBlank()) {
            presenceRepo.stopRtdbConnectionTracking(currentUserId, sid)
            presenceRepo.publishDevicePresence(
                uid = currentUserId,
                sessionId = sid,
                deviceState = PresenceState.OFFLINE,
                availability = currentUserProfile.value?.parsedAvailability ?: UserAvailability.AVAILABLE,
                privacy = privacyPreferences.value
            )
        }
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
    data object OpenProfile : ChatUiEvent
}
