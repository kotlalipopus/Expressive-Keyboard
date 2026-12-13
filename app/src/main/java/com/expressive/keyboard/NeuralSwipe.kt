package com.expressive.keyboard

import android.content.Context
import android.util.Log
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * JNI-обёртка над нативной C++17 нейросетью свайп-набора (`libmaterialboard_swipe.so`,
 * Conv1D + 2-слойный BiGRU + layout-agnostic Pointer Attention, ~3.5 мс на CPU).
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
 * 1) Нативная Conv1D + BiGRU + Pointer-сеть (`swipe-model.bin`, 2.1 МБ) выдаёт лог-вероятности
 *    нажатия каждой клавиши на каждом из 64 шагов траектории (не зависит от раскладки — работает
 *    и на русской ЙЦУКЕН, и на английской QWERTY, и на любых других раскладках!).
 * 2) CTC Prefix Beam Search по префиксному дереву (Trie) из 60 000+ слов + личных слов пользователя
 *    находит лучшие словарные кандидаты, даже если палец срезал углы или чуть промахнулся.
 * 3) Финальные кандидаты переранжируются с учётом частотности, биграмм и нейросети `NeuralLM`.
 */
object NeuralSwipeDecoder {
    private const val TAG = "NeuralSwipe"
    private const val MODEL_ASSET = "ml/swipe-model.bin"
    private const val BEAM_WIDTH = 48
    private const val TOP_KEYS_PER_STEP = 7
    private const val LM_WEIGHT = 0.50f
    private const val CONTEXT_WEIGHT = 0.90f

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loading = AtomicBoolean(false)
    // Только буквы без отдельной клавиши (долгое нажатие). «й» — отдельная клавиша в левом верхнем углу,
    // её НИКОГДА нельзя склеивать с «и» внизу по центру!
    private val SOFT_ALIASES = mapOf('ё' to 'е', 'ъ' to 'ь')

    @Volatile private var nativeHandle: Long = 0L
    @Volatile private var steps: Int = 64

    fun isReady(): Boolean = nativeHandle != 0L

