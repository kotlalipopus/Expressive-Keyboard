package com.expressive.keyboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.dp
import java.util.BitSet
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// ============================================================================
// 14. ПЕЧАТЬ БЕЗ ОТРЫВА ПАЛЬЦА (GLIDE / SWIPE TYPING)
// Палец ведётся от буквы к букве, по отпусканию траектория сравнивается
// с «идеальными» ломаными слов словаря (форма + проход рядом с каждой буквой
// + частотность). Лучшее слово вставляется, ещё два — в строку подсказок.
// ============================================================================

@Stable
class GlideController {
    private val keys = HashMap<String, CoordsHolder>()
    private var lastPitchKeys: Map<Char, Offset> = emptyMap()
    private var lastPitchWidth = 0f
    private var lastPitch = 0f to 0f
    /** След пальца в координатах слоя клавиатуры; читается только при отрисовке. */
    val trail = mutableStateListOf<Offset>()
    /** Временные метки (мс) точек следа — для нейросетевого декодера свайпа. */
    val trailTimes = ArrayList<Double>(128)

    fun register(label: String, holder: CoordsHolder) {
        keys[label] = holder
    }

    fun unregister(label: String, holder: CoordsHolder) {
        if (keys[label] === holder) keys.remove(label)
    }

    // Compare the measured key centers so floating, split and animated layouts
    // recalculate the pitch only while their geometry is changing.
    internal fun pitch(centers: Map<Char, Offset>, keyWidth: Float): Pair<Float, Float> {
        if (lastPitchWidth != keyWidth || lastPitchKeys != centers) {
            lastPitch = GlideDecoder.pitch(centers, keyWidth)
            lastPitchKeys = centers
            lastPitchWidth = keyWidth
        }
        return lastPitch
    }

    /** Центры буквенных клавиш и типичная ширина клавиши. */
    fun snapshot(layer: LayoutCoordinates): Pair<Map<Char, Offset>, Float>? {
        if (!layer.isAttached) return null
        val map = HashMap<Char, Offset>()
        val widths = ArrayList<Int>()
        for ((label, h) in keys) {
            val c = h.coords ?: continue
            if (label.length != 1 || !label[0].isLetter()) continue
            val p = layer.safePositionOf(c) ?: continue
            map[label[0]] = Offset(p.x + c.size.width / 2f, p.y + c.size.height / 2f)
            widths += c.size.width
        }
        if (map.size < 10) return null
        widths.sort()
        return map to widths[widths.size / 2].toFloat()
    }
}

/**
 * A short, straight stroke between two neighbouring keys can spell a word.
 * Require both key centres to be unambiguous. Never accept a drift inside
 * a key, a direction reversal, a diagonal flick or an arbitrary letter pair.
 */
internal fun shortGlidePair(
    path: List<Offset>, keys: Map<Char, Offset>, width: Float, length: Float, durationMs: Long
): String? {
    if (path.size < 4 || width <= 0f || durationMs !in 55L..450L) return null
    val start = path.first()
    val end = path.last()
    val delta = end - start
    if (abs(delta.x) < width * 0.72f || abs(delta.y) > width * 0.30f ||
        abs(delta.x) < length * 0.90f) return null
    var a: Char? = null
    var b: Char? = null
    var firstCenter = Offset.Zero
    var lastCenter = Offset.Zero
    for ((letter, center) in keys) {
        if (abs(center.x - start.x) <= width * 0.32f && abs(center.y - start.y) <= width * 0.52f) {
            if (a != null) return null
            a = letter
            firstCenter = center
        }
        if (abs(center.x - end.x) <= width * 0.32f && abs(center.y - end.y) <= width * 0.52f) {
            if (b != null) return null
            b = letter
            lastCenter = center
        }
    }
    if (a == null || b == null || a == b || abs(firstCenter.y - lastCenter.y) > width * 0.20f ||
        abs(firstCenter.x - lastCenter.x) > width * 1.25f) return null
    return "$a$b"
}

/**
 * Росчерк ли это, а не смазанное нажатие. При быстрой печати палец съезжает с клавиши на соседнюю, и такой мазок
 * (п→а→п) распознавался как слово «пап». Для короткого росчерка сверяем обе клавиши со словарём.
 */
internal fun looksLikeGlide(
    path: List<Offset>, keys: Map<Char, Offset>, keyWidth: Float, durationMs: Long,
    acceptShort: ((String) -> Boolean)? = null
): Boolean {
    if (durationMs < 55L || path.size < 2 || keyWidth <= 0f) return false
    val lastIdx = path.lastIndex
    val stride = max(1, lastIdx / 48)
    var totalLen = 0f
    var prevIdx = 0
    var idx = stride
    while (true) {
        val curIdx = if (idx >= lastIdx) lastIdx else idx
        val a = path[prevIdx]
        val b = path[curIdx]
        val dx = b.x - a.x
        val dy = b.y - a.y
        totalLen += sqrt(dx * dx + dy * dy)
        if (curIdx == lastIdx) break
        prevIdx = curIdx
        idx += stride
    }
    // A small excursion that comes back to the original key is a tap.
    // Longer return strokes (e.g. "pop") still go through normal decoding.
    if (totalLen < keyWidth * 1.55f && (path.last() - path.first()).getDistance() < keyWidth * 0.5f) return false
    if (totalLen < keyWidth * 0.95f || (totalLen < keyWidth * 1.10f && durationMs < 70L)) {
        if (acceptShort == null) return false
        val pair = shortGlidePair(path, keys, keyWidth, totalLen, durationMs) ?: return false
        return acceptShort(pair)
    }
    if (durationMs < 65L) return false
    val near = keyWidth * 0.65f
    val near2 = near * near
    var hit = 0
    for (c in keys.values) {
        var close = false
        var pIdx = 0
        var qIdx = stride
        while (true) {
            val cur = if (qIdx >= lastIdx) lastIdx else qIdx
            val a = path[pIdx]
            val b = path[cur]
            val abx = b.x - a.x
            val aby = b.y - a.y
            val len2 = abx * abx + aby * aby
            val t = if (len2 <= 0f) 0f else (((c.x - a.x) * abx + (c.y - a.y) * aby) / len2).coerceIn(0f, 1f)
            val dx = a.x + abx * t - c.x
            val dy = a.y + aby * t - c.y
            if (dx * dx + dy * dy <= near2) {
                close = true
                break
            }
            if (cur == lastIdx) break
            pIdx = cur
            qIdx += stride
        }
        if (close && ++hit >= 3) return true
    }
    return hit >= 2 && totalLen >= keyWidth * 0.95f && durationMs >= 70L
}

