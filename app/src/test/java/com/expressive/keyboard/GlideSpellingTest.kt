package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class GlideSpellingTest {
    private val engine = WordPredictorEngine
    private val lang = Languages.RU
    private val keys = lang.keyPositions.filterKeys(Char::isLetter)
        .mapValues { (_, p) -> Offset(50 + p.second * 100, 80 + p.first * 165) }

    private fun swipe(typed: String): List<String> {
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
        return HybridSwipeDecoder.decode(path, null, keys, 94f, engine.glideLexicon(lang), "ru")
    }

    @Test fun hyphensBeforeAndAfterLearning() {
        val out = File("build/eval/spelling.tsv")
        out.parentFile?.mkdirs()
        val words = File("src/main/assets/dict/ru.txt").readLines()
        val aliases = listOf("из-за", "из-под", "кто-то", "что-то", "где-то", "почему-то", "как-то")
        try {
            out.printWriter().use { writer ->
                engine.invalidate("ru")
                for (word in aliases) {
                    val result = swipe(word.replace("-", ""))
                    writer.println("seed $word $result")
                    assertEquals(word, result.firstOrNull())
                }
                engine.installDictionary(lang, words)
                for (word in aliases) {
                    val typed = word.replace("-", "")
                    val first = swipe(typed)
                    val tap = engine.autoCorrectionFor(typed, lang, "NORMAL")
                    engine.learn(lang, "", typed, 3)
                    val learned = swipe(typed)
                    writer.println("warm $word $tap $first $learned")
                    assertEquals(word, tap)
                    assertEquals(word, engine.autoCorrectionFor(typed, lang, "NORMAL"))
                    assertEquals(word, first.firstOrNull())
                    assertEquals(word, learned.firstOrNull())
                    assertFalse(learned.contains(typed))
                }
            }
        } finally {
            for (word in aliases) engine.forget(lang, word.replace("-", ""))
        }
    }
    @Test fun previousSwipeKeepsItsWeightsAndNewWordsStayAtTheEnd() {
        val original = File("src/main/assets/dict/en.txt").readLines()
        val en = Languages.EN
        val word = original[900]
        val another = original[909]
        val added = "qzcustomtest"
        try {
            engine.installDictionary(en, original)
            val plain = engine.glideLexicon(en)
            engine.learn(en, "", word, 4)
            engine.learn(en, "", another, 5)
            val first = engine.glideLexicon(en)
            val index = first.indexOfFirst { it.first == word }
            val weight = first[index].second
            assertTrue(weight < plain[index].second)
            assertTrue(first.first { it.first == another }.second < plain.first { it.first == another }.second)
            engine.learn(en, "", word, 7)
            engine.learn(en, "", added, 3)
            val next = engine.glideLexicon(en)
            assertEquals(plain.size, first.size)
            assertEquals(first.size + 1, next.size)
            assertEquals(added, next.last().first)
            assertEquals(weight, first[index].second)
            assertTrue(next[index].second < weight)
        } finally {
            for (w in listOf(word, another, added)) engine.forget(en, w)
        }
    }

}
