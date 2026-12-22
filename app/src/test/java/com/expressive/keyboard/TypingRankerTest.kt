package com.expressive.keyboard

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TypingRankerTest {
    @Test fun quantizedScoresMatchTheTrainingRuntime() {
        val taps = floatArrayOf(4f, 7.5046945f, 10f, 0f, 3f, 6f, 1f, 0.10821228f,
            0.056629967f, 0.3373175f, 0f, 1f, 0f, 0f, 0f, 0f)
        val swipe = floatArrayOf(0.36750641f, 0.0503408f, 0.53859067f, 0.5589366f,
            0.2955138f, 0.26597723f, 0.05389873f, 0.1215248f, 0.52356368f,
            2.8731282f, 1f, 4f, 7.996908f, 1f, 1f, 7.561553f)
        repeat(2) {
            assertEquals(-1.8695483f, TypingWeights.tap.score(taps), 0.0001f)
            assertEquals(-3.0567915f, TypingWeights.swipe.score(swipe), 0.0001f)
        }
    }

    @Test fun calibrationNeedsConsistentCompleteTouchesAndStaysBounded() {
        val profile = TouchCalibration()
        val sample = listOf(KeyTouch(-0.49f, 0.45f), KeyTouch(0.1f, 0.1f), null)
        repeat(100) { profile.observe(sample) }
        assertSame(sample, profile.adjust(sample))
        val right = List(4) { KeyTouch(0.31f, -0.3f) }
        repeat(11) { profile.observe(right) }
        assertSame(sample, profile.adjust(sample))
        profile.observe(right)
        val adjusted = profile.adjust(sample)!!
        assertEquals(KeyTouch(-0.5f, 0.5f), adjusted[0])
        assertEquals(-0.02f, adjusted[1]!!.dx, 0.0001f)
        assertEquals(0.22f, adjusted[1]!!.dy, 0.0001f)
        assertNull(adjusted.last())
        assertNull(profile.adjust(null))
    }

    @Test fun threeNeighborMissesNeedMatchingTouchEvidence() {
        val lang = Languages.EN
        val engine = WordPredictorEngine
        engine.installDictionary(lang, File("src/main/assets/dict/en.txt").readLines())
        val typed = "lrynoard"
        val touches = typed.indices.map { KeyTouch(if (it == 0 || it == 1 || it == 3) -0.48f else 0f, 0f) }
        assertEquals("keyboard", engine.autoCorrectionFor(typed, lang, "NORMAL", touches = touches))
        assertNull(engine.autoCorrectionFor(typed, lang, "NORMAL"))
        assertNull(engine.autoCorrectionFor(typed, lang, "SAFE", touches = touches))
        assertNull(engine.autoCorrectionFor("keyboard", lang, "NORMAL", touches = touches))
    }
}
