package com.expressive.keyboard

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * Локальные нейросетевые языковые модели, полностью офлайн. У каждого языка — своя модель и свой набор:
 *  - ruBERT-tiny2 INT8 (~54 МБ, набор ai-model) — русский и английский;
 *  - sinhala-bert-small INT8 (~21 МБ, набор ai-model-si) — сингальский (Wijesekara и Singlish).
 *
 * Архитектура «Mask-Only MLM»: один проход по контексту `[CLS] ... [MASK] [SEP]`
 * возвращает логиты для всего словаря токенов на позиции `[MASK]`.
 * Результат кэшируется по контексту, поэтому при наборе слова по буквам
 * переранжирование всех кандидатов Т9 и свайпа происходит мгновенно (< 0.1 мс).
 *
 * Модели и движок ONNX Runtime не входят в APK: переключатель «Нейросетевые подсказки» скачивает
 * движок ai-engine-<abi> и модели только для включённых языков (Packs.kt). Если язык добавили позже,
 * его модель докачивается при следующем запуске клавиатуры.
 */
object NeuralLM {
    private const val TAG = "NeuralLM"
    private const val MAX_CONTEXT_TOKENS = 20
    private const val ZWJ = '‍'
    private const val ZWNJ = '‌'

    /** Модель одного набора: какие файлы и для каких языков. */
    private class Spec(
        val pack: String,
        val modelFile: String,
        val vocabFile: String,
        /** ruBERT обучали на предложениях с точкой: `[MASK] .` даёт ему лучшие подсказки, сингальской модели — хуже. */
        val dotAfterMask: Boolean,
        val handles: (KeyboardLanguage) -> Boolean,
    )

