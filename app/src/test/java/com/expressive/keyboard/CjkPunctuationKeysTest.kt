package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CjkPunctuationKeysTest {
    private val zh = requireNotNull(Languages.byId("zh"))
    private val ja = requireNotNull(Languages.byId("ja"))
    private val en = requireNotNull(Languages.byId("en"))
    private val ar = requireNotNull(Languages.byId("ar"))

    private fun keys(lang: KeyboardLanguage, page: Int, leftSlot: String = "", rightSlot: String = ""): List<KeyModel> =
        KeyboardLayouts.rows(lang, page, false, leftSlot = leftSlot, rightSlot = rightSlot).flatMap { it.keys }

    private fun chars(lang: KeyboardLanguage, page: Int): List<KeyModel> =
        keys(lang, page).filter { it.type == KeyType.CHARACTER }

    private fun bottomChars(lang: KeyboardLanguage, page: Int, leftSlot: String = "", rightSlot: String = ""): List<KeyModel> =
        KeyboardLayouts.rows(lang, page, false, leftSlot = leftSlot, rightSlot = rightSlot).last().keys
            .filter { it.type == KeyType.CHARACTER }

    private fun modeKey(lang: KeyboardLanguage, page: Int): KeyModel =
        keys(lang, page).first { it.type == KeyType.MODE_SYMBOLS }

    private fun key(list: List<KeyModel>, label: String): KeyModel = list.first { it.label == label }

    @Test
    fun chineseSymbolPagesShowFullwidthKeysAndKeepAsciiInHold() {
        for (page in 1..2) {
            val list = chars(zh, page)
            for ((ascii, full) in listOf("?" to "？", "!" to "！", ":" to "：", ";" to "；")) {
                if (page == 2 && list.none { it.label == full }) continue
                assertTrue("page $page must not show $ascii", list.none { it.label == ascii })
                val k = key(list, full)
                assertEquals(full, k.text(false))
                assertTrue("page $page $full must hold $ascii", ascii in requireNotNull(k.customVariants))
            }
        }
        val p1 = chars(zh, 1)
        for (full in listOf("？", "！", "：", "；")) assertTrue("$full missing on symbols1", p1.any { it.label == full })
    }

    @Test
    fun japaneseSymbolPageKeepsAsciiColonAndSemicolon() {
        val list = chars(ja, 1)
        assertTrue(list.any { it.label == "？" } && list.any { it.label == "！" })
        assertTrue(list.none { it.label == "?" || it.label == "!" })
        assertNull(key(list, ":").customVariants)
        assertNull(key(list, ";").customVariants)
        assertTrue("?" in requireNotNull(key(list, "？").customVariants))
        assertTrue("!" in requireNotNull(key(list, "！").customVariants))
    }

    @Test
    fun twoItemVariantListsDefaultToAsciiAndKeepHintOnAscii() {
        for (lang in listOf(zh, ja)) {
            val list = chars(lang, 1)
            for (full in listOf("？", "！", "：", "；")) {
                val k = list.firstOrNull { it.label == full } ?: continue
                val vars = requireNotNull(k.customVariants)
                assertEquals(listOf(full, full.let { cjkAscii(it) }), vars)
                // KeyView: popup opens on index vars.size / 2 -> release without sliding commits the ASCII char
                assertEquals(cjkAscii(full), vars[vars.size / 2])
                assertEquals(cjkAscii(full), hintFor(full, vars))
            }
        }
    }

    private fun cjkAscii(full: String): String = when (full) {
        "？" -> "?"
        "！" -> "!"
        "：" -> ":"
        "；" -> ";"
        else -> full
    }

    @Test
    fun tapStillOutputsFullwidthAndHoldPicksLiteralAscii() {
        // KeyboardService.commitKeySafe: literalPunct = text != baseOutput && !baseOutput.equals(text, ignoreCase = true)
        val k = key(chars(zh, 1), "？")
        val baseOutput = k.output ?: k.label
        fun literal(text: String) = text != baseOutput && !baseOutput.equals(text, ignoreCase = true)
        assertEquals(false, literal(k.text(false)))
        assertEquals(true, literal("?"))
        assertEquals("？", Cjk.punctuation(Composer.PINYIN, "?"))
    }

    @Test
    fun bottomRowPunctuationOnSymbolPages() {
        val zhBottom = bottomChars(zh, 1)
        val comma = key(zhBottom, "，")
        val period = key(zhBottom, "。")
        assertEquals(listOf("；", "：", "，", ",", "、"), comma.customVariants)
        assertEquals(listOf("？", "！", "……", "。", ".", "，", "："), period.customVariants)

        val jaBottom = bottomChars(ja, 1)
        assertEquals(listOf(";", ":", "、", ",", "，"), key(jaBottom, "、").customVariants)
        assertEquals(listOf("？", "！", "…", "。", ".", "、", "・"), key(jaBottom, "。").customVariants)
    }

    @Test
    fun symbolsModeKeyHoldShortcutsOnLetterPage() {
        assertEquals(listOf("！", "，", "。", "？", "："), modeKey(zh, 0).extraVariants)
        assertEquals(listOf("！", "、", "。", "？", ":"), modeKey(ja, 0).extraVariants)
        assertEquals(listOf("!", ",", ".", "?", ":"), modeKey(en, 0).extraVariants)
    }

    @Test
    fun letterPageSlotKeysMapAndKeepAsciiVariants() {
        val zhSlots = bottomChars(zh, 0, ",", ".")
        assertEquals(listOf("，", "。"), zhSlots.map { it.label })
        assertEquals(listOf("；", "：", "，", ",", "、"), zhSlots[0].customVariants)
        assertEquals("。", zhSlots[1].text(false))

        val jaSlots = bottomChars(ja, 0, ",", ".")
        assertEquals(listOf("、", "。"), jaSlots.map { it.label })

        val qm = bottomChars(zh, 0, "?", "!")
        assertEquals(listOf("？", "！"), qm.map { it.label })
        assertEquals(listOf("？", "?"), qm[0].customVariants)
        assertEquals(listOf("！", "!"), qm[1].customVariants)

        val plain = bottomChars(zh, 0, "@", "")
        assertEquals("@", plain.single().label)
        assertNull(plain.single().customVariants)
    }

    @Test
    fun englishLayoutIsUnchanged() {
        val p1 = chars(en, 1)
        for (s in listOf("?", "!", ":", ";")) {
            val k = key(p1, s)
            assertNull(k.customVariants)
            assertNull(k.output)
        }
        val bottom = bottomChars(en, 1)
        assertEquals(listOf(";", ":", ",", "'", "\""), key(bottom, ",").customVariants)
        assertEquals(listOf("?", "!", "…", ".", ",", ":", "-"), key(bottom, ".").customVariants)
        val slots = bottomChars(en, 0, ",", ".")
        assertEquals(listOf(",", "."), slots.map { it.label })
    }

    @Test
    fun arabicRtlLayoutIsUnchanged() {
        val p1 = chars(ar, 1)
        assertEquals(listOf("?", "؟", "!"), key(p1, "؟").customVariants)
        val bottom = bottomChars(ar, 1)
        assertEquals(listOf("؛", ":", "،", ",", "'", "\""), key(bottom, "،").customVariants)
        assertEquals(listOf("؟", "!", "…", ".", "،", ":", "-"), key(bottom, ".").customVariants)
        assertEquals(listOf("!", "،", ".", "؟", ":"), modeKey(ar, 0).extraVariants)
    }
}
