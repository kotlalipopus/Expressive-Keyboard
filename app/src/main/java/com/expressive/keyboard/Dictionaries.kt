@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class
)

package com.expressive.keyboard

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface as AndroidTypeface
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.UserDictionary
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
// СЛОВАРИ, МОДЕЛЬ ПАР СЛОВ, СИСТЕМНАЯ ПРОВЕРКА ПРАВОПИСАНИЯ
// ============================================================================

/**
 * Редкие слова языка (формы слов, имена — ещё ~200 000): только «есть ли слово» и его место по частоте.
 * Хранятся компактно — по байту на букву, поиск двоичный: без них незнакомую форму слова («испытательного»)
 * исправление превращало в соседнюю знакомую («испытательном»).
 */
class RareWords private constructor(
    private val codes: HashMap<Char, Int>,
    private val data: ByteArray,
    private val starts: IntArray,
    private val ranks: IntArray,
    private val firstRank: Int
) {
    val size: Int get() = starts.size - 1

    constructor(entries: List<Pair<String, Int>>, firstRank: Int) : this(Packed(entries), firstRank)
    private constructor(p: Packed, firstRank: Int) : this(p.codes, p.data, p.starts, p.ranks, firstRank)

    /** Готовые массивы в файл: при следующем запуске не нужно разбирать мегабайты текста. */
    fun save(file: java.io.File) {
        java.io.DataOutputStream(file.outputStream().buffered()).use { o ->
            o.writeInt(CACHE_VERSION)
            o.writeInt(codes.size)
            for ((c, i) in codes) { o.writeChar(c.code); o.writeInt(i) }
            o.writeInt(data.size)
            o.write(data)
            o.writeInt(ranks.size)
            val b = java.nio.ByteBuffer.allocate((starts.size + ranks.size) * 4)
            b.asIntBuffer().also { it.put(starts); it.put(ranks) }
            o.write(b.array())
        }
    }

    private class Packed(entries: List<Pair<String, Int>>) {
    val codes = HashMap<Char, Int>()
    val data: ByteArray
    val starts: IntArray
    val ranks: IntArray

    private fun compare(a: String, b: String): Int {
        val n = min(a.length, b.length)
        for (i in 0 until n) {
            val d = (codes[a[i]] ?: 0) - (codes[b[i]] ?: 0)
            if (d != 0) return d
        }
        return a.length - b.length
    }

    init {
        val chars = HashSet<Char>()
        var total = 0
        for ((w, _) in entries) {
            total += w.length
            for (c in w) chars += c
        }
        // больше 254 разных букв в одном языке не бывает; если вдруг — лишние слова пропускаются
        chars.sorted().take(254).forEachIndexed { i, c -> codes[c] = i + 1 }
        val ok = entries.filter { (w, _) -> w.all { codes.containsKey(it) } }
        // файл уже отсортирован (по кодам символов) — сортируем, только если это не так
        val sorted = if ((1 until ok.size).all { compare(ok[it - 1].first, ok[it].first) <= 0 }) ok
            else ok.sortedWith { x, y -> compare(x.first, y.first) }
        data = ByteArray(total)
        starts = IntArray(sorted.size + 1)
        ranks = IntArray(sorted.size)
        var k = 0
        sorted.forEachIndexed { n, (w, r) ->
            starts[n] = k
            ranks[n] = r
            for (c in w) data[k++] = codes.getValue(c).toByte()
        }
        starts[sorted.size] = k
    }
    }

    companion object {
        private const val CACHE_VERSION = 1

        /** null — файла нет или он другого формата: тогда разбираем текст. */
        fun load(file: java.io.File, firstRank: Int): RareWords? = runCatching {
            java.io.DataInputStream(file.inputStream().buffered(1 shl 16)).use { i ->
                if (i.readInt() != CACHE_VERSION) return null
                val codes = HashMap<Char, Int>()
                repeat(i.readInt()) { val c = i.readChar(); codes[c] = i.readInt() }
                val data = ByteArray(i.readInt()).also { i.readFully(it) }
                val n = i.readInt()
                val bytes = ByteArray((n + 1 + n) * 4).also { i.readFully(it) }
                val ints = java.nio.ByteBuffer.wrap(bytes).asIntBuffer()
                val starts = IntArray(n + 1).also { ints.get(it) }
                val ranks = IntArray(n).also { ints.get(it) }
                RareWords(codes, data, starts, ranks, firstRank)
            }
        }.getOrNull()

        /** Растянутое междометие из субтитров: «а-а-а», «aaaa», «нееет». */
        fun looksLikeNoise(w: String): Boolean {
            var run = 1
            for (i in 1 until w.length) {
                run = if (w[i] == w[i - 1]) run + 1 else 1
                if (run >= 3) return true
            }
            val parts = w.split('-')
            return parts.size >= 3 && parts.distinct().size == 1
        }

        /** Строки «слово место36» (dict/<code>_more.txt). */
        fun parse(lines: List<String>): List<Pair<String, Int>> = lines.mapNotNull { l ->
            val sp = l.indexOf(' ')
            if (sp <= 0) null else l.substring(0, sp) to (l.substring(sp + 1).trim().toIntOrNull(36) ?: return@mapNotNull null)
        }
    }

    /** Сравнение слова номер n (в порядке сортировки) с w. */
    private fun compareAt(n: Int, w: String): Int {
        val s = starts[n]
        val len = starts[n + 1] - s
        val m = min(len, w.length)
        for (i in 0 until m) {
            val c = codes[w[i]] ?: return -1
            val d = (data[s + i].toInt() and 0xFF) - c
            if (d != 0) return d
        }
        return len - w.length
    }

    /** Самые частые продолжения префикса (слово, место); мусор вроде «а-а-а-а» не предлагается. */
    fun completions(prefix: String, limit: Int, maxRareRank: Int = Int.MAX_VALUE): List<Pair<String, Int>> {
        val p = ByteArray(prefix.length) { i -> (codes[prefix[i]] ?: return emptyList()).toByte() }
        fun below(n: Int): Boolean {
            val s = starts[n]
            val len = starts[n + 1] - s
            for (i in 0 until min(len, p.size)) {
                val d = (data[s + i].toInt() and 0xFF) - (p[i].toInt() and 0xFF)
                if (d != 0) return d < 0
            }
            return len < p.size
        }
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (below(mid)) lo = mid + 1 else hi = mid
        }
        fun hasPrefix(n: Int): Boolean {
            val s = starts[n]
            if (starts[n + 1] - s < p.size) return false
            for (i in p.indices) if (data[s + i] != p[i]) return false
            return true
        }
        val top = java.util.PriorityQueue<Int>(compareByDescending { ranks[it] })
        val keep = limit * 3 // запас: часть лучших может оказаться мусором
        var n = lo
        while (n < size && hasPrefix(n)) {
            if (starts[n + 1] - starts[n] > p.size && ranks[n] <= maxRareRank) {
                top += n
                if (top.size > keep) top.poll()
            }
            n++
        }
        val letters = CharArray(codes.size + 1)
        for ((c, i) in codes) letters[i] = c
        return top.sortedBy { ranks[it] }.map { i ->
            val sb = StringBuilder()
            for (k in starts[i] until starts[i + 1]) sb.append(letters[data[k].toInt() and 0xFF])
            sb.toString() to firstRank + ranks[i]
        }.filter { !looksLikeNoise(it.first) }.take(limit)
    }

    /** До [limit] самых частых чистых редких слов (без шума) — для префиксного дерева свайпа. */
    internal fun topCleanWords(limit: Int): List<Pair<String, Int>> {
        if (size == 0 || limit <= 0) return emptyList()
        val letters = CharArray(codes.size + 1)
        for ((c, i) in codes) letters[i] = c
        val out = ArrayList<Pair<String, Int>>(min(size, limit))
        val buf = CharArray(64)
        for (i in 0 until size) {
            val r = ranks[i]
            if (r >= limit) continue
            val s = starts[i]
            val len = starts[i + 1] - s
            if (len < 2 || len > buf.size) continue
            for (k in 0 until len) buf[k] = letters[data[s + k].toInt() and 0xFF]
            val w = String(buf, 0, len)
            if (!looksLikeNoise(w)) out.add(w to (firstRank + r))
        }
        return out
    }

    // Group packed entries by first and last letter. The index holds only
    // integer offsets, never a second copy of the dictionary or a second trie.
    internal inner class Edges(main: List<String>) {
        private val latinMode = main.take(200).count { w -> w.isNotEmpty() && w[0] in 'a'..'z' } >
            main.take(200).count { w -> w.isNotEmpty() && (w[0] in 'а'..'я' || w[0] == 'ё') }
        private val alphaSize = if (latinMode) 27 else 33
        // Count letter triples including the word ending. A spelling
        // with ordinary triples is too plausible to change to a rare form.
        private val triples = ByteArray(alphaSize * alphaSize * alphaSize)

        internal fun support(word: String, train: Boolean = false): Int {
            var code = 0
            var lowest = 3
            val endSym = alphaSize - 1
            for (i in 0..word.length) {
                val c = if (i == word.length) endSym else {
                    val ch = word[i]
                    if (latinMode) {
                        if (ch in 'a'..'z') ch - 'a' else return 2
                    } else {
                        when (ch) {
                            'ё' -> 'е' - 'а'
                            in 'а'..'я' -> ch - 'а'
                            else -> return 2
                        }
                    }
                }
                code = (code % (alphaSize * alphaSize)) * alphaSize + c
                if (i < 2) continue
                val count = triples[code].toInt()
                if (train && count < 3) triples[code]++
                if (count < lowest) lowest = count
            }
            return lowest
        }

        private val width = codes.size + 1
        val alphabet = CharArray(width).also { out -> for ((c, i) in codes) out[i] = c }
        private val offsets = IntArray(width * width + 1)
        private val words = IntArray(size)

        init {
            for (word in main) support(word, train = true)
            for (i in 0 until size) offsets[group(i) + 1]++
            for (i in 1 until offsets.size) offsets[i] += offsets[i - 1]
            val cursor = offsets.copyOf()
            for (i in 0 until size) words[cursor[group(i)]++] = i
        }

        private fun group(i: Int): Int {
            val a = starts[i]
            val b = starts[i + 1]
            if (a == b) return 0
            return code(a) * width + code(b - 1)
        }

        fun code(pos: Int): Int = data[pos].toInt() and 255
        private fun letter(pos: Int) = alphabet[code(pos)]
        private fun codeOf(c: Char) = codes[c] ?: 0
        fun start(first: Int, last: Int) = offsets[first * width + last]
        fun end(first: Int, last: Int) = offsets[first * width + last + 1]
        fun from(index: Int) = starts[words[index]]
        fun until(index: Int) = starts[words[index] + 1]
        fun rank(index: Int) = firstRank + ranks[words[index]]
        fun uniqueEdit(
            typed: String, frequent: String?, neighbor: (Int, Char) -> Boolean
        ): String? {
            val n = typed.length
            if (n !in 6..20) return null
            val first = codeOf(typed.first())
            val last = codeOf(typed.last())
            val seen = support(typed)
            if (first == 0 || last == 0 || seen > 1) return null
            // A substitution at the centre of a key needs stronger evidence
            // than a swap. Check ambiguity across both dictionary tiers.
            val allowSub = n >= 7 && seen == 0
            val allowExtra = n >= 8 && seen == 0
            var main: String? = null
            if (allowSub && frequent != null && frequent.length == n) {
                val j = typed.indices.firstOrNull { typed[it] != frequent[it] } ?: return null
                if (j in 1 until n - 1 && typed.regionMatches(j + 1, frequent, j + 1, n - j - 1) &&
                    neighbor(j, frequent[j])) main = frequent
            }
            var found = -1
            for (i in start(first, last) until end(first, last)) {
                val at = from(i)
                val size = until(i) - at
                if (size != n && size != n + 1 && (!allowExtra || size != n - 1)) continue
                var j = 1
                val limit = min(n, size)
                while (j < limit && typed[j] == letter(at + j)) j++
                if (j == n && size == n) continue
                if (size == n) {
                    if (j + 1 >= n) continue
                    if (typed[j] == letter(at + j + 1) && typed[j + 1] == letter(at + j)) {
                        j += 2
                    } else {
                        if (!allowSub) continue
                        val mismatch = j++
                        while (j < n && typed[j] == letter(at + j)) j++
                        if (j != n || !neighbor(mismatch, letter(at + mismatch))) continue
                        if (frequent != null) return null
                    }
                    while (j < n && typed[j] == letter(at + j)) j++
                    if (j != n) continue
                } else if (size == n + 1) {
                    while (j < n && typed[j] == letter(at + j + 1)) j++
                    if (j != n) continue
                } else {
                    // size == n - 1: единственная лишняя внутренняя буква (при невозможном триграме seen == 0)
                    if (j !in 1 until n - 1) continue
                    var k = j + 1
                    while (k < n && typed[k] == letter(at + k - 1)) k++
                    if (k != n) continue
                    if (frequent != null) return null
                }
                if (found >= 0 || main != null) return null
                found = i
            }
            if (found < 0) return main?.takeIf { support(it) >= 3 }
            val winner = word(found)
            if (winner.length > n && (n < 7 || winner.endsWith("ться") && typed.endsWith("тся"))) return null
            return winner.takeIf { support(it) >= 3 }
        }

        /** Есть ли в редком словаре слово на расстоянии 1 соседней клавиши (защита от ложных 2-edit / фонетических правок). */
        fun hasAdjacentNeighbor(typed: String, isAdjacent: (Char, Char) -> Boolean): Boolean {
            val n = typed.length
            if (n < 5) return false
            val first = codeOf(typed.first())
            val last = codeOf(typed.last())
            if (first == 0 || last == 0) return false
            for (i in start(first, last) until end(first, last)) {
                val at = from(i)
                if (until(i) - at != n) continue
                var mismatch = -1
                var j = 1
                while (j < n - 1) {
                    if (typed[j] != letter(at + j)) {
                        if (mismatch >= 0) { mismatch = -2; break }
                        mismatch = j
                    }
                    j++
                }
                if (mismatch >= 1 && isAdjacent(typed[mismatch], letter(at + mismatch))) return true
            }
            return false
        }

        /**
         * Поиск единственной строгой орфографической правки удвоенной буквы в редком словаре (len 7..22).
         * Фонетические замены редкое→редкое не делаем, чтобы не ломать редкие имена и формы.
         */
        fun uniqueSpellingEdit(
            typed: String,
            maxRareRank: Int
        ): String? {
            val n = typed.length
            if (n !in 7..22) return null
            val first = codeOf(typed.first())
            val last = codeOf(typed.last())
            if (first == 0 || last == 0) return null
            var found = -1
            for (i in start(first, last) until end(first, last)) {
                if (ranks[words[i]] >= maxRareRank) continue
                val at = from(i)
                val sz = until(i) - at
                val diff = sz - n
                if (diff != 1 && diff != -1) continue
                var j = 1
                val minLen = min(n, sz)
                while (j < minLen && typed[j] == letter(at + j)) j++
                var ok = false
                if (diff == 1) {
                    val insCh = letter(at + j)
                    val isDouble = (j > 0 && letter(at + j - 1) == insCh) || (j + 1 < sz && letter(at + j + 1) == insCh)
                    if (isDouble) {
                        var k = j
                        while (k < n && typed[k] == letter(at + k + 1)) k++
                        if (k == n) ok = true
                    }
                } else {
                    val delCh = typed[j]
                    val isSpellingDouble = if (latinMode) delCh in "clmnprsfbgd" else delCh in "нслмпкфрбгжз"
                    val isDouble = n >= 8 && isSpellingDouble && j in 1..(n - 3) && typed[j] == typed[j + 1]
                    if (isDouble) {
                        var k = j + 1
                        while (k < n && typed[k] == letter(at + k - 1)) k++
                        if (k == n) ok = true
                    }
                }
                if (!ok) continue
                if (found >= 0) return null
                found = i
            }
            if (found < 0) return null
            val winner = word(found)
            if (!latinMode && (winner.endsWith("ться") || winner.endsWith("тся") ||
                    (winner.endsWith("нно") && typed.endsWith("но")) ||
                    (winner.endsWith("нна") && typed.endsWith("на")) ||
                    (winner.endsWith("нны") && typed.endsWith("ны")))) return null
            return winner.takeIf { !looksLikeNoise(it) && support(it) >= 3 }
        }

        fun word(index: Int): String {
            val a = from(index)
            return String(CharArray(until(index) - a) { letter(a + it) })
        }
    }

    // Built on the dictionary loader. A space press never waits for indexing.
    @Volatile internal var edges: Edges? = null
        private set
    internal fun prepareEdges(main: List<String>) {
        if (edges == null) edges = Edges(main)
    }

    /** Единственная внутренняя перестановка двух соседних букв (сохраняя первую букву), дающая редкое слово. */
    internal fun uniqueSwap(typed: String, maxRareRank: Int = 140_000): String? {
        val n = typed.length
        if (n !in 7..22) return null
        val edgeIdx = edges
        if (edgeIdx != null && edgeIdx.support(typed) > 1) return null
        val chars = typed.toCharArray()
        var found: String? = null
        // i >= 1: никогда не меняем первую букву (защита от «нагаром»→«ангаром», «астанинского»→«сатанинского»)
        for (i in 1 until n - 1) {
            if (chars[i] == chars[i + 1]) continue
            val t = chars[i]; chars[i] = chars[i + 1]; chars[i + 1] = t
            val candidate = String(chars)
            chars[i + 1] = chars[i]; chars[i] = t
            val r = rankOf(candidate)
            if (r >= 0 && r - firstRank < maxRareRank && !looksLikeNoise(candidate)) {
                if (found != null && found != candidate) return null
                found = candidate
            }
        }
        return found?.takeIf { edgeIdx == null || edgeIdx.support(it) >= 3 }
    }

    /** Место слова в частотном списке языка или -1. */
    fun rankOf(w: String): Int {
        var lo = 0
        var hi = size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = compareAt(mid, w)
            when {
                c < 0 -> lo = mid + 1
                c > 0 -> hi = mid - 1
                else -> return firstRank + ranks[mid]
            }
        }
        return -1
    }
}

