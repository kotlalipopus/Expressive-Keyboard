package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Calendar

class SeasonalEffectsTest {
    private fun on(month: Int, day: Int = 15, year: Int = 2026) = Calendar.getInstance().apply { set(year, month, day) }
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    @Test fun autoFollowsTheCalendar() {
        assertEquals(Season.CHRISTMAS, Seasons.resolve("AUTO", on(Calendar.DECEMBER, 10)))
        assertEquals(Season.AVURUDU_FOOD, Seasons.resolve("AUTO", on(Calendar.APRIL, 14)))
        assertEquals(Season.AVURUDU, Seasons.resolve("AUTO", on(Calendar.APRIL, 22)))
        assertEquals(Season.VESAK, Seasons.resolve("AUTO", on(Calendar.MAY, 1)))
        assertEquals(Season.KITES, Seasons.resolve("AUTO", on(Calendar.AUGUST, 10)))
        assertEquals(Season.NIL_MANEL, Seasons.resolve("AUTO", on(Calendar.MARCH, 10)))
        assertEquals(Season.PERAHERA, Seasons.resolve("AUTO", on(Calendar.JULY, 10)))
    }

    @Test fun everyMonthHasAnEffect() {
        for (m in 1..12) assertTrue(Seasons.candidates(d(2026, m, 9)).isNotEmpty())
    }

    @Test fun holidaysWinOverTheMonth() {
        assertEquals(Season.NEW_YEAR, Seasons.forDate(d(2026, 12, 31)))
        assertEquals(Season.NEW_YEAR, Seasons.forDate(d(2027, 1, 1)))
        assertEquals(Season.INDEPENDENCE, Seasons.forDate(d(2026, 2, 4)))
        assertEquals(Season.DEEPAVALI, Seasons.forDate(d(2026, 11, 8)))
        assertEquals(Season.EID, Seasons.forDate(d(2026, 3, 21)))
    }

    @Test fun poyaDaysFollowTheMoon() {
        // Поя 2026 по государственному календарю
        val poya = listOf(
            d(2026, 1, 3), d(2026, 2, 1), d(2026, 3, 2), d(2026, 4, 1), d(2026, 7, 29),
            d(2026, 8, 27), d(2026, 9, 26), d(2026, 10, 25), d(2026, 11, 24), d(2026, 12, 23)
        )
        for (p in poya) assertTrue("$p", Moon.isPoya(p))
        assertFalse(Moon.isPoya(d(2026, 1, 15)))
        assertFalse(Moon.isPoya(d(2026, 8, 10)))
        assertEquals(Season.POYA, Seasons.forDate(d(2026, 8, 27)))
        // в мае Поя — это Весак
        assertEquals(Season.VESAK, Seasons.forDate(d(2026, 5, 1)))
    }

    @Test fun deepavaliFollowsTheNewMoon() {
        assertTrue(Moon.isDeepavali(d(2025, 10, 20)))
        assertTrue(Moon.isDeepavali(d(2026, 11, 8)))
        assertFalse(Moon.isDeepavali(d(2026, 10, 20)))
        assertFalse(Moon.isDeepavali(d(2026, 12, 9)))
    }

    @Test fun turnedOffEffectsAreSkippedInAutoMode() {
        // праздник выключен — показывается эффект месяца
        assertEquals(Season.CHRISTMAS, Seasons.forDate(d(2026, 12, 31), setOf("NEW_YEAR")))
        // выключено всё, что подходит, — ничего
        assertNull(Seasons.forDate(d(2026, 12, 10), setOf("CHRISTMAS")))
        assertNull(Seasons.forDate(d(2026, 12, 31), setOf("NEW_YEAR", "CHRISTMAS")))
        // выбранный вручную эффект показывается, даже если выключен для автоматики
        assertEquals(Season.CHRISTMAS, Seasons.resolve("CHRISTMAS", on(Calendar.AUGUST), setOf("CHRISTMAS")))
    }

    @Test fun fixedSeasonIgnoresTheDate() {
        assertEquals(Season.MONSOON, Seasons.resolve("MONSOON", on(Calendar.DECEMBER)))
        assertEquals(Season.VESAK, Seasons.resolve("VESAK", on(Calendar.AUGUST)))
        assertNull(Seasons.resolve("SOMETHING_ELSE", on(Calendar.DECEMBER)))
    }

    @Test fun particleCountsStaySmall() {
        for (s in Season.entries) for (dens in listOf("LOW", "MEDIUM", "HIGH")) {
            assertTrue(Seasons.count(s, dens) in 2..100)
        }
        assertTrue(Seasons.count(Season.CHRISTMAS, "LOW") < Seasons.count(Season.CHRISTMAS, "HIGH"))
    }

    @Test fun everyEffectIsTranslated() {
        for (s in Season.entries) {
            assertTrue(s.ru, EN_EXTRA.containsKey(s.ru) && ES_EXTRA.containsKey(s.ru))
            assertTrue(s.whenRu, EN_EXTRA.containsKey(s.whenRu) && ES_EXTRA.containsKey(s.whenRu))
        }
    }

    @Test fun batterySaverTurnsItOff() {
        val s = KeyboardSettings(seasonalEffects = true, ecoWhen = "SYSTEM")
        assertFalse(s.forPower(systemSaver = true).seasonalEffects)
        assertTrue(s.forPower(systemSaver = false).seasonalEffects)
    }
}
