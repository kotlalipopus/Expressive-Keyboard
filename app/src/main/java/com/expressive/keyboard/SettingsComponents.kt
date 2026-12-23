@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class
)

package com.expressive.keyboard

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface as AndroidTypeface
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
// 13. КОМПОНЕНТЫ НАСТРОЕК (MATERIAL 3 EXPRESSIVE)
// ============================================================================

@Composable
internal fun HeroCard(
    spec: WavySpec,
    imeEnabled: Boolean,
    imeSelected: Boolean,
    micGranted: Boolean,
    onEnable: () -> Unit,
    onSelect: () -> Unit,
    onMic: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ready = imeEnabled && imeSelected
    // вращаем «печеньку», только пока клавиатура не настроена — привлекает внимание и не тратит кадры потом
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(ready) {
        if (!ready) while (true) rotation.animateTo(rotation.value + 360f, tween(16000, easing = LinearEasing))
        else rotation.animateTo(rotation.value + 45f, spring(dampingRatio = 0.5f, stiffness = 120f))
    }
    val container by animateColorAsState(if (ready) cs.primaryContainer else cs.tertiaryContainer, label = "heroBg")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(container).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier.size(84.dp).wavyBackground(spec, if (ready) cs.primary else cs.tertiary) { rotation.value % 360f },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (ready) Icons.Rounded.Check else Icons.Rounded.Keyboard, null,
                    tint = if (ready) cs.onPrimary else cs.onTertiary, modifier = Modifier.size(38.dp)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    tr(if (ready) "Всё готово" else "Почти готово"),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (ready) cs.onPrimaryContainer else cs.onTertiaryContainer
                )
                Text(
                    tr(if (ready) "Клавиатура включена и выбрана" else "Включите клавиатуру и выберите её по умолчанию"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = (if (ready) cs.onPrimaryContainer else cs.onTertiaryContainer).copy(alpha = 0.8f)
                )
            }
        }
        AnimatedVisibility(
            visible = !ready || !micGranted,
            enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) + fadeIn(),
            exit = shrinkVertically(spring(dampingRatio = 0.9f, stiffness = 400f)) + fadeOut()
        ) {
            Column(Modifier.clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                // следующий шаг — тот, что ещё не сделан первым: только он залит цветом
                val next = when { !imeEnabled -> 1; !imeSelected -> 2; !micGranted -> 3; else -> 0 }
                StepRow(1, "Включить в системе", imeEnabled, "Включить", next == 1, ready, onEnable)
                StepRow(2, "Выбрать по умолчанию", imeSelected, "Выбрать", next == 2, ready, onSelect)
                StepRow(3, "Микрофон для голосового ввода", micGranted, "Разрешить", next == 3, ready, onMic)
            }
        }
    }
}

@Composable
internal fun StepRow(n: Int, title: String, done: Boolean, action: String, isNext: Boolean, ready: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // строки — светлее карточки того же оттенка, а не серые плашки поверх цветного фона
    val accent = if (ready) cs.primary else cs.tertiary
    val onAccent = if (ready) cs.onPrimary else cs.onTertiary
    val text = if (ready) cs.onPrimaryContainer else cs.onTertiaryContainer
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(text.copy(alpha = 0.07f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(if (done) accent else accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            if (done) Icon(Icons.Rounded.Check, null, tint = onAccent, modifier = Modifier.size(18.dp))
            else Text("$n", color = text, fontWeight = FontWeight.ExtraBold)
        }
        Text(
            tr(title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
            color = if (done) text.copy(alpha = 0.6f) else text
        )
        if (!done) {
            // главный шаг — залитая кнопка, остальные — тональные: сразу видно, что нажать
            if (isNext) Button(
                onClick = onClick, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent)
            ) { Text(tr(action), fontWeight = FontWeight.Bold) }
            else FilledTonalButton(
                onClick = onClick, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = accent.copy(alpha = 0.16f), contentColor = text)
            ) { Text(tr(action), fontWeight = FontWeight.Bold) }
        }
    }
}

