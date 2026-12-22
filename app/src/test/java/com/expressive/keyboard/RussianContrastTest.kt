package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import java.io.File
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RussianContrastTest {
    private val engine = WordPredictorEngine
    private val lang = Languages.RU
    private val pairs = """
        проверь поверь проверьте поверьте проверить поверить проверил поверил вертит верит
        вертеть верить вертится верится опечатка отпечатка опечатки отпечатки выключи включи
        выключить включить посмотри смотри пишет пишут проеду поеду напиши запиши
        запиши подпиши подпишет напишет перевести привести привезти уезжает приезжает
        работает работают работаем работал хочешь хочет отвечает ответит готовится готовиться
        закрыть открыть открою закрою пройдёт пойдёт пойдём пройдём
    """.trim().split(Regex("\\s+")).distinct()

    private val frequent by lazy { lines("") }
    private val rare by lazy { RareWords.parse(lines("_more")) }
    private fun lines(suffix: String) = File("src/main/assets/dict/ru$suffix.txt").readLines()

    private fun install() {
        engine.installDictionary(lang, frequent, rare,
            lines("_typos").associate { it.substringBefore(' ') to it.substringAfter(' ') },
            testModel("ru"), lines("_names").toSet(), testModel("ru", true))
    }

    @Test fun alignmentSumsPathsAndFoldsRepeatedKeys() {
        // Three time steps, three equal probabilities at each step. Five of
        // 27 paths collapse to АБ (including ААБ, АББ and А_blank_Б).
        val labels = intArrayOf('а'.code, 'б'.code)
        val scores = NeuralSwipeDecoder.Alignment(FloatArray(9) { -kotlin.math.ln(3f) },
            labels, setOf('а', 'б'))
        assertEquals(kotlin.math.ln(5f / 27), scores.score("аб")!!, 1e-5f)
        assertEquals(kotlin.math.ln(1f / 27), scores.score("аба")!!, 1e-5f)
        assertEquals(scores.score("аб"), scores.score("ааб"))
        assertNull(scores.score("ав"))
        assertNull(scores.score("аа"))
    }

    @Test fun russianCorrectionsNeedEvidence() {
        install()
        fun fix(word: String, strength: String = "NORMAL", tapped: Boolean = true) =
            engine.autoCorrectionFor(word, lang, strength, "",
                if (tapped) List(word.length) { KeyTouch(0f, 0f) } else null)
        assertEquals("докажешь", fix("докпжешь"))
        assertEquals("нейтральную", fix("нейтралтную"))
        assertNull(fix("нейтралтную", tapped = false))
        assertNull(fix("нейтралтную", "SAFE"))
        assertNull(fix("Нейтралтную"))
        assertNull(fix("делат"))
        assertNull(fix("исправлят"))
        assertNull(fix("выслушат"))
    }

    @Test fun dictionaryProbes() {
        install()
        val excluded = pairs.toHashSet()
        val out = File("build/eval/ru-control.tsv")
        out.parentFile?.mkdirs()
        out.printWriter().use { file ->
            var neighborHits = 0
            var neighborErrors = 0
            fun probe(kind: String, expected: String, typed: String) {
                val touches = List(typed.length) { KeyTouch(0f, 0f) }
                val result = engine.autoCorrectionFor(typed, lang, "NORMAL", "", touches)
                if (kind.endsWith("Near") && result != null) {
                    if (result.lowercase().replace('ё', 'е') == expected.replace('ё', 'е')) neighborHits++
                    else if (result != typed) neighborErrors++
                }
                file.println("$kind $expected $typed ${result ?: typed}")
            }
            val letters = lang.keyPositions.filterKeys(Char::isLetter)
            val nearby = letters.mapValues { (c, pos) ->
                letters.filter { (k, p) -> k != c && p.first == pos.first &&
                    kotlin.math.abs(p.second - pos.second) < 1.1f }.keys.toList()
            }
            fun sample(name: String, pool: List<String>, random: Random) {
                for (word in pool.filter { it.length in 6..14 && it !in excluded &&
                    it.all { c -> c in letters } }.shuffled(random).take(1000)) {
                    probe(name + "Keep", word, word)
                    val i = random.nextInt(1, word.lastIndex)
                    val c = word[i]
                    probe(name + "Omit", word, word.removeRange(i, i + 1))
                    if (word[i+1] != c) probe(name + "Swap", word,
                        word.take(i) + word[i+1] + c + word.drop(i+2))
                    val next = nearby.getValue(c).randomOrNull(random) ?: continue
                    probe(name + "Near", word, word.replaceRange(i, i+1, next.toString()))
                }
            }
            sample("main", frequent, Random(81927))
            sample("rare", rare.sortedBy { it.second }.take(90_000).map { it.first }, Random(72294))
            assertTrue("neighbor hits=$neighborHits", neighborHits >= 790)
            assertTrue("wrong substitutions=$neighborErrors", neighborErrors <= 25)
        }
    }

    @Test fun russianContrasts() {
        install()
        val lex = engine.glideLexicon(lang)
        val keys = lang.keyPositions.filterKeys(Char::isLetter)
            .mapValues { (_, p) -> Offset(50 + p.second * 100, 80 + p.first * 165) }
        val replay = SwipeAccuracyTest()
        val native = System.getProperty("swipe.native") == "true"
        val field = NeuralSwipeDecoder::class.java.getDeclaredField("nativeHandle").apply { isAccessible = true }
        val previous = field.getLong(null)
        val handle = if (native) NeuralSwipeNative.nativeLoad(File("src/main/assets/ml/swipe-model.bin").readBytes()) else 0L
        if (native) check(handle != 0L)
        val out = File("build/eval/ru-pairs.tsv")
        out.parentFile?.mkdirs()
        try {
            field.setLong(null, handle)
            out.printWriter().use { file ->
                val r = Random(82955)
                for (mode in 0..3) for (word in pairs) {
                    val path = if (mode == 0) buildList {
                        val anchors = word.replace('ё', 'е').map(keys::getValue)
                        add(anchors.first())
                        for ((a, b) in anchors.zipWithNext()) {
                            val n = 6 + ((a-b).getDistance() / 90).toInt()
                            for (i in 1..n) {
                                val u = i.toFloat()/n
                                add(a+(b-a)*(u*u*(3-2*u)))
                            }
                        }
                    } else replay.trace(word, keys, r, mode-1, variableSpeed = false)
                    val times = path.indices.map { it * 12.0 }
                    val result = HybridSwipeDecoder.decode(path, times, keys, 94f, lex, "ru")
                    if (native && mode == 0 && word in setOf("проверь", "поверь", "проверьте", "поверьте",
                            "проверить", "поверить", "вертит", "верит", "опечатки", "отпечатки")) {
                        assertEquals(word, result.firstOrNull())
                    }
                    file.println("$mode $word ${result.joinToString("/")}")
                }
            }
        } finally {
            field.setLong(null, previous)
            if (native) NeuralSwipeNative.nativeFree(handle)
        }
    }
}
