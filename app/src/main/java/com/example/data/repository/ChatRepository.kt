package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firestore.OperationType
import com.example.data.firestore.handleFirestoreError
import com.example.data.model.BroadcastAnnouncement
import com.example.data.model.CAMPUS_SCOPE_DEFAULT
import com.example.data.model.Channel
import com.example.data.model.ChatMessage
import com.example.data.model.DEFAULT_CAMPUS_CHANNELS
import com.example.data.model.DmThread
import com.example.data.model.OWNER_ADMIN_EMAIL
import com.example.data.model.ReadState
import com.example.data.model.TypingStatus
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
import com.google.firebase.firestore.snapshots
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
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    suspend fun ensureSignedInUserSynced(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val userPath = "users/$uid"
        return try {
            val isOwnerEmail = user.isEmailVerified && user.email == OWNER_ADMIN_EMAIL
            val userDocRef = db.collection("users").document(uid)
            val snapshot = userDocRef.get().await()

            val rawName = (user.displayName?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore("@")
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
                if (isOwnerEmail && existingRole != UserRole.ADMIN.raw) {
                    updates["role"] = UserRole.ADMIN.raw
                }
                userDocRef.update(updates).await()
            }

            // Isolated private PII email document
            val email = (user.email ?: "").take(160)
            val privateRef = userDocRef.collection("private").document("info")
            val privateSnap = privateRef.get().await()
            if (!privateSnap.exists()) {
                privateRef.set(
                    mapOf(
                        "uid" to uid,
                        "email" to email,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else if (privateSnap.getString("email") != email) {
                privateRef.update(
                    mapOf(
                        "email" to email,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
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
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, userPath)
            Result.failure(e)
        }
    }

    private suspend fun seedDefaultChannelsIfMissing(uid: String) {
        val existingSnap = db.collection("channels")
            .whereEqualTo("campusScope", CAMPUS_SCOPE_DEFAULT)
            .get()
            .await()
        val existingIds = existingSnap.documents.map { it.id }.toSet()
        for ((slug, icon, topic) in DEFAULT_CAMPUS_CHANNELS) {
            if (slug !in existingIds) {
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
            }
        }
    }

    fun observeCurrentUser(uid: String): Flow<UserProfile?> = flow {
        val activeUid = requireUserId()
        check(activeUid == uid) { "Authenticated UID mismatch." }
        val docRef = db.collection("users").document(uid)
        emitAll(
            docRef.snapshots()
                .map { it.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .handleFlowError(OperationType.GET, docRef.path, uid)
        )
    }

    fun observeChannels(): Flow<List<Channel>> = flow {
        val uid = requireUserId()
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
        val uid = requireUserId()
        val path = "users"
        emitAll(
            db.collection(path)
                .whereEqualTo("campusScope", CAMPUS_SCOPE_DEFAULT)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(
                            compareBy<UserProfile> {
                                when (it.parsedStatus) {
                                    UserStatus.ONLINE -> 0
                                    UserStatus.STUDYING -> 1
                                    UserStatus.AWAY -> 2
                                }
                            }.thenBy { it.name.lowercase() }
                        )
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    fun observeDmThreads(uid: String): Flow<List<DmThread>> = flow {
        val activeUid = requireUserId()
        check(activeUid == uid) { "Authenticated UID mismatch." }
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

    fun observeReadStates(uid: String): Flow<Map<String, ReadState>> = flow {
        val activeUid = requireUserId()
        check(activeUid == uid) { "Authenticated UID mismatch." }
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
        val uid = requireUserId()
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
                        firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    ) {
                        // Missing broadcast doc evaluates as no active announcement
                        emit(null)
                    } else {
                        if (firestoreError == null && error is CancellationException) throw error
                        val ex = firestoreError ?: (error as? Exception)
                        if (ex != null && auth.currentUser?.uid == uid) {
                            handleFirestoreError(ex, OperationType.GET, docRef.path)
                        }
                        throw error
                    }
                }
        )
    }

    fun observeChannelMessages(channelId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        val path = "channels/$channelId/messages"
        emitAll(
            db.collection("channels").document(channelId).collection("messages")
                .whereEqualTo("roomType", "channel")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                        .takeLast(150)
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    fun observeDmMessages(dmId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        val path = "dm_threads/$dmId/messages"
        emitAll(
            db.collection("dm_threads").document(dmId).collection("messages")
                .whereArrayContains("participantUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                        .takeLast(150)
                }
                .handleFlowError(OperationType.LIST, path, uid)
        )
    }

    fun observeChannelTyping(channelId: String): Flow<List<TypingStatus>> = flow {
        val uid = requireUserId()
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

    suspend fun sendChannelMessage(
        channelId: String,
        sender: UserProfile,
        content: String,
        imageDataUri: String?
    ): Result<Unit> {
        val path = "channels/$channelId/messages"
        return try {
            val uid = requireUserId()
            check(uid == sender.uid) { "Sender UID mismatch." }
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
                put("senderPicture", sender.picture.take(300_000))
                put("senderRole", sender.role)
                put("content", trimmed)
                if (imageDataUri != null) put("image", imageDataUri)
                put("pinned", false)
                put("reactions", emptyMap<String, List<String>>())
                put("seenBy", listOf(uid))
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
        imageDataUri: String?
    ): Result<String> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val dmId = buildDmRoomId(uid, peerUid)
        val path = "dm_threads/$dmId/messages"
        return try {
            val trimmed = content.trim().take(2000)
            require(trimmed.isNotEmpty() || !imageDataUri.isNullOrEmpty()) { "Message cannot be empty." }
            require(peerUid != uid) { "Cannot send DM to yourself." }
            if (imageDataUri != null) {
                require(imageDataUri.length <= 550_000) { "Attached photo exceeds size limit." }
            }

            val participants = listOf(uid, peerUid).sorted()
            val preview = if (trimmed.isNotEmpty()) trimmed.take(120) else "📷 Sent a photo"
            val threadRef = db.collection("dm_threads").document(dmId)
            val threadSnap = threadRef.get().await()
            if (!threadSnap.exists()) {
                threadRef.set(
                    mapOf(
                        "participantUids" to participants,
                        "lastMessagePreview" to preview,
                        "lastSenderUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                threadRef.update(
                    mapOf(
                        "lastMessagePreview" to preview,
                        "lastSenderUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            val msgRef = threadRef.collection("messages").document()
            val payload: Map<String, Any> = buildMap {
                put("roomId", dmId)
                put("roomType", "dm")
                put("senderUid", uid)
                put("senderName", sender.name.ifBlank { "Student" }.take(60))
                put("senderPicture", sender.picture.take(300_000))
                put("senderRole", sender.role)
                put("content", trimmed)
                if (imageDataUri != null) put("image", imageDataUri)
                put("pinned", false)
                put("reactions", emptyMap<String, List<String>>())
                put("seenBy", listOf(uid))
                put("participantUids", participants)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }

            msgRef.set(payload).await()
            markRoomRead(uid, dmId)
            Result.success(dmId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleReaction(
        roomType: String,
        roomId: String,
        message: ChatMessage,
        emoji: String
    ): Result<Unit> {
        val collectionRoot = if (roomType == "dm") "dm_threads" else "channels"
        val docRef = db.collection(collectionRoot).document(roomId)
            .collection("messages").document(message.id)
        return try {
            val uid = requireUserId()
            val updatedMap = message.reactions.mapValues { it.value.toMutableList() }.toMutableMap()
            val list = updatedMap.getOrPut(emoji) { mutableListOf() }
            if (uid in list) {
                list.remove(uid)
                if (list.isEmpty()) updatedMap.remove(emoji)
            } else if (updatedMap.size < 20 || emoji in updatedMap) {
                list.add(uid)
            }
            docRef.update(
                mapOf(
                    "reactions" to updatedMap,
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

    suspend fun markMessagesSeen(roomType: String, roomId: String, messages: List<ChatMessage>): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val collectionRoot = if (roomType == "dm") "dm_threads" else "channels"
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

    suspend fun setTypingStatus(channelId: String, uid: String, name: String, active: Boolean) {
        val path = "channels/$channelId/typing/$uid"
        try {
            if (auth.currentUser?.uid != uid) return
            db.collection("channels").document(channelId)
                .collection("typing").document(uid)
                .set(
                    mapOf(
                        "uid" to uid,
                        "name" to name.ifBlank { "Student" }.take(60),
                        "active" to active,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
        }
    }

    suspend fun updateUserProfile(
        uid: String,
        name: String,
        status: UserStatus,
        picture: String
    ): Result<Unit> {
        val path = "users/$uid"
        return try {
            val activeUid = requireUserId()
            check(activeUid == uid) { "Cannot edit another user's profile." }
            val cleanName = name.trim()
            require(cleanName.length in 2..60) { "Display name must be between 2 and 60 characters." }
            require(picture.length <= 300_000) { "Avatar image is too large." }

            db.collection("users").document(uid).update(
                mapOf(
                    "name" to cleanName,
                    "status" to status.raw,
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
        val collectionRoot = if (roomType == "dm") "dm_threads" else "channels"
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

    private fun <T> Flow<T>.handleFlowError(
        op: OperationType,
        path: String,
        expectedUid: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
        throw error
    }
}
