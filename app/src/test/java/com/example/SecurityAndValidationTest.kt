package com.example

import com.example.data.model.ArcadeValidation
import com.example.data.model.buildDmRoomId
import com.example.data.repository.PhoneAuthValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityAndValidationTest {

    @Test
    fun `phone validation formats and verifies E164 and 6-digit OTP`() {
        assertEquals("+15551234567", PhoneAuthValidation.formatE164("+1", "(555) 123-4567"))
        assertEquals("+919876543210", PhoneAuthValidation.formatE164("91", "98765 43210"))
        assertEquals("", PhoneAuthValidation.formatE164("", "5551234567"))

        assertTrue(PhoneAuthValidation.isValidE164("+15551234567"))
        assertTrue(PhoneAuthValidation.isValidE164("+447911123456"))
        assertFalse(PhoneAuthValidation.isValidE164("5551234567"))
        assertFalse(PhoneAuthValidation.isValidE164("+0123456789"))
        assertFalse(PhoneAuthValidation.isValidE164("+12345"))

        assertTrue(PhoneAuthValidation.isValidOtpCode("049281"))
        assertFalse(PhoneAuthValidation.isValidOtpCode("12345"))
        assertFalse(PhoneAuthValidation.isValidOtpCode("12345a"))
    }

    @Test
    fun `arcade score validation accepts plausible runs and rejects anomalies`() {
        assertTrue(ArcadeValidation.isPlausibleRun("snake", 120, 30_000L))
        assertTrue(ArcadeValidation.isPlausibleRun("space", 1200, 30_000L))
        assertTrue(ArcadeValidation.isPlausibleRun("flappy", 15, 20_000L))
        assertTrue(ArcadeValidation.isPlausibleRun("brick", 900, 20_000L))

        // Reject sub-3s runs, zero/negative scores, implausible rate, and non-classic games
        assertFalse(ArcadeValidation.isPlausibleRun("snake", 10, 1_500L))
        assertFalse(ArcadeValidation.isPlausibleRun("snake", 0, 20_000L))
        assertFalse(ArcadeValidation.isPlausibleRun("flappy", 200, 5_000L))
        assertFalse(ArcadeValidation.isPlausibleRun("snake", 5_001, 600_000L))
        assertFalse(ArcadeValidation.isPlausibleRun("external_game", 50, 20_000L))
    }

    @Test
    fun `buildDmRoomId is symmetric and sanitized`() {
        val a = buildDmRoomId("uid_alpha", "uid_zeta")
        val b = buildDmRoomId("uid_zeta", "uid_alpha")
        assertEquals(a, b)
        assertEquals("dm_uid_alpha_uid_zeta", a)
    }
}
