package com.expressive.keyboard

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.min

// ============================================================================
// ДИЗАЙН: ГОТОВЫЕ СТИЛИ ВСЕЙ КЛАВИАТУРЫ ОДНИМ НАЖАТИЕМ
// Стиль — набор настроек (форма акцентов, шрифт, скругление, толщина букв) плюс встроенное
// оформление (skin) из assets/plugins. После выбора всё можно донастроить вручную.
// ============================================================================

enum class DesignStyle(
    val id: String,
    val title: String,
    val subtitle: String,
    val skin: String,
    val shape: ExpressiveShapePreset,
    val font: String,
    val corner: Float,
    val weight: Int
) {
    EXPRESSIVE(
        "EXPRESSIVE", "Material 3 Expressive", "Волнистые «печеньки» и морфинг формы",
        "", ExpressiveShapePreset.COOKIE_12, "ROUNDED", 16f, 700
    ),
    MATERIAL(
        "MATERIAL", "Material 3 · Google", "Как Gboard: цвета Material You, строгие клавиши, подсказки текстом",
        "builtin.material", ExpressiveShapePreset.CIRCLE, "SYSTEM", 8f, 500
    ),
    GLASS(
        "GLASS", "Liquid Glass", "Глубокое матовое стекло iOS, шрифт Inter, жирные иконки и синий Enter",
        "builtin.liquid-glass", ExpressiveShapePreset.CIRCLE, "INTER", 10.5f, 400
    ),
    CLASSIC(
        "CLASSIC", "Классика", "Белые клавиши на сером, синий Enter — привычно и спокойно",
        "builtin.classic", ExpressiveShapePreset.CIRCLE, "SYSTEM", 6f, 400
    ),
    NEON("NEON", "Неон", "Почти чёрный фон, тонкие светящиеся контуры", "builtin.neon", ExpressiveShapePreset.CIRCLE, "TEKTUR", 7f, 500),
    NEUMORPH("NEUMORPH", "Неоморфизм", "Мягкие выпуклые клавиши из материала фона", "builtin.neumorph", ExpressiveShapePreset.CIRCLE, "ROUNDED", 14f, 600),
    MINECRAFT("MINECRAFT", "Minecraft", "Каменные кнопки из пикселей, земля, пиксельный шрифт и зелёный Enter", "builtin.minecraft", ExpressiveShapePreset.CIRCLE, "PIXEL", 0f, 500),
    SAMSUNG("SAMSUNG", "Samsung One UI", "Плоские светлые клавиши и синий акцент, как у клавиатуры Samsung", "builtin.samsung", ExpressiveShapePreset.CIRCLE, "SYSTEM", 9f, 400),
    NOTHING("NOTHING", "Nothing", "Монохром, матричный шрифт MatrixMonoPrint и красный акцент Nothing", "builtin.nothing", ExpressiveShapePreset.CIRCLE, "MATRIX", 10f, 400),
    FLUENT("FLUENT", "Fluent · Microsoft", "Фон Mica, тонкие контуры и синий акцент Windows 11", "builtin.fluent", ExpressiveShapePreset.CIRCLE, "SYSTEM", 4f, 400),
    HYPEROS("HYPEROS", "HyperOS · Xiaomi", "Мягкие клавиши с крупным скруглением и синий акцент Xiaomi", "builtin.hyperos", ExpressiveShapePreset.CIRCLE, "SYSTEM", 12f, 400),
    OXYGENOS("OXYGENOS", "OxygenOS · OnePlus", "Графитовые клавиши и фирменный красный Enter OnePlus", "builtin.oxygenos", ExpressiveShapePreset.CIRCLE, "SYSTEM", 9f, 400),
    CEYLON_TEA("CEYLON_TEA", "Цейлонский чай", "Кремовые клавиши, чайный зелёный и золотой Enter", "builtin.ceylon-tea", ExpressiveShapePreset.CIRCLE, "SYSTEM", 8f, 500),
    PERAHERA("PERAHERA", "Перахера", "Бордовый и золото, тёплые огни праздничного шествия", "builtin.perahera", ExpressiveShapePreset.CIRCLE, "SERIF", 8f, 500);

    fun apply(context: Context) {
        if (skin.isNotEmpty() && !PluginRepository.isEnabled(skin)) PluginRepository.setEnabled(context, skin, true)
        val currentSettings = KeyboardPrefs.current(context)
        if (skin.isNotEmpty()) {
            ThemeOptions.set(context, currentSettings, skin, "font", null)
        }
        KeyboardPrefs.edit(context) {
            putString("design_style", id)
            putString("skin_plugin", skin)
            putString("accent_shape_preset", shape.id)
            putInt("wave_count", shape.defaultWaves)
            putFloat("wave_amplitude_percent", shape.defaultAmplitude)
            putFloat("corner_radius_dp", corner)
            putBoolean("corner_radius_user", false)
            putString("font_style", font)
            putBoolean("font_style_user", false)
            // сбрасываем ручные переопределения фона/клавиш, чтобы цвета новой темы применялись чисто
            // (выбранный пользователем акцентный цвет и Monet сохраняются)
            remove("color_background")
            remove("color_key")
            remove("color_key_text")
            remove("color_func")
            remove("color_func_text")
        }
    }

    companion object {
        fun fromId(id: String) = entries.firstOrNull { it.id == id } ?: EXPRESSIVE
    }
}