/**
 * Встроенные пары и тройки отсортированы по контексту в UTF-8. Ищем строку прямо
 * в отображённом файле APK. Разбираем только её, не создавая словарь из сотен
 * тысяч строк во время запуска клавиатуры. Порядок файлов проверяет BigramModelTest.
 */
class BigramModel(private val data: java.nio.ByteBuffer, private val triples: Boolean = false) {
    internal class Row(val words: List<String>, private val weights: ByteArray) {
        fun cost(w: String): Float {
            val index = words.indexOf(w)
            return if (index < 0) -1f else weights[index] / 2f
        }
    }

    // При ранжировании десятков вариантов запрашивается всё время одна строка.
    // Кэшируем только строки из модели, без неизвестных слов пользователя.
    private val cache = object : LinkedHashMap<String, Row>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Row>?) = size > 96
    }

    internal fun row(prev: String): Row? {
        synchronized(cache) { cache[prev] }?.let { return it }
        if (prev.isEmpty() || ' ' in prev || triples != ('|' in prev)) return null
        val key = ((if (triples) prev.replace('|', ' ') else prev) + " ").toByteArray()
        var lo = 0
        var hi = data.limit()
        // Границы всегда указывают на начало строки либо конец файла.
        while (lo < hi) {
            var start = (lo + hi) ushr 1
            while (start > lo && data.get(start - 1) != LF) start--
            var i = 0
            while (i < key.size && start + i < hi && data.get(start + i) == key[i]) i++
            if (i < key.size && start + i < hi &&
                (data.get(start + i).toInt() and 255) > (key[i].toInt() and 255)
            ) {
                hi = start
                continue
            }
            var end = start + i
            while (end < hi && data.get(end) != LF) end++
            if (i == key.size) {
                val bytes = ByteArray(end - start - i)
                data.duplicate().apply { position(start + i) }.get(bytes)
                val entries = bytes.toString(Charsets.UTF_8).trimEnd().split(' ')
                val words = ArrayList<String>(entries.size)
                val weights = ByteArray(entries.size)
                for ((j, entry) in entries.withIndex()) {
                    val slash = entry.lastIndexOf('/')
                    if (slash < 1) return null
                    words.add(entry.substring(0, slash))
                    weights[j] = (entry.substring(slash + 1).toIntOrNull() ?: 40).toByte()
                }
                val result = Row(words, weights)
                synchronized(cache) { cache[prev] = result }
                return result
            }
            lo = end + 1
        }
        return null
    }

    /** -ln P(w | prev) или отрицательное, если такой пары в модели нет. */
    fun cost(prev: String, w: String): Float = row(prev)?.cost(w) ?: -1f

    fun known(prev: String): Boolean = row(prev) != null
    fun next(prev: String): List<String> = row(prev)?.words.orEmpty()

    private companion object {
        const val LF: Byte = 10
    }
}

