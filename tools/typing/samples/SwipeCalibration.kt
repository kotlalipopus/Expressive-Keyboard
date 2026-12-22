package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import java.io.File
import org.junit.Test

/** Host-only candidate export. See tools/typing/replay/README.md. */
class SwipeCalibration {
    @Test fun trainingCandidates() {
        if (System.getProperty("swipe.native") != "true") return
        val base = File("../build/real")
        val layout = File(base, "keys.txt").readLines().associate { line ->
            val (key, x, y) = line.split(' ')
            key.single() to Offset(x.toFloat(), y.toFloat())
        }
        val lang = Languages.EN
        val engine = WordPredictorEngine
        val dict = File("src/main/assets/dict")
        val words = engine.addEnglishContractions(LinkedHashSet(File(dict, "en.txt").readLines())).toList()
        engine.installDictionary(lang, words, rare = RareWords.parse(File(dict, "en_more.txt").readLines()))
        val lexicon = engine.glideLexicon(lang)
        val field = NeuralSwipeDecoder::class.java.getDeclaredField("latinHandle").apply { isAccessible = true }
        val previous = field.getLong(null)
        val handle = NeuralSwipeNative.nativeLoad(File("src/main/assets/ml/swipe-latin.bin").readBytes())
        check(handle != 0L)
        try {
            field.setLong(null, handle)
            File(base, "candidates.txt").printWriter().use { out ->
                File(base, "calibration.txt").readLines().forEachIndexed { id, line ->
                    val parts = line.split(' ')
                    val aspect = parts[1].toFloat()
                    val keys = layout.mapValues { (_, p) -> Offset(p.x, p.y * aspect) }
                    val raw = (2 until parts.size step 3).map {
                        Offset(parts[it].toFloat() * 1000, parts[it + 1].toFloat() * 1000 * aspect)
                    }
                    val times = (4 until parts.size step 3).map { parts[it].toDouble() }
                    val (path, t) = GlideDecoder.trimLiftOffJitter(raw, times, 100f)
                    val priorWeight = if (path.size >= 8) .98f else GlideDecoder.P.lm
                    val (geometry, ctx) = GlideDecoder.decodeScored(path, keys, 100f, lexicon,
                        limit = 24, priorWeight = priorWeight)
                    if (ctx == null) return@forEachIndexed
                    val beam = NeuralSwipeDecoder.decodeScored(path, t, keys, 100f, lexicon, "en", limit = 16)
                    val best = beam.maxOfOrNull { it.acoustic }
                    val costs = geometry.toMap(LinkedHashMap())
                    for (candidate in beam) {
                        if (candidate.word in costs) continue
                        costs[candidate.word] = GlideDecoder.scoreWord(candidate.word, candidate.prior, ctx,
                            enforceEndRadius = false, priorWeight = priorWeight) ?: continue
                    }
                    val matcher = GlideDecoder.PathMatcher(ctx, path, t, GlideDecoder.pitch(keys, 100f))
                    for ((word, cost) in costs) {
                        val candidate = beam.firstOrNull { it.word == word }
                        val gap = when {
                            best == null -> 0f
                            candidate == null -> 8f
                            else -> (best - candidate.acoustic).coerceIn(0f, 8f)
                        }
                        val f = matcher.features(word, true)
                        val evidence = TypingWeights.swipe.score(f).coerceIn(-7f, 5f)
                        val row = listOf(id, if (word == parts[0]) 1 else 0, cost, candidate?.prior ?: 0f,
                            gap, -evidence, f[0] * 14, if (candidate == null) 1 else 0)
                        out.println(row.joinToString(" "))
                    }
                }
            }
        } finally {
            field.setLong(null, previous)
            NeuralSwipeNative.nativeFree(handle)
        }
    }
}
