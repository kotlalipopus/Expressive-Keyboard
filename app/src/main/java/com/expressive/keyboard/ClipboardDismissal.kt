package com.expressive.keyboard

/** A dismissal persisted between IME processes contains only the time of an ordinary copy. */
internal data class ClipboardDismissal(
    val seenTimestamp: Long? = null,
    val persistedTimestamp: Long? = null,
    val inMemoryText: String? = null,
)

internal fun clipboardDismissal(
    timestamp: Long,
    sensitive: Boolean,
    removedText: String? = null,
    syncedTimestamp: Long = 0L,
    readText: () -> String?,
): ClipboardDismissal {
    val stamp = timestamp.takeIf { it > 0L }
    if (sensitive) return ClipboardDismissal(seenTimestamp = stamp.takeIf { removedText == null })
    if (removedText == null && stamp != null) {
        return ClipboardDismissal(seenTimestamp = stamp, persistedTimestamp = stamp)
    }
    // A copy made after the last sync is not the selected tile, even with identical text.
    if (stamp != null && stamp != syncedTimestamp) return ClipboardDismissal()
    val text = readText()?.trim()?.takeIf { it.isNotEmpty() }
    if (removedText != null && text != removedText) return ClipboardDismissal()
    return if (stamp != null) ClipboardDismissal(seenTimestamp = stamp, persistedTimestamp = stamp)
    else ClipboardDismissal(inMemoryText = text)
}
