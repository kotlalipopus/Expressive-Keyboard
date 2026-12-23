@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class
)

package com.expressive.keyboard

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Color as AndroidColor
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint as AndroidPaint
import android.graphics.Shader as AndroidShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import androidx.core.graphics.ColorUtils
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
// 13. ОФОРМЛЕНИЕ ИЗ ПЛАГИНОВ (SKIN)
// Плагин описывает, как рисовать каждую клавишу: материал (сплошной, жидкое
// стекло, контур, неоморфизм), градиенты, тени, свечение, форму, анимацию
// нажатия, шрифт и подписи. Стекло преломляет фон клавиатуры: на Android 13+
// через AGSL-шейдер, на старых версиях — увеличенной размытой подложкой.
// ============================================================================

/** BEVEL — объёмная «пиксельная» кнопка: светлая кромка сверху слева, тёмная снизу справа (как в Minecraft). */
enum class SkinMaterial { SOLID, GLASS, OUTLINE, NEUMORPH, BEVEL, NONE }
enum class SkinShape { ROUNDED, PILL, CUT, SQUIRCLE, WAVY }
enum class PressEffect { SCALE, JELLY, BOUNCE, SINK, NONE }
/** Контур: сплошной, из точек (как у Nothing) или пунктир. */
enum class BorderStyle { SOLID, DOTS, DASHED }
/** Подпись клавиши: обычная или собранная из точек, как на точечной матрице. */
enum class LabelEffect { NONE, DOTS }

@Immutable
sealed interface SkinFill {
    @Immutable data class Solid(val color: Color) : SkinFill
    @Immutable data class Gradient(
        val colors: List<Color>,
        val angle: Float,
        val radial: Boolean,
        val sweep: Boolean = false,
        val stops: List<Float>? = null
    ) : SkinFill
    /**
     * Узор из повторяющейся плитки: "pixels" — случайные квадраты из цветов (земля, камень, доски),
     * "dots" — точки colors[1] на фоне colors[0], "planks" — доски с прожилками,
     * "stripes" — диагональные полосы 45°, "grid" — сетка 1dp, "checker" — шахматка 2×2,
     * "hex" — соты, "noise" — мелкая зернистая россыпь. cell — размер клетки, dp.
     */
    @Immutable data class Pattern(val kind: String, val colors: List<Color>, val cell: Float, val seed: Int) : SkinFill
}

val SkinFill.primary: Color
    get() = when (this) {
        is SkinFill.Solid -> color
        is SkinFill.Gradient -> colors.first()
        is SkinFill.Pattern -> colors.first()
    }

/** Все цвета заливки через f — для перекраски темы в акцент. */
fun SkinFill.mapColors(f: (Color) -> Color): SkinFill = when (this) {
    is SkinFill.Solid -> SkinFill.Solid(f(color))
    is SkinFill.Gradient -> copy(colors = colors.map(f))
    is SkinFill.Pattern -> copy(colors = colors.map(f))
}

/** Плитки узоров: рисуются один раз на узор и плотность экрана. */
object PatternTiles {
    @Volatile var density = 2.75f
    private val cache = java.util.concurrent.ConcurrentHashMap<Pair<SkinFill.Pattern, Float>, ImageBitmap>()

    fun brush(p: SkinFill.Pattern): Brush {
        val d = density
        val tile = cache.getOrPut(p to d) {
            if (cache.size > 24) cache.clear()
            render(p, d)
        }
        return ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
    }

