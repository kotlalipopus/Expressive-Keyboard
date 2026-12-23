@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package com.expressive.keyboard

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.material.color.utilities.Hct
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Глобальное состояние открытия плавающего Кумо. */
internal object KumoOverlayState {
    var open by mutableStateOf(false)
}

private const val SUPPORT_BANNER_NOISE_WAVE_AGSL = """
uniform float2 uSize;
uniform float uRadius;
uniform float4 uColStart;
uniform float4 uColEnd;
uniform float4 uGlowCol;
uniform float2 uTouch;
uniform float uWaveProgress;
uniform float uMaxRadius;
uniform float uInnerOffsetY;
uniform float uInnerBlur;
uniform float uDensity;

float hash21(float2 p) {
    p = fract(p * float2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

// Субпиксельный плавный микро-шум: при сдвиге волной каждая крупинка плавно катится без «телевизионной ряби»
float smoothGrain(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

half4 main(float2 fragCoord) {
    float2 sz = max(uSize, float2(1.0, 1.0));
    float2 uv = fragCoord / sz;

    // Очень мягкий диагональный перелив по вектору макета FigCraft
    float2 gFrom = float2(0.643, -0.133);
    float2 gTo = float2(-0.647, 4.984);
    float2 gVec = gTo - gFrom;
    float gLen2 = max(dot(gVec, gVec), 0.0001);
    float t = clamp(dot(uv - gFrom, gVec) / gLen2, 0.0, 1.0);
    float tSmooth = smoothstep(0.0, 0.34, t);
    float3 col = mix(uColStart.rgb, uColEnd.rgb, tSmooth);

    // Чистая мягкая волна по бархатному шуму: плавно перекатывает и подсвечивает крупинки без тёмных колец
    float2 noiseCoord = fragCoord;
    float waveCrest = 0.0;
    float waveSlope = 0.0;

    if (uWaveProgress > 0.001 && uWaveProgress < 0.999) {
        float2 delta = fragCoord - uTouch;
        float dist = length(delta);
        float2 dir = delta / max(dist, 0.001);
        float2 perp = float2(-dir.y, dir.x);

        // Лёгкая живая неровность фронта волны (без жёсткого циркульного кольца)
        float organic = (smoothGrain(fragCoord / max(36.0 * uDensity, 1.0)) - 0.5) * 9.0 * uDensity;
        float bandW = max(28.0 * uDensity, uMaxRadius * 0.17);
        float waveR = mix(-bandW * 0.35, uMaxRadius + bandW * 0.6, uWaveProgress);
        float x = (dist + organic - waveR) / bandW;

        float env = smoothstep(0.0, 0.12, uWaveProgress) * (1.0 - smoothstep(0.64, 1.0, uWaveProgress));

        waveCrest = exp(-x * x) * env;
        waveSlope = (-x * exp(-x * x)) * env;

        // Деликатный органичный перекат зерна (легкий сдвиг вперёд на гребне и мягкий возврат без растягивания)
        float microDrift = (smoothGrain(fragCoord / max(20.0 * uDensity, 1.0) + float2(uWaveProgress * 1.4, 0.0)) - 0.5) * 2.0;
        noiseCoord = fragCoord + dir * (waveSlope * 3.4 * uDensity) + perp * (microDrift * waveCrest * 2.2 * uDensity);
    }

    // Единая чистая двухтоновая фактура мелкого шума (субпиксельно гладкая в движении)
    float grainScale = max(1.15, uDensity * 0.72);
    float gA = smoothGrain(noiseCoord / grainScale);
    float gB = smoothGrain(noiseCoord / (grainScale * 1.18) + float2(71.3, 19.7));

    float lightSpeck = smoothstep(0.62, 0.94, gA);
    float darkSpeck = smoothstep(0.64, 0.95, gB);

    // Плавный светлый перекат по крупинкам на гребне волны — естественно и без грязных полос
    float lightAmt = lightSpeck * (0.14 + waveCrest * 0.28 + max(0.0, waveSlope) * 0.12);
    float darkAmt = darkSpeck * (0.13 + max(0.0, -waveSlope) * 0.06);

    col = mix(col, uGlowCol.rgb, clamp(lightAmt + waveCrest * 0.07, 0.0, 0.42));
    col *= (1.0 - clamp(darkAmt, 0.0, 0.22));

    // Деликатный мягкий верхний innerShadow (как в FigCraft: offset [0, 4px], blur 16px, без резкой полосы)
    float2 halfSz = sz * 0.5;
    float2 pCenter = fragCoord - halfSz;
    float dShifted = sdRoundBox(pCenter - float2(0.0, uInnerOffsetY), halfSz, uRadius);
    float gaussInset = 1.0 / (1.0 + exp(-dShifted / max(uInnerBlur * 0.42, 1.0)));
    float topFade = smoothstep(sz.y * 0.48, 0.0, fragCoord.y);
    float sideSoft = smoothstep(0.0, sz.y * 0.24, fragCoord.x) * smoothstep(sz.x, sz.x - sz.y * 0.24, fragCoord.x);
    float topGlow = gaussInset * topFade * mix(0.65, 1.0, sideSoft) * 0.20;
    col = mix(col, uGlowCol.rgb, clamp(topGlow, 0.0, 0.22));

    return half4(col, 1.0);
}
"""

/** Кэшированная текстура зерна (запасной вариант для Android < 13 без AGSL). */
private object SupportBannerNoise {
    val brush: ShaderBrush by lazy {
        val size = 128
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val rng = java.util.Random(44444L)
        for (i in pixels.indices) {
            val r = rng.nextFloat()
            pixels[i] = when {
                r < 0.24f -> android.graphics.Color.argb(30, 255, 255, 255)
                r < 0.50f -> android.graphics.Color.argb(34, 18, 6, 22)
                else -> 0
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    }
}

/** Пухлое скруглённое сердечко (соотношение 1.09:1 как в макете FigCraft). */
private fun buildPlumpHeartPath(width: Float, height: Float): Path {
    val cx = width * 0.5f
    return Path().apply {
        moveTo(cx, height * 0.96f)
        cubicTo(
            width * 0.14f, height * 0.70f,
            0f, height * 0.44f,
            0f, height * 0.28f
        )
        cubicTo(
            0f, height * 0.10f,
            width * 0.14f, 0f,
            width * 0.29f, 0f
        )
        cubicTo(
            width * 0.39f, 0f,
            width * 0.46f, height * 0.06f,
            cx, height * 0.15f
        )
        cubicTo(
            width * 0.54f, height * 0.06f,
            width * 0.61f, 0f,
            width * 0.71f, 0f
        )
        cubicTo(
            width * 0.86f, 0f,
            width, height * 0.10f,
            width, height * 0.28f
        )
        cubicTo(
            width, height * 0.44f,
            width * 0.86f, height * 0.70f,
            cx, height * 0.96f
        )
        close()
    }
}

private fun DrawScope.drawDecorHeart(
    centerX: Float,
    centerY: Float,
    widthPx: Float,
    angleDeg: Float,
    fillColor: Color,
    highlightColor: Color,
    alpha: Float
) {
    val heightPx = widthPx * 0.917f
    val path = buildPlumpHeartPath(widthPx, heightPx)
    rotate(degrees = angleDeg, pivot = Offset(centerX, centerY)) {
        translate(left = centerX - widthPx * 0.5f, top = centerY - heightPx * 0.5f) {
            drawPath(
                path = path,
                brush = Brush.verticalGradient(
                    0.0f to fillColor.copy(alpha = alpha * 1.10f),
                    0.65f to fillColor.copy(alpha = alpha * 0.82f),
                    1.0f to fillColor.copy(alpha = alpha * 0.55f),
                    startY = 0f,
                    endY = heightPx
                )
            )
            drawPath(
                path = path,
                brush = Brush.verticalGradient(
                    0.0f to highlightColor.copy(alpha = alpha * 0.22f),
                    0.32f to Color.Transparent,
                    startY = 0f,
                    endY = heightPx
                )
            )
        }
    }
}

/**
 * Кнопка-баннер «Поддержать» по макету Untitle44444d.figcraft (в палитре Monet / Material 3 Expressive):
 * ровная геометрия, тонкий бархатный градиент, точная раскладка 5 сердечек справа,
 * мягкий верхний внутренний блик (innerShadow) и интерактивная волна по шуму из точки касания.
 */
@Composable
internal fun SupportEntryBanner(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 64.dp,
    cornerRadius: Dp = 24.dp,
    compact: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val interaction = remember { MutableInteractionSource() }

    var touchOrigin by remember { mutableStateOf(Offset.Zero) }
    val waveProgress = remember { Animatable(0f) }
    var waveJob by remember { mutableStateOf<Job?>(null) }

    val agslShader: Any? = remember {
        if (Build.VERSION.SDK_INT >= 33) KumoAgslApi33.createShader(SUPPORT_BANNER_NOISE_WAVE_AGSL)
        else null
    }

    // Тонкие, благородные тональные отношения макета FigCraft (перелив еле заметный — ~8–9 тонов HCT)
    val palette = remember(cs.primary) {
        if (cs.primary.isAchromatic()) {
            // Строгий монохром (чёрно-белый + нейтральный серый без цветных оттенков)
            arrayOf(
                Color(0xFF141414),
                Color(0xFF262626),
                Color(0xFFF5F5F5),
                Color(0xFF525252),
                Color(0xFFFFFFFF)
            )
        } else {
            val base = Hct.fromInt(cs.primary.toArgb())
            val h = base.hue
            val c = base.chroma.coerceIn(14.0, 52.0)
            val gradStart = Color(Hct.from(h, (c * 0.76).coerceAtLeast(10.0), 30.0).toInt())
            val gradEnd = Color(Hct.from(h, (c * 0.92).coerceAtMost(54.0), 39.0).toInt())
            val fgColor = Color(Hct.from(h, (c * 0.52).coerceAtMost(34.0), 91.0).toInt())
            val clusterColor = Color(Hct.from(h, (c * 0.72).coerceAtMost(44.0), 50.0).toInt())
            val glowColor = Color(Hct.from(h, (c * 0.34).coerceAtMost(22.0), 95.0).toInt())
            arrayOf(gradStart, gradEnd, fgColor, clusterColor, glowColor)
        }
    }
    val gradStart = palette[0]
    val gradEnd = palette[1]
    val fgColor = palette[2]
    val clusterColor = palette[3]
    val glowColor = palette[4]
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    touchOrigin = down.position
                    waveJob?.cancel()
                    waveJob = scope.launch {
                        waveProgress.snapTo(0.01f)
                        waveProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = 720, easing = CubicBezierEasing(0.20f, 0.88f, 0.34f, 1.0f))
                        )
                        waveProgress.snapTo(0f)
                    }
                }
            }
            .drawBehind {
                val w = size.width
                val h = size.height
                val wp = waveProgress.value
                val tx = if (touchOrigin == Offset.Zero) w * 0.5f else touchOrigin.x
                val ty = if (touchOrigin == Offset.Zero) h * 0.5f else touchOrigin.y
                val maxR = kotlin.math.hypot(
                    maxOf(tx, w - tx).toDouble(),
                    maxOf(ty, h - ty).toDouble()
                ).toFloat().coerceAtLeast(1f) * 1.12f

                val drawnAgsl = Build.VERSION.SDK_INT >= 33 && agslShader != null && KumoAgslApi33.drawSupportBanner(
                    scope = this,
                    shaderAny = agslShader,
                    width = w,
                    height = h,
                    radiusPx = cornerRadius.toPx().coerceAtMost(h * 0.5f),
                    gradStart = gradStart,
                    gradEnd = gradEnd,
                    glowColor = glowColor,
                    touchX = tx,
                    touchY = ty,
                    waveProgress = wp,
                    maxR = maxR,
                    innerOffsetY = 1.5.dp.toPx(),
                    innerBlur = 5.5.dp.toPx(),
                    density = density
                )
                if (!drawnAgsl) {
                    drawRect(
                        brush = Brush.linearGradient(
                            0.0f to gradStart,
                            1.0f to gradEnd,
                            start = Offset(w * 0.64f, -h * 0.14f),
                            end = Offset(w * 0.05f, h * 1.45f)
                        )
                    )
                    drawRect(brush = SupportBannerNoise.brush)
                    if (wp in 0.001f..0.999f) {
                        val r = (wp * maxR).coerceAtLeast(1f)
                        val env = sin(wp * PI).toFloat() * (1f - 0.3f * wp)
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.0f to Color.Transparent,
                                0.70f to glowColor.copy(alpha = 0.24f * env),
                                0.88f to glowColor.copy(alpha = 0.36f * env),
                                1.0f to Color.Transparent,
                                center = Offset(tx, ty),
                                radius = r
                            ),
                            radius = r,
                            center = Offset(tx, ty)
                        )
                    }
                    // Мягкий верхний внутренний блик (без жёсткой рамки)
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to glowColor.copy(alpha = 0.24f),
                            0.20f to glowColor.copy(alpha = 0.05f),
                            0.40f to Color.Transparent,
                            startY = 0f,
                            endY = h
                        )
                    )
                }

                // Точная раскладка 5 сердечек из Mask group макета — мягко и деликатно вписаны в бархатный фон
                drawDecorHeart(
                    centerX = w - 0.263f * h,
                    centerY = 0.782f * h,
                    widthPx = 0.613f * h,
                    angleDeg = 11.6f,
                    fillColor = clusterColor,
                    highlightColor = glowColor,
                    alpha = 0.42f
                )
                drawDecorHeart(
                    centerX = w - 0.753f * h,
                    centerY = 0.823f * h,
                    widthPx = 0.374f * h,
                    angleDeg = -37.1f,
                    fillColor = clusterColor,
                    highlightColor = glowColor,
                    alpha = 0.34f
                )
                drawDecorHeart(
                    centerX = w - 0.117f * h,
                    centerY = 0.378f * h,
                    widthPx = 0.262f * h,
                    angleDeg = 22.8f,
                    fillColor = clusterColor,
                    highlightColor = glowColor,
                    alpha = 0.30f
                )
                drawDecorHeart(
                    centerX = w - 0.662f * h,
                    centerY = 0.455f * h,
                    widthPx = 0.171f * h,
                    angleDeg = -22.2f,
                    fillColor = clusterColor,
                    highlightColor = glowColor,
                    alpha = 0.24f
                )
                drawDecorHeart(
                    centerX = w - 0.418f * h,
                    centerY = 0.369f * h,
                    widthPx = 0.153f * h,
                    angleDeg = 19.4f,
                    fillColor = clusterColor,
                    highlightColor = glowColor,
                    alpha = 0.24f
                )
                // Тонкий слой зерна поверх сердечек, чтобы они буквально растворялись в фактуре кнопки
                drawRect(brush = SupportBannerNoise.brush, alpha = 0.45f)
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    runCatching { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
                    onClick()
                }
            )
            .padding(start = if (compact) 16.dp else 18.dp, end = 20.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(if (compact) 23.dp else 26.dp)
            )
            Text(
                text = tr("Поддержать"),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = if (compact) 17.5.sp else 19.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.15).sp
                ),
                color = fgColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ============================================================================
// ЭКРАН «ПОДДЕРЖАТЬ» (MATERIAL 3 EXPRESSIVE · ТОЛЬКО ЧЕСТНЫЕ СЕРВЕРНЫЕ ФИЧИ)
// ============================================================================

private fun formatCountSpaces(n: Int): String {
    val s = n.coerceAtLeast(0).toString()
    val sb = StringBuilder(s.length + s.length / 3)
    for (i in s.indices) {
        if (i > 0 && (s.length - i) % 3 == 0) sb.append(' ')
        sb.append(s[i])
    }
    return sb.toString()
}

