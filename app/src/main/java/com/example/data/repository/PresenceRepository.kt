package com.example.data.repository

import android.content.Context
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.example.data.firestore.OperationType
import com.example.data.firestore.handleFirestoreError
import com.example.data.model.CAMPUS_SCOPE_DEFAULT
import com.example.data.model.INACTIVE_IDLE_THRESHOLD_MS
import com.example.data.model.LastSeenRecord
import com.example.data.model.PresenceConnection
import com.example.data.model.PresenceRecord
import com.example.data.model.PresenceState
import com.example.data.model.STALE_CONNECTION_THRESHOLD_MS
import com.example.data.model.UserAvailability
import com.example.data.model.UserPrivacyPreferences
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

object PresenceAggregator {
    fun computeAggregateState(
        connections: List<PresenceConnection>,
        isHidden: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<PresenceState, Int> {
        if (isHidden) return PresenceState.OFFLINE to 0
        val active = connections.filter { conn ->
            val hbMs = conn.lastHeartbeatAt?.toDate()?.time ?: nowMs
            (nowMs - hbMs) <= STALE_CONNECTION_THRESHOLD_MS
        }
        if (active.isEmpty()) return PresenceState.OFFLINE to 0
        val rank = active.minOf { conn ->
            when (PresenceState.fromRaw(conn.state)) {
                PresenceState.ONLINE -> 0
                PresenceState.INACTIVE -> 1
                PresenceState.AWAY -> 2
                PresenceState.OFFLINE -> 3
            }
        }
        val state = when (rank) {
            0 -> PresenceState.ONLINE
            1 -> PresenceState.INACTIVE
            2 -> PresenceState.AWAY
            else -> PresenceState.OFFLINE
        }
        return state to active.size.coerceAtMost(20)
    }
}

class PresenceLifecycleTracker : DefaultLifecycleObserver {
    private val _isForeground = MutableStateFlow(true)
    val isForeground: StateFlow<Boolean> = _isForeground.asStateFlow()

    private val _lastInteractionMs = MutableStateFlow(System.currentTimeMillis())
    val lastInteractionMs: StateFlow<Long> = _lastInteractionMs.asStateFlow()

    fun recordUserInteraction(nowMs: Long = System.currentTimeMillis()) {
        _lastInteractionMs.value = nowMs
    }

    fun computeDeviceState(nowMs: Long = System.currentTimeMillis()): PresenceState {
        if (!_isForeground.value) return PresenceState.AWAY
        return if ((nowMs - _lastInteractionMs.value) >= INACTIVE_IDLE_THRESHOLD_MS) {
            PresenceState.INACTIVE
        } else {
            PresenceState.ONLINE
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        _isForeground.value = true
        _lastInteractionMs.value = System.currentTimeMillis()
    }

    override fun onStop(owner: LifecycleOwner) {
        _isForeground.value = false
    }
}

class PresenceRepository(
    private val db: FirebaseFirestore,
    private val appContext: Context,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private companion object {
        const val TAG = "PresenceRepo"
    }

    private var rtdbListener: ValueEventListener? = null
    private var rtdbConnectedRefPath: String? = null

    private fun resolveRtdbUrl(): String? {
        val optionsUrl = try {
            FirebaseApp.getInstance().options.databaseUrl
        } catch (_: Exception) {
            null
        }
        if (!optionsUrl.isNullOrBlank()) return optionsUrl
        for (resName in listOf("firebase_database_url", "campus_rtdb_url")) {
            val resId = appContext.resources.getIdentifier(resName, "string", appContext.packageName)
            if (resId != 0) {
                val value = appContext.getString(resId).trim()
                if (value.isNotBlank()) return value
            }
        }
        return null
    }

    private fun rtdbInstance(): FirebaseDatabase {
        val url = resolveRtdbUrl()
        return if (!url.isNullOrBlank()) {
            FirebaseDatabase.getInstance(url)
        } else {
            FirebaseDatabase.getInstance()
        }
    }

    fun isRtdbConfigured(): Boolean = resolveRtdbUrl() != null

    fun startRtdbConnectionTracking(uid: String, sessionId: String, initialState: PresenceState) {
        if (!isRtdbConfigured()) {
            Log.i(TAG, "RTDB databaseUrl not provisioned; using Firestore multi-device connection leases.")
            return
        }
        if (auth.currentUser?.uid != uid) return
        try {
            val rtdb = rtdbInstance()
            val connRef = rtdb.getReference("status/$uid/connections/$sessionId")
            val connectedRef = rtdb.getReference(".info/connected")
            stopRtdbConnectionTracking(uid, sessionId)

            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    if (auth.currentUser?.uid != uid) return
                    val connected = snapshot.getValue(Boolean::class.java) ?: false
                    if (connected) {
                        connRef.onDisconnect().removeValue()
                        val rtdbState = if (initialState == PresenceState.OFFLINE) {
                            PresenceState.ONLINE.raw
                        } else {
                            initialState.raw
                        }
                        connRef.setValue(
                            mapOf(
                                "state" to rtdbState,
                                "platform" to "android",
                                "lastChanged" to ServerValue.TIMESTAMP
                            )
                        )
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    if (auth.currentUser?.uid == uid) {
                        Log.w(TAG, "RTDB .info/connected cancelled: ${error.message}")
                    }
                }
            }
            rtdbListener = listener
            rtdbConnectedRefPath = ".info/connected"
            connectedRef.addValueEventListener(listener)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start RTDB presence tracking cleanly: ${e.message}")
        }
    }