    private fun render(p: SkinFill.Pattern, density: Float): ImageBitmap {
        val cell = max(1, (p.cell * density).roundToInt())
        val rnd = java.util.Random(p.seed.toLong())
        val colors = p.colors.map { it.toArgb() }
        return when (p.kind) {
            "dots", "dotmask" -> {
                // точка в центре клетки: фон colors[0] (можно прозрачный), точка colors[1]
                val bmp = android.graphics.Bitmap.createBitmap(cell, cell, android.graphics.Bitmap.Config.ARGB_8888)
                val cv = android.graphics.Canvas(bmp)
                cv.drawColor(colors[0])
                val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { color = colors.getOrElse(1) { AndroidColor.WHITE } }
                cv.drawCircle(cell / 2f, cell / 2f, cell * if (p.kind == "dotmask") 0.4f else 0.17f, paint)
                bmp.asImageBitmap()
            }
            "planks" -> {
                // доски: полосы по 4 клетки, у каждой свой оттенок, тёмная щель и редкие прожилки
                val n = 16
                val px = IntArray(n * n)
                for (row in 0 until n) {
                    val board = row / 4
                    val base = colors[(board + p.seed) % colors.size.coerceAtLeast(1)]
                    for (col in 0 until n) {
                        var c = base
                        if (row % 4 == 3) c = shade(base, 0.62f)
                        else if (rnd.nextInt(9) == 0) c = shade(base, 0.86f)
                        else if ((col + board * 5) % 16 == 0) c = shade(base, 0.7f)
                        px[row * n + col] = c
                    }
                }
                scaleCells(px, n, cell)
            }
            "stripes" -> {
                // диагональные 45° чередующиеся полосы из colors
                val bandColors = if (colors.size >= 2) colors else listOf(colors[0], shade(colors[0], 0.82f))
                val count = bandColors.size.coerceAtLeast(2)
                val size = max(2, cell * count)
                val px = IntArray(size * size)
                for (y in 0 until size) {
                    val rowOff = y * size
                    for (x in 0 until size) {
                        val band = ((x + y) / cell) % count
                        px[rowOff + x] = bandColors[band]
                    }
                }
                android.graphics.Bitmap.createBitmap(px, size, size, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
            }
            "grid" -> {
                // фон colors[0] и чёткая сетка 1dp цветом colors[1] с шагом cell
                val size = max(2, cell)
                val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
                val cv = android.graphics.Canvas(bmp)
                cv.drawColor(colors[0])
                val lineColor = colors.getOrElse(1) { AndroidColor.argb(64, 255, 255, 255) }
                val lineW = max(1f, density).coerceAtMost(size / 2f)
                val paint = AndroidPaint().apply { color = lineColor; style = AndroidPaint.Style.FILL }
                cv.drawRect(0f, 0f, size.toFloat(), lineW, paint)
                cv.drawRect(0f, 0f, lineW, size.toFloat(), paint)
                bmp.asImageBitmap()
            }
            "checker" -> {
                // шахматная доска 2×2 из colors[0] и colors[1]
                val c0 = colors[0]
                val c1 = colors.getOrElse(1) { shade(c0, 0.82f) }
                val px = intArrayOf(c0, c1, c1, c0)
                scaleCells(px, 2, cell)
            }
            "hex" -> {
                // чёткий контур сот цветом colors[1] на фоне colors[0]
                val r = max(3f, cell.toFloat())
                val w = (3f * r).roundToInt().coerceAtLeast(6)
                val h = (sqrt(3.0) * r).roundToInt().coerceAtLeast(4)
                val rx = w / 3f
                val ry = h / 2f
                val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                val cv = android.graphics.Canvas(bmp)
                cv.drawColor(colors[0])
                val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = colors.getOrElse(1) { AndroidColor.argb(96, 255, 255, 255) }
                    style = AndroidPaint.Style.STROKE
                    strokeWidth = max(1f, density * 0.9f)
                    strokeJoin = AndroidPaint.Join.MITER
                }
                val hexPath = android.graphics.Path()
                fun drawHex(cx: Float, cy: Float) {
                    hexPath.reset()
                    hexPath.moveTo(cx + rx, cy)
                    hexPath.lineTo(cx + rx * 0.5f, cy + ry)
                    hexPath.lineTo(cx - rx * 0.5f, cy + ry)
                    hexPath.lineTo(cx - rx, cy)
                    hexPath.lineTo(cx - rx * 0.5f, cy - ry)
                    hexPath.lineTo(cx + rx * 0.5f, cy - ry)
                    hexPath.close()
                    cv.drawPath(hexPath, paint)
                }
                val fw = w.toFloat()
                val fh = h.toFloat()
                drawHex(0f, 0f)
                drawHex(fw, 0f)
                drawHex(0f, fh)
                drawHex(fw, fh)
                drawHex(fw * 0.5f, fh * 0.5f)
                drawHex(fw * 0.5f, -fh * 0.5f)
                drawHex(fw * 0.5f, fh * 1.5f)
                bmp.asImageBitmap()
            }
            "noise" -> {
                // мелкая зернистая россыпь по цветам (плитка 64×64)
                val size = 64
                val px = if (colors.size >= 2) {
                    IntArray(size * size) { colors[rnd.nextInt(colors.size)] }
                } else {
                    val base = colors[0]
                    IntArray(size * size) { shade(base, 0.85f + rnd.nextFloat() * 0.3f) }
                }
                android.graphics.Bitmap.createBitmap(px, size, size, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
            }
            else -> {
                // "pixels": случайные клетки; первый цвет встречается чаще — он основной
                val n = 16
                val px = IntArray(n * n) {
                    val r = rnd.nextInt(100)
                    if (r < 45 || colors.size == 1) colors[0] else colors[1 + rnd.nextInt(colors.size - 1)]
                }
                scaleCells(px, n, cell)
            }
        }
    }

    private fun shade(argb: Int, k: Float): Int {
        val a = argb ushr 24
        val r = (((argb shr 16) and 0xFF) * k).toInt().coerceIn(0, 255)
        val g = (((argb shr 8) and 0xFF) * k).toInt().coerceIn(0, 255)
        val b = ((argb and 0xFF) * k).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** n×n клеток → картинка, где каждая клетка — квадрат cell×cell пикселей (без сглаживания). */
    private fun scaleCells(px: IntArray, n: Int, cell: Int): ImageBitmap {
        val size = n * cell
        val out = IntArray(size * size)
        for (y in 0 until size) {
            val row = (y / cell) * n
            for (x in 0 until size) out[y * size + x] = px[row + x / cell]
        }
        return android.graphics.Bitmap.createBitmap(out, size, size, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    /** Маска точечной матрицы для подписей: непрозрачные точки на прозрачном фоне. */
    fun dotMask(cellPx: Float): Brush {
        val p = SkinFill.Pattern("dotmask", listOf(Color.Transparent, Color.White), cellPx / density, 0)
        return brush(p)
    }

    /** Мелкое зерно матового стекла: светлые и тёмные крапинки. */
    val grain: Brush by lazy {
        val cells = 96
        val cell = 2 // крапинка в один пиксель на плотном экране не видна
        val n = cells * cell
        val rnd = java.util.Random(11)
        val noise = IntArray(cells * cells) {
            val v = rnd.nextInt(256)
            val a = (rnd.nextInt(80) + 16)
            (a shl 24) or (if (v > 128) 0xFFFFFF else 0x000000)
        }
        val px = IntArray(n * n) { i -> noise[(i / n / cell) * cells + (i % n) / cell] }
        val bmp = android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
        ShaderBrush(ImageShader(bmp, TileMode.Repeated, TileMode.Repeated))
    }
}

/** Угол в градусах: 0 — слева направо, 90 — сверху вниз. */
fun SkinFill.brush(rect: Rect): Brush = when (this) {
    is SkinFill.Solid -> SolidColor(color)
    is SkinFill.Pattern -> PatternTiles.brush(this)
    is SkinFill.Gradient -> {
        val validStops = stops?.takeIf { it.size == colors.size }
        val sortedPairs = validStops?.zip(colors)?.sortedBy { it.first }?.toTypedArray()
        when {
            sweep -> if (sortedPairs != null) {
                Brush.sweepGradient(*sortedPairs, center = rect.center)
            } else {
                Brush.sweepGradient(colors = colors, center = rect.center)
            }
            radial -> {
                val radius = (max(rect.width, rect.height) / 2f).coerceAtLeast(1f)
                if (sortedPairs != null) {
                    Brush.radialGradient(*sortedPairs, center = rect.center, radius = radius)
                } else {
                    Brush.radialGradient(colors = colors, center = rect.center, radius = radius)
                }
            }
            else -> {
                val rad = angle * PI / 180.0
                val dx = cos(rad).toFloat()
                val dy = sin(rad).toFloat()
                val half = (abs(dx) * rect.width + abs(dy) * rect.height) / 2f
                val start = rect.center - Offset(dx * half, dy * half)
                val end = rect.center + Offset(dx * half, dy * half)
                if (sortedPairs != null) {
                    Brush.linearGradient(*sortedPairs, start = start, end = end)
                } else {
                    Brush.linearGradient(colors = colors, start = start, end = end)
                }
            }
        }
    }
}

@Immutable
data class SkinImage(
    val asset: String,
    val fit: PhotoFit = PhotoFit.COVER,
    val zoom: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f,
    val alpha: Float = 1f,
    val blur: Float = 0f,
    val dim: Float = 0f,
    val dimColor: Color? = null
)

@Immutable
data class GlassSpec(
    val blur: Float = 14f,          // dp, размытие фона под стеклом
    val refraction: Float = 0.6f,   // 0..1, насколько края «ломают» картинку
    val dispersion: Float = 0.25f,  // 0..1, радужная кайма на краях
    val highlight: Float = 0.7f,    // 0..1, блик сверху
    val rim: Float = 0.7f,          // 0..1, светлый ободок
    val frost: Float = 0f,          // 0..1, молочная дымка
    val tint: Color? = null,
    val grain: Float = 0f,          // 0..1, зерно матового стекла
    val liquid: Float = 0f,         // 0..1, «жидкое» стекло: линза, сглаживание фона, объёмные блики (Android 13+)
    val opacity: Float = 1f,        // 0..1, непрозрачность клавиши целиком
    val legacyRim: Boolean = false,
    val specified: Int = ALL_FIELDS
) {
    /** Поля этого GlassSpec (отмеченные в битовой маске specified) перекрывают base по одному. */
    infix fun over(base: GlassSpec): GlassSpec = GlassSpec(
        blur = if ((specified and BIT_BLUR) != 0) blur else base.blur,
        refraction = if ((specified and BIT_REFRACTION) != 0) refraction else base.refraction,
        dispersion = if ((specified and BIT_DISPERSION) != 0) dispersion else base.dispersion,
        highlight = if ((specified and BIT_HIGHLIGHT) != 0) highlight else base.highlight,
        rim = if ((specified and BIT_RIM) != 0) rim else base.rim,
        frost = if ((specified and BIT_FROST) != 0) frost else base.frost,
        tint = if ((specified and BIT_TINT) != 0) tint else base.tint,
        grain = if ((specified and BIT_GRAIN) != 0) grain else base.grain,
        liquid = if ((specified and BIT_LIQUID) != 0) liquid else base.liquid,
        opacity = if ((specified and BIT_OPACITY) != 0) opacity else base.opacity,
        legacyRim = legacyRim || base.legacyRim,
        specified = specified or base.specified
    )

    companion object {
        const val BIT_BLUR = 1
        const val BIT_REFRACTION = 2
        const val BIT_DISPERSION = 4
        const val BIT_HIGHLIGHT = 8
        const val BIT_RIM = 16
        const val BIT_FROST = 32
        const val BIT_TINT = 64
        const val BIT_GRAIN = 128
        const val BIT_LIQUID = 256
        const val BIT_OPACITY = 512
        const val ALL_FIELDS = 0x3FF
    }
}

@Immutable
data class KeyStyle(
    val material: SkinMaterial? = null,
    val fill: SkinFill? = null,
    val pressedFill: SkinFill? = null,
    val text: Color? = null,
    val pressedText: Color? = null,
    val border: SkinFill? = null,
    val borderWidth: Float? = null,
    val radius: Float? = null,
    val pressedRadius: Float? = null,
    val shape: SkinShape? = null,
    val shadow: Float? = null,
    val shadowColor: Color? = null,
    val shadowY: Float? = null,
    val glow: Color? = null,
    val textGlow: Color? = null,
    val glass: GlassSpec? = null,
    val fontScale: Float? = null,
    val fontWeight: Int? = null,
    val italic: Boolean? = null,
    val label: String? = null,
    val press: PressEffect? = null,
    val pressScale: Float? = null,
    val inset: Float? = null,
    val hideHint: Boolean? = null,
    val borderStyle: BorderStyle? = null,
    val labelEffect: LabelEffect? = null,
    /** Жёсткая тень подписи без размытия (как текст в Minecraft). */
    val textShadow: Color? = null,
    /** Толщина объёмной кромки BEVEL, dp. */
    val bevel: Float? = null,
    // --- Расширенные параметры (KWGT / Photoshop-уровень) ---
    val radiusTL: Float? = null,
    val radiusTR: Float? = null,
    val radiusBL: Float? = null,
    val radiusBR: Float? = null,
    val insetX: Float? = null,
    val insetY: Float? = null,
    val activeFill: SkinFill? = null,
    val activeText: Color? = null,
    val activeBorder: SkinFill? = null,
    val activeGlow: Color? = null,
    val hintColor: Color? = null,
    val hintScale: Float? = null,
    val font: String? = null,
    val letterSpacing: Float? = null,
    val textTransform: String? = null,
    val iconColor: Color? = null,
    val iconScale: Float? = null,
    val shapePreset: String? = null,
    val waveCount: Int? = null,
    val waveAmplitude: Float? = null,
    val innerShadow: Color? = null,
    val bevelLight: Color? = null,
    val bevelDark: Color? = null,
    val shadowX: Float? = null,
    val pressAnim: PressAnim? = null,
    val pressAnimDisabled: Boolean? = null,
    /** Свой звук для этой клавиши/группы: SOFT | BUBBLE | WOOD | MECHANICAL | GLASS | SYSTEM | NONE | asset:sounds/... */
    val sound: String? = null,
    /** Непрозрачность подложки клавиши (0..1), работает для любого материала. */
    val opacity: Float? = null
) {
    /** Поля этого стиля важнее полей base. */
    infix fun over(base: KeyStyle): KeyStyle {
        val mergedPressAnimDisabled = when {
            pressAnim != null -> false
            pressAnimDisabled != null -> pressAnimDisabled
            else -> base.pressAnimDisabled
        }
        val mergedPressAnim = if (mergedPressAnimDisabled == true) null else (pressAnim ?: base.pressAnim)
        return KeyStyle(
            material = material ?: base.material,
            fill = fill ?: base.fill,
            pressedFill = pressedFill ?: base.pressedFill,
            text = text ?: base.text,
            pressedText = pressedText ?: base.pressedText,
            border = border ?: base.border,
            borderWidth = borderWidth ?: base.borderWidth,
            radius = radius ?: base.radius,
            pressedRadius = pressedRadius ?: base.pressedRadius,
            shape = shape ?: base.shape,
            shadow = shadow ?: base.shadow,
            shadowColor = shadowColor ?: base.shadowColor,
            shadowY = shadowY ?: base.shadowY,
            glow = glow ?: base.glow,
            textGlow = textGlow ?: base.textGlow,
            glass = when {
                glass != null && base.glass != null -> glass over base.glass
                else -> glass ?: base.glass
            },
            fontScale = fontScale ?: base.fontScale,
            fontWeight = fontWeight ?: base.fontWeight,
            italic = italic ?: base.italic,
            label = label ?: base.label,
            press = press ?: base.press,
            pressScale = pressScale ?: base.pressScale,
            inset = inset ?: base.inset,
            hideHint = hideHint ?: base.hideHint,
            borderStyle = borderStyle ?: base.borderStyle,
            labelEffect = labelEffect ?: base.labelEffect,
            textShadow = textShadow ?: base.textShadow,
            bevel = bevel ?: base.bevel,
            radiusTL = radiusTL ?: base.radiusTL,
            radiusTR = radiusTR ?: base.radiusTR,
            radiusBL = radiusBL ?: base.radiusBL,
            radiusBR = radiusBR ?: base.radiusBR,
            insetX = insetX ?: base.insetX,
            insetY = insetY ?: base.insetY,
            activeFill = activeFill ?: base.activeFill,
            activeText = activeText ?: base.activeText,
            activeBorder = activeBorder ?: base.activeBorder,
            activeGlow = activeGlow ?: base.activeGlow,
            hintColor = hintColor ?: base.hintColor,
            hintScale = hintScale ?: base.hintScale,
            font = font ?: base.font,
            letterSpacing = letterSpacing ?: base.letterSpacing,
            textTransform = textTransform ?: base.textTransform,
            iconColor = iconColor ?: base.iconColor,
            iconScale = iconScale ?: base.iconScale,
            shapePreset = shapePreset ?: base.shapePreset,
            waveCount = waveCount ?: base.waveCount,
            waveAmplitude = waveAmplitude ?: base.waveAmplitude,
            innerShadow = innerShadow ?: base.innerShadow,
            bevelLight = bevelLight ?: base.bevelLight,
            bevelDark = bevelDark ?: base.bevelDark,
            shadowX = shadowX ?: base.shadowX,
            pressAnim = mergedPressAnim,
            pressAnimDisabled = mergedPressAnimDisabled,
            sound = sound ?: base.sound,
            opacity = opacity ?: base.opacity
        )
    }

    /** Все цвета стиля через f. */
    fun mapColors(f: (Color) -> Color): KeyStyle = copy(
        fill = fill?.mapColors(f),
        pressedFill = pressedFill?.mapColors(f),
        text = text?.let(f),
        pressedText = pressedText?.let(f),
        border = border?.mapColors(f),
        shadowColor = shadowColor?.let(f),
        glow = glow?.let(f),
        textGlow = textGlow?.let(f),
        glass = glass?.let { g -> g.copy(tint = g.tint?.let(f)) },
        textShadow = textShadow?.let(f),
        activeFill = activeFill?.mapColors(f),
        activeText = activeText?.let(f),
        activeBorder = activeBorder?.mapColors(f),
        activeGlow = activeGlow?.let(f),
        hintColor = hintColor?.let(f),
        iconColor = iconColor?.let(f),
        innerShadow = innerShadow?.let(f),
        bevelLight = bevelLight?.let(f),
        bevelDark = bevelDark?.let(f)
    )
}

@Immutable
data class SkinOrb(val color: Color, val x: Float, val y: Float, val r: Float)

/** Разрешение имени шрифта темы или клавиши (включая "custom" → загруженный шрифт темы). */
fun resolveFontFamily(fontName: String?, fallback: FontFamily, customThemeFont: FontFamily? = null): FontFamily =
    when (fontName?.lowercase()) {
        "custom" -> customThemeFont ?: fallback
        "serif" -> FontFamily.Serif
        "mono", "monospace" -> FontFamily.Monospace
        "sans" -> FontFamily.SansSerif
        "cursive" -> FontFamily.Cursive
        "pixel" -> FontRepository.pixel
        "tektur" -> FontRepository.tektur
        "nothing", "matrix" -> FontRepository.matrixMono
        "nothing_sc", "matrix_sc" -> FontRepository.matrixMonoSc
        "geist" -> FontRepository.geist
        "inter" -> FontRepository.inter
        "rounded" -> fallback
        else -> fallback
    }

@Immutable
data class KeyboardSkin(
    val background: SkinFill? = null,
    val orbs: List<SkinOrb> = emptyList(),
    val styles: Map<String, KeyStyle> = emptyMap(),
    val popup: KeyStyle? = null,
    val chips: KeyStyle? = null,
    val trail: Color? = null,
    val colors: Map<String, Int> = emptyMap(),
    val corner: Float? = null,
    val font: String? = null,
    /** Стиль системных иконок темы: null — обычные, "lucide" — тонкие минималистичные Lucide Icons (iOS HIG). */
    val iconStyle: String? = null,
    /** Круглые кнопки по краям строки подсказок (меню, микрофон). */
    val buttons: KeyStyle? = null,
    /** Подложка панелей: эмодзи, буфер, голос, переводчик, плагины. */
    val panel: KeyStyle? = null,
    /** Размытие приложения под клавиатурой (dp) — настоящее «стекло» на Android 12+. */
    val windowBlur: Float? = null,
    /** Дымка поверх размытия: насколько непрозрачен фон клавиатуры. */
    val blurTint: Color? = null,
    /** Светлый ободок по верхнему краю клавиатуры — край стеклянного листа. */
    val edge: Color? = null,
    /** Поправки для тёмной темы: накладываются поверх основного оформления. */
    val dark: KeyboardSkin? = null,
    /** Непрозрачность клавиш из настроек темы (умножается на настройку «Непрозрачность клавиш»). */
    val keyAlpha: Float = 1f,
    val orbsDeclared: Boolean = orbs.isNotEmpty(),
    // --- Расширенные параметры темы ---
    val vars: Map<String, Color> = emptyMap(),
    val image: SkinImage? = null,
    val grain: Float? = null,
    val trailWidth: Float? = null,
    val trailGlow: Color? = null,
    val customFont: String? = null,
    val soundStyle: String? = null,
    val hapticMode: String? = null,
    val animPopup: String? = null,
    val animPanel: String? = null,
    val accentPolicy: String? = null
) {
    /** Предвычисленный индекс мульти-селекторов "keys:a,s,d,f" для быстрого O(1)-поиска. */
    private val multiKeySelectors: Map<String, List<String>> = buildMap {
        val acc = HashMap<String, MutableList<String>>()
        for (sel in styles.keys) {
            if (sel.startsWith("keys:")) {
                for (part in sel.substring(5).split(',')) {
                    val token = part.trim().lowercase()
                    if (token.isNotEmpty()) acc.getOrPut(token) { ArrayList(2) }.add(sel)
                }
            }
        }
        putAll(acc)
    }

    /** Подсказки текстом через разделители, без «таблеток». */
    val plainChips: Boolean get() = chips?.material == SkinMaterial.NONE

    /** Оформление под светлую или тёмную тему. */
    fun forMode(isDark: Boolean): KeyboardSkin {
        val d = dark ?: return this
        if (!isDark) return copy(dark = null)
        val merged = LinkedHashMap(styles)
        d.styles.forEach { (k, v) -> merged[k] = merged[k]?.let { v over it } ?: v }
        fun pick(a: KeyStyle?, b: KeyStyle?) = if (a == null) b else if (b == null) a else a over b
        return KeyboardSkin(
            background = d.background ?: background,
            orbs = if (d.orbsDeclared) d.orbs else orbs,
            styles = merged,
            popup = pick(d.popup, popup),
            chips = pick(d.chips, chips),
            trail = d.trail ?: trail,
            colors = colors + d.colors,
            corner = d.corner ?: corner,
            font = d.font ?: font,
            iconStyle = if (d.iconStyle != null) d.iconStyle.takeIf { it != "default" } else iconStyle,
            buttons = pick(d.buttons, buttons),
            panel = pick(d.panel, panel),
            windowBlur = if (d.windowBlur != null) d.windowBlur.takeIf { it > 0.01f } else windowBlur,
            blurTint = d.blurTint ?: blurTint,
            edge = d.edge ?: edge,
            keyAlpha = keyAlpha,
            orbsDeclared = d.orbsDeclared || orbsDeclared,
            vars = vars + d.vars,
            image = if (d.image != null) d.image.takeIf { it.asset.isNotEmpty() } else image,
            grain = d.grain ?: grain,
            trailWidth = d.trailWidth ?: trailWidth,
            trailGlow = d.trailGlow ?: trailGlow,
            customFont = d.customFont ?: customFont,
            soundStyle = d.soundStyle ?: soundStyle,
            hapticMode = d.hapticMode ?: hapticMode,
            animPopup = d.animPopup ?: animPopup,
            animPanel = d.animPanel ?: animPanel,
            accentPolicy = d.accentPolicy ?: accentPolicy
        )
    }

    val usesGlass: Boolean = styles.values.any { it.material == SkinMaterial.GLASS } ||
        popup?.material == SkinMaterial.GLASS || chips?.material == SkinMaterial.GLASS
    val usesLiquid: Boolean = styles.values.any { (it.glass?.liquid ?: 0f) > 0f }
    val glassBlur: Float = styles["*"]?.glass?.takeIf { (it.specified and GlassSpec.BIT_BLUR) != 0 }?.blur
        ?: styles.values.mapNotNull { it.glass?.takeIf { g -> (g.specified and GlassSpec.BIT_BLUR) != 0 }?.blur }.maxOrNull()
        ?: styles.values.mapNotNull { it.glass?.blur }.maxOrNull()
        ?: GlassSpec().blur
    val hasBackground: Boolean get() = background != null || orbs.isNotEmpty() || (image != null && image.asset.isNotEmpty()) || (grain ?: 0f) > 0f

    /** Все цвета оформления через f (и тёмный вариант тоже) — так тема перекрашивается в акцент. */
    fun mapColors(f: (Color) -> Color, mapColorsMap: Boolean = true): KeyboardSkin = copy(
        background = background?.mapColors(f),
        orbs = orbs.map { it.copy(color = f(it.color)) },
        styles = styles.mapValues { it.value.mapColors(f) },
        popup = popup?.mapColors(f),
        chips = chips?.mapColors(f),
        trail = trail?.let(f),
        colors = if (mapColorsMap) colors.mapValues { f(Color(it.value)).toArgb() } else colors,
        buttons = buttons?.mapColors(f),
        panel = panel?.mapColors(f),
        blurTint = blurTint?.let(f),
        vars = vars.mapValues { f(it.value) },
        image = image?.let { img -> img.copy(dimColor = img.dimColor?.let(f)) },
        trailGlow = trailGlow?.let(f),
        dark = dark?.mapColors(f, mapColorsMap)
    )

    /** Все стили через f: так применяются настройки темы (скругление, тени, прозрачность…). */
    fun mapStyles(f: (KeyStyle) -> KeyStyle): KeyboardSkin = copy(
        styles = styles.mapValues { f(it.value) },
        popup = popup?.let(f), chips = chips?.let(f), buttons = buttons?.let(f), panel = panel?.let(f),
        dark = dark?.mapStyles(f)
    )

    /**
     * Каскад стилей: "*" → группа (letter/digit/punct/func) → "row:<N>" →
     * тип клавиши (shift/backspace/mode/globe/emoji/space/enter/enter:<action>) →
     * "keys:<a,s,d>" → "key:<подпись>".
     */
    fun styleFor(type: KeyType, label: String, rowIndex: Int = -1, enterAction: String? = null): KeyStyle? {
        if (type == KeyType.SPACER) return null
        val chain = ArrayList<String>(8)
        chain += "*"
        when (type) {
            KeyType.CHARACTER -> {
                chain += "letter"
                if (label.length == 1) {
                    if (label[0].isDigit()) chain += "digit"
                    else if (!label[0].isLetterOrDigit()) chain += "punct"
                }
            }
            KeyType.SHIFT, KeyType.BACKSPACE, KeyType.MODE_SYMBOLS, KeyType.SYMBOLS_PAGE,
            KeyType.GLOBE, KeyType.STICKERS -> chain += "func"
            KeyType.SPACE, KeyType.ENTER -> Unit
            KeyType.SPACER -> return null
        }
        if (rowIndex >= 0) chain += "row:$rowIndex"
        when (type) {
            KeyType.SHIFT -> chain += "shift"
            KeyType.BACKSPACE -> chain += "backspace"
            KeyType.MODE_SYMBOLS, KeyType.SYMBOLS_PAGE -> chain += "mode"
            KeyType.GLOBE -> chain += "globe"
            KeyType.STICKERS -> chain += "emoji"
            KeyType.SPACE -> chain += "space"
            KeyType.ENTER -> {
                chain += "enter"
                if (!enterAction.isNullOrBlank()) chain += "enter:${enterAction.lowercase()}"
            }
            KeyType.CHARACTER -> {
                val lower = label.lowercase()
                multiKeySelectors[lower]?.let { chain.addAll(it) }
                chain += "key:$lower"
            }
            KeyType.SPACER -> return null
        }
        var acc: KeyStyle? = null
        for (sel in chain) {
            val s = styles[sel] ?: continue
            acc = if (acc == null) s else s over acc
        }
        return acc
    }

    fun fontFamily(fallback: FontFamily, customThemeFont: FontFamily? = null): FontFamily =
        resolveFontFamily(font, fallback, customThemeFont)

    /** Цвета оформления поверх настроек (как у темы, но без записи в настройки). */
    fun applyColors(s: KeyboardSettings): KeyboardSettings {
        val s = if (keyAlpha < 1f) s.copy(keyOpacity = s.keyOpacity * keyAlpha) else s
        if (colors.isEmpty()) return s
        return s.copy(
            colorBackground = colors["background"] ?: s.colorBackground,
            colorKey = colors["key"] ?: s.colorKey,
            colorKeyText = colors["keyText"] ?: s.colorKeyText,
            colorFunc = colors["func"] ?: s.colorFunc,
            colorFuncText = colors["funcText"] ?: s.colorFuncText,
            colorAccent = colors["accent"] ?: s.colorAccent,
            colorAccentText = colors["accentText"] ?: s.colorAccentText
        )
    }
}

val LocalSkin = staticCompositionLocalOf<KeyboardSkin?> { null }
val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

// ------------------------------------------------------------------ разбор JSON

object SkinParser {
    private val SELECTORS = setOf("*", "letter", "digit", "punct", "func", "shift", "backspace", "mode", "globe", "emoji", "space", "enter")
    private val PATTERN_KINDS = setOf("pixels", "dots", "planks", "stripes", "grid", "checker", "hex", "noise")
    private val VAR_HEAD_REGEX = Regex("^\\$([A-Za-z0-9_-]+)(.*)$")
    private val VAR_MOD_REGEX = Regex("(?:([+-])(\\d+(?:\\.\\d+)?)%|@((?:\\d+(?:\\.\\d+)?|\\.\\d+)%?))")

    /**
     * Разрешает цветовой токен: обычный цвет (#RGB/#RRGGBB/#AARRGGBB/имя) или переменную
     * вида $varName, $varName@40%, $varName@0.4, $varName+15%, $varName-20%, $varName+10%@50%, $varName@50%+10%.
     */
    fun resolveColorToken(raw: String, vars: Map<String, Color> = emptyMap()): Color? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("$")) {
            val head = VAR_HEAD_REGEX.matchEntire(trimmed) ?: return null
            var base = vars[head.groupValues[1]] ?: return null
            val rest = head.groupValues[2]
            if (rest.isNotEmpty()) {
                var cursor = 0
                for (m in VAR_MOD_REGEX.findAll(rest)) {
                    if (m.range.first != cursor) return null
                    cursor = m.range.last + 1
                    val sign = m.groupValues[1]
                    val deltaStr = m.groupValues[2]
                    val alphaStr = m.groupValues[3]
                    if (sign.isNotEmpty() && deltaStr.isNotEmpty()) {
                        val delta = (deltaStr.toFloatOrNull() ?: return null) / 100f * if (sign == "-") -1f else 1f
                        val hsl = FloatArray(3)
                        ColorUtils.colorToHSL(base.toArgb(), hsl)
                        hsl[2] = (hsl[2] + delta).coerceIn(0f, 1f)
                        base = Color(ColorUtils.HSLToColor(hsl)).copy(alpha = base.alpha)
                    } else if (alphaStr.isNotEmpty()) {
                        val a = if (alphaStr.endsWith("%")) {
                            (alphaStr.dropLast(1).toFloatOrNull() ?: return null) / 100f
                        } else {
                            alphaStr.toFloatOrNull() ?: return null
                        }.coerceIn(0f, 1f)
                        base = base.copy(alpha = a)
                    }
                }
                if (cursor != rest.length) return null
            }
            return base
        }
        return PluginParser.parseColor(trimmed)?.let { Color(it) }
    }

    private fun color(s: String?, field: String, vars: Map<String, Color> = emptyMap()): Color? {
        if (s.isNullOrBlank()) return null
        return resolveColorToken(s, vars) ?: throw IllegalArgumentException("$field: неверный цвет «$s»")
    }

    private fun colors(a: JSONArray, field: String, vars: Map<String, Color> = emptyMap()): List<Color> {
        val list = (0 until min(a.length(), 8)).mapNotNull { color(a.optString(it), field, vars) }
        require(list.isNotEmpty()) { "$field: пустой градиент" }
        return if (list.size == 1) list + list else list
    }

    fun fill(v: Any?, field: String, vars: Map<String, Color> = emptyMap()): SkinFill? = when (v) {
        null, JSONObject.NULL -> null
        is String -> color(v, field, vars)?.let { SkinFill.Solid(it) }
        is JSONArray -> SkinFill.Gradient(colors(v, field, vars), 90f, false)
        is JSONObject -> {
            val arr = v.optJSONArray("colors")
            val pattern = v.optString("pattern").lowercase()
            if (pattern.isNotEmpty() && arr != null) {
                require(pattern in PATTERN_KINDS) {
                    "$field.pattern: допустимы ${PATTERN_KINDS.joinToString(", ")}"
                }
                SkinFill.Pattern(
                    pattern,
                    colors(arr, field, vars),
                    v.optDouble("cell", 3.0).toFloat().coerceIn(1f, 24f),
                    v.optInt("seed", 7)
                )
            } else if (arr == null) {
                color(v.optString("color"), field, vars)?.let { SkinFill.Solid(it) }
            } else {
                val cols = colors(arr, field, vars)
                val type = v.optString("type").lowercase()
                val stops = v.optJSONArray("stops")?.let { sa ->
                    (0 until sa.length()).mapNotNull { i ->
                        sa.optDouble(i).toFloat().takeIf { !it.isNaN() }?.coerceIn(0f, 1f)
                    }
                }?.takeIf { it.size == cols.size }
                SkinFill.Gradient(
                    colors = cols,
                    angle = v.optDouble("angle", 90.0).toFloat(),
                    radial = type == "radial",
                    sweep = type == "sweep",
                    stops = stops
                )
            }
        }
        else -> throw IllegalArgumentException("$field: ожидается цвет или градиент")
    }

    private fun JSONObject.f(name: String): Float? = if (has(name)) optDouble(name).toFloat().takeIf { !it.isNaN() } else null
    private fun JSONObject.b(name: String): Boolean? = if (has(name)) optBoolean(name) else null

    private inline fun <reified T : Enum<T>> JSONObject.e(name: String): T? {
        val raw = optString(name).uppercase()
        if (raw.isEmpty()) return null
        return enumValues<T>().firstOrNull { it.name == raw }
            ?: throw IllegalArgumentException("$name: «${optString(name)}» — допустимо ${enumValues<T>().joinToString { it.name.lowercase() }}")
    }

    private fun parsePressAnim(o: JSONObject): PressAnim {
        val sx = (o.f("scaleX") ?: o.f("sx") ?: 0.94f).coerceIn(0.5f, 1.5f)
        val sy = (o.f("scaleY") ?: o.f("sy") ?: 0.94f).coerceIn(0.5f, 1.5f)
        val lift = (o.f("lift") ?: 0f).coerceIn(-16f, 16f)
        val rot = (o.f("rotate") ?: o.f("rot") ?: 0f).coerceIn(-45f, 45f)
        val alpha = (o.f("alpha") ?: 1f).coerceIn(0.1f, 1f)
        val damping = (o.f("damping") ?: 0.5f).coerceIn(0.15f, 1f)
        val stiffness = (o.f("stiffness") ?: 600f).coerceIn(100f, 3000f)
        return PressAnim(
            id = o.optString("id").ifBlank { "theme.custom" },
            title = o.optString("title", "Тема"),
            scaleX = sx,
            scaleY = sy,
            lift = lift,
            rotate = rot,
            alpha = alpha,
            damping = damping,
            stiffness = stiffness,
            custom = true
        )
    }

    fun glass(o: JSONObject, vars: Map<String, Color> = emptyMap()): GlassSpec {
        val d = GlassSpec()
        var spec = 0
        val blur = o.f("blur")?.coerceIn(0f, 40f)?.also { spec = spec or GlassSpec.BIT_BLUR } ?: d.blur
        val refraction = o.f("refraction")?.coerceIn(0f, 1f)?.also { spec = spec or GlassSpec.BIT_REFRACTION } ?: d.refraction
        val dispersion = o.f("dispersion")?.coerceIn(0f, 1f)?.also { spec = spec or GlassSpec.BIT_DISPERSION } ?: d.dispersion
        val highlight = o.f("highlight")?.coerceIn(0f, 1f)?.also { spec = spec or GlassSpec.BIT_HIGHLIGHT } ?: d.highlight
        val rim = o.f("rim")?.coerceIn(0f, 1f)?.also { spec = spec or GlassSpec.BIT_RIM } ?: d.rim
        val frost = o.f("frost")?.coerceIn(0f, 1f)?.also { spec = spec or GlassSpec.BIT_FROST } ?: d.frost
        val tint = if (o.has("tint") && !o.isNull("tint")) {
            spec = spec or GlassSpec.BIT_TINT
            color(o.optString("tint"), "glass.tint", vars)
        } else null
        val grain = o.f("grain")?.coerceIn(0f, 1f)?.also { spec = spec or GlassSpec.BIT_GRAIN } ?: d.grain
        val liquid = o.f("liquid")?.coerceIn(0f, 1f)?.also { spec = spec or GlassSpec.BIT_LIQUID } ?: d.liquid
        val opacity = o.f("opacity")?.coerceIn(0f, 1f)?.also { spec = spec or GlassSpec.BIT_OPACITY } ?: d.opacity
        return GlassSpec(
            blur = blur,
            refraction = refraction,
            dispersion = dispersion,
            highlight = highlight,
            rim = rim,
            frost = frost,
            tint = tint,
            grain = grain,
            liquid = liquid,
            opacity = opacity,
            specified = spec
        )
    }

    fun style(o: JSONObject, name: String, vars: Map<String, Color> = emptyMap()): KeyStyle {
        val material = o.e<SkinMaterial>("material")
        val border = fill(o.opt("border"), "$name.border", vars)
        val rawAmp = o.f("waveAmplitude")
        val waveAmp = rawAmp?.let { if (it > 1f) it / 100f else it }?.coerceIn(0f, 0.25f)
        val pressAnimObj = o.optJSONObject("pressAnim")
        val pressAnimDisabled = pressAnimObj?.let { it.optBoolean("disabled", false) || !it.optBoolean("enabled", true) }
        val pressAnim = if (pressAnimObj != null && pressAnimDisabled != true) parsePressAnim(pressAnimObj) else null
        return KeyStyle(
            material = material,
            fill = fill(o.opt("background"), "$name.background", vars),
            pressedFill = fill(o.opt("pressedBackground"), "$name.pressedBackground", vars),
            text = color(o.optString("text"), "$name.text", vars),
            pressedText = color(o.optString("pressedText"), "$name.pressedText", vars),
            border = border,
            borderWidth = o.f("borderWidth")?.coerceIn(0f, 8f),
            radius = o.f("radius")?.coerceIn(0f, 64f),
            pressedRadius = o.f("pressedRadius")?.coerceIn(0f, 64f),
            shape = o.e<SkinShape>("shape"),
            shadow = o.f("shadow")?.coerceIn(0f, 24f),
            shadowColor = color(o.optString("shadowColor"), "$name.shadowColor", vars),
            shadowY = o.f("shadowY")?.coerceIn(-16f, 16f),
            glow = color(o.optString("glow"), "$name.glow", vars),
            textGlow = color(o.optString("textGlow"), "$name.textGlow", vars),
            glass = o.optJSONObject("glass")?.let { glass(it, vars) } ?: if (material == SkinMaterial.GLASS) GlassSpec(specified = 0) else null,
            fontScale = o.f("fontScale")?.coerceIn(0.4f, 2f),
            fontWeight = if (o.has("fontWeight")) o.optInt("fontWeight").coerceIn(100, 900) else null,
            italic = o.b("italic"),
            label = o.optString("label").takeIf { o.has("label") }?.take(12),
            press = o.e<PressEffect>("press"),
            pressScale = o.f("pressScale")?.coerceIn(0.6f, 1.3f),
            inset = o.f("inset")?.coerceIn(0f, 12f),
            hideHint = o.b("hideHint"),
            borderStyle = o.e<BorderStyle>("borderStyle"),
            labelEffect = o.e<LabelEffect>("labelEffect"),
            textShadow = color(o.optString("textShadow"), "$name.textShadow", vars),
            bevel = o.f("bevel")?.coerceIn(0f, 8f),
            radiusTL = o.f("radiusTL")?.coerceIn(0f, 64f),
            radiusTR = o.f("radiusTR")?.coerceIn(0f, 64f),
            radiusBL = o.f("radiusBL")?.coerceIn(0f, 64f),
            radiusBR = o.f("radiusBR")?.coerceIn(0f, 64f),
            insetX = o.f("insetX")?.coerceIn(0f, 12f),
            insetY = o.f("insetY")?.coerceIn(0f, 12f),
            activeFill = fill(o.opt("activeBackground") ?: o.opt("activeFill"), "$name.activeBackground", vars),
            activeText = color(o.optString("activeText"), "$name.activeText", vars),
            activeBorder = fill(o.opt("activeBorder"), "$name.activeBorder", vars),
            activeGlow = color(o.optString("activeGlow"), "$name.activeGlow", vars),
            hintColor = color(o.optString("hintColor"), "$name.hintColor", vars),
            hintScale = o.f("hintScale")?.coerceIn(0.4f, 2f),
            font = o.optString("font").lowercase().takeIf { it.isNotEmpty() },
            letterSpacing = o.f("letterSpacing")?.coerceIn(-4f, 12f),
            textTransform = o.optString("textTransform").lowercase().takeIf { it in setOf("none", "upper", "lower") },
            iconColor = color(o.optString("iconColor"), "$name.iconColor", vars),
            iconScale = o.f("iconScale")?.coerceIn(0.4f, 2f),
            shapePreset = o.optString("shapePreset").uppercase().takeIf { it.isNotEmpty() },
            waveCount = if (o.has("waveCount")) o.optInt("waveCount").coerceIn(3, 24) else null,
            waveAmplitude = waveAmp,
            innerShadow = color(o.optString("innerShadow"), "$name.innerShadow", vars),
            bevelLight = color(o.optString("bevelLight"), "$name.bevelLight", vars),
            bevelDark = color(o.optString("bevelDark"), "$name.bevelDark", vars),
            shadowX = o.f("shadowX")?.coerceIn(-16f, 16f),
            pressAnim = pressAnim,
            pressAnimDisabled = pressAnimDisabled,
            sound = o.optString("sound").trim().takeIf { it.isNotEmpty() },
            opacity = o.f("opacity")?.coerceIn(0f, 1f)
        )
    }

    fun parse(o: JSONObject, nested: Boolean = false, parentVars: Map<String, Color> = emptyMap()): KeyboardSkin {
        val vars = LinkedHashMap<String, Color>(parentVars)
        o.optJSONObject("vars")?.let { vo ->
            val rawVars = LinkedHashMap<String, String>()
            vo.keys().forEach { k ->
                val v = vo.optString(k).trim()
                if (v.isNotEmpty()) rawVars[k] = v
            }
            repeat(2) {
                for ((k, v) in rawVars) {
                    resolveColorToken(v, vars)?.let { vars[k] = it }
                }
            }
        }
        val kb = o.optJSONObject("keyboard") ?: JSONObject()
        val orbs = kb.optJSONArray("orbs")?.let { a ->
            (0 until min(a.length(), 12)).mapNotNull { i ->
                val b = a.optJSONObject(i) ?: return@mapNotNull null
                val c = color(b.optString("color"), "keyboard.orbs", vars) ?: return@mapNotNull null
                SkinOrb(
                    c, b.optDouble("x", 0.5).toFloat().coerceIn(-0.5f, 1.5f), b.optDouble("y", 0.5).toFloat().coerceIn(-0.5f, 1.5f),
                    b.optDouble("r", 0.35).toFloat().coerceIn(0.02f, 2f)
                )
            }
        }.orEmpty()
        val image = kb.optJSONObject("image")?.let { img ->
            val asset = img.optString("asset").trim()
            if (asset.isEmpty()) {
                if (nested) SkinImage(asset = "") else null
            } else SkinImage(
                asset = asset,
                fit = when (img.optString("fit").uppercase()) {
                    "FIT" -> PhotoFit.FIT
                    "STRETCH" -> PhotoFit.STRETCH
                    else -> PhotoFit.COVER
                },
                zoom = img.f("zoom")?.coerceIn(0.5f, 4f) ?: 1f,
                x = img.f("x")?.coerceIn(-1f, 1f) ?: 0f,
                y = img.f("y")?.coerceIn(-1f, 1f) ?: 0f,
                alpha = img.f("alpha")?.coerceIn(0f, 1f) ?: 1f,
                blur = img.f("blur")?.coerceIn(0f, 32f) ?: 0f,
                dim = img.f("dim")?.coerceIn(0f, 1f) ?: 0f,
                dimColor = color(img.optString("dimColor"), "keyboard.image.dimColor", vars)
            )
        }
        val styles = LinkedHashMap<String, KeyStyle>()
        o.optJSONObject("keys")?.let { k ->
            k.keys().forEach { sel ->
                val valid = sel in SELECTORS ||
                    sel.startsWith("key:") ||
                    sel.startsWith("keys:") ||
                    sel.startsWith("row:") ||
                    sel.startsWith("enter:")
                require(valid) { "keys: неизвестный селектор «$sel»" }
                styles[sel] = style(k.getJSONObject(sel), sel, vars)
            }
        }
        val colors = HashMap<String, Int>()
        o.optJSONObject("colors")?.let { c ->
            c.keys().forEach { key ->
                if (key in PluginParser.COLOR_KEYS) {
                    resolveColorToken(c.optString(key), vars)?.let { colors[key] = it.toArgb() }
                }
            }
        }
        val customFont = kb.optString("customFont").trim().takeIf { it.isNotEmpty() }
        val declaredFont = kb.optString("font").lowercase().takeIf { it.isNotEmpty() }
        return KeyboardSkin(
            background = fill(kb.opt("background"), "keyboard.background", vars),
            orbs = orbs,
            orbsDeclared = kb.has("orbs"),
            styles = styles,
            popup = o.optJSONObject("popup")?.let { style(it, "popup", vars) },
            chips = o.optJSONObject("chips")?.let { style(it, "chips", vars) },
            trail = color(kb.optString("trail"), "keyboard.trail", vars),
            colors = colors,
            corner = kb.f("corner")?.coerceIn(0f, 48f),
            font = declaredFont ?: if (customFont != null) "custom" else null,
            iconStyle = kb.optString("iconStyle").lowercase().takeIf { it.isNotEmpty() },
            buttons = o.optJSONObject("buttons")?.let { style(it, "buttons", vars) },
            panel = o.optJSONObject("panel")?.let { style(it, "panel", vars) },
            windowBlur = kb.f("windowBlur")?.coerceIn(0f, 150f),
            blurTint = color(kb.optString("blurTint"), "keyboard.blurTint", vars),
            edge = color(kb.optString("edge"), "keyboard.edge", vars),
            vars = vars,
            image = image,
            grain = kb.f("grain")?.coerceIn(0f, 1f),
            trailWidth = kb.f("trailWidth")?.coerceIn(2f, 16f),
            trailGlow = color(kb.optString("trailGlow"), "keyboard.trailGlow", vars),
            customFont = customFont,
            soundStyle = kb.optString("soundStyle").uppercase().takeIf { it.isNotEmpty() },
            hapticMode = kb.optString("hapticMode").uppercase().takeIf { it.isNotEmpty() },
            animPopup = kb.optString("animPopup").uppercase().takeIf { it.isNotEmpty() },
            animPanel = kb.optString("animPanel").uppercase().takeIf { it.isNotEmpty() },
            accentPolicy = kb.optString("accentPolicy").lowercase().takeIf { it in setOf("follow", "locked") },
            dark = if (nested) null else o.optJSONObject("dark")?.let { parse(it, true, vars) }
        )
    }
}

// ------------------------------------------------------------------ подложка для стекла

/** Размытая копия фона клавиатуры: стеклянные клавиши «видят» её под собой. */
@Stable
class Backdrop {
    var coords: LayoutCoordinates? = null
    var bitmap by mutableStateOf<ImageBitmap?>(null)
    /** Пикселей подложки на пиксель клавиатуры. */
    var scale = 1f
    /** Окно клавиатуры само размывает приложение: подложка тут только для линзы, клавиши остаются прозрачными. */
    var overWindowBlur = false
}

internal fun DrawScope.drawSkinBackground(skin: KeyboardSkin, area: Size, themeImage: ImageBitmap? = null) {
    val rect = Rect(Offset.Zero, area)
    skin.background?.let { drawRect(it.brush(rect), size = area) }
    val imgSpec = skin.image
    if (themeImage != null && imgSpec != null && imgSpec.asset.isNotEmpty()) {
        val frame = PhotoFrame(imgSpec.fit, imgSpec.zoom, 1f, 1f, imgSpec.x, imgSpec.y)
        drawKeyboardPhoto(themeImage, area, frame, alpha = imgSpec.alpha.coerceIn(0f, 1f))
        if (imgSpec.dim > 0.001f) {
            val dimBase = imgSpec.dimColor ?: Color.Black
            drawRect(dimBase.copy(alpha = (dimBase.alpha * imgSpec.dim).coerceIn(0f, 1f)), size = area)
        }
    }
    for (o in skin.orbs) {
        val c = Offset(o.x * area.width, o.y * area.height)
        val r = o.r * max(area.width, area.height)
        drawCircle(Brush.radialGradient(listOf(o.color, o.color.copy(alpha = 0f)), c, r), r, c)
    }
    val grain = skin.grain ?: 0f
    if (grain > 0.001f) {
        drawRect(PatternTiles.grain, size = area, alpha = (grain * 0.45f).coerceIn(0f, 1f))
    }
}

/** Рисует фон в уменьшенную картинку и размывает её. Вызывается в фоне, раз на размер/фон. */
internal fun renderBackdrop(
    width: Int,
    height: Int,
    density: Density,
    skin: KeyboardSkin,
    bg: Color,
    image: ImageBitmap?,
    photoFrame: PhotoFrame,
    dim: Float,
    themeImage: ImageBitmap? = null
): Pair<ImageBitmap, Float> {
    val blurPx = with(density) { skin.glassBlur.dp.toPx() }
    val s = if (skin.glassBlur < 4f) 0.5f else 0.25f
    val bw = max(1, (width * s).roundToInt())
    val bh = max(1, (height * s).roundToInt())
    val bmp = ImageBitmap(bw, bh, ImageBitmapConfig.Argb8888)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bmp), Size(bw.toFloat(), bh.toFloat())) {
        drawRect(bg.copy(alpha = 1f))
        scale(s, s, pivot = Offset.Zero) {
            val area = Size(width.toFloat(), height.toFloat())
            drawSkinBackground(skin, area, themeImage)
            if (image != null) {
                drawKeyboardPhoto(image, area, photoFrame)
                if (dim > 0f) drawRect(bg.copy(alpha = dim), size = area)
            }
        }
    }
    val r = (blurPx * s / 2f).roundToInt()
    if (r > 0) {
        val ab = bmp.asAndroidBitmap()
        val px = IntArray(bw * bh)
        ab.getPixels(px, 0, bw, 0, 0, bw, bh)
        repeat(3) { boxBlur(px, bw, bh, r) }
        ab.setPixels(px, 0, bw, 0, 0, bw, bh)
    }
    return bmp to s
}

