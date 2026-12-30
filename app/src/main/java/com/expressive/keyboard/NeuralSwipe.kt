package com.expressive.keyboard

import android.content.Context
import android.util.Log
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * JNI-обёртка над нативной C++17 нейросетью свайп-набора (`libmaterialboard_swipe.so`,
 * Conv1D + 3-слойный BiGRU + layout-agnostic Pointer Attention).
 */
internal object NeuralSwipeNative {
    @Volatile var loaded: Boolean = false
        private set

    init {
        loaded = runCatching {
            System.loadLibrary("materialboard_swipe")
            true
        }.getOrDefault(false)
    }

    @JvmStatic external fun nativeLoad(modelBytes: ByteArray): Long
    @JvmStatic external fun nativeSteps(handle: Long): Int
    @JvmStatic external fun nativeFree(handle: Long)
    @JvmStatic external fun nativeForward(
        handle: Long,
        traceX: FloatArray,
        traceY: FloatArray,
        traceT: DoubleArray,
        keyLabels: IntArray,
        keyCx: FloatArray,
        keyCy: FloatArray,
        keyHw: FloatArray,
        keyHh: FloatArray,
        aspect: Float
    ): FloatArray?
}

/**
 * Нейросетевой декодер свайп-набора:
 * 1) Нативная Conv1D + BiGRU + Pointer-сеть (`swipe-model.bin`, FP16) выдаёт лог-вероятности
 *    нажатия каждой клавиши на каждом из 64 шагов траектории (не зависит от раскладки — работает
 *    и на русской ЙЦУКЕН, и на английской QWERTY, и на любых других раскладках!).
 * 2) CTC Prefix Beam Search по префиксному дереву (Trie) из 60 000+ слов + личных слов пользователя
 *    находит лучшие словарные кандидаты, даже если палец срезал углы или чуть промахнулся.
 * 3) Финальные кандидаты переранжируются с учётом частотности, биграмм и нейросети `NeuralLM`.
 */
object NeuralSwipeDecoder {
    private const val TAG = "NeuralSwipe"
    private const val MODEL_ASSET = "ml/swipe-model.bin"
    private const val BEAM_WIDTH = 120
    private const val TOP_KEYS_PER_STEP = 10
    private const val LM_WEIGHT = 0.50f
    private const val CONTEXT_WEIGHT = 0.90f

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loading = AtomicBoolean(false)
    // Только буквы без отдельной клавиши (долгое нажатие). «й» — отдельная клавиша в левом верхнем углу,
    // её НИКОГДА нельзя склеивать с «и» внизу по центру!
    private val SOFT_ALIASES = mapOf(
        'ё' to 'е', 'ъ' to 'ь',
        'ї' to 'и', 'і' to 'и', 'є' to 'е', 'ґ' to 'г', 'ў' to 'у', 'ß' to 's'
    )

    private fun mapSwipeChar(rawCh: Char, activeKeys: Set<Char>, aliases: Map<Char, Char>): Char? {
        if (rawCh in activeKeys) return rawCh
        aliases[rawCh]?.let { if (it in activeKeys) return it }
        val folded = foldChar(rawCh)
        return if (folded != rawCh && folded in activeKeys) folded else null
    }

    @Volatile private var nativeHandle: Long = 0L
    @Volatile private var latinHandle: Long = 0L
    @Volatile private var steps: Int = 64

    fun isReady(): Boolean = nativeHandle != 0L

    /** Фоновая загрузка двух моделей по 1 МБ. */
    fun ensureLoaded(context: Context) {
        if (nativeHandle != 0L || !NeuralSwipeNative.loaded || !loading.compareAndSet(false, true)) return
        val app = context.applicationContext
        scope.launch {
            runCatching {
                val bytes = app.assets.open(MODEL_ASSET).use { it.readBytes() }
                val h = NeuralSwipeNative.nativeLoad(bytes)
                if (h != 0L) {
                    steps = NeuralSwipeNative.nativeSteps(h).coerceAtLeast(16)
                    nativeHandle = h
                    // FUTO QWERTY training. Keep the original bilingual network for Cyrillic.
                    runCatching {
                        val latin = app.assets.open("ml/swipe-latin.bin").use { it.readBytes() }
                        val other = NeuralSwipeNative.nativeLoad(latin)
                        if (other != 0L && NeuralSwipeNative.nativeSteps(other) == steps) latinHandle = other
                    }.onFailure { Log.w(TAG, "Latin model unavailable", it) }
                    Log.i(TAG, "NeuralSwipe model loaded: steps=$steps, size=${bytes.size}B")
                } else {
                    loading.set(false)
                }
            }.onFailure { e ->
                Log.w(TAG, "NeuralSwipe load failed: ${e.message}")
                loading.set(false)
            }
        }
    }