    /** Фоновая загрузка `assets/ml/swipe-model.bin` (2.1 МБ). */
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
        var children: HashMap<Char, TrieNode>? = null
        var words: ArrayList<Pair<String, Float>>? = null // (слово, штраф редкости >= 0)
        var minPrior: Float = Float.MAX_VALUE
    }

    private class LexiconTrie(val root: TrieNode, val size: Int)

    private val trieCache = HashMap<String, LexiconTrie>()

    private fun getOrBuildTrie(
        cacheKey: String,
        lexicon: List<Pair<String, Float>>,
        aliases: Map<Char, Char>
    ): LexiconTrie {
        synchronized(trieCache) {
            trieCache[cacheKey]?.let { if (it.size == lexicon.size) return it }
        }
        val root = TrieNode()
        for ((word, prior) in lexicon) {
            if (word.length < 2) continue
            var node = root
            if (prior < node.minPrior) node.minPrior = prior
            var prevCh = '\u0000'
            var addedChars = 0
            for (rawCh in word) {
                if (rawCh == '\'' || rawCh == '-') continue
                val ch = aliases[rawCh] ?: rawCh
                // В CTC соседние одинаковые буквы схлопываются (как в реальном свайпе)
                if (ch == prevCh) continue
                prevCh = ch
                val map = node.children ?: HashMap<Char, TrieNode>(4).also { node.children = it }
                var next = map[ch]
                if (next == null) {
                    next = TrieNode()
                    map[ch] = next
                }
                if (prior < next.minPrior) next.minPrior = prior
                node = next
                addedChars++
            }
            if (addedChars >= 2) {
                val list = node.words ?: ArrayList<Pair<String, Float>>(2).also { node.words = it }
                list.add(word to prior)
            }
        }
        val built = LexiconTrie(root, lexicon.size)
        synchronized(trieCache) {
            if (trieCache.size > 6) trieCache.clear()
            trieCache[cacheKey] = built
        }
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

    private data class BeamEntry(
        val node: TrieNode,
        val lastChar: Char,
        var pBlank: Float,
        var pNonBlank: Float
    ) {
        fun total(): Float = logAddExp(pBlank, pNonBlank)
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
    ): List<String> {
        val h = nativeHandle
        if (h == 0L || path.size < 2 || keys.size < 8 || lexicon.isEmpty()) return emptyList()

        // 1. Нормализуем область буквенных клавиш в [0..1] × [0..1] (как ожидает swipe_net.cpp)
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

        // Алиасы применяются только для букв, у которых нет собственной клавиши на текущей раскладке
        val activeAliases = SOFT_ALIASES.filterKeys { it !in keys }

        val keyList = ArrayList<Pair<Char, Offset>>(keys.size)
        for ((ch, o) in keys) {
            keyList.add(ch to o)
        }
        val nKeys = keyList.size
        val keyLabels = IntArray(nKeys)
        val keyCx = FloatArray(nKeys)
        val keyCy = FloatArray(nKeys)
        val keyHw = FloatArray(nKeys)
        val keyHh = FloatArray(nKeys)
        val keyChars = CharArray(nKeys)
        for (i in 0 until nKeys) {
            val (ch, o) = keyList[i]
            keyChars[i] = activeAliases[ch] ?: ch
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

        // 2. Прогон нативной нейросети (~3.5 мс)
        val logProbs = NeuralSwipeNative.nativeForward(
            h, traceX, traceY, traceT, keyLabels, keyCx, keyCy, keyHw, keyHh, aspect
        ) ?: return emptyList()

        val stride = 1 + nKeys
        val nSteps = logProbs.size / stride
        if (nSteps < 4) return emptyList()

        // 3. CTC Prefix Beam Search по префиксному дереву словаря
        val trieKey = "${langKey}_${'ё' in keys}_${'ъ' in keys}"
        val trie = getOrBuildTrie(trieKey, lexicon, activeAliases)
        var beam = HashMap<TrieNode, BeamEntry>(BEAM_WIDTH * 2)
        beam[trie.root] = BeamEntry(trie.root, '\u0000', 0f, -1e20f)

        val topIdx = IntArray(TOP_KEYS_PER_STEP)
        val topVal = FloatArray(TOP_KEYS_PER_STEP)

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

            val nextBeam = HashMap<TrieNode, BeamEntry>(BEAM_WIDTH * 3)
            for (entry in beam.values) {
                val totalPrev = entry.total()
                // Переход через CTC blank — остаёмся в том же узле Trie
                val stayBlank = totalPrev + blankLp
                val existingStay = nextBeam[entry.node]
                if (existingStay == null) {
                    nextBeam[entry.node] = BeamEntry(entry.node, entry.lastChar, stayBlank, -1e20f)
                } else {
                    existingStay.pBlank = logAddExp(existingStay.pBlank, stayBlank)
                }

                val children = entry.node.children
                for (ti in 0 until TOP_KEYS_PER_STEP) {
                    val ki = topIdx[ti]
                    if (ki < 0) break
                    val ch = keyChars[ki]
                    val lp = topVal[ti]
                    if (lp < -10f) break

                    // Повтор того же символа без blank (палец остаётся на текущей букве)
                    if (ch == entry.lastChar && entry.pNonBlank > -1e18f) {
                        val same = entry.pNonBlank + lp
                        val ex = nextBeam[entry.node]!!
                        ex.pNonBlank = logAddExp(ex.pNonBlank, same)
                    }

                    // Переход к следующей букве слова в Trie
                    val child = children?.get(ch) ?: continue
                    val fromScore = if (ch == entry.lastChar) entry.pBlank else totalPrev
                    if (fromScore <= -1e18f) continue
                    val ext = fromScore + lp
                    val exChild = nextBeam[child]
                    if (exChild == null) {
                        nextBeam[child] = BeamEntry(child, ch, -1e20f, ext)
                    } else {
                        exChild.pNonBlank = logAddExp(exChild.pNonBlank, ext)
                    }
                }
            }

            // Отсекаем луч до BEAM_WIDTH с мягким ориентиром по минимальному prior поддерева
            if (nextBeam.size > BEAM_WIDTH) {
                val sorted = nextBeam.values.sortedByDescending {
                    it.total() - 0.15f * it.node.minPrior.coerceAtMost(12f)
                }
                beam = HashMap(BEAM_WIDTH * 2)
                for (i in 0 until BEAM_WIDTH) {
                    val e = sorted[i]
                    beam[e.node] = e
                }
            } else {
                beam = nextBeam
            }
        }

        // 4. Собираем завершённые слова и ранжируем с учётом частотности + контекста (включая NeuralLM)
        // + мягкая проверка близости первой и последней буквы к началу и концу свайпа
        val startPt = path.first()
        val endPt = path.last()
        val pitchX = px.coerceAtLeast(1f)
        val pitchY = py.coerceAtLeast(1f)
        fun anchorPenalty(ch: Char, pt: Offset): Float {
            val k = keys[ch] ?: activeAliases[ch]?.let { keys[it] } ?: return 0f
            val dx = (k.x - pt.x) / pitchX
            val dy = (k.y - pt.y) / pitchY
            val d = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
            return if (d <= 1.6f) 0f else (d - 1.6f) * 1.4f
        }
        val candidates = ArrayList<Pair<String, Float>>(BEAM_WIDTH * 2)
        val seen = HashSet<String>(BEAM_WIDTH * 2)
        for (entry in beam.values) {
            val words = entry.node.words ?: continue
            val acoustic = entry.total()
            for ((word, prior) in words) {
                if (!seen.add(word)) continue
                val ctxBonus = context?.invoke(word) ?: 0f
                val endPen = anchorPenalty(word.first(), startPt) + anchorPenalty(word.last(), endPt)
                val finalScore = acoustic - LM_WEIGHT * prior + CONTEXT_WEIGHT * ctxBonus - endPen
                candidates.add(word to finalScore)
            }
        }
        if (candidates.isEmpty()) return emptyList()
        candidates.sortByDescending { it.second }
        return candidates.take(limit).map { it.first }
    }
}
