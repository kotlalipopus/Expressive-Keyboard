package com.expressive.keyboard

/**
 * Singlish → Sinhala: romanized Sinhala typed on QWERTY becomes Sinhala script.
 *
 * - gedara → ගෙදර
 * - mama → මම
 * - kohomada → කොහොමද
 * - lankawa → ලංකාව
 * - sinhala → සිංහල
 *
 * Romanization is ambiguous (d is ද or ඩ, n is න, ණ or ං, a after a consonant can be the inherent vowel or ා…),
 * so every reading is tried and the bundled Sinhala frequency dictionary picks the real words. Without a dictionary
 * the first (default) reading of every letter is used.
 *
 * Capitals force the retroflex or aspirated letter where Singlish users expect it: T ට, D ඩ, N ණ, L ළ, Sh ෂ, A ඇ.
 */
object SinglishInput {
    private const val AL_LAKUNA = "්"
    private const val ZWJ = "‍"

    /** Dictionary access, kept abstract so the transliteration can be unit-tested without Android. */
    interface Lexicon {
        /** Frequency rank of a whole word (0 = most common), or -1 if unknown. */
        fun rank(word: String): Int
        /** Some dictionary word starts with [prefix]. */
        fun hasPrefix(prefix: String): Boolean
        /** How well the word fits the sentence so far (0 = no idea, up to ~6): the optional AI model (NeuralLM). */
        fun contextBonus(word: String): Double = 0.0
        /** The sentence the bonus was computed for: results are cached per raw keys and context. */
        val contextKey: String get() = ""
    }

    data class Result(
        /** What the field shows while typing and what space commits. */
        val best: String,
        /** Dictionary words for the suggestion strip, best first (may be empty). */
        val words: List<String>
    )

    private class Cons(val pattern: String, val letters: List<String>)
    private class Vowel(val pattern: String, val independent: List<String>, val signs: List<String>)

    // Each alternative after the first costs one point; the dictionary outweighs a couple of points.
    private val CONSONANTS = listOf(
        Cons("ksh", listOf("ක්ෂ")),
        Cons("chh", listOf("ඡ")),
        Cons("kh", listOf("ඛ", "ක")),
        Cons("gh", listOf("ඝ", "ග")),
        Cons("ng", listOf("ඟ", "ං")),
        Cons("ch", listOf("ච", "ඡ")),
        Cons("Ch", listOf("ඡ")),
        Cons("jh", listOf("ඣ", "ජ")),
        Cons("gn", listOf("ඥ")),
        Cons("kn", listOf("ඥ")),
        Cons("ny", listOf("ඤ")),
        Cons("Th", listOf("ඨ", "ථ")),
        Cons("th", listOf("ත", "ථ", "ට", "ඨ")),
        Cons("Dh", listOf("ඪ", "ධ")),
        Cons("dh", listOf("ද", "ධ", "ඳ")),
        Cons("nd", listOf("ඳ", "ඬ")),
        Cons("ph", listOf("ඵ", "ෆ")),
        Cons("bh", listOf("භ", "බ")),
        Cons("mb", listOf("ඹ")),
        Cons("Sh", listOf("ෂ")),
        Cons("sh", listOf("ශ", "ෂ")),
        Cons("k", listOf("ක", "ඛ")),
        Cons("g", listOf("ග", "ඝ")),
        Cons("c", listOf("ච", "ක")),
        Cons("j", listOf("ජ", "ඣ")),
        Cons("T", listOf("ට")),
        Cons("t", listOf("ට", "ත")),
        Cons("D", listOf("ඩ")),
        Cons("d", listOf("ද", "ඩ")),
        Cons("N", listOf("ණ")),
        Cons("n", listOf("න", "ණ", "ං")),
        Cons("p", listOf("ප")),
        Cons("f", listOf("ෆ")),
        Cons("b", listOf("බ")),
        Cons("B", listOf("ඹ", "බ")),
        Cons("m", listOf("ම")),
        Cons("y", listOf("ය")),
        Cons("r", listOf("ර")),
        Cons("L", listOf("ළ")),
        Cons("l", listOf("ල", "ළ")),
        Cons("w", listOf("ව")),
        Cons("v", listOf("ව")),
        Cons("S", listOf("ෂ")),
        Cons("s", listOf("ස", "ශ", "ෂ")),
        Cons("h", listOf("හ")),
        Cons("H", listOf("ඃ")),
        Cons("x", listOf("ක්ෂ")),
        Cons("q", listOf("ක")),
        Cons("z", listOf("ස"))
    )

