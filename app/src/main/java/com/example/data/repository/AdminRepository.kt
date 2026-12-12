package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firestore.OperationType
import com.example.data.firestore.handleFirestoreError
import com.example.data.model.AuditLog
import com.example.data.model.BroadcastPriority
import com.example.data.model.CAMPUS_SCOPE_DEFAULT
import com.example.data.model.Channel
import com.example.data.model.UserRole
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class AdminRepository(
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
            ?: throw IllegalStateException("Staff must be signed in before moderating.")
    }

    fun observeAuditLogs(currentUid: String, isOwnerAdmin: Boolean): Flow<List<AuditLog>> = flow {
        val uid = auth.currentUser?.uid
        if (uid == null || uid != currentUid) {
            emit(emptyList())
            return@flow
        }
        val baseQuery = if (isOwnerAdmin) {
            db.collection("audit_logs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
        } else {
            db.collection("audit_logs")
                .whereArrayContains("authorizedStaffUids", uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
        }
        emitAll(
            baseQuery.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(AuditLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid != uid) {
                        emit(emptyList())
                    } else {
                        val ex = firestoreError ?: (error as? Exception)
                        if (ex != null) {
                            handleFirestoreError(ex, OperationType.LIST, "audit_logs")
                        }
                        throw error
                    }
                }
        )
    }

    private suspend fun writeAuditLog(
        action: String,
        targetName: String,
        details: String,
        actorUid: String,
        actorName: String,
        staffUids: List<String>
    ) {
        val visibleStaff = (staffUids + actorUid).distinct().take(25)
        db.collection("audit_logs").document().set(
            mapOf(
                "action" to action.take(80),
                "targetName" to targetName.take(120),
                "details" to details.take(300),
                "actorUid" to actorUid,
                "actorName" to actorName.ifBlank { "Staff" }.take(60),
                "authorizedStaffUids" to visibleStaff,
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun updateMemberRole(
        actorUid: String,
        actorName: String,
        targetUid: String,
        targetName: String,
        newRole: UserRole,
        staffUids: List<String>
    ): Result<Unit> {
        val path = "users/$targetUid"
        return try {
            val uid = requireUserId()
            check(uid == actorUid)
            require(targetUid != actorUid) { "Cannot change your own staff role." }

            val batch = db.batch()
            val userRef = db.collection("users").document(targetUid)
            batch.update(
                userRef,
                mapOf(
                    "role" to newRole.raw,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val adminRef = db.collection("admins").document(targetUid)
            if (newRole == UserRole.STUDENT) {
                batch.delete(adminRef)
            } else {
                val existingAdmin = adminRef.get().await()
                if (!existingAdmin.exists()) {
                    batch.set(
                        adminRef,
                        mapOf(
                            "uid" to targetUid,
                            "role" to newRole.raw,
                            "assignedBy" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    batch.update(
                        adminRef,
                        mapOf(
                            "role" to newRole.raw,
                            "assignedBy" to uid,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            batch.commit().await()
            writeAuditLog("Role Updated", targetName, "Role changed to ${newRole.label}", uid, actorName, staffUids)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleMemberMute(
        actorUid: String,
        actorName: String,
        targetUid: String,
        targetName: String,
        muted: Boolean,
        staffUids: List<String>
    ): Result<Unit> {
        val path = "users/$targetUid"
        return try {
            val uid = requireUserId()
            check(uid == actorUid)
            require(targetUid != actorUid) { "Cannot mute or unmute your own account." }
            db.collection("users").document(targetUid).update(
                mapOf(
                    "muted" to muted,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditLog(
                if (muted) "Muted Member" else "Unmuted Member",
                targetName,
                if (muted) "Member muted across campus channels" else "Mute lifted",
                uid,
                actorName,
                staffUids
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleMemberBan(
        actorUid: String,
        actorName: String,
        targetUid: String,
        targetName: String,
        banned: Boolean,
        staffUids: List<String>
    ): Result<Unit> {
        val path = "users/$targetUid"
        return try {
            val uid = requireUserId()
            check(uid == actorUid)
            require(targetUid != actorUid) { "Cannot ban or unban your own account." }
            db.collection("users").document(targetUid).update(
                mapOf(
                    "banned" to banned,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditLog(
                if (banned) "Banned Member" else "Unbanned Member",
                targetName,
                if (banned) "Member suspended from CampusConnect" else "Suspension lifted",
                uid,
                actorName,
                staffUids
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun createChannel(
        actorUid: String,
        actorName: String,
        rawSlug: String,
        topic: String,
        icon: String,
        staffUids: List<String>
    ): Result<Unit> {
        val slug = rawSlug.trim().lowercase()
            .replace(Regex("[^a-z0-9\\-]"), "-")
            .replace(Regex("-+"), "-")
            .trim('-')
            .take(40)
        val path = "channels/$slug"
        var currentOp = OperationType.GET
        return try {
            val uid = requireUserId()
            require(slug.length >= 2) { "Channel name must be at least 2 characters." }
            val cleanTopic = topic.trim().take(180)
            val cleanIcon = icon.trim().ifBlank { "#" }.take(16)
            val ref = db.collection("channels").document(slug)
            require(!ref.get().await().exists()) { "Channel #$slug already exists." }
            currentOp = OperationType.CREATE
            ref.set(
                mapOf(
                    "slug" to slug,
                    "name" to slug,
                    "topic" to cleanTopic,
                    "icon" to cleanIcon,
                    "locked" to false,
                    "campusScope" to CAMPUS_SCOPE_DEFAULT,
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditLog("Created Channel", "#$slug", cleanTopic, uid, actorName, staffUids)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, currentOp, path)
            Result.failure(e)
        }
    }

    suspend fun updateChannel(
        actorUid: String,
        actorName: String,
        channel: Channel,
        newTopic: String,
        locked: Boolean,
        staffUids: List<String>
    ): Result<Unit> {
        val path = "channels/${channel.slug}"
        return try {
            val uid = requireUserId()
            db.collection("channels").document(channel.slug).update(
                mapOf(
                    "name" to channel.name,
                    "topic" to newTopic.trim().take(180),
                    "icon" to channel.icon,
                    "locked" to locked,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditLog(
                if (locked != channel.locked) (if (locked) "Locked Channel" else "Unlocked Channel") else "Updated Channel Topic",
                "#${channel.slug}",
                "locked=$locked",
                uid,
                actorName,
                staffUids
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private suspend fun deleteChannelMessagesPaginated(channelId: String): Int {
        var totalDeleted = 0
        val messagesRef = db.collection("channels").document(channelId).collection("messages")
        while (true) {
            val page = messagesRef
                .whereEqualTo("roomType", "channel")
                .limit(400)
                .get()
                .await()
            if (page.isEmpty) break
            val batch = db.batch()
            page.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
            totalDeleted += page.size()
            if (page.size() < 400) break
        }
        return totalDeleted
    }

    private suspend fun clearActiveTypingInChannel(channelId: String) {
        val typingRef = db.collection("channels").document(channelId).collection("typing")
        while (true) {
            val page = typingRef.whereEqualTo("active", true).limit(400).get().await()
            if (page.isEmpty) break
            val batch = db.batch()
            page.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
            if (page.size() < 400) break
        }
    }

    suspend fun deleteChannel(
        actorUid: String,
        actorName: String,
        channelId: String,
        staffUids: List<String>
    ): Result<Unit> {
        val path = "channels/$channelId"
        return try {
            val uid = requireUserId()
            require(channelId != "general") { "Cannot delete #general channel." }
            val deletedMsgs = deleteChannelMessagesPaginated(channelId)
            clearActiveTypingInChannel(channelId)
            db.collection("channels").document(channelId).delete().await()
            writeAuditLog("Deleted Channel", "#$channelId", "Channel removed ($deletedMsgs messages cleaned)", uid, actorName, staffUids)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun purgeChannelMessages(
        actorUid: String,
        actorName: String,
        channelId: String,
        staffUids: List<String>
    ): Result<Int> {
        val path = "channels/$channelId/messages"
        return try {
            val uid = requireUserId()
            val count = deleteChannelMessagesPaginated(channelId)
            clearActiveTypingInChannel(channelId)
            writeAuditLog("Purged Channel", "#$channelId", "Deleted $count messages", uid, actorName, staffUids)
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleAllChannelsLockdown(
        actorUid: String,
        actorName: String,
        channels: List<Channel>,
        lockAll: Boolean,
        staffUids: List<String>
    ): Result<Unit> {
        val path = "channels"
        return try {
            val uid = requireUserId()
            val batch = db.batch()
            channels.forEach { ch ->
                batch.update(
                    db.collection("channels").document(ch.slug),
                    mapOf(
                        "locked" to lockAll,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            writeAuditLog(
                if (lockAll) "Global Lockdown" else "Unlocked Campus",
                "${channels.size} channels",
                if (lockAll) "All channels set to read-only" else "All channels reopened",
                uid,
                actorName,
                staffUids
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun togglePinMessage(
        actorUid: String,
        actorName: String,
        channelId: String,
        messageId: String,
        pinned: Boolean,
        staffUids: List<String>,
        sessionId: String? = null
    ): Result<Unit> {
        val path = "channels/$channelId/messages/$messageId"
        return try {
            val uid = requireUserId()
            val activeSessionId = sessionId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Active device session required.")
            db.collection("channels").document(channelId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "pinned" to pinned,
                        "sessionId" to activeSessionId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            writeAuditLog(
                if (pinned) "Pinned Message" else "Unpinned Message",
                "#$channelId",
                "Message $messageId",
                uid,
                actorName,
                staffUids
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteModeratedMessage(
        actorUid: String,
        actorName: String,
        channelId: String,
        messageId: String,
        staffUids: List<String>
    ): Result<Unit> {
        val path = "channels/$channelId/messages/$messageId"
        return try {
            val uid = requireUserId()
            db.collection("channels").document(channelId)
                .collection("messages").document(messageId)
                .delete().await()
            writeAuditLog("Deleted Message", "#$channelId", "Removed message $messageId", uid, actorName, staffUids)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun publishBroadcast(
        actorUid: String,
        actorName: String,
        title: String,
        message: String,
        priority: BroadcastPriority,
        staffUids: List<String>
    ): Result<Unit> {
        val path = "broadcasts/active"
        var currentOp = OperationType.GET
        return try {
            val uid = requireUserId()
            val cleanMsg = message.trim().take(500)
            require(cleanMsg.isNotEmpty()) { "Announcement message cannot be empty." }
            val cleanTitle = title.trim().take(120)
            val ref = db.collection("broadcasts").document("active")
            val snap = ref.get().await()
            if (!snap.exists()) {
                currentOp = OperationType.CREATE
                ref.set(
                    mapOf(
                        "title" to cleanTitle,
                        "message" to cleanMsg,
                        "priority" to priority.raw,
                        "active" to true,
                        "campusScope" to CAMPUS_SCOPE_DEFAULT,
                        "updatedByUid" to uid,
                        "updatedByName" to actorName.ifBlank { "Staff" }.take(60),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                currentOp = OperationType.UPDATE
                ref.update(
                    mapOf(
                        "title" to cleanTitle,
                        "message" to cleanMsg,
                        "priority" to priority.raw,
                        "active" to true,
                        "updatedByUid" to uid,
                        "updatedByName" to actorName.ifBlank { "Staff" }.take(60),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            writeAuditLog("Published Broadcast", cleanTitle.ifBlank { "Announcement" }, cleanMsg.take(120), uid, actorName, staffUids)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, currentOp, path)
            Result.failure(e)
        }
    }

    suspend fun clearBroadcast(
        actorUid: String,
        actorName: String,
        staffUids: List<String>
    ): Result<Unit> {
        val path = "broadcasts/active"
        return try {
            val uid = requireUserId()
            db.collection("broadcasts").document("active").delete().await()
            writeAuditLog("Cleared Broadcast", "Campus Banner", "Removed active announcement", uid, actorName, staffUids)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
