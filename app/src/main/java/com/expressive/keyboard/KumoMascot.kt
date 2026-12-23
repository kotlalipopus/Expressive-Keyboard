@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.expressive.keyboard

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath
import com.google.android.material.color.utilities.Hct
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// ============================================================================
// ТОЧНЫЙ 1:1 ПОРТ KUMO, HCT ACCENTCHROME И AGSL AURA ИЗ EXPRESSIVE LAUNCHER
// ============================================================================

@Immutable
internal class KumoAccentColors(
    val panel: Color,
    val onPanel: Color,
    val field: Color,
    val onField: Color,
    val pill: Color,
    val onPill: Color,
    val sheet: Color,
    val onSheet: Color,
    val dark: Boolean
)

internal fun Color.isAchromatic(): Boolean {
    val argb = toArgb()
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    return maxOf(r, g, b) - minOf(r, g, b) <= 4
}

@Composable
internal fun kumoAccentColors(): KumoAccentColors {
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < 0.5f
    val primary = cs.primary
    return remember(primary, dark) {
        val seed = Hct.fromInt(primary.toArgb())
        val mono = primary.isAchromatic()
        val hue = seed.hue
        val c = if (mono) 0.0 else seed.chroma.coerceAtMost(40.0)
        fun t(tone: Int, chroma: Double = c) = Color(Hct.from(hue, if (mono) 0.0 else chroma, tone.toDouble()).toInt())
        if (dark) KumoAccentColors(
            panel = t(16, c * 0.5), onPanel = t(92, c * 0.3),
            field = t(34, c * 0.82), onField = t(96, c * 0.2),
            pill = t(86, c * 0.5), onPill = t(15),
            sheet = t(7, c * 0.35), onSheet = t(92, c * 0.2),
            dark = true
        ) else KumoAccentColors(
            panel = t(20), onPanel = t(92, c * 0.6),
            field = t(92, c * 0.6), onField = t(15),
            pill = t(40), onPill = Color.White,
            sheet = t(88, c * 0.46), onSheet = t(13, c * 0.42),
            dark = false
        )
    }
}

enum class KumoStyle(
    val id: String,
    val title: String,
    val previewTop: Color = Color(0xFF4264F0),
    val previewBottom: Color = Color(0xFFA7D4FF)
) {
    CLASSIC_BLUE("CLASSIC_BLUE", "Классический", Color(0xFF4264F0), Color(0xFFA7D4FF)),
    THEME_ADAPTIVE("THEME_ADAPTIVE", "Под тему", Color(0xFF6750A4), Color(0xFFD0BCFF));

    companion object {
        fun from(id: String): KumoStyle = entries.firstOrNull { it.id == id } ?: CLASSIC_BLUE

        @Suppress("UNUSED_PARAMETER")
        fun resolve(id: String, isSupporter: Boolean): KumoStyle = from(id)
    }
}

enum class MascotEmotion(val wireName: String) {
    NEUTRAL("neutral"),
    HAPPY("happy"),
    EXCITED("excited"),
    SAD("sad"),
    ANGRY("angry"),
    ANNOYED("annoyed"),
    SURPRISED("surprised"),
    CONFUSED("confused"),
    EMBARRASSED("embarrassed"),
    CURIOUS("curious"),
    BORED("bored"),
    SLEEPY("sleepy"),
    FOCUSED("focused"),
    IRONIC("ironic"),
    SCARED("scared"),
    LOVE("love"),
    PROUD("proud"),
    PLAYFUL("playful"),
    CALM("calm");

    companion object {
        fun fromWire(value: String?): MascotEmotion =
            entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) } ?: NEUTRAL
    }
}

enum class MascotGaze(val wireName: String) {
    CENTER("center"), UP("up"), DOWN("down"), LEFT("left"), RIGHT("right"), INPUT("input"), USER("user"), AWAY("away");

    companion object {
        fun fromWire(value: String?): MascotGaze =
            entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) } ?: USER
    }
}

enum class MascotGesture(val wireName: String) {
    NONE("none"), NOD("nod"), SHAKE("shake"), BOUNCE("bounce"), SPIN("spin"),
    SHIVER("shiver"), YAWN("yawn"), TILT("tilt"), WINK("wink"), CELEBRATE("celebrate");

    companion object {
        fun fromWire(value: String?): MascotGesture =
            entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) } ?: NONE
    }
}

enum class MascotActivity {
    IDLE, LISTENING, THINKING, SPEAKING, SUCCESS, ERROR
}

@Immutable
data class MascotExpression(
    val emotion: MascotEmotion = MascotEmotion.NEUTRAL,
    val intensity: Float = 0.6f,
    val gaze: MascotGaze = MascotGaze.USER,
    val gesture: MascotGesture = MascotGesture.NONE,
    val seq: Int = 0
)

fun parseKumoMood(raw: String, seq: Int = 0): Pair<MascotExpression, String> {
    val trimmed = raw.trimStart()
    if (!trimmed.startsWith("[MOOD:")) return MascotExpression(MascotEmotion.HAPPY, 0.65f, MascotGaze.USER, MascotGesture.NOD, seq) to raw.trim()
    val closeIdx = trimmed.indexOf("}]")
    if (closeIdx == -1) return MascotExpression(MascotEmotion.NEUTRAL, 0.6f, MascotGaze.USER, MascotGesture.NONE, seq) to raw.trim()
    val jsonStr = trimmed.substring(6, closeIdx + 1)
    val rest = trimmed.substring(closeIdx + 2).trim()
    val expr = runCatching {
        val o = JSONObject(jsonStr)
        MascotExpression(
            emotion = MascotEmotion.fromWire(o.optString("emotion")),
            intensity = o.optDouble("intensity", 0.68).toFloat().coerceIn(0.15f, 1f),
            gaze = MascotGaze.fromWire(o.optString("gaze")),
            gesture = MascotGesture.fromWire(o.optString("gesture")),
            seq = seq
        )
    }.getOrDefault(MascotExpression(MascotEmotion.HAPPY, 0.65f, MascotGaze.USER, MascotGesture.NOD, seq))
    return expr to rest
}

@Immutable
data class EmotionPose(
    val morphShape: Int = 0,
    val morphWeight: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val bodyTiltDeg: Float = 0f,
    val leftEyeScaleX: Float = 1f,
    val leftEyeScaleY: Float = 1f,
    val rightEyeScaleX: Float = 1f,
    val rightEyeScaleY: Float = 1f,
    val leftEyeTiltDeg: Float = 8f,
    val rightEyeTiltDeg: Float = 8f,
    val leftUpperLid: Float = 0f,
    val rightUpperLid: Float = 0f,
    val upperLidAngleDeg: Float = 0f,
    val blushAlpha: Float = 0f,
    val sparkleAlpha: Float = 0f,
    val heartAlpha: Float = 0f,
    val hueShiftDeg: Float = 0f,
    val tremor: Float = 0f,
    val breathAmp: Float = 0.024f
)

