@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class
)

package com.expressive.keyboard

import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.roundToInt

// ============================================================================
// THEME STUDIO — BACKGROUND & MEDIA TAB
// Фон клавиатуры, встроенное фото (base64 в files), световые орбы,
// системное размытие окна (Android 12+) и встроенный шрифт темы (.ttf/.otf).
// ============================================================================

private val DEFAULT_ORB_COLORS = listOf(
    "#666750A4",
    "#6600A2C7",
    "#66E5484D",
    "#6630A46C",
    "#66F76B15",
    "#668E4EC6"
)

@Composable
internal fun StudioMediaTab(settings: KeyboardSettings) {
    val cs = MaterialTheme.colorScheme
    val kbPath = listOf("keyboard")

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ===== 1. ФОН КЛАВИАТУРЫ =====
        MediaSectionCard(
            title = "Фон клавиатуры",
            subtitle = if (ThemeStudio.editDark) "Тёмная версия темы" else "Светлая версия темы",
            icon = Icons.Rounded.Palette
        ) {
            StudioFillEditor(kbPath, "background", "Заливка фона")
            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
            StudioSliderRow(kbPath, "corner", "Скругление углов клавиатуры", 0f..48f, "dp", defaultHint = 24f)
            StudioColorRow(kbPath, "edge", "Светлый ободок по верхнему краю")
            StudioSliderRow(kbPath, "grain", "Зернистость (плёночный шум)", 0f..1f, "pct", defaultHint = 0f)
        }

        // ===== 2. ВСТРОЕННОЕ ФОТО ФОНА (keyboard.image) =====
        BundledImageCard()

        // ===== 3. СВЕТЯЩИЕСЯ ОРБЫ (keyboard.orbs) =====
        OrbsStudioCard()

        // ===== 4. РАЗМЫТИЕ ПРИЛОЖЕНИЯ ПОД КЛАВИАТУРОЙ (windowBlur) =====
        WindowBlurCard()

        // ===== 5. ВСТРОЕННЫЙ ШРИФТ ТЕМЫ (keyboard.customFont) =====
        BundledFontCard()

        Spacer(Modifier.height(12.dp))
    }
}

// ----------------------------------------------------------------------------
// CARD 2: BUNDLED THEME IMAGE (keyboard.image)
// ----------------------------------------------------------------------------

