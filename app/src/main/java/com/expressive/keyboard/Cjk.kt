package com.expressive.keyboard

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ln

// ============================================================================
// КИТАЙСКИЙ (ПИНЬИНЬ: ВИТЕРБИ + 简拼/ИНИЦИАЛЫ + FUZZY + СВОЙ СЛОВАРЬ)
// И ЯПОНСКИЙ (РОМАДЗИ → ХИРАГАНА / КАТАКАНА / КАНДЗИ)
// ============================================================================

/** text — что вставить, consumed — сколько набранных букв он покрывает. */
@Immutable
data class CjkCandidate(val text: String, val consumed: Int)

/**
 * Выученный и личный CJK-словарь: «язык:чтение» → слово → вес/частота.
 * Используется и для автообучения при вводе, и для «Моего словаря» (ручное добавление + импорт файлов).
 */
object CjkUser {
    private const val KEY = "cjk_user_words"
    private val words = ConcurrentHashMap<String, ConcurrentHashMap<String, Int>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundErrors)
    @Volatile private var app: Context? = null
    @Volatile private var loaded = false
    private var saveJob: Job? = null

    fun load(context: Context) {
        app = context.applicationContext
        if (loaded) return
        loaded = true
        scope.launch { loadSync(context) }
    }

    fun loadSync(context: Context) {
        app = context.applicationContext
        runCatching {
            val raw = context.applicationContext.getSharedPreferences(WordPredictorEngine.DATA_PREFS, Context.MODE_PRIVATE)
                .getString(KEY, null) ?: return
            val o = JSONObject(raw)
            for (k in o.keys()) {
                val m = o.getJSONObject(k)
                val map = words.getOrPut(k) { ConcurrentHashMap() }
                for (w in m.keys()) map.putIfAbsent(w, m.optInt(w, 1))
            }
            loaded = true
        }
    }

    private fun normalizeReading(raw: String): String =
        raw.lowercase().filter { it in 'a'..'z' }

    private fun key(lang: KeyboardLanguage, raw: String) = lang.id + ":" + normalizeReading(raw)

    fun learn(lang: KeyboardLanguage, raw: String, word: String, weight: Int = 1) {
        val r = normalizeReading(raw)
        if (r.isBlank() || word.isBlank() || word.equals(r, ignoreCase = true)) return
        val map = words.getOrPut("${lang.id}:$r") { ConcurrentHashMap() }
        map[word] = (map[word] ?: 0) + weight
        save()
    }

    fun forget(lang: KeyboardLanguage, word: String) {
        val prefix = lang.id + ":"
        for ((k, m) in words) if (k.startsWith(prefix)) m.remove(word)
        save()
    }

    fun remove(lang: KeyboardLanguage, reading: String, word: String) {
        val k = key(lang, reading)
        words[k]?.remove(word)
        if (words[k]?.isEmpty() == true) words.remove(k)
        save(immediate = true)
    }

    fun clearFor(lang: KeyboardLanguage) {
        val prefix = lang.id + ":"
        words.keys.filter { it.startsWith(prefix) }.forEach { words.remove(it) }
        save(immediate = true)
    }

    /** Все сохранённые CJK-слова для языка: пары (слово, чтение), самые частые первыми. */
    fun listFor(context: Context, lang: KeyboardLanguage): List<Pair<String, String>> {
        if (!loaded) loadSync(context)
        val prefix = lang.id + ":"
        val entries = ArrayList<Triple<String, String, Int>>()
        for ((k, m) in words) {
            if (!k.startsWith(prefix)) continue
            val reading = k.removePrefix(prefix)
            for ((w, score) in m) entries += Triple(w, reading, score)
        }
        return entries.sortedByDescending { it.third }.map { it.first to it.second }
    }

    /** Точные выученные слова для набранного чтения, самые частые первыми. */
    fun lookup(lang: KeyboardLanguage, raw: String): List<String> =
        words[key(lang, raw)]?.entries?.sortedByDescending { it.value }?.map { it.key }.orEmpty()

    /** Выученные слова, чьё чтение начинается с набранного префикса (например nih → 你好). */
    fun lookupPrefix(lang: KeyboardLanguage, raw: String, limit: Int = 6): List<String> {
        val r = normalizeReading(raw)
        if (r.length < 2) return emptyList()
        val prefix = "${lang.id}:$r"
        val hits = ArrayList<Pair<String, Int>>()
        for ((k, m) in words) {
            if (k.length > prefix.length && k.startsWith(prefix)) {
                for ((w, score) in m) hits += w to score
            }
        }
        if (hits.isEmpty()) return emptyList()
        return hits.sortedByDescending { it.second }.map { it.first }.distinct().take(limit)
    }

    private fun isLatinReading(s: String): Boolean =
        s.isNotEmpty() && s.all { it in 'a'..'z' || it in 'A'..'Z' || it == '\'' || it == ' ' }

    /**
     * Добавление слов/фраз вручную в «Мой словарь» для китайского и японского.
     * Понимает:
     *  - «你好世界» (пиньинь подбирается автоматически из словаря иероглифов!)
     *  - «nh 你好» / «nihao 你好» / «你好\tnihao» / «katakana カタカナ»
     *  - Несколько записей через новую строку или запятую.
     */
    fun addCustomWords(context: Context, lang: KeyboardLanguage, raw: String): Int {
        if (!loaded) loadSync(context)
        app = context.applicationContext
        if (lang.composer == Composer.PINYIN) Pinyin.ensureLoadedSync(context, lang)
        var added = 0
        val lines = raw.split('\n', '\r', ';', '，', ',')
        for (line0 in lines) {
            val line = line0.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            if ('\t' in line) {
                if (addTabbedLine(lang, line)) added++
                continue
            }
            val parts = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (parts.size == 2 && isLatinReading(parts[0]) && !isLatinReading(parts[1])) {
                learn(lang, parts[0], parts[1], weight = 25)
                added++
            } else if (parts.size == 2 && !isLatinReading(parts[0]) && isLatinReading(parts[1])) {
                learn(lang, parts[1], parts[0], weight = 25)
                added++
            } else {
                for (token in parts) {
                    val word = token.trim('.', '!', '?', '。', '！', '？', '"', '«', '»')
                    if (word.isEmpty()) continue
                    val reading = inferReading(lang, word) ?: continue
                    learn(lang, reading, word, weight = 25)
                    added++
                }
            }
        }
        if (added > 0) save(immediate = true)
        return added
    }

    /** Импорт словаря CJK из файла (.txt / Gboard / Rime: «слово\tпиньинь», «пиньинь\tслово» или просто слова). */
    fun importCustomWords(context: Context, lang: KeyboardLanguage, input: InputStream): Int {
        if (!loaded) loadSync(context)
        app = context.applicationContext
        if (lang.composer == Composer.PINYIN) Pinyin.ensureLoadedSync(context, lang)
        val bin = if (input is BufferedInputStream) input else BufferedInputStream(input, 1 shl 16)
        bin.mark(4)
        val b0 = bin.read(); val b1 = bin.read()
        bin.reset()
        val cs = when {
            b0 == 0xFF && b1 == 0xFE -> Charsets.UTF_16LE
            b0 == 0xFE && b1 == 0xFF -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        var added = 0
        InputStreamReader(bin, cs).buffered().useLines { seq ->
            var first = true
            for (rawLine in seq) {
                if (added >= 5000) break
                val line = (if (first) { first = false; rawLine.removePrefix("\uFEFF") } else rawLine).trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                if ('\t' in line) {
                    if (addTabbedLine(lang, line)) added++
                } else {
                    val parts = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
                    when {
                        parts.size == 2 && isLatinReading(parts[0]) && !isLatinReading(parts[1]) -> {
                            learn(lang, parts[0], parts[1], weight = 15); added++
                        }
                        parts.size == 2 && !isLatinReading(parts[0]) && isLatinReading(parts[1]) -> {
                            learn(lang, parts[1], parts[0], weight = 15); added++
                        }
                        else -> for (token in parts) {
                            if (added >= 5000) break
                            val reading = inferReading(lang, token) ?: continue
                            learn(lang, reading, token, weight = 15); added++
                        }
                    }
                }
            }
        }
        if (added > 0) save(immediate = true)
        return added
    }

    private fun addTabbedLine(lang: KeyboardLanguage, line: String): Boolean {
        val cols = line.split('\t').map { it.trim() }.filter { it.isNotEmpty() }
        if (cols.isEmpty()) return false
        val (reading, word) = when {
            cols.size >= 2 && isLatinReading(cols[0]) && !isLatinReading(cols[1]) -> cols[0] to cols[1]
            cols.size >= 2 && !isLatinReading(cols[0]) && isLatinReading(cols[1]) -> cols[1] to cols[0]
            cols.size >= 3 && !isLatinReading(cols[1]) -> (inferReading(lang, cols[1]) ?: return false) to cols[1]
            else -> (inferReading(lang, cols[0]) ?: return false) to cols[0]
        }
        learn(lang, reading, word, weight = 20)
        return true
    }

    private fun inferReading(lang: KeyboardLanguage, word: String): String? = when (lang.composer) {
        Composer.PINYIN -> Pinyin.readingFor(lang, word)
        Composer.KANA -> Kana.readingFor(word)
        else -> null
    }

    fun clear() {
        words.clear()
        save(immediate = true)
    }

    fun export(context: Context): String? =
        context.applicationContext.getSharedPreferences(WordPredictorEngine.DATA_PREFS, Context.MODE_PRIVATE).getString(KEY, null)

    /** Из резервной копии: счётчики складываются по большему, выученное на этом телефоне остаётся. */
    fun merge(context: Context, raw: String) {
        runCatching {
            val o = JSONObject(raw)
            val prefs = context.applicationContext.getSharedPreferences(WordPredictorEngine.DATA_PREFS, Context.MODE_PRIVATE)
            val cur = runCatching { JSONObject(prefs.getString(KEY, null) ?: "{}") }.getOrDefault(JSONObject())
            for (k in o.keys()) {
                val m = o.getJSONObject(k)
                val target = cur.optJSONObject(k) ?: JSONObject().also { cur.put(k, it) }
                val mem = if (loaded) words.getOrPut(k) { ConcurrentHashMap() } else null
                for (w in m.keys()) {
                    val v = m.optInt(w, 1)
                    target.put(w, maxOf(v, target.optInt(w, 0)))
                    mem?.merge(w, v, ::maxOf)
                }
            }
            prefs.edit().putString(KEY, cur.toString()).commit()
        }
    }

    private fun save(immediate: Boolean = false) {
        val ctx = app ?: return
        synchronized(this) {
            saveJob?.cancel()
            saveJob = scope.launch {
                if (!immediate) delay(1200L)
                runCatching {
                    val o = JSONObject()
                    words.entries.sortedByDescending { e -> e.value.values.sum() }.take(8000).forEach { (k, m) ->
                        if (m.isNotEmpty()) o.put(k, JSONObject(m.toMap()))
                    }
                    ctx.getSharedPreferences(WordPredictorEngine.DATA_PREFS, Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).apply()
                }
            }
        }
    }
}

