package com.example

import com.example.data.model.ArcadeValidation
import com.example.data.model.GroupValidation
import com.example.data.model.LocalBookmark
import com.example.data.model.MAX_GROUP_MEMBERS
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
        assertEquals("+33612345678", PhoneAuthValidation.formatE164("+33", "6 12 34 56 78"))
        assertEquals("+819012345678", PhoneAuthValidation.formatE164("81", "90-1234-5678"))
        assertEquals("", PhoneAuthValidation.formatE164("", "5551234567"))

        assertTrue(PhoneAuthValidation.isValidE164("+15551234567"))
        assertTrue(PhoneAuthValidation.isValidE164("+447911123456"))
        assertTrue(PhoneAuthValidation.isValidE164("+33612345678"))
        assertTrue(PhoneAuthValidation.isValidE164("+819012345678"))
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
        assertTrue(ArcadeValidation.isPlausibleRun("snake", 10, 3_000L))

        // Reject sub-3s runs, zero/negative scores, implausible rate, and non-classic games
        assertFalse(ArcadeValidation.isPlausibleRun("snake", 10, 1_500L))
        assertFalse(ArcadeValidation.isPlausibleRun("snake", 0, 20_000L))
        assertFalse(ArcadeValidation.isPlausibleRun("snake", -10, 20_000L))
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

    @Test
    fun `reaction map enforces 20 emoji type cap while allowing toggles on existing emojis`() {
        val fullMap = (1..20).associate { "e$it" to listOf("u1") }
        val rejectedNew = com.example.data.repository.ChatRepository.computeUpdatedReactions(fullMap, "u2", "e21")
        assertTrue(rejectedNew.isFailure)

        val addedToExisting = com.example.data.repository.ChatRepository.computeUpdatedReactions(fullMap, "u2", "e1")
        assertTrue(addedToExisting.isSuccess)
        assertEquals(listOf("u1", "u2"), addedToExisting.getOrThrow()["e1"])

        val removedExisting = com.example.data.repository.ChatRepository.computeUpdatedReactions(fullMap, "u1", "e1")
        assertTrue(removedExisting.isSuccess)
        assertFalse("e1" in removedExisting.getOrThrow())
    }

    @Test
    fun `reaction subcollection helpers aggregate records and enforce 20 emoji cap`() {
        val fullAggregated = (1..20).associate { "e$it" to listOf("u1") }
        val rejected = com.example.data.repository.ChatRepository.computeUpdatedUserReactionEmojis(
            currentUserEmojis = listOf("e1"),
            allMessageReactions = fullAggregated,
            emoji = "e21"
        )
        assertTrue(rejected.isFailure)

        val toggledOff = com.example.data.repository.ChatRepository.computeUpdatedUserReactionEmojis(
            currentUserEmojis = listOf("e1", "e2"),
            allMessageReactions = fullAggregated,
            emoji = "e1"
        )
        assertEquals(listOf("e2"), toggledOff.getOrThrow())

        val addedExisting = com.example.data.repository.ChatRepository.computeUpdatedUserReactionEmojis(
            currentUserEmojis = listOf("e2"),
            allMessageReactions = fullAggregated,
            emoji = "e3"
        )
        assertEquals(listOf("e2", "e3"), addedExisting.getOrThrow())

        val aggregated = com.example.data.repository.ChatRepository.aggregateReactionRecords(
            listOf(
                com.example.data.model.MessageReaction(uid = "u1", emojis = listOf("👍", "🔥")),
                com.example.data.model.MessageReaction(uid = "u2", emojis = listOf("👍"))
            )
        )
        assertEquals(listOf("u1", "u2"), aggregated["👍"])
        assertEquals(listOf("u1"), aggregated["🔥"])
    }

    @Test
    fun `rich text formatter renders double asterisk as bold and single asterisk as italic`() {
        val palette = com.example.ui.theme.CampusPalette(
            mode = com.example.ui.theme.CampusThemeMode.MIDNIGHT,
            isDark = true,
            sidebarBg = androidx.compose.ui.graphics.Color.Black,
            surfaceElevated = androidx.compose.ui.graphics.Color.Black,
            surfaceCard = androidx.compose.ui.graphics.Color.Black,
            borderSubtle = androidx.compose.ui.graphics.Color.Black,
            accentSoft = androidx.compose.ui.graphics.Color.Black,
            onlineGreen = androidx.compose.ui.graphics.Color.Green,
            inactiveAmber = androidx.compose.ui.graphics.Color.Yellow,
            studyingAmber = androidx.compose.ui.graphics.Color.Yellow,
            awaySlate = androidx.compose.ui.graphics.Color.Gray,
            offlineGray = androidx.compose.ui.graphics.Color.Gray,
            dangerRose = androidx.compose.ui.graphics.Color.Red,
            celebrationViolet = androidx.compose.ui.graphics.Color.Magenta,
            codeBackground = androidx.compose.ui.graphics.Color.DarkGray,
            codeText = androidx.compose.ui.graphics.Color.Cyan,
            mentionBackground = androidx.compose.ui.graphics.Color.Blue,
            mentionText = androidx.compose.ui.graphics.Color.White
        )
        val formatted = com.example.ui.chat.formatChatMessageText(
            raw = "**bold** and *italic*",
            currentUserName = "Alice",
            primaryColor = androidx.compose.ui.graphics.Color.Cyan,
            palette = palette
        )
        assertEquals("bold and italic", formatted.text)
        assertEquals(
            androidx.compose.ui.text.font.FontWeight.Bold,
            formatted.spanStyles.first { it.start == 0 && it.end == 4 }.item.fontWeight
        )
        assertEquals(
            androidx.compose.ui.text.font.FontStyle.Italic,
            formatted.spanStyles.first { it.start == 9 && it.end == 15 }.item.fontStyle
        )
    }

    @Test
    fun `phone verification failure maps Play Integrity and reCAPTCHA errors to setup hint`() {
        val integrityErr = com.example.data.repository.classifyPhoneVerificationFailure(
            rawMessage = "Integrity API error (-9): Binding to the service in the Play Store has failed."
        )
        assertTrue(integrityErr.isConsoleConfigHint)
        assertTrue(integrityErr.message.contains("Play Integrity / reCAPTCHA"))

        val recaptchaErr = com.example.data.repository.classifyPhoneVerificationFailure(
            rawMessage = "No Recaptcha Enterprise siteKey configured for tenant/project *"
        )
        assertTrue(recaptchaErr.isConsoleConfigHint)

        val webCanceledErr = com.example.data.repository.classifyPhoneVerificationFailure(
            rawMessage = "Failed to get reCAPTCHA token with error [The web operation was canceled by the user.]- calling backend without app verification"
        )
        assertTrue(webCanceledErr.isConsoleConfigHint)
        assertTrue(webCanceledErr.message.contains("canceled", ignoreCase = true))

        val tooLongErr = com.example.data.repository.classifyPhoneVerificationFailure(
            rawMessage = "SMS verification code request failed: unknown status code: 17042 TOO_LONG",
            isInvalidCredentials = true
        )
        assertFalse(tooLongErr.isConsoleConfigHint)
        assertTrue(tooLongErr.message.contains("too long", ignoreCase = true))

        val quotaErr = com.example.data.repository.classifyPhoneVerificationFailure(
            rawMessage = "Too many requests",
            isTooManyRequests = true
        )
        assertFalse(quotaErr.isConsoleConfigHint)
    }

    @Test
    fun `phone normalization strips duplicated country codes, trunk zeros, and blocks overlong inputs`() {
        // Pasted E.164 numbers do not double the country code
        assertEquals("+919876543210", PhoneAuthValidation.formatE164("+91", "+91 9876543210"))
        assertEquals("+919876543210", PhoneAuthValidation.formatE164("+91", "919876543210"))
        assertEquals("+15551234567", PhoneAuthValidation.formatE164("+1", "15551234567"))
        assertEquals("+919876543210", PhoneAuthValidation.formatE164("+91", "09876543210"))
        // Legitimate 10-digit Indian number starting with 91 is NOT truncated
        assertEquals("+919123456789", PhoneAuthValidation.formatE164("+91", "9123456789"))

        // Pasted +E.164 auto-splits into matching dropdown country code + national digits
        assertEquals(
            "+91" to "9876543210",
            PhoneAuthValidation.splitPastedE164("+91 9876543210", listOf("+1", "+91", "+44"))
        )
        assertEquals(
            "+33" to "612345678",
            PhoneAuthValidation.splitPastedE164("+33 6 12 34 56 78", listOf("+1", "+91", "+44"))
        )

        // Repeated +1 1 555... still normalizes
        assertEquals("+15551234567", PhoneAuthValidation.formatE164("+1", "+1 1 555 123 4567"))

        // +49 Berlin short number is valid under widened 5..11 range
        assertEquals("+4930123456", PhoneAuthValidation.formatE164("+49", "30 123456"))
        assertTrue(PhoneAuthValidation.isValidForCountry("+49", "30 123456"))

        // +1 11-digit non-CC number preserves all 11 digits, fails validation, and gives plain "too many digits" message
        assertEquals("+199300999438", PhoneAuthValidation.formatE164("+1", "99300999438"))
        assertFalse(PhoneAuthValidation.isValidForCountry("+1", "99300999438"))
        val tooManyDigitsMsg = PhoneAuthValidation.validatePhoneInput("+1", "99300999438")!!
        assertTrue(tooManyDigitsMsg.contains("too many digits", ignoreCase = true))
        assertFalse(tooManyDigitsMsg.contains("repeat the country code", ignoreCase = true))

        // Country-aware validation prevents 17042 TOO_LONG before reaching Firebase
        assertTrue(PhoneAuthValidation.isValidForCountry("+1", "5551234567"))
        assertFalse(PhoneAuthValidation.isValidForCountry("+1", "555123456789"))
        assertTrue(PhoneAuthValidation.isValidForCountry("+91", "9876543210"))
        assertFalse(PhoneAuthValidation.isValidForCountry("+91", "987654321012"))
        assertFalse(PhoneAuthValidation.isValidForCountry("+1", "55512"))
    }

    @Test
    fun `private group validation enforces name, topic, and member bounds`() {
        assertEquals(null, GroupValidation.validateName("AP Chem Study"))
        assertTrue(GroupValidation.validateName("A") != null)
        assertTrue(GroupValidation.validateName("x".repeat(51)) != null)

        assertEquals(null, GroupValidation.validateTopic(""))
        assertEquals(null, GroupValidation.validateTopic("Lab prep"))
        assertTrue(GroupValidation.validateTopic("t".repeat(121)) != null)

        assertTrue(GroupValidation.validateMembers(listOf("u1")) != null)
        assertEquals(null, GroupValidation.validateMembers(listOf("u1", "u2")))
        assertEquals(null, GroupValidation.validateMembers((1..MAX_GROUP_MEMBERS).map { "u$it" }))
        assertTrue(GroupValidation.validateMembers((1..(MAX_GROUP_MEMBERS + 1)).map { "u$it" }) != null)

        val bm = LocalBookmark(
            messageId = "msg42",
            roomId = "grp_1",
            roomType = "group",
            roomLabel = "Study",
            senderName = "Alice",
            excerpt = "Check notes"
        )
        assertEquals("group_grp_1_msg42", bm.key)
    }
}
