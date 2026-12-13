package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Сингальский: обычная Wijesekara по умолчанию и «умная» (как в Helakuru) в «Выбрать раскладку». */
class SinhalaLayoutTest {
    private val si = requireNotNull(Languages.original("si"))
    private val smart = si.withRows(Languages.SMART_WIJESEKARA.map(Languages::parseRowText))

    private fun chars(lang: KeyboardLanguage) = Languages.buildRows(lang).flatMap { it.keys }.filter { it.type == KeyType.CHARACTER }
    private fun key(lang: KeyboardLanguage, label: String) = chars(lang).single { it.label == label }
    private fun counts(lang: KeyboardLanguage) =
        Languages.buildRows(lang).map { r -> r.keys.count { it.type == KeyType.CHARACTER } }

    @Test
    fun classicWijesekaraIsTheDefault() {
        assertEquals(listOf(11, 10, 8), counts(si))
        assertEquals("ඥ", key(si, "ඤ").text(upper = true))
    }

    @Test
    fun smartWijesekaraIsTenTenEightWithoutSideGaps() {
        assertEquals(listOf(10, 10, 8), counts(smart))
        assertTrue(Languages.buildRows(smart).none { r -> r.keys.any { it.type == KeyType.SPACER } })
        assertFalse(chars(smart).any { it.label == "ඤ" })
        assertTrue(Languages.presets.any { (name, rows) -> name.startsWith("Smart Wijesekara") && rows == Languages.SMART_WIJESEKARA })
    }

    @Test
    fun longPressExtrasAsInHelakuru() {
        for (lang in listOf(si, smart)) {
            // удержание по умолчанию выбирает подсказку (она в середине), цифра верхнего ряда остаётся рядом
            assertEquals(listOf("ක", "ඤ"), key(lang, "ක").langVariants)
            assertEquals(listOf("හ", "ඥ", "6"), key(lang, "හ").langVariants)
            assertEquals(listOf("ද", "ඳ", "9"), key(lang, "ද").langVariants)
            assertEquals(listOf("ු", "්‍ර", "1"), key(lang, "ු").langVariants) // ්‍ර
        }
    }

    @Test
    fun hintsOnlyOnLongPressExtras() {
        val expected = mapOf(
            "ු" to "්‍ර", "ද" to "ඳ", "ඩ" to "ඬ", "ග" to "ඟ", "ජ" to "ඦ", "ං" to "ඃ", "ක" to "ඤ", "හ" to "ඥ"
        )
        for (lang in listOf(si, smart)) for (k in chars(lang)) assertEquals(k.label, expected[k.label].orEmpty(), k.hint)
    }

    @Test
    fun shiftKeepsWijesekaraLetters() {
        assertEquals("ධ", key(smart, "ද").text(upper = true))
        assertEquals("ඛ", key(smart, "ක").text(upper = true))
        assertEquals("ශ", key(smart, "හ").text(upper = true))
        assertEquals("ෟ", key(smart, "්").text(upper = true)) // как в обычной Wijesekara
    }

    @Test
    fun otherLanguagesKeepTheirHints() {
        val hi = requireNotNull(Languages.original("hi"))
        assertTrue(Languages.buildRows(hi).flatMap { it.keys }.all { it.hint == null })
    }
}