object Pinyin {
    private class Dict(
        /** Ключи без «'», отсортированы; words/ranks/syllables/readings — параллельные массивы. */
        val keys: Array<String>,
        val words: Array<String>,
        val ranks: IntArray,
        val syllables: IntArray,
        /** Индекс по инициалам (简拼: wo'men → "wm", ni'hao → "nh", zhong'guo → "zg"). */
        val initKeys: Array<String>,
        val initIdx: IntArray,
        /** Точный словарь: ключ (без ') -> лучшие индексы (до 12) для мгновенного DP/Витерби! */
        val exactMap: HashMap<String, IntArray>,
        /** Иероглиф → самое частое чтение пиньинь (для авто-подбора чтения в «Моём словаре»). */
        val charReading: HashMap<Char, String>,
        /** Все слоги из словаря — для разбора набранного на слоги. */
        val valid: Set<String>,
        val prefixes: Set<String>
    )

    private val dicts = ConcurrentHashMap<String, Dict>()
    private val loading = ConcurrentHashMap.newKeySet<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundErrors)

    private fun variant(lang: KeyboardLanguage) = if (lang.id == "zh-tw") "zh_tw" else "zh_cn"

    fun prepare(context: Context, lang: KeyboardLanguage) {
        if (lang.composer != Composer.PINYIN) return
        val v = variant(lang)
        if (dicts.containsKey(v) || !loading.add(v)) return
        val app = context.applicationContext
        scope.launch {
            runCatching { dicts[v] = load(app, v) }
            loading.remove(v)
        }
    }

    /** Синхронная загрузка при необходимости (например, при добавлении слов в «Мой словарь» в фоне). */
    fun ensureLoadedSync(context: Context, lang: KeyboardLanguage) {
        if (lang.composer != Composer.PINYIN) return
        val v = variant(lang)
        if (dicts.containsKey(v)) return
        runCatching { dicts[v] = load(context.applicationContext, v) }
    }

    private fun load(context: Context, v: String): Dict {
        data class Entry(val key: String, val word: String, val rank: Int, val sylCount: Int, val initials: String)
        val entries = ArrayList<Entry>(50_000)
        val valid = HashSet<String>(512)
        val charReading = HashMap<Char, String>(8000)
        context.assets.open("zh/$v.txt").bufferedReader().useLines { lines ->
            var rank = 0
            for (line in lines) {
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val word = line.substring(0, tab)
                val reading = line.substring(tab + 1).trim()
                if (reading.isEmpty()) continue
                val syl = reading.split('\'').filter { it.isNotEmpty() }
                if (syl.isEmpty()) continue
                valid += syl
                val flat = syl.joinToString("")
                val init = buildString(syl.size) { for (s in syl) append(s[0]) }
                entries += Entry(flat, word, rank, syl.size, init)
                if (word.length == 1 && syl.size == 1 && !charReading.containsKey(word[0])) {
                    charReading[word[0]] = syl[0]
                }
                rank++
            }
        }
        entries.sortBy { it.key }
        val n = entries.size
        val keys = Array(n) { entries[it].key }
        val words = Array(n) { entries[it].word }
        val ranks = IntArray(n) { entries[it].rank }
        val syllables = IntArray(n) { entries[it].sylCount }

        // Exact lookup map for O(1) DP/Viterbi phrase matching
        val exactLists = HashMap<String, ArrayList<Int>>(n / 2)
        for (i in 0 until n) {
            exactLists.getOrPut(keys[i]) { ArrayList(3) }.add(i)
        }
        val exactMap = HashMap<String, IntArray>(exactLists.size * 2)
        for ((k, list) in exactLists) {
            list.sortBy { ranks[it] }
            exactMap[k] = IntArray(minOf(list.size, 14)) { list[it] }
        }

        // Initials (简拼) index for multi-syllable words (2..8 syllables)
        val initPairs = ArrayList<Pair<String, Int>>(n)
        for (i in 0 until n) {
            val init = entries[i].initials
            if (init.length in 2..8) initPairs += init to i
        }
        initPairs.sortWith(compareBy<Pair<String, Int>> { it.first }.thenBy { ranks[it.second] })
        val initKeys = Array(initPairs.size) { initPairs[it].first }
        val initIdx = IntArray(initPairs.size) { initPairs[it].second }

        val prefixes = HashSet<String>(2048)
        for (s in valid) for (i in 1..s.length) prefixes += s.substring(0, i)

        return Dict(keys, words, ranks, syllables, initKeys, initIdx, exactMap, charReading, valid, prefixes)
    }

    fun ready(lang: KeyboardLanguage) = dicts.containsKey(variant(lang))

    /** Подбирает пиньинь для китайского слова/фразы из встроенного словаря иероглифов. */
    fun readingFor(lang: KeyboardLanguage, word: String): String? {
        val d = dicts[variant(lang)] ?: return null
        val sb = StringBuilder()
        for (ch in word) {
            if (ch in 'a'..'z' || ch in 'A'..'Z') {
                sb.append(ch.lowercaseChar())
                continue
            }
            val r = d.charReading[ch] ?: return null
            sb.append(r)
        }
        return sb.toString().takeIf { it.isNotEmpty() }
    }

    /** Заменяет 'v' на 'u' если словарь хранит ü как u (или наоборот). */
    private fun normalizeInput(d: Dict, raw: String): String {
        val low = raw.lowercase()
        if ('v' !in low) return low
        // Если слога с 'v' нет в словаре (например lv/nv), подменяем v → u (lu/nu)
        return if ("lv" in d.valid || "nv" in d.valid) low else low.replace('v', 'u')
    }

    /** Точный и префиксный поиск слов из n слогов. */
    private fun lookup(d: Dict, key: String, n: Int, partial: Boolean, limit: Int): List<Int> {
        if (!partial) {
            val arr = d.exactMap[key] ?: return emptyList()
            val out = ArrayList<Int>(minOf(arr.size, limit))
            for (idx in arr) {
                if (d.syllables[idx] == n) {
                    out += idx
                    if (out.size >= limit) break
                }
            }
            return out
        }
        var lo = 0
        var hi = d.keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (d.keys[mid] < key) lo = mid + 1 else hi = mid
        }
        val found = ArrayList<Int>()
        var i = lo
        while (i < d.keys.size && d.keys[i].startsWith(key)) {
            if (d.syllables[i] == n) found += i
            i++
            if (found.size >= 160) break
        }
        return found.sortedBy { d.ranks[it] }.take(limit)
    }

    /** Поиск по инициалам (简拼): nh → 你好, sm → 什么, zg → 中国, xx → 谢谢, bzd → 不知道! */
    private fun lookupInitials(d: Dict, initials: String, limit: Int): List<Int> {
        if (initials.length !in 2..8 || d.initKeys.isEmpty()) return emptyList()
        var lo = 0
        var hi = d.initKeys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (d.initKeys[mid] < initials) lo = mid + 1 else hi = mid
        }
        val out = ArrayList<Int>(limit)
        var i = lo
        while (i < d.initKeys.size && d.initKeys[i] == initials) {
            out += d.initIdx[i]
            if (out.size >= limit) break
            i++
        }
        return out
    }

    /** Поиск «первые слоги целиком + последний начат» (например ni + h → 你好, zhong + g → 中国). */
    private fun lookupMixedPrefix(d: Dict, prefixKey: String, expectedSyllables: Int, limit: Int): List<Int> {
        if (prefixKey.length < 2) return emptyList()
        var lo = 0
        var hi = d.keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (d.keys[mid] < prefixKey) lo = mid + 1 else hi = mid
        }
        val found = ArrayList<Int>()
        var i = lo
        while (i < d.keys.size && d.keys[i].startsWith(prefixKey)) {
            if (d.syllables[i] == expectedSyllables) found += i
            i++
            if (found.size >= 120) break
        }
        return found.sortedBy { d.ranks[it] }.take(limit)
    }

    /**
     * Витерби/DP-разбор всей строки raw на оптимальные слова/фразы.
     * В отличие от жадного разбора:
     *  - корректно находит и «方案» (fang'an), и «反感» (fan'gan), и «西安» (xi'an);
     *  - собирает длинные предложения (woxiangquchifan → 我想去吃饭) по реальной частотности!
     */
    private fun viterbiBestSentences(d: Dict, clean: String, raw: String): List<String> {
        val n = clean.length
        if (n == 0) return emptyList()
        // Какие позиции в clean разделены явным апострофом в raw (границы нельзя перешагивать внутри одного слога)
        val forcedBreak = BooleanArray(n + 1)
        run {
            var ci = 0
            for (ch in raw) {
                if (ch == '\'') forcedBreak[ci] = true
                else if (ch.isLetter()) ci++
            }
        }
        // Находим для каждого i все возможные слоги clean[i..j)
        val sylNext = Array(n) { ArrayList<Int>(4) }
        for (i in 0 until n) {
            val maxJ = minOf(n, i + 6)
            for (j in i + 1..maxJ) {
                if (j < n && forcedBreak[j]) {
                    // граница слога допустима — ок
                }
                // внутри одного слога не может быть принудительного апострофа
                var crossesBreak = false
                for (k in i + 1 until j) if (forcedBreak[k]) { crossesBreak = true; break }
                if (crossesBreak) break
                val part = clean.substring(i, j)
                if (part in d.valid) sylNext[i].add(j)
            }
            // Если в конце строки недописанный слог — разрешаем префикс
            if (sylNext[i].isEmpty()) {
                var j = minOf(n, i + 5)
                while (j > i) {
                    var crossesBreak = false
                    for (k in i + 1 until j) if (forcedBreak[k]) { crossesBreak = true; break }
                    if (!crossesBreak && clean.substring(i, j) in d.prefixes) break
                    j--
                }
                if (j > i) sylNext[i].add(j)
            }
        }

        // DP по позициям строки clean: ищем разбиение на слова из словаря с минимальной стоимостью
        val inf = 1e9f
        val bestCost = FloatArray(n + 1) { inf }
        val prevPos = IntArray(n + 1) { -1 }
        val chosenWord = arrayOfNulls<String>(n + 1)
        bestCost[0] = 0f

        for (i in 0 until n) {
            if (bestCost[i] >= inf) continue
            // Прямой проход по 1..4 слогам вперёд от позиции i
            // Используем маленький BFS по слогам от i
            val frontier = ArrayList<Pair<Int, Int>>(8) // (endPos, sylCount)
            for (e1 in sylNext[i]) frontier.add(e1 to 1)
            var idx = 0
            val seenEnd = HashSet<Int>(16)
            while (idx < frontier.size) {
                val (end, sc) = frontier[idx++]
                if (sc < 4 && end < n) {
                    for (ne in sylNext[end]) {
                        val keyPair = ne * 8 + (sc + 1)
                        if (seenEnd.add(keyPair)) frontier.add(ne to (sc + 1))
                    }
                }
            }
            for ((end, sc) in frontier) {
                val sub = clean.substring(i, end)
                val exact = d.exactMap[sub]
                var hitIdx = -1
                if (exact != null) {
                    for (cand in exact) {
                        if (d.syllables[cand] == sc) { hitIdx = cand; break }
                    }
                }
                if (hitIdx < 0 && end == n) {
                    // последний кусок может быть недописан (например nih → 你好)
                    hitIdx = lookupMixedPrefix(d, sub, sc, 1).firstOrNull() ?: -1
                }
                if (hitIdx >= 0) {
                    val rank = d.ranks[hitIdx]
                    // Длинные многосложные слова получают бонус за меньше разрывов
                    val segPenalty = 3.2f
                    val cost = bestCost[i] + ln(rank + 2f) + segPenalty
                    if (cost < bestCost[end]) {
                        bestCost[end] = cost
                        prevPos[end] = i
                        chosenWord[end] = d.words[hitIdx]
                    }
                }
            }
        }

        if (bestCost[n] >= inf) return emptyList()
        val parts = ArrayList<String>()
        var cur = n
        while (cur > 0) {
            val w = chosenWord[cur] ?: return emptyList()
            parts += w
            cur = prevPos[cur]
        }
        parts.reverse()
        return listOf(parts.joinToString(""))
    }

    /** Жадный разбор на слоги (нужен для префиксных кандидатов на начало фразы). */
    private fun segmentGreedy(d: Dict, s: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < s.length) {
            if (s[i] == '\'') { i++; continue }
            var best = -1
            var j = minOf(s.length, i + 6)
            while (j > i) {
                val part = s.substring(i, j)
                if ('\'' !in part && part in d.valid) { best = j; break }
                j--
            }
            if (best < 0) {
                j = minOf(s.length, i + 6)
                while (j > i && (s.substring(i, j).contains('\'') || s.substring(i, j) !in d.prefixes)) j--
                best = if (j > i) j else i + 1
            }
            out += s.substring(i, best)
            i = best
        }
        return out
    }

    /** Мягкие пары Fuzzy Pinyin (模糊音): z↔zh, c↔ch, s↔sh, an↔ang, en↔eng, in↔ing. */
    private fun fuzzyVariants(clean: String): List<String> {
        if (clean.length !in 2..12) return emptyList()
        val out = LinkedHashSet<String>()
        fun swap(a: String, b: String) {
            if (a in clean) out += clean.replaceFirst(a, b)
            if (b in clean) out += clean.replaceFirst(b, a)
        }
        swap("zh", "z"); swap("ch", "c"); swap("sh", "s")
        swap("ang", "an"); swap("eng", "en"); swap("ing", "in")
        out.remove(clean)
        return out.take(4)
    }

    fun candidates(lang: KeyboardLanguage, raw: String): List<CjkCandidate> {
        val d = dicts[variant(lang)] ?: return listOf(CjkCandidate(raw, raw.length))
        val normRaw = normalizeInput(d, raw)
        val clean = normRaw.filter { it in 'a'..'z' }
        if (clean.isEmpty()) return emptyList()

        val segs = segmentGreedy(d, normRaw)
        if (segs.isEmpty()) return emptyList()
        val ends = IntArray(segs.size)
        var pos = 0
        segs.forEachIndexed { k, sgm ->
            while (pos < raw.length && raw[pos] == '\'') pos++
            pos += sgm.length
            ends[k] = pos.coerceAtMost(raw.length)
        }
        val lastPartial = segs.last() !in d.valid
        val out = LinkedHashMap<String, CjkCandidate>()
        fun add(text: String, consumed: Int) {
            if (text.isNotEmpty() && text !in out) out[text] = CjkCandidate(text, consumed)
        }

        // 1. Пользовательский и выученный словарь — ВСЕГДА первым (точное + префикс!)
        CjkUser.lookup(lang, normRaw).forEach { add(it, raw.length) }
        CjkUser.lookupPrefix(lang, normRaw, 4).forEach { add(it, raw.length) }

        // 2. Точные цельные слова из словаря (по всем вариантам слогов, включая xi'an / xian и fang'an / fan'gan)
        val exactAll = d.exactMap[clean]
        if (exactAll != null) {
            for (idx in exactAll.take(12)) add(d.words[idx], raw.length)
        }

        // 3. Оптимальная фраза по Витерби/DP (для целых предложений и неоднозначного пиньиня!)
        if (clean.length >= 3) {
            viterbiBestSentences(d, clean, normRaw).forEach { add(it, raw.length) }
        }

        // 4. Смешанное совпадение «точные слоги + недописанный последний» (nih → 你好, zhongg → 中国)
        if (lastPartial && segs.size >= 1) {
            lookupMixedPrefix(d, clean, segs.size, 10).forEach { add(d.words[it], raw.length) }
        }

        // 5. Инициалы / Jianpin (简拼: nh → 你好, sm → 什么, zg → 中国, xx → 谢谢, bzd → 不知道)
        if (clean.length in 2..8) {
            lookupInitials(d, clean, 12).forEach { add(d.words[it], raw.length) }
        }

        // 6. Fuzzy Pinyin (если основных вариантов мало)
        if (out.size < 4) {
            for (fv in fuzzyVariants(clean)) {
                d.exactMap[fv]?.take(4)?.forEach { add(d.words[it], raw.length) }
            }
        }

        // 7. Слова, покрывающие только начало набранного (от длинных к коротким)
        for (k in segs.size - 1 downTo 1) {
            val endPos = ends[k - 1]
            val subRaw = normRaw.substring(0, endPos.coerceAtMost(normRaw.length))
            CjkUser.lookup(lang, subRaw).forEach { add(it, endPos) }
            val subClean = segs.subList(0, k).joinToString("")
            val subExact = d.exactMap[subClean]
            if (subExact != null) {
                for (idx in subExact.take(if (k == 1) 24 else 8)) add(d.words[idx], endPos)
            } else {
                lookup(d, subClean, k, false, if (k == 1) 24 else 8).forEach { add(d.words[it], endPos) }
            }
        }

        // 8. Одиночные иероглифы по началу, если всё ещё пусто (например, одна буква 'n' / 's')
        if (out.isEmpty() && clean.length == 1) {
            lookup(d, clean, 1, true, 16).forEach { add(d.words[it], raw.length) }
        }

        // В конце всегда даём возможность вставить латиницу как есть
        add(raw, raw.length)
        return out.values.take(40)
    }
}