private const val KUMO_PROGRESSIVE_BUBBLE_AGSL = """
uniform float2 uSize;
uniform float2 uPad;
uniform float4 uRadii;
uniform float2 uBlurStart;
uniform float2 uBlurEnd;
uniform float uStartSigma;
uniform float uEndSigma;
uniform float uTailSide;
uniform float4 uTopCol;
uniform float4 uBotCol;

float sdRoundBox(float2 p, float2 b, float4 r) {
    float2 rr = (p.x > 0.0) ? float2(r.y, r.z) : float2(r.x, r.w);
    float rad = (p.y > 0.0) ? rr.y : rr.x;
    float2 q = abs(p) - b + rad;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - rad;
}

// Точный органичный контур речевой плашки из Unti3tled.figcraft (Rectangle 291):
// пухлые скруглённые углы (37.8% высоты) + мягко расходящийся чёткий нижний уголок-клювик без отдельного треугольника
float sdSpeechBubble(float2 local, float2 sz, float side) {
    float x = (side > 0.0) ? local.x : (sz.x - local.x);
    float y = local.y;
    float bw = sz.x * 0.9626;
    float bh = sz.y * 0.9530;
    float ty = clamp((y - 0.46 * sz.y) / max(0.54 * sz.y, 1.0), 0.0, 1.0);
    float tyPow = mix(ty * sqrt(ty), ty * ty, 0.30);
    float flareX = (sz.x - bw) * tyPow;
    float tx = clamp((x - 0.70 * sz.x) / max(0.30 * sz.x, 1.0), 0.0, 1.0);
    float txPow = mix(tx * sqrt(tx), tx * tx, 0.60);
    float flareY = (sz.y - bh) * txPow;
    float wx = x - flareX * smoothstep(0.55 * sz.x, 0.96 * sz.x, x);
    float wy = y - flareY * smoothstep(0.50 * sz.y, 0.95 * sz.y, y);
    float rBig = min(bw, bh) * 0.378;
    float rTip = min(bw, bh) * 0.053;
    return sdRoundBox(float2(wx, wy) - float2(bw, bh) * 0.5, float2(bw, bh) * 0.5, float4(rBig, rBig, rTip, rBig));
}

// Точная оптическая аппроксимация erf(x) (Winitzki) для настоящего гауссова размытия без длинного «хвоста»
float approxErf(float x) {
    float a = abs(x);
    float x2 = min(a * a, 36.0);
    float e = sqrt(max(1.0 - exp(-x2 * (1.27323954 + 0.14001228 * x2) / (1.0 + 0.14001228 * x2)), 0.0));
    return (x < 0.0) ? -e : e;
}

half4 main(float2 fc) {
    float2 local = fc - uPad;
    float2 uv = clamp(local / max(uSize, float2(1.0)), 0.0, 1.0);
    float sdf;
    if (abs(uTailSide) > 0.5) {
        sdf = sdSpeechBubble(local, uSize, uTailSide);
    } else {
        sdf = sdRoundBox(local - uSize * 0.5, uSize * 0.5, uRadii);
    }

    float2 dir = uBlurEnd - uBlurStart;
    float len2 = max(dot(dir, dir), 0.0001);
    float prog = clamp(dot(uv - uBlurStart, dir) / len2, 0.0, 1.0);
    // Плавный почти линейный градиент прогрессивного блюра (как в Figma layerBlur progressive)
    float bw = prog * mix(1.0, sqrt(prog), 0.44);
    float sigma = mix(uStartSigma, uEndSigma, clamp(bw, 0.0, 1.0));

    // Гауссово затухание 0.5 * erfc(sdf / (sqrt(2) * sigma)) + мягкое гашение к краям холста -> ноль видимых граней!
    float alpha = 0.5 * (1.0 - approxErf(sdf / max(sigma * 1.41421356, 0.65)));
    float2 totalSize = uSize + 2.0 * uPad;
    float edgeDist = min(min(fc.x, totalSize.x - fc.x), min(fc.y, totalSize.y - fc.y));
    float edgeFade = smoothstep(0.0, max(uPad.x * 0.40, 1.0), edgeDist);
    alpha = clamp(alpha * edgeFade, 0.0, 1.0);
    if (alpha <= 0.001) return half4(0.0);
    float3 col = mix(uTopCol.rgb, uBotCol.rgb, uv.y);
    return half4(half3(col * alpha), half(alpha));
}
"""

@Composable
private fun KumoGlowBubble(
    topColor: Color,
    bottomColor: Color,
    topStart: Dp,
    topEnd: Dp,
    bottomEnd: Dp,
    bottomStart: Dp,
    blurStartX: Float = 0.5f,
    blurStartY: Float = 0.04f,
    blurEndX: Float = 0.5f,
    blurEndY: Float = 1.02f,
    startBlurDp: Dp = 0.75.dp,
    endBlurDp: Dp = 12.dp,
    tailSide: Float = 0f,
    tailSizeDp: Dp = 14.dp,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (onClick != null && pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f),
        label = "kumoBubbleScale"
    )
    val agslShader: Any? = remember {
        if (Build.VERSION.SDK_INT >= 33) KumoAgslApi33.createShader(KUMO_PROGRESSIVE_BUBBLE_AGSL) else null
    }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .drawBehind {
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) return@drawBehind
                val maxR = minOf(w, h) * 0.5f
                val tl = topStart.toPx().coerceAtMost(maxR)
                val tr = topEnd.toPx().coerceAtMost(maxR)
                val br = bottomEnd.toPx().coerceAtMost(maxR)
                val bl = bottomStart.toPx().coerceAtMost(maxR)
                val endPx = endBlurDp.toPx().coerceAtLeast(1f)
                val startPx = startBlurDp.toPx().coerceAtLeast(0.6f)
                val tailPx = if (kotlin.math.abs(tailSide) > 0.5f) tailSizeDp.toPx() else 0f
                val padPx = maxOf(endPx * 3.1f, tailPx * 2.0f, 24.dp.toPx())

                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    val drawnAgsl = Build.VERSION.SDK_INT >= 33 && agslShader != null && KumoAgslApi33.drawProgressiveBubble(
                        nativeCanvas = native,
                        paint = paint,
                        shaderAny = agslShader,
                        width = w,
                        height = h,
                        padPx = padPx,
                        tl = tl,
                        tr = tr,
                        br = br,
                        bl = bl,
                        blurStartX = blurStartX,
                        blurStartY = blurStartY,
                        blurEndX = blurEndX,
                        blurEndY = blurEndY,
                        startPx = startPx,
                        endPx = endPx,
                        tailSide = tailSide,
                        topColor = topColor,
                        bottomColor = bottomColor
                    )
                    if (!drawnAgsl) {
                        val path = android.graphics.Path().apply {
                            if (kotlin.math.abs(tailSide) > 0.5f) {
                                val bw = w * 0.9626f
                                val bh = h * 0.9530f
                                val r = minOf(bw, bh) * 0.378f
                                val rt = minOf(bw, bh) * 0.053f
                                moveTo(r, 0f)
                                lineTo(bw - r, 0f)
                                arcTo(android.graphics.RectF(bw - 2f * r, 0f, bw, 2f * r), -90f, 90f, false)
                                lineTo(bw, h * 0.48f)
                                cubicTo(bw, h * 0.68f, w * 0.985f, h * 0.85f, w - rt * 0.35f, h - rt * 1.1f)
                                quadTo(w, h, w - rt * 1.1f, h - rt * 0.15f)
                                cubicTo(w * 0.86f, bh + (h - bh) * 0.32f, w * 0.78f, bh, w * 0.70f, bh)
                                lineTo(r, bh)
                                arcTo(android.graphics.RectF(0f, bh - 2f * r, 2f * r, bh), 90f, 90f, false)
                                lineTo(0f, r)
                                arcTo(android.graphics.RectF(0f, 0f, 2f * r, 2f * r), 180f, 90f, false)
                                close()
                                if (tailSide < 0f) {
                                    val m = android.graphics.Matrix()
                                    m.setScale(-1f, 1f, w * 0.5f, 0f)
                                    transform(m)
                                }
                            } else {
                                val radii = floatArrayOf(tl, tl, tr, tr, br, br, bl, bl)
                                addRoundRect(android.graphics.RectF(0f, 0f, w, h), radii, android.graphics.Path.Direction.CW)
                            }
                        }
                        val grad = android.graphics.LinearGradient(
                            0f, 0f, 0f, h,
                            topColor.toArgb(), bottomColor.toArgb(),
                            android.graphics.Shader.TileMode.CLAMP
                        )
                        val maskDstIn = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
                        }
                        val layerBounds = android.graphics.RectF(-padPx, -padPx, w + padPx, h + padPx)

                        val s1 = native.saveLayer(layerBounds, null)
                        val blurPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            shader = grad
                            maskFilter = android.graphics.BlurMaskFilter(endPx, android.graphics.BlurMaskFilter.Blur.NORMAL)
                        }
                        native.drawPath(path, blurPaint)
                        maskDstIn.shader = android.graphics.LinearGradient(
                            blurStartX * w, blurStartY * h, blurEndX * w, blurEndY * h,
                            0x00FFFFFF, 0xFFFFFFFF.toInt(),
                            android.graphics.Shader.TileMode.CLAMP
                        )
                        native.drawRect(layerBounds, maskDstIn)
                        native.restoreToCount(s1)

                        val s2 = native.saveLayer(layerBounds, null)
                        val sharpPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            shader = grad
                        }
                        native.drawPath(path, sharpPaint)
                        maskDstIn.shader = android.graphics.LinearGradient(
                            blurStartX * w, blurStartY * h, blurEndX * w, blurEndY * h,
                            0xFFFFFFFF.toInt(), 0x18FFFFFF,
                            android.graphics.Shader.TileMode.CLAMP
                        )
                        native.drawRect(layerBounds, maskDstIn)
                        native.restoreToCount(s2)
                    }
                }
            }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick
                    )
                } else Modifier
            ),
        content = content
    )
}

/** Официальные векторные логотипы провайдеров моделей (@lobehub/icons-static-svg): DeepSeek, Qwen, Google Gemini, OpenAI, Claude. */
@Composable
internal fun ProModelBrandIcon(
    modelId: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val resId = when {
        modelId.contains("deepseek", ignoreCase = true) -> R.drawable.ic_brand_deepseek
        modelId.contains("qwen", ignoreCase = true) -> R.drawable.ic_brand_qwen
        modelId.contains("gemma", ignoreCase = true) || modelId.contains("gemini", ignoreCase = true) -> R.drawable.ic_brand_gemini
        modelId.contains("gpt", ignoreCase = true) || modelId.contains("openai", ignoreCase = true) -> R.drawable.ic_brand_openai
        modelId.contains("claude", ignoreCase = true) || modelId.contains("anthropic", ignoreCase = true) -> R.drawable.ic_brand_claude
        else -> null
    }
    if (resId != null) {
        Icon(
            painter = painterResource(resId),
            contentDescription = null,
            tint = color,
            modifier = modifier
        )
    } else {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = color,
            modifier = modifier
        )
    }
}

