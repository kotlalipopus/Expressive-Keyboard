package com.expressive.keyboard

/** Снимок текста слева от набираемого слова, не более 96 символов. */
internal data class PredictionContext(
    val previous2: String,
    private val before: String,
    val matchesComposition: Boolean,
    val isUrl: Boolean = false
) {
    // A null final character in a matching snapshot means the start of the field.
    val characterBeforeWord: Char? get() = before.lastOrNull()
    val line = before.substringAfterLast('\n').trim()

    val atWordBoundary: Boolean
        get() = before.lastOrNull()?.let { !it.isLetterOrDigit() && it !in "@#/_\\-'’" } ?: true

    // Только соседние слова той же строки, отделённые пробелом от текущего.
    val lastWord: String
        get() = if (before.lastOrNull()?.isWhitespace() == true) line.takeLastWhile(::wordChar) else ""
    val penultimateWord: String
        get() {
            val last = lastWord
            if (last.isEmpty()) return ""
            val prefix = line.dropLast(last.length)
            return if (prefix.lastOrNull()?.isWhitespace() == true) prefix.trimEnd().takeLastWhile(::wordChar) else ""
        }

    private fun wordChar(c: Char) = WordPredictorEngine.isWordChar(c)

    /** Пробел после собственного ввода: для следующего слова уже знаем текст слева. */
    fun afterSpace(committed: String): PredictionContext {
        val tail = (before + committed.takeLast(LIMIT) + " ").takeLast(LIMIT)
        return fromPrefix(tail, committed.substringAfterLast(' '), true, false)
    }

    companion object {
        private const val LIMIT = 96
        private val lastPair = Regex("([\\p{L}\\p{M}'’-]+)\\s+([\\p{L}\\p{M}'’-]+)\\s*$")
        val EMPTY = PredictionContext("", "", false)

        val START = PredictionContext("", "", true)

        fun read(word: String, previous: String, checkUri: Boolean = false, getBefore: (Int) -> CharSequence?): PredictionContext {
            val before = runCatching { getBefore(LIMIT)?.toString()?.takeLast(LIMIT) }.getOrNull()
                ?: return if (checkUri) EMPTY.copy(isUrl = true) else EMPTY
            val matches = word.isNotEmpty() && before.endsWith(word)
            val text = if (matches) before.dropLast(word.length) else before
            // Проверяем весь токен, включая набираемую часть, до обращения к проверке правописания.
            val token = if (checkUri) before.takeLast(64).substringAfterLast(' ').substringAfterLast('\n') else ""
            return fromPrefix(text, previous, matches, '.' in token || '/' in token)
        }

        private fun fromPrefix(text: String, previous: String, matches: Boolean, isUrl: Boolean): PredictionContext {
            val pair = if (previous.isEmpty()) null else lastPair.find(text)
            val previous2 = if (pair != null && pair.groupValues[2].equals(previous, ignoreCase = true)) {
                pair.groupValues[1]
            } else ""
            return PredictionContext(previous2, text, matches, isUrl)
        }
    }
}