/** Ромадзи → хирагана / катакана: "konnichiha" → こんにちは, "SHIFT/Заглавные" → カタカナ! */
object Kana {
    private val table: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        val vowels = "aiueo"
        val hira = "あいうえお"
        for (i in 0 until 5) m[vowels[i].toString()] = hira[i].toString()
        val rows = mapOf(
            "k" to "かきくけこ", "g" to "がぎぐげご", "s" to "さしすせそ", "z" to "ざじずぜぞ", "t" to "たちつてと",
            "d" to "だぢづでど", "n" to "なにぬねの", "h" to "はひふへほ", "b" to "ばびぶべぼ", "p" to "ぱぴぷぺぽ",
            "m" to "まみむめも", "r" to "らりるれろ"
        )
        for ((c, k) in rows) for (i in 0 until 5) m[c + vowels[i]] = k[i].toString()
        m["ya"] = "や"; m["yu"] = "ゆ"; m["yo"] = "よ"; m["wa"] = "わ"; m["wo"] = "を"
        m["shi"] = "し"; m["chi"] = "ち"; m["tsu"] = "つ"; m["fu"] = "ふ"; m["ji"] = "じ"
        m["nn"] = "ん"; m["n'"] = "ん"; m["-"] = "ー"
        m["xa"] = "ぁ"; m["xi"] = "ぃ"; m["xu"] = "ぅ"; m["xe"] = "ぇ"; m["xo"] = "ぉ"; m["xtsu"] = "っ"
        m["la"] = "ぁ"; m["li"] = "ぃ"; m["lu"] = "ぅ"; m["le"] = "ぇ"; m["lo"] = "ぉ"; m["ltsu"] = "っ"
        m["xya"] = "ゃ"; m["xyu"] = "ゅ"; m["xyo"] = "ょ"
        m["lya"] = "ゃ"; m["lyu"] = "ゅ"; m["lyo"] = "ょ"
        val yo = mapOf("a" to "ゃ", "u" to "ゅ", "o" to "ょ")
        val ib = mapOf(
            "ky" to "き", "gy" to "ぎ", "sh" to "し", "sy" to "し", "j" to "じ", "jy" to "じ", "zy" to "じ", "ch" to "ち",
            "cy" to "ち", "ty" to "ち", "dy" to "ぢ", "ny" to "に", "hy" to "ひ", "by" to "び", "py" to "ぴ", "my" to "み", "ry" to "り"
        )
        for ((c, base) in ib) for ((v, small) in yo) m.putIfAbsent(c + v, base + small)
        m["she"] = "しぇ"; m["je"] = "じぇ"; m["che"] = "ちぇ"
        m["fa"] = "ふぁ"; m["fi"] = "ふぃ"; m["fe"] = "ふぇ"; m["fo"] = "ふぉ"
        m["ti"] = "ち"; m["si"] = "し"; m["tu"] = "つ"; m["hu"] = "ふ"; m["zi"] = "じ"; m["di"] = "ぢ"; m["du"] = "づ"
        m["wi"] = "うぃ"; m["we"] = "うぇ"; m["va"] = "ゔぁ"; m["vi"] = "ゔぃ"; m["vu"] = "ゔ"; m["ve"] = "ゔぇ"; m["vo"] = "ゔぉ"
        m["thi"] = "てぃ"; m["dhi"] = "でぃ"; m["twu"] = "とぅ"; m["dwu"] = "どぅ"
        m
    }

    private val reverseKana: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for ((romaji, kana) in table) {
            if (!m.containsKey(kana) || romaji.length < m.getValue(kana).length) {
                m[kana] = romaji
            }
        }
        m["ん"] = "nn"
        m
    }

    /** Кусок кана и сколько набранных букв он занял; границы кусков — места, где можно обрезать слово. */
    class Token(val text: String, val rawEnd: Int)

    fun tokens(raw: String): List<Token> {
        val s = raw.lowercase()
        val out = ArrayList<Token>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (i + 1 < s.length && c == s[i + 1] && c !in "aiueon" && c.isLetter()) {
                i++
                out += Token("っ", i); continue
            }
            if (c == 'n' && i + 1 < s.length && s[i + 1] !in "aiueoy'n") {
                i++
                out += Token("ん", i); continue
            }
            var matched = false
            for (len in 4 downTo 1) {
                if (i + len > s.length) continue
                val v = table[s.substring(i, i + len)] ?: continue
                i += len
                out += Token(v, i)
                matched = true
                break
            }
            if (!matched) { i++; out += Token(s[i - 1].toString(), i) }
        }
        return out
    }

    fun compose(raw: String): String = tokens(raw).joinToString("") { it.text }

    fun katakana(hira: String): String = buildString {
        for (ch in hira) append(if (ch in 'ぁ'..'ゖ') ch + 0x60 else ch)
    }

    fun hiragana(kata: String): String = buildString {
        for (ch in kata) append(if (ch in 'ァ'..'ヶ') ch - 0x60 else ch)
    }

    /** Извлекает ромадзи-чтение из слова на хирагане/катакане (для «Моего словаря»). */
    fun readingFor(word: String): String? {
        val hira = hiragana(word)
        val sb = StringBuilder()
        var i = 0
        while (i < hira.length) {
            val two = if (i + 2 <= hira.length) reverseKana[hira.substring(i, i + 2)] else null
            if (two != null) {
                sb.append(two); i += 2; continue
            }
            val one = reverseKana[hira.substring(i, i + 1)]
            if (one != null) {
                sb.append(one); i++; continue
            }
            val ch = hira[i]
            if (ch in 'a'..'z' || ch in 'A'..'Z') { sb.append(ch.lowercaseChar()); i++; continue }
            return null
        }
        return sb.toString().takeIf { it.isNotEmpty() }
    }

    fun candidates(lang: KeyboardLanguage, raw: String): List<CjkCandidate> {
        val preferKatakana = raw.any { it.isUpperCase() }
        val toks = tokens(raw)
        val h = toks.joinToString("") { it.text }
        val k = katakana(h)
        val out = LinkedHashMap<String, CjkCandidate>()
        fun add(t: String, consumed: Int = raw.length) {
            if (t.isNotEmpty() && t !in out) out[t] = CjkCandidate(t, consumed)
        }
        // 1. Выученные / добавленные в «Мой словарь»
        CjkUser.lookup(lang, raw).forEach { add(it) }
        CjkUser.lookupPrefix(lang, raw, 3).forEach { add(it) }

        val kanji = if (KanjiDict.ready()) KanjiDict.candidates(toks.map { it.text }, toks.map { it.rawEnd }, raw.length) else emptyList()

        // 2. Если набран Shift (заглавные ромадзи) — катакана идёт ПЕРВОЙ!
        //    Иначе катакана всё равно всегда видна в самом начале ленты (2-3 место), а не на 35-м!
        if (preferKatakana) {
            add(k)
            add(h)
            kanji.forEach { add(it.text, it.consumed) }
        } else {
            kanji.take(2).forEach { add(it.text, it.consumed) }
            add(k)
            add(h)
            kanji.drop(2).forEach { add(it.text, it.consumed) }
        }
        add(raw)
        return out.values.take(40)
    }
}

