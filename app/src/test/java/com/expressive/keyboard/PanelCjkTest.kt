package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelCjkTest {

    private val py = Composer.PINYIN
    private val kana = Composer.KANA

    /** Нажать клавиши в строке панели (text, cursor) — каждая должна уйти в набор. */
    private fun PanelCjkEditor.type(comp: Composer, text: String, cursor: Int, keys: String): PanelCjkEdit {
        var e = PanelCjkEdit(text, cursor)
        for (k in keys) e = typeChar(comp, e.text, e.cursor, k) ?: error("'$k' не ушла в набор")
        return e
    }

    @Test
    fun pinyinTypingComposesInPlace() {
        val ed = PanelCjkEditor()
        val e = ed.type(py, "", 0, "NiHao")
        assertEquals("nihao", e.text)
        assertEquals(5, e.cursor)
        assertTrue(ed.active)
        assertEquals("nihao", ed.raw)
        assertEquals(0, ed.start)
        assertEquals(5, ed.displayLen)
    }

    @Test
    fun fullCandidateReplacesComposing() {
        val ed = PanelCjkEditor()
        val e = ed.type(py, "", 0, "nihao")
        val r = ed.applyCandidate(py, e.text, e.cursor, CjkCandidate("你好", 5), all = false)!!
        assertEquals("你好", r.text)
        assertEquals(2, r.cursor)
        assertEquals("你好", r.committed)
        assertEquals("nihao", r.usedRaw)
        assertEquals("", r.rest)
        assertNull(r.phrase)
        assertFalse(ed.active)
    }

    @Test
    fun partialCandidateKeepsRestComposingAndReportsPhrase() {
        val ed = PanelCjkEditor()
        val e = ed.type(py, "", 0, "nihao")
        val a = ed.applyCandidate(py, e.text, e.cursor, CjkCandidate("你", 2), all = false)!!
        assertEquals("你hao", a.text)
        assertEquals(4, a.cursor)
        assertEquals("ni", a.usedRaw)
        assertEquals("hao", a.rest)
        assertNull(a.phrase)
        assertTrue(ed.active)
        assertEquals(1, ed.start)
        assertEquals("hao", ed.raw)
        val b = ed.applyCandidate(py, a.text, a.cursor, CjkCandidate("好", 3), all = false)!!
        assertEquals("你好", b.text)
        assertEquals(2, b.cursor)
        assertEquals("hao", b.usedRaw)
        assertEquals("nihao" to "你好", b.phrase)
        assertFalse(ed.active)
    }

    @Test
    fun apostropheJoinerIsTrimmedFromRest() {
        val ed = PanelCjkEditor()
        // ' в начале набора — не разделитель, а обычный символ
        assertNull(ed.typeChar(py, "", 0, '\''))
        val e = ed.type(py, "", 0, "xi'an")
        assertEquals("xi'an", e.text)
        val r = ed.applyCandidate(py, e.text, e.cursor, CjkCandidate("西", 2), all = false)!!
        assertEquals("西an", r.text)
        assertEquals("xi", r.usedRaw)
        assertEquals("an", ed.raw)
        assertEquals(3, r.cursor)
    }

    @Test
    fun middleOfTextInsertionInTranslator() {
        val ed = PanelCjkEditor()
        // «ab |cd» — курсор переводчика посреди текста
        val e = ed.type(py, "ab cd", 3, "ni")
        assertEquals("ab nicd", e.text)
        assertEquals(5, e.cursor)
        assertEquals(3, ed.start)
        val r = ed.applyCandidate(py, e.text, e.cursor, CjkCandidate("你", 2), all = false)!!
        assertEquals("ab 你cd", r.text)
        assertEquals(4, r.cursor)
        val next = ed.type(py, r.text, r.cursor, "h")
        assertEquals("ab 你hcd", next.text)
        assertEquals(5, next.cursor)
        assertEquals(4, ed.start)
    }

    @Test
    fun backspaceDownToEmpty() {
        val ed = PanelCjkEditor()
        val e = ed.type(py, "x", 1, "ni")
        assertEquals("xni", e.text)
        val a = ed.backspace(py, e.text, e.cursor)!!
        assertEquals("xn", a.text)
        assertEquals(2, a.cursor)
        assertTrue(ed.active)
        val b = ed.backspace(py, a.text, a.cursor)!!
        assertEquals("x", b.text)
        assertEquals(1, b.cursor)
        assertFalse(ed.active)
        // набора больше нет — ⌫ стирает уже обычная логика панели
        assertNull(ed.backspace(py, b.text, b.cursor))
    }

    @Test
    fun enterCommitsRawAsIs() {
        val ed = PanelCjkEditor()
        val e = ed.type(py, "", 0, "ni")
        val r = ed.commitRaw(py, e.text, e.cursor)!!
        assertEquals("ni", r.text)
        assertEquals(2, r.cursor)
        assertEquals("ni", r.committed)
        assertFalse(ed.active)
        // следующая буква начинает новый набор после оставленной латиницы
        val next = ed.type(py, r.text, r.cursor, "h")
        assertEquals("nih", next.text)
        assertEquals(2, ed.start)
        assertEquals("h", ed.raw)
    }

    @Test
    fun punctuationCommitsBestCandidateThenFullWidthMark() {
        val ed = PanelCjkEditor()
        val e = ed.type(py, "", 0, "nihao")
        // знак не продолжает набор
        assertNull(ed.typeChar(py, e.text, e.cursor, ','))
        assertNull(ed.typeChar(py, e.text, e.cursor, '1'))
        assertTrue(ed.active)
        // лучший вариант покрыл только «ni» — остаток вставляется как набран
        val r = ed.applyCandidate(py, e.text, e.cursor, CjkCandidate("你", 2), all = true)!!
        assertEquals("你hao", r.text)
        assertEquals("你hao", r.committed)
        assertEquals("ni", r.usedRaw)
        assertEquals("", r.rest)
        assertFalse(ed.active)
        val mark = Cjk.punctuation(py, ",")
        assertEquals("，", mark)
        assertEquals("你hao，", r.text.substring(0, r.cursor) + mark + r.text.substring(r.cursor))
        assertEquals("。", Cjk.punctuation(py, "."))
        assertEquals("？", Cjk.punctuation(py, "?"))
        assertEquals("、", Cjk.punctuation(kana, ","))
    }

    @Test
    fun kanaRomajiDisplay() {
        val ed = PanelCjkEditor()
        assertEquals("k", ed.type(kana, "", 0, "k").text)
        val ka = ed.typeChar(kana, "k", 1, 'a')!!
        assertEquals("か", ka.text)
        assertEquals(1, ka.cursor)
        val e = ed.type(kana, ka.text, ka.cursor, "na")
        assertEquals("かな", e.text)
        assertEquals(2, e.cursor)
        assertEquals("kana", ed.raw)
        assertEquals(2, ed.displayLen)
        // дефис посреди набора — часть ромадзи, а ' — нет
        assertNull(ed.typeChar(kana, e.text, e.cursor, '\''))
        val dash = ed.typeChar(kana, e.text, e.cursor, '-')!!
        assertEquals("kana-", ed.raw)
        assertEquals(Kana.compose("kana-"), dash.text)
        val r = ed.backspace(kana, dash.text, dash.cursor)!!
        val part = ed.applyCandidate(kana, r.text, r.cursor, CjkCandidate("仮", 2), all = false)!!
        assertEquals("仮な", part.text)
        assertEquals("na", ed.raw)
        assertEquals(1, ed.displayLen)
        assertEquals(2, part.cursor)
    }

    @Test
    fun kanaDashOutsideComposingIsNotTaken() {
        assertNull(PanelCjkEditor().typeChar(kana, "", 0, '-'))
    }

    @Test
    fun deleteWordClearsComposing() {
        val ed = PanelCjkEditor()
        val e = ed.type(py, "hello ", 6, "ni")
        val r = ed.clearComposing(py, e.text, e.cursor)!!
        assertEquals("hello ", r.text)
        assertEquals(6, r.cursor)
        assertFalse(ed.active)
        assertNull(ed.clearComposing(py, r.text, r.cursor))
    }

    @Test
    fun recoversAfterExternalClear() {
        val ed = PanelCjkEditor()
        ed.type(py, "", 0, "ni")
        // строку очистили кнопкой × — состояние сбрасывается, новая буква начинает новый набор
        assertFalse(ed.sync(py, "", 0))
        val e = ed.type(py, "", 0, "h")
        assertEquals("h", e.text)
        assertEquals("h", ed.raw)
        assertEquals(0, ed.start)
    }

    @Test
    fun recoversAfterCursorJump() {
        val ed = PanelCjkEditor()
        val e = ed.type(py, "", 0, "nihao")
        // курсор переставили внутрь набора — набранное остаётся латиницей, правки набора не применяются
        assertNull(ed.backspace(py, e.text, 2))
        assertFalse(ed.active)
        assertNull(ed.applyCandidate(py, e.text, 2, CjkCandidate("你", 2), all = false))
        assertNull(ed.commitRaw(py, e.text, 2))
        val next = ed.type(py, e.text, 2, "x")
        assertEquals("nixhao", next.text)
        assertEquals(2, ed.start)
    }

    @Test
    fun recoversAfterExternalEdit() {
        val ed = PanelCjkEditor()
        val e = ed.type(py, "", 0, "nihao")
        assertTrue(ed.sync(py, e.text, e.cursor))
        // текст поменяли со стороны (вставка, мод) — набор не совпадает со строкой
        assertFalse(ed.sync(py, "niXao", 5))
        assertFalse(ed.active)
        ed.type(py, "", 0, "ni")
        assertFalse(ed.sync(py, "n", 1))
    }
}
