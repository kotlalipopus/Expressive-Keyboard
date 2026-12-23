package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import org.junit.Assert.*
import org.junit.Test

class TypingPacksTest {
    private fun lang(id: String) = Languages.builtIn.first { it.id == id }

    @Test fun signedIndexRejectsChanges() {
        val bytes = File("src/test/resources/catalog-v1.txt").readText().replace("\r\n", "\n").toByteArray()
        val entries = TypingPacks.catalog(bytes)
        assertTrue(entries.keys.containsAll(listOf("es", "de", "hi", "ar", "uk")))
        assertTrue(entries.keys.all { code -> Languages.builtIn.any { it.dict == code } })
        assertTrue(entries.keys.all { it in TypingPacks.available })
        bytes[bytes.lastIndex - 1] = 'x'.code.toByte()
        assertTrue(runCatching { TypingPacks.catalog(bytes) }.isFailure)
        assertTrue(runCatching { TypingPacks.catalog(byteArrayOf()) }.isFailure)
    }

    @Test fun sizeAndChecksumBeforeParsing() {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).bufferedWriter().use { writer ->
            repeat(500) { writer.append("été").append(('a'.code + it % 26).toChar()).append(('a'.code + it / 26).toChar()).append('\n') }
            writer.append("#2\nle mot/6\n#3\nvoici le mot/6\n")
        }
        val data = out.toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        val entry = TypingPacks.Entry("fr", data.size, 500, hash)
        val pack = TypingPacks.parse(data, entry)
        assertEquals(500, pack.words.size)
        assertNotNull(pack.bigrams)
        assertNotNull(pack.trigrams)
        assertEquals(listOf("mot"), pack.bigrams!!.next("le"))
        assertEquals(listOf("mot"), pack.trigrams!!.next("voici|le"))
        for (invalid in listOf(entry.copy(size = 1), entry.copy(count = 501), entry.copy(hash = "0".repeat(64)))) {
            assertTrue(runCatching { TypingPacks.parse(data, invalid) }.isFailure)
        }
        assertTrue(TypingPacks.fits(100_000_000, 2_500_000, 300_000))
        assertFalse(TypingPacks.fits(15_999_999, 0, 1))
        assertFalse(TypingPacks.fits(100_000_000, 25_000_000, 1))
        assertFalse(TypingPacks.fits(-1, 0, 1))
        assertFalse(TypingPacks.fits(100_000_000, 0, 1_000_001))
    }

    @Test fun dictionaryLookupUsesLanguageAndCanonicalSpelling() {
        val engine = WordPredictorEngine
        assertEquals("ışık", engine.lookupForm("Işık", lang("tr")))
        assertEquals("izmir", engine.lookupForm("İzmir", lang("tr")))
        assertEquals("école", engine.lookupForm("e\u0301cole", lang("fr")))
        assertEquals("țară", engine.lookupForm("ţară", lang("ro")))
        assertEquals("об'єкт", engine.lookupForm("об’єкт", lang("uk")))
        assertEquals("всё", engine.lookupForm("Всё", Languages.RU))
    }

    @Test fun gesturesPreserveSpellingWithoutExtraKeys() {
        val pairs = listOf("uk об’єкт", "hi किताब", "hi नमस्ते", "fa می‌روم", "bn বাংলা",
            "te తెలుగు", "th สวัสดี", "mr नमस्कार", "de straße", "es mañana", "fr école")
        for (sample in pairs) {
            val (code, word) = sample.split(" ")
            val keys = lang(code).keyPositions.filterKeys(Char::isLetter).mapValues { (_, p) ->
                Offset(50 + p.second * 100, 80 + p.first * 165)
            }
            val path = word.filterNot(::isSwipeDecoration).map { keys.getValue(requireNotNull(GlideDecoder.resolveKey(it, keys))) }
            assertTrue(sample, word.all(WordPredictorEngine::isWordChar))
            val lexicon = listOf(word to 0f)
            assertEquals(sample, word, GlideDecoder.decode(path, keys, 94f, lexicon).firstOrNull())
        }
    }

    @Test fun oppositePerKeyOffsetsDoNotCancel() {
        val profile = TouchCalibration()
        val points = listOf(KeyTouch(.2f, 0f), KeyTouch(-.2f, 0f), KeyTouch(.2f, 0f), KeyTouch(-.2f, 0f))
        repeat(30) { profile.observe(points, "ñañá") }
        val adjusted = profile.adjust(points, "ñañá")!!
        assertTrue(adjusted.first()!!.dx in 0f..0.15f)
        assertTrue(adjusted.last()!!.dx in -0.15f..0f)
        assertEquals(points, profile.adjust(points, "bcde"))
    }
}
