package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.CampusThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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
    val playChimeSound: Boolean = true
)

class PreferencesRepository(private val context: Context) {
    private val appContext = context.applicationContext

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val NOTIFY_CHANNELS = booleanPreferencesKey("notify_channels")
        val NOTIFY_DMS = booleanPreferencesKey("notify_dms")
        val PLAY_CHIME = booleanPreferencesKey("play_chime")
        val DISMISSED_BROADCAST = stringPreferencesKey("dismissed_broadcast_sig")
        val SCORE_SNAKE = intPreferencesKey("score_snake")
        val SCORE_SPACE = intPreferencesKey("score_space")
        val SCORE_FLAPPY = intPreferencesKey("score_flappy")
        val SCORE_BRICK = intPreferencesKey("score_brick")
    }

    val themeModeFlow: Flow<CampusThemeMode> = appContext.campusDataStore.data.map { prefs ->
        CampusThemeMode.fromKey(prefs[Keys.THEME_MODE])
    }

    val notificationPrefsFlow: Flow<NotificationPreferences> = appContext.campusDataStore.data.map { prefs ->
        NotificationPreferences(
            notifyInactiveChannels = prefs[Keys.NOTIFY_CHANNELS] ?: true,
            notifyDirectMessages = prefs[Keys.NOTIFY_DMS] ?: true,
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

    suspend fun setThemeMode(mode: CampusThemeMode) {
        appContext.campusDataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setNotificationPrefs(prefsValue: NotificationPreferences) {
        appContext.campusDataStore.edit {
            it[Keys.NOTIFY_CHANNELS] = prefsValue.notifyInactiveChannels
            it[Keys.NOTIFY_DMS] = prefsValue.notifyDirectMessages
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
}
