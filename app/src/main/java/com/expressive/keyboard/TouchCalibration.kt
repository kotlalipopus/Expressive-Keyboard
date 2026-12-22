package com.expressive.keyboard

/** Per-layout and per-key running means, kept in memory without words or event history. */
internal class TouchCalibration {
    private class Bias {
        var count = 0
        var x = 0f
        var y = 0f

        fun add(point: KeyTouch) {
            count = minOf(count + 1, 128)
            x += (point.dx.coerceIn(-0.4f, 0.4f) - x) / count
            y += (point.dy.coerceIn(-0.4f, 0.4f) - y) / count
        }
    }

    private val global = Bias()
    private val byKey = HashMap<Char, Bias>()

    fun observe(points: List<KeyTouch?>, word: String = "") {
        if (points.size < 3 || points.any { it == null }) return
        points.forEachIndexed { index, point ->
            if (point == null || !point.dx.isFinite() || !point.dy.isFinite()) return@forEachIndexed
            global.add(point)
            if (points.size == word.length && word[index].isLetter()) {
                byKey.getOrPut(word[index].lowercaseChar()) { Bias() }.add(point)
            }
        }
    }

    fun adjust(points: List<KeyTouch?>?, word: String = ""): List<KeyTouch?>? {
        if (points == null || global.count < 48) return points
        return points.mapIndexed { i, point ->
            if (point == null) return@mapIndexed null
            val key = if (points.size == word.length) byKey[word[i].lowercaseChar()] else null
            val weight = ((key?.count ?: 0) - 8).coerceIn(0, 32) / 40f
            fun offset(mean: Float, local: Float?) =
                ((mean + ((local ?: mean) - mean) * weight) * 0.7f).coerceIn(-0.12f, 0.12f)
            KeyTouch(
                (point.dx - offset(global.x, key?.x)).coerceIn(-0.5f, 0.5f),
                (point.dy - offset(global.y, key?.y)).coerceIn(-0.5f, 0.5f)
            )
        }
    }
}
