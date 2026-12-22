package com.expressive.keyboard

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max

/** Сеть получает только геометрию, цену правки и частоту. Строки в неё не передаются. */
internal fun tapFeatures(
    typed: String, candidate: WordPredictorEngine.Candidate, touches: List<KeyTouch?>, english: Boolean
): FloatArray {
    val target = candidate.word
    val n = typed.length
    var edges = 0
    var spread = 0f
    var peak = 0f
    var changed = 0f
    var differences = 0
    var prefix = 0
    var suffix = 0
    while (prefix < minOf(n, target.length) && typed[prefix] == target[prefix]) prefix++
    while (suffix < minOf(n, target.length) - prefix &&
        typed[n - 1 - suffix] == target[target.lastIndex - suffix]) suffix++
    for (i in typed.indices) {
        val touch = touches[i] ?: continue
        val edge = max(abs(touch.dx), abs(touch.dy))
        if (edge >= 0.35f) edges++
        spread += touch.dx * touch.dx + touch.dy * touch.dy
        peak = max(peak, edge)
        if (target.length == n && typed[i] != target[i]) {
            differences++
            changed += edge
        }
    }
    return floatArrayOf(
        candidate.cost, ln(1f + candidate.rank / 20f), n.toFloat(), (target.length - n).toFloat(),
        prefix.toFloat(), suffix.toFloat(), differences.toFloat(), changed, spread / n, peak,
        edges.toFloat(), if (english) 1f else 0f,
        if (candidate.cost == WordPredictorEngine.Typo.swap) 1f else 0f,
        if (candidate.cost == WordPredictorEngine.Typo.insDouble) 1f else 0f,
        if (prefix == 0) 1f else 0f, if (suffix == 0) 1f else 0f
    )
}