/** Сворачивает диакритику в базовую букву (румынские ă â î ș/ş ț/ţ, латиница, ё→е; кириллические й/ї не трогает). */
internal fun foldChar(c: Char): Char = when (c) {
    'ё' -> 'е'
    'ă', 'â', 'á', 'à', 'ä', 'ã', 'å', 'ā', 'ą' -> 'a'
    'ć', 'č', 'ç', 'ĉ', 'ċ' -> 'c'
    'ď', 'đ' -> 'd'
    'é', 'è', 'ê', 'ë', 'ě', 'ę', 'ē', 'ė' -> 'e'
    'ğ', 'ĝ', 'ģ', 'ġ' -> 'g'
    'î', 'í', 'ì', 'ï', 'ī', 'į', 'ı' -> 'i'
    'ĺ', 'ľ', 'ļ', 'ł' -> 'l'
    'ń', 'ň', 'ñ', 'ņ' -> 'n'
    'ó', 'ò', 'ô', 'ö', 'õ', 'ő', 'ō', 'ø' -> 'o'
    'ŕ', 'ř', 'ŗ' -> 'r'
    'ș', 'ş', 'ś', 'š', 'ŝ' -> 's'
    'ț', 'ţ', 'ť' -> 't'
    'ú', 'ù', 'û', 'ü', 'ů', 'ű', 'ū', 'ų', 'ŭ' -> 'u'
    'ý', 'ÿ', 'ŷ' -> 'y'
    'ź', 'ż', 'ž' -> 'z'
    else -> when {
        c.code < 0xC0 -> c
        c in '\u0400'..'\u04FF' -> c
        else -> {
            val d = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD)
            d.firstOrNull() ?: c
        }
    }
}

