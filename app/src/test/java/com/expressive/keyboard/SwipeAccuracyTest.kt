package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import java.io.File
import kotlin.random.Random
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger

/**
 * Детерминированный прогон без Android. По умолчанию проверяется и путь без модели.
 * Для полного прогона передать JVM теста -Dswipe.native=true и java.library.path
 * с локальной сборкой materialboard_swipe для архитектуры хоста.
 */
class SwipeAccuracyTest {
    private val engine = WordPredictorEngine

    @Test fun calibratedRankingRespectsBetterAlignmentAndKeepsAlternatives() {
        val aligned = HybridSwipeDecoder.RankedWord("pay", 1f, 2f, 0.2f)
        fun result(cost: Float, distance: Float, limit: Int = 3) =
            HybridSwipeDecoder.order(listOf(aligned,
                HybridSwipeDecoder.RankedWord("play", 1.5f, cost, distance)), limit)
        assertEquals(listOf("pay", "play"), result(1.5f, 0.3f))
        assertEquals(listOf("pay"), result(1.5f, 0.3f, 1))
        assertEquals(listOf("play", "pay"), result(1.5f, 0.1f))
        assertEquals(listOf("play", "pay"), result(0.5f, 0.3f))
        assertTrue(HybridSwipeDecoder.order(emptyList(), 3).isEmpty())
    }

    @Test fun rapidSwipesWaitForThePreviousWordAndCancelTogether() {
        val queue = GlideQueue(CoroutineScope(Dispatchers.Unconfined))
        val words = mutableListOf<String>()
        val first = CompletableDeferred<Unit>()
        queue.enqueue { first.await(); words += "hello" }
        queue.enqueue { words += " " }
        queue.enqueue { words += "w" }
        queue.enqueue { words += "orld" }
        assertTrue(queue.pending)
        assertTrue(words.isEmpty())
        first.complete(Unit)
        assertEquals(listOf("hello", " ", "w", "orld"), words)
        assertFalse(queue.pending)

        val old = CompletableDeferred<Unit>()
        queue.enqueue { old.await(); words += "старое" }
        queue.enqueue { words += "поле" }
        queue.cancel()
        queue.enqueue { words += "новое" }
        old.complete(Unit)
        assertEquals(listOf("hello", " ", "w", "orld", "новое"), words)
    }

    private fun layout(lang: KeyboardLanguage) = lang.keyPositions.filterKeys(Char::isLetter)
        .mapValues { (_, p) -> Offset(50 + p.second * 100, 80 + p.first * 165) }

    @Test fun shortSwipesRequireTwoDifferentKeysAndDictionaryEvidence() {
        val keys = mapOf('w' to Offset(173f, 1740f), 'e' to Offset(278f, 1740f), 'r' to Offset(383f, 1740f))
        val points = (0..6).map { Offset(197f + 13f * it, 1776f + it) }
        fun accept(p: List<Offset>, time: Long = 80) =
            looksLikeGlide(p, keys, 105f, time) { pair -> pair == "we" }
        assertTrue(accept(points))
        assertFalse(looksLikeGlide(points, keys, 105f, 80))
        assertFalse(accept(points.reversed()))
        assertFalse(accept(points, 38))
        assertFalse(accept(points.take(5)))
        assertFalse(accept(points + points.reversed(), 145))
        assertFalse(accept(points.map { it + Offset(105f, 0f) }))
        val returnStroke = listOf(keys.getValue('w'), keys.getValue('r'), keys.getValue('w'))
        assertTrue(accept(returnStroke, 265))
    }

    @Test fun crossingAKeyAndSlowingDownOnItAreDifferent() {
        val keys = layout(Languages.EN)
        val a = keys.getValue('a')
        val path = (0..20).map { a + Offset(10f * it, 0f) }
        val choices = listOf("ad" to 0f, "asd" to 1f)
        fun decode(times: List<Double>?) =
            HybridSwipeDecoder.decode(path, times, keys, 94f, choices, "en").first()
        assertEquals("ad", decode(null))
        assertEquals("ad", decode(path.indices.map { it * 9.0 }))
        assertEquals("asd", decode(path.indices.map { it * 9.0 + if (it > 10) 80 else 0 }))
        assertFalse(looksLikeGlide(path.take(5), keys, 94f, 130))
        assertFalse(looksLikeGlide(path, keys, 94f, 35))
    }

    @Test fun sameGestureUsesContextAndKeepsSpellingVariants() {
        fun checkVariants(lang: KeyboardLanguage, a: String, b: String) {
            val keys = layout(lang)
            val path = a.mapNotNull { keys[it] }
            val lexicon = listOf(a to 0f, b to 1f)
            val result = HybridSwipeDecoder.decode(path, null, keys, 94f, lexicon, lang.id) {
                if (it == b) 2f else 0f
            }
            assertEquals(listOf(b, a), result)
        }
        checkVariants(Languages.RU, "все", "всё")
        checkVariants(Languages.EN, "dont", "don't")
        checkVariants(Languages.EN, "to", "too")
    }

