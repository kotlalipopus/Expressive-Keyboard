package com.expressive.keyboard

/**
 * Фонетический ввод для бенгальского языка (в стиле Avro Phonetic).
 * Примеры:
 * - amar → আমার
 * - ami → আমি
 * - bangla → বাংলা
 * - bangladesh → বাংলাদেশ
 * - tumi → তুমি
 * - kemon → কেমন
 * - bhalO → ভালো
 * - dhonyobad → ধন্যবাদ
 * - nomoshkar → নমস্কার
 * - priyo → প্রিয়
 * - swadhIn → স্বাধীন
 */
object BanglaPhonetic {
    private const val HASANTA = '\u09CD'

    private enum class Prev { START, VOWEL, CONSONANT, SIGN }

    private data class VowelRule(val pattern: String, val independent: String, val kar: String)
    private data class ConsRule(val pattern: String, val text: String, val isSign: Boolean = false)

    // Упорядочены от более длинных комбинаций к более коротким
    private val VOWELS = listOf(
        VowelRule("rri", "ঋ", "ৃ"),
        VowelRule("OI", "ঐ", "ৈ"),
        VowelRule("OU", "ঔ", "ৌ"),
        VowelRule("ee", "ঈ", "ী"),
        VowelRule("oo", "ঊ", "ূ"),
        VowelRule("aa", "আ", "া"),
        VowelRule("a", "আ", "া"),
        VowelRule("A", "আ", "া"),
        VowelRule("i", "ই", "ি"),
        VowelRule("I", "ঈ", "ী"),
        VowelRule("u", "উ", "ু"),
        VowelRule("U", "ঊ", "ূ"),
        VowelRule("e", "এ", "ে"),
        VowelRule("E", "এ", "ে"),
        VowelRule("O", "ও", "ো")
    )

    private val CONSONANTS = listOf(
        ConsRule("chh", "ছ"),
        ConsRule("kSh", "ক্ষ"),
        ConsRule("kkh", "ক্ষ"),
        ConsRule("ngg", "ঙ্গ"),
        ConsRule("ngk", "ঙ্ক"),
        ConsRule("ngg", "ঙ্গ"),
        ConsRule("jNG", "জ্ঞ"),
        ConsRule("gyn", "জ্ঞ"),
        ConsRule("Ch", "ছ"),
        ConsRule("ch", "চ"),
        ConsRule("kh", "খ"),
        ConsRule("gh", "ঘ"),
        ConsRule("jh", "ঝ"),
        ConsRule("Th", "ঠ"),
        ConsRule("th", "থ"),
        ConsRule("Dh", "ঢ"),
        ConsRule("dh", "ধ"),
        ConsRule("ph", "ফ"),
        ConsRule("bh", "ভ"),
        ConsRule("sh", "শ"),
        ConsRule("Sh", "ষ"),
        ConsRule("Rh", "ঢ়"),
        ConsRule("Ng", "ঙ"),
        ConsRule("NG", "ঞ"),
        ConsRule("ng", "ং", isSign = true),
        ConsRule("t`", "ৎ", isSign = true),
        ConsRule("k", "ক"),
        ConsRule("K", "খ"),
        ConsRule("g", "গ"),
        ConsRule("G", "ঘ"),
        ConsRule("c", "চ"),
        ConsRule("C", "ছ"),
        ConsRule("j", "জ"),
        ConsRule("J", "য"),
        ConsRule("T", "ট"),
        ConsRule("t", "ত"),
        ConsRule("D", "ড"),
        ConsRule("d", "দ"),
        ConsRule("N", "ণ"),
        ConsRule("n", "ন"),
        ConsRule("p", "প"),
        ConsRule("P", "ফ"),
        ConsRule("f", "ফ"),
        ConsRule("F", "ফ"),
        ConsRule("b", "ব"),
        ConsRule("B", "ভ"),
        ConsRule("v", "ভ"),
        ConsRule("V", "ভ"),
        ConsRule("m", "ম"),
        ConsRule("M", "ম"),
        ConsRule("z", "য"),
        ConsRule("Z", "য"),
        ConsRule("r", "র"),
        ConsRule("R", "ড়"),
        ConsRule("l", "ল"),
        ConsRule("L", "ল"),
        ConsRule("S", "শ"),
        ConsRule("s", "স"),
        ConsRule("h", "হ"),
        ConsRule("H", "ঃ", isSign = true),
        ConsRule("q", "ক"),
        ConsRule("Q", "ক"),
        ConsRule("x", "ক্স"),
        ConsRule("X", "ক্স")
    )

    fun compose(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        var i = 0
        var prev = Prev.START
        val n = raw.length
        while (i < n) {
            // явная хасанта «,,»
            if (raw.startsWith(",,", i)) {
                sb.append(HASANTA)
                prev = Prev.SIGN
                i += 2
                continue
            }
            // чандрабинду «^»
            if (raw[i] == '^') {
                sb.append('ঁ')
                prev = Prev.SIGN
                i++
                continue
            }
            // «`» как явный разделитель (после t уже обработано в CONSONANTS как t` → ৎ)
            if (raw[i] == '`') {
                prev = Prev.START
                i++
                continue
            }
            // «y»: после согласной — я-пхала (্য), иначе — য়
            if (raw[i] == 'y' || raw[i] == 'Y') {
                if (raw[i] == 'y' && prev == Prev.CONSONANT) {
                    sb.append(HASANTA).append('য')
                    prev = Prev.CONSONANT
                } else {
                    sb.append('য়')
                    prev = Prev.CONSONANT
                }
                i++
                continue
            }
            // «w»: после согласной — ба-пхала (্ব), в начале/после гласной — ও
            if (raw[i] == 'w' || raw[i] == 'W') {
                if (prev == Prev.CONSONANT) {
                    sb.append(HASANTA).append('ব')
                    prev = Prev.CONSONANT
                } else {
                    sb.append('ও')
                    prev = Prev.VOWEL
                }
                i++
                continue
            }
            // Проверяем гласные (длинные паттерны первыми: rri, OI, OU, ee, oo, aa…)
            val v = VOWELS.firstOrNull { raw.startsWith(it.pattern, i) }
            if (v != null) {
                if (prev == Prev.CONSONANT) sb.append(v.kar) else sb.append(v.independent)
                prev = Prev.VOWEL
                i += v.pattern.length
                continue
            }
            // Строчная «o»: в начале слова → অ, после гласной → ও, после согласной → скрытый гласный (закрывает кластер)
            if (raw[i] == 'o') {
                when (prev) {
                    Prev.START -> {
                        sb.append('অ')
                        prev = Prev.VOWEL
                    }
                    Prev.VOWEL, Prev.SIGN -> {
                        sb.append('ও')
                        prev = Prev.VOWEL
                    }
                    Prev.CONSONANT -> {
                        // Врождённый гласный «অ»: отделяет согласную от следующей (kemon → কেমন, не কেম্ন)
                        prev = Prev.VOWEL
                    }
                }
                i++
                continue
            }
            // Согласные и знаки (длинные первыми)
            val c = CONSONANTS.firstOrNull { raw.startsWith(it.pattern, i) }
            if (c != null) {
                if (c.isSign) {
                    sb.append(c.text)
                    prev = Prev.SIGN
                } else {
                    if (prev == Prev.CONSONANT) sb.append(HASANTA)
                    sb.append(c.text)
                    prev = Prev.CONSONANT
                }
                i += c.pattern.length
                continue
            }
            // Прочие символы (цифры, знаки препинания и т.д.)
            sb.append(raw[i])
            prev = Prev.START
            i++
        }
        return sb.toString()
    }
}
