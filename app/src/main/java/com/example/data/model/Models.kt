package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

const val CAMPUS_SCOPE_DEFAULT = "campus_default"
const val OWNER_ADMIN_EMAIL = "sianbirmaken.svkm@gmail.com"
const val INACTIVE_IDLE_THRESHOLD_MS = 90_000L
const val STALE_CONNECTION_THRESHOLD_MS = 180_000L

enum class UserStatus(val raw: String, val label: String) {
    ONLINE("online", "Online"),
    STUDYING("studying", "Studying"),
    AWAY("away", "Away");

    companion object {
        fun fromRaw(raw: String?): UserStatus =
            entries.firstOrNull { it.raw == raw } ?: ONLINE
    }
}

enum class PresenceState(val raw: String, val label: String) {
    ONLINE("online", "Online"),
    INACTIVE("inactive", "Inactive"),
    AWAY("away", "Away"),
    OFFLINE("offline", "Offline");

    companion object {
        fun fromRaw(raw: String?): PresenceState =
            entries.firstOrNull { it.raw == raw } ?: OFFLINE
    }
}

enum class UserAvailability(val raw: String, val label: String, val emoji: String) {
    AVAILABLE("available", "Available", "✨"),
    STUDYING("studying", "Studying", "📚"),
    BUSY("busy", "Busy", "🔕");

    companion object {
        fun fromRaw(raw: String?): UserAvailability =
            entries.firstOrNull { it.raw == raw } ?: AVAILABLE
    }
}

enum class UserRole(val raw: String, val label: String) {
    STUDENT("student", "Student"),
    MODERATOR("moderator", "Mod"),
    ADMIN("admin", "Admin");

    val isStaff: Boolean
        get() = this == MODERATOR || this == ADMIN

    companion object {
        fun fromRaw(raw: String?): UserRole =
            entries.firstOrNull { it.raw == raw } ?: STUDENT
    }
}

enum class BroadcastPriority(val raw: String, val label: String) {
    INFO("info", "Info"),
    WARNING("warning", "Warning"),
    URGENT("urgent", "Urgent"),
    CELEBRATION("celebration", "Celebration");

    companion object {
        fun fromRaw(raw: String?): BroadcastPriority =
            entries.firstOrNull { it.raw == raw } ?: INFO
    }
}

enum class NotificationCategory(val raw: String, val label: String) {
    MESSAGE("message", "Channels"),
    DM("dm", "Direct Messages"),
    GROUP("group", "Private Groups"),
    BROADCAST("broadcast", "Broadcasts"),
    ARCADE("arcade", "Arcade"),
    SECURITY("security", "Security");

