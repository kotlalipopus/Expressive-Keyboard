package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import java.io.DataOutputStream
import java.io.File
import kotlin.math.*
import kotlin.random.Random
import org.junit.Test

/** Only public bundled dictionaries and synthetic touches. No device input or evaluation gestures. */
class TrainingSamples {
    private val engine = WordPredictorEngine
    private val rng = Random(934795)
    private fun noise() = (rng.nextFloat() + rng.nextFloat() + rng.nextFloat() - 1.5f) * 2f
    private fun DataOutputStream.row(id: Int, correct: Boolean, base: Float, features: FloatArray) {
        writeFloat(id.toFloat())
        writeFloat(if (correct) 1f else 0f)
        writeFloat(base)
        features.forEach(::writeFloat)
    }

    private fun swipe(word: String, keys: Map<Char, Offset>): List<Offset> {
        val spread = 0.10f + rng.nextFloat() * 0.36f
        val shift = Offset(noise() * 73, noise() * 91) * spread
        val anchors = word.map { keys.getValue(it) }.filterIndexed { i, k -> i == 0 || k != keys[word[i-1]] }
            .map { it + shift + Offset(noise() * 95, noise() * 121) * spread }
        val trace = mutableListOf(anchors.first())
        val step = 25 + rng.nextInt(62)
        val ease = rng.nextFloat()
        for ((a, b) in anchors.zipWithNext()) {
            val n = 3 + rng.nextInt(4) + ((b - a).getDistance() / step).toInt()
            for (i in 1..n) {
                val u = i.toFloat() / n
                trace += a + (b - a) * (u * (1 - ease) + u * u * (3 - 2 * u) * ease)
            }
        }
        val radius = rng.nextInt(1, 5)
        return trace.mapIndexed { i, p ->
            when (i) {
                0 -> p
                trace.lastIndex -> p + Offset(noise() * 34, noise() * 42) * rng.nextFloat()
                else -> {
                    val part = trace.subList(max(0, i - radius), min(trace.size, i + radius + 1))
                    part.reduce(Offset::plus) / part.size.toFloat() + Offset(noise(), noise()) * 1.7f
                }
            }
        }
    }

    @Test fun generate() {
        val dir = File("build/typing").apply { mkdirs() }
        for (lang in listOf(Languages.EN, Languages.RU)) {
            val en = lang == Languages.EN
            val code = lang.id
            val words = File("src/main/assets/dict/$code.txt").readLines()
            engine.installDictionary(lang, words)
            val keys = lang.keyPositions.filterKeys(Char::isLetter)
                .mapValues { (_, p) -> Offset(50 + p.second * 100, 80 + p.first * 165) }
            val lex = engine.glideLexicon(lang)
            val exclude = File("src/test/resources/phrases_$code.txt").readText().lowercase().split(Regex("\\s+")).toSet()
            val pool = words.filter { it.length in 3..12 && it !in exclude && it.all(keys::containsKey) && it.toSet().size > 1 }
            val rare = RareWords.parse(File("src/main/assets/dict/${code}_more.txt").readLines())
                .map { it.first }.filter { it.length in 4..12 && it.all(keys::containsKey) }
            File(dir, "tap-$code.dat").outputStream().buffered().let(::DataOutputStream).use { out ->
                repeat(85000) { id ->
                    val unknown = id % 4 == 0
                    val word = if (unknown) rare.random(rng) else pool[min(pool.lastIndex, exp(rng.nextDouble() * ln(pool.size / 30.0)).toInt() * 30 + rng.nextInt(30))]
                    var text = word
                    val k = rng.nextInt(word.lastIndex)
                    if (!unknown) when (rng.nextInt(10)) {
                        0 -> text = word.removeRange(k, k + 1)
                        1 -> text = word.replaceRange(k, k + 2, word.substring(k, k + 2).reversed())
                        2 -> text = word.take(k) + word[k] + word.drop(k)
                    }
                    val spread = 0.11f + rng.nextFloat() * (if (unknown) 0.1f else 0.33f)
                    val touches = ArrayList<KeyTouch>()
                    val typed = buildString {
                        for (ch in text) {
                            val p = keys.getValue(ch) + Offset(noise() * 100, noise() * 121) * spread
                            val hit = keys.minBy { (_, q) ->
                                val dy = abs(p.y - q.y)
                                abs(p.x - q.x) + if (dy < 82.5f) 0f else 10 * dy
                            }
                            val delta = p - hit.value
                            touches.add(KeyTouch((delta.x / 100).coerceIn(-0.5f, 0.5f), (delta.y / 165).coerceIn(-0.5f, 0.5f)))
                            append(hit.key)
                        }
                    }
                    if (typed.length < 3 || (!unknown && typed == word) || (unknown && typed != word)) return@repeat
                    for (c in engine.nearWords(typed, lang, 12f, 4, touches = touches)) {
                        out.row(id, c.word == word, c.score, tapFeatures(typed, c, touches, en))
                    }
                }
            }
            File(dir, "swipe-$code.dat").outputStream().buffered().let(::DataOutputStream).use { out ->
                repeat(7500) { id ->
                    val word = pool.random(rng)
                    val raw = swipe(word, keys)
                    val dt = rng.nextDouble(6.0, 15.0)
                    val (path, times) = GlideDecoder.trimLiftOffJitter(raw, raw.indices.map { it * dt }, 94f)
                    val (choices, ctx) = GlideDecoder.decodeScored(path, keys, 94f, lex, 24)
                    if (ctx == null || choices.none { it.first == word }) return@repeat
                    val matcher = GlideDecoder.PathMatcher(ctx, path, times, GlideDecoder.pitch(keys, 94f))
                    for ((w, cost) in choices) {
                        val features = matcher.features(w, en)
                        out.row(id, w == word, cost + 14f * features[0], features)
                    }
                }
            }
        }
    }
}
