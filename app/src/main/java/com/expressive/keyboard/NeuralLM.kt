package com.expressive.keyboard

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.ActivityManager
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.nio.LongBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * Локальная нейросетевая языковая модель (ruBERT-tiny2 INT8 ONNX, ~30 МБ):
 * одновременно понимает русский и английский, работает полностью офлайн.
 *
 * Архитектура «Mask-Only MLM»: один проход по контексту `[CLS] ... [MASK] [SEP]`
 * возвращает логиты для всех 83 828 токенов словаря на позиции `[MASK]`.
 * Результат кэшируется по контексту, поэтому при наборе слова по буквам
 * переранжирование всех кандидатов Т9 и свайпа происходит мгновенно (< 0.1 мс).
 */
object NeuralLM {
    private const val TAG = "NeuralLM"
    private const val MODEL_ASSET = "ml/rubert_tiny2_mlm_int8.onnx"
    private const val VOCAB_ASSET = "ml/rubert_tiny2_vocab.txt"
    private const val MAX_CONTEXT_TOKENS = 20

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loading = AtomicBoolean(false)

    @Volatile private var ready = false
    @Volatile private var env: OrtEnvironment? = null
    @Volatile private var session: OrtSession? = null
    @Volatile private var vocabToId: HashMap<String, Int> = HashMap()
    @Volatile private var lowerWordToId: HashMap<String, Int> = HashMap()
    @Volatile private var idToToken: Array<String> = emptyArray()
    @Volatile private var ruWordIds: IntArray = IntArray(0)
    @Volatile private var enWordIds: IntArray = IntArray(0)

    private var clsId = 2
    private var sepId = 3
    private var maskId = 4
    private var unkId = 1
    private var dotId = 18

    private val inferLock = Any()

