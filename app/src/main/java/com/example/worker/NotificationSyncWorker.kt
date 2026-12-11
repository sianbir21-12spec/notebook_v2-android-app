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
import com.example.data.preferences.PreferencesRepository
import com.example.util.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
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

                // Check unread DM threads updated since last sync
                if (prefs.notifyDirectMessages) {
                    val threads = db.collection("dm_threads")
                        .whereArrayContains("participantUids", uid)
                        .get()
                        .await()
                        .toObjects(DmThread::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    val newIncoming = threads.filter { t ->
                        val updatedMs = t.updatedAt?.toDate()?.time ?: 0L
                        t.lastSenderUid.isNotBlank() && t.lastSenderUid != uid && updatedMs > lastSyncMs
                    }
                    if (newIncoming.isNotEmpty() && lastSyncMs > 0L) {
                        val latest = newIncoming.maxByOrNull { it.updatedAt?.toDate()?.time ?: 0L }
                        val peerUid = latest?.participantUids?.firstOrNull { it != uid }.orEmpty()
                        NotificationHelper.postLocalAlert(
                            context = context,
                            title = if (newIncoming.size == 1) "New Direct Message" else "${newIncoming.size} Unread Direct Messages",
                            body = latest?.lastMessagePreview?.ifBlank { "Open CampusConnect to reply" } ?: "Tap to view messages",
                            notificationId = 4102,
                            category = NotificationCategory.DM,
                            deepLinkType = "dm",
                            deepLinkRoomId = peerUid
                        )
                    }
                }

                // Check active campus broadcast updated since last sync
                if (prefs.notifyBroadcasts) {
                    val broadcastSnap = db.collection("broadcasts").document("active").get().await()
                    val broadcast = broadcastSnap.toObject(BroadcastAnnouncement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    val updatedMs = broadcast?.updatedAt?.toDate()?.time ?: 0L
                    if (broadcast != null && broadcast.active && broadcast.updatedByUid != uid && updatedMs > lastSyncMs && lastSyncMs > 0L) {
                        NotificationHelper.postLocalAlert(
                            context = context,
                            title = broadcast.title.ifBlank { "Campus Announcement" },
                            body = broadcast.message,
                            notificationId = 4103,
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
