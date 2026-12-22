package com.expressive.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorClearProbeTest {
    @Test fun hostClearAfterMessageChecksBeforeIgnoringSelectionUpdate() {
        assertTrue(EditorClearProbe.isUnexpectedReset(6, 6, 0, 0, -1, -1, 6, 6))
        assertTrue(EditorClearProbe.isUnexpectedReset(5, 5, 0, 0, -1, -1, 6, 6))
        assertTrue(EditorClearProbe.isUnexpectedReset(6, 6, 0, 0, -1, -1, -1, -1))
        assertTrue(EditorClearProbe(4, 17).confirmsEmpty(4, 17, "", ""))
    }

    @Test fun movingCaretBeforeExistingTextDoesNotClearSuggestions() {
        val probe = EditorClearProbe(4, 17)
        assertFalse(probe.confirmsEmpty(4, 17, "", "п"))
        assertFalse(probe.confirmsEmpty(4, 17, "т", ""))
        assertFalse(probe.confirmsEmpty(4, 17, null, ""))
        assertFalse(probe.confirmsEmpty(4, 17, "", null))
    }

    @Test fun expectedBackspaceOrActiveCompositionDoesNotRequestReset() {
        assertFalse(EditorClearProbe.isUnexpectedReset(1, 1, 0, 0, -1, -1, 0, 0))
        assertFalse(EditorClearProbe.isUnexpectedReset(6, 6, 0, 0, 0, 6, 6, 6))
        assertFalse(EditorClearProbe.isUnexpectedReset(5, 5, 6, 6, -1, -1, 6, 6))
    }

    @Test fun delayedClearCannotEraseNextTypedWordOrDifferentEditor() {
        val probe = EditorClearProbe(4, 17)
        assertFalse(probe.confirmsEmpty(4, 18, "", ""))
        assertFalse(probe.confirmsEmpty(5, 17, "", ""))
    }
}