    fun updateRtdbConnectionState(uid: String, sessionId: String, state: PresenceState) {
        if (!isRtdbConfigured() || auth.currentUser?.uid != uid) return
        try {
            val ref = rtdbInstance()
                .getReference("status/$uid/connections/$sessionId")
            if (state == PresenceState.OFFLINE) {
                ref.removeValue()
            } else {
                ref.updateChildren(
                    mapOf(
                        "state" to state.raw,
                        "lastChanged" to ServerValue.TIMESTAMP
                    )
                )
            }
        } catch (_: Exception) {
        }
    }

    fun stopRtdbConnectionTracking(uid: String, sessionId: String) {
        if (!isRtdbConfigured()) return
        try {
            val rtdb = rtdbInstance()
            rtdbListener?.let { listener ->
                rtdb.getReference(rtdbConnectedRefPath ?: ".info/connected").removeEventListener(listener)
            }
            rtdbListener = null
            if (auth.currentUser?.uid == uid) {
                rtdb.getReference("status/$uid/connections/$sessionId").removeValue()
            }
        } catch (_: Exception) {
        }
    }

    fun observePrivacyPreferencesOrNull(uid: String): Flow<UserPrivacyPreferences?> = flow {
        if (auth.currentUser?.uid != uid) {
            emit(null)
            return@flow
        }
        val docRef = db.collection("users").document(uid).collection("private").document("preferences")
        emitAll(
            docRef.snapshots()
                .map { snap ->
                    if (!snap.exists()) UserPrivacyPreferences(uid = uid)
                    else snap.toObject(UserPrivacyPreferences::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?: UserPrivacyPreferences(uid = uid)
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    emit(UserPrivacyPreferences(uid = uid))
                }
        )
    }

    fun observePrivacyPreferences(uid: String): Flow<UserPrivacyPreferences> =
        observePrivacyPreferencesOrNull(uid).map { it ?: UserPrivacyPreferences(uid = uid) }

    suspend fun savePrivacyPreferences(
        uid: String,
        prefs: UserPrivacyPreferences,
        sessionId: String = ""
    ): Result<Unit> {
        val path = "users/$uid/private/preferences"
        return try {
            if (auth.currentUser?.uid != uid) return Result.failure(IllegalStateException("Not signed in"))
            val ref = db.collection("users").document(uid).collection("private").document("preferences")
            val snap = ref.get().await()
            if (!snap.exists()) {
                ref.set(
                    mapOf(
                        "uid" to uid,
                        "showOnlineStatus" to prefs.showOnlineStatus,
                        "showLastSeen" to prefs.showLastSeen,
                        "allowDmFromClassmates" to prefs.allowDmFromClassmates,
                        "notifyInactiveChannels" to prefs.notifyInactiveChannels,
                        "notifyDirectMessages" to prefs.notifyDirectMessages,
                        "notifyBroadcasts" to prefs.notifyBroadcasts,
                        "notifyArcade" to prefs.notifyArcade,
                        "notifySecurity" to prefs.notifySecurity,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.update(
                    mapOf(
                        "showOnlineStatus" to prefs.showOnlineStatus,
                        "showLastSeen" to prefs.showLastSeen,
                        "allowDmFromClassmates" to prefs.allowDmFromClassmates,
                        "notifyInactiveChannels" to prefs.notifyInactiveChannels,
                        "notifyDirectMessages" to prefs.notifyDirectMessages,
                        "notifyBroadcasts" to prefs.notifyBroadcasts,
                        "notifyArcade" to prefs.notifyArcade,
                        "notifySecurity" to prefs.notifySecurity,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            if (sessionId.isNotBlank()) {
                db.collection("dm_policies").document(uid).set(
                    mapOf(
                        "uid" to uid,
                        "allowDmFromClassmates" to prefs.allowDmFromClassmates,
                        "campusScope" to CAMPUS_SCOPE_DEFAULT,
                        "sessionId" to sessionId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun publishDevicePresence(
        uid: String,
        sessionId: String,
        deviceState: PresenceState,
        availability: UserAvailability,
        privacy: UserPrivacyPreferences
    ): Result<Unit> {
        val path = "presence/$uid"
        return try {
            if (auth.currentUser?.uid != uid) return Result.success(Unit)
            val presenceRef = db.collection("presence").document(uid)
            val connRef = presenceRef.collection("connections").document(sessionId)

            if (deviceState != PresenceState.OFFLINE) {
                connRef.set(
                    mapOf(
                        "sessionId" to sessionId,
                        "uid" to uid,
                        "state" to deviceState.raw,
                        "lastHeartbeatAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                try {
                    connRef.delete().await()
                } catch (_: Exception) {
                }
            }

            val allConns = presenceRef.collection("connections").get().await()
                .toObjects(PresenceConnection::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            val isHidden = !privacy.showOnlineStatus
            val (aggState, count) = PresenceAggregator.computeAggregateState(allConns, isHidden)
            val visibility = if (isHidden) "hidden" else "campus"

            presenceRef.set(
                mapOf(
                    "uid" to uid,
                    "campusScope" to CAMPUS_SCOPE_DEFAULT,
                    "state" to aggState.raw,
                    "availability" to availability.raw,
                    "visibility" to visibility,
                    "activeConnectionCount" to count,
                    "sessionId" to sessionId,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()

            // Physically separate /last_seen/{uid} respecting showLastSeen & showOnlineStatus
            val lastSeenRef = db.collection("last_seen").document(uid)
            val lastSeenVisible = privacy.showLastSeen && privacy.showOnlineStatus
            lastSeenRef.set(
                if (lastSeenVisible) {
                    mapOf(
                        "uid" to uid,
                        "campusScope" to CAMPUS_SCOPE_DEFAULT,
                        "visibleToCampus" to true,
                        "lastActiveAt" to FieldValue.serverTimestamp(),
                        "sessionId" to sessionId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                } else {
                    mapOf(
                        "uid" to uid,
                        "campusScope" to CAMPUS_SCOPE_DEFAULT,
                        "visibleToCampus" to false,
                        "lastActiveAt" to Timestamp(Date(0L)),
                        "sessionId" to sessionId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                },
                SetOptions.merge()
            ).await()

            updateRtdbConnectionState(uid, sessionId, deviceState)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeCampusPresence(): Flow<Map<String, PresenceRecord>> = flow {
        val uid = auth.currentUser?.uid ?: return@flow
        val path = "presence"
        emitAll(
            db.collection(path)
                .whereEqualTo("campusScope", CAMPUS_SCOPE_DEFAULT)
                .whereEqualTo("visibility", "campus")
                .snapshots()
                .map { snap ->
                    snap.toObjects(PresenceRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .associateBy { it.uid }
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (fe != null && auth.currentUser?.uid == uid) handleFirestoreError(fe, OperationType.LIST, path)
                    emit(emptyMap())
                }
        )
    }

    fun observeCampusLastSeen(): Flow<Map<String, LastSeenRecord>> = flow {
        val uid = auth.currentUser?.uid ?: return@flow
        val path = "last_seen"
        emitAll(
            db.collection(path)
                .whereEqualTo("campusScope", CAMPUS_SCOPE_DEFAULT)
                .whereEqualTo("visibleToCampus", true)
                .snapshots()
                .map { snap ->
                    snap.toObjects(LastSeenRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .associateBy { it.uid }
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    if (fe != null && auth.currentUser?.uid == uid) handleFirestoreError(fe, OperationType.LIST, path)
                    emit(emptyMap())
                }
        )
    }
}