/** Вырезает область [rect] из [src], размывает с сохранением альфы (premultiplied ARGB) — для стеклянного popup. */
internal fun blurPopupRegion(
    src: ImageBitmap,
    rect: Rect,
    blurDp: Float,
    density: Float,
    bgFill: Color?
): ImageBitmap? = runCatching {
    val raw = src.asAndroidBitmap()
    val sw = raw.width
    val sh = raw.height
    if (sw <= 2 || sh <= 2 || rect.width <= 2f || rect.height <= 2f) return@runCatching null
    val copied = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && raw.config == android.graphics.Bitmap.Config.HARDWARE) {
        raw.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return@runCatching null
    } else null
    val srcBmp = copied ?: raw
    try {
        val scale = 0.5f
        val pad = (blurDp * density * 2.2f).roundToInt().coerceIn(8, 96)
        val x0 = (rect.left.roundToInt() - pad).coerceIn(0, sw - 1)
        val y0 = (rect.top.roundToInt() - pad).coerceIn(0, sh - 1)
        val x1 = (rect.right.roundToInt() + pad).coerceIn(x0 + 1, sw)
        val y1 = (rect.bottom.roundToInt() + pad).coerceIn(y0 + 1, sh)
        val bw = max(2, ((x1 - x0) * scale).roundToInt())
        val bh = max(2, ((y1 - y0) * scale).roundToInt())
        val work = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(work)
        if (bgFill != null) cv.drawColor(bgFill.copy(alpha = 1f).toArgb())
        val paint = AndroidPaint(AndroidPaint.FILTER_BITMAP_FLAG)
        cv.drawBitmap(
            srcBmp,
            android.graphics.Rect(x0, y0, x1, y1),
            android.graphics.Rect(0, 0, bw, bh),
            paint
        )
        val r = (blurDp * density * scale * 0.55f).roundToInt().coerceIn(2, 24)
        val px = IntArray(bw * bh)
        work.getPixels(px, 0, bw, 0, 0, bw, bh)
        // premultiply RGB на альфу, чтобы прозрачные зазоры между клавишами не давали тёмной каймы
        for (i in px.indices) {
            val c = px[i]
            val a = (c ushr 24) and 0xFF
            if (a == 0) {
                px[i] = 0
            } else if (a < 255) {
                val cr = (((c shr 16) and 0xFF) * a + 127) / 255
                val cg = (((c shr 8) and 0xFF) * a + 127) / 255
                val cb = ((c and 0xFF) * a + 127) / 255
                px[i] = (a shl 24) or (cr shl 16) or (cg shl 8) or cb
            }
        }
        val tmp = IntArray(px.size)
        repeat(3) {
            passArgb(px, tmp, bw, bh, r, true)
            passArgb(tmp, px, bw, bh, r, false)
        }
        // unpremultiply обратно в обычный ARGB_8888
        for (i in px.indices) {
            val c = px[i]
            val a = (c ushr 24) and 0xFF
            if (a in 1..254) {
                val cr = ((((c shr 16) and 0xFF) * 255 + a / 2) / a).coerceIn(0, 255)
                val cg = ((((c shr 8) and 0xFF) * 255 + a / 2) / a).coerceIn(0, 255)
                val cb = (((c and 0xFF) * 255 + a / 2) / a).coerceIn(0, 255)
                px[i] = (a shl 24) or (cr shl 16) or (cg shl 8) or cb
            }
        }
        work.setPixels(px, 0, bw, 0, 0, bw, bh)
        val cx = ((rect.left - x0) * scale).roundToInt().coerceIn(0, bw - 1)
        val cy = ((rect.top - y0) * scale).roundToInt().coerceIn(0, bh - 1)
        val cw = (rect.width * scale).roundToInt().coerceIn(1, bw - cx)
        val ch = (rect.height * scale).roundToInt().coerceIn(1, bh - cy)
        val out = android.graphics.Bitmap.createBitmap(work, cx, cy, cw, ch)
        if (out !== work) work.recycle()
        out.asImageBitmap()
    } finally {
        copied?.recycle()
    }
}.getOrNull()

