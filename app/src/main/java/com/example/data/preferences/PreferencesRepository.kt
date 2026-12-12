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
import com.example.security.AppLockCrypto
import com.example.ui.theme.CampusBrightnessMode
import com.example.ui.theme.CampusThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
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

        fun effectiveLockoutUntilMs(lockoutUntilMs: Long, failedAttempts: Int, nowMs: Long): Long {
            if (lockoutUntilMs <= 0L) return 0L
            if (lockoutUntilMs - nowMs > MAX_LOCKOUT_DURATION_MS) {
                val duration = AppLockCrypto.computeLockoutDurationMs(failedAttempts)
                return if (duration > 0L) nowMs + duration else 0L
            }
            return lockoutUntilMs
        }
    }

    suspend fun setLastWorkerSyncMs(ms: Long) {
        appContext.campusDataStore.edit { it[Keys.LAST_WORKER_SYNC_MS] = ms }
    }

    suspend fun getLastWorkerSyncMs(): Long {
        return appContext.campusDataStore.data.map { it[Keys.LAST_WORKER_SYNC_MS] ?: 0L }.first()
    }
}
