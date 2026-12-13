package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SinhalaEmojiTest {
    private val catalog = File("src/main/assets/emoji/emoji.txt").readLines()

    private fun keywords(emoji: String): List<String> =
        catalog.first { it.startsWith(emoji + "\t") }.split('\t')[4].split(" | ")

    @Test
    fun catalogHasSinhalaKeywords() {
        assertTrue("පීසා" in keywords("🍕"))
        assertTrue("සිනහව" in keywords("😀"))
        // English and Russian keywords stay
        assertTrue("pizza" in keywords("🍕"))
        assertTrue("пицца" in keywords("🍕"))
    }

    @Test
    fun catalogFormatUnchanged() {
        for (line in catalog) {
            if (line.isEmpty() || line.startsWith("#") && '\t' !in line) continue
            val n = line.split('\t').size
            assertTrue("bad line: $line", n == 5 || n == 6)
        }
    }

    @Test
    fun sinhalaWordsWithSignsAndZwj() {
        assertTrue(EmojiCatalog.isSinhalaWord("පූසා"))
        assertTrue(EmojiCatalog.isSinhalaWord("ක්‍රිකට්"))
        assertTrue(EmojiCatalog.isSinhalaWord("තේ"))
        assertFalse(EmojiCatalog.isSinhalaWord("pizza"))
        assertFalse(EmojiCatalog.isSinhalaWord("පීසා1"))
        assertFalse(EmojiCatalog.isSinhalaWord(""))
    }

    @Test
    fun curatedSinhalaWords() {
        assertEquals("🐱", EmojiCatalog.suggestForWord("පූසා"))
        assertEquals("🙏", EmojiCatalog.suggestForWord("ස්තූතියි"))
        assertEquals("🍵", EmojiCatalog.suggestForWord("තේ"))
    }

    @Test
    fun shortcutTriggers() {
        assertEquals("omw", TextShortcuts.normalizeTrigger("  OMW "))
        assertTrue(TextShortcuts.isValidTrigger("omw"))
        assertFalse(TextShortcuts.isValidTrigger("on my"))
        assertFalse(TextShortcuts.isValidTrigger(""))
    }
}