    @Test fun endpointIndexKeepsAliasesPersonalWordsAndLexiconOrder() {
        val keys = layout(Languages.RU)
        val base = listOf("ещё", "еще", "ёжик", "ежик", "ёж", "еда", "мама", "hello").map { it to 2f }
        val words = base + ("ёжики" to 0f)
        val indexed = VersionedGlideLexicon(words, 1, GlideEndpoints(base))
        for ((text, expected) in mapOf("ежики" to "ёжики", "ежик" to "ёжик", "еще" to "ещё", "мама" to "мама")) {
            val path = text.map(keys::getValue)
            fun decode(lex: List<Pair<String, Float>>) = GlideDecoder.decode(path, keys, 94f, lex, 8)
            val result = decode(indexed)
            assertEquals(decode(words), result)
            for (origin in listOf(path.first(), keys.getValue('а'))) {
                val start = indexed.endpoints.prepare(origin, keys, 94f)
                val cached = GlideDecoder.decodeScored(path, keys, 94f, indexed, 8, start = start)
                assertEquals(result, cached.first.map { it.first })
                val concurrent = runBlocking {
                    HybridSwipeDecoder.decodeConcurrent(path, null, keys, 94f, indexed, "ru", start) { 0f }
                }
                assertEquals(HybridSwipeDecoder.decode(path, null, keys, 94f, indexed, "ru"), concurrent)
            }
            assertTrue(expected in result)
            assertFalse("hello" in result)
        }
    }

    @Test fun releaseDoesNotTrimARealReturnAcrossAKey() {
        val path = listOf(0f, 50f, 100f, 150f, 40f).map { Offset(it, 0f) }
        val times = path.indices.map { it * 12.0 }
        assertEquals(path, GlideDecoder.trimLiftOffJitter(path, times, 94f).first)
        val flick = path.dropLast(1) + Offset(125f, 0f)
        val trimmed = GlideDecoder.trimLiftOffJitter(flick, times, 94f)
        assertEquals(path.dropLast(1), trimmed.first)
        assertEquals(times.dropLast(1), trimmed.second)
    }

    // Неравномерная скорость, срезанные углы и смещение пальца при отпускании.
    internal fun trace(
        word: String, keys: Map<Char, Offset>, r: Random, profile: Int, variableSpeed: Boolean = false
    ): List<Offset> {
        val scale = if (variableSpeed) listOf(0.16f, 0.27f, 0.37f)[profile]
            else listOf(0.17f, 0.30f, 0.44f)[profile]
        fun noise() = (r.nextFloat() + r.nextFloat() + r.nextFloat() - 1.5f) * 2f
        val shift = Offset(noise() * 40, noise() * 45) * profile.toFloat() / 2f
        val anchors = word.mapNotNull { GlideDecoder.resolveKey(it, keys)?.let(keys::get) }
            .fold(mutableListOf<Offset>()) { points, key ->
                if (points.lastOrNull() != key) points.add(key)
                points
            }
            .map { it + shift + Offset(noise() * 90, noise() * 112) * scale }
        val points = mutableListOf(anchors.first())
        for ((a, b) in anchors.zipWithNext()) {
            val n = if (variableSpeed) 5 + ((b - a).getDistance() / (32 + r.nextInt(45))).toInt()
                else 4 + ((b - a).getDistance() / (42 + profile * 19)).toInt()
            for (j in 1..n) {
                val u = j.toFloat() / n
                val eased = u * u * (3 - 2 * u)
                points += a + (b - a) * (if (variableSpeed) u * 0.67f + eased * 0.33f else eased)
            }
        }
        val smoothed = points.mapIndexed { i, p ->
            if (i == 0 || i == points.lastIndex) p else {
                val part = points.subList(maxOf(0, i - profile - 1), minOf(points.size, i + profile + 2))
                part.reduce(Offset::plus) / part.size.toFloat()
            }
        }
        return if (profile == 2) smoothed + (points.last() + Offset(noise() * 38, noise() * 40)) else smoothed
    }

