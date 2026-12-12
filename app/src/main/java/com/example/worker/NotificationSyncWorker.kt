package com.example.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.data.model.BroadcastAnnouncement
import com.example.data.model.DmThread
import com.example.data.model.NotificationCategory
import com.example.data.model.ReadState
import com.example.data.preferences.PreferencesRepository
import com.example.util.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

class NotificationSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return syncNow(applicationContext)
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "campusconnect_notification_sync"

        fun schedulePeriodicSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<NotificationSyncWorker>(
                15, TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        suspend fun syncNow(context: Context): Result {
            val user = Firebase.auth.currentUser ?: return Result.success()
            val uid = user.uid
            val prefsRepo = PreferencesRepository(context)
            val prefs = prefsRepo.notificationPrefsFlow.first()
            val lastSyncMs = prefsRepo.getLastWorkerSyncMs()
            val nowMs = System.currentTimeMillis()

            return try {
                val dbId = context.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)

                val userSnap = db.collection("users").document(uid).get().await()
                if (userSnap.getBoolean("banned") == true) {
                    return Result.success()
                }

                val readStates = db.collection("users").document(uid).collection("read_states")
                    .get()
                    .await()
                    .toObjects(ReadState::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .associateBy { it.roomId }

                // Check unread DM threads updated since last sync and after room lastReadAt
                if (prefs.notifyDirectMessages) {
                    val threads = db.collection("dm_threads")
                        .whereArrayContains("participantUids", uid)
                        .get()
                        .await()
                        .toObjects(DmThread::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    val newIncoming = threads.filter { t ->
                        val updatedMs = t.updatedAt?.toDate()?.time ?: 0L
                        val readMs = readStates[t.id]?.lastReadAt?.toDate()?.time ?: 0L
                        t.lastSenderUid.isNotBlank() &&
                            t.lastSenderUid != uid &&
                            updatedMs > maxOf(lastSyncMs, readMs)
                    }
                    if (newIncoming.isNotEmpty() && lastSyncMs > 0L) {
                        for (thread in newIncoming) {
                            val updatedMs = thread.updatedAt?.toDate()?.time ?: nowMs
                            val peerUid = thread.participantUids.firstOrNull { it != uid }.orEmpty()
                            val body = thread.lastMessagePreview.ifBlank { "Open CampusConnect to reply" }
                            val title = "New Direct Message"
                            val notifId = NotificationHelper.buildDmNotificationDocId(
                                threadId = thread.id,
                                lastMessageId = thread.lastMessageId,
                                updatedMs = updatedMs
                            )
                            val notifRef = db.collection("users").document(uid).collection("notifications").document(notifId)
                            if (!notifRef.get().await().exists()) {
                                notifRef.set(
                                    mapOf(
                                        "uid" to uid,
                                        "category" to NotificationCategory.DM.raw,
                                        "title" to title,
                                        "body" to body.take(300),
                                        "deepLinkType" to "dm",
                                        "deepLinkRoomId" to peerUid.take(128),
                                        "read" to false,
                                        "createdAt" to FieldValue.serverTimestamp(),
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                ).await()
                            }
                            NotificationHelper.postLocalAlert(
                                context = context,
                                title = title,
                                body = body,
                                notificationId = ("worker_dm_${thread.id}").hashCode(),
                                category = NotificationCategory.DM,
                                deepLinkType = "dm",
                                deepLinkRoomId = peerUid
                            )
                        }
                    }
                }

                // Check active campus broadcast updated since last sync
                if (prefs.notifyBroadcasts) {
                    val broadcastSnap = db.collection("broadcasts").document("active").get().await()
                    val broadcast = broadcastSnap.toObject(BroadcastAnnouncement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    val updatedMs = broadcast?.updatedAt?.toDate()?.time ?: 0L
                    if (broadcast != null && broadcast.active && broadcast.updatedByUid != uid && updatedMs > lastSyncMs && lastSyncMs > 0L) {
                        val title = broadcast.title.ifBlank { "Campus Announcement" }
                        val sig = "${broadcast.title}|${broadcast.message}|${broadcast.updatedAt?.seconds ?: 0L}"
                        val notifId = "bc_${sig.hashCode()}".replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(128)
                        val notifRef = db.collection("users").document(uid).collection("notifications").document(notifId)
                        if (!notifRef.get().await().exists()) {
                            notifRef.set(
                                mapOf(
                                    "uid" to uid,
                                    "category" to NotificationCategory.BROADCAST.raw,
                                    "title" to title.take(120),
                                    "body" to broadcast.message.take(300),
                                    "deepLinkType" to "broadcast",
                                    "deepLinkRoomId" to "general",
                                    "read" to false,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        }
                        NotificationHelper.postLocalAlert(
                            context = context,
                            title = title,
                            body = broadcast.message,
                            notificationId = ("worker_bc_${sig.hashCode()}").hashCode(),
                            category = NotificationCategory.BROADCAST,
                            deepLinkType = "broadcast",
                            deepLinkRoomId = "general"
                        )
                    }
                }

                prefsRepo.setLastWorkerSyncMs(nowMs)
                Result.success()
            } catch (_: Exception) {
                Result.retry()
            }
        }
    }
}
