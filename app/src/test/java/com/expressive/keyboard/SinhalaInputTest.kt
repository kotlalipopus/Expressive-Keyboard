package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SinhalaInputTest {
    /** Печатает знаки по очереди, как клавиатура, и возвращает текст поля. */
    private fun type(keys: String, start: String = ""): String {
        var text = start
        for (c in keys) text = SinhalaInput.append(text, c.toString())
        return text
    }

    @Test
    fun independentVowelsFromTwoKeys() {
        assertEquals("ආ", type("අා")) // අ + ා → ආ
        assertEquals("ඇ", type("අැ")) // අ + ැ → ඇ
        assertEquals("ඈ", type("අෑ")) // අ + ෑ → ඈ
        assertEquals("ඌ", type("උෟ")) // උ + ෟ → ඌ
        assertEquals("ඒ", type("එ්")) // එ + ් → ඒ
        assertEquals("ඕ", type("ඔ්")) // ඔ + ් → ඕ
        assertEquals("ඖ", type("ඔෟ")) // ඔ + ෟ → ඖ
        assertEquals("ඎ", type("ඍෘ")) // ඍ + ෘ → ඎ
    }

    @Test
    fun vowelSignsAfterConsonant() {
        assertEquals("කො", type("කො"))       // ක ෙ ා → කො
        assertEquals("කේ", type("කේ"))       // ක ෙ ් → කේ
        assertEquals("කෝ", type("කෝ")) // ක ෙ ා ් → කෝ
        assertEquals("කෛ", type("කෙෙ"))       // ක ෙ ෙ → කෛ
        assertEquals("කෞ", type("කෞ"))       // ක ෙ ෟ → කෞ
        assertEquals("කෲ", type("කෘෘ"))       // ක ෘ ෘ → කෲ
    }

    @Test
    fun wholeWord() {
        // ඇත = අ ැ ත; ඒක = එ ් ක
        assertEquals("ඇත", type("අැත"))
        assertEquals("ඒක", type("එ්ක"))
        // в середине уже набранного текста
        assertEquals("මම ඇ", type("අැ", start = "මම "))
    }

    @Test
    fun otherPairsStayAsTyped() {
        assertEquals("කා", type("කා"))       // කා — обычная огласовка
        assertEquals("ක්", type("ක්"))       // ක්
        assertEquals("අඅ", type("අඅ"))       // අඅ
        assertNull(SinhalaInput.join("", "ැ"))
        assertNull(SinhalaInput.join("අ", "්‍ය")) // клавиша ්‍ය из нескольких знаков
    }
}