// A gesture follows base keys. Preserve the spelling in the returned word.
internal fun isSwipeDecoration(ch: Char): Boolean {
    if (ch.code < 128) return ch == '\'' || ch == '-'
    return when (ch) {
        '’', 'ʼ', '\u200c', '\u200d' -> true
        else -> when (Character.getType(ch)) {
            Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(),
            Character.ENCLOSING_MARK.toInt() -> true
            else -> false
        }
    }
}

private fun String.startKey() = firstOrNull { !isSwipeDecoration(it) } ?: '\u0000'
private fun String.endKey() = lastOrNull { !isSwipeDecoration(it) } ?: '\u0000'

/** Индекс основного словаря. Смена частот не меняет позиции, новые личные слова идут в конце. */
internal class GlideEndpoints(words: List<Pair<String, Float>>) {
    private val size = words.size
    private val starts = HashMap<Char, BitSet>()
    private val ends = HashMap<Char, BitSet>()

    init {
        for (i in words.indices) {
            val word = words[i].first
            starts.getOrPut(word.startKey()) { BitSet(size) }.set(i)
            ends.getOrPut(word.endKey()) { BitSet(size) }.set(i)
            // Для больших алфавитов ограничиваем память и оставляем обычный поиск.
            if (starts.size + ends.size > 160) {
                starts.clear()
                ends.clear()
                break
            }
        }
    }

    // Первый отсев не зависит от того, где закончится росчерк.
    class Start(
        val index: GlideEndpoints, val first: Offset, val keys: Map<Char, Offset>,
        val width: Float, val matches: BitSet
    )

    fun prepare(first: Offset, keys: Map<Char, Offset>, width: Float): Start? {
        if (starts.isEmpty() || keys.isEmpty() || width <= 0f) return null
        val (px, py) = GlideDecoder.pitch(keys, width)
        val origin = Offset(first.x / px, first.y / py)
        val radius = GlideDecoder.P.endRadius
        val matches = BitSet(size)
        for ((ch, bits) in starts) {
            val center = keys[GlideDecoder.resolveKey(ch, keys) ?: continue] ?: continue
            val delta = Offset(center.x / px, center.y / py) - origin
            if (delta.getDistanceSquared() <= radius * radius) matches.or(bits)
        }
        return Start(this, first, keys, width, matches)
    }

    fun candidates(ctx: GlideDecoder.StrokeContext, total: Int, start: Start?): BitSet? {
        if (starts.isEmpty()) return null
        val matching = BitSet(total)
        val ending = BitSet(total)
        if (start?.index === this) matching.or(start.matches)
        else for ((ch, bits) in starts) if (ctx.resolve(ch).nearStart) matching.or(bits)
        for ((ch, bits) in ends) if (ctx.resolve(ch).nearEnd) ending.or(bits)
        matching.and(ending)
        matching.set(size, total)
        return matching
    }
}

/**
 * Распознавание слова по росчерку. Буквы слова по порядку «прикладываются» к траектории (каждая — к ближайшей
 * точке не раньше предыдущей буквы), плюс форма росчерка, его длина, повороты пальца (каждый резкий поворот
 * должен быть у какой-то буквы слова) и частота слова. Расстояния — в шагах клавиш: по горизонтали в ширинах,
 * по вертикали в высотах рядов, поэтому высокие клавиши не «растягивают» промах по вертикали.
 * Числа подобраны на проверке app/src/test (GlideEval).
 */
object GlideDecoder {
    internal object P {
        /** Разброс прохода пальца мимо буквы — в шагах клавиш. */
        @JvmField var sigma = 0.7f
        /** Разброс начала и конца росчерка у первой и последней буквы. */
        @JvmField var endSigma = 0.54f
        @JvmField var lm = 0.65f
        @JvmField var shape = 2.4f
        /** Вес нормализованной формы (не зависит от сдвига/параллакса большого пальца). */
        @JvmField var normShape = 1.35f
        @JvmField var corner = 2.7f
        @JvmField var length = 1.55f
        /** Первая и последняя буквы — не дальше этого от начала и конца росчерка. */
        @JvmField var endRadius = 1.75f
        /** Предел штрафа одной срезанной буквы (Huber-ограничение, чтобы длинные слова не гибли из-за одного угла). */
        @JvmField var maxLetterCost = 4.5f
    }

    private val ALIASES = mapOf(
        'ё' to 'е', 'ъ' to 'ь', 'й' to 'и',
        'ї' to 'и', 'і' to 'и', 'є' to 'е', 'ґ' to 'г', 'ў' to 'у', 'ß' to 's'
    )

