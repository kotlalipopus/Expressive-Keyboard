package com.expressive.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class I18nZhTest {
    private lateinit var previousLang: String
    private val placeholder = Regex("\\{\\d+\\}")
    private val han = Regex("\\p{IsHan}")

    @Before
    fun rememberLanguage() {
        previousLang = I18n.lang
    }

    @After
    fun restoreLanguage() {
        I18n.apply(previousLang)
    }

    @Test
    fun everyEnglishKeyHasChineseTranslation() {
        val keys = EN_STRINGS.keys + EN_EXTRA.keys
        val missing = keys.filter { ZH_STRINGS[it].isNullOrBlank() }
        assertTrue("Missing zh translations (${missing.size}): ${missing.take(10)}", missing.isEmpty())
    }

    @Test
    fun placeholdersArePreserved() {
        val broken = ZH_STRINGS.filter { (ru, zh) ->
            placeholder.findAll(ru).map { it.value }.sorted().toList() !=
                placeholder.findAll(zh).map { it.value }.sorted().toList()
        }
        assertTrue("Placeholder mismatch: ${broken.keys.take(10)}", broken.isEmpty())
    }

    @Test
    fun chineseInterfaceTranslatesStringsAndLanguageNames() {
        I18n.apply("zh")
        assertEquals("zh", I18n.lang)
        val title = tr("Язык приложения")
        assertTrue("Expected Chinese, got $title", han.containsMatchIn(title))
        assertEquals("找到：3", tr("Найдено: {0}", 3))
        assertEquals("中文（拼音）", Languages.byId("zh")?.displayTitle())
    }

    @Test
    fun settingsSearchFindsByChineseKeywords() {
        I18n.apply("zh")
        val hits = SettingsSearch.find("应用语言")
        assertTrue(hits.any { it.page == SettingsPage.HOME && SettingsSearch.matchesTarget(it.targetKey, "Язык приложения") })

        val themeHits = SettingsSearch.find("主题")
        assertTrue(themeHits.any { it.page == SettingsPage.THEMES })
    }
}