private fun contrastRatio(fg: Color, bg: Color): Float {
    val opaqueBg = bg.copy(alpha = 1f)
    val composedFg = if (fg.alpha < 1f) fg.compositeOver(opaqueBg) else fg
    val l1 = max(composedFg.luminance(), opaqueBg.luminance())
    val l2 = min(composedFg.luminance(), opaqueBg.luminance())
    return (l1 + 0.05f) / (l2 + 0.05f)
}

private fun ensureReadableOn(preferred: Color, bg: Color, minRatio: Float = 4.5f): Color {
    if (contrastRatio(preferred, bg) >= minRatio) return preferred
    val darkText = Color(0xFF111111)
    val lightText = Color.White
    return if (contrastRatio(darkText, bg) >= contrastRatio(lightText, bg)) darkText else lightText
}

private fun ensurePlaceholderOn(baseFg: Color, bg: Color): Color {
    val soft = baseFg.copy(alpha = 0.78f)
    if (contrastRatio(soft, bg) >= 4.5f) return soft
    val strong = baseFg.copy(alpha = 0.90f)
    if (contrastRatio(strong, bg) >= 4.5f) return strong
    return baseFg
}

/** Поле-«таблетка» M3 Expressive: залитое, без рамки; при фокусе меняет оттенок и подсвечивает иконку. */
@Composable
internal fun PillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    /** Тональное поле (поиск) заметнее нейтрального (проба клавиатуры). */
    tonal: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val restBg = if (tonal) cs.secondaryContainer else cs.surfaceContainerHighest
    val targetBg = if (focused) cs.primaryContainer else restBg
    val preferredFg = when {
        focused -> cs.onPrimaryContainer
        tonal -> cs.onSecondaryContainer
        else -> cs.onSurface
    }
    val safeFg = remember(preferredFg, targetBg) { ensureReadableOn(preferredFg, targetBg) }
    val safePlaceholder = remember(safeFg, targetBg) { ensurePlaceholderOn(safeFg, targetBg) }
    val safeCursor = remember(cs.primary, targetBg, safeFg) {
        if (contrastRatio(cs.primary, targetBg) >= 3.2f) cs.primary else safeFg
    }
    val bg by animateColorAsState(targetBg, label = "pillBg")
    val contentColor by animateColorAsState(safeFg, label = "pillContent")
    val placeholderColor by animateColorAsState(safePlaceholder, label = "pillPlaceholder")
    TextField(
        value = value,
        onValueChange = onValueChange,
        // многострочная проба клавиатуры не растёт бесконечно: после пары строк текст прокручивается внутри,
        // а поле остаётся той же «таблеткой», а не вытягивается в овал
        modifier = modifier.fillMaxWidth().then(
            if (singleLine) Modifier.heightIn(min = 56.dp)
            else Modifier.heightIn(min = 56.dp, max = 112.dp)
        ),
        shape = RoundedCornerShape(28.dp),
        singleLine = singleLine,
        interactionSource = interaction,
        placeholder = { Text(tr(placeholder), color = placeholderColor, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(icon, null, tint = contentColor, modifier = Modifier.padding(start = 6.dp)) },
        trailingIcon = {
            AnimatedVisibility(value.isNotEmpty(), enter = scaleIn(spring(dampingRatio = 0.5f, stiffness = 600f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
                IconButton(onClick = { onValueChange("") }) { Icon(Icons.Rounded.Close, tr("Очистить"), tint = contentColor) }
            }
        },
        keyboardOptions = keyboardOptions,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = bg,
            unfocusedContainerColor = bg,
            focusedTextColor = contentColor,
            unfocusedTextColor = contentColor,
            focusedPlaceholderColor = placeholderColor,
            unfocusedPlaceholderColor = placeholderColor,
            focusedLeadingIconColor = contentColor,
            unfocusedLeadingIconColor = contentColor,
            focusedTrailingIconColor = contentColor,
            unfocusedTrailingIconColor = contentColor,
            cursorColor = safeCursor,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent
        )
    )
}

/** Запрос «прокрутить к опции и подсветить её» после перехода из поиска. */
internal data class SearchFocusTarget(
    val page: SettingsPage,
    val key: String,
    val nonce: Int
)

/** Связывает найденный пункт с контейнером прокрутки страницы настроек. */
internal class SearchFocusHost(
    val target: SearchFocusTarget?,
    val scrollState: ScrollState,
    val viewportTopRootY: () -> Float,
    val viewportHeight: () -> Float,
    val topOverlayPx: () -> Float,
    val onDone: (Int) -> Unit
) {
    private var claimedNonce = -1

    fun tryClaim(nonce: Int): Boolean {
        if (claimedNonce == nonce) return false
        claimedNonce = nonce
        return true
    }

    suspend fun scrollTo(coords: LayoutCoordinates?) {
        if (coords == null || !coords.isAttached) return
        val itemRootY = coords.positionInRoot().y
        val itemH = coords.size.height.toFloat()
        val vpTop = viewportTopRootY()
        val vpH = viewportHeight()
        val overlay = topOverlayPx()
        val visibleH = (vpH - overlay).coerceAtLeast(1f)
        val desiredY = overlay + ((visibleH - itemH) * 0.26f).coerceAtLeast(18f)
        val delta = (itemRootY - vpTop) - desiredY
        val dest = (scrollState.value + delta).roundToInt().coerceIn(0, scrollState.maxValue)
        if (abs(dest - scrollState.value) > 4) {
            scrollState.animateScrollTo(dest, spring(dampingRatio = 0.86f, stiffness = 320f))
        }
    }
}

internal val LocalSearchFocus = compositionLocalOf<SearchFocusHost?> { null }

/** Группа в стиле Android 16: общие крупные скругления снаружи, мелкие между пунктами. */
@Composable
internal fun SettingsSection(title: String?, content: @Composable ColumnScope.() -> Unit) {
    val host = LocalSearchFocus.current
    val target = host?.target
    val matched = target != null && title != null && SettingsSearch.matchesTarget(target.key, title)
    var sectionCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(matched, target?.nonce) {
        if (!matched) return@LaunchedEffect
        val t = target ?: return@LaunchedEffect
        // Даём конкретному пункту (GroupItem) приоритет: он срабатывает на 130 мс
        delay(195L)
        if (sectionCoords == null) repeat(4) { withFrameNanos { } }
        if (!host.tryClaim(t.nonce)) return@LaunchedEffect
        host.scrollTo(sectionCoords)
        pulse.snapTo(0f)
        pulse.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
        delay(500L)
        pulse.animateTo(0.32f, tween(240, easing = FastOutSlowInEasing))
        pulse.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
        delay(550L)
        pulse.animateTo(0f, tween(480, easing = FastOutSlowInEasing))
        host.onDone(t.nonce)
    }
    val glow = pulse.value
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = if (matched) Modifier.onGloballyPositioned { sectionCoords = it } else Modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (title != null) {
            Text(
                tr(title),
                modifier = Modifier.padding(start = 16.dp),
                style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 0.15.sp),
                fontWeight = FontWeight.ExtraBold,
                color = cs.primary
            )
        }
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .then(
                    if (glow > 0.01f) Modifier.border(2.dp, cs.primary.copy(alpha = glow * 0.9f), RoundedCornerShape(24.dp))
                    else Modifier
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content
        )
    }
}