    /** Подбирает клавишу для буквы слова: сначала точная клавиша, затем мягкий алиас или базовый символ без диакритики. */
    internal fun resolveKey(ch: Char, keys: Map<Char, Offset>): Char? {
        if (ch in keys) return ch
        ALIASES[ch]?.let { if (it in keys) return it }
        val folded = foldChar(ch)
        return if (folded != ch && folded in keys) folded else null
    }

    fun resample(src: List<Offset>, n: Int): Array<Offset> {
        if (src.size == 1) return Array(n) { src[0] }
        var total = 0f
        for (i in 1 until src.size) total += (src[i] - src[i - 1]).getDistance()
        if (total <= 0f) return Array(n) { src[0] }
        val step = total / (n - 1)
        val out = ArrayList<Offset>(n)
        out += src[0]
        var acc = 0f
        var prev = src[0]
        var i = 1
        while (i < src.size && out.size < n) {
            val cur = src[i]
            val d = (cur - prev).getDistance()
            if (d > 0f && acc + d >= step) {
                val t = (step - acc) / d
                val q = prev + (cur - prev) * t
                out += q
                prev = q
                acc = 0f
            } else {
                acc += d
                prev = cur
                i++
            }
        }
        while (out.size < n) out += src.last()
        return out.toTypedArray()
    }

    private val pitchCacheLock = Any()
    private var cachedPitchKeys: Map<Char, Offset>? = null
    private var cachedPitchW = 0f
    private var cachedPitchVal: Pair<Float, Float>? = null

    /** Шаг клавиш по горизонтали и по вертикали (между рядами) по их центрам (с кэшем по геометрии раскладки). */
    internal fun pitch(keys: Map<Char, Offset>, keyW: Float): Pair<Float, Float> {
        synchronized(pitchCacheLock) {
            val prev = cachedPitchKeys
            val cached = cachedPitchVal
            if (cached != null && cachedPitchW == keyW && prev != null && prev.size == keys.size && prev == keys) {
                return cached
            }
        }
        val pts = keys.values.toList()
        val dx = ArrayList<Float>()
        val rows = ArrayList<Float>()
        for ((pi, p) in pts.withIndex()) {
            var best = Float.MAX_VALUE
            for ((qi, q) in pts.withIndex()) {
                if (qi == pi) continue
                if (abs(q.y - p.y) < keyW * 0.3f) {
                    val d = abs(q.x - p.x)
                    if (d > keyW * 0.3f && d < best) best = d
                }
            }
            if (best < Float.MAX_VALUE) dx += best
            if (rows.none { abs(it - p.y) < keyW * 0.3f }) rows += p.y
        }
        dx.sort()
        rows.sort()
        val px = if (dx.isEmpty()) keyW else dx[dx.size / 2]
        val gaps = (1 until rows.size).map { rows[it] - rows[it - 1] }.sorted()
        val py = if (gaps.isEmpty()) px * 1.5f else gaps[gaps.size / 2]
        val res = px to py
        synchronized(pitchCacheLock) {
            cachedPitchKeys = HashMap(keys)
            cachedPitchW = keyW
            cachedPitchVal = res
        }
        return res
    }

    private fun d2(a: Offset, b: Offset): Float {
        val x = a.x - b.x
        val y = a.y - b.y
        return x * x + y * y
    }

    internal class StrokeKey(
        val center: Offset,
        val nearStart: Boolean,
        val nearEnd: Boolean,
        val cost: FloatArray
    ) {
        // Ignoring the traversal order gives a lower bound for each letter.
        val minimum = cost.minOrNull() ?: Float.MAX_VALUE
    }

    /** Подготовленный контекст росчерка (для быстрого повторного скоринга кандидатов из нейросети). */
    internal class StrokeContext(
        private val norm: Map<Char, Offset>,
        val pts: Array<Offset>,
        val start: Offset,
        val end: Offset,
        val shapePts: Array<Offset>,
        val shapeNorm: Array<Offset>,
        val corners: List<Int>,
        val len: Float,
        val sig2: Float,
        val end2: Float,
        val r2: Float
    ) {
        private val pages = arrayOfNulls<Array<StrokeKey?>>(256)
        private val missing = StrokeKey(Offset.Zero, false, false, FloatArray(0))

        fun keyOrNull(ch: Char): Offset? {
            val k = resolve(ch)
            return if (k === missing) null else k.center
        }

        internal fun resolve(ch: Char): StrokeKey {
            val page = ch.code ushr 8
            val row = pages[page] ?: arrayOfNulls<StrokeKey>(256).also { pages[page] = it }
            val index = ch.code and 255
            row[index]?.let { return it }
            val center = resolveKey(ch, norm)?.let { norm[it] }
            // Одна и та же буква встречается в тысячах слов. Стоимость прохода
            // мимо неё в каждой точке траектории зависит только от этого жеста.
            val result = if (center == null) missing else StrokeKey(
                center, d2(center, start) <= r2, d2(center, end) <= r2,
                FloatArray(pts.size) { min(d2(center, pts[it]) / sig2, P.maxLetterCost) }
            )
            row[index] = result
            return result
        }

        fun isMissing(k: StrokeKey): Boolean = k === missing

        // A key crossed later in the word cannot justify inserting it in
        // a prefix. Compare only spellings that differ by that single key.
        fun missedEdge(word: String, candidates: Map<String, Float>): Boolean {
            fun missed(direction: Int): Boolean {
                val startIndex = if (direction > 0) 0 else word.lastIndex
                val middle = startIndex + direction
                val via = keyOrNull(word[middle]) ?: return false
                val target = keyOrNull(word[middle + direction]) ?: return false
                val origin = if (direction > 0) start else end
                if (d2(origin, via) < 0.7f || d2(target, via) < 0.7f ||
                    d2(origin, target) < 0.7f) return false
                var i = if (direction > 0) 0 else pts.lastIndex
                while (i in pts.indices) {
                    if (d2(pts[i], via) < 0.56f) return false
                    if (d2(pts[i], target) < 0.15f) {
                        return word.removeRange(middle, middle + 1) in candidates
                    }
                    i += direction
                }
                return false
            }
            return missed(1) || missed(-1)
        }

        fun endsWithReturn(word: String): Boolean {
            val n = word.length
            if (n < 5 || word[n - 3] != word.last()) return false
            val a = keyOrNull(word.last()) ?: return false
            val b = keyOrNull(word[n - 2]) ?: return false
            if (a == b || d2(end, a) > 0.32f) return false
            // Search backwards, stopping at the first return. Requiring a
            // genuine outward leg rejects lift-off jitter and straight passes.
            val leg = a - b
            val squared = d2(a, b)
            val finish = ((end.x - b.x) * leg.x + (end.y - b.y) * leg.y) / squared
            var lowest = finish
            for (i in pts.lastIndex - 1 downTo 0) {
                val p = pts[i]
                if (d2(p, a) > squared * 2.8f) break
                val projection = ((p.x - b.x) * leg.x + (p.y - b.y) * leg.y) / squared
                if (d2(p, b) < 0.58f) lowest = min(lowest, projection)
                if (lowest < 0.62f && finish - lowest > 0.34f &&
                    projection - lowest > 0.34f && d2(p, a) < 0.32f) return true
            }
            return false
        }
    }

