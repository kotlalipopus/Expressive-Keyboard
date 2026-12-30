package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class HinglishGlideTest {
    private val engine = WordPredictorEngine

    private fun swipePath(lang: KeyboardLanguage, typed: String): Pair<Map<Char, Offset>, List<Offset>> {
        val keys = lang.keyPositions.filterKeys(Char::isLetter)
            .mapValues { (_, p) -> Offset(50 + p.second * 100, 80 + p.first * 165) }
        val points = typed.map(keys::getValue).fold(mutableListOf<Offset>()) { acc, point ->
            if (point != acc.lastOrNull()) acc.add(point)
            acc
        }
        val path = buildList {
            add(points.first())
            for ((a, b) in points.zipWithNext()) {
                for (i in 1..12) add(a + (b - a) * (i / 12f))
            }
        }
        return keys to path
    }

    @Test fun resolvePredictionLanguageAppliesCompatibleLatinChoice() {
        val resolvedEn = Languages.resolvePredictionLanguage(Languages.EN, "hinglish")
        assertEquals("hinglish", resolvedEn.id)
        assertEquals("hinglish", resolvedEn.dict)
        assertEquals(Languages.EN.rows, resolvedEn.rows)

        // Cyrillic layout stays on its own dictionary even when Hinglish is selected.
        val resolvedRu = Languages.resolvePredictionLanguage(Languages.RU, "hinglish")
        assertEquals("ru", resolvedRu.id)
        assertEquals("ru", resolvedRu.dict)

        val auto = Languages.resolvePredictionLanguage(Languages.EN, "AUTO")
        assertEquals("en", auto.id)
    }

    @Test fun hinglishAutocompleteAndGlideRecognizeNahiAndAaho() {
        val hinglishLang = Languages.resolvePredictionLanguage(Languages.EN, "hinglish")
        val enTop = File("src/main/assets/dict/en.txt").readLines().take(250)
        val hinglishWords = File("src/main/assets/dict/hinglish.txt").readLines()
        val combined = LinkedHashSet<String>(enTop.size + hinglishWords.size).apply {
            addAll(enTop)
            addAll(hinglishWords)
        }.toList()

        engine.installDictionary(hinglishLang, combined)

        val snapNahi = engine.predict("nah", "", null, hinglishLang, capitalizeNext = false)
        assertNotNull(snapNahi)
        assertTrue(
            "Expected 'nahi' in suggestions: ${snapNahi?.chips}",
            snapNahi!!.chips.any { it.commitWord.equals("nahi", ignoreCase = true) }
        )

        val snapAaho = engine.predict("aah", "", null, hinglishLang, capitalizeNext = false)
        assertNotNull(snapAaho)
        assertTrue(
            "Expected 'aaho' in suggestions: ${snapAaho?.chips}",
            snapAaho!!.chips.any { it.commitWord.equals("aaho", ignoreCase = true) }
        )

        val lexicon = engine.glideLexicon(hinglishLang)
        val (keysNahi, pathNahi) = swipePath(hinglishLang, "nahi")
        val glideNahi = GlideDecoder.decode(pathNahi, keysNahi, 94f, lexicon)
        assertEquals("nahi", glideNahi.firstOrNull())

        val (keysAaho, pathAaho) = swipePath(hinglishLang, "aaho")
        val glideAaho = GlideDecoder.decode(pathAaho, keysAaho, 94f, lexicon)
        assertEquals("aaho", glideAaho.firstOrNull())
    }
}
