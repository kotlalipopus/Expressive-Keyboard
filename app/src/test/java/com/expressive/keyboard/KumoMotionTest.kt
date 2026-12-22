package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class KumoMotionTest {
    @Test fun diagonalClosedBuddyDragUsesScreenPixels() {
        val scale = 64f / 106f
        val delta = kumoScreenDrag(Offset(10f / scale, -8f / scale), scale)
        assertEquals(10f, delta.x, 0.0001f)
        assertEquals(-8f, delta.y, 0.0001f)
    }

    @Test fun reversingBelowSlopDoesNotStartDragAndFirstDragHasNoJump() {
        val net = Offset(6f, 4f) + Offset(-6f, -4f) + Offset(2f, -1f)
        assertNull(kumoDragAfterSlop(net, 8f))
        val firstDrag = checkNotNull(kumoDragAfterSlop(Offset(9f, 12f), 5f))
        assertEquals(6f, firstDrag.x, 0.0001f)
        assertEquals(8f, firstDrag.y, 0.0001f)
    }

    @Test fun rotatedAndTinyViewportsKeepTheBuddyInBounds() {
        val portrait = kumoBuddyBounds(360f, 800f, 64f, 14f, 38f, 110f)
        val rotated = kumoBuddyBounds(800f, 360f, 64f, 14f, 38f, 110f)
        assertEquals(Offset(282f, 186f), rotated.clamp(portrait.bottomEnd))
        val tiny = kumoBuddyBounds(52f, 60f, 54f, 14f, 38f, 110f)
        assertEquals(Offset(0f, 6f), tiny.clamp(Offset(100f, -100f)))
    }

    @Test fun imeClampsVisiblePositionWithoutDestroyingRestingPreference() {
        val rest = kumoBuddyBounds(360f, 800f, 64f, 14f, 38f, 110f)
        val ime = kumoBuddyBounds(360f, 800f, 64f, 14f, 38f, 400f)
        val saved = Offset(200f, 610f)
        assertEquals(Offset(200f, 336f), ime.clamp(saved))
        assertEquals(saved, rest.clamp(saved))
        assertEquals(91f, kumoHeroCenterY(200f, 106f, 38f, -120f), 0.0001f)
        assertEquals(30f, kumoHeroCenterY(60f, 106f, 38f, -120f), 0.0001f)
    }

    @Test fun allMascotOscillationsAreSeamlessWhileKeepingTheOriginalSpeed() {
        assertEquals(92_000, KUMO_LIFE_CYCLE_MILLIS)
        for (freq in floatArrayOf(0.85f, 1f, 1.1f, 1.2f, 1.3f, 1.5f, 2.2f, 2.5f, 4f, 16f)) {
            val arbitraryOffset = 0.83f
            assertEquals(sin(arbitraryOffset), sin(KUMO_LIFE_END_PHASE * freq + arbitraryOffset), 0.0002f)
            assertEquals(cos(arbitraryOffset), cos(KUMO_LIFE_END_PHASE * freq + arbitraryOffset), 0.0002f)
        }
    }
}
