package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipboardDismissalTest {
    @Test fun ordinaryTimestampDeduplicatesAcrossProcessesWithoutReadingText() {
        val dismissal = clipboardDismissal(42L, sensitive = false) { error("text must not be read") }
        assertEquals(ClipboardDismissal(seenTimestamp = 42L, persistedTimestamp = 42L), dismissal)
    }

    @Test fun ordinaryUntimedClipCanOnlyBeMatchedInMemory() {
        val dismissal = clipboardDismissal(0L, sensitive = false) { " fake clip " }
        assertEquals(ClipboardDismissal(inMemoryText = "fake clip"), dismissal)
    }

    @Test fun sensitiveClipIsNotReadOrPersistedEvenWhenItHasATimestamp() {
        val dismissal = clipboardDismissal(42L, sensitive = true) { error("sensitive sentinel read") }
        assertEquals(ClipboardDismissal(seenTimestamp = 42L), dismissal)
    }

    @Test fun untimedSensitiveClipIsIgnoredWithoutReadingText() {
        val dismissal = clipboardDismissal(0L, sensitive = true) { error("sensitive sentinel read") }
        assertEquals(ClipboardDismissal(), dismissal)
    }

    @Test fun removingAnOldTileDoesNotMarkNewSystemTimestampAsDismissed() {
        val dismissal = clipboardDismissal(42L, sensitive = false, removedText = "old", syncedTimestamp = 41L) {
            error("a newer copy must stay untouched even if the text is identical")
        }
        assertEquals(ClipboardDismissal(), dismissal)
    }

    @Test fun removingAnOldTileDoesNotDismissDifferentTextWithTheSameTimestamp() {
        val dismissal = clipboardDismissal(42L, sensitive = false, removedText = "old", syncedTimestamp = 42L) {
            "new"
        }
        assertEquals(ClipboardDismissal(), dismissal)
    }

    @Test fun removingTheCurrentTimedTileMarksOnlyItsMatchingTimestamp() {
        val dismissal = clipboardDismissal(42L, sensitive = false, removedText = "current", syncedTimestamp = 42L) {
            " current "
        }
        assertEquals(ClipboardDismissal(seenTimestamp = 42L, persistedTimestamp = 42L), dismissal)
    }

    @Test fun removingTheCurrentUntimedTileMarksOnlyMatchingTextInMemory() {
        val dismissal = clipboardDismissal(0L, sensitive = false, removedText = "current") { " current " }
        assertEquals(ClipboardDismissal(inMemoryText = "current"), dismissal)
    }

    @Test fun removingAnOldUntimedTileDoesNotDismissDifferentText() {
        val dismissal = clipboardDismissal(0L, sensitive = false, removedText = "old") { "new" }
        assertEquals(ClipboardDismissal(), dismissal)
    }

    @Test fun removingOneTileNeverDismissesOrReadsSensitiveSystemClip() {
        val dismissal = clipboardDismissal(42L, sensitive = true, removedText = "old", syncedTimestamp = 42L) {
            error("sensitive sentinel read")
        }
        assertEquals(ClipboardDismissal(), dismissal)
    }
}
