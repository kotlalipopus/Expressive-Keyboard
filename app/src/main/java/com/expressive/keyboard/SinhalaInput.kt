package com.expressive.keyboard

/**
 * Сингальский (раскладка Wijesekara).
 *
 * 1. Буквы, которых нет на клавишах, собираются из двух нажатий — как на пишущей машинке и в Wijesekara для Windows:
 *    අ + ැ → ඇ, එ + ් → ඒ, ක + ෙ + ා → කො. Без этого в поле оставались два отдельных знака (අැ), которые выглядят
 *    похоже, но это не та буква: поиск и проверка слов её не находят.
 * 2. ෙ и ෛ на экране стоят слева от согласной, а в Unicode хранятся после неё: «වෙ» — это ව + ෙ. На машинке и
 *    в Wijesekara их печатают первыми (ෙ, потом ව); тогда знак ждёт следующую согласную и встаёт после неё.
 */
object SinhalaInput {
    private const val KOMBUVA = 'ෙ'   // ෙ
    private const val KOMBU_DEKA = 'ෛ' // ෛ
    private const val AL_LAKUNA = '්' // ්

    /** Удалить delete знаков перед курсором и вставить insert; pending — сколько знаков ждёт следующую согласную. */
    data class Edit(val delete: Int, val insert: String, val pending: Int)

    /** Прошлый знак + нажатый → одна буква. */
    private val JOIN: Map<String, Char> = mapOf(
        // самостоятельные гласные
        "අා" to 'ආ', // අ + ා → ආ
        "අැ" to 'ඇ', // අ + ැ → ඇ
        "අෑ" to 'ඈ', // අ + ෑ → ඈ
        "උෟ" to 'ඌ', // උ + ෟ → ඌ
        "එ්" to 'ඒ', // එ + ් → ඒ
        "ඔ්" to 'ඕ', // ඔ + ් → ඕ
        "ඔෟ" to 'ඖ', // ඔ + ෟ → ඖ
        "ඍෘ" to 'ඎ', // ඍ + ෘ → ඎ
        // огласовки после согласной: ක + ෙ + ා → කො
        "ො" to 'ො', // ෙ + ා → ො
        "ේ" to 'ේ', // ෙ + ් → ේ
        "ෝ" to 'ෝ', // ො + ් → ෝ
        "ෙෙ" to 'ෛ', // ෙ + ෙ → ෛ
        "ෞ" to 'ෞ', // ෙ + ෟ → ෞ
        "ෘෘ" to 'ෲ', // ෘ + ෘ → ෲ
        "ෟෟ" to 'ෳ'  // ෟ + ෟ → ෳ
    )

    fun isConsonant(c: Char) = c in 'ක'..'ෆ'
    private fun isPrefix(c: Char) = c == KOMBUVA || c == KOMBU_DEKA

    /** Прошлый знак + нажатый [typed] → одна буква; null — соединять нечего. */
    fun join(before: CharSequence, typed: String): Char? {
        val prev = before.lastOrNull() ?: return null
        val c = typed.singleOrNull() ?: return null
        return JOIN["$prev$c"]
    }

    /**
     * @param before текст перед курсором
     * @param visual ෙ и ෛ всегда ждут следующую согласную (порядок «как на экране»). Иначе ждут, только если
     * им не к чему относиться (начало слова), а после согласной остаются на месте — так можно печатать и согласную первой.
     * @param pending сколько знаков ждало согласную после прошлого нажатия
     */
    fun edit(before: CharSequence, typed: String, visual: Boolean, pending: Int): Edit {
        val last = before.lastOrNull()
        // ждущий знак: только если он всё ещё стоит перед курсором (курсор могли переставить, знак стереть)
        val waiting = pending > 0 && last != null && isPrefix(last)
        val c = typed.singleOrNull()
        if (c == null) {
            // ්‍ය (yansaya) и ්‍ර (rakaransaya) — часть согласной, ෙ остаётся после них: කෙ + ්‍ය → ක්‍යෙ
            val prev = before.getOrNull(before.length - 2)
            if (typed.firstOrNull() == AL_LAKUNA && last != null && isPrefix(last) && prev != null && isConsonant(prev) && !waiting) {
                return Edit(1, typed + last, 0)
            }
            return Edit(0, typed, 0)
        }
        if (waiting) {
            when {
                isConsonant(c) -> return Edit(1, "$c$last", 0)          // ෙ + ව → වෙ
                c == 'එ' && last == KOMBUVA -> return Edit(1, "ඓ", 0) // ෙ + එ → ඓ
                c == KOMBUVA && last == KOMBUVA -> return Edit(1, KOMBU_DEKA.toString(), 1) // ෙ + ෙ → ෛ, ждёт дальше
            }
        }
        if (isPrefix(c)) {
            val attaches = last != null && (isConsonant(last) || last == KOMBUVA)
            // после согласной (или её ෙ: ක ෙ ෙ → කෛ) знак относится к ней, если печатают согласную первой
            if (!visual && attaches) {
                join(before, typed)?.let { return Edit(1, it.toString(), 0) }
                return Edit(0, typed, 0)
            }
            return Edit(0, typed, 1)
        }
        join(before, typed)?.let { return Edit(1, it.toString(), 0) }
        return Edit(0, typed, 0)
    }
}