    /**
     * Обрезает паразитный микро-рывок на самом отрыве большого пальца от стекла (последние <= 28 мс),
     * когда центроид касания соскальзывает в сторону и портит последнюю букву свайпа.
     */
    internal fun trimLiftOffJitter(
        path: List<Offset>,
        timesMs: List<Double>?,
        keyW: Float
    ): Pair<List<Offset>, List<Double>?> {
        if (path.size < 5 || keyW <= 0f) return path to timesMs
        var endIdx = path.lastIndex
        var trimmed = 0
        while (endIdx >= 4 && trimmed < 2) {
            val pLast = path[endIdx]
            val pPrev = path[endIdx - 1]
            val pPrev2 = path[endIdx - 2]
            val vLast = pLast - pPrev
            val vPrev = pPrev - pPrev2
            val lLast = vLast.getDistance()
            val lPrev = vPrev.getDistance()
            val dtLast = if (timesMs != null && endIdx < timesMs.size) (timesMs[endIdx] - timesMs[endIdx - 1]) else 12.0
            val sharpReverse = lLast > keyW * 0.14f && lPrev > keyW * 0.08f &&
                ((vLast.x * vPrev.x + vLast.y * vPrev.y) / (lLast * lPrev)) < -0.45f
            val tinyTailSnap = dtLast in 0.0..26.0 && lLast > keyW * 0.20f && lLast < keyW * 0.65f && sharpReverse
            if (tinyTailSnap) {
                endIdx--
                trimmed++
            } else break
        }
        if (trimmed == 0) return path to timesMs
        val newPath = path.subList(0, endIdx + 1)
        val newTimes = timesMs?.take(min(endIdx + 1, timesMs.size))
        return newPath to newTimes
    }

    private fun normalizeCentered(pts: Array<Offset>): Array<Offset> {
        var cx = 0f
        var cy = 0f
        for (p in pts) { cx += p.x; cy += p.y }
        val invN = 1f / pts.size.coerceAtLeast(1)
        cx *= invN; cy *= invN
        var sumSq = 0f
        for (p in pts) {
            val dx = p.x - cx
            val dy = p.y - cy
            sumSq += dx * dx + dy * dy
        }
        val scale = sqrt(max(sumSq * invN, 0.08f))
        val invS = 1f / scale
        return Array(pts.size) { i -> Offset((pts[i].x - cx) * invS, (pts[i].y - cy) * invS) }
    }

    internal fun prepareContext(path: List<Offset>, keys: Map<Char, Offset>, keyW: Float): StrokeContext? {
        if (path.size < 2 || keyW <= 0f || keys.isEmpty()) return null
        val (px, py) = pitch(keys, keyW)
        val norm = keys.mapValues { (_, o) -> Offset(o.x / px, o.y / py) }
        val raw = path.map { Offset(it.x / px, it.y / py) }
        var len = 0f
        for (i in 1 until raw.size) len += (raw[i] - raw[i - 1]).getDistance()
        val m = (len / 0.22f).toInt().coerceIn(16, 96)
        val pts = resample(raw, m)
        val shapePts = resample(raw, SHAPE_N)
        val shapeNorm = normalizeCentered(shapePts)
        val corners = corners(pts)
        val sig2 = 2f * P.sigma * P.sigma
        val end2 = 2f * P.endSigma * P.endSigma
        val r2 = P.endRadius * P.endRadius
        return StrokeContext(norm, pts, pts.first(), pts.last(), shapePts, shapeNorm, corners, len, sig2, end2, r2)
    }