fun poseFor(emotion: MascotEmotion, rawIntensity: Float): EmotionPose {
    val k = rawIntensity.coerceIn(0.15f, 1f)
    fun mix(neutral: Float, full: Float): Float = neutral + (full - neutral) * k
    return when (emotion) {
        MascotEmotion.NEUTRAL -> EmotionPose(
            morphShape = 0, morphWeight = 0f,
            scaleX = 1f, scaleY = 1f, bodyTiltDeg = 0f,
            leftEyeTiltDeg = 8f, rightEyeTiltDeg = 8f,
            breathAmp = 0.024f
        )
        // Чистые фирменные глаза-капсулы без полукругов: живая мимика размером, наклоном, формой корпуса и блеском!
        MascotEmotion.HAPPY -> EmotionPose(
            morphShape = 3, morphWeight = mix(0.08f, 0.34f),
            scaleX = mix(1f, 1.07f), scaleY = mix(1f, 0.94f),
            bodyTiltDeg = mix(0f, -5.5f),
            leftEyeScaleX = mix(1f, 1.12f), leftEyeScaleY = mix(1f, 1.06f),
            rightEyeScaleX = mix(1f, 1.12f), rightEyeScaleY = mix(1f, 1.06f),
            leftEyeTiltDeg = 5f, rightEyeTiltDeg = 5f,
            blushAlpha = mix(0.16f, 0.42f),
            sparkleAlpha = mix(0.12f, 0.36f),
            hueShiftDeg = mix(0f, 12f),
            breathAmp = 0.036f
        )
        MascotEmotion.EXCITED -> EmotionPose(
            morphShape = 1, morphWeight = mix(0.18f, 0.56f),
            scaleX = mix(1f, 1.09f), scaleY = mix(1f, 1.07f),
            bodyTiltDeg = mix(0f, -7.5f),
            leftEyeScaleX = mix(1f, 1.22f), leftEyeScaleY = mix(1f, 1.20f),
            rightEyeScaleX = mix(1f, 1.22f), rightEyeScaleY = mix(1f, 1.20f),
            leftEyeTiltDeg = 4f, rightEyeTiltDeg = 4f,
            blushAlpha = mix(0.18f, 0.46f),
            sparkleAlpha = mix(0.38f, 1.0f),
            hueShiftDeg = mix(0f, 22f),
            breathAmp = 0.044f
        )
        MascotEmotion.SAD -> EmotionPose(
            morphShape = 2, morphWeight = mix(0.18f, 0.55f),
            scaleX = mix(1f, 1.06f), scaleY = mix(1f, 0.91f),
            bodyTiltDeg = mix(0f, 6f),
            leftEyeScaleX = 0.96f, leftEyeScaleY = mix(1f, 0.86f),
            rightEyeScaleX = 0.96f, rightEyeScaleY = mix(1f, 0.86f),
            leftEyeTiltDeg = 4f, rightEyeTiltDeg = 12f,
            leftUpperLid = mix(0.16f, 0.42f), rightUpperLid = mix(0.16f, 0.42f),
            upperLidAngleDeg = mix(-10f, -24f),
            hueShiftDeg = mix(0f, -18f),
            breathAmp = 0.016f
        )
        MascotEmotion.ANGRY -> EmotionPose(
            morphShape = 1, morphWeight = mix(0.32f, 0.82f),
            scaleX = mix(1f, 1.07f), scaleY = mix(1f, 0.94f),
            bodyTiltDeg = mix(0f, -4f),
            leftEyeScaleX = 1.04f, leftEyeScaleY = mix(1f, 0.82f),
            rightEyeScaleX = 1.04f, rightEyeScaleY = mix(1f, 0.82f),
            leftEyeTiltDeg = 12f, rightEyeTiltDeg = 2f,
            leftUpperLid = mix(0.26f, 0.52f), rightUpperLid = mix(0.26f, 0.52f),
            upperLidAngleDeg = mix(14f, 28f),
            hueShiftDeg = mix(0f, -32f),
            tremor = mix(0.16f, 0.50f),
            breathAmp = 0.038f
        )
        MascotEmotion.ANNOYED -> EmotionPose(
            morphShape = 1, morphWeight = mix(0.15f, 0.44f),
            scaleX = 1.03f, scaleY = 0.96f,
            bodyTiltDeg = mix(0f, 5f),
            leftEyeScaleX = 1.02f, leftEyeScaleY = mix(1f, 0.76f),
            rightEyeScaleX = 1.02f, rightEyeScaleY = mix(1f, 0.82f),
            leftEyeTiltDeg = 9f, rightEyeTiltDeg = 6f,
            leftUpperLid = mix(0.26f, 0.50f), rightUpperLid = mix(0.20f, 0.40f),
            upperLidAngleDeg = mix(7f, 16f),
            hueShiftDeg = mix(0f, -16f),
            breathAmp = 0.019f
        )
        MascotEmotion.SURPRISED -> EmotionPose(
            morphShape = 2, morphWeight = mix(0.22f, 0.65f),
            scaleX = mix(1f, 0.94f), scaleY = mix(1f, 1.13f),
            bodyTiltDeg = 0f,
            leftEyeScaleX = mix(1f, 1.26f), leftEyeScaleY = mix(1f, 1.28f),
            rightEyeScaleX = mix(1f, 1.26f), rightEyeScaleY = mix(1f, 1.28f),
            leftEyeTiltDeg = 4f, rightEyeTiltDeg = 4f,
            sparkleAlpha = mix(0.15f, 0.52f),
            breathAmp = 0.028f
        )
        MascotEmotion.CONFUSED -> EmotionPose(
            morphShape = 3, morphWeight = mix(0.16f, 0.46f),
            scaleX = 1f, scaleY = 1f,
            bodyTiltDeg = mix(5f, 13f),
            leftEyeScaleX = 1.14f, leftEyeScaleY = 1.14f,
            rightEyeScaleX = 0.88f, rightEyeScaleY = 0.78f,
            leftEyeTiltDeg = 4f, rightEyeTiltDeg = 13f,
            leftUpperLid = 0f, rightUpperLid = mix(0.16f, 0.34f),
            upperLidAngleDeg = -8f,
            breathAmp = 0.022f
        )
        // Чистое смущение: без артефактов и вырезов по краям глаз — пухлый корпус, робкий наклон и мягкий румянец
        MascotEmotion.EMBARRASSED -> EmotionPose(
            morphShape = 2, morphWeight = mix(0.18f, 0.48f),
            scaleX = mix(1f, 1.05f), scaleY = mix(1f, 0.93f),
            bodyTiltDeg = mix(4f, 9.5f),
            leftEyeScaleX = 0.92f, leftEyeScaleY = mix(0.92f, 0.78f),
            rightEyeScaleX = 0.92f, rightEyeScaleY = mix(0.92f, 0.78f),
            leftEyeTiltDeg = 6f, rightEyeTiltDeg = 10f,
            blushAlpha = mix(0.45f, 0.85f),
            hueShiftDeg = mix(0f, 16f),
            breathAmp = 0.030f
        )
        MascotEmotion.CURIOUS -> EmotionPose(
            morphShape = 3, morphWeight = mix(0.12f, 0.38f),
            scaleX = 0.97f, scaleY = 1.06f,
            bodyTiltDeg = mix(-6f, -13.5f),
            leftEyeScaleX = 1.14f, leftEyeScaleY = 1.18f,
            rightEyeScaleX = 0.96f, rightEyeScaleY = 1.00f,
            leftEyeTiltDeg = 5f, rightEyeTiltDeg = 10f,
            breathAmp = 0.028f
        )
        MascotEmotion.BORED -> EmotionPose(
            morphShape = 2, morphWeight = mix(0.16f, 0.42f),
            scaleX = mix(1f, 1.06f), scaleY = mix(1f, 0.93f),
            bodyTiltDeg = mix(2.5f, 6f),
            leftEyeScaleX = 1f, leftEyeScaleY = 0.92f,
            rightEyeScaleX = 1f, rightEyeScaleY = 0.92f,
            leftUpperLid = mix(0.32f, 0.56f), rightUpperLid = mix(0.32f, 0.56f),
            upperLidAngleDeg = 0f,
            breathAmp = 0.015f
        )
        MascotEmotion.SLEEPY -> EmotionPose(
            morphShape = 2, morphWeight = mix(0.24f, 0.62f),
            scaleX = mix(1f, 1.07f), scaleY = mix(1f, 0.91f),
            bodyTiltDeg = mix(3.5f, 8f),
            leftEyeScaleX = 1f, leftEyeScaleY = 0.82f,
            rightEyeScaleX = 1f, rightEyeScaleY = 0.82f,
            leftUpperLid = mix(0.48f, 0.74f), rightUpperLid = mix(0.48f, 0.74f),
            upperLidAngleDeg = -4f,
            hueShiftDeg = mix(0f, -14f),
            breathAmp = 0.038f
        )
        MascotEmotion.FOCUSED -> EmotionPose(
            morphShape = 3, morphWeight = mix(0.18f, 0.48f),
            scaleX = 0.98f, scaleY = 1.03f,
            bodyTiltDeg = -2.5f,
            leftEyeScaleX = 0.96f, leftEyeScaleY = 0.88f,
            rightEyeScaleX = 0.96f, rightEyeScaleY = 0.88f,
            leftUpperLid = mix(0.14f, 0.28f), rightUpperLid = mix(0.14f, 0.28f),
            upperLidAngleDeg = 6f,
            breathAmp = 0.019f
        )
        MascotEmotion.IRONIC -> EmotionPose(
            morphShape = 0, morphWeight = 0f,
            scaleX = 1.03f, scaleY = 0.98f,
            bodyTiltDeg = mix(-4f, -9.5f),
            leftEyeScaleX = 1.06f, leftEyeScaleY = 0.78f,
            rightEyeScaleX = 1.06f, rightEyeScaleY = 1.08f,
            leftEyeTiltDeg = 10f, rightEyeTiltDeg = 6f,
            leftUpperLid = mix(0.28f, 0.48f), rightUpperLid = 0f,
            breathAmp = 0.022f
        )
        MascotEmotion.SCARED -> EmotionPose(
            morphShape = 2, morphWeight = mix(0.20f, 0.54f),
            scaleX = mix(1f, 0.92f), scaleY = mix(1f, 1.10f),
            bodyTiltDeg = 0f,
            leftEyeScaleX = mix(1f, 0.86f), leftEyeScaleY = mix(1f, 1.24f),
            rightEyeScaleX = mix(1f, 0.86f), rightEyeScaleY = mix(1f, 1.24f),
            leftEyeTiltDeg = 3f, rightEyeTiltDeg = 12f,
            leftUpperLid = mix(0.08f, 0.20f), rightUpperLid = mix(0.08f, 0.20f),
            upperLidAngleDeg = mix(-10f, -22f),
            tremor = mix(0.22f, 0.65f),
            breathAmp = 0.034f
        )
        // Новые выразительные эмоции — строго с фирменными глазами-капсулами (никаких полукругов!):
        MascotEmotion.LOVE -> EmotionPose(
            morphShape = 2, morphWeight = mix(0.22f, 0.52f),
            scaleX = mix(1f, 1.07f), scaleY = mix(1f, 0.95f),
            bodyTiltDeg = mix(-3f, -7.5f),
            leftEyeScaleX = mix(1f, 1.18f), leftEyeScaleY = mix(1f, 1.14f),
            rightEyeScaleX = mix(1f, 1.18f), rightEyeScaleY = mix(1f, 1.14f),
            leftEyeTiltDeg = 5f, rightEyeTiltDeg = 5f,
            blushAlpha = mix(0.42f, 0.78f),
            sparkleAlpha = mix(0.18f, 0.45f),
            heartAlpha = mix(0.45f, 1.0f),
            hueShiftDeg = mix(0f, 18f),
            breathAmp = 0.034f
        )
        MascotEmotion.PROUD -> EmotionPose(
            morphShape = 1, morphWeight = mix(0.10f, 0.30f),
            scaleX = mix(1f, 1.05f), scaleY = mix(1f, 1.08f),
            bodyTiltDeg = mix(-3f, -6.5f),
            leftEyeScaleX = 1.08f, leftEyeScaleY = 1.04f,
            rightEyeScaleX = 1.08f, rightEyeScaleY = 1.04f,
            leftEyeTiltDeg = 5f, rightEyeTiltDeg = 5f,
            sparkleAlpha = mix(0.32f, 0.82f),
            hueShiftDeg = mix(0f, 14f),
            breathAmp = 0.032f
        )
        MascotEmotion.PLAYFUL -> EmotionPose(
            morphShape = 3, morphWeight = mix(0.14f, 0.36f),
            scaleX = mix(1f, 1.05f), scaleY = mix(1f, 1.03f),
            bodyTiltDeg = mix(-5f, -10.5f),
            leftEyeScaleX = 1.14f, leftEyeScaleY = 1.14f,
            // Игривое подмигивание: правый глаз-капсула мягко прищуривается в аккуратную полоску
            rightEyeScaleX = 1.16f, rightEyeScaleY = 0.24f,
            leftEyeTiltDeg = 5f, rightEyeTiltDeg = 6f,
            blushAlpha = mix(0.16f, 0.36f),
            sparkleAlpha = mix(0.12f, 0.32f),
            hueShiftDeg = mix(0f, 10f),
            breathAmp = 0.034f
        )
        MascotEmotion.CALM -> EmotionPose(
            morphShape = 2, morphWeight = mix(0.22f, 0.50f),
            scaleX = mix(1f, 1.05f), scaleY = mix(1f, 0.95f),
            bodyTiltDeg = mix(0f, 3.5f),
            leftEyeScaleX = 1.04f, leftEyeScaleY = mix(0.84f, 0.56f),
            rightEyeScaleX = 1.04f, rightEyeScaleY = mix(0.84f, 0.56f),
            leftEyeTiltDeg = 7f, rightEyeTiltDeg = 7f,
            hueShiftDeg = mix(0f, 6f),
            breathAmp = 0.034f
        )
    }
}

