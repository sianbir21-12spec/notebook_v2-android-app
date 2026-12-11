package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

const val CAMPUS_SCOPE_DEFAULT = "campus_default"
const val OWNER_ADMIN_EMAIL = "sianbirmaken.svkm@gmail.com"

enum class UserStatus(val raw: String, val label: String) {
    ONLINE("online", "Online"),
    STUDYING("studying", "Studying"),
    AWAY("away", "Away");

    companion object {
        fun fromRaw(raw: String?): UserStatus =
            entries.firstOrNull { it.raw == raw } ?: ONLINE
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
    @ServerTimestamp val lastSeen: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: UserStatus get() = UserStatus.fromRaw(status)
    val parsedRole: UserRole get() = UserRole.fromRaw(role)
}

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
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DmThread(
    @DocumentId val id: String = "",
    val participantUids: List<String> = emptyList(),
    val lastMessagePreview: String = "",
    val lastSenderUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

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
}

fun buildDmRoomId(uidA: String, uidB: String): String {
    val sorted = listOf(uidA, uidB).sorted()
    val raw = "dm_${sorted[0]}_${sorted[1]}"
    return raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(128)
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