    private inline fun resampleInto(
        size: Int, total: Float, outX: FloatArray, outY: FloatArray, point: (Int) -> Offset
    ) {
        val n = outX.size
        if (total <= 0f) {
            outX.fill(point(0).x)
            outY.fill(point(0).y)
            return
        }
        val step = total / (n - 1)
        outX[0] = point(0).x; outY[0] = point(0).y
        var outCount = 1
        var acc = 0f
        var px = point(0).x; var py = point(0).y
        var i = 1
        while (i < size && outCount < n) {
            val cx = point(i).x; val cy = point(i).y
            val dx = cx - px; val dy = cy - py
            val d = sqrt(dx * dx + dy * dy)
            if (d > 0f && acc + d >= step) {
                val t = (step - acc) / d
                val qx = px + dx * t
                val qy = py + dy * t
                outX[outCount] = qx; outY[outCount] = qy
                outCount++
                px = qx; py = qy
                acc = 0f
            } else {
                acc += d
                px = cx; py = cy
                i++
            }
        }
        val lx = point(size - 1).x; val ly = point(size - 1).y
        while (outCount < n) {
            outX[outCount] = lx; outY[outCount] = ly
            outCount++
        }
    }

    /** Оценивает одно слово геометрическим декодером SHARK² (локация + нормализованная форма + углы + длина). */
    internal fun scoreWord(
        word: String,
        prior: Float,
        ctx: StrokeContext,
        idealBuf: ArrayList<StrokeKey> = ArrayList(24),
        dpBuf: FloatArray = FloatArray(ctx.pts.size),
        enforceEndRadius: Boolean = true,
        ipXBuf: FloatArray = FloatArray(SHAPE_N),
        ipYBuf: FloatArray = FloatArray(SHAPE_N),
        cutoff: Float = Float.POSITIVE_INFINITY,
        priorWeight: Float = P.lm
    ): Float? {
        if (word.length < 2) return null
        if (enforceEndRadius && (!ctx.resolve(word.startKey()).nearStart || !ctx.resolve(word.endKey()).nearEnd)) return null
        idealBuf.clear()
        var il = 0f
        for (ch in word) {
            if (isSwipeDecoration(ch)) continue
            val resolved = ctx.resolve(ch)
            if (ctx.isMissing(resolved)) return null
            if (idealBuf.isNotEmpty()) {
                val previous = idealBuf.last().center
                if (previous == resolved.center) continue
                il += (resolved.center - previous).getDistance()
            }
            idealBuf.add(resolved)
        }
        if (idealBuf.size < 2) return null
        val ratio = ln((ctx.len + 0.3f) / (il + 0.3f))
        if (abs(ratio) > (if (enforceEndRadius) 1.2f else 1.65f)) return null

        val n = idealBuf.size
        val m = ctx.pts.size
        val fixed = P.length * ratio * ratio + priorWeight * prior
        // Сумма ошибок растёт с длиной даже у правильно проведённого слова.
        val scale = min(1f, 4f / n)
        val rawEndCost = d2(idealBuf.last().center, ctx.end) / ctx.end2
        val endCost = if (enforceEndRadius) rawEndCost else min(rawEndCost, 14f)
        // Оптимистичная граница: все последующие штрафы неотрицательны.
        val budgetCap = if (enforceEndRadius) 42f else 80f
        val budget = min(budgetCap, (cutoff - fixed) / scale) - endCost
        var bestAlign = d2(idealBuf[0].center, ctx.start) / ctx.end2
        if (bestAlign > budget) return null
        if (n > 2) {
            // Sum in the same order as the dynamic program. A path cannot
            // beat the sum of independent minima, even if it skips a turn.
            var lowerBound = bestAlign
            for (i in 1 until n - 1) lowerBound += idealBuf[i].minimum
            if (lowerBound > budget) return null
            val startCost = bestAlign
            bestAlign = startCost + idealBuf[1].minimum
            if (n > 3) {
                val first = idealBuf[1].cost
                for (j in 0 until m) dpBuf[j] = startCost + first[j]
                for (i in 2 until n - 1) {
                    val letter = idealBuf[i].cost
                    var run = Float.MAX_VALUE
                    bestAlign = Float.MAX_VALUE
                    for (j in 0 until m) {
                        if (dpBuf[j] < run) run = dpBuf[j]
                        val cost = run + letter[j]
                        dpBuf[j] = cost
                        if (cost < bestAlign) bestAlign = cost
                    }
                    if (bestAlign > budget) return null
                }
            }
        }
        val align = bestAlign + endCost

        var turn = 0f
        for (c in ctx.corners) {
            var best = Float.MAX_VALUE
            val cp = ctx.pts[c]
            for (i in idealBuf.indices) best = min(best, d2(idealBuf[i].center, cp))
            val d = sqrt(best)
            if (d > 0.6f) turn += d - 0.6f
        }

        val base = fixed + scale * align + P.corner * turn
        if (base > cutoff) return null
        resampleInto(n, il, ipXBuf, ipYBuf) { idealBuf[it].center }
        var sumLoc = 0f
        var cx = 0f
        var cy = 0f
        for (i in 0 until SHAPE_N) {
            val ix = ipXBuf[i]; val iy = ipYBuf[i]
            cx += ix; cy += iy
            val dx = ctx.shapePts[i].x - ix
            val dy = ctx.shapePts[i].y - iy
            sumLoc += sqrt(dx * dx + dy * dy)
        }
        val locShape = sumLoc / SHAPE_N

        val invN = 1f / SHAPE_N
        cx *= invN; cy *= invN
        var sumSq = 0f
        for (i in 0 until SHAPE_N) {
            val dx = ipXBuf[i] - cx
            val dy = ipYBuf[i] - cy
            sumSq += dx * dx + dy * dy
        }
        val invS = 1f / sqrt(max(sumSq * invN, 0.08f))
        var sumNorm = 0f
        for (i in 0 until SHAPE_N) {
            val nx = (ipXBuf[i] - cx) * invS
            val ny = (ipYBuf[i] - cy) * invS
            val dx = ctx.shapeNorm[i].x - nx
            val dy = ctx.shapeNorm[i].y - ny
            sumNorm += sqrt(dx * dx + dy * dy)
        }
        val normShape = sumNorm / SHAPE_N

        return base + P.shape * locShape + P.normShape * normShape
    }