internal fun foldWord(s: String): String {
    var sb: StringBuilder? = null
    for (i in s.indices) {
        val c = s[i]
        val f = foldChar(c)
        if (f != c) {
            if (sb == null) sb = StringBuilder(s.length).apply { append(s, 0, i) }
            sb.append(f)
        } else sb?.append(c)
    }
    return sb?.toString() ?: s
}

/** Проверяет, подходит ли [candidate] под [typed]: явно введённая диакритика должна совпасть точно, обычная буква — с любой диакритикой. */
internal fun matchesTypedPrefix(candidate: String, typed: String, offset: Int = 0): Boolean {
    if (candidate.length - offset < typed.length) return false
    for (i in typed.indices) {
        val tc = typed[i]
        val cc = candidate[offset + i]
        if (tc == cc) continue
        if (foldChar(tc) != tc) return false
        if (foldChar(cc) != tc) return false
    }
    return true
}

/** Словарь одного языка: слова по убыванию частоты, редкие формы и частые ошибки написания. */
class LangDict(words: List<String>, rare: RareWords? = null, typos: Map<String, String> = emptyMap()) {
    /** Дочитываются после частых слов: подсказки работают сразу, не дожидаясь их. */
    @Volatile var rare: RareWords? = rare
    @Volatile var typos: Map<String, String> = typos
    @Volatile var bigrams: BigramModel? = null
    /** Тройки слов: контекст «слово|слово» → следующие (только там, где они меняют выбор пары). */
    @Volatile var trigrams: BigramModel? = null
    /** Слова, которые пишутся с заглавной: имена, города. */
    @Volatile var names: Set<String> = emptySet()
    /** «Мой словарь»: слово в нижнем регистре → как его записал пользователь («анна» → «Анна»). */
    @Volatile var mine: Map<String, String> = emptyMap()
    val words: Array<String> = words.toTypedArray()
    val rank: HashMap<String, Int> = HashMap<String, Int>(words.size * 2).also { m -> words.forEachIndexed { i, w -> m.putIfAbsent(w, i) } }
    /** По алфавиту — для поиска продолжений по префиксу. */
    val sorted: Array<String> = this.words.copyOf().also { it.sort() }
    /** Индексы слов с диакритикой по их свёрнутой (без диакритики) форме — для подсказок вроде sa→să, stii→știi. */
    private val foldedVariants: HashMap<String, IntArray>
    private val foldedKeys: Array<String>
    private val foldedIdx: IntArray
    /** Индексы слов с дефисом по их слитной форме («изза» → «из-за», «коечто» → «кое-что»). */
    private val hyphenVariants: HashMap<String, IntArray>
    private val hyphenKeys: Array<String>
    private val hyphenIdx: IntArray

