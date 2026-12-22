package com.expressive.keyboard

/** A delayed edit belongs to one editor session, not merely a matching text value. */
internal class PendingEditorWrite<T : Any>(
    private val generation: Int,
    private val editor: T
) {
    fun resolve(currentGeneration: Int, currentEditor: T?): T? =
        currentEditor?.takeIf { currentGeneration == generation && it === editor }
}
