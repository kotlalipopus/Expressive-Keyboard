package com.expressive.keyboard

/**
 * Правка строки панели после нажатия: новый текст и курсор. Для выбора варианта — ещё что вставлено,
 * какая часть набора на это ушла, что осталось набирать и фраза, собранная по частям из одного набора
 * (её стоит запомнить целиком).
 */
data class PanelCjkEdit(
    val text: String,
    val cursor: Int,
    val committed: String = "",
    val usedRaw: String = "",
    val rest: String = "",
    val phrase: Pair<String, String>? = null
)

/**
 * Пиньинь и ромадзи в строке панели (переводчик, поиск эмодзи и GIF, запрос ИИ, поле мода). У панели нет
 * InputConnection с composing-текстом, поэтому набираемый кусок строки — начало [start], длина [displayLen]
 * и набранная латиница [raw] — отслеживается здесь. Только строки, без Android: проверяется тестами.
 *
 * Перед каждой правкой [sync] сверяет состояние со строкой: если её очистили, курсор переставили или текст
 * поменяли со стороны, набор сбрасывается, а уже показанное остаётся в строке как есть.
 */
class PanelCjkEditor {
    var start = -1
        private set
    var raw = ""
        private set
    var displayLen = 0
        private set
    private var phraseRaw = ""
    private val phrase = StringBuilder()
    private var pieces = 0

    val active: Boolean get() = start >= 0 && raw.isNotEmpty()

    fun reset() {
        start = -1
        raw = ""
        displayLen = 0
        phraseRaw = ""
        phrase.setLength(0)
        pieces = 0
    }

    /** Набор ещё соответствует строке и курсор стоит в его конце; иначе состояние сбрасывается. */
    fun sync(comp: Composer, text: String, cursor: Int): Boolean {
        val end = start + displayLen
        val ok = active && end <= text.length && cursor == end && text.substring(start, end) == Cjk.display(comp, raw)
        if (!ok) reset()
        return ok
    }

    /** Латинская буква (а посреди набора ещё ' в пиньине и - в ромадзи) продолжает набор; null — символ не для набора. */
    fun typeChar(comp: Composer, text: String, cursor: Int, ch: Char?): PanelCjkEdit? {
        val composing = sync(comp, text, cursor)
        val latin = ch != null && (ch in 'a'..'z' || ch in 'A'..'Z')
        val joiner = composing && ((ch == '\'' && comp == Composer.PINYIN) || (ch == '-' && comp == Composer.KANA))
        if (ch == null || (!latin && !joiner)) return null
        if (!composing) {
            start = cursor.coerceIn(0, text.length)
            displayLen = 0
        }
        raw += ch.lowercaseChar()
        return replaceComposing(comp, text)
    }

    /**
     * Вариант заменяет набранное. Если он покрыл только начало, остаток продолжает набираться;
     * с [all] (перед знаком препинания) остаток вставляется как показан и набор заканчивается.
     */
    fun applyCandidate(comp: Composer, text: String, cursor: Int, candidate: CjkCandidate, all: Boolean): PanelCjkEdit? {
        if (!sync(comp, text, cursor)) return null
        val r = raw
        var rest = r.drop(candidate.consumed.coerceIn(0, r.length)).trimStart('\'')
        val usedRaw = r.substring(0, r.length - rest.length).trimEnd('\'')
        var committed = candidate.text
        if (all && rest.isNotEmpty()) {
            committed += Cjk.display(comp, rest)
            rest = ""
        }
        if (pieces == 0) phraseRaw = r
        phrase.append(candidate.text)
        pieces++
        val whole = if (rest.isEmpty() && pieces > 1) phraseRaw to phrase.toString() else null
        val before = text.substring(0, start) + committed
        val after = text.substring(start + displayLen)
        if (rest.isEmpty()) {
            reset()
            return PanelCjkEdit(before + after, before.length, committed, usedRaw, "", whole)
        }
        val shown = Cjk.display(comp, rest)
        start = before.length
        raw = rest
        displayLen = shown.length
        return PanelCjkEdit(before + shown + after, start + displayLen, committed, usedRaw, rest)
    }

    /** ⌫ стирает последнюю набранную букву; когда набор пуст, его кусок уходит из строки. */
    fun backspace(comp: Composer, text: String, cursor: Int): PanelCjkEdit? {
        if (!sync(comp, text, cursor)) return null
        raw = raw.dropLast(1)
        if (raw.isNotEmpty()) return replaceComposing(comp, text)
        val at = start
        val out = text.removeRange(at, at + displayLen)
        reset()
        return PanelCjkEdit(out, at)
    }

    /** Набранное остаётся в строке как показано (латиница пиньиня или кана), набор заканчивается. */
    fun commitRaw(comp: Composer, text: String, cursor: Int): PanelCjkEdit? {
        if (!sync(comp, text, cursor)) return null
        val shown = text.substring(start, start + displayLen)
        reset()
        return PanelCjkEdit(text, cursor, committed = shown)
    }

    /** Набираемое слово стирается целиком (удаление слова). */
    fun clearComposing(comp: Composer, text: String, cursor: Int): PanelCjkEdit? {
        if (!sync(comp, text, cursor)) return null
        val at = start
        val out = text.removeRange(at, at + displayLen)
        reset()
        return PanelCjkEdit(out, at)
    }

    private fun replaceComposing(comp: Composer, text: String): PanelCjkEdit {
        val shown = Cjk.display(comp, raw)
        val out = text.substring(0, start) + shown + text.substring(start + displayLen)
        displayLen = shown.length
        return PanelCjkEdit(out, start + shown.length)
    }
}
