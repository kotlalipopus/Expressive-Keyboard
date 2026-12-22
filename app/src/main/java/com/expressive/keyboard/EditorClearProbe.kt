package com.expressive.keyboard

/** A cleared message is an empty editor, not just a caret at offset zero. */
internal class EditorClearProbe(
    private val generation: Int,
    private val revision: Int
) {
    fun confirmsEmpty(
        currentGeneration: Int,
        currentRevision: Int,
        before: CharSequence?,
        after: CharSequence?
    ): Boolean = generation == currentGeneration && revision == currentRevision &&
        before?.isEmpty() == true && after?.isEmpty() == true

    companion object {
        fun isUnexpectedReset(
            oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int,
            candidatesStart: Int, candidatesEnd: Int, expectedStart: Int, expectedEnd: Int
        ): Boolean = newStart == 0 && newEnd == 0 && candidatesStart < 0 && candidatesEnd < 0 &&
            (expectedStart != 0 || expectedEnd != 0) &&
            (oldStart > 0 || oldEnd > 0 || expectedStart > 0 || expectedEnd > 0)
    }
}
