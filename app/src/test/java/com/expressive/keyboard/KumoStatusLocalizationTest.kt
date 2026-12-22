package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class KumoStatusLocalizationTest {
    @Test
    fun kumoStatusFollowsTheChosenInterfaceLanguageNotTheVoiceLabel() {
        val previous = I18n.lang
        try {
            I18n.apply("en")
            assertEquals("Ask Kumo…", tr("Спроси Кумо…"))
            assertEquals("Listening…", tr("Слушаю…"))
            assertEquals("Thinking…", tr("Думаю…"))
            assertEquals("Responding…", tr("Отвечаю…"))
            assertEquals("Ready to help with your keyboard", tr("Готов помочь с клавиатурой"))
            assertEquals("Listening (Русский)…", tr("Слушаю ({0})…", "Русский"))

            I18n.apply("ru")
            assertEquals("Слушаю…", tr("Слушаю…"))
            assertEquals("Слушаю (English)…", tr("Слушаю ({0})…", "English"))
        } finally {
            I18n.apply(if (previous == "es") "SYSTEM" else previous)
        }
    }

    @Test
    fun spanishProvidesItsOwnKumoStatusTranslations() {
        assertEquals("Pregúntale a Kumo…", ES_STRINGS["Спроси Кумо…"])
        assertEquals("Escuchando…", ES_STRINGS["Слушаю…"])
        assertEquals("Pensando…", ES_STRINGS["Думаю…"])
        assertEquals("Respondiendo…", ES_STRINGS["Отвечаю…"])
        assertEquals("Listo para ayudarte con el teclado", ES_STRINGS["Готов помочь с клавиатурой"])
    }
}
