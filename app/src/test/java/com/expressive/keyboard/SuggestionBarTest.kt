package com.expressive.keyboard

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Поведение строки подсказок в стиле GBoard: при выключенном автоисправлении и без
 * системной проверки правописания лучшее исправление или дописывание стоит в центре,
 * а набранный текст — слева (без автозамены по пробелу).
 */
class SuggestionBarTest {
    private val engine = WordPredictorEngine
    private val ru = Languages.RU

    @Before
    fun setUp() {
        engine.clearRejections()
        engine.clearUserData()
        fun lines(suffix: String) = File("src/main/assets/dict/ru$suffix.txt")
            .takeIf { it.exists() }?.readLines().orEmpty()
        engine.installDictionary(
            ru,
            words = lines(""),
            rare = RareWords.parse(lines("_more")),
            typos = lines("_typos").associate { it.substringBefore(' ') to it.substringAfter(' ') },
            bigrams = testModel("ru"),
            names = lines("_names").toSet(),
            trigrams = testModel("ru", true)
        )
    }

    private fun predict(
        word: String,
        autoCorrect: Boolean = false,
        touches: List<KeyTouch?>? = word.map { KeyTouch(0f, 0f) },
        previous: String = "",
        previous2: String = "",
        sys: SystemSpell.Result? = null
    ): PredictionSnapshot {
        val snap = engine.predict(
            word = word,
            previous = previous,
            undo = null,
            lang = ru,
            capitalizeNext = false,
            strength = "NORMAL",
            autoCorrect = autoCorrect,
            touches = touches,
            sys = sys,
            previous2 = previous2
        )
        assertNotNull("Expected snapshot for '$word'", snap)
        return snap!!
    }

    @Test
    fun izzaSuggestsHyphenatedInCenterWithoutIzzard() {
        val snap = predict("изза", autoCorrect = false)
        assertEquals("изза", snap.chips[0].displayText)
        assertEquals("изза", snap.chips[0].commitWord)
        assertTrue(snap.chips[0].isKeepExact)
        assertTrue(snap.chips[0].isExplicitKeep)

        assertEquals("из-за", snap.chips[1].displayText)
        assertEquals("из-за", snap.chips[1].commitWord)
        assertTrue(snap.chips[1].isPrimary)
        assertFalse(snap.chips[1].isAutoCommit)

        assertTrue(
            "Should never suggest 'иззард', got ${snap.chips.map { it.displayText }}",
            snap.chips.none { it.commitWord.equals("иззард", ignoreCase = true) }
        )
        assertNull(snap.autoCorrection)
    }

    @Test
    fun hyphenatedAndRuTyposWorkWithAutoCorrectOff() {
        val cases = listOf(
            "вообщето" to "вообще-то",
            "коечто" to "кое-что",
            "наконецто" to "наконец-то",
            "попрежнему" to "по-прежнему",
            "когото" to "кого-то",
            "помоему" to "по-моему",
            "чтото" to "что-то",
            "изпод" to "из-под",
            "незнаю" to "не знаю",
            "потомучто" to "потому что",
            "всмысле" to "в смысле",
            "здраствуйте" to "здравствуйте",
            "сдесь" to "здесь"
        )
        for ((typed, expected) in cases) {
            val snap = predict(typed, autoCorrect = false)
            assertEquals("center for '$typed'", expected, snap.chips[1].commitWord)
            assertTrue("primary for '$typed'", snap.chips[1].isPrimary)
            assertFalse("no autoCommit for '$typed'", snap.chips[1].isAutoCommit)
            assertEquals("left for '$typed'", typed, snap.chips[0].displayText)
            assertEquals("left commit for '$typed'", typed, snap.chips[0].commitWord)
            assertTrue("left keepExact for '$typed'", snap.chips[0].isKeepExact)
            assertTrue("left explicitKeep for '$typed'", snap.chips[0].isExplicitKeep)
            assertNull("autoCorrection must stay null for '$typed'", snap.autoCorrection)
        }

        // Слитные слова, которые сами являются нормой в основном словаре, не трогаем
        for (valid in listOf("чтобы", "онлайн")) {
            val snap = predict(valid, autoCorrect = false)
            assertEquals("valid word '$valid' stays in center", valid, snap.chips[1].commitWord)
            assertTrue(snap.chips[1].isPrimary)
            assertNull(snap.autoCorrection)
        }
    }

