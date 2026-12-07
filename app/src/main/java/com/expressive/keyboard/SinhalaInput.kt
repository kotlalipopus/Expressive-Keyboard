package com.expressive.keyboard

/**
 * Сингальский (раскладка Wijesekara): буквы, которых нет на клавишах, собираются из двух нажатий — как на
 * пишущей машинке и в Wijesekara для Windows. අ + ැ → ඇ, එ + ් → ඒ, ක + ෙ + ා → කො. Без этого в поле оставались
 * два отдельных знака (අැ), которые выглядят похоже, но это не та буква: поиск и проверка слов её не находят.
 */
object SinhalaInput {
    /** Прошлый знак + нажатый → одна буква. */
    private val JOIN: Map<String, Char> = mapOf(
        // самостоятельные гласные
        "\u0D85\u0DCF" to '\u0D86', // අ + ා → ආ
        "\u0D85\u0DD0" to '\u0D87', // අ + ැ → ඇ
        "\u0D85\u0DD1" to '\u0D88', // අ + ෑ → ඈ
        "\u0D8B\u0DDF" to '\u0D8C', // උ + ෟ → ඌ
        "\u0D91\u0DCA" to '\u0D92', // එ + ් → ඒ
        "\u0D94\u0DCA" to '\u0D95', // ඔ + ් → ඕ
        "\u0D94\u0DDF" to '\u0D96', // ඔ + ෟ → ඖ
        "\u0D8D\u0DD8" to '\u0D8E', // ඍ + ෘ → ඎ
        // огласовки после согласной: ක + ෙ + ා → කො
        "\u0DD9\u0DCF" to '\u0DDC', // ෙ + ා → ො
        "\u0DD9\u0DCA" to '\u0DDA', // ෙ + ් → ේ
        "\u0DDC\u0DCA" to '\u0DDD', // ො + ් → ෝ
        "\u0DD9\u0DD9" to '\u0DDB', // ෙ + ෙ → ෛ
        "\u0DD9\u0DDF" to '\u0DDE', // ෙ + ෟ → ෞ
        "\u0DD8\u0DD8" to '\u0DF2', // ෘ + ෘ → ෲ
        "\u0DDF\u0DDF" to '\u0DF3'  // ෟ + ෟ → ෳ
    )

    /**
     * Что вставить вместо последнего знака [before], если нажат [typed]; null — вставлять как обычно.
     * Заменяется всегда ровно один знак перед курсором.
     */
    fun join(before: CharSequence, typed: String): Char? {
        val prev = before.lastOrNull() ?: return null
        val c = typed.singleOrNull() ?: return null
        return JOIN["$prev$c"]
    }

    /** [word] с нажатым [typed]: соединённая буква или просто дописанный знак. */
    fun append(word: String, typed: String): String =
        join(word, typed)?.let { word.dropLast(1) + it } ?: (word + typed)
}