@Composable
private fun BundledImageCard() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val kbPath = listOf("keyboard")
    val imgPath = listOf("keyboard", "image")

    val ownImgObj = ThemeStudio.get(kbPath, "image") as? JSONObject
    val inheritedImgObj = ThemeStudio.inherited(kbPath, "image") as? JSONObject
    val ownAsset = ownImgObj?.optString("asset")?.trim()
    val inheritedAsset = inheritedImgObj?.optString("asset")?.trim().orEmpty()
    val isExplicitlyHiddenInDark = ThemeStudio.editDark &&
        ownImgObj != null &&
        ownAsset.isNullOrEmpty() &&
        inheritedAsset.isNotEmpty()

    val effectiveImgObj = when {
        isExplicitlyHiddenInDark -> null
        ownImgObj != null && !ownAsset.isNullOrEmpty() -> ownImgObj
        else -> inheritedImgObj?.takeIf { inheritedAsset.isNotEmpty() }
    }
    val assetName = effectiveImgObj?.optString("asset")?.trim().orEmpty()
    val hasImage = assetName.isNotEmpty()
    val isInheritedOnly = ownImgObj == null && hasImage

    val files = ThemeStudio.filesMap()
    val pluginId = ThemeStudio.pluginId()
    val rawAssetValue = files[assetName].orEmpty()
    val approxKb = remember(rawAssetValue) {
        if (rawAssetValue.isBlank() || rawAssetValue.startsWith(PluginArchive.PREFIX)) 0
        else ((rawAssetValue.length * 3L) / 4L / 1024L).toInt().coerceAtLeast(1)
    }

    val thumbnail by produceState<ImageBitmap?>(initialValue = null, pluginId, assetName, rawAssetValue) {
        value = if (assetName.isNotBlank() && rawAssetValue.isNotBlank()) {
            withContext(Dispatchers.IO) {
                ThemeAssets.decodeImage(context, pluginId, files, assetName, maxSide = 480)
            }
        } else null
    }

    var importing by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ThemeAssets.importImageToBase64(context, uri)
            }
            importing = false
            result.onSuccess { b64 ->
                val targetAsset = if (ThemeStudio.editDark) "bg_dark.img" else "bg_light.img"
                val existing = (ThemeStudio.get(kbPath, "image") as? JSONObject)
                    ?.takeIf { it.optString("asset").isNotBlank() }
                    ?: (ThemeStudio.inherited(kbPath, "image") as? JSONObject)
                        ?.takeIf { it.optString("asset").isNotBlank() }
                val nextObj = if (existing != null) {
                    JSONObject(existing.toString()).put("asset", targetAsset)
                } else {
                    JSONObject()
                        .put("asset", targetAsset)
                        .put("fit", "cover")
                        .put("zoom", 1.0)
                        .put("x", 0.0)
                        .put("y", 0.0)
                        .put("alpha", 1.0)
                        .put("blur", 0.0)
                        .put("dim", 0.25)
                }
                ThemeStudio.setBundledImage(targetAsset, b64, nextObj)
                Toast.makeText(context, tr("Фото встроено в тему"), Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    err.message ?: tr("Не удалось импортировать изображение"),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    MediaSectionCard(
        title = "Встроенное фото фона",
        subtitle = "Хранится прямо внутри темы и переносится в .zip",
        icon = Icons.Rounded.Image
    ) {
        if (importing) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(cs.surfaceContainerLow)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = cs.primary)
                Text(tr("Сжатие и встраивание фото…"), style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
            }
        } else if (isExplicitlyHiddenInDark) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(cs.surfaceContainerHighest),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.HideImage,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr("Скрыто в тёмной теме"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = cs.onSurface
                            )
                            Text(
                                text = tr("В светлой теме используется фото: {0}", inheritedAsset),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { imagePicker.launch("image/*") },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = cs.secondaryContainer,
                                contentColor = cs.onSecondaryContainer
                            ),
                            modifier = Modifier.weight(1f),
                            shape = CircleShape
                        ) {
                            Icon(Icons.Rounded.Image, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Выбрать фото"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { ThemeStudio.set(kbPath, "image", null) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.primary),
                            border = BorderStroke(1.dp, cs.outlineVariant),
                            modifier = Modifier.weight(1f),
                            shape = CircleShape
                        ) {
                            Icon(Icons.Rounded.RestartAlt, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Вернуть как в светлой"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        } else if (!hasImage) {
            FilledTonalButton(
                onClick = { imagePicker.launch("image/*") },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = cs.secondaryContainer,
                    contentColor = cs.onSecondaryContainer
                ),
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape
            ) {
                Icon(Icons.Rounded.Image, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Выбрать фото из галереи"))
            }
        } else {
            // Карточка миниатюры и статуса
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(cs.surfaceContainerLow)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp, 54.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(cs.surfaceContainerHighest)
                        .border(1.dp, cs.outlineVariant, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = thumbnail
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Rounded.Image, null, tint = cs.onSurfaceVariant)
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = assetName,
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = buildString {
                        if (isInheritedOnly) append(tr("Из светлой версии"))
                        else append(tr("Встроено в тему"))
                        if (approxKb > 0) append(" · ~${approxKb} KB")
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalIconButton(
                        onClick = { imagePicker.launch("image/*") },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = cs.secondaryContainer,
                            contentColor = cs.onSecondaryContainer
                        ),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(Icons.Rounded.UploadFile, tr("Заменить фото"), modifier = Modifier.size(18.dp))
                    }
                    FilledTonalIconButton(
                        onClick = { ThemeStudio.removeBundledImage(clearInDarkIfInherited = true) },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = cs.errorContainer,
                            contentColor = cs.onErrorContainer
                        ),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            if (isInheritedOnly) Icons.Rounded.HideImage else Icons.Rounded.DeleteOutline,
                            contentDescription = if (isInheritedOnly) tr("Скрыть в тёмной теме") else tr("Удалить"),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (isInheritedOnly) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val clone = JSONObject(inheritedImgObj!!.toString())
                            ThemeStudio.set(kbPath, "image", clone)
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = cs.secondaryContainer,
                            contentColor = cs.onSecondaryContainer
                        ),
                        modifier = Modifier.weight(1f),
                        shape = CircleShape
                    ) {
                        Text(tr("Настроить для тёмной"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { ThemeStudio.removeBundledImage(clearInDarkIfInherited = true) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                        border = BorderStroke(1.dp, cs.error.copy(alpha = 0.45f)),
                        shape = CircleShape
                    ) {
                        Text(tr("Скрыть"), maxLines = 1)
                    }
                }
            } else {
                StudioChoiceRow(
                    path = imgPath,
                    field = "fit",
                    title = "Размещение",
                    options = listOf(
                        "cover" to "Заполнить",
                        "fit" to "Вместить",
                        "stretch" to "Растянуть"
                    )
                )
                StudioSliderRow(imgPath, "zoom", "Масштаб", 0.5f..3.0f, "x", defaultHint = 1f)
                StudioSliderRow(imgPath, "x", "Сдвиг по X", -1f..1f, "pct", defaultHint = 0f)
                StudioSliderRow(imgPath, "y", "Сдвиг по Y", -1f..1f, "pct", defaultHint = 0f)
                StudioSliderRow(imgPath, "alpha", "Непрозрачность", 0f..1f, "pct", defaultHint = 1f)
                StudioSliderRow(imgPath, "blur", "Размытие фото", 0f..32f, "dp", defaultHint = 0f)
                StudioSliderRow(imgPath, "dim", "Затемнение", 0f..1f, "pct", defaultHint = 0.25f)
                StudioColorRow(imgPath, "dimColor", "Цвет затемнения")
            }
        }
    }
}

