package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoToolsWhenEmptyTest {
    private fun auto(
        fieldEmpty: Boolean = false,
        autoToolsWhenEmpty: Boolean = true,
        hasCandidates: Boolean = false,
        hasSuggestions: Boolean = false,
        toolsDismissed: Boolean = false,
        pinnedTools: Boolean = false
    ) = shouldAutoShowTools(fieldEmpty, autoToolsWhenEmpty, hasCandidates, hasSuggestions, toolsDismissed, pinnedTools)

    @Test
    fun nonEmptyFieldWithoutWordsShowsToolsOnlyWhenEnabled() {
        assertTrue(auto(autoToolsWhenEmpty = true))
        assertFalse(auto(autoToolsWhenEmpty = false))
    }

    @Test
    fun suggestionsOrCandidatesPreventAutoTools() {
        assertFalse(auto(hasSuggestions = true))
        assertFalse(auto(hasCandidates = true))
        assertFalse(auto(hasSuggestions = true, hasCandidates = true))
    }

    @Test
    fun emptyChipRowCountsAsNoSuggestions() {
        assertFalse(SuggestionChipModel.EMPTY_ROW.any { !it.isEmpty })
        val row = listOf(SuggestionChipModel("hi", "hi"))
        assertTrue(row.any { !it.isEmpty })
        assertTrue(auto(hasSuggestions = SuggestionChipModel.EMPTY_ROW.any { !it.isEmpty }))
        assertFalse(auto(hasSuggestions = row.any { !it.isEmpty }))
    }

    @Test
    fun dismissedOrPinnedDisablesAutoTools() {
        assertFalse(auto(toolsDismissed = true))
        assertFalse(auto(pinnedTools = true))
        assertFalse(auto(fieldEmpty = true, toolsDismissed = true))
        assertFalse(auto(fieldEmpty = true, pinnedTools = true))
    }

    @Test
    fun emptyFieldKeepsOriginalRuleRegardlessOfSetting() {
        for (setting in listOf(true, false)) {
            assertTrue(auto(fieldEmpty = true, autoToolsWhenEmpty = setting))
            // на пустом поле подсказок и так нет, но правило не зависит от них
            assertTrue(auto(fieldEmpty = true, autoToolsWhenEmpty = setting, hasSuggestions = true, hasCandidates = true))
        }
    }

    @Test
    fun settingDefaultsToEnabledAndIsBackedUp() {
        assertTrue(KeyboardSettings().autoToolsWhenEmpty)
        assertEquals('b', KeyboardPrefs.KEY_TYPES["auto_tools_when_empty"])
        assertEquals('b', KeyboardPrefs.KEY_TYPES["pinned_tools"])
    }
}
