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
    fun captchaEngine_generatesAllFourKindsAndRotates() {
        CaptchaKind.entries.forEach { kind ->
            val challenge = CaptchaEngine.generate(kind, nowMs = 1000L)
            assertEquals(kind, challenge.kind)
            assertNotEquals(kind, CaptchaEngine.nextDifferentKind(kind))
        }
    }

    @Test
    fun captchaEngine_rejectsInstantBotSubmission() {
        val challenge = CaptchaEngine.generate(CaptchaKind.DISTORTED_TEXT, nowMs = 5000L) as CaptchaChallenge.DistortedText
        val fastResult = CaptchaEngine.verify(
            challenge = challenge,
            response = CaptchaResponse(textInput = challenge.code),
            nowMs = 5000L + CaptchaEngine.MIN_HUMAN_INTERACTION_MS - 1L
        )
        assertFalse(fastResult.passed)
        assertNotNull(fastResult.error)
    }

    @Test
    fun captchaEngine_distortedTextVerification() {
        val challenge = CaptchaEngine.generate(CaptchaKind.DISTORTED_TEXT, nowMs = 1000L) as CaptchaChallenge.DistortedText
        assertTrue(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(textInput = challenge.code.lowercase()),
                nowMs = 2500L
            ).passed
        )
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(textInput = "WRONG1"),
                nowMs = 2500L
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
                nowMs = 2500L
            ).passed
        )
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(textInput = (challenge.answer + 1).toString()),
                nowMs = 2500L
            ).passed
        )
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(textInput = "abc"),
                nowMs = 2500L
            ).passed
        )
    }

    @Test
    fun captchaEngine_sliderPuzzleBlocksTeleportAndAcceptsHumanDrag() {
        val challenge = CaptchaEngine.generate(CaptchaKind.SLIDER_PUZZLE, nowMs = 1000L) as CaptchaChallenge.SliderPuzzle
        // Teleport (1 sample, 0ms) must fail even at exact target
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(
                    sliderFraction = challenge.targetFraction,
                    sliderDragSamples = 1,
                    sliderDragDurationMs = 0L
                ),
                nowMs = 2500L
            ).passed
        )
        // Too far from target must fail
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(
                    sliderFraction = challenge.targetFraction - 0.20f,
                    sliderDragSamples = 10,
                    sliderDragDurationMs = 450L
                ),
                nowMs = 2500L
            ).passed
        )
        // Smooth human drag within tolerance passes
        assertTrue(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(
                    sliderFraction = challenge.targetFraction + 0.02f,
                    sliderDragSamples = 8,
                    sliderDragDurationMs = 380L
                ),
                nowMs = 2500L
            ).passed
        )
    }

    @Test
    fun captchaEngine_oddIconVerification() {
        val challenge = CaptchaEngine.generate(CaptchaKind.ODD_ICON, nowMs = 1000L) as CaptchaChallenge.OddIcon
        assertTrue(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(selectedTileIndex = challenge.oddTilePosition),
                nowMs = 2000L
            ).passed
        )
        val wrongPos = (challenge.oddTilePosition + 1) % 9
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(selectedTileIndex = wrongPos),
                nowMs = 2000L
            ).passed
        )
        assertFalse(
            CaptchaEngine.verify(
                challenge,
                CaptchaResponse(selectedTileIndex = -1),
                nowMs = 2000L
            ).passed
        )
    }
}