    // LRU-кэш логитов по нормализованному контексту: пока пользователь печатает текущее слово,
    // контекст слева не меняется → 0 повторных прогонов нейросети!
    private data class CachedMask(val logits: FloatArray, val logZ: Float)
    private val logitCache = object : LinkedHashMap<String, CachedMask>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedMask>?): Boolean = size > 16
    }

    fun isReady(): Boolean = ready

    /**
     * Сбрасывает кэш логитов; при [aggressive] (нехватка памяти / фон) полностью выгружает
     * ONNX-сессию и словарь (~150–250 МБ RAM), чтобы Android LMK не убивал процесс клавиатуры.
     */
    fun trimMemory(aggressive: Boolean = false) {
        synchronized(logitCache) { logitCache.clear() }
        if (!aggressive) return
        if (!ready && !loading.get()) return
        scope.launch {
            synchronized(inferLock) {
                ready = false
                runCatching { session?.close() }
                session = null
                vocabToId = HashMap()
                lowerWordToId = HashMap()
                idToToken = emptyArray()
                ruWordIds = IntArray(0)
                enWordIds = IntArray(0)
                synchronized(logitCache) { logitCache.clear() }
                loading.set(false)
            }
            Log.i(TAG, "NeuralLM unloaded on memory trim")
        }
    }

    /** На устройствах с ≤4 ГБ ОЗУ или при дефиците памяти не грузим тяжёлую ONNX-модель (~150 МБ). */
    private fun hasMemoryBudget(context: Context): Boolean = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@runCatching true
        if (am.isLowRamDevice) return@runCatching false
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        if (mi.lowMemory) return@runCatching false
        mi.totalMem >= 4_500_000_000L && mi.availMem >= 450_000_000L
    }.getOrDefault(true)

    fun supports(lang: KeyboardLanguage): Boolean = lang.baseId == "ru" || lang.baseId == "en"

    /** Фоновая инициализация при старте клавиатуры (без блокировки UI). */
    fun ensureLoaded(context: Context) {
        if (ready) return
        val app = context.applicationContext
        if (!hasMemoryBudget(app)) return
        if (!loading.compareAndSet(false, true)) return
        scope.launch {
            // Даём первому кадру клавиатуры открыться мгновенно, а затем быстро загружаем ONNX в фоне
            kotlinx.coroutines.delay(900L)
            if (!hasMemoryBudget(app)) {
                loading.set(false)
                return@launch
            }
            runCatching {
                loadVocab(app)
                val ortEnv = OrtEnvironment.getEnvironment()
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(1)
                    setInterOpNumThreads(1)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
                    // Отключаем жадную арену памяти ONNX: она раздувала Native Heap до 200+ МБ
                    // и приводила к убийству клавиатуры системным LMK на телефонах с 4–8 ГБ ОЗУ.
                    setCPUArenaAllocator(false)
                    setMemoryPatternOptimization(false)
                }
                // ONNX хранится без сжатия. Маппинг учитывает смещение файла внутри APK
                // и не требует дополнительной копии модели в filesDir.
                val ortSession = opts.use {
                    app.assets.openFd(MODEL_ASSET).use { fd ->
                        fd.createInputStream().use { input ->
                            val model = input.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
                            ortEnv.createSession(model, opts)
                        }
                    }
                }
                env = ortEnv
                session = ortSession
                ready = true
                // Убираем только прежнюю распакованную копию после успешного обновления.
                runCatching { File(app.filesDir, MODEL_ASSET).delete() }
                Log.i(TAG, "NeuralLM loaded: vocab=${idToToken.size}, ruWords=${ruWordIds.size}, enWords=${enWordIds.size}")
            }.onFailure { e ->
                Log.w(TAG, "NeuralLM unavailable: ${e.message}")
                loading.set(false)
            }
        }
    }

    private fun loadVocab(app: Context) {
        val tokens = ArrayList<String>(84_000)
        val map = HashMap<String, Int>(120_000)
        val lowerMap = HashMap<String, Int>(90_000)
        val ruIds = ArrayList<Int>(40_000)
        val enIds = ArrayList<Int>(20_000)
        app.assets.open(VOCAB_ASSET).bufferedReader(Charsets.UTF_8).useLines { lines ->
            var idx = 0
            for (line in lines) {
                tokens.add(line)
                map[line] = idx
                if (line.length >= 2 && !line.startsWith("##") && !line.startsWith("[")) {
                    val lower = line.lowercase()
                    val allCyr = lower.all { it in 'а'..'я' || it == 'ё' }
                    val allLat = !allCyr && lower.all { it in 'a'..'z' }
                    if (allCyr) {
                        if (lower == line) ruIds.add(idx)
                        if (lower !in lowerMap || lower == line) lowerMap[lower] = idx
                    } else if (allLat) {
                        if (lower == line) enIds.add(idx)
                        if (lower !in lowerMap || lower == line) lowerMap[lower] = idx
                    }
                }
                idx++
            }
        }
        clsId = map["[CLS]"] ?: 2
        sepId = map["[SEP]"] ?: 3
        maskId = map["[MASK]"] ?: 4
        unkId = map["[UNK]"] ?: 1
        dotId = map["."] ?: 18
        idToToken = tokens.toTypedArray()
        vocabToId = map
        lowerWordToId = lowerMap
        ruWordIds = ruIds.toIntArray()
        enWordIds = enIds.toIntArray()
    }

    /** Токенизация WordPiece (сохраняет регистр, при отсутствии слова пробует нижний регистр). */
    internal fun tokenize(text: String): IntArray {
        if (text.isBlank() || vocabToId.isEmpty()) return IntArray(0)
        val out = ArrayList<Int>(MAX_CONTEXT_TOKENS)
        val rawWords = splitBasic(text)
        val start = max(0, rawWords.size - 14)
        for (wi in start until rawWords.size) {
            val w = rawWords[wi]
            val exact = vocabToId[w] ?: vocabToId[w.lowercase()]
            if (exact != null) {
                out.add(exact)
                continue
            }
            // WordPiece разбиение на подслова
            val lower = w.lowercase()
            var pos = 0
            var failed = false
            val pieces = ArrayList<Int>(4)
            while (pos < lower.length) {
                var end = lower.length
                var found = -1
                while (end > pos) {
                    val sub = if (pos == 0) lower.substring(pos, end) else "##" + lower.substring(pos, end)
                    val id = vocabToId[sub]
                    if (id != null) {
                        found = id
                        break
                    }
                    end--
                }
                if (found < 0) {
                    failed = true
                    break
                }
                pieces.add(found)
                pos = end
            }
            if (failed) out.add(unkId) else out.addAll(pieces)
        }
        val trimStart = max(0, out.size - MAX_CONTEXT_TOKENS)
        val res = IntArray(out.size - trimStart)
        for (i in res.indices) res[i] = out[trimStart + i]
        return res
    }

    private fun splitBasic(text: String): List<String> {
        val out = ArrayList<String>(16)
        val sb = StringBuilder()
        for (ch in text) {
            when {
                ch.isWhitespace() -> {
                    if (sb.isNotEmpty()) { out.add(sb.toString()); sb.setLength(0) }
                }
                ch.isLetterOrDigit() -> sb.append(ch)
                else -> {
                    if (sb.isNotEmpty()) { out.add(sb.toString()); sb.setLength(0) }
                    out.add(ch.toString())
                }
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    /** Запускает один проход `[CLS] <context> [MASK] [SEP]` (или берёт готовый результат из LRU-кэша). */
    private fun maskLogits(contextText: String): CachedMask? {
        if (!ready) return null
        val norm = contextText.trim()
        if (norm.isEmpty()) return null
        synchronized(logitCache) { logitCache[norm] }?.let { return it }

        // Запрос после пробела и запрос первой буквы часто перекрываются.
        // Повторно проверяем кэш под тем же замком, что и публикация результата.
        return synchronized(inferLock) {
            synchronized(logitCache) { logitCache[norm] } ?: infer(norm)?.also { result ->
                synchronized(logitCache) { logitCache[norm] = result }
            }
        }
    }

    private fun infer(norm: String): CachedMask? {
        val s = session ?: return null
        val e = env ?: return null
        val ctxIds = tokenize(norm)
        if (ctxIds.isEmpty()) return null

        val seqLen = ctxIds.size + 4 // [CLS] + ctx + [MASK] + "." + [SEP]
        val ids = LongArray(seqLen)
        ids[0] = clsId.toLong()
        for (i in ctxIds.indices) ids[i + 1] = ctxIds[i].toLong()
        val maskPos = ctxIds.size + 1
        ids[maskPos] = maskId.toLong()
        ids[maskPos + 1] = dotId.toLong()
        ids[seqLen - 1] = sepId.toLong()

        val logits = runCatching {
            OnnxTensor.createTensor(e, LongBuffer.wrap(ids), longArrayOf(1L, seqLen.toLong())).use { tIds ->
                OnnxTensor.createTensor(e, LongBuffer.wrap(longArrayOf(maskPos.toLong())), longArrayOf(1L)).use { tMask ->
                    s.run(mapOf("input_ids" to tIds, "mask_index" to tMask)).use { result ->
                        // value уже возвращает массив JVM. Он живёт независимо от нативного тензора.
                        when (val out = result[0].value) {
                            is Array<*> -> out.firstOrNull() as? FloatArray
                            is FloatArray -> out
                            else -> null
                        }
                    }
                }
            }
        }.getOrNull() ?: return null

        // Считаем log-partition только по максимуму и топ-полосе для быстрой оценки log-вероятности
        var maxL = Float.NEGATIVE_INFINITY
        for (v in logits) if (v > maxL) maxL = v
        var sumExp = 0.0
        for (v in logits) {
            val d = v - maxL
            if (d > -14f) sumExp += exp(d.toDouble())
        }
        val logZ = maxL + ln(sumExp.coerceAtLeast(1e-9)).toFloat()
        return CachedMask(logits, logZ)
    }

    /**
     * Предсказывает следующие слова по контексту (для пустого поля после пробела).
     * Возвращает список (слово, уверенность 0..10).
     */
    fun predictNext(contextText: String, lang: KeyboardLanguage, limit: Int = 5): List<Pair<String, Float>> {
        if (!ready || !supports(lang)) return emptyList()
        val cached = maskLogits(contextText) ?: return emptyList()
        val pool = if (lang.baseId == "ru") ruWordIds else enWordIds
        if (pool.isEmpty()) return emptyList()

        val logits = cached.logits
        val topIds = IntArray(limit) { -1 }
        val topVals = FloatArray(limit) { Float.NEGATIVE_INFINITY }

        for (id in pool) {
            val v = logits[id]
            if (v <= topVals[limit - 1]) continue
            var pos = limit - 1
            while (pos > 0 && v > topVals[pos - 1]) {
                topVals[pos] = topVals[pos - 1]
                topIds[pos] = topIds[pos - 1]
                pos--
            }
            topVals[pos] = v
            topIds[pos] = id
        }

        val lastWord = contextText.trim().substringAfterLast(' ').lowercase()
        val out = ArrayList<Pair<String, Float>>(limit)
        for (i in 0 until limit) {
            val id = topIds[i]
            if (id < 0) break
            val w = idToToken[id]
            if (w.equals(lastWord, ignoreCase = true)) continue
            val logP = topVals[i] - cached.logZ // <= 0
            // Переводим log-вероятность в понятный бонус (0..10)
            val score = (10f + logP).coerceIn(0.5f, 10f)
            out.add(w to score)
        }
        return out
    }

    /**
     * Оценивает контекстную вероятность каждого кандидата на позиции `[MASK]` за один проход.
     * Возвращает карту `слово_в_нижнем_регистре -> бонус (0..6.5)` для Т9 и свайпа.
     */
    fun scoreCandidates(contextText: String, candidates: List<String>, lang: KeyboardLanguage): Map<String, Float> {
        if (!ready || !supports(lang) || candidates.isEmpty()) return emptyMap()
        val cached = maskLogits(contextText) ?: return emptyMap()
        val logits = cached.logits
        val out = HashMap<String, Float>(candidates.size)
        for (cand in candidates) {
            val lower = cand.lowercase()
            val id = lowerWordToId[lower] ?: vocabToId[lower] ?: continue
            if (id < 0 || id >= logits.size) continue
            val logP = logits[id] - cached.logZ // обычно от -14 до -0.1
            // Бонус: очень вероятное слово в контексте получает до +6.0, среднее +2..4, случайное ~0
            val bonus = ((logP + 11.5f) * 0.55f).coerceIn(0f, 6.2f)
            if (bonus > 0.05f) out[lower] = bonus
        }
        return out
    }

    /** Быстрая оценка одного слова по кэшированному контексту (для контекст-коллбека свайпа/Т9). */
    fun contextScorer(contextText: String, lang: KeyboardLanguage, cachedOnly: Boolean = false): ((String) -> Float)? {
        if (!ready || !supports(lang) || contextText.isBlank()) return null
        // При отрыве пальца не ждём предыдущий запуск ONNX под inferLock.
        val cached = if (cachedOnly) {
            synchronized(logitCache) { logitCache[contextText.trim()] } ?: return null
        } else maskLogits(contextText) ?: return null
        val logits = cached.logits
        val logZ = cached.logZ
        return { word ->
            val lower = word.lowercase()
            val id = lowerWordToId[lower] ?: vocabToId[lower]
            if (id != null && id in logits.indices) {
                val logP = logits[id] - logZ
                ((logP + 11.5f) * 0.55f).coerceIn(0f, 6.2f)
            } else 0f
        }
    }
}