/** Скругление, которое можно анимировать без перекомпоновки: радиус читается при отрисовке слоя. */
internal fun Modifier.roundedLayer(radius: () -> androidx.compose.ui.unit.Dp): Modifier = graphicsLayer {
    shape = RoundedCornerShape(radius())
    clip = true
}

/** Пункт группы: при нажатии углы «набухают» — морфинг формы M3 Expressive; при переходе из поиска подсвечивается. */
@Composable
internal fun GroupItem(
    onClick: (() -> Unit)? = null,
    searchKey: String? = null,
    toggleValue: Boolean? = null,
    onToggle: ((Boolean) -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val host = LocalSearchFocus.current
    val target = host?.target
    val matched = target != null && searchKey != null && SettingsSearch.matchesTarget(target.key, searchKey)
    var itemCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(matched, target?.nonce) {
        if (!matched) return@LaunchedEffect
        val t = target ?: return@LaunchedEffect
        delay(130L)
        if (itemCoords == null) repeat(4) { withFrameNanos { } }
        if (!host.tryClaim(t.nonce)) return@LaunchedEffect
        host.scrollTo(itemCoords)
        pulse.snapTo(0f)
        pulse.animateTo(1f, tween(250, easing = FastOutSlowInEasing))
        delay(520L)
        pulse.animateTo(0.35f, tween(250, easing = FastOutSlowInEasing))
        pulse.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
        delay(620L)
        pulse.animateTo(0f, tween(500, easing = FastOutSlowInEasing))
        host.onDone(t.nonce)
    }
    val glow = pulse.value
    val cs = MaterialTheme.colorScheme
    // внутренние углы 4 dp — спецификация списков M3; при нажатии и подсветке углы «набухают»
    val targetCorner = when {
        pressed -> 22.dp
        glow > 0.01f -> 4.dp + 14.dp * glow
        else -> 4.dp
    }
    val corner = animateDpAsState(targetCorner, spring(dampingRatio = 0.6f, stiffness = 700f), label = "itemCorner")
    val bg = if (glow > 0.01f) lerp(cs.surfaceBright, cs.primaryContainer, glow * 0.9f) else cs.surfaceBright
    // угол читается только в слое: пока он «набухает», пункт не перекомпоновывается заново на каждом кадре
    Box(
        Modifier.fillMaxWidth()
            .then(if (matched) Modifier.onGloballyPositioned { itemCoords = it } else Modifier)
            .then(
                if (glow > 0.01f) Modifier.graphicsLayer {
                    val s = 1f + 0.014f * glow
                    scaleX = s
                    scaleY = s
                } else Modifier
            )
            .roundedLayer { corner.value }
            .background(bg)
            .then(
                if (glow > 0.01f) Modifier.border(2.dp, cs.primary.copy(alpha = glow * 0.95f), RoundedCornerShape(corner.value))
                else Modifier
            )
            .then(
                when {
                    toggleValue != null && onToggle != null -> Modifier.toggleable(
                        value = toggleValue,
                        interactionSource = interaction,
                        indication = LocalIndication.current,
                        role = Role.Switch,
                        onValueChange = onToggle
                    )
                    onClick != null -> Modifier.clickable(
                        interactionSource = interaction, indication = LocalIndication.current, onClick = onClick
                    )
                    else -> Modifier
                }
            )
    ) { content() }
}

@Composable
internal fun IconBadge(icon: ImageVector, container: Color = MaterialTheme.colorScheme.secondaryContainer, tint: Color = MaterialTheme.colorScheme.onSecondaryContainer) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
internal fun ItemTitle(icon: ImageVector, title: String, subtitle: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        IconBadge(icon)
        Column(Modifier.weight(1f)) {
            Text(tr(title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Text(tr(subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun ToggleItem(icon: ImageVector, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    GroupItem(searchKey = title, toggleValue = checked, onToggle = onChange) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.weight(1f)) { ItemTitle(icon, title, subtitle) }
            Switch(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.minimumInteractiveComponentSize(),
                thumbContent = if (checked) {
                    { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                } else null
            )
        }
    }
}

@Composable
internal fun ActionItem(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    GroupItem(onClick = onClick, searchKey = title) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.weight(1f)) { ItemTitle(icon, title, subtitle) }
            if (trailing != null) trailing()
            else Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Пока ползунок тянут — значение локальное; в настройки пишется один раз при отпускании. */
@Composable
internal fun SliderItem(
    icon: ImageVector,
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onCommit: (Float) -> Unit,
    steps: Int = 0,
    onDrag: ((Float) -> Unit)? = null
) {
    var local by remember(value) { mutableFloatStateOf(value) }
    var lastPreview by remember { mutableLongStateOf(0L) }
    val sliderName = tr(title)
    val displayValue = format(local)
    GroupItem(searchKey = title) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
            Row(
                modifier = Modifier.clearAndSetSemantics { },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                IconBadge(icon)
                Text(sliderName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Box(
                    Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        displayValue,
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Slider(
                value = local,
                onValueChange = { v ->
                    local = v
                    if (onDrag != null) {
                        val now = SystemClock.uptimeMillis()
                        if (now - lastPreview > 90L) {
                            lastPreview = now
                            onDrag(v)
                        }
                    }
                },
                onValueChangeFinished = { onCommit(local) },
                valueRange = range,
                steps = steps,
                modifier = Modifier.padding(start = 56.dp).semantics {
                    contentDescription = sliderName
                    stateDescription = displayValue
                }
            )
        }
    }
}

/** Связанная группа кнопок M3 Expressive: выбранная кнопка становится «таблеткой» и шире соседей. */
@Composable
internal fun ButtonGroup(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    // connected button group из M3 Expressive: крайние кнопки скруглены снаружи, выбранная становится «пилюлей»
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, (id, label) ->
            ToggleButton(
                checked = id == selected,
                onCheckedChange = { onSelect(id) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 6.dp)
            ) {
                Text(tr(label), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun ChoiceItem(icon: ImageVector, title: String, subtitle: String?, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    GroupItem(searchKey = title) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ItemTitle(icon, title, subtitle)
            // много вариантов в одну строку не помещаются — по два в ряд
            if (options.size > 4) options.chunked(2).forEach { ButtonGroup(it, selected, onSelect) }
            else ButtonGroup(options, selected, onSelect)
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ShapePicker(settings: KeyboardSettings) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    // все формы сеткой: их больше тридцати, в одну строку они не помещаются
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
    ) {
        ExpressiveShapePreset.entries.forEach { preset ->
            val isSel = settings.shapePreset == preset.id
            val spec = if (isSel) settings.accentSpec()
            else WavySpec.of(preset)
            val scale by animateFloatAsState(if (isSel) 1f else 0.82f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "shapeScale")
            val rot by animateFloatAsState(if (isSel && preset.tunable) 45f else 0f, spring(dampingRatio = 0.6f, stiffness = 200f), label = "shapeRot")
            Column(
                Modifier.width(72.dp).clip(RoundedCornerShape(20.dp))
                    .clickable { KeyboardPrefs.applyPreset(context, preset) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    Modifier.size(56.dp).graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }.wavyBackground(spec, if (isSel) cs.primary else cs.secondaryContainer) { rot },
                    contentAlignment = Alignment.Center
                ) {
                    if (isSel) Icon(Icons.Rounded.Check, null, tint = cs.onPrimary)
                }
                Text(
                    tr(preset.title), style = MaterialTheme.typography.labelMedium,
                    color = if (isSel) cs.primary else cs.onSurfaceVariant, maxLines = 1
                )
            }
        }
    }
}

/** Живой мини-предпросмотр клавиатуры: цвета, фон, форма, шрифт и размеры берутся из настроек. */
@Composable
internal fun StylePreview(settings: KeyboardSettings, spec: WavySpec) {
    val palette = rememberKeyPalette(settings)
    val font = LocalKeyFont.current
    val weight = LocalKeyWeight.current
    val image = if (settings.hasBackgroundImage) rememberBackgroundBitmap(settings.bgImageVersion, settings.hasBackgroundVideo) else null
    val keyH = (settings.keyHeightDp * 0.9f).dp
    val gap = settings.keySpacingDp.dp
    val corner = settings.cornerRadiusDp.dp
    val labelSize = (20f * settings.keyLabelScale).sp
    Box(Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(24.dp)).background(palette.background)) {
        if (image != null) {
            KeyboardPhoto(image, settings, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(palette.background.copy(alpha = settings.bgDim)))
        }
        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(settings.rowSpacingDp.dp)) {
            if (settings.showHeader) {
                Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(38.dp).wavyBackground(spec, palette.accent), contentAlignment = Alignment.Center) {
                        GlyphIcon(Glyph.GRID, palette.onAccent, 18.dp)
                    }
                    if (settings.showSuggestions) {
                        listOf("как", "привет", "дела").forEachIndexed { i, w ->
                            Box(
                                Modifier.weight(1f).height(34.dp).clip(CircleShape).background(if (i == 1) palette.accentSoft else palette.func),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    w, color = if (i == 1) palette.onAccentSoft else palette.onFunc, fontFamily = font,
                                    fontWeight = if (i == 1) FontWeight.ExtraBold else FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1
                                )
                            }
                        }
                    } else {
                        Box(Modifier.weight(1f).height(34.dp).clip(CircleShape).background(palette.func))
                    }
                    if (settings.showMicButton) {
                        Box(Modifier.size(38.dp).wavyBackground(spec, palette.accent), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Mic, null, tint = palette.onAccent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(keyH), horizontalArrangement = Arrangement.spacedBy(gap)) {
                (if (I18n.isEnglish) listOf("h", "e", "l", "l", "o", "!") else listOf("п", "р", "и", "в", "е", "т")).forEachIndexed { i, ch ->
                    val pressed = i == 2
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .clip(if (pressed) CircleShape else RoundedCornerShape(corner))
                            // без подложки в предпросмотре видны только буквы, как и на самой клавиатуре
                            .background(if (pressed) palette.accent else if (settings.keyBackground) palette.letter else Color.Transparent)
                            .then(
                                if (settings.showKeyBorders) Modifier.border(1.dp, palette.outline, RoundedCornerShape(corner)) else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(ch, color = if (pressed) palette.onAccent else palette.onLetter, fontFamily = font, fontWeight = weight, fontSize = labelSize)
                        if (settings.showHints && !pressed) {
                            val hint = hintFor(ch, KeyVariantsCatalog.getVariantsFor(ch, false))
                            if (hint != null) {
                                Text(
                                    hint, Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 4.dp),
                                    color = palette.onLetter.copy(alpha = 0.5f), fontSize = 8.sp, fontFamily = font
                                )
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(keyH), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Box(Modifier.weight(1.3f).fillMaxHeight().clip(RoundedCornerShape(corner)).background(palette.accentSoft), contentAlignment = Alignment.Center) {
                    GlyphIcon(Glyph.SHIFT, palette.onAccentSoft, 20.dp)
                }
                if (settings.showEmojiKey) {
                    Box(Modifier.weight(1.1f).fillMaxHeight().clip(RoundedCornerShape(corner)).background(palette.letter), contentAlignment = Alignment.Center) {
                        GlyphIcon(Glyph.EMOJI, palette.onLetter, 22.dp)
                    }
                }
                Box(Modifier.weight(3f).fillMaxHeight().clip(CircleShape).background(palette.func), contentAlignment = Alignment.Center) {
                    Text(if (I18n.isEnglish) "English" else "Русский", color = palette.onFunc.copy(alpha = 0.72f), fontFamily = font, fontWeight = weight, fontSize = 13.sp)
                }
                Box(Modifier.weight(1.3f).fillMaxHeight().clip(CircleShape).background(palette.func), contentAlignment = Alignment.Center) {
                    GlyphIcon(Glyph.BACKSPACE, palette.onFunc, 20.dp)
                }
                Box(Modifier.weight(1.6f).fillMaxHeight().clip(RoundedCornerShape(corner)).background(palette.accent), contentAlignment = Alignment.Center) {
                    GlyphIcon(Glyph.ARROW, palette.onAccent, 22.dp)
                }
            }
        }
    }
}

/** Плитка категории на главном экране: иконка в фигуре Expressive в едином цвете иконок настроек (как в «Возможности»). */
@Composable
internal fun CategoryTile(page: SettingsPage, index: Int, selected: Boolean, expressive: Boolean, subtitle: String = page.subtitle, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = if (selected) {
        cs.primary to cs.onPrimary
    } else {
        cs.secondaryContainer to cs.onSecondaryContainer
    }
    val spec = remember(page, expressive) { if (expressive) WavySpec.of(page.shape) else WavySpec.Circle }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val rot by animateFloatAsState(if (pressed) 40f else 0f, spring(dampingRatio = 0.5f, stiffness = 300f), label = "tileRot")
    // выбранный пункт (две панели на планшете) — primaryContainer и 16 dp на всех углах, как в спецификации списков M3
    val corner = animateDpAsState(if (pressed) 22.dp else if (selected) 16.dp else 4.dp, spring(dampingRatio = 0.6f, stiffness = 700f), label = "tileCorner")
    val tileBg = androidx.compose.animation.animateColorAsState(if (selected) cs.primaryContainer else cs.surfaceBright, label = "tileBg")
    Row(
        Modifier.fillMaxWidth().roundedLayer { corner.value }.drawBehind { drawRect(tileBg.value) }
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(Modifier.size(46.dp).wavyBackground(spec, bg) { rot }, contentAlignment = Alignment.Center) {
            Icon(page.icon, null, tint = fg, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tr(page.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = cs.onSurface)
            Text(tr(subtitle), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = cs.onSurfaceVariant.copy(alpha = 0.75f))
    }
}

// ----------------------------------------------------------------------- выбор цвета

internal val SWATCHES = listOf(
    0xFF6750A4, 0xFF8E4EC6, 0xFFB5338A, 0xFFD32F5B, 0xFFE5484D, 0xFFF76B15,
    0xFFFFA000, 0xFFE2B714, 0xFF8BC34A, 0xFF30A46C, 0xFF12A594, 0xFF00A2C7,
    0xFF0090FF, 0xFF3E63DD, 0xFF5B5BD6, 0xFF795548, 0xFF607D8B, 0xFF000000
).map { it.toInt() }

/** Цвет в виде «печеньки» с галочкой, если выбран. */
@Composable
internal fun ColorDot(color: Color, selected: Boolean, size: Dp = 44.dp, onClick: () -> Unit) {
    val full = KeyboardPrefs.observe().value.shapeAmount == ShapeAmount.FULL
    val spec = remember(full) { if (full) WavySpec(ShapeProfile.SINE, 9, 0.07f) else WavySpec.Circle }
    val scale by animateFloatAsState(if (selected) 1f else 0.86f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "dotScale")
    val rot by animateFloatAsState(if (selected) 40f else 0f, spring(dampingRatio = 0.6f, stiffness = 200f), label = "dotRot")
    val ringBorder = if (color == Color.Black) Color.White.copy(alpha = if (selected) 0.48f else 0.24f) else Color.Transparent
    Box(
        Modifier.size(size).graphicsLayer {
            scaleX = scale
            scaleY = scale
        }.wavyBackground(if (selected) spec else WavySpec.Circle, color) { rot }
            .let { mod ->
                if (ringBorder.alpha > 0f && !selected) mod.border(1.5.dp, ringBorder, CircleShape) else mod
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (selected) Icon(Icons.Rounded.Check, null, tint = contentColorFor(color), modifier = Modifier.size(20.dp))
    }
}

/** Полоса с градиентом и бегунком: тап или перетаскивание задают значение 0..1. */
@Composable
internal fun GradientBar(value: Float, brush: Brush, thumb: Color, onChange: (Float) -> Unit) {
    val cb by rememberUpdatedState(onChange)
    Box(
        Modifier.fillMaxWidth().height(32.dp).clip(CircleShape).background(brush)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    cb((down.position.x / w).coerceIn(0f, 1f))
                    while (true) {
                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        ch.consume()
                        cb((ch.position.x / w).coerceIn(0f, 1f))
                    }
                }
            }
            .drawWithContent {
                drawContent()
                val r = size.height / 2f
                val x = r + (size.width - 2 * r) * value.coerceIn(0f, 1f)
                drawCircle(Color.White, r - 3.dp.toPx(), Offset(x, r))
                drawCircle(thumb, r - 7.dp.toPx(), Offset(x, r))
            }
    )
}

internal fun hsvColor(h: Float, s: Float, v: Float): Color = Color(AndroidColor.HSVToColor(floatArrayOf(h, s, v)))

@Composable
internal fun ColorPickerDialog(
    title: String,
    initial: Int,
    allowAuto: Boolean,
    onDismiss: () -> Unit,
    withAlpha: Boolean = false,
    autoLabel: String = "Авто",
    onPick: (Int) -> Unit
) {
    val start = remember { FloatArray(3).also { AndroidColor.colorToHSV(if (initial == 0) 0xFF6750A4.toInt() else initial, it) } }
    var h by remember { mutableFloatStateOf(start[0]) }
    var s by remember { mutableFloatStateOf(start[1]) }
    var v by remember { mutableFloatStateOf(start[2]) }
    var alpha by remember { mutableFloatStateOf(if (initial == 0 || !withAlpha) 1f else (initial ushr 24) / 255f) }
    val color = hsvColor(h, s, v).copy(alpha = alpha)
    var hex by remember { mutableStateOf(String.format("%06X", color.toArgb() and 0xFFFFFF)) }
    fun setFrom(argb: Int) {
        val t = FloatArray(3)
        AndroidColor.colorToHSV(argb, t)
        h = t[0]; s = t[1]; v = t[2]
        hex = String.format("%06X", argb and 0xFFFFFF)
    }
    fun syncHex() {
        hex = String.format("%06X", hsvColor(h, s, v).toArgb() and 0xFFFFFF)
    }
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val spec = remember { WavySpec(ShapeProfile.SINE, 12, 0.06f) }
                    Box(Modifier.size(72.dp).wavyBackground(spec, color), contentAlignment = Alignment.Center) {
                        Text(tr("Аа"), color = contentColorFor(color), fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                    }
                    OutlinedTextField(
                        value = hex,
                        onValueChange = { t ->
                            val clean = t.removePrefix("#").uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                            hex = clean
                            if (clean.length == 6) {
                                val argb = (0xFF000000 or clean.toLong(16)).toInt()
                                val tmp = FloatArray(3)
                                AndroidColor.colorToHSV(argb, tmp)
                                h = tmp[0]; s = tmp[1]; v = tmp[2]
                            }
                        },
                        prefix = { Text("#") },
                        singleLine = true,
                        label = { Text("HEX") },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(tr("Оттенок"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                GradientBar(h / 360f, remember { Brush.horizontalGradient((0..6).map { hsvColor(it * 60f, 1f, 1f) }) }, hsvColor(h, 1f, 1f)) {
                    h = it * 360f
                    syncHex()
                }
                Text(tr("Насыщенность"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                GradientBar(s, Brush.horizontalGradient(listOf(hsvColor(h, 0f, v), hsvColor(h, 1f, v))), color) {
                    s = it
                    syncHex()
                }
                Text(tr("Яркость"), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                GradientBar(v, Brush.horizontalGradient(listOf(Color.Black, hsvColor(h, s, 1f))), color) {
                    v = it
                    syncHex()
                }
                if (withAlpha) {
                    Text(tr("Непрозрачность") + " · ${(alpha * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                    GradientBar(alpha, Brush.horizontalGradient(listOf(hsvColor(h, s, v).copy(alpha = 0f), hsvColor(h, s, v))), color) { alpha = it }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SWATCHES.chunked(6).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            row.forEach { c -> ColorDot(Color(c), c == color.copy(alpha = 1f).toArgb(), 38.dp) { setFrom(c) } }
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onPick(color.toArgb()) }) { Text(tr("Готово")) } },
        dismissButton = {
            Row {
                if (allowAuto) TextButton(onClick = { onPick(0) }) { Text(tr(autoLabel)) }
                TextButton(onClick = onDismiss) { Text(tr("Отмена")) }
            }
        }
    )
}

/** Строка «элемент → цвет»; «Авто» показывает цвет темы пунктиром. */
@Composable
internal fun ColorRow(title: String, value: Int, auto: Color, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    GroupItem(onClick = onClick, searchKey = title) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val shown = if (value == 0) auto else Color(value)
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(shown)
                    .border(1.dp, cs.outlineVariant, RoundedCornerShape(14.dp))
            )
            Column(Modifier.weight(1f)) {
                Text(tr(title), style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Text(
                    if (value == 0) tr("Авто (из темы)") else "#" + String.format("%06X", value and 0xFFFFFF),
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant
                )
            }
            Icon(Icons.Rounded.Edit, null, tint = cs.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TextInputDialog(title: String, initial: String, hint: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(title)) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text(tr(hint)) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = { Button(onClick = { onDone(text.trim()) }) { Text(tr("Сохранить")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } }
    )
}

@Composable
internal fun InfoCard(icon: ImageVector, text: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.secondaryContainer.copy(alpha = 0.75f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(cs.secondary.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(20.dp))
        }
        Text(tr(text), style = MaterialTheme.typography.bodyMedium, color = cs.onSecondaryContainer)
    }
}
