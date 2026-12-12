package com.example

import com.example.security.AppLockCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppLockCryptoTest {

    @Test
    fun `pbkdf2 pin record verifies exact pin and rejects wrong pins`() {
        val record1 = AppLockCrypto.createPinRecord("2580", useKeystore = false)
        val record2 = AppLockCrypto.createPinRecord("2580", useKeystore = false)

        assertNotEquals(record1.saltBase64, record2.saltBase64)
        assertNotEquals(record1.wrappedVerifierBase64, record2.wrappedVerifierBase64)
        assertFalse(record1.wrappedVerifierBase64.contains("2580"))

        assertTrue(AppLockCrypto.verifyPin("2580", record1.saltBase64, record1.wrappedVerifierBase64, useKeystore = false))
        assertFalse(AppLockCrypto.verifyPin("2581", record1.saltBase64, record1.wrappedVerifierBase64, useKeystore = false))
        assertFalse(AppLockCrypto.verifyPin("", record1.saltBase64, record1.wrappedVerifierBase64, useKeystore = false))
    }

    @Test
    fun `keystore path wraps or falls back safely on jvm`() {
        val record = AppLockCrypto.createPinRecord("135790", useKeystore = true)
        assertTrue(AppLockCrypto.verifyPin("135790", record.saltBase64, record.wrappedVerifierBase64, useKeystore = true))
        assertFalse(AppLockCrypto.verifyPin("000000", record.saltBase64, record.wrappedVerifierBase64, useKeystore = true))
    }

    @Test
    fun `pbkdf2 verifier carries 0x00 format prefix and rejects corrupted payloads`() {
        val record = AppLockCrypto.createPinRecord("2580", useKeystore = false)
        val decoded = android.util.Base64.decode(record.wrappedVerifierBase64, android.util.Base64.NO_WRAP)
        assertEquals(0x00.toByte(), decoded[0])
        assertTrue(decoded.size > 1)

        assertFalse(AppLockCrypto.verifyPin("2580", "not-valid-base64!", record.wrappedVerifierBase64, useKeystore = false))
        assertFalse(AppLockCrypto.verifyPin("2580", record.saltBase64, "AAAA", useKeystore = false))
    }

    @Test
    fun `progressive lockout durations escalate after 5, 8, and 10 failed attempts`() {
        assertEquals(0L, AppLockCrypto.computeLockoutDurationMs(0))
        assertEquals(0L, AppLockCrypto.computeLockoutDurationMs(4))
        assertEquals(30_000L, AppLockCrypto.computeLockoutDurationMs(5))
        assertEquals(30_000L, AppLockCrypto.computeLockoutDurationMs(7))
        assertEquals(120_000L, AppLockCrypto.computeLockoutDurationMs(8))
        assertEquals(120_000L, AppLockCrypto.computeLockoutDurationMs(9))
        assertEquals(300_000L, AppLockCrypto.computeLockoutDurationMs(10))
        assertEquals(300_000L, AppLockCrypto.computeLockoutDurationMs(15))
    }
}