@Composable
private fun TelegramPaperPlaneIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / 105f
        val sy = size.height / 88f
        val path = Path().apply {
            moveTo(96.5f * sx, 1.0f * sy)
            lineTo(3.5f * sx, 36.9f * sy)
            cubicTo(-0.2f * sx, 38.6f * sy, -1.6f * sx, 41.9f * sy, 2.5f * sx, 43.7f * sy)
            lineTo(26.4f * sx, 51.3f * sy)
            lineTo(84.1f * sx, 15.6f * sy)
            cubicTo(87.3f * sx, 13.4f * sy, 90.5f * sx, 14.0f * sy, 87.7f * sx, 16.5f * sy)
            lineTo(38.2f * sx, 61.4f * sy)
            lineTo(36.6f * sx, 80.4f * sy)
            cubicTo(38.0f * sx, 83.3f * sy, 40.7f * sx, 83.3f * sy, 42.4f * sx, 81.9f * sy)
            lineTo(56.1f * sx, 68.9f * sy)
            lineTo(79.6f * sx, 86.5f * sy)
            cubicTo(85.0f * sx, 89.7f * sy, 88.0f * sx, 87.6f * sy, 89.2f * sx, 81.7f * sy)
            lineTo(104.6f * sx, 8.7f * sy)
            cubicTo(106.2f * sx, 1.4f * sy, 103.4f * sx, -1.8f * sy, 96.5f * sx, 1.0f * sy)
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
internal fun SupporterBadgePill(
    number: Int = 0,
    isOg: Boolean = false,
    compact: Boolean = false,
    labelOverride: String? = null,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val pillBg = if (isDark) Color(0xFF162C22) else Color(0xFFE7F5EC)
    val pillBorder = if (isDark) Color(0xFF6DD58C).copy(alpha = 0.28f) else Color(0xFF1E8E5A).copy(alpha = 0.22f)
    val dotColor = if (isDark) Color(0xFF6DD58C) else Color(0xFF1E8E5A)
    val textColor = if (isDark) Color(0xFFB5E9C6) else Color(0xFF135C39)
    val text = labelOverride ?: tr("Pro-баланс активен")
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(pillBg)
            .border(1.dp, pillBorder, CircleShape)
            .padding(
                horizontal = if (compact) 8.dp else 11.dp,
                vertical = if (compact) 3.dp else 5.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 6.dp else 7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = text,
            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun SupporterPage(settings: KeyboardSettings) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val status by ExpressiveCloud.status.collectAsState()

    val kumoStyle = KumoStyle.from(settings.kumoStyle)
    var busy by remember { mutableStateOf(false) }
    var authPolling by remember { mutableStateOf(false) }
    var authPollJob by remember { mutableStateOf<Job?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var backupBusy by remember { mutableStateOf(false) }
    var restoreConfirm by remember { mutableStateOf(false) }
    var advancedOpen by remember { mutableStateOf(false) }
    var legacyKeyOpen by remember { mutableStateOf(false) }
    var keyInput by remember { mutableStateOf(ExpressiveCloud.supporterKey(context)) }
    var workerDialog by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }

    fun hapticTick() {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun hapticClick() {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    fun hapticConfirm() {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(code)
    }

    // The local badge cache contains membership only. A missing balance is not zero.
    var balanceKnown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        ExpressiveCloud.hydrateFromCache(context)
        ExpressiveCloud.refreshStatus(context).fold(
            onSuccess = { balanceKnown = true },
            onFailure = {
                if (status.isSupporter && !balanceKnown && !busy && !authPolling) {
                    statusMessage = tr("Не удалось связаться с сервером. Проверьте подключение и попробуйте снова.")
                }
            }
        )
    }
    DisposableEffect(Unit) {
        onDispose { authPollJob?.cancel() }
    }

    fun openUrl(url: String): Boolean =
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { statusMessage = tr("Не удалось открыть Telegram. Установите Telegram или браузер и попробуйте снова.") }.isSuccess

    fun refreshNow() {
        if (busy || authPolling) return
        hapticClick()
        busy = true
        refreshing = true
        statusMessage = null
        scope.launch {
            val r = ExpressiveCloud.refreshStatus(context)
            busy = false
            refreshing = false
            r.fold(
                onSuccess = {
                    hapticConfirm()
                    balanceKnown = true
                    statusMessage = tr("Статус синхронизирован")
                },
                onFailure = { statusMessage = tr("Не удалось связаться с сервером. Проверьте подключение и попробуйте снова.") }
            )
        }
    }

    fun startTelegramFlow() {
        if (busy || authPolling) return
        hapticConfirm()
        busy = true
        statusMessage = null
        scope.launch {
            val res = ExpressiveCloud.startTelegramAuth(context)
            busy = false
            res.fold(
                onSuccess = { sess ->
                    if (sess.deepLink.isNotBlank()) {
                        if (!openUrl(sess.deepLink)) return@fold
                        authPolling = true
                        statusMessage = tr("Ждём подтверждение в боте @{0}…", sess.botUsername)
                        authPollJob?.cancel()
                        authPollJob = scope.launch {
                            repeat(72) {
                                delay(2500L)
                                val poll = ExpressiveCloud.pollTelegramAuth(context, sess.token).getOrNull()
                                if (poll == "approved") {
                                    authPolling = false
                                    hapticConfirm()
                                    balanceKnown = true
                                    statusMessage = tr("Аккаунт Telegram подключён")
                                    return@launch
                                } else if (poll == "denied" || poll == "expired") {
                                    authPolling = false
                                    statusMessage = tr("Сессия входа истекла — попробуйте снова")
                                    return@launch
                                }
                            }
                            authPolling = false
                            statusMessage = tr("Время ожидания истекло. Попробуйте снова.")
                        }
                    } else {
                        if (!openUrl("https://t.me/Shahedeer")) return@fold
                        statusMessage = tr("Открыт контакт автора @Shahedeer.")
                    }
                },
                onFailure = {
                    statusMessage = tr("Не удалось связаться с сервером. Проверьте подключение и попробуйте снова.")
                }
            )
        }
    }

    var expandedPerk by remember { mutableStateOf<Int?>(null) }

    val proModelOptions = supportModelOptions()
    val activeModelId = settings.proAiModel.ifBlank { "auto" }

    val activeModelName = proModelOptions.firstOrNull { it.first == activeModelId }?.second ?: proModelOptions.first().second
    val supporter = status.isSupporter
    val offer = status.supportOffer
    val offerCreditsFormatted = formatCountSpaces(offer.packCredits).replace(' ', '\u202F')
    val isPending = busy || authPolling
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(88.dp)
                .wavyBackground(WavySpec.of(ExpressiveShapePreset.COOKIE_12).accent(settings), cs.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Favorite, null, Modifier.size(44.dp), tint = cs.onPrimaryContainer)
        }
        Text(
            text = if (supporter) {
                tr("Спасибо за поддержку!")
            } else "Expressive Keyboard",
            modifier = Modifier.padding(top = 16.dp),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = cs.onSurface
        )
        Text(
            text = if (supporter) {
                tr("У клавиатуры и лаунчера общий баланс без срока действия.")
            } else {
                tr("Поддержите развитие клавиатуры и работу Кумо.")
            },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { startTelegramFlow() },
                enabled = !isPending,
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                if (isPending && !refreshing) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                } else {
                    TelegramPaperPlaneIcon(LocalContentColor.current, Modifier.size(20.dp, 16.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = when {
                        authPolling -> tr("Ждём подтверждение…")
                        busy && !refreshing -> tr("Открываю Telegram…")
                        supporter -> tr("Пополнить баланс")
                        else -> tr("Поддержать от {0} ₽", offer.priceRub)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold
                )
            }
            if (supporter) {
                FilledTonalIconButton(onClick = { refreshNow() }, enabled = !isPending, modifier = Modifier.size(56.dp)) {
                    if (refreshing) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, tr("Обновить баланс"))
                    }
                }
            }
        }
        Text(
            text = if (supporter) tr("За {0} ₽ — {1} запросов и {2} минут", offer.priceRub, offerCreditsFormatted, offer.whisperMinutes) else tr("Оплата в Telegram без подписки"),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            color = cs.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        statusMessage?.let { msg ->
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp)
                    .background(cs.surfaceContainerHigh, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(msg, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                if (authPolling) {
                    TextButton(onClick = {
                        hapticTick()
                        authPollJob?.cancel()
                        authPolling = false
                        statusMessage = null
                    }) { Text(tr("Отмена")) }
                }
            }
        }
    }

    SettingsSection(if (supporter) tr("Ваш баланс") else tr("За каждые {0} ₽", offer.priceRub)) {
        SupportPerkRow(
            icon = Icons.Rounded.AutoAwesome,
            title = if (supporter) tr("Pro-запросы") else tr("{0} Pro-запросов", offerCreditsFormatted),
            subtitle = if (supporter) tr(activeModelName) else proModelOptions
                .filter { it.first != "auto" }
                .joinToString(", ") { it.second },
            amount = if (supporter) {
                if (balanceKnown) formatCountSpaces(status.packCredits).replace(' ', '\u202F') else "—"
            } else null,
            expanded = expandedPerk == 0,
            onToggle = {
                hapticTick()
                expandedPerk = if (expandedPerk == 0) null else 0
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = tr("Модель для правки текста, ответов и команд Кумо выбирается вверху экрана"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant
                )
            }
        }

        SupportPerkRow(
            icon = Icons.Rounded.Mic,
            title = if (supporter) tr("Диктовка Whisper") else tr("{0} минут диктовки", offer.whisperMinutes),
            subtitle = if (supporter) "Без срока действия" else "Whisper",
            amount = if (supporter) {
                if (balanceKnown) formatQuotaDuration(status.whisperSeconds) else "—"
            } else null,
            expanded = expandedPerk == 1,
            onToggle = {
                hapticTick()
                expandedPerk = if (expandedPerk == 1) null else 1
            }
        ) {
            Text(
                text = tr("Whisper переводит речь в текст. Минуты не сгорают. Войдите через один аккаунт Telegram в клавиатуре и лаунчере, чтобы пользоваться общим балансом."),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant
            )
        }
    }

    SettingsSection(if (supporter) "Ваши возможности" else "После первой поддержки") {
        SupportPerkRow(
            icon = Icons.Rounded.CloudUpload,
            title = "Копия настроек в облаке",
            expanded = expandedPerk == 2,
            onToggle = {
                hapticTick()
                expandedPerk = if (expandedPerk == 2) null else 2
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = when {
                        !status.isSupporter -> tr("Темы и раскладки можно перенести на новый телефон через Telegram. Пароли и буфер обмена остаются на устройстве. После поддержки доступ к резервным копиям сохраняется навсегда.")
                        status.backupUpdatedAt.isNotBlank() -> tr("Последняя копия в облаке: {0} (UTC)", status.backupUpdatedAt)
                        else -> tr("В облаке пока нет копии — нажмите «Сохранить» ниже.")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant
                )
                if (supporter) Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            if (backupBusy) return@FilledTonalButton
                            hapticClick()
                            backupBusy = true
                            scope.launch {
                                val r = ExpressiveCloud.uploadBackup(context)
                                backupBusy = false
                                r.fold(
                                    onSuccess = {
                                        hapticConfirm()
                                        Toast.makeText(context, tr("Настройки сохранены в облако"), Toast.LENGTH_SHORT).show()
                                    },
                                    onFailure = { Toast.makeText(context, it.message ?: tr("Ошибка"), Toast.LENGTH_LONG).show() }
                                )
                            }
                        },
                        enabled = !backupBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CloudUpload, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Сохранить"))
                    }
                    OutlinedButton(
                        onClick = {
                            hapticTick()
                            restoreConfirm = true
                        },
                        enabled = !backupBusy && status.backupUpdatedAt.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CloudDownload, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Восстановить"))
                    }
                }
            }
        }

        SupportPerkRow(
            icon = Icons.Rounded.Forum,
            title = "Бета-версии и чат с автором",
            expanded = expandedPerk == 3,
            onToggle = {
                hapticTick()
                expandedPerk = if (expandedPerk == 3) null else 3
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = tr("В чате можно попробовать новые сборки и обсудить их со мной. Личное приглашение пришлёт бот в Telegram."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant
                )
                val botUser = status.botUsername.ifBlank { "ExpressiveSupportBot" }
                FilledTonalButton(
                    onClick = {
                        hapticClick()
                        openUrl("https://t.me/$botUser")
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    TelegramPaperPlaneIcon(
                        color = cs.onSecondaryContainer,
                        modifier = Modifier.width(16.dp).height(13.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Открыть @{0}", botUser))
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        SettingsSection("Маскот Кумо") {
            ToggleItem(
                icon = Icons.Rounded.Visibility,
                title = "Показывать плавающего Кумо",
                subtitle = "Живой помощник поверх настроек (зажатие открывает быстрое меню)",
                checked = settings.kumoVisible
            ) {
                hapticTick()
                KeyboardPrefs.edit(context) { putBoolean("kumo_visible", it) }
            }

            ToggleItem(
                icon = Icons.Rounded.Palette,
                title = "Кумо в акцентный цвет темы",
                subtitle = "Перекрашивает Кумо под палитру клавиатуры вместо синего",
                checked = kumoStyle == KumoStyle.THEME_ADAPTIVE
            ) {
                hapticTick()
                KeyboardPrefs.edit(context) {
                    putString("kumo_style", if (it) KumoStyle.THEME_ADAPTIVE.id else KumoStyle.CLASSIC_BLUE.id)
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        SettingsSection("Дополнительно") {
            if (status.packCredits <= 0) {
                SupportPerkRow(
                    icon = Icons.Rounded.Tune,
                    title = "Бесплатные дневные лимиты",
                    expanded = advancedOpen,
                    onToggle = {
                        hapticTick()
                        advancedOpen = !advancedOpen
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        QuotaRow(tr("Правка текста и ответы"), status.kbText)
                        QuotaRow(tr("Кумо в клавиатуре"), status.kbAssistant)
                        QuotaRow(tr("Кумо в лаунчере"), status.launcherAi)
                        QuotaRow(tr("Диктовка Whisper"), status.whisperSec, isSeconds = true)
                    }
                }
            }
            if (!supporter) {
                ActionItem(
                    icon = Icons.Rounded.Refresh,
                    title = "Обновить статус поддержки",
                    subtitle = null,
                    onClick = { refreshNow() }
                ) {
                    if (refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }

            ActionItem(
                icon = Icons.Rounded.VpnKey,
                title = "Активировать старый ключ EXPR",
                subtitle = if (status.keyCode.isNotBlank()) status.keyCode else "Для ключей формата EXPR-XXXX-XXXX",
                onClick = {
                    hapticTick()
                    legacyKeyOpen = !legacyKeyOpen
                }
            )

            AnimatedVisibility(visible = legacyKeyOpen) {
                GroupItem {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = keyInput,
                            onValueChange = { keyInput = it.uppercase() },
                            label = { Text(tr("Ключ EXPR-XXXX-XXXX")) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (isPending) return@Button
                                hapticClick()
                                busy = true
                                scope.launch {
                                    val r = ExpressiveCloud.activateSupporter(context, keyInput)
                                    busy = false
                                    r.fold(
                                        onSuccess = {
                                            balanceKnown = true
                                            keyInput = it.keyCode
                                            hapticConfirm()
                                            Toast.makeText(context, tr("Ключ активирован"), Toast.LENGTH_SHORT).show()
                                        },
                                        onFailure = { Toast.makeText(context, it.message ?: tr("Ошибка"), Toast.LENGTH_LONG).show() }
                                    )
                                }
                            },
                            enabled = !isPending && keyInput.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(tr("Активировать ключ"))
                        }
                    }
                }
            }

            ActionItem(
                icon = Icons.Rounded.Cloud,
                title = "Адрес Expressive Cloud",
                subtitle = ExpressiveCloud.workerUrl(context, settings),
                onClick = {
                    hapticTick()
                    workerDialog = true
                }
            )
        }
    }

    if (restoreConfirm) {
        AlertDialog(
            onDismissRequest = { restoreConfirm = false },
            icon = { Icon(Icons.Rounded.CloudDownload, null) },
            title = { Text(tr("Восстановить из облака?")) },
            text = { Text(tr("Текущие настройки клавиатуры будут заменены сохранённой копией от {0}.", status.backupUpdatedAt)) },
            confirmButton = {
                Button(onClick = {
                    restoreConfirm = false
                    hapticClick()
                    backupBusy = true
                    scope.launch {
                        val r = ExpressiveCloud.restoreBackup(context)
                        backupBusy = false
                        r.fold(
                            onSuccess = { cnt ->
                                hapticConfirm()
                                Toast.makeText(context, tr("Восстановлено параметров: {0}", cnt), Toast.LENGTH_SHORT).show()
                            },
                            onFailure = { Toast.makeText(context, it.message ?: tr("Ошибка"), Toast.LENGTH_LONG).show() }
                        )
                    }
                }) { Text(tr("Восстановить")) }
            },
            dismissButton = {
                TextButton(onClick = { restoreConfirm = false }) { Text(tr("Отмена")) }
            }
        )
    }

    if (workerDialog) {
        TextInputDialog(
            title = "Адрес Expressive Cloud",
            initial = settings.cloudWorkerUrl.ifBlank { ExpressiveCloud.DEFAULT_WORKER_URL },
            hint = ExpressiveCloud.DEFAULT_WORKER_URL,
            onDismiss = { workerDialog = false }
        ) { url ->
            KeyboardPrefs.edit(context) { putString(ExpressiveCloud.PREF_WORKER_URL, url.trim()) }
            workerDialog = false
        }
    }
}

@Composable
private fun SupportPerkRow(
    icon: ImageVector,
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    subtitle: String? = null,
    amount: String? = null,
    expandedContent: @Composable () -> Unit
) {
    val rotation by animateFloatAsState(
        if (expanded) 180f else 0f, tween(180, easing = CubicBezierEasing(.22f, 1f, .36f, 1f)),
        label = "supportChevron"
    )
    ActionItem(icon, title, subtitle, onClick = onToggle) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (amount != null) {
                Text(
                    amount,
                    modifier = Modifier.padding(end = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Icon(
                Icons.Rounded.KeyboardArrowDown, null,
                Modifier.graphicsLayer { rotationZ = rotation },
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    if (expanded) {
        GroupItem {
            Box(Modifier.fillMaxWidth().padding(16.dp)) { expandedContent() }
        }
    }
}

private fun formatQuotaDuration(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    val m = s / 60
    val r = s % 60
    return if (r == 0) tr("{0} мин", m) else "$m:${r.toString().padStart(2, '0')}"
}

@Composable
private fun QuotaRow(
    title: String,
    bucket: CloudQuotaBucket,
    isSeconds: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    val limit = bucket.limit.coerceAtLeast(1)
    val rem = bucket.remaining.coerceIn(0, limit)
    val remainingFrac = (rem.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
    val valueText = if (isSeconds) {
        "${formatQuotaDuration(rem)} / ${formatQuotaDuration(limit)}"
    } else {
        "$rem / $limit"
    }
    val barColor = if (rem == 0) cs.onSurfaceVariant.copy(alpha = 0.45f) else cs.primary

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                valueText,
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = cs.onSurfaceVariant
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(cs.surfaceContainerHighest)
        ) {
            if (remainingFrac > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(remainingFrac)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(barColor)
                )
            }
        }
    }
}

// ============================================================================
// ГОЛОСОВОЙ ВВОД КУМО (1:1 ПО ExpressiveLauncher/VoiceController.kt)
// ============================================================================

private class KumoVoiceInput(
    private val context: Context,
    private val onPartialText: (String) -> Unit,
    private val onFinalText: (String) -> Unit,
    private val onVoiceLevel: (Float) -> Unit,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onError: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var sessionToken = 0
    private var lastPartialText = ""
    private var sessionCommitted = false
    private var silenceStopRunnable: Runnable? = null
    private var forceCommitRunnable: Runnable? = null

    val isListening: Boolean get() = listening

    private fun cancelTimers() {
        silenceStopRunnable?.let(mainHandler::removeCallbacks)
        forceCommitRunnable?.let(mainHandler::removeCallbacks)
        silenceStopRunnable = null
        forceCommitRunnable = null
    }

    private fun commitIfPending(token: Int, textOverride: String? = null) {
        if (token != sessionToken || sessionCommitted) return
        val text = (textOverride ?: lastPartialText).trim()
        sessionCommitted = true
        cancelTimers()
        listening = false
        onVoiceLevel(0f)
        onListeningChanged(false)
        runCatching { recognizer?.cancel(); recognizer?.destroy() }
        recognizer = null
        if (text.isNotEmpty()) onFinalText(text)
    }

    private fun scheduleSilenceCommit(token: Int, stopDelayMs: Long) {
        cancelTimers()
        val stopRun = Runnable {
            if (token != sessionToken || sessionCommitted) return@Runnable
            runCatching { recognizer?.stopListening() }
            val forceRun = Runnable { commitIfPending(token) }
            forceCommitRunnable = forceRun
            mainHandler.postDelayed(forceRun, 420L)
        }
        silenceStopRunnable = stopRun
        mainHandler.postDelayed(stopRun, stopDelayMs)
    }

    fun start(localeTag: String) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError(tr("Голосовой ввод недоступен на этом устройстве"))
            return
        }
        mainHandler.post {
            runCatching {
                cancelTimers()
                val token = ++sessionToken
                lastPartialText = ""
                sessionCommitted = false
                recognizer?.cancel()
                recognizer?.destroy()
                val sr = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer = sr
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        if (token != sessionToken) return
                        listening = true
                        onListeningChanged(true)
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {
                        if (token != sessionToken) return
                        onVoiceLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
                    }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        if (token != sessionToken || sessionCommitted) return
                        onVoiceLevel(0f)
                        if (lastPartialText.isNotEmpty()) {
                            cancelTimers()
                            val forceRun = Runnable { commitIfPending(token) }
                            forceCommitRunnable = forceRun
                            mainHandler.postDelayed(forceRun, 450L)
                        }
                    }
                    override fun onError(error: Int) {
                        if (token != sessionToken || sessionCommitted) return
                        if (lastPartialText.isNotEmpty() && (
                                error == SpeechRecognizer.ERROR_NO_MATCH ||
                                    error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                                    error == SpeechRecognizer.ERROR_CLIENT
                                )
                        ) {
                            commitIfPending(token)
                            return
                        }
                        cancelTimers()
                        listening = false
                        onVoiceLevel(0f)
                        onListeningChanged(false)
                        runCatching { recognizer?.cancel(); recognizer?.destroy() }
                        recognizer = null
                        if (error == SpeechRecognizer.ERROR_CLIENT ||
                            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                            error == SpeechRecognizer.ERROR_NO_MATCH ||
                            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                        ) return
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_AUDIO -> tr("Ошибка микрофона")
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> tr("Нет сети для распознавания речи")
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> tr("Нет разрешения на микрофон")
                            else -> tr("Ошибка голосового ввода")
                        }
                        onError(msg)
                    }
                    override fun onResults(results: Bundle?) {
                        if (token != sessionToken || sessionCommitted) return
                        val finalText = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim().orEmpty()
                        commitIfPending(token, finalText.ifEmpty { lastPartialText })
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        if (token != sessionToken || sessionCommitted) return
                        val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            lastPartialText = text
                            onPartialText(text)
                            scheduleSilenceCommit(token, stopDelayMs = 1150L)
                        }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 10000)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3500)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000)
                }
                listening = true
                onListeningChanged(true)
                sr.startListening(intent)
            }.onFailure {
                listening = false
                onListeningChanged(false)
                onError(tr("Не удалось запустить распознавание речи"))
            }
        }
    }

    fun stop(commitPartial: Boolean = false) {
        mainHandler.post {
            if (commitPartial && lastPartialText.isNotEmpty() && !sessionCommitted) {
                commitIfPending(sessionToken)
                return@post
            }
            sessionToken++
            sessionCommitted = true
            lastPartialText = ""
            cancelTimers()
            if (!listening && recognizer == null) return@post
            listening = false
            onVoiceLevel(0f)
            onListeningChanged(false)
            runCatching { recognizer?.cancel(); recognizer?.destroy() }
            recognizer = null
        }
    }

    fun release() {
        stop(commitPartial = false)
    }
}

// ============================================================================
// ДОСЛОВНЫЙ 1:1 ПОРТ AssistantOverlay ИЗ EXPRESSIVE LAUNCHER (РЕЖИМ EXPRESSIVE)
// С точными HCT-цветами, 94dp/64dp AskAiInputBar с микрофоном и эквалайзером,
// CompactResponseBubble, ActionResultCard, ExpandedChatSheet, EdgeAuraOverlay!
// ============================================================================

@Composable
internal fun KumoFloatingHost(
    settings: KeyboardSettings,
    isMainMenu: Boolean = true,
    onSupportPage: Boolean = false,
    onNavigate: (SettingsPage) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val haptic = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val cs = MaterialTheme.colorScheme
    val isDarkUi = cs.surface.luminance() < 0.5f
    val cloudStatus by ExpressiveCloud.status.collectAsState()
    LaunchedEffect(Unit) { ExpressiveCloud.hydrateFromCache(context) }
    val isSupporterNow = cloudStatus.isSupporter || ExpressiveCloud.isCachedSupporter(context)
    val kumoStyle = KumoStyle.resolve(settings.kumoStyle, isSupporterNow)

    // Одноразовая приветственная подсказка-пузырь от Кумо в главном меню (после установки или обновления)
    val tipPrefs = remember(context) { context.getSharedPreferences("kumo_ui_tips", Context.MODE_PRIVATE) }
    var longPressTipSeen by remember { mutableStateOf(tipPrefs.getBoolean("kumo_longpress_tip_v4", false)) }
    var longPressTipReady by remember { mutableStateOf(false) }
    var showWhisperInfoDialog by remember { mutableStateOf(false) }
    LaunchedEffect(isMainMenu, settings.kumoVisible, longPressTipSeen) {
        if (isMainMenu && settings.kumoVisible && !longPressTipSeen) {
            delay(420L)
            longPressTipReady = true
        } else {
            longPressTipReady = false
        }
    }
    fun dismissLongPressTip() {
        if (!longPressTipSeen) {
            longPressTipSeen = true
            longPressTipReady = false
            tipPrefs.edit().putBoolean("kumo_longpress_tip_v4", true).apply()
        }
    }

    val isOpen = KumoOverlayState.open
    var visibleInTree by remember { mutableStateOf(false) }
    var chatExpanded by remember { mutableStateOf(false) }
    var chatInTree by remember { mutableStateOf(false) }
    var buddyMenuOpen by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var sendJob by remember { mutableStateOf<Job?>(null) }
    var isListening by remember { mutableStateOf(false) }
    var listeningPending by remember { mutableStateOf(false) }
    var voiceLevel by remember { mutableFloatStateOf(0f) }
    var exprSeq by remember { mutableIntStateOf(0) }
    var expression by remember { mutableStateOf(MascotExpression()) }
    var activity by remember { mutableStateOf(MascotActivity.IDLE) }
    var messages by remember { mutableStateOf<List<AssistantChatItem>>(emptyList()) }
    val historyJson = remember { mutableStateListOf<JSONObject>() }
    var decayJob by remember { mutableStateOf<Job?>(null) }

    fun setEmotion(
        emotion: MascotEmotion,
        intensity: Float = 0.72f,
        gaze: MascotGaze = MascotGaze.USER,
        gesture: MascotGesture = MascotGesture.NONE,
        decayMs: Long = 4800L
    ) {
        exprSeq++
        expression = MascotExpression(emotion, intensity, gaze, gesture, exprSeq)
        decayJob?.cancel()
        if (emotion != MascotEmotion.NEUTRAL && decayMs > 0L) {
            decayJob = scope.launch {
                delay(decayMs)
                if (!sending && !isListening) {
                    exprSeq++
                    expression = MascotExpression(MascotEmotion.NEUTRAL, 0.55f, MascotGaze.USER, MascotGesture.NONE, exprSeq)
                    activity = MascotActivity.IDLE
                }
            }
        }
    }

    fun pokeKumo() {
        val reactions = listOf(
            Triple(MascotEmotion.HAPPY, MascotGesture.BOUNCE, 0.90f),
            Triple(MascotEmotion.LOVE, MascotGesture.BOUNCE, 0.94f),
            Triple(MascotEmotion.EXCITED, MascotGesture.SPIN, 0.95f),
            Triple(MascotEmotion.PLAYFUL, MascotGesture.WINK, 0.92f),
            Triple(MascotEmotion.PROUD, MascotGesture.CELEBRATE, 0.90f),
            Triple(MascotEmotion.CURIOUS, MascotGesture.TILT, 0.88f),
            Triple(MascotEmotion.SURPRISED, MascotGesture.BOUNCE, 0.90f),
            Triple(MascotEmotion.EMBARRASSED, MascotGesture.TILT, 0.90f),
            Triple(MascotEmotion.IRONIC, MascotGesture.WINK, 0.84f),
            Triple(MascotEmotion.CALM, MascotGesture.NOD, 0.82f),
            Triple(MascotEmotion.SLEEPY, MascotGesture.YAWN, 0.84f),
            Triple(MascotEmotion.ANGRY, MascotGesture.SHAKE, 0.86f)
        )
        val (e, g, k) = reactions[kotlin.random.Random.nextInt(reactions.size)]
        setEmotion(e, k, MascotGaze.USER, g, decayMs = 4200L)
    }

    lateinit var sendQuestion: (String) -> Unit
    val voiceController = remember(context) {
        KumoVoiceInput(
            context = context,
            onPartialText = { partial -> input = partial },
            onFinalText = { finalText ->
                input = ""
                sendQuestion(finalText)
            },
            onVoiceLevel = { lvl -> voiceLevel = lvl },
            onListeningChanged = { active ->
                listeningPending = false
                isListening = active
                if (active) {
                    activity = MascotActivity.LISTENING
                    if (expression.emotion == MascotEmotion.NEUTRAL) {
                        setEmotion(MascotEmotion.CURIOUS, 0.58f, MascotGaze.USER, MascotGesture.NONE, decayMs = 2800L)
                    }
                } else if (!sending) {
                    activity = MascotActivity.IDLE
                }
            },
            onError = { err ->
                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
            }
        )
    }
    DisposableEffect(voiceController) {
        onDispose { voiceController.release() }
    }

    fun voiceLocaleTag(): String = when (settings.appLanguage) {
        "ru" -> "ru-RU"
        "en" -> "en-US"
        else -> Locale.getDefault().toLanguageTag().ifBlank { "ru-RU" }
    }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        listeningPending = false
        if (!KumoOverlayState.open) return@rememberLauncherForActivityResult
        if (granted) {
            voiceController.start(voiceLocaleTag())
        } else {
            Toast.makeText(context, tr("Нет разрешения на микрофон"), Toast.LENGTH_SHORT).show()
        }
    }

    fun toggleVoice() {
        keyboard?.hide()
        if (voiceController.isListening || listeningPending) {
            listeningPending = false
            voiceController.stop(commitPartial = true)
            return
        }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            voiceController.start(voiceLocaleTag())
        } else {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val liveListening = isOpen && (isListening || listeningPending)
    val smoothListen = animateFloatAsState(
        targetValue = if (liveListening) 1f else 0f,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "kumoSmoothListen"
    )
    val smoothVoice = remember { Animatable(0f) }
    LaunchedEffect(liveListening) {
        if (!liveListening) {
            smoothVoice.animateTo(0f, spring(dampingRatio = 0.88f, stiffness = 140f))
            return@LaunchedEffect
        }
        snapshotFlow { voiceLevel }
            .collectLatest { target ->
                smoothVoice.animateTo(target.coerceIn(0f, 1f), spring(dampingRatio = 0.86f, stiffness = 130f))
            }
    }

    val openProgress = remember { Animatable(0f) }
    val expandProgress = remember { Animatable(0f) }

    // 1:1 с ExpressiveLauncher: при открытии сразу показываем «Слушаю…» (listeningPending) и через 220 мс
    // (после основного вылета) автоматически запускаем микрофон без лагов анимации!
    LaunchedEffect(isOpen) {
        if (isOpen) {
            visibleInTree = true
            val hasMicPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            listeningPending = hasMicPerm
            setEmotion(MascotEmotion.NEUTRAL, 0.60f, MascotGaze.USER, MascotGesture.NONE, decayMs = 0L)
            launch {
                delay(220L)
                if (!KumoOverlayState.open) {
                    listeningPending = false
                    return@launch
                }
                if (hasMicPerm) {
                    if (listeningPending && !voiceController.isListening && input.isEmpty() && !sending) {
                        voiceController.start(voiceLocaleTag())
                    } else {
                        listeningPending = false
                    }
                } else {
                    listeningPending = false
                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            openProgress.animateTo(1f, spring(dampingRatio = 0.92f, stiffness = 390f))
        } else if (visibleInTree) {
            listeningPending = false
            voiceController.stop(commitPartial = false)
            openProgress.animateTo(0f, spring(dampingRatio = 0.96f, stiffness = 540f))
            visibleInTree = false
            chatInTree = false
            chatExpanded = false
            expandProgress.snapTo(0f)
        }
    }

    LaunchedEffect(chatExpanded) {
        if (chatExpanded) {
            chatInTree = true
            expandProgress.animateTo(1f, spring(dampingRatio = 0.84f, stiffness = 360f))
        } else if (chatInTree) {
            expandProgress.animateTo(0f, spring(dampingRatio = 0.92f, stiffness = 460f))
            chatInTree = false
        }
    }

    BackHandler(enabled = isOpen || buddyMenuOpen) {
        when {
            buddyMenuOpen -> buddyMenuOpen = false
            chatExpanded -> chatExpanded = false
            else -> {
                voiceController.stop(commitPartial = false)
                KumoOverlayState.open = false
            }
        }
    }

    fun cancelGeneration() {
        sendJob?.cancel()
        sendJob = null
        sending = false
        activity = MascotActivity.IDLE
        setEmotion(MascotEmotion.NEUTRAL, 0.55f, MascotGaze.USER, MascotGesture.NONE, decayMs = 0L)
    }

    sendQuestion = { question: String ->
        val q = question.trim()
        if (q.isNotEmpty() && !sending) {
            voiceController.stop(commitPartial = false)
            keyboard?.hide()
            sending = true
            input = ""
            activity = MascotActivity.THINKING
            setEmotion(MascotEmotion.FOCUSED, 0.75f, MascotGaze.UP, MascotGesture.NONE, decayMs = 0L)
            messages = messages + AssistantChatItem(isUser = true, text = q)
            historyJson.add(JSONObject().put("role", "user").put("content", q))

            sendJob = scope.launch {
                try {
                    val tools = KeyboardAssistant.toolDefinitions()
                    val executedActions = mutableListOf<AssistantActionRecord>()
                    var rawFinal = ""
                    var meta = ""
                    var fatalErr: Throwable? = null

                    // Agentic multi-turn loop (up to 3 tool rounds): Kumo ALWAYS sees every OK / NO_CHANGE / Error
                    // result before speaking to the user, so it can self-correct and never pretends a failed tool worked!
                    for (round in 0 until 4) {
                        val allowToolsThisRound = round < 3
                        val diag = KeyboardAssistant.buildDiagnostics(context, KeyboardPrefs.current(context))
                        val payload = JSONArray().apply { historyJson.takeLast(14).forEach { put(it) } }
                        val res = ExpressiveCloud.requestAssistant(
                            context = context,
                            messages = payload,
                            diagnostics = diag,
                            tools = if (allowToolsThisRound) tools else JSONArray()
                        )
                        val reply = res.getOrNull()
                        if (reply == null) {
                            if (round == 0 && executedActions.isEmpty()) fatalErr = res.exceptionOrNull()
                            break
                        }
                        meta = reply.model
                            .substringAfterLast('/')
                            .replace("gpt-6-luna-pro", "GPT-6 Luna Pro")
                            .replace("gpt-6-luna", "GPT-6 Luna")
                            .replace("claude-haiku-5.5", "Claude Haiku 5.5")
                            .replace("qwen4-35b-a3b", "Qwen 4 35B")
                            .replace("deepseek-v4.1-flash-1214", "DeepSeek V4.1 Flash")
                            .replace("gemma-4-26b-a4b-it", "Gemma 4 26B")
                            .replace("gpt-oss-120b", "GPT-OSS 120B")

                        if (reply.toolCalls.isEmpty() || !allowToolsThisRound) {
                            rawFinal = reply.text
                            break
                        }

                        val toolCallsJson = JSONArray()
                        val toolResults = mutableListOf<JSONObject>()
                        for (tc in reply.toolCalls) {
                            toolCallsJson.put(
                                JSONObject().put("id", tc.id).put("type", "function")
                                    .put("function", JSONObject().put("name", tc.name).put("arguments", tc.argumentsJson))
                            )
                            val (toolOut, rec) = KeyboardAssistant.executeTool(context, tc)
                            if (rec != null) executedActions.add(rec)
                            toolResults.add(
                                JSONObject().put("role", "tool").put("tool_call_id", tc.id).put("content", toolOut)
                            )
                        }
                        historyJson.add(
                            JSONObject().put("role", "assistant")
                                .put("content", reply.text.ifBlank { "" })
                                .put("tool_calls", toolCallsJson)
                        )
                        toolResults.forEach { historyJson.add(it) }
                    }

                    if (fatalErr != null) {
                        activity = MascotActivity.ERROR
                        setEmotion(MascotEmotion.SAD, 0.82f, MascotGaze.DOWN, MascotGesture.SHAKE, decayMs = 5000L)
                        messages = messages + AssistantChatItem(
                            isUser = false,
                            text = tr("Не удалось связаться с облаком: {0}", fatalErr!!.message ?: tr("нет сети"))
                        )
                    } else {
                        if (rawFinal.isBlank()) {
                            rawFinal = if (executedActions.isNotEmpty()) tr("Готово, настройки применены!") else tr("Проверил настройки — всё уже в порядке.")
                        }
                        val (parsedMood, cleanText) = parseKumoMood(rawFinal, exprSeq + 1)
                        activity = if (executedActions.isNotEmpty()) MascotActivity.SUCCESS else MascotActivity.SPEAKING
                        if (executedActions.isNotEmpty() && parsedMood.emotion == MascotEmotion.NEUTRAL) {
                            setEmotion(MascotEmotion.EXCITED, 0.88f, MascotGaze.USER, MascotGesture.CELEBRATE, decayMs = 5200L)
                        } else {
                            setEmotion(parsedMood.emotion, parsedMood.intensity, parsedMood.gaze, parsedMood.gesture, decayMs = 5200L)
                        }
                        historyJson.add(JSONObject().put("role", "assistant").put("content", cleanText))
                        messages = messages + AssistantChatItem(
                            isUser = false,
                            text = cleanText.ifBlank { tr("Готово!") },
                            actions = executedActions,
                            meta = meta
                        )
                    }
                } finally {
                    sending = false
                    sendJob = null
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenMaxH = maxHeight
        val screenWpx = with(density) { maxWidth.toPx() }
        val screenHpx = with(density) { maxHeight.toPx() }
        val heroSizeDp = minOf(106.dp, maxWidth, maxHeight)
        val heroSizePx = with(density) { heroSizeDp.toPx() }
        val buddySizeDp = minOf(64.dp, heroSizeDp)
        val buddySizePx = with(density) { buddySizeDp.toPx() }
        val closedScale = if (heroSizePx > 0f) buddySizePx / heroSizePx else 1f
        val edgePadPx = with(density) { 14.dp.toPx() }
        val topSafePx = with(density) { WindowInsets.statusBars.getTop(density).toFloat() + 14.dp.toPx() }
        val navBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
        val imeBottomPx = WindowInsets.ime.getBottom(density).toFloat()
        val botSafePx = navBottomPx + with(density) { 92.dp.toPx() }
        val restingBounds = kumoBuddyBounds(screenWpx, screenHpx, buddySizePx, edgePadPx, topSafePx, botSafePx)
        val visibleBounds = kumoBuddyBounds(
            screenWpx, screenHpx, buddySizePx, edgePadPx, topSafePx,
            maxOf(botSafePx, imeBottomPx + edgePadPx)
        )
        val defaultBuddyPosition by rememberUpdatedState(restingBounds.bottomEnd)
        val currentVisibleBounds by rememberUpdatedState(visibleBounds)
        val buddyPosition = remember { mutableStateOf<Offset?>(null) }
        var isDragging by remember { mutableStateOf(false) }
        var dragTilt by remember { mutableFloatStateOf(0f) }
        var dragGaze by remember { mutableStateOf(Offset.Zero) }

        // Permanent viewport changes re-clamp the stored position; transient IME insets
        // only constrain the drawn position, so closing the keyboard restores the anchor.
        LaunchedEffect(restingBounds) {
            if (heroSizePx > 0f) {
                buddyPosition.value?.let { buddyPosition.value = restingBounds.clamp(it) }
            }
        }

        val keyboardVisible = imeBottomPx > with(density) { 60.dp.toPx() }
        val barHeightDp by animateDpAsState(
            if (keyboardVisible) 64.dp else 94.dp,
            tween(180, easing = FastOutSlowInEasing),
            label = "kumoBarHeight"
        )
        val barHeightPx = with(density) { barHeightDp.toPx() }
        val barHorizPadDp = if (keyboardVisible) 14.dp else 20.dp
        val barBottomPadDp by animateDpAsState(
            if (keyboardVisible) 10.dp else 18.dp,
            tween(180, easing = FastOutSlowInEasing),
            label = "kumoBarBottomPadding"
        )
        val barBottomPadPx = with(density) { barBottomPadDp.toPx() }
        val heroGapPx = with(density) { 10.5.dp.toPx() }
        val bottomInsetPx = maxOf(imeBottomPx, navBottomPx) + barBottomPadPx
        val heroTargetCenterX = screenWpx / 2f
        val heroTargetCenterY = kumoHeroCenterY(
            screenHpx, heroSizePx, topSafePx,
            screenHpx - bottomInsetPx - barHeightPx - heroGapPx - heroSizePx / 2f
        )
        val responseBottomDp = with(density) {
            ((screenHpx - (heroTargetCenterY - heroSizePx * 0.5f)).coerceAtLeast(0f) + 14.dp.toPx()).toDp()
        }

        val compactScrim = if (isDarkUi) 0.24f else 0.12f
        val expandedScrim = if (isDarkUi) 0.42f else 0.24f

        // 1. Оверлей 1:1 из ExpressiveLauncher AssistantOverlay.kt
        if (visibleInTree || isOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val cp = openProgress.value.coerceIn(0f, 1f)
                        val ep = expandProgress.value.coerceIn(0f, 1f)
                        if (cp > 0.001f) {
                            val scrim = compactScrim + (expandedScrim - compactScrim) * ep
                            drawRect(Color.Black.copy(alpha = scrim * cp))
                        }
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            keyboard?.hide()
                            KumoOverlayState.open = false
                        }
                    )
            ) {
                KumoEdgeAuraOverlay(
                    progressProvider = { openProgress.value.coerceIn(0f, 1f) },
                    expandProvider = { expandProgress.value.coerceIn(0f, 1f) },
                    voiceLevelProvider = { smoothVoice.value },
                    listenProgressProvider = { smoothListen.value },
                    isDarkUi = isDarkUi,
                    modifier = Modifier.fillMaxSize()
                )

                val latestAssistant = messages.lastOrNull { !it.isUser }
                val latestUser = messages.lastOrNull { it.isUser }
                val topSafeDp = with(density) { WindowInsets.statusBars.getTop(density).toDp() } + 14.dp
                val availableBubbleH = (screenMaxH - responseBottomDp - topSafeDp).coerceAtLeast(140.dp)

                if (!chatExpanded || chatInTree) {
                    AnimatedVisibility(
                        visible = isOpen && !chatExpanded && (latestAssistant != null || sending),
                        enter = fadeIn(tween(180)) + slideInVertically(spring(0.88f, 380f)) { it / 5 },
                        exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { it / 6 },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = responseBottomDp)
                            .graphicsLayer {
                                val ep = expandProgress.value.coerceIn(0f, 1f)
                                alpha = (1f - ep * 2.2f).coerceIn(0f, 1f)
                                translationY = -ep * 24.dp.toPx()
                                val s = 1f - 0.05f * ep
                                scaleX = s
                                scaleY = s
                            }
                    ) {
                        LauncherCompactResponseBubble(
                            userQuery = latestUser?.text.orEmpty(),
                            message = latestAssistant,
                            thinking = sending,
                            maxHeight = availableBubbleH,
                            onCopy = { text ->
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Kumo", text))
                                Toast.makeText(context, tr("Скопировано"), Toast.LENGTH_SHORT).show()
                            },
                            onExpand = { chatExpanded = true },
                            onUndo = { act ->
                                KeyboardAssistant.undoAction(context, act)
                                Toast.makeText(context, tr("Изменение отменено"), Toast.LENGTH_SHORT).show()
                            },
                            onNavigate = { target ->
                                KumoOverlayState.open = false
                                onNavigate(target)
                            }
                        )
                    }

                    // Нижнее парящее поле Ask AI с микрофоном, эквалайзером и AGSL-ободком — 1:1 как в ExpressiveLauncher!
                    LauncherAskAiInputBar(
                        value = input,
                        onValueChange = { input = it },
                        sending = sending,
                        overlayOpen = isOpen,
                        isListening = isListening || listeningPending,
                        voiceLevelProvider = { smoothVoice.value },
                        compact = keyboardVisible,
                        barHeight = barHeightDp,
                        onSend = { sendQuestion(input) },
                        onCancel = { cancelGeneration() },
                        onVoice = { toggleVoice() },
                        onInputFocus = {
                            listeningPending = false
                            if (isListening) voiceController.stop(commitPartial = false)
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .imePadding()
                            .navigationBarsPadding()
                            .padding(start = barHorizPadDp, end = barHorizPadDp, bottom = barBottomPadDp)
                            .graphicsLayer {
                                val cp = openProgress.value.coerceIn(0f, 1f)
                                val ep = expandProgress.value.coerceIn(0f, 1f)
                                alpha = cp * (1f - ep * 2.0f).coerceIn(0f, 1f)
                                translationY = (1f - cp) * 44.dp.toPx() + ep * 16.dp.toPx()
                                val s = (0.94f + 0.06f * cp) * (1f - 0.04f * ep)
                                scaleX = s
                                scaleY = s
                            }
                    )
                }

                // Полноэкранный раскрытый чат — 1:1 из ExpressiveLauncher ExpandedChatSheet!
                if (chatInTree || chatExpanded) {
                    LauncherExpandedChatSheet(
                        messages = messages,
                        input = input,
                        onInputChange = { input = it },
                        sending = sending,
                        isListening = isListening || listeningPending,
                        voiceLevelProvider = { smoothVoice.value },
                        expression = expression,
                        activity = activity,
                        kumoStyle = kumoStyle,
                        onPoke = { pokeKumo() },
                        onSend = { sendQuestion(it) },
                        onCancel = { cancelGeneration() },
                        onVoice = { toggleVoice() },
                        onInputFocus = {
                            listeningPending = false
                            if (isListening) voiceController.stop(commitPartial = false)
                        },
                        onClear = {
                            messages = emptyList()
                            historyJson.clear()
                            setEmotion(MascotEmotion.HAPPY, 0.72f, MascotGaze.USER, MascotGesture.WINK)
                        },
                        onCollapse = { chatExpanded = false },
                        onClose = { KumoOverlayState.open = false },
                        onUndo = { act ->
                            KeyboardAssistant.undoAction(context, act)
                            Toast.makeText(context, tr("Изменение отменено"), Toast.LENGTH_SHORT).show()
                        },
                        onNavigate = { target ->
                            KumoOverlayState.open = false
                            onNavigate(target)
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .imePadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .graphicsLayer {
                                val cp = openProgress.value.coerceIn(0f, 1f)
                                val ep = expandProgress.value.coerceIn(0f, 1.02f)
                                val epClamped = ep.coerceIn(0f, 1f)
                                transformOrigin = TransformOrigin(0.5f, 0.92f)
                                alpha = cp * (epClamped * 1.45f).coerceIn(0f, 1f)
                                scaleX = 0.88f + 0.12f * ep
                                scaleY = 0.56f + 0.44f * ep
                                translationY = (1f - cp) * 44.dp.toPx() + (1f - epClamped) * 52.dp.toPx()
                            }
                    )
                }
            }
        }

        // 1.5 Меню Material 3 Expressive по долгому зажатию на Кумо (точное позиционирование с реальной высотой!)
        if (buddyMenuOpen && !isOpen && heroSizePx > 0f) {
            val position = visibleBounds.clamp(buddyPosition.value ?: defaultBuddyPosition)
            val anchor = Rect(
                left = position.x,
                top = position.y,
                right = position.x + buddySizePx,
                bottom = position.y + buddySizePx
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        buddyMenuOpen = false
                    }
            ) {
                KumoAnchoredMenuBox(anchor = anchor, gapDp = 18.dp) {
                    KumoBuddyContextMenu(
                        kumoStyle = kumoStyle,
                        isSupporter = isSupporterNow,
                        status = cloudStatus,
                        selectedProModel = settings.proAiModel,
                        whisperVoice = settings.whisperVoice,
                        onToggleWhisper = { enabled ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            KeyboardPrefs.edit(context) { putBoolean("whisper_voice", enabled) }
                            pokeKumo()
                        },
                        onShowWhisperInfo = { showWhisperInfoDialog = true },
                        onSelectProModel = { modelId, label ->
                            if (isSupporterNow) {
                                KeyboardPrefs.edit(context) { putString("pro_ai_model", modelId) }
                                Toast.makeText(context, tr("Модель Pro: {0}", label), Toast.LENGTH_SHORT).show()
                                buddyMenuOpen = false
                                pokeKumo()
                            } else {
                                buddyMenuOpen = false
                                Toast.makeText(context, tr("Выбор модели доступен с Pro-балансом от {0} ₽", cloudStatus.supportOffer.priceRub), Toast.LENGTH_SHORT).show()
                                onNavigate(SettingsPage.SUPPORTER)
                            }
                        },
                        onToggleAccent = {
                            val next = if (kumoStyle == KumoStyle.CLASSIC_BLUE) KumoStyle.THEME_ADAPTIVE else KumoStyle.CLASSIC_BLUE
                            KeyboardPrefs.edit(context) { putString("kumo_style", next.id) }
                            buddyMenuOpen = false
                            pokeKumo()
                        },
                        onOpenKumoSettings = {
                            buddyMenuOpen = false
                            onNavigate(SettingsPage.SUPPORTER)
                        },
                        onOpenAiSettings = {
                            buddyMenuOpen = false
                            onNavigate(SettingsPage.TYPING)
                        },
                        onHideKumo = {
                            buddyMenuOpen = false
                            KeyboardPrefs.edit(context) { putBoolean("kumo_visible", false) }
                            Toast.makeText(context, tr("Кумо скрыт · вернуть можно в Настройки → Поддержать"), Toast.LENGTH_LONG).show()
                        }
                    )
                }
            }
        }

        // Separate drawing from input: the hero fades into the expanded chat and must
        // not leave a transparent hit target on top of it.
        val floatingVisible by remember {
            derivedStateOf { expandProgress.value < 0.53f }
        }
        val floatingInteractive by remember {
            derivedStateOf {
                if (KumoOverlayState.open) {
                    openProgress.value >= 0.96f && expandProgress.value < 0.06f
                } else {
                    !visibleInTree
                }
            }
        }

        if (showWhisperInfoDialog) {
            AlertDialog(
                onDismissRequest = { showWhisperInfoDialog = false },
                icon = {
                    Surface(
                        shape = CircleShape,
                        color = cs.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = cs.onPrimaryContainer, modifier = Modifier.size(24.dp))
                        }
                    }
                },
                title = {
                    Text(
                        tr("Что такое Whisper?"),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        tr("Whisper — это облачная нейросеть для точного распознавания голоса. Она лучше системного микрофона понимает быструю речь, акценты, шумный фон и сложные слова, а вместе с «Чистой диктовкой» сразу убирает слова-паразиты и оговорки.\n\nНа бесплатном тарифе доступно 3 минуты в день, а с Pro-балансом — без дневных ограничений."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        lineHeight = 20.sp
                    )
                },
                confirmButton = {
                    Button(onClick = { showWhisperInfoDialog = false }) {
                        Text(tr("Понятно"))
                    }
                },
                shape = RoundedCornerShape(28.dp),
                containerColor = cs.surfaceContainerHigh
            )
        }

        // 1.75 Приветственный речевой пузырь Кумо при первом заходе / после обновления (чистый M3 Expressive без размытия!)
        val showWelcomeSpeech = isMainMenu && settings.kumoVisible && !longPressTipSeen && longPressTipReady &&
            !isOpen && !buddyMenuOpen && floatingVisible && heroSizePx > 0f && !isDragging
        if (showWelcomeSpeech) {
            val position = visibleBounds.clamp(buddyPosition.value ?: defaultBuddyPosition)
            val anchor = Rect(
                left = position.x,
                top = position.y,
                right = position.x + buddySizePx,
                bottom = position.y + buddySizePx
            )
            val tailOnRight = anchor.center.x >= screenWpx * 0.45f
            val tipPop = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                tipPop.animateTo(1f, spring(dampingRatio = 0.70f, stiffness = 380f))
            }
            val floatTransition = rememberInfiniteTransition(label = "kumoTipFloat")
            val floatOffsetDp by floatTransition.animateFloat(
                initialValue = 0f,
                targetValue = -3.5f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1600, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "kumoTipBob"
            )
            val bubbleBg = remember(cs.surfaceContainerHighest, cs.primaryContainer, isDarkUi) {
                lerp(cs.surfaceContainerHighest, cs.primaryContainer, if (isDarkUi) 0.26f else 0.34f)
            }
            val bubbleBorder = cs.primary.copy(alpha = if (isDarkUi) 0.30f else 0.24f)
            KumoAnchoredMenuBox(anchor = anchor, gapDp = 12.dp) {
                Column(
                    horizontalAlignment = if (tailOnRight) Alignment.End else Alignment.Start,
                    modifier = Modifier
                        .widthIn(max = 264.dp)
                        .graphicsLayer {
                            val p = tipPop.value
                            alpha = p.coerceIn(0f, 1f)
                            val s = 0.84f + 0.16f * p
                            scaleX = s
                            scaleY = s
                            translationY = (1f - p) * 10.dp.toPx() + floatOffsetDp.dp.toPx()
                        }
                ) {
                    Surface(
                        onClick = {
                            dismissLongPressTip()
                            pokeKumo()
                        },
                        shape = RoundedCornerShape(
                            topStart = 22.dp,
                            topEnd = 22.dp,
                            bottomStart = if (tailOnRight) 22.dp else 8.dp,
                            bottomEnd = if (tailOnRight) 8.dp else 22.dp
                        ),
                        color = bubbleBg,
                        shadowElevation = 10.dp,
                        tonalElevation = 4.dp,
                        border = BorderStroke(1.dp, bubbleBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 16.dp, top = 11.dp, bottom = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = cs.primary,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.TouchApp,
                                        contentDescription = null,
                                        tint = cs.onPrimary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = tr("Зажми меня"),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.5.sp
                                    ),
                                    color = cs.onSurface,
                                    maxLines = 1
                                )
                                Text(
                                    text = tr("Модели, Whisper и настройки"),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 12.sp,
                                        lineHeight = 15.sp
                                    ),
                                    color = cs.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                    // Аккуратный мягкий хвостик-указатель в сторону Кумо
                    Canvas(
                        modifier = Modifier
                            .padding(horizontal = 22.dp)
                            .size(width = 16.dp, height = 8.dp)
                    ) {
                        val tail = Path().apply {
                            if (tailOnRight) {
                                moveTo(0f, 0f)
                                lineTo(size.width, 0f)
                                cubicTo(size.width * 0.92f, size.height * 0.55f, size.width * 0.72f, size.height, size.width * 0.58f, size.height)
                                cubicTo(size.width * 0.42f, size.height, size.width * 0.16f, size.height * 0.45f, 0f, 0f)
                            } else {
                                moveTo(0f, 0f)
                                lineTo(size.width, 0f)
                                cubicTo(size.width * 0.84f, size.height * 0.45f, size.width * 0.58f, size.height, size.width * 0.42f, size.height)
                                cubicTo(size.width * 0.28f, size.height, size.width * 0.08f, size.height * 0.55f, 0f, 0f)
                            }
                            close()
                        }
                        drawPath(tail, color = bubbleBg)
                    }
                }
            }
        }

        if (heroSizePx > 0f && floatingVisible && (settings.kumoVisible || visibleInTree || isOpen)) {
            val touchSlop = viewConfig.touchSlop
            fun tapKumo() {
                dismissLongPressTip()
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                if (isOpen) pokeKumo() else {
                    buddyMenuOpen = false
                    KumoOverlayState.open = true
                }
            }
            fun showKumoMenu() {
                dismissLongPressTip()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                pokeKumo()
                buddyMenuOpen = true
            }
            val interactionModifier = if (floatingInteractive && !chatExpanded && !chatInTree) {
                Modifier
                    .semantics {
                        contentDescription = "Kumo"
                        role = Role.Button
                        onClick { tapKumo(); true }
                        if (!isOpen) onLongClick { showKumoMenu(); true }
                    }
                    .pointerInput(isOpen, closedScale, touchSlop) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            down.consume()
                            var displacement = Offset.Zero
                            var exceededSlop = false
                            var longPressed = false
                            val longPressJob = if (!isOpen) scope.launch {
                                delay(viewConfig.longPressTimeoutMillis)
                                if (!exceededSlop) {
                                    longPressed = true
                                    showKumoMenu()
                                }
                            } else null

                            try {
                                while (true) {
                                    val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    if (ch.isConsumed) break

                                    // Closed mascot is rendered at 64 / 106 scale; motion and
                                    // touch slop must both be in unscaled viewport pixels.
                                    val delta = kumoScreenDrag(ch.positionChange(), if (isOpen) 1f else closedScale)
                                    var movement = delta
                                    if (!exceededSlop) {
                                        displacement += delta
                                        val beyondSlop = kumoDragAfterSlop(displacement, touchSlop)
                                        if (beyondSlop != null) {
                                            exceededSlop = true
                                            longPressJob?.cancel()
                                            movement = beyondSlop
                                            if (!isOpen && ch.pressed && !longPressed) {
                                                dismissLongPressTip()
                                                buddyMenuOpen = false
                                                isDragging = true
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    }

                                    if (!ch.pressed) {
                                        if (!exceededSlop && !longPressed) tapKumo()
                                        ch.consume()
                                        break
                                    }
                                    if (!isOpen && isDragging && !longPressed) {
                                        ch.consume()
                                        dragTilt = (movement.x * 0.32f).coerceIn(-7f, 7f)
                                        dragGaze = Offset(
                                            (movement.x / 34f).coerceIn(-0.45f, 0.45f),
                                            (movement.y / 34f).coerceIn(-0.45f, 0.45f)
                                        )
                                        val bounds = currentVisibleBounds
                                        val position = bounds.clamp(buddyPosition.value ?: defaultBuddyPosition)
                                        buddyPosition.value = bounds.clamp(position + movement)
                                    }
                                }
                            } finally {
                                longPressJob?.cancel()
                                isDragging = false
                                dragTilt = 0f
                                dragGaze = Offset.Zero
                            }
                        }
                    }
            } else Modifier
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(heroSizeDp)
                    .graphicsLayer {
                        val p = openProgress.value.coerceIn(0f, 1f)
                        val ep = expandProgress.value.coerceIn(0f, 1f)
                        val position = visibleBounds.clamp(buddyPosition.value ?: defaultBuddyPosition)
                        val startCx = position.x + buddySizePx / 2f
                        val startCy = position.y + buddySizePx / 2f
                        val curX = startCx + (heroTargetCenterX - startCx) * p
                        val curY = startCy + (heroTargetCenterY - startCy) * p - ep * 32.dp.toPx()
                        val baseScale = closedScale + (1f - closedScale) * p
                        val curScale = baseScale * (1f - 0.22f * ep)
                        translationX = curX - heroSizePx / 2f
                        translationY = curY - heroSizePx / 2f
                        scaleX = curScale
                        scaleY = curScale
                        alpha = (1f - ep * 1.9f).coerceIn(0f, 1f)
                    }
                    .then(interactionModifier),
                contentAlignment = Alignment.Center
            ) {
                KumoMascotCharacter(
                    expression = expression,
                    activity = activity,
                    size = heroSizeDp,
                    style = kumoStyle,
                    compact = false,
                    drawBadgeCircle = false,
                    animateIdle = !chatExpanded,
                    calmMotion = false,
                    voiceLevelProvider = { smoothVoice.value },
                    isTyping = isOpen && (input.isNotEmpty() || keyboardVisible),
                    typingCursorBias = (input.length.coerceAtMost(40) / 40f),
                    lookTargetOffset = if (isDragging) dragGaze else Offset.Zero,
                    dragTiltDeg = if (isDragging) dragTilt else 0f,
                    isDragging = isDragging
                )
            }
        }
    }
}