    // =========================================================================
    // Префиксное дерево (Trie) словаря для сверхбыстрого CTC Beam Search
    // =========================================================================

    private class TrieNode {
        // У большинства узлов 0 или 1 продолжение. Таблица нужна только на развилке.
        private var firstLetter = '\u0000'
        private var firstChild: TrieNode? = null
        private var others: HashMap<Char, TrieNode>? = null
        var firstWord = -1
        var variants: ArrayList<Int>? = null
        var minPrior: Float = Float.MAX_VALUE

        fun child(ch: Char): TrieNode? = if (ch == firstLetter) firstChild else others?.get(ch)

        fun extend(ch: Char): TrieNode {
            if (firstChild == null) {
                firstLetter = ch
                return TrieNode().also { firstChild = it }
            }
            if (ch == firstLetter) return firstChild!!
            val map = others ?: HashMap<Char, TrieNode>(4).also { others = it }
            return map.getOrPut(ch) { TrieNode() }
        }

        fun addWord(index: Int) {
            if (firstWord < 0) firstWord = index
            else (variants ?: ArrayList<Int>(2).also { variants = it }).add(index)
        }
    }

    private class LexiconTrie(
        val root: TrieNode,
        private val source: List<Pair<String, Float>>,
        private val rareSource: RareWords?,
        val rareEntries: List<Pair<String, Float>>
    ) {
        // При обучении штраф меняется часто, состав словаря — редко. Вершины
        // содержат индексы, поэтому финальная оценка всегда берётся из нового снимка.
        fun matches(lexicon: List<Pair<String, Float>>): Boolean {
            if (rareSource !== (lexicon as? VersionedGlideLexicon)?.rare) return false
            if (source === lexicon) return true
            if (source.size != lexicon.size) return false
            if (source is VersionedGlideLexicon && lexicon is VersionedGlideLexicon) {
                return source.structureVersion == lexicon.structureVersion
            }
            for (i in source.indices) {
                if (source[i].first != lexicon[i].first) return false
            }
            return true
        }
    }