/**
 * Кана → кандзи. Словарь (assets/ja/ja_kanji.txt, из открытого словаря Mozc): «чтение TAB цена TAB слово TAB слово…»,
 * чем меньше цена, тем слово чаще. Целые слова берутся из словаря, фраза собирается по цене (Витерби),
 * а частицы и окончания остаются кана: «わたしはがくせいです» превращается в «私は学生です».
 */
object KanjiDict {
    private class Entry(val cost: Int, val words: List<String>)

    @Volatile private var map: HashMap<String, Entry>? = null
    private val loading = java.util.concurrent.atomic.AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundErrors)

    private val KANA_WORDS = (
        "は が を に で と の も へ や か ね よ な ぞ わ さ ば て た だ し い ない から まで より です ます ました ません ませ まし ませんか ませんでした " +
        "でした して した する される できる ので のに けど けれど でも だけ など ほど こと もの ため ところ この その あの どの これ それ あれ どれ " +
        "ここ そこ あそこ ある いる いた った って たい ています ている てる ください だった なかった なく でしょう ましょう ですか ますか ですが ますが " +
        "とか ながら ように という いい ありがとう ございます ございました おはよう こんにちは こんばんは すみません よろしく おねがいします " +
        "とても すごく ちょっと もう まだ また いつも んです んで ほんとう"
    ).split(' ').toSet()
    private const val KANA_WORD_COST = 1200
    private const val KANA_CHAR_COST = 6500
    private const val SEGMENT_COST = 2500
    private const val SHORT1_PENALTY = 2500
    private const val SHORT2_PENALTY = 800
    private const val MAX_LEN = 14

    fun ready() = map != null

    fun prepare(context: Context) {
        if (map != null || !loading.compareAndSet(false, true)) return
        val app = context.applicationContext
        scope.launch {
            runCatching {
                val m = HashMap<String, Entry>(120_000)
                app.assets.open("ja/ja_kanji.txt").bufferedReader().useLines { lines ->
                    for (line in lines) {
                        val p = line.split('\t')
                        if (p.size < 3) continue
                        m[p[0]] = Entry(p[1].toIntOrNull() ?: continue, p.subList(2, p.size))
                    }
                }
                map = m
            }
            loading.set(false)
        }
    }

    private fun isKana(s: String) = s.isNotEmpty() && s.all { it in '\u3041'..'\u3096' || it == 'ー' }

    fun candidates(kana: List<String>, ends: List<Int>, rawLen: Int): List<CjkCandidate> {
        val m = map ?: return emptyList()
        val n = kana.size
        if (n == 0) return emptyList()
        val out = LinkedHashMap<String, CjkCandidate>()
        fun add(t: String, consumed: Int) { if (t.isNotEmpty() && t !in out) out[t] = CjkCandidate(t, consumed) }
        val pre = ArrayList<String>(n + 1)
        pre += ""
        for (t in kana) pre += pre.last() + t
        fun sub(i: Int, j: Int) = pre[j].substring(pre[i].length)
        var kanaEnd = n
        while (kanaEnd > 0 && !isKana(kana[kanaEnd - 1])) kanaEnd--
        fun consumedFor(j: Int) = if (j == n) rawLen else ends[j - 1]

        if (kanaEnd == n) m[pre[n]]?.words?.forEach { add(it, rawLen) }
        if (kanaEnd >= 2) {
            val inf = Int.MAX_VALUE / 4
            val best = IntArray(kanaEnd + 1) { inf }
            val from = IntArray(kanaEnd + 1) { -1 }
            val text = arrayOfNulls<String>(kanaEnd + 1)
            best[0] = 0
            for (j in 1..kanaEnd) {
                for (i in maxOf(0, j - MAX_LEN) until j) {
                    if (best[i] >= inf) continue
                    val seg = sub(i, j)
                    var cost = -1
                    var word = seg
                    val e = m[seg]
                    if (seg in KANA_WORDS) {
                        cost = minOf(e?.cost ?: KANA_WORD_COST, KANA_WORD_COST) + SEGMENT_COST
                    } else if (e != null) {
                        cost = e.cost + SEGMENT_COST
                        word = e.words.firstOrNull { it != seg } ?: seg
                        if (word != seg) cost += if (j - i == 1) SHORT1_PENALTY else if (j - i == 2) SHORT2_PENALTY else 0
                    } else if (j - i == 1) cost = KANA_CHAR_COST
                    if (cost < 0) continue
                    val c = best[i] + cost
                    if (c < best[j]) { best[j] = c; from[j] = i; text[j] = word }
                }
            }
            if (best[kanaEnd] < inf) {
                val parts = ArrayList<String>()
                var j = kanaEnd
                while (j > 0) { parts += text[j]!!; j = from[j] }
                parts.reverse()
                if (parts.size > 1) add(parts.joinToString(""), consumedFor(kanaEnd))
            }
        }
        for (j in kanaEnd - 1 downTo 1) {
            val e = m[pre[j]] ?: continue
            e.words.take(if (j == 1) 12 else 6).forEach { add(it, consumedFor(j)) }
        }
        return out.values.take(40)
    }
}