    @Test
    fun hyphenatedPrefixesSuggestHyphenatedWords() {
        val cases = listOf(
            "изз" to "из-за",
            "вообщет" to "вообще-то",
            "коеч" to "кое-что"
        )
        for ((typed, expected) in cases) {
            val snap = predict(typed, autoCorrect = false)
            assertEquals("center for prefix '$typed'", expected, snap.chips[1].commitWord)
            assertTrue("primary for prefix '$typed'", snap.chips[1].isPrimary)
            assertEquals("left for prefix '$typed'", typed, snap.chips[0].displayText)
            assertNull(snap.autoCorrection)
        }
    }

    @Test
    fun computerTyposAndDirtyTailWordsSuggestCorrectly() {
        val offLeftTouches = "компьбтер".mapIndexed { idx, _ ->
            if (idx == 5) KeyTouch(-0.15f, 0f) else KeyTouch(0f, 0f)
        }
        for ((label, t) in listOf("center" to "компьбтер".map { KeyTouch(0f, 0f) }, "offLeft" to offLeftTouches, "null" to null)) {
            val snap = predict("компьбтер", autoCorrect = false, touches = t)
            assertEquals("компьбтер ($label) center", "компьютер", snap.chips[1].commitWord)
            assertEquals("компьбтер ($label) left", "компьбтер", snap.chips[0].commitWord)
            assertNull("компьбтер ($label) autoCorrection", snap.autoCorrection)
        }

        val partialTouches = "компьб".mapIndexed { idx, _ ->
            if (idx == 5) KeyTouch(-0.15f, 0f) else KeyTouch(0f, 0f)
        }
        val partialSnap = predict("компьб", autoCorrect = false, touches = partialTouches)
        assertEquals("компьютер", partialSnap.chips[1].commitWord)
        assertEquals("компьб", partialSnap.chips[0].commitWord)
        assertNull(partialSnap.autoCorrection)

        for ((dirty, expected) in listOf("компьтер" to "компьютер", "изините" to "извините")) {
            val snap = predict(dirty, autoCorrect = false, touches = null)
            assertEquals("dirty tail '$dirty' center", expected, snap.chips[1].commitWord)
            assertEquals("dirty tail '$dirty' left", dirty, snap.chips[0].commitWord)
            assertNull("dirty tail '$dirty' autoCorrection", snap.autoCorrection)
        }

        val capComputer = predict("Компьбтер", autoCorrect = false)
        assertEquals("Компьютер", capComputer.chips[1].commitWord)
        assertEquals("Компьбтер", capComputer.chips[0].commitWord)

        val capIzza = predict("Изза", autoCorrect = false)
        assertEquals("Из-за", capIzza.chips[1].commitWord)
        assertEquals("Изза", capIzza.chips[0].commitWord)
    }

    @Test
    fun dominantCompletionsArePromotedWhileCompleteWordsStayInCenter() {
        val promoted = listOf(
            "прив" to "привет",
            "пож" to "пожалуйста",
            "спа" to "спасибо",
            "хор" to "хорошо",
            "ког" to "когда",
            "клав" to "клавиатура",
            "норм" to "нормально"
        )
        for ((prefix, expected) in promoted) {
            val snap = predict(prefix, autoCorrect = false)
            assertEquals("center for '$prefix'", expected, snap.chips[1].commitWord)
            assertEquals("left for '$prefix'", prefix, snap.chips[0].commitWord)
            assertTrue(snap.chips[0].isKeepExact)
            assertFalse(snap.chips[0].isExplicitKeep)
            assertNull(snap.autoCorrection)
        }

        for (complete in listOf("привет", "спасибо", "компьютер", "дом", "как", "из")) {
            val snap = predict(complete, autoCorrect = false)
            assertEquals("complete word '$complete' stays in center", complete, snap.chips[1].commitWord)
            assertTrue(snap.chips[1].isPrimary)
            assertTrue(snap.chips[1].isKeepExact)
            assertNull(snap.autoCorrection)
        }
    }

    @Test
    fun autoCorrectTrueBehaviorIsPreserved() {
        val snap = predict("изза", autoCorrect = true)
        assertEquals("из-за", snap.chips[1].commitWord)
        assertTrue(snap.chips[1].isPrimary)
        assertTrue(snap.chips[1].isAutoCommit)
        assertEquals("«изза»", snap.chips[0].displayText)
        assertEquals("изза", snap.chips[0].commitWord)
        assertTrue(snap.chips[0].isKeepExact)
        assertTrue(snap.chips[0].isExplicitKeep)
        assertEquals("из-за", snap.autoCorrection)
    }
}
