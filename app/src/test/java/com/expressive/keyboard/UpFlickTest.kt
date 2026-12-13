package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpFlickTest {
    @Test fun accidentalFastMovementDoesNotSelectSymbol() {
        assertFalse(isIntentionalUpFlick(0f, -40f, 20f, 40L))
        assertFalse(isIntentionalUpFlick(0f, -10f, 20f, 100L))
        assertFalse(isIntentionalUpFlick(30f, -40f, 20f, 100L))
    }

    @Test fun deliberateUpwardSwipeSelectsSymbol() {
        assertTrue(isIntentionalUpFlick(5f, -40f, 20f, 100L))
    }
    @Test fun singlePositionJumpDoesNotSelectSymbol() {
        val flick = UpFlick(20f)
        flick.move(Offset(0f, -39f), 90L)
        assertFalse(flick.released(Offset(0f, -42f), 100L))
    }

    @Test fun flickNeedsMovementBeforeReleaseAndCannotLinger() {
        val flick = UpFlick(20f)
        flick.move(Offset(2f, -13f), 52L)
        flick.move(Offset(3f, -27f), 80L)
        assertTrue(flick.released(Offset(5f, -35f), 100L))
        assertFalse(flick.released(Offset(5f, -35f), 300L))
        flick.move(Offset(3f, -17f), 120L)
        assertFalse(flick.released(Offset(5f, -35f), 140L))
    }
}