    // For Russian, merge a short list of inflections from the packed
    // dictionary only on release. No rare-word work on live preview frames.
    internal fun inflections(ctx: StrokeContext, index: RareWords.Edges): List<Pair<String, Float>> {
        if (ctx.len < 4f) return emptyList()
        val letters = index.alphabet
        val keys = arrayOfNulls<StrokeKey>(letters.size)
        val heads = IntArray(letters.size)
        val tails = IntArray(letters.size)
        var headCount = 0
        var tailCount = 0
        for (i in 1 until letters.size) {
            if (letters[i] !in 'а'..'я' && letters[i] != 'ё') continue
            val key = ctx.resolve(letters[i])
            if (ctx.isMissing(key)) continue
            keys[i] = key
            if (d2(key.center, ctx.start) <= 0.85f) heads[headCount++] = i
            if (d2(key.center, ctx.end) <= 0.85f) tails[tailCount++] = i
        }
        // Screen directly on packed bytes, using traversal order. Only
        // materialize the best few spellings for full path alignment.
        val shortlist = IntArray(32)
        val errors = FloatArray(shortlist.size) { Float.MAX_VALUE }
        var count = 0
        for (a in 0 until headCount) for (b in 0 until tailCount) {
            val first = heads[a]
            val last = tails[b]
            candidates@ for (i in index.start(first, last) until index.end(first, last)) {
                val from = index.from(i)
                val to = index.until(i)
                val n = to - from
                if (n !in 5..20) continue
                var length = 0f
                var prev = keys[first]!!.center
                var error = 0f
                var step = 0
                for (j in from + 1 until to) {
                    val key = keys[index.code(j)] ?: continue@candidates
                    if (key.center == prev) continue
                    length += (key.center - prev).getDistance()
                    if (length > ctx.len * 1.75f) continue@candidates
                    prev = key.center
                    if (j == to - 1) break
                    if (key.minimum > 2.8f) continue@candidates
                    while (step < key.cost.size && key.cost[step] > 1.9f) step++
                    if (step == key.cost.size) continue@candidates
                    error += key.minimum
                }
                if (length < ctx.len * 0.65f) continue
                val delta = (length - ctx.len) / ctx.len
                val score = error / n + 4f * delta * delta
                if (score >= errors.last()) continue
                var pos = min(count, shortlist.lastIndex)
                while (pos > 0 && errors[pos - 1] > score) {
                    errors[pos] = errors[pos - 1]
                    shortlist[pos] = shortlist[pos - 1]
                    pos--
                }
                errors[pos] = score
                shortlist[pos] = i
                if (count < shortlist.size) count++
            }
        }
        if (count == 0) return emptyList()
        val ideal = ArrayList<StrokeKey>(20)
        val dp = FloatArray(ctx.pts.size)
        val x = FloatArray(SHAPE_N)
        val y = FloatArray(SHAPE_N)
        val results = ArrayList<Pair<String, Float>>(count)
        for (j in 0 until count) {
            val i = shortlist[j]
            val word = index.word(i)
            if (RareWords.looksLikeNoise(word)) continue
            val prior = ln(1f + index.rank(i) / 20f)
            val score = scoreWord(word, prior, ctx, ideal, dp, true, x, y, priorWeight = 0.98f) ?: continue
            results.add(word to score)
        }
        return results.sortedBy { it.second }.take(6)
    }

    /** Возвращает топ-[limit] геометрических кандидатов вместе с их оценками (меньше — лучше) и контекстом росчерка. */
    internal fun decodeScored(
        path: List<Offset>,
        keys: Map<Char, Offset>,
        keyW: Float,
        lexicon: List<Pair<String, Float>>,
        limit: Int = 12,
        context: ((String) -> Float)? = null,
        maxBonus: Float = Float.POSITIVE_INFINITY,
        priorWeight: Float = P.lm,
        start: GlideEndpoints.Start? = null,
        checkActive: (() -> Unit)? = null
    ): Pair<List<Pair<String, Float>>, StrokeContext?> {
        val ctx = prepareContext(path, keys, keyW) ?: return emptyList<Pair<String, Float>>() to null
        if (limit <= 0) return emptyList<Pair<String, Float>>() to ctx
        val ideal = ArrayList<StrokeKey>(24)
        val dp = FloatArray(ctx.pts.size)
        val ipX = FloatArray(SHAPE_N)
        val ipY = FloatArray(SHAPE_N)
        val scored = ArrayList<Pair<String, Float>>(64)
        val bonusBound = if (context == null) 0f else maxBonus
        val prepared = start?.takeIf { it.first == path.first() && it.width == keyW && it.keys == keys }
        val candidates = (lexicon as? VersionedGlideLexicon)?.endpoints?.candidates(ctx, lexicon.size, prepared)
        var index = candidates?.nextSetBit(0) ?: 0
        var visited = 0
        while (index >= 0 && index < lexicon.size) {
            if (checkActive != null && visited++ and 63 == 0) checkActive()
            val (word, prior) = lexicon[index]
            index = candidates?.nextSetBit(index + 1) ?: (index + 1)
            val score = scoreWord(
                word = word,
                prior = prior,
                ctx = ctx,
                idealBuf = ideal,
                dpBuf = dp,
                enforceEndRadius = true,
                ipXBuf = ipX,
                ipYBuf = ipY,
                priorWeight = priorWeight,
                cutoff = if (scored.size == limit) scored.last().second + bonusBound else Float.POSITIVE_INFINITY
            ) ?: continue
            // Слово за пределами топа даже при максимальном бонусе не требует запроса к LM.
            if (scored.size == limit && score - bonusBound >= scored.last().second) continue
            val cost = score - (context?.invoke(word) ?: 0f)
            if (scored.size == limit && cost >= scored.last().second) continue
            var pos = scored.size
            while (pos > 0 && cost < scored[pos - 1].second) pos--
            if (scored.size == limit) scored.removeAt(limit - 1)
            scored.add(pos, word to cost)
        }
        return scored to ctx
    }

