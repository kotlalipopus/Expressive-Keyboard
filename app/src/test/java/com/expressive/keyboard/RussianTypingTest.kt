package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import java.io.File
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RussianTypingTest {
    private val engine = WordPredictorEngine
    private val lang = Languages.RU
    private val words = """
        вертит верить крутит крутишь повертеть поверить вертеть вертел вертится вертелся
        крутится крутиться покрутить выкрутить накрутить перевернуть перевернёт переворачивает свернуть сворачивает
        сворачивать подписать подписывать подписывает отписаться подписаться переписать записать написать записывает
        пишет писала напишет напишут приходит приходят уходит уходишь выходить заходить
        заходит проходил проходила выходит пришёл придёт приедет поедет поехать приехать
        уехать переехать поедешь заедешь приедешь придёшь возьму возьмёшь отправить отправит
        отправляю отправишь отправляешь ответит ответить ответишь ответили отвечать отвечает сделает
        сделают сделать делает делать делаешь расскажет расскажу рассказывать рассказал рассказывает
        покажет покажу показать смотрит смотрят смотреть посмотри посмотрим разбирается разбираются
        разбираться разобраться надеюсь надеется надеяться готовится готовиться готовишь работает работаем
        работать заработал заработала прочитать почитать прочитал прочитала дочитать переключает переключить
        переключается включить выключить включается выключается клавиатура клавиатурой клавиатуре приложение приложения
        сообщения сообщение словами исправляет исправить исправление исправления исправляешь исправляем опечатки
        опечатку опечаток сегодня завтра пожалуйста спасибо хорошо здравствуйте добрый очень
        привет сейчас почему чтобы конечно потом русский русском русского русскому
    """.trim().split(Regex("\\s+"))

    @Test fun inflectionsAndAffixes() {
        val root = File("src/main/assets/dict")
        fun lines(suffix: String) = File(root, "ru$suffix.txt").readLines()
        val frequent = lines("")
        val main = frequent.toHashSet()
        val rare = RareWords.parse(lines("_more"))
        engine.installDictionary(lang, frequent, rare,
            lines("_typos").associate { it.substringBefore(' ') to it.substringAfter(' ') },
            testModel("ru"), lines("_names").toSet(), testModel("ru", true))
        val typo = "испарвляет"
        val touches = List(typo.length) { KeyTouch(0f, 0f) }
        assertNull(engine.autoCorrectionFor(typo, lang, "SAFE", "", touches))
        assertNull(engine.autoCorrectionFor(typo, lang, "NORMAL", ""))
        assertNull(engine.autoCorrectionFor(typo.replaceFirstChar { it.uppercase() }, lang, "NORMAL", "", touches))
        val lex = engine.glideLexicon(lang)
        val keys = lang.keyPositions.filterKeys(Char::isLetter)
            .mapValues { (_, p) -> Offset(50 + p.second * 100, 80 + p.first * 165) }
        val replay = SwipeAccuracyTest()
        fun path(word: String) = word.map { keys.getValue(it) }
        val candidates = mapOf("опечатки" to 0f, "отпечатки" to 0f)
        fun missed(word: String) = GlideDecoder.prepareContext(path(word), keys, 94f)!!
            .missedEdge("отпечатки", candidates)
        assertTrue(missed("опечатки"))
        assertFalse(missed("отпечатки"))
        val native = System.getProperty("swipe.native") == "true"
        val field = NeuralSwipeDecoder::class.java.getDeclaredField("nativeHandle").apply { isAccessible = true }
        val previous = field.getLong(null)
        val handle = if (native) NeuralSwipeNative.nativeLoad(File("src/main/assets/ml/swipe-model.bin").readBytes()) else 0L
        if (native) check(handle != 0L)
        val out = File("build/eval/russian.tsv")
        out.parentFile?.mkdirs()
        try {
            field.setLong(null, handle)
            out.printWriter().use { file ->
                var corrected = 0
                var wrong = 0
                fun tap(word: String, kind: String, typed: String) {
                    val taps = List(typed.length) { KeyTouch(0f, 0f) }
                    val result = engine.autoCorrectionFor(typed, lang, "NORMAL", "", taps) ?: typed
                    if (kind == "valid") assertEquals(word, result)
                    else if (result.replace('ё', 'е') == word.replace('ё', 'е')) corrected++
                    else if (result != typed) wrong++
                    if (typed == "испарвляет") assertEquals("исправляет", result)
                    file.println("$kind $word $typed $result ${word in main}")
                }
                for (word in words) {
                    tap(word, "valid", word)
                    for (i in 1 until word.lastIndex) {
                        tap(word, "omit", word.removeRange(i,i+1))
                        if (word[i] != word[i+1]) tap(word, "swap",
                            word.take(i) + word[i+1] + word[i] + word.drop(i+2))
                    }
                }
                assertTrue("corrected=$corrected", corrected >= 1440)
                assertTrue("wrong=$wrong", wrong <= 67)
                for (profile in 0..2) {
                    val r = Random(62152 + profile)
                    for (word in words) {
                        val path = replay.trace(word, keys, r, profile, variableSpeed = true)
                        val times = path.indices.map { it * 9.0 }
                        val start = System.nanoTime()
                        val res = HybridSwipeDecoder.decode(path, times, keys, 94f, lex, "ru")
                        val us = (System.nanoTime()-start)/1000
                        if (native && profile < 2 && word in listOf("вертит", "верить", "выключается", "включается")) {
                            assertEquals("profile=$profile $word $res", word, res.firstOrNull())
                        }
                        file.println("swipe$profile $word - ${res.firstOrNull()} ${word in main} $us ${res.joinToString("/")}")
                    }
                }
            }
            if (native) {
                val excluded = File("src/test/resources/phrases_ru.txt").readLines()
                    .flatMap { it.lowercase().split(" ") }.toSet() + words
                // Keep the two rates separate. An equal number of rare and
                // frequent words does not represent their mix in conversation.
                File("build/eval/russian-sample.tsv").printWriter().use { outSample ->
                    fun sample(pool: List<String>, name: String, seed: Int, minimum: Int) {
                        val eligible = pool.filter { w -> w.length in 5..14 && w !in excluded &&
                            w.all { it in keys } && w.toSet().size > 1 }
                        var hits = 0
                        for (profile in 1..2) {
                            val random = Random(seed + profile)
                            val cases = eligible.shuffled(random).take(200)
                            assertEquals(200, cases.size)
                            for (word in cases) {
                                val trace = replay.trace(word, keys, random, profile, variableSpeed = true)
                                val times = trace.indices.map { it * 9.0 }
                                val best = HybridSwipeDecoder.decode(trace, times, keys, 94f, lex, "ru").firstOrNull()
                                if (best == word) hits++
                                outSample.println("$name $profile $word $best")
                            }
                        }
                        assertTrue("$name hits=$hits", hits >= minimum)
                    }
                    sample(frequent, "main", 813756, 355)
                    sample(rare.sortedBy { it.second }.take(90_000).map { it.first }, "rare", 813791, 165)
                }
            }
        } finally {
            field.setLong(null, previous)
            if (native) NeuralSwipeNative.nativeFree(handle)
        }
    }
}