private object MascotShapes {
    private fun rotatedTop(poly: RoundedPolygon): RoundedPolygon {
        val m = android.graphics.Matrix().apply { postRotate(-90f) }
        return poly.transformed { x, y ->
            val pts = floatArrayOf(x, y)
            m.mapPoints(pts)
            androidx.collection.FloatFloatPair(pts[0], pts[1])
        }.normalized()
    }

    val star11: RoundedPolygon = rotatedTop(
        RoundedPolygon.star(
            numVerticesPerRadius = 11, radius = 1f, innerRadius = 0.855f,
            rounding = CornerRounding(0.057f), innerRounding = CornerRounding(0.057f)
        )
    )
    val star11Soft: RoundedPolygon = rotatedTop(
        RoundedPolygon.star(
            numVerticesPerRadius = 11, radius = 1f, innerRadius = 0.855f,
            rounding = CornerRounding(0.17f), innerRounding = CornerRounding(0.14f)
        )
    )
    val spiky11: RoundedPolygon = rotatedTop(
        RoundedPolygon.star(
            numVerticesPerRadius = 11, radius = 1f, innerRadius = 0.74f,
            rounding = CornerRounding(0.045f), innerRounding = CornerRounding(0.045f)
        )
    )
    val puffy11: RoundedPolygon = rotatedTop(
        RoundedPolygon.star(
            numVerticesPerRadius = 11, radius = 1f, innerRadius = 0.93f,
            rounding = CornerRounding(0.22f), innerRounding = CornerRounding(0.18f)
        )
    )

    val morphSpiky = Morph(star11, spiky11)
    val morphPuffy = Morph(star11, puffy11)
}

private data class MascotPalette(
    val top: Color,
    val mid: Color? = null,
    val bottom: Color,
    val echoTop: Color,
    val echoBottom: Color,
    val eye: Color,
    val blush: Color,
    val sparkle: Color,
    val badgeBg: Color
)

@Composable
private fun rememberMascotPalette(
    style: KumoStyle,
    compact: Boolean,
    hueShiftDeg: Float,
    activity: MascotActivity
): MascotPalette {
    val cs = MaterialTheme.colorScheme
    val ac = kumoAccentColors()
    return remember(style, compact, hueShiftDeg, activity, cs.primary, ac.panel, ac.field) {
        val primaryHct = Hct.fromInt(cs.primary.toArgb())
        val mono = cs.primary.isAchromatic()
        val baseHue = (primaryHct.hue + hueShiftDeg + 360.0) % 360.0
        val baseChroma = if (mono) 0.0 else primaryHct.chroma.coerceIn(22.0, 56.0)
        val darkHalo = if (mono) Color(0xFF141414) else Color(Hct.from(primaryHct.hue, primaryHct.chroma.coerceAtMost(40.0), 18.0).toInt())
        val haloBg = if (compact) ac.panel.copy(alpha = 0.94f) else darkHalo

        when (style) {
            KumoStyle.CLASSIC_BLUE -> if (compact) {
                MascotPalette(
                    top = Color(0xFF4264F0), bottom = Color(0xFFA7D4FF),
                    echoTop = Color(0xFF3A5FF2), echoBottom = Color(0xFF8CC7FF),
                    eye = Color(0xFFF2F5FA), blush = Color(0xFFFF8AA1),
                    sparkle = Color.White, badgeBg = haloBg
                )
            } else {
                val topHct = Hct.fromInt(0xFF4264F0.toInt())
                val botHct = Hct.fromInt(0xFFA7D4FF.toInt())
                val shift = when (activity) {
                    MascotActivity.ERROR -> -24.0
                    MascotActivity.SUCCESS -> 14.0
                    else -> hueShiftDeg * 0.42
                }
                val top = Color(Hct.from((topHct.hue + shift + 360.0) % 360.0, topHct.chroma, topHct.tone).toInt())
                val bottom = Color(Hct.from((botHct.hue + shift + 360.0) % 360.0, botHct.chroma, botHct.tone).toInt())
                MascotPalette(
                    top = top, bottom = bottom,
                    echoTop = Color(0xFF3A5FF2), echoBottom = Color(0xFF8CC7FF),
                    eye = Color(0xFFD9D9D9), blush = Color(0xFFFF7A9E),
                    sparkle = Color(0xFFFFF4C2), badgeBg = haloBg
                )
            }
            KumoStyle.THEME_ADAPTIVE -> if (mono) {
                val isDarkUi = cs.surface.luminance() < 0.5f
                if (isDarkUi) {
                    // В чёрной теме — полностью белый Кумо с чисто-чёрными глазами
                    MascotPalette(
                        top = Color.White, bottom = Color.White,
                        echoTop = Color.White, echoBottom = Color(0xFFF2F2F2),
                        eye = Color.Black, blush = Color(0xFFD0D0D0),
                        sparkle = Color.White, badgeBg = haloBg
                    )
                } else {
                    // В светлой теме — почти чисто-чёрный Кумо с белыми глазами
                    MascotPalette(
                        top = Color(0xFF141414), bottom = Color(0xFF2A2A2A),
                        echoTop = Color(0xFF1A1A1A), echoBottom = Color(0xFF333333),
                        eye = Color(0xFFFFFFFF), blush = Color(0xFF6E6E6E),
                        sparkle = Color(0xFF141414), badgeBg = haloBg
                    )
                }
            } else if (compact) {
                val top = Color(Hct.from(primaryHct.hue, (baseChroma * 0.65).coerceAtMost(36.0), 46.0).toInt())
                val bottom = Color(Hct.from(primaryHct.hue, (baseChroma * 0.45).coerceAtMost(28.0), 86.0).toInt())
                val eye = Color(Hct.from(primaryHct.hue, (baseChroma * 0.28).coerceAtMost(18.0), 97.0).toInt())
                MascotPalette(
                    top = top, bottom = bottom, echoTop = top, echoBottom = bottom,
                    eye = eye, blush = Color(0xFFFF8AA1), sparkle = Color.White,
                    badgeBg = haloBg
                )
            } else {
                val shift = when (activity) {
                    MascotActivity.ERROR -> -26.0
                    MascotActivity.SUCCESS -> 16.0
                    else -> hueShiftDeg * 0.45
                }
                val h = (baseHue + shift + 360.0) % 360.0
                val vividChroma = baseChroma.coerceIn(36.0, 68.0)
                val top = Color(Hct.from(h, vividChroma, 48.0).toInt())
                val bottom = Color(Hct.from((h + 10.0) % 360.0, (vividChroma * 0.82).coerceAtLeast(24.0), 82.0).toInt())
                val eye = Color(Hct.from(h, 16.0, 96.0).toInt())
                MascotPalette(
                    top = top, bottom = bottom, echoTop = top, echoBottom = bottom,
                    eye = eye, blush = Color(0xFFFF7A9E),
                    sparkle = Color(Hct.from((h + 40.0) % 360.0, 48.0, 92.0).toInt()),
                    badgeBg = haloBg
                )
            }
        }
    }
}

