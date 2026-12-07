package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {

    @Test
    fun optionSearchReturnsTargetKeyForHighlighting() {
        val hits = SettingsSearch.find("Свайп влево")
        assertTrue(hits.isNotEmpty())
        val first = hits.first()
        assertEquals(SettingsPage.GESTURES, first.page)
        assertFalse(first.isPage)
        assertTrue(SettingsSearch.matchesTarget(first.targetKey, "Свайп влево по ⌫"))
    }

    @Test
    fun findsNewAppIconAndRoundedTopOptions() {
        val iconHits = SettingsSearch.find("иконка старая")
        assertTrue(iconHits.any { it.page == SettingsPage.HOME && SettingsSearch.matchesTarget(it.targetKey, "Иконка приложения") })

        val cornerHits = SettingsSearch.find("верхние углы")
        assertTrue(cornerHits.any { it.page == SettingsPage.KEYS && SettingsSearch.matchesTarget(it.targetKey, "Скруглять верхние углы") })
    }

    @Test
    fun matchesPipeAliasesAndDynamicLabels() {
        assertTrue(SettingsSearch.matchesTarget("Выбрать фон|Сменить фон|Фон клавиатуры", "Сменить фон"))
        assertTrue(SettingsSearch.matchesTarget("Выбрать фон|Сменить фон|Фон клавиатуры", "Выбрать фон"))
        assertFalse(SettingsSearch.matchesTarget("Верхняя панель", "Ряд цифр"))
    }
}
