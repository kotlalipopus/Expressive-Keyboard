@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.expressive.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BlurCircular
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DisplaySettings
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FilterVintage
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardCapslock
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private val STANDARD_KEY_SELECTORS = listOf(
    "*", "letter", "digit", "punct", "func", "shift",
    "backspace", "mode", "globe", "emoji", "space", "enter"
)

private data class KnobPreset(
    val id: String,
    val title: String,
    val min: Float,
    val max: Float,
    val defaultVal: Float,
    val format: String
)

private val OPTION_KNOB_PRESETS = listOf(
    KnobPreset("radiusScale", "Скругление клавиш", 0f, 2f, 1f, "percent"),
    KnobPreset("shadowScale", "Глубина теней", 0f, 2f, 1f, "percent"),
    KnobPreset("glowScale", "Яркость свечения", 0f, 2f, 1f, "percent"),
    KnobPreset("borderScale", "Толщина контуров", 0f, 2f, 1f, "percent"),
    KnobPreset("keyAlpha", "Непрозрачность клавиш", 0.2f, 1f, 1f, "percent"),
    KnobPreset("windowBlur", "Размытие под клавиатурой", 0f, 120f, 32f, "dp"),
    KnobPreset("glass.frost", "Матовость стекла", 0f, 1f, 0.25f, "percent"),
    KnobPreset("glass.opacity", "Прозрачность стекла", 0.2f, 1f, 0.92f, "percent"),
    KnobPreset("glass.highlight", "Блик стекла", 0f, 1f, 0.7f, "percent"),
    KnobPreset("glass.rim", "Кромка стекла", 0f, 1f, 0.7f, "percent"),
    KnobPreset("glass.refraction", "Преломление стекла", 0f, 1f, 0.6f, "percent"),
    KnobPreset("glass.blur", "Размытие стекла", 0f, 40f, 14f, "dp"),
    KnobPreset("glass.grain", "Зернистость стекла", 0f, 1f, 0.15f, "percent"),
    KnobPreset("glass.dispersion", "Дисперсия стекла", 0f, 1f, 0.25f, "percent")
)

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ThemeStudioScreen(
    settings: KeyboardSettings,
    onBack: () -> Unit,
    onNavigate: (SettingsPage) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val cs = MaterialTheme.colorScheme
    val json = ThemeStudio.json
    fun hapticTick() {
        HapticsEngine.tick(context, view, settings)
    }

    var showUnsavedDialog by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var moreExpanded by remember { mutableStateOf(false) }
    var tappedKey by remember { mutableStateOf<StudioKeyHit?>(null) }

    fun requestBack() {
        if (ThemeStudio.dirty) showUnsavedDialog = true else onBack()
    }

    BackHandler(enabled = ThemeStudio.dirty) {
        showUnsavedDialog = true
    }

    if (json.isEmpty()) {
        Scaffold(
            containerColor = cs.surfaceContainer,
            contentColor = cs.onSurface,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            tr("Студия тем"),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        FilledTonalIconButton(
                            onClick = onBack,
                            modifier = Modifier.padding(start = 8.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад"))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = cs.surfaceContainer,
                        scrolledContainerColor = cs.surfaceContainer,
                        navigationIconContentColor = cs.onSurface,
                        titleContentColor = cs.onSurface,
                        actionIconContentColor = cs.onSurface
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(cs.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Brush,
                        contentDescription = null,
                        tint = cs.onPrimaryContainer,
                        modifier = Modifier.size(36.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    tr("Студия тем не открыта"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = cs.onSurface
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    tr("Создайте новую тему или откройте существующую в разделе «Темы»."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onBack,
                    shape = CircleShape
                ) {
                    Text(tr("Вернуться к темам"))
                }
            }
        }
        return
    }

    val root = remember(json) { ThemeStudio.root() }
    val skin = remember(json, ThemeStudio.editDark, settings) { ThemeStudio.preview(settings) }
    val error = remember(json) { ThemeStudio.error() }
    val themeName = root.optString("name").ifBlank { tr("Новая тема") }
    val activeTab = ThemeStudio.activeTab

    fun saveAndExit() {
        ThemeStudio.save(context)
            .onSuccess { plugin ->
                Toast.makeText(
                    context,
                    tr("Тема «{0}» сохранена и применена", plugin.name),
                    Toast.LENGTH_SHORT
                ).show()
                onBack()
            }
            .onFailure {
                Toast.makeText(context, tr("Ошибка: {0}", it.message), Toast.LENGTH_LONG).show()
            }
    }

    val topActionColors = IconButtonDefaults.iconButtonColors(
        contentColor = cs.onSurface,
        disabledContentColor = cs.onSurface.copy(alpha = 0.32f)
    )

    Scaffold(
        containerColor = cs.surfaceContainer,
        contentColor = cs.onSurface,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Строка 1: Назад + Название + [Undo | Redo] + Меню + Сохранить (как на макете)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = { requestBack() },
                        modifier = Modifier.size(40.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = cs.secondaryContainer,
                            contentColor = cs.onSecondaryContainer
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад"), modifier = Modifier.size(20.dp))
                    }

                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = themeName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (ThemeStudio.dirty) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(cs.primary)
                            )
                        }
                    }

                    // Сгруппированная пилюля Undo / Redo
                    Surface(
                        shape = CircleShape,
                        color = cs.secondaryContainer,
                        contentColor = cs.onSecondaryContainer
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    hapticTick()
                                    ThemeStudio.undo()
                                },
                                enabled = ThemeStudio.canUndo,
                                modifier = Modifier.size(34.dp),
                                colors = IconButtonDefaults.iconButtonColors(
                                    contentColor = cs.onSecondaryContainer,
                                    disabledContentColor = cs.onSecondaryContainer.copy(alpha = 0.32f)
                                )
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Undo, tr("Отменить"), modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = {
                                    hapticTick()
                                    ThemeStudio.redo()
                                },
                                enabled = ThemeStudio.canRedo,
                                modifier = Modifier.size(34.dp),
                                colors = IconButtonDefaults.iconButtonColors(
                                    contentColor = cs.onSecondaryContainer,
                                    disabledContentColor = cs.onSecondaryContainer.copy(alpha = 0.32f)
                                )
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Redo, tr("Повторить"), modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { moreExpanded = true },
                            modifier = Modifier.size(38.dp),
                            colors = topActionColors
                        ) {
                            Icon(Icons.Rounded.MoreVert, tr("Ещё"), modifier = Modifier.size(20.dp))
                        }
                        DropdownMenu(
                            expanded = moreExpanded,
                            onDismissRequest = { moreExpanded = false },
                            containerColor = cs.surfaceContainerHigh,
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            DropdownMenuItem(
                                text = { Text(tr("Копировать светлую → тёмную (авто-инверсия)"), color = cs.onSurface) },
                                leadingIcon = { Icon(Icons.Rounded.DarkMode, null, tint = cs.onSurfaceVariant) },
                                onClick = {
                                    moreExpanded = false
                                    ThemeStudio.copyLightToDark(invertLightness = true)
                                    ThemeStudio.editDark = true
                                    Toast.makeText(context, tr("Тёмная версия создана с инверсией"), Toast.LENGTH_SHORT).show()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(tr("Копировать светлую → тёмную (как есть)"), color = cs.onSurface) },
                                leadingIcon = { Icon(Icons.Rounded.ContentCopy, null, tint = cs.onSurfaceVariant) },
                                onClick = {
                                    moreExpanded = false
                                    ThemeStudio.copyLightToDark(invertLightness = false)
                                    ThemeStudio.editDark = true
                                    Toast.makeText(context, tr("Светлая версия скопирована в тёмную"), Toast.LENGTH_SHORT).show()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(tr("Копировать тёмную → светлую"), color = cs.onSurface) },
                                leadingIcon = { Icon(Icons.Rounded.LightMode, null, tint = cs.onSurfaceVariant) },
                                onClick = {
                                    moreExpanded = false
                                    ThemeStudio.copyDarkToLight()
                                    ThemeStudio.editDark = false
                                    Toast.makeText(context, tr("Тёмная версия применена к светлой"), Toast.LENGTH_SHORT).show()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        tr(if (ThemeStudio.canvasExpanded) "Компактное превью" else "Крупное превью"),
                                        color = cs.onSurface
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        if (ThemeStudio.canvasExpanded) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                                        null,
                                        tint = cs.onSurfaceVariant
                                    )
                                },
                                onClick = {
                                    moreExpanded = false
                                    hapticTick()
                                    ThemeStudio.canvasExpanded = !ThemeStudio.canvasExpanded
                                }
                            )
                            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.45f))
                            DropdownMenuItem(
                                text = { Text(tr("Поделиться темой (.json / .zip)"), color = cs.onSurface) },
                                leadingIcon = { Icon(Icons.Rounded.Share, null, tint = cs.onSurfaceVariant) },
                                onClick = {
                                    moreExpanded = false
                                    ThemeStudio.shareTheme(context)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(tr("Сбросить к чистой основе"), color = cs.error) },
                                leadingIcon = { Icon(Icons.Rounded.RestartAlt, null, tint = cs.error) },
                                onClick = {
                                    moreExpanded = false
                                    showResetConfirm = true
                                }
                            )
                        }
                    }

                    Button(
                        onClick = { saveAndExit() },
                        enabled = error == null,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            tr("Сохранить"),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                // Строка 2: Компактные pill-переключатели Светлая/Тёмная слева и Выбор/Тест/Орбы справа
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Светлая / Тёмная пилюля
                    Surface(
                        shape = CircleShape,
                        color = cs.secondaryContainer,
                        contentColor = cs.onSecondaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(false to Icons.Rounded.LightMode, true to Icons.Rounded.DarkMode).forEach { (isDarkOpt, icon) ->
                                val active = ThemeStudio.editDark == isDarkOpt
                                val bg by animateColorAsState(
                                    if (active) cs.primary else Color.Transparent,
                                    spring(dampingRatio = 0.8f, stiffness = 500f),
                                    label = "ldBg"
                                )
                                val fg by animateColorAsState(
                                    if (active) cs.onPrimary else cs.onSecondaryContainer,
                                    spring(dampingRatio = 0.8f, stiffness = 500f),
                                    label = "ldFg"
                                )
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(bg)
                                        .clickable {
                                            if (ThemeStudio.editDark != isDarkOpt) {
                                                hapticTick()
                                                ThemeStudio.editDark = isDarkOpt
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        icon,
                                        contentDescription = tr(if (isDarkOpt) "Тёмная тема" else "Светлая тема"),
                                        tint = fg,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Выбор / Тест / Орбы пилюля
                    Surface(
                        shape = CircleShape,
                        color = cs.secondaryContainer,
                        contentColor = cs.onSecondaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StudioCanvasMode.entries.forEach { mode ->
                                    val active = ThemeStudio.canvasMode == mode
                                    val bg by animateColorAsState(
                                        if (active) cs.primary else Color.Transparent,
                                        spring(dampingRatio = 0.8f, stiffness = 500f),
                                        label = "cmBg"
                                    )
                                    val fg by animateColorAsState(
                                        if (active) cs.onPrimary else cs.onSecondaryContainer,
                                        spring(dampingRatio = 0.8f, stiffness = 500f),
                                        label = "cmFg"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(bg)
                                            .clickable {
                                                if (ThemeStudio.canvasMode != mode) {
                                                    hapticTick()
                                                    ThemeStudio.canvasMode = mode
                                                    if (mode != StudioCanvasMode.SELECT) tappedKey = null
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            studioCanvasModeIcon(mode),
                                            contentDescription = tr(mode.label),
                                            tint = fg,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                    }
                }
            }
        },
        bottomBar = {
            StudioBottomDock(
                activeTab = activeTab,
                onSelect = { tab ->
                    if (tab != activeTab) {
                        hapticTick()
                        ThemeStudio.activeTab = tab
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = innerPadding.calculateTopPadding(),
                    bottom = innerPadding.calculateBottomPadding()
                ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Чистая пилюля режимов превью
            Surface(
                shape = CircleShape,
                color = cs.surfaceContainerHigh,
                contentColor = cs.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
            ) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(StudioPreviewMode.entries, key = { it.name }) { mode ->
                        val selected = ThemeStudio.previewMode == mode
                        val bg by animateColorAsState(
                            if (selected) cs.primary else Color.Transparent,
                            spring(dampingRatio = 0.8f, stiffness = 460f),
                            label = "pmBg"
                        )
                        val fg by animateColorAsState(
                            if (selected) cs.onPrimary else cs.onSurfaceVariant,
                            spring(dampingRatio = 0.8f, stiffness = 460f),
                            label = "pmFg"
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(bg)
                                .clickable {
                                    if (ThemeStudio.previewMode != mode) {
                                        hapticTick()
                                        ThemeStudio.previewMode = mode
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tr(mode.label),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = fg,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Живая настоящая клавиатура
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
            ) {
                ThemeStudioCanvas(
                    skin = skin,
                    settings = settings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight(),
                    expanded = ThemeStudio.canvasExpanded,
                    clipShape = RoundedCornerShape(22.dp),
                    onKeyTapped = {
                        if (it != null) hapticTick()
                        tappedKey = it
                    }
                )
            }

            // Быстрые чипы выбора слоя (после тапа по клавише в режиме Выбор)
            val tk = tappedKey
            if (ThemeStudio.canvasMode == StudioCanvasMode.SELECT && tk != null) {
                val quickTargets = remember(tk) { buildQuickKeyTargets(tk) }
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(quickTargets, key = { it.first }) { (sel, label) ->
                        val isSel = ThemeStudio.selectedTarget == StudioTarget.KeyGroup(sel)
                        AssistChip(
                            onClick = {
                                ThemeStudio.selectedTarget = StudioTarget.KeyGroup(sel)
                                ThemeStudio.activeTab = StudioTab.INSPECTOR
                            },
                            label = {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (isSel) Icons.Rounded.Check else Icons.Rounded.Layers,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = if (isSel) cs.primaryContainer else cs.surfaceContainerHigh,
                                labelColor = if (isSel) cs.onPrimaryContainer else cs.onSurface,
                                leadingIconContentColor = if (isSel) cs.onPrimaryContainer else cs.primary
                            ),
                            shape = CircleShape
                        )
                    }
                }
            }

            // Баннер ошибки валидации
            if (error != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cs.errorContainer,
                    contentColor = cs.onErrorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = cs.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Нижняя прокручиваемая карточка настроек (чистая, без лишней рамки)
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                shape = RoundedCornerShape(28.dp),
                color = cs.surfaceContainerHigh,
                contentColor = cs.onSurface
            ) {
                val tabScroll = key(activeTab) { rememberScrollState() }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(tabScroll)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (activeTab) {
                        StudioTab.LAYERS -> StudioLayersTab()
                        StudioTab.PALETTE -> StudioPaletteTab(settings)
                        StudioTab.INSPECTOR -> StudioInspectorTab(settings)
                        StudioTab.MEDIA -> StudioMediaTab(settings)
                        StudioTab.MOTION -> StudioMotionTab(settings)
                        StudioTab.OPTIONS -> StudioOptionsTab()
                        StudioTab.CODE -> StudioCodeTab()
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }

    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            icon = { Icon(Icons.Rounded.Brush, null) },
            title = { Text(tr("Несохранённые изменения")) },
            text = { Text(tr("Сохранить изменения в теме «{0}» перед выходом?", themeName)) },
            confirmButton = {
                Button(
                    onClick = {
                        showUnsavedDialog = false
                        saveAndExit()
                    },
                    enabled = error == null,
                    shape = CircleShape
                ) { Text(tr("Сохранить")) }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { showUnsavedDialog = false }) { Text(tr("Отмена")) }
                    TextButton(onClick = {
                        showUnsavedDialog = false
                        onBack()
                    }) { Text(tr("Выйти без сохранения"), color = cs.error) }
                }
            }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            icon = { Icon(Icons.Rounded.RestartAlt, null, tint = cs.error) },
            title = { Text(tr("Сбросить тему?")) },
            text = {
                Text(
                    tr("Все цвета, слои и эффекты будут заменены чистой базовой основой. Действие можно отменить кнопкой «Отменить».")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirm = false
                        val preservedId = root.optString("id")
                        val preservedName = root.optString("name")
                        val fresh = ThemeEditor.blank().apply {
                            if (preservedId.isNotBlank()) put("id", preservedId)
                            if (preservedName.isNotBlank()) put("name", preservedName)
                        }
                        ThemeStudio.replaceRawJson(fresh.toString())
                    },
                    shape = CircleShape
                ) { Text(tr("Сбросить")) }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text(tr("Отмена")) }
            }
        )
    }
}

private fun studioCanvasModeIcon(mode: StudioCanvasMode): ImageVector = when (mode) {
    StudioCanvasMode.SELECT -> Icons.Rounded.TouchApp
    StudioCanvasMode.TEST -> Icons.Rounded.Keyboard
    StudioCanvasMode.DRAG_ORBS -> Icons.Rounded.BlurCircular
}

private fun studioPreviewModeIcon(mode: StudioPreviewMode): ImageVector = when (mode) {
    StudioPreviewMode.NORMAL -> Icons.Rounded.Keyboard
    StudioPreviewMode.SHIFT -> Icons.Rounded.KeyboardCapslock
    StudioPreviewMode.SYMBOLS -> Icons.Rounded.Pin
    StudioPreviewMode.POPUP -> Icons.Rounded.ChatBubbleOutline
    StudioPreviewMode.PANEL -> Icons.Rounded.GridView
    StudioPreviewMode.TRAIL -> Icons.Rounded.Gesture
}

private fun buildQuickKeyTargets(hit: StudioKeyHit): List<Pair<String, String>> {
    val out = ArrayList<Pair<String, String>>(5)
    out += "*" to tr("Все (*)")
    when (hit.type) {
        KeyType.CHARACTER -> {
            out += "letter" to tr("Буквы")
            if (hit.label.length == 1 && hit.label[0].isDigit()) out += "digit" to tr("Цифры")
            if (hit.label.length == 1 && !hit.label[0].isLetterOrDigit()) out += "punct" to tr("Знаки")
        }
        KeyType.SHIFT, KeyType.BACKSPACE, KeyType.MODE_SYMBOLS, KeyType.SYMBOLS_PAGE,
        KeyType.GLOBE, KeyType.STICKERS -> {
            out += "func" to tr("Служебные")
            val specific = defaultSelectorForKey(hit)
            out += specific to StudioTarget.KeyGroup(specific).displayTitle()
        }
        KeyType.SPACE -> out += "space" to tr("Пробел")
        KeyType.ENTER -> out += "enter" to tr("Enter")
        KeyType.SPACER -> Unit
    }
    if (hit.rowIndex >= 0) {
        out += "row:${hit.rowIndex}" to tr("Ряд {0}", hit.rowIndex + 1)
    }
    if (hit.type == KeyType.CHARACTER && hit.label.isNotBlank()) {
        val lower = hit.label.lowercase()
        out += "key:$lower" to tr("Клавиша «{0}»", lower)
    }
    return out.distinctBy { it.first }
}

@Composable
private fun StudioBottomDock(
    activeTab: StudioTab,
    onSelect: (StudioTab) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val pillBg = lerp(cs.surfaceContainerHigh, cs.secondaryContainer, 0.30f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = pillBg,
            contentColor = cs.onSurface,
            shadowElevation = 6.dp,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .padding(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudioTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    val weight by animateFloatAsState(
                        targetValue = if (selected) 2.55f else 1f,
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
                        label = "dockWeight"
                    )
                    val bg by animateColorAsState(
                        targetValue = if (selected) cs.primary else Color.Transparent,
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = 460f),
                        label = "dockBg"
                    )
                    val fg by animateColorAsState(
                        targetValue = if (selected) cs.onPrimary else cs.onSurfaceVariant,
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = 460f),
                        label = "dockFg"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.06f else 0.96f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = 460f),
                        label = "dockIconScale"
                    )
                    val labelAlpha = ((weight - 1.45f) / 1.05f).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .weight(weight)
                            .height(42.dp)
                            .clip(CircleShape)
                            .background(bg)
                            .selectable(selected = selected, role = Role.Tab) { onSelect(tab) }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
                        ) {
                            Icon(
                                studioTabIcon(tab),
                                contentDescription = tr(tab.label),
                                tint = fg,
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                            if (weight > 1.35f) {
                                Text(
                                    text = tr(tab.label),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = fg.copy(alpha = labelAlpha),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun studioTabIcon(tab: StudioTab): ImageVector = when (tab) {
    StudioTab.LAYERS -> Icons.Rounded.Layers
    StudioTab.PALETTE -> Icons.Rounded.Palette
    StudioTab.INSPECTOR -> Icons.Rounded.Tune
    StudioTab.MEDIA -> Icons.Rounded.Wallpaper
    StudioTab.MOTION -> Icons.Rounded.AutoAwesome
    StudioTab.OPTIONS -> Icons.Rounded.DisplaySettings
    StudioTab.CODE -> Icons.Rounded.Code
}

// ============================================================================
// TAB 1: LAYERS (PHOTOSHOP-STYLE LAYER STACK)
// ============================================================================

@Composable
private fun StudioLayersTab() {
    val cs = MaterialTheme.colorScheme
    val json = ThemeStudio.json
    val editDark = ThemeStudio.editDark
    val copied = ThemeStudio.copiedStyle
    val root = remember(json) { ThemeStudio.root() }
    var showAddLayer by remember { mutableStateOf(false) }
    var confirmDeleteLightSelector by remember { mutableStateOf<String?>(null) }

    val customSelectors = remember(json, editDark) {
        ThemeStudio.keySelectors(editDark).filterNot { it in STANDARD_KEY_SELECTORS }
    }
    val orbsCount = remember(json, editDark) { ThemeStudio.orbs(editDark).size }

    SettingsSection("Фон и медиа") {
        StudioSimpleLayerRow(
            icon = Icons.Rounded.Wallpaper,
            title = tr("Фон клавиатуры"),
            subtitle = tr("{0} изм.", ThemeStudio.overrideCount(StudioTarget.Background)),
            previewColor = ThemeStudio.resolveDisplayColor(ThemeStudio.effective(listOf("keyboard"), "background")),
            selected = ThemeStudio.selectedTarget == StudioTarget.Background,
            onClick = {
                ThemeStudio.selectedTarget = StudioTarget.Background
                ThemeStudio.activeTab = StudioTab.MEDIA
            }
        )
        StudioSimpleLayerRow(
            icon = Icons.Rounded.BlurOn,
            title = tr("Орбы свечения"),
            subtitle = if (orbsCount == 0) tr("Нет орбов") else tr("Орбов: {0}", orbsCount),
            previewColor = ThemeStudio.orbs().firstOrNull()?.color?.let { ThemeStudio.resolveDisplayColor(it) },
            selected = ThemeStudio.selectedTarget == StudioTarget.Orbs,
            onClick = {
                ThemeStudio.selectedTarget = StudioTarget.Orbs
                ThemeStudio.activeTab = StudioTab.MEDIA
            }
        )
    }

    SettingsSection("Клавиши") {
        GroupItem {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("Слои клавиш"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = cs.onSurface
                    )
                    if (ThemeStudio.copiedStyleLabel != null) {
                        Text(
                            tr("В буфере: {0}", ThemeStudio.copiedStyleLabel),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.primary
                        )
                    }
                }
                FilledTonalButton(
                    onClick = { showAddLayer = true },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    shape = CircleShape
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr("Добавить слой"), style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        (STANDARD_KEY_SELECTORS + customSelectors).forEach { sel ->
            val target = StudioTarget.KeyGroup(sel)
            val path = target.jsonPath()
            val count = ThemeStudio.overrideCount(path)
            val isCustom = sel !in STANDARD_KEY_SELECTORS
            val hasDarkNode = isCustom && ThemeStudio.target(root, path, create = false, dark = true) != null
            val hasLightNode = isCustom && ThemeStudio.target(root, path, create = false, dark = false) != null
            val inheritedOnlyInDark = isCustom && editDark && !hasDarkNode && hasLightNode
            val darkOverrideOfLight = isCustom && editDark && hasDarkNode && hasLightNode
            val bgPreview = ThemeStudio.resolveDisplayColor(ThemeStudio.effectiveWithCascade(path, "background"))
            val isDeleteAction = when {
                !isCustom -> false
                darkOverrideOfLight -> false
                else -> true
            }
            val resetLabel = when {
                darkOverrideOfLight -> tr("Сбросить тёмный")
                inheritedOnlyInDark -> tr("Удалить слой из светлой")
                isCustom -> tr("Удалить")
                else -> tr("Сбросить")
            }

            StudioStyleLayerRow(
                title = target.displayTitle(),
                selectorTag = sel,
                overrideCount = count,
                inheritedBadge = if (inheritedOnlyInDark) tr("из светлой") else null,
                previewColor = bgPreview,
                selected = ThemeStudio.selectedTarget == target,
                canPaste = copied != null,
                canReset = count > 0 || isCustom,
                isDelete = isDeleteAction,
                resetContentDescription = resetLabel,
                onClick = {
                    ThemeStudio.selectedTarget = target
                    ThemeStudio.activeTab = StudioTab.INSPECTOR
                },
                onCopy = { ThemeStudio.copyStyle(path, target.displayTitle()) },
                onPaste = { ThemeStudio.pasteStyle(path) },
                onReset = {
                    if (inheritedOnlyInDark) {
                        confirmDeleteLightSelector = sel
                    } else {
                        ThemeStudio.removeNode(path)
                        if (ThemeStudio.selectedTarget == target && isCustom && !darkOverrideOfLight) {
                            ThemeStudio.selectedTarget = StudioTarget.KeyGroup("*")
                        }
                    }
                }
            )
        }
    }

    SettingsSection("Верхняя панель") {
        StudioStyleLayerRow(
            title = StudioTarget.Buttons.displayTitle(),
            selectorTag = "buttons",
            overrideCount = ThemeStudio.overrideCount(StudioTarget.Buttons),
            previewColor = ThemeStudio.resolveDisplayColor(ThemeStudio.effective(listOf("buttons"), "background")),
            selected = ThemeStudio.selectedTarget == StudioTarget.Buttons,
            canPaste = copied != null,
            canReset = ThemeStudio.overrideCount(StudioTarget.Buttons) > 0,
            isDelete = false,
            resetContentDescription = tr("Сбросить"),
            onClick = {
                ThemeStudio.selectedTarget = StudioTarget.Buttons
                ThemeStudio.activeTab = StudioTab.INSPECTOR
            },
            onCopy = { ThemeStudio.copyStyle(listOf("buttons"), StudioTarget.Buttons.displayTitle()) },
            onPaste = { ThemeStudio.pasteStyle(listOf("buttons")) },
            onReset = { ThemeStudio.removeNode(listOf("buttons")) }
        )
        StudioStyleLayerRow(
            title = StudioTarget.Chips.displayTitle(),
            selectorTag = "chips",
            overrideCount = ThemeStudio.overrideCount(StudioTarget.Chips),
            previewColor = ThemeStudio.resolveDisplayColor(ThemeStudio.effective(listOf("chips"), "background")),
            selected = ThemeStudio.selectedTarget == StudioTarget.Chips,
            canPaste = copied != null,
            canReset = ThemeStudio.overrideCount(StudioTarget.Chips) > 0,
            isDelete = false,
            resetContentDescription = tr("Сбросить"),
            onClick = {
                ThemeStudio.selectedTarget = StudioTarget.Chips
                ThemeStudio.activeTab = StudioTab.INSPECTOR
            },
            onCopy = { ThemeStudio.copyStyle(listOf("chips"), StudioTarget.Chips.displayTitle()) },
            onPaste = { ThemeStudio.pasteStyle(listOf("chips")) },
            onReset = { ThemeStudio.removeNode(listOf("chips")) }
        )
        GroupItem {
            Box(Modifier.padding(14.dp)) {
                StudioColorRow(listOf("keyboard"), "edge", "Верхняя кромка", "Тонкая световая линия по верху")
            }
        }
    }

    SettingsSection("Всплывашки и панели") {
        StudioStyleLayerRow(
            title = StudioTarget.Popup.displayTitle(),
            selectorTag = "popup",
            overrideCount = ThemeStudio.overrideCount(StudioTarget.Popup),
            previewColor = ThemeStudio.resolveDisplayColor(ThemeStudio.effective(listOf("popup"), "background")),
            selected = ThemeStudio.selectedTarget == StudioTarget.Popup,
            canPaste = copied != null,
            canReset = ThemeStudio.overrideCount(StudioTarget.Popup) > 0,
            isDelete = false,
            resetContentDescription = tr("Сбросить"),
            onClick = {
                ThemeStudio.selectedTarget = StudioTarget.Popup
                ThemeStudio.previewMode = StudioPreviewMode.POPUP
                ThemeStudio.activeTab = StudioTab.INSPECTOR
            },
            onCopy = { ThemeStudio.copyStyle(listOf("popup"), StudioTarget.Popup.displayTitle()) },
            onPaste = { ThemeStudio.pasteStyle(listOf("popup")) },
            onReset = { ThemeStudio.removeNode(listOf("popup")) }
        )
        StudioStyleLayerRow(
            title = StudioTarget.Panel.displayTitle(),
            selectorTag = "panel",
            overrideCount = ThemeStudio.overrideCount(StudioTarget.Panel),
            previewColor = ThemeStudio.resolveDisplayColor(ThemeStudio.effective(listOf("panel"), "background")),
            selected = ThemeStudio.selectedTarget == StudioTarget.Panel,
            canPaste = copied != null,
            canReset = ThemeStudio.overrideCount(StudioTarget.Panel) > 0,
            isDelete = false,
            resetContentDescription = tr("Сбросить"),
            onClick = {
                ThemeStudio.selectedTarget = StudioTarget.Panel
                ThemeStudio.previewMode = StudioPreviewMode.PANEL
                ThemeStudio.activeTab = StudioTab.INSPECTOR
            },
            onCopy = { ThemeStudio.copyStyle(listOf("panel"), StudioTarget.Panel.displayTitle()) },
            onPaste = { ThemeStudio.pasteStyle(listOf("panel")) },
            onReset = { ThemeStudio.removeNode(listOf("panel")) }
        )
    }

    SettingsSection("След свайпа") {
        StudioSimpleLayerRow(
            icon = Icons.Rounded.Gesture,
            title = tr("След свайп-набора"),
            subtitle = if (ThemeStudio.effective(listOf("keyboard"), "trail") != null) tr("Настроен") else tr("По умолчанию"),
            previewColor = ThemeStudio.resolveDisplayColor(ThemeStudio.effective(listOf("keyboard"), "trail")),
            selected = ThemeStudio.selectedTarget == StudioTarget.Trail,
            onClick = {
                ThemeStudio.selectedTarget = StudioTarget.Trail
                ThemeStudio.previewMode = StudioPreviewMode.TRAIL
                ThemeStudio.activeTab = StudioTab.MOTION
            }
        )
    }

    if (showAddLayer) {
        StudioAddLayerDialog(
            onDismiss = { showAddLayer = false },
            onAdd = { selector ->
                showAddLayer = false
                ThemeStudio.update { o -> ThemeStudio.target(o, listOf("keys", selector), create = true) }
                ThemeStudio.selectedTarget = StudioTarget.KeyGroup(selector)
                ThemeStudio.activeTab = StudioTab.INSPECTOR
            }
        )
    }

    confirmDeleteLightSelector?.let { sel ->
        val displayTitle = StudioTarget.KeyGroup(sel).displayTitle()
        AlertDialog(
            onDismissRequest = { confirmDeleteLightSelector = null },
            icon = { Icon(Icons.Rounded.DeleteOutline, null, tint = cs.error) },
            title = { Text(tr("Удалить слой «{0}»?", displayTitle)) },
            text = {
                Text(
                    tr("Этот пользовательский слой задан в светлой версии и наследуется тёмной. Удалить его из светлой версии?")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteLightSelector = null
                        ThemeStudio.update { o ->
                            ThemeStudio.target(o, listOf("keys"), create = false, dark = false)?.remove(sel)
                        }
                        if (ThemeStudio.selectedTarget == StudioTarget.KeyGroup(sel)) {
                            ThemeStudio.selectedTarget = StudioTarget.KeyGroup("*")
                        }
                    },
                    shape = CircleShape
                ) { Text(tr("Удалить")) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteLightSelector = null }) { Text(tr("Отмена")) }
            }
        )
    }
}

@Composable
private fun StudioSimpleLayerRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    previewColor: Int?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    GroupItem(onClick = onClick) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (selected) Modifier.background(cs.primaryContainer.copy(alpha = 0.32f)) else Modifier)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(previewColor?.let { Color(it) } ?: cs.secondaryContainer)
                    .border(1.dp, cs.outlineVariant, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = previewColor?.let { contentColorFor(Color(it)) } ?: cs.onSecondaryContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StudioStyleLayerRow(
    title: String,
    selectorTag: String,
    overrideCount: Int,
    inheritedBadge: String? = null,
    previewColor: Int?,
    selected: Boolean,
    canPaste: Boolean,
    canReset: Boolean,
    isDelete: Boolean,
    resetContentDescription: String,
    onClick: () -> Unit,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onReset: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    GroupItem(onClick = onClick) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (selected) Modifier.background(cs.primaryContainer.copy(alpha = 0.34f)) else Modifier)
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFCCCCCC), Color.White, Color(0xFFCCCCCC))))
                    .background(previewColor?.let { Color(it) } ?: Color.Transparent)
                    .border(
                        width = if (selected) 2.dp else 1.dp,
                        color = if (selected) cs.primary else cs.outlineVariant,
                        shape = RoundedCornerShape(10.dp)
                    )
            )
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (overrideCount > 0) {
                        Surface(
                            shape = CircleShape,
                            color = cs.primaryContainer,
                            contentColor = cs.onPrimaryContainer
                        ) {
                            Text(
                                tr("{0} изм.", overrideCount),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onPrimaryContainer
                            )
                        }
                    } else if (inheritedBadge != null) {
                        Surface(
                            shape = CircleShape,
                            color = cs.secondaryContainer,
                            contentColor = cs.onSecondaryContainer
                        ) {
                            Text(
                                inheritedBadge,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSecondaryContainer
                            )
                        }
                    }
                }
                Text(
                    selectorTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.size(40.dp),
                    colors = IconButtonDefaults.iconButtonColors(contentColor = cs.onSurfaceVariant)
                ) {
                    Icon(
                        Icons.Rounded.ContentCopy,
                        contentDescription = tr("Копировать стиль"),
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (canPaste) {
                    IconButton(
                        onClick = onPaste,
                        modifier = Modifier.size(40.dp),
                        colors = IconButtonDefaults.iconButtonColors(contentColor = cs.primary)
                    ) {
                        Icon(
                            Icons.Rounded.ContentPaste,
                            contentDescription = tr("Вставить стиль"),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (canReset) {
                    IconButton(
                        onClick = onReset,
                        modifier = Modifier.size(40.dp),
                        colors = IconButtonDefaults.iconButtonColors(
                            contentColor = if (isDelete) cs.error else cs.onSurfaceVariant
                        )
                    ) {
                        Icon(
                            if (isDelete) Icons.Rounded.DeleteOutline else Icons.Rounded.RestartAlt,
                            contentDescription = resetContentDescription,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioAddLayerDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit
) {
    var mode by remember { mutableStateOf("row") }
    var rowIdx by remember { mutableIntStateOf(0) }
    var singleKey by remember { mutableStateOf("") }
    var multiKeys by remember { mutableStateOf("") }
    var enterAction by remember { mutableStateOf("search") }

    val computedSelector: String? = when (mode) {
        "row" -> "row:$rowIdx"
        "key" -> singleKey.trim().lowercase().take(4).takeIf { it.isNotEmpty() }?.let { "key:$it" }
        "keys" -> multiKeys.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
            .takeIf { it.isNotEmpty() }?.joinToString(",")?.let { "keys:$it" }
        "enter" -> "enter:$enterAction"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Layers, null) },
        title = { Text(tr("Новый слой клавиш")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ButtonGroup(
                    options = listOf("row" to "Ряд", "key" to "Клавиша", "keys" to "Набор", "enter" to "Enter"),
                    selected = mode,
                    onSelect = { mode = it }
                )
                when (mode) {
                    "row" -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            (0..4).forEach { idx ->
                                FilterChip(
                                    selected = rowIdx == idx,
                                    onClick = { rowIdx = idx },
                                    label = { Text(tr("Ряд {0}", idx + 1)) },
                                    shape = CircleShape
                                )
                            }
                        }
                    }
                    "key" -> {
                        OutlinedTextField(
                            value = singleKey,
                            onValueChange = { singleKey = it.take(4) },
                            label = { Text(tr("Символ клавиши")) },
                            placeholder = { Text(tr("Например: а, q, @")) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    "keys" -> {
                        OutlinedTextField(
                            value = multiKeys,
                            onValueChange = { multiKeys = it.take(48) },
                            label = { Text(tr("Список через запятую")) },
                            placeholder = { Text(tr("Например: a,s,d,f или й,ц,у,к")) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    "enter" -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("search" to "Поиск", "send" to "Отправить", "go" to "Перейти", "next" to "Далее", "done" to "Готово")
                                .forEach { (id, label) ->
                                    FilterChip(
                                        selected = enterAction == id,
                                        onClick = { enterAction = id },
                                        label = { Text(tr(label)) },
                                        shape = CircleShape
                                    )
                                }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { computedSelector?.let(onAdd) },
                enabled = computedSelector != null,
                shape = CircleShape
            ) { Text(tr("Добавить")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Отмена")) }
        }
    )
}

// ============================================================================
// TAB 2: PALETTE (SMART GENERATOR, PHOTO EXTRACTION & COLOR TOKENS)
// ============================================================================

private fun harmonyIcon(harmony: PaletteHarmony): ImageVector = when (harmony) {
    PaletteHarmony.MATERIAL_YOU -> Icons.Rounded.AutoAwesome
    PaletteHarmony.NEON_CYBER -> Icons.Rounded.Bolt
    PaletteHarmony.GLASS_AIR -> Icons.Rounded.BlurOn
    PaletteHarmony.PASTEL -> Icons.Rounded.FilterVintage
    PaletteHarmony.MONOCHROME -> Icons.Rounded.Contrast
    PaletteHarmony.AMOLED -> Icons.Rounded.DarkMode
}

private fun hslPreviewColor(h: Float, s: Float, l: Float): Color {
    val argb = ColorUtils.HSLToColor(floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f)))
    return Color(argb)
}

private fun harmonyPreviewDots(seedArgb: Int, harmony: PaletteHarmony, dark: Boolean): List<Color> {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(seedArgb, hsl)
    val h = ((hsl[0] % 360f) + 360f) % 360f
    val sat = hsl[1].coerceIn(0.28f, 0.92f)
    return when (harmony) {
        PaletteHarmony.MATERIAL_YOU -> if (dark) {
            listOf(hslPreviewColor(h, 0.16f, 0.10f), hslPreviewColor(h, 0.16f, 0.22f), hslPreviewColor(h, sat * 0.88f, 0.72f))
        } else {
            listOf(hslPreviewColor(h, 0.16f, 0.94f), hslPreviewColor(h, 0.26f, 0.85f), hslPreviewColor(h, sat, 0.44f))
        }
        PaletteHarmony.NEON_CYBER -> if (dark) {
            listOf(hslPreviewColor(h, 0.34f, 0.06f), hslPreviewColor((h + 42f) % 360f, 0.34f, 0.16f), hslPreviewColor(h, 0.98f, 0.56f))
        } else {
            listOf(hslPreviewColor(h, 0.22f, 0.93f), hslPreviewColor((h + 42f) % 360f, 0.24f, 0.86f), hslPreviewColor(h, 0.96f, 0.46f))
        }
        PaletteHarmony.GLASS_AIR -> if (dark) {
            listOf(hslPreviewColor(h, 0.30f, 0.09f), Color(0x66FFFFFF), hslPreviewColor(h, sat, 0.64f))
        } else {
            listOf(hslPreviewColor(h, 0.30f, 0.88f), Color(0xCCFFFFFF), hslPreviewColor(h, sat, 0.48f))
        }
        PaletteHarmony.PASTEL -> if (dark) {
            listOf(hslPreviewColor(h, 0.24f, 0.12f), hslPreviewColor((h + 42f) % 360f, 0.28f, 0.22f), hslPreviewColor(h, 0.62f, 0.76f))
        } else {
            listOf(hslPreviewColor(h, 0.40f, 0.93f), hslPreviewColor((h + 42f) % 360f, 0.44f, 0.86f), hslPreviewColor(h, 0.64f, 0.66f))
        }
        PaletteHarmony.MONOCHROME -> if (dark) {
            listOf(Color(0xFF121212), Color(0xFF282828), hslPreviewColor(h, sat.coerceIn(0.68f, 0.95f), 0.62f))
        } else {
            listOf(Color(0xFFEFEFEF), Color(0xFFDCDCDC), hslPreviewColor(h, sat.coerceIn(0.68f, 0.95f), 0.45f))
        }
        PaletteHarmony.AMOLED -> if (dark) {
            listOf(Color(0xFF000000), Color(0xFF14161D), hslPreviewColor(h, sat.coerceIn(0.72f, 0.96f), 0.62f))
        } else {
            listOf(Color(0xFFF7F8FA), Color(0xFFE2E5EC), hslPreviewColor(h, sat.coerceIn(0.72f, 0.96f), 0.44f))
        }
    }
}

@Composable
private fun StudioPaletteTab(settings: KeyboardSettings) {
    val context = LocalContext.current
    val view = LocalView.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val json = ThemeStudio.json
    val editDark = ThemeStudio.editDark
    var subTab by remember { mutableStateOf("colors") }

    var seedArgb by remember { mutableIntStateOf(0xFF6750A4.toInt()) }
    var pickingSeed by remember { mutableStateOf(false) }
    var extractedColors by remember { mutableStateOf<List<Int>>(emptyList()) }
    var selectedHarmony by remember { mutableStateOf(PaletteHarmony.MATERIAL_YOU) }
    var useVariables by remember { mutableStateOf(true) }

    var showNewVarDialog by remember { mutableStateOf(false) }
    var editingVarColor by remember { mutableStateOf<Pair<String, String>?>(null) }
    var renamingVar by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val colors = withContext(Dispatchers.IO) {
                val bmp = decodeSmallBitmapForPalette(context, uri) ?: return@withContext emptyList()
                try {
                    ThemeStudio.extractColorsFromBitmap(bmp, maxColors = 6)
                } finally {
                    bmp.recycle()
                }
            }
            if (colors.isNotEmpty()) {
                extractedColors = colors
                seedArgb = colors.first()
                Toast.makeText(context, tr("Извлечено цветов: {0}", colors.size), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, tr("Не удалось извлечь цвета"), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val allVars = remember(json, editDark) { ThemeStudio.varsMap(editDark) }
    val ownVars = remember(json, editDark) { ThemeStudio.ownVarsMap(editDark) }
    var editingPaletteSlot by remember { mutableStateOf<Pair<String, String>?>(null) }

    // Компактный переключатель внутри вкладки Палитра: Цвета | Генератор | Переменные
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(cs.surfaceContainerHighest)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        listOf("colors" to "Цвета", "gen" to "Генератор", "vars" to "Переменные").forEach { (id, label) ->
            val sel = subTab == id
            val bg by animateColorAsState(if (sel) cs.primary else Color.Transparent, label = "palSubBg")
            val fg by animateColorAsState(if (sel) cs.onPrimary else cs.onSurfaceVariant, label = "palSubFg")
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(bg)
                    .clickable {
                        if (subTab != id) {
                            HapticsEngine.tick(context, view, settings)
                            subTab = id
                        }
                    }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = tr(label),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1
                )
            }
        }
    }

    if (subTab == "colors") {
        // Чистые плоские строки прямо на карточке — точь-в-точь как на макете!
        val paletteSlots = listOf(
            "background" to "Фон",
            "key" to "Клавиши",
            "keyText" to "Текст клавиш",
            "func" to "Служебные клавиши",
            "funcText" to "Текст служебных",
            "accent" to "Акцент",
            "accentText" to "Текст на акценте"
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            paletteSlots.forEach { (slot, title) ->
                val ownRaw = ThemeStudio.get(listOf("colors"), slot)?.toString()
                val effRaw = ThemeStudio.effective(listOf("colors"), slot)?.toString()
                val resolvedArgb = ThemeStudio.resolveDisplayColor(effRaw)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { editingPaletteSlot = slot to title }
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StudioCheckerboardBox(
                        modifier = Modifier
                            .size(34.dp)
                            .border(1.dp, cs.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (resolvedArgb != null) {
                            Box(Modifier.fillMaxSize().background(Color(resolvedArgb)))
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = tr(title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                ownRaw != null -> ownRaw
                                effRaw != null -> tr("{0} (из светлой)", effRaw)
                                else -> tr("Не задан")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            if (ownRaw != null) {
                                HapticsEngine.tick(context, view, settings)
                                ThemeStudio.setPaletteColor(slot, null)
                            }
                        },
                        enabled = ownRaw != null,
                        modifier = Modifier.size(38.dp),
                        colors = IconButtonDefaults.iconButtonColors(
                            contentColor = cs.onSurfaceVariant,
                            disabledContentColor = cs.onSurfaceVariant.copy(alpha = 0.25f)
                        )
                    ) {
                        Icon(Icons.Rounded.Refresh, tr("Сбросить"), modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.35f))
        StudioChoiceRow(
            path = listOf("keyboard"),
            field = "accentPolicy",
            title = "Системный акцент",
            options = listOf("" to "Авто", "follow" to "Подстраивать", "locked" to "Зафиксировать")
        )
    }

    editingPaletteSlot?.let { (slot, title) ->
        val curRaw = ThemeStudio.effective(listOf("colors"), slot)?.toString()
        StudioTokenColorDialog(
            title = title,
            currentRaw = curRaw,
            allowClear = true,
            onDismiss = { editingPaletteSlot = null },
            onPick = { picked ->
                ThemeStudio.setPaletteColor(slot, picked)
                editingPaletteSlot = null
            }
        )
    }

    if (subTab == "gen") SettingsSection("Умный генератор палитры") {
        GroupItem {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(seedArgb))
                            .border(1.5.dp, cs.outlineVariant, RoundedCornerShape(16.dp))
                            .clickable { pickingSeed = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = tr("Выбрать базовый цвет"),
                            tint = contentColorFor(Color(seedArgb)),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            tr("Базовый цвет"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = cs.onSurface
                        )
                        Text(
                            studioColorHex(seedArgb),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = cs.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = { photoPicker.launch("image/*") },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Image, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Из фото"), style = MaterialTheme.typography.labelLarge)
                    }
                }

                if (extractedColors.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            tr("Палитра из фото — нажмите, чтобы выбрать базовый цвет"),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            extractedColors.forEach { argb ->
                                val isSel = argb == seedArgb
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(
                                            width = if (isSel) 2.5.dp else 1.dp,
                                            color = if (isSel) cs.primary else cs.outlineVariant,
                                            shape = CircleShape
                                        )
                                        .clickable { seedArgb = argb },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSel) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = contentColorFor(Color(argb)),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 6 PaletteHarmony cards in 2-column grid with Material icons + 3-dot palette strip
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PaletteHarmony.entries.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { harmony ->
                                val isSel = selectedHarmony == harmony
                                val dots = remember(seedArgb, harmony, editDark) {
                                    harmonyPreviewDots(seedArgb, harmony, editDark)
                                }
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable { selectedHarmony = harmony },
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (isSel) cs.primaryContainer else cs.surfaceContainerHigh,
                                    contentColor = if (isSel) cs.onPrimaryContainer else cs.onSurface,
                                    border = if (isSel) {
                                        BorderStroke(1.5.dp, cs.primary)
                                    } else {
                                        BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.28f))
                                    }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Icon(
                                                harmonyIcon(harmony),
                                                contentDescription = null,
                                                tint = if (isSel) cs.onPrimaryContainer else cs.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                dots.forEach { dot ->
                                                    Box(
                                                        modifier = Modifier
                                                            .size(12.dp)
                                                            .clip(CircleShape)
                                                            .background(dot)
                                                            .border(
                                                                1.dp,
                                                                cs.outlineVariant.copy(alpha = 0.65f),
                                                                CircleShape
                                                            )
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            tr(harmony.title),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSel) cs.onPrimaryContainer else cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            tr(harmony.subtitle),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSel) {
                                                cs.onPrimaryContainer.copy(alpha = 0.82f)
                                            } else {
                                                cs.onSurfaceVariant
                                            },
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            tr("Связать через переменные \$var"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSurface
                        )
                        Text(
                            tr("Изменение одной переменной обновит всю тему"),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = useVariables,
                        onCheckedChange = { useVariables = it },
                        thumbContent = if (useVariables) {
                            { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                        } else null
                    )
                }

                Button(
                    onClick = {
                        ThemeStudio.applyGeneratedPalette(seedArgb, selectedHarmony, useVariables)
                        Toast.makeText(context, tr("Светлая и тёмная тема сгенерированы"), Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Сгенерировать светлую и тёмную тему"))
                }
            }
        }
    }

    if (subTab == "vars") SettingsSection("Цветовые переменные (\$var)") {
        GroupItem {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    tr("Поддерживаются \$имя, \$имя@50%, \$имя+15%, \$имя-20%"),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = { showNewVarDialog = true },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    shape = CircleShape
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr("Новая"), style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (allVars.isEmpty()) {
            GroupItem {
                Text(
                    tr("Пока нет переменных. Создайте переменную или сгенерируйте палитру выше."),
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant
                )
            }
        } else {
            allVars.forEach { (name, rawVal) ->
                val resolved = ThemeStudio.resolveDisplayColor(rawVal)
                val isOwn = name in ownVars
                GroupItem(onClick = { editingVarColor = name to rawVal }) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFFCCCCCC), Color.White, Color(0xFFCCCCCC))))
                                .background(resolved?.let { Color(it) } ?: Color.Transparent)
                                .border(1.dp, cs.outlineVariant, RoundedCornerShape(10.dp))
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                "\$$name",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = cs.onSurface
                            )
                            Text(
                                if (isOwn) rawVal else tr("{0} (из светлой)", rawVal),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = cs.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { renamingVar = name },
                            modifier = Modifier.size(40.dp),
                            colors = IconButtonDefaults.iconButtonColors(contentColor = cs.onSurfaceVariant)
                        ) {
                            Icon(Icons.Rounded.Edit, tr("Переименовать"), modifier = Modifier.size(18.dp))
                        }
                        if (isOwn) {
                            IconButton(
                                onClick = { ThemeStudio.deleteVar(name) },
                                modifier = Modifier.size(40.dp),
                                colors = IconButtonDefaults.iconButtonColors(contentColor = cs.error)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, tr("Удалить"), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickingSeed) {
        ColorPickerDialog(
            title = "Базовый цвет генератора",
            initial = seedArgb,
            allowAuto = false,
            onDismiss = { pickingSeed = false },
            withAlpha = false
        ) { c ->
            seedArgb = c
            pickingSeed = false
        }
    }

    if (showNewVarDialog) {
        StudioNewVarDialog(
            onDismiss = { showNewVarDialog = false },
            onCreate = { name, hex ->
                showNewVarDialog = false
                ThemeStudio.setVar(name, hex)
            }
        )
    }

    editingVarColor?.let { (name, rawVal) ->
        val initialArgb = ThemeStudio.resolveDisplayColor(rawVal) ?: 0xFF4F6BFF.toInt()
        ColorPickerDialog(
            title = "\$$name",
            initial = initialArgb,
            allowAuto = false,
            onDismiss = { editingVarColor = null },
            withAlpha = true
        ) { c ->
            ThemeStudio.setVar(name, studioColorHex(c))
            editingVarColor = null
        }
    }

    renamingVar?.let { oldName ->
        TextInputDialog(
            title = "Переименовать переменную",
            initial = oldName,
            hint = "Только латиница, цифры и _",
            onDismiss = { renamingVar = null }
        ) { next ->
            renamingVar = null
            ThemeStudio.renameVar(oldName, next)
        }
    }
}

@Composable
private fun StudioNewVarDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var argb by remember { mutableIntStateOf(0xFF4F6BFF.toInt()) }
    var pickColor by remember { mutableStateOf(false) }
    val valid = Regex("^[A-Za-z_][A-Za-z0-9_-]{0,31}$").matches(name.trim().removePrefix("$"))

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Palette, null) },
        title = { Text(tr("Новая переменная цвета")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(32) },
                    label = { Text(tr("Имя переменной")) },
                    prefix = { Text("$") },
                    placeholder = { Text("accentSoft") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cs.surfaceContainerHighest)
                        .clickable { pickColor = true }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(argb))
                            .border(1.dp, cs.outlineVariant, RoundedCornerShape(10.dp))
                    )
                    Column(Modifier.weight(1f)) {
                        Text(tr("Значение цвета"), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                        Text(
                            studioColorHex(argb),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = cs.onSurfaceVariant
                        )
                    }
                    Icon(Icons.Rounded.Edit, null, tint = cs.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.trim().removePrefix("$"), studioColorHex(argb)) },
                enabled = valid,
                shape = CircleShape
            ) { Text(tr("Создать")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } }
    )

    if (pickColor) {
        ColorPickerDialog(
            title = "Цвет переменной",
            initial = argb,
            allowAuto = false,
            onDismiss = { pickColor = false },
            withAlpha = true
        ) { c ->
            argb = c
            pickColor = false
        }
    }
}

private fun decodeSmallBitmapForPalette(context: Context, uri: Uri): Bitmap? = runCatching {
    val maxSide = 256
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val src = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > maxSide) {
                val scale = maxSide.toFloat() / longest.toFloat()
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1)
                )
            }
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth / (sample * 2), bounds.outHeight / (sample * 2)) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
}.getOrNull()

// ============================================================================
// TAB 5: MOTION (TYPOGRAPHY, ICONS, SWIPE TRAIL, ANIMATIONS, SOUND & HAPTICS)
// ============================================================================

@Composable
private fun StudioMotionTab(settings: KeyboardSettings) {
    val context = LocalContext.current
    val view = LocalView.current
    val cs = MaterialTheme.colorScheme
    val kb = listOf("keyboard")

    SettingsSection("Типографика и иконки") {
        GroupItem {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StudioChoiceRow(
                    path = kb,
                    field = "font",
                    title = "Шрифт темы",
                    options = listOf(
                        "" to "Из настроек",
                        "custom" to "Свой (.ttf)",
                        "sans" to "Системный",
                        "inter" to "Inter",
                        "geist" to "Geist",
                        "pixel" to "Пиксели",
                        "tektur" to "Tektur",
                        "nothing" to "Matrix",
                        "nothing_sc" to "Matrix SC",
                        "mono" to "Моно",
                        "serif" to "Serif",
                        "cursive" to "Курсив"
                    )
                )

                // Стиль иконок: в тёмной теме при выборе «Обычные» пишем "default",
                // чтобы можно было явно переопределить "lucide" из светлой темы.
                val iconOwn = (ThemeStudio.get(kb, "iconStyle") as? String)?.lowercase(Locale.US).orEmpty()
                val iconInherited = (ThemeStudio.inherited(kb, "iconStyle") as? String)?.lowercase(Locale.US).orEmpty()
                val iconEffective = iconOwn.ifEmpty { iconInherited }
                val iconSelected = if (iconEffective == "lucide") "lucide" else "default"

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
                            text = tr("Стиль иконок"),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSurface
                        )
                        if (ThemeStudio.editDark && iconOwn.isEmpty() && iconInherited == "lucide") {
                            Text(
                                text = "${tr("Наследуется")}: Lucide (iOS)",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                    ButtonGroup(
                        options = listOf("default" to "Обычные", "lucide" to "Lucide (iOS)"),
                        selected = iconSelected,
                        onSelect = { picked ->
                            if (picked == "lucide") {
                                ThemeStudio.set(kb, "iconStyle", "lucide")
                            } else {
                                ThemeStudio.set(kb, "iconStyle", if (ThemeStudio.editDark) "default" else null)
                            }
                        }
                    )
                }
            }
        }
    }

    SettingsSection("След свайп-набора") {
        if (ThemeStudio.previewMode != StudioPreviewMode.TRAIL) {
            GroupItem(onClick = { ThemeStudio.previewMode = StudioPreviewMode.TRAIL }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Gesture, null, tint = cs.primary)
                    Text(
                        tr("Включить предпросмотр следа на холсте"),
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        GroupItem {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioColorRow(kb, "trail", "Цвет следа")
                StudioSliderRow(kb, "trailWidth", "Толщина следа", 2f..16f, "dp1", defaultHint = 6f)
                StudioColorRow(kb, "trailGlow", "Свечение следа")
            }
        }
    }

    SettingsSection("Анимации интерфейса") {
        GroupItem {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StudioChoiceRow(
                    path = kb,
                    field = "animPopup",
                    title = "Анимация всплывашки",
                    options = listOf(
                        "" to "Из настроек",
                        "POP" to "Прыжок",
                        "ZOOM" to "Зум",
                        "SLIDE" to "Выезд",
                        "FADE" to "Проявление",
                        "NONE" to "Нет"
                    )
                )
                StudioChoiceRow(
                    path = kb,
                    field = "animPanel",
                    title = "Анимация панелей",
                    options = listOf(
                        "" to "Из настроек",
                        "WAVE" to "Волна",
                        "WAVE_SCALE" to "Волна+",
                        "CENTER" to "Из центра",
                        "SPLIT" to "Разлёт",
                        "FOLD" to "Складка",
                        "CASCADE" to "Каскад",
                        "SWEEP" to "Смах",
                        "SCALE" to "Масштаб",
                        "SLIDE" to "Выезд",
                        "FADE" to "Плавная",
                        "NONE" to "Нет"
                    )
                )
            }
        }
    }

    SettingsSection("Звук и виброотклик темы") {
        val chosenSound = ThemeStudio.effective(kb, "soundStyle")?.toString()?.uppercase(Locale.US).orEmpty()
        GroupItem {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioChoiceRow(
                    path = kb,
                    field = "soundStyle",
                    title = "Звук нажатий",
                    options = listOf(
                        "" to "Из настроек",
                        "SYSTEM" to "Системный",
                        "SOFT" to "Мягкий",
                        "BUBBLE" to "Пузырёк",
                        "WOOD" to "Дерево",
                        "MECHANICAL" to "Механика",
                        "GLASS" to "Стекло"
                    )
                )
                FilledTonalButton(
                    onClick = {
                        val previewSettings = settings.copy(
                            soundEnabled = true,
                            soundVolume = max(settings.soundVolume, 0.7f),
                            soundStyle = chosenSound.ifBlank { settings.soundStyle }
                        )
                        HapticsEngine.previewSound(context, previewSettings, special = false)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                ) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Прослушать"))
                }
            }
        }

        val chosenHaptic = ThemeStudio.effective(kb, "hapticMode")?.toString()?.uppercase(Locale.US).orEmpty()
        GroupItem {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioChoiceRow(
                    path = kb,
                    field = "hapticMode",
                    title = "Виброотклик",
                    options = listOf(
                        "" to "Из настроек",
                        "SYSTEM" to "Системный",
                        "CLICK" to "Клик",
                        "TICK" to "Тик",
                        "HEAVY" to "Сильный"
                    )
                )
                FilledTonalButton(
                    onClick = {
                        val previewSettings = settings.copy(
                            soundEnabled = false,
                            hapticsEnabled = true,
                            hapticMode = chosenHaptic.ifBlank { settings.hapticMode }
                        )
                        HapticsEngine.keyPress(context, view, previewSettings, special = false)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                ) {
                    Icon(Icons.Rounded.Vibration, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Проверить вибро"))
                }
            }
        }
    }

    // Индивидуальные звуки клавиш внутри темы
    val keySoundList = remember(ThemeStudio.json, ThemeStudio.editDark) { ThemeStudio.keySoundEntries() }
    var showAddKeySoundDialog by remember { mutableStateOf(false) }
    val soundScope = rememberCoroutineScope()
    SettingsSection("Свой звук для каждой клавиши") {
        ActionItem(
            icon = Icons.Rounded.MusicNote,
            title = "Назначить звук клавише",
            subtitle = "Синтезированный звук или свой аудиофайл в теме",
            onClick = { showAddKeySoundDialog = true }
        )
        keySoundList.forEach { (sel, spec) ->
            val special = sel in setOf("space", "enter", "backspace", "shift", "func")
            ActionItem(
                icon = Icons.Rounded.AudioFile,
                title = keySoundSelectorTitle(sel),
                subtitle = keySoundValueTitle(spec),
                onClick = {
                    ThemeStudio.selectedTarget = StudioTarget.KeyGroup(sel)
                    ThemeStudio.activeTab = StudioTab.INSPECTOR
                },
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!spec.equals("NONE", true)) {
                            IconButton(
                                onClick = {
                                    val vol = max(settings.soundVolume, 0.7f)
                                    if (spec.startsWith("asset:")) {
                                        val f = ThemeAssets.decodeSoundFile(
                                            context,
                                            ThemeStudio.pluginId(),
                                            ThemeStudio.filesMap(),
                                            spec.removePrefix("asset:")
                                        )
                                        HapticsEngine.previewKeySound(context, vol, null, customFile = f, special = special)
                                    } else {
                                        HapticsEngine.previewKeySound(context, vol, spec, special = special)
                                    }
                                },
                                modifier = Modifier.size(40.dp),
                                colors = IconButtonDefaults.iconButtonColors(contentColor = cs.primary)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, tr("Прослушать"))
                            }
                        }
                        IconButton(
                            onClick = { ThemeStudio.clearBundledKeySound(listOf("keys", sel)) },
                            modifier = Modifier.size(40.dp),
                            colors = IconButtonDefaults.iconButtonColors(contentColor = cs.error)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, tr("Удалить"))
                        }
                    }
                }
            )
        }
    }

    if (showAddKeySoundDialog) {
        var selTarget by remember { mutableStateOf("space") }
        var customChar by remember { mutableStateOf("") }
        var useCustom by remember { mutableStateOf(false) }
        var chosenSpec by remember { mutableStateOf(KeySoundStyle.WOOD.id) }
        var importing by remember { mutableStateOf(false) }

        val effectiveSel = if (useCustom && customChar.trim().isNotEmpty()) {
            "key:${customChar.trim().lowercase().take(4)}"
        } else selTarget
        val special = effectiveSel in setOf("space", "enter", "backspace", "shift", "func")

        val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                importing = true
                soundScope.launch {
                    val res = withContext(Dispatchers.IO) { ThemeAssets.importSoundToBase64(context, uri) }
                    importing = false
                    res.onSuccess { (name, b64) ->
                        val safeSel = effectiveSel.replace(Regex("[^A-Za-z0-9_]"), "_").take(16).ifBlank { "key" }
                        val ext = name.substringAfterLast('.', "wav").filter { it.isLetterOrDigit() }.take(5).ifEmpty { "wav" }
                        val assetPath = "sounds/${safeSel}_${if (ThemeStudio.editDark) "d" else "l"}.$ext"
                        ThemeStudio.setBundledKeySound(listOf("keys", effectiveSel), assetPath, b64)
                        val f = ThemeAssets.decodeSoundFile(context, ThemeStudio.pluginId(), ThemeStudio.filesMap(), assetPath)
                        HapticsEngine.previewKeySound(context, max(settings.soundVolume, 0.7f), null, customFile = f, special = special)
                        showAddKeySoundDialog = false
                    }.onFailure {
                        Toast.makeText(context, it.message ?: tr("Не удалось открыть аудиофайл"), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        val quickGroups = listOf(
            "space" to "Пробел", "enter" to "Enter", "backspace" to "Стереть",
            "shift" to "Shift", "letter" to "Буквы", "digit" to "Цифры",
            "punct" to "Знаки", "func" to "Служебные", "mode" to "?123",
            "globe" to "Язык", "emoji" to "Эмодзи"
        )
        AlertDialog(
            onDismissRequest = { showAddKeySoundDialog = false },
            shape = RoundedCornerShape(28.dp),
            containerColor = cs.surfaceContainerHigh,
            icon = { Icon(Icons.Rounded.MusicNote, null, tint = cs.primary) },
            title = { Text(tr("Звук для клавиши в теме"), fontWeight = FontWeight.Bold, color = cs.onSurface) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(tr("Клавиша или группа"), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        quickGroups.forEach { (id, title) ->
                            FilterChip(
                                selected = !useCustom && selTarget == id,
                                onClick = { useCustom = false; selTarget = id },
                                label = { Text(tr(title)) },
                                shape = CircleShape
                            )
                        }
                        FilterChip(
                            selected = useCustom,
                            onClick = { useCustom = true },
                            label = { Text(tr("Одна клавиша…")) },
                            shape = CircleShape
                        )
                    }
                    if (useCustom) {
                        OutlinedTextField(
                            value = customChar,
                            onValueChange = { customChar = it.take(4) },
                            label = { Text(tr("Буква или символ")) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
                    Text(tr("Выберите звук"), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                    val presets = listOf(
                        KeySoundStyle.SOFT.id to "Мягкий",
                        KeySoundStyle.BUBBLE.id to "Пузырёк",
                        KeySoundStyle.WOOD.id to "Дерево",
                        KeySoundStyle.MECHANICAL.id to "Механика",
                        KeySoundStyle.GLASS.id to "Стекло",
                        KeySoundStyle.SYSTEM.id to "Системный",
                        "NONE" to "Без звука"
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        presets.forEach { (id, title) ->
                            FilterChip(
                                selected = chosenSpec.equals(id, true),
                                onClick = {
                                    chosenSpec = id
                                    HapticsEngine.previewKeySound(context, max(settings.soundVolume, 0.7f), id, special = special)
                                },
                                label = { Text(tr(title)) },
                                shape = CircleShape
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { audioPicker.launch("audio/*") },
                        enabled = !importing,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.AudioFile, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr(if (importing) "Загрузка аудио…" else "Прикрепить свой аудиофайл (.mp3, .ogg, .wav)"))
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        ThemeStudio.set(listOf("keys", effectiveSel), "sound", chosenSpec)
                        showAddKeySoundDialog = false
                    },
                    enabled = !useCustom || customChar.trim().isNotEmpty(),
                    shape = CircleShape
                ) { Text(tr("Сохранить")) }
            },
            dismissButton = {
                TextButton(onClick = { showAddKeySoundDialog = false }) { Text(tr("Отмена")) }
            }
        )
    }
}

// ============================================================================
// TAB 6: OPTIONS (KWGT-STYLE CUSTOM THEME OPTIONS BUILDER)
// ============================================================================

private fun parseLocaleFloat(raw: String): Float? = raw.trim().replace(',', '.').toFloatOrNull()

@Composable
private fun StudioOptionsTab() {
    val cs = MaterialTheme.colorScheme
    val json = ThemeStudio.json
    val options = remember(json) { ThemeStudio.declaredOptions() }
    var editingOption by remember { mutableStateOf<EditableOption?>(null) }
    var creatingOption by remember { mutableStateOf(false) }

    SettingsSection("Настройки для пользователей темы") {
        GroupItem {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    tr("Опции, добавленные здесь, появятся в разделе «Настройки темы» у каждого, кто установит вашу тему."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant
                )
                Button(
                    onClick = { creatingOption = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Добавить опцию"))
                }
            }
        }

        if (options.isEmpty()) {
            GroupItem {
                Text(
                    tr("Своих опций пока нет — добавьте ползунок (например, матовость стекла или силу свечения) или переключатель."),
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        } else {
            options.forEach { opt ->
                val typeLabel = when (opt.type.lowercase(Locale.US)) {
                    "toggle" -> tr("Переключатель")
                    "choice" -> tr("Выбор")
                    else -> tr("Ползунок")
                }
                val details = when (opt.type.lowercase(Locale.US)) {
                    "toggle" -> tr("По умолчанию: {0}", if (opt.defaultVal == true) tr("Вкл") else tr("Выкл"))
                    "slider" -> buildString {
                        if (opt.knob.isNotBlank()) append("${opt.knob} · ")
                        append("${opt.min}..${opt.max} (${opt.defaultVal})")
                    }
                    "choice" -> "${opt.id} · ${tr("По умолчанию: {0}", opt.defaultVal.toString())}"
                    else -> opt.id
                }
                GroupItem(onClick = { editingOption = opt }) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    opt.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = cs.secondaryContainer,
                                    contentColor = cs.onSecondaryContainer
                                ) {
                                    Text(
                                        typeLabel,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSecondaryContainer
                                    )
                                }
                            }
                            Text(
                                details,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { editingOption = opt },
                            modifier = Modifier.size(40.dp),
                            colors = IconButtonDefaults.iconButtonColors(contentColor = cs.onSurfaceVariant)
                        ) {
                            Icon(Icons.Rounded.Edit, tr("Изменить"), modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { ThemeStudio.removeOption(opt.id) },
                            modifier = Modifier.size(40.dp),
                            colors = IconButtonDefaults.iconButtonColors(contentColor = cs.error)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, tr("Удалить"), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    if (creatingOption || editingOption != null) {
        val prevId = editingOption?.id
        StudioOptionEditorDialog(
            initial = editingOption,
            onDismiss = {
                creatingOption = false
                editingOption = null
            },
            onSave = { opt ->
                creatingOption = false
                editingOption = null
                ThemeStudio.addOrUpdateOption(opt, previousId = prevId)
            }
        )
    }
}

@Composable
private fun StudioOptionEditorDialog(
    initial: EditableOption?,
    onDismiss: () -> Unit,
    onSave: (EditableOption) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val isChoice = initial?.type?.equals("choice", ignoreCase = true) == true
    var type by remember(initial) {
        mutableStateOf(
            when (initial?.type?.lowercase(Locale.US)) {
                "toggle" -> "toggle"
                "choice" -> "choice"
                else -> "slider"
            }
        )
    }
    var title by remember(initial) { mutableStateOf(initial?.title ?: "") }
    var id by remember(initial) { mutableStateOf(initial?.id ?: "") }
    var knob by remember(initial) { mutableStateOf(initial?.knob?.ifBlank { "radiusScale" } ?: "radiusScale") }
    var minStr by remember(initial) { mutableStateOf((initial?.min ?: 0f).toString()) }
    var maxStr by remember(initial) { mutableStateOf((initial?.max ?: 2f).toString()) }
    var defNumStr by remember(initial) { mutableStateOf(((initial?.defaultVal as? Number)?.toFloat() ?: 1f).toString()) }
    var format by remember(initial) { mutableStateOf(initial?.format?.ifBlank { "percent" } ?: "percent") }
    var defBool by remember(initial) { mutableStateOf(initial?.defaultVal == true) }
    var onPatch by remember(initial) { mutableStateOf(initial?.onPatchJson.orEmpty()) }
    var offPatch by remember(initial) { mutableStateOf(initial?.offPatchJson.orEmpty()) }

    val fallbackToggleId = remember(initial) {
        initial?.id?.takeIf { it.isNotBlank() } ?: "opt_toggle_${System.currentTimeMillis() % 10000}"
    }

    val onPatchValid = onPatch.isBlank() || runCatching { JSONObject(onPatch) }.isSuccess
    val offPatchValid = offPatch.isBlank() || runCatching { JSONObject(offPatch) }.isSuccess
    val finalId = id.trim().ifBlank {
        when (type) {
            "slider" -> "opt_${knob.replace('.', '_')}"
            "choice" -> initial?.id?.takeIf { it.isNotBlank() } ?: fallbackToggleId
            else -> fallbackToggleId
        }
    }
    val canSave = title.trim().isNotEmpty() && (type != "toggle" || (onPatchValid && offPatchValid))

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.DisplaySettings, null) },
        title = { Text(if (initial == null) tr("Новая опция темы") else tr("Изменить опцию")) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isChoice) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.secondaryContainer,
                        contentColor = cs.onSecondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Info,
                                contentDescription = null,
                                tint = cs.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                tr("Опция типа «Выбор»: список вариантов и значение по умолчанию сохраняются автоматически. Для правки вариантов используйте вкладку «Код»."),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSecondaryContainer
                            )
                        }
                    }
                } else {
                    ButtonGroup(
                        options = listOf("slider" to "Ползунок", "toggle" to "Переключатель"),
                        selected = type,
                        onSelect = { type = it }
                    )
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(40) },
                    label = { Text(tr("Название")) },
                    placeholder = { Text(tr("Например: Матовость клавиш")) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = id,
                    onValueChange = { id = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '-' }.take(32) },
                    label = { Text(tr("ID (необязательно)")) },
                    placeholder = { Text(finalId) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                when (type) {
                    "slider" -> {
                        Text(
                            tr("Привязка к параметру (knob)"),
                            style = MaterialTheme.typography.labelLarge,
                            color = cs.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OPTION_KNOB_PRESETS.forEach { preset ->
                                FilterChip(
                                    selected = knob == preset.id,
                                    onClick = {
                                        knob = preset.id
                                        if (title.isBlank()) title = tr(preset.title)
                                        minStr = preset.min.toString()
                                        maxStr = preset.max.toString()
                                        defNumStr = preset.defaultVal.toString()
                                        format = preset.format
                                    },
                                    label = { Text(tr(preset.title), style = MaterialTheme.typography.labelSmall) },
                                    shape = CircleShape
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = minStr,
                                onValueChange = { minStr = it },
                                label = { Text("Min") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = maxStr,
                                onValueChange = { maxStr = it },
                                label = { Text("Max") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = defNumStr,
                                onValueChange = { defNumStr = it },
                                label = { Text("Def") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        ButtonGroup(
                            options = listOf("percent" to "%", "dp" to "dp", "x" to "×", "int" to "123"),
                            selected = format,
                            onSelect = { format = it }
                        )
                    }
                    "toggle" -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                tr("Включено по умолчанию"),
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface
                            )
                            Switch(
                                checked = defBool,
                                onCheckedChange = { defBool = it },
                                thumbContent = if (defBool) {
                                    { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                                } else null
                            )
                        }
                        OutlinedTextField(
                            value = onPatch,
                            onValueChange = { onPatch = it },
                            label = { Text(tr("JSON-патч при ВКЛ (необязательно)")) },
                            placeholder = { Text("""{"keys":{"*":{"shadow":6}}}""") },
                            isError = !onPatchValid,
                            maxLines = 4,
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = offPatch,
                            onValueChange = { offPatch = it },
                            label = { Text(tr("JSON-патч при ВЫКЛ (необязательно)")) },
                            placeholder = { Text("""{"keys":{"*":{"shadow":0}}}""") },
                            isError = !offPatchValid,
                            maxLines = 4,
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    "choice" -> Unit
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val minV = parseLocaleFloat(minStr) ?: 0f
                    val maxV = (parseLocaleFloat(maxStr) ?: 1f).coerceAtLeast(minV + 0.01f)
                    val defV = (parseLocaleFloat(defNumStr) ?: minV).coerceIn(minV, maxV)
                    onSave(
                        EditableOption(
                            id = finalId,
                            title = title.trim(),
                            type = type,
                            defaultVal = when (type) {
                                "toggle" -> defBool
                                "choice" -> initial?.defaultVal ?: ""
                                else -> defV
                            },
                            min = minV,
                            max = maxV,
                            knob = if (type == "slider") knob else "",
                            format = format,
                            onPatchJson = if (type == "toggle") onPatch.trim() else "",
                            offPatchJson = if (type == "toggle") offPatch.trim() else ""
                        )
                    )
                },
                enabled = canSave,
                shape = CircleShape
            ) { Text(tr("Сохранить")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } }
    )
}

// ============================================================================
// TAB 7: CODE (METADATA & RAW JSON STUDIO)
// ============================================================================

private fun estimateAssetSizeLabel(rawValue: String): String {
    if (rawValue.startsWith(PluginArchive.PREFIX)) return tr("архив")
    val payload = rawValue.substringAfter("base64,", rawValue).trim()
    val bytes = (payload.length.toLong() * 3L) / 4L
    return when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "${(bytes / 1024L).coerceAtLeast(1L)} КБ"
        else -> "$bytes Б"
    }
}

private fun formatTotalAssetsSize(files: Map<String, String>): String {
    var totalBytes = 0L
    var archiveCount = 0
    files.values.forEach { v ->
        if (v.startsWith(PluginArchive.PREFIX)) {
            archiveCount++
        } else {
            val payload = v.substringAfter("base64,", v).trim()
            totalBytes += (payload.length.toLong() * 3L) / 4L
        }
    }
    val sizeText = when {
        totalBytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f МБ", totalBytes / (1024.0 * 1024.0))
        totalBytes >= 1024L -> "${(totalBytes / 1024L).coerceAtLeast(1L)} КБ"
        totalBytes > 0L -> "$totalBytes Б"
        else -> ""
    }
    return when {
        sizeText.isNotEmpty() && archiveCount > 0 -> "$sizeText + $archiveCount ${tr("в архиве")}"
        sizeText.isNotEmpty() -> sizeText
        archiveCount > 0 -> tr("в архиве: {0}", archiveCount)
        else -> "0 Б"
    }
}

@Composable
private fun StudioCodeTab() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val json = ThemeStudio.json
    val root = remember(json) { ThemeStudio.root() }
    val studioError = remember(json) { ThemeStudio.error() }
    val filesMap = remember(json) { ThemeStudio.filesMap() }

    var rawText by remember { mutableStateOf(ThemeStudio.exportEditableJsonWithoutFiles()) }
    var rawDirty by remember { mutableStateOf(false) }

    // Debounced sync: avoid reformatting on every metadata keystroke and never clobber active raw edits
    LaunchedEffect(json) {
        if (rawDirty) return@LaunchedEffect
        delay(220L)
        val fresh = ThemeStudio.exportEditableJsonWithoutFiles()
        if (fresh != rawText) {
            rawText = fresh
        }
    }

    val localError = remember(rawText) {
        runCatching {
            val parsed = JSONObject(rawText)
            val skinObj = parsed.optJSONObject("skin")
                ?: throw IllegalArgumentException(tr("Отсутствует секция skin"))
            SkinParser.parse(skinObj)
            PluginParser.parse(rawText, false)
            null
        }.getOrElse { it.message ?: tr("Ошибка синтаксиса JSON") }
    }

    SettingsSection("Метаданные темы") {
        GroupItem {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = root.optString("name"),
                    onValueChange = { v -> ThemeStudio.update(recordUndo = false) { it.put("name", v.take(40)) } },
                    label = { Text(tr("Название")) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = root.optString("author"),
                        onValueChange = { v -> ThemeStudio.update(recordUndo = false) { it.put("author", v.take(40)) } },
                        label = { Text(tr("Автор")) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = root.optString("version"),
                        onValueChange = { v -> ThemeStudio.update(recordUndo = false) { it.put("version", v.take(16)) } },
                        label = { Text(tr("Версия")) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.width(104.dp)
                    )
                }
                OutlinedTextField(
                    value = root.optString("icon"),
                    onValueChange = { v -> ThemeStudio.update(recordUndo = false) { it.put("icon", v.take(4)) } },
                    label = { Text(tr("Значок темы (необязательно)")) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = root.optString("description"),
                    onValueChange = { v -> ThemeStudio.update(recordUndo = false) { it.put("description", v.take(160)) } },
                    label = { Text(tr("Описание")) },
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (filesMap.isNotEmpty()) {
        SettingsSection("Встроенные файлы темы") {
            GroupItem {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconBadge(Icons.AutoMirrored.Rounded.InsertDriveFile)
                            Column {
                                Text(
                                    tr("Файлов в теме: {0}", filesMap.size),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onSurface
                                )
                                Text(
                                    tr("Скрыты из редактора JSON и сохраняются автоматически"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = cs.secondaryContainer,
                            contentColor = cs.onSecondaryContainer
                        ) {
                            Text(
                                formatTotalAssetsSize(filesMap),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onSecondaryContainer
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        filesMap.forEach { (name, rawVal) ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = cs.surfaceContainerHigh,
                                contentColor = cs.onSurface
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        name,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        estimateAssetSizeLabel(rawVal),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    SettingsSection("Исходный JSON") {
        GroupItem {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val activeErr = localError ?: studioError
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (activeErr == null) cs.primaryContainer else cs.errorContainer,
                    contentColor = if (activeErr == null) cs.onPrimaryContainer else cs.onErrorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            if (activeErr == null) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (activeErr == null) cs.onPrimaryContainer else cs.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            activeErr ?: if (rawDirty) tr("JSON корректен — нажмите «Применить JSON»") else tr("JSON корректен"),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (activeErr == null) cs.onPrimaryContainer else cs.onErrorContainer
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            ThemeStudio.applyEditableJsonPreservingFiles(rawText)
                                .onSuccess {
                                    rawDirty = false
                                    rawText = ThemeStudio.exportEditableJsonWithoutFiles()
                                    Toast.makeText(context, tr("JSON применён"), Toast.LENGTH_SHORT).show()
                                }
                                .onFailure {
                                    Toast.makeText(context, tr("Ошибка JSON: {0}", it.message), Toast.LENGTH_LONG).show()
                                }
                        },
                        enabled = localError == null,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Check, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Применить JSON"), style = MaterialTheme.typography.labelMedium)
                    }

                    FilledTonalButton(
                        onClick = {
                            runCatching { JSONObject(rawText).toString(2) }
                                .onSuccess { rawText = it }
                                .onFailure {
                                    Toast.makeText(context, tr("Не удалось отформатировать"), Toast.LENGTH_SHORT).show()
                                }
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Форматировать"), style = MaterialTheme.typography.labelMedium)
                    }

                    if (rawDirty) {
                        OutlinedButton(
                            onClick = {
                                rawDirty = false
                                rawText = ThemeStudio.exportEditableJsonWithoutFiles()
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.RestartAlt, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr("Сбросить"), style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Theme JSON", rawText))
                            Toast.makeText(context, tr("JSON скопирован"), Toast.LENGTH_SHORT).show()
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Копировать"), style = MaterialTheme.typography.labelMedium)
                    }

                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                            if (!clip.isNullOrBlank()) {
                                rawText = clip
                                rawDirty = true
                                Toast.makeText(
                                    context,
                                    tr("Вставлено из буфера — нажмите «Применить JSON»"),
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                Toast.makeText(context, tr("Буфер обмена пуст"), Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.ContentPaste, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Вставить"), style = MaterialTheme.typography.labelMedium)
                    }

                    OutlinedButton(
                        onClick = { ThemeStudio.shareTheme(context) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (ThemeStudio.hasAssets()) tr("Поделиться (.zip)") else tr("Поделиться (.json)"),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                OutlinedTextField(
                    value = rawText,
                    onValueChange = {
                        rawText = it
                        rawDirty = true
                    },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = cs.onSurface
                    ),
                    minLines = 10,
                    maxLines = 24,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

