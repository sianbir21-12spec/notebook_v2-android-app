package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firestore.OperationType
import com.example.data.firestore.handleFirestoreError
import com.example.data.model.ArcadeScoreEntry
import com.example.data.model.ArcadeValidation
import com.example.data.model.BroadcastAnnouncement
import com.example.data.model.CAMPUS_SCOPE_DEFAULT
import com.example.data.model.Channel
import com.example.data.model.ChatMessage
import com.example.data.model.DEFAULT_CAMPUS_CHANNELS
import com.example.data.model.DmPolicy
import com.example.data.model.DmThread
import com.example.data.model.GroupChat
import com.example.data.model.GroupValidation
import com.example.data.model.MAX_GROUP_MEMBERS
import com.example.data.model.MessageReaction
import com.example.data.model.NotificationCategory
import com.example.data.model.NotificationItem
import com.example.data.model.OWNER_ADMIN_EMAIL
import com.example.data.model.PresenceState
import com.example.data.model.ReadState
import com.example.data.model.TypingStatus
import com.example.data.model.UserAvailability
import com.example.data.model.UserPrivacyPreferences
import com.example.data.model.UserPrivateInfo
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.model.UserStatus
import com.example.data.model.buildDmRoomId
import com.example.data.model.defaultPresetAvatarForUid
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before accessing Firestore.")
    }

    private fun collectionRootFor(roomType: String): String = when (roomType) {
        "dm" -> "dm_threads"
        "group" -> "group_chats"
        else -> "channels"
    }

    /**
     * Backwards-compatible idempotent user sync and 10X schema migration.
     * Preserves existing role, muted, banned, name, picture, and /admins/{uid} permissions.
     */
    suspend fun ensureSignedInUserSynced(user: FirebaseUser, sessionId: String? = null): Result<Unit> {
        val uid = user.uid
        val userPath = "users/$uid"
        return try {
            val isOwnerEmail = user.isEmailVerified && user.email == OWNER_ADMIN_EMAIL
            val userDocRef = db.collection("users").document(uid)
            val snapshot = userDocRef.get().await()

            val phoneSuffix = user.phoneNumber?.takeLast(4)?.takeIf { it.isNotBlank() }
            val rawName = (user.displayName?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: phoneSuffix?.let { "Student $it" }
                ?: "Student")
                .trim()
                .let { if (it.length < 2) "Student" else it.take(60) }
            val photo = user.photoUrl?.toString()?.takeIf { it.isNotBlank() }
                ?: defaultPresetAvatarForUid(uid)

            if (!snapshot.exists()) {
                val initialRole = if (isOwnerEmail) UserRole.ADMIN.raw else UserRole.STUDENT.raw
                val profileMap = mapOf(
                    "uid" to uid,
                    "name" to rawName,
                    "picture" to photo,
                    "status" to UserStatus.ONLINE.raw,
                    "role" to initialRole,
                    "muted" to false,
                    "banned" to false,
                    "campusScope" to CAMPUS_SCOPE_DEFAULT,
                    "bio" to "",
                    "classYear" to "",
                    "major" to "",
                    "studyGroup" to "",
                    "availability" to UserAvailability.AVAILABLE.raw,
                    "availabilityNote" to "",
                    "lastSeen" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                userDocRef.set(profileMap).await()
            } else {
                val existingRole = snapshot.getString("role") ?: UserRole.STUDENT.raw
                val updates = mutableMapOf<String, Any>(
                    "status" to UserStatus.ONLINE.raw,
                    "lastSeen" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                // Backfill missing 10X profile fields safely without overwriting user edits
                if (!snapshot.contains("availability")) {
                    val legacyStatus = UserStatus.fromRaw(snapshot.getString("status"))
                    updates["availability"] = if (legacyStatus == UserStatus.STUDYING) {
                        UserAvailability.STUDYING.raw
                    } else {
                        UserAvailability.AVAILABLE.raw
                    }
                }
                if (!snapshot.contains("bio")) updates["bio"] = ""
                if (!snapshot.contains("classYear")) updates["classYear"] = ""
                if (!snapshot.contains("major")) updates["major"] = ""
                if (!snapshot.contains("studyGroup")) updates["studyGroup"] = ""
                if (!snapshot.contains("availabilityNote")) updates["availabilityNote"] = ""
                if (isOwnerEmail && existingRole != UserRole.ADMIN.raw) {
                    updates["role"] = UserRole.ADMIN.raw
                }
                userDocRef.update(updates).await()
            }

            // Isolated private PII document (/users/{uid}/private/info)
            val email = (user.email ?: "").take(160)
            val phone = (user.phoneNumber ?: "").take(24)
            val privateInfoRef = userDocRef.collection("private").document("info")
            val privateInfoSnap = privateInfoRef.get().await()
            if (!privateInfoSnap.exists()) {
                privateInfoRef.set(
                    buildMap<String, Any> {
                        put("uid", uid)
                        put("email", email)
                        if (phone.isNotBlank()) {
                            put("phoneNumber", phone)
                            put("phoneVerified", true)
                        } else {
                            put("phoneNumber", "")
                            put("phoneVerified", false)
                        }
                        put("createdAt", FieldValue.serverTimestamp())
                        put("updatedAt", FieldValue.serverTimestamp())
                    }
                ).await()
            } else {
                val updates = mutableMapOf<String, Any>()
                if (privateInfoSnap.getString("email") != email) updates["email"] = email
                if (phone.isNotBlank() && privateInfoSnap.getString("phoneNumber") != phone) {
                    updates["phoneNumber"] = phone
                    updates["phoneVerified"] = true
                }
                if (updates.isNotEmpty()) {
                    updates["updatedAt"] = FieldValue.serverTimestamp()
                    privateInfoRef.update(updates).await()
                }
            }

            // Isolated private privacy/notification preferences (/users/{uid}/private/preferences)
            val prefsRef = userDocRef.collection("private").document("preferences")
            val prefsSnap = prefsRef.get().await()
            val resolvedPrefs = if (!prefsSnap.exists()) {
                prefsRef.set(
                    mapOf(
                        "uid" to uid,
                        "showOnlineStatus" to true,
                        "showLastSeen" to true,
                        "allowDmFromClassmates" to true,
                        "notifyInactiveChannels" to true,
                        "notifyDirectMessages" to true,
                        "notifyBroadcasts" to true,
                        "notifyArcade" to true,
                        "notifySecurity" to true,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                UserPrivacyPreferences(uid = uid)
            } else {
                prefsSnap.toObject(UserPrivacyPreferences::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: UserPrivacyPreferences(uid = uid)
            }

            // Ensure primary owner also has authoritative /admins/{uid} entry
            if (isOwnerEmail) {
                val adminRef = db.collection("admins").document(uid)
                if (!adminRef.get().await().exists()) {
                    adminRef.set(
                        mapOf(
                            "uid" to uid,
                            "role" to UserRole.ADMIN.raw,
                            "assignedBy" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            // Seed default 5 school channels if missing
            seedDefaultChannelsIfMissing(uid)

            // Sync /dm_policies/{uid} if absent so classmates & rules see accurate opt-out state
            if (!sessionId.isNullOrBlank()) {
                val dmPolicyRef = db.collection("dm_policies").document(uid)
                if (!dmPolicyRef.get().await().exists()) {
                    dmPolicyRef.set(
                        mapOf(
                            "uid" to uid,
                            "allowDmFromClassmates" to resolvedPrefs.allowDmFromClassmates,
                            "campusScope" to CAMPUS_SCOPE_DEFAULT,
                            "sessionId" to sessionId,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }

                // Initialize separated /presence/{uid} and /last_seen/{uid} respecting stored privacy flags
                val presenceRef = db.collection("presence").document(uid)
                if (!presenceRef.get().await().exists()) {
                    val hidden = !resolvedPrefs.showOnlineStatus
                    val initialAvailability = UserAvailability.fromRaw(snapshot.getString("availability")).raw
                    presenceRef.set(
                        mapOf(
                            "uid" to uid,
                            "campusScope" to CAMPUS_SCOPE_DEFAULT,
                            "state" to if (hidden) PresenceState.OFFLINE.raw else PresenceState.ONLINE.raw,
                            "availability" to initialAvailability,
                            "visibility" to if (hidden) "hidden" else "campus",
                            "activeConnectionCount" to if (hidden) 0 else 1,
                            "sessionId" to sessionId,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }

                val lastSeenRef = db.collection("last_seen").document(uid)
                if (!lastSeenRef.get().await().exists()) {
                    val lastSeenVisible = resolvedPrefs.showLastSeen && resolvedPrefs.showOnlineStatus
                    lastSeenRef.set(
                        mapOf(
                            "uid" to uid,
                            "campusScope" to CAMPUS_SCOPE_DEFAULT,
                            "visibleToCampus" to lastSeenVisible,
                            "lastActiveAt" to if (lastSeenVisible) FieldValue.serverTimestamp() else Timestamp(Date(0L)),
                            "sessionId" to sessionId,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, userPath)
            Result.failure(e)
        }
    }

    suspend fun syncLinkedPhoneToPrivateInfo(uid: String, phoneNumber: String): Result<Unit> {
        val path = "users/$uid/private/info"
        return try {
            val activeUid = requireUserId()
            check(activeUid == uid)
            val ref = db.collection("users").document(uid).collection("private").document("info")
            ref.update(
                mapOf(
                    "phoneNumber" to phoneNumber.take(24),
                    "phoneVerified" to phoneNumber.isNotBlank(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observePrivateInfo(uid: String): Flow<UserPrivateInfo?> = flow {
        val activeUid = auth.currentUser?.uid
        if (activeUid == null || activeUid != uid) {
            emit(null)
            return@flow
        }
        val docRef = db.collection("users").document(uid).collection("private").document("info")
        emitAll(
            docRef.snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(UserPrivateInfo::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    emit(null)
                }
        )
    }

    private suspend fun seedDefaultChannelsIfMissing(uid: String) {
        val existingSnap = db.collection("channels")
            .whereEqualTo("campusScope", CAMPUS_SCOPE_DEFAULT)
            .get()
            .await()
        val existingIds = existingSnap.documents.map { it.id }.toSet()
        for ((slug, icon, topic) in DEFAULT_CAMPUS_CHANNELS) {
            if (slug !in existingIds) {
                try {
                    db.collection("channels").document(slug).set(
                        mapOf(
                            "slug" to slug,
                            "name" to slug,
                            "topic" to topic,
                            "icon" to icon,
                            "locked" to false,
                            "campusScope" to CAMPUS_SCOPE_DEFAULT,
                            "createdBy" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } catch (e: FirebaseFirestoreException) {
                    if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED &&
                        e.code != FirebaseFirestoreException.Code.ALREADY_EXISTS
                    ) {
                        throw e
                    }
                }
            }
        }
    }

    fun observeCurrentUser(uid: String): Flow<UserProfile?> = flow {
        val activeUid = auth.currentUser?.uid
        if (activeUid == null || activeUid != uid) {
            emit(null)
            return@flow
        }
        val docRef = db.collection("users").document(uid)
        emitAll(
            docRef.snapshots()
                .map { it.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .handleFlowError(OperationType.GET, docRef.path, uid)
        )
    }

    fun observeChannels(): Flow<List<Channel>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            emit(emptyList())
            return@flow
        }
        val path = "channels"
        emitAll(
            db.collection(path)
                .whereEqualTo("campusScope", CAMPUS_SCOPE_DEFAULT)
                .snapshots()
                .map { snapshot ->
                    val list = snapshot.toObjects(Channel::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    list.sortedWith(
                        compareBy<Channel> { if (it.slug == "general") 0 else 1 }
                            .thenBy { it.createdAt ?: Timestamp(0, 0) }
                            .thenBy { it.name }
                    )
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    fun observeClassmates(): Flow<List<UserProfile>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            emit(emptyList())
            return@flow
        }
        val path = "users"
        emitAll(
            db.collection(path)
                .whereEqualTo("campusScope", CAMPUS_SCOPE_DEFAULT)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.lowercase() }
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    fun observeCampusDmPolicies(): Flow<Map<String, Boolean>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            emit(emptyMap())
            return@flow
        }
        val path = "dm_policies"
        emitAll(
            db.collection(path)
                .whereEqualTo("campusScope", CAMPUS_SCOPE_DEFAULT)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(DmPolicy::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .associate { it.uid to it.allowDmFromClassmates }
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (fe != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(fe, OperationType.LIST, path)
                    }
                    emit(emptyMap())
                }
        )
    }

    fun observeDmThreads(uid: String): Flow<List<DmThread>> = flow {
        val activeUid = auth.currentUser?.uid
        if (activeUid == null || activeUid != uid) {
            emit(emptyList())
            return@flow
        }
        val path = "dm_threads"
        emitAll(
            db.collection(path)
                .whereArrayContains("participantUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(DmThread::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    fun observeGroupChats(uid: String): Flow<List<GroupChat>> = flow {
        val activeUid = auth.currentUser?.uid
        if (activeUid == null || activeUid != uid) {
            emit(emptyList())
            return@flow
        }
        val path = "group_chats"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(GroupChat::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    fun observeReadStates(uid: String): Flow<Map<String, ReadState>> = flow {
        val activeUid = auth.currentUser?.uid
        if (activeUid == null || activeUid != uid) {
            emit(emptyMap())
            return@flow
        }
        val path = "users/$uid/read_states"
        emitAll(
            db.collection("users").document(uid).collection("read_states")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ReadState::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .associateBy { it.roomId }
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    fun observeActiveBroadcast(): Flow<BroadcastAnnouncement?> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            emit(null)
            return@flow
        }
        val docRef = db.collection("broadcasts").document("active")
        emitAll(
            docRef.snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(BroadcastAnnouncement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError?.code == FirebaseFirestoreException.Code.NOT_FOUND ||
                        firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                        auth.currentUser?.uid != uid
                    ) {
                        emit(null)
                    } else {
                        if (firestoreError == null && error is CancellationException) throw error
                        val ex = firestoreError ?: (error as? Exception)
                        if (ex != null) {
                            handleFirestoreError(ex, OperationType.GET, docRef.path)
                        }
                        throw error
                    }
                }
        )
    }

    fun observeChannelMessages(channelId: String): Flow<List<ChatMessage>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            emit(emptyList())
            return@flow
        }
        val path = "channels/$channelId/messages"
        emitAll(
            db.collection("channels").document(channelId).collection("messages")
                .whereEqualTo("roomType", "channel")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(150)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .reversed()
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    fun observeDmMessages(dmId: String): Flow<List<ChatMessage>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            emit(emptyList())
            return@flow
        }
        val path = "dm_threads/$dmId/messages"
        emitAll(
            db.collection("dm_threads").document(dmId).collection("messages")
                .whereArrayContains("participantUids", uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(150)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .reversed()
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    fun observeGroupMessages(groupId: String): Flow<List<ChatMessage>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            emit(emptyList())
            return@flow
        }
        val path = "group_chats/$groupId/messages"
        emitAll(
            db.collection("group_chats").document(groupId).collection("messages")
                .whereArrayContains("participantUids", uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(150)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .reversed()
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (fe != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(fe, OperationType.LIST, path)
                    }
                    emit(emptyList())
                }
        )
    }

    fun observeChannelTyping(channelId: String): Flow<List<TypingStatus>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            emit(emptyList())
            return@flow
        }
        val path = "channels/$channelId/typing"
        emitAll(
            db.collection("channels").document(channelId).collection("typing")
                .whereEqualTo("active", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(TypingStatus::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.uid != uid }
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    fun observeDmTyping(dmId: String): Flow<List<TypingStatus>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            emit(emptyList())
            return@flow
        }
        val path = "dm_threads/$dmId/typing"
        emitAll(
            db.collection("dm_threads").document(dmId).collection("typing")
                .whereArrayContains("participantUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(TypingStatus::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.active && it.uid != uid }
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    fun observeGroupTyping(groupId: String): Flow<List<TypingStatus>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            emit(emptyList())
            return@flow
        }
        emitAll(
            db.collection("group_chats").document(groupId).collection("typing")
                .whereArrayContains("participantUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(TypingStatus::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.active && it.uid != uid }
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    emit(emptyList())
                }
        )
    }

    suspend fun sendChannelMessage(
        channelId: String,
        sender: UserProfile,
        content: String,
        imageDataUri: String?,
        replyTo: ChatMessage? = null,
        sessionId: String? = null
    ): Result<Unit> {
        val path = "channels/$channelId/messages"
        return try {
            val uid = requireUserId()
            check(uid == sender.uid) { "Sender UID mismatch." }
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            val trimmed = content.trim().take(2000)
            require(trimmed.isNotEmpty() || !imageDataUri.isNullOrEmpty()) { "Message cannot be empty." }
            if (imageDataUri != null) {
                require(imageDataUri.length <= 550_000) { "Attached photo exceeds size limit." }
            }

            val msgRef = db.collection("channels").document(channelId).collection("messages").document()
            val payload: Map<String, Any> = buildMap {
                put("roomId", channelId)
                put("roomType", "channel")
                put("senderUid", uid)
                put("senderName", sender.name.ifBlank { "Student" }.take(60))
                put("senderPicture", sender.picture.takeIf { !it.startsWith("data:") && it.length <= 512 }.orEmpty())
                put("senderRole", sender.parsedRole.raw)
                put("content", trimmed)
                if (imageDataUri != null) put("image", imageDataUri)
                put("pinned", false)
                put("reactions", emptyMap<String, List<String>>())
                put("seenBy", listOf(uid))
                if (replyTo != null && replyTo.id.isNotBlank()) {
                    put("replyToId", replyTo.id)
                    put("replyToSenderName", replyTo.senderName.take(60))
                    put("replyToPreview", replyTo.content.ifBlank { "📷 Photo attachment" }.take(140))
                }
                put("sessionId", activeSessionId)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }

            msgRef.set(payload).await()
            markRoomRead(uid, channelId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendDmMessage(
        peerUid: String,
        sender: UserProfile,
        content: String,
        imageDataUri: String?,
        replyTo: ChatMessage? = null,
        sessionId: String? = null
    ): Result<String> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val dmId = buildDmRoomId(uid, peerUid)
        var currentOp = OperationType.GET
        var currentPath = "dm_threads/$dmId"
        return try {
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            val trimmed = content.trim().take(2000)
            require(trimmed.isNotEmpty() || !imageDataUri.isNullOrEmpty()) { "Message cannot be empty." }
            require(peerUid != uid) { "Cannot send DM to yourself." }
            if (imageDataUri != null) {
                require(imageDataUri.length <= 550_000) { "Attached photo exceeds size limit." }
            }

            val participants = listOf(uid, peerUid).sorted()
            val preview = if (trimmed.isNotEmpty()) trimmed.take(120) else "📷 Sent a photo"
            val threadRef = db.collection("dm_threads").document(dmId)
            val msgRef = threadRef.collection("messages").document()
            val messageId = msgRef.id
            val threadSnap = threadRef.get().await()
            if (!threadSnap.exists()) {
                currentOp = OperationType.CREATE
                threadRef.set(
                    mapOf(
                        "participantUids" to participants,
                        "lastMessagePreview" to preview,
                        "lastSenderUid" to uid,
                        "lastMessageId" to messageId,
                        "sessionId" to activeSessionId,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                currentOp = OperationType.UPDATE
                threadRef.update(
                    mapOf(
                        "lastMessagePreview" to preview,
                        "lastSenderUid" to uid,
                        "lastMessageId" to messageId,
                        "sessionId" to activeSessionId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            currentOp = OperationType.CREATE
            currentPath = "dm_threads/$dmId/messages"
            val payload: Map<String, Any> = buildMap {
                put("roomId", dmId)
                put("roomType", "dm")
                put("senderUid", uid)
                put("senderName", sender.name.ifBlank { "Student" }.take(60))
                put("senderPicture", sender.picture.takeIf { !it.startsWith("data:") && it.length <= 512 }.orEmpty())
                put("senderRole", sender.parsedRole.raw)
                put("content", trimmed)
                if (imageDataUri != null) put("image", imageDataUri)
                put("pinned", false)
                put("reactions", emptyMap<String, List<String>>())
                put("seenBy", listOf(uid))
                put("participantUids", participants)
                if (replyTo != null && replyTo.id.isNotBlank()) {
                    put("replyToId", replyTo.id)
                    put("replyToSenderName", replyTo.senderName.take(60))
                    put("replyToPreview", replyTo.content.ifBlank { "📷 Photo attachment" }.take(140))
                }
                put("sessionId", activeSessionId)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }

            msgRef.set(payload).await()
            markRoomRead(uid, dmId)
            Result.success(dmId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, currentOp, currentPath)
            Result.failure(e)
        }
    }

    suspend fun createGroupChat(
        name: String,
        icon: String,
        topic: String,
        selectedMemberUids: List<String>,
        creator: UserProfile,
        sessionId: String? = null
    ): Result<GroupChat> {
        val groupId = "grp_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val path = "group_chats/$groupId"
        return try {
            val uid = requireUserId()
            check(uid == creator.uid) { "Creator UID mismatch." }
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            val cleanName = name.trim()
            val cleanTopic = topic.trim()
            val cleanIcon = icon.trim().ifBlank { "👥" }.take(16)
            GroupValidation.validateName(cleanName)?.let { throw IllegalArgumentException(it) }
            GroupValidation.validateTopic(cleanTopic)?.let { throw IllegalArgumentException(it) }
            val members = (listOf(uid) + selectedMemberUids).filter { it.isNotBlank() }.distinct()
            GroupValidation.validateMembers(members)?.let { throw IllegalArgumentException(it) }

            val preview = "${creator.name.ifBlank { "Student" }} created the group".take(120)
            val payload = mapOf(
                "name" to cleanName,
                "icon" to cleanIcon,
                "topic" to cleanTopic,
                "createdBy" to uid,
                "memberUids" to members,
                "adminUids" to listOf(uid),
                "lastMessagePreview" to preview,
                "lastSenderUid" to uid,
                "lastMessageId" to "",
                "sessionId" to activeSessionId,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("group_chats").document(groupId).set(payload).await()
            markRoomRead(uid, groupId)
            Result.success(
                GroupChat(
                    id = groupId,
                    name = cleanName,
                    icon = cleanIcon,
                    topic = cleanTopic,
                    createdBy = uid,
                    memberUids = members,
                    adminUids = listOf(uid),
                    lastMessagePreview = preview,
                    lastSenderUid = uid,
                    sessionId = activeSessionId
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendGroupMessage(
        groupId: String,
        sender: UserProfile,
        content: String,
        imageDataUri: String?,
        replyTo: ChatMessage? = null,
        sessionId: String? = null
    ): Result<Unit> {
        var currentOp = OperationType.GET
        var currentPath = "group_chats/$groupId"
        return try {
            val uid = requireUserId()
            check(uid == sender.uid) { "Sender UID mismatch." }
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            val trimmed = content.trim().take(2000)
            require(trimmed.isNotEmpty() || !imageDataUri.isNullOrEmpty()) { "Message cannot be empty." }
            if (imageDataUri != null) {
                require(imageDataUri.length <= 550_000) { "Attached photo exceeds size limit." }
            }

            val groupRef = db.collection("group_chats").document(groupId)
            val groupSnap = groupRef.get().await()
            if (!groupSnap.exists()) {
                throw IllegalStateException("Private group no longer exists.")
            }
            val memberUids = (groupSnap.get("memberUids") as? List<*>)
                ?.filterIsInstance<String>()
                ?.distinct()
                .orEmpty()
            check(uid in memberUids) { "You are no longer a member of this group." }

            val msgRef = groupRef.collection("messages").document()
            val messageId = msgRef.id
            val preview = if (trimmed.isNotEmpty()) trimmed.take(120) else "📷 Sent a photo"

            currentOp = OperationType.UPDATE
            groupRef.update(
                mapOf(
                    "lastMessagePreview" to preview,
                    "lastSenderUid" to uid,
                    "lastMessageId" to messageId,
                    "sessionId" to activeSessionId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            currentOp = OperationType.CREATE
            currentPath = "group_chats/$groupId/messages"
            val payload: Map<String, Any> = buildMap {
                put("roomId", groupId)
                put("roomType", "group")
                put("senderUid", uid)
                put("senderName", sender.name.ifBlank { "Student" }.take(60))
                put("senderPicture", sender.picture.takeIf { !it.startsWith("data:") && it.length <= 512 }.orEmpty())
                put("senderRole", sender.parsedRole.raw)
                put("content", trimmed)
                if (imageDataUri != null) put("image", imageDataUri)
                put("pinned", false)
                put("reactions", emptyMap<String, List<String>>())
                put("seenBy", listOf(uid))
                put("participantUids", memberUids)
                if (replyTo != null && replyTo.id.isNotBlank()) {
                    put("replyToId", replyTo.id)
                    put("replyToSenderName", replyTo.senderName.take(60))
                    put("replyToPreview", replyTo.content.ifBlank { "📷 Photo attachment" }.take(140))
                }
                put("sessionId", activeSessionId)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }

            msgRef.set(payload).await()
            markRoomRead(uid, groupId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, currentOp, currentPath)
            Result.failure(e)
        }
    }

    suspend fun updateGroupDetails(
        groupId: String,
        name: String,
        icon: String,
        topic: String,
        sessionId: String?
    ): Result<Unit> {
        val groupRef = db.collection("group_chats").document(groupId)
        return try {
            requireUserId()
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            val cleanName = name.trim()
            val cleanTopic = topic.trim()
            val cleanIcon = icon.trim().ifBlank { "👥" }.take(16)
            GroupValidation.validateName(cleanName)?.let { throw IllegalArgumentException(it) }
            GroupValidation.validateTopic(cleanTopic)?.let { throw IllegalArgumentException(it) }
            groupRef.update(
                mapOf(
                    "name" to cleanName,
                    "icon" to cleanIcon,
                    "topic" to cleanTopic,
                    "sessionId" to activeSessionId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, groupRef.path)
            Result.failure(e)
        }
    }

    suspend fun addGroupMembers(
        groupId: String,
        uidsToAdd: List<String>,
        sessionId: String?
    ): Result<Unit> {
        val groupRef = db.collection("group_chats").document(groupId)
        return try {
            requireUserId()
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            val snap = groupRef.get().await()
            if (!snap.exists()) throw IllegalStateException("Private group not found.")
            val currentMembers = (snap.get("memberUids") as? List<*>).orEmpty().filterIsInstance<String>()
            val merged = (currentMembers + uidsToAdd).filter { it.isNotBlank() }.distinct()
            if (merged.size > MAX_GROUP_MEMBERS) {
                throw IllegalArgumentException("Groups support up to $MAX_GROUP_MEMBERS members.")
            }
            groupRef.update(
                mapOf(
                    "memberUids" to merged,
                    "sessionId" to activeSessionId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, groupRef.path)
            Result.failure(e)
        }
    }

    suspend fun removeOrLeaveGroupMember(
        groupId: String,
        targetUid: String,
        sessionId: String?
    ): Result<Boolean> {
        val groupRef = db.collection("group_chats").document(groupId)
        return try {
            requireUserId()
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            val snap = groupRef.get().await()
            if (!snap.exists()) return Result.success(true)
            val currentMembers = (snap.get("memberUids") as? List<*>).orEmpty().filterIsInstance<String>()
            val currentAdmins = (snap.get("adminUids") as? List<*>).orEmpty().filterIsInstance<String>()
            val remainingMembers = currentMembers.filter { it != targetUid }
            if (remainingMembers.isEmpty()) {
                groupRef.delete().await()
                return Result.success(true)
            }
            val remainingAdmins = currentAdmins.filter { it != targetUid && it in remainingMembers }
                .ifEmpty { listOf(remainingMembers.first()) }
            groupRef.update(
                mapOf(
                    "memberUids" to remainingMembers,
                    "adminUids" to remainingAdmins,
                    "sessionId" to activeSessionId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, groupRef.path)
            Result.failure(e)
        }
    }

    suspend fun toggleGroupAdmin(
        groupId: String,
        targetUid: String,
        makeAdmin: Boolean,
        sessionId: String?
    ): Result<Unit> {
        val groupRef = db.collection("group_chats").document(groupId)
        return try {
            requireUserId()
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            val snap = groupRef.get().await()
            if (!snap.exists()) throw IllegalStateException("Private group not found.")
            val members = (snap.get("memberUids") as? List<*>).orEmpty().filterIsInstance<String>()
            check(targetUid in members) { "User is not a member of this group." }
            val currentAdmins = (snap.get("adminUids") as? List<*>).orEmpty().filterIsInstance<String>().toMutableList()
            if (makeAdmin) {
                if (targetUid !in currentAdmins) currentAdmins.add(targetUid)
            } else {
                check(currentAdmins.size > 1) { "Group must have at least one admin." }
                currentAdmins.remove(targetUid)
            }
            groupRef.update(
                mapOf(
                    "adminUids" to currentAdmins.distinct(),
                    "sessionId" to activeSessionId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, groupRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteGroupChat(groupId: String): Result<Unit> {
        val groupRef = db.collection("group_chats").document(groupId)
        return try {
            requireUserId()
            groupRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, groupRef.path)
            Result.failure(e)
        }
    }

    suspend fun toggleGroupMessagePin(
        groupId: String,
        messageId: String,
        pinned: Boolean,
        sessionId: String? = null
    ): Result<Unit> {
        val docRef = db.collection("group_chats").document(groupId)
            .collection("messages").document(messageId)
        return try {
            requireUserId()
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            docRef.update(
                mapOf(
                    "pinned" to pinned,
                    "sessionId" to activeSessionId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun editMessage(
        roomType: String,
        roomId: String,
        messageId: String,
        newContent: String,
        sessionId: String? = null
    ): Result<Unit> {
        val collectionRoot = collectionRootFor(roomType)
        val docRef = db.collection(collectionRoot).document(roomId).collection("messages").document(messageId)
        return try {
            requireUserId()
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            val trimmed = newContent.trim().take(2000)
            require(trimmed.isNotEmpty()) { "Edited message cannot be empty." }
            docRef.update(
                mapOf(
                    "content" to trimmed,
                    "editedAt" to FieldValue.serverTimestamp(),
                    "sessionId" to activeSessionId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    fun observeMessageReactions(
        roomType: String,
        roomId: String,
        messageId: String
    ): Flow<Map<String, List<String>>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null || roomId.isBlank() || messageId.isBlank()) {
            emit(emptyMap())
            return@flow
        }
        val collectionRoot = collectionRootFor(roomType)
        emitAll(
            db.collection(collectionRoot).document(roomId)
                .collection("messages").document(messageId)
                .collection("reactions")
                .snapshots()
                .map { snap ->
                    val records = snap.toObjects(MessageReaction::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    aggregateReactionRecords(records)
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    emit(emptyMap())
                }
        )
    }

    suspend fun toggleReaction(
        roomType: String,
        roomId: String,
        messageId: String,
        currentAggregatedReactions: Map<String, List<String>>,
        emoji: String,
        sessionId: String? = null
    ): Result<Unit> {
        val collectionRoot = collectionRootFor(roomType)
        val reactionBasePath = "$collectionRoot/$roomId/messages/$messageId/reactions"
        var targetPath = reactionBasePath
        return try {
            val uid = requireUserId()
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            val reactionRef = db.collection(collectionRoot).document(roomId)
                .collection("messages").document(messageId)
                .collection("reactions").document(uid)
            targetPath = reactionRef.path

            val snap = reactionRef.get().await()
            val existingEmojis = if (snap.exists()) {
                snap.toObject(MessageReaction::class.java)?.emojis.orEmpty()
            } else {
                emptyList()
            }

            val updatedEmojis = computeUpdatedUserReactionEmojis(
                currentUserEmojis = existingEmojis,
                allMessageReactions = currentAggregatedReactions,
                emoji = emoji
            ).getOrElse { return Result.failure(it) }

            if (updatedEmojis.isEmpty()) {
                if (snap.exists()) {
                    reactionRef.delete().await()
                }
            } else {
                reactionRef.set(
                    mapOf(
                        "uid" to uid,
                        "emojis" to updatedEmojis,
                        "sessionId" to activeSessionId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, targetPath)
            Result.failure(e)
        }
    }

    internal companion object {
        fun aggregateReactionRecords(records: List<MessageReaction>): Map<String, List<String>> {
            val grouped = linkedMapOf<String, MutableList<String>>()
            records.forEach { rec ->
                val userId = rec.uid.ifBlank { rec.id }
                if (userId.isNotBlank()) {
                    rec.emojis.distinct().forEach { emoji ->
                        if (emoji.isNotBlank()) {
                            grouped.getOrPut(emoji) { mutableListOf() }.add(userId)
                        }
                    }
                }
            }
            return grouped
        }

        fun computeUpdatedUserReactionEmojis(
            currentUserEmojis: List<String>,
            allMessageReactions: Map<String, List<String>>,
            emoji: String,
            maxTypes: Int = 20
        ): Result<List<String>> {
            val cleanedEmoji = emoji.trim().take(16)
            if (cleanedEmoji.isEmpty()) {
                return Result.failure(IllegalArgumentException("Reaction emoji cannot be empty."))
            }
            val updated = currentUserEmojis.distinct().toMutableList()
            if (cleanedEmoji in updated) {
                updated.remove(cleanedEmoji)
            } else {
                if (cleanedEmoji !in allMessageReactions.keys && allMessageReactions.size >= maxTypes) {
                    return Result.failure(IllegalStateException("Reaction type limit ($maxTypes) reached."))
                }
                if (updated.size >= maxTypes) {
                    return Result.failure(IllegalStateException("Reaction type limit ($maxTypes) reached."))
                }
                updated.add(cleanedEmoji)
            }
            return Result.success(updated)
        }

        fun computeUpdatedReactions(
            currentReactions: Map<String, List<String>>,
            uid: String,
            emoji: String,
            maxTypes: Int = 20
        ): Result<Map<String, List<String>>> {
            val updatedMap = currentReactions.mapValues { it.value.toMutableList() }.toMutableMap()
            val existingList = updatedMap[emoji]
            if (existingList == null && updatedMap.size >= maxTypes) {
                return Result.failure(IllegalStateException("Reaction type limit ($maxTypes) reached."))
            }
            val list = updatedMap.getOrPut(emoji) { mutableListOf() }
            if (uid in list) {
                list.remove(uid)
                if (list.isEmpty()) updatedMap.remove(emoji)
            } else {
                list.add(uid)
            }
            return Result.success(updatedMap)
        }
    }

    suspend fun markMessagesSeen(
        roomType: String,
        roomId: String,
        messages: List<ChatMessage>,
        sessionId: String? = null
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val activeSessionId = sessionId?.takeIf { it.isNotBlank() } ?: return Result.success(Unit)
        val collectionRoot = collectionRootFor(roomType)
        return try {
            val unseen = messages.filter { it.senderUid != uid && uid !in it.seenBy && it.seenBy.size < 100 }.takeLast(10)
            if (unseen.isEmpty()) return Result.success(Unit)
            val batch = db.batch()
            unseen.forEach { msg ->
                val ref = db.collection(collectionRoot).document(roomId).collection("messages").document(msg.id)
                batch.update(
                    ref,
                    mapOf(
                        "seenBy" to FieldValue.arrayUnion(uid),
                        "sessionId" to activeSessionId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "$collectionRoot/$roomId/messages")
            Result.failure(e)
        }
    }

    suspend fun markRoomRead(uid: String, roomId: String): Result<Unit> {
        val path = "users/$uid/read_states/$roomId"
        return try {
            val activeUid = requireUserId()
            check(activeUid == uid)
            val ref = db.collection("users").document(uid).collection("read_states").document(roomId)
            ref.set(
                mapOf(
                    "roomId" to roomId,
                    "lastReadAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun setTypingStatus(
        channelId: String,
        uid: String,
        name: String,
        active: Boolean,
        sessionId: String? = null
    ) {
        val path = "channels/$channelId/typing/$uid"
        try {
            val sid = sessionId?.takeIf { it.isNotBlank() } ?: return
            if (auth.currentUser?.uid != uid) return
            db.collection("channels").document(channelId)
                .collection("typing").document(uid)
                .set(
                    mapOf(
                        "uid" to uid,
                        "name" to name.ifBlank { "Student" }.take(60),
                        "active" to active,
                        "sessionId" to sid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
        }
    }

    suspend fun setDmTypingStatus(
        dmId: String,
        participantUids: List<String>,
        uid: String,
        name: String,
        active: Boolean,
        sessionId: String? = null
    ) {
        val path = "dm_threads/$dmId/typing/$uid"
        try {
            val sid = sessionId?.takeIf { it.isNotBlank() } ?: return
            if (auth.currentUser?.uid != uid || participantUids.size != 2) return
            val threadRef = db.collection("dm_threads").document(dmId)
            if (!threadRef.get().await().exists()) return
            threadRef.collection("typing").document(uid)
                .set(
                    mapOf(
                        "uid" to uid,
                        "name" to name.ifBlank { "Student" }.take(60),
                        "active" to active,
                        "participantUids" to participantUids,
                        "sessionId" to sid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
        }
    }

    suspend fun setGroupTypingStatus(
        groupId: String,
        uid: String,
        name: String,
        active: Boolean,
        sessionId: String? = null
    ) {
        val path = "group_chats/$groupId/typing/$uid"
        try {
            val sid = sessionId?.takeIf { it.isNotBlank() } ?: return
            if (auth.currentUser?.uid != uid) return
            val groupRef = db.collection("group_chats").document(groupId)
            val snap = groupRef.get().await()
            if (!snap.exists()) return
            val members = (snap.get("memberUids") as? List<*>).orEmpty().filterIsInstance<String>()
            if (uid !in members || members.size !in 1..MAX_GROUP_MEMBERS) return
            groupRef.collection("typing").document(uid)
                .set(
                    mapOf(
                        "uid" to uid,
                        "name" to name.ifBlank { "Student" }.take(60),
                        "active" to active,
                        "participantUids" to members,
                        "sessionId" to sid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
        }
    }

    suspend fun updateFullUserProfile(
        uid: String,
        name: String,
        bio: String,
        classYear: String,
        major: String,
        studyGroup: String,
        availability: UserAvailability,
        availabilityNote: String,
        picture: String
    ): Result<Unit> {
        val path = "users/$uid"
        return try {
            val activeUid = requireUserId()
            check(activeUid == uid) { "Cannot edit another user's profile." }
            val cleanName = name.trim()
            require(cleanName.length in 2..60) { "Display name must be between 2 and 60 characters." }
            require(picture.length <= 300_000) { "Avatar image is too large." }

            val legacyStatus = when (availability) {
                UserAvailability.STUDYING -> UserStatus.STUDYING.raw
                UserAvailability.BUSY -> UserStatus.AWAY.raw
                UserAvailability.AVAILABLE -> UserStatus.ONLINE.raw
            }

            db.collection("users").document(uid).update(
                mapOf(
                    "name" to cleanName,
                    "bio" to bio.trim().take(240),
                    "classYear" to classYear.trim().take(32),
                    "major" to major.trim().take(80),
                    "studyGroup" to studyGroup.trim().take(80),
                    "availability" to availability.raw,
                    "availabilityNote" to availabilityNote.trim().take(80),
                    "status" to legacyStatus,
                    "picture" to picture,
                    "lastSeen" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteOwnMessage(roomType: String, roomId: String, messageId: String): Result<Unit> {
        val collectionRoot = collectionRootFor(roomType)
        val docRef = db.collection(collectionRoot).document(roomId).collection("messages").document(messageId)
        return try {
            requireUserId()
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            Result.failure(e)
        }
    }

    // --- NOTIFICATION CENTER INBOX ---
    fun observeNotifications(uid: String): Flow<List<NotificationItem>> = flow {
        val activeUid = auth.currentUser?.uid
        if (activeUid == null || activeUid != uid) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$uid/notifications"
        emitAll(
            db.collection("users").document(uid).collection("notifications")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(80)
                .snapshots()
                .map { snap ->
                    snap.toObjects(NotificationItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    suspend fun recordNotificationIfNew(
        uid: String,
        notificationId: String,
        category: NotificationCategory,
        title: String,
        body: String,
        deepLinkType: String,
        deepLinkRoomId: String
    ) {
        try {
            if (auth.currentUser?.uid != uid) return
            val safeId = notificationId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(128)
            if (safeId.isBlank()) return
            val ref = db.collection("users").document(uid).collection("notifications").document(safeId)
            if (!ref.get().await().exists()) {
                ref.set(
                    mapOf(
                        "uid" to uid,
                        "category" to category.raw,
                        "title" to title.trim().ifBlank { "CampusConnect" }.take(120),
                        "body" to body.trim().ifBlank { "New activity" }.take(300),
                        "deepLinkType" to deepLinkType,
                        "deepLinkRoomId" to deepLinkRoomId.take(128),
                        "read" to false,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        } catch (_: Exception) {
        }
    }

    suspend fun markNotificationRead(uid: String, notificationId: String) {
        try {
            if (auth.currentUser?.uid != uid) return
            db.collection("users").document(uid).collection("notifications").document(notificationId)
                .update(
                    mapOf(
                        "read" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (_: Exception) {
        }
    }

    suspend fun markAllNotificationsRead(uid: String, items: List<NotificationItem>) {
        try {
            if (auth.currentUser?.uid != uid) return
            val unread = items.filter { !it.read }
            if (unread.isEmpty()) return
            unread.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { n ->
                    val ref = db.collection("users").document(uid).collection("notifications").document(n.id)
                    batch.update(ref, mapOf("read" to true, "updatedAt" to FieldValue.serverTimestamp()))
                }
                batch.commit().await()
            }
        } catch (_: Exception) {
        }
    }

    suspend fun clearNotifications(uid: String, items: List<NotificationItem>) {
        try {
            if (auth.currentUser?.uid != uid) return
            items.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { n ->
                    val ref = db.collection("users").document(uid).collection("notifications").document(n.id)
                    batch.delete(ref)
                }
                batch.commit().await()
            }
        } catch (_: Exception) {
        }
    }

    // --- GLOBAL CLASSIC ARCADE LEADERBOARD ---
    fun observeArcadeLeaderboard(gameKey: String): Flow<List<ArcadeScoreEntry>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            emit(emptyList())
            return@flow
        }
        val path = "arcade_scores"
        emitAll(
            db.collection(path)
                .whereEqualTo("campusScope", CAMPUS_SCOPE_DEFAULT)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ArcadeScoreEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.gameKey == gameKey }
                        .sortedByDescending { it.score }
                        .take(10)
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    suspend fun submitArcadeScore(
        uid: String,
        playerName: String,
        playerPicture: String,
        gameKey: String,
        score: Int,
        durationMs: Long,
        sessionId: String
    ): Result<Boolean> {
        val scoreId = "${gameKey}_$uid"
        val docRef = db.collection("arcade_scores").document(scoreId)
        return try {
            val activeUid = requireUserId()
            check(activeUid == uid)
            if (!ArcadeValidation.isPlausibleRun(gameKey, score, durationMs)) {
                return Result.failure(IllegalArgumentException("Score run outside plausible bounds."))
            }
            val snap = docRef.get().await()
            val payload = mapOf(
                "uid" to uid,
                "playerName" to playerName.ifBlank { "Student" }.take(60),
                "playerPicture" to playerPicture.take(300_000),
                "gameKey" to gameKey,
                "score" to score,
                "durationMs" to durationMs,
                "campusScope" to CAMPUS_SCOPE_DEFAULT,
                "sessionId" to sessionId,
                "achievedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!snap.exists()) {
                docRef.set(payload).await()
                Result.success(true)
            } else {
                val prev = snap.getLong("score")?.toInt() ?: 0
                if (score > prev) {
                    docRef.update(payload).await()
                    Result.success(true)
                } else {
                    Result.success(false)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    private fun <T> Flow<T>.handleFlowError(
        op: OperationType,
        path: String,
        expectedUid: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        // During sign-out or account switch, auth.currentUser changes immediately while active
        // listeners tear down; suppress expected PERMISSION_DENIED errors cleanly.
        if (auth.currentUser?.uid != expectedUid) {
            return@catch
        }
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null) {
            handleFirestoreError(exceptionToLog, op, path)
        }
        throw error
    }
}
