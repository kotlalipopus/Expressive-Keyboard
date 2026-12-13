package com.expressive.keyboard

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class LiquidGlassRegressionTest {
    @Test fun mergeIsOptInAndDoesNotBridgeDiagonalsOrSplitLayouts() {
        assertFalse(KeyboardSettings().glassMerge)
        val key = Rect(0f, 0f, 30f, 40f)
        assertTrue(GlassMerge.adjacent(key, Rect(36f, 0f, 66f, 40f), 14f))
        assertTrue(GlassMerge.adjacent(key, Rect(10f, 48f, 40f, 88f), 14f))
        assertFalse(GlassMerge.adjacent(key, Rect(31f, 42f, 61f, 82f), 14f))
        assertFalse(GlassMerge.adjacent(key, Rect(49f, 0f, 79f, 40f), 14f))
    }

    @Test fun mergedGlassUsesTheSameInsetAndRadiusAsTheKey() {
        val style = KeyStyle(material = SkinMaterial.GLASS, inset = 1f, radius = 8f, pressedRadius = 12f)
        val rect = skinKeyRect(Size(60f, 80f), style, 2f)
        assertEquals(Rect(2f, 2f, 58f, 78f), rect)
        assertEquals(20f, skinKeyRadius(style, rect.minDimension, 3f, 5f, 0.5f, 2f), 0.001f)
    }

    @Test fun fontChoiceRespectsExplicitAppFontUnlessThemeOverridesIt() {
        assertEquals("inter", ThemeOptions.resolveFont("inter", null, false))
        assertNull(ThemeOptions.resolveFont("inter", "auto", true))
        assertNull(ThemeOptions.resolveFont("inter", "app", false))
        assertEquals("inter", ThemeOptions.resolveFont("inter", "theme", true))
        assertEquals("mono", ThemeOptions.resolveFont("inter", "mono", true))
    }

    @Test fun outlineIsVisibleAgainstLightAndDarkBackgrounds() {
        val light = glassOutline(Color.White)
        val dark = glassOutline(Color.Black)
        assertTrue(light.alpha > 0.35f && light.red < 0.5f)
        assertTrue(dark.alpha > 0.35f && dark.red > 0.9f)
    }

    @Test fun systemFeedbackIsDefaultAndCustomSelectionIsPreserved() {
        assertEquals(HapticMode.SYSTEM.id, KeyboardSettings().hapticMode)
        assertEquals(HapticMode.SYSTEM, HapticMode.fromId("unknown"))
        assertEquals(HapticMode.CUSTOM, HapticMode.fromId("CUSTOM"))
    }

    @Test fun darkThemeCanExplicitlyClearLightOrbs() {
        val orb = SkinOrb(Color.White, 0.5f, 0.5f, 0.5f)
        assertEquals(listOf(orb), KeyboardSkin(orbs = listOf(orb), dark = KeyboardSkin()).forMode(true).orbs)
        assertTrue(KeyboardSkin(orbs = listOf(orb), dark = KeyboardSkin(orbsDeclared = true)).forMode(true).orbs.isEmpty())
    }
}
