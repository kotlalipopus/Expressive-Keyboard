package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoToolsWhenEmptyTest {
    private fun auto(
        fieldEmpty: Boolean = false,
        hasCandidates: Boolean = false,
        hasSuggestions: Boolean = false,
        toolsDismissed: Boolean = false,
        pinnedTools: Boolean = false
    ) = shouldAutoShowTools(fieldEmpty, hasCandidates, hasSuggestions, toolsDismissed, pinnedTools)

    @Test
    fun nonEmptyFieldWithoutWordsShowsTools() {
        assertTrue(auto())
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
    fun emptyFieldShowsToolsRegardlessOfWords() {
        assertTrue(auto(fieldEmpty = true))
        assertTrue(auto(fieldEmpty = true, hasSuggestions = true, hasCandidates = true))
    }

    @Test
    fun settingDefaultsToEnabledAndIsBackedUp() {
        assertTrue(KeyboardSettings().toolsButtonToggle)
        assertEquals('b', KeyboardPrefs.KEY_TYPES["tools_button_toggle"])
        assertEquals('b', KeyboardPrefs.KEY_TYPES["pinned_tools"])
    }
}
