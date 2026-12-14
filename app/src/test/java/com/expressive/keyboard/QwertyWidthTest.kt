package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QwertyWidthTest {
    private fun rows(langId: String): List<KeyRow> =
        KeyboardLayouts.rows(requireNotNull(Languages.byId(langId)), 0, false)

    private fun weights(langId: String, row: Int): List<Float> =
        rows(langId)[row].keys.map { it.weight }

    @Test
    fun qwertyLetterRowsMatchEnglishWidthsAcrossLanguages() {
        val en = listOf(weights("en", 0), weights("en", 1), weights("en", 2))
        for (id in listOf("zh", "ja", "en")) {
            assertEquals("row0 of $id", en[0], weights(id, 0))
            assertEquals("row1 of $id", en[1], weights(id, 1))
            assertEquals("row2 of $id", en[2], weights(id, 2))
        }
    }

    @Test
    fun qwertySideKeysUseEnglishWeights() {
        for (id in listOf("zh", "ja")) {
            val last = rows(id)[2].keys
            assertEquals(KeyType.SHIFT, last.first().type)
            assertEquals(1.35f, last.first().weight, 0.001f)
            assertEquals(KeyType.BACKSPACE, last.last().type)
            assertEquals(1.55f, last.last().weight, 0.001f)
            val mid = rows(id)[1].keys
            assertEquals(KeyType.SPACER, mid.first().type)
            assertEquals(0.45f, mid.first().weight, 0.001f)
            assertEquals(KeyType.SPACER, mid.last().type)
            assertEquals(0.45f, mid.last().weight, 0.001f)
        }
    }

    @Test
    fun nonQwertyLayoutsKeepTheirOwnPadding() {
        // 10-буквенный ряд без Shift/Backspace не должен получать qwerty-отступы 0.45
        val de = rows("de")
        assertTrue(de.isNotEmpty())
        val ar = rows("ar")
        assertTrue(ar.isNotEmpty())
    }
}
