package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewFeedbackFeaturesTest {

    @Test
    fun banglaPhonetic_commonWords() {
        assertEquals("আমার", BanglaPhonetic.compose("amar"))
        assertEquals("আমি", BanglaPhonetic.compose("ami"))
        assertEquals("বাংলা", BanglaPhonetic.compose("bangla"))
        assertEquals("বাংলাদেশ", BanglaPhonetic.compose("bangladesh"))
        assertEquals("তুমি", BanglaPhonetic.compose("tumi"))
        assertEquals("কেমন", BanglaPhonetic.compose("kemon"))
        assertEquals("ভালো", BanglaPhonetic.compose("bhalO"))
        assertEquals("ধন্যবাদ", BanglaPhonetic.compose("dhonyobad"))
        assertEquals("প্রিয়", BanglaPhonetic.compose("priyo"))
        assertEquals("স্বাধীন", BanglaPhonetic.compose("swadhIn"))
        assertEquals("চাঁদ", BanglaPhonetic.compose("cha^d"))
        assertEquals("হঠাৎ", BanglaPhonetic.compose("hoThat`"))
        assertEquals("খাও", BanglaPhonetic.compose("khao"))
        assertEquals("অনেক", BanglaPhonetic.compose("onek"))
        assertEquals("সুন্দর", BanglaPhonetic.compose("sundor"))
        assertEquals("বন্ধু", BanglaPhonetic.compose("bondhu"))
    }

    @Test
    fun persianRtlSymbolsAndBrackets() {
        val fa = Languages.all.first { it.id == "fa" }
        val sym1 = KeyboardLayouts.rows(fa, page = 1, withNumbers = false)
        val keys1 = sym1.flatMap { it.keys }
        assertTrue(keys1.any { it.label == "؟" && it.text(false) == "؟" })
        assertTrue(keys1.any { it.label == "؛" && it.text(false) == "؛" })
        assertTrue(keys1.any { it.label == "،" && it.text(false) == "،" })
        assertTrue(keys1.any { it.label == "۱" && it.text(false) == "۱" })
        assertTrue(keys1.any { it.label == "﷼" })
        // На RTL клавиатуре визуальная открывающая «)» выдаёт логическую открывающую «(» (для Bidi и autoPair)
        assertTrue(keys1.any { it.label == ")" && it.text(false) == "(" })
        assertTrue(keys1.any { it.label == "(" && it.text(false) == ")" })

        val sym2 = KeyboardLayouts.rows(fa, page = 2, withNumbers = false)
        val keys2 = sym2.flatMap { it.keys }
        assertTrue(keys2.any { it.label == "٪" && it.text(false) == "٪" })
        assertTrue(keys2.any { it.label == "]" && it.text(false) == "[" })
        assertTrue(keys2.any { it.label == "[" && it.text(false) == "]" })
        assertTrue(keys2.any { it.label == "}" && it.text(false) == "{" })
        assertTrue(keys2.any { it.label == "{" && it.text(false) == "}" })
    }

    @Test
    fun emojiSuggestions_matchCommonWords() {
        assertEquals("❤️", EmojiCatalog.suggestForWord("love"))
        assertEquals("🔥", EmojiCatalog.suggestForWord("fire"))
        assertEquals("🔥", EmojiCatalog.suggestForWord("огонь"))
        assertEquals("👋", EmojiCatalog.suggestForWord("привет"))
        assertEquals("🍕", EmojiCatalog.suggestForWord("pizza"))
        assertEquals("🐱", EmojiCatalog.suggestForWord("кот"))
        assertEquals("😂", EmojiCatalog.suggestForWord("haha"))
        assertNull(EmojiCatalog.suggestForWord("notanemojiwordxyz"))
    }

    @Test
    fun banglaPhoneticLanguageRegistered() {
        val bnPh = Languages.all.firstOrNull { it.id == "bn-phonetic" }
        assertNotNull(bnPh)
        assertEquals(Composer.BANGLA_PHONETIC, bnPh!!.composer)
    }

    @Test
    fun otpDetector_extractsMessagesWhatsappAndClipboardCodes() {
        assertEquals("482910", OtpDetector.extract("Your WhatsApp code: 482-910. Don't share."))
        assertEquals("739204", OtpDetector.extract("<#> G-739204 is your Google verification code."))
        assertEquals("591024", OtpDetector.extract("Confirmation number 591024 for your authentication on 30/12/2026"))
        assertEquals("482910", OtpDetector.extract("OTP:482910 is valid for 10 mins"))
        assertEquals("918273", OtpDetector.extract("918273 is your secret number. Do not share with anyone."))
        assertEquals("1234", OtpDetector.extract("Код подтверждения: 1234"))
        assertNull(OtpDetector.extract("482910", allowBareCode = false))
        assertEquals("482910", OtpDetector.extract("482910", allowBareCode = true))
        assertEquals("482910", OtpDetector.extract("482-910", allowBareCode = true))
        assertNull(OtpDetector.extract("Call me back later at 19:23"))

        OtpDetector.clear(remember = false)
        assertTrue(OtpDetector.checkText("Your OTP is 819203", "com.whatsapp", dedupKey = "k1"))
        assertEquals("819203", OtpDetector.active()?.code)
        OtpDetector.clear(remember = true)
        assertNull(OtpDetector.active())
        // Same dismissed OTP stays suppressed within TTL
        assertEquals(false, OtpDetector.checkText("Your OTP is 819203", "com.whatsapp", dedupKey = "k1"))
        // New OTP replaces cleanly
        assertTrue(OtpDetector.checkText("Your OTP is 994411", "com.whatsapp", dedupKey = "k2"))
        assertEquals("994411", OtpDetector.active()?.code)
        OtpDetector.clear(remember = false)
    }
}
