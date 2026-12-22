package com.expressive.keyboard

/** Только для слова, начатого клавишей в этом поле. Смена слова уничтожает весь кэш. */
internal class TypedCorrection(private val generation: Int) {
    data class Request(
        val word: String, val language: KeyboardLanguage, val strength: String,
        val previous: String, val previous2: String, val touches: List<KeyTouch?>?
    ) {
        fun calculate() = WordPredictorEngine.correctionForCommit(
            word, language, strength, previous, touches, previous2
        )
    }

    private var hasRegion = false

    /** Вставка в редакторе может снять композицию, не сдвинув курсор. */
    fun lostRegion(start: Int, end: Int, expectedStart: Int, expectedEnd: Int, sameCursor: Boolean): Boolean {
        if (start >= 0 && start == expectedStart && end == expectedEnd) hasRegion = true
        return hasRegion && start < 0 && sameCursor
    }

    private var key: Request? = null
    private var answer: WordPredictorEngine.Correction? = null

    fun request(
        currentGeneration: Int, enabled: Boolean, flags: FieldFlags, word: String,
        language: KeyboardLanguage, strength: String, previous: String,
        context: PredictionContext?, touches: List<KeyTouch?>?
    ): Request? {
        if (generation != currentGeneration || !enabled || !flags.autoCorrect || flags.isPassword ||
            flags.isUri || !language.autoCorrect || word.isEmpty()) return null
        if (context != null && (!context.matchesComposition || !context.atWordBoundary)) return null
        val request = Request(word, language, strength, context?.lastWord ?: previous,
            context?.penultimateWord.orEmpty(), touches)
        if (key?.language !== language || key != request) {
            key = request
            answer = null
        }
        return key
    }

    // Доступ только из главного потока. Фоновая задача получает неизменяемый Request.
    fun remember(request: Request, result: WordPredictorEngine.Correction) {
        if (key === request) answer = result
    }

    fun cached(request: Request) = if (key === request) answer else null

    fun resolve(request: Request) = cached(request) ?: request.calculate()

    fun invalidate() {
        key = null
        answer = null
    }
}