/** Живой 4-полосный мини-эквалайзер внутри кнопки записи — 1:1 из ExpressiveLauncher. */
@Composable
private fun KumoListeningEqualizer(
    voiceLevelProvider: () -> Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    val inf = rememberInfiniteTransition(label = "kumoEqWave")
    val phaseState = inf.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(980, easing = LinearEasing), RepeatMode.Restart),
        label = "kumoEqPhase"
    )
    val phases = remember { floatArrayOf(0f, 1.45f, 2.65f, 0.85f) }
    val weights = remember { floatArrayOf(0.72f, 1.0f, 0.90f, 0.68f) }
    Canvas(modifier = modifier) {
        val phase = phaseState.value
        val barW = (size.width * 0.145f).coerceIn(2.8.dp.toPx(), 4.2.dp.toPx())
        val gap = (size.width - barW * 4f) / 3f
        val lvl = voiceLevelProvider().coerceIn(0f, 1f)
        for (i in 0 until 4) {
            val wave = 0.5f + 0.5f * sin(phase + phases[i])
            val frac = (0.24f + 0.18f * wave + 0.58f * lvl * (0.42f + 0.58f * wave)) * weights[i]
            val h = size.height * frac.coerceIn(0.22f, 1f)
            val x = i * (barW + gap)
            val top = (size.height - h) / 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(x, top),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

/** 1:1 порт AskAiInputBar из ExpressiveLauncher AssistantOverlay.kt (авто-слушание, эквалайзер, вращающийся AGSL-ободок). */
@Composable
private fun LauncherAskAiInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    sending: Boolean,
    overlayOpen: Boolean = true,
    isListening: Boolean,
    voiceLevelProvider: () -> Float,
    compact: Boolean,
    barHeight: Dp,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    onVoice: () -> Unit,
    onInputFocus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val isDarkUi = cs.surface.luminance() < 0.5f
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = CircleShape

    val pillColors = remember(isDarkUi, cs.primary) {
        val hct = Hct.fromInt(cs.primary.toArgb())
        val mono = cs.primary.isAchromatic()
        val hue = hct.hue
        val darkC = if (mono) 0.0 else hct.chroma.coerceAtMost(42.0)
        val topC = if (mono) 0.0 else hct.chroma.coerceAtMost(48.0)
        val lightC = if (mono) 0.0 else hct.chroma.coerceAtMost(28.0)

        val bgTop = if (isDarkUi) Color(Hct.from(hue, topC, 27.0).toInt()).copy(alpha = 0.74f)
        else Color(Hct.from(hue, lightC * 0.85, 96.0).toInt()).copy(alpha = 0.78f)
        val bgBottom = if (isDarkUi) Color(Hct.from(hue, darkC, 17.0).toInt()).copy(alpha = 0.82f)
        else Color(Hct.from(hue, lightC, 91.0).toInt()).copy(alpha = 0.85f)

        val micTop = if (isDarkUi) Color(Hct.from(hue, lightC, 88.0).toInt())
        else Color(Hct.from(hue, darkC, 40.0).toInt())
        val micBottom = if (isDarkUi) Color(Hct.from(hue, (lightC * 1.1).coerceAtMost(32.0), 48.0).toInt())
        else Color(Hct.from(hue, darkC, 30.0).toInt())

        val hintTop = if (isDarkUi) Color(Hct.from(hue, lightC, 88.0).toInt())
        else Color(Hct.from(hue, darkC * 0.9, 24.0).toInt())
        val hintBottom = if (isDarkUi) Color(Hct.from(hue, (lightC * 1.05).coerceAtMost(30.0), 60.0).toInt())
        else Color(Hct.from(hue, darkC * 0.8, 40.0).toInt())

        val iconFgIdle = if (isDarkUi) Color(Hct.from(hue, darkC, 20.0).toInt())
        else Color(Hct.from(hue, lightC * 0.6, 97.0).toInt())
        val inputText = if (isDarkUi) hintTop
        else Color(Hct.from(hue, darkC * 0.8, 16.0).toInt())

        arrayOf(bgTop, bgBottom, micTop, micBottom, hintTop, hintBottom, iconFgIdle, inputText)
    }

    // Сохраняем последнее состояние во время анимации закрытия, чтобы «Спроси Кумо…» не мигало при закрытии
    var frozenListening by remember { mutableStateOf(isListening) }
    if (overlayOpen) frozenListening = isListening
    val effectiveListening = if (overlayOpen) isListening else frozenListening

    val smoothListenState = animateFloatAsState(
        targetValue = if (effectiveListening) 1f else 0f,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "barListen"
    )
    val bgBrush = remember(pillColors) { Brush.verticalGradient(listOf(pillColors[0], pillColors[1])) }
    val hintBrush = remember(pillColors) { Brush.verticalGradient(listOf(pillColors[4], pillColors[5])) }
    val iconFg = if (effectiveListening) cs.onPrimary else pillColors[6]
    val textColor = pillColors[7]
    val hasText = value.isNotBlank()

    // 1:1 AGSL вращающийся световой ободок по краям панели ввода при прослушивании (ExpressiveLauncher AssistantOverlay.kt)
    val rimInf = rememberInfiniteTransition(label = "barRimSwirl")
    val barSwirlRad = rimInf.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
        label = "barSwirlRad"
    )
    val barThemePalette = rememberKumoThemeGlowPalette(cs.primary, isDarkUi)
    val barAgslShader: Any? = remember {
        if (Build.VERSION.SDK_INT >= 33) KumoAgslApi33.createShader(EDGE_GLOW_AGSL) else null
    }
    val barAgslPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }

    val smoothVoiceRimModifier = Modifier.drawWithContent {
        drawContent()
        val lp = smoothListenState.value.coerceIn(0f, 1f)
        if (lp <= 0.005f || size.width <= 1f || size.height <= 1f) return@drawWithContent
        val vl = voiceLevelProvider().coerceIn(0f, 1f)
        val drawnAgsl = Build.VERSION.SDK_INT >= 33 && barAgslShader != null && KumoAgslApi33.drawEdgeGlow(
            nativeCanvas = drawContext.canvas.nativeCanvas,
            paint = barAgslPaint,
            shaderAny = barAgslShader,
            width = size.width,
            height = size.height,
            cornerPx = size.height * 0.5f,
            spreadPx = ((6.5f + vl * 11f).dp.toPx() * lp).coerceAtLeast(1f),
            rimPx = ((2.0f + vl * 1.5f).dp.toPx() * lp).coerceAtLeast(0.5f),
            angleRad = barSwirlRad.value,
            alpha = ((0.76f + vl * 0.24f) * lp).coerceIn(0f, 1f),
            palette = barThemePalette,
            stripOnly = false
        )
        if (!drawnAgsl) {
            val sw = (1.6f + vl * 1.4f).dp.toPx() * lp
            drawRoundRect(
                color = Color(barThemePalette[1]).copy(alpha = (0.72f * lp).coerceIn(0f, 1f)),
                topLeft = Offset(sw * 0.5f, sw * 0.5f),
                size = Size(size.width - sw, size.height - sw),
                cornerRadius = CornerRadius(size.height * 0.5f, size.height * 0.5f),
                style = Stroke(width = sw)
            )
        }
    }

    val idleRim = remember(isDarkUi, cs.outlineVariant) {
        if (isDarkUi) {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.14f)))
        } else {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.82f), cs.outlineVariant.copy(alpha = 0.28f), Color.White.copy(alpha = 0.42f)))
        }
    }

    val startPad = if (compact) 22.dp else 34.dp
    val endPad = if (compact) 11.dp else 20.dp
    val micSize = if (compact) 46.dp else 55.dp
    val micIconSize = if (compact) 25.dp else 31.dp
    val fontSize = if (compact) 19.sp else 24.sp
    val blockTap = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}

    Box(
        modifier = modifier
            .then(blockTap)
            .shadow(18.dp, shape, clip = false)
            .clip(shape)
            .background(bgBrush)
            .border(0.9.dp, idleRim, shape)
            .then(smoothVoiceRimModifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .padding(start = startPad, end = endPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = if (effectiveListening) tr("Слушаю…") else tr("Спроси Кумо…"),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = fontSize,
                            fontWeight = FontWeight.Normal,
                            brush = hintBrush
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = textColor,
                        fontSize = if (compact) 18.sp else 21.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    cursorBrush = SolidColor(pillColors[2]),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (value.isNotBlank()) {
                                keyboard?.hide()
                                onSend()
                            }
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) onInputFocus() }
                )
            }
            Box(
                modifier = Modifier
                    .size(micSize)
                    .graphicsLayer {
                        val lp = smoothListenState.value
                        val vl = voiceLevelProvider().coerceIn(0f, 1f)
                        val ps = 1f + vl * 0.14f * lp
                        scaleX = ps
                        scaleY = ps
                    }
                    .clip(CircleShape)
                    .drawBehind {
                        val lp = smoothListenState.value.coerceIn(0f, 1f)
                        val cTop = lerp(pillColors[2], cs.primary, lp)
                        val cBot = lerp(pillColors[3], cs.tertiary, lp)
                        drawRect(Brush.linearGradient(listOf(cTop, cBot)))
                        val rimW = (0.75f + 0.55f * lp).dp.toPx()
                        val rimA = (if (isDarkUi) 0.20f else 0.38f) + 0.28f * lp
                        drawCircle(
                            color = Color.White.copy(alpha = rimA.coerceIn(0f, 0.85f)),
                            radius = (size.minDimension - rimW) / 2f,
                            style = Stroke(width = rimW)
                        )
                    }
                    .clickable {
                        when {
                            sending -> onCancel()
                            hasText && !effectiveListening -> {
                                keyboard?.hide()
                                onSend()
                            }
                            else -> onVoice()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = when {
                        sending -> "stop"
                        effectiveListening -> "listening"
                        hasText -> "send"
                        else -> "mic"
                    },
                    transitionSpec = {
                        (fadeIn(tween(180)) + scaleIn(initialScale = 0.82f)) togetherWith
                            (fadeOut(tween(140)) + scaleOut(targetScale = 0.82f))
                    },
                    label = "kumoActionBtn"
                ) { mode ->
                    if (mode == "listening") {
                        KumoListeningEqualizer(
                            voiceLevelProvider = voiceLevelProvider,
                            color = iconFg,
                            modifier = Modifier.size(width = 26.dp, height = 24.dp)
                        )
                    } else {
                        val icon = when (mode) {
                            "stop" -> Icons.Rounded.Stop
                            "send" -> Icons.Rounded.ArrowUpward
                            else -> Icons.Rounded.Mic
                        }
                        Icon(
                            icon,
                            contentDescription = tr("Голос / отправить"),
                            tint = iconFg,
                            modifier = Modifier.size(micIconSize)
                        )
                    }
                }
            }
        }
    }
}

