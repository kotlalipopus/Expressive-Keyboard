package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SinglishInputTest {
    /** A tiny dictionary in frequency order, like assets/dict/si.txt. */
    private val words = listOf("මම", "එක", "ගෙදර", "ලංකාව", "සිංහල", "කොහොමද", "හොඳ", "අම්මා", "ශ්‍රී", "ආයුබෝවන්", "ගෙදරට", "අපි")
    private val lex = object : SinglishInput.Lexicon {
        private val sorted = words.sorted()
        override fun rank(word: String) = words.indexOf(word)
        override fun hasPrefix(prefix: String) = sorted.any { it.startsWith(prefix) }
    }

    @Before
    fun reset() = SinglishInput.clearCache()

    @Test
    fun defaultReading() {
        assertEquals("ගෙදර", SinglishInput.compose("gedara"))
        assertEquals("මම", SinglishInput.compose("mama"))
        assertEquals("කොහොමද", SinglishInput.compose("kohomada"))
        assertEquals("මල්", SinglishInput.compose("mal"))
        assertEquals("ට", SinglishInput.compose("Ta"))
        assertEquals("ඩ", SinglishInput.compose("Da"))
    }

    @Test
    fun dictionaryPicksTheWord() {
        assertEquals("ගෙදර", SinglishInput.read("gedara", lex).best)
        assertEquals("ලංකාව", SinglishInput.read("lankawa", lex).best)
        assertEquals("සිංහල", SinglishInput.read("sinhala", lex).best)
        assertEquals("හොඳ", SinglishInput.read("honda", lex).best)
        assertEquals("අම්මා", SinglishInput.read("amma", lex).best)
        assertEquals("ශ්‍රී", SinglishInput.read("sri", lex).best)
        assertEquals("ආයුබෝවන්", SinglishInput.read("ayubowan", lex).best)
    }

    @Test
    fun partialWordStaysOnAPrefix() {
        assertEquals("ගෙද", SinglishInput.read("geda", lex).best)
        assertTrue(SinglishInput.read("gedara", lex).words.contains("ගෙදර"))
    }

    @Test
    fun unknownWordFallsBackToDefault() {
        assertEquals(SinglishInput.compose("xyzab"), SinglishInput.read("xyzab", lex).best)
    }

    @Test
    fun contextBonusFromTheAiModelPicksTheReading() {
        // කල (time) is more common than කළ (did); after "මම" the AI model prefers කළ
        val base = listOf("කල", "කළ")
        fun lexWith(bonus: Map<String, Double>, key: String) = object : SinglishInput.Lexicon {
            override fun rank(word: String) = base.indexOf(word)
            override fun hasPrefix(prefix: String) = base.any { it.startsWith(prefix) }
            override fun contextBonus(word: String) = bonus[word] ?: 0.0
            override val contextKey = key
        }
        assertEquals("කල", SinglishInput.read("kala", lexWith(emptyMap(), "")).best)
        assertEquals("කළ", SinglishInput.read("kala", lexWith(mapOf("කළ" to 5.0), "මම")).best)
        // a different sentence is cached separately
        assertEquals("කල", SinglishInput.read("kala", lexWith(mapOf("කල" to 5.0), "ඒ")).best)
    }
}