@Composable
private fun CompactMascotCharacter(
    size: Dp,
    style: KumoStyle,
    drawBadgeCircle: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = rememberMascotPalette(style, compact = true, hueShiftDeg = 0f, activity = MascotActivity.IDLE)
    val pathCache = remember {
        object {
            var mainPath: Path? = null
            var lastRadius = -1f
            var lastCx = -1f
            var lastCy = -1f
            val androidPath = android.graphics.Path()
            val matrix = Matrix()
        }
    }
    Canvas(modifier = modifier.size(size)) {
        val minDim = minOf(this.size.width, this.size.height)
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        if (drawBadgeCircle) drawCircle(palette.badgeBg, minDim * 0.50f, Offset(cx, cy))
        val baseRadius = minDim * (if (drawBadgeCircle) 0.40f else 0.46f)
        if (pathCache.mainPath == null ||
            kotlin.math.abs(baseRadius - pathCache.lastRadius) > 0.25f ||
            cx != pathCache.lastCx || cy != pathCache.lastCy
        ) {
            pathCache.lastRadius = baseRadius; pathCache.lastCx = cx; pathCache.lastCy = cy
            pathCache.matrix.reset()
            pathCache.matrix.translate(cx - baseRadius, cy - baseRadius)
            pathCache.matrix.scale(baseRadius * 2f, baseRadius * 2f)
            pathCache.androidPath.reset()
            MascotShapes.star11.toPath(pathCache.androidPath)
            pathCache.mainPath = android.graphics.Path(pathCache.androidPath).asComposePath().apply { transform(pathCache.matrix) }
        }
        val mainPath = pathCache.mainPath ?: return@Canvas
        val bodyColors = if (palette.mid != null) listOf(palette.top, palette.mid, palette.bottom) else listOf(palette.top, palette.bottom)
        drawPath(mainPath, Brush.verticalGradient(bodyColors, cy - baseRadius * 1.19f, cy + baseRadius))
        val baseEyeW = baseRadius * 0.204f
        val baseEyeH = baseEyeW * 2.105f
        val eyeCorner = CornerRadius(baseEyeW * 0.5f, baseEyeW * 0.5f)
        val leftCenter = Offset(cx - baseRadius * 0.428f, cy - baseRadius * 0.296f)
        val rightCenter = Offset(cx + baseRadius * 0.012f, cy - baseRadius * 0.234f)
        rotate(8f, leftCenter) {
            drawRoundRect(palette.eye, Offset(leftCenter.x - baseEyeW / 2f, leftCenter.y - baseEyeH / 2f), Size(baseEyeW, baseEyeH), eyeCorner)
        }
        rotate(8f, rightCenter) {
            drawRoundRect(palette.eye, Offset(rightCenter.x - baseEyeW / 2f, rightCenter.y - baseEyeH / 2f), Size(baseEyeW, baseEyeH), eyeCorner)
        }
    }
}

/** Минималистичная иконка-глиф Кумо (без обводки и гало) для кнопок верхней панели и панели функций. */
@Composable
fun KumoGlyphIcon(
    tint: Color,
    eyeColor: Color,
    modifier: Modifier = Modifier
) {
    val pathCache = remember {
        object {
            val androidPath = android.graphics.Path()
            val matrix = Matrix()
            var lastR = -1f
            var lastCx = -1f
            var lastCy = -1f
            var cached: Path? = null
        }
    }
    Canvas(modifier = modifier) {
        val minDim = size.minDimension
        if (minDim <= 1f) return@Canvas
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = minDim * 0.46f
        if (pathCache.cached == null ||
            kotlin.math.abs(r - pathCache.lastR) > 0.25f ||
            cx != pathCache.lastCx || cy != pathCache.lastCy
        ) {
            pathCache.lastR = r
            pathCache.lastCx = cx
            pathCache.lastCy = cy
            pathCache.matrix.reset()
            pathCache.matrix.translate(cx - r, cy - r)
            pathCache.matrix.scale(r * 2f, r * 2f)
            pathCache.androidPath.reset()
            MascotShapes.star11.toPath(pathCache.androidPath)
            pathCache.cached = android.graphics.Path(pathCache.androidPath).asComposePath().apply {
                transform(pathCache.matrix)
            }
        }
        val body = pathCache.cached ?: return@Canvas
        drawPath(path = body, color = tint)
        val eyeW = r * 0.204f
        val eyeH = eyeW * 2.105f
        val eyeCorner = CornerRadius(eyeW * 0.5f, eyeW * 0.5f)
        val leftCenter = Offset(cx - r * 0.428f, cy - r * 0.296f)
        val rightCenter = Offset(cx + r * 0.012f, cy - r * 0.234f)
        rotate(8f, leftCenter) {
            drawRoundRect(eyeColor, Offset(leftCenter.x - eyeW / 2f, leftCenter.y - eyeH / 2f), Size(eyeW, eyeH), eyeCorner)
        }
        rotate(8f, rightCenter) {
            drawRoundRect(eyeColor, Offset(rightCenter.x - eyeW / 2f, rightCenter.y - eyeH / 2f), Size(eyeW, eyeH), eyeCorner)
        }
    }
}

