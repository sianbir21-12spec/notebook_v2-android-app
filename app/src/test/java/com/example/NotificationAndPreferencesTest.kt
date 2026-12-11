package com.example

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.example.data.model.NotificationCategory
import com.example.data.preferences.NotificationPreferences
import com.example.data.preferences.PreferencesRepository
import com.example.ui.theme.CampusBrightnessMode
import com.example.ui.theme.CampusThemeMode
import com.example.util.NotificationHelper
import com.example.worker.NotificationSyncWorker
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationAndPreferencesTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
    }

    @Test
    fun `notification channels and category filters work under Robolectric`() {
        NotificationHelper.ensureChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNotNull(manager.getNotificationChannel(NotificationHelper.channelIdFor(NotificationCategory.MESSAGE)))
        assertNotNull(manager.getNotificationChannel(NotificationHelper.channelIdFor(NotificationCategory.DM)))
        assertNotNull(manager.getNotificationChannel(NotificationHelper.channelIdFor(NotificationCategory.BROADCAST)))
        assertNotNull(manager.getNotificationChannel(NotificationHelper.channelIdFor(NotificationCategory.ARCADE)))
        assertNotNull(manager.getNotificationChannel(NotificationHelper.channelIdFor(NotificationCategory.SECURITY)))

        val customPrefs = NotificationPreferences(notifyArcade = false, notifyBroadcasts = true)
        assertFalse(NotificationHelper.shouldNotifyCategory(customPrefs, NotificationCategory.ARCADE))
        assertTrue(NotificationHelper.shouldNotifyCategory(customPrefs, NotificationCategory.BROADCAST))
    }

    @Test
    fun `workmanager NotificationSyncWorker exits cleanly when signed out`() = runBlocking {
        val worker = TestListenableWorkerBuilder<NotificationSyncWorker>(context).build()
        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun `preferences repository persists theme mode, brightness mode, and app lock lockout state`() = runBlocking {
        val repo = PreferencesRepository(context)
        repo.setThemeMode(CampusThemeMode.OCEAN)
        repo.setBrightnessMode(CampusBrightnessMode.LIGHT)

        assertEquals(CampusThemeMode.OCEAN, repo.themeModeFlow.first())
        assertEquals(CampusBrightnessMode.LIGHT, repo.brightnessModeFlow.first())
        assertEquals(CampusThemeMode.FOREST, CampusThemeMode.fromKey("forest"))
        assertEquals(CampusBrightnessMode.SYSTEM, CampusBrightnessMode.fromKey("system"))

        repo.configureAppLockPin("4927", biometricEnabled = true)
        val stateAfterSetup = repo.appLockStateFlow.first()
        assertTrue(stateAfterSetup.enabled)
        assertTrue(stateAfterSetup.hasPin)

        assertFalse(repo.verifyAndRecordAttempt("0000", nowMs = 1_000_000L))
        assertEquals(1, repo.appLockStateFlow.first().failedAttempts)
        assertTrue(repo.verifyAndRecordAttempt("4927", nowMs = 1_001_000L))
        assertEquals(0, repo.appLockStateFlow.first().failedAttempts)
    }
}