private fun passArgb(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val len = if (horizontal) w else h
    val div = 2 * r + 1
    for (line in 0 until lines) {
        fun idx(i: Int): Int {
            val c = i.coerceIn(0, len - 1)
            return if (horizontal) line * w + c else c * w + line
        }
        var sa = 0
        var sr = 0
        var sg = 0
        var sb = 0
        for (i in -r..r) {
            val p = src[idx(i)]
            sa += (p ushr 24) and 0xFF
            sr += (p shr 16) and 0xFF
            sg += (p shr 8) and 0xFF
            sb += p and 0xFF
        }
        for (i in 0 until len) {
            dst[idx(i)] = ((sa / div) shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
            val out = src[idx(i - r)]
            val inp = src[idx(i + r + 1)]
            sa += ((inp ushr 24) and 0xFF) - ((out ushr 24) and 0xFF)
            sr += ((inp shr 16) and 0xFF) - ((out shr 16) and 0xFF)
            sg += ((inp shr 8) and 0xFF) - ((out shr 8) and 0xFF)
            sb += (inp and 0xFF) - (out and 0xFF)
        }
    }
}

/** Разделимое размытие «коробкой»; три прохода ≈ гауссово. */
private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
    val tmp = IntArray(px.size)
    pass(px, tmp, w, h, r, true)
    pass(tmp, px, w, h, r, false)
}

