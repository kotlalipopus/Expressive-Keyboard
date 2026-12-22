package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import kotlin.math.abs

class PlausibleKeysTest {
    private val syllablePairs = (
        "ао еи ея иы еэ юу ёо шщ ьъ зс дт бп вф гк жш цс ия " +
            "ae ei io ou ua ai eo yi ck cs sz sc"
        ).split(' ')

    private fun unindexed(lang: KeyboardLanguage, typed: Char, touch: KeyTouch?): List<Char> {
        val positions = lang.keyPositions
        val origin = positions[typed]
        fun cost(target: Char): Float {
            val p = checkNotNull(origin)
            val q = positions.getValue(target)
            val dx = (p.second + checkNotNull(touch).dx - q.second) / WordPredictorEngine.Typo.sigmaX
            val dy = (p.first + touch.dy - q.first) / WordPredictorEngine.Typo.sigmaY
            return 0.5f * (dx * dx + dy * dy)
        }
        return positions.keys.filter { candidate ->
            if (candidate == typed || !candidate.isLetter()) return@filter false
            val target = positions.getValue(candidate)
            val adjacent = origin != null &&
                abs(origin.first - target.first) <= 1f && abs(origin.second - target.second) <= 1.01f
            if (adjacent) touch == null || cost(candidate) - cost(typed) < 5f
            else syllablePairs.any { (it[0] == typed && it[1] == candidate) || (it[1] == typed && it[0] == candidate) }
        }
    }

    @Test
    fun indexedCandidatesMatchUnindexedOrderAndTouchFiltering() {
        val custom = KeyboardLanguage.EN.withRows(listOf(listOf("q", "r", "t", "e"), listOf("y", "w", "a")))
        val offsets = listOf(-0.49f, -0.24f, 0f, 0.24f, 0.49f)
        val touches = listOf(null) + offsets.flatMap { x -> offsets.map { y -> KeyTouch(x, y) } }
        for (lang in listOf(KeyboardLanguage.EN, KeyboardLanguage.RU, custom)) {
            for (typed in lang.keyPositions.keys + listOf('é', 'ё', 'z', '1')) {
                for (touch in touches) {
                    assertEquals("$lang '$typed' $touch", unindexed(lang, typed, touch), WordPredictorEngine.plausibleKeys(lang, typed, touch))
                }
            }
        }
    }

    @Test
    fun sameLanguageIdDoesNotReusePreviousLayoutGeometry() {
        val stock = KeyboardLanguage.EN
        val custom = stock.withRows(listOf(listOf("q", "r", "t", "e"), listOf("y", "w", "a")))
        assertEquals(stock, custom)
        val expectedStock = unindexed(stock, 'q', null)
        val expectedCustom = unindexed(custom, 'q', null)
        assertNotEquals(expectedStock, expectedCustom)
        repeat(2) {
            assertEquals(expectedStock, WordPredictorEngine.plausibleKeys(stock, 'q', null))
            assertEquals(expectedCustom, WordPredictorEngine.plausibleKeys(custom, 'q', null))
        }
    }
}
