package com.expressive.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Автоповтор ⌫ в пустом поле не должен вибрировать и слать пустые удаления.
 * Проверяем решение «есть ли что стирать» отдельно от службы ввода.
 */
class BackspaceRepeatHapticsTest {

    /** Поле ввода, которое нельзя спрашивать: любой IPC при быстром повторе — это лишние миллисекунды. */
    private class Ipc {
        var calls = 0
        val answer: () -> Boolean = {
            calls++
            true
        }
    }

    private fun canDelete(
        hasComposing: Boolean = false,
        hasUndo: Boolean = false,
        directTyping: Boolean = false,
        selStart: Int = -1,
        selEnd: Int = -1,
        ipc: Ipc = Ipc()
    ) = canDeleteInEditor(hasComposing, hasUndo, directTyping, selStart, selEnd, ipc.answer)

    @Test
    fun composingAndUndoAlwaysAllowDeleting() {
        for (start in listOf(-1, 0)) {
            val ipc = Ipc()
            assertTrue("composing $start", canDelete(hasComposing = true, selStart = start, selEnd = start, ipc = ipc))
            assertTrue("undo $start", canDelete(hasUndo = true, selStart = start, selEnd = start, ipc = ipc))
            assertTrue("поле не спрошено", ipc.calls == 0)
        }
    }

    @Test
    fun directTypingNeverBlocksBackspace() {
        // TYPE_NULL: терминал (Termux) и игры стирают только через KEYCODE_DEL — запрещать нельзя
        for (sel in listOf(0 to 0, -1 to -1)) {
            val ipc = Ipc()
            assertTrue(
                "directTyping ${sel.first}..${sel.second}",
                canDelete(directTyping = true, selStart = sel.first, selEnd = sel.second, ipc = ipc)
            )
            assertTrue("поле не спрошено", ipc.calls == 0)
        }
    }

    @Test
    fun knownCursorDecidesWithoutAskingTheField() {
        val ipc = Ipc()
        assertTrue("курсор не в начале", canDelete(selStart = 5, selEnd = 5, ipc = ipc))
        assertTrue("выделение 0..3", canDelete(selStart = 0, selEnd = 3, ipc = ipc))
        assertTrue("выделение 3..0", canDelete(selStart = 3, selEnd = 0, ipc = ipc))
        assertFalse("пустое поле 0..0", canDelete(selStart = 0, selEnd = 0, ipc = ipc))
        assertTrue("поле не спрошено", ipc.calls == 0)
    }

    @Test
    fun unknownCursorAsksTheFieldForText() {
        val withText = Ipc()
        assertTrue("есть текст перед курсором", canDelete(selStart = -1, selEnd = -1, ipc = withText))
        assertTrue("поле спрошено", withText.calls == 1)

        val empty = Ipc()
        val answer: () -> Boolean = { empty.calls++; false }
        assertFalse("текста нет", canDeleteInEditor(false, false, false, -1, -1, answer))
        assertTrue("поле спрошено", empty.calls == 1)
    }
}