private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val len = if (horizontal) w else h
    val div = 2 * r + 1
    for (line in 0 until lines) {
        fun idx(i: Int): Int {
            val c = i.coerceIn(0, len - 1)
            return if (horizontal) line * w + c else c * w + line
        }
        var sr = 0
        var sg = 0
        var sb = 0
        for (i in -r..r) {
            val p = src[idx(i)]
            sr += (p shr 16) and 0xFF
            sg += (p shr 8) and 0xFF
            sb += p and 0xFF
        }
        for (i in 0 until len) {
            dst[idx(i)] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
            val out = src[idx(i - r)]
            val inp = src[idx(i + r + 1)]
            sr += ((inp shr 16) and 0xFF) - ((out shr 16) and 0xFF)
            sg += ((inp shr 8) and 0xFF) - ((out shr 8) and 0xFF)
            sb += (inp and 0xFF) - (out and 0xFF)
        }
    }
}

// ------------------------------------------------------------------ отрисовка клавиши

/** Кэш одной клавиши: путь, шейдеры, Paint — без аллокаций на кадр. */
internal class SkinKeyCache {
    val path = Path()
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)
    val matrix = AndroidMatrix()
    var runtime: Any? = null
    var liquid: Any? = null
    var innerShadow: Any? = null
    var neumorphInset: Any? = null
    var bitmapShader: BitmapShader? = null
    var bitmapFor: ImageBitmap? = null
    val shadowPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
    /** Куда нажал палец (в пикселях клавиши): блик жидкого стекла светится под пальцем. */
    var touch: Offset? = null
    /** Градиенты по размеру клавиши: создаются один раз, а не на каждый кадр. */
    private val brushes = HashMap<Any, Brush>()

    fun brush(key: Any, make: () -> Brush): Brush {
        brushes[key]?.let { return it }
        if (brushes.size > 24) brushes.clear()
        return make().also { brushes[key] = it }
    }

    fun fill(f: SkinFill, rect: Rect): Brush =
        if (f is SkinFill.Solid) SolidColor(f.color) else brush(f to rect) { f.brush(rect) }
}

internal fun buildKeyPath(
    path: Path,
    shape: SkinShape,
    rect: Rect,
    r: Float,
    cornerRadii: FloatArray? = null,
    wavySpec: WavySpec? = null
) {
    path.reset()
    val hasCustomCorners = cornerRadii != null && cornerRadii.size == 4
    when (shape) {
        SkinShape.ROUNDED -> if (hasCustomCorners) {
            path.addRoundRect(
                RoundRect(
                    rect,
                    topLeft = CornerRadius(cornerRadii!![0], cornerRadii[0]),
                    topRight = CornerRadius(cornerRadii[1], cornerRadii[1]),
                    bottomRight = CornerRadius(cornerRadii[3], cornerRadii[3]),
                    bottomLeft = CornerRadius(cornerRadii[2], cornerRadii[2])
                )
            )
        } else {
            path.addRoundRect(RoundRect(rect, CornerRadius(r, r)))
        }
        SkinShape.PILL -> {
            val pr = min(rect.width, rect.height) / 2f
            path.addRoundRect(RoundRect(rect, CornerRadius(pr, pr)))
        }
        SkinShape.CUT -> {
            val cap = min(rect.width, rect.height) / 2f
            val tl = (if (hasCustomCorners) cornerRadii!![0] else r).coerceIn(0f, cap)
            val tr = (if (hasCustomCorners) cornerRadii!![1] else r).coerceIn(0f, cap)
            val bl = (if (hasCustomCorners) cornerRadii!![2] else r).coerceIn(0f, cap)
            val br = (if (hasCustomCorners) cornerRadii!![3] else r).coerceIn(0f, cap)
            path.moveTo(rect.left + tl, rect.top)
            path.lineTo(rect.right - tr, rect.top)
            path.lineTo(rect.right, rect.top + tr)
            path.lineTo(rect.right, rect.bottom - br)
            path.lineTo(rect.right - br, rect.bottom)
            path.lineTo(rect.left + bl, rect.bottom)
            path.lineTo(rect.left, rect.bottom - bl)
            path.lineTo(rect.left, rect.top + tl)
            path.close()
        }
        SkinShape.SQUIRCLE -> {
            // суперэллипс |x|^4 + |y|^4 = 1, растянутый по клавише
            val cx = rect.center.x
            val cy = rect.center.y
            val a = rect.width / 2f
            val b = rect.height / 2f
            val n = 48
            for (i in 0 until n) {
                val t = i * 2.0 * PI / n
                val ct = cos(t)
                val st = sin(t)
                val x = cx + a * (abs(ct).pow(0.5) * if (ct < 0) -1 else 1).toFloat()
                val y = cy + b * (abs(st).pow(0.5) * if (st < 0) -1 else 1).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
        SkinShape.WAVY -> {
            val spec = wavySpec ?: WavySpec(ShapeProfile.SINE, 10, 0.06f)
            val tmp = buildWavyPath(spec, 0f, 0f, 1f)
            val m = AndroidMatrix()
            m.setScale(rect.width / 2f, rect.height / 2f)
            m.postTranslate(rect.center.x, rect.center.y)
            val ap = tmp.asAndroidPath()
            ap.transform(m)
            path.addPath(ap.asComposePath())
        }
    }
}

// The blur is a silhouette, not a fully colored/key-positioned image. Cache by geometry
// so a gyro update can translate it without re-rasterizing any of the key shadows.
private data class SkinShadowSilhouette(
    val size: Size,
    val shape: SkinShape,
    val radius: Float,
    val corners: List<Float>?,
    val wavy: WavySpec?
)

private sealed interface SkinShadowCacheKey
private data class SkinShadowMaskKey(val silhouette: SkinShadowSilhouette, val blur: Float) : SkinShadowCacheKey
private data class SkinRestShadowKey(
    val silhouette: SkinShadowSilhouette,
    val material: SkinMaterial,
    val density: Float,
    val shadowPx: Float,
    val offsetX: Float?,
    val offsetY: Float?,
    val shadowColor: Color,
    val lightColor: Color,
    val glow: Color?
) : SkinShadowCacheKey
private data class SkinShadowMask(val bitmap: android.graphics.Bitmap, val pad: Int)

private object SkinShadowMasks {
    private const val BUDGET_BYTES = 4 * 1024 * 1024
    private val cache = object : android.util.LruCache<SkinShadowCacheKey, SkinShadowMask>(BUDGET_BYTES) {
        override fun sizeOf(key: SkinShadowCacheKey, value: SkinShadowMask) = value.bitmap.allocationByteCount
    }

    fun get(s: SkinShadowSilhouette, blur: Float): SkinShadowMask? {
        if (blur <= 0.5f) return null
        val key = SkinShadowMaskKey(s, blur)
        cache.get(key)?.let { return it }
        val pad = kotlin.math.ceil(blur * 2.5f + 2f).toInt()
        val w = kotlin.math.ceil(s.size.width).toInt() + 2 * pad
        val h = kotlin.math.ceil(s.size.height).toInt() + 2 * pad
        val bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ALPHA_8)
        bitmap.density = android.graphics.Bitmap.DENSITY_NONE
        val path = Path()
        buildKeyPath(path, s.shape, Rect(Offset.Zero, s.size), s.radius, s.corners?.toFloatArray(), s.wavy)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.translate(pad.toFloat(), pad.toFloat())
        canvas.drawPath(path.asAndroidPath(), AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            maskFilter = android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL)
        })
        return SkinShadowMask(bitmap, pad).also { cache.put(key, it) }
    }

    fun rest(
        key: SkinRestShadowKey,
        extent: Float,
        draw: (android.graphics.Canvas, android.graphics.Path) -> Unit
    ): SkinShadowMask {
        cache.get(key)?.let { return it }
        val s = key.silhouette
        val pad = kotlin.math.ceil(extent + 2f).toInt()
        val w = kotlin.math.ceil(s.size.width).toInt() + 2 * pad
        val h = kotlin.math.ceil(s.size.height).toInt() + 2 * pad
        val bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.density = android.graphics.Bitmap.DENSITY_NONE
        val path = Path()
        buildKeyPath(path, s.shape, Rect(Offset.Zero, s.size), s.radius, s.corners?.toFloatArray(), s.wavy)
        val nativePath = path.asAndroidPath()
        val canvas = android.graphics.Canvas(bitmap)
        canvas.translate(pad.toFloat(), pad.toFloat())
        canvas.clipOutPath(nativePath)
        draw(canvas, nativePath)
        return SkinShadowMask(bitmap, pad).also { cache.put(key, it) }
    }
}

private enum class SkinShadowPass { PRIMARY, CONTACT, GLOW }

private fun DrawScope.drawSkinKeyShadows(
    st: KeyStyle,
    rect: Rect,
    restR: Float,
    pressR: Float,
    p: Float,
    c: SkinKeyCache,
    material: SkinMaterial,
    shadow: Float,
    shadowColor: Color,
    lightColor: Color,
    wavySpec: WavySpec?
) {
    val hasShadow = shadow > 0f && shadowColor.alpha > 0.01f
    val hasNeumorph = material == SkinMaterial.NEUMORPH && shadow > 0f
    val glow = st.glow
    if (!hasShadow && !hasNeumorph && (glow == null || glow.alpha <= 0.01f)) return
    val shadowPx = shadow.dp.toPx()
    val glowPx = if (material == SkinMaterial.OUTLINE) 14.dp.toPx() else 12.dp.toPx()
    val tilt = if (shadow > 0f) ModSensors.shadowOffset * density else Offset.Zero
    val minSide = min(rect.width, rect.height)
    val shape = st.shape ?: SkinShape.ROUNDED
    val needsRadius = shape == SkinShape.ROUNDED || shape == SkinShape.CUT
    fun silhouette(progress: Float): SkinShadowSilhouette {
        val radius = if (needsRadius) skinKeyRadius(st, minSide, restR, pressR, progress, density) else 0f
        val corners = if (needsRadius) skinCornerRadii(st, minSide, radius, progress, density)?.toList() else null
        return SkinShadowSilhouette(rect.size, shape, radius, corners, wavySpec)
    }
    fun blur(pass: SkinShadowPass, progress: Float): Float = when (pass) {
        SkinShadowPass.GLOW -> glowPx
        SkinShadowPass.CONTACT -> shadowPx * (1f - 0.75f * progress) * 0.42f
        SkinShadowPass.PRIMARY ->
            shadowPx * (1f - (if (hasNeumorph) 0.75f else 0.5f) * progress)
    }

    // Interpolate five reusable blur/shape samples; offsets and opacity remain continuous.
    val idle = tilt == Offset.Zero && p < 0.01f
    val progress = if (idle) 0f else p.coerceIn(0f, 1f)
    val step = (progress * 4f).toInt()
    val low = step * 0.25f
    val mix = progress * 4f - step
    val high = min(1f, low + 0.25f)
    val lowShape = silhouette(low)
    val highShape = if (mix > 0f) silhouette(high) else lowShape
    fun drawLayers(layer: (SkinShadowPass, Float, Float, Color) -> Unit) {
        val release = 1f - progress
        if (hasNeumorph && release > 0.02f) {
            val x = (st.shadowX ?: st.shadowY ?: shadow * 0.46f).dp.toPx() * release
            val y = (st.shadowY ?: shadow * 0.46f).dp.toPx() * release
            layer(SkinShadowPass.PRIMARY, x + tilt.x, y + tilt.y, shadowColor.copy(alpha = shadowColor.alpha * release))
            layer(SkinShadowPass.PRIMARY, -x - tilt.x, -y - tilt.y, lightColor.copy(alpha = lightColor.alpha * release))
            val contactX = x * 0.45f + tilt.x * 0.5f
            val contactY = y * 0.45f + tilt.y * 0.5f
            layer(SkinShadowPass.CONTACT, contactX, contactY, shadowColor.copy(alpha = shadowColor.alpha * 0.50f * release))
            layer(SkinShadowPass.CONTACT, -contactX, -contactY, lightColor.copy(alpha = lightColor.alpha * 0.60f * release))
        } else if (hasShadow && !hasNeumorph) {
            val x = (st.shadowX ?: 0f).dp.toPx() * (1f - 0.7f * progress) + tilt.x
            val y = (st.shadowY ?: shadow * 0.45f).dp.toPx() * (1f - 0.7f * progress) + tilt.y
            layer(SkinShadowPass.PRIMARY, x, y, shadowColor)
        }
        if (glow != null) {
            val start = if (material == SkinMaterial.OUTLINE) 0.68f else 0.55f
            layer(SkinShadowPass.GLOW, 0f, 0f, glow.copy(alpha = glow.alpha * (start + (1f - start) * progress)))
        }
    }

    if (idle) {
        // Keep the idle path at one draw call, including four-layer neumorphic themes.
        val offset = max(abs(st.shadowX ?: 0f), abs(st.shadowY ?: shadow * 0.46f)).dp.toPx()
        val extent = max(shadowPx * 2.5f + offset, if (glow != null) glowPx * 2.5f else 0f)
        val key = SkinRestShadowKey(lowShape, material, density, shadowPx, st.shadowX, st.shadowY, shadowColor, lightColor, glow)
        val rest = SkinShadowMasks.rest(key, extent) { nc, path ->
            val maskPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.BLACK }
            drawLayers { pass, dx, dy, color ->
                val radius = blur(pass, 0f)
                if (radius > 0.5f && color.alpha > 0.01f) {
                    maskPaint.setShadowLayer(radius, dx, dy, color.toArgb())
                    nc.drawPath(path, maskPaint)
                }
            }
        }
        drawIntoCanvas { it.nativeCanvas.drawBitmap(rest.bitmap, rect.left - rest.pad, rect.top - rest.pad, null) }
        return
    }

    val paint = c.shadowPaint
    drawIntoCanvas { canvas ->
        val nc = canvas.nativeCanvas
        val saved = nc.save()
        try {
            nc.clipOutPath(c.path.asAndroidPath())
            fun layer(pass: SkinShadowPass, dx: Float, dy: Float, color: Color) {
                if (color.alpha <= 0.01f) return
                fun bitmap(s: SkinShadowSilhouette, radius: Float, alpha: Float) {
                    if (alpha <= 0f) return
                    val mask = SkinShadowMasks.get(s, radius) ?: return
                    paint.color = color.copy(alpha = color.alpha * alpha).toArgb()
                    nc.drawBitmap(mask.bitmap, rect.left + dx - mask.pad, rect.top + dy - mask.pad, paint)
                }
                val lowBlur = blur(pass, low)
                val highBlur = blur(pass, high)
                if (mix == 0f || (lowShape == highShape && lowBlur == highBlur)) {
                    bitmap(lowShape, lowBlur, 1f)
                } else {
                    bitmap(lowShape, lowBlur, 1f - mix)
                    bitmap(highShape, highBlur, mix)
                }
            }

            drawLayers(::layer)
        } finally {
            nc.restoreToCount(saved)
        }
    }
}

/**
 * Клавиша в стиле плагина. p — прогресс нажатия 0..1, restR/pressR — скругление по умолчанию,
 * keyPos — положение клавиши относительно фона клавиатуры (для стекла).
 */