// ----------------------------------------------------------------------------
// CARD 3: AMBIENT GLOW ORBS (keyboard.orbs)
// ----------------------------------------------------------------------------

@Composable
private fun OrbsStudioCard() {
    val cs = MaterialTheme.colorScheme
    val orbs = ThemeStudio.orbs()
    val inherited = ThemeStudio.orbsInherited()
    val dragActive = ThemeStudio.canvasMode == StudioCanvasMode.DRAG_ORBS

    var editingOrbIndex by remember { mutableIntStateOf(-1) }

    MediaSectionCard(
        title = "Светящиеся орбы",
        subtitle = tr("Мягкие световые пятна под стеклом и фоном ({0}/12)", orbs.size),
        icon = Icons.Rounded.AutoAwesome
    ) {
        // Панель действий: Добавить орб + Перетаскивание на превью
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = {
                    val idx = orbs.size
                    val color = DEFAULT_ORB_COLORS[idx % DEFAULT_ORB_COLORS.size]
                    val x = (0.22f + (idx * 0.23f) % 0.65f).coerceIn(0.15f, 0.85f)
                    val y = (0.28f + (idx * 0.29f) % 0.55f).coerceIn(0.15f, 0.85f)
                    ThemeStudio.addOrb(color = color, x = x, y = y, r = 0.45f)
                },
                enabled = orbs.size < 12,
                colors = ButtonDefaults.buttonColors(
                    containerColor = cs.primary,
                    contentColor = cs.onPrimary
                ),
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Добавить орб"))
            }

            FilterChip(
                selected = dragActive,
                onClick = {
                    ThemeStudio.canvasMode = if (dragActive) StudioCanvasMode.SELECT else StudioCanvasMode.DRAG_ORBS
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = cs.secondaryContainer,
                    selectedLabelColor = cs.onSecondaryContainer,
                    selectedLeadingIconColor = cs.onSecondaryContainer,
                    labelColor = cs.onSurfaceVariant,
                    iconColor = cs.onSurfaceVariant
                ),
                label = {
                    Text(
                        tr("Перетаскивать на превью"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.OpenWith, null, modifier = Modifier.size(16.dp))
                },
                shape = CircleShape,
                modifier = Modifier.weight(1f)
            )
        }

        if (inherited && orbs.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = tr("Орбы наследуются из светлой версии. Любое изменение создаст отдельный список для тёмной темы."),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (orbs.isEmpty()) {
            Text(
                text = tr("Добавьте 2–3 световых орба, чтобы оживить фон и дать стеклянным клавишам цветные рефлексы."),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                orbs.forEachIndexed { index, orb ->
                    OrbItemCard(
                        index = index,
                        orb = orb,
                        selected = index == ThemeStudio.selectedOrbIndex,
                        canDuplicate = orbs.size < 12,
                        onSelect = { ThemeStudio.selectedOrbIndex = index },
                        onPickColor = {
                            ThemeStudio.selectedOrbIndex = index
                            editingOrbIndex = index
                        },
                        onDuplicate = { ThemeStudio.duplicateOrb(index) },
                        onDelete = { ThemeStudio.removeOrb(index) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = { ThemeStudio.clearOrbs() },
                    colors = ButtonDefaults.textButtonColors(contentColor = cs.error)
                ) {
                    Icon(Icons.Rounded.DeleteOutline, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr("Очистить все орбы"))
                }
            }
        }
    }

    if (editingOrbIndex in orbs.indices) {
        val currentOrb = orbs[editingOrbIndex]
        StudioTokenColorDialog(
            title = tr("Цвет орба #{0}", editingOrbIndex + 1),
            currentRaw = currentOrb.color,
            allowClear = false,
            onDismiss = { editingOrbIndex = -1 },
            onPick = { picked ->
                if (!picked.isNullOrBlank()) {
                    ThemeStudio.updateOrb(editingOrbIndex, color = picked)
                }
                editingOrbIndex = -1
            }
        )
    }
}

@Composable
private fun OrbItemCard(
    index: Int,
    orb: EditableOrb,
    selected: Boolean,
    canDuplicate: Boolean,
    onSelect: () -> Unit,
    onPickColor: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val resolvedArgb = ThemeStudio.resolveDisplayColor(orb.color) ?: 0x666750A4

    var draggingX by remember(index, ThemeStudio.editDark) { mutableStateOf(false) }
    var draggingY by remember(index, ThemeStudio.editDark) { mutableStateOf(false) }
    var draggingR by remember(index, ThemeStudio.editDark) { mutableStateOf(false) }
    var localX by remember(index, ThemeStudio.editDark) { mutableFloatStateOf(orb.x) }
    var localY by remember(index, ThemeStudio.editDark) { mutableFloatStateOf(orb.y) }
    var localR by remember(index, ThemeStudio.editDark) { mutableFloatStateOf(orb.r) }
    var lastCommitMsX by remember(index, ThemeStudio.editDark) { mutableLongStateOf(0L) }
    var lastCommitMsY by remember(index, ThemeStudio.editDark) { mutableLongStateOf(0L) }
    var lastCommitMsR by remember(index, ThemeStudio.editDark) { mutableLongStateOf(0L) }

    LaunchedEffect(orb.x, draggingX) { if (!draggingX) localX = orb.x }
    LaunchedEffect(orb.y, draggingY) { if (!draggingY) localY = orb.y }
    LaunchedEffect(orb.r, draggingR) { if (!draggingR) localR = orb.r }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) cs.primaryContainer.copy(alpha = 0.28f) else cs.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) cs.primary else cs.outlineVariant.copy(alpha = 0.5f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioCheckerboardBox(
                    modifier = Modifier
                        .size(36.dp)
                        .border(1.5.dp, cs.outline, CircleShape)
                        .clickable(onClick = onPickColor),
                    shape = CircleShape
                ) {
                    Box(Modifier.fillMaxSize().background(Color(resolvedArgb)))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("Орб #{0}", index + 1),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = cs.onSurface
                    )
                    Text(
                        text = orb.color,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = cs.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDuplicate,
                    enabled = canDuplicate,
                    colors = IconButtonDefaults.iconButtonColors(
                        contentColor = cs.onSurfaceVariant,
                        disabledContentColor = cs.onSurfaceVariant.copy(alpha = 0.38f)
                    ),
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Rounded.ContentCopy,
                        contentDescription = tr("Дублировать орб"),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    colors = IconButtonDefaults.iconButtonColors(contentColor = cs.error),
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = tr("Удалить орб"),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            OrbAxisSlider(
                label = "X",
                value = localX,
                range = -0.2f..1.2f,
                onChange = { v ->
                    val now = SystemClock.uptimeMillis()
                    if (!draggingX) {
                        draggingX = true
                        ThemeStudio.selectedOrbIndex = index
                        ThemeStudio.recordCheckpoint()
                        lastCommitMsX = now
                    }
                    localX = v
                    if (now - lastCommitMsX >= 50L) {
                        lastCommitMsX = now
                        ThemeStudio.updateOrb(index, x = v, recordUndo = false)
                    }
                },
                onFinish = {
                    ThemeStudio.updateOrb(index, x = localX, recordUndo = false)
                    draggingX = false
                }
            )

            OrbAxisSlider(
                label = "Y",
                value = localY,
                range = -0.2f..1.2f,
                onChange = { v ->
                    val now = SystemClock.uptimeMillis()
                    if (!draggingY) {
                        draggingY = true
                        ThemeStudio.selectedOrbIndex = index
                        ThemeStudio.recordCheckpoint()
                        lastCommitMsY = now
                    }
                    localY = v
                    if (now - lastCommitMsY >= 50L) {
                        lastCommitMsY = now
                        ThemeStudio.updateOrb(index, y = v, recordUndo = false)
                    }
                },
                onFinish = {
                    ThemeStudio.updateOrb(index, y = localY, recordUndo = false)
                    draggingY = false
                }
            )

            OrbAxisSlider(
                label = tr("Радиус"),
                value = localR,
                range = 0.05f..1.5f,
                onChange = { v ->
                    val now = SystemClock.uptimeMillis()
                    if (!draggingR) {
                        draggingR = true
                        ThemeStudio.selectedOrbIndex = index
                        ThemeStudio.recordCheckpoint()
                        lastCommitMsR = now
                    }
                    localR = v
                    if (now - lastCommitMsR >= 50L) {
                        lastCommitMsR = now
                        ThemeStudio.updateOrb(index, r = v, recordUndo = false)
                    }
                },
                onFinish = {
                    ThemeStudio.updateOrb(index, r = localR, recordUndo = false)
                    draggingR = false
                }
            )
        }
    }
}

