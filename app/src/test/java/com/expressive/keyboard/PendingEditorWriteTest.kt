package com.expressive.keyboard

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PendingEditorWriteTest {
    private data class DummyEditor(val text: String)

    @Test fun delayedWriteCanReturnToItsOriginalEditor() {
        val original = DummyEditor("example draft")
        assertSame(original, PendingEditorWrite(4, original).resolve(4, original))
    }

    @Test fun identicalTextInADifferentEditorDoesNotAcceptTheWrite() {
        val original = DummyEditor("same draft")
        val other = DummyEditor("same draft")
        assertNull(PendingEditorWrite(4, original).resolve(4, other))
        assertNull(PendingEditorWrite(4, original).resolve(5, other))
    }

    @Test fun aReusedEditorObjectInANewSessionDoesNotAcceptTheOldWrite() {
        val reused = DummyEditor("example draft")
        assertNull(PendingEditorWrite(4, reused).resolve(5, reused))
    }

    @Test fun aFinishedEditorDoesNotAcceptTheWrite() {
        assertNull(PendingEditorWrite(4, DummyEditor("example draft")).resolve(4, null))
    }
}