/** 1:1 порт CompactResponseBubble — длинные ответы скроллятся внутри скруглённой карточки без обрезки границ! */
@Composable
private fun LauncherCompactResponseBubble(
    userQuery: String,
    message: AssistantChatItem?,
    thinking: Boolean,
    maxHeight: Dp,
    onCopy: (String) -> Unit,
    onExpand: () -> Unit,
    onUndo: (AssistantActionRecord) -> Unit,
    onNavigate: (SettingsPage) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val isDarkUi = cs.surface.luminance() < 0.5f

    val bubblePalette = remember(isDarkUi, cs.primary) {
        val hct = Hct.fromInt(cs.primary.toArgb())
        val mono = cs.primary.isAchromatic()
        val hue = hct.hue
        val darkC = if (mono) 0.0 else hct.chroma.coerceAtMost(44.0)
        val lightC = if (mono) 0.0 else hct.chroma.coerceAtMost(26.0)
        val userTop = if (isDarkUi) Color(Hct.from(hue, darkC * 0.92, 34.0).toInt()).copy(alpha = 0.84f)
        else Color(Hct.from(hue, lightC * 0.95, 92.0).toInt()).copy(alpha = 0.88f)
        val userBot = if (isDarkUi) Color(Hct.from(hue, darkC * 0.85, 25.0).toInt()).copy(alpha = 0.90f)
        else Color(Hct.from(hue, lightC, 86.0).toInt()).copy(alpha = 0.92f)
        val aiTop = if (isDarkUi) Color(Hct.from(hue, darkC, 27.0).toInt()).copy(alpha = 0.88f)
        else Color(Hct.from(hue, lightC * 0.85, 97.0).toInt()).copy(alpha = 0.92f)
        val aiBot = if (isDarkUi) Color(Hct.from(hue, darkC, 17.0).toInt()).copy(alpha = 0.94f)
        else Color(Hct.from(hue, lightC, 91.0).toInt()).copy(alpha = 0.95f)
        val pillBg = if (isDarkUi) Color(Hct.from(hue, darkC * 0.85, 22.0).toInt()).copy(alpha = 0.84f)
        else Color(Hct.from(hue, lightC * 0.85, 94.0).toInt()).copy(alpha = 0.90f)
        val textFg = if (isDarkUi) Color.White.copy(alpha = 0.95f)
        else Color(Hct.from(hue, darkC * 0.85, 16.0).toInt())
        arrayOf(userTop, userBot, aiTop, aiBot, pillBg, textFg)
    }

    val userBrush = remember(bubblePalette) { Brush.verticalGradient(listOf(bubblePalette[0], bubblePalette[1])) }
    val aiBrush = remember(bubblePalette) { Brush.verticalGradient(listOf(bubblePalette[2], bubblePalette[3])) }
    val pillBg = bubblePalette[4]
    val fg = bubblePalette[5]
    val subFg = fg.copy(alpha = 0.72f)
    val rimBrush = remember(isDarkUi, cs.outlineVariant) {
        if (isDarkUi) {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.12f)))
        } else {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.84f), cs.outlineVariant.copy(alpha = 0.26f), Color.White.copy(alpha = 0.44f)))
        }
    }

    val userShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 6.dp)
    val aiShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomStart = 6.dp, bottomEnd = 26.dp)
    val blockTap = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    val innerScroll = rememberScrollState()

    LaunchedEffect(message?.id) {
        innerScroll.scrollTo(0)
    }

    Column(
        modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (userQuery.isNotBlank()) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                Box(
                    modifier = Modifier
                        .widthIn(min = 64.dp, max = 300.dp)
                        .then(blockTap)
                        .shadow(10.dp, userShape, clip = false)
                        .clip(userShape)
                        .background(userBrush)
                        .border(0.8.dp, rimBrush, userShape)
                ) {
                    Text(
                        text = userQuery,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
                        color = fg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                    )
                }
            }
        }

        if (message != null || thinking) {
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (message != null && !thinking) {
                    Row(
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .shadow(6.dp, CircleShape, clip = false)
                            .clip(CircleShape)
                            .background(pillBg)
                            .border(0.7.dp, rimBrush, CircleShape)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Box(Modifier.size(26.dp).clip(CircleShape).clickable { onCopy(message.text) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ContentCopy, tr("Копировать"), tint = fg.copy(alpha = 0.88f), modifier = Modifier.size(14.dp))
                        }
                        Box(Modifier.size(26.dp).clip(CircleShape).clickable(onClick = onExpand), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.OpenInFull, tr("Весь чат"), tint = fg.copy(alpha = 0.78f), modifier = Modifier.size(13.5.dp))
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.95f)
                        .weight(1f, fill = false)
                        .shadow(14.dp, aiShape, clip = false)
                        .clip(aiShape)
                        .background(aiBrush)
                        .border(0.85.dp, rimBrush, aiShape)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onExpand)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(innerScroll)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (thinking) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                KumoThinkingDots(color = fg.copy(alpha = 0.82f))
                                Text(tr("Думаю…"), style = MaterialTheme.typography.bodyMedium, color = subFg)
                            }
                        } else if (message != null) {
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
                                color = fg
                            )
                            for (act in message.actions) {
                                LauncherActionResultCard(act = act, onUndo = { onUndo(act) }, onNavigate = onNavigate)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 1:1 порт ActionResultCard из ExpressiveLauncher AssistantOverlay.kt. */
@Composable
private fun LauncherActionResultCard(
    act: AssistantActionRecord,
    onUndo: () -> Unit,
    onNavigate: (SettingsPage) -> Unit
) {
    val ac = kumoAccentColors()
    val cardBg = ac.field.copy(alpha = 0.94f)
    val cardFg = ac.onField
    val cardShape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(cardBg)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier.size(28.dp).clip(CircleShape).background(cardFg.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = cardFg, modifier = Modifier.size(16.dp))
        }
        Text(
            text = act.summary,
            style = MaterialTheme.typography.labelLarge,
            color = cardFg,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (act.canUndo) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(cardFg.copy(alpha = 0.14f))
                    .clickable(onClick = onUndo)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, tr("Отменить"), tint = cardFg, modifier = Modifier.size(14.dp))
                Text(tr("Отменить"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = cardFg)
            }
        }
        act.navigateTo?.let { target ->
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(cardFg.copy(alpha = 0.14f))
                    .clickable { onNavigate(target) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(tr("Открыть"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = cardFg)
            }
        }
    }
}