/** Что рисовать: тени и свечение (вне клавиши) и/или саму клавишу — их можно разнести по разным слоям. */
internal const val SKIN_SHADOW = 1
internal const val SKIN_BODY = 2
internal const val SKIN_ALL = 3

internal fun glassOutline(background: Color): Color =
    if (background.luminance() < 0.45f) Color(0x6BFFFFFF) else Color(0x70333F55)

internal fun skinKeyRect(size: Size, style: KeyStyle, density: Float): Rect {
    val ix = (style.insetX ?: style.inset ?: 0f) * density
    val iy = (style.insetY ?: style.inset ?: 0f) * density
    return Rect(ix, iy, size.width - ix, size.height - iy)
}

internal fun skinKeyRadius(st: KeyStyle, minSide: Float, rest: Float, peak: Float, press: Float, density: Float): Float {
    val cap = minSide * 0.5f
    val r0 = st.radius?.let { (it * density).coerceAtMost(cap) } ?: rest
    val r1 = st.pressedRadius?.let { (it * density).coerceAtMost(cap) } ?: if (st.radius != null) r0 else peak
    return lerpF(r0, r1, press).coerceIn(0f, cap)
}

internal fun skinCornerRadii(st: KeyStyle, minSide: Float, baseR: Float, press: Float, density: Float): FloatArray? {
    if (st.radiusTL == null && st.radiusTR == null && st.radiusBL == null && st.radiusBR == null) return null
    val cap = minSide / 2f
    val r1 = st.pressedRadius?.let { (it * density).coerceAtMost(cap) }
    fun corner(c: Float?): Float {
        val r0 = c?.let { (it * density).coerceAtMost(cap) } ?: baseR
        return (if (r1 != null) lerpF(r0, r1, press) else r0).coerceIn(0f, cap)
    }
    return floatArrayOf(corner(st.radiusTL), corner(st.radiusTR), corner(st.radiusBL), corner(st.radiusBR))
}

internal fun skinWavySpec(st: KeyStyle): WavySpec {
    val preset = st.shapePreset?.let { id ->
        ExpressiveShapePreset.entries.firstOrNull { it.id.equals(id, ignoreCase = true) || it.name.equals(id, ignoreCase = true) }
    }
    return if (preset != null) {
        WavySpec(
            profile = preset.profile,
            waves = st.waveCount ?: preset.defaultWaves,
            amplitude = st.waveAmplitude ?: (preset.defaultAmplitude / 100f),
            preset = preset
        )
    } else {
        WavySpec(
            profile = ShapeProfile.SINE,
            waves = st.waveCount ?: 10,
            amplitude = st.waveAmplitude ?: 0.06f
        )
    }
}

private fun DrawScope.drawCustomInnerShadow(c: SkinKeyCache, rect: Rect, color: Color) {
    if (color.alpha <= 0.01f) return
    clipPath(c.path) {
        val h = min(rect.height * 0.35f, 6.dp.toPx())
        drawRect(
            c.brush(Triple("insh_custom_top", rect, color)) {
                Brush.verticalGradient(
                    0f to color,
                    1f to Color.Transparent,
                    startY = rect.top,
                    endY = rect.top + h
                )
            },
            rect.topLeft, Size(rect.width, h)
        )
        drawPath(c.path, color.copy(alpha = color.alpha * 0.65f), style = Stroke(2.dp.toPx()))
    }
}

internal fun DrawScope.drawSkinKey(
    st: KeyStyle,
    base: KeyColors,
    p: Float,
    restR: Float,
    pressR: Float,
    c: SkinKeyCache,
    backdrop: Backdrop?,
    part: Int = SKIN_ALL,
    canvasDark: Boolean = base.bg.alpha < 0.05f || base.bg.luminance() < 0.4f,
    userOutline: Color? = null,
    mergeStrength: Float = 0f,
    wavySpecOverride: WavySpec? = null,
    keyPos: () -> Offset?
) {
    val rect = skinKeyRect(size, st, density)
    if (rect.width <= 1f || rect.height <= 1f) return
    val m = min(rect.width, rect.height)
    val material = st.material ?: SkinMaterial.SOLID
    val r = skinKeyRadius(st, m, restR, pressR, p, density)
    val cornerRadii = skinCornerRadii(st, m, r, p, density)
    val wavySpec = if (st.shape == SkinShape.WAVY) (wavySpecOverride ?: skinWavySpec(st)) else null
    buildKeyPath(c.path, st.shape ?: SkinShape.ROUNDED, rect, r, cornerRadii, wavySpec)
    val fill = st.fill ?: SkinFill.Solid(base.bg)
    val pressed = st.pressedFill ?: SkinFill.Solid(base.activeBg)
    val dark = canvasDark

    // тень: нажатая клавиша «прижимается» к фону; у неоморфизма внешние двойные тени плавно уходят в ноль,
    // уступая место внутренним (вдавливание); свечение у контура горит всегда, у остальных — при нажатии
    val shadow = st.shadow ?: if (material == SkinMaterial.NEUMORPH) 5f else 0f
    val shadowColor = st.shadowColor ?: if (material == SkinMaterial.NEUMORPH) {
        if (dark) Color(0xD915181F) else Color(0x8FB2B9C5)
    } else Color.Black.copy(alpha = 0.3f)
    val lightColor = if (dark) Color(0x9E4A5366) else Color(0xE8FFFFFF)
    if ((part and SKIN_SHADOW) != 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        drawSkinKeyShadows(st, rect, restR, pressR, p, c, material, shadow, shadowColor, lightColor, wavySpec)
    }

    if ((part and SKIN_BODY) == 0) return
    val keyAlpha = (st.opacity ?: 1f).coerceIn(0f, 1f)
    when (material) {
        SkinMaterial.SOLID, SkinMaterial.NEUMORPH -> {
            drawPath(c.path, c.fill(fill, rect), alpha = keyAlpha)
            if (p > 0.001f) drawPath(c.path, c.fill(pressed, rect), alpha = p * keyAlpha)
            st.innerShadow?.let { drawCustomInnerShadow(c, rect, it) }
            if (material == SkinMaterial.NEUMORPH) {
                // настоящие внутренние двойные тени при нажатии: клавиша физически вдавливается в поверхность
                if (p > 0.02f) {
                    val insetOff = (st.shadowY ?: shadow * 0.46f).coerceIn(1.5f, 4f)
                    val insetBlur = (shadow * 0.85f).coerceIn(2.5f, 8f)
                    drawNeumorphInset(c, rect, r, insetOff, insetBlur, p, dark, shadowColor, lightColor, c.path)
                }
                if (st.borderWidth == null && st.border == null) {
                    // деликатный внутренний световой скос (top-left блик → bottom-right полутень), исчезает при вдавливании
                    val restAlpha = (1f - p).coerceIn(0f, 1f) * keyAlpha
                    if (restAlpha > 0.02f) {
                        clipPath(c.path) {
                            val edgeLight = st.bevelLight ?: if (dark) Color(0xFF5C667B).copy(alpha = 0.36f) else Color.White.copy(alpha = 0.78f)
                            val edgeDark = st.bevelDark ?: if (dark) Color(0xFF0E1117).copy(alpha = 0.44f) else Color(0xFF9EA8B8).copy(alpha = 0.32f)
                            val edge = c.brush(listOf("nedge", rect, dark, edgeLight, edgeDark)) {
                                Brush.linearGradient(
                                    0f to edgeLight,
                                    0.48f to Color.Transparent,
                                    1f to edgeDark,
                                    start = rect.topLeft,
                                    end = rect.bottomRight
                                )
                            }
                            val edgeStroke = (1.4f * (st.bevel ?: 1f).coerceIn(0.5f, 6f)).dp.toPx()
                            drawPath(c.path, edge, alpha = restAlpha, style = Stroke(edgeStroke))
                        }
                    }
                }
            }
        }
        SkinMaterial.OUTLINE, SkinMaterial.NONE -> {
            st.fill?.let { drawPath(c.path, c.fill(it, rect), alpha = keyAlpha) }
            if (p > 0.001f) {
                val pa = when {
                    material == SkinMaterial.NONE -> p * 0.6f
                    st.pressedFill != null -> p
                    else -> p * 0.4f
                } * keyAlpha
                drawPath(c.path, c.fill(pressed, rect), alpha = pa)
            }
            if (material == SkinMaterial.OUTLINE) {
                st.innerShadow?.let { drawCustomInnerShadow(c, rect, it) }
            }
        }
        SkinMaterial.GLASS -> {
            val g0 = st.glass ?: GlassSpec()
            val g = if (keyAlpha < 0.999f) g0.copy(opacity = g0.opacity * keyAlpha) else g0
            val edgeFade = 1f - 0.55f * mergeStrength
            drawGlass(st, if (mergeStrength > 0f) g.copy(rim = g.rim * edgeFade, highlight = g.highlight * edgeFade) else g,
                pressed, p, rect, r, c, backdrop, keyPos, dark)
            st.innerShadow?.let { drawCustomInnerShadow(c, rect, it) }
        }
        SkinMaterial.BEVEL -> if (r < 0.5f && cornerRadii == null) {
            // пиксельная кнопка рисуется по целым пикселям сама, вместе с рамкой
            drawPixelBevel(st, fill, pressed, p, rect, c)
            st.innerShadow?.let { drawCustomInnerShadow(c, rect, it) }
            if (userOutline != null && st.border == null) {
                drawRect(userOutline, rect.topLeft, rect.size, style = Stroke(1.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round))
            }
            return
        } else {
            drawBevel(st, fill, pressed, p, rect, c)
            st.innerShadow?.let { drawCustomInnerShadow(c, rect, it) }
        }
    }

    val bw = st.borderWidth ?: if (material == SkinMaterial.OUTLINE) 1.5f else if (st.border != null) 1f else 0f
    val borderExplicitlyZero = st.borderWidth != null && st.borderWidth <= 0.001f
    if (bw > 0.001f) {
        val brush = c.fill(st.border ?: SkinFill.Solid(base.fg.copy(alpha = 0.55f)), rect)
        val w = bw.dp.toPx()
        val stroke = when (st.borderStyle) {
            // точки: штрих нулевой длины с круглым концом — ровный пунктир из точек, как в дизайне Nothing
            BorderStyle.DOTS -> Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, w * 2.4f)))
            BorderStyle.DASHED -> Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 3f, w * 2f)))
            else -> Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
        }
        drawPath(c.path, brush, alpha = 1f - 0.55f * mergeStrength, style = stroke)
    } else if (userOutline != null && !borderExplicitlyZero) {
        drawPath(
            c.path,
            userOutline,
            alpha = 1f - 0.55f * mergeStrength,
            style = Stroke(1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

/**
 * Прямоугольная пиксельная кнопка (Minecraft): всё выровнено по целым пикселям экрана и рисуется прямоугольниками,
 * без сглаживания краёв. Раньше текстура обрезалась сглаженным контуром со сдвигом на полпикселя — по краю
 * каждой клавиши шла размытая светлая линия, а поверх лежала толстая обводка: текстура выглядела наклейкой.
 */
private fun DrawScope.drawPixelBevel(st: KeyStyle, fill: SkinFill, pressed: SkinFill, p: Float, rect0: Rect, c: SkinKeyCache) {
    val rect = Rect(rect0.left.roundToInt().toFloat(), rect0.top.roundToInt().toFloat(), rect0.right.roundToInt().toFloat(), rect0.bottom.roundToInt().toFloat())
    if (rect.width < 2f || rect.height < 2f) return
    drawRect(c.fill(fill, rect), rect.topLeft, rect.size)
    if (p > 0.001f) drawRect(c.fill(pressed, rect), rect.topLeft, rect.size, alpha = p)
    // рамка (если в теме задана) — по внешнему краю, целым числом пикселей
    val bw = st.borderWidth ?: if (st.border != null) 1f else 0f
    var inner = rect
    if (bw > 0f && st.border != null) {
        val w = max(1f, (bw.dp.toPx()).roundToInt().toFloat())
        val brush = c.fill(st.border, rect)
        drawRect(brush, rect.topLeft, Size(rect.width, w))
        drawRect(brush, Offset(rect.left, rect.bottom - w), Size(rect.width, w))
        drawRect(brush, Offset(rect.left, rect.top + w), Size(w, rect.height - 2 * w))
        drawRect(brush, Offset(rect.right - w, rect.top + w), Size(w, rect.height - 2 * w))
        inner = Rect(rect.left + w, rect.top + w, rect.right - w, rect.bottom - w)
    }
    val b = max(1f, ((st.bevel ?: 2.5f).dp.toPx()).roundToInt().toFloat())
    if (inner.width <= 2 * b || inner.height <= 2 * b) return
    // нажатая кнопка «вдавлена»: свет и тень меняются местами
    val inverted = p > 0.5f
    val light = st.bevelLight ?: Color.White.copy(alpha = 0.38f)
    val shade = st.bevelDark ?: Color.Black.copy(alpha = 0.34f)
    val tl = if (inverted) shade else light
    val br = if (inverted) light else shade
    drawRect(tl, inner.topLeft, Size(inner.width - b, b))
    drawRect(tl, Offset(inner.left, inner.top + b), Size(b, inner.height - 2 * b))
    drawRect(br, Offset(inner.left, inner.bottom - b), Size(inner.width, b))
    drawRect(br, Offset(inner.right - b, inner.top), Size(b, inner.height - b))
}

/** Объёмная кнопка из пикселей: светлая кромка сверху и слева, тёмная снизу и справа; при нажатии — наоборот. */
private fun DrawScope.drawBevel(st: KeyStyle, fill: SkinFill, pressed: SkinFill, p: Float, rect: Rect, c: SkinKeyCache) {
    drawPath(c.path, c.fill(fill, rect))
    if (p > 0.001f) drawPath(c.path, c.fill(pressed, rect), alpha = p)
    val b = (st.bevel ?: 2.5f).dp.toPx()
    val light = st.bevelLight ?: Color.White.copy(alpha = 0.42f)
    val dark = st.bevelDark ?: Color.Black.copy(alpha = 0.38f)
    // нажатая кнопка «вдавлена»: свет и тень меняются местами
    val inverted = p > 0.5f
    val tl = if (inverted) dark else light
    val br = if (inverted) light else dark
    clipPath(c.path) {
        drawRect(tl, rect.topLeft, Size(rect.width, b))
        drawRect(tl, rect.topLeft, Size(b, rect.height))
        drawRect(br, Offset(rect.left, rect.bottom - b), Size(rect.width, b))
        drawRect(br, Offset(rect.right - b, rect.top), Size(b, rect.height))
    }
}

private fun DrawScope.drawGlass(
    st: KeyStyle,
    g: GlassSpec,
    pressed: SkinFill,
    p: Float,
    rect: Rect,
    r: Float,
    c: SkinKeyCache,
    backdrop: Backdrop?,
    keyPos: () -> Offset?,
    dark: Boolean
) {
    if (g.opacity >= 0.99f) return drawGlassBody(st, g, pressed, p, rect, r, c, backdrop, keyPos, dark)
    // клавиша целиком полупрозрачная: рисуем в слой и накладываем с нужной непрозрачностью
    val paint = Paint().apply { alpha = g.opacity.coerceIn(0f, 1f) }
    drawIntoCanvas { cv ->
        cv.saveLayer(rect.inflate(4f), paint)
        drawGlassBody(st, g, pressed, p, rect, r, c, backdrop, keyPos, dark)
        cv.restore()
    }
}

private fun DrawScope.drawGlassBody(
    st: KeyStyle,
    g: GlassSpec,
    pressed: SkinFill,
    p: Float,
    rect: Rect,
    r: Float,
    c: SkinKeyCache,
    backdrop: Backdrop?,
    keyPos: () -> Offset?,
    dark: Boolean
) {
    val bmp = backdrop?.bitmap
    val pos = if (bmp != null) keyPos() else null
    if (bmp != null && pos != null) {
        val s = backdrop.scale
        val zoom = 1f + 0.1f * g.refraction + 0.04f * p // линза чуть сильнее под пальцем
        if (Build.VERSION.SDK_INT >= 33 && g.liquid > 0.01f && LiquidShader.draw(this, c, bmp, s, pos, rect, r, zoom, g, p, dark, backdrop.overWindowBlur)) {
            // нарисовано жидким стеклом
        } else if (Build.VERSION.SDK_INT >= 33 && g.refraction > 0.01f) {
            GlassShader.draw(this, c, bmp, s, pos, rect, r, zoom, g)
        } else {
            val sw = (rect.width * s / zoom).coerceIn(1f, bmp.width.toFloat())
            val sh = (rect.height * s / zoom).coerceIn(1f, bmp.height.toFloat())
            val sx = ((pos.x + rect.center.x) * s - sw / 2f).coerceIn(0f, bmp.width - sw)
            val sy = ((pos.y + rect.center.y) * s - sh / 2f).coerceIn(0f, bmp.height - sh)
            clipPath(c.path) {
                drawImage(
                    bmp, IntOffset(sx.roundToInt(), sy.roundToInt()),
                    IntSize(sw.roundToInt().coerceIn(1, bmp.width - sx.roundToInt()), sh.roundToInt().coerceIn(1, bmp.height - sy.roundToInt())),
                    IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                    IntSize(rect.width.roundToInt(), rect.height.roundToInt()),
                    filterQuality = FilterQuality.Low
                )
            }
        }
    }
    // тонировка
    val fill = st.fill
    val tint = g.tint
    if (fill != null) {
        drawPath(c.path, c.fill(fill, rect))
        if (tint != null && (g.specified and GlassSpec.BIT_TINT) != 0) {
            drawPath(c.path, tint)
        }
    } else {
        drawPath(c.path, tint ?: Color.White.copy(alpha = if (dark) 0.14f else 0.72f))
    }
    // мягкая матовая дымка (Frosted), работает и в обычном стекле, и в Liquid Glass
    val frost = if (g.legacyRim && bmp == null) max(g.frost, 0.35f) else g.frost
    if (frost > 0.01f) {
        drawPath(c.path, c.brush(Triple("frost", rect, frost to dark)) {
            if (dark) {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = (0.34f * frost).coerceAtMost(0.55f)),
                    0.55f to Color(0xFFE6ECF5).copy(alpha = (0.24f * frost).coerceAtMost(0.40f)),
                    1f to Color.White.copy(alpha = (0.18f * frost).coerceAtMost(0.32f)),
                    startY = rect.top, endY = rect.bottom
                )
            } else {
                // на светлой теме лёгкий прохладный матовый сатин виден даже поверх светлой тонировки
                Brush.verticalGradient(
                    0f to Color(0xFFEAF0FA).copy(alpha = (0.48f * frost).coerceAtMost(0.62f)),
                    0.5f to Color(0xFFD8E1F0).copy(alpha = (0.34f * frost).coerceAtMost(0.46f)),
                    1f to Color(0xFFE4EBF7).copy(alpha = (0.40f * frost).coerceAtMost(0.54f)),
                    startY = rect.top, endY = rect.bottom
                )
            }
        })
        drawPath(c.path, PatternTiles.grain, alpha = (frost * if (dark) 0.42f else 0.52f).coerceAtMost(0.65f))
    }
    if (g.grain > 0.01f) drawPath(c.path, PatternTiles.grain, alpha = (g.grain * if (g.legacyRim) (if (dark) 0.7f else 0.9f) else (if (dark) 0.5f else 0.65f)).coerceAtMost(1f))
    // лёгкая линзовая кромка — только если пользователь явно выкрутил преломление выше базового
    val lens = if (g.legacyRim) g.refraction else ((g.refraction - 0.15f) / 0.85f).coerceIn(0f, 1f)
    if (lens > 0.02f) clipPath(c.path) {
        val w = min(rect.width, rect.height) * (if (g.legacyRim) 0.6f else 0.22f) * lens
        val brush = c.brush(Triple("lens", rect, lens to dark)) {
            if (g.legacyRim) Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.55f * lens), Color.Transparent, Color.Black.copy(alpha = (if (dark) 0.4f else 0.25f) * lens)),
                rect.topLeft, rect.bottomRight
            ) else Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.24f * lens), Color.Transparent, Color.Black.copy(alpha = (if (dark) 0.22f else 0.10f) * lens)),
                startY = rect.top, endY = rect.bottom
            )
        }
        if (g.legacyRim) for (i in 1..3) drawPath(c.path, brush, alpha = 0.4f, style = Stroke(w * i / 3f))
        else drawPath(c.path, brush, style = Stroke(w))
    }
    if (p > 0.001f) drawPath(c.path, c.fill(pressed, rect), alpha = (if (g.legacyRim) 0.55f else 0.72f) * p)
    // мягкий блик под пальцем при нажатии
    val t = c.touch
    if (p > 0.01f && t != null) {
        val rad = max(rect.width, rect.height) * 0.75f
        drawPath(
            c.path,
            Brush.radialGradient(listOf(Color.White.copy(alpha = (if (dark) 0.18f else 0.32f) * p), Color.Transparent), t, rad)
        )
    }

    if (g.legacyRim) {
        drawClassicGlassEdges(c, rect, g.highlight, g.rim, dark)
        return
    }
    // Контактная кромка рисуется только если контур не выключен явно в 0 и ободок активен
    val explicitNoBorder = st.borderWidth != null && st.borderWidth <= 0.001f
    val rim = g.rim
    if (!explicitNoBorder && rim > 0.01f) {
        val contrastA = (if (dark) 0.16f else 0.24f) * rim.coerceIn(0f, 1f)
        val contrast = if (dark) Color.White.copy(alpha = contrastA) else Color(0xFF23324A).copy(alpha = contrastA)
        clipPath(c.path) { drawPath(c.path, contrast, style = Stroke(1.3.dp.toPx())) }
    }
    // внутренний блик сверху — фирменная толщина стекла Liquid Glass
    val hl = g.highlight
    if (hl > 0.01f) {
        val rr = if (st.shape == SkinShape.PILL) min(rect.width, rect.height) / 2f else r
        drawGlassInnerTopShadow(c, rect, rr, hl, dark)
    }
    // оптический светлый ободок внутри контура
    if (rim > 0.01f) {
        drawGlassRim(c, rect, rim, dark, c.path)
    }
}

