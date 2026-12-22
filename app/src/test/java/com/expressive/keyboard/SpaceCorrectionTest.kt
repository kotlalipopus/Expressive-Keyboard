package com.expressive.keyboard

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SpaceCorrectionTest {
    private val engine = WordPredictorEngine
    private fun install(lang: KeyboardLanguage) {
        val code = lang.baseId
        fun lines(suffix: String) = File("src/main/assets/dict/$code$suffix.txt").takeIf { it.exists() }?.readLines().orEmpty()
        val words = if (code == "en") engine.addEnglishContractions(LinkedHashSet(lines(""))).toList() else lines("")
        engine.installDictionary(lang, words, RareWords.parse(lines("_more")),
            lines("_typos").associate { it.substringBefore(' ') to it.substringAfter(' ') },
            testModel(code), lines("_names").toSet(), testModel(code, true))
    }

    @Test fun sameDecisionOnSpaceBeforeAndAfterPrediction() {
        val ru = Languages.RU
        val en = Languages.EN
        engine.clearRejections()
        install(ru)
        install(en)
        for (lang in listOf(ru, en)) {
            val cases = if (lang == ru) listOf(
                "првиет привет", "Првиет Привет", "спсаибо спасибо", "сегоня сегодня", "првет привет",
                "пожлуйста пожалуйста", "телфон телефон", "хоршо хорошо", "привкт привет", "спасибр спасибо",
                "привнт привет", "сеголня сегодня", "раблта работа", "клавитаура клавиатура", "прогармма программа",
                "привет", "всё", "все", "ещё", "еще", "ёжик", "ежик", "мёд", "мед", "ребёнок", "ребенок",
                "Артём", "Алёна", "Злата", "Марк", "Мирон", "Анна", "Кира", "Лёва", "привeт", "тест", "мир",
                "hello", "зна", "спс", "пишу", "тоже", "будет", "Егор",
                "Лея", "Мила", "Катя", "Варя", "Лина", "Люба", "Ася", "Майя", "Василиса",
                "Зоя", "жёлтый", "желтый", "ёлка", "елка", "учёба", "учеба", "ПРИВТ",
                "сколкьо сколько", "встреач встреча", "клавиаутра клавиатура", "прилоежние приложение",
                "интернт интернет", "здарвствуйте здравствуйте", "заврта завтра", "докмуент документ",
                "сообшение сообщение", "клавиаьура клавиатура", "клавитура клавиатура",
                "сегрдня сегодня"
            ) else listOf(
                "teh the", "Teh The", "wrold world", "freind friend", "recieve receive", "helo hello", "hllo hello",
                "thnks thanks", "mesage message", "keybord keyboard", "hellp hello", "gello hello", "tiday today",
                "keyboars keyboard", "tomorroe tomorrow", "hello", "world", "their", "there", "then", "form", "from",
                "its", "well", "were", "ill", "will", "hell", "Bill", "Mark", "Mia", "Liam", "Ava", "Zane",
                "Lea", "Nika", "Jhon", "iPhone", "hеllo", "привет",
                "th", "wht", "cant", "won", "test", "lets", "wont", "goodnight", "incase",
                "TEH", "Ari", "Ayla", "Jade", "Kian", "Kira", "Mila", "Nia", "Luca",
                "Sven", "thier their", "whre where", "becase because", "tommorow tomorrow",
                "beter better", "keybaord keyboard", "languge language", "langauge language",
                "mesasge message", "messahe message", "tomorriw tomorrow", "wroking working"
            )

            var fixed = 0
            var missed = 0
            var kept = 0
            val fastTimes = mutableListOf<Long>()
            val cachedTimes = mutableListOf<Long>()

            fun check(word: String, expected: String, p2: String = "", p: String = "") {
                val touches = word.indices.map { i ->
                    if (word == "hellp" && i == 4) KeyTouch(-0.45f, 0f) else KeyTouch(0f, 0f)
                }
                val context = if (p.isEmpty()) PredictionContext.START
                    else PredictionContext.START.afterSpace(p2).afterSpace(p)
                val typed = TypedCorrection(1)
                fun request() = typed.request(1, true, FieldFlags(), word, lang, "NORMAL", p, context, touches)!!
                val start = System.nanoTime()
                val fast = typed.resolve(request())
                fastTimes += System.nanoTime() - start
                val key = request()
                typed.remember(key, key.calculate())
                engine.predict(word, p, null, lang, false, "NORMAL", true, touches, previous2 = p2)
                val cachedStart = System.nanoTime()
                val slow = typed.resolve(request())
                cachedTimes += System.nanoTime() - cachedStart
                val label = "$p2 $p $word → $expected"
                assertSame(label, typed.cached(key), slow)
                assertEquals(label, fast, slow)
                if (word == "пад" || word == "larer") {
                    val system = SystemSpell.Result(true, false, false, emptyList())
                    assertEquals(expected, engine.mergeSystem(word, fast, system, lang, "NORMAL"))
                }
                val actual = fast.text ?: word
                // Среди синтетических ошибок есть и настоящие слова. Пропуск
                // допустим, подмена третьим словом — нет.
                assertTrue("$label, got $actual", actual == expected || actual == word)
                when {
                    word == expected -> kept++
                    actual == expected -> fixed++
                    else -> missed++
                }
                if (word in listOf("првиет", "teh", "сегоня", "hllo", "привнт", "hellp", "пад", "larer")) {
                    assertEquals(label, expected, actual)
                }
            }

            cases.forEach { check(it.substringBefore(' '), it.substringAfter(' ')) }
            val phrases = if (lang == ru) listOf(
                "я не знаю", "у меня есть", "как у тебя", "все будет хорошо", "я тебя люблю",
                "в самом деле", "у меня нет", "до сих пор", "как твои дела", "на самом деле", "я не могу",
                "в это время", "я очень рад", "мне нужно сделать", "я хочу спать"
            ) else listOf(
                "how are you", "i am running", "on my way", "let me know",
                "see you later", "see you tomorrow", "can you help", "in a minute", "you get there",
                "you doing today", "are you free", "i will call", "help me with", "me know when"
            )
            for (phrase in phrases) {
                val (p2, p, w) = phrase.split(" ")
                for (i in w.indices) {
                    check(w.removeRange(i, i + 1), w, p2, p)
                    val key = lang.keyPositions.getValue(w[i])
                    for ((c, pos) in lang.keyPositions) {
                        if (pos.first == key.first && kotlin.math.abs(pos.second - key.second) in 0.1f..1.1f) {
                            check(w.replaceRange(i, i + 1, c.toString()), w, p2, p)
                        }
                    }
                }
            }
            fun p95(times: List<Long>) = times.sorted()[times.size * 95 / 100] / 1000
            println("$lang fixed=$fixed missed=$missed kept=$kept p95 µs fast=${p95(fastTimes)} cached=${p95(cachedTimes)}")
            assertTrue(fixed >= if (lang == ru) 191 else 199)
            assertEquals(if (lang == ru) 46 else 44, kept)
            val samples = cases.map { it.substringBefore(' ') }
            val fallback = mutableListOf<Long>()
            repeat(30) { n ->
                for (w in samples) {
                    val touches = w.map { KeyTouch(0f, 0f) }
                    val start = System.nanoTime()
                    engine.autoCorrectionFor(w, lang, "NORMAL", "", touches)
                    if (n >= 5) fallback += System.nanoTime() - start
                }
            }
            println("$lang warmed fallback p95 µs ${p95(fallback)}")
        }
    }

    /** Fixed probes across ranks, excluding simulated typos which form actual words. */
    @Test fun frequentWordsAndSingleEdits() {
        val totals = IntArray(4)
        val out = File("build/eval/single-edits.tsv")
        out.parentFile?.mkdirs()
        out.printWriter().use { report ->
            for (lang in listOf(Languages.RU, Languages.EN)) {
                install(lang)
                val words = File("src/main/assets/dict/" + lang.id + ".txt").readLines()
                val known = words.toHashSet()
                val keys = lang.keyPositions
                val sample = words.take(12_000)
                    .filter { word -> word.length in 5..10 && word.all { it.isLetter() && it in keys } }
                    .filterIndexed { i, _ -> i % 5 == 1 }.take(1000)
                for ((j, word) in sample.withIndex()) {
                    val i = (j * 107 + 9) % (word.length - 1)
                    val swap = word.take(i) + word[i + 1] + word[i] + word.drop(i + 2)
                    val miss = word.removeRange(i, i + 1)
                    val key = keys.getValue(word[i])
                    val near = keys.filterValues {
                        it.first == key.first && kotlin.math.abs(it.second - key.second) in 0.1f..1.1f
                    }.keys.toList()
                    if (near.isEmpty()) continue
                    val neighbor = word.replaceRange(i, i + 1, near[j % near.size].toString())
                    val cases = listOf("swap" to swap, "miss" to miss, "near" to neighbor, "valid" to word)
                    for ((kind, typed) in cases) {
                        if (kind != "valid" && typed in known) continue
                        val result = engine.autoCorrectionFor(typed, lang, "NORMAL", "", typed.map { KeyTouch(0f, 0f) })
                        report.println(listOf(lang.id, kind, word, typed, result ?: "-").joinToString("\t"))
                        when {
                            kind == "valid" -> {
                                assertNull(word, result)
                                totals[0]++
                            }
                            result == null -> totals[1]++
                            result.lowercase() == word -> totals[2]++
                            else -> totals[3]++
                        }
                    }
                }
            }
        }
        println("kept, missed, fixed, wrong = " + totals.toList())
        assertEquals(2000, totals[0])
        assertTrue(totals[2] >= 4950)
        assertTrue(totals[3] <= 212)
    }

    @Test fun contextualOmissionsRequireEvidenceAndRespectTheOriginal() {
        val ru = Languages.RU
        val en = Languages.EN
        engine.clearRejections()
        install(ru)
        install(en)
        fun check(lang: KeyboardLanguage, phrase: String, expected: String?) {
            val (older, previous, word) = phrase.split(" ")
            val taps = word.map { KeyTouch(0f, 0f) }
            val typed = TypedCorrection(2)
            val context = PredictionContext.START.afterSpace(older).afterSpace(previous)
            fun request() = typed.request(2, true, FieldFlags(), word, lang, "NORMAL", previous, context, taps)!!
            val request = request()
            assertEquals(phrase, expected, typed.resolve(request).text)
            typed.remember(request, request.calculate())
            assertEquals(phrase, expected, typed.resolve(request()).text)
        }
        check(en, "how are yu", "you")
        check(en, "on my wy", "way")
        check(ru, "до сих пр", "пор")
        check(ru, "в это врем", "время")
        check(en, "how are Yu", null)
        check(en, "how are yo", null)
        check(en, "you get here", null)
        check(ru, "я не мог", null)
        check(ru, "у меня не", null)
        val taps = listOf(KeyTouch(0f, 0f), KeyTouch(0f, 0f))
        assertNull(engine.autoCorrectionFor("yu", en, "NORMAL", "are", taps))
        assertNull(engine.autoCorrectionFor("yu", en, "SAFE", "are", taps, "how"))
        assertNull(engine.autoCorrectionFor("yu", en, "NORMAL", "are", null, "how"))
        engine.rejectCorrection(en, "yu")
        try {
            check(en, "how are yu", null)
        } finally {
            engine.clearRejections()
        }
    }

    @Test fun unambiguousInternalNeighborCanBeHitAtItsCenter() {
        for ((lang, typed, expected) in listOf(
            Triple(Languages.RU, "мрзги", "мозги"), Triple(Languages.EN, "apole", "apple")
        )) {
            install(lang)
            // Android rounds rows and key bounds to pixels. A centre tap can
            // land a few pixels either side, even in a deterministic replay.
            for (dx in listOf(0f, -0.035f, 0.035f)) {
                val taps = typed.map { KeyTouch(dx, 0f) }
                assertEquals("$typed dx=$dx", expected, engine.autoCorrectionFor(typed, lang, "NORMAL", "", taps))
                assertNull(engine.autoCorrectionFor(expected, lang, "NORMAL", "", taps))
            }
        }
    }

    @Test fun localEvidenceCanSurviveASystemDictionaryHit() {
        val sys = SystemSpell.Result(true, false, false, emptyList())
        for ((lang, word, expected) in listOf(
            Triple(Languages.RU, "сегоня", "сегодня"), Triple(Languages.EN, "apole", "apple")
        )) {
            install(lang)
            val taps = word.map { KeyTouch(-0.044f, 0f) }
            val local = engine.correctionForCommit(word, lang, "NORMAL", "", taps, "")
            assertEquals(expected, local.text)
            assertEquals(expected, engine.mergeSystem(word, local, sys, lang, "NORMAL"))
            val uncertain = local.copy(confident = false)
            assertNull(engine.mergeSystem(word, uncertain, sys, lang, "NORMAL"))
        }
        assertNull(engine.autoCorrectionFor("Сегоня", Languages.RU, "NORMAL", "", List(6) { KeyTouch(0f, 0f) }))
    }

    @Test fun unavailableOrChangedContextAndStaleResults() {
        val typed = TypedCorrection(1)
        fun request(context: PredictionContext?, strength: String = "NORMAL", lang: KeyboardLanguage = Languages.EN) =
            typed.request(1, true, FieldFlags(), "larer", lang, strength, "you", context, null)!!
        val old = request(null)
        val context = PredictionContext.read("larer", "you") { "see you larer" }
        val fresh = request(context)
        assertEquals("", old.previous2)
        assertEquals("see", fresh.previous2)
        typed.remember(old, WordPredictorEngine.Correction("are"))
        assertNull(typed.cached(fresh))
        typed.remember(fresh, WordPredictorEngine.Correction(null))
        assertNotNull(typed.cached(request(context)))
        assertNull(typed.cached(request(context, "SAFE")))
        assertNotSame(request(context), request(context, lang = Languages.EN.withRows(emptyList())))
        assertEquals("", request(PredictionContext.read("larer", "you") { "see you. larer" }).previous)
        assertEquals("", request(PredictionContext.read("larer", "you") { "see\nyou larer" }).previous2)
        typed.invalidate()
        val repeated = request(context)
        typed.remember(fresh, WordPredictorEngine.Correction("later"))
        assertNull(typed.cached(repeated))
    }

    @Test fun disabledProtectedAndOtherFieldCannotUseAnExistingAnswer() {
        val typed = TypedCorrection(5)
        fun request(field: Int = 5, enabled: Boolean = true, flags: FieldFlags = FieldFlags(), prefix: String = "") =
            typed.request(field, enabled, flags, "teh", Languages.EN, "NORMAL", "",
                PredictionContext.read("teh", "") { prefix + "teh" }, null)
        val key = request()!!
        typed.remember(key, key.calculate())
        assertEquals("the", typed.resolve(key).text)
        assertNull(request(enabled = false))
        assertNull(request(field = 6))
        assertNull(request(flags = FieldFlags(autoCorrect = false)))
        assertNull(request(flags = FieldFlags(isPassword = true)))
        assertNull(request(flags = FieldFlags(isUri = true)))
        assertNull(request(prefix = "@"))
        assertNull(request(prefix = "pasted"))
    }

    @Test fun pasteCanRemoveCompositionWithoutMovingTheCursor() {
        val typed = TypedCorrection(1)
        assertFalse(typed.lostRegion(-1, -1, 0, 3, true))
        assertFalse(typed.lostRegion(0, 3, 0, 3, true))
        assertFalse(typed.lostRegion(-1, -1, 0, 3, false))
        assertTrue(typed.lostRegion(-1, -1, 0, 3, true))
    }

    @Test fun undoAndProtectedTokensSurviveSystemRecommendation() {
        val lang = Languages.EN
        val sys = SystemSpell.Result(false, true, true, listOf("the"))
        try {
            engine.rejectCorrection(lang, "teh")
            for (word in listOf("teh", "hеllo", "iPhone", "TEH", "lets")) {
                val own = engine.correctionForCommit(word, lang, "NORMAL", "", null, "")
                assertNull(word, engine.mergeSystem(word, own, sys, lang, "NORMAL"))
            }
        } finally {
            engine.clearRejections()
        }
    }
}
