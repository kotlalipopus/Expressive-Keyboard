package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class TypingPerformanceTest {
    @Test fun previousWordAndSentenceShareOneRead() {
        var calls = 0
        val context = PredictionContext.read("д", "КАК") { n ->
            calls++
            assertEquals(96, n)
            "старый текст\nПривет как д"
        }
        assertEquals(1, calls)
        assertTrue(context.matchesComposition)
        assertEquals("Привет", context.previous2)
        assertEquals("Привет как", context.line)
        assertEquals("", PredictionContext.read("д", "как") { "слово, как д" }.previous2)
        assertEquals("rock'n-roll", PredictionContext.read("go", "is") { "rock'n-roll is go" }.previous2)
        assertEquals(PredictionContext("", "hi 🙂", false), PredictionContext.read("x", "hi") { "hi 🙂" })
        assertEquals(PredictionContext.EMPTY, PredictionContext.read("abc", "") { null })
        assertEquals(PredictionContext.EMPTY, PredictionContext.read("abc", "") { error("editor gone") })
        assertEquals("", PredictionContext.read("", "abc") { "xyz def " }.previous2)
        assertEquals("x".repeat(95), PredictionContext.read("а", "") { "x".repeat(95) + "а" }.line)
    }

    @Test fun rollingContextMatchesTheEditorAfterCorrectionAndSplit() {
        var editor = ""
        var context = PredictionContext.START
        for (word in listOf("Привет", "как", "дела", "всё хорошо", "a".repeat(90), "one", "two")) {
            context = context.afterSpace(word)
            editor += "$word "
            val fresh = PredictionContext.read("", word.substringAfterLast(' ')) { n -> editor.takeLast(n) }
            assertEquals(fresh.previous2, context.previous2)
            assertEquals(fresh.line, context.line)
        }
        val fragment = PredictionContext.read("шел", "") { "он пришел" }
        assertEquals("", fragment.afterSpace("шёл").previous2)
        assertEquals("он пришёл", fragment.afterSpace("шёл").line)
    }

    @Test fun swipeSnapshotKeepsActualSeparator() {
        for (prefix in listOf("", "hello ", "hi\n", "(", "вы", "  ")) {
            val ctx = PredictionContext.read("a", "") { prefix + "a" }
            assertTrue(ctx.matchesComposition)
            assertEquals(prefix.lastOrNull(), ctx.characterBeforeWord)
        }
        assertFalse(PredictionContext.read("a", "") { "else" }.matchesComposition)
        val ctx = PredictionContext.read("к", "") { "нам हिंदी к" }
        assertEquals("हिंदी", ctx.lastWord)
        assertEquals("нам", ctx.penultimateWord)
    }

    @Test fun exactRarePathCanWinWithoutExpandingTheTrie() {
        val letters = "abcdefg"
        val keys = letters.mapIndexed { i, ch -> ch to Offset(i * 100f, 50f) }.toMap()
        val labels = letters.map(Char::code).toIntArray()
        val scores = FloatArray(letters.length * (letters.length + 1)) { -25f }
        for (i in letters.indices) scores[i * (letters.length + 1) + i + 1] = 0f
        val main = listOf("ab" to 0f, "abg" to 0.1f)
        val dictionary = LangDict(main.map { it.first })
        val lex = VersionedGlideLexicon(main, 1, GlideEndpoints(main), dictionary)
        fun best() = NeuralSwipeDecoder.decodeScores(
            scores, labels, keys.values.toList(), keys, 100f, 100f, lex, "test-rare"
        ).firstOrNull()
        try {
            assertNotEquals("abccdefg", best())
            dictionary.rare = RareWords(listOf("abccdefg" to 12), 50000)
            assertEquals("abccdefg", best())
            dictionary.rare = null
            assertNotEquals("abccdefg", best())
        } finally {
            NeuralSwipeDecoder.trimMemory()
        }
    }

    @Test fun swipeTrieUsesCurrentWordsAndPriorsEvenWhenSizeStaysConstant() {
        val keys = "abc".mapIndexed { i, ch -> ch to Offset(i * 100f, 50f) }.toMap()
        val path = keys.values.toList()
        val labels = keys.keys.map { it.code }.toIntArray()
        val scores = FloatArray(4 * 4) { -30f }
        // Последовательность a, b, пусто, c.
        for ((t, k) in listOf(1, 2, 0, 3).withIndex()) scores[t * 4 + k] = 0f
        fun result(vararg entries: Pair<String, Float>) = NeuralSwipeDecoder.decodeScores(
            scores, labels, path, keys, 100f, 100f, entries.toList(), "test"
        )
        try {
            assertEquals(listOf("abc", "ábc"), result("abc" to 0f, "ábc" to 3f, "aba" to 1f))
            assertEquals(listOf("ábc", "abc"), result("abc" to 5f, "ábc" to 1f, "aba" to 1f))
            assertEquals(listOf("abbc", "a-bc"), result("abbc" to 0f, "aba" to 1f, "a-bc" to 3f))
            assertTrue(result("aaa" to 0f, "xxx" to 0f, "aaa" to 0f).isEmpty())
        } finally {
            NeuralSwipeDecoder.trimMemory()
        }
    }

    @Test fun glideSnapshotsTrackLearningAndDictionaryReplacement() {
        val lang = KeyboardLanguage("glide-test", "T", "Test", "Test", "en", emptyList())
        val engine = WordPredictorEngine
        val words = List(100) { "a" + ('a' + it / 26) + ('a' + it % 26) } + listOf("x", "a1", "can't", "glide")
        engine.installDictionary(lang, words)
        val initial = engine.glideLexicon(lang)
        assertEquals(words.filterNot { it == "x" || it == "a1" }, initial.map { it.first })
        try {
            engine.learn(lang, "", "glide", 30)
            engine.learn(lang, "", "swipe", 2)
            val learned = engine.glideLexicon(lang)
            assertTrue(initial.last().second > learned.last().second)
            assertEquals(initial.size, learned.size)
            assertEquals("glide" to 0f, learned.last())
            engine.learn(lang, "", "swipe")
            val extended = engine.glideLexicon(lang)
            assertEquals("swipe", extended.last().first)
            engine.forget(lang, "swipe")
            assertEquals(learned, engine.glideLexicon(lang))
            assertEquals(initial.size + 1, extended.size)
            engine.installDictionary(lang, words.dropLast(1) + "other")
            assertEquals("other", engine.glideLexicon(lang)[initial.lastIndex].first)
        } finally {
            engine.forget(lang, "glide")
            engine.forget(lang, "swipe")
        }
    }

    @Test fun addressBarSkipsSpellCheckingForUrlsAndUnavailableText() {
        for (before in listOf("https://a", "дом.рф", "text /file", null)) {
            assertTrue(PredictionContext.read("a", "", true) { before }.isUrl)
            assertFalse(PredictionContext.read("a", "") { before }.isUrl)
        }
        assertFalse(PredictionContext.read("слово", "", true) { "a.ru слово" }.isUrl)
        assertFalse(PredictionContext.read("abc", "", true) { "https://a\nabc" }.isUrl)
    }

    @Test fun boundedCompletionRanksMatchFullSort() {
        val words = (List(800) { "prefix$it" } + listOf("a", "aa", "aț", "á", "áb", "ab", "aș", "aş", "șt", "st", "știe", "șț")).shuffled(kotlin.random.Random(5))
        val dict = LangDict(words)
        for (prefix in listOf("p", "pr", "prefix7", "a", "á", "st", "ș", "șt", "z")) {
            for (folded in listOf(false, true)) {
                val expected = words.indices.filter { i ->
                    val w = words[i]
                    if (folded) foldWord(w) != w && w != prefix && matchesTypedPrefix(w, prefix)
                    else w.length > prefix.length && w.startsWith(prefix)
                }
                for (limit in listOf(0, 1, 3, 48, 96, 48, 900)) {
                    assertArrayEquals(expected.take(limit).toIntArray(), dict.completionRanks(prefix, limit, folded))
                }
            }
        }
    }
}