    private val RU_EN = Spec(
        Packs.AI_MODEL, "ml/rubert_tiny2_mlm_int8.onnx", "ml/rubert_tiny2_vocab.txt", dotAfterMask = true,
        handles = { it.baseId == "ru" || it.baseId == "en" },
    )
    private val SI = Spec(
        Packs.AI_MODEL_SI, "ml/sinhala_bert_small_int8.onnx", "ml/sinhala_bert_small_vocab.txt", dotAfterMask = false,
        handles = { it.dict == "si" },
    )
    private val specs = listOf(RU_EN, SI)
    private val slots = specs.associateWith { Slot(it) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun specFor(lang: KeyboardLanguage): Spec? = specs.firstOrNull { it.handles(lang) }
    private fun slotFor(lang: KeyboardLanguage): Slot? = specFor(lang)?.let { slots[it] }

    /** Хотя бы одна модель загружена. */
    fun isReady(): Boolean = slots.values.any { it.ready }

    fun isReady(lang: KeyboardLanguage): Boolean = slotFor(lang)?.ready == true

    fun supports(lang: KeyboardLanguage): Boolean = specFor(lang) != null

    /** Наборы моделей, нужные этим языкам (без движка). */
    fun modelPacks(langs: List<KeyboardLanguage>): List<String> = specs.filter { s -> langs.any(s.handles) }.map { it.pack }

    /** Все наборы моделей — чтобы удалить их при выключении. */
    fun allModelPacks(): List<String> = specs.map { it.pack }

    /** Название языков модели набора для подписи в настройках (русский текст-ключ для tr()). */
    fun packLabel(pack: String): String = when (pack) {
        Packs.AI_MODEL -> "Русский и английский"
        Packs.AI_MODEL_SI -> "Сингальский"
        else -> pack
    }

    private fun filesPresent(context: Context, s: Spec): Boolean =
        Packs.file(context, s.modelFile) != null && Packs.file(context, s.vocabFile) != null

    /** Модель набора и движок скачаны. */
    fun isInstalled(context: Context, pack: String): Boolean =
        specs.firstOrNull { it.pack == pack }?.let { filesPresent(context, it) } == true && AiEngine.libDir(context) != null

    /** Хотя бы одна модель и движок скачаны — нейросеть можно включить. */
    fun isInstalled(context: Context): Boolean = specs.any { isInstalled(context, it.pack) }

    /**
     * Фоновая инициализация при старте клавиатуры (без блокировки UI). Без включённого переключателя — ничего.
     * Загружаются модели включённых языков; если модели или движка для включённого языка нет (язык добавили
     * после включения нейросети), они докачиваются — уже скачанные, но устаревшие наборы не трогаем.
     */
    fun ensureLoaded(context: Context) {
        val app = context.applicationContext
        cleanupLegacy(app)
        val settings = KeyboardPrefs.current(app)
        if (!settings.neuralPredictions) return
        val langs = Languages.enabled(settings)
        val wanted = specs.filter { s -> langs.any(s.handles) }
        if (wanted.isEmpty()) return
        val missing = (wanted.map { it.pack } + listOfNotNull(Packs.aiEngine(app))).filter { !Packs.isInstalled(app, it) }
        missing.forEach { Packs.ensure(app, it) }
        if (AiEngine.libDir(app) == null) return
        for (s in wanted) if (filesPresent(app, s)) slots.getValue(s).load(app)
        // модели языков, которые выключили, не держим в памяти
        for (s in specs) if (s !in wanted) slots.getValue(s).unload()
    }

    /** Выключить нейросеть и освободить память (переключатель выключен или наборы удалены). */
    fun unload() = slots.values.forEach { it.unload() }

    /** 11.6.0 копировал модель из APK в files/ml (54 МБ) — эта копия больше не нужна. */
    private fun cleanupLegacy(app: Context) {
        if (legacyChecked) return
        legacyChecked = true
        scope.launch { File(app.filesDir, "ml").deleteRecursively() }
    }
    @Volatile private var legacyChecked = false

    /** ZWJ/ZWNJ токенизатор BERT выбрасывает (ශ්‍රී → ශ්රී): ключи словаря токенов и текст сравниваются без них. */
    private fun stripJoiners(s: String): String =
        if (s.indexOf(ZWJ) < 0 && s.indexOf(ZWNJ) < 0) s else s.filter { it != ZWJ && it != ZWNJ }

    /** Буква, цифра или огласовка: огласовки сингальского (и других письменностей) — часть слова, а не знак препинания. */
    private fun isWordChar(ch: Char): Boolean = ch.isLetterOrDigit() || when (Character.getType(ch).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }

    private fun isSinhalaWord(t: String): Boolean =
        t.isNotEmpty() && t[0].isLetter() && t.all { it in '඀'..'෿' || it == ZWJ }

    /**
     * Предсказывает следующие слова по контексту (для пустого поля после пробела).
     * Возвращает список (слово, уверенность 0..10).
     */
    fun predictNext(contextText: String, lang: KeyboardLanguage, limit: Int = 5): List<Pair<String, Float>> =
        slotFor(lang)?.predictNext(contextText, lang, limit).orEmpty()

    /**
     * Оценивает контекстную вероятность каждого кандидата на позиции `[MASK]` за один проход.
     * Возвращает карту `слово_в_нижнем_регистре -> бонус (0..6.5)` для Т9 и свайпа.
     */
    fun scoreCandidates(contextText: String, candidates: List<String>, lang: KeyboardLanguage): Map<String, Float> =
        slotFor(lang)?.scoreCandidates(contextText, candidates).orEmpty()

    /** Быстрая оценка одного слова по кэшированному контексту (для контекст-коллбека свайпа/Т9). */
    fun contextScorer(contextText: String, lang: KeyboardLanguage): ((String) -> Float)? =
        if (contextText.isBlank()) null else slotFor(lang)?.contextScorer(contextText, compute = true)

    /** То же, но только из кэша: без прогона нейросети (для главного потока). */
    fun cachedContextScorer(contextText: String, lang: KeyboardLanguage): ((String) -> Float)? =
        if (contextText.isBlank()) null else slotFor(lang)?.contextScorer(contextText, compute = false)

    private class Slot(val spec: Spec) {
        private val loading = AtomicBoolean(false)

        @Volatile var ready = false
            private set
        @Volatile private var model: MaskModel? = null
        /** Токен (без ZWJ) → id. */
        @Volatile private var vocabToId: HashMap<String, Int> = HashMap()
        /** Целое слово в нижнем регистре (без ZWJ) → id. */
        @Volatile private var lowerWordToId: HashMap<String, Int> = HashMap()
        /** id → токен как в файле словаря (у сингальских слов ZWJ восстановлен по словарю). */
        @Volatile private var idToToken: Array<String> = emptyArray()
        @Volatile private var ruWordIds: IntArray = IntArray(0)
        @Volatile private var enWordIds: IntArray = IntArray(0)
        @Volatile private var siWordIds: IntArray = IntArray(0)

        private var clsId = 2
        private var sepId = 3
        private var maskId = 4
        private var unkId = 1
        private var dotId = 18

        private val inferLock = Any()

        // LRU-кэш логитов по нормализованному контексту: пока пользователь печатает текущее слово,
        // контекст слева не меняется → 0 повторных прогонов нейросети!
        private inner class CachedMask(val logits: FloatArray, val maxLogit: Float, val logZ: Float)
        private val logitCache = object : LinkedHashMap<String, CachedMask>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedMask>?): Boolean = size > 16
        }

