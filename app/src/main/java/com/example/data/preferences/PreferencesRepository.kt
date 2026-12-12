package com.example.data.preferences

import android.content.Context
import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.LocalBookmark
import com.example.security.AppLockCrypto
import com.example.ui.theme.CampusBrightnessMode
import com.example.ui.theme.CampusThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.campusDataStore: DataStore<Preferences> by preferencesDataStore(name = "campus_connect_prefs")

data class ArcadeHighScores(
    val snake: Int = 0,
    val space: Int = 0,
    val flappy: Int = 0,
    val brick: Int = 0
)

data class NotificationPreferences(
    val notifyInactiveChannels: Boolean = true,
    val notifyDirectMessages: Boolean = true,
    val notifyBroadcasts: Boolean = true,
    val notifyArcade: Boolean = true,
    val notifySecurity: Boolean = true,
    val playChimeSound: Boolean = true
)

data class AppLockState(
    val enabled: Boolean = false,
    val biometricEnabled: Boolean = true,
    val hasPin: Boolean = false,
    val pinSalt: String = "",
    val pinVerifier: String = "",
    val failedAttempts: Int = 0,
    val lockoutUntilMs: Long = 0L
)

data class PinVerifyResult(
    val verified: Boolean,
    val failedAttempts: Int,
    val lockoutUntilMs: Long
)

