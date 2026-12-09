package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesFixTest {

    // --- Issues #41 & #48: Arabic Gboard layout + dedicated ذ ---

    @Test
    fun arabicLayoutsMatchGboardAndContainAll28LettersPlusDhal() {
        val all28 = listOf(
            "ا", "ب", "ت", "ث", "ج", "ح", "خ", "د", "ذ", "ر", "ز", "س", "ش", "ص",
            "ض", "ط", "ظ", "ع", "غ", "ف", "ق", "ك", "ل", "م", "ن", "ه", "و", "ي"
        )
        val expectedRows = listOf(
            listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح", "ج"),
            listOf("ش", "س", "ي", "ب", "ل", "ا", "ت", "ن", "م", "ك", "ط"),
            listOf("ذ", "ء", "ؤ", "ر", "ى", "ة", "و", "ز", "ظ", "د")
        )
        for (id in listOf("ar", "ar-eg")) {
            val lang = Languages.original(id)
            assertNotNull("Language $id must exist", lang)
            assertEquals("Gboard mobile rows for $id", expectedRows, lang!!.rows)
            val keys = lang.rows.flatten().toSet()
            for (letter in all28) {
                assertTrue("Arabic $id missing letter $letter", letter in keys)
            }
            assertTrue("Arabic $id must have dedicated ذ", "ذ" in keys)
            assertTrue("Arabic $id accents for ا must include أ إ آ", lang.accents["ا"]?.containsAll(listOf("أ", "إ", "آ")) == true)
            assertTrue("Arabic $id accents for ي must include ئ", lang.accents["ي"]?.contains("ئ") == true)
            val built = Languages.buildRows(lang)
            assertTrue("Arabic $id should not show Shift key on row 3", built.last().keys.none { it.type == KeyType.SHIFT })
        }
    }

    // --- Issue #42: Persian digits ۰-۹ and punctuation ، ؟ ---

    @Test
    fun persianTopRowHintsAndNumberRowUsePersianDigits() {
        val fa = Languages.original("fa")!!
        val built = Languages.buildRows(fa)
        val persianDigits = listOf("۱", "۲", "۳", "۴", "۵", "۶", "۷", "۸", "۹", "۰")
        val topKeys = built.first().keys.filter { it.type == KeyType.CHARACTER }
        for (i in 0 until 10) {
            val variants = topKeys[i].variants(false)
            assertTrue("Persian top key $i should include ${persianDigits[i]}, got $variants", persianDigits[i] in variants)
        }
        val withNum = KeyboardLayouts.rows(fa, page = 0, withNumbers = true)
        val numLabels = withNum.first().keys.map { it.label }
        assertEquals(persianDigits, numLabels)
    }

    // --- Issue #37: Romanian diacritics in word suggestions ---

    @Test
    fun romanianDiacriticsNormalizationAndSuggestions() {
        assertEquals("a", foldChar('ă').toString())
        assertEquals("a", foldChar('â').toString())
        assertEquals("i", foldChar('î').toString())
        assertEquals("s", foldChar('ș').toString())
        assertEquals("s", foldChar('ş').toString())
        assertEquals("t", foldChar('ț').toString())
        assertEquals("t", foldChar('ţ').toString())

        assertEquals("știi", Dictionaries.normalizeWord("ro", "ştii"))
        assertEquals("țară", Dictionaries.normalizeWord("ro", "ţară"))
        assertEquals("și", Dictionaries.normalizeWord("ro", "şi"))

        val ro = Languages.original("ro")!!
        // Mirrors real FrequencyWords ro_50k.txt where both diacritic (including legacy cedilla) and ASCII words appear
        val words = listOf(
            "de", "nu", "să", "o", "în", "ce", "că", "şi", "la", "cu",
            "sa", "si", "in", "sau", "salut", "bună", "ştii", "știu", "știe", "fără",
            "stiu", "stii", "buna", "fara", "ţară", "tara", "săptămână", "știință", "românia", "romania",
            "vreau", "mulțumesc"
        )
        WordPredictorEngine.installDictionary(ro, words)

        fun chipsOf(typed: String): List<String> =
            WordPredictorEngine.predict(typed, "", null, ro, capitalizeNext = false, autoCorrect = true)
                ?.chips.orEmpty().map { it.commitWord }.filter { it.isNotEmpty() }

        assertTrue("Typing 'sa' must suggest 'să', got ${chipsOf("sa")}", "să" in chipsOf("sa"))
        assertTrue("Typing 'stii' must suggest 'știi', got ${chipsOf("stii")}", "știi" in chipsOf("stii"))
        assertTrue("Typing 'Stii' must preserve case 'Știi', got ${chipsOf("Stii")}", "Știi" in chipsOf("Stii"))

        val stiChips = chipsOf("sti")
        assertTrue("Typing 'sti' must suggest 'știu' and 'știi', got $stiChips", "știu" in stiChips && "știi" in stiChips)
        assertFalse("Typing 'sti' should prefer diacritic 'stiu'->'știu', got $stiChips", "stiu" in stiChips)

        assertTrue("Typing 'buna' must suggest 'bună', got ${chipsOf("buna")}", "bună" in chipsOf("buna"))
        assertTrue("Typing 'fara' must suggest 'fără', got ${chipsOf("fara")}", "fără" in chipsOf("fara"))
        assertTrue("Typing 'tara' must suggest 'țară', got ${chipsOf("tara")}", "țară" in chipsOf("tara"))
        assertTrue("Typing 'romania' must suggest 'românia', got ${chipsOf("romania")}", "românia" in chipsOf("romania"))
        assertTrue("Typing 'saptamana' must suggest 'săptămână', got ${chipsOf("saptamana")}", "săptămână" in chipsOf("saptamana"))
        assertTrue("Typing 'multu' must suggest 'mulțumesc', got ${chipsOf("multu")}", "mulțumesc" in chipsOf("multu"))

        // Explicit diacritic prefix must not fall back to plain ASCII words
        val explicitSti = chipsOf("ști")
        assertTrue("Typing 'ști' should suggest 'știu'/'știi', got $explicitSti", "știu" in explicitSti && "știi" in explicitSti)
    }
}