/** Карточки стилей с мини-клавиатурой в каждом — вверху главного экрана настроек. */
@Composable
internal fun DesignPicker(settings: KeyboardSettings) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val dark = keyboardIsDark(settings)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        DesignStyle.entries.forEach { d ->
            // выбрана та, чьё оформление стоит сейчас (своя тема — ни одна из этих)
            val sel = settings.skinPlugin == d.skin
            val plugin = PluginRepository.plugins.firstOrNull { it.id == d.skin }
            val corner by animateDpAsState(if (sel) 24.dp else 18.dp, spring(dampingRatio = 0.65f, stiffness = 500f), label = "designCorner")
            val bg by animateColorAsState(if (sel) cs.primaryContainer.copy(alpha = 0.55f) else cs.surfaceContainerHigh, label = "designBg")
            val previewSettings = remember(settings, d) {
                settings.copy(skinPlugin = d.skin, designStyle = d.id, shapePreset = d.shape.id, cornerRadiusDp = d.corner)
            }
            val skin = remember(plugin, previewSettings, dark) {
                ThemeOptions.withLiquidEffect(plugin?.let { ThemeOptions.resolve(it, previewSettings, dark) }, previewSettings)
            }
            Column(
                Modifier.width(168.dp).clip(RoundedCornerShape(corner)).background(bg)
                    .border(if (sel) 2.dp else 1.dp, if (sel) cs.primary else cs.outlineVariant.copy(alpha = 0.25f), RoundedCornerShape(corner))
                    .clickable { d.apply(context) }
            ) {
                SkinMiniPreview(
                    skin = skin,
                    settings = previewSettings,
                    modifier = Modifier.fillMaxWidth().height(96.dp),
                    compact = true,
                    showLabels = false,
                    clipShape = androidx.compose.ui.graphics.RectangleShape
                )
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        tr(d.title), style = MaterialTheme.typography.titleSmall,
                        color = if (sel) cs.onPrimaryContainer else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        tr(d.subtitle), style = MaterialTheme.typography.bodySmall,
                        color = if (sel) cs.onPrimaryContainer.copy(alpha = 0.78f) else cs.onSurfaceVariant, maxLines = 2, minLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Схематичная клавиатура стиля: фон, три ряда клавиш, пробел и Enter — в тех же цветах, что и настоящая. */
private fun DrawScope.drawMiniKeyboard(d: DesignStyle, dark: Boolean, primary: Color, surface: Color, key: Color, func: Color) {
    val w = size.width
    val h = size.height
    val bg: Brush
    val keyColor: Color
    val funcColor: Color
    val enter: Brush
    var outline: Color? = null
    var funcOutline: Color? = null
    var shadow: Color? = null
    var light: Color? = null
    val orbs = ArrayList<Pair<Color, Offset>>()
    when (d) {
        DesignStyle.GLASS -> if (dark) {
            bg = Brush.verticalGradient(listOf(Color(0xFF1A1E21), Color(0xFF15191C)))
            keyColor = Color(0x3DFFFFFF)
            funcColor = Color(0x3DFFFFFF)
            enter = SolidColor(Color(0xFF0088FF))
            outline = Color.White.copy(alpha = 0.16f)
        } else {
            bg = Brush.verticalGradient(listOf(Color(0xFFC7D0D5), Color(0xFFC0CBD0)))
            keyColor = Color(0xF0FFFFFF)
            funcColor = Color(0xF0FFFFFF)
            enter = SolidColor(Color(0xFF0088FF))
            outline = Color.White.copy(alpha = 0.42f)
        }
        DesignStyle.CLASSIC -> if (dark) {
            bg = SolidColor(Color(0xFF1C1C1E))
            keyColor = Color(0xFF4A4A4E)
            funcColor = Color(0xFF2E2E31)
            enter = SolidColor(Color(0xFF0A84FF))
            shadow = Color.Black.copy(alpha = 0.5f)
        } else {
            bg = SolidColor(Color(0xFFD1D4DA))
            keyColor = Color.White
            funcColor = Color(0xFFACB1BB)
            enter = SolidColor(Color(0xFF0A7AFF))
            shadow = Color.Black.copy(alpha = 0.25f)
        }
        DesignStyle.NEON -> {
            bg = Brush.verticalGradient(listOf(Color(0xFF231D27), Color(0xFF201A24)))
            orbs += Color(0x38C86ED8) to Offset(0.5f, 0.65f)
            keyColor = Color(0xFF8F5A90)
            funcColor = keyColor
            enter = Brush.verticalGradient(listOf(Color(0xFF834BA0), Color(0xFF9859B0)))
            outline = Color(0xFFD6A0DA)
            funcOutline = Color(0xFFD6A0DA)
        }
        DesignStyle.NEUMORPH -> if (dark) {
            bg = SolidColor(Color(0xFF2B303A))
            keyColor = Color(0xFF2C313C)
            funcColor = Color(0xFF252A33)
            enter = Brush.linearGradient(listOf(Color(0xFF5E71EF), Color(0xFF495BD6)))
            shadow = Color(0xD916191F)
            light = Color(0x884A5366)
        } else {
            bg = SolidColor(Color(0xFFE4E7EC))
            keyColor = Color(0xFFE5E8ED)
            funcColor = Color(0xFFDBE0E6)
            enter = Brush.linearGradient(listOf(Color(0xFF5668EC), Color(0xFF4456D8)))
            shadow = Color(0x8FB2B9C5)
            light = Color(0xE8FFFFFF)
        }
        else -> {
            bg = SolidColor(surface)
            keyColor = key
            funcColor = func
            enter = SolidColor(primary)
        }
    }
    drawRect(bg)
    for ((c, o) in orbs) {
        val center = Offset(o.x * w, o.y * h)
        drawCircle(Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), center, w * 0.45f), w * 0.45f, center)
    }
    val pad = w * 0.04f
    val gap = w * 0.02f
    val rows = 4
    val rowH = (h - pad * 2 - gap * (rows - 1)) / rows
    val r = when (d) {
        DesignStyle.CLASSIC -> rowH * 0.2f
        DesignStyle.MATERIAL, DesignStyle.NEON -> rowH * 0.28f
        DesignStyle.GLASS, DesignStyle.NEUMORPH -> rowH * 0.38f
        else -> rowH * 0.45f
    }
    val sh = rowH * 0.08f
    fun key(tl: Offset, sz: Size, fill: Brush, cr: Float, line: Color?) {
        val c = CornerRadius(cr, cr)
        light?.let { drawRoundRect(it, tl - Offset(sh, sh), sz, c) }
        shadow?.let { drawRoundRect(it, tl + Offset(if (light != null) sh else 0f, sh), sz, c) }
        drawRoundRect(fill, tl, sz, c)
        line?.let { drawRoundRect(it, tl, sz, c, style = Stroke(1.2f)) }
    }
    for (row in 0 until 3) {
        val n = if (row == 2) 7 else 10 - row
        val kw = (w - pad * 2 - gap * (n - 1)) / n
        for (i in 0 until n) {
            key(Offset(pad + i * (kw + gap), pad + row * (rowH + gap)), Size(kw, rowH), SolidColor(keyColor), r, outline)
        }
    }
    val y = pad + 3 * (rowH + gap)
    val unit = (w - pad * 2 - gap * 3) / 8f
    val pill = if (d == DesignStyle.EXPRESSIVE || d == DesignStyle.GLASS) rowH / 2f else r
    key(Offset(pad, y), Size(unit * 1.5f, rowH), SolidColor(funcColor), r, funcOutline ?: outline)
    key(Offset(pad + unit * 1.5f + gap, y), Size(unit * 4.5f, rowH), SolidColor(keyColor), pill, outline)
    val ex = pad + unit * 6f + gap * 2
    val er = if (d == DesignStyle.MATERIAL) rowH / 2f else min(pill, rowH / 2f)
    key(Offset(ex, y), Size(w - pad - ex, rowH), enter, er, null)
}