    companion object {
        fun fromRaw(raw: String?): NotificationCategory =
            entries.firstOrNull { it.raw == raw } ?: MESSAGE
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val name: String = "Student",
    val picture: String = "",
    val status: String = UserStatus.ONLINE.raw,
    val role: String = UserRole.STUDENT.raw,
    val muted: Boolean = false,
    val banned: Boolean = false,
    val campusScope: String = CAMPUS_SCOPE_DEFAULT,
    val bio: String = "",
    val classYear: String = "",
    val major: String = "",
    val studyGroup: String = "",
    val availability: String = UserAvailability.AVAILABLE.raw,
    val availabilityNote: String = "",
    @ServerTimestamp val lastSeen: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: UserStatus get() = UserStatus.fromRaw(status)
    val parsedRole: UserRole get() = UserRole.fromRaw(role)
    val parsedAvailability: UserAvailability get() = UserAvailability.fromRaw(availability)
}

@Keep
@IgnoreExtraProperties
data class UserPrivateInfo(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val phoneVerified: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserPrivacyPreferences(
    @DocumentId val id: String = "",
    val uid: String = "",
    val showOnlineStatus: Boolean = true,
    val showLastSeen: Boolean = true,
    val allowDmFromClassmates: Boolean = true,
    val notifyInactiveChannels: Boolean = true,
    val notifyDirectMessages: Boolean = true,
    val notifyBroadcasts: Boolean = true,
    val notifyArcade: Boolean = true,
    val notifySecurity: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PresenceRecord(
    @DocumentId val id: String = "",
    val uid: String = "",
    val campusScope: String = CAMPUS_SCOPE_DEFAULT,
    val state: String = PresenceState.OFFLINE.raw,
    val availability: String = UserAvailability.AVAILABLE.raw,
    val visibility: String = "campus",
    val activeConnectionCount: Int = 0,
    val sessionId: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedState: PresenceState get() = PresenceState.fromRaw(state)
    val parsedAvailability: UserAvailability get() = UserAvailability.fromRaw(availability)
    val isHidden: Boolean get() = visibility == "hidden"
}

@Keep
@IgnoreExtraProperties
data class PresenceConnection(
    @DocumentId val id: String = "",
    val sessionId: String = "",
    val uid: String = "",
    val state: String = PresenceState.ONLINE.raw,
    @ServerTimestamp val lastHeartbeatAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LastSeenRecord(
    @DocumentId val id: String = "",
    val uid: String = "",
    val campusScope: String = CAMPUS_SCOPE_DEFAULT,
    val visibleToCampus: Boolean = true,
    @ServerTimestamp val lastActiveAt: Timestamp? = null,
    val sessionId: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DeviceSession(
    @DocumentId val id: String = "",
    val sessionId: String = "",
    val uid: String = "",
    val deviceName: String = "",
    val platform: String = "android",
    val appVersion: String = "2.0",
    val fcmToken: String = "",
    val revoked: Boolean = false,
    val revokedAt: Timestamp? = null,
    val revokeAllAuthTokens: Boolean = false,
    @ServerTimestamp val lastActiveAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DmPolicy(
    @DocumentId val id: String = "",
    val uid: String = "",
    val allowDmFromClassmates: Boolean = true,
    val campusScope: String = CAMPUS_SCOPE_DEFAULT,
    val sessionId: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class NotificationItem(
    @DocumentId val id: String = "",
    val uid: String = "",
    val category: String = NotificationCategory.MESSAGE.raw,
    val title: String = "",
    val body: String = "",
    val deepLinkType: String = "channel",
    val deepLinkRoomId: String = "general",
    val read: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedCategory: NotificationCategory get() = NotificationCategory.fromRaw(category)
}

@Keep
@IgnoreExtraProperties
data class ArcadeScoreEntry(
    @DocumentId val id: String = "",
    val uid: String = "",
    val playerName: String = "",
    val playerPicture: String = "",
    val gameKey: String = "snake",
    val score: Int = 0,
    val durationMs: Long = 0L,
    val campusScope: String = CAMPUS_SCOPE_DEFAULT,
    val sessionId: String = "",
    @ServerTimestamp val achievedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Channel(
    @DocumentId val id: String = "",
    val slug: String = "",
    val name: String = "",
    val topic: String = "",
    val icon: String = "#",
    val locked: Boolean = false,
    val campusScope: String = CAMPUS_SCOPE_DEFAULT,
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val roomId: String = "",
    val roomType: String = "channel",
    val senderUid: String = "",
    val senderName: String = "",
    val senderPicture: String = "",
    val senderRole: String = UserRole.STUDENT.raw,
    val content: String = "",
    val image: String? = null,
    val pinned: Boolean = false,
    val reactions: Map<String, List<String>> = emptyMap(),
    val seenBy: List<String> = emptyList(),
    val participantUids: List<String> = emptyList(),
    val replyToId: String? = null,
    val replyToSenderName: String? = null,
    val replyToPreview: String? = null,
    val sessionId: String? = null,
    val editedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedSenderRole: UserRole get() = UserRole.fromRaw(senderRole)
}

@Keep
@IgnoreExtraProperties
data class TypingStatus(
    @DocumentId val id: String = "",
    val uid: String = "",
    val name: String = "",
    val active: Boolean = false,
    val participantUids: List<String> = emptyList(),
    val sessionId: String? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MessageReaction(
    @DocumentId val id: String = "",
    val uid: String = "",
    val emojis: List<String> = emptyList(),
    val sessionId: String? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DmThread(
    @DocumentId val id: String = "",
    val participantUids: List<String> = emptyList(),
    val lastMessagePreview: String = "",
    val lastSenderUid: String = "",
    val lastMessageId: String = "",
    val sessionId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

const val MAX_GROUP_MEMBERS = 25

@Keep
@IgnoreExtraProperties
data class GroupChat(
    @DocumentId val id: String = "",
    val name: String = "",
    val icon: String = "👥",
    val topic: String = "",
    val createdBy: String = "",
    val memberUids: List<String> = emptyList(),
    val adminUids: List<String> = emptyList(),
    val lastMessagePreview: String = "",
    val lastSenderUid: String = "",
    val lastMessageId: String = "",
    val sessionId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
data class LocalBookmark(
    val messageId: String,
    val roomId: String,
    val roomType: String,
    val roomLabel: String,
    val peerUid: String? = null,
    val senderName: String,
    val excerpt: String,
    val hasImage: Boolean = false,
    val messageTimestampMs: Long = 0L,
    val savedAtMs: Long = 0L
) {
    val key: String get() = "${roomType}_${roomId}_$messageId"
}

@Keep
@IgnoreExtraProperties
data class BroadcastAnnouncement(
    @DocumentId val id: String = "",
    val title: String = "",
    val message: String = "",
    val priority: String = BroadcastPriority.INFO.raw,
    val active: Boolean = false,
    val campusScope: String = CAMPUS_SCOPE_DEFAULT,
    val updatedByUid: String = "",
    val updatedByName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedPriority: BroadcastPriority get() = BroadcastPriority.fromRaw(priority)
}

@Keep
@IgnoreExtraProperties
data class AuditLog(
    @DocumentId val id: String = "",
    val action: String = "",
    val targetName: String = "",
    val details: String = "",
    val actorUid: String = "",
    val actorName: String = "",
    val authorizedStaffUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ReadState(
    @DocumentId val id: String = "",
    val roomId: String = "",
    val lastReadAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class ResolvedPresence(
    val state: PresenceState,
    val availability: UserAvailability,
    val isHidden: Boolean,
    val lastSeenAtMs: Long?
)

data class GlobalSearchResult(
    val id: String,
    val title: String,
    val subtitle: String,
    val roomId: String,
    val roomType: String,
    val peerUid: String? = null,
    val messageId: String? = null
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface ActiveRoom {
    val roomId: String
    val roomType: String

    data class ChannelRoom(val channelId: String) : ActiveRoom {
        override val roomId: String get() = channelId
        override val roomType: String get() = "channel"
    }

    data class DirectMessageRoom(val dmId: String, val peerUid: String) : ActiveRoom {
        override val roomId: String get() = dmId
        override val roomType: String get() = "dm"
    }

    data class GroupRoom(val groupId: String) : ActiveRoom {
        override val roomId: String get() = groupId
        override val roomType: String get() = "group"
    }
}

object GroupValidation {
    fun validateName(name: String): String? {
        val trimmed = name.trim()
        return when {
            trimmed.length < 2 -> "Group name must be at least 2 characters."
            trimmed.length > 50 -> "Group name must be 50 characters or fewer."
            else -> null
        }
    }

    fun validateTopic(topic: String): String? {
        return if (topic.trim().length > 120) "Topic must be 120 characters or fewer." else null
    }

    fun validateMembers(memberUids: List<String>): String? {
        val unique = memberUids.filter { it.isNotBlank() }.distinct()
        return when {
            unique.size < 2 -> "Select at least 1 classmate to start a group."
            unique.size > MAX_GROUP_MEMBERS -> "Groups support up to $MAX_GROUP_MEMBERS members."
            else -> null
        }
    }
}

fun buildDmRoomId(uidA: String, uidB: String): String {
    val sorted = listOf(uidA, uidB).sorted()
    val raw = "dm_${sorted[0]}_${sorted[1]}"
    return raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(128)
}

fun resolveEffectivePresence(
    presence: PresenceRecord?,
    lastSeen: LastSeenRecord?,
    legacyProfile: UserProfile?,
    nowMs: Long = System.currentTimeMillis()
): ResolvedPresence {
    if (presence != null) {
        if (presence.isHidden) {
            return ResolvedPresence(
                state = PresenceState.OFFLINE,
                availability = presence.parsedAvailability,
                isHidden = true,
                lastSeenAtMs = null
            )
        }
        val updatedMs = presence.updatedAt?.toDate()?.time ?: 0L
        val stale = updatedMs > 0L && (nowMs - updatedMs) > STALE_CONNECTION_THRESHOLD_MS
        val effectiveState = when {
            presence.activeConnectionCount <= 0 -> PresenceState.OFFLINE
            stale -> PresenceState.OFFLINE
            else -> presence.parsedState
        }
        val lastActiveMs = if (lastSeen?.visibleToCampus == true) {
            lastSeen.lastActiveAt?.toDate()?.time
        } else null
        return ResolvedPresence(
            state = effectiveState,
            availability = presence.parsedAvailability,
            isHidden = false,
            lastSeenAtMs = lastActiveMs
        )
    }

    val legacyUpdatedMs = legacyProfile?.lastSeen?.toDate()?.time ?: 0L
    val legacyStale = legacyUpdatedMs == 0L || (nowMs - legacyUpdatedMs) > STALE_CONNECTION_THRESHOLD_MS
    val fallbackState = if (legacyStale) PresenceState.OFFLINE else when (legacyProfile?.parsedStatus) {
        UserStatus.ONLINE -> PresenceState.ONLINE
        UserStatus.STUDYING -> PresenceState.ONLINE
        UserStatus.AWAY -> PresenceState.AWAY
        null -> PresenceState.OFFLINE
    }
    val fallbackAvailability = if (legacyProfile?.parsedStatus == UserStatus.STUDYING) {
        UserAvailability.STUDYING
    } else {
        legacyProfile?.parsedAvailability ?: UserAvailability.AVAILABLE
    }
    return ResolvedPresence(
        state = fallbackState,
        availability = fallbackAvailability,
        isHidden = false,
        lastSeenAtMs = if (legacyUpdatedMs > 0L) legacyUpdatedMs else null
    )
}

object ArcadeValidation {
    fun maxScoreFor(gameKey: String): Int = when (gameKey) {
        "snake" -> 5_000
        "space" -> 100_000
        "flappy" -> 1_000
        "brick" -> 50_000
        else -> 0
    }

    fun maxPointsPerSecondFor(gameKey: String): Int = when (gameKey) {
        "snake" -> 15
        "space" -> 120
        "flappy" -> 2
        "brick" -> 120
        else -> 0
    }

    fun isPlausibleRun(gameKey: String, score: Int, durationMs: Long): Boolean {
        val maxScore = maxScoreFor(gameKey)
        val rate = maxPointsPerSecondFor(gameKey)
        if (maxScore <= 0 || rate <= 0) return false
        if (durationMs < 3_000L || durationMs > 7_200_000L) return false
        if (score !in 1..maxScore) return false
        val maxForDuration = ((durationMs / 1_000L) + 3L) * rate
        return score <= maxForDuration
    }
}

val DEFAULT_CAMPUS_CHANNELS = listOf(
    Triple("general", "#", "Campus life, casual chats & announcements"),
    Triple("homework-help", "📚", "Math, Science, History & study group Q&A"),
    Triple("gaming", "🎮", "Esports, co-op squads & Campus Arcade scores"),
    Triple("hangouts", "🍕", "Weekend plans, lunch meetups & campus chill"),
    Triple("events", "📅", "School rallies, hackathons, sports & club meetings")
)

val PRESET_AVATARS = listOf(
    "https://api.dicebear.com/7.x/avataaars/png?seed=Alex&backgroundColor=6366f1",
    "https://api.dicebear.com/7.x/avataaars/png?seed=Maya&backgroundColor=ec4899",
    "https://api.dicebear.com/7.x/avataaars/png?seed=Liam&backgroundColor=0ea5e9",
    "https://api.dicebear.com/7.x/avataaars/png?seed=Zoe&backgroundColor=10b981",
    "https://api.dicebear.com/7.x/avataaars/png?seed=Noah&backgroundColor=f59e0b",
    "https://api.dicebear.com/7.x/avataaars/png?seed=Chloe&backgroundColor=8b5cf6",
    "https://api.dicebear.com/7.x/avataaars/png?seed=Ethan&backgroundColor=ef4444",
    "https://api.dicebear.com/7.x/avataaars/png?seed=Aria&backgroundColor=14b8a6"
)

fun defaultPresetAvatarForUid(uid: String): String {
    val idx = (uid.hashCode() and 0x7FFFFFFF) % PRESET_AVATARS.size
    return PRESET_AVATARS[idx]
}
