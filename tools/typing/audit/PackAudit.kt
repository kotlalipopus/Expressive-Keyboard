package com.expressive.keyboard

import java.io.File
import androidx.compose.ui.geometry.Offset
import org.junit.Test

/** Optional offline check of the actual distribution. No network, editor data or settings. */
class PackAudit {
    @Test fun replay() {
        val root = File("../build/real")
        val dir = File(root, "assets/typing/v1")
        val catalog = TypingPacks.catalog(File(dir, "catalog.txt").readBytes())
        check(catalog.keys == TypingPacks.available)
        val engine = WordPredictorEngine
        File(root, "multilingual.tsv").printWriter().use { out ->
            for ((code, entry) in catalog) {
                val lang = Languages.builtIn.first { it.dict == code }
                val data = TypingPacks.parse(File(dir, entry.name).readBytes(), entry)
                if (!lang.autoCorrect || entry.count < 3000) continue
                engine.installDictionary(lang, data.words, bigrams = data.bigrams, trigrams = data.trigrams)
                try {
                    val vocab = data.words.toHashSet()
                    val words = data.words.asSequence().drop(100).filter { word ->
                        word.length in 5..10 && word.all { it.isLetter() && it in lang.keyPositions }
                    }.take(100)
                    for (word in words) {
                        val i = (word.length - 1) / 2
                        val swap = word.take(i) + word[i+1] + word[i] + word.drop(i+2)
                        val omission = word.removeRange(i, i+1)
                        for ((kind, typed) in listOf("swap" to swap, "miss" to omission, "known" to word)) {
                            if (kind != "known" && typed in vocab) continue
                            val result = engine.autoCorrectionFor(typed, lang, "NORMAL")
                            out.println(listOf(code, kind, word, typed, result ?: "-").joinToString("\t"))
                            if (kind == "known") check(result == null) { "$code $word -> $result" }
                        }
                    }
                } finally {
                    engine.invalidate(code)
                }
            }
        }
    }
    @Test fun centeredTaps() {
        val root = File("../build/real")
        val dir = File(root, "assets/typing/v1")
        val catalog = TypingPacks.catalog(File(dir, "catalog.txt").readBytes())
        val engine = WordPredictorEngine
        File(root, "centered.tsv").printWriter().use { out ->
            for ((code, entry) in catalog) {
                val lang = Languages.builtIn.first { it.dict == code }
                if (!lang.autoCorrect || entry.count < 3000) continue
                val pack = TypingPacks.parse(File(dir, entry.name).readBytes(), entry)
                engine.installDictionary(lang, pack.words, bigrams = pack.bigrams, trigrams = pack.trigrams)
                try {
                    val vocab = pack.words.toHashSet()
                    val random = kotlin.random.Random(37249)
                    val keys = lang.keyPositions.filterKeys { it.isLetter() }
                    val words = pack.words.filter { word ->
                        word.length in 6..11 && word.all { it in keys }
                    }.shuffled(random).take(100)
                    for (word in words) {
                        val i = random.nextInt(1, word.lastIndex)
                        val key = keys.getValue(word[i])
                        val neighbor = keys.keys.firstOrNull {
                            val other = keys.getValue(it)
                            other.first == key.first && kotlin.math.abs(other.second - key.second) in 0.9f..1.1f
                        }
                        val cases = mutableListOf("keep" to word, "omit" to word.removeRange(i, i+1),
                            "swap" to word.take(i) + word[i+1] + word[i] + word.drop(i+2))
                        if (neighbor != null) cases.add("near" to word.replaceRange(i, i+1, neighbor.toString()))
                        for ((kind, typed) in cases) {
                            if (kind != "keep" && typed in vocab) continue
                            val taps = List(typed.length) { KeyTouch(0f, 0f) }
                            val actual = engine.autoCorrectionFor(typed, lang, "NORMAL", "", taps) ?: typed
                            out.println(listOf(code, kind, word, typed, actual).joinToString("\t"))
                        }
                    }
                } finally {
                    engine.invalidate(code)
                }
            }
        }
    }

    /** Geometry-only path, including cold starts before the native model is ready. */
    @Test fun multilingualGestures() {
        val root = File("../build/real")
        val dir = File(root, "assets/typing/v1")
        val catalog = TypingPacks.catalog(File(dir, "catalog.txt").readBytes())
        val engine = WordPredictorEngine
        File(root, "gestures.tsv").printWriter().use { out ->
            for (code in listOf("es", "de", "fr", "it", "pt", "uk", "tr", "pl")) {
                val entry = catalog[code] ?: continue
                val lang = Languages.builtIn.first { it.dict == code }
                val pack = TypingPacks.parse(File(dir, entry.name).readBytes(), entry)
                engine.installDictionary(lang, pack.words)
                try {
                    val lex = engine.glideLexicon(lang)
                    val keys = lang.keyPositions.filterKeys(Char::isLetter)
                        .mapValues { (_, p) -> Offset(50 + p.second * 100, 80 + p.first * 165) }
                    val random = kotlin.random.Random(13043)
                    val sample = pack.words.take(12000).filter { word ->
                        word.length in 4..10 && word.all { c -> GlideDecoder.resolveKey(c, keys) != null } &&
                            word.toSet().size > 1
                    }.shuffled(random).take(100)
                    for (word in sample) {
                        val path = SwipeAccuracyTest().trace(word, keys, random, 1, variableSpeed = true)
                        val times = path.indices.map { it * 9.0 }
                        val best = HybridSwipeDecoder.decode(path, times, keys, 94f, lex, lang.id)
                        out.println(listOf(code, word, best.firstOrNull() ?: "-").joinToString("\t"))
                    }
                } finally {
                    engine.invalidate(code)
                }
            }
        }
    }

}
