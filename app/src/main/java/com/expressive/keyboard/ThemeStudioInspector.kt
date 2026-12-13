@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package com.expressive.keyboard

import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BorderStyle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FormatPaint
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

// ============================================================================
// THEME STUDIO — DEEP PROPERTY INSPECTOR
// Photoshop / KWGT-grade Inspector в стиле Material 3 Expressive:
// материал, жидкое стекло, заливки (цвет/$var/градиент/узор), геометрия,
// per-corner радиусы, контуры, тени, свечение, типографика и пружинная физика.
// ============================================================================

private val BUILTIN_KEY_SELECTORS = listOf(
    "*", "letter", "digit", "punct", "func", "shift", "backspace", "space", "enter"
)

private val PATTERN_OPTIONS = listOf(
    "pixels" to "Пиксели",
    "planks" to "Доски",
    "dots" to "Точки",
    "stripes" to "Полосы",
    "grid" to "Сетка",
    "checker" to "Шахматы",
    "hex" to "Соты",
    "noise" to "Шум"
)

private val FONT_OPTIONS = listOf(
    "" to "Как у темы",
    "custom" to "Свой шрифт",
    "sans" to "Sans",
    "inter" to "Inter",
    "geist" to "Geist",
    "pixel" to "Pixel",
    "tektur" to "Tektur",
    "nothing" to "Matrix",
    "nothing_sc" to "Matrix SC",
    "mono" to "Mono",
    "serif" to "Serif",
    "cursive" to "Cursive"
)

private val TOKEN_PARSE_REGEX =
    Regex("^\\$([A-Za-z_][A-Za-z0-9_-]*)(?:([+-])(\\d+(?:\\.\\d+)?)%)?(?:@((?:\\d+(?:\\.\\d+)?|\\.\\d+)%?))?$")

// ----------------------------------------------------------------------------
// 1. MAIN INSPECTOR TAB
// ----------------------------------------------------------------------------