    init {
        val varMap = HashMap<String, ArrayList<Int>>()
        val pairs = ArrayList<Pair<String, Int>>()
        val hyphMap = HashMap<String, ArrayList<Int>>()
        val hyphPairs = ArrayList<Pair<String, Int>>()
        for (i in this.words.indices) {
            val w = this.words[i]
            val f = foldWord(w)
            if (f != w) {
                varMap.getOrPut(f) { ArrayList(2) }.add(i)
                pairs += f to i
            }
            if (i < HYPHEN_INDEX_WORDS && '-' in w && !w.startsWith('-') && !w.endsWith('-') && !RareWords.looksLikeNoise(w)) {
                val parts = w.split('-')
                if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].length >= 2 &&
                    parts[0] != parts[1] && !(parts[0].length == 1 && parts[1].length <= 2) &&
                    parts[0].all(Char::isLetter) && parts[1].all(Char::isLetter)
                ) {
                    val joined = parts[0] + parts[1]
                    if (joined.length >= 4) {
                        hyphMap.getOrPut(joined) { ArrayList(1) }.add(i)
                        hyphPairs += joined to i
                    }
                }
            }
        }
        foldedVariants = HashMap<String, IntArray>(varMap.size * 2).also { m ->
            for ((k, list) in varMap) m[k] = list.toIntArray()
        }
        pairs.sortBy { it.first }
        foldedKeys = Array(pairs.size) { pairs[it].first }
        foldedIdx = IntArray(pairs.size) { pairs[it].second }
        hyphenVariants = HashMap<String, IntArray>(hyphMap.size * 2).also { m ->
            for ((k, list) in hyphMap) m[k] = list.toIntArray()
        }
        hyphPairs.sortBy { it.first }
        hyphenKeys = Array(hyphPairs.size) { hyphPairs[it].first }
        hyphenIdx = IntArray(hyphPairs.size) { hyphPairs[it].second }
    }

    /** Индексы слов с диакритикой, которые сворачиваются в [plain] (по убыванию частоты). */
    fun diacriticMatches(plain: String): IntArray = foldedVariants[plain] ?: EMPTY_INT_ARRAY

    /** Индексы слов с дефисом из основного словаря, совпадающих с [joined] без дефиса (по убыванию частоты). */
    fun hyphenMatches(joined: String): IntArray = hyphenVariants[joined] ?: EMPTY_INT_ARRAY

    /** До [limit] самых частых дефисных слов, чья слитная форма начинается с [typed] (для префиксов вроде «изз» → «из-за»). */
    internal fun hyphenCompletionRanks(typed: String, limit: Int): IntArray {
        if (hyphenKeys.isEmpty() || typed.isEmpty() || limit <= 0) return EMPTY_INT_ARRAY
        var lo = 0
        var hi = hyphenKeys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (hyphenKeys[mid] < typed) lo = mid + 1 else hi = mid
        }
        if (lo == hyphenKeys.size || !hyphenKeys[lo].startsWith(typed)) return EMPTY_INT_ARRAY
        val top = IntArray(min(limit, hyphenKeys.size - lo))
        var count = 0
        var i = lo
        while (i < hyphenKeys.size && hyphenKeys[i].startsWith(typed)) {
            val r = hyphenIdx[i++]
            if (count == top.size && r >= top.last()) continue
            if (words[r] == typed) continue
            var pos = min(count, top.lastIndex)
            while (pos > 0 && top[pos - 1] > r) {
                top[pos] = top[pos - 1]
                pos--
            }
            top[pos] = r
            if (count < top.size) count++
        }
        return if (count == top.size) top else top.copyOf(count)
    }

    // В кэш попадают только индексы слов из этого словаря. Контекст, регистр и личные
    // частоты применяются заново при каждом запросе, в том числе после обучения.
    private data class Prefix(val typed: String, val folded: Boolean, val limit: Int)
    private val frequent = object : LinkedHashMap<Prefix, IntArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Prefix, IntArray>?) = size > 192
    }

    /** Первые [limit] мест по частоте. Возвращаемый массив может быть общим, менять его нельзя. */
    internal fun completionRanks(typed: String, limit: Int, folded: Boolean = false): IntArray {
        val keys = if (folded) foldedKeys else sorted
        if (keys.isEmpty() || typed.isEmpty() || limit <= 0) return EMPTY_INT_ARRAY
        val key = if (typed.length <= 2 && limit <= 128) Prefix(typed, folded, limit) else null
        if (key != null) synchronized(frequent) { frequent[key] }?.let { return it }
        val prefix = if (folded) foldWord(typed) else typed
        var lo = 0
        var hi = keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[mid] < prefix) lo = mid + 1 else hi = mid
        }
        if (lo == keys.size || !keys[lo].startsWith(prefix)) return EMPTY_INT_ARRAY
        // Тысячи слов на одну букву. Храним только лучшие места, без Pair на каждое
        // совпадение и без полной сортировки. Вставки сдвигают короткий участок массива.
        val top = IntArray(min(limit, keys.size - lo))
        var count = 0
        var i = lo
        while (i < keys.size && keys[i].startsWith(prefix)) {
            val index = i++
            val r = if (folded) foldedIdx[index] else rank.getValue(keys[index])
            if (count == top.size && r >= top.last()) continue
            if (words[r] == typed || (folded && !matchesTypedPrefix(words[r], typed))) continue
            var pos = min(count, top.lastIndex)
            while (pos > 0 && top[pos - 1] > r) {
                top[pos] = top[pos - 1]
                pos--
            }
            top[pos] = r
            if (count < top.size) count++
        }
        val result = if (count == top.size) top else top.copyOf(count)
        if (key != null && count > 0) synchronized(frequent) { frequent[key] = result }
        return result
    }
    /**
     * Индекс опечаток SymSpell («симметричное удаление»): для 40 000 самых частых слов — хэши самого слова и
     * всех его вариантов без одной буквы. Похожие слова находятся парой десятков двоичных поисков вместо
     * перебора тысяч слов, и опечатка в первой букве ловится так же, как в остальных.
     * Элемент: (хэш << 32) | номер слова, массив отсортирован.
     */
    private val deletes: LongArray = run {
        val n = min(this.words.size, SYMSPELL_WORDS)
        var count = 0
        for (i in 0 until n) if (this.words[i].length <= SYMSPELL_MAX_LEN) count += this.words[i].length + 1
        val out = LongArray(count)
        var k = 0
        for (i in 0 until n) {
            val w = this.words[i]
            if (w.length > SYMSPELL_MAX_LEN) continue
            out[k++] = pack(hashSkipping(w, -1, -1), i)
            for (j in w.indices) out[k++] = pack(hashSkipping(w, j, -1), i)
        }
        out.sort()
        out
    }

    /** Номера слов, похожих на [lower]: совпадают после удаления не более одной буквы с каждой стороны или двух у набранного. */
    fun similar(lower: String, out: MutableSet<Int>) {
        val n = lower.length
        if (n == 0 || n > SYMSPELL_MAX_LEN + 2) return
        lookup(hashSkipping(lower, -1, -1), out)
        for (a in 0 until n) {
            lookup(hashSkipping(lower, a, -1), out)
            // две лишние/ошибочные буквы — только в длинных словах, в коротких слишком много ложных совпадений
            if (n >= 5) for (b in a + 1 until n) lookup(hashSkipping(lower, a, b), out)
        }
    }

    /** Только совпадение и одна лишняя/ошибочная буква с каждой стороны — для вариантов набранного (дёшево). */
    fun similarNear(lower: String, out: MutableSet<Int>) {
        val n = lower.length
        if (n == 0 || n > SYMSPELL_MAX_LEN + 2) return
        lookup(hashSkipping(lower, -1, -1), out)
        for (a in 0 until n) lookup(hashSkipping(lower, a, -1), out)
    }

    /** Хэши слов со свёрнутыми подряд идущими повторами («классный» → «класный», «accommodate» → «acomodate»). */
    private val collapsed: LongArray = run {
        val n = min(this.words.size, SYMSPELL_WORDS)
        var count = 0
        for (i in 0 until n) if (hasAdjacentRepeat(this.words[i])) count++
        val out = LongArray(count)
        var k = 0
        for (i in 0 until n) {
            val w = this.words[i]
            if (hasAdjacentRepeat(w)) out[k++] = pack(hashCollapsed(w), i)
        }
        out.sort()
        out
    }

    /** Поиск слов словаря, совпадающих с [s] после схлопывания всех удвоенных букв. */
    fun lookupCollapsed(s: String, out: MutableSet<Int>) {
        if (s.length < 3 || collapsed.isEmpty()) return
        val hash = hashCollapsed(s)
        val key = hash.toLong() shl 32
        var lo = 0
        var hi = collapsed.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (collapsed[mid] < key) lo = mid + 1 else hi = mid
        }
        while (lo < collapsed.size && (collapsed[lo] ushr 32).toInt() == hash) {
            out += (collapsed[lo] and 0xFFFFFFFFL).toInt()
            lo++
        }
    }

    private fun lookup(hash: Int, out: MutableSet<Int>) {
        val key = hash.toLong() shl 32
        var lo = 0
        var hi = deletes.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (deletes[mid] < key) lo = mid + 1 else hi = mid
        }
        while (lo < deletes.size && (deletes[lo] ushr 32).toInt() == hash) {
            out += (deletes[lo] and 0xFFFFFFFFL).toInt()
            lo++
        }
    }

    val size: Int get() = words.size

    /** Место слова по частоте среди частых и редких; -1 — слова нет. */
    fun rankOf(w: String): Int = rank[w] ?: rare?.rankOf(w) ?: -1

    companion object {
        private val EMPTY_INT_ARRAY = IntArray(0)
        private const val HYPHEN_INDEX_WORDS = 25_000
        private const val SYMSPELL_WORDS = 65_000
        private const val SYMSPELL_MAX_LEN = 22

        private fun pack(hash: Int, index: Int): Long = (hash.toLong() shl 32) or index.toLong()

        private fun hasAdjacentRepeat(s: String): Boolean {
            for (i in 1 until s.length) if (s[i] == s[i - 1]) return true
            return false
        }

        private fun hashCollapsed(s: String): Int {
            var h = 0
            var prev = '\u0000'
            for (i in s.indices) {
                val c = s[i]
                if (c != prev) {
                    h = 31 * h + c.code
                    prev = c
                }
            }
            return h
        }

        /** String.hashCode() строки без символов a и b — без создания самой строки. */
        private fun hashSkipping(s: String, a: Int, b: Int): Int {
            var h = 0
            for (i in s.indices) if (i != a && i != b) h = 31 * h + s[i].code
            return h
        }
    }
}