    private data class TrieKey(val language: String, val letters: Set<Char>)
    private val trieCache = object : LinkedHashMap<TrieKey, LexiconTrie>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TrieKey, LexiconTrie>?) = size > 2
    }

    fun trimMemory() = synchronized(trieCache) { trieCache.clear() }

    internal fun prepare(lang: KeyboardLanguage) {
        if (!WordPredictorEngine.hasDictionary(lang)) return
        val keys = lang.keyPositions.keys.filterTo(HashSet()) { it.isLetter() }
        val lexicon = WordPredictorEngine.glideLexicon(lang)
        getOrBuildTrie(lang.id, lexicon, keys, SOFT_ALIASES.filterKeys { it !in keys })
    }

    // Не строим вторую копию дерева, если первый свайп догнал подготовку.
    @Synchronized
    private fun getOrBuildTrie(
        language: String,
        lexicon: List<Pair<String, Float>>,
        activeKeys: Set<Char>,
        aliases: Map<Char, Char>
    ): LexiconTrie {
        val cacheKey = TrieKey(language, activeKeys.toSet())
        synchronized(trieCache) { trieCache[cacheKey] }?.let { if (it.matches(lexicon)) return it }
        val root = TrieNode()
        val mainSet = HashSet<String>(lexicon.size * 2)
        fun insertWord(word: String, prior: Float, index: Int) {
            if (word.length < 2) return
            var node = root
            if (prior < node.minPrior) node.minPrior = prior
            var prevCh = '\u0000'
            var addedChars = 0
            for (rawCh in word) {
                if (isSwipeDecoration(rawCh)) continue
                val ch = mapSwipeChar(rawCh, activeKeys, aliases) ?: return
                // В CTC соседние одинаковые буквы схлопываются (как в реальном свайпе)
                if (ch == prevCh) continue
                prevCh = ch
                val next = node.extend(ch)
                if (prior < next.minPrior) next.minPrior = prior
                node = next
                addedChars++
            }
            if (addedChars >= 2) node.addWord(index)
        }
        for (index in lexicon.indices) {
            val (word, prior) = lexicon[index]
            mainSet.add(word)
            insertWord(word, prior, index)
        }
        val rareSource = (lexicon as? VersionedGlideLexicon)?.rare
        val rareEntries = if (rareSource != null) {
            val cap = if (language.startsWith("ru")) 110_000 else 110_000
            val rawRare = rareSource.topCleanWords(cap)
            val list = ArrayList<Pair<String, Float>>(rawRare.size)
            for ((word, rank) in rawRare) {
                if (word.length < 5 || word in mainSet) continue
                val prior = ln(1f + rank / 20f) + 0.35f
                val idx = lexicon.size + list.size
                list.add(word to prior)
                insertWord(word, prior, idx)
            }
            list
        } else emptyList()
        val built = LexiconTrie(root, lexicon, rareSource, rareEntries)
        synchronized(trieCache) { trieCache[cacheKey] = built }
        return built
    }

    private fun logAddExp(a: Float, b: Float): Float {
        if (a <= -1e18f) return b
        if (b <= -1e18f) return a
        val hi = max(a, b)
        val lo = min(a, b)
        val diff = lo - hi
        return if (diff < -18f) hi else hi + ln(1f + exp(diff))
    }

    // Each trie node has exactly one parent. Two paths can reach the same
    // prefix only by staying there or extending its parent by one letter.
    // Keep an index of the stays only. All other extensions are unique.
    private class BeamEntry {
        lateinit var node: TrieNode
        var lastChar = '\u0000'
        var blank = 0f
        var letter = 0f
        var total = 0f
        var rank = 0f
        var order = 0
    }

    private class Beam {
        // Each live prefix stays and may extend to at most TOP_KEYS_PER_STEP children.
        private val entries = arrayOfNulls<BeamEntry>(BEAM_WIDTH * (TOP_KEYS_PER_STEP + 1))
        var size = 0
            private set

        operator fun get(i: Int) = entries[i]!!

        fun reset() { size = 0 }

        fun add(node: TrieNode, ch: Char, blank: Float, letter: Float): BeamEntry {
            val e = entries[size] ?: BeamEntry().also { entries[size] = it }
            e.node = node
            e.lastChar = ch
            e.blank = blank
            e.letter = letter
            e.order = size++
            return e
        }

        // Total order independent of the platform's identity hash codes.
        private fun before(a: BeamEntry, b: BeamEntry) =
            a.rank > b.rank || (a.rank == b.rank && a.order < b.order)

        fun finish() {
            for (i in 0 until size) {
                val e = get(i)
                e.total = logAddExp(e.blank, e.letter)
                e.rank = e.total - 0.15f * e.node.minPrior.coerceAtMost(12f)
            }
            if (size <= BEAM_WIDTH) return
            // Partition in place. The next step consumes the best K in any order.
            var lo = 0
            var hi = size - 1
            while (lo < hi) {
                val pivot = get((lo + hi) ushr 1)
                var left = lo
                var right = hi
                while (left <= right) {
                    while (before(get(left), pivot)) left++
                    while (before(pivot, get(right))) right--
                    if (left <= right) {
                        val tmp = entries[left]
                        entries[left++] = entries[right]
                        entries[right--] = tmp
                    }
                }
                when {
                    right >= BEAM_WIDTH -> hi = right
                    left < BEAM_WIDTH -> lo = left
                    else -> break
                }
            }
            size = BEAM_WIDTH
        }
    }

    /**
     * Декодирует свайп нейросетью + CTC Prefix Beam Search по словарю.
     * Возвращает до [limit] лучших слов, либо пустой список, если модель ещё не загружена (тогда сработает фолбэк).
     */
    fun decode(
        path: List<Offset>,
        timesMs: List<Double>?,
        keys: Map<Char, Offset>,
        keyWidth: Float,
        lexicon: List<Pair<String, Float>>,
        langKey: String,
        limit: Int = 3,
        context: ((String) -> Float)? = null
    ): List<String> = decodeScored(path, timesMs, keys, keyWidth, lexicon, langKey, limit, context).map { it.word }

    /** Кандидат нейросети с сырой акустической CTC-оценкой (выше — вероятнее) и итоговым рангом. */
    internal data class NeuralCandidate(
        val word: String,
        val acoustic: Float,
        val prior: Float,
        val finalScore: Float,
        val rare: Boolean = false
    )

    /** Возвращает топ-[limit] кандидатов нейросети вместе с их сырыми CTC-оценками для гибридного слияния. */
    internal fun decodeScored(
        path: List<Offset>,
        timesMs: List<Double>?,
        keys: Map<Char, Offset>,
        keyWidth: Float,
        lexicon: List<Pair<String, Float>>,
        langKey: String,
        limit: Int = 12,
        context: ((String) -> Float)? = null,
        onAlignment: ((Alignment) -> Unit)? = null
    ): List<NeuralCandidate> {
        val h = if (latinHandle != 0L && keys.keys.count { it in 'a'..'z' } >= 20) latinHandle else nativeHandle
        if (h == 0L || path.size < 2 || keys.size < 8 || lexicon.isEmpty()) return emptyList()

        val (px, py) = GlideDecoder.pitch(keys, keyWidth)
        val hwPx = max(keyWidth * 0.5f, px * 0.45f)
        val hhPx = max(py * 0.45f, keyWidth * 0.45f)
        var minX = Float.MAX_VALUE; var maxX = Float.MIN_VALUE
        var minY = Float.MAX_VALUE; var maxY = Float.MIN_VALUE
        for (o in keys.values) {
            if (o.x - hwPx < minX) minX = o.x - hwPx
            if (o.x + hwPx > maxX) maxX = o.x + hwPx
            if (o.y - hhPx < minY) minY = o.y - hhPx
            if (o.y + hhPx > maxY) maxY = o.y + hhPx
        }
        val areaW = (maxX - minX).coerceAtLeast(1f)
        val areaH = (maxY - minY).coerceAtLeast(1f)
        val aspect = areaH / areaW

        val nKeys = keys.size
        val keyLabels = IntArray(nKeys)
        val keyCx = FloatArray(nKeys)
        val keyCy = FloatArray(nKeys)
        val keyHw = FloatArray(nKeys)
        val keyHh = FloatArray(nKeys)
        var index = 0
        for ((ch, o) in keys) {
            val i = index++
            keyLabels[i] = ch.code
            keyCx[i] = (o.x - minX) / areaW
            keyCy[i] = (o.y - minY) / areaH
            keyHw[i] = hwPx / areaW
            keyHh[i] = hhPx / areaH
        }

        val nPts = path.size
        val traceX = FloatArray(nPts)
        val traceY = FloatArray(nPts)
        val traceT = DoubleArray(nPts)
        val t0 = timesMs?.firstOrNull() ?: 0.0
        for (i in 0 until nPts) {
            traceX[i] = (path[i].x - minX) / areaW
            traceY[i] = (path[i].y - minY) / areaH
            traceT[i] = if (timesMs != null && i < timesMs.size) (timesMs[i] - t0) else (i * 8.0)
        }

        val logProbs = NeuralSwipeNative.nativeForward(
            h, traceX, traceY, traceT, keyLabels, keyCx, keyCy, keyHw, keyHh, aspect
        ) ?: return emptyList()

        onAlignment?.invoke(Alignment(logProbs, keyLabels, keys.keys))
        return decodeScoresDetailed(logProbs, keyLabels, path, keys, px, py, lexicon, langKey, limit, context)
    }

    // The compact dictionary is outside the prefix trie. Compute the CTC
    // probability of its finalists from the same forward pass as the beam.
    // These buffers belong to one gesture and are read only after inference.
    internal class Alignment(
        private val logProbs: FloatArray, private val labels: IntArray, private val keys: Set<Char>
    ) {
        private val stride = labels.size + 1
        private val steps = logProbs.size / stride
        private val columns = arrayOfNulls<DoubleArray>(stride)
        // Interleave each non-blank label with a blank, including both ends.
        private val states = IntArray(2 * 20 + 1)
        private val row = DoubleArray(states.size)
        private val aliases = SOFT_ALIASES.filterKeys { it !in keys }

        fun score(word: String): Float? {
            if (word.length !in 2..20 || steps == 0 || logProbs.size % stride != 0) return null
            var last = 0
            for (c in word) {
                val key = mapSwipeChar(c, keys, aliases) ?: return null
                val index = labels.indexOf(key.code) + 1
                if (index == 0) return null
                // The trie folds neighbouring repeats onto one key too.
                if (last > 0 && states[last - 1] == index) continue
                states[last + 1] = index
                last += 2
            }
            if (last < 4) return null
            for (i in 0..last) {
                val col = states[i]
                if (columns[col] == null) columns[col] = DoubleArray(steps) { t ->
                    exp(logProbs[t * stride + col].toDouble())
                }
            }
            row.fill(0.0)
            row[0] = 1.0
            for (t in 0 until steps) {
                for (i in min(last, t * 2 + 1) downTo 1) {
                    var from = row[i] + row[i - 1]
                    if (i > 1 && i % 2 == 1) from += row[i - 2]
                    row[i] = from * columns[states[i]]!![t]
                }
                row[0] *= columns[0]!![t]
            }
            return ln(row[last] + row[last - 1]).toFloat()
        }
    }

    /** Декодирование одной матрицы оценок независимо от нативной модели. */
    internal fun decodeScores(
        logProbs: FloatArray, keyLabels: IntArray, path: List<Offset>, keys: Map<Char, Offset>,
        px: Float, py: Float, lexicon: List<Pair<String, Float>>, langKey: String,
        limit: Int = 3, context: ((String) -> Float)? = null
    ): List<String> = decodeScoresDetailed(logProbs, keyLabels, path, keys, px, py, lexicon, langKey, limit, context).map { it.word }

    internal fun decodeScoresDetailed(
        logProbs: FloatArray, keyLabels: IntArray, path: List<Offset>, keys: Map<Char, Offset>,
        px: Float, py: Float, lexicon: List<Pair<String, Float>>, langKey: String,
        limit: Int = 12, context: ((String) -> Float)? = null
    ): List<NeuralCandidate> {
        val nKeys = keyLabels.size
        val stride = 1 + nKeys
        val nSteps = logProbs.size / stride
        if (nSteps < 4) return emptyList()

        // 3. CTC Prefix Beam Search по префиксному дереву словаря (с учётом всех диакритик через foldChar!)
        val activeKeySet = keys.keys
        val activeAliases = SOFT_ALIASES.filterKeys { it !in keys }
        val trie = getOrBuildTrie(langKey, lexicon, activeKeySet, activeAliases)
        var beam = Beam()
        var next = Beam()
        val stays = java.util.IdentityHashMap<TrieNode, BeamEntry>(BEAM_WIDTH)
        beam.add(trie.root, '\u0000', 0f, -1e20f).total = 0f

        val topIdx = IntArray(TOP_KEYS_PER_STEP)
        val topVal = FloatArray(TOP_KEYS_PER_STEP)
        val rare = (lexicon as? VersionedGlideLexicon)?.rare
        val greedy = if (rare == null) null else StringBuilder()
        var pathScore = 0f
        var previousLabel = -1

        for (t in 0 until nSteps) {
            val rowOff = t * stride
            val blankLp = logProbs[rowOff]

            // Выбираем топ-K наиболее вероятных клавиш на этом шаге
            for (k in 0 until TOP_KEYS_PER_STEP) {
                topIdx[k] = -1
                topVal[k] = -1e20f
            }
            for (k in 0 until nKeys) {
                val lp = logProbs[rowOff + 1 + k]
                if (lp <= topVal[TOP_KEYS_PER_STEP - 1]) continue
                var p = TOP_KEYS_PER_STEP - 1
                while (p > 0 && lp > topVal[p - 1]) {
                    topVal[p] = topVal[p - 1]
                    topIdx[p] = topIdx[p - 1]
                    p--
                }
                topVal[p] = lp
                topIdx[p] = k
            }

            if (greedy != null) {
                val index = if (topVal[0] > blankLp) topIdx[0] else -1
                if (index >= 0 && index != previousLabel) greedy.append(keyLabels[index].toChar())
                pathScore += max(blankLp, topVal[0])
                previousLabel = index
            }
            next.reset()
            stays.clear()
            for (i in 0 until beam.size) {
                val e = beam[i]
                stays[e.node] = next.add(e.node, e.lastChar, e.total + blankLp, -1e20f)
            }
            for (i in 0 until beam.size) {
                val entry = beam[i]
                for (ti in 0 until TOP_KEYS_PER_STEP) {
                    val ki = topIdx[ti]
                    val lp = topVal[ti]
                    if (ki < 0 || lp < -12f) break
                    val ch = keyLabels[ki].toChar()
                    if (ch == entry.lastChar && entry.letter > -1e18f) {
                        val stay = next[i]
                        stay.letter = logAddExp(stay.letter, entry.letter + lp)
                    }
                    val child = entry.node.child(ch) ?: continue
                    val source = if (ch == entry.lastChar) entry.blank else entry.total
                    if (source <= -1e18f) continue
                    val ext = source + lp
                    val existing = stays[child]
                    if (existing == null) next.add(child, ch, -1e20f, ext)
                    else existing.letter = logAddExp(existing.letter, ext)
                }
            }
            next.finish()
            val old = beam
            beam = next
            next = old
        }

        // 4. Собираем завершённые слова и ранжируем с учётом частотности + контекста (включая NeuralLM)
        // + мягкая проверка близости первой и последней буквы к началу и концу свайпа
        val startPt = path.first()
        val endPt = path.last()
        val pitchX = px.coerceAtLeast(1f)
        val pitchY = py.coerceAtLeast(1f)
        fun anchorPenalty(ch: Char, pt: Offset, isEnd: Boolean): Float {
            val mapped = mapSwipeChar(ch, activeKeySet, activeAliases) ?: return 0f
            val k = keys[mapped] ?: return 0f
            val dx = (k.x - pt.x) / pitchX
            val dy = (k.y - pt.y) / pitchY
            val d = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
            val radius = if (isEnd) 2.4f else 1.6f
            val slope = if (isEnd) 0.75f else 1.4f
            return if (d <= radius) 0f else (d - radius) * slope
        }
        val candidates = ArrayList<NeuralCandidate>(BEAM_WIDTH * 2)
        val seen = HashSet<String>(BEAM_WIDTH * 2)
        for (index in 0 until beam.size) {
            val entry = beam[index]
            val first = entry.node.firstWord
            if (first < 0) continue
            val variants = entry.node.variants
            val acoustic = entry.total
            for (i in 0..(variants?.size ?: 0)) {
                val wi = if (i == 0) first else variants!![i - 1]
                val isRare = wi >= lexicon.size
                val (word, prior) = if (!isRare) lexicon[wi] else trie.rareEntries[wi - lexicon.size]
                if (!seen.add(word)) continue
                val ctxBonus = context?.invoke(word) ?: 0f
                val endPen = anchorPenalty(word.first(), startPt, false) + anchorPenalty(word.last(), endPt, true)
                val finalScore = acoustic - LM_WEIGHT * prior + CONTEXT_WEIGHT * ctxBonus - endPen
                candidates.add(NeuralCandidate(word, acoustic, prior, finalScore, isRare))
            }
        }
        // The probability of a single CTC alignment is a lower bound on
        // the probability of its word. Only consult the compact dictionary
        // when even this bound beats the regular beam by a clear margin.
        if (rare != null && greedy != null && greedy.length in 6..24 &&
            pathScore > -9f && candidates.none { it.acoustic >= pathScore - 1.5f }) {
            fun consider(word: String) {
                val rank = rare.rankOf(word)
                if (rank < 0 || RareWords.looksLikeNoise(word) || !seen.add(word)) return
                val prior = ln(1f + rank / 20f)
                val penalty = anchorPenalty(word.first(), startPt, false) + anchorPenalty(word.last(), endPt, true)
                val score = pathScore - LM_WEIGHT * prior + CONTEXT_WEIGHT * (context?.invoke(word) ?: 0f) - penalty
                candidates.add(NeuralCandidate(word, pathScore, prior, score, rare = true))
            }
            val letters = greedy.toString()
            consider(letters)
            // A repeated letter shares a key and may have no separate peak.
            for (i in letters.indices) {
                if (i > 0 && letters[i - 1] == letters[i]) continue
                consider(letters.substring(0, i + 1) + letters.substring(i))
            }
        }
        if (candidates.isEmpty()) return emptyList()
        candidates.sortByDescending { it.finalScore }
        return candidates.take(limit)
    }
}