class PreferencesRepository(private val context: Context) {
    private val appContext = context.applicationContext

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val BRIGHTNESS_MODE = stringPreferencesKey("brightness_mode")
        val NOTIFY_CHANNELS = booleanPreferencesKey("notify_channels")
        val NOTIFY_DMS = booleanPreferencesKey("notify_dms")
        val NOTIFY_BROADCASTS = booleanPreferencesKey("notify_broadcasts")
        val NOTIFY_ARCADE = booleanPreferencesKey("notify_arcade")
        val NOTIFY_SECURITY = booleanPreferencesKey("notify_security")
        val PLAY_CHIME = booleanPreferencesKey("play_chime")
        val DISMISSED_BROADCAST = stringPreferencesKey("dismissed_broadcast_sig")
        val SCORE_SNAKE = intPreferencesKey("score_snake")
        val SCORE_SPACE = intPreferencesKey("score_space")
        val SCORE_FLAPPY = intPreferencesKey("score_flappy")
        val SCORE_BRICK = intPreferencesKey("score_brick")
        val DEVICE_SESSION_ID = stringPreferencesKey("device_session_id")
        val FCM_TOKEN = stringPreferencesKey("fcm_token")
        val APPLOCK_ENABLED = booleanPreferencesKey("applock_enabled")
        val APPLOCK_BIOMETRIC = booleanPreferencesKey("applock_biometric")
        val APPLOCK_SALT = stringPreferencesKey("applock_salt")
        val APPLOCK_VERIFIER = stringPreferencesKey("applock_verifier")
        val APPLOCK_FAILED_ATTEMPTS = intPreferencesKey("applock_failed_attempts")
        val APPLOCK_LOCKOUT_UNTIL = longPreferencesKey("applock_lockout_until")
        val LAST_WORKER_SYNC_MS = longPreferencesKey("last_worker_sync_ms")
    }

    val themeModeFlow: Flow<CampusThemeMode> = appContext.campusDataStore.data.map { prefs ->
        CampusThemeMode.fromKey(prefs[Keys.THEME_MODE])
    }

    val brightnessModeFlow: Flow<CampusBrightnessMode> = appContext.campusDataStore.data.map { prefs ->
        CampusBrightnessMode.fromKey(prefs[Keys.BRIGHTNESS_MODE])
    }

    val notificationPrefsFlow: Flow<NotificationPreferences> = appContext.campusDataStore.data.map { prefs ->
        NotificationPreferences(
            notifyInactiveChannels = prefs[Keys.NOTIFY_CHANNELS] ?: true,
            notifyDirectMessages = prefs[Keys.NOTIFY_DMS] ?: true,
            notifyBroadcasts = prefs[Keys.NOTIFY_BROADCASTS] ?: true,
            notifyArcade = prefs[Keys.NOTIFY_ARCADE] ?: true,
            notifySecurity = prefs[Keys.NOTIFY_SECURITY] ?: true,
            playChimeSound = prefs[Keys.PLAY_CHIME] ?: true
        )
    }

    val arcadeHighScoresFlow: Flow<ArcadeHighScores> = appContext.campusDataStore.data.map { prefs ->
        ArcadeHighScores(
            snake = prefs[Keys.SCORE_SNAKE] ?: 0,
            space = prefs[Keys.SCORE_SPACE] ?: 0,
            flappy = prefs[Keys.SCORE_FLAPPY] ?: 0,
            brick = prefs[Keys.SCORE_BRICK] ?: 0
        )
    }

    val dismissedBroadcastSigFlow: Flow<String> = appContext.campusDataStore.data.map { prefs ->
        prefs[Keys.DISMISSED_BROADCAST] ?: ""
    }

    val appLockStateFlow: Flow<AppLockState> = appContext.campusDataStore.data.map { prefs ->
        val salt = prefs[Keys.APPLOCK_SALT] ?: ""
        val verifier = prefs[Keys.APPLOCK_VERIFIER] ?: ""
        AppLockState(
            enabled = (prefs[Keys.APPLOCK_ENABLED] ?: false) && verifier.isNotBlank(),
            biometricEnabled = prefs[Keys.APPLOCK_BIOMETRIC] ?: true,
            hasPin = verifier.isNotBlank(),
            pinSalt = salt,
            pinVerifier = verifier,
            failedAttempts = prefs[Keys.APPLOCK_FAILED_ATTEMPTS] ?: 0,
            lockoutUntilMs = prefs[Keys.APPLOCK_LOCKOUT_UNTIL] ?: 0L
        )
    }

    suspend fun getOrCreateDeviceSessionId(): String {
        val current = appContext.campusDataStore.data.map { it[Keys.DEVICE_SESSION_ID] }.first()
        if (!current.isNullOrBlank()) return current
        val created = "sess_${UUID.randomUUID().toString().replace("-", "").take(24)}"
        appContext.campusDataStore.edit { it[Keys.DEVICE_SESSION_ID] = created }
        return created
    }

    suspend fun rotateDeviceSessionId(): String {
        val created = "sess_${UUID.randomUUID().toString().replace("-", "").take(24)}"
        appContext.campusDataStore.edit { it[Keys.DEVICE_SESSION_ID] = created }
        return created
    }

    suspend fun setFcmToken(token: String) {
        appContext.campusDataStore.edit { it[Keys.FCM_TOKEN] = token }
    }

    suspend fun getFcmToken(): String {
        return appContext.campusDataStore.data.map { it[Keys.FCM_TOKEN] ?: "" }.first()
    }

    suspend fun setThemeMode(mode: CampusThemeMode) {
        appContext.campusDataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setBrightnessMode(mode: CampusBrightnessMode) {
        appContext.campusDataStore.edit { it[Keys.BRIGHTNESS_MODE] = mode.key }
    }

    suspend fun setNotificationPrefs(prefsValue: NotificationPreferences) {
        appContext.campusDataStore.edit {
            it[Keys.NOTIFY_CHANNELS] = prefsValue.notifyInactiveChannels
            it[Keys.NOTIFY_DMS] = prefsValue.notifyDirectMessages
            it[Keys.NOTIFY_BROADCASTS] = prefsValue.notifyBroadcasts
            it[Keys.NOTIFY_ARCADE] = prefsValue.notifyArcade
            it[Keys.NOTIFY_SECURITY] = prefsValue.notifySecurity
            it[Keys.PLAY_CHIME] = prefsValue.playChimeSound
        }
    }

    suspend fun setDismissedBroadcastSignature(sig: String) {
        appContext.campusDataStore.edit { it[Keys.DISMISSED_BROADCAST] = sig }
    }

    suspend fun updateHighScoreIfBetter(gameKey: String, score: Int) {
        val key = when (gameKey) {
            "snake" -> Keys.SCORE_SNAKE
            "space" -> Keys.SCORE_SPACE
            "flappy" -> Keys.SCORE_FLAPPY
            "brick" -> Keys.SCORE_BRICK
            else -> return
        }
        appContext.campusDataStore.edit { prefs ->
            val current = prefs[key] ?: 0
            if (score > current) {
                prefs[key] = score
            }
        }
    }

    suspend fun configureAppLockPin(pin: String, biometricEnabled: Boolean) {
        val record = withContext(Dispatchers.Default) {
            AppLockCrypto.createPinRecord(pin, useKeystore = true)
        }
        appContext.campusDataStore.edit { prefs ->
            prefs[Keys.APPLOCK_ENABLED] = true
            prefs[Keys.APPLOCK_BIOMETRIC] = biometricEnabled
            prefs[Keys.APPLOCK_SALT] = record.saltBase64
            prefs[Keys.APPLOCK_VERIFIER] = record.wrappedVerifierBase64
            prefs[Keys.APPLOCK_FAILED_ATTEMPTS] = 0
            prefs[Keys.APPLOCK_LOCKOUT_UNTIL] = 0L
        }
    }

    suspend fun disableAppLock() {
        appContext.campusDataStore.edit { prefs ->
            prefs[Keys.APPLOCK_ENABLED] = false
            prefs.remove(Keys.APPLOCK_SALT)
            prefs.remove(Keys.APPLOCK_VERIFIER)
            prefs[Keys.APPLOCK_FAILED_ATTEMPTS] = 0
            prefs[Keys.APPLOCK_LOCKOUT_UNTIL] = 0L
        }
    }

    suspend fun verifyAndRecordAttempt(
        candidatePin: String,
        nowMs: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        return verifyAndRecordAttemptResult(candidatePin, nowMs).verified
    }

    suspend fun verifyAndRecordAttemptResult(
        candidatePin: String,
        nowMs: Long = SystemClock.elapsedRealtime()
    ): PinVerifyResult {
        val state = appLockStateFlow.first()
        val effectiveLockoutUntil = effectiveLockoutUntilMs(
            lockoutUntilMs = state.lockoutUntilMs,
            failedAttempts = state.failedAttempts,
            nowMs = nowMs
        )
        if (effectiveLockoutUntil != state.lockoutUntilMs && state.lockoutUntilMs > 0L) {
            appContext.campusDataStore.edit { prefs ->
                prefs[Keys.APPLOCK_LOCKOUT_UNTIL] = effectiveLockoutUntil
            }
        }
        if (nowMs < effectiveLockoutUntil) {
            return PinVerifyResult(
                verified = false,
                failedAttempts = state.failedAttempts,
                lockoutUntilMs = effectiveLockoutUntil
            )
        }
        val valid = withContext(Dispatchers.Default) {
            AppLockCrypto.verifyPin(
                candidatePin = candidatePin,
                saltBase64 = state.pinSalt,
                storedWrappedVerifierBase64 = state.pinVerifier,
                useKeystore = true
            )
        }
        var updatedAttempts = state.failedAttempts
        var updatedLockoutUntil = effectiveLockoutUntil
        appContext.campusDataStore.edit { prefs ->
            if (valid) {
                updatedAttempts = 0
                updatedLockoutUntil = 0L
                prefs[Keys.APPLOCK_FAILED_ATTEMPTS] = 0
                prefs[Keys.APPLOCK_LOCKOUT_UNTIL] = 0L
            } else {
                val nextAttempts = (prefs[Keys.APPLOCK_FAILED_ATTEMPTS] ?: 0) + 1
                val lockoutMs = AppLockCrypto.computeLockoutDurationMs(nextAttempts)
                val nextLockout = if (lockoutMs > 0L) nowMs + lockoutMs else 0L
                updatedAttempts = nextAttempts
                updatedLockoutUntil = nextLockout
                prefs[Keys.APPLOCK_FAILED_ATTEMPTS] = nextAttempts
                prefs[Keys.APPLOCK_LOCKOUT_UNTIL] = nextLockout
            }
        }
        return PinVerifyResult(
            verified = valid,
            failedAttempts = updatedAttempts,
            lockoutUntilMs = updatedLockoutUntil
        )
    }

    companion object {
        private const val MAX_LOCKOUT_DURATION_MS = 300_000L
        const val MAX_LOCAL_BOOKMARKS = 200

        fun effectiveLockoutUntilMs(lockoutUntilMs: Long, failedAttempts: Int, nowMs: Long): Long {
            if (lockoutUntilMs <= 0L) return 0L
            if (lockoutUntilMs - nowMs > MAX_LOCKOUT_DURATION_MS) {
                val duration = AppLockCrypto.computeLockoutDurationMs(failedAttempts)
                return if (duration > 0L) nowMs + duration else 0L
            }
            return lockoutUntilMs
        }

        private fun bookmarksKeyFor(uid: String): Preferences.Key<String> {
            val safeUid = uid.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(128).ifBlank { "default" }
            return stringPreferencesKey("local_bookmarks_$safeUid")
        }

        internal fun encodeBookmarksJson(bookmarks: List<LocalBookmark>): String {
            val arr = JSONArray()
            bookmarks.take(MAX_LOCAL_BOOKMARKS).forEach { b ->
                val obj = JSONObject().apply {
                    put("messageId", b.messageId)
                    put("roomId", b.roomId)
                    put("roomType", b.roomType)
                    put("roomLabel", b.roomLabel)
                    if (!b.peerUid.isNullOrBlank()) put("peerUid", b.peerUid)
                    put("senderName", b.senderName)
                    put("excerpt", b.excerpt)
                    put("hasImage", b.hasImage)
                    put("messageTimestampMs", b.messageTimestampMs)
                    put("savedAtMs", b.savedAtMs)
                }
                arr.put(obj)
            }
            return arr.toString()
        }

        internal fun decodeBookmarksJson(raw: String?): List<LocalBookmark> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val messageId = obj.optString("messageId", "")
                        val roomId = obj.optString("roomId", "")
                        val roomType = obj.optString("roomType", "")
                        if (messageId.isBlank() || roomId.isBlank() || roomType.isBlank()) continue
                        add(
                            LocalBookmark(
                                messageId = messageId,
                                roomId = roomId,
                                roomType = roomType,
                                roomLabel = obj.optString("roomLabel", roomId),
                                peerUid = obj.optString("peerUid", "").takeIf { it.isNotBlank() },
                                senderName = obj.optString("senderName", "Student"),
                                excerpt = obj.optString("excerpt", ""),
                                hasImage = obj.optBoolean("hasImage", false),
                                messageTimestampMs = obj.optLong("messageTimestampMs", 0L),
                                savedAtMs = obj.optLong("savedAtMs", 0L)
                            )
                        )
                    }
                }.sortedByDescending { it.savedAtMs }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    fun observeLocalBookmarks(uid: String): Flow<List<LocalBookmark>> =
        appContext.campusDataStore.data.map { prefs ->
            decodeBookmarksJson(prefs[bookmarksKeyFor(uid)])
        }

    suspend fun toggleLocalBookmark(uid: String, bookmark: LocalBookmark): Boolean {
        val key = bookmarksKeyFor(uid)
        var added = false
        appContext.campusDataStore.edit { prefs ->
            val current = decodeBookmarksJson(prefs[key]).toMutableList()
            val existingIdx = current.indexOfFirst { it.key == bookmark.key }
            if (existingIdx >= 0) {
                current.removeAt(existingIdx)
                added = false
            } else {
                val entry = if (bookmark.savedAtMs > 0L) bookmark else bookmark.copy(savedAtMs = System.currentTimeMillis())
                current.add(0, entry)
                added = true
            }
            prefs[key] = encodeBookmarksJson(current.sortedByDescending { it.savedAtMs }.take(MAX_LOCAL_BOOKMARKS))
        }
        return added
    }

    suspend fun removeLocalBookmark(uid: String, bookmarkKey: String) {
        val key = bookmarksKeyFor(uid)
        appContext.campusDataStore.edit { prefs ->
            val updated = decodeBookmarksJson(prefs[key]).filterNot { it.key == bookmarkKey }
            prefs[key] = encodeBookmarksJson(updated)
        }
    }

    suspend fun clearLocalBookmarks(uid: String) {
        val key = bookmarksKeyFor(uid)
        appContext.campusDataStore.edit { prefs ->
            prefs.remove(key)
        }
    }

    suspend fun setLastWorkerSyncMs(ms: Long) {
        appContext.campusDataStore.edit { it[Keys.LAST_WORKER_SYNC_MS] = ms }
    }

    suspend fun getLastWorkerSyncMs(): Long {
        return appContext.campusDataStore.data.map { it[Keys.LAST_WORKER_SYNC_MS] ?: 0L }.first()
    }
}
