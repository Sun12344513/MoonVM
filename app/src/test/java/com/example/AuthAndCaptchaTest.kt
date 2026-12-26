package com.example

import com.example.moonvm.auth.AccountValidator
import com.example.moonvm.ui.screens.CaptchaChallenge
import com.example.moonvm.ui.screens.CaptchaEngine
import com.example.moonvm.ui.screens.CaptchaKind
import com.example.moonvm.ui.screens.CaptchaResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthAndCaptchaTest {

    @Test
    fun validateUsername_enforcesLengthAndUnderscoreRules() {
        assertTrue(AccountValidator.validateUsername("moon_01").valid)
        assertTrue(AccountValidator.validateUsername("abc").valid)
        assertTrue(AccountValidator.validateUsername("a".repeat(20)).valid)

        assertFalse(AccountValidator.validateUsername("").valid)
        assertFalse(AccountValidator.validateUsername("ab").valid)
        assertFalse(AccountValidator.validateUsername("a".repeat(21)).valid)
        assertFalse(AccountValidator.validateUsername("_abc").valid)
        assertFalse(AccountValidator.validateUsername("abc_").valid)
        assertFalse(AccountValidator.validateUsername("a_b_c").valid)
        assertFalse(AccountValidator.validateUsername("bad name").valid)
    }

    @Test
    fun validateEmail_acceptsValidAndRejectsInvalid() {
        assertNull(AccountValidator.validateEmail("user@example.com"))
        assertNull(AccountValidator.validateEmail("moon.dev+1@sub.domain.org"))
        assertNotNull(AccountValidator.validateEmail(""))
        assertNotNull(AccountValidator.validateEmail("invalid-email"))
        assertNotNull(AccountValidator.validateEmail("user@localhost"))
    }

    @Test
    fun captchaEngine_hasNoPuzzleAndRotatesAllFourHardKinds() {
        assertEquals(4, CaptchaKind.entries.size)
        assertFalse(CaptchaKind.entries.any { it.name.contains("PUZZLE") || it.name.contains("SLIDER") })
        CaptchaKind.entries.forEach { kind ->
            val challenge = CaptchaEngine.generate(kind, nowMs = 1000L)
            assertEquals(kind, challenge.kind)
            assertNotEquals(kind, CaptchaEngine.nextDifferentKind(kind))
        }
    }

    @Test
    fun captchaEngine_rejectsInstantBotAndExpiredSubmissions() {
        val challenge = CaptchaEngine.generate(CaptchaKind.DISTORTED_TEXT, nowMs = 5000L) as CaptchaChallenge.DistortedText
        assertEquals(CaptchaEngine.TEXT_LENGTH, challenge.code.length)
        val fastResult = CaptchaEngine.verify(
            challenge = challenge,
            response = CaptchaResponse(textInput = challenge.code),
            nowMs = 5000L + CaptchaEngine.MIN_HUMAN_INTERACTION_MS - 1L
        )
        assertFalse(fastResult.passed)
        assertFalse(fastResult.expired)

        val expiredResult = CaptchaEngine.verify(
            challenge = challenge,
            response = CaptchaResponse(textInput = challenge.code),
            nowMs = 5000L + CaptchaEngine.MAX_CHALLENGE_AGE_MS + 1L
        )
        assertFalse(expiredResult.passed)
        assertTrue(expiredResult.expired)
    }

    @Test
    fun captchaEngine_distortedTextVerification() {
        val challenge = CaptchaEngine.generate(CaptchaKind.DISTORTED_TEXT, nowMs = 1000L) as CaptchaChallenge.DistortedText
        assertTrue(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(textInput = challenge.code.lowercase()),
                nowMs = 4500L
            ).passed
        )
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(textInput = "WRONG12"),
                nowMs = 4500L
            ).passed
        )
    }

    @Test
    fun captchaEngine_mathExprVerification() {
        val challenge = CaptchaEngine.generate(CaptchaKind.MATH_EXPR, nowMs = 1000L) as CaptchaChallenge.MathExpr
        assertTrue(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(textInput = challenge.answer.toString()),
                nowMs = 4500L
            ).passed
        )
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(textInput = (challenge.answer + 1).toString()),
                nowMs = 4500L
            ).passed
        )
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(textInput = "abc"),
                nowMs = 4500L
            ).passed
        )
    }

    @Test
    fun captchaEngine_oddIconMatrixVerification() {
        val challenge = CaptchaEngine.generate(CaptchaKind.ODD_ICON, nowMs = 1000L) as CaptchaChallenge.OddIcon
        assertEquals(CaptchaEngine.ODD_GRID_SIZE, challenge.tileJitters.size)
        assertTrue(challenge.oddTilePosition in 0 until CaptchaEngine.ODD_GRID_SIZE)
        assertTrue(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(selectedTileIndex = challenge.oddTilePosition),
                nowMs = 4000L
            ).passed
        )
        val wrongPos = (challenge.oddTilePosition + 1) % CaptchaEngine.ODD_GRID_SIZE
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(selectedTileIndex = wrongPos),
                nowMs = 4000L
            ).passed
        )
    }

    @Test
    fun captchaEngine_sequenceTapBlocksFastBotAndWrongOrder() {
        val challenge = CaptchaEngine.generate(CaptchaKind.SEQUENCE_TAP, nowMs = 1000L) as CaptchaChallenge.SequenceTap
        assertEquals(CaptchaEngine.SEQ_GRID_SIZE, challenge.tileGlyphIds.size)
        assertEquals(3, challenge.targetOrderIndices.size)
        assertEquals(3, challenge.targetOrderIndices.toSet().size)

        // Rapid bot taps (< MIN_SEQ_GAP_MS) rejected even when order is exact
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(
                    sequenceIndices = challenge.targetOrderIndices,
                    sequenceTapTimestampsMs = listOf(2000L, 2020L, 2040L)
                ),
                nowMs = 4000L
            ).passed
        )
        // Wrong order rejected
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(
                    sequenceIndices = challenge.targetOrderIndices.reversed(),
                    sequenceTapTimestampsMs = listOf(2000L, 2500L, 3000L)
                ),
                nowMs = 4000L
            ).passed
        )
        // Exact order with natural timing passes
        assertTrue(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(
                    sequenceIndices = challenge.targetOrderIndices,
                    sequenceTapTimestampsMs = listOf(2000L, 2450L, 2950L)
                ),
                nowMs = 4000L
            ).passed
        )
    }
}