        fun load(app: Context) {
            if (ready || !loading.compareAndSet(false, true)) return
            scope.launch {
                // Даём первому кадру клавиатуры открыться мгновенно, а затем поднимаем модель в фоне
                kotlinx.coroutines.delay(900L)
                runCatching {
                    loadVocab(app)
                    model = AiEngine.open(app, Packs.file(app, spec.modelFile)!!.absolutePath)
                    ready = true
                    Log.i(TAG, "${spec.pack} loaded: vocab=${idToToken.size}, ru=${ruWordIds.size}, en=${enWordIds.size}, si=${siWordIds.size}")
                }.onFailure { e ->
                    Log.w(TAG, "${spec.pack} unavailable: ${e.message}")
                    loading.set(false)
                }
            }
        }

        fun unload() {
            if (!ready) return
            ready = false
            synchronized(inferLock) {
                runCatching { model?.close() }
                model = null
            }
            synchronized(logitCache) { logitCache.clear() }
            loading.set(false)
        }

        private fun loadVocab(app: Context) {
            val tokens = ArrayList<String>(84_000)
            val map = HashMap<String, Int>(120_000)
            val lowerMap = HashMap<String, Int>(90_000)
            val ruIds = ArrayList<Int>(40_000)
            val enIds = ArrayList<Int>(20_000)
            val siIds = ArrayList<Int>(24_000)
            Packs.file(app, spec.vocabFile)!!.bufferedReader(Charsets.UTF_8).useLines { lines ->
                var idx = 0
                for (line in lines) {
                    tokens.add(line)
                    val key = stripJoiners(line)
                    map.putIfAbsent(key, idx)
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
                    // сингальские слова бывают и из одной буквы (ද, ය)
                    if (isSinhalaWord(line)) {
                        siIds.add(idx)
                        lowerMap.putIfAbsent(key, idx)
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
            siWordIds = siIds.toIntArray()
        }

        /** Токенизация WordPiece (сохраняет регистр, при отсутствии слова пробует нижний регистр). */
        fun tokenize(text: String): IntArray {
            if (text.isBlank() || vocabToId.isEmpty()) return IntArray(0)
            val out = ArrayList<Int>(MAX_CONTEXT_TOKENS)
            val rawWords = splitBasic(stripJoiners(text))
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
                    isWordChar(ch) -> sb.append(ch)
                    else -> {
                        if (sb.isNotEmpty()) { out.add(sb.toString()); sb.setLength(0) }
                        out.add(ch.toString())
                    }
                }
            }
            if (sb.isNotEmpty()) out.add(sb.toString())
            return out
        }

        /** Запускает один проход `[CLS] <context> [MASK] (.) [SEP]` (или берёт готовый результат из LRU-кэша). */
        private fun maskLogits(contextText: String, compute: Boolean = true): CachedMask? {
            if (!ready) return null
            val norm = contextText.trim()
            if (norm.isEmpty()) return null
            synchronized(logitCache) { logitCache[norm] }?.let { return it }
            if (!compute) return null

            val m = model ?: return null
            val ctxIds = tokenize(norm)
            if (ctxIds.isEmpty()) return null

            val extra = if (spec.dotAfterMask) 1 else 0
            val seqLen = ctxIds.size + 3 + extra // [CLS] + ctx + [MASK] + ("." +) [SEP]
            val ids = LongArray(seqLen)
            ids[0] = clsId.toLong()
            for (i in ctxIds.indices) ids[i + 1] = ctxIds[i].toLong()
            val maskPos = ctxIds.size + 1
            ids[maskPos] = maskId.toLong()
            if (spec.dotAfterMask) ids[maskPos + 1] = dotId.toLong()
            ids[seqLen - 1] = sepId.toLong()

            val logits: FloatArray = synchronized(inferLock) {
                if (model !== m) null else runCatching { m.logits(ids, maskPos) }.getOrNull()
            } ?: return null

            // Считаем log-partition только по максимуму и топ-полосе для быстрой оценки log-вероятности
            var maxL = Float.NEGATIVE_INFINITY
            for (v in logits) if (v > maxL) maxL = v
            var sumExp = 0.0
            for (v in logits) {
                val d = v - maxL
                if (d > -14f) sumExp += exp(d.toDouble())
            }
            val logZ = maxL + ln(sumExp.coerceAtLeast(1e-9)).toFloat()
            val cached = CachedMask(logits, maxL, logZ)
            synchronized(logitCache) { logitCache[norm] = cached }
            return cached
        }

        private fun pool(lang: KeyboardLanguage): IntArray = when {
            lang.dict == "si" -> siWordIds
            lang.baseId == "ru" -> ruWordIds
            else -> enWordIds
        }

        fun predictNext(contextText: String, lang: KeyboardLanguage, limit: Int): List<Pair<String, Float>> {
            if (!ready) return emptyList()
            val cached = maskLogits(contextText) ?: return emptyList()
            val pool = pool(lang)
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

            val lastWord = stripJoiners(contextText.trim().substringAfterLast(' ')).lowercase()
            val out = ArrayList<Pair<String, Float>>(limit)
            for (i in 0 until limit) {
                val id = topIds[i]
                if (id < 0) break
                val w = idToToken[id]
                if (stripJoiners(w).equals(lastWord, ignoreCase = true)) continue
                val logP = topVals[i] - cached.logZ // <= 0
                // Переводим log-вероятность в понятный бонус (0..10)
                val score = (10f + logP).coerceIn(0.5f, 10f)
                out.add(w to score)
            }
            return out
        }

        private fun idOf(word: String): Int? {
            val lower = stripJoiners(word).lowercase()
            return lowerWordToId[lower] ?: vocabToId[lower]
        }

        fun scoreCandidates(contextText: String, candidates: List<String>): Map<String, Float> {
            if (!ready || candidates.isEmpty()) return emptyMap()
            val cached = maskLogits(contextText) ?: return emptyMap()
            val logits = cached.logits
            val out = HashMap<String, Float>(candidates.size)
            for (cand in candidates) {
                val id = idOf(cand) ?: continue
                if (id < 0 || id >= logits.size) continue
                val logP = logits[id] - cached.logZ // обычно от -14 до -0.1
                // Бонус: очень вероятное слово в контексте получает до +6.0, среднее +2..4, случайное ~0
                val bonus = ((logP + 11.5f) * 0.55f).coerceIn(0f, 6.2f)
                if (bonus > 0.05f) out[cand.lowercase()] = bonus
            }
            return out
        }

        fun contextScorer(contextText: String, compute: Boolean): ((String) -> Float)? {
            if (!ready) return null
            val cached = maskLogits(contextText, compute) ?: return null
            val logits = cached.logits
            val logZ = cached.logZ
            return { word ->
                val id = idOf(word)
                if (id != null && id in logits.indices) {
                    val logP = logits[id] - logZ
                    ((logP + 11.5f) * 0.55f).coerceIn(0f, 6.2f)
                } else 0f
            }
        }
    }
}