/** Поиск по геометрии и CTC, затем общее выравнивание лучших траекторий. */
object HybridSwipeDecoder {
    private const val MAX_BONUS = 4.5f

    fun decode(
        rawPath: List<Offset>,
        rawTimesMs: List<Double>?,
        keys: Map<Char, Offset>,
        keyWidth: Float,
        lexicon: List<Pair<String, Float>>,
        langKey: String,
        limit: Int = 3,
        context: ((String) -> Float)? = null
    ): List<String> {
        if (limit <= 0 || rawPath.size < 2 || keys.isEmpty() || lexicon.isEmpty()) return emptyList()
        val search = Search(rawPath, rawTimesMs, keys, keyWidth, lexicon, langKey, context)
        return search.rank(search.geometry(null), search.neural(), limit)
    }

    // В IME обе ветки читают один снимок словаря и неизменяемые оценки контекста.
    // Отмена родительской задачи отменяет и ожидание результата CTC.
    internal suspend fun decodeConcurrent(
        rawPath: List<Offset>, rawTimesMs: List<Double>?, keys: Map<Char, Offset>,
        keyWidth: Float, lexicon: List<Pair<String, Float>>, langKey: String,
        start: GlideEndpoints.Start?, context: ((String) -> Float)?
    ): List<String> {
        if (rawPath.size < 2 || keys.isEmpty() || lexicon.isEmpty()) return emptyList()
        val search = Search(rawPath, rawTimesMs, keys, keyWidth, lexicon, langKey, context)
        return coroutineScope {
            val neural = async(Dispatchers.Default) { search.neural() }
            search.rank(search.geometry(start), neural.await(), 3)
        }
    }

