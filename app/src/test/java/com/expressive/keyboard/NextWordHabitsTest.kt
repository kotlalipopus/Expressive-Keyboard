package com.expressive.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Смешанные фразы «Good morning සුදූ ❤️»: свои связки между языками и эмодзи после слов. */
class NextWordHabitsTest {
    private val si = requireNotNull(Languages.original("si"))
    private val en = requireNotNull(Languages.original("en"))

    @Before
    fun clean() = WordPredictorEngine.clearUserData()

    @After
    fun cleanUp() = WordPredictorEngine.clearUserData()

    private fun next(prev: String, lang: KeyboardLanguage) =
        requireNotNull(WordPredictorEngine.predict("", prev, null, lang, false)).chips

    @Test
    fun wordBeforeSkipsSpacesAndEmoji() {
        assertEquals("සුදූ", WordPredictorEngine.wordBefore("Good morning සුදූ ❤️ "))
        assertEquals("සුදූ", WordPredictorEngine.wordBefore("සුදූ❤️❤️"))
        assertEquals("hi", WordPredictorEngine.wordBefore("hi 👍🏽"))
        assertEquals("ප්‍රශ්න", WordPredictorEngine.wordBefore("මේ ප්‍රශ්න 😅 "))
        assertNull(WordPredictorEngine.wordBefore("❤️ "))
        assertNull(WordPredictorEngine.wordBefore(""))
    }

    @Test
    fun emojiTypedAfterAWordIsSuggestedNextTime() {
        WordPredictorEngine.learnEmoji("Good morning සුදූ ", "❤️")
        // одного раза мало — случайное эмодзи не лезет в подсказки
        assertFalse(next("සුදූ", si).any { it.isEmoji })
        WordPredictorEngine.learnEmoji("සුදූ ", "❤️")
        val chip = next("සුදූ", si).last()
        assertTrue(chip.toString(), chip.isEmoji && chip.commitWord == "❤️")
        // эмодзи привязано к слову, а не к языку
        assertTrue(next("සුදූ", en).any { it.isEmoji && it.commitWord == "❤️" })
        // буквы эмодзи не бывают
        WordPredictorEngine.learnEmoji("සුදූ ", "lol")
        WordPredictorEngine.learnEmoji("සුදූ ", "lol")
        assertEquals(listOf("❤️"), WordPredictorEngine.emojiAfter("සුදූ", 3))
    }

    @Test
    fun forgettingTheEmojiChipForgetsTheHabit() {
        repeat(2) { WordPredictorEngine.learnEmoji("සුදූ ", "❤️") }
        WordPredictorEngine.forget(si, "❤️")
        assertTrue(WordPredictorEngine.emojiAfter("සුදූ").isEmpty())
    }

    @Test
    fun ownNextWordsCrossLanguages() {
        // «morning» набрано по-английски, «සුදූ» — на сингальском: связка у сингальского
        repeat(2) { WordPredictorEngine.learn(si, "morning", "සුදූ") }
        // подсказывается и пока включён английский
        assertTrue(next("morning", en).any { it.commitWord == "සුදූ" })
        // обратная связка: «සුදූ» → «love» у английского — подсказывается на сингальском
        repeat(2) { WordPredictorEngine.learn(en, "සුදූ", "love") }
        assertTrue(next("සුදූ", si).any { it.commitWord == "love" })
    }

    @Test
    fun oneOffMixedPairIsNotSuggestedAcrossLanguages() {
        WordPredictorEngine.learn(si, "morning", "සුදූ")
        assertFalse(next("morning", en).any { it.commitWord == "සුදූ" })
    }
}