/** 1:1 порт MascotCharacter из ExpressiveLauncher. */
@Composable
fun KumoMascotCharacter(
    expression: MascotExpression = MascotExpression(),
    activity: MascotActivity = MascotActivity.IDLE,
    modifier: Modifier = Modifier,
    size: Dp = 106.dp,
    style: KumoStyle = KumoStyle.CLASSIC_BLUE,
    compact: Boolean = false,
    drawBadgeCircle: Boolean = compact,
    animateIdle: Boolean = true,
    voiceLevel: Float = 0f,
    voiceLevelProvider: (() -> Float)? = null,
    isTyping: Boolean = false,
    typingCursorBias: Float = 0f,
    lookTargetOffset: Offset = Offset.Zero,
    dragTiltDeg: Float = 0f,
    isDragging: Boolean = false,
    calmMotion: Boolean = false,
    minimalist: Boolean = false,
    onPoke: (() -> Unit)? = null
) {
    if (compact) {
        CompactMascotCharacter(size = size, style = style, drawBadgeCircle = drawBadgeCircle, modifier = modifier)
        return
    }

    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val effectiveEmotion = when (activity) {
        MascotActivity.THINKING -> if (expression.emotion == MascotEmotion.NEUTRAL) MascotEmotion.FOCUSED else expression.emotion
        MascotActivity.SUCCESS -> if (expression.emotion == MascotEmotion.NEUTRAL) MascotEmotion.HAPPY else expression.emotion
        MascotActivity.ERROR -> if (expression.emotion == MascotEmotion.NEUTRAL) MascotEmotion.SURPRISED else expression.emotion
        else -> expression.emotion
    }
    val pose = remember(effectiveEmotion, expression.intensity) { poseFor(effectiveEmotion, expression.intensity) }
    val palette = rememberMascotPalette(style, compact = false, hueShiftDeg = pose.hueShiftDeg, activity = activity)
    val isDarkUi = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    val blinkAnim = remember { Animatable(0f) }
    val yawnAnim = remember { Animatable(0f) }
    var idleGazeX by remember { mutableFloatStateOf(0f) }
    var idleGazeY by remember { mutableFloatStateOf(0f) }
    val pokeSquish = remember { Animatable(0f) }
    val gestureOffset = remember { Animatable(0f) }
    val gestureRotate = remember { Animatable(0f) }
    val winkAnim = remember { Animatable(0f) }

    LaunchedEffect(animateIdle, activity) {
        if (!animateIdle) {
            blinkAnim.snapTo(0f)
            return@LaunchedEffect
        }
        val rng = Random(System.nanoTime())
        while (true) {
            delay(rng.nextLong(3000L, 5800L))
            blinkAnim.animateTo(1f, tween(80, easing = FastOutSlowInEasing))
            blinkAnim.animateTo(0f, tween(115, easing = FastOutSlowInEasing))
            if (rng.nextFloat() < 0.20f) {
                delay(110)
                blinkAnim.animateTo(1f, tween(70))
                blinkAnim.animateTo(0f, tween(105))
            }
        }
    }

    LaunchedEffect(animateIdle, activity, isTyping) {
        val canLookAround = animateIdle && !isTyping && (activity == MascotActivity.IDLE || activity == MascotActivity.LISTENING)
        if (!canLookAround) {
            idleGazeX = 0f; idleGazeY = 0f
            if (yawnAnim.value > 0f) yawnAnim.animateTo(0f, tween(180))
            return@LaunchedEffect
        }
        val rng = Random(System.nanoTime() xor 0x5A3CL)
        var idleTicks = 0
        while (true) {
            delay(rng.nextLong(3400L, 5800L))
            idleTicks++
            if (activity == MascotActivity.IDLE && idleTicks >= 4 && rng.nextFloat() < 0.30f) {
                try {
                    yawnAnim.animateTo(1f, tween(400, easing = FastOutSlowInEasing))
                    delay(440)
                    yawnAnim.animateTo(0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow))
                } finally {
                    withContext(NonCancellable) { yawnAnim.snapTo(0f) }
                }
                idleTicks = 0
            } else {
                val range = if (activity == MascotActivity.LISTENING) 0.55f else 1.0f
                idleGazeX = (rng.nextFloat() - 0.5f) * range
                idleGazeY = (rng.nextFloat() - 0.55f) * 0.45f * range
                delay(rng.nextLong(1000L, 1700L))
                idleGazeX = 0f; idleGazeY = 0f
            }
        }
    }

    LaunchedEffect(expression.seq, expression.gesture, activity) {
        val g = when {
            activity == MascotActivity.SUCCESS && expression.gesture == MascotGesture.NONE -> MascotGesture.CELEBRATE
            activity == MascotActivity.ERROR && expression.gesture == MascotGesture.NONE -> MascotGesture.SHAKE
            else -> expression.gesture
        }
        try {
            when (g) {
                MascotGesture.NOD -> {
                    gestureOffset.animateTo(7f, tween(105, easing = FastOutSlowInEasing))
                    gestureOffset.animateTo(-3f, tween(105, easing = FastOutSlowInEasing))
                    gestureOffset.animateTo(0f, spring(0.82f, 380f))
                }
                MascotGesture.SHAKE -> {
                    repeat(2) {
                        gestureRotate.animateTo(-9f, tween(75, easing = FastOutSlowInEasing))
                        gestureRotate.animateTo(9f, tween(75, easing = FastOutSlowInEasing))
                    }
                    gestureRotate.animateTo(0f, spring(0.82f, 380f))
                }
                MascotGesture.BOUNCE, MascotGesture.CELEBRATE -> {
                    gestureOffset.animateTo(-12f, spring(0.70f, 440f))
                    gestureOffset.animateTo(0f, spring(0.68f, 320f))
                    if (g == MascotGesture.CELEBRATE) {
                        gestureRotate.animateTo(-9f, tween(110, easing = FastOutSlowInEasing))
                        gestureRotate.animateTo(8f, tween(110, easing = FastOutSlowInEasing))
                        gestureRotate.animateTo(0f, spring(0.76f, 340f))
                    }
                }
                MascotGesture.SPIN -> {
                    gestureRotate.snapTo(0f)
                    if (calmMotion) {
                        gestureRotate.animateTo(14f, tween(180, easing = FastOutSlowInEasing))
                        gestureRotate.animateTo(0f, tween(240, easing = FastOutSlowInEasing))
                    } else {
                        gestureRotate.animateTo(360f, tween(520, easing = FastOutSlowInEasing))
                        gestureRotate.snapTo(0f)
                    }
                }
                MascotGesture.SHIVER -> {
                    repeat(4) { gestureRotate.animateTo(if (it % 2 == 0) -5f else 5f, tween(55)) }
                    gestureRotate.animateTo(0f, tween(90))
                }
                MascotGesture.YAWN -> {
                    yawnAnim.animateTo(1f, tween(360, easing = FastOutSlowInEasing))
                    delay(380)
                    yawnAnim.animateTo(0f, spring(0.82f, 280f))
                }
                MascotGesture.TILT -> {
                    gestureRotate.animateTo(-11f, spring(0.78f, 340f))
                    delay(520)
                    gestureRotate.animateTo(0f, spring(0.82f, 320f))
                }
                MascotGesture.WINK -> {
                    winkAnim.animateTo(1f, tween(85, easing = FastOutSlowInEasing))
                    delay(220)
                    winkAnim.animateTo(0f, tween(120, easing = FastOutSlowInEasing))
                }
                MascotGesture.NONE -> {
                    if (gestureOffset.value != 0f) gestureOffset.animateTo(0f, spring(0.85f, 380f))
                    if (gestureRotate.value != 0f) gestureRotate.animateTo(0f, spring(0.85f, 380f))
                    if (winkAnim.value != 0f) winkAnim.animateTo(0f, tween(120))
                }
            }
        } finally {
            withContext(NonCancellable) {
                gestureOffset.snapTo(0f); gestureRotate.snapTo(0f); winkAnim.snapTo(0f)
            }
        }
    }

    val inf = rememberInfiniteTransition(label = "mascotLife")
    val phaseState = inf.animateFloat(
        initialValue = 0f,
        targetValue = KUMO_LIFE_END_PHASE,
        animationSpec = infiniteRepeatable(tween(KUMO_LIFE_CYCLE_MILLIS, easing = LinearEasing), RepeatMode.Restart),
        label = "lifePhase"
    )
    val lifeAmpState = animateFloatAsState(if (animateIdle) 1f else 0f, tween(320), label = "lifeAmp")
    val thinkAmpState = animateFloatAsState(if (activity == MascotActivity.THINKING) 1f else 0f, tween(260), label = "thinkAmp")
    val speakAmpState = animateFloatAsState(if (activity == MascotActivity.SPEAKING) 1f else 0f, tween(220), label = "speakAmp")

    val baseSpikiness = when (pose.morphShape) {
        1 -> pose.morphWeight.coerceIn(0f, 1f)
        2 -> -pose.morphWeight.coerceIn(0f, 1f)
        3 -> -pose.morphWeight.coerceIn(0f, 0.55f)
        else -> 0f
    }
    val springSpec = remember { spring<Float>(dampingRatio = 0.78f, stiffness = 310f) }
    val smoothVoiceState = animateFloatAsState(voiceLevel.coerceIn(0f, 1f), spring(0.84f, 150f), label = "voice")
    val animDragTilt = animateFloatAsState(dragTiltDeg.coerceIn(-22f, 22f), spring(0.65f, 340f), label = "dragTilt")
    val dragStretch = animateFloatAsState(if (isDragging) 1f else 0f, spring(0.68f, 380f), label = "dragStretch")
    val animSpikinessState = animateFloatAsState(baseSpikiness, spring(0.80f, 260f), label = "spiky")
    val animScaleXState = animateFloatAsState(pose.scaleX, springSpec, label = "sx")
    val animScaleYState = animateFloatAsState(pose.scaleY, springSpec, label = "sy")
    val animTiltState = animateFloatAsState(pose.bodyTiltDeg, springSpec, label = "tilt")
    val animLeftEyeSXState = animateFloatAsState(pose.leftEyeScaleX, springSpec, label = "lex")
    val animLeftEyeSYState = animateFloatAsState(pose.leftEyeScaleY, springSpec, label = "ley")
    val animRightEyeSXState = animateFloatAsState(pose.rightEyeScaleX, springSpec, label = "rex")
    val animRightEyeSYState = animateFloatAsState(pose.rightEyeScaleY, springSpec, label = "rey")
    val animLeftTiltState = animateFloatAsState(pose.leftEyeTiltDeg, springSpec, label = "ltilt")
    val animRightTiltState = animateFloatAsState(pose.rightEyeTiltDeg, springSpec, label = "rtilt")
    val animLeftUpperLidState = animateFloatAsState(pose.leftUpperLid, springSpec, label = "lul")
    val animRightUpperLidState = animateFloatAsState(pose.rightUpperLid, springSpec, label = "rul")
    val animLidAngleState = animateFloatAsState(pose.upperLidAngleDeg, springSpec, label = "la")
    val animBlushState = animateFloatAsState(pose.blushAlpha, tween(260), label = "blush")
    val animSparkleState = animateFloatAsState(
        if (activity == MascotActivity.SUCCESS) 0.85f else pose.sparkleAlpha, tween(240), label = "sparkle"
    )
    val animHeartState = animateFloatAsState(pose.heartAlpha, tween(260), label = "hearts")

    val targetGaze = when {
        lookTargetOffset != Offset.Zero -> Offset(lookTargetOffset.x.coerceIn(-1f, 1f), lookTargetOffset.y.coerceIn(-1f, 1f))
        activity == MascotActivity.THINKING -> Offset(0f, -0.45f)
        isTyping -> Offset((typingCursorBias - 0.5f) * 0.65f, 0.52f)
        else -> when (expression.gaze) {
            MascotGaze.UP -> Offset(0f, -0.52f)
            MascotGaze.DOWN, MascotGaze.INPUT -> Offset(0f, 0.50f)
            MascotGaze.LEFT -> Offset(-0.56f, 0f)
            MascotGaze.RIGHT -> Offset(0.56f, 0f)
            MascotGaze.AWAY -> Offset(0.58f, -0.22f)
            MascotGaze.CENTER, MascotGaze.USER -> Offset(idleGazeX, idleGazeY)
        }
    }
    val animGazeXState = animateFloatAsState(targetGaze.x, spring(0.82f, 320f), label = "gx")
    val animGazeYState = animateFloatAsState(targetGaze.y, spring(0.82f, 320f), label = "gy")

    val pathCache = remember {
        object {
            val androidPath = android.graphics.Path()
            val matrix = Matrix()
            var mainPath: Path? = null
            var softPath: Path? = null
            var lastSpiky = Float.NaN
            var lastRadius = Float.NaN
            var lastCx = Float.NaN
            var lastCy = Float.NaN
        }
    }

    val tapMod = if (onPoke != null) {
        Modifier.pointerInput(Unit) {
            detectTapGestures {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                scope.launch {
                    try {
                        pokeSquish.animateTo(1f, tween(80, easing = FastOutSlowInEasing))
                        pokeSquish.animateTo(0f, spring(0.58f, 380f))
                    } finally {
                        withContext(NonCancellable) { pokeSquish.snapTo(0f) }
                    }
                }
                onPoke()
            }
        }
    } else Modifier

    Canvas(modifier = modifier.size(size).then(tapMod)) {
        val minDim = minOf(this.size.width, this.size.height)
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f

        val phase = phaseState.value
        val lifeAmp = lifeAmpState.value
        val thinkAmp = thinkAmpState.value
        val speakAmp = speakAmpState.value
        val smoothVoice = voiceLevelProvider?.invoke()?.coerceIn(0f, 1f) ?: smoothVoiceState.value
        val animSpikiness = animSpikinessState.value
        val motionWeight = if (calmMotion) 0.55f else 1f
        val breath = sin(phase) * pose.breathAmp * lifeAmp * motionWeight
        val speakPulse = sin(phase * 4f) * 0.036f * speakAmp * motionWeight
        val listenBoost = if (activity == MascotActivity.LISTENING) smoothVoice * 0.13f * motionWeight else 0f
        val yawn = yawnAnim.value
        val squish = pokeSquish.value
        val ds = dragStretch.value

        val sx = (animScaleXState.value + breath + speakPulse + listenBoost + squish * 0.12f - ds * 0.05f - yawn * 0.05f).coerceIn(0.80f, 1.28f)
        val sy = (animScaleYState.value - breath * 0.65f + speakPulse * 0.75f + listenBoost - squish * 0.12f + ds * 0.08f + yawn * 0.09f).coerceIn(0.80f, 1.28f)
        val tremorX = if (pose.tremor > 0.01f) sin(phase * 16f) * minDim * 0.012f * pose.tremor else 0f
        val thinkRot = sin(phase * 1.2f) * 10f * thinkAmp
        val speakTilt = sin(phase * 2.2f) * 3.8f * speakAmp
        val totalRot = (animTiltState.value + gestureRotate.value + thinkRot + speakTilt) * motionWeight + animDragTilt.value
        val dy = (gestureOffset.value * (minDim / 106f) + sin(phase - 0.8f) * minDim * 0.014f * lifeAmp) * motionWeight

        val effectiveSpikiness = (animSpikiness + sin(phase * 2f) * 0.32f * thinkAmp).coerceIn(-1f, 1f)
        val baseRadius = minDim * 0.444f

        if (pathCache.mainPath == null ||
            kotlin.math.abs(effectiveSpikiness - pathCache.lastSpiky) > 0.006f ||
            kotlin.math.abs(baseRadius - pathCache.lastRadius) > 0.25f ||
            cx != pathCache.lastCx || cy != pathCache.lastCy
        ) {
            pathCache.lastSpiky = effectiveSpikiness
            pathCache.lastRadius = baseRadius
            pathCache.lastCx = cx
            pathCache.lastCy = cy
            pathCache.matrix.reset()
            pathCache.matrix.translate(cx - baseRadius, cy - baseRadius)
            pathCache.matrix.scale(baseRadius * 2f, baseRadius * 2f)

            pathCache.androidPath.reset()
            when {
                kotlin.math.abs(effectiveSpikiness) <= 0.01f -> MascotShapes.star11.toPath(pathCache.androidPath)
                effectiveSpikiness > 0f -> MascotShapes.morphSpiky.toPath(effectiveSpikiness, pathCache.androidPath)
                else -> MascotShapes.morphPuffy.toPath(-effectiveSpikiness, pathCache.androidPath)
            }
            pathCache.mainPath = android.graphics.Path(pathCache.androidPath).asComposePath().apply { transform(pathCache.matrix) }

            pathCache.androidPath.reset()
            when {
                kotlin.math.abs(effectiveSpikiness) <= 0.01f -> MascotShapes.star11Soft.toPath(pathCache.androidPath)
                effectiveSpikiness > 0f -> MascotShapes.morphSpiky.toPath(effectiveSpikiness, pathCache.androidPath)
                else -> MascotShapes.morphPuffy.toPath(-effectiveSpikiness, pathCache.androidPath)
            }
            pathCache.softPath = android.graphics.Path(pathCache.androidPath).asComposePath().apply { transform(pathCache.matrix) }
        }
        val mainPath = pathCache.mainPath ?: return@Canvas
        val softPath = pathCache.softPath ?: mainPath

        if (!minimalist) {
            val haloR = minDim * (if (isDarkUi) 0.76f else 0.64f)
            val haloCenterA = if (isDarkUi) 0.50f else 0.11f
            val haloMidA = if (isDarkUi) 0.20f else 0.035f
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to palette.badgeBg.copy(alpha = haloCenterA),
                    0.48f to palette.badgeBg.copy(alpha = haloMidA),
                    1.0f to Color.Transparent,
                    center = Offset(cx, cy + dy),
                    radius = haloR
                ),
                radius = haloR,
                center = Offset(cx, cy + dy)
            )
        }

        translate(left = tremorX, top = dy) {
            rotate(degrees = totalRot, pivot = Offset(cx, cy)) {
                scale(scaleX = sx, scaleY = sy, pivot = Offset(cx, cy)) {
                    if (!minimalist) {
                        val echo3Scale = 1.128f + smoothVoice * 0.22f + speakPulse * 0.6f
                        val echo2Scale = 1.042f + smoothVoice * 0.12f + speakPulse * 0.35f
                        val echoBrush = Brush.linearGradient(
                            colors = listOf(palette.echoTop, palette.echoBottom),
                            start = Offset(cx - baseRadius * 0.8f, cy - baseRadius * 1.54f),
                            end = Offset(cx, cy + baseRadius)
                        )
                        scale(scale = 1.05f, pivot = Offset(cx, cy)) {
                            drawPath(path = softPath, color = Color.Black.copy(alpha = if (isDarkUi) 0.12f else 0.05f))
                        }
                        rotate(degrees = -totalRot * 0.20f + sin(phase) * 2.0f * lifeAmp, pivot = Offset(cx, cy)) {
                            scale(scale = echo3Scale, pivot = Offset(cx, cy)) {
                                drawPath(path = softPath, brush = echoBrush, alpha = (0.14f + smoothVoice * 0.10f).coerceAtMost(0.28f))
                            }
                        }
                        rotate(degrees = -totalRot * 0.10f - sin(phase) * 1.4f * lifeAmp, pivot = Offset(cx, cy)) {
                            scale(scale = echo2Scale, pivot = Offset(cx, cy)) {
                                drawPath(path = mainPath, brush = echoBrush, alpha = (0.24f + smoothVoice * 0.11f).coerceAtMost(0.40f))
                            }
                        }
                    }

                    val bodyColors = if (palette.mid != null) listOf(palette.top, palette.mid, palette.bottom) else listOf(palette.top, palette.bottom)
                    val bodyBrush = Brush.verticalGradient(
                        colors = bodyColors,
                        startY = cy - baseRadius * 1.19f,
                        endY = cy + baseRadius
                    )
                    drawPath(path = mainPath, brush = bodyBrush)

                    val animGazeX = animGazeXState.value + sin(phase * 1.5f) * 0.45f * thinkAmp
                    val animGazeY = animGazeYState.value
                    val animBlush = animBlushState.value
                    if (animBlush > 0.02f) {
                        // Мягкий радиальный румянец на щёчках без резких овальных краёв
                        val blushR = baseRadius * 0.19f
                        val gx = animGazeX * baseRadius * 0.14f
                        val gy = animGazeY * baseRadius * 0.12f
                        val ba = (animBlush * 0.34f).coerceIn(0f, 0.36f)
                        val leftCheek = Offset(cx - baseRadius * 0.49f + gx, cy + baseRadius * 0.06f + gy)
                        val rightCheek = Offset(cx + baseRadius * 0.14f + gx, cy + baseRadius * 0.11f + gy)
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.0f to palette.blush.copy(alpha = ba),
                                0.55f to palette.blush.copy(alpha = ba * 0.32f),
                                1.0f to Color.Transparent,
                                center = leftCheek,
                                radius = blushR
                            ),
                            radius = blushR,
                            center = leftCheek
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.0f to palette.blush.copy(alpha = ba),
                                0.55f to palette.blush.copy(alpha = ba * 0.32f),
                                1.0f to Color.Transparent,
                                center = rightCheek,
                                radius = blushR
                            ),
                            radius = blushR,
                            center = rightCheek
                        )
                    }

                    val gazeShiftX = animGazeX * baseRadius * 0.17f
                    val gazeShiftY = animGazeY * baseRadius * 0.15f
                    val leftEyeCenter = Offset(cx - baseRadius * 0.428f + gazeShiftX, cy - baseRadius * 0.296f + gazeShiftY)
                    val rightEyeCenter = Offset(cx + baseRadius * 0.012f + gazeShiftX, cy - baseRadius * 0.234f + gazeShiftY)
                    val baseEyeW = baseRadius * 0.204f
                    val baseEyeH = baseEyeW * 2.105f

                    val blink = blinkAnim.value.coerceAtLeast(yawn * 0.80f)
                    val leftClosed = blink.coerceAtLeast(0f)
                    val rightClosed = maxOf(blink, winkAnim.value)

                    drawExpressiveEye(
                        center = leftEyeCenter,
                        baseW = baseEyeW * animLeftEyeSXState.value,
                        baseH = baseEyeH * animLeftEyeSYState.value,
                        tiltDeg = animLeftTiltState.value,
                        blink = leftClosed,
                        upperLid = animLeftUpperLidState.value,
                        upperLidAngleDeg = animLidAngleState.value,
                        eyeColor = palette.eye
                    )
                    drawExpressiveEye(
                        center = rightEyeCenter,
                        baseW = baseEyeW * animRightEyeSXState.value,
                        baseH = baseEyeH * animRightEyeSYState.value,
                        tiltDeg = animRightTiltState.value,
                        blink = rightClosed,
                        upperLid = animRightUpperLidState.value,
                        upperLidAngleDeg = -animLidAngleState.value,
                        eyeColor = palette.eye
                    )
                }
            }

            val animSparkle = animSparkleState.value
            if (animSparkle > 0.05f) {
                val sparkR = baseRadius * 1.18f
                val angles = floatArrayOf(-0.65f, -2.45f, 0.42f)
                for (i in angles.indices) {
                    val a = angles[i] + sin(phase + i * 1.7f) * 0.12f
                    val pulse = 0.55f + 0.45f * sin(phase * 2.5f + i * 2.1f)
                    val sxPos = cx + cos(a) * sparkR
                    val syPos = cy + sin(a) * sparkR
                    val starSize = minDim * (0.042f + 0.018f * pulse)
                    drawFourPointSparkle(
                        center = Offset(sxPos, syPos),
                        radius = starSize,
                        color = palette.sparkle.copy(alpha = animSparkle * 0.85f * pulse)
                    )
                }
            }

            val animHeart = animHeartState.value
            if (animHeart > 0.05f) {
                val heartR = baseRadius * 1.14f
                val hAngles = floatArrayOf(-0.92f, -2.28f)
                for (i in hAngles.indices) {
                    val a = hAngles[i] + sin(phase + i * 2.1f) * 0.10f
                    val pulse = 0.72f + 0.28f * sin(phase * 2f + i * 1.6f)
                    val hx = cx + cos(a) * heartR
                    val hy = cy + sin(a) * heartR - sin(phase + i) * minDim * 0.02f
                    drawMiniHeart(
                        center = Offset(hx, hy),
                        size = minDim * (0.068f + 0.016f * pulse),
                        color = palette.blush.copy(alpha = animHeart * 0.88f * pulse)
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawExpressiveEye(
    center: Offset,
    baseW: Float,
    baseH: Float,
    tiltDeg: Float,
    blink: Float,
    upperLid: Float,
    upperLidAngleDeg: Float,
    eyeColor: Color
) {
    rotate(degrees = tiltDeg, pivot = center) {
        val openness = (1f - blink * 0.88f).coerceIn(0.12f, 1f)
        val ew = baseW * (1f + blink * 0.12f)
        val eh = (baseH * openness).coerceAtLeast(ew * 0.28f)
        val topLeft = Offset(center.x - ew / 2f, center.y - eh / 2f)
        val corner = CornerRadius(minOf(ew, eh) / 2f, minOf(ew, eh) / 2f)

        if (upperLid <= 0.02f) {
            drawRoundRect(color = eyeColor, topLeft = topLeft, size = Size(ew, eh), cornerRadius = corner)
        } else {
            // Булево вычитание верхнего века (PathOperation.Difference) — 0 артефактов на краях глаз!
            val eyePath = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(rect = Rect(topLeft, Size(ew, eh)), cornerRadius = corner))
            }
            val lidH = eh * upperLid.coerceIn(0f, 0.82f)
            val lidRect = Path().apply {
                addRect(Rect(Offset(topLeft.x - ew * 1.2f, topLeft.y - eh), Size(ew * 3.4f, eh + lidH)))
            }
            if (kotlin.math.abs(upperLidAngleDeg) > 0.5f) {
                val m = Matrix().apply {
                    translate(center.x, topLeft.y + lidH)
                    rotateZ(upperLidAngleDeg)
                    translate(-center.x, -(topLeft.y + lidH))
                }
                lidRect.transform(m)
            }
            val visibleEye = Path.combine(PathOperation.Difference, eyePath, lidRect)
            drawPath(visibleEye, color = eyeColor)
        }
    }
}

private fun DrawScope.drawMiniHeart(center: Offset, size: Float, color: Color) {
    val s = size * 0.5f
    val path = Path().apply {
        moveTo(center.x, center.y + s * 0.92f)
        cubicTo(center.x - s * 1.25f, center.y + s * 0.18f, center.x - s * 1.12f, center.y - s * 0.92f, center.x, center.y - s * 0.30f)
        cubicTo(center.x + s * 1.12f, center.y - s * 0.92f, center.x + s * 1.25f, center.y + s * 0.18f, center.x, center.y + s * 0.92f)
        close()
    }
    drawPath(path, color = color)
}

private fun DrawScope.drawFourPointSparkle(center: Offset, radius: Float, color: Color) {
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        quadraticTo(center.x, center.y, center.x + radius, center.y)
        quadraticTo(center.x, center.y, center.x, center.y + radius)
        quadraticTo(center.x, center.y, center.x - radius, center.y)
        quadraticTo(center.x, center.y, center.x, center.y - radius)
        close()
    }
    drawPath(path, color = color)
}

