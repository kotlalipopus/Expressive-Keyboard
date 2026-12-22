package com.expressive.keyboard

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TypingCoverageTest {
    private val engine = WordPredictorEngine
    private fun load(lang: KeyboardLanguage) {
        val code = lang.baseId
        fun lines(suffix: String) = File("src/main/assets/dict/$code$suffix.txt").takeIf { it.exists() }?.readLines().orEmpty()
        val words = if (code == "en") engine.addEnglishContractions(LinkedHashSet(lines(""))).toList() else lines("")
        engine.installDictionary(lang, words, RareWords.parse(lines("_more")),
            lines("_typos").associate { it.substringBefore(' ') to it.substringAfter(' ') },
            testModel(code), lines("_names").toSet(), testModel(code, true))
    }

    @Test fun contextualTyping() {
        val ru = Languages.RU
        val en = Languages.EN
        engine.clearRejections()
        load(ru)
        load(en)
        val results = ArrayList<String>()
        val errors = ArrayList<String>()
        fun replay(lang: KeyboardLanguage, cases: String) {
            for (line in cases.trimIndent().lines()) {
                val parts = line.substringBefore("=").split(" ")
                val input = parts.last()
                val target = line.substringAfter("=",input)
                val before = parts.getOrNull(parts.size - 2).orEmpty()
                val before2 = parts.getOrNull(parts.size - 3).orEmpty()
                val context = PredictionContext.START.afterSpace(before2).afterSpace(before)
                val typed = TypedCorrection(1)
                val touches = List(input.length) { KeyTouch(0f, 0f) }
                fun request() = typed.request(1, true, FieldFlags(), input, lang, "NORMAL", before, context, touches)!!
                val key = request()
                val fast = typed.resolve(key)
                typed.remember(key, key.calculate())
                assertEquals(line, fast, typed.resolve(request()))
                val got = fast.text ?: input
                if (got != target) errors.add("$line -> $got")
                results.add("$line -> $got " + if (got == target) "ok" else "miss")
            }
        }
        replay(ru, """
            какдела=как дела
            яне
            ятебя=я тебя
            уменя=у меня
            ябуду=я буду
            немогу=не могу
            незнаю=не знаю
            тебенадо=тебе надо
            всёхорошо=всё хорошо
            спасибоогромное=спасибо огромное
            добрыйдень=добрый день
            гдеже=где же
            я еду дамой=домой
            рад тебя видет=видеть
            нужно куить=купить
            как твои дкла=дела
            интеренсо=интересно
            здравствуте=здравствуйте
            пожалуста=пожалуйста
            првиет=привет
            понравиолсь=понравилось
            здраствуйте=здравствуйте
            позваню=позвоню
            насчёт
            сначала
            сейчас
            спасибо
            Яна
            Яне
            Какты
            КакДела
            яма
            подъезд
            я вижу даму
            люблю лето
            приложение Telegram
            завтра созвонимся
            сегодня хорошая погода
        """)
        replay(en, """
            howare=how are
            thankyou=thank you
            seeyou=see you
            goodmorning=good morning
            ilove=i love
            areyou=are you
            youare=you are
            i am going hone=home
            how are yuo=you
            see you tomorow=tomorrow
            definately=definitely
            recieve=receive
            mesage=message
            wrold=world
            cant
            goodnight
            inside
            everyday
            somehow
            maybe
            into
            Mark
            MyWay
            YouAre
            WhatIf
            going hone
            let's hone
            we should hone
            this is fine
            my home
            YouTube
        """)
        val out = File("build/eval/coverage.txt")
        out.parentFile?.mkdirs()
        out.writeText(results.joinToString("\n"))
        assertTrue(errors.toString(), errors.isEmpty())
        assertNull(engine.autoCorrectionFor("яне", ru, "NORMAL"))
        assertNull(engine.autoCorrectionFor("howare", en, "SAFE"))
        assertNull(engine.autoCorrectionFor("какдела", ru, "SAFE"))
    }
}
