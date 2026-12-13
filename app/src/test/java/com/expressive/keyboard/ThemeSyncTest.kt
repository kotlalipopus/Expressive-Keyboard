package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeSyncTest {

    @Test
    fun legacyUpgradeUpdatesActiveLiquidGlassThemeAndDropsChangedOptionsOnly() {
        val currGlass = ThemeSync.ThemeSnapshot(
            id = "builtin.liquid-glass",
            skinHash = "newHash",
            corner = 10.5f,
            shapeId = ExpressiveShapePreset.CIRCLE.id,
            windowBlur = "THEME",
            options = mapOf(
                "tint" to "newTint",
                "glass.frost" to "newFrost",
                "followAccent" to "sameFollow",
                "hideHints" to "sameHints"
            )
        )
        val diff = ThemeSync.computeDiff(
            previous = null,
            current = mapOf("builtin.liquid-glass" to currGlass),
            activeSkinId = "builtin.liquid-glass",
            activeWindowBlur = "OFF",
            savedSkinOptions = mapOf(
                "builtin.liquid-glass" to setOf("tint", "glass.frost", "glass.grain", "followAccent", "hideHints")
            ),
            isExistingUserUpgrade = true
        )
        assertTrue(diff.hasChanges)
        assertEquals(10.5f, diff.newCorner)
        assertEquals("THEME", diff.newWindowBlur)
        val removed = diff.skinOptionsToRemove["builtin.liquid-glass"].orEmpty()
        assertTrue("tint" in removed)
        assertTrue("glass.frost" in removed)
        assertTrue("glass.grain" in removed)
        assertFalse("followAccent" in removed)
        assertFalse("hideHints" in removed)
    }

    @Test
    fun futureUpdateResetsOnlyChangedOptionsAndChangedDesignFields() {
        val prev = ThemeSync.ThemeSnapshot(
            id = "builtin.nothing",
            skinHash = "h1",
            corner = 14f,
            shapeId = ExpressiveShapePreset.CIRCLE.id,
            windowBlur = "",
            options = mapOf("dots" to "v1", "followAccent" to "v1", "hideHints" to "v1")
        )
        val curr = prev.copy(
            skinHash = "h2",
            corner = 10f,
            options = mapOf("dots" to "v2", "followAccent" to "v1", "hideHints" to "v1")
        )
        val diff = ThemeSync.computeDiff(
            previous = mapOf("builtin.nothing" to prev),
            current = mapOf("builtin.nothing" to curr),
            activeSkinId = "builtin.nothing",
            activeWindowBlur = "OFF",
            savedSkinOptions = mapOf("builtin.nothing" to setOf("dots", "followAccent", "hideHints")),
            isExistingUserUpgrade = true
        )
        assertTrue(diff.hasChanges)
        assertEquals(10f, diff.newCorner)
        assertNull(diff.newShape)
        assertNull(diff.newWindowBlur)
        assertEquals(setOf("dots"), diff.skinOptionsToRemove["builtin.nothing"])
    }

    @Test
    fun unchangedThemeProducesNoChanges() {
        val snap = ThemeSync.ThemeSnapshot(
            id = "builtin.classic",
            skinHash = "same",
            corner = 6f,
            shapeId = ExpressiveShapePreset.CIRCLE.id,
            windowBlur = "",
            options = mapOf("followAccent" to "v1")
        )
        val diff = ThemeSync.computeDiff(
            previous = mapOf("builtin.classic" to snap),
            current = mapOf("builtin.classic" to snap),
            activeSkinId = "builtin.classic",
            activeWindowBlur = "OFF",
            savedSkinOptions = mapOf("builtin.classic" to setOf("followAccent")),
            isExistingUserUpgrade = true
        )
        assertFalse(diff.hasChanges)
    }
}
