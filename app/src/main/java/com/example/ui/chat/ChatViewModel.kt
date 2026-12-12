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
import com.example.data.model.GroupChat
import com.example.data.model.LocalBookmark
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _activeDmMessagesCache = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val _activeGroupMessagesCache = MutableStateFlow<List<ChatMessage>>(emptyList())

    private val launchTimeMs = System.currentTimeMillis()
    private val knownMessageIds = mutableSetOf<String>()
    private var initialMessagesPrimed = false
    private val knownDmSignatures = mutableMapOf<String, Long>()
    private var initialDmsPrimed = false
    private var lastBroadcastSigSeen: String = ""
    private var initialBroadcastPrimed = false
    private var typingStopJob: Job? = null
    private var lastPublishedDeviceState: PresenceState? = null
    private var lastLeasePublishedAtMs: Long = 0L
    private var rtdbTrackingActive: Boolean = false
    private var rtdbTrackingSessionId: String? = null
    private var syncJob: Job? = null
    private var hasCompletedSync: Boolean = false
    private var signOutPrepared: Boolean = false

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

    private val rawPrivacyPreferencesFlow: Flow<UserPrivacyPreferences?> =
        presenceRepo.observePrivacyPreferencesOrNull(currentUserId)

    val privacyPreferences: StateFlow<UserPrivacyPreferences> = presenceRepo.observePrivacyPreferences(currentUserId)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            UserPrivacyPreferences(uid = currentUserId)
        )

    private val campusAccessReady: Flow<Boolean> = currentUserProfile
        .map { it != null && !it.banned }
        .distinctUntilChanged()

    val dmPoliciesMap: StateFlow<Map<String, Boolean>> = campusAccessReady
        .flatMapLatest { ready ->
            if (!ready) flowOf(emptyMap()) else chatRepo.observeCampusDmPolicies()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val presenceMap: StateFlow<Map<String, PresenceRecord>> = campusAccessReady
        .flatMapLatest { ready ->
            if (!ready) flowOf(emptyMap()) else presenceRepo.observeCampusPresence()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val lastSeenMap: StateFlow<Map<String, LastSeenRecord>> = campusAccessReady
        .flatMapLatest { ready ->
            if (!ready) flowOf(emptyMap()) else presenceRepo.observeCampusLastSeen()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val userSessions: StateFlow<List<DeviceSession>> = sessionRepo.observeUserSessions(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val notifications: StateFlow<List<NotificationItem>> = chatRepo.observeNotifications(currentUserId)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val unreadNotificationCount: StateFlow<Int> = notifications
        .map { items -> items.count { !it.read } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), 0)

    val channelsState: StateFlow<UiState<List<Channel>>> = campusAccessReady
        .flatMapLatest { ready ->
            if (!ready) flowOf(UiState.Loading)
            else chatRepo.observeChannels().asUiState("Failed to load channels")
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val classmatesState: StateFlow<UiState<List<UserProfile>>> = campusAccessReady
        .flatMapLatest { ready ->
            if (!ready) flowOf(UiState.Loading)
            else chatRepo.observeClassmates().asUiState("Failed to load classmates")
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val dmThreads: StateFlow<List<DmThread>> = campusAccessReady
        .flatMapLatest { ready ->
            if (!ready) flowOf(emptyList())
            else chatRepo.observeDmThreads(currentUserId)
                .catch { error ->
                    unwrapFirestoreError(error, "dmThreads")
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val groupChats: StateFlow<List<GroupChat>> = campusAccessReady
        .flatMapLatest { ready ->
            if (!ready) flowOf(emptyList())
            else chatRepo.observeGroupChats(currentUserId)
                .catch { error ->
                    unwrapFirestoreError(error, "groupChats")
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val localBookmarks: StateFlow<List<LocalBookmark>> = prefsRepo.observeLocalBookmarks(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val readStates: StateFlow<Map<String, ReadState>> = chatRepo.observeReadStates(currentUserId)
        .catch { error ->
            unwrapFirestoreError(error, "readStates")
            emit(emptyMap())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val activeBroadcast: StateFlow<BroadcastAnnouncement?> = campusAccessReady
        .flatMapLatest { ready ->
            if (!ready) flowOf(null)
            else chatRepo.observeActiveBroadcast()
                .catch { error ->
                    unwrapFirestoreError(error, "broadcast")
                    emit(null)
                }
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

                is ActiveRoom.GroupRoom -> {
                    chatRepo.observeGroupMessages(room.groupId)
                        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { msgs ->
                            _activeGroupMessagesCache.value = msgs
                            val filtered = if (cutoffMs > 0L) {
                                msgs.filter { (it.createdAt?.toDate()?.time ?: 0L) > cutoffMs }
                            } else msgs
                            UiState.Success(filtered)
                        }
                        .catch { error ->
                            val msg = unwrapFirestoreError(error, "groupMessages/${room.groupId}")
                            emit(UiState.Error(msg))
                        }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val activeRoomReactions: StateFlow<Map<String, Map<String, List<String>>>> = combine(
        _activeRoom,
        activeMessagesState
    ) { room, state ->
        val msgIds = (state as? UiState.Success)?.data
            ?.takeLast(40)
            ?.mapNotNull { it.id.takeIf(String::isNotBlank) }
            .orEmpty()
        room to msgIds
    }
        .distinctUntilChanged()
        .flatMapLatest { (room, msgIds) ->
            if (msgIds.isEmpty()) {
                flowOf(emptyMap())
            } else {
                val perMsgFlows = msgIds.map { msgId ->
                    chatRepo.observeMessageReactions(room.roomType, room.roomId, msgId)
                        .map { reactions -> msgId to reactions }
                        .catch { emit(msgId to emptyMap()) }
                }
                combine(perMsgFlows) { pairs -> pairs.toMap() }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val typingUsers: StateFlow<List<TypingStatus>> = combine(_activeRoom, campusAccessReady) { room, ready ->
        room to ready
    }
        .flatMapLatest { (room, ready) ->
            if (!ready) {
                flowOf(emptyList())
            } else {
                when (room) {
                    is ActiveRoom.ChannelRoom -> chatRepo.observeChannelTyping(room.channelId)
                        .catch { error ->
                            unwrapFirestoreError(error, "typing/${room.channelId}")
                            emit(emptyList())
                        }

                    is ActiveRoom.DirectMessageRoom -> chatRepo.observeDmTyping(room.dmId)
                        .catch { emit(emptyList()) }

                    is ActiveRoom.GroupRoom -> chatRepo.observeGroupTyping(room.groupId)
                        .catch { emit(emptyList()) }
                }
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

    val groupUnreadCounts: StateFlow<Map<String, Int>> = combine(
        groupChats,
        readStates,
        _activeRoom
    ) { groups, reads, currentRoom ->
        groups.associate { grp ->
            val isOpen = currentRoom is ActiveRoom.GroupRoom && currentRoom.groupId == grp.id
            val count = if (isOpen) {
                0
            } else {
                val lastRead = reads[grp.id]?.lastReadAt?.toDate()?.time ?: 0L
                val updated = grp.updatedAt?.toDate()?.time ?: 0L
                if (grp.lastSenderUid != currentUserId && updated > lastRead && grp.lastMessageId.isNotBlank()) 1 else 0
            }
            grp.id to count
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    val arcadeLeaderboards: StateFlow<Map<String, List<ArcadeScoreEntry>>> = campusAccessReady
        .flatMapLatest { ready ->
            if (!ready) {
                flowOf(emptyMap())
            } else {
                combine(
                    chatRepo.observeArcadeLeaderboard("snake").catch { emit(emptyList()) },
                    chatRepo.observeArcadeLeaderboard("space").catch { emit(emptyList()) },
                    chatRepo.observeArcadeLeaderboard("flappy").catch { emit(emptyList()) },
                    chatRepo.observeArcadeLeaderboard("brick").catch { emit(emptyList()) }
                ) { snake, space, flappy, brick ->
                    mapOf("snake" to snake, "space" to space, "flappy" to flappy, "brick" to brick)
                }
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
        observeDirectMessageNotifications()
        observeBroadcastNotifications()
        observeActiveRoomSeenSync()
        startPresenceLoop()
    }

    fun syncSignedInUser(forceRetry: Boolean = false) {
        if (!forceRetry && (syncJob?.isActive == true || hasCompletedSync)) return
        val user = Firebase.auth.currentUser ?: return
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            _isSyncingUser.value = true
            _syncError.value = null
            var sid = prefsRepo.getOrCreateDeviceSessionId()
            var regRes = sessionRepo.registerOrHeartbeatSession(user.uid, sid, prefsRepo.getFcmToken())
            if (regRes.isFailure) {
                _syncError.value = regRes.exceptionOrNull()?.localizedMessage ?: "Failed to register device session"
                _isSyncingUser.value = false
                return@launch
            }
            if (regRes.getOrNull() == true) {
                // Previously revoked local session ID on re-sign-in: rotate to fresh session
                sid = prefsRepo.rotateDeviceSessionId()
                regRes = sessionRepo.registerOrHeartbeatSession(user.uid, sid, prefsRepo.getFcmToken())
                if (regRes.isFailure) {
                    _syncError.value = regRes.exceptionOrNull()?.localizedMessage ?: "Failed to rotate device session"
                    _isSyncingUser.value = false
                    return@launch
                }
            }
            _currentSessionId.value = sid
            observeSessionRevocation(user.uid, sid)

            val res = chatRepo.ensureSignedInUserSynced(user, sid)
            if (res.isFailure) {
                _syncError.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to sync profile"
            } else {
                hasCompletedSync = true
                chatRepo.markRoomRead(user.uid, _activeRoom.value.roomId)
                val loadedPrivacy = withTimeoutOrNull(3000L) {
                    rawPrivacyPreferencesFlow.filterNotNull().first()
                } ?: UserPrivacyPreferences(uid = user.uid)
                updateRtdbTracking(loadedPrivacy.showOnlineStatus, sid)
                publishPresenceSnapshot(loadedPrivacy)
            }
            _isSyncingUser.value = false
        }
    }

    private fun updateRtdbTracking(enabled: Boolean, sid: String) {
        if (sid.isBlank()) return
        if (enabled) {
            if (_sessionRevoked.value) return
            val prevSid = rtdbTrackingSessionId
            if (rtdbTrackingActive && prevSid == sid) return
            if (rtdbTrackingActive && prevSid != null && prevSid != sid) {
                presenceRepo.stopRtdbConnectionTracking(currentUserId, prevSid)
            }
            rtdbTrackingActive = true
            rtdbTrackingSessionId = sid
            presenceRepo.startRtdbConnectionTracking(currentUserId, sid, presenceTracker.computeDeviceState())
        } else {
            val activeSid = rtdbTrackingSessionId ?: sid
            if (!rtdbTrackingActive) return
            rtdbTrackingActive = false
            rtdbTrackingSessionId = null
            presenceRepo.stopRtdbConnectionTracking(currentUserId, activeSid)
        }
    }

    private fun observeSessionRevocation(uid: String, sid: String) {
        viewModelScope.launch {
            sessionRepo.observeIsCurrentSessionRevoked(uid, sid).collect { revoked ->
                if (revoked) {
                    _sessionRevoked.value = true
                    updateRtdbTracking(false, sid)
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
                currentUserProfile.filterNotNull().filter { !it.banned }.map { it.parsedAvailability }.distinctUntilChanged(),
                rawPrivacyPreferencesFlow.filterNotNull(),
                _currentSessionId.filter { it.isNotBlank() }
            ) { fg, avail, priv, sid -> Triple(fg to sid, avail, priv) }
                .collect { (fgAndSid, _, priv) ->
                    val sid = fgAndSid.second
                    updateRtdbTracking(priv.showOnlineStatus && !_sessionRevoked.value, sid)
                    publishPresenceSnapshot(priv)
                }
        }

        // Periodic check for idle inactivity (90s) and connection lease renewal (45s) across ONLINE, INACTIVE, and AWAY
        viewModelScope.launch {
            while (isActive) {
                delay(15_000L)
                val sid = _currentSessionId.value
                val profile = currentUserProfile.value
                if (sid.isNotBlank() && !_sessionRevoked.value && profile != null && !profile.banned) {
                    val computed = presenceTracker.computeDeviceState()
                    val now = System.currentTimeMillis()
                    if (computed != lastPublishedDeviceState || (now - lastLeasePublishedAtMs) >= 45_000L) {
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

    private suspend fun publishPresenceSnapshot(privacyOverride: UserPrivacyPreferences? = null) {
        val sid = _currentSessionId.value
        val profile = currentUserProfile.value
        if (sid.isBlank() || _sessionRevoked.value || profile == null || profile.banned) return
        val deviceState = presenceTracker.computeDeviceState()
        lastPublishedDeviceState = deviceState
        lastLeasePublishedAtMs = System.currentTimeMillis()
        val availability = profile.parsedAvailability
        val privacy = privacyOverride ?: privacyPreferences.value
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
            combine(
                channelsState,
                channelMessagesMap,
                _activeRoom,
                notificationPrefs
            ) { chState, msgMap, active, prefs ->
                Pair(chState, Triple(msgMap, active, prefs))
            }.collect { (chState, rest) ->
                val (msgMap, active, prefs) = rest
                val loadedChannels = (chState as? UiState.Success)?.data ?: return@collect
                if (loadedChannels.isNotEmpty() && !msgMap.keys.containsAll(loadedChannels.map { it.slug })) {
                    return@collect
                }
                val allMsgs = msgMap.values.flatten()
                if (!initialMessagesPrimed) {
                    knownMessageIds.addAll(allMsgs.map { it.id })
                    initialMessagesPrimed = true
                    return@collect
                }
                val newOnes = allMsgs.filter { it.id.isNotBlank() && it.id !in knownMessageIds }
                knownMessageIds.addAll(newOnes.map { it.id })
                for (msg in newOnes) {
                    val msgCreatedMs = msg.createdAt?.toDate()?.time
                    val isRecent = msgCreatedMs == null || msgCreatedMs >= (launchTimeMs - 30_000L)
                    if (isRecent &&
                        msg.senderUid != currentUserId &&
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
            combine(
                dmThreads,
                classmatesState,
                _activeRoom,
                notificationPrefs
            ) { threads, matesState, active, prefs ->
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
                        val isRecent = updatedMs == 0L || updatedMs >= (launchTimeMs - 30_000L)
                        if (isRecent &&
                            thread.lastSenderUid.isNotBlank() &&
                            thread.lastSenderUid != currentUserId &&
                            !isOpen
                        ) {
                            val senderName = mates[thread.lastSenderUid]?.name ?: "Classmate"
                            val title = "DM • $senderName"
                            val body = thread.lastMessagePreview.ifBlank { "New direct message" }
                            val docId = NotificationHelper.buildDmNotificationDocId(
                                threadId = thread.id,
                                lastMessageId = thread.lastMessageId,
                                updatedMs = updatedMs
                            )
                            chatRepo.recordNotificationIfNew(
                                uid = currentUserId,
                                notificationId = docId,
                                category = NotificationCategory.DM,
                                title = title,
                                body = body,
                                deepLinkType = "dm",
                                deepLinkRoomId = thread.lastSenderUid
                            )
                            if (prefs.notifyDirectMessages) {
                                val dmAlertId = if (thread.lastMessageId.isNotBlank()) {
                                    "dm_${thread.lastMessageId}".hashCode()
                                } else {
                                    thread.id.hashCode()
                                }
                                NotificationHelper.postLocalAlert(
                                    context = appContext,
                                    title = title,
                                    body = body,
                                    notificationId = dmAlertId,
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
            combine(
                activeBroadcast,
                notificationPrefs
            ) { b, prefs -> b to prefs }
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
            combine(activeMessagesState, _activeRoom, _currentSessionId) { state, room, sid ->
                Triple(state, room, sid)
            }.collect { (state, room, sid) ->
                if (sid.isBlank()) return@collect
                val msgs = (state as? UiState.Success)?.data ?: return@collect
                if (msgs.any { it.senderUid != currentUserId && currentUserId !in it.seenBy }) {
                    chatRepo.markMessagesSeen(room.roomType, room.roomId, msgs, sid)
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

    fun canSendDmTo(peerUid: String): Boolean {
        if (currentUserProfile.value?.parsedRole?.isStaff == true) return true
        return dmPoliciesMap.value[peerUid] ?: true
    }

    fun openDirectMessage(peerUid: String) {
        if (peerUid == currentUserId) return
        clearTypingImmediate()
        _replyTarget.value = null
        _editingMessage.value = null
        val dmId = buildDmRoomId(currentUserId, peerUid)
        _activeRoom.value = ActiveRoom.DirectMessageRoom(dmId, peerUid)
        if (!canSendDmTo(peerUid)) {
            _events.tryEmit(ChatUiEvent.ShowMessage("This classmate is not accepting new direct messages."))
        }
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
                val cleaned = roomId?.trim().orEmpty()
                val targetUid = when {
                    cleaned.isBlank() || cleaned == currentUserId -> null
                    cleaned.startsWith("dm_") -> {
                        val rest = cleaned.removePrefix("dm_")
                        val parts = rest.split("_")
                        when {
                            parts.size == 2 -> parts.firstOrNull { it != currentUserId }
                            cleaned.startsWith("dm_${currentUserId}_") -> cleaned.removePrefix("dm_${currentUserId}_")
                            cleaned.endsWith("_$currentUserId") -> cleaned.removeSuffix("_$currentUserId")
                            else -> null
                        }
                    }
                    else -> cleaned
                }
                if (!targetUid.isNullOrBlank() && targetUid != currentUserId) {
                    openDirectMessage(targetUid)
                }
            }
            "group" -> {
                val grpId = roomId?.takeIf { it.isNotBlank() } ?: return
                selectGroupChat(grpId)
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
        val sid = _currentSessionId.value.ifBlank { null }
        typingStopJob?.cancel()
        val isTyping = newText.isNotBlank() && !newText.startsWith("/") && _editingMessage.value == null
        when (room) {
            is ActiveRoom.ChannelRoom -> {
                viewModelScope.launch {
                    chatRepo.setTypingStatus(room.channelId, currentUserId, me.name, isTyping, sid)
                }
                if (isTyping) {
                    typingStopJob = viewModelScope.launch {
                        delay(2800L)
                        chatRepo.setTypingStatus(room.channelId, currentUserId, me.name, false, sid)
                    }
                }
            }

            is ActiveRoom.DirectMessageRoom -> {
                val participants = listOf(currentUserId, room.peerUid).sorted()
                viewModelScope.launch {
                    chatRepo.setDmTypingStatus(room.dmId, participants, currentUserId, me.name, isTyping, sid)
                }
                if (isTyping) {
                    typingStopJob = viewModelScope.launch {
                        delay(2800L)
                        chatRepo.setDmTypingStatus(room.dmId, participants, currentUserId, me.name, false, sid)
                    }
                }
            }

            is ActiveRoom.GroupRoom -> {
                viewModelScope.launch {
                    chatRepo.setGroupTypingStatus(room.groupId, currentUserId, me.name, isTyping, sid)
                }
                if (isTyping) {
                    typingStopJob = viewModelScope.launch {
                        delay(2800L)
                        chatRepo.setGroupTypingStatus(room.groupId, currentUserId, me.name, false, sid)
                    }
                }
            }
        }
    }

    private fun clearTypingImmediate() {
        typingStopJob?.cancel()
        val room = _activeRoom.value
        val me = currentUserProfile.value ?: return
        val sid = _currentSessionId.value.ifBlank { null }
        when (room) {
            is ActiveRoom.ChannelRoom -> viewModelScope.launch {
                chatRepo.setTypingStatus(room.channelId, currentUserId, me.name, false, sid)
            }
            is ActiveRoom.DirectMessageRoom -> {
                val participants = listOf(currentUserId, room.peerUid).sorted()
                viewModelScope.launch {
                    chatRepo.setDmTypingStatus(room.dmId, participants, currentUserId, me.name, false, sid)
                }
            }
            is ActiveRoom.GroupRoom -> viewModelScope.launch {
                chatRepo.setGroupTypingStatus(room.groupId, currentUserId, me.name, false, sid)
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
        if (room is ActiveRoom.DirectMessageRoom && !canSendDmTo(room.peerUid)) {
            _events.tryEmit(ChatUiEvent.ShowMessage("This classmate is not accepting direct messages."))
            return
        }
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

                is ActiveRoom.GroupRoom ->
                    chatRepo.sendGroupMessage(room.groupId, me, text, photo, reply, sid)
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

    fun selectGroupChat(groupId: String) {
        recordUserInteraction()
        clearTypingImmediate()
        _replyTarget.value = null
        _editingMessage.value = null
        _activeRoom.value = ActiveRoom.GroupRoom(groupId)
        viewModelScope.launch {
            chatRepo.markRoomRead(currentUserId, groupId)
        }
    }

    fun createGroupChat(
        name: String,
        icon: String,
        topic: String,
        selectedMemberUids: List<String>,
        onCreated: ((String) -> Unit)? = null
    ) {
        val me = currentUserProfile.value ?: return
        val sid = _currentSessionId.value.ifBlank { null }
        viewModelScope.launch {
            val res = chatRepo.createGroupChat(name, icon, topic, selectedMemberUids, me, sid)
            if (res.isSuccess) {
                val group = res.getOrThrow()
                selectGroupChat(group.id)
                onCreated?.invoke(group.id)
                _events.tryEmit(ChatUiEvent.ShowMessage("Group '${group.name}' created!"))
            } else {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(
                        res.exceptionOrNull()?.localizedMessage ?: "Failed to create group"
                    )
                )
            }
        }
    }

    fun updateGroupDetails(groupId: String, name: String, icon: String, topic: String) {
        val sid = _currentSessionId.value.ifBlank { null }
        viewModelScope.launch {
            val res = chatRepo.updateGroupDetails(groupId, name, icon, topic, sid)
            if (res.isFailure) {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(
                        res.exceptionOrNull()?.localizedMessage ?: "Failed to update group"
                    )
                )
            }
        }
    }

    fun addGroupMembers(groupId: String, memberUids: List<String>) {
        val sid = _currentSessionId.value.ifBlank { null }
        viewModelScope.launch {
            val res = chatRepo.addGroupMembers(groupId, memberUids, sid)
            if (res.isFailure) {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(
                        res.exceptionOrNull()?.localizedMessage ?: "Failed to add members"
                    )
                )
            }
        }
    }

    fun toggleGroupAdmin(groupId: String, targetUid: String, makeAdmin: Boolean) {
        val sid = _currentSessionId.value.ifBlank { null }
        viewModelScope.launch {
            val res = chatRepo.toggleGroupAdmin(groupId, targetUid, makeAdmin, sid)
            if (res.isFailure) {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(
                        res.exceptionOrNull()?.localizedMessage ?: "Failed to update admin role"
                    )
                )
            }
        }
    }

    fun removeGroupMember(groupId: String, targetUid: String) {
        val sid = _currentSessionId.value.ifBlank { null }
        viewModelScope.launch {
            val res = chatRepo.removeOrLeaveGroupMember(groupId, targetUid, sid)
            if (res.isFailure) {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(
                        res.exceptionOrNull()?.localizedMessage ?: "Failed to remove member"
                    )
                )
            }
        }
    }

    fun leaveGroupChat(groupId: String) {
        val sid = _currentSessionId.value.ifBlank { null }
        viewModelScope.launch {
            val res = chatRepo.removeOrLeaveGroupMember(groupId, currentUserId, sid)
            if (res.isSuccess) {
                selectChannel("general")
                _events.tryEmit(ChatUiEvent.ShowMessage("You left the group."))
            } else {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(
                        res.exceptionOrNull()?.localizedMessage ?: "Failed to leave group"
                    )
                )
            }
        }
    }

    fun deleteGroupChat(groupId: String) {
        viewModelScope.launch {
            val res = chatRepo.deleteGroupChat(groupId)
            if (res.isSuccess) {
                selectChannel("general")
                _events.tryEmit(ChatUiEvent.ShowMessage("Group disbanded."))
            } else {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(
                        res.exceptionOrNull()?.localizedMessage ?: "Failed to disband group"
                    )
                )
            }
        }
    }

    fun toggleGroupPin(groupId: String, message: ChatMessage) {
        val sid = _currentSessionId.value.ifBlank { null }
        viewModelScope.launch {
            val res = chatRepo.toggleGroupMessagePin(groupId, message.id, !message.pinned, sid)
            if (res.isFailure) {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(
                        res.exceptionOrNull()?.localizedMessage ?: "Failed to update pin"
                    )
                )
            }
        }
    }

    fun deleteGroupMessage(groupId: String, messageId: String) {
        viewModelScope.launch {
            val res = chatRepo.deleteOwnMessage("group", groupId, messageId)
            if (res.isFailure) {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(
                        res.exceptionOrNull()?.localizedMessage ?: "Failed to delete message"
                    )
                )
            }
        }
    }

    fun toggleLocalBookmark(message: ChatMessage) {
        val room = _activeRoom.value
        val label = when (room) {
            is ActiveRoom.ChannelRoom -> "#${room.channelId}"
            is ActiveRoom.DirectMessageRoom -> "DM"
            is ActiveRoom.GroupRoom -> {
                val grp = groupChats.value.firstOrNull { it.id == room.groupId }
                grp?.name ?: "Group"
            }
        }
        val peerUid = if (room is ActiveRoom.DirectMessageRoom) room.peerUid else null
        val bookmark = LocalBookmark(
            messageId = message.id,
            roomId = room.roomId,
            roomType = room.roomType,
            roomLabel = label,
            peerUid = peerUid,
            senderName = message.senderName,
            excerpt = message.content.ifBlank { "📷 Photo attachment" }.take(180),
            hasImage = !message.image.isNullOrBlank(),
            messageTimestampMs = message.createdAt?.toDate()?.time ?: System.currentTimeMillis()
        )
        viewModelScope.launch {
            val added = prefsRepo.toggleLocalBookmark(currentUserId, bookmark)
            val msg = if (added) "Message bookmarked on this device" else "Bookmark removed"
            _events.tryEmit(ChatUiEvent.ShowMessage(msg))
        }
    }

    fun removeLocalBookmark(key: String) {
        viewModelScope.launch {
            prefsRepo.removeLocalBookmark(currentUserId, key)
        }
    }

    fun clearLocalBookmarks() {
        viewModelScope.launch {
            prefsRepo.clearLocalBookmarks(currentUserId)
            _events.tryEmit(ChatUiEvent.ShowMessage("All local bookmarks cleared."))
        }
    }

    fun jumpToBookmark(bookmark: LocalBookmark): String {
        when (bookmark.roomType) {
            "channel" -> selectChannel(bookmark.roomId)
            "dm" -> {
                val peer = bookmark.peerUid
                if (!peer.isNullOrBlank()) openDirectMessage(peer)
            }
            "group" -> selectGroupChat(bookmark.roomId)
        }
        return bookmark.messageId
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    private data class SearchRoomCache(
        val threads: List<DmThread>,
        val room: ActiveRoom,
        val dmCache: List<ChatMessage>,
        val groupCache: List<ChatMessage>
    )

    val searchResults: StateFlow<List<GlobalSearchResult>> = combine(
        combine(_searchQuery, channelsState, classmatesState) { q, ch, mate ->
            Triple(q, (ch as? UiState.Success)?.data.orEmpty(), (mate as? UiState.Success)?.data.orEmpty())
        },
        combine(channelMessagesMap, groupChats) { chMsgs, groups ->
            chMsgs to groups
        },
        combine(dmThreads, _activeRoom, _activeDmMessagesCache, _activeGroupMessagesCache) { threads, room, dmCache, groupCache ->
            SearchRoomCache(threads, room, dmCache, groupCache)
        }
    ) { (rawQuery, channels, classmates), (chMsgs, groups), cache ->
        computeSearchResults(
            rawQuery = rawQuery,
            channels = channels,
            classmates = classmates,
            channelMessages = chMsgs,
            groups = groups,
            threads = cache.threads,
            activeRoom = cache.room,
            activeDmMessages = cache.dmCache,
            activeGroupMessages = cache.groupCache
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    /**
     * Bounded search across loaded channel message windows (<=150 msgs/channel),
     * active loaded DM window, group window, DM thread previews, channels list, groups list, and classmates directory.
     */
    fun searchLoadedScope(rawQuery: String): List<GlobalSearchResult> {
        return computeSearchResults(
            rawQuery = rawQuery,
            channels = (channelsState.value as? UiState.Success)?.data.orEmpty(),
            classmates = (classmatesState.value as? UiState.Success)?.data.orEmpty(),
            channelMessages = channelMessagesMap.value,
            groups = groupChats.value,
            threads = dmThreads.value,
            activeRoom = _activeRoom.value,
            activeDmMessages = _activeDmMessagesCache.value,
            activeGroupMessages = _activeGroupMessagesCache.value
        )
    }

    private fun computeSearchResults(
        rawQuery: String,
        channels: List<Channel>,
        classmates: List<UserProfile>,
        channelMessages: Map<String, List<ChatMessage>>,
        groups: List<GroupChat>,
        threads: List<DmThread>,
        activeRoom: ActiveRoom,
        activeDmMessages: List<ChatMessage>,
        activeGroupMessages: List<ChatMessage>
    ): List<GlobalSearchResult> {
        val q = rawQuery.trim()
        if (q.length < 2) return emptyList()
        val results = mutableListOf<GlobalSearchResult>()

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

        groups.filter {
            it.name.contains(q, ignoreCase = true) || it.topic.contains(q, ignoreCase = true)
        }.forEach { g ->
            results.add(
                GlobalSearchResult(
                    id = "grp_${g.id}",
                    title = "${g.icon} ${g.name}",
                    subtitle = g.topic.ifBlank { "Group Chat" },
                    roomId = g.id,
                    roomType = "group"
                )
            )
        }

        val matesByUid = classmates.associateBy { it.uid }
        classmates.filter {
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

        channelMessages.forEach { (channelId, msgs) ->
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

        val currentDm = activeRoom as? ActiveRoom.DirectMessageRoom
        if (currentDm != null) {
            activeDmMessages.filter {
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

        val currentGroup = activeRoom as? ActiveRoom.GroupRoom
        if (currentGroup != null) {
            activeGroupMessages.filter {
                it.content.contains(q, ignoreCase = true) || it.senderName.contains(q, ignoreCase = true)
            }.takeLast(15).reversed().forEach { msg ->
                results.add(
                    GlobalSearchResult(
                        id = "gmsg_${currentGroup.groupId}_${msg.id}",
                        title = "Group • ${msg.senderName}",
                        subtitle = msg.content.take(110),
                        roomId = currentGroup.groupId,
                        roomType = "group",
                        messageId = msg.id
                    )
                )
            }
        }

        // Also match recent DM thread previews so inactive DMs appear in search results
        threads.filter { t ->
            t.id != currentDm?.dmId && t.lastMessagePreview.contains(q, ignoreCase = true)
        }.take(10).forEach { t ->
            val peerUid = t.participantUids.firstOrNull { it != currentUserId } ?: return@forEach
            val peerName = matesByUid[peerUid]?.name ?: "Classmate"
            results.add(
                GlobalSearchResult(
                    id = "dthread_${t.id}",
                    title = "DM Thread • $peerName",
                    subtitle = t.lastMessagePreview.take(110),
                    roomId = t.id,
                    roomType = "dm",
                    peerUid = peerUid
                )
            )
        }

        return results.take(40)
    }

    fun toggleReaction(message: ChatMessage, emoji: String) {
        val room = _activeRoom.value
        val sid = _currentSessionId.value.ifBlank { null }
        if (sid == null) {
            _events.tryEmit(ChatUiEvent.ShowMessage("Connecting secure session… please try again."))
            return
        }
        val subReactions = activeRoomReactions.value[message.id].orEmpty()
        val currentReactions = if (subReactions.isNotEmpty()) subReactions else message.reactions
        viewModelScope.launch {
            val res = chatRepo.toggleReaction(room.roomType, room.roomId, message.id, currentReactions, emoji, sid)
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
            if (res.isFailure) {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Profile update failed")
                )
                onDone(false)
                return@launch
            }
            val privRes = presenceRepo.savePrivacyPreferences(currentUserId, privacy, _currentSessionId.value)
            if (privRes.isFailure) {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(privRes.exceptionOrNull()?.localizedMessage ?: "Privacy settings update failed")
                )
                onDone(false)
                return@launch
            }
            publishPresenceSnapshot(privacy)
            _events.tryEmit(ChatUiEvent.ShowMessage("Profile & privacy saved"))
            onDone(true)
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

    fun onPhoneNumberUnlinked() {
        viewModelScope.launch {
            val res = chatRepo.syncLinkedPhoneToPrivateInfo(currentUserId, "")
            if (res.isSuccess) {
                chatRepo.recordNotificationIfNew(
                    uid = currentUserId,
                    notificationId = "phone_unlinked_${System.currentTimeMillis()}",
                    category = NotificationCategory.SECURITY,
                    title = "Phone Number Unlinked",
                    body = "Removed phone verification credential from your account.",
                    deepLinkType = "security",
                    deepLinkRoomId = currentUserId
                )
                _events.tryEmit(ChatUiEvent.ShowMessage("Phone number unlinked from your account"))
            } else {
                _events.tryEmit(
                    ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Could not unlink phone")
                )
            }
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

    fun revokeAllSessionsGlobally() {
        viewModelScope.launch {
            val sid = _currentSessionId.value
            prepareForSignOut()
            val res = sessionRepo.revokeAllSessionsGlobally(currentUserId, sid)
            if (res.isSuccess) {
                _sessionRevoked.value = true
                _events.tryEmit(ChatUiEvent.ShowMessage("All device sessions & refresh tokens revoked. Signing out…"))
            } else {
                signOutPrepared = false
                _events.tryEmit(ChatUiEvent.ShowMessage(res.exceptionOrNull()?.localizedMessage ?: "Failed to revoke all sessions"))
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
                ),
                _currentSessionId.value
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
        val sid = _currentSessionId.value.ifBlank { null }
        viewModelScope.launch {
            val next = !message.pinned
            val res = adminRepo.togglePinMessage(me.uid, me.name, channelId, message.id, next, currentStaffUids(), sid)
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
        if (signOutPrepared) return
        signOutPrepared = true
        clearTypingImmediate()
        val sid = _currentSessionId.value
        if (sid.isNotBlank()) {
            sessionRepo.clearSessionFcmToken(currentUserId, sid)
            updateRtdbTracking(false, sid)
            presenceRepo.publishDevicePresence(
                uid = currentUserId,
                sessionId = sid,
                deviceState = PresenceState.OFFLINE,
                availability = currentUserProfile.value?.parsedAvailability ?: UserAvailability.AVAILABLE,
                privacy = privacyPreferences.value
            )
        }
        sessionRepo.deleteFcmTokenSafely()
        prefsRepo.setFcmToken("")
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
        if (Firebase.auth.currentUser?.uid != currentUserId) {
            return "Signed out"
        }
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