    // Signs: "" is the inherent a. Longer patterns first so that matching tries them; shorter ones are tried too.
    private val VOWELS = listOf(
        Vowel("aae", listOf("ඈ"), listOf("ෑ")),
        Vowel("Aa", listOf("ඈ"), listOf("ෑ")),
        Vowel("aa", listOf("ආ"), listOf("ා")),
        Vowel("ae", listOf("ඇ"), listOf("ැ")),
        Vowel("A", listOf("ඇ"), listOf("ැ")),
        Vowel("a", listOf("අ", "ආ"), listOf("", "ා")),
        Vowel("ii", listOf("ඊ"), listOf("ී")),
        Vowel("ee", listOf("ඊ", "ඒ"), listOf("ී", "ේ")),
        Vowel("ie", listOf("ඊ"), listOf("ී")),
        Vowel("i", listOf("ඉ", "ඊ"), listOf("ි", "ී")),
        Vowel("I", listOf("ඊ"), listOf("ී")),
        Vowel("uu", listOf("ඌ"), listOf("ූ")),
        Vowel("oo", listOf("ඕ", "ඌ"), listOf("ෝ", "ූ")),
        Vowel("u", listOf("උ", "ඌ"), listOf("ු", "ූ")),
        Vowel("U", listOf("ඌ"), listOf("ූ")),
        Vowel("ai", listOf("ඓ"), listOf("ෛ")),
        Vowel("au", listOf("ඖ"), listOf("ෞ")),
        Vowel("ou", listOf("ඖ"), listOf("ෞ")),
        Vowel("e", listOf("එ", "ඒ", "ඇ"), listOf("ෙ", "ේ", "ැ")),
        Vowel("E", listOf("ඒ"), listOf("ේ")),
        Vowel("o", listOf("ඔ", "ඕ"), listOf("ො", "ෝ")),
        Vowel("O", listOf("ඕ"), listOf("ෝ")),
        Vowel("ru", listOf("ඍ"), listOf("ෘ"))
    )

    private val LETTERS: Set<Char> = (CONSONANTS.flatMap { it.pattern.toList() } + VOWELS.flatMap { it.pattern.toList() }).toSet()

    /** Latin letters that this scheme reads; anything else ends the word. */
    fun isInputLetter(c: Char) = c in LETTERS

    /** A partial reading. [open] — the last letter is a consonant that has no vowel sign yet. */
    private class Hyp(val text: String, val open: Boolean, val cost: Int)

    private const val BEAM = 32
    private const val MAX_RAW = 32

