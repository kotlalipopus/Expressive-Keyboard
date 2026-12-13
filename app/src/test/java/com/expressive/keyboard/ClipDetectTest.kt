package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipDetectTest {
    private fun d(s: String) = ClipDetect.detect(s)

    @Test fun codeAlone() {
        assertEquals(ClipDetect.Found(ClipDetect.Kind.CODE, "482913", true), d("482913"))
        assertEquals(ClipDetect.Found(ClipDetect.Kind.CODE, "482913", true), d(" 482 913 "))
        assertEquals(ClipDetect.Found(ClipDetect.Kind.CODE, "482913", true), d("482-913"))
    }

    @Test fun codeInMessage() {
        assertEquals("482913", d("Your verification code is 482913. Do not share it.")?.value)
        assertEquals("5521", d("Ваш код: 5521")?.value)
        assertEquals("5521", d("Код подтверждения 5521")?.value)
        assertEquals("773204", d("ඔබගේ OTP අංකය 773204 වේ")?.value)
        assertEquals("1234", d("G-1234 is your Google verification code")?.value)
    }

    @Test fun numbersWithoutCodeWordsAreNotCodes() {
        assertNull(d("Meet at 1930 near the station"))
        assertNull(d("The total is 2500.50 rupees"))
        assertNull(d("In 2024 we moved"))
    }

    @Test fun links() {
        assertEquals(ClipDetect.Found(ClipDetect.Kind.LINK, "https://example.com/a?b=1", true), d("https://example.com/a?b=1"))
        assertEquals("https://example.com/x", d("Look: https://example.com/x.")?.value)
        assertEquals("www.example.org", d("see www.example.org, it is good")?.value)
    }

    @Test fun emails() {
        assertEquals(ClipDetect.Found(ClipDetect.Kind.EMAIL, "someone@example.com", true), d("someone@example.com"))
        assertEquals("a.b@mail.co.uk", d("write to a.b@mail.co.uk please")?.value)
    }

    @Test fun phones() {
        assertEquals(ClipDetect.Found(ClipDetect.Kind.PHONE, "+94 77 123 4567", true), d("+94 77 123 4567"))
        assertEquals("(011) 234-5678", d("Call (011) 234-5678 tomorrow")?.value)
        assertEquals(ClipDetect.Kind.PHONE, d("0771234567")?.kind)
    }

    @Test fun plainText() {
        assertNull(d("Just some words"))
        assertNull(d(""))
    }
}