@Composable
fun KumoThinkingDots(color: Color, modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "thinkDots")
    val phaseState = inf.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(950, easing = LinearEasing), RepeatMode.Restart),
        label = "thinkPhase"
    )
    Canvas(modifier = modifier.size(width = 26.dp, height = 10.dp)) {
        val phase = phaseState.value
        val r = 2.6.dp.toPx()
        val cy = size.height / 2f
        val step = (size.width - 2f * r) / 2f
        for (i in 0 until 3) {
            val s = 0.5f + 0.5f * sin(phase - i * 1.15f)
            drawCircle(
                color = color.copy(alpha = 0.35f + 0.65f * s),
                radius = r * (0.72f + 0.34f * s),
                center = Offset(r + i * step, cy - s * 1.6.dp.toPx())
            )
        }
    }
}

// ============================================================================
// ТОЧНЫЙ 1:1 AGSL EDGE GLOW ИЗ EXPRESSIVE LAUNCHER (С HCT ПАЛИТРОЙ)
// ============================================================================

internal const val EDGE_GLOW_AGSL = """
uniform float2 uSize;
uniform float uCorner;
uniform float uSpread;
uniform float uRim;
uniform float uAngle;
uniform float uAlpha;
uniform float4 uC0;
uniform float4 uC1;
uniform float4 uC2;
uniform float4 uC3;

float sdRBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fragCoord) {
    float2 halfSz = uSize * 0.5;
    float2 p = fragCoord - halfSz;
    float d = sdRBox(p, halfSz, uCorner);
    if (d > 1.0) return half4(0.0);
    float inside = max(0.0, -d);
    if (inside > uSpread * 4.6 && inside > uRim * 2.0) return half4(0.0);

    float softGlow = exp(-inside / max(uSpread, 1.0));
    float crispRim = smoothstep(uRim, 0.0, inside);
    float a = clamp(softGlow * 0.72 + crispRim * 0.62, 0.0, 1.0) * uAlpha;
    if (a < 0.002) return half4(0.0);

    float t = fract((atan(p.y, p.x) + uAngle) / 6.2831853);
    float s = t * 4.0;
    float f = smoothstep(0.0, 1.0, fract(s));
    float3 col;
    if (s < 1.0) col = mix(uC0.rgb, uC1.rgb, f);
    else if (s < 2.0) col = mix(uC1.rgb, uC2.rgb, f);
    else if (s < 3.0) col = mix(uC2.rgb, uC3.rgb, f);
    else col = mix(uC3.rgb, uC0.rgb, f);
    return half4(col * a, a);
}
"""