    /**
     * До limit слов, лучшее первым. lexicon: слово → редкость (ln места в частотном списке; 0 — самое частое).
     * context — бонус слову за предыдущее слово (в тех же единицах).
     */
    fun decode(
        path: List<Offset>,
        keys: Map<Char, Offset>,
        keyW: Float,
        lexicon: List<Pair<String, Float>>,
        limit: Int = 3,
        context: ((String) -> Float)? = null
    ): List<String> = decodeScored(path, keys, keyW, lexicon, limit, context).first.map { it.first }

    private const val SHAPE_N = 24

    /**
     * Уточнение только для финалистов. Срезанный угол меняет долю пути до всех
     * последующих букв. Узкая полоса DTW допускает такое смещение, сохраняя порядок
     * движения. Одна строка и буферы на весь жест, независимо от размера словаря.
     */
    internal class PathMatcher(
        private val ctx: StrokeContext,
        path: List<Offset>,
        timesMs: List<Double>?,
        pitch: Pair<Float, Float>
    ) {
        // На прямом отрезке одна лишь геометрия не отличает намеренную
        // остановку на букве от прохода поверх неё. Ищем локальные замедления.
        private val pauses = ArrayList<Offset>()
        private val pauseMotion = ArrayList<Offset>()

        init {
            if (timesMs != null && timesMs.size == path.size && path.size >= 9) {
                val speed = FloatArray(path.size)
                for (i in 1 until path.lastIndex) {
                    val dt = (timesMs[i + 1] - timesMs[i - 1]).toFloat()
                    if (dt > 0) speed[i] = (path[i + 1] - path[i - 1]).getDistance() / dt
                }
                var last = -100.0
                for (i in 4 until path.size - 4) {
                    if (timesMs[i] - last < 45 || speed[i] > speed[i - 1] || speed[i] >= speed[i + 1]) continue
                    val sides = min(max(speed[i - 3], speed[i - 2]), max(speed[i + 2], speed[i + 3]))
                    if (sides <= 0f || speed[i] > sides * 0.48f) continue
                    pauses += Offset(path[i].x / pitch.first, path[i].y / pitch.second)
                    val motion = path[i + 3] - path[i - 3]
                    pauseMotion += Offset(motion.x / pitch.first, motion.y / pitch.second)
                    last = timesMs[i]
                }
            }
        }

        // On a straight run, the same keys are crossed for both words.
        // Look for a distinct stop on the extra key at the matching end.
        fun pausedOnEdge(word: String, candidates: Map<String, Float>): Boolean {
            if (pauses.isEmpty()) return false
            fun paused(start: Int, step: Int, point: Offset): Boolean {
                val i = start + step
                val via = ctx.keyOrNull(word[i]) ?: return false
                if (d2(point, via) > 0.18f) return false
                val from = ctx.keyOrNull(word[start]) ?: return false
                val to = ctx.keyOrNull(word[i + step]) ?: return false
                if (cosine(via - from, to - via) < 0.85f) return false
                val motion = if (step > 0) pauseMotion.first() else -pauseMotion.last()
                if (motion.getDistance() < 0.22f || cosine(motion, to - from) < 0.92f) return false
                return word.removeRange(i, i + 1) in candidates
            }
            return paused(0, 1, pauses.first()) || paused(word.lastIndex, -1, pauses.last())
        }

        private val ideal = ArrayList<Offset>(24)
        private val rounded = ArrayList<Offset>(24)
        private val x = FloatArray(SHAPE_N)
        private val y = FloatArray(SHAPE_N)
        private val row = FloatArray(SHAPE_N + 1)

        // Признаки для маленькой RU/EN-сети. Все расстояния выражены в шагах клавиш.
        fun features(word: String, english: Boolean): FloatArray {
            val distance = cost(word)
            val points = ctx.shapePts
            var length = 0f
            var direction = 0f
            var turns = 0f
            var near = 0f
            var worst = 0f
            for (i in 1 until ideal.size) {
                val leg = ideal[i] - ideal[i - 1]
                length += leg.getDistance()
                if (i == ideal.lastIndex) break
                val next = ideal[i + 1] - ideal[i]
                turns += 1f - cosine(leg, next)
                var closest = Float.MAX_VALUE
                for (p in ctx.pts) closest = min(closest, d2(p, rounded[i]))
                near += closest
                worst = max(worst, closest)
            }
            var drift = 0f
            for (i in 1..points.lastIndex) {
                val leg = Offset(x[i] - x[i - 1], y[i] - y[i - 1])
                direction += 1f - cosine(leg, points[i] - points[i - 1])
                drift += d2(points[i], Offset(x[i], y[i]))
            }
            val start = ctx.start - ideal.first()
            val end = ctx.end - ideal.last()
            val n = ideal.size
            return floatArrayOf(
                distance, direction / points.size, sqrt(drift / points.size),
                start.getDistance(), end.getDistance(), (end - start).getDistance(),
                ln((ctx.len + 0.3f) / (length + 0.3f)), near / n, sqrt(worst),
                turns, ctx.corners.size.toFloat(), n.toFloat(), ctx.len,
                pauses.size.toFloat(), if (english) 1f else 0f, length
            )
        }

        private fun cosine(a: Offset, b: Offset) =
            (a.x * b.x + a.y * b.y) / max(0.0001f, a.getDistance() * b.getDistance())

        fun cost(word: String): Float {
            ideal.clear()
            for (ch in word) {
                if (isSwipeDecoration(ch)) continue
                val key = ctx.keyOrNull(ch) ?: continue
                if (ideal.isEmpty() || ideal.last() != key) ideal.add(key)
            }
            if (ideal.size < 2) return Float.POSITIVE_INFINITY
            // При развороте палец обычно не доходит до центра клавиши.
            rounded.clear()
            rounded.add(ideal.first())
            for (i in 1 until ideal.lastIndex) {
                val k = ideal[i]
                val a = ideal[i - 1] - k
                val b = ideal[i + 1] - k
                rounded.add(k + a * min(0.15f, 0.21f / a.getDistance()) +
                    b * min(0.15f, 0.21f / b.getDistance()))
            }
            rounded.add(ideal.last())
            var length = 0f
            for (i in 1 until rounded.size) length += (rounded[i] - rounded[i - 1]).getDistance()
            resampleInto(rounded.size, length, x, y) { rounded[it] }
            val points = ctx.shapePts
            // Общий промах большим пальцем на часть клавиши допустим. Полный
            // перенос ломаной на соседнюю строку сделал бы разные слова одинаковыми.
            var dx = 0f
            var dy = 0f
            for (i in points.indices) {
                dx += points[i].x - x[i]
                dy += points[i].y - y[i]
            }
            dx = (dx * 0.75f / SHAPE_N).coerceIn(-0.65f, 0.65f)
            dy = (dy * 0.75f / SHAPE_N).coerceIn(-0.65f, 0.65f)

            row.fill(Float.POSITIVE_INFINITY)
            row[0] = 0f
            for (i in points.indices) {
                val left = max(0, i - 4)
                val right = min(points.lastIndex, i + 4)
                var diagonal = row[left]
                row[left] = Float.POSITIVE_INFINITY
                for (j in left..right) {
                    val above = row[j + 1]
                    val ax = points[i].x - dx - x[j]
                    val ay = points[i].y - dy - y[j]
                    val best = min(diagonal, min(above, row[j]) + 0.12f)
                    row[j + 1] = best + sqrt(ax * ax + ay * ay)
                    diagonal = above
                }
            }
            var missed = 0f
            for (p in pauses) {
                var best = 1.5f
                val point = p - Offset(dx, dy)
                for (i in 1 until rounded.lastIndex) {
                    best = min(best, d2(point, rounded[i]))
                }
                missed += best
            }
            return row[SHAPE_N] / SHAPE_N + min(0.30f, missed * 0.10f)
        }
    }