    @Test fun replay() {
        val native = System.getProperty("swipe.native") == "true"
        val handle = if (native) {
            check(NeuralSwipeNative.loaded)
            NeuralSwipeNative.nativeLoad(File("src/main/assets/ml/swipe-model.bin").readBytes()).also { check(it != 0L) }
        } else 0L
        val latin = if (native) {
            NeuralSwipeNative.nativeLoad(File("src/main/assets/ml/swipe-latin.bin").readBytes()).also { check(it != 0L) }
        } else 0L
        fun setHandle(h: Long, name: String = "nativeHandle") {
            if (!native) return
            // Подключаем JNI в JVM без Android Context и фоновой загрузки ресурсов.
            val field = NeuralSwipeDecoder::class.java.getDeclaredField(name)
            field.isAccessible = true
            field.setLong(null, h)
        }
        val independent = File("build/eval/independent.txt")
        val out = File("build/eval/swipe.txt")
        out.parentFile?.mkdirs()
        out.writeText("native=$native\n")
        if (native) independent.writeText("native=true\n")
        try {
            setHandle(handle)
            setHandle(latin, "latinHandle")
            for (lang in listOf(Languages.RU, Languages.EN)) {
                val code = lang.id
                val dict = File("src/main/assets/dict/$code.txt").readLines()
                val words = if (code == "en") engine.addEnglishContractions(LinkedHashSet(dict)).toList() else dict
                val rare = RareWords.parse(File("src/main/assets/dict/${code}_more.txt").readLines())
                engine.installDictionary(lang, words, rare = rare, bigrams = testModel(code), trigrams = testModel(code, true))
                val lex = engine.glideLexicon(lang)
                val keys = layout(lang)
                val vocabulary = words.toHashSet()
                val corpus = File("src/test/resources/phrases_$code.txt").readLines().flatMap { line ->
                    val tokens = line.lowercase().split(" ")
                    tokens.mapIndexed { i, w -> Triple(tokens.getOrNull(i - 2).orEmpty(), tokens.getOrNull(i - 1).orEmpty(), w) }
                }.filter { (_, _, w) -> w.length >= 2 && w in vocabulary && w.toSet().size > 1 }
                // Другой генератор скорости и слова вне контрольных фраз, без
                // контекста. Сами слова могут встречаться в обучающем словаре.
                if (native) {
                    val excluded = corpus.mapTo(HashSet()) { it.third }
                    val pool = words.take(15_000).filter { w ->
                        w.length in 3..11 && w !in excluded && w.all { it in keys } && w.toSet().size > 1
                    }
                    for (profile in 1..2) {
                        val r = Random(9232 + profile)
                        val cases = pool.shuffled(r).take(200)
                        var first = 0
                        var three = 0
                        for (word in cases) {
                            val path = trace(word, keys, r, profile, variableSpeed = true)
                            val times = path.indices.map { it * 9.0 }
                            val result = HybridSwipeDecoder.decode(path, times, keys, 94f, lex, code)
                            if (word == result.firstOrNull()) first++
                            if (word in result) three++
                        }
                        independent.appendText("$code mode=$profile n=200 first=$first three=$three\n")
                        assertEquals(200, cases.size)
                        assertTrue("$code profile $profile top1 $first", first >= if (profile == 1) 182 else 158)
                        assertTrue("$code profile $profile top3 $three", three >= if (profile == 1) 194 else 184)
                    }
                }
                for (profile in 0..2) {
                    val r = Random(749 + profile)
                    val cases = corpus.shuffled(r).take(if (native) 120 else 30)
                    var top = 0
                    var three = 0
                    val calls = AtomicInteger()
                    var rejected = 0
                    var acceptedCorrect = 0
                    val times = mutableListOf<Long>()
                    val misses = mutableListOf<String>()
                    for ((a, b, w) in cases) {
                        val path = trace(w, keys, r, profile)
                        val t = path.indices.map { it * 9.0 }
                        val accepted = looksLikeGlide(path, keys, 94f, t.last().toLong())
                        if (!accepted) rejected++
                        val ctx = engine.glideContext(lang, b, a)
                        val prepared = (lex as? VersionedGlideLexicon)?.endpoints?.prepare(path.first(), keys, 94f)
                        val start = System.nanoTime()
                        val res = runBlocking {
                            HybridSwipeDecoder.decodeConcurrent(path, t, keys, 94f, lex, code, prepared) {
                                calls.incrementAndGet()
                                ctx(it)
                            }
                        }
                        times += System.nanoTime() - start
                        if (w == res.firstOrNull()) {
                            top++
                            if (accepted) acceptedCorrect++
                        } else misses += "$w→${res.joinToString("/")}"
                        if (w in res) three++
                    }
                    val n = cases.size
                    assertEquals(if (native) 120 else 30, n)
                    assertTrue("Context on too many candidates: $calls", calls.get() < n * 2000)
                    assertTrue("$code profile $profile top1 $top: $misses", top >= n * (if (profile == 2) 0.70 else 0.89))
                    assertTrue("$code profile $profile top3 $three", three >= n * (if (profile == 2) 0.86 else 0.98))
                    times.sort()
                    out.appendText(
                        "$code mode=$profile n=$n first=$top three=$three rejected=$rejected " +
                            "acceptedCorrect=$acceptedCorrect ctx=${calls.get() / n} medianUs=${times[n / 2] / 1000} " +
                            "p95Us=${times[n * 95 / 100] / 1000}\n$misses\n"
                    )
                }
            }
        } finally {
            setHandle(0)
            setHandle(0, "latinHandle")
            if (native) {
                NeuralSwipeNative.nativeFree(handle)
                NeuralSwipeNative.nativeFree(latin)
            }
        }
    }
}