@Composable
internal fun StudioInspectorTab(settings: KeyboardSettings) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val target = ThemeStudio.selectedTarget
    val path = target.jsonPath()
    val isStyleTarget = target is StudioTarget.KeyGroup ||
        target is StudioTarget.Popup ||
        target is StudioTarget.Chips ||
        target is StudioTarget.Buttons ||
        target is StudioTarget.Panel

    // Строим список быстрых целей: базовые группы + панели + кастомные селекторы из JSON
    val declaredSelectors = ThemeStudio.keySelectors()
    val quickTargets = remember(declaredSelectors) {
        buildList<StudioTarget> {
            BUILTIN_KEY_SELECTORS.forEach { add(StudioTarget.KeyGroup(it)) }
            add(StudioTarget.Popup)
            add(StudioTarget.Chips)
            add(StudioTarget.Buttons)
            add(StudioTarget.Panel)
            declaredSelectors
                .filter { it !in BUILTIN_KEY_SELECTORS }
                .forEach { add(StudioTarget.KeyGroup(it)) }
        }
    }

    val overridesCount = ThemeStudio.overrideCount(target)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---- Шапка выбранного слоя с действиями Copy / Paste / Reset ----
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(cs.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = target.displayTitle(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val modeLabel = if (ThemeStudio.editDark) tr("Тёмная") else tr("Светлая")
                        Text(
                            text = "${path.joinToString(".")} · $modeLabel · ${tr("правок")}: $overridesCount",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isStyleTarget) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalIconButton(
                                onClick = {
                                    ThemeStudio.copyStyle(path, target.displayTitle())
                                    Toast.makeText(context, tr("Стиль скопирован"), Toast.LENGTH_SHORT).show()
                                },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = cs.secondaryContainer,
                                    contentColor = cs.onSecondaryContainer
                                ),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.ContentCopy,
                                    contentDescription = tr("Копировать стиль"),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (ThemeStudio.copiedStyle != null) {
                                FilledTonalIconButton(
                                    onClick = {
                                        ThemeStudio.pasteStyle(path)
                                        Toast.makeText(context, tr("Стиль применён"), Toast.LENGTH_SHORT).show()
                                    },
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = cs.primaryContainer,
                                        contentColor = cs.onPrimaryContainer
                                    ),
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.ContentPaste,
                                        contentDescription = tr("Вставить стиль"),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            FilledTonalIconButton(
                                onClick = {
                                    ThemeStudio.removeNode(path)
                                    Toast.makeText(context, tr("Слой сброшен"), Toast.LENGTH_SHORT).show()
                                },
                                enabled = overridesCount > 0,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = cs.secondaryContainer,
                                    contentColor = cs.onSecondaryContainer,
                                    disabledContainerColor = cs.surfaceContainerHighest,
                                    disabledContentColor = cs.onSurfaceVariant.copy(alpha = 0.38f)
                                ),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.RestartAlt,
                                    contentDescription = tr("Сбросить слой"),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Подсказка о скопированном стиле
                val copiedLabel = ThemeStudio.copiedStyleLabel
                if (isStyleTarget && ThemeStudio.copiedStyle != null && copiedLabel != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(cs.primaryContainer.copy(alpha = 0.5f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.ContentPaste,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = tr("В буфере стиль: {0}", copiedLabel),
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                ThemeStudio.pasteStyle(path)
                                Toast.makeText(context, tr("Стиль применён"), Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = cs.onPrimaryContainer),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(tr("Вставить"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Быстрый переключатель целей (группы клавиш и панели)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    items(quickTargets, key = { it.jsonPath().joinToString("/") }) { item ->
                        val selected = item == target
                        val hasOverrides = ThemeStudio.overrideCount(item) > 0
                        FilterChip(
                            selected = selected,
                            onClick = { ThemeStudio.selectedTarget = item },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = cs.secondaryContainer,
                                selectedLabelColor = cs.onSecondaryContainer,
                                labelColor = cs.onSurfaceVariant
                            ),
                            label = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = item.displayTitle(),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    if (hasOverrides) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(if (selected) cs.onSecondaryContainer else cs.primary)
                                        )
                                    }
                                }
                            },
                            shape = CircleShape
                        )
                    }
                }
            }
        }

        // ---- Специальные не-стилевые цели: Фон / Орбы / След свайпа ----
        when (target) {
            StudioTarget.Background, StudioTarget.Orbs -> {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = cs.surfaceBright,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IconBadge(Icons.Rounded.Image, cs.secondaryContainer, cs.onSecondaryContainer)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    tr("Фон, фото, орбы и размытие"),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onSurface
                                )
                                Text(
                                    tr("Все параметры фона, встроенных изображений, орбов и шрифта находятся во вкладке «Фон»."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { ThemeStudio.activeTab = StudioTab.MEDIA },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = cs.primary,
                                    contentColor = cs.onPrimary
                                ),
                                modifier = Modifier.weight(1f),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Rounded.Image, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(tr("Открыть «Фон»"))
                            }
                            FilledTonalButton(
                                onClick = { ThemeStudio.selectedTarget = StudioTarget.KeyGroup("*") },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = cs.secondaryContainer,
                                    contentColor = cs.onSecondaryContainer
                                ),
                                shape = CircleShape
                            ) {
                                Text(tr("Все клавиши"))
                            }
                        }
                        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
                        StudioFillEditor(listOf("keyboard"), "background", "Заливка фона")
                        StudioSliderRow(listOf("keyboard"), "corner", "Скругление углов клавиатуры", 0f..48f, "dp", defaultHint = 24f)
                    }
                }
                return
            }

            StudioTarget.Trail -> {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = cs.surfaceBright,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IconBadge(Icons.Rounded.Animation, cs.tertiaryContainer, cs.onTertiaryContainer)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    tr("След свайпа и анимации"),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onSurface
                                )
                                Text(
                                    tr("Полные настройки следа, звука, вибрации и анимаций панелей — во вкладке «Эффекты»."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { ThemeStudio.activeTab = StudioTab.MOTION },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = cs.primary,
                                    contentColor = cs.onPrimary
                                ),
                                modifier = Modifier.weight(1f),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Rounded.Animation, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(tr("Открыть «Эффекты»"))
                            }
                            FilledTonalButton(
                                onClick = { ThemeStudio.selectedTarget = StudioTarget.KeyGroup("*") },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = cs.secondaryContainer,
                                    contentColor = cs.onSecondaryContainer
                                ),
                                shape = CircleShape
                            ) {
                                Text(tr("Все клавиши"))
                            }
                        }
                        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
                        StudioColorRow(listOf("keyboard"), "trail", "Цвет следа свайпа")
                        StudioSliderRow(listOf("keyboard"), "trailWidth", "Толщина следа", 2f..16f, "dp1", defaultHint = 6f)
                        StudioColorRow(listOf("keyboard"), "trailGlow", "Свечение следа")
                    }
                }
                return
            }

            else -> Unit
        }

        // ---- 6 сворачиваемых секций инспектора (Material 3 Expressive Accordions) ----
        var expandMaterial by remember { mutableStateOf(true) }
        var expandFills by remember { mutableStateOf(true) }
        var expandGeometry by remember { mutableStateOf(false) }
        var expandOutline by remember { mutableStateOf(false) }
        var expandTypography by remember { mutableStateOf(false) }
        var expandPhysics by remember { mutableStateOf(false) }

        val effectiveMaterial = (ThemeStudio.effectiveWithCascade(path, "material") as? String)?.lowercase().orEmpty()
        val effectiveShape = (ThemeStudio.effectiveWithCascade(path, "shape") as? String)?.lowercase().orEmpty()

        // Подсчёт активных правок в каждой секции для индикатора на заголовке
        val materialEdits = countOwnFields(path, listOf("material", "glass", "bevel", "bevelLight", "bevelDark", "innerShadow"))
        val fillsEdits = countOwnFields(path, listOf("background", "pressedBackground", "activeBackground"))
        val geometryEdits = countOwnFields(
            path,
            listOf("shape", "shapePreset", "waveCount", "waveAmplitude", "radius", "radiusTL", "radiusTR", "radiusBL", "radiusBR", "pressedRadius", "inset", "insetX", "insetY")
        )
        val outlineEdits = countOwnFields(
            path,
            listOf("border", "borderWidth", "borderStyle", "activeBorder", "shadow", "shadowX", "shadowY", "shadowColor", "glow", "activeGlow")
        )
        val typographyEdits = countOwnFields(
            path,
            listOf("font", "text", "pressedText", "activeText", "fontScale", "fontWeight", "italic", "letterSpacing", "textTransform", "labelEffect", "textShadow", "textGlow", "label", "iconColor", "iconScale", "hideHint", "hintColor", "hintScale")
        )
        val physicsEdits = countOwnFields(path, listOf("press", "pressScale", "pressAnim", "sound"))

        // ===== СЕКЦИЯ 1: Материал и поверхность =====
        StudioAccordionSection(
            title = "Материал и поверхность",
            icon = Icons.Rounded.Layers,
            expanded = expandMaterial,
            activeCount = materialEdits,
            onToggle = { expandMaterial = !expandMaterial }
        ) {
            StudioChoiceRow(
                path = path,
                field = "material",
                title = "Материал",
                options = listOf(
                    "" to "Наследовать",
                    "solid" to "Сплошной",
                    "glass" to "Стекло",
                    "outline" to "Контур",
                    "neumorph" to "Неоморфизм",
                    "bevel" to "Объём",
                    "none" to "Нет"
                )
            )

            if (effectiveMaterial == "glass") {
                val glassPath = path + "glass"
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = tr("Параметры стекла"),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = cs.primary
                        )
                        StudioSliderRow(glassPath, "opacity", "Непрозрачность клавиши", 0.2f..1f, "pct", defaultHint = 1f)
                        StudioSliderRow(glassPath, "liquid", "Жидкое стекло Android 13+", 0f..1f, "pct", defaultHint = 0f)
                        StudioSliderRow(glassPath, "frost", "Матовость клавиш", 0f..1f, "pct", defaultHint = 0f)
                        StudioSliderRow(glassPath, "blur", "Размытие фона", 0f..40f, "dp", defaultHint = 14f)
                        StudioSliderRow(glassPath, "refraction", "Преломление линзы", 0f..1f, "pct", defaultHint = 0.6f)
                        StudioSliderRow(glassPath, "dispersion", "Дисперсия (радужная кайма)", 0f..1f, "pct", defaultHint = 0.25f)
                        StudioSliderRow(glassPath, "highlight", "Внутренний блик", 0f..1f, "pct", defaultHint = 0.7f)
                        StudioSliderRow(glassPath, "rim", "Светлый ободок", 0f..1f, "pct", defaultHint = 0.7f)
                        StudioSliderRow(glassPath, "grain", "Зерно матового стекла", 0f..1f, "pct", defaultHint = 0f)
                        StudioColorRow(glassPath, "tint", "Оттенок стекла")
                    }
                }
            } else {
                StudioSliderRow(path, "opacity", "Непрозрачность клавиш", 0.2f..1f, "pct", defaultHint = 1f)
            }

            if (effectiveMaterial == "bevel" || effectiveMaterial == "neumorph") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = tr("Объёмная кромка"),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = cs.primary
                        )
                        StudioSliderRow(path, "bevel", "Толщина кромки", 0f..8f, "dp1", defaultHint = 2.5f)
                        StudioColorRow(path, "bevelLight", "Светлая грань")
                        StudioColorRow(path, "bevelDark", "Тёмная грань")
                    }
                }
            }

            StudioColorRow(path, "innerShadow", "Внутренняя тень / блик")
        }

        // ===== СЕКЦИЯ 2: Заливки и состояния =====
        StudioAccordionSection(
            title = "Заливки и состояния",
            icon = Icons.Rounded.FormatPaint,
            expanded = expandFills,
            activeCount = fillsEdits,
            onToggle = { expandFills = !expandFills }
        ) {
            StudioFillEditor(path, "background", "Основная заливка")
            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
            StudioFillEditor(path, "pressedBackground", "При нажатии")
            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
            StudioFillEditor(path, "activeBackground", "Активное состояние (Shift / Вкл)")
        }

        // ===== СЕКЦИЯ 3: Геометрия и форма =====
        StudioAccordionSection(
            title = "Геометрия и форма",
            icon = Icons.Rounded.RoundedCorner,
            expanded = expandGeometry,
            activeCount = geometryEdits,
            onToggle = { expandGeometry = !expandGeometry }
        ) {
            StudioChoiceRow(
                path = path,
                field = "shape",
                title = "Форма",
                options = listOf(
                    "" to "Наследовать",
                    "rounded" to "Скруглённая",
                    "pill" to "Пилюля",
                    "cut" to "Срезанная",
                    "squircle" to "Сквиркл",
                    "wavy" to "Фигурная"
                )
            )

            if (effectiveShape == "wavy") {
                WavyPresetPicker(path = path)
                StudioSliderRow(path, "waveCount", "Число волн", 4f..20f, "int", defaultHint = 10f)
                WaveAmplitudeSlider(path = path)
            }

            // Переключатель: Единый радиус / Раздельные углы
            val cornerFields = remember { listOf("radiusTL", "radiusTR", "radiusBL", "radiusBR") }
            val ownPerCornerVals = cornerFields.map { (ThemeStudio.get(path, it) as? Number)?.toFloat() }
            val effPerCornerVals = cornerFields.map { (ThemeStudio.effectiveWithCascade(path, it) as? Number)?.toFloat() }
            val inheritedHasPerCorner = cornerFields.any {
                ThemeStudio.inherited(path, it) != null || ThemeStudio.inheritedFromStar(path, it) != null
            }
            val effHasPerCorner = effPerCornerVals.any { it != null }
            val allCornersFlattened = ownPerCornerVals.all { it != null } && run {
                val ownR = (ThemeStudio.get(path, "radius") as? Number)?.toFloat()
                ownR != null && ownPerCornerVals.all { abs(it!! - ownR) < 0.05f }
            }
            val detectedPerCorner = effHasPerCorner && !(inheritedHasPerCorner && allCornersFlattened)
            var perCornerMode by remember(path, ThemeStudio.editDark) { mutableStateOf(detectedPerCorner) }
            LaunchedEffect(detectedPerCorner) { perCornerMode = detectedPerCorner }

            InlineModeSwitchRow(
                title = "Скругление по углам отдельно",
                subtitle = if (perCornerMode) "4 независимых угла (TL / TR / BL / BR)" else "Единый радиус для всех углов",
                checked = perCornerMode,
                onCheckedChange = { enabled ->
                    perCornerMode = enabled
                    if (enabled) {
                        val fallback = (ThemeStudio.effectiveWithCascade(path, "radius") as? Number)?.toFloat() ?: 12f
                        ThemeStudio.update { o ->
                            val t = ThemeStudio.target(o, path, create = true) ?: return@update
                            cornerFields.forEachIndexed { i, f ->
                                if (!t.has(f)) {
                                    t.put(f, (effPerCornerVals[i] ?: fallback).roundToInt())
                                }
                            }
                        }
                    } else if (inheritedHasPerCorner) {
                        val uniform = ((ThemeStudio.effectiveWithCascade(path, "radius") as? Number)?.toFloat()
                            ?: effPerCornerVals.firstNotNullOfOrNull { it }
                            ?: 12f).roundToInt()
                        ThemeStudio.update { o ->
                            val t = ThemeStudio.target(o, path, create = true) ?: return@update
                            t.put("radius", uniform)
                            cornerFields.forEach { t.put(it, uniform) }
                        }
                    } else {
                        ThemeStudio.update { o ->
                            val t = ThemeStudio.target(o, path, create = false) ?: return@update
                            cornerFields.forEach { t.remove(it) }
                        }
                    }
                }
            )

            if (perCornerMode) {
                StudioSliderRow(path, "radiusTL", "Верхний левый угол", 0f..48f, "dp", defaultHint = 12f)
                StudioSliderRow(path, "radiusTR", "Верхний правый угол", 0f..48f, "dp", defaultHint = 12f)
                StudioSliderRow(path, "radiusBL", "Нижний левый угол", 0f..48f, "dp", defaultHint = 12f)
                StudioSliderRow(path, "radiusBR", "Нижний правый угол", 0f..48f, "dp", defaultHint = 12f)
            } else {
                StudioSliderRowImpl(
                    path = path,
                    field = "radius",
                    title = "Скругление углов",
                    range = 0f..48f,
                    unit = "dp",
                    defaultHint = 12f,
                    mirrorFields = if (inheritedHasPerCorner) cornerFields else emptyList()
                )
            }

            StudioSliderRow(path, "pressedRadius", "Скругление при нажатии", 0f..48f, "dp", defaultHint = 16f)

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))

            // Переключатель: Единый отступ / По осям X и Y
            val insetAxisFields = remember { listOf("insetX", "insetY") }
            val ownInsetVals = insetAxisFields.map { (ThemeStudio.get(path, it) as? Number)?.toFloat() }
            val effInsetVals = insetAxisFields.map { (ThemeStudio.effectiveWithCascade(path, it) as? Number)?.toFloat() }
            val inheritedHasAxisInset = insetAxisFields.any {
                ThemeStudio.inherited(path, it) != null || ThemeStudio.inheritedFromStar(path, it) != null
            }
            val effHasAxisInset = effInsetVals.any { it != null }
            val allAxesFlattened = ownInsetVals.all { it != null } && run {
                val ownIns = (ThemeStudio.get(path, "inset") as? Number)?.toFloat()
                ownIns != null && ownInsetVals.all { abs(it!! - ownIns) < 0.05f }
            }
            val detectedPerAxis = effHasAxisInset && !(inheritedHasAxisInset && allAxesFlattened)
            var perAxisInset by remember(path, ThemeStudio.editDark) { mutableStateOf(detectedPerAxis) }
            LaunchedEffect(detectedPerAxis) { perAxisInset = detectedPerAxis }

            InlineModeSwitchRow(
                title = "Отступы по осям X / Y",
                subtitle = if (perAxisInset) "Раздельные горизонтальный и вертикальный" else "Единый внутренний отступ",
                checked = perAxisInset,
                onCheckedChange = { enabled ->
                    perAxisInset = enabled
                    if (enabled) {
                        val fallback = (ThemeStudio.effectiveWithCascade(path, "inset") as? Number)?.toFloat() ?: 0f
                        ThemeStudio.update { o ->
                            val t = ThemeStudio.target(o, path, create = true) ?: return@update
                            insetAxisFields.forEachIndexed { i, f ->
                                if (!t.has(f)) {
                                    val v = ((effInsetVals[i] ?: fallback) * 10f).roundToInt() / 10.0
                                    t.put(f, v)
                                }
                            }
                        }
                    } else if (inheritedHasAxisInset) {
                        val rawUniform = (ThemeStudio.effectiveWithCascade(path, "inset") as? Number)?.toFloat()
                            ?: effInsetVals.firstNotNullOfOrNull { it }
                            ?: 0f
                        val uniform = (rawUniform * 10f).roundToInt() / 10.0
                        ThemeStudio.update { o ->
                            val t = ThemeStudio.target(o, path, create = true) ?: return@update
                            t.put("inset", uniform)
                            insetAxisFields.forEach { t.put(it, uniform) }
                        }
                    } else {
                        ThemeStudio.update { o ->
                            val t = ThemeStudio.target(o, path, create = false) ?: return@update
                            insetAxisFields.forEach { t.remove(it) }
                        }
                    }
                }
            )

            if (perAxisInset) {
                StudioSliderRow(path, "insetX", "Отступ по горизонтали", 0f..12f, "dp1", defaultHint = 0f)
                StudioSliderRow(path, "insetY", "Отступ по вертикали", 0f..12f, "dp1", defaultHint = 0f)
            } else {
                StudioSliderRowImpl(
                    path = path,
                    field = "inset",
                    title = "Внутренний отступ",
                    range = 0f..12f,
                    unit = "dp1",
                    defaultHint = 0f,
                    mirrorFields = if (inheritedHasAxisInset) insetAxisFields else emptyList()
                )
            }
        }

        // ===== СЕКЦИЯ 4: Контур, тень и свечение =====
        StudioAccordionSection(
            title = "Контур, тень и свечение",
            icon = Icons.Rounded.BorderStyle,
            expanded = expandOutline,
            activeCount = outlineEdits,
            onToggle = { expandOutline = !expandOutline }
        ) {
            StudioFillEditor(path, "border", "Контур (цвет или градиент)")
            StudioSliderRow(path, "borderWidth", "Толщина контура", 0f..8f, "dp1", defaultHint = 1f)
            StudioChoiceRow(
                path = path,
                field = "borderStyle",
                title = "Стиль контура",
                options = listOf(
                    "" to "Наследовать",
                    "solid" to "Сплошной",
                    "dots" to "Точки",
                    "dashed" to "Пунктир"
                )
            )
            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
            StudioFillEditor(path, "activeBorder", "Контур в активном состоянии")
            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
            StudioSliderRow(path, "shadow", "Размытие тени", 0f..24f, "dp", defaultHint = 0f)
            StudioSliderRow(path, "shadowX", "Смещение тени X", -16f..16f, "dp", defaultHint = 0f)
            StudioSliderRow(path, "shadowY", "Смещение тени Y", -16f..16f, "dp", defaultHint = 2f)
            StudioColorRow(path, "shadowColor", "Цвет тени")
            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
            StudioColorRow(path, "glow", "Свечение")
            StudioColorRow(path, "activeGlow", "Свечение в активном состоянии")
        }

        // ===== СЕКЦИЯ 5: Типографика, подсказки и иконки =====
        StudioAccordionSection(
            title = "Типографика, подсказки и иконки",
            icon = Icons.Rounded.TextFields,
            expanded = expandTypography,
            activeCount = typographyEdits,
            onToggle = { expandTypography = !expandTypography }
        ) {
            StudioChoiceRow(path, "font", "Шрифт группы", FONT_OPTIONS)
            StudioColorRow(path, "text", "Цвет текста")
            StudioColorRow(path, "pressedText", "Текст при нажатии")
            StudioColorRow(path, "activeText", "Текст в активном состоянии")
            StudioSliderRow(path, "fontScale", "Масштаб шрифта", 0.4f..2.0f, "x", defaultHint = 1f)
            StudioSliderRow(path, "fontWeight", "Толщина шрифта", 100f..900f, "int", steps = 7, defaultHint = 500f)
            StudioToggleRow(path, "italic", "Курсив")
            StudioSliderRow(path, "letterSpacing", "Межбуквенный интервал", -2f..6f, "dp1", defaultHint = 0f)
            StudioChoiceRow(
                path = path,
                field = "textTransform",
                title = "Регистр текста",
                options = listOf(
                    "" to "Обычный",
                    "upper" to "ЗАГЛАВНЫЕ",
                    "lower" to "строчные"
                )
            )
            StudioChoiceRow(
                path = path,
                field = "labelEffect",
                title = "Эффект подписи",
                options = listOf(
                    "" to "Наследовать",
                    "none" to "Обычный",
                    "dots" to "Точечная матрица"
                )
            )
            StudioColorRow(path, "textShadow", "Тень текста")
            StudioColorRow(path, "textGlow", "Свечение текста")

            // Поле своей подписи (label)
            CustomLabelField(path = path)

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
            StudioColorRow(path, "iconColor", "Цвет иконок отдельно")
            StudioSliderRow(path, "iconScale", "Масштаб иконок", 0.6f..1.6f, "x", defaultHint = 1f)
            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
            StudioToggleRow(path, "hideHint", "Скрыть угловую подсказку")
            StudioColorRow(path, "hintColor", "Цвет угловой подсказки")
            StudioSliderRow(path, "hintScale", "Масштаб угловой подсказки", 0.6f..1.6f, "x", defaultHint = 1f)
        }

        // ===== СЕКЦИЯ 6: Физика и звук нажатия =====
        StudioAccordionSection(
            title = if (path.firstOrNull() == "keys") "Физика и звук нажатия" else "Физика нажатия",
            icon = Icons.Rounded.TouchApp,
            expanded = expandPhysics,
            activeCount = physicsEdits,
            onToggle = { expandPhysics = !expandPhysics }
        ) {
            StudioChoiceRow(
                path = path,
                field = "press",
                title = "Эффект нажатия",
                options = listOf(
                    "" to "Наследовать",
                    "scale" to "Масштаб",
                    "jelly" to "Желе",
                    "bounce" to "Пружина",
                    "sink" to "Вдавливание",
                    "none" to "Нет"
                )
            )
            StudioSliderRow(path, "pressScale", "Масштаб при нажатии", 0.6f..1.3f, "x", defaultHint = 0.94f)

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))

            val ownPressAnim = ThemeStudio.get(path, "pressAnim") as? JSONObject
            val inheritedPressAnim = (ThemeStudio.inherited(path, "pressAnim") as? JSONObject)
                ?: (ThemeStudio.inheritedFromStar(path, "pressAnim") as? JSONObject)
            val effPressAnim = ThemeStudio.effectiveWithCascade(path, "pressAnim") as? JSONObject
            val inheritedHasActivePressAnim = inheritedPressAnim != null && !isPressAnimDisabledObj(inheritedPressAnim)
            val pressAnimEnabled = effPressAnim != null && !isPressAnimDisabledObj(effPressAnim)
            val pressAnimExplicitlyDisabled = ownPressAnim != null && isPressAnimDisabledObj(ownPressAnim)

            InlineModeSwitchRow(
                title = "Своя пружинная физика (pressAnim)",
                subtitle = when {
                    pressAnimEnabled && ownPressAnim != null -> "Точная настройка пружины, сдвига и поворота"
                    pressAnimEnabled -> "Наследуется своя физика — выключите или настройте параметры"
                    pressAnimExplicitlyDisabled -> "Отключено здесь (работает пресет эффекта нажатия)"
                    else -> "Использовать собственный профиль пружины"
                },
                checked = pressAnimEnabled,
                onCheckedChange = { enabled ->
                    if (enabled) {
                        val base = JSONObject()
                            .put("enabled", true)
                            .put("scaleX", 0.94)
                            .put("scaleY", 0.94)
                            .put("lift", 0)
                            .put("rotate", 0)
                            .put("alpha", 1.0)
                            .put("damping", 0.55)
                            .put("stiffness", 700)
                        ThemeStudio.set(path, "pressAnim", base)
                    } else if (inheritedHasActivePressAnim) {
                        ThemeStudio.set(path, "pressAnim", JSONObject().put("disabled", true))
                    } else {
                        ThemeStudio.removeNode(path + "pressAnim")
                    }
                }
            )

            if (pressAnimExplicitlyDisabled && inheritedHasActivePressAnim) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(cs.surfaceContainerLow)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = tr("Наследуемая физика отключена"),
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { ThemeStudio.removeNode(path + "pressAnim") },
                        colors = ButtonDefaults.textButtonColors(contentColor = cs.primary),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text(tr("Наследовать"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }

            AnimatedVisibility(
                visible = pressAnimEnabled,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                val animPath = path + "pressAnim"
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (ownPressAnim == null && inheritedHasActivePressAnim) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = tr("Наследуется от родителя"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onSurfaceVariant
                                )
                                TextButton(
                                    onClick = {
                                        val clone = JSONObject(inheritedPressAnim!!.toString())
                                            .put("enabled", true)
                                        clone.remove("disabled")
                                        ThemeStudio.set(path, "pressAnim", clone)
                                    },
                                    colors = ButtonDefaults.textButtonColors(contentColor = cs.primary),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text(tr("Копировать сюда"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        StudioSliderRow(animPath, "scaleX", "Сжатие по X", 0.7f..1.25f, "x", defaultHint = 0.94f)
                        StudioSliderRow(animPath, "scaleY", "Сжатие по Y", 0.7f..1.25f, "x", defaultHint = 0.94f)
                        StudioSliderRow(animPath, "lift", "Подъём / провал", -16f..16f, "dp", defaultHint = 0f)
                        StudioSliderRow(animPath, "rotate", "Поворот", -15f..15f, "deg", defaultHint = 0f)
                        StudioSliderRow(animPath, "alpha", "Прозрачность при нажатии", 0.3f..1.0f, "pct", defaultHint = 1f)
                        StudioSliderRow(animPath, "damping", "Затухание пружины", 0.2f..1.0f, "x", defaultHint = 0.55f)
                        StudioSliderRow(animPath, "stiffness", "Жёсткость пружины", 150f..2500f, "int", defaultHint = 700f)
                    }
                }
            }

            if (path.firstOrNull() == "keys") {
                HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
                StudioKeySoundEditor(path = path, volume = settings.soundVolume.coerceAtLeast(0.7f))
            }
        }

        // Оставляем комфортный нижний отступ для прокрутки
        Spacer(Modifier.height(12.dp))
    }
}

