package com.example.data.repository

import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.example.data.firestore.OperationType
import com.example.data.firestore.handleFirestoreError
import com.example.data.model.DeviceSession
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class SessionRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private companion object {
        const val TAG = "SessionRepo"
    }

    fun deviceDisplayName(): String {
        val manu = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val raw = if (model.startsWith(manu, ignoreCase = true)) model else "$manu $model"
        return raw.trim().ifBlank { "Android Device" }.take(80)
    }

    suspend fun fetchFcmTokenSafely(): String {
        return try {
            val token: String = FirebaseMessaging.getInstance().token.await()
            token.take(512)
        } catch (e: Exception) {
            Log.d(TAG, "FCM token unavailable on this device/build: ${e.message}")
            ""
        }
    }

    suspend fun clearSessionFcmToken(uid: String, sessionId: String) {
        if (sessionId.isBlank() || auth.currentUser?.uid != uid) return
        try {
            val ref = db.collection("users").document(uid).collection("sessions").document(sessionId)
            val snap = ref.get().await()
            if (snap.exists() && snap.getBoolean("revoked") != true) {
                ref.update(
                    mapOf(
                        "fcmToken" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clear session FCM token on sign-out: ${e.message}")
        }
    }

    suspend fun deleteFcmTokenSafely() {
        try {
            FirebaseMessaging.getInstance().deleteToken().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Failed to delete local FCM registration token cleanly: ${e.message}")
        }
    }

    suspend fun registerOrHeartbeatSession(
        uid: String,
        sessionId: String,
        fcmToken: String? = null
    ): Result<Boolean> {
        val path = "users/$uid/sessions/$sessionId"
        return try {
            if (auth.currentUser?.uid != uid) return Result.success(false)
            val ref = db.collection("users").document(uid).collection("sessions").document(sessionId)
            val snap = ref.get().await()
            val resolvedToken = (fcmToken?.takeIf { it.isNotBlank() } ?: fetchFcmTokenSafely()).take(512)
            if (!snap.exists()) {
                val payload = buildMap<String, Any> {
                    put("sessionId", sessionId)
                    put("uid", uid)
                    put("deviceName", deviceDisplayName())
                    put("platform", "android")
                    put("appVersion", BuildConfig.VERSION_NAME.take(32))
                    if (resolvedToken.isNotBlank()) put("fcmToken", resolvedToken)
                    put("revoked", false)
                    put("lastActiveAt", FieldValue.serverTimestamp())
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                ref.set(payload).await()
                Result.success(false)
            } else {
                val alreadyRevoked = snap.getBoolean("revoked") == true
                if (alreadyRevoked) {
                    return Result.success(true)
                }
                val updates = mutableMapOf<String, Any>(
                    "deviceName" to deviceDisplayName(),
                    "platform" to "android",
                    "appVersion" to BuildConfig.VERSION_NAME.take(32),
                    "lastActiveAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (resolvedToken.isNotBlank()) {
                    updates["fcmToken"] = resolvedToken
                }
                ref.update(updates).await()
                Result.success(false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeIsCurrentSessionRevoked(uid: String, sessionId: String): Flow<Boolean> = flow {
        if (auth.currentUser?.uid != uid || sessionId.isBlank()) return@flow
        val ref = db.collection("users").document(uid).collection("sessions").document(sessionId)
        emitAll(
            ref.snapshots()
                .map { snap -> snap.exists() && snap.getBoolean("revoked") == true }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    emit(false)
                }
        )
    }

    fun observeUserSessions(uid: String): Flow<List<DeviceSession>> = flow {
        if (auth.currentUser?.uid != uid) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$uid/sessions"
        emitAll(
            db.collection("users").document(uid).collection("sessions")
                .snapshots()
                .map { snap ->
                    snap.toObjects(DeviceSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(
                            compareBy<DeviceSession> { it.revoked }
                                .thenByDescending { it.lastActiveAt?.toDate()?.time ?: 0L }
                        )
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (fe != null && auth.currentUser?.uid == uid) handleFirestoreError(fe, OperationType.LIST, path)
                    emit(emptyList())
                }
        )
    }

    suspend fun revokeSession(uid: String, targetSessionId: String): Result<Unit> {
        val path = "users/$uid/sessions/$targetSessionId"
        return try {
            if (auth.currentUser?.uid != uid) {
                return Result.failure(IllegalStateException("Authenticated UID mismatch."))
            }
            val ref = db.collection("users").document(uid).collection("sessions").document(targetSessionId)
            ref.update(
                mapOf(
                    "revoked" to true,
                    "revokedAt" to FieldValue.serverTimestamp(),
                    "fcmToken" to "",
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

    suspend fun revokeAllOtherSessions(uid: String, currentSessionId: String): Result<Int> {
        return try {
            val snap = db.collection("users").document(uid).collection("sessions").get().await()
            val others = snap.documents.filter { it.id != currentSessionId && it.getBoolean("revoked") != true }
            var count = 0
            for (doc in others) {
                doc.reference.update(
                    mapOf(
                        "revoked" to true,
                        "revokedAt" to FieldValue.serverTimestamp(),
                        "fcmToken" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                count++
            }
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid/sessions")
            Result.failure(e)
        }
    }

    suspend fun revokeAllSessionsGlobally(uid: String, currentSessionId: String): Result<Int> {
        return try {
            if (auth.currentUser?.uid != uid) {
                return Result.failure(IllegalStateException("Authenticated UID mismatch."))
            }
            val snap = db.collection("users").document(uid).collection("sessions").get().await()
            val others = snap.documents.filter { it.id != currentSessionId && it.getBoolean("revoked") != true }
            var count = 0
            others.forEachIndexed { index, doc ->
                val updates = mutableMapOf<String, Any>(
                    "revoked" to true,
                    "revokedAt" to FieldValue.serverTimestamp(),
                    "fcmToken" to "",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (index == 0) {
                    updates["revokeAllAuthTokens"] = true
                }
                doc.reference.update(updates).await()
                count++
            }
            if (others.isEmpty()) {
                val currentDoc = snap.documents.firstOrNull {
                    it.id == currentSessionId && it.getBoolean("revoked") != true
                }
                if (currentDoc != null) {
                    currentDoc.reference.update(
                        mapOf(
                            "revoked" to true,
                            "revokedAt" to FieldValue.serverTimestamp(),
                            "revokeAllAuthTokens" to true,
                            "fcmToken" to "",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    count++
                }
            }
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid/sessions")
            Result.failure(e)
        }
    }
}
