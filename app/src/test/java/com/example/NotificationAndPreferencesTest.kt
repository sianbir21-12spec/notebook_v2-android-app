package com.example

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.example.data.model.LocalBookmark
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
        assertNotNull(manager.getNotificationChannel(NotificationHelper.channelIdFor(NotificationCategory.GROUP)))
        assertNotNull(manager.getNotificationChannel(NotificationHelper.channelIdFor(NotificationCategory.BROADCAST)))
        assertNotNull(manager.getNotificationChannel(NotificationHelper.channelIdFor(NotificationCategory.ARCADE)))
        assertNotNull(manager.getNotificationChannel(NotificationHelper.channelIdFor(NotificationCategory.SECURITY)))

        val customPrefs = NotificationPreferences(notifyArcade = false, notifyBroadcasts = true, notifyDirectMessages = false)
        assertFalse(NotificationHelper.shouldNotifyCategory(customPrefs, NotificationCategory.ARCADE))
        assertFalse(NotificationHelper.shouldNotifyCategory(customPrefs, NotificationCategory.GROUP))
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

        val r1 = repo.verifyAndRecordAttemptResult("0000", nowMs = 1_000_000L)
        assertFalse(r1.verified)
        assertEquals(1, r1.failedAttempts)
        assertEquals(0L, r1.lockoutUntilMs)

        repeat(3) { idx ->
            val r = repo.verifyAndRecordAttemptResult("0000", nowMs = 1_000_100L + idx)
            assertFalse(r.verified)
            assertEquals(idx + 2, r.failedAttempts)
        }
        val r5 = repo.verifyAndRecordAttemptResult("0000", nowMs = 1_000_500L)
        assertFalse(r5.verified)
        assertEquals(5, r5.failedAttempts)
        assertTrue(r5.lockoutUntilMs >= 1_000_500L + 29_000L)

        // Attempt during active lockout must still fail without verifying even with correct PIN
        val whileLocked = repo.verifyAndRecordAttemptResult("4927", nowMs = 1_001_000L)
        assertFalse(whileLocked.verified)
        assertEquals(5, whileLocked.failedAttempts)

        // Once lockout expires, exact PIN succeeds and resets failedAttempts
        val unlocked = repo.verifyAndRecordAttemptResult("4927", nowMs = 1_040_000L)
        assertTrue(unlocked.verified)
        assertEquals(0, unlocked.failedAttempts)
        assertEquals(0L, unlocked.lockoutUntilMs)
        assertEquals(0, repo.appLockStateFlow.first().failedAttempts)
    }

    @Test
    fun `notification deep link intent preserves DM peerUid and room extras`() {
        val intent = NotificationHelper.buildDeepLinkIntent(
            context = context,
            deepLinkType = "dm",
            deepLinkRoomId = "peer_uid_42"
        )
        assertEquals("dm", intent.getStringExtra(NotificationHelper.EXTRA_DEEP_LINK_TYPE))
        assertEquals("peer_uid_42", intent.getStringExtra(NotificationHelper.EXTRA_DEEP_LINK_ROOM_ID))
        assertEquals("peer_uid_42", intent.getStringExtra(NotificationHelper.EXTRA_DEEP_LINK_PEER_UID))
    }

    @Test
    fun `deterministic DM notification document ID prioritizes messageId and handles fallback`() {
        assertEquals(
            "dm_msg_abc_123",
            NotificationHelper.buildDmNotificationDocId("dm_a_b", "msg_abc_123", 99999L)
        )
        assertEquals(
            "dm_dm_a_b_99999",
            NotificationHelper.buildDmNotificationDocId("dm_a_b", "", 99999L)
        )
    }

    @Test
    fun `stale pre-reboot lockout timestamp is clamped to bounded duration`() = runBlocking {
        val repo = PreferencesRepository(context)
        repo.configureAppLockPin("4927", biometricEnabled = false)

        // Simulate 5 failed attempts at high uptime (e.g., 10_000_000 ms)
        repeat(5) { idx ->
            repo.verifyAndRecordAttemptResult("0000", nowMs = 10_000_000L + idx)
        }
        // Simulate reboot where elapsedRealtime resets back to 500 ms
        val postReboot = repo.verifyAndRecordAttemptResult("4927", nowMs = 500L)
        assertFalse(postReboot.verified)
        assertTrue(postReboot.lockoutUntilMs <= 500L + 300_000L)

        // After 31 seconds pass post-reboot, correct PIN succeeds cleanly
        val unlockedAfterClamp = repo.verifyAndRecordAttemptResult("4927", nowMs = 31_500L)
        assertTrue(unlockedAfterClamp.verified)
    }

    @Test
    fun `local bookmarks are UID-scoped, support toggle and clear, and handle corrupt JSON safely`() = runBlocking {
        val repo = PreferencesRepository(context)
        repo.clearLocalBookmarks("user_alpha")
        repo.clearLocalBookmarks("user_beta")

        val b1 = LocalBookmark(
            messageId = "m1",
            roomId = "general",
            roomType = "channel",
            roomLabel = "#general",
            senderName = "Alice",
            excerpt = "Midterm study guide is posted",
            hasImage = false,
            messageTimestampMs = 1000L,
            savedAtMs = 2000L
        )
        val b2 = LocalBookmark(
            messageId = "m2",
            roomId = "grp_123",
            roomType = "group",
            roomLabel = "🧪 Physics Lab",
            senderName = "Bob",
            excerpt = "Lab B2 at 3pm",
            hasImage = true,
            messageTimestampMs = 1500L,
            savedAtMs = 2500L
        )

        assertTrue(repo.toggleLocalBookmark("user_alpha", b1))
        assertTrue(repo.toggleLocalBookmark("user_alpha", b2))
        val alphaList = repo.observeLocalBookmarks("user_alpha").first()
        assertEquals(2, alphaList.size)
        assertEquals(b2.key, alphaList.first().key)

        // Different UID has isolated local bookmarks
        assertTrue(repo.observeLocalBookmarks("user_beta").first().isEmpty())

        // Toggling existing item removes it
        assertFalse(repo.toggleLocalBookmark("user_alpha", b1))
        assertEquals(1, repo.observeLocalBookmarks("user_alpha").first().size)

        // Remove by key & clear all
        repo.removeLocalBookmark("user_alpha", b2.key)
        assertTrue(repo.observeLocalBookmarks("user_alpha").first().isEmpty())

        // JSON decode fails safely on corrupt payload and enforces cap
        assertTrue(PreferencesRepository.decodeBookmarksJson("{not-valid-json").isEmpty())
        val many = (1..250).map { i -> b1.copy(messageId = "msg_$i", savedAtMs = i.toLong()) }
        val encoded = PreferencesRepository.encodeBookmarksJson(many)
        assertEquals(PreferencesRepository.MAX_LOCAL_BOOKMARKS, PreferencesRepository.decodeBookmarksJson(encoded).size)
    }
}