// ----------------------------------------------------------------------------
// 2. ACCORDION SECTION & HELPER ROWS
// ----------------------------------------------------------------------------

@Composable
private fun StudioKeySoundEditor(path: List<String>, volume: Float) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val ownSound = ThemeStudio.get(path, "sound")?.toString().orEmpty()
    val effSound = ThemeStudio.effectiveWithCascade(path, "sound")?.toString().orEmpty()
    val selector = path.getOrNull(1) ?: "*"
    val special = selector in setOf("space", "enter", "backspace", "shift", "func")
    var importing by remember { mutableStateOf(false) }

    fun previewSpec(spec: String) {
        if (spec.isBlank() || spec.equals("NONE", true)) return
        if (spec.startsWith("asset:")) {
            val f = ThemeAssets.decodeSoundFile(context, ThemeStudio.pluginId(), ThemeStudio.filesMap(), spec.removePrefix("asset:"))
            HapticsEngine.previewKeySound(context, volume, null, customFile = f, special = special)
        } else {
            HapticsEngine.previewKeySound(context, volume, spec, special = special)
        }
    }

    val audioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            importing = true
            scope.launch {
                val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    ThemeAssets.importSoundToBase64(context, uri)
                }
                importing = false
                res.onSuccess { (name, b64) ->
                    val safeSel = selector.replace(Regex("[^A-Za-z0-9_]"), "_").take(16).ifBlank { "key" }
                    val ext = name.substringAfterLast('.', "wav").filter { it.isLetterOrDigit() }.take(5).ifEmpty { "wav" }
                    val assetPath = "sounds/${safeSel}_${if (ThemeStudio.editDark) "d" else "l"}.$ext"
                    ThemeStudio.setBundledKeySound(path, assetPath, b64)
                    previewSpec("asset:$assetPath")
                    Toast.makeText(context, tr("Звук прикреплён: {0}", name), Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, it.message ?: tr("Не удалось открыть аудиофайл"), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.MusicNote, null, tint = cs.primary, modifier = Modifier.size(18.dp))
                Column {
                    Text(
                        tr("Свой звук клавиши"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onSurface
                    )
                    Text(
                        text = when {
                            ownSound.isNotEmpty() -> keySoundValueTitle(ownSound)
                            effSound.isNotEmpty() -> tr("Наследуется: {0}", keySoundValueTitle(effSound))
                            else -> tr("Как общий звук темы")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
            if (effSound.isNotEmpty() && !effSound.equals("NONE", true)) {
                IconButton(
                    onClick = { previewSpec(effSound) },
                    modifier = Modifier.size(40.dp),
                    colors = IconButtonDefaults.iconButtonColors(contentColor = cs.primary)
                ) {
                    Icon(Icons.Rounded.PlayArrow, tr("Прослушать"))
                }
            }
            if (ownSound.isNotEmpty()) {
                IconButton(
                    onClick = { ThemeStudio.clearBundledKeySound(path) },
                    modifier = Modifier.size(40.dp),
                    colors = IconButtonDefaults.iconButtonColors(contentColor = cs.error)
                ) {
                    Icon(Icons.Rounded.DeleteOutline, tr("Сбросить"))
                }
            }
        }

        val soundChoices = listOf(
            "" to "Как в теме",
            KeySoundStyle.SOFT.id to "Мягкий",
            KeySoundStyle.BUBBLE.id to "Пузырёк",
            KeySoundStyle.WOOD.id to "Дерево",
            KeySoundStyle.MECHANICAL.id to "Механика",
            KeySoundStyle.GLASS.id to "Стекло",
            KeySoundStyle.SYSTEM.id to "Системный",
            "NONE" to "Без звука"
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            soundChoices.forEach { (id, label) ->
                val selected = if (id.isEmpty()) ownSound.isEmpty() else ownSound.equals(id, true)
                FilterChip(
                    selected = selected,
                    onClick = {
                        if (id.isEmpty()) {
                            ThemeStudio.clearBundledKeySound(path)
                        } else {
                            if (ownSound.startsWith("asset:")) ThemeStudio.clearBundledKeySound(path)
                            ThemeStudio.set(path, "sound", id)
                            previewSpec(id)
                        }
                    },
                    label = { Text(tr(label), style = MaterialTheme.typography.labelMedium) },
                    shape = CircleShape
                )
            }
        }

        OutlinedButton(
            onClick = { audioLauncher.launch("audio/*") },
            enabled = !importing,
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.AudioFile, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                tr(
                    when {
                        importing -> "Загрузка аудио…"
                        ownSound.startsWith("asset:") -> "Заменить аудиофайл клавиши"
                        else -> "Прикрепить свой аудиофайл (.mp3, .ogg, .wav)"
                    }
                )
            )
        }
    }
}

@Composable
private fun StudioAccordionSection(
    title: String,
    icon: ImageVector,
    expanded: Boolean,
    activeCount: Int,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 420f),
        label = "accordionChevron"
    )
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = cs.surfaceBright,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (expanded) cs.primaryContainer else cs.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = if (expanded) cs.onPrimaryContainer else cs.onSecondaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = tr(title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (activeCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(cs.primaryContainer)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "$activeCount",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = cs.onPrimaryContainer
                        )
                    }
                }
                Icon(
                    Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier
                        .size(22.dp)
                        .rotate(chevronRot)
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 380f)) + fadeIn(),
                exit = shrinkVertically(spring(dampingRatio = 0.85f, stiffness = 420f)) + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content
                )
            }
        }
    }
}