object Dictionaries {
    private const val DIR = "dicts"
    private const val MORE_VERSION = "v3"

    /** code → "загрузка…" / текст ошибки; готовые словари определяются по файлу. */
    var status by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var version by mutableIntStateOf(0)
        private set
    private val tried = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var bundledList: Set<String>? = null

    fun bundled(context: Context, code: String): Boolean {
        val list = bundledList ?: runCatching { context.assets.list("dict")?.toSet() }.getOrNull().orEmpty().also { bundledList = it }
        return "$code.txt" in list
    }

    fun file(context: Context, code: String) = File(File(context.applicationContext.filesDir, DIR), "$code.txt")

    fun isInstalled(context: Context, code: String) = bundled(context, code) || TypingPacks.installed(context, code) || file(context, code).let { it.exists() && it.length() > 0 }

    fun read(context: Context, code: String): List<String>? = runCatching {
        val f = file(context, code)
        when {
            f.exists() && f.length() > 0 -> f.readLines()
            bundled(context, code) -> context.assets.open("dict/$code.txt").bufferedReader().use { it.readLines() }
            else -> null
        }
    }.getOrNull()

    /** Встроенные в приложение редкие слова языка (dict/<code>_more.txt) — только для ru и en. */
    fun moreMarker(context: Context, code: String) = File(File(context.applicationContext.filesDir, DIR), "${code}_more.$MORE_VERSION")

    fun moreFile(context: Context, code: String) = File(File(context.applicationContext.filesDir, DIR), "${code}_more.txt")

    /** Для румынского приводим устаревшие седиль ş/ţ (U+015F/U+0163) к правильным запятым снизу ș/ț (U+0219/U+021B). */
    internal fun normalizeWord(code: String, w: String): String =
        if (code == "ro" && ('ş' in w || 'ţ' in w)) w.replace('ş', 'ș').replace('ţ', 'ț') else w

