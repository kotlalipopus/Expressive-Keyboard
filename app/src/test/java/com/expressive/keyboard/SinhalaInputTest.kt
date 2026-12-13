package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class SinhalaInputTest {
    /** Нажимает клавиши по очереди, как клавиатура, и возвращает текст поля. Клавиша — один знак или "්‍ය". */
    private fun type(vararg keys: String, visual: Boolean = true, start: String = ""): String {
        var text = start
        var pending = 0
        for (k in keys) {
            val e = SinhalaInput.edit(text, k, visual, pending)
            text = text.dropLast(e.delete) + e.insert
            pending = e.pending
        }
        return text
    }

    private fun type(keys: String, visual: Boolean = true, start: String = "") =
        type(*keys.map { it.toString() }.toTypedArray(), visual = visual, start = start)

    @Test
    fun independentVowelsFromTwoKeys() {
        assertEquals("ආ", type("අා"))
        assertEquals("ඇ", type("අැ"))
        assertEquals("ඈ", type("අෑ"))
        assertEquals("ඌ", type("උෟ"))
        assertEquals("ඒ", type("එ්"))
        assertEquals("ඕ", type("ඔ්"))
        assertEquals("ඖ", type("ඔෟ"))
        assertEquals("ඎ", type("ඍෘ"))
        assertEquals("ඇත", type("අැත")) // අ ැ ත → ඇත
    }

    @Test
    fun kombuvaBeforeConsonant() {
        for (visual in listOf(true, false)) {
            assertEquals("වෙ", type("ෙව", visual))               // ෙ ව → වෙ
            assertEquals("කො", type("ෙකා", visual))         // ෙ ක ා → කො
            assertEquals("කේ", type("ෙක්", visual))         // ෙ ක ් → කේ
            assertEquals("කෝ", type("ෙකා්", visual))   // ෙ ක ා ් → කෝ
            assertEquals("කෛ", type("ෙෙක", visual))         // ෙ ෙ ක → කෛ
            assertEquals("ඓ", type("ෙඑ", visual))                     // ෙ එ → ඓ
            // ගෙදර: ෙ ග ද ර
            assertEquals("ගෙදර", type("ෙගදර", visual))
            // после пробела — снова ждёт: «මම වෙ»
            assertEquals("මම වෙ", type("ෙව", visual, start = "මම "))
            // ්‍ය после слога с ෙ: ෙ ක ්‍ය → ක්‍යෙ
            assertEquals("ක්‍යෙ", type("ෙ", "ක", "්‍ය", visual = visual))
            // ්‍ර (удержание ු) так же: ෙ ක ්‍ර → ක්‍රෙ
            assertEquals("ක්‍රෙ", type("ෙ", "ක", "්‍ර", visual = visual))
        }
    }

    @Test
    fun consonantFirstStillWorks() {
        for (visual in listOf(true, false)) {
            assertEquals("වෙ", type("වෙ", visual))               // ව ෙ → වෙ
            assertEquals("වෙ ", type("වෙ ", visual))             // වෙ + пробел
            assertEquals("කො", type("කො", visual))         // ක ෙ ා → කො
            assertEquals("කේ", type("කේ", visual))         // ක ෙ ් → කේ
            assertEquals("කෛ", type("කෙෙ", visual))         // ක ෙ ෙ → කෛ
        }
    }

    @Test
    fun midWordOrderFollowsSetting() {
        // ම ෙ ග: по-машинному это «මගෙ», при наборе согласной первой — «මෙග»
        assertEquals("මගෙ", type("මෙග", visual = true))
        assertEquals("මෙග", type("මෙග", visual = false))
        // මගේ по-машинному: ම ෙ ග ්
        assertEquals("මගේ", type("මෙග්", visual = true))
    }

    @Test
    fun otherPairsStayAsTyped() {
        assertEquals("කා", type("කා"))   // කා
        assertEquals("ක්", type("ක්"))   // ක්
        assertEquals("අඅ", type("අඅ"))   // අඅ
        assertEquals("ැ", type("ැ"))
        // ждавший ෙ больше не ждёт, если курсор переставили и перед ним другой знак
        assertEquals(SinhalaInput.Edit(0, "ක", 0), SinhalaInput.edit("ම", "ක", true, 1))
    }
}