private fun DrawScope.drawClassicGlassEdges(c: SkinKeyCache, rect: Rect, hl: Float, rim: Float, dark: Boolean) {
    if (hl > 0f) {
        drawPath(c.path, c.brush(Triple("classicHl", rect, hl)) {
            Brush.verticalGradient(0f to Color.White.copy(alpha = 0.38f * hl), 0.42f to Color.Transparent,
                0.85f to Color.Transparent, 1f to Color.White.copy(alpha = 0.12f * hl), startY = rect.top, endY = rect.bottom)
        })
        drawPath(c.path, c.brush(Triple("classicSpot", rect, hl)) {
            Brush.radialGradient(listOf(Color.White.copy(alpha = 0.2f * hl), Color.Transparent),
                Offset(rect.left + rect.width * 0.3f, rect.top + rect.height * 0.12f), rect.minDimension * 0.9f)
        })
    }
    if (!dark) drawPath(c.path, Color(0x211B2A4A), style = Stroke(1.dp.toPx()))
    if (rim > 0f) drawPath(c.path, c.brush(Triple("classicRim", rect, rim)) {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.9f * rim), Color.White.copy(alpha = 0.12f * rim),
            Color.White.copy(alpha = 0.02f), Color.White.copy(alpha = 0.5f * rim)), rect.topLeft, rect.bottomRight)
    }, style = Stroke(1.25.dp.toPx()))
}

/** Оптический светлый ободок внутри контура: яркий верх, заметные грани и мягкий отсвет снизу. */
internal fun DrawScope.drawGlassRim(
    c: SkinKeyCache,
    rect: Rect,
    rim: Float,
    dark: Boolean,
    path: Path = c.path
) {
    val s = rim.coerceIn(0f, 1.5f)
    clipPath(path) {
        if (!dark) {
            // тонкая контрастная подложка под светлый ободок на светлых темах, чтобы грань не сливалась с белым фоном
            drawPath(
                path,
                c.brush(Triple("rim_shadow", rect, s)) {
                    Brush.verticalGradient(
                        0f to Color(0xFF475B7A).copy(alpha = (0.28f * s).coerceAtMost(0.45f)),
                        0.5f to Color(0xFF33445E).copy(alpha = (0.14f * s).coerceAtMost(0.26f)),
                        1f to Color(0xFF1E2B40).copy(alpha = (0.22f * s).coerceAtMost(0.38f)),
                        startY = rect.top, endY = rect.bottom
                    )
                },
                style = Stroke(3.4.dp.toPx())
            )
        }
        drawPath(
            path,
            c.brush(Triple("rim", rect, s to dark)) {
                val topA = (if (dark) 0.78f else 0.96f) * s
                val midA = (if (dark) 0.24f else 0.36f) * s
                val botA = (if (dark) 0.42f else 0.62f) * s
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = topA.coerceAtMost(1f)),
                    0.42f to Color.White.copy(alpha = midA.coerceAtMost(1f)),
                    0.72f to Color.White.copy(alpha = (midA * 0.8f).coerceAtMost(1f)),
                    1f to Color.White.copy(alpha = botA.coerceAtMost(1f)),
                    startY = rect.top, endY = rect.bottom
                )
            },
            // обрезается по контуру — внутри остаётся ~1.1dp выразительной оптической грани
            style = Stroke(2.2.dp.toPx())
        )
    }
}

/** Внутренний блик сверху: выразительное отражение света на верхней грани стекла, заметное на светлом и тёмном. */
internal fun DrawScope.drawGlassInnerTopShadow(
    c: SkinKeyCache,
    rect: Rect,
    radius: Float,
    strength: Float,
    dark: Boolean,
    path: Path = c.path
) {
    val s = strength.coerceIn(0f, 1.4f)
    val alpha = (if (dark) 0.46f else 0.56f) * s
    val edgeAlpha = (if (dark) 0.30f else 0.42f) * s
    // Мягкий глянцевый перелив на верхней трети + деликатный контраст снизу на светлой теме
    clipPath(path) {
        val glossH = rect.height * 0.44f
        drawRect(
            c.brush(Triple("insh_gloss", rect, s to dark)) {
                if (dark) {
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = (0.34f * s).coerceAtMost(0.55f)),
                        0.45f to Color.White.copy(alpha = (0.12f * s).coerceAtMost(0.22f)),
                        1f to Color.Transparent,
                        startY = rect.top, endY = rect.top + glossH
                    )
                } else {
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = (0.68f * s).coerceAtMost(0.85f)),
                        0.38f to Color(0xFFF3F7FF).copy(alpha = (0.28f * s).coerceAtMost(0.40f)),
                        0.72f to Color(0xFF5A6D8A).copy(alpha = (0.09f * s).coerceAtMost(0.16f)),
                        1f to Color.Transparent,
                        startY = rect.top, endY = rect.top + rect.height * 0.70f
                    )
                }
            },
            rect.topLeft, Size(rect.width, if (dark) glossH else rect.height * 0.70f)
        )
    }
    if (Build.VERSION.SDK_INT >= 33 && GlassInnerShadowShader.draw(this, c, path, rect, radius, alpha, edgeAlpha)) return
    clipPath(path) {
        val h = min(rect.height * 0.36f, 7.dp.toPx())
        drawRect(
            c.brush(Triple("insh_top", rect, alpha)) {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = (alpha * 0.95f).coerceAtMost(1f)),
                    0.5f to Color.White.copy(alpha = alpha * 0.42f),
                    1f to Color.Transparent,
                    startY = rect.top, endY = rect.top + h
                )
            },
            rect.topLeft, Size(rect.width, h)
        )
    }
}

/** Точная SDF внутренняя белая тень сверху для Android 13+ (AGSL, без pow — безопасно на всех GPU). */
@RequiresApi(33)
internal object GlassInnerShadowShader {
    private const val SRC = """
uniform float2 origin;
uniform float2 size;
uniform float radius;
uniform float dy;
uniform float blur;
uniform float dScale;
uniform float alpha;
uniform float edgeAlpha;

float sdf(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fc) {
    float2 b = size * 0.5;
    float2 p = fc - origin - b;
    float d = sdf(p, b, radius);
    if (d > 0.5) return half4(0.0);
    float dSh = sdf(p - float2(0.0, dy), b, radius);
    float s = smoothstep(-blur, dy, dSh);
    float sCurve = mix(s, s * s, 0.35);
    float topBias = smoothstep(b.y * 0.25, -b.y, p.y);
    float glow = sCurve * (0.14 + 0.86 * topBias);
    float edge = (1.0 - smoothstep(0.0, 1.5 * dScale, -d)) * smoothstep(-b.y * 0.15, -b.y, p.y);
    float mask = 1.0 - smoothstep(-0.75, 0.5, d);
    float a = clamp((glow * alpha + edge * edgeAlpha) * mask, 0.0, 1.0);
    return half4(a, a, a, a);
}
"""

    fun draw(ds: DrawScope, c: SkinKeyCache, path: Path, rect: Rect, radius: Float, alpha: Float, edgeAlpha: Float): Boolean {
        val rs = (c.innerShadow as? RuntimeShader) ?: runCatching { RuntimeShader(SRC) }.getOrNull()?.also { c.innerShadow = it } ?: return false
        val d = ds.density
        rs.setFloatUniform("origin", rect.left, rect.top)
        rs.setFloatUniform("size", rect.width, rect.height)
        rs.setFloatUniform("radius", radius.coerceIn(0f, min(rect.width, rect.height) / 2f))
        rs.setFloatUniform("dy", 2.4f * d)
        rs.setFloatUniform("blur", 4.2f * d)
        rs.setFloatUniform("dScale", d)
        rs.setFloatUniform("alpha", alpha)
        rs.setFloatUniform("edgeAlpha", edgeAlpha)
        ds.drawPath(path, ShaderBrush(rs))
        return true
    }
}

/**
 * «Жидкое стекло» как на iPhone: линза гнёт и размазывает фон под клавишей, по краю идёт объёмная кромка
 * (блик сверху-слева, тёмная кайма снизу-справа), цвета чуть насыщеннее. Если окно само размывает приложение
 * (overWindowBlur), клавиша остаётся полупрозрачной, и размытое приложение видно сквозь неё.
 */