object Cjk {
    fun prepare(context: Context, lang: KeyboardLanguage) {
        CjkUser.load(context)
        Pinyin.prepare(context, lang)
        if (lang.composer == Composer.KANA) KanjiDict.prepare(context)
    }

    fun isCjk(c: Composer) = c == Composer.PINYIN || c == Composer.KANA

    /** Что показать в поле, пока слово набирается (для японского с Shift — сразу катакана!). */
    fun display(c: Composer, raw: String): String = when (c) {
        Composer.KANA -> {
            val h = Kana.compose(raw)
            if (raw.any { it.isUpperCase() }) Kana.katakana(h) else h
        }
        else -> raw
    }

    fun candidates(lang: KeyboardLanguage, raw: String): List<CjkCandidate> = when (lang.composer) {
        Composer.PINYIN -> Pinyin.candidates(lang, raw)
        Composer.KANA -> Kana.candidates(lang, raw)
        else -> emptyList()
    }

    /** Китайская и японская пунктуация: , → ，  . → 。 */
    fun punctuation(c: Composer, text: String): String = when (text) {
        "," -> if (c == Composer.KANA) "、" else "，"
        "." -> "。"
        "?" -> "？"
        "!" -> "！"
        ":" -> if (c == Composer.KANA) ":" else "："
        ";" -> if (c == Composer.KANA) ";" else "；"
        else -> text
    }
}