@RequiresApi(33)
internal object KumoAgslApi33 {
    fun createShader(src: String): Any? = runCatching { RuntimeShader(src) }.getOrNull()

    fun setColor4(shader: RuntimeShader, name: String, argb: Int) {
        shader.setFloatUniform(
            name,
            android.graphics.Color.red(argb) / 255f,
            android.graphics.Color.green(argb) / 255f,
            android.graphics.Color.blue(argb) / 255f,
            1f
        )
    }

    fun drawEdgeGlow(
        nativeCanvas: android.graphics.Canvas,
        paint: android.graphics.Paint,
        shaderAny: Any,
        width: Float,
        height: Float,
        cornerPx: Float,
        spreadPx: Float,
        rimPx: Float,
        angleRad: Float,
        alpha: Float,
        palette: IntArray,
        stripOnly: Boolean
    ): Boolean = runCatching {
        val rs = shaderAny as? RuntimeShader ?: return false
        rs.setFloatUniform("uSize", width, height)
        rs.setFloatUniform("uCorner", cornerPx)
        rs.setFloatUniform("uSpread", spreadPx)
        rs.setFloatUniform("uRim", rimPx)
        rs.setFloatUniform("uAngle", angleRad)
        rs.setFloatUniform("uAlpha", alpha)
        setColor4(rs, "uC0", palette[0])
        setColor4(rs, "uC1", palette[1])
        setColor4(rs, "uC2", palette[2])
        setColor4(rs, "uC3", palette[3])
        paint.shader = rs
        if (stripOnly) {
            val strip = (spreadPx * 4.6f).coerceAtLeast(rimPx * 2.2f).coerceAtMost(minOf(width, height) * 0.5f)
            nativeCanvas.drawRect(0f, 0f, width, strip, paint)
            nativeCanvas.drawRect(0f, height - strip, width, height, paint)
            if (height > strip * 2f) {
                nativeCanvas.drawRect(0f, strip, strip, height - strip, paint)
                nativeCanvas.drawRect(width - strip, strip, width, height - strip, paint)
            }
        } else {
            nativeCanvas.drawRect(0f, 0f, width, height, paint)
        }
        true
    }.getOrDefault(false)