    private val cache = object : LinkedHashMap<String, Result>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Result>?) = size > 64
    }

    /** Forget cached readings (e.g. after the dictionary loads or a word is learned). */
    @Synchronized
    fun clearCache() = cache.clear()

    /**
     * Reads [raw] with the dictionary. The same [raw] gives the same answer until [clearCache], so the composing text
     * stays in step with the raw keys while the word is being typed.
     */
    @Synchronized
    fun read(raw: String, lex: Lexicon?): Result {
        val key = (if (lex == null) "0" else "1" + lex.contextKey + "\u0000") + raw
        cache[key]?.let { return it }
        val r = compute(raw, lex)
        cache[key] = r
        return r
    }

    /** Only the default reading, with no dictionary: gedara → ගෙදර. */
    fun compose(raw: String): String = compute(raw, null).best

    private fun compute(raw: String, lex: Lexicon?): Result {
        if (raw.isEmpty()) return Result("", emptyList())
        if (raw.length > MAX_RAW) return Result(defaultReading(raw), emptyList())
        // ends[i] — readings that consumed raw[0 until i]
        val ends = arrayOfNulls<MutableList<Hyp>>(raw.length + 1)
        ends[0] = mutableListOf(Hyp("", false, 0))
        for (i in 0 until raw.length) {
            val here = ends[i] ?: continue
            val pruned = prune(here, lex)
            for (h in pruned) {
                var matched = false
                for (v in VOWELS) {
                    if (!raw.startsWith(v.pattern, i)) continue
                    matched = true
                    val forms = if (h.open) v.signs else v.independent
                    forms.forEachIndexed { k, f -> add(ends, i + v.pattern.length, Hyp(h.text + f, false, h.cost + k)) }
                    // a vowel after a vowel in Sinhala is usually joined with ව or ය (e.g. "duwa"); keep it simple:
                    // the independent letter after a closed syllable is the reading above.
                }
                for (c in CONSONANTS) {
                    if (!raw.startsWith(c.pattern, i)) continue
                    matched = true
                    c.letters.forEachIndexed { k, l ->
                        val sign = l == "ං" || l == "ඃ"
                        if (sign) {
                            // anusvara / visarga: a sign on the previous syllable, never at the very start
                            if (h.text.isNotEmpty()) add(ends, i + c.pattern.length, Hyp(h.text + l, false, h.cost + k))
                            return@forEachIndexed
                        }
                        if (h.open) {
                            add(ends, i + c.pattern.length, Hyp(h.text + AL_LAKUNA + l, true, h.cost + k))
                            // conjuncts: ක්‍ය (yansaya) and ප්‍ර (rakaransaya)
                            if (l == "ය" || l == "ර") add(ends, i + c.pattern.length, Hyp(h.text + AL_LAKUNA + ZWJ + l, true, h.cost + k + 1))
                        } else {
                            add(ends, i + c.pattern.length, Hyp(h.text + l, true, h.cost + k))
                        }
                    }
                }
                if (!matched) {
                    // not part of the scheme (digit, apostrophe…): keep it as typed
                    add(ends, i + 1, Hyp(h.text + raw[i], false, h.cost))
                }
            }
        }
        val last = ends[raw.length].orEmpty()
        // a word that ends on a consonant: mal → මල්; the inherent vowel (මල) is the second reading
        val finals = ArrayList<Hyp>(last.size * 2)
        for (h in last) {
            if (h.open) {
                finals += Hyp(h.text + AL_LAKUNA, false, h.cost)
                finals += Hyp(h.text, false, h.cost + 1)
            } else finals += h
        }
        if (lex == null) return Result(finals.minByOrNull { it.cost }?.text ?: raw, emptyList())
        // dictionary words: frequency first, a cheaper reading breaks ties
        val scored = HashMap<String, Double>()
        for (h in finals) {
            val r = lex.rank(h.text)
            if (r < 0) continue
            val s = h.cost * 3.0 + kotlin.math.ln(r + 2.0) / kotlin.math.ln(2.0) - lex.contextBonus(h.text)
            if (s < (scored[h.text] ?: Double.MAX_VALUE)) scored[h.text] = s
        }
        val words = scored.entries.sortedBy { it.value }.map { it.key }
        // one key is too little to trust a rare reading: g stays ග, not the word ඝ
        val best = words.firstOrNull()?.takeIf { raw.length > 1 }
            // still typing: the cheapest reading that some word starts with
            ?: finals.filter { lex.hasPrefix(it.text) }.minByOrNull { it.cost }?.text
            ?: finals.minByOrNull { it.cost }?.text
            ?: raw
        return Result(best, words.take(8))
    }

    private fun add(ends: Array<MutableList<Hyp>?>, at: Int, h: Hyp) {
        val list = ends[at] ?: ArrayList<Hyp>().also { ends[at] = it }
        list += h
    }

    /** Keeps readings that can still become a dictionary word; if none can, the cheapest readings go on. */
    private fun prune(list: List<Hyp>, lex: Lexicon?): List<Hyp> {
        val unique = list.groupBy { it.text to it.open }.values.map { g -> g.minByOrNull { it.cost }!! }
        val sorted = unique.sortedBy { it.cost }
        if (lex == null) return sorted.take(1)
        val alive = sorted.filter { it.text.isEmpty() || lex.hasPrefix(it.text) }
        return (alive.ifEmpty { sorted.take(1) }).take(BEAM)
    }

    private fun defaultReading(raw: String): String = raw.chunked(MAX_RAW).joinToString("") { compute(it, null).best }
}