    internal class RankedWord(
        val word: String, val original: Float, val calibrated: Float, val distance: Float
    )

    // A weak preference based on frequency must not displace a better
    // aligned swipe. Keep both candidates in the list for manual selection.
    internal fun order(words: List<RankedWord>, limit: Int): List<String> {
        val original = words.minByOrNull { it.original } ?: return emptyList()
        val sorted = words.sortedBy { it.calibrated }
        val first = sorted.first()
        if (first !== original && first.distance > original.distance &&
            original.calibrated - first.calibrated < 1f) {
            return buildList {
                add(original.word)
                for (other in sorted) {
                    if (size >= limit) break
                    if (other !== original) add(other.word)
                }
            }
        }
        return sorted.take(limit).map { it.word }
    }

    private class Search(
        rawPath: List<Offset>, rawTimesMs: List<Double>?, val keys: Map<Char, Offset>,
        val keyWidth: Float, val lexicon: List<Pair<String, Float>>, val langKey: String,
        context: ((String) -> Float)?
    ) {
        private val trimmed = GlideDecoder.trimLiftOffJitter(rawPath, rawTimesMs, keyWidth)
        private val path = trimmed.first
        private val timesMs = trimmed.second
        private val safeCtx: ((String) -> Float)? = context?.let { fn ->
            { w -> fn(w).coerceIn(-1.5f, MAX_BONUS) }
        }
        private val english = langKey == "en" || langKey.startsWith("en_") || langKey.startsWith("en-") || langKey == "hinglish"
        private val russian = langKey == "ru" || langKey.startsWith("ru_") || langKey.startsWith("ru-")
        private val useRanker = (english || russian) && path.size >= 8
        private val priorWeight = if (useRanker) 0.98f else GlideDecoder.P.lm
        fun geometry(start: GlideEndpoints.Start?) = GlideDecoder.decodeScored(
            path, keys, keyWidth, lexicon, limit = 24, context = safeCtx, maxBonus = MAX_BONUS,
            priorWeight = priorWeight, start = start
        )

        private var alignment: NeuralSwipeDecoder.Alignment? = null
        fun neural() = NeuralSwipeDecoder.decodeScored(
            path, timesMs, keys, keyWidth, lexicon, langKey, limit = 24, context = safeCtx,
            onAlignment = if (russian) { scores -> alignment = scores } else null
        )

        fun rank(
            result: Pair<List<Pair<String, Float>>, GlideDecoder.StrokeContext?>,
            neural: List<NeuralSwipeDecoder.NeuralCandidate>, limit: Int
        ): List<String> {
            val (geometry, ctx) = result
            if (ctx == null) return emptyList()
            val costs = geometry.toMap(LinkedHashMap())
            val extra = if (russian) (lexicon as? VersionedGlideLexicon)?.rare?.edges?.let {
                GlideDecoder.inflections(ctx, it)
            }.orEmpty() else emptyList()
            val best = neural.maxOfOrNull { it.acoustic }
            for (candidate in neural) {
                val word = candidate.word
                if (word in costs) continue
                val cost = GlideDecoder.scoreWord(
                    word, candidate.prior, ctx, enforceEndRadius = false, priorWeight = priorWeight
                ) ?: continue
                costs[word] = cost - (safeCtx?.invoke(word) ?: 0f)
            }

            for ((word, score) in extra) {
                if (word !in costs) costs[word] = score - (safeCtx?.invoke(word) ?: 0f)
            }

            // Короткий росчерк содержит мало опорных точек. Для него важнее
            // частота слова и контекст. Длина измеряется в шагах клавиш.
            val weight = when {
                english && ctx.len < 6f -> 0.28f
                english && ctx.len < 12f -> 0.52f
                english -> 0.85f
                !russian -> 0.14f
                ctx.len < 6f -> 0.18f
                ctx.len < 12f -> 0.38f
                else -> 0.62f
            }
            val matcher = GlideDecoder.PathMatcher(ctx, path, timesMs, GlideDecoder.pitch(keys, keyWidth))
            // Real-human calibrated fusion (fitted on FUTO train) for isolated RU/EN gestures.
            val calibrate = (english || russian) && useRanker && best != null && safeCtx == null
            val ranked = costs.map { (word, cost) ->
                val candidate = neural.firstOrNull { it.word == word }
                val outsideBeam = russian && candidate == null && extra.any { it.first == word }
                val recovered = if (outsideBeam && best != null && word.length >= 6) {
                    alignment?.score(word)?.takeIf { it > -10f }
                } else null
                val acoustic = candidate?.acoustic ?: recovered
                // Only strong full alignments may overcome the missing-beam
                // penalty. Bound their advantage over the best trie word.
                val deficit = when {
                    best == null -> 0f
                    acoustic == null -> 8.5f
                    recovered != null -> (best - recovered).coerceIn(-4f, 10f)
                    else -> (best - acoustic).coerceIn(0f, 10f)
                }
                val distance: Float
                val evidence: Float
                val shape = if (useRanker) {
                    val features = matcher.features(word, english)
                    distance = features[0]
                    evidence = TypingWeights.swipe.score(features).coerceIn(-7f, 5f)
                    val influence = when {
                        best == null -> if (ctx.len < 6f) 0.2f else 0.85f
                        english -> 0.1f
                        ctx.len < 6f -> 0f
                        else -> 0.35f
                    }
                    distance * 14f - influence * evidence
                } else {
                    evidence = 0f
                    distance = matcher.cost(word)
                    distance * 14f
                }
                // On an A-B-A ending the finger goes back over a key it
                // already crossed. A smoother, more frequent A-B candidate
                // should not erase a clearly observed turn.
                val turn = russian && distance < 0.4f && ctx.endsWithReturn(word) &&
                    word.removeRange(word.length - 3, word.length - 2) in costs
                // Short rare spellings are especially ambiguous. Require a
                // clear alignment, a measured return or support from CTC.
                val weak = outsideBeam && !turn && word.length <= 6 && (recovered == null || deficit >= 6f)
                val edge = if (russian && word.length >= 6) ctx.missedEdge(word, costs) else false
                val ambiguity = if (weak) (distance * 10f).coerceIn(0f, 5f) else 0f
                val pause = russian && word.length >= 5 && matcher.pausedOnEdge(word, costs)
                val ruAdj = ambiguity - (if (pause) 4.5f else 0f) + (if (edge) 4f else 0f) - (if (turn) 3.5f else 0f)
                val rareDist = if (russian) 0.24f else 0.36f
                val rareMismatch = if (candidate?.rare == true) {
                    (if (distance > rareDist) (distance - rareDist) * 12f else 0f) + (if (deficit > 0.25f) 1.4f else 0f)
                } else 0f
                val original = cost + shape + deficit * weight + ruAdj + rareMismatch
                // Conditional logit fitted on real-human training gestures (FUTO train).
                // Missing CTC candidates have no prior in the beam and a separate offset.
                val calibrated = if (calibrate) {
                    if (russian) {
                        val prior = if (candidate == null) 3.4f else 0.40f * candidate.prior
                        0.60f * cost + prior + 0.56f * deficit - 0.24f * evidence + 6.9f * distance + 0.85f * ruAdj + rareMismatch
                    } else {
                        val prior = if (candidate == null) 3.434f else 0.58f * candidate.prior
                        0.46f * cost + prior + 0.56f * deficit - 0.22f * evidence + 4.8f * distance + rareMismatch
                    }
                } else original
                RankedWord(word, original, calibrated, distance)
            }
            return order(ranked, limit)
        }
    }
}