@RequiresApi(33)
internal object LiquidShader {
    private const val SRC = """
uniform shader img;
uniform float2 origin;
uniform float2 size;
uniform float radius;
uniform float refr;
uniform float disp;
uniform float smear;
uniform float alpha;
uniform float press;
uniform float amount;
uniform float night;
uniform float hl;
uniform float rim;

float sdf(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 tap(float2 p) { return img.eval(p); }

half4 main(float2 fc) {
    float2 b = size * 0.5;
    float2 p = fc - origin - b;
    float d = sdf(p, b, radius);
    float2 e = float2(1.0, 0.0);
    float2 n = float2(sdf(p + e.xy, b, radius) - sdf(p - e.xy, b, radius),
                      sdf(p + e.yx, b, radius) - sdf(p - e.yx, b, radius));
    n = n / max(length(n), 0.0001);
    float band = min(b.x, b.y);
    float t = clamp(1.0 + d / (band * 0.9), 0.0, 1.0);
    float lens = t * t * (3.0 - 2.0 * t);
    float2 off = -n * refr * lens;
    // размазывание: несколько выборок вокруг точки, у края шире
    float sr = smear * (0.6 + 0.8 * lens);
    float2 q = fc + off;
    half4 c = tap(q) * 0.28;
    c += tap(q + float2(sr, 0.0)) * 0.18;
    c += tap(q - float2(sr, 0.0)) * 0.18;
    c += tap(q + float2(0.0, sr)) * 0.18;
    c += tap(q - float2(0.0, sr)) * 0.18;
    if (disp > 0.0) {
        c.r = (tap(q + off * disp * 2.0).r + c.r) * 0.5;
        c.b = (tap(q - off * disp * 2.0).b + c.b) * 0.5;
    }
    float lum = dot(c.rgb, half3(0.299, 0.587, 0.114));
    c.rgb = mix(half3(lum), c.rgb, 1.0 + 0.35 * amount);
    float edge = smoothstep(-band * 0.55, 0.0, d);
    float2 light = normalize(float2(-0.55, -0.83));
    float facing = dot(-n, light);
    float spec = pow(clamp(facing, 0.0, 1.0), 2.5) * edge;
    float back = pow(clamp(-facing, 0.0, 1.0), 2.5) * edge;
    float rimLine = smoothstep(-2.4, -0.4, d) * (1.0 - smoothstep(-0.4, 0.8, d));
    half3 col = c.rgb;
    col += half3(1.0) * (spec * (0.65 + 0.25 * press) * amount * hl + rimLine * 0.42 * amount * rim);
    col += half3(1.0) * back * 0.18 * amount * hl;
    col *= 1.0 - 0.10 * edge * (1.0 - spec) * (0.5 + 0.5 * night);
    float a = clamp(alpha + edge * 0.24 * max(hl, rim) + spec * 0.28 * hl + rimLine * 0.30 * rim, 0.0, 1.0);
    return half4(col * a, a);
}
"""

    /** false — шейдер не удалось собрать, рисуем обычным стеклом. */
    fun draw(
        ds: DrawScope, c: SkinKeyCache, bmp: ImageBitmap, s: Float, pos: Offset, rect: Rect, r: Float,
        zoom: Float, g: GlassSpec, press: Float, dark: Boolean, overWindowBlur: Boolean
    ): Boolean {
        val rs = (c.liquid as? RuntimeShader) ?: runCatching { RuntimeShader(SRC) }.getOrNull()?.also { c.liquid = it } ?: return false
        if (c.bitmapFor !== bmp) {
            c.bitmapShader = BitmapShader(bmp.asAndroidBitmap(), AndroidShader.TileMode.CLAMP, AndroidShader.TileMode.CLAMP)
            c.bitmapFor = bmp
        }
        val bs = c.bitmapShader ?: return false
        c.matrix.reset()
        c.matrix.setScale(1f / s, 1f / s)
        c.matrix.postTranslate(-pos.x, -pos.y)
        c.matrix.postScale(zoom, zoom, rect.center.x, rect.center.y)
        bs.setLocalMatrix(c.matrix)
        val m = min(rect.width, rect.height)
        rs.setInputShader("img", bs)
        rs.setFloatUniform("origin", rect.left, rect.top)
        rs.setFloatUniform("size", rect.width, rect.height)
        rs.setFloatUniform("radius", r)
        rs.setFloatUniform("refr", g.refraction * m * 0.45f * (1f + 0.25f * press))
        rs.setFloatUniform("disp", g.dispersion * 0.5f)
        rs.setFloatUniform("smear", (1.5f + g.blur * 0.25f + g.frost * 7.5f) * ds.density)
        rs.setFloatUniform("alpha", if (overWindowBlur) 0.34f else 0.92f)
        rs.setFloatUniform("press", press)
        rs.setFloatUniform("amount", g.liquid)
        rs.setFloatUniform("night", if (dark) 1f else 0f)
        rs.setFloatUniform("hl", g.highlight.coerceIn(0f, 1.5f))
        rs.setFloatUniform("rim", g.rim.coerceIn(0f, 1.5f))
        ds.drawPath(c.path, ShaderBrush(rs))
        return true
    }
}

/** Настоящее преломление: края стекла «загибают» фон внутрь, с лёгкой радужной каймой. */
@RequiresApi(33)
internal object GlassShader {
    private const val SRC = """
uniform shader img;
uniform float2 origin;
uniform float2 size;
uniform float radius;
uniform float refr;
uniform float disp;

float sdf(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fc) {
    float2 b = size * 0.5;
    float2 p = fc - origin - b;
    float d = sdf(p, b, radius);
    float2 e = float2(1.0, 0.0);
    float2 n = float2(sdf(p + e.xy, b, radius) - sdf(p - e.xy, b, radius),
                      sdf(p + e.yx, b, radius) - sdf(p - e.yx, b, radius));
    n = n / max(length(n), 0.0001);
    float band = min(b.x, b.y);
    float t = clamp(1.0 + d / band, 0.0, 1.0);
    float2 off = -n * refr * t * t * t;
    half4 c = img.eval(fc + off);
    if (disp > 0.0) {
        c.r = img.eval(fc + off * (1.0 + disp)).r;
        c.b = img.eval(fc + off * (1.0 - disp)).b;
    }
    return half4(c.rgb, 1.0);
}
"""

    fun draw(ds: DrawScope, c: SkinKeyCache, bmp: ImageBitmap, s: Float, pos: Offset, rect: Rect, r: Float, zoom: Float, g: GlassSpec) {
        val rs = (c.runtime as? RuntimeShader) ?: runCatching { RuntimeShader(SRC) }.getOrNull()?.also { c.runtime = it } ?: return
        if (c.bitmapFor !== bmp) {
            c.bitmapShader = BitmapShader(bmp.asAndroidBitmap(), AndroidShader.TileMode.CLAMP, AndroidShader.TileMode.CLAMP)
            c.bitmapFor = bmp
        }
        val bs = c.bitmapShader ?: return
        c.matrix.reset()
        c.matrix.setScale(1f / s, 1f / s)         // пиксели подложки → координаты клавиатуры
        c.matrix.postTranslate(-pos.x, -pos.y)    // → координаты клавиши
        c.matrix.postScale(zoom, zoom, rect.center.x, rect.center.y)
        bs.setLocalMatrix(c.matrix)
        rs.setInputShader("img", bs)
        rs.setFloatUniform("origin", rect.left, rect.top)
        rs.setFloatUniform("size", rect.width, rect.height)
        rs.setFloatUniform("radius", r)
        rs.setFloatUniform("refr", g.refraction * min(rect.width, rect.height) * 0.38f)
        rs.setFloatUniform("disp", g.dispersion * 0.4f)
        ds.drawPath(c.path, ShaderBrush(rs))
    }
}

/** Фон стеклянных панелей и чипов, где подложку не видно: мягкая дымка и внутренняя белая тень сверху. */
internal fun DrawScope.drawGlassChip(rect: Rect, radius: Float, tint: Color?) {
    val rr = RoundRect(rect, CornerRadius(radius, radius))
    val path = Path().apply { addRoundRect(rr) }
    drawPath(path, tint ?: Color.White.copy(alpha = 0.22f))
    clipPath(path) {
        val h = min(rect.height * 0.45f, 6.dp.toPx())
        drawRect(
            Brush.verticalGradient(0f to Color.White.copy(alpha = 0.34f), 1f to Color.Transparent, startY = rect.top, endY = rect.top + h),
            rect.topLeft, Size(rect.width, h)
        )
    }
    drawPath(
        path,
        Brush.verticalGradient(0f to Color.White.copy(alpha = 0.36f), 0.5f to Color.White.copy(alpha = 0.06f), 1f to Color.White.copy(alpha = 0.12f), startY = rect.top, endY = rect.bottom),
        style = Stroke(0.75.dp.toPx())
    )
}

/**
 * Настоящие внутренние двойные тени неоморфизма (вдавленная клавиша или углублённый контейнер):
 * тёмная тень ложится вдоль верхнего-левого внутреннего края, мягкий свет — вдоль нижнего-правого.
 * На Android 13+ рисуется точным SDF-шейдером AGSL (плавно повторяет скруглённые углы).
 */
internal fun DrawScope.drawNeumorphInset(
    c: SkinKeyCache,
    rect: Rect,
    radius: Float,
    offDp: Float,
    blurDp: Float,
    strength: Float,
    dark: Boolean,
    darkColor: Color,
    lightColor: Color,
    path: Path = c.path
) {
    val s = strength.coerceIn(0f, 1f)
    if (s <= 0.01f || rect.width <= 2f || rect.height <= 2f) return
    val dCol = darkColor.copy(alpha = (darkColor.alpha * if (dark) 0.92f else 0.78f).coerceIn(0f, 1f))
    val lCol = lightColor.copy(alpha = (lightColor.alpha * if (dark) 0.78f else 0.88f).coerceIn(0f, 1f))
    if (Build.VERSION.SDK_INT >= 33 && NeumorphInsetShader.draw(this, c, path, rect, radius, offDp, blurDp, dCol, lCol, s)) {
        return
    }
    val span = (offDp + blurDp * 0.7f).dp.toPx()
    val hSpan = min(rect.height * 0.42f, span)
    val wSpan = min(rect.width * 0.42f, span)
    clipPath(path) {
        drawRect(
            Brush.verticalGradient(0f to dCol.copy(alpha = dCol.alpha * 0.65f * s), 1f to Color.Transparent, startY = rect.top, endY = rect.top + hSpan),
            rect.topLeft, Size(rect.width, hSpan)
        )
        drawRect(
            Brush.horizontalGradient(0f to dCol.copy(alpha = dCol.alpha * 0.55f * s), 1f to Color.Transparent, startX = rect.left, endX = rect.left + wSpan),
            rect.topLeft, Size(wSpan, rect.height)
        )
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, 1f to lCol.copy(alpha = lCol.alpha * 0.65f * s), startY = rect.bottom - hSpan, endY = rect.bottom),
            Offset(rect.left, rect.bottom - hSpan), Size(rect.width, hSpan)
        )
        drawRect(
            Brush.horizontalGradient(0f to Color.Transparent, 1f to lCol.copy(alpha = lCol.alpha * 0.55f * s), startX = rect.right - wSpan, endX = rect.right),
            Offset(rect.right - wSpan, rect.top), Size(wSpan, rect.height)
        )
        drawPath(
            path,
            Brush.linearGradient(
                0f to dCol.copy(alpha = dCol.alpha * 0.5f * s),
                0.5f to Color.Transparent,
                1f to lCol.copy(alpha = lCol.alpha * 0.6f * s),
                start = rect.topLeft, end = rect.bottomRight
            ),
            style = Stroke(1.5.dp.toPx())
        )
    }
}

@RequiresApi(33)
internal object NeumorphInsetShader {
    private const val SRC = """
uniform float2 origin;
uniform float2 size;
uniform float radius;
uniform float off;
uniform float blur;
uniform half4 darkCol;
uniform half4 lightCol;
uniform float strength;

float sdf(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fc) {
    float2 b = size * 0.5;
    float2 p = fc - origin - b;
    float d = sdf(p, b, radius);
    if (d > 0.5) return half4(0.0);
    float mask = 1.0 - smoothstep(-0.75, 0.5, d);
    float dDark = sdf(p - float2(off, off), b, radius);
    float sDark = smoothstep(-blur, off * 0.75, dDark);
    sDark = sDark * sDark;
    float dLight = sdf(p + float2(off, off), b, radius);
    float sLight = smoothstep(-blur, off * 0.75, dLight);
    sLight = sLight * sLight;
    float aD = clamp(sDark * darkCol.a * strength, 0.0, 1.0);
    float aL = clamp(sLight * lightCol.a * strength, 0.0, 1.0);
    half3 rgb = darkCol.rgb * aD * (1.0 - aL) + lightCol.rgb * aL;
    float a = clamp(aD + aL - aD * aL, 0.0, 1.0) * mask;
    return half4(rgb * mask, a);
}
"""

    fun draw(
        ds: DrawScope, c: SkinKeyCache, path: Path, rect: Rect, radius: Float,
        offDp: Float, blurDp: Float, darkCol: Color, lightCol: Color, strength: Float
    ): Boolean {
        val rs = (c.neumorphInset as? RuntimeShader) ?: runCatching { RuntimeShader(SRC) }.getOrNull()?.also { c.neumorphInset = it } ?: return false
        val d = ds.density
        rs.setFloatUniform("origin", rect.left, rect.top)
        rs.setFloatUniform("size", rect.width, rect.height)
        rs.setFloatUniform("radius", radius.coerceIn(0f, min(rect.width, rect.height) / 2f))
        rs.setFloatUniform("off", offDp * d)
        rs.setFloatUniform("blur", blurDp * d)
        rs.setFloatUniform("darkCol", darkCol.red, darkCol.green, darkCol.blue, darkCol.alpha)
        rs.setFloatUniform("lightCol", lightCol.red, lightCol.green, lightCol.blue, lightCol.alpha)
        rs.setFloatUniform("strength", strength)
        ds.drawPath(path, ShaderBrush(rs))
        return true
    }
}

/** Углублённый неоморфный жёлоб для панели инструментов и строки подсказок (чётко отличается от выпуклых кнопок). */
internal fun DrawScope.drawNeumorphChip(
    c: SkinKeyCache,
    rect: Rect,
    radius: Float,
    fill: SkinFill?,
    fallback: Color,
    shadowColor: Color?
) {
    val rr = RoundRect(rect, CornerRadius(radius, radius))
    c.path.reset()
    c.path.addRoundRect(rr)
    val base = fill?.primary ?: fallback
    val dark = base.luminance() < 0.4f
    drawPath(c.path, fill?.brush(rect) ?: SolidColor(fallback))
    val dCol = shadowColor ?: if (dark) Color(0xD915181F) else Color(0x88B2B9C5)
    val lCol = if (dark) Color(0x8C4A5366) else Color(0xE0FFFFFF)
    drawNeumorphInset(c, rect, radius, offDp = 2.0f, blurDp = 4.5f, strength = 0.85f, dark = dark, darkColor = dCol, lightColor = lCol, path = c.path)
}