    fun drawSupportBanner(
        scope: DrawScope,
        shaderAny: Any,
        width: Float,
        height: Float,
        radiusPx: Float,
        gradStart: Color,
        gradEnd: Color,
        glowColor: Color,
        touchX: Float,
        touchY: Float,
        waveProgress: Float,
        maxR: Float,
        innerOffsetY: Float,
        innerBlur: Float,
        density: Float
    ): Boolean = runCatching {
        val rs = shaderAny as? RuntimeShader ?: return false
        rs.setFloatUniform("uSize", width, height)
        rs.setFloatUniform("uRadius", radiusPx)
        rs.setFloatUniform("uColStart", gradStart.red, gradStart.green, gradStart.blue, 1f)
        rs.setFloatUniform("uColEnd", gradEnd.red, gradEnd.green, gradEnd.blue, 1f)
        rs.setFloatUniform("uGlowCol", glowColor.red, glowColor.green, glowColor.blue, 1f)
        rs.setFloatUniform("uTouch", touchX, touchY)
        rs.setFloatUniform("uWaveProgress", waveProgress)
        rs.setFloatUniform("uMaxRadius", maxR)
        rs.setFloatUniform("uInnerOffsetY", innerOffsetY)
        rs.setFloatUniform("uInnerBlur", innerBlur)
        rs.setFloatUniform("uDensity", density)
        scope.drawRect(brush = ShaderBrush(rs))
        true
    }.getOrDefault(false)

    fun drawProgressiveBubble(
        nativeCanvas: android.graphics.Canvas,
        paint: android.graphics.Paint,
        shaderAny: Any,
        width: Float,
        height: Float,
        padPx: Float,
        tl: Float,
        tr: Float,
        br: Float,
        bl: Float,
        blurStartX: Float,
        blurStartY: Float,
        blurEndX: Float,
        blurEndY: Float,
        startPx: Float,
        endPx: Float,
        tailSide: Float,
        topColor: Color,
        bottomColor: Color
    ): Boolean = runCatching {
        val rs = shaderAny as? RuntimeShader ?: return false
        rs.setFloatUniform("uSize", width, height)
        rs.setFloatUniform("uPad", padPx, padPx)
        rs.setFloatUniform("uRadii", tl, tr, br, bl)
        rs.setFloatUniform("uBlurStart", blurStartX, blurStartY)
        rs.setFloatUniform("uBlurEnd", blurEndX, blurEndY)
        rs.setFloatUniform("uStartSigma", startPx)
        rs.setFloatUniform("uEndSigma", endPx)
        rs.setFloatUniform("uTailSide", tailSide)
        rs.setFloatUniform("uTopCol", topColor.red, topColor.green, topColor.blue, 1f)
        rs.setFloatUniform("uBotCol", bottomColor.red, bottomColor.green, bottomColor.blue, 1f)
        paint.shader = rs
        paint.maskFilter = null
        nativeCanvas.save()
        nativeCanvas.translate(-padPx, -padPx)
        nativeCanvas.drawRect(0f, 0f, width + 2f * padPx, height + 2f * padPx, paint)
        nativeCanvas.restore()
        true
    }.getOrDefault(false)
}

@Composable
internal fun rememberKumoThemeGlowPalette(primary: Color, isDarkUi: Boolean): IntArray =
    remember(primary, isDarkUi) {
        if (primary.isAchromatic()) {
            if (isDarkUi) intArrayOf(0xFFE5E5E5.toInt(), 0xFFFFFFFF.toInt(), 0xFF8C8C8C.toInt(), 0xFFD9D9D9.toInt())
            else intArrayOf(0xFF404040.toInt(), 0xFF707070.toInt(), 0xFF141414.toInt(), 0xFF555555.toInt())
        } else {
            val hct = Hct.fromInt(primary.toArgb())
            val baseHue = hct.hue
            val c = hct.chroma.coerceIn(30.0, 68.0)
            val lDeep = if (isDarkUi) 54.0 else 48.0
            val lMid = if (isDarkUi) 72.0 else 62.0
            val lBright = if (isDarkUi) 88.0 else 76.0
            intArrayOf(
                Hct.from(baseHue, c, lMid).toInt(),
                Hct.from((baseHue + 18.0) % 360.0, (c * 1.12).coerceAtMost(74.0), lBright).toInt(),
                Hct.from((baseHue + 6.0) % 360.0, c, lDeep).toInt(),
                Hct.from((baseHue + 342.0) % 360.0, (c * 1.12).coerceAtMost(74.0), lBright).toInt()
            )
        }
    }

@Composable
fun KumoEdgeAuraOverlay(
    progressProvider: () -> Float,
    expandProvider: () -> Float,
    isDarkUi: Boolean,
    modifier: Modifier = Modifier,
    voiceLevelProvider: () -> Float = { 0f },
    listenProgressProvider: () -> Float = { 0f },
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    cornerDp: Dp = 42.dp,
    spreadDp: Dp = 18.dp,
    rimDp: Dp = 2.6.dp,
    voiceSpreadDp: Dp = 18.dp,
    voiceRimDp: Dp = 1.3.dp,
    swirlDurationMs: Int = 4600
) {
    val inf = rememberInfiniteTransition(label = "edgeSwirl")
    val swirlRad = inf.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(swirlDurationMs, easing = LinearEasing), RepeatMode.Restart),
        label = "swirlRad"
    )
    val themePalette = rememberKumoThemeGlowPalette(primaryColor, isDarkUi)
    val agslShader: Any? = remember { if (Build.VERSION.SDK_INT >= 33) KumoAgslApi33.createShader(EDGE_GLOW_AGSL) else null }
    val agslPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }

    Canvas(modifier = modifier) {
        val progress = progressProvider()
        if (progress <= 0.005f || size.width <= 1f || size.height <= 1f) return@Canvas
        val ep = expandProvider()
        val listenP = listenProgressProvider().coerceIn(0f, 1f)
        val voiceLvl = voiceLevelProvider().coerceIn(0f, 1f)
        val idleBase = if (isDarkUi) 0.58f else 0.48f
        val baseAlpha = (idleBase + listenP * 0.26f + voiceLvl * 0.22f).coerceIn(0f, 1f) * (1f - 0.58f * ep) * progress

        val drawnAgsl = Build.VERSION.SDK_INT >= 33 && agslShader != null && KumoAgslApi33.drawEdgeGlow(
            nativeCanvas = drawContext.canvas.nativeCanvas,
            paint = agslPaint,
            shaderAny = agslShader,
            width = size.width,
            height = size.height,
            cornerPx = cornerDp.toPx(),
            spreadPx = (spreadDp.value + listenP * 9f + voiceLvl * voiceSpreadDp.value).dp.toPx(),
            rimPx = (rimDp.value + listenP * 0.8f + voiceLvl * voiceRimDp.value).dp.toPx(),
            angleRad = swirlRad.value,
            alpha = baseAlpha,
            palette = themePalette,
            stripOnly = true
        )
        if (!drawnAgsl) {
            val edge = (44f + listenP * 16f + voiceLvl * 24f).dp.toPx()
            val cEdge = Color(themePalette[0]).copy(alpha = baseAlpha * 0.72f)
            val cMid = Color(themePalette[1]).copy(alpha = baseAlpha * 0.26f)
            val cZero = Color.Transparent
            drawRect(Brush.verticalGradient(0f to cEdge, 0.45f to cMid, 1f to cZero, startY = 0f, endY = edge), Offset.Zero, Size(size.width, edge))
            drawRect(Brush.verticalGradient(0f to cZero, 0.55f to cMid, 1f to cEdge, startY = size.height - edge, endY = size.height), Offset(0f, size.height - edge), Size(size.width, edge))
            drawRect(Brush.horizontalGradient(0f to cEdge, 0.45f to cMid, 1f to cZero, startX = 0f, endX = edge), Offset.Zero, Size(edge, size.height))
            drawRect(Brush.horizontalGradient(0f to cZero, 0.55f to cMid, 1f to cEdge, startX = size.width - edge, endX = size.width), Offset(size.width - edge, 0f), Size(edge, size.height))
        }
    }
}