    fun readRare(context: Context, code: String): List<Pair<String, Int>>? = runCatching {
        val own = moreFile(context, code)
        val raw = if (own.exists() && own.length() > 0) RareWords.parse(own.readLines())
        else if (!bundled(context, code + "_more")) null
        else RareWords.parse(context.assets.open("dict/${code}_more.txt").bufferedReader().use { it.readLines() })
        if (raw == null || code != "ro") raw
        else raw.map { (w, r) -> normalizeWord(code, w) to r }.distinctBy { it.first }
    }.getOrNull()

    /** Редкие слова: из кэша, а при первом запуске новой версии — из текста, с сохранением в кэш. */
    fun loadRare(context: Context, code: String, firstRank: Int): RareWords? {
        val own = moreFile(context, code)
        val stamp = if (own.exists() && own.length() > 0) own.lastModified()
            else runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        val dir = java.io.File(context.cacheDir, "dict").apply { mkdirs() }
        val cache = java.io.File(dir, "$code-$stamp.bin")
        RareWords.load(cache, firstRank)?.let { return it }
        val rare = readRare(context, code)?.let { RareWords(it, firstRank) } ?: return null
        runCatching {
            dir.listFiles()?.filter { it.name.startsWith("$code-") }?.forEach { it.delete() }
            val tmp = java.io.File(dir, cache.name + ".tmp")
            rare.save(tmp)
            tmp.renameTo(cache)
        }
        return rare
    }

    private fun model(context: Context, code: String, triples: Boolean): BigramModel? = runCatching {
        if (!bundled(context, code)) return null
        val path = "dict/$code.txt"
        val data = try {
            context.assets.openFd(path).use { fd ->
                java.io.FileInputStream(fd.fileDescriptor).use { stream ->
                    stream.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
                }
            }
        } catch (_: java.io.IOException) {
            // Отдельные сборщики сжимают txt независимо от noCompress.
            context.assets.open(path).use { java.nio.ByteBuffer.wrap(it.readBytes()) }
        }
        BigramModel(data, triples)
    }.getOrNull()

    fun readBigrams(context: Context, code: String) = model(context, "${code}_bi", triples = false)
    fun readTrigrams(context: Context, code: String) = model(context, "${code}_tri", triples = true)

    fun readNames(context: Context, code: String): Set<String> = runCatching {
        if (!bundled(context, code + "_names")) emptySet()
        else context.assets.open("dict/${code}_names.txt").bufferedReader().use { r -> r.readLines().filter { it.isNotBlank() }.toHashSet() }
    }.getOrDefault(emptySet())

    /** Частые ошибки написания «ошибка правильно» (dict/<code>_typos.txt). */
    fun readTypos(context: Context, code: String): Map<String, String> = runCatching {
        if (!bundled(context, code + "_typos")) emptyMap()
        else context.assets.open("dict/${code}_typos.txt").bufferedReader().use { r ->
            r.readLines().mapNotNull { l -> l.split(' ').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        }
    }.getOrDefault(emptyMap())

    /** Fetch a verified package on the IO dispatcher. */
    suspend fun download(context: Context, code: String): Result<Int> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        status = status + (code to "загрузка…")
        val r = runCatching { TypingPacks.install(app, code) }
        status = if (r.isSuccess) status - code else status + (code to (r.exceptionOrNull()?.message ?: "ошибка"))
        withContext(Dispatchers.Main) { version++ }
        if (r.isSuccess) WordPredictorEngine.invalidate(code) else tried.remove(code)
        r
    }

    /** Один раз за запуск: если словаря языка нет — скачать в фоне. */
    fun ensureAsync(context: Context, lang: KeyboardLanguage) {
        val code = lang.dict ?: return
        val prefs = KeyboardPrefs.current(context)
        if (!prefs.dictAutoDownload || prefs.incognito || code !in TypingPacks.available ||
            bundled(context, code) || TypingPacks.fresh(context, code) || !tried.add(code)) return
        CoroutineScope(Dispatchers.IO + BackgroundErrors).launch { download(context, code) }
    }

    fun delete(context: Context, code: String) {
        tried.add(code)
        TypingPacks.delete(context, code)
        file(context, code).delete()
        moreFile(context, code).delete()
        moreMarker(context, code).delete()
        version++
        WordPredictorEngine.invalidate(code)
    }
}

/**
 * Системная проверка правописания (TextServicesManager). На большинстве телефонов это проверка Gboard
 * или Samsung — та же модель опечаток и тот же словарь, что у их клавиатур. Слово отправляется на каждое
 * нажатие, ответ приходит за 5–30 мс в своём потоке, так что к пробелу он обычно уже готов.
 */
object SystemSpell {
    class Result(val inDictionary: Boolean, val typo: Boolean, val recommended: Boolean, val suggestions: List<String>) {
        val hasOpinion: Boolean get() = inDictionary || typo
    }

    private val NONE = Result(false, false, false, emptyList())
    private const val ATTRS = SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY or
        SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS

