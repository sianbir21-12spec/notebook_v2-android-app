package com.example

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.example.data.model.CAMPUS_SCOPE_DEFAULT
import com.example.data.model.INACTIVE_IDLE_THRESHOLD_MS
import com.example.data.model.LastSeenRecord
import com.example.data.model.PresenceConnection
import com.example.data.model.PresenceRecord
import com.example.data.model.PresenceState
import com.example.data.model.STALE_CONNECTION_THRESHOLD_MS
import com.example.data.model.UserAvailability
import com.example.data.model.UserProfile
import com.example.data.model.UserStatus
import com.example.data.model.resolveEffectivePresence
import com.example.data.repository.PresenceAggregator
import com.example.data.repository.PresenceLifecycleTracker
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class PresenceLogicTest {

    private class FakeLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun `multi-device aggregation keeps user online if at least one connection is online`() {
        val now = 1_700_000_000_000L
        val connections = listOf(
            PresenceConnection(
                sessionId = "phone_1",
                uid = "u1",
                state = PresenceState.AWAY.raw,
                lastHeartbeatAt = Timestamp(Date(now - 5_000L))
            ),
            PresenceConnection(
                sessionId = "tablet_2",
                uid = "u1",
                state = PresenceState.ONLINE.raw,
                lastHeartbeatAt = Timestamp(Date(now - 2_000L))
            )
        )
        val (state, count) = PresenceAggregator.computeAggregateState(connections, isHidden = false, nowMs = now)
        assertEquals(PresenceState.ONLINE, state)
        assertEquals(2, count)
    }

    @Test
    fun `multi-device aggregation picks inactive over away when no device is online`() {
        val now = 1_700_000_000_000L
        val connections = listOf(
            PresenceConnection(
                sessionId = "s1",
                uid = "u1",
                state = PresenceState.AWAY.raw,
                lastHeartbeatAt = Timestamp(Date(now - 10_000L))
            ),
            PresenceConnection(
                sessionId = "s2",
                uid = "u1",
                state = PresenceState.INACTIVE.raw,
                lastHeartbeatAt = Timestamp(Date(now - 10_000L))
            )
        )
        val (state, count) = PresenceAggregator.computeAggregateState(connections, isHidden = false, nowMs = now)
        assertEquals(PresenceState.INACTIVE, state)
        assertEquals(2, count)
    }

    @Test
    fun `all stale connections resolve to offline with zero count`() {
        val now = 1_700_000_000_000L
        val connections = listOf(
            PresenceConnection(
                sessionId = "s1",
                uid = "u1",
                state = PresenceState.ONLINE.raw,
                lastHeartbeatAt = Timestamp(Date(now - STALE_CONNECTION_THRESHOLD_MS - 5_000L))
            )
        )
        val (state, count) = PresenceAggregator.computeAggregateState(connections, isHidden = false, nowMs = now)
        assertEquals(PresenceState.OFFLINE, state)
        assertEquals(0, count)
    }

    @Test
    fun `hidden privacy overrides active connections to offline zero`() {
        val now = 1_700_000_000_000L
        val connections = listOf(
            PresenceConnection(
                sessionId = "s1",
                uid = "u1",
                state = PresenceState.ONLINE.raw,
                lastHeartbeatAt = Timestamp(Date(now))
            )
        )
        val (state, count) = PresenceAggregator.computeAggregateState(connections, isHidden = true, nowMs = now)
        assertEquals(PresenceState.OFFLINE, state)
        assertEquals(0, count)
    }

    @Test
    fun `lifecycle tracker transitions online to inactive to away to online`() {
        val tracker = PresenceLifecycleTracker()
        val owner = FakeLifecycleOwner()
        val t0 = System.currentTimeMillis()
        tracker.recordUserInteraction(t0)

        assertEquals(PresenceState.ONLINE, tracker.computeDeviceState(t0 + 10_000L))
        assertEquals(PresenceState.INACTIVE, tracker.computeDeviceState(t0 + INACTIVE_IDLE_THRESHOLD_MS + 1_000L))

        tracker.onStop(owner)
        assertEquals(PresenceState.AWAY, tracker.computeDeviceState(t0 + 1_000L))

        tracker.onStart(owner)
        assertEquals(PresenceState.ONLINE, tracker.computeDeviceState(System.currentTimeMillis()))
    }

    @Test
    fun `resolveEffectivePresence respects lastSeen privacy and stale timestamps`() {
        val now = 1_700_000_000_000L
        val activePresence = PresenceRecord(
            uid = "u1",
            campusScope = CAMPUS_SCOPE_DEFAULT,
            state = PresenceState.ONLINE.raw,
            availability = UserAvailability.STUDYING.raw,
            visibility = "campus",
            activeConnectionCount = 1,
            updatedAt = Timestamp(Date(now - 5_000L))
        )
        val hiddenLastSeen = LastSeenRecord(
            uid = "u1",
            campusScope = CAMPUS_SCOPE_DEFAULT,
            visibleToCampus = false,
            lastActiveAt = Timestamp(Date(now - 5_000L))
        )
        val resolvedHiddenLastSeen = resolveEffectivePresence(activePresence, hiddenLastSeen, null, now)
        assertEquals(PresenceState.ONLINE, resolvedHiddenLastSeen.state)
        assertEquals(UserAvailability.STUDYING, resolvedHiddenLastSeen.availability)
        assertFalse(resolvedHiddenLastSeen.isHidden)
        assertNull(resolvedHiddenLastSeen.lastSeenAtMs)

        val hiddenPresence = activePresence.copy(visibility = "hidden")
        val resolvedHidden = resolveEffectivePresence(hiddenPresence, hiddenLastSeen.copy(visibleToCampus = true), null, now)
        assertEquals(PresenceState.OFFLINE, resolvedHidden.state)
        assertTrue(resolvedHidden.isHidden)
        assertNull(resolvedHidden.lastSeenAtMs)

        val legacy = UserProfile(
            uid = "legacy_1",
            status = UserStatus.STUDYING.raw,
            lastSeen = Timestamp(Date(now - 10_000L))
        )
        val resolvedLegacy = resolveEffectivePresence(null, null, legacy, now)
        assertEquals(PresenceState.ONLINE, resolvedLegacy.state)
        assertEquals(UserAvailability.STUDYING, resolvedLegacy.availability)
    }
}