private fun countOwnFields(path: List<String>, fields: List<String>): Int {
    val node = ThemeStudio.target(ThemeStudio.root(), path, create = false) ?: return 0
    var count = 0
    for (f in fields) {
        if (node.has(f) && node.opt(f) != JSONObject.NULL) count++
    }
    return count
}

private fun isPressAnimDisabledObj(obj: JSONObject?): Boolean =
    obj != null && (obj.optBoolean("disabled", false) || !obj.optBoolean("enabled", true))

@Composable
private fun InlineModeSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cs.surfaceContainerLow)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tr(title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface
            )
            if (subtitle != null) {
                Text(
                    text = tr(subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            thumbContent = if (checked) {
                { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
            } else null
        )
    }
}

@Composable
private fun WavyPresetPicker(path: List<String>) {
    val cs = MaterialTheme.colorScheme
    val ownPreset = (ThemeStudio.get(path, "shapePreset") as? String)?.uppercase().orEmpty()
    val effPreset = (ThemeStudio.effectiveWithCascade(path, "shapePreset") as? String)?.uppercase().orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = tr("Фигура Expressive"),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface
            )
            if (ownPreset.isNotEmpty()) {
                TextButton(
                    onClick = { ThemeStudio.set(path, "shapePreset", null) },
                    colors = ButtonDefaults.textButtonColors(contentColor = cs.primary),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text(tr("Сбросить"), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            items(ExpressiveShapePreset.entries, key = { it.id }) { preset ->
                val isSelected = effPreset.equals(preset.id, ignoreCase = true) ||
                    effPreset.equals(preset.name, ignoreCase = true)
                val spec = remember(preset) { WavySpec.of(preset) }
                val scale by animateFloatAsState(
                    if (isSelected) 1f else 0.86f,
                    spring(dampingRatio = 0.55f, stiffness = 480f),
                    label = "studioShapeScale"
                )
                Column(
                    modifier = Modifier
                        .width(68.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isSelected) cs.primaryContainer.copy(alpha = 0.45f) else Color.Transparent)
                        .clickable { ThemeStudio.set(path, "shapePreset", preset.id) }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .wavyBackground(spec, if (isSelected) cs.primary else cs.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(Icons.Rounded.Check, null, tint = cs.onPrimary, modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(
                        text = tr(preset.title),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) cs.primary else cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Слайдер амплитуды волн с безопасной нормализацией:
 * SkinParser трактует значения <= 1f как долю (0..0.25), а > 1f как проценты (2..25 -> /100).
 * Записываем чистую долю 0.00..0.20, чтобы 1% (0.01) не путался с 1.0 (100%).
 */
@Composable
private fun WaveAmplitudeSlider(path: List<String>) {
    val cs = MaterialTheme.colorScheme
    val ownRaw = (ThemeStudio.get(path, "waveAmplitude") as? Number)?.toFloat()
    val effRaw = (ThemeStudio.effectiveWithCascade(path, "waveAmplitude") as? Number)?.toFloat()
    fun normalize(v: Float): Float = (if (v > 1f) v / 100f else v).coerceIn(0f, 0.20f)
    val externalVal = (ownRaw ?: effRaw)?.let(::normalize) ?: 0.06f

    var isDragging by remember(path, ThemeStudio.editDark) { mutableStateOf(false) }
    var local by remember(path, ThemeStudio.editDark) { mutableFloatStateOf(externalVal) }
    var lastCommitMs by remember(path, ThemeStudio.editDark) { mutableLongStateOf(0L) }

    LaunchedEffect(externalVal, isDragging) {
        if (!isDragging) local = externalVal
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = tr("Глубина волн"),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = cs.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (ownRaw == null && effRaw != null) {
                Text(
                    text = tr("Насл."),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (ownRaw != null) cs.primaryContainer else cs.surfaceContainerHighest)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "${(local * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = if (ownRaw != null) cs.onPrimaryContainer else cs.onSurfaceVariant
                )
            }
            if (ownRaw != null) {
                IconButton(
                    onClick = { ThemeStudio.set(path, "waveAmplitude", null) },
                    colors = IconButtonDefaults.iconButtonColors(contentColor = cs.onSurfaceVariant),
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Rounded.RestartAlt, tr("Сбросить"), modifier = Modifier.size(18.dp))
                }
            }
        }
        Slider(
            value = local.coerceIn(0f, 0.20f),
            onValueChange = { v ->
                val now = SystemClock.uptimeMillis()
                if (!isDragging) {
                    isDragging = true
                    ThemeStudio.recordCheckpoint()
                    lastCommitMs = now
                }
                local = v
                if (now - lastCommitMs >= 50L) {
                    lastCommitMs = now
                    ThemeStudio.set(path, "waveAmplitude", (v * 100f).roundToInt() / 100.0, recordUndo = false)
                }
            },
            onValueChangeFinished = {
                ThemeStudio.set(path, "waveAmplitude", (local * 100f).roundToInt() / 100.0, recordUndo = false)
                isDragging = false
            },
            valueRange = 0f..0.20f,
            steps = 19
        )
    }
}

@Composable
private fun CustomLabelField(path: List<String>) {
    val cs = MaterialTheme.colorScheme
    val ownLabel = ThemeStudio.get(path, "label") as? String ?: ""
    var text by remember(path, ThemeStudio.editDark) { mutableStateOf(ownLabel) }
    var checkpointed by remember(path, ThemeStudio.editDark) { mutableStateOf(false) }

    LaunchedEffect(ownLabel) {
        if (ownLabel != text) {
            text = ownLabel
            checkpointed = false
        }
    }

    OutlinedTextField(
        value = text,
        onValueChange = { next ->
            val trimmed = next.take(12)
            if (trimmed == text) return@OutlinedTextField
            if (!checkpointed) {
                ThemeStudio.recordCheckpoint()
                checkpointed = true
            }
            text = trimmed
            ThemeStudio.set(path, "label", trimmed.ifEmpty { null }, recordUndo = false)
        },
        label = { Text(tr("Своя подпись клавиши (до 12 симв.)")) },
        placeholder = { Text(tr("Например: OK, GO, Enter")) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = cs.onSurface,
            unfocusedTextColor = cs.onSurface,
            focusedBorderColor = cs.primary,
            unfocusedBorderColor = cs.outline,
            focusedLabelColor = cs.primary,
            unfocusedLabelColor = cs.onSurfaceVariant,
            focusedPlaceholderColor = cs.onSurfaceVariant,
            unfocusedPlaceholderColor = cs.onSurfaceVariant
        ),
        trailingIcon = if (text.isNotEmpty()) {
            {
                IconButton(
                    onClick = {
                        text = ""
                        checkpointed = false
                        ThemeStudio.set(path, "label", null, recordUndo = true)
                    },
                    colors = IconButtonDefaults.iconButtonColors(contentColor = cs.onSurfaceVariant)
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = tr("Очистить"), modifier = Modifier.size(18.dp))
                }
            }
        } else null,
        modifier = Modifier.fillMaxWidth()
    )
}

// ----------------------------------------------------------------------------
// 3. EXPORTED STUDIO CONTROL PRIMITIVES
// ----------------------------------------------------------------------------

@Composable
internal fun StudioColorRow(
    path: List<String>,
    field: String,
    title: String,
    subtitle: String? = null
) {
    val cs = MaterialTheme.colorScheme
    val own = ThemeStudio.get(path, field) as? String
    val eff = own ?: (ThemeStudio.effectiveWithCascade(path, field) as? String)
    val resolvedArgb = eff?.let { ThemeStudio.resolveDisplayColor(it) }
    var showDialog by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cs.surfaceContainerLow)
            .clickable { showDialog = true }
            .padding(start = 12.dp, end = if (own != null) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StudioCheckerboardBox(
            modifier = Modifier
                .size(36.dp)
                .border(
                    width = 1.dp,
                    color = if (own != null) cs.outline else cs.outlineVariant.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(12.dp)
                ),
            shape = RoundedCornerShape(12.dp)
        ) {
            if (resolvedArgb != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(resolvedArgb))
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tr(title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val statusText = when {
                own != null -> own
                eff != null -> "${tr("Наследуется")} · $eff"
                subtitle != null -> tr(subtitle)
                else -> tr("По умолчанию")
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = if (own != null || eff != null) FontFamily.Monospace else FontFamily.Default
                ),
                color = if (own != null) cs.primary else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (own != null) {
            IconButton(
                onClick = { ThemeStudio.set(path, field, null) },
                colors = IconButtonDefaults.iconButtonColors(contentColor = cs.onSurfaceVariant),
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    Icons.Rounded.RestartAlt,
                    contentDescription = tr("Сбросить"),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    if (showDialog) {
        StudioTokenColorDialog(
            title = title,
            currentRaw = own ?: eff,
            allowClear = own != null,
            onDismiss = { showDialog = false },
            onPick = { picked ->
                ThemeStudio.set(path, field, picked)
                showDialog = false
            }
        )
    }
}

@Composable
internal fun StudioSliderRow(
    path: List<String>,
    field: String,
    title: String,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    steps: Int = 0,
    defaultHint: Float? = null
) = StudioSliderRowImpl(
    path = path,
    field = field,
    title = title,
    range = range,
    unit = unit,
    steps = steps,
    defaultHint = defaultHint,
    mirrorFields = emptyList()
)

@Composable
private fun StudioSliderRowImpl(
    path: List<String>,
    field: String,
    title: String,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    steps: Int = 0,
    defaultHint: Float? = null,
    mirrorFields: List<String> = emptyList()
) {
    val cs = MaterialTheme.colorScheme
    val ownNum = (ThemeStudio.get(path, field) as? Number)?.toFloat()
    val effNum = ownNum ?: (ThemeStudio.effectiveWithCascade(path, field) as? Number)?.toFloat()
    val externalVal = (effNum ?: defaultHint ?: range.start).coerceIn(range.start, range.endInclusive)

    var isDragging by remember(path, field, ThemeStudio.editDark) { mutableStateOf(false) }
    var local by remember(path, field, ThemeStudio.editDark) { mutableFloatStateOf(externalVal) }
    var lastCommitMs by remember(path, field, ThemeStudio.editDark) { mutableLongStateOf(0L) }

    LaunchedEffect(externalVal, isDragging) {
        if (!isDragging) local = externalVal
    }

    fun encode(v: Float): Any = when (unit) {
        "int", "dp", "deg", "ms", "pct_raw" -> v.roundToInt()
        "dp1", "sp" -> (v * 10f).roundToInt() / 10.0
        "pct", "x" -> (v * 100f).roundToInt() / 100.0
        else -> (v * 100f).roundToInt() / 100.0
    }

    fun commitValue(v: Float, recordUndo: Boolean) {
        val encoded = encode(v)
        if (mirrorFields.isEmpty()) {
            ThemeStudio.set(path, field, encoded, recordUndo = recordUndo)
        } else {
            ThemeStudio.update(recordUndo) { o ->
                val t = ThemeStudio.target(o, path, create = true) ?: return@update
                t.put(field, encoded)
                mirrorFields.forEach { mf -> t.put(mf, encoded) }
            }
        }
    }

    fun clearValue() {
        if (mirrorFields.isEmpty()) {
            ThemeStudio.set(path, field, null)
        } else {
            ThemeStudio.update { o ->
                val t = ThemeStudio.target(o, path, create = false) ?: return@update
                t.remove(field)
                mirrorFields.forEach { mf -> t.remove(mf) }
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = tr(title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = cs.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (ownNum == null && effNum != null) {
                Text(
                    text = tr("Насл."),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (ownNum != null) cs.primaryContainer else cs.surfaceContainerHighest)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(
                    text = formatStudioSliderValue(local, unit),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = if (ownNum != null) cs.onPrimaryContainer else cs.onSurfaceVariant
                )
            }
            if (ownNum != null) {
                IconButton(
                    onClick = ::clearValue,
                    colors = IconButtonDefaults.iconButtonColors(contentColor = cs.onSurfaceVariant),
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Rounded.RestartAlt,
                        contentDescription = tr("Сбросить"),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        Slider(
            value = local.coerceIn(range.start, range.endInclusive),
            onValueChange = { v ->
                val now = SystemClock.uptimeMillis()
                if (!isDragging) {
                    isDragging = true
                    ThemeStudio.recordCheckpoint()
                    lastCommitMs = now
                }
                local = v
                if (now - lastCommitMs >= 50L) {
                    lastCommitMs = now
                    commitValue(v, recordUndo = false)
                }
            },
            onValueChangeFinished = {
                commitValue(local, recordUndo = false)
                isDragging = false
            },
            valueRange = range,
            steps = steps
        )
    }
}

private fun formatStudioSliderValue(v: Float, unit: String): String = when (unit) {
    "dp" -> "${v.roundToInt()} dp"
    "dp1" -> String.format(Locale.US, "%.1f dp", v)
    "pct" -> "${(v * 100f).roundToInt()}%"
    "pct_raw" -> "${v.roundToInt()}%"
    "x" -> String.format(Locale.US, "%.2f×", v)
    "int" -> "${v.roundToInt()}"
    "deg" -> "${v.roundToInt()}°"
    "ms" -> "${v.roundToInt()} ms"
    "sp" -> String.format(Locale.US, "%.1f sp", v)
    else -> if (unit.isBlank()) "${v.roundToInt()}" else "${v.roundToInt()} $unit"
}

@Composable
internal fun StudioChoiceRow(
    path: List<String>,
    field: String,
    title: String,
    options: List<Pair<String, String>>
) {
    val cs = MaterialTheme.colorScheme
    val own = (ThemeStudio.get(path, field) as? String).orEmpty()
    val inheritedVal = (ThemeStudio.inherited(path, field) as? String)?.takeIf { it.isNotEmpty() }
        ?: (ThemeStudio.inheritedFromStar(path, field) as? String).orEmpty()
    val hasEmptyOption = options.any { it.first.isEmpty() }

    val isTextTransform = field == "textTransform"
    val isIconStyle = field == "iconStyle"
    val inheritedHasTransform = isTextTransform &&
        (inheritedVal.equals("upper", ignoreCase = true) || inheritedVal.equals("lower", ignoreCase = true))
    val inheritedHasIconStyle = isIconStyle &&
        inheritedVal.isNotEmpty() && !inheritedVal.equals("default", ignoreCase = true)

    val effectiveSelected: String = when {
        !hasEmptyOption -> {
            val raw = own.ifEmpty { inheritedVal }.ifEmpty { options.firstOrNull()?.first.orEmpty() }
            options.firstOrNull { it.first.equals(raw, ignoreCase = true) }?.first ?: raw
        }
        isTextTransform -> when {
            own.equals("none", ignoreCase = true) -> ""
            own.isNotEmpty() -> options.firstOrNull { it.first.equals(own, ignoreCase = true) }?.first ?: own
            inheritedHasTransform -> options.firstOrNull { it.first.equals(inheritedVal, ignoreCase = true) }?.first ?: ""
            else -> ""
        }
        isIconStyle -> when {
            own.equals("default", ignoreCase = true) -> ""
            own.isNotEmpty() -> options.firstOrNull { it.first.equals(own, ignoreCase = true) }?.first ?: own
            inheritedHasIconStyle -> options.firstOrNull { it.first.equals(inheritedVal, ignoreCase = true) }?.first ?: ""
            else -> ""
        }
        else -> options.firstOrNull { it.first.equals(own, ignoreCase = true) }?.first ?: own
    }

    val onPick: (String) -> Unit = { id ->
        val toWrite: String? = when {
            isTextTransform && id.isEmpty() -> if (inheritedHasTransform) "none" else null
            isIconStyle && id.isEmpty() -> if (inheritedHasIconStyle) "default" else null
            else -> id.ifEmpty { null }
        }
        ThemeStudio.set(path, field, toWrite)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = tr(title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (own.isEmpty() && inheritedVal.isNotEmpty()) {
                val inheritedLabel = options.firstOrNull { it.first.equals(inheritedVal, ignoreCase = true) }?.second
                    ?: if (inheritedVal.equals("none", ignoreCase = true) || inheritedVal.equals("default", ignoreCase = true)) "Обычный" else inheritedVal
                Text(
                    text = "${tr("Наследуется")}: ${tr(inheritedLabel)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant
                )
            } else if ((isTextTransform || isIconStyle) && own.isNotEmpty() && inheritedVal.isNotEmpty()) {
                TextButton(
                    onClick = { ThemeStudio.set(path, field, null) },
                    colors = ButtonDefaults.textButtonColors(contentColor = cs.primary),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Rounded.RestartAlt, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr("Сбросить"), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (options.size <= 4) {
            ButtonGroup(
                options = options,
                selected = effectiveSelected,
                onSelect = onPick
            )
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                options.forEach { (id, label) ->
                    val selected = effectiveSelected.equals(id, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { onPick(id) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = cs.secondaryContainer,
                            selectedLabelColor = cs.onSecondaryContainer,
                            labelColor = cs.onSurfaceVariant
                        ),
                        label = {
                            Text(
                                text = tr(label),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        shape = CircleShape
                    )
                }
            }
        }
    }
}

@Composable
internal fun StudioToggleRow(
    path: List<String>,
    field: String,
    title: String,
    subtitle: String? = null
) {
    val cs = MaterialTheme.colorScheme
    val own = ThemeStudio.get(path, field) as? Boolean
    val eff = own ?: (ThemeStudio.effectiveWithCascade(path, field) as? Boolean) ?: false

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cs.surfaceContainerLow)
            .clickable { ThemeStudio.set(path, field, !eff) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tr(title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface
            )
            val subText = when {
                subtitle != null -> tr(subtitle)
                own == null && ThemeStudio.effectiveWithCascade(path, field) != null ->
                    "${tr("Наследуется")}: ${if (eff) tr("Вкл") else tr("Выкл")}"
                else -> null
            }
            if (subText != null) {
                Text(
                    text = subText,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }
        if (own != null) {
            IconButton(
                onClick = { ThemeStudio.set(path, field, null) },
                colors = IconButtonDefaults.iconButtonColors(contentColor = cs.onSurfaceVariant),
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    Icons.Rounded.RestartAlt,
                    contentDescription = tr("Сбросить"),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Switch(
            checked = eff,
            onCheckedChange = { ThemeStudio.set(path, field, it) },
            thumbContent = if (eff) {
                { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
            } else null
        )
    }
}

// ----------------------------------------------------------------------------
// 4. PRO FILL STUDIO (NONE / SOLID / GRADIENT / PATTERN)
// ----------------------------------------------------------------------------

private fun detectFillMode(raw: Any?): String = when (raw) {
    null, JSONObject.NULL -> "none"
    is String -> if (raw.isBlank()) "none" else "solid"
    is JSONArray -> "gradient"
    is JSONObject -> when {
        raw.optString("pattern").isNotBlank() -> "pattern"
        raw.optJSONArray("colors") != null -> "gradient"
        raw.optString("color").isNotBlank() -> "solid"
        else -> "none"
    }
    else -> "none"
}

private fun isExplicitClearFill(raw: Any?): Boolean =
    raw is String && raw.trim().equals("#00000000", ignoreCase = true)

private fun extractPrimaryRawColor(raw: Any?, fallback: String = "#FF6750A4"): String = when (raw) {
    is String -> raw.takeIf { it.isNotBlank() && !isExplicitClearFill(it) } ?: fallback
    is JSONArray -> raw.optString(0).takeIf { it.isNotBlank() } ?: fallback
    is JSONObject -> {
        val arr = raw.optJSONArray("colors")
        if (arr != null && arr.length() > 0) arr.optString(0).takeIf { it.isNotBlank() } ?: fallback
        else raw.optString("color").takeIf { it.isNotBlank() } ?: fallback
    }
    else -> fallback
}

private fun extractColorList(raw: Any?, fallbackPrimary: String, fallbackSecondary: String): List<String> = when (raw) {
    is JSONArray -> (0 until raw.length()).mapNotNull { raw.optString(it).takeIf(String::isNotBlank) }
    is JSONObject -> {
        val arr = raw.optJSONArray("colors")
        if (arr != null) (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
        else listOfNotNull(raw.optString("color").takeIf(String::isNotBlank))
    }
    is String -> listOfNotNull(raw.takeIf { it.isNotBlank() && !isExplicitClearFill(it) })
    else -> emptyList()
}.let { list ->
    when {
        list.size >= 2 -> list
        list.size == 1 -> listOf(list[0], fallbackSecondary)
        else -> listOf(fallbackPrimary, fallbackSecondary)
    }
}

@Composable
internal fun StudioFillEditor(
    path: List<String>,
    field: String,
    title: String
) {
    val cs = MaterialTheme.colorScheme
    val own = ThemeStudio.get(path, field)
    val inheritedVal = ThemeStudio.inherited(path, field) ?: ThemeStudio.inheritedFromStar(path, field)
    val ownMode = when {
        own == null -> null
        isExplicitClearFill(own) -> "none"
        else -> detectFillMode(own)
    }
    val selectedMode = ownMode ?: if (inheritedVal != null) "" else "none"

    val defaultPrimary = cs.primary.toArgb().let(::studioColorHex)
    val defaultSecondary = cs.tertiary.toArgb().let(::studioColorHex)

    // Диалог выбора цвета/токена для заливки (индекс -1 = solid, >= 0 = цвет в массиве градиента/узора)
    var editingColorIndex by remember { mutableIntStateOf(-2) }
    var editingColorCurrent by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = tr(title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = cs.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (own != null) {
                TextButton(
                    onClick = { ThemeStudio.set(path, field, null) },
                    colors = ButtonDefaults.textButtonColors(contentColor = cs.primary),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Rounded.RestartAlt, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr("Сбросить"), style = MaterialTheme.typography.labelMedium)
                }
            } else if (inheritedVal != null) {
                val inhMode = when {
                    isExplicitClearFill(inheritedVal) -> tr("Прозрач.")
                    detectFillMode(inheritedVal) == "solid" -> tr("Цвет")
                    detectFillMode(inheritedVal) == "gradient" -> tr("Градиент")
                    detectFillMode(inheritedVal) == "pattern" -> tr("Узор")
                    else -> ""
                }
                if (inhMode.isNotEmpty()) {
                    Text(
                        text = "${tr("Наследуется")}: $inhMode",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        }

        ButtonGroup(
            options = listOf(
                "none" to if (inheritedVal != null) "Прозрач." else "Нет",
                "solid" to "Цвет",
                "gradient" to "Градиент",
                "pattern" to "Узор"
            ),
            selected = selectedMode,
            onSelect = { nextMode ->
                if (nextMode == selectedMode && own != null) return@ButtonGroup
                val seedSource = if (isExplicitClearFill(own)) inheritedVal else (own ?: inheritedVal)
                val seedPrimary = extractPrimaryRawColor(seedSource, defaultPrimary)
                when (nextMode) {
                    "none" -> {
                        if (inheritedVal != null) ThemeStudio.set(path, field, "#00000000")
                        else ThemeStudio.set(path, field, null)
                    }
                    "solid" -> ThemeStudio.set(path, field, seedPrimary)
                    "gradient" -> {
                        val cols = extractColorList(seedSource, seedPrimary, defaultSecondary).take(8)
                        val obj = JSONObject()
                            .put("type", "linear")
                            .put("angle", 90)
                            .put("colors", JSONArray(cols))
                        ThemeStudio.set(path, field, obj)
                    }
                    "pattern" -> {
                        val cols = extractColorList(seedSource, seedPrimary, defaultSecondary).take(6)
                        val obj = JSONObject()
                            .put("pattern", "pixels")
                            .put("colors", JSONArray(cols))
                            .put("cell", 3)
                            .put("seed", 7)
                        ThemeStudio.set(path, field, obj)
                    }
                }
            }
        )

        if (selectedMode == "none" && isExplicitClearFill(own)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(cs.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioCheckerboardBox(
                    modifier = Modifier
                        .size(28.dp)
                        .border(1.dp, cs.outlineVariant, RoundedCornerShape(8.dp)),
                    shape = RoundedCornerShape(8.dp)
                ) {}
                Text(
                    text = tr("Заливка прозрачная (перекрывает наследуемую)"),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        when (selectedMode) {
            "solid" -> {
                val rawStr = extractPrimaryRawColor(own, defaultPrimary)
                val resolved = ThemeStudio.resolveDisplayColor(rawStr)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cs.surfaceContainerLow)
                        .clickable {
                            editingColorIndex = -1
                            editingColorCurrent = rawStr
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StudioCheckerboardBox(
                        modifier = Modifier
                            .size(36.dp)
                            .border(1.dp, cs.outline, RoundedCornerShape(12.dp)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (resolved != null) {
                            Box(Modifier.fillMaxSize().background(Color(resolved)))
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = rawStr,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSurface
                        )
                        Text(
                            text = tr("Нажмите, чтобы выбрать цвет или \$переменную"),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }

            "gradient" -> {
                val gradObj = when (own) {
                    is JSONObject -> own
                    is JSONArray -> JSONObject().put("type", "linear").put("angle", 90).put("colors", own)
                    else -> JSONObject().put("type", "linear").put("angle", 90).put("colors", JSONArray(listOf(defaultPrimary, defaultSecondary)))
                }
                val gradType = gradObj.optString("type", "linear").lowercase().let {
                    if (it in setOf("linear", "radial", "sweep")) it else "linear"
                }
                val angle = gradObj.optDouble("angle", 90.0).toFloat().coerceIn(0f, 360f)
                val rawColors = extractColorList(gradObj, defaultPrimary, defaultSecondary).take(8)
                val stopsArr = gradObj.optJSONArray("stops")
                val hasCustomStops = stopsArr != null && stopsArr.length() == rawColors.size
                val stopsList = if (hasCustomStops) {
                    (0 until rawColors.size).map { i ->
                        stopsArr!!.optDouble(i, i.toDouble() / (rawColors.size - 1).coerceAtLeast(1))
                            .toFloat()
                            .coerceIn(0f, 1f)
                    }
                } else null

                fun writeGradient(
                    newType: String = gradType,
                    newAngle: Float = angle,
                    newColors: List<String> = rawColors,
                    newStops: List<Float>? = stopsList,
                    recordUndo: Boolean = true
                ) {
                    val obj = JSONObject()
                        .put("type", newType)
                        .put("angle", newAngle.roundToInt())
                        .put("colors", JSONArray(newColors))
                    if (newStops != null && newStops.size == newColors.size) {
                        val sa = JSONArray()
                        newStops.forEach { sa.put((it * 100f).roundToInt() / 100.0) }
                        obj.put("stops", sa)
                    }
                    ThemeStudio.set(path, field, obj, recordUndo = recordUndo)
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Живой предпросмотр градиента
                        val resolvedColors = rawColors.map { Color(ThemeStudio.resolveDisplayColor(it) ?: 0xFF888888.toInt()) }
                        val skinGradient = remember(resolvedColors, angle, gradType, stopsList) {
                            SkinFill.Gradient(
                                colors = if (resolvedColors.size >= 2) resolvedColors else resolvedColors + resolvedColors,
                                angle = angle,
                                radial = gradType == "radial",
                                sweep = gradType == "sweep",
                                stops = stopsList
                            )
                        }
                        StudioCheckerboardBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                                .border(1.dp, cs.outlineVariant, RoundedCornerShape(14.dp)),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawRect(skinGradient.brush(Rect(Offset.Zero, size)))
                            }
                        }

                        // Тип градиента
                        ButtonGroup(
                            options = listOf(
                                "linear" to "Линейный",
                                "radial" to "Радиальный",
                                "sweep" to "Конусный"
                            ),
                            selected = gradType,
                            onSelect = { writeGradient(newType = it) }
                        )

                        // Угол для линейного градиента
                        if (gradType == "linear") {
                            var angleDragging by remember(path, field, ThemeStudio.editDark) { mutableStateOf(false) }
                            var localAngle by remember(path, field, ThemeStudio.editDark) { mutableFloatStateOf(angle) }
                            var lastAngleMs by remember(path, field, ThemeStudio.editDark) { mutableLongStateOf(0L) }
                            LaunchedEffect(angle, angleDragging) {
                                if (!angleDragging) localAngle = angle
                            }
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(tr("Угол градиента"), style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                                    Text(
                                        "${localAngle.roundToInt()}°",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = cs.primary
                                    )
                                }
                                Slider(
                                    value = localAngle.coerceIn(0f, 360f),
                                    onValueChange = { v ->
                                        val now = SystemClock.uptimeMillis()
                                        if (!angleDragging) {
                                            angleDragging = true
                                            ThemeStudio.recordCheckpoint()
                                            lastAngleMs = now
                                        }
                                        localAngle = v
                                        if (now - lastAngleMs >= 50L) {
                                            lastAngleMs = now
                                            writeGradient(newAngle = v, recordUndo = false)
                                        }
                                    },
                                    onValueChangeFinished = {
                                        writeGradient(newAngle = localAngle, recordUndo = false)
                                        angleDragging = false
                                    },
                                    valueRange = 0f..360f
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(0, 45, 90, 135, 180, 270).forEach { deg ->
                                        val isCur = abs(localAngle - deg) < 1.5f
                                        Surface(
                                            shape = CircleShape,
                                            color = if (isCur) cs.primaryContainer else cs.surfaceContainerHighest,
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable {
                                                    localAngle = deg.toFloat()
                                                    writeGradient(newAngle = deg.toFloat())
                                                }
                                        ) {
                                            Text(
                                                text = "$deg°",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isCur) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                                modifier = Modifier.padding(vertical = 5.dp),
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Точки цвета градиента (до 8)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${tr("Цвета градиента")} (${rawColors.size}/8)",
                                style = MaterialTheme.typography.labelLarge,
                                color = cs.onSurface
                            )
                            if (rawColors.size < 8) {
                                FilledTonalButton(
                                    onClick = {
                                        val nextColors = rawColors + rawColors.last()
                                        val nextStops = if (stopsList != null) {
                                            (0 until nextColors.size).map { i ->
                                                i.toFloat() / (nextColors.size - 1).coerceAtLeast(1)
                                            }
                                        } else null
                                        writeGradient(newColors = nextColors, newStops = nextStops)
                                    },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = cs.secondaryContainer,
                                        contentColor = cs.onSecondaryContainer
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    shape = CircleShape
                                ) {
                                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(tr("Цвет"), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rawColors.forEachIndexed { idx, rawCol ->
                                val argb = ThemeStudio.resolveDisplayColor(rawCol) ?: 0xFF888888.toInt()
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = cs.surfaceBright,
                                    border = BorderStroke(1.dp, cs.outlineVariant),
                                    modifier = Modifier.clickable {
                                        editingColorIndex = idx
                                        editingColorCurrent = rawCol
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 6.dp, end = if (rawColors.size > 2) 6.dp else 10.dp, top = 5.dp, bottom = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        StudioCheckerboardBox(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .border(1.dp, cs.outlineVariant, CircleShape),
                                            shape = CircleShape
                                        ) {
                                            Box(Modifier.fillMaxSize().background(Color(argb)))
                                        }
                                        Text(
                                            text = rawCol,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = cs.onSurface,
                                            maxLines = 1
                                        )
                                        if (rawColors.size > 2) {
                                            Box(
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(cs.surfaceContainerHighest)
                                                    .clickable {
                                                        val nextColors = rawColors.toMutableList().apply { removeAt(idx) }
                                                        val nextStops = stopsList?.toMutableList()?.apply { removeAt(idx) }
                                                        writeGradient(newColors = nextColors, newStops = nextStops)
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = tr("Удалить"),
                                                    modifier = Modifier.size(14.dp),
                                                    tint = cs.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Свои позиции остановок (stops)
                        InlineModeSwitchRow(
                            title = "Свои позиции цветов (stops)",
                            checked = hasCustomStops,
                            onCheckedChange = { enabled ->
                                val nextStops = if (enabled) {
                                    (0 until rawColors.size).map { i ->
                                        i.toFloat() / (rawColors.size - 1).coerceAtLeast(1)
                                    }
                                } else null
                                writeGradient(newStops = nextStops)
                            }
                        )

                        if (hasCustomStops && stopsList != null) {
                            stopsList.forEachIndexed { idx, stopVal ->
                                key(idx, stopsList.size) {
                                    val minStop = if (idx > 0) (stopsList[idx - 1] + 0.01f).coerceAtMost(1f) else 0f
                                    val maxStop = if (idx < stopsList.lastIndex) (stopsList[idx + 1] - 0.01f).coerceAtLeast(minStop) else 1f
                                    var stopDragging by remember(path, field, ThemeStudio.editDark) { mutableStateOf(false) }
                                    var localStop by remember(path, field, ThemeStudio.editDark) { mutableFloatStateOf(stopVal.coerceIn(0f, 1f)) }
                                    var lastStopMs by remember(path, field, ThemeStudio.editDark) { mutableLongStateOf(0L) }
                                    val swatchColor = Color(ThemeStudio.resolveDisplayColor(rawColors[idx]) ?: 0xFF888888.toInt())

                                    LaunchedEffect(stopVal, stopDragging) {
                                        if (!stopDragging) localStop = stopVal.coerceIn(0f, 1f)
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(18.dp)
                                                .clip(CircleShape)
                                                .background(swatchColor)
                                                .border(1.dp, cs.outline, CircleShape)
                                        )
                                        Slider(
                                            value = localStop.coerceIn(0f, 1f),
                                            onValueChange = { rawV ->
                                                val clamped = rawV.coerceIn(minStop, maxStop)
                                                val now = SystemClock.uptimeMillis()
                                                if (!stopDragging) {
                                                    stopDragging = true
                                                    ThemeStudio.recordCheckpoint()
                                                    lastStopMs = now
                                                }
                                                localStop = clamped
                                                if (now - lastStopMs >= 50L) {
                                                    lastStopMs = now
                                                    val updated = stopsList.toMutableList().apply { this[idx] = clamped }
                                                    writeGradient(newStops = updated, recordUndo = false)
                                                }
                                            },
                                            onValueChangeFinished = {
                                                val clamped = localStop.coerceIn(minStop, maxStop)
                                                localStop = clamped
                                                val updated = stopsList.toMutableList().apply { this[idx] = clamped }
                                                writeGradient(newStops = updated, recordUndo = false)
                                                stopDragging = false
                                            },
                                            valueRange = 0f..1f,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "${(localStop * 100f).roundToInt()}%",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = cs.onSurfaceVariant,
                                            modifier = Modifier.width(36.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            "pattern" -> {
                val patObj = (own as? JSONObject) ?: JSONObject()
                    .put("pattern", "pixels")
                    .put("colors", JSONArray(listOf(defaultPrimary, defaultSecondary)))
                    .put("cell", 3)
                    .put("seed", 7)
                val kind = patObj.optString("pattern", "pixels").lowercase().let { k ->
                    if (PATTERN_OPTIONS.any { it.first == k }) k else "pixels"
                }
                val rawColors = extractColorList(patObj, defaultPrimary, defaultSecondary).take(6)
                val cell = patObj.optDouble("cell", 3.0).toFloat().coerceIn(1f, 24f)
                val seed = patObj.optInt("seed", 7).coerceIn(0, 999)

                fun writePattern(
                    newKind: String = kind,
                    newColors: List<String> = rawColors,
                    newCell: Float = cell,
                    newSeed: Int = seed,
                    recordUndo: Boolean = true
                ) {
                    val obj = JSONObject()
                        .put("pattern", newKind)
                        .put("colors", JSONArray(newColors))
                        .put("cell", (newCell * 10f).roundToInt() / 10.0)
                        .put("seed", newSeed)
                    ThemeStudio.set(path, field, obj, recordUndo = recordUndo)
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Живой предпросмотр узора
                        val resolvedColors = rawColors.map { Color(ThemeStudio.resolveDisplayColor(it) ?: 0xFF888888.toInt()) }
                        val skinPattern = remember(kind, resolvedColors, cell, seed) {
                            SkinFill.Pattern(
                                kind = kind,
                                colors = if (resolvedColors.size >= 2) resolvedColors else resolvedColors + resolvedColors,
                                cell = cell,
                                seed = seed
                            )
                        }
                        StudioCheckerboardBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .border(1.dp, cs.outlineVariant, RoundedCornerShape(14.dp)),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawRect(PatternTiles.brush(skinPattern))
                            }
                        }

                        // Все 8 типов узоров
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PATTERN_OPTIONS.forEach { (id, label) ->
                                FilterChip(
                                    selected = kind == id,
                                    onClick = { writePattern(newKind = id) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = cs.secondaryContainer,
                                        selectedLabelColor = cs.onSecondaryContainer,
                                        labelColor = cs.onSurfaceVariant
                                    ),
                                    label = { Text(tr(label), style = MaterialTheme.typography.labelMedium) },
                                    shape = CircleShape
                                )
                            }
                        }

                        // Цвета узора (до 6)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${tr("Цвета узора")} (${rawColors.size}/6)",
                                style = MaterialTheme.typography.labelLarge,
                                color = cs.onSurface
                            )
                            if (rawColors.size < 6) {
                                FilledTonalButton(
                                    onClick = { writePattern(newColors = rawColors + rawColors.last()) },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = cs.secondaryContainer,
                                        contentColor = cs.onSecondaryContainer
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    shape = CircleShape
                                ) {
                                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(tr("Цвет"), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rawColors.forEachIndexed { idx, rawCol ->
                                val argb = ThemeStudio.resolveDisplayColor(rawCol) ?: 0xFF888888.toInt()
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = cs.surfaceBright,
                                    border = BorderStroke(1.dp, cs.outlineVariant),
                                    modifier = Modifier.clickable {
                                        editingColorIndex = idx
                                        editingColorCurrent = rawCol
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 6.dp, end = if (rawColors.size > 2) 6.dp else 10.dp, top = 5.dp, bottom = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        StudioCheckerboardBox(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .border(1.dp, cs.outlineVariant, CircleShape),
                                            shape = CircleShape
                                        ) {
                                            Box(Modifier.fillMaxSize().background(Color(argb)))
                                        }
                                        Text(
                                            text = rawCol,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = cs.onSurface
                                        )
                                        if (rawColors.size > 2) {
                                            Box(
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(cs.surfaceContainerHighest)
                                                    .clickable {
                                                        val next = rawColors.toMutableList().apply { removeAt(idx) }
                                                        writePattern(newColors = next)
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = tr("Удалить"),
                                                    modifier = Modifier.size(14.dp),
                                                    tint = cs.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Размер клетки (1..24 dp)
                        var cellDragging by remember(path, field, ThemeStudio.editDark) { mutableStateOf(false) }
                        var localCell by remember(path, field, ThemeStudio.editDark) { mutableFloatStateOf(cell) }
                        var lastCellMs by remember(path, field, ThemeStudio.editDark) { mutableLongStateOf(0L) }
                        LaunchedEffect(cell, cellDragging) {
                            if (!cellDragging) localCell = cell
                        }
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(tr("Размер клетки"), style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                                Text(
                                    String.format(Locale.US, "%.1f dp", localCell),
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = cs.primary
                                )
                            }
                            Slider(
                                value = localCell.coerceIn(1f, 24f),
                                onValueChange = { v ->
                                    val now = SystemClock.uptimeMillis()
                                    if (!cellDragging) {
                                        cellDragging = true
                                        ThemeStudio.recordCheckpoint()
                                        lastCellMs = now
                                    }
                                    localCell = v
                                    if (now - lastCellMs >= 50L) {
                                        lastCellMs = now
                                        writePattern(newCell = v, recordUndo = false)
                                    }
                                },
                                onValueChangeFinished = {
                                    writePattern(newCell = localCell, recordUndo = false)
                                    cellDragging = false
                                },
                                valueRange = 1f..24f
                            )
                        }

                        // Зерно случайности (seed) + кнопка «Случайный seed»
                        var seedDragging by remember(path, field, ThemeStudio.editDark) { mutableStateOf(false) }
                        var localSeed by remember(path, field, ThemeStudio.editDark) { mutableFloatStateOf(seed.toFloat()) }
                        var lastSeedMs by remember(path, field, ThemeStudio.editDark) { mutableLongStateOf(0L) }
                        LaunchedEffect(seed, seedDragging) {
                            if (!seedDragging) localSeed = seed.toFloat()
                        }
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(tr("Seed (вариант узора)"), style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "#${localSeed.roundToInt()}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = cs.primary
                                    )
                                    FilledTonalIconButton(
                                        onClick = {
                                            val rnd = Random.nextInt(1, 999)
                                            localSeed = rnd.toFloat()
                                            writePattern(newSeed = rnd)
                                        },
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = cs.secondaryContainer,
                                            contentColor = cs.onSecondaryContainer
                                        ),
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Shuffle,
                                            contentDescription = tr("Случайный seed"),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            Slider(
                                value = localSeed.coerceIn(0f, 999f),
                                onValueChange = { v ->
                                    val now = SystemClock.uptimeMillis()
                                    if (!seedDragging) {
                                        seedDragging = true
                                        ThemeStudio.recordCheckpoint()
                                        lastSeedMs = now
                                    }
                                    localSeed = v
                                    if (now - lastSeedMs >= 50L) {
                                        lastSeedMs = now
                                        writePattern(newSeed = v.roundToInt(), recordUndo = false)
                                    }
                                },
                                onValueChangeFinished = {
                                    writePattern(newSeed = localSeed.roundToInt(), recordUndo = false)
                                    seedDragging = false
                                },
                                valueRange = 0f..999f
                            )
                        }
                    }
                }
            }
        }
    }

    // Общий диалог выбора цвета/токена для всех режимов StudioFillEditor
    if (editingColorIndex >= -1) {
        StudioTokenColorDialog(
            title = title,
            currentRaw = editingColorCurrent,
            allowClear = editingColorIndex == -1,
            onDismiss = { editingColorIndex = -2 },
            onPick = { picked ->
                when {
                    editingColorIndex == -1 -> ThemeStudio.set(path, field, picked)
                    picked != null && (selectedMode == "gradient" || selectedMode == "pattern") -> {
                        val obj = when (own) {
                            is JSONObject -> JSONObject(own.toString())
                            is JSONArray -> JSONObject().put("type", "linear").put("angle", 90).put("colors", JSONArray(own.toString()))
                            else -> null
                        }
                        if (obj != null) {
                            val cols = extractColorList(obj, defaultPrimary, defaultSecondary).toMutableList()
                            if (editingColorIndex in cols.indices) {
                                cols[editingColorIndex] = picked
                                obj.put("colors", JSONArray(cols))
                                ThemeStudio.set(path, field, obj)
                            }
                        }
                    }
                }
                editingColorIndex = -2
            }
        )
    }
}

// ----------------------------------------------------------------------------
// 5. VARIABLE-AWARE COLOR PICKER DIALOG (HSV+ALPHA + $VAR TOKENS)
// ----------------------------------------------------------------------------

private data class ParsedTokenExpr(
    val varName: String,
    val lightnessDelta: Int,
    val alphaPct: Int
)

private fun parseTokenExpr(raw: String?): ParsedTokenExpr? {
    val s = raw?.trim() ?: return null
    if (!s.startsWith("$")) return null
    val m = TOKEN_PARSE_REGEX.matchEntire(s) ?: return null
    val name = m.groupValues[1]
    val sign = m.groupValues[2]
    val deltaVal = m.groupValues[3].toFloatOrNull()?.roundToInt() ?: 0
    val lightness = when (sign) {
        "+" -> deltaVal.coerceIn(0, 40)
        "-" -> -deltaVal.coerceIn(0, 40)
        else -> 0
    }
    val alphaRaw = m.groupValues[4]
    val alphaPct = if (alphaRaw.isEmpty()) 100 else {
        val parsed = if (alphaRaw.endsWith("%")) {
            alphaRaw.dropLast(1).toFloatOrNull() ?: 100f
        } else {
            val f = alphaRaw.toFloatOrNull() ?: 1f
            if (f <= 1f) f * 100f else f
        }
        parsed.roundToInt().coerceIn(5, 100)
    }
    return ParsedTokenExpr(name, lightness, alphaPct)
}

private fun buildTokenExpr(varName: String, lightnessDelta: Int, alphaPct: Int): String = buildString {
    append('$').append(varName)
    if (lightnessDelta != 0) {
        append(if (lightnessDelta > 0) '+' else '-')
        append(abs(lightnessDelta))
        append('%')
    }
    if (alphaPct in 5..99) {
        append('@').append(alphaPct).append('%')
    }
}

@Composable
internal fun StudioTokenColorDialog(
    title: String,
    currentRaw: String?,
    allowClear: Boolean = true,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val vars = ThemeStudio.varsMap()
    val parsedToken = remember(currentRaw) { parseTokenExpr(currentRaw) }
    val initialArgb = remember(currentRaw) {
        ThemeStudio.resolveDisplayColor(currentRaw) ?: 0xFF6750A4.toInt()
    }

    var activeTab by remember(currentRaw) { mutableIntStateOf(if (parsedToken != null) 1 else 0) }

    // Состояние вкладки «Цвет» (HSV + Alpha + HEX)
    val startHsv = remember(initialArgb) {
        FloatArray(3).also { AndroidColor.colorToHSV(initialArgb, it) }
    }
    var h by remember(initialArgb) { mutableFloatStateOf(startHsv[0]) }
    var s by remember(initialArgb) { mutableFloatStateOf(startHsv[1]) }
    var v by remember(initialArgb) { mutableFloatStateOf(startHsv[2]) }
    var alpha by remember(initialArgb) { mutableFloatStateOf(((initialArgb ushr 24) and 0xFF) / 255f) }
    val pickedColor = hsvColor(h, s, v).copy(alpha = alpha)

    fun formatHexInput(c: Color): String {
        val argb = c.toArgb()
        val a = (argb ushr 24) and 0xFF
        return if (a == 0xFF) String.format(Locale.US, "%06X", argb and 0xFFFFFF)
        else String.format(Locale.US, "%08X", argb)
    }

    var hexText by remember(initialArgb) { mutableStateOf(formatHexInput(pickedColor)) }

    fun syncHexFromHsv() {
        hexText = formatHexInput(hsvColor(h, s, v).copy(alpha = alpha))
    }

    fun applyArgbToHsv(argb: Int, updateAlpha: Boolean) {
        val tmp = FloatArray(3)
        AndroidColor.colorToHSV(argb, tmp)
        h = tmp[0]
        s = tmp[1]
        v = tmp[2]
        if (updateAlpha) {
            alpha = ((argb ushr 24) and 0xFF) / 255f
        } else if (alpha < 0.05f) {
            alpha = 1f
        }
        syncHexFromHsv()
    }

    // Состояние вкладки «Переменные ($var)»
    var selectedVar by remember(currentRaw, vars) {
        mutableStateOf(
            parsedToken?.varName?.takeIf { it in vars }
                ?: vars.keys.firstOrNull().orEmpty()
        )
    }
    var lightnessDelta by remember(currentRaw) { mutableFloatStateOf((parsedToken?.lightnessDelta ?: 0).toFloat()) }
    var tokenAlphaPct by remember(currentRaw) { mutableFloatStateOf((parsedToken?.alphaPct ?: 100).toFloat()) }

    val tokenExpr = if (selectedVar.isNotEmpty()) {
        buildTokenExpr(selectedVar, lightnessDelta.roundToInt(), tokenAlphaPct.roundToInt())
    } else ""

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = cs.surfaceContainerHigh,
        titleContentColor = cs.onSurface,
        textContentColor = cs.onSurfaceVariant,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = tr(title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = cs.onSurface
                )
                ButtonGroup(
                    options = listOf(
                        "color" to "Цвет",
                        "var" to "Переменные (\$var)"
                    ),
                    selected = if (activeTab == 0) "color" else "var",
                    onSelect = { activeTab = if (it == "color") 0 else 1 }
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (activeTab == 0) {
                    // ---- Вкладка «Цвет» ----
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        StudioCheckerboardBox(
                            modifier = Modifier
                                .size(64.dp)
                                .border(1.5.dp, cs.outline, RoundedCornerShape(20.dp)),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(pickedColor),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    tr("Аа"),
                                    color = contentColorFor(pickedColor),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 18.sp
                                )
                            }
                        }
                        OutlinedTextField(
                            value = hexText,
                            onValueChange = { input ->
                                val clean = input.removePrefix("#")
                                    .uppercase(Locale.US)
                                    .filter { it in "0123456789ABCDEF" }
                                    .take(8)
                                hexText = clean
                                when (clean.length) {
                                    6 -> {
                                        val rgb = clean.toLong(16).toInt()
                                        if (alpha < 0.05f) alpha = 1f
                                        val argb = ((alpha * 255f).roundToInt().coerceIn(0, 255) shl 24) or rgb
                                        val tmp = FloatArray(3)
                                        AndroidColor.colorToHSV(argb, tmp)
                                        h = tmp[0]; s = tmp[1]; v = tmp[2]
                                    }
                                    8 -> {
                                        val argb = clean.toLong(16).toInt()
                                        val tmp = FloatArray(3)
                                        AndroidColor.colorToHSV(argb, tmp)
                                        h = tmp[0]; s = tmp[1]; v = tmp[2]
                                        alpha = ((argb ushr 24) and 0xFF) / 255f
                                    }
                                }
                            },
                            prefix = { Text("#", color = cs.onSurfaceVariant) },
                            label = { Text("HEX / AARRGGBB") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = cs.onSurface,
                                unfocusedTextColor = cs.onSurface,
                                focusedBorderColor = cs.primary,
                                unfocusedBorderColor = cs.outline,
                                focusedLabelColor = cs.primary,
                                unfocusedLabelColor = cs.onSurfaceVariant
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text(tr("Оттенок"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    GradientBar(
                        value = h / 360f,
                        brush = remember { Brush.horizontalGradient((0..6).map { hsvColor(it * 60f, 1f, 1f) }) },
                        thumb = hsvColor(h, 1f, 1f)
                    ) {
                        h = it * 360f
                        syncHexFromHsv()
                    }

                    Text(tr("Насыщенность"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    GradientBar(
                        value = s,
                        brush = Brush.horizontalGradient(listOf(hsvColor(h, 0f, v), hsvColor(h, 1f, v))),
                        thumb = hsvColor(h, s, v)
                    ) {
                        s = it
                        syncHexFromHsv()
                    }

                    Text(tr("Яркость"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    GradientBar(
                        value = v,
                        brush = Brush.horizontalGradient(listOf(Color.Black, hsvColor(h, s, 1f))),
                        thumb = hsvColor(h, s, v)
                    ) {
                        v = it
                        syncHexFromHsv()
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${tr("Непрозрачность")} · ${(alpha * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = cs.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(100, 75, 50, 25, 0).forEach { pct ->
                                val isCur = abs((alpha * 100f).roundToInt() - pct) <= 1
                                Surface(
                                    shape = CircleShape,
                                    color = if (isCur) cs.primaryContainer else cs.surfaceContainerHighest,
                                    modifier = Modifier.clickable {
                                        alpha = pct / 100f
                                        syncHexFromHsv()
                                    }
                                ) {
                                    Text(
                                        "$pct%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isCur) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                    StudioCheckerboardBox(
                        modifier = Modifier.fillMaxWidth(),
                        shape = CircleShape
                    ) {
                        GradientBar(
                            value = alpha,
                            brush = Brush.horizontalGradient(listOf(hsvColor(h, s, v).copy(alpha = 0f), hsvColor(h, s, v))),
                            thumb = pickedColor
                        ) {
                            alpha = it
                            syncHexFromHsv()
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SWATCHES.chunked(6).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                row.forEach { c ->
                                    ColorDot(
                                        color = Color(c),
                                        selected = c == hsvColor(h, s, v).toArgb(),
                                        size = 36.dp
                                    ) {
                                        applyArgbToHsv(c, updateAlpha = false)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // ---- Вкладка «Переменные ($var)» ----
                    if (vars.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = cs.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    tr("Нет цветовых переменных"),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onSurface
                                )
                                Text(
                                    tr("Создайте переменные (\$accent, \$key, \$bg…) во вкладке «Палитра», чтобы быстро перекрашивать всю тему одним кликом."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        // Список доступных переменных
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            vars.forEach { (name, rawVal) ->
                                val isSel = selectedVar == name
                                val resolved = ThemeStudio.resolveDisplayColor(rawVal)
                                val bg by animateColorAsState(
                                    if (isSel) cs.primaryContainer else cs.surfaceContainerLow,
                                    label = "varPickBg"
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(bg)
                                        .border(
                                            width = if (isSel) 1.5.dp else 1.dp,
                                            color = if (isSel) cs.primary else cs.outlineVariant.copy(alpha = 0.5f),
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        .clickable { selectedVar = name }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    StudioCheckerboardBox(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .border(1.dp, cs.outlineVariant, CircleShape),
                                        shape = CircleShape
                                    ) {
                                        if (resolved != null) {
                                            Box(Modifier.fillMaxSize().background(Color(resolved)))
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "\$$name",
                                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSel) cs.onPrimaryContainer else cs.onSurface
                                        )
                                        Text(
                                            text = rawVal,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = if (isSel) cs.onPrimaryContainer.copy(alpha = 0.78f) else cs.onSurfaceVariant
                                        )
                                    }
                                    if (isSel) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = cs.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Модификаторы светлоты и прозрачности + живое превью результата
                        if (selectedVar.isNotEmpty()) {
                            val baseArgb = ThemeStudio.resolveDisplayColor("\$$selectedVar")
                            val finalArgb = ThemeStudio.resolveDisplayColor(tokenExpr)

                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = cs.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        // До -> После
                                        StudioCheckerboardBox(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .border(1.dp, cs.outlineVariant, RoundedCornerShape(12.dp)),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            if (baseArgb != null) Box(Modifier.fillMaxSize().background(Color(baseArgb)))
                                        }
                                        Icon(
                                            Icons.AutoMirrored.Rounded.ArrowForward,
                                            contentDescription = null,
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        StudioCheckerboardBox(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .border(1.5.dp, cs.primary, RoundedCornerShape(14.dp)),
                                            shape = RoundedCornerShape(14.dp)
                                        ) {
                                            if (finalArgb != null) Box(Modifier.fillMaxSize().background(Color(finalArgb)))
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = tokenExpr,
                                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
                                                fontWeight = FontWeight.ExtraBold,
                                                color = cs.primary
                                            )
                                            if (finalArgb != null) {
                                                Text(
                                                    text = studioColorHex(finalArgb),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                    color = cs.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }

                                    // Светлота (-40% .. +40%)
                                    Column {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(tr("Светлота"), style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                val ld = lightnessDelta.roundToInt()
                                                Text(
                                                    text = if (ld > 0) "+$ld%" else "$ld%",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                    fontWeight = FontWeight.Bold,
                                                    color = cs.primary
                                                )
                                                if (ld != 0) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = cs.surfaceContainerHighest,
                                                        modifier = Modifier.clickable { lightnessDelta = 0f }
                                                    ) {
                                                        Text(
                                                            "0%",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = cs.onSurfaceVariant,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Slider(
                                            value = lightnessDelta,
                                            onValueChange = { lightnessDelta = it },
                                            valueRange = -40f..40f
                                        )
                                    }

                                    // Прозрачность (5% .. 100%)
                                    Column {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(tr("Непрозрачность"), style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                val ap = tokenAlphaPct.roundToInt()
                                                Text(
                                                    text = "$ap%",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                    fontWeight = FontWeight.Bold,
                                                    color = cs.primary
                                                )
                                                if (ap != 100) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = cs.surfaceContainerHighest,
                                                        modifier = Modifier.clickable { tokenAlphaPct = 100f }
                                                    ) {
                                                        Text(
                                                            "100%",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = cs.onSurfaceVariant,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Slider(
                                            value = tokenAlphaPct,
                                            onValueChange = { tokenAlphaPct = it },
                                            valueRange = 5f..100f
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val result = if (activeTab == 1 && tokenExpr.isNotEmpty()) {
                        tokenExpr
                    } else {
                        studioColorHex(pickedColor.toArgb())
                    }
                    onPick(result)
                },
                enabled = activeTab == 0 || tokenExpr.isNotEmpty(),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = cs.primary,
                    contentColor = cs.onPrimary
                )
            ) {
                Text(tr("Готово"))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (allowClear) {
                    TextButton(
                        onClick = { onPick(null) },
                        colors = ButtonDefaults.textButtonColors(contentColor = cs.primary)
                    ) {
                        Text(tr("Сбросить"))
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(contentColor = cs.onSurfaceVariant)
                ) {
                    Text(tr("Отмена"))
                }
            }
        }
    )
}

// ----------------------------------------------------------------------------
// 6. SHARED CHECKERBOARD SWATCH CONTAINER
// ----------------------------------------------------------------------------

@Composable
internal fun StudioCheckerboardBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    cellSize: Dp = 6.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val light = Color(0xFFE6E8EC)
    val dark = Color(0xFFBFC5CE)
    Box(modifier = modifier.clip(shape)) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val step = cellSize.toPx().coerceAtLeast(2f)
            drawRect(light)
            var y = 0f
            var row = 0
            while (y < size.height) {
                var x = if (row % 2 == 0) 0f else step
                while (x < size.width) {
                    drawRect(
                        color = dark,
                        topLeft = Offset(x, y),
                        size = Size(
                            width = step.coerceAtMost(size.width - x),
                            height = step.coerceAtMost(size.height - y)
                        )
                    )
                    x += step * 2f
                }
                y += step
                row++
            }
        }
        content()
    }
}