/** 1:1 порт ExpandedChatSheet из ExpressiveLauncher AssistantOverlay.kt (режим Expressive, точные HCT-тона). */
@Composable
private fun LauncherExpandedChatSheet(
    messages: List<AssistantChatItem>,
    input: String,
    onInputChange: (String) -> Unit,
    sending: Boolean,
    isListening: Boolean,
    voiceLevelProvider: () -> Float,
    expression: MascotExpression,
    activity: MascotActivity,
    kumoStyle: KumoStyle,
    onPoke: () -> Unit,
    onSend: (String) -> Unit,
    onCancel: () -> Unit,
    onVoice: () -> Unit,
    onInputFocus: () -> Unit,
    onClear: () -> Unit,
    onCollapse: () -> Unit,
    onClose: () -> Unit,
    onUndo: (AssistantActionRecord) -> Unit,
    onNavigate: (SettingsPage) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val ac = kumoAccentColors()
    val listState = rememberLazyListState()
    val shape = RoundedCornerShape(32.dp)

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) runCatching { listState.animateScrollToItem(messages.lastIndex) }
    }

    val isDarkUi = cs.surface.luminance() < 0.5f
    val lightExpressivePalette = remember(cs.primary) {
        val hct = Hct.fromInt(cs.primary.toArgb())
        val mono = cs.primary.isAchromatic()
        val hue = hct.hue
        val c = if (mono) 0.0 else hct.chroma.coerceAtMost(32.0)
        arrayOf(
            Color(Hct.from(hue, c * 0.45, 96.0).toInt()).copy(alpha = 0.98f),
            Color(Hct.from(hue, c * 0.90, 15.0).toInt()),
            Color(Hct.from(hue, c * 0.85, 86.0).toInt()),
            Color(Hct.from(hue, c * 0.95, 16.0).toInt()),
            Color(Hct.from(hue, c * 0.25, 99.0).toInt()),
            Color(Hct.from(hue, c * 0.80, 18.0).toInt())
        )
    }
    val sheetBg = if (isDarkUi) ac.sheet.copy(alpha = 0.86f) else lightExpressivePalette[0].copy(alpha = 0.88f)
    val sheetFg = if (isDarkUi) ac.onSheet else lightExpressivePalette[1]
    val sheetRim = Brush.verticalGradient(
        if (isDarkUi) listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.12f))
        else listOf(Color.White.copy(alpha = 0.85f), cs.outlineVariant.copy(alpha = 0.30f), Color.White.copy(alpha = 0.45f))
    )
    val blockTap = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(blockTap)
            .shadow(18.dp, shape, clip = false)
            .clip(shape)
            .background(sheetBg)
            .border(0.85.dp, sheetRim, shape)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 340.dp, max = 640.dp)
                .padding(top = 8.dp, bottom = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(sheetFg.copy(alpha = 0.22f))
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KumoMascotCharacter(
                    expression = expression,
                    activity = activity,
                    size = 48.dp,
                    style = kumoStyle,
                    compact = false,
                    animateIdle = true,
                    calmMotion = true,
                    voiceLevelProvider = voiceLevelProvider,
                    isTyping = input.isNotEmpty(),
                    onPoke = onPoke
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Kumo",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = sheetFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when (activity) {
                            MascotActivity.LISTENING -> tr("Слушаю…")
                            MascotActivity.THINKING -> tr("Думаю…")
                            MascotActivity.SPEAKING -> tr("Отвечаю…")
                            else -> tr("Готов помочь с клавиатурой")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = sheetFg.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onClear) { Icon(Icons.Rounded.DeleteOutline, tr("Очистить"), tint = sheetFg) }
                IconButton(onClick = onCollapse) { Icon(Icons.Rounded.CloseFullscreen, tr("Свернуть"), tint = sheetFg) }
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, tr("Закрыть"), tint = sheetFg) }
            }

            if (messages.isEmpty()) {
                val suggestions = remember {
                    listOf("Сделай клавиатуру красивой", "Клавиатура лагает — почини", "Включи чистую диктовку", "Ряд цифр сверху", "Сделай тёмную неоновую тему")
                }
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (chip in suggestions) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(sheetFg.copy(alpha = if (isDarkUi) 0.11f else 0.08f))
                                    .border(0.75.dp, sheetFg.copy(alpha = 0.16f), CircleShape)
                                    .clickable { onSend(chip) }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(tr(chip), style = MaterialTheme.typography.labelLarge, color = sheetFg)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        val isUser = msg.isUser
                        Row(
                            modifier = Modifier.fillMaxWidth().animateItem(),
                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                        ) {
                            val bubbleBg = if (isDarkUi) {
                                if (isUser) ac.field else ac.panel
                            } else {
                                if (isUser) lightExpressivePalette[2] else lightExpressivePalette[4]
                            }
                            val txtColor = if (isDarkUi) {
                                if (isUser) ac.onField else ac.onPanel
                            } else {
                                if (isUser) lightExpressivePalette[3] else lightExpressivePalette[5]
                            }
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 310.dp)
                                    .clip(
                                        RoundedCornerShape(
                                            topStart = 22.dp, topEnd = 22.dp,
                                            bottomStart = if (isUser) 22.dp else 8.dp,
                                            bottomEnd = if (isUser) 8.dp else 22.dp
                                        )
                                    )
                                    .background(bubbleBg)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (msg.text.isNotEmpty()) {
                                    Text(msg.text, style = MaterialTheme.typography.bodyMedium, color = txtColor)
                                }
                                for (act in msg.actions) {
                                    LauncherActionResultCard(act = act, onUndo = { onUndo(act) }, onNavigate = onNavigate)
                                }
                            }
                        }
                    }
                }
            }

            LauncherAskAiInputBar(
                value = input,
                onValueChange = onInputChange,
                sending = sending,
                isListening = isListening,
                voiceLevelProvider = voiceLevelProvider,
                compact = true,
                barHeight = 62.dp,
                onSend = { onSend(input) },
                onCancel = onCancel,
                onVoice = onVoice,
                onInputFocus = onInputFocus,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

/** Точное позиционирование меню относительно реальных размеров (1:1 по ExpressiveLauncher/Menus.kt AnchoredBox). */
@Composable
private fun KumoAnchoredMenuBox(
    anchor: Rect,
    gapDp: Dp = 18.dp,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val gap = with(density) { gapDp.roundToPx() }
    val margin = with(density) { 18.dp.roundToPx() }
    val topSafe = WindowInsets.statusBars.getTop(density) + margin
    val bottomSafe = WindowInsets.navigationBars.getBottom(density) + margin
    Layout(content = content, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
        val availH = (constraints.maxHeight - topSafe - bottomSafe).coerceAtLeast(1)
        val placeable = measurables.first().measure(
            Constraints(maxWidth = (constraints.maxWidth - 2 * margin).coerceAtLeast(1), maxHeight = availH)
        )
        layout(constraints.maxWidth, constraints.maxHeight) {
            val x = (anchor.center.x - placeable.width / 2f).roundToInt()
                .coerceIn(margin, (constraints.maxWidth - placeable.width - margin).coerceAtLeast(margin))
            val fitsAbove = anchor.top - gap - placeable.height >= topSafe
            val maxY = (constraints.maxHeight - bottomSafe - placeable.height).coerceAtLeast(topSafe)
            val y = (if (fitsAbove) anchor.top - gap - placeable.height else anchor.bottom + gap).roundToInt()
                .coerceIn(topSafe, maxY)
            placeable.place(x, y)
        }
    }
}

private data class KumoExpressiveMenuEntry(
    val title: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val destructive: Boolean = false,
    val onClick: () -> Unit
)

private fun kumoMenuGroupShape(index: Int, count: Int): RoundedCornerShape {
    val big = 22.dp
    val small = 8.dp
    val top = if (index == 0) big else small
    val bottom = if (index == count - 1) big else small
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

private fun kumoMenuItemShape(index: Int, count: Int): RoundedCornerShape {
    val big = 20.dp
    val small = 8.dp
    val top = if (index == 0) big else small
    val bottom = if (index == count - 1) big else small
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** Меню Material 3 Expressive по долгому зажатию на Кумо — 1:1 по ExpressiveLauncher/Menus.kt ExpressiveMenu! */
@Composable
private fun KumoBuddyContextMenu(
    kumoStyle: KumoStyle,
    isSupporter: Boolean,
    status: CloudSupporterStatus,
    selectedProModel: String,
    whisperVoice: Boolean,
    onToggleWhisper: (Boolean) -> Unit,
    onShowWhisperInfo: () -> Unit,
    onSelectProModel: (String, String) -> Unit,
    onToggleAccent: () -> Unit,
    onOpenKumoSettings: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onHideKumo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var modelsExpanded by remember { mutableStateOf(false) }
    var quotaLoadFailed by remember { mutableStateOf(false) }
    var quotaLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val result = ExpressiveCloud.refreshStatus(context)
        quotaLoaded = result.isSuccess
        quotaLoadFailed = result.isFailure
    }
    val isAccent = kumoStyle == KumoStyle.THEME_ADAPTIVE
    val proModels = supportModelOptions()
    val activeModel = proModels.firstOrNull { it.first == selectedProModel } ?: proModels.first()
    val groups = listOf(
        listOf(
            KumoExpressiveMenuEntry(
                title = if (isAccent) tr("Синий цвет Кумо") else tr("В акцентный цвет"),
                icon = Icons.Rounded.Palette,
                onClick = onToggleAccent
            ),
            KumoExpressiveMenuEntry(
                title = tr("Настройки ИИ и диктовки"),
                icon = Icons.Rounded.RecordVoiceOver,
                onClick = onOpenAiSettings
            )
        ),
        listOf(
            KumoExpressiveMenuEntry(
                title = tr("Убрать с экрана"),
                icon = Icons.Rounded.VisibilityOff,
                destructive = true,
                onClick = onHideKumo
            )
        )
    )

    val popAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        popAnim.animateTo(1f, spring(dampingRatio = 0.76f, stiffness = 460f))
    }

    // Единый стек: 0 = Whisper, 1 = Модель Pro ИИ, дальше groups (а карточка бесплатных лимитов — красиво наверху!)
    val modelGroup = 1
    val totalGroups = groups.size + modelGroup + 1
    Column(
        modifier = modifier
            .widthIn(max = 304.dp)
            .width(304.dp)
            .graphicsLayer {
                val p = popAnim.value
                alpha = p.coerceIn(0f, 1f)
                val s = 0.84f + 0.16f * p
                scaleX = s
                scaleY = s
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        // Для бесплатных пользователей — выразительная карточка дневных лимитов прямо сверху меню Кумо
        if (!isSupporter) {
            FreeLimitsHeroCard(
                status = status,
                quotaLoaded = quotaLoaded,
                quotaLoadFailed = quotaLoadFailed,
                onClick = onOpenKumoSettings
            )
            Spacer(Modifier.height(3.dp))
        }

        // Отдельная красивая кнопка «Поддержать» над основным стеком меню
        SupportEntryBanner(
            onClick = onOpenKumoSettings,
            height = 58.dp,
            cornerRadius = 22.dp,
            compact = true
        )
        Spacer(Modifier.height(1.dp))

        // Верхняя плашка единого стека: компактный переключатель Whisper с кнопкой ⓘ
        val whisperShape = kumoMenuGroupShape(0, totalGroups)
        Surface(
            shape = whisperShape,
            color = cs.surfaceContainerHigh,
            contentColor = cs.onSurface,
            shadowElevation = 6.dp,
            tonalElevation = 2.dp,
            border = BorderStroke(0.75.dp, cs.outlineVariant.copy(alpha = 0.28f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(whisperShape)
                    .clickable { onToggleWhisper(!whisperVoice) }
                    .heightIn(min = 50.dp)
                    .padding(start = 14.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = if (whisperVoice) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Whisper",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = cs.onSurface,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onShowWhisperInfo,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = tr("Что такое Whisper?"),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Switch(
                    checked = whisperVoice,
                    onCheckedChange = onToggleWhisper,
                    modifier = Modifier.graphicsLayer {
                        scaleX = 0.86f
                        scaleY = 0.86f
                    }
                )
            }
        }

        // Keep the model selector compact until it is opened.
        Surface(
            shape = kumoMenuGroupShape(modelGroup, totalGroups),
            color = cs.surfaceContainerHigh,
            contentColor = cs.onSurface,
            shadowElevation = 6.dp,
            tonalElevation = 2.dp,
            border = BorderStroke(0.75.dp, cs.outlineVariant.copy(alpha = 0.28f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { modelsExpanded = !modelsExpanded }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ProModelBrandIcon(activeModel.first, cs.primary, Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tr("Модель Pro ИИ"), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        Text(tr(activeModel.second), style = MaterialTheme.typography.titleSmall)
                    }
                    Icon(
                        if (modelsExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        null, tint = cs.onSurfaceVariant
                    )
                }
                if (modelsExpanded) proModels.forEachIndexed { idx, (id, title) ->
                    val selected = selectedProModel == id || (id == "auto" && selectedProModel.isBlank())
                    val label = tr(title)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(kumoMenuItemShape(idx, proModels.size))
                            .background(if (selected && isSupporter) cs.primaryContainer.copy(alpha = 0.55f) else Color.Transparent)
                            .clickable { onSelectProModel(id, label) }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ProModelBrandIcon(
                            modelId = id,
                            color = if (selected && isSupporter) cs.primary else cs.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected && isSupporter) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSupporter) cs.onSurface else cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isSupporter) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(14.dp)
                            )
                        } else if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }

        groups.forEachIndexed { gi, entries ->
            Surface(
                shape = kumoMenuGroupShape(gi + modelGroup + 1, totalGroups),
                color = cs.surfaceContainerHigh,
                contentColor = cs.onSurface,
                shadowElevation = 6.dp,
                tonalElevation = 2.dp,
                border = BorderStroke(0.75.dp, cs.outlineVariant.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(4.dp)) {
                    entries.forEachIndexed { idx, entry ->
                        val tint = if (entry.destructive) cs.error else cs.onSurfaceVariant
                        val textColor = if (entry.destructive) cs.error else cs.onSurface
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(kumoMenuItemShape(idx, entries.size))
                                .clickable(onClick = entry.onClick)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(entry.icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = textColor,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun supportModelOptions(): List<Triple<String, String, String>> {
    val status by ExpressiveCloud.status.collectAsState()
    val isRu = LocalContext.current.resources.configuration.locales[0].language.equals("ru", ignoreCase = true)
    return remember(status.proModels, isRu) {
        if (status.proModels.isNotEmpty()) {
            status.proModels.map { m ->
                Triple(
                    m.id,
                    if (isRu) m.name else m.nameEn.ifBlank { m.name },
                    if (isRu) m.subtitleRu else m.subtitleEn.ifBlank { m.subtitleRu }
                )
            }
        } else {
            listOf(
                Triple("auto", "Авто", "GPT-6 Luna → Qwen 4 35B → Claude Haiku 5.5"),
                Triple("openai/gpt-6-luna", "GPT-6 Luna", "Точный поиск багов, команды Кумо и чистая правка"),
                Triple("qwen/qwen4-35b-a3b", "Qwen 4 35B", "Отлично знает русский, живой стиль и команды Кумо"),
                Triple("anthropic/claude-haiku-5.5", "Claude Haiku 5.5", "Естественный русский слог, переписывание и точные ответы"),
                Triple("deepseek/deepseek-v4.1-flash-1214", "DeepSeek V4.1 Flash", "Быстрая и точная · для правки текста, диктовки и команд"),
                Triple("openai/gpt-oss-120b", "GPT-OSS 120B", "Для сложных запросов")
            )
        }
    }
}

@Composable
internal fun SupportModelMenu(settings: KeyboardSettings) {
    val context = LocalContext.current
    val status by ExpressiveCloud.status.collectAsState()
    val activeId = settings.proAiModel.ifBlank { "auto" }
    val options = supportModelOptions()
    val activeTitle = (options.firstOrNull { it.first == activeId } ?: options.first()).second
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.padding(end = 12.dp)) {
        FilledTonalButton(
            onClick = { expanded = true },
            modifier = Modifier.widthIn(max = 116.dp),
            contentPadding = PaddingValues(horizontal = 10.dp)
        ) {
            Text(tr(activeTitle), Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.KeyboardArrowDown, tr("Модели ИИ"), Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, title, _) ->
                DropdownMenuItem(
                    text = { Text(tr(title)) },
                    enabled = status.isSupporter || id == activeId,
                    trailingIcon = {
                        when {
                            id == activeId -> Icon(Icons.Rounded.Check, null)
                            !status.isSupporter -> Icon(Icons.Rounded.Lock, null)
                        }
                    },
                    onClick = {
                        expanded = false
                        if (status.isSupporter && id != activeId) {
                            KeyboardPrefs.edit(context) { putString("pro_ai_model", id) }
                        }
                    }
                )
            }
        }
    }
}

/** Выразительная карточка дневных лимитов Free вверху меню долгого нажатия Кумо (M3 Expressive). */
@Composable
private fun FreeLimitsHeroCard(
    status: CloudSupporterStatus,
    quotaLoaded: Boolean,
    quotaLoadFailed: Boolean,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Surface(
        shape = shape,
        color = cs.surfaceContainerHigh,
        contentColor = cs.onSurface,
        shadowElevation = 6.dp,
        tonalElevation = 2.dp,
        border = BorderStroke(0.75.dp, cs.outlineVariant.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = tr("Дневные лимиты"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = CircleShape,
                    color = cs.secondaryContainer,
                    contentColor = cs.onSecondaryContainer
                ) {
                    Text(
                        text = "Free",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            if (quotaLoaded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FreeLimitMiniTile(
                        label = tr("Текст"),
                        bucket = status.kbText,
                        isSeconds = false,
                        iconKind = 0,
                        modifier = Modifier.weight(1f)
                    )
                    FreeLimitMiniTile(
                        label = tr("Кумо"),
                        bucket = status.kbAssistant,
                        isSeconds = false,
                        iconKind = 1,
                        modifier = Modifier.weight(1f)
                    )
                    FreeLimitMiniTile(
                        label = "Whisper",
                        bucket = status.whisperSec,
                        isSeconds = true,
                        iconKind = 2,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Text(
                    text = if (quotaLoadFailed) tr("Не удалось загрузить лимиты") else tr("Загрузка лимитов…"),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun FreeLimitMiniTile(
    label: String,
    bucket: CloudQuotaBucket,
    isSeconds: Boolean,
    iconKind: Int,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val limit = bucket.limit.coerceAtLeast(1)
    val remaining = (bucket.limit - bucket.used).coerceAtLeast(0)
    val fraction = (remaining.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
    val animatedFrac by animateFloatAsState(
        targetValue = fraction,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 320f),
        label = "freeLimitFrac"
    )
    val accent = if (remaining == 0) cs.error else cs.primary
    val valueText = if (isSeconds) {
        val remMin = kotlin.math.ceil(remaining / 60.0).toInt().coerceAtMost(bucket.limit / 60)
        val totMin = (bucket.limit / 60).coerceAtLeast(1)
        "$remMin/$totMin"
    } else {
        "$remaining/${bucket.limit}"
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(cs.surfaceContainer)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            when (iconKind) {
                0 -> Icon(Icons.Rounded.AutoFixHigh, null, tint = accent, modifier = Modifier.size(15.dp))
                1 -> KumoGlyphIcon(tint = accent, eyeColor = cs.surfaceContainer, modifier = Modifier.size(16.dp))
                else -> Icon(Icons.Rounded.GraphicEq, null, tint = accent, modifier = Modifier.size(15.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = if (isSeconds) "$valueText м" else valueText,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (remaining == 0) cs.error else cs.onSurface,
            maxLines = 1
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(cs.surfaceContainerHighest)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedFrac)
                    .clip(CircleShape)
                    .background(accent)
            )
        }
    }
}