    private val handler: Handler by lazy { Handler(HandlerThread("system-spell").also { it.start() }.looper) }
    private val main: Handler by lazy { Handler(android.os.Looper.getMainLooper()) }
    private val cache = object : LinkedHashMap<String, Result>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Result>?) = size > 500
    }
    private val pending = ConcurrentHashMap<String, Long>()

    // только в потоке handler
    private var session: SpellCheckerSession? = null
    private var sessionLocale = ""
    private val failedAt = HashMap<String, Long>()
    private val queue = ArrayDeque<Pair<Int, String>>()
    private var seq = 0

    /** Пришёл ответ для слова — вызывается в главном потоке. */
    @Volatile var onResult: ((String) -> Unit)? = null

    private fun key(locale: String, word: String) = "$locale|$word"

    fun cached(lang: KeyboardLanguage, word: String): Result? =
        synchronized(cache) { cache[key(lang.locale, word)] }?.takeIf { it !== NONE }

    private val debounceToken = Any()
    /** Запрос, отложенный до паузы в наборе: (ключ, задача). */
    private var queued: Pair<String, Runnable>? = null

    /**
     * debounceMs > 0 — отправить, только если за это время не нажали следующую букву: проверка живёт в чужом
     * процессе (Gboard, Samsung), и запрос на каждую букву при быстром наборе грел телефон впустую.
     */
    fun request(context: Context, lang: KeyboardLanguage, word: String, debounceMs: Long = 0L) {
        if (word.length < 2 || word.length > 40 || !word.all(WordPredictorEngine::isWordChar)) return
        val k = key(lang.locale, word)
        if (synchronized(cache) { cache.containsKey(k) }) return
        val now = SystemClock.uptimeMillis()
        val p = pending[k]
        if (p != null && now - p < 1500L) return
        pending[k] = now
        val app = context.applicationContext
        lateinit var task: Runnable
        task = Runnable {
            if (debounceMs > 0L) synchronized(debounceToken) {
                // flush мог уже поставить тот же Runnable в начало очереди,
                // пока обработчик доставал его по таймеру.
                if (queued?.second !== task) return@Runnable
                queued = null
            }
            runCatching { send(app, lang.locale, word, k) }.onFailure { finish(k, null) }
        }
        if (debounceMs <= 0L) {
            handler.post(task)
            return
        }
        synchronized(debounceToken) {
            // прошлая буква ещё не ушла в проверку — она уже не нужна
            queued?.let { (oldKey, oldTask) ->
                handler.removeCallbacks(oldTask, debounceToken)
                if (oldKey != k) pending.remove(oldKey)
            }
            queued = k to task
            handler.postAtTime(task, debounceToken, SystemClock.uptimeMillis() + debounceMs)
        }
    }

    /** При касании разделителя даём проверке время до отпускания клавиши. */
    fun flush(lang: KeyboardLanguage, word: String) {
        synchronized(debounceToken) {
            val (k, task) = queued ?: return
            if (k != key(lang.locale, word)) return
            handler.removeCallbacks(task, debounceToken)
            handler.postAtFrontOfQueue(task)
        }
    }

    fun close() = handler.post {
        runCatching { session?.close() }
        session = null
        sessionLocale = ""
        while (queue.isNotEmpty()) finish(queue.removeFirst().second, null)
    }

    /** Название включённой проверки правописания (Android 12+), null — неизвестно или выключена. */
    fun currentName(context: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT < 31) return null
        val tsm = context.getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE) as? TextServicesManager ?: return null
        if (!tsm.isSpellCheckerEnabled) return null
        tsm.currentSpellCheckerInfo?.loadLabel(context.packageManager)?.toString()
    }.getOrNull()

    /** Системный экран «Проверка правописания»; если прошивка его не даёт — «Язык и ввод». */
    fun openSettings(context: Context) {
        val tries = listOf(
            android.content.Intent().setClassName("com.android.settings", "com.android.settings.Settings\$SpellCheckersSettingsActivity"),
            android.content.Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS),
            android.content.Intent(android.provider.Settings.ACTION_SETTINGS)
        )
        for (i in tries) {
            if (runCatching { context.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }

    private fun finish(k: String, r: Result?) {
        synchronized(cache) { cache[k] = r ?: NONE }
        pending.remove(k)
        if (r != null && r.hasOpinion) {
            val word = k.substringAfter('|')
            main.post { onResult?.invoke(word) }
        }
    }

    private fun sessionFor(app: Context, locale: String): SpellCheckerSession? {
        session?.let { if (sessionLocale == locale) return it }
        runCatching { session?.close() }
        session = null
        sessionLocale = ""
        failedAt[locale]?.let { if (SystemClock.uptimeMillis() - it < 30_000L) return null }
        val tsm = app.getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE) as? TextServicesManager ?: return null
        val loc = Locale.forLanguageTag(locale)
        val s = runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                val params = SpellCheckerSession.SpellCheckerSessionParams.Builder()
                    .setLocale(loc)
                    .setShouldReferToSpellCheckerLanguageSettings(false)
                    .setSupportedAttributes(ATTRS)
                    .build()
                tsm.newSpellCheckerSession(params, { handler.post(it) }, listener)
            } else {
                // ответы придут в поток, где создана сессия, — то есть сюда
                @Suppress("DEPRECATION")
                tsm.newSpellCheckerSession(null, loc, listener, false)
            }
        }.getOrNull()
        if (s == null) failedAt[locale] = SystemClock.uptimeMillis() else failedAt.remove(locale)
        session = s
        sessionLocale = if (s != null) locale else ""
        return s
    }

    private fun send(app: Context, locale: String, word: String, k: String) {
        val s = sessionFor(app, locale)
        if (s == null) {
            finish(k, null)
            return
        }
        val id = ++seq
        queue.addLast(id to k)
        // ответы потерялись (сервис перезапустился) — не копим очередь
        while (queue.size > 16) finish(queue.removeFirst().second, null)
        runCatching { s.getSentenceSuggestions(arrayOf(TextInfo(word, id, id)), 5) }.onFailure {
            queue.removeAll { it.first == id }
            finish(k, null)
        }
    }

    private fun deliver(info: SuggestionsInfo?) {
        if (queue.isEmpty()) return
        val idx = info?.let { i -> queue.indexOfFirst { it.first == i.sequence } }?.takeIf { it >= 0 } ?: 0
        // всё, что было до этого ответа, уже не придёт
        repeat(idx) { finish(queue.removeFirst().second, null) }
        val k = queue.removeFirst().second
        if (info == null) {
            finish(k, null)
            return
        }
        val a = info.suggestionsAttributes
        val word = k.substringAfter('|')
        val list = (0 until max(0, info.suggestionsCount))
            .mapNotNull { info.getSuggestionAt(it)?.trim() }
            .filter { it.isNotEmpty() && it != word }
            .distinct()
        finish(
            k, Result(
                inDictionary = a and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY != 0,
                typo = a and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO != 0,
                recommended = a and SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS != 0,
                suggestions = list
            )
        )
    }

    private val listener = object : SpellCheckerSession.SpellCheckerSessionListener {
        // ответы приходят в фоновом потоке: исключение здесь уронило бы всю клавиатуру
        override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) {
            runCatching { results?.forEach { deliver(it) } }
        }

        override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
            runCatching { sentences(results) }
        }

        private fun sentences(results: Array<out SentenceSuggestionsInfo>?) {
            // пустой ответ — тоже ответ, иначе пробел ждал бы его до таймаута
            if (results.isNullOrEmpty()) return deliver(null)
            for (s in results) {
                if (s == null || s.suggestionsCount <= 0) {
                    deliver(null)
                    continue
                }
                // отправляем по одному слову, поэтому берём часть, покрывающую слово с начала (или первую)
                val i = (0 until s.suggestionsCount).firstOrNull { s.getOffsetAt(it) == 0 } ?: 0
                deliver(s.getSuggestionsInfoAt(i))
            }
        }
    }
}