@Composable
private fun OrbAxisSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinish: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
            modifier = Modifier.width(50.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onFinish,
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "${(value * 100f).roundToInt()}%",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = cs.onSurface,
            modifier = Modifier.width(38.dp)
        )
    }
}

// ----------------------------------------------------------------------------
// CARD 4: WINDOW BLUR (keyboard.windowBlur & keyboard.blurTint)
// ----------------------------------------------------------------------------

@Composable
private fun WindowBlurCard() {
    val cs = MaterialTheme.colorScheme
    val kbPath = listOf("keyboard")
    val ownBlur = (ThemeStudio.get(kbPath, "windowBlur") as? Number)?.toFloat()
    val lightBlur = (ThemeStudio.inherited(kbPath, "windowBlur") as? Number)?.toFloat()
    val effBlur = ownBlur ?: lightBlur
    val blurEnabled = (effBlur ?: 0f) > 0.5f
    val lightHasBlur = ThemeStudio.editDark && (lightBlur ?: 0f) > 0.5f
    val explicitlyDisabledInDark = ThemeStudio.editDark && ownBlur != null && ownBlur <= 0.5f && lightHasBlur

    fun setBlurEnabled(enabled: Boolean) {
        if (enabled) {
            ThemeStudio.set(kbPath, "windowBlur", 32)
        } else if (lightHasBlur) {
            ThemeStudio.set(kbPath, "windowBlur", 0)
        } else {
            ThemeStudio.set(kbPath, "windowBlur", null)
        }
    }

    MediaSectionCard(
        title = "Размытие приложения под клавиатурой",
        subtitle = "Настоящее прозрачное стекло (Android 12+)",
        icon = Icons.Rounded.BlurOn
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cs.surfaceContainerLow)
                .clickable { setBlurEnabled(!blurEnabled) }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tr("Размывать окно позади клавиатуры"),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface
                )
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    Text(
                        text = tr("На этом устройстве (< Android 12) эффект не виден, но сохранится в теме."),
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
            Switch(
                checked = blurEnabled,
                onCheckedChange = ::setBlurEnabled,
                thumbContent = if (blurEnabled) {
                    { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                } else null
            )
        }

        if (explicitlyDisabledInDark) {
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
                    text = tr("Отключено в тёмной теме (в светлой: {0} dp)", lightBlur?.roundToInt() ?: 0),
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { ThemeStudio.set(kbPath, "windowBlur", null) },
                    colors = ButtonDefaults.textButtonColors(contentColor = cs.primary),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text(tr("Как в светлой"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
        }

        AnimatedVisibility(
            visible = blurEnabled,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioSliderRow(kbPath, "windowBlur", "Сила размытия окна", 4f..150f, "dp", defaultHint = 32f)
                StudioColorRow(kbPath, "blurTint", "Дымка поверх размытия")
            }
        }
    }
}