    /** Резкие повороты траектории (больше ~60°): там палец обычно меняет направление у буквы. */
    private fun corners(pts: Array<Offset>): List<Int> {
        val w = 2
        val out = ArrayList<Int>()
        var lastAngle = 0f
        for (i in w until pts.size - w) {
            val a = pts[i] - pts[i - w]
            val b = pts[i + w] - pts[i]
            val la = a.getDistance()
            val lb = b.getDistance()
            if (la < 0.12f || lb < 0.12f) continue
            val cos = (a.x * b.x + a.y * b.y) / (la * lb)
            if (cos > 0.5f) continue
            val angle = 1f - cos
            // соседние точки одного поворота — один поворот
            if (out.isNotEmpty() && i - out.last() <= w) {
                if (angle > lastAngle) {
                    out[out.lastIndex] = i
                    lastAngle = angle
                }
                continue
            }
            out += i
            lastAngle = angle
        }
        return out
    }
}

/** След пальца: хвост сужается и тает к началу. */
@Composable
fun BoxScope.GlideTrailLayer(
    glide: GlideController,
    color: Color,
    enabled: Boolean,
    widthDp: Float = 7f,
    glowColor: Color? = null
) {
    if (!enabled) return
    Canvas(Modifier.matchParentSize()) {
        val pts = glide.trail
        val n = pts.size
        if (n < 2) return@Canvas
        val from = max(1, n - 60)
        val span = (n - from).coerceAtLeast(1)
        val maxW = widthDp.dp.toPx()
        if (glowColor != null && glowColor.alpha > 0.01f) {
            for (i in from until n) {
                val frac = (i - from + 1f) / span
                val w = maxW * (0.3f + 0.7f * frac)
                drawLine(
                    color = glowColor.copy(alpha = frac * 0.35f * glowColor.alpha),
                    start = pts[i - 1],
                    end = pts[i],
                    strokeWidth = w * 2.2f,
                    cap = StrokeCap.Round
                )
            }
        }
        for (i in from until n) {
            val t = (i - from + 1f) / span
            drawLine(
                color = color.copy(alpha = color.alpha * (0.15f + 0.75f * t)),
                start = pts[i - 1],
                end = pts[i],
                strokeWidth = maxW * (0.3f + 0.7f * t),
                cap = StrokeCap.Round
            )
        }
    }
}
