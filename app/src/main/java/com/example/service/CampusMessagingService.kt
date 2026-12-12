package com.example.service

import com.example.R
import com.example.data.model.NotificationCategory
import com.example.data.preferences.PreferencesRepository
import com.example.data.repository.SessionRepository
import com.example.util.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class CampusMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val alertIdGen = AtomicInteger(5000)

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val appContext = applicationContext
        serviceScope.launch {
            val prefsRepo = PreferencesRepository(appContext)
            prefsRepo.setFcmToken(token)
            val uid = Firebase.auth.currentUser?.uid ?: return@launch
            val sessionId = prefsRepo.getOrCreateDeviceSessionId()
            val dbId = appContext.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(dbId)
            SessionRepository(db).registerOrHeartbeatSession(uid, sessionId, token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val appContext = applicationContext
        val data = message.data
        val rawCategory = data["category"]
        val category = NotificationCategory.fromRaw(rawCategory)
        val title = data["title"] ?: message.notification?.title ?: "CampusConnect"
        val body = data["body"] ?: message.notification?.body ?: "New campus activity"
        val deepLinkType = data["deepLinkType"] ?: when (category) {
            NotificationCategory.DM -> "dm"
            NotificationCategory.GROUP -> "group"
            NotificationCategory.ARCADE -> "arcade"
            NotificationCategory.BROADCAST -> "broadcast"
            NotificationCategory.SECURITY -> "security"
            NotificationCategory.MESSAGE -> "channel"
        }
        val rawRoomId = data["deepLinkRoomId"] ?: "general"
        val peerUid = data["peerUid"]
        val resolvedDeepLinkTarget = if (deepLinkType == "dm" && !peerUid.isNullOrBlank()) {
            peerUid
        } else {
            rawRoomId
        }
        val alertId = data["notificationId"]?.takeIf { it.isNotBlank() }?.hashCode()
            ?: data["id"]?.takeIf { it.isNotBlank() }?.hashCode()
            ?: alertIdGen.incrementAndGet()

        serviceScope.launch {
            val prefsRepo = PreferencesRepository(appContext)
            val prefs = prefsRepo.notificationPrefsFlow.first()
            if (NotificationHelper.shouldNotifyCategory(prefs, category)) {
                NotificationHelper.postLocalAlert(
                    context = appContext,
                    title = title,
                    body = body,
                    notificationId = alertId,
                    category = category,
                    deepLinkType = deepLinkType,
                    deepLinkRoomId = resolvedDeepLinkTarget
                )
            }

            // Persist into signed-in user's Notification Center history if not already recorded
            val uid = Firebase.auth.currentUser?.uid ?: return@launch
            try {
                val dbId = appContext.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                val rawMessageId = data["messageId"]?.takeIf { it.isNotBlank() }
                val rawNotifId = data["notificationId"]?.takeIf { it.isNotBlank() }
                    ?: when {
                        deepLinkType == "dm" && rawMessageId != null -> "dm_$rawMessageId"
                        deepLinkType == "group" && rawMessageId != null -> "grp_$rawMessageId"
                        else -> "fcm_${UUID.randomUUID().toString().replace("-", "").take(20)}"
                    }
                val notifId = rawNotifId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(128)
                val notifRef = db.collection("users").document(uid).collection("notifications").document(notifId)
                if (!notifRef.get().await().exists()) {
                    notifRef.set(
                        mapOf(
                            "uid" to uid,
                            "category" to category.raw,
                            "title" to title.take(120),
                            "body" to body.take(300),
                            "deepLinkType" to deepLinkType,
                            "deepLinkRoomId" to resolvedDeepLinkTarget.take(128),
                            "read" to false,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            } catch (_: Exception) {
            }
        }
    }
}