// ----------------------------------------------------------------------------
// CARD 5: BUNDLED THEME FONT (keyboard.customFont)
// ----------------------------------------------------------------------------

@Composable
private fun BundledFontCard() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val kbPath = listOf("keyboard")

    val ownFontAsset = (ThemeStudio.get(kbPath, "customFont") as? String)?.trim().orEmpty()
    val inheritedFontAsset = if (ownFontAsset.isEmpty()) {
        (ThemeStudio.inherited(kbPath, "customFont") as? String)?.trim().orEmpty()
    } else ""
    val effectiveAsset = ownFontAsset.ifEmpty { inheritedFontAsset }
    val hasFont = effectiveAsset.isNotEmpty()
    val isInheritedOnly = ownFontAsset.isEmpty() && inheritedFontAsset.isNotEmpty()

    val files = ThemeStudio.filesMap()
    val pluginId = ThemeStudio.pluginId()
    val rawFontValue = files[effectiveAsset].orEmpty()
    val approxKb = remember(rawFontValue) {
        if (rawFontValue.isBlank() || rawFontValue.startsWith(PluginArchive.PREFIX)) 0
        else ((rawFontValue.length * 3L) / 4L / 1024L).toInt().coerceAtLeast(1)
    }

    val decodedFamily by produceState<FontFamily?>(initialValue = null, pluginId, effectiveAsset, rawFontValue) {
        value = if (effectiveAsset.isNotBlank() && rawFontValue.isNotBlank()) {
            withContext(Dispatchers.IO) {
                ThemeAssets.decodeFont(context, pluginId, files, effectiveAsset)
            }
        } else null
    }

    var importing by remember { mutableStateOf(false) }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ThemeAssets.importFontToBase64(context, uri)
            }
            importing = false
            result.onSuccess { (displayName, b64) ->
                val assetPath = if (ThemeStudio.editDark) "fonts/theme_dark.ttf" else "fonts/theme_light.ttf"
                ThemeStudio.setBundledFont(assetPath, b64)
                Toast.makeText(context, tr("Шрифт встроен: {0}", displayName), Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    err.message ?: tr("Не удалось загрузить файл шрифта"),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    MediaSectionCard(
        title = "Встроенный шрифт темы",
        subtitle = "Файл .ttf или .otf встраивается внутрь темы",
        icon = Icons.Rounded.FontDownload
    ) {
        if (importing) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(cs.surfaceContainerLow)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = cs.primary)
                Text(tr("Проверка и встраивание шрифта…"), style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
            }
        } else if (!hasFont) {
            FilledTonalButton(
                onClick = { fontPicker.launch(arrayOf("*/*")) },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = cs.secondaryContainer,
                    contentColor = cs.onSecondaryContainer
                ),
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape
            ) {
                Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Выбрать шрифт (.ttf / .otf)"))
            }
        } else {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = effectiveAsset,
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.Bold,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val meta = buildString {
                                if (isInheritedOnly) append(tr("Из светлой версии"))
                                else append(tr("Активен (font = custom)"))
                                if (approxKb > 0) append(" · ~${approxKb} KB")
                            }
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }

                    // Живой пример начертания встроенного шрифта
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(cs.surfaceBright)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = "Аа Бб Вв · Aa Bb Cc · 012345",
                            fontFamily = decodedFamily ?: FontFamily.Default,
                            fontSize = 18.sp,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { fontPicker.launch(arrayOf("*/*")) },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = cs.secondaryContainer,
                                contentColor = cs.onSecondaryContainer
                            ),
                            modifier = Modifier.weight(1f),
                            shape = CircleShape
                        ) {
                            Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isInheritedOnly) tr("Свой для тёмной") else tr("Заменить"))
                        }
                        if (!isInheritedOnly) {
                            OutlinedButton(
                                onClick = { ThemeStudio.removeBundledFont() },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                                border = BorderStroke(1.dp, cs.error.copy(alpha = 0.45f)),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Удалить"))
                            }
                        }
                    }
                }
            }
        }
    }
}

// ----------------------------------------------------------------------------
// SHARED SECTION CARD
// ----------------------------------------------------------------------------

@Composable
private fun MediaSectionCard(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = cs.surfaceBright,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(cs.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(20.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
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
            }
            content()
        }
    }
}
