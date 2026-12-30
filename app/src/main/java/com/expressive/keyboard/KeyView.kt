@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class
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
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.zIndex
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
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
import androidx.compose.ui.composed
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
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
import kotlinx.coroutines.CoroutineStart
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
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
// КЛАВИША И ВСПЛЫВАЮЩИЕ БУКВЫ
// ============================================================================

@Stable
class CoordsHolder {
    var coords: LayoutCoordinates? = null
}

@Immutable
data class PopupState(
    val owner: Any,
    val anchorX: Float,
    val anchorTop: Float,
    val primary: String,
    val variants: List<String>,
    val selected: Int,
    val expanded: Boolean
)

/**
 * Где стоят варианты буквы: левый край ряда и шаг ячейки (в пикселях слоя клавиатуры). Одно и то же и для
 * рисования, и для выбора пальцем: раньше выбор шёл шагами 44dp от места касания, а ряд прижимался к краю экрана
 * ячейками по 50dp — у крайних клавиш («a», «p») часть вариантов была недосягаема.
 */
internal fun popupRow(n: Int, anchorX: Float, layerWidth: Float, density: Float): Pair<Float, Float> {
    val margin = 4f * density
    val slot = min(50f * density, (layerWidth - 2f * margin) / max(1, n))
    val width = n * slot
    val left = (anchorX - width / 2f).coerceIn(margin, max(margin, layerWidth - width - margin))
    return left to slot
}

/** Состояние всплывашки читает ТОЛЬКО слой всплывашки — клавиатура при нажатии не перекомпонуется. */
@Stable
class PopupController {
    var state by mutableStateOf<PopupState?>(null)
        private set
    val isExpanded by derivedStateOf { state?.expanded == true }

    private var pressSerial = 0L

    fun beginPress(): Long = ++pressSerial
    fun isLatestPress(serial: Long): Boolean = serial == pressSerial

    fun show(s: PopupState) {
        state = s
    }

    fun select(owner: Any, index: Int) {
        val c = state ?: return
        if (c.owner === owner && c.selected != index) state = c.copy(selected = index)
    }

    fun clear(owner: Any) {
        if (state?.owner === owner) state = null
    }

    fun clear() {
        state = null
    }
}

/** Чем закончилось касание буквы до выбора варианта. */
internal enum class KeyGesture { RELEASED, CANCELED, HOLD, SLIDE, GLIDE, SWIPE_UP }

internal fun isIntentionalUpFlick(dx: Float, dy: Float, minDistance: Float, elapsedMs: Long): Boolean =
    elapsedMs >= 65L && dy < -minDistance && kotlin.math.abs(dx) < -dy * 0.7f

/** A release or one bad position sample must not turn a tap into a symbol. */
internal class UpFlick(private val minDistance: Float) {
    private var last = Offset.Zero
    private var upwardMoves = 0
    private var armedAt = Long.MIN_VALUE

    fun move(offset: Offset, elapsedMs: Long) {
        val step = offset - last
        last = offset
        if (step.y < -minDistance * 0.13f && abs(step.x) < -step.y) upwardMoves++
        if (step.y > minDistance * 0.25f || abs(offset.x) > minDistance * 0.75f) {
            upwardMoves = 0
            armedAt = Long.MIN_VALUE
        }
        if (upwardMoves >= 2 && isIntentionalUpFlick(offset.x, offset.y, minDistance, elapsedMs)) armedAt = elapsedMs
    }

    fun released(offset: Offset, elapsedMs: Long): Boolean =
        armedAt != Long.MIN_VALUE && elapsedMs - armedAt in 0L..160L &&
            isIntentionalUpFlick(offset.x, offset.y, minDistance, elapsedMs)
}

internal suspend fun AwaitPointerEventScope.awaitPressEnd(id: PointerId): Boolean {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return false
        if (!change.pressed) return true
    }
}

internal val VARIANT_KEY = KeyModel("")
internal const val DELETE_WORD = "\u0000word"
private const val SHORTCUT_COPY = "\u0000copy"
private const val SHORTCUT_PASTE = "\u0000paste"
private const val SHORTCUT_CUT = "\u0000cut"
private const val SHORTCUT_SELECT_ALL = "\u0000select_all"
private const val SHORTCUT_UNDO = "\u0000undo"
private const val SHORTCUT_REDO = "\u0000redo"
private const val CUSTOM_SNIPPET_PREFIX = "\u0000snip:"
private const val LANG_NEXT_TOKEN = "\u0000lang_next"
private const val LANG_PICK_PREFIX = "\u0000lang:"

private fun shortcutActionFor(key: KeyModel, settings: KeyboardSettings): String? {
    if (key.type != KeyType.CHARACTER) return null
    return when (key.label.lowercase()) {
        "c" -> if (settings.holdCCopy) SHORTCUT_COPY else null
        "v" -> if (settings.holdVPaste) SHORTCUT_PASTE else null
        "x" -> if (settings.holdXCut) SHORTCUT_CUT else null
        "a" -> if (settings.holdASelectAll) SHORTCUT_SELECT_ALL else null
        "z" -> if (settings.holdZUndo) SHORTCUT_UNDO else null
        "y" -> if (settings.holdYRedo) SHORTCUT_REDO else null
        else -> null
    }
}

private fun isShortcutToken(token: String): Boolean =
    token == SHORTCUT_COPY || token == SHORTCUT_PASTE || token == SHORTCUT_CUT ||
        token == SHORTCUT_SELECT_ALL || token == SHORTCUT_UNDO || token == SHORTCUT_REDO ||
        token == LANG_NEXT_TOKEN || token.startsWith(LANG_PICK_PREFIX) ||
        token.startsWith(CUSTOM_SNIPPET_PREFIX)

private fun popupDisplayLabel(token: String): String = when {
    token == SHORTCUT_COPY -> tr("Копировать")
    token == SHORTCUT_PASTE -> tr("Вставить")
    token == SHORTCUT_CUT -> tr("Вырезать")
    token == SHORTCUT_SELECT_ALL -> tr("Выделить всё")
    token == SHORTCUT_UNDO -> tr("Отменить")
    token == SHORTCUT_REDO -> tr("Повтор")
    token == LANG_NEXT_TOKEN -> "🌐"
    token.startsWith(LANG_PICK_PREFIX) -> token.removePrefix(LANG_PICK_PREFIX)
    token.startsWith(CUSTOM_SNIPPET_PREFIX) -> {
        val raw = token.removePrefix(CUSTOM_SNIPPET_PREFIX).replace('\n', ' ').trim()
        if (raw.length > 10) raw.take(9) + "…" else raw
    }
    else -> token
}

internal fun hintFor(label: String, variants: List<String>): String? {
    if (variants.size <= 1) return null
    return variants.firstOrNull { it.length == 1 && it[0].isDigit() }
        ?: variants.firstOrNull { !it.equals(label, ignoreCase = true) }
}

/** Положение клавиши относительно фона клавиатуры — нужно стеклу, чтобы «видеть», что под ним. */
internal fun keyPosIn(holder: CoordsHolder, backdrop: Backdrop?): Offset? {
    val k = holder.coords ?: return null
    val r = backdrop?.coords ?: return null
    return r.safePositionOf(k)
}

internal fun enterActionSelector(enterAction: Int): String? = when (enterAction) {
    EditorInfo.IME_ACTION_SEARCH -> "search"
    EditorInfo.IME_ACTION_SEND -> "send"
    EditorInfo.IME_ACTION_DONE -> "done"
    EditorInfo.IME_ACTION_NEXT -> "next"
    EditorInfo.IME_ACTION_GO -> "go"
    EditorInfo.IME_ACTION_PREVIOUS -> "previous"
    ENTER_NEWLINE -> "newline"
    else -> null
}

internal val LocalSpaceTrackpad = staticCompositionLocalOf<SpaceTrackpadController?> { null }

@Stable
internal class SpaceTrackpadController(val state: KeyboardState) {
    var primaryPointerId: PointerId? = null
    var secondPointerDown: Boolean = false
    var hadSelectionBeforeSecond: Boolean = false

    fun set(active: Boolean, selecting: Boolean) {
        state.spaceTrackpadActive = active
        state.spaceTrackpadSelecting = selecting
        if (!active) {
            primaryPointerId = null
            secondPointerDown = false
            hadSelectionBeforeSecond = false
        }
    }
}

@Composable
internal fun KeyView(
    key: KeyModel,
    label: String,
    upperState: State<Boolean>?,
    shift: ShiftState,
    enterAction: Int,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    popup: PopupController,
    layer: CoordsHolder,
    glide: GlideController,
    actions: KeyboardActions,
    glideEnabled: Boolean,
    numberRow: Boolean,
    modifier: Modifier,
    /** Символ по удержанию в режиме «как в Gboard» (null — обычные варианты). */
    holdSymbol: String? = null,
    translatorSpace: Boolean = false,
    editorEnter: Boolean = false,
    interactive: Boolean = true,
    liveUpper: () -> Boolean = { upperState?.value == true },
    /** Промежутки между клавишами (по горизонтали и между рядами): касание в половине промежутка — тоже эта клавиша. */
    gapX: Dp = 0.dp,
    gapY: Dp = 0.dp,
    rowIndex: Int = -1,
    enterActionName: String? = null
) {
    val pluginState = PluginRepository.active
    // с рядом цифр цифра под буквой верхнего ряда лишняя — она и так на виду
    // свои символы при удержании (настройка) важнее и режима «как в Gboard», и правила про цифры
    val userSet = remember(key.label, settings.keyVariants) { UserVariants.has(key.label) }
    val noDigits = !userSet && settings.showNumberRow && !numberRow && key.type == KeyType.CHARACTER && key.label.firstOrNull()?.isLetter() == true
    val hold = holdSymbol?.takeUnless { userSet || (noDigits && it.length == 1 && it[0].isDigit()) }
    fun variantsFor(keyUpper: Boolean): List<String> =
        if (hold == null) key.variants(keyUpper).let { v -> if (noDigits) v.filterNot { it.length == 1 && it[0].isDigit() } else v }
        else {
            // символ — по умолчанию (в середине), рядом только варианты самой буквы (ё, ъ, буквы с ударением)
            val letters = key.variants(keyUpper).filter { v -> v.length == 1 && v[0].isLetter() && !v.equals(key.label, ignoreCase = true) }
            val mid = (letters.size + 1) / 2
            letters.take(mid) + hold + letters.drop(mid)
        }
    // Варианты для обоих регистров кэшируются сразу: переключение Shift не пересоздаёт списки на 33 клавишах.
    val variantsPair = remember(key, pluginState, hold, noDigits, settings.keyVariants) {
        variantsFor(false) to variantsFor(true)
    }
    val outputBase = remember(key) { key.text(false) }
    val holder = remember { CoordsHolder() }
    // область касания: клавиша вместе с половинами промежутков вокруг (раньше касание между клавишами терялось)
    val cell = remember { CoordsHolder() }
    val gx = with(LocalDensity.current) { gapX.roundToPx() }
    val gy = with(LocalDensity.current) { gapY.roundToPx() }
    // анимация считается законченной чуть раньше (порог 0.03): меньше кадров на каждое нажатие
    val anim = remember { Animatable(0f, 0.03f) }
    // внешний вид клавиши перерисовывается только при заметном изменении нажатия: «желейные» колебания после
    // отпускания двигают лишь масштаб слоя (дёшево), а не перерисовывают стекло и тени каждый кадр
    val drawP by remember { derivedStateOf { (anim.value.coerceIn(0f, 1f) * 8f).roundToInt() / 8f } }
    val pressedState = remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val skin = LocalSkin.current
    val backdrop = LocalBackdrop.current
    val isolated = LocalKeyboardIsolated.current
    val studioBounds = LocalStudioBounds.current
    val cIsolated by rememberUpdatedState(isolated)
    // без подложки плашки нет у обычных клавиш; Enter и включённый Shift остаются акцентными
    val plate = settings.keyBackground
    val accentKey = key.type == KeyType.ENTER || (key.type == KeyType.SHIFT && shift != ShiftState.OFF)
    val colors = remember(key.type, shift, palette, plate) {
        val c = keyColors(key.type, shift, palette)
        if (!plate && !accentKey) c.copy(bg = Color.Transparent) else c
    }
    val resolvedEnterAction = enterActionName ?: if (key.type == KeyType.ENTER) enterActionSelector(enterAction) else null
    val style = remember(skin, key.type, key.label, shift, colors, plate, rowIndex, resolvedEnterAction) {
        val st = skin?.styleFor(key.type, key.label, rowIndex, resolvedEnterAction)
        // включённый Shift заливается акцентом (или своим active/pressed стилем)
        val shiftStyle = if (key.type == KeyType.SHIFT) skin?.styles?.get("shift") else null
        val merged = if (st != null && key.type == KeyType.SHIFT && shift != ShiftState.OFF) {
            val activeFill = st.activeFill ?: shiftStyle?.pressedFill
            val activeText = st.activeText ?: shiftStyle?.pressedText
            val activeBorder = st.activeBorder
            val activeGlow = st.activeGlow
            val fill = activeFill ?: SkinFill.Solid(if (st.material == SkinMaterial.GLASS) colors.bg.copy(alpha = 0.85f) else colors.bg)
            val glass = if (activeFill != null && st.material == SkinMaterial.GLASS) {
                (st.glass ?: GlassSpec()).copy(tint = activeFill.primary)
            } else st.glass
            st.copy(
                fill = fill,
                glass = glass,
                text = activeText ?: colors.fg,
                border = activeBorder ?: st.border,
                borderWidth = st.borderWidth ?: if (activeBorder != null) 1f else null,
                glow = activeGlow ?: st.glow,
                textGlow = null
            )
        } else st
        if (merged != null && !plate && !accentKey) merged.withoutPlate() else merged
    }
    val merge = LocalGlassMerge.current
    val mergeStyle = style?.takeIf { it.material == SkinMaterial.GLASS &&
        (it.shape == null || it.shape == SkinShape.ROUNDED || it.shape == SkinShape.PILL) }
    val merges = interactive && merge != null && mergeStyle != null
    val cMerges by rememberUpdatedState(merges)
    val cMerge by rememberUpdatedState(merge)
    if (merges) {
        DisposableEffect(merge, holder, mergeStyle, key.type, settings.cornerRadiusDp) {
            merge.register(holder, mergeStyle, key.type, settings.cornerRadiusDp, anim)
            onDispose { merge.unregister(holder) }
        }
    }
    val skinCache = remember { SkinKeyCache() }
    val isChar = key.type == KeyType.CHARACTER
    val hintsPair = if (isChar) remember(key, variantsPair, hold, userSet) {
        val baseHint = hold ?: (if (userSet) UserVariants.primary(key.label) else null)
        val lo = baseHint ?: hintFor(key.shownLabel(false), variantsPair.first)
        val hi = baseHint ?: hintFor(key.shownLabel(true), variantsPair.second)
        lo to hi
    } else null
    val cKey by rememberUpdatedState(key)
    val cLabel by rememberUpdatedState(label)
    val cOutputBase by rememberUpdatedState(outputBase)
    val cVariantsPair by rememberUpdatedState(variantsPair)
    val cSettings by rememberUpdatedState(settings)
    val cActions by rememberUpdatedState(actions)
    val cGlide by rememberUpdatedState(glideEnabled)
    val cLiveUpper by rememberUpdatedState(liveUpper)
    val cHintsPair by rememberUpdatedState(hintsPair)
    val cTranslatorSpace by rememberUpdatedState(translatorSpace)
    val cEditorEnter by rememberUpdatedState(editorEnter)
    val cGx by rememberUpdatedState(gx)
    val cGy by rememberUpdatedState(gy)
    val cTrackpad by rememberUpdatedState(LocalSpaceTrackpad.current)
    val fr = shapeFractions(key.type)
    val capPx = with(LocalDensity.current) { settings.cornerRadiusDp.dp.toPx() }
    val overridePx = settings.keyCornerOverrideDp(key.type)?.let { with(LocalDensity.current) { it.dp.toPx() } }
    val border = settings.showKeyBorders
    val borderColor = if (style?.material == SkinMaterial.GLASS || skin?.usesGlass == true) {
        glassOutline(palette.background)
    } else palette.outline
    // в энергосбережении pressAnimation = 0: только смена цвета
    val press = settings.pressAnimation
    // анимация нажатия: выбранная в настройках «Анимации» или из темы
    val pressAnim = remember(settings.animPress, settings.customAnims, style?.press, style?.pressScale, style?.pressAnim) { Anims.forKey(settings, style) }
    val cPressAnim by rememberUpdatedState(pressAnim)
    val speed2 = settings.pressAnimSpeed * settings.pressAnimSpeed
    val cSpeed2 by rememberUpdatedState(speed2)
    val weight = LocalKeyWeight.current
    val hintAllowed = isChar && settings.showHints && style?.hideHint != true
    val cHintAllowed by rememberUpdatedState(hintAllowed)
    val cNumberRow by rememberUpdatedState(numberRow)

    // клавиша видна модам: kb.keys(), kb.pressKey(); ключ не зависит от регистра — Shift не перерегистрирует 33 клавиши
    val handle = remember(key, label, holder) {
        KeyHandle(key, label, holder) {
            scope.launch {
                if (cMerges) cMerge?.markActive(holder)
                anim.snapTo(0f)
                anim.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 1800f))
                anim.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 600f))
                if (anim.value <= 0.02f && !pressedState.value) cMerge?.markInactive(holder)
            }
        }
    }
    if (interactive && !isolated) {
        DisposableEffect(handle) {
            KeyboardGeometry.register(handle)
            onDispose { KeyboardGeometry.unregister(handle) }
        }
    }
    if (studioBounds != null && interactive) {
        DisposableEffect(studioBounds, key, rowIndex) {
            studioBounds.registerKey(StudioKeyCoord(key, key.label, rowIndex, holder))
            onDispose { studioBounds.unregisterKey(holder) }
        }
    }

    // буквы регистрируются для печати свайпом (по строчной букве — смена регистра не перерегистрирует все клавиши)
    if (interactive && isChar && label.length == 1 && label[0].isLetter()) {
        val lower = label.lowercase()
        DisposableEffect(lower, glide, interactive) {
            glide.register(lower, holder)
            onDispose { glide.unregister(lower, holder) }
        }
    }

    fun anchor(): Offset? {
        val k = holder.coords ?: return null
        val l = layer.coords ?: return null
        val p = l.safePositionOf(k) ?: return null
        return Offset(p.x + k.size.width / 2f, p.y)
    }

    /** Левый верхний угол области касания в координатах клавиатуры. */
    fun origin(): Offset? {
        val k = cell.coords ?: return null
        val l = layer.coords ?: return null
        return l.safePositionOf(k)
    }

    Box(
        modifier = modifier
            .layout { m, c ->
                if (!c.hasBoundedWidth || !c.hasBoundedHeight || (gx == 0 && gy == 0)) {
                    val pl = m.measure(c)
                    return@layout layout(pl.width, pl.height) { pl.place(0, 0) }
                }
                val pl = m.measure(Constraints.fixed(c.maxWidth + gx, c.maxHeight + gy))
                layout(c.maxWidth, c.maxHeight) { pl.place(-gx / 2, -gy / 2) }
            }
            .onGloballyPositioned { cell.coords = it }
            .pointerInput(interactive) {
                if (!interactive) return@pointerInput
                val slop = 12.dp.toPx()
                val step = 44.dp.toPx()
                val swipe = 56.dp.toPx()
                val wordStep = 36.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val id = down.id
                    val k = cKey
                    val act = cActions
                    if (k.type != KeyType.SPACE && cTrackpad?.state?.spaceTrackpadActive == true) {
                        awaitPressEnd(id)
                        return@awaitEachGesture
                    }
                    val pressSerial = popup.beginPress()
                    Rollover.press(holder, null)
                    // сначала визуальное состояние нажатия на ближайший кадр, затем звук/вибрация/скрипты
                    pressedState.value = true
                    if (cMerges) cMerge?.markActive(holder)
                    // размер самой клавиши — без половин промежутков вокруг
                    val inset = Offset(cGx / 2f, cGy / 2f)
                    val iw = max(1f, size.width - cGx.toFloat())
                    val ih = max(1f, size.height - cGy.toFloat())
                    skinCache.touch = down.position - inset
                    // нажатие видно в ближайшем же кадре: без запуска корутины «на потом» и без разгона пружины с нуля
                    if (cSettings.pressAnimation <= 0f) scope.launch(start = CoroutineStart.UNDISPATCHED) { anim.snapTo(1f) }
                    else scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        anim.snapTo(max(anim.value, 0.6f))
                        anim.animateTo(1f, spring(dampingRatio = 1f, stiffness = 4000f * cSpeed2))
                    }
                    act.keyDown(k)
                    // клавиша гаснет досрочно: палец уже жмёт следующую
                    val releaseEarly = {
                        pressedState.value = false
                        popup.clear(holder)
                        scope.launch {
                            anim.animateTo(0f, spring(dampingRatio = 1f, stiffness = 1500f * cSpeed2))
                            if (anim.value <= 0.02f && !pressedState.value) cMerge?.markInactive(holder)
                        }
                    }
                    try {
                        when (k.type) {
                            KeyType.ENTER -> {
                                if (cEditorEnter && cSettings.enterHoldSend) {
                                    val released = withTimeoutOrNull(cSettings.enterHoldMs.toLong()) { awaitPressEnd(id) }
                                    if (released == true) act.commitKey(k, cOutputBase)
                                    else if (released == null) {
                                        act.keyTick()
                                        act.holdEnter()
                                        awaitPressEnd(id)
                                    }
                                } else if (awaitPressEnd(id)) act.commitKey(k, cOutputBase)
                            }
                            KeyType.BACKSPACE -> {
                                // со свайпом по ⌫ первый символ стирается по отпусканию (или когда удержание
                                // переходит в автоповтор): иначе свайп сначала откусывал последнюю букву слова
                                val deferFirst = cSettings.backspaceSwipe
                                var deleted = !deferFirst
                                if (!deferFirst) act.commitKey(k, "")
                                var deadline = SystemClock.uptimeMillis() + 420L
                                var wordMode = false
                                var rolled = false
                                var lastX = down.position.x
                                // свайп влево сначала выделяет слова (вправо — отпускает их обратно), а стирает
                                // только по отпусканию: случайный мазок больше не съедает текст
                                var words = 0
                                var repeatCount = 0
                                var released = false
                                if (deferFirst) Rollover.press(holder) {
                                    if (!deleted) act.commitKey(k, "")
                                    deleted = true
                                    rolled = true
                                    releaseEarly()
                                }
                                try {
                                    while (true) {
                                        val left = deadline - SystemClock.uptimeMillis()
                                        val ev = when {
                                            rolled || wordMode -> awaitPointerEvent()
                                            left > 0 -> withTimeoutOrNull(left) { awaitPointerEvent() }
                                            else -> null
                                        }
                                        if (ev == null) {
                                            if (rolled) continue
                                            if (!wordMode) {
                                                // вибрация и удаление только когда есть что стирать: в пустом поле повтор молчит
                                                if (act.canDeleteBackward()) {
                                                    if (deleted) act.keyTick()
                                                    repeatCount++
                                                    if (cSettings.fastBackspaceRepeat && repeatCount >= 22) {
                                                        act.backspaceSelect(1)
                                                        act.backspaceSelectDone(true)
                                                    } else {
                                                        act.commitKey(k, "")
                                                    }
                                                    deleted = true
                                                }
                                            }
                                            val delayMs = when {
                                                !cSettings.fastBackspaceRepeat -> 55L
                                                repeatCount >= 22 -> 95L
                                                repeatCount >= 10 -> 28L
                                                else -> 55L
                                            }
                                            deadline = SystemClock.uptimeMillis() + delayMs
                                            continue
                                        }
                                        val ch = ev.changes.firstOrNull { it.id == id } ?: break
                                        if (!ch.pressed) {
                                            released = true
                                            break
                                        }
                                        if (rolled) continue
                                        if (!wordMode && cSettings.backspaceSwipe && down.position.x - ch.position.x > slop * 2) {
                                            wordMode = true
                                            Rollover.done(holder)
                                            lastX = ch.position.x
                                            words = 1
                                            act.keyTick()
                                            act.backspaceSelect(words)
                                        }
                                        if (wordMode) {
                                            val n = floor((lastX - ch.position.x) / wordStep + 1f).toInt().coerceAtLeast(0)
                                            if (n != words) {
                                                words = n
                                                act.keyTick()
                                                act.backspaceSelect(words)
                                            }
                                        }
                                    }
                                } finally {
                                    if (wordMode) act.backspaceSelectDone(released && words > 0)
                                    else if (released && !deleted) act.commitKey(k, "")
                                }
                            }
                            KeyType.SHIFT -> {
                                // Shift — в момент касания, как в Gboard: при быстром наборе палец уже жмёт букву,
                                // пока Shift ещё не отпущен, и раньше заглавная терялась
                                act.commitKey(k, cOutputBase)
                                while (true) {
                                    val ch = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                    if (!ch.pressed) break
                                }
                            }
                            KeyType.SPACE -> {
                                val inTranslator = cTranslatorSpace
                                val mode = when {
                                    inTranslator -> "CURSOR"
                                    else -> cSettings.spaceSwipe
                                }
                                val trackpadEnabled = !inTranslator && mode == "CURSOR" && cSettings.spaceCursorSelect
                                val allDirections = !inTranslator && mode == "CURSOR" && cSettings.spaceCursorAllDirections
                                val trackpad = if (trackpadEnabled) cTrackpad else null
                                var swiped = false
                                var picker = false
                                var rolled = false
                                var lastX = down.position.x
                                var lastY = down.position.y
                                val verticalMode = when {
                                    inTranslator -> "OFF"
                                    allDirections -> "CURSOR"
                                    else -> cSettings.spaceSwipeVertical
                                }
                                var vertical = false
                                var horizontal = false
                                var verticalLanguageDone = false
                                var cursorMode = false
                                var langIntent = false
                                var trackpadActive = false
                                fun activateTrackpad() {
                                    if (trackpadEnabled && !trackpadActive) {
                                        trackpadActive = true
                                        trackpad?.primaryPointerId = id
                                        trackpad?.set(true, trackpad.state.spaceTrackpadSelecting)
                                    }
                                }
                                Rollover.press(holder) {
                                    if (!swiped && !picker && !rolled && !trackpadActive) {
                                        rolled = true
                                        act.commitKey(k, " ")
                                        releaseEarly()
                                    }
                                }
                                // удержание пробела без движения — трекпад или выбор клавиатуры
                                val lpAt = when {
                                    inTranslator -> down.uptimeMillis + BOTH_HOLD_MS
                                    trackpadEnabled -> down.uptimeMillis + TRACKPAD_HOLD_MS
                                    cSettings.spaceLongAction != "OFF" -> down.uptimeMillis + 550L
                                    else -> Long.MAX_VALUE
                                }
                                try {
                                    while (true) {
                                        val waiting = !swiped && !picker && !rolled && !trackpadActive && lpAt != Long.MAX_VALUE
                                        val ev = if (waiting) {
                                            val left = lpAt - SystemClock.uptimeMillis()
                                            if (left > 0) withTimeoutOrNull(left) { awaitPointerEvent() } else null
                                        } else awaitPointerEvent()
                                        if (ev == null) {
                                            if (rolled) continue
                                            Rollover.done(holder)
                                            act.keyTick()
                                            if (inTranslator) {
                                                swiped = true
                                            } else if (trackpadEnabled) {
                                                swiped = true
                                                lastX = down.position.x
                                                lastY = down.position.y
                                                activateTrackpad()
                                            } else {
                                                picker = true
                                                act.spaceHold()
                                            }
                                            continue
                                        }
                                        val ch = ev.changes.firstOrNull { it.id == id } ?: break
                                        if (!ch.pressed) {
                                            if (!swiped && !picker && !rolled && !trackpadActive) act.commitKey(k, " ")
                                            break
                                        }
                                        if (picker || rolled) continue
                                        val dx = ch.position.x - down.position.x
                                        val dy = ch.position.y - down.position.y
                                        val cursorStep = 18.dp.toPx() / cSettings.spaceCursorSpeed.coerceIn(0.25f, 4f)
                                        val verticalStep = 32.dp.toPx() / cSettings.spaceVerticalSpeed.coerceIn(0.25f, 4f)
                                        if (allDirections) {
                                            if (!swiped && (abs(dx) > slop || abs(dy) > slop)) {
                                                swiped = true
                                                Rollover.done(holder)
                                                activateTrackpad()
                                                cTrackpad?.state?.spaceCursorMoving = true
                                                lastX = ch.position.x
                                                lastY = ch.position.y
                                                val sel = trackpad?.state?.spaceTrackpadSelecting == true
                                                if (abs(dx) > slop) act.spaceCursor(if (dx > 0) 1 else -1, sel)
                                                if (abs(dy) > slop) act.spaceCursorVertical(if (dy > 0) 1 else -1, sel)
                                            } else if (swiped) {
                                                ch.consume()
                                                val sel = trackpad?.state?.spaceTrackpadSelecting == true
                                                val stepsX = ((ch.position.x - lastX) / cursorStep).toInt()
                                                if (stepsX != 0) {
                                                    lastX += stepsX * cursorStep
                                                    act.spaceCursor(stepsX, sel)
                                                }
                                                val stepsY = ((ch.position.y - lastY) / verticalStep).toInt()
                                                if (stepsY != 0) {
                                                    lastY += stepsY * verticalStep
                                                    act.spaceCursorVertical(stepsY, sel)
                                                }
                                            }
                                            continue
                                        }
                                        if (!swiped && !horizontal && verticalMode != "OFF" && abs(dy) > slop && abs(dy) > abs(dx)) {
                                            vertical = true
                                            swiped = true
                                            Rollover.done(holder)
                                            if (verticalMode == "CURSOR") {
                                                activateTrackpad()
                                                cTrackpad?.state?.spaceCursorMoving = true
                                            }
                                        }
                                        if (vertical) {
                                            ch.consume()
                                            if (verticalMode == "LANGUAGE") {
                                                if (!verticalLanguageDone && abs(dy) > swipe) {
                                                    act.swipeSpaceVertical(if (dy > 0) 1 else -1)
                                                    verticalLanguageDone = true
                                                }
                                            } else {
                                                val sel = trackpad?.state?.spaceTrackpadSelecting == true
                                                val stepsY = ((ch.position.y - lastY) / verticalStep).toInt()
                                                if (stepsY != 0) {
                                                    lastY += stepsY * verticalStep
                                                    act.spaceCursorVertical(stepsY, sel)
                                                }
                                            }
                                            continue
                                        }
                                        if (!swiped && abs(dx) > slop && abs(dx) >= abs(dy)) horizontal = true
                                        when (mode) {
                                            // быстрый свайп — язык; задержал палец и повёл — курсор (без ожидания удержания
                                            // для смены языка: решает, сколько палец простоял до начала движения)
                                            "BOTH" -> {
                                                if (!swiped && !cursorMode && abs(dx) > slop &&
                                                    ch.uptimeMillis - down.uptimeMillis >= BOTH_HOLD_MS && !langIntent
                                                ) {
                                                    cursorMode = true
                                                    swiped = true
                                                    Rollover.done(holder)
                                                    cTrackpad?.state?.spaceCursorMoving = true
                                                    act.keyTick()
                                                    lastX = ch.position.x
                                                } else if (!swiped && abs(dx) > slop) langIntent = true
                                                if (cursorMode) {
                                                    ch.consume()
                                                    val stepsX = ((ch.position.x - lastX) / cursorStep).toInt()
                                                    if (stepsX != 0) {
                                                        lastX += stepsX * cursorStep
                                                        act.spaceCursor(stepsX)
                                                    }
                                                } else if (!swiped && langIntent && abs(dx) > swipe) {
                                                    swiped = true
                                                    Rollover.done(holder)
                                                    act.swipeSpace(if (dx > 0) 1 else -1)
                                                }
                                            }
                                            "LANGUAGE" -> if (!swiped && abs(dx) > swipe) {
                                                swiped = true
                                                Rollover.done(holder)
                                                act.swipeSpace(if (dx > 0) 1 else -1)
                                            }
                                            "CURSOR" -> {
                                                if (!swiped && abs(dx) > slop) {
                                                    swiped = true
                                                    Rollover.done(holder)
                                                    activateTrackpad()
                                                    cTrackpad?.state?.spaceCursorMoving = true
                                                    lastX = ch.position.x
                                                    val sel = trackpad?.state?.spaceTrackpadSelecting == true
                                                    act.spaceCursor(if (dx > 0) 1 else -1, sel)
                                                }
                                                if (swiped) {
                                                    ch.consume()
                                                    val sel = trackpad?.state?.spaceTrackpadSelecting == true
                                                    val stepsX = ((ch.position.x - lastX) / cursorStep).toInt()
                                                    if (stepsX != 0) {
                                                        lastX += stepsX * cursorStep
                                                        act.spaceCursor(stepsX, sel)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } finally {
                                    val movedCursor = cTrackpad?.state?.spaceCursorMoving == true
                                    cTrackpad?.state?.let { if (it.spaceCursorMoving) it.spaceCursorMoving = false }
                                    if (trackpadActive) {
                                        trackpad?.let { tp ->
                                            if (tp.primaryPointerId == id) tp.primaryPointerId = null
                                            if (!tp.secondPointerDown) {
                                                tp.set(false, false)
                                                act.spaceCursorEnd()
                                            }
                                        }
                                    } else if (movedCursor) {
                                        act.spaceCursorEnd()
                                    }
                                }
                            }
                            else -> {
                                val letterKey = k.type == KeyType.CHARACTER
                                val keyUpper = letterKey && cLiveUpper()
                                val vars = if (keyUpper) cVariantsPair.second else cVariantsPair.first
                                val holdShortcut = if (letterKey) shortcutActionFor(k, cSettings) else null
                                val linkedSnippets = if (letterKey) {
                                    CustomShortcuts.forHoldKey(cSettings.customShortcuts, k.label.lowercase())
                                        .map { CUSTOM_SNIPPET_PREFIX + it.value }
                                } else emptyList()
                                val langHoldTokens = when {
                                    (k.type == KeyType.MODE_SYMBOLS && cSettings.langKeyMode == "NUM") ||
                                        (k.type == KeyType.STICKERS && cSettings.langKeyMode == "EMOJI") -> {
                                        val enabledLangs = Languages.enabled(cSettings)
                                        buildList {
                                            add(LANG_NEXT_TOKEN)
                                            if (enabledLangs.size > 1) enabledLangs.forEach { add(LANG_PICK_PREFIX + it.label) }
                                        }
                                    }
                                    else -> emptyList()
                                }
                                val popupVars = buildList {
                                    if (holdShortcut != null) add(holdShortcut)
                                    addAll(linkedSnippets)
                                    addAll(langHoldTokens)
                                    addAll(vars)
                                }
                                val lbl = if (letterKey) k.shownLabel(keyUpper) else cLabel
                                val out = if (letterKey) k.text(keyUpper) else cOutputBase
                                val glideOn = letterKey && cGlide && lbl.length == 1 && lbl[0].isLetter()
                                // мгновенный ввод: буква/цифра уходит в поле в момент касания
                                // После свайпа сначала отличаем новый жест от тапа. Иначе первая
                                // буква отменит ещё не завершившееся распознавание прошлого слова.
                                val instant = letterKey && holdShortcut == null && cSettings.instantInput && out.length in 1..2 &&
                                    out.all { it.isLetterOrDigit() } && !(glideOn && act.glidePending())
                                val rawHint = if (letterKey) (if (keyUpper) cHintsPair?.second else cHintsPair?.first) else null
                                val hintShown = cHintAllowed && rawHint != null && !(cNumberRow && rawHint.length == 1 && rawHint[0].isDigit())
                                var upSymbol = if (letterKey && cSettings.swipeUpHint && hintShown) rawHint else null
                                val a0 = anchor()
                                // точка касания внутри клавиши (-0.5…0.5) — автоисправление учитывает, куда попал палец
                                var touchX = (down.position.x - inset.x) / iw - 0.5f
                                var touchY = (down.position.y - inset.y) / ih - 0.5f
                                // динамические зоны: у границы клавиш — буква, с которой слово вероятнее продолжится
                                var tapOut = out
                                var shownLabel = lbl
                                var shownAnchor = a0
                                if (letterKey && cSettings.dynamicZones && out == lbl && lbl.length == 1 && lbl[0].isLetter()
                                    && DynamicZones.needsGeometry(touchX, touchY)) {
                                    val o0 = origin()
                                    val lc = layer.coords
                                    val hit = if (o0 != null && lc != null) DynamicZones.resolve(lbl[0].lowercaseChar(), o0 + down.position, glide, lc) else null
                                    if (hit != null) {
                                        tapOut = if (lbl[0].isUpperCase()) hit.label.uppercase() else hit.label.toString()
                                        shownLabel = tapOut
                                        shownAnchor = Offset(hit.center.x, hit.center.y - ih / 2f)
                                        touchX = hit.touch.dx
                                        touchY = hit.touch.dy
                                        // динамическая зона подменила букву — свайп-подсказка прежней клавиши больше не актуальна
                                        if (tapOut != out) upSymbol = null
                                    }
                                }
                                if (letterKey && cSettings.keyPreview && shownAnchor != null) {
                                    popup.show(PopupState(holder, shownAnchor.x, shownAnchor.y, shownLabel, if (shownLabel == lbl) vars else listOf(shownLabel), 0, false))
                                }
                                var rolled = false
                                Rollover.press(holder) {
                                    if (!rolled) {
                                        rolled = true
                                        if (!instant) {
                                            act.keyTouch(touchX, touchY)
                                            act.commitKey(k, tapOut)
                                        }
                                        releaseEarly()
                                    }
                                }
                                if (instant) {
                                    act.keyTouch(touchX, touchY)
                                    act.commitKey(k, tapOut)
                                }
                                val glideStart = max(slop, iw * 0.45f)
                                val sensitivity = cSettings.flickSensitivity
                                // Требуем полноценный осознанный взмах вверх (~высота клавиши), чтобы перенос пальца «а»→«к» не вставлял «@»
                                val upDist = max(26.dp.toPx(), ih * (1.22f - 0.44f * sensitivity))
                                val slideDist = max((28f - 12f * sensitivity).dp.toPx(), iw * 0.5f)
                                // удержание кнопки языка может делать своё действие (настройка), а не открывать список языков
                                val globeAction = k.type == KeyType.GLOBE && cSettings.globeLongPress != "LANGUAGES"
                                val holdable = popupVars.size > 1 || (popupVars.size == 1 && popupVars[0] != out)
                                val downWall = SystemClock.uptimeMillis()
                                var holdAt = if ((holdable && !globeAction) || (globeAction && cSettings.globeLongPress != "OFF")) {
                                    downWall + cSettings.longPressMs.toLong()
                                } else Long.MAX_VALUE
                                var gesture = KeyGesture.CANCELED
                                var last = down.position
                                var lastT = down.uptimeMillis
                                val preGlidePts = if (glideOn) ArrayList<Offset>(12) else null
                                val preGlideTimes = if (glideOn) ArrayList<Double>(12) else null
                                preGlidePts?.add(down.position)
                                preGlideTimes?.add(down.uptimeMillis.toDouble())
                                val flick = if (upSymbol != null) UpFlick(upDist) else null
                                // куда «перепрыгнул» палец: на старых экранах отпускание пальца иногда теряется, и
                                // следующее нажатие приходит тем же касанием — скачком через клавиатуру. Это два
                                // нажатия, а не росчерк: раньше из него угадывалось слово, и «При» становилось
                                // «При Привет»
                                var jumpTo: Offset? = null
                                while (true) {
                                    val ev = if (holdAt == Long.MAX_VALUE) awaitPointerEvent() else {
                                        val left = holdAt - SystemClock.uptimeMillis()
                                        if (left > 0) withTimeoutOrNull(left) { awaitPointerEvent() } else null
                                    }
                                    if (ev == null) {
                                        gesture = KeyGesture.HOLD
                                        break
                                    }
                                    val ch = ev.changes.firstOrNull { it.id == id } ?: break
                                    val d = ch.position - down.position
                                    if (ch.pressed) flick?.move(d, ch.uptimeMillis - down.uptimeMillis)
                                    val prev = last
                                    last = ch.position
                                    lastT = ch.uptimeMillis
                                    if (preGlidePts != null && ch.pressed && preGlidePts.size < 24) {
                                        for (h in ch.historical) {
                                            preGlidePts.add(h.position)
                                            preGlideTimes?.add(h.uptimeMillis.toDouble())
                                        }
                                        preGlidePts.add(ch.position)
                                        preGlideTimes?.add(ch.uptimeMillis.toDouble())
                                    }
                                    if (letterKey && !glideOn && !rolled && ch.pressed && (prev - down.position).getDistance() < glideStart) {
                                        var from = prev
                                        var jump = 0f
                                        for (h in ch.historical) {
                                            jump = max(jump, (h.position - from).getDistance())
                                            from = h.position
                                        }
                                        jump = max(jump, (ch.position - from).getDistance())
                                        if (ch.historical.isEmpty() && jump > iw * 1.3f) {
                                            jumpTo = ch.position
                                            gesture = KeyGesture.RELEASED
                                            break
                                        }
                                    }
                                    // клавишу уже «перекатили» — она сработала, ждём только отпускания
                                    if (rolled) {
                                        if (!ch.pressed) break
                                        holdAt = Long.MAX_VALUE
                                        continue
                                    }
                                    if (!ch.pressed) {
                                        val dt = ch.uptimeMillis - down.uptimeMillis
                                        gesture = if (popup.isLatestPress(pressSerial) && dt >= 95L &&
                                            abs(d.x) < -d.y * 0.48f && flick?.released(d, dt) == true
                                        ) {
                                            KeyGesture.SWIPE_UP
                                        } else KeyGesture.RELEASED
                                        break
                                    }
                                    if (glideOn && d.getDistance() > glideStart) {
                                        ch.consume()
                                        gesture = KeyGesture.GLIDE
                                        break
                                    }
                                    if (!glideOn && !globeAction && holdShortcut == null && popupVars.size > 1 &&
                                        ch.uptimeMillis - down.uptimeMillis >= (if (letterKey) 150L else 90L) &&
                                        abs(d.x) > slideDist && abs(d.x) > abs(d.y) * 1.35f
                                    ) {
                                        gesture = KeyGesture.SLIDE
                                        break
                                    }
                                    if (letterKey && d.getDistance() > min(slop * 0.65f, iw * 0.24f)) holdAt = Long.MAX_VALUE
                                }
                                Rollover.done(holder)
                                if (rolled) {
                                    // удержание после «перекатывания» не открывает варианты — ждём отпускания
                                    if (gesture == KeyGesture.HOLD) while (true) {
                                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                        if (!ch.pressed) break
                                    }
                                    gesture = KeyGesture.CANCELED
                                }
                                when (gesture) {
                                    KeyGesture.RELEASED -> {
                                        if (!instant) {
                                            act.keyTouch(touchX, touchY)
                                            act.commitKey(k, tapOut)
                                        }
                                        jumpTo?.let { p ->
                                            popup.clear(holder)
                                            val o = origin()
                                            val next = if (!cIsolated && o != null) KeyboardGeometry.charKeyNear(o + p) else null
                                            if (next != null) {
                                                act.keyDown(next.key)
                                                act.keyTouch(0f, 0f)
                                                act.commitKey(next.key, next.key.text(cLiveUpper()))
                                                next.pulse()
                                            }
                                            // второй палец ещё на экране — его движения и отпускание ничего не вводят
                                            while (true) {
                                                val c2 = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                                if (!c2.pressed) break
                                            }
                                        }
                                    }
                                    KeyGesture.CANCELED -> Unit
                                    KeyGesture.SWIPE_UP -> {
                                        val sym = upSymbol ?: tapOut
                                        act.keyTick()
                                        if (instant) act.replaceLast(tapOut, sym) else act.commitKey(k, sym)
                                    }
                                    KeyGesture.HOLD, KeyGesture.SLIDE -> if (globeAction) {
                                        act.keyTick()
                                        act.globeHold()
                                        // дождаться отпускания, чтобы оно не сработало как нажатие
                                        while (true) {
                                            val ch = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                            if (!ch.pressed) break
                                        }
                                    } else {
                                        val def = if (holdShortcut != null || linkedSnippets.isNotEmpty() || langHoldTokens.isNotEmpty()) 0 else popupVars.size / 2
                                        var sel = def
                                        val a = anchor() ?: a0
                                        if (a != null) popup.show(PopupState(holder, a.x, a.y, lbl, popupVars, sel, true))
                                        act.keyTick()
                                        // выбор — по ячейке под пальцем: так достаются все варианты, даже когда ряд
                                        // упёрся в край экрана и стоит не над клавишей
                                        val row = a?.let { an -> layer.coords?.let { popupRow(popupVars.size, an.x, it.size.width.toFloat(), density) } }
                                        var moved = false
                                        while (true) {
                                            val ch = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                            if (!ch.pressed) {
                                                val chosen = popupVars.getOrElse(sel) { out }
                                                if (!popup.isLatestPress(pressSerial)) break
                                                when {
                                                    chosen == SHORTCUT_COPY -> act.editKey("copy")
                                                    chosen == SHORTCUT_PASTE -> act.editKey("paste")
                                                    chosen == SHORTCUT_CUT -> act.editKey("cut")
                                                    chosen == SHORTCUT_SELECT_ALL -> act.editKey("select_all")
                                                    chosen == SHORTCUT_UNDO -> act.editKey("undo")
                                                    chosen == SHORTCUT_REDO -> act.editKey("redo")
                                                    chosen == LANG_NEXT_TOKEN -> act.commitKey(KeyModel("globe", KeyType.GLOBE), "globe")
                                                    chosen.startsWith(LANG_PICK_PREFIX) -> act.commitKey(
                                                        KeyModel("globe", KeyType.GLOBE),
                                                        chosen.removePrefix(LANG_PICK_PREFIX)
                                                    )
                                                    chosen.startsWith(CUSTOM_SNIPPET_PREFIX) -> {
                                                        val snippet = chosen.removePrefix(CUSTOM_SNIPPET_PREFIX)
                                                        if (instant) {
                                                            act.replaceLast(tapOut, snippet)
                                                        } else {
                                                            act.commitKey(if (k.type == KeyType.CHARACTER || k.type == KeyType.GLOBE) k else VARIANT_KEY, snippet)
                                                        }
                                                    }
                                                    else -> if (instant) {
                                                        if (chosen != tapOut) act.replaceLast(tapOut, chosen)
                                                    } else {
                                                        act.commitKey(if (k.type == KeyType.CHARACTER || k.type == KeyType.GLOBE) k else VARIANT_KEY, chosen)
                                                    }
                                                }
                                                break
                                            }
                                            if (!moved && abs(ch.position.x - down.position.x) > slop / 2f) moved = true
                                            val o = origin()
                                            val idx = if (row != null && o != null) {
                                                val x = o.x + ch.position.x
                                                val w = layer.coords?.size?.width?.toFloat() ?: Float.MAX_VALUE
                                                // у самого края экрана палец не дотягивается до крайней ячейки
                                                // (рамка экрана, жесты навигации): край — значит крайний вариант
                                                if (!moved) sel
                                                else if (x >= w - row.second * 0.6f) popupVars.lastIndex
                                                else if (x <= row.second * 0.6f) 0
                                                else ((x - row.first) / row.second).toInt().coerceIn(0, popupVars.lastIndex)
                                            } else (def + ((ch.position.x - down.position.x) / step).roundToInt()).coerceIn(0, popupVars.lastIndex)
                                            if (idx != sel) {
                                                sel = idx
                                                popup.select(holder, idx)
                                                act.keyTick()
                                            }
                                        }
                                    }
                                    KeyGesture.GLIDE -> {
                                        popup.clear(holder)
                                        // Палец ушёл с клавиши в свайп — сразу снимаем её визуальное нажатие
                                        if (pressedState.value) {
                                            pressedState.value = false
                                            val pa = cPressAnim
                                            if (cSettings.pressAnimation <= 0f) scope.launch {
                                                anim.snapTo(0f)
                                                if (!pressedState.value) cMerge?.markInactive(holder)
                                            } else scope.launch {
                                                anim.animateTo(0f, spring(dampingRatio = pa.damping, stiffness = pa.stiffness * cSpeed2))
                                                if (anim.value <= 0.02f && !pressedState.value) cMerge?.markInactive(holder)
                                            }
                                        }
                                        // буква мгновенного ввода остаётся, пока не ясно, что это слово свайпом:
                                        // раньше она стиралась в начале свайпа — буквы пропадали и появлялись
                                        val o = origin() ?: Offset.Zero
                                        glide.trail.clear()
                                        glide.trailTimes.clear()
                                        if (preGlidePts != null && preGlideTimes != null && preGlidePts.size >= 2) {
                                            for (pi in preGlidePts.indices) {
                                                glide.trail.add(o + preGlidePts[pi])
                                                glide.trailTimes.add(preGlideTimes[pi])
                                            }
                                        } else {
                                            glide.trail.add(o + down.position)
                                            glide.trailTimes.add(down.uptimeMillis.toDouble())
                                            glide.trail.add(o + last)
                                            glide.trailTimes.add(lastT.toDouble())
                                        }
                                        val glideSnap = layer.coords?.let { glide.snapshot(it) }
                                        glideSnap?.let { (keys, width) ->
                                            act.glideStarted(glide.trail.first(), keys, width)
                                        }
                                        act.keyTick()
                                        var released = false
                                        var lastPreviewAt = 0L
                                        var previewDistance = 0f
                                        for (pi in 1 until glide.trail.size) {
                                            previewDistance += (glide.trail[pi] - glide.trail[pi - 1]).getDistance()
                                        }
                                        val tapLetterArg = if (instant) tapOut else null
                                        while (true) {
                                            val ch = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: break
                                            // промежуточные точки между кадрами: без них быстрый росчерк срезал углы
                                            val movement = ch.position - down.position
                                            if (ch.pressed) flick?.move(movement, ch.uptimeMillis - down.uptimeMillis)
                                            for (h in ch.historical) {
                                                val pt = o + h.position
                                                if (glide.trail.isNotEmpty()) previewDistance += (pt - glide.trail.last()).getDistance()
                                                glide.trail.add(pt)
                                                glide.trailTimes.add(h.uptimeMillis.toDouble())
                                            }
                                            val curPt = o + ch.position
                                            if (glide.trail.isNotEmpty()) previewDistance += (curPt - glide.trail.last()).getDistance()
                                            glide.trail.add(curPt)
                                            glide.trailTimes.add(ch.uptimeMillis.toDouble())
                                            lastT = ch.uptimeMillis
                                            if (!ch.pressed) {
                                                released = true
                                                break
                                            }
                                            // Живой предпросмотр слова по мере движения пальца (каждые ~65 мс)
                                            if (glideSnap != null && previewDistance >= glideSnap.second * 0.72f &&
                                                ch.uptimeMillis - lastPreviewAt >= 65L && glide.trail.size >= 3
                                            ) {
                                                lastPreviewAt = ch.uptimeMillis
                                                act.glideMoved(glide.trail.toList(), glideSnap.first, glideSnap.second, tapLetterArg)
                                            }
                                            ch.consume()
                                        }
                                        val pts = glide.trail.toList()
                                        val times = glide.trailTimes.toList()
                                        glide.trail.clear()
                                        glide.trailTimes.clear()
                                        if (released && pts.size >= 2) {
                                            val net = pts.last() - pts.first()
                                            var len = 0f
                                            for (i in 1 until pts.size) len += (pts[i] - pts[i - 1]).getDistance()
                                            val elapsed = max(lastT - down.uptimeMillis, SystemClock.uptimeMillis() - downWall)
                                            val snap = layer.coords?.let { glide.snapshot(it) } ?: glideSnap
                                            val flickDt = lastT - down.uptimeMillis
                                            if (upSymbol != null && popup.isLatestPress(pressSerial) &&
                                                flickDt >= 95L && abs(net.x) < -net.y * 0.48f &&
                                                flick?.released(net, flickDt) == true && len < iw * 2.0f) {
                                                act.glideCanceled(tapLetterArg)
                                                if (instant) act.replaceLast(tapOut, upSymbol) else act.commitKey(k, upSymbol)
                                            } else if (snap == null || !looksLikeGlide(
                                                    pts, snap.first, snap.second, elapsed,
                                                    acceptShort = if (rolled) null else act::acceptsShortGlide
                                                )) {
                                                // короткий или слишком быстрый мазок при быстром наборе — это нажатие, а не слово:
                                                // раньше палец, чуть съехавший с «п» на «а», вставлял «пап» и «папа»
                                                act.glideCanceled(tapLetterArg)
                                                if (!instant) {
                                                    act.keyTouch(touchX, touchY)
                                                    act.commitKey(k, tapOut)
                                                }
                                            } else {
                                                act.commitGlide(pts, snap.first, snap.second, tapLetterArg, times)
                                            }
                                        } else {
                                            act.glideCanceled(tapLetterArg)
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        Rollover.done(holder)
                        pressedState.value = false
                        popup.clear(holder)
                        if (k.type == KeyType.CHARACTER) {
                            glide.trail.clear()
                            glide.trailTimes.clear()
                        }
                        act.keyUp()
                        val pa = cPressAnim
                        if (cSettings.pressAnimation <= 0f) scope.launch {
                            anim.snapTo(0f)
                            if (!pressedState.value) cMerge?.markInactive(holder)
                        } else scope.launch {
                            anim.animateTo(0f, spring(dampingRatio = pa.damping, stiffness = pa.stiffness * cSpeed2))
                            if (anim.value <= 0.02f && !pressedState.value) cMerge?.markInactive(holder)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
    val isDarkBg = remember(palette.background) { palette.background.luminance() < 0.4f }
    KeyFace(
        pressedState = pressedState,
        upperState = if (isChar) upperState else null,
        modifier = Modifier.fillMaxSize()
            .padding(horizontal = gapX / 2, vertical = gapY / 2)
            .onGloballyPositioned {
                if (holder.coords !== it || holder.coords?.size != it.size) merge?.invalidateGeometry()
                holder.coords = it
            }
            .graphicsLayer {
                // Keep the frame aligned with the bridge while the glass stretches.
                if (!merges) Anims.apply(this, pressAnim, anim.value.coerceIn(-0.6f, 1.3f), press)
                if (!isolated) applyKeyFx(KeyboardGeometry.nameOf(key, label), key.type == KeyType.CHARACTER)
            }
            // тени и свечение — снаружи кэшируемого слоя (иначе обрежутся по краю клавиши)
            .drawBehind {
                val st = style ?: return@drawBehind
                val m = min(size.width, size.height)
                var rest = if (settings.cornerRadiusUser) min(0.5f * m, capPx) else fr.first * m
                if (isChar && !settings.cornerRadiusUser) rest = min(rest, capPx)
                if (overridePx != null) rest = min(0.5f * m, overridePx)
                drawSkinKey(st, colors, drawP, rest, fr.second * m, skinCache, backdrop, SKIN_SHADOW, isDarkBg) { keyPosIn(holder, backdrop) }
            }
            // аппаратный RenderNode-слой (Auto, без тяжёлого Offscreen FBO на 40 клавишах каждый кадр)
            .then(if (style != null) Modifier.graphicsLayer() else Modifier)
            .drawBehind {
                val p = drawP
                val m = min(size.width, size.height)
                var rest = if (settings.cornerRadiusUser) min(0.5f * m, capPx) else fr.first * m
                if (isChar && !settings.cornerRadiusUser) rest = min(rest, capPx)
                if (overridePx != null) rest = min(0.5f * m, overridePx)
                val st = style
                if (st != null) {
                    drawSkinKey(st, colors, p, rest, fr.second * m, skinCache, backdrop, SKIN_BODY,
                        isDarkBg,
                        userOutline = borderColor.takeIf { border }, mergeStrength = if (merges) p else 0f
                    ) { keyPosIn(holder, backdrop) }
                } else {
                    val r = lerpF(rest, fr.second * m, p)
                    val cr = CornerRadius(r, r)
                    drawRoundRect(color = lerp(colors.bg, colors.activeBg, p), cornerRadius = cr)
                    if (border) drawRoundRect(color = borderColor, cornerRadius = cr, style = Stroke(1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
    ) { pressed, faceUpper ->
        val st = style
        val fg = pressedLabelColor(st, colors, pressed)
        val shiftActive = key.type == KeyType.SHIFT && shift != ShiftState.OFF
        val iconTint = if (pressed || shiftActive) fg else (st?.iconColor ?: fg)
        val iconScale = st?.iconScale ?: 1f
        val scale = st?.fontScale ?: 1f
        val custom = st?.label
        val dens = LocalDensity.current.density
        val themeCustomFont = LocalThemeCustomFont.current
        val keyFont = remember(st?.font, font, themeCustomFont) {
            st?.font?.let { resolveFontFamily(it, font, themeCustomFont) } ?: font
        }
        val hideGlow = pressed && st?.pressedText != null
        val textStyle = remember(st, dens, hideGlow, keyFont) {
            TextStyle(
                fontFamily = keyFont,
                fontStyle = if (st?.italic == true) FontStyle.Italic else null,
                letterSpacing = st?.letterSpacing?.sp ?: TextUnit.Unspecified,
                // жёсткая тень без размытия (Minecraft) или мягкое свечение (убираем при нажатии с контрастным pressedText)
                shadow = st?.textShadow?.takeIf { it.alpha > 0.01f }?.let { Shadow(it, Offset(1.6f * dens, 1.6f * dens), 0f) }
                    ?: st?.textGlow?.takeIf { it.alpha > 0.01f && !hideGlow }?.let { Shadow(it, Offset.Zero, 16f) }
            )
        }
        // «Толщина букв» из настроек действует во всех темах
        val w = weight
        // буквы из точек, как на точечной матрице: текст рисуется в слой и вырезается сеткой точек
        val labelFx = (if (st?.labelEffect == LabelEffect.DOTS) Modifier.dotMatrix() else Modifier)
            .then(if (!isolated && ModFx.labelActive) Modifier.modLabel(KeyboardGeometry.nameOf(key, label), key.type == KeyType.CHARACTER) else Modifier)
        when {
            custom != null && key.type != KeyType.CHARACTER -> Text(
                custom, color = fg, fontFamily = keyFont, fontWeight = w, fontSize = (16f * scale).sp, maxLines = 1,
                softWrap = false, style = textStyle, modifier = labelFx
            )
            key.type == KeyType.SHIFT -> if (shift == ShiftState.CAPS_LOCK) {
                SlotIcon("caps", iconTint, (22f * scale * iconScale).dp) { GlyphIcon(Glyph.CAPS, iconTint, (22f * scale * iconScale).dp) }
            } else if (shift != ShiftState.OFF && LocalSkin.current?.iconStyle == "lucide" && IconStore.get("shift") == null) {
                LucideIcon("shift_on", iconTint, (22f * scale * iconScale).dp)
            } else SlotIcon("shift", iconTint, (22f * scale * iconScale).dp) { GlyphIcon(Glyph.SHIFT, iconTint, (22f * scale * iconScale).dp) }
            key.type == KeyType.BACKSPACE -> SlotIcon("backspace", iconTint, (22f * scale * iconScale).dp) { GlyphIcon(Glyph.BACKSPACE, iconTint, (22f * scale * iconScale).dp) }
            key.type == KeyType.GLOBE -> SlotIcon("globe", iconTint, (24f * scale * iconScale).dp) { GlyphIcon(Glyph.GLOBE, iconTint, (24f * scale * iconScale).dp) }
            key.type == KeyType.STICKERS -> SlotIcon("emoji_key", iconTint, (26f * scale * iconScale).dp) { GlyphIcon(Glyph.EMOJI, iconTint, (26f * scale * iconScale).dp) }
            key.type == KeyType.ENTER -> when (enterAction) {
                EditorInfo.IME_ACTION_SEARCH -> SlotIcon("search", iconTint, (26f * scale * iconScale).dp) { Icon(Icons.Rounded.Search, null, tint = iconTint, modifier = Modifier.size((26f * scale * iconScale).dp)) }
                EditorInfo.IME_ACTION_SEND -> SlotIcon("send", iconTint, (24f * scale * iconScale).dp) { Icon(Icons.AutoMirrored.Rounded.Send, null, tint = iconTint, modifier = Modifier.size((24f * scale * iconScale).dp)) }
                EditorInfo.IME_ACTION_DONE -> SlotIcon("done", iconTint, (28f * scale * iconScale).dp) { Icon(Icons.Rounded.Check, null, tint = iconTint, modifier = Modifier.size((28f * scale * iconScale).dp)) }
                ENTER_NEWLINE -> SlotIcon("enter", iconTint, (24f * scale * iconScale).dp) { GlyphIcon(Glyph.RETURN, iconTint, (24f * scale * iconScale).dp) }
                else -> SlotIcon("go", iconTint, (24f * scale * iconScale).dp) { GlyphIcon(Glyph.ARROW, iconTint, (24f * scale * iconScale).dp) }
            }
            key.label == Languages.PERSIAN_HALF_SPACE_LABEL && key.output == Languages.ZERO_WIDTH_NON_JOINER.toString() -> Text(
                "نیم\nفاصله", color = fg, fontSize = (12f * scale).sp, lineHeight = (13f * scale).sp,
                fontWeight = w, fontFamily = keyFont, textAlign = TextAlign.Center, maxLines = 2, style = textStyle, modifier = labelFx
            )
            key.type == KeyType.SPACE && key.label == KeyboardLayouts.NUMBER_PAD_SPACE_LABEL -> Icon(
                Icons.Rounded.SpaceBar, tr("Пробел"), tint = iconTint, modifier = Modifier.size((26f * scale * iconScale).dp)
            )
            key.type == KeyType.SPACE -> Text(
                label, color = fg.copy(alpha = 0.72f), fontSize = (13f * scale).sp, fontWeight = w,
                fontFamily = keyFont, maxLines = 1, style = textStyle, modifier = labelFx
            )
            key.type == KeyType.SPACER -> Unit
            else -> {
                val shownChar = if (isChar) key.shownLabel(faceUpper) else label
                val rawText = if (custom != null && !faceUpper) custom else if (custom != null) custom.uppercase() else shownChar
                val displayText = if (key.type == KeyType.CHARACTER) {
                    when (st?.textTransform) {
                        "upper" -> rawText.uppercase()
                        "lower" -> rawText.lowercase()
                        else -> rawText
                    }
                } else rawText
                val labelSize = when {
                    key.type == KeyType.MODE_SYMBOLS || key.type == KeyType.SYMBOLS_PAGE -> (15f * scale).sp
                    // цифры верхнего ряда — того же размера, что буквы: раньше были заметно мельче,
                    // а «Размер букв» масштабировал их от другого основания
                    else -> ((settings.keyHeightDp * 0.4f).coerceIn(14f, 25f) * settings.keyLabelScale * scale).sp
                }
                val cjkPunct = isCjkPunct(displayText)
                val cjkShiftX = if (cjkPunct) {
                    val px = with(LocalDensity.current) { labelSize.toPx() }
                    remember(displayText, px, w) { cjkPunctCenterOffsetPx(displayText, px, w >= FontWeight.SemiBold) }
                } else 0f
                val labelStyle = if (cjkPunct) remember(textStyle) { textStyle.copy(fontFeatureSettings = "palt") } else textStyle
                Text(
                    text = displayText,
                    color = fg,
                    fontFamily = keyFont,
                    fontWeight = w,
                    fontSize = labelSize,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                    style = labelStyle,
                    modifier = if (cjkShiftX != 0f) labelFx.graphicsLayer { translationX = cjkShiftX } else labelFx
                )
            }
        }
        val upHint = if (hintAllowed) (if (faceUpper) hintsPair?.second else hintsPair?.first) else null
        val hint = if (upHint != null && !(numberRow && upHint.length == 1 && upHint[0].isDigit())) upHint else null
        if (hint != null) {
            // у скруглённой клавиши угол «съедает» подсказку: отступ растёт вместе со скруглением,
            // иначе «@» у правого верхнего края вылезает за плашку
            val hintPad = 2.dp + (settings.cornerRadiusDp * 0.25f).dp
            val hintColor = st?.hintColor ?: fg.copy(alpha = if (st?.material == SkinMaterial.GLASS) 0.78f else 0.55f)
            val hintSize = (9f * (st?.hintScale ?: 1f)).sp
            val hintCjkPunct = isCjkPunct(hint)
            val hintShiftX = if (hintCjkPunct) {
                val px = with(LocalDensity.current) { hintSize.toPx() }
                remember(hint, px) { cjkPunctEndOffsetPx(hint, px, true) }
            } else 0f
            Text(
                hint,
                // в самом углу клавиши, как в Gboard: подальше от буквы, чтобы не сливался с ней
                modifier = Modifier.align(Alignment.TopEnd).padding(top = hintPad, end = hintPad)
                    .then(if (hintShiftX != 0f) Modifier.graphicsLayer { translationX = hintShiftX } else Modifier),
                color = hintColor,
                fontFamily = keyFont,
                fontWeight = FontWeight.Bold,
                fontSize = hintSize,
                lineHeight = hintSize,
                style = if (hintCjkPunct) TextStyle(fontFeatureSettings = "palt") else TextStyle.Default,
                maxLines = 1
            )
        }
    }
    }
}

private const val CJK_FULLWIDTH_PUNCT = "，。、；：！？"

private fun isCjkPunct(s: String): Boolean = s.length == 1 && s[0] in CJK_FULLWIDTH_PUNCT

/**
 * Полноширинная CJK-пунктуация («，», «。», «；», «：» и т.д.) в китайских шрифтах часто прижата
 * к левому краю квадрата 1em. Измеряем реальные границы глифа (с учётом OpenType palt)
 * и сдвигаем видимую часть точно в центр клавиши.
 */
private fun cjkPunctCenterOffsetPx(text: String, fontSizePx: Float, bold: Boolean): Float {
    if (!isCjkPunct(text) || fontSizePx <= 0f) return 0f
    val paint = android.graphics.Paint().apply {
        textSize = fontSizePx
        isFakeBoldText = bold
        fontFeatureSettings = "palt"
    }
    val adv = paint.measureText(text)
    val bounds = android.graphics.Rect()
    paint.getTextBounds(text, 0, text.length, bounds)
    if (bounds.isEmpty || adv <= 0f) return 0f
    return adv * 0.5f - (bounds.left + bounds.right) * 0.5f
}

/** Компенсация пустого правого поля у CJK-пунктуации для угловой подсказки в правом верхнем углу. */
private fun cjkPunctEndOffsetPx(text: String, fontSizePx: Float, bold: Boolean): Float {
    if (!isCjkPunct(text) || fontSizePx <= 0f) return 0f
    val paint = android.graphics.Paint().apply {
        textSize = fontSizePx
        isFakeBoldText = bold
        fontFeatureSettings = "palt"
    }
    val adv = paint.measureText(text)
    val bounds = android.graphics.Rect()
    paint.getTextBounds(text, 0, text.length, bounds)
    if (bounds.isEmpty || adv <= 0f) return 0f
    return (adv - bounds.right).coerceAtLeast(0f)
}

// Состояние нажатия и регистра читается только в этой части композиции. Смена цвета подписи
// или переключение Shift не пересобирают обработчики жестов и модификаторы 33 клавиш.
@Composable
private fun KeyFace(
    pressedState: State<Boolean>,
    upperState: State<Boolean>?,
    modifier: Modifier,
    content: @Composable BoxScope.(Boolean, Boolean) -> Unit
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        content(pressedState.value, upperState?.value == true)
    }
}

/**
 * Цвет подписи клавиши. Нажатая клавиша темы со своим фоном нажатия сохраняет свой цвет текста: раньше подпись
 * перекрашивалась в «текст на акценте» (обычно белый), а фон нажатия у многих тем светлый — буква на время
 * нажатия пропадала (Liquid Glass, Классика, Неоморфизм).
 */
internal fun pressedLabelColor(st: KeyStyle?, colors: KeyColors, pressed: Boolean): Color = when {
    !pressed -> st?.text ?: colors.fg
    st == null -> colors.activeFg
    st.pressedText != null -> st.pressedText
    // фон нажатия задан темой — текст прежний; у контура и «без фона» подсветка полупрозрачная — тоже прежний;
    // иначе клавиша заливается акцентом, текст под него
    st.pressedFill != null || st.material == SkinMaterial.OUTLINE || st.material == SkinMaterial.NONE -> st.text ?: colors.fg
    else -> colors.activeFg
}

/** Подпись из точек: содержимое рисуется в отдельный слой и остаётся только там, где точки сетки. */
internal fun Modifier.dotMatrix(cell: Dp = 2.3.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(PatternTiles.dotMask(cell.toPx()), blendMode = BlendMode.DstIn)
    }

/** Слой всплывающих «печенек»: один Canvas, без shadow/border, не перехватывает касания. */
@Composable
internal fun BoxScope.PopupLayer(
    popup: PopupController,
    palette: KeyPalette,
    font: FontFamily,
    spec: WavySpec,
    animStyle: String = "POP",
    speed: Float = 1f,
    popupStyle: String = "SHAPE",
    popupBackdrop: GraphicsLayer? = null
) {
    // один измеритель текста на все подсказки: не создаётся заново на каждое нажатие
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val studioBounds = LocalStudioBounds.current
    val s = popup.state
    if (s == null) {
        if (studioBounds != null) {
            SideEffect {
                if (studioBounds.popupRect != null) studioBounds.popupRect = null
            }
        }
        return
    }
    if (studioBounds != null) {
        DisposableEffect(studioBounds) {
            onDispose { studioBounds.popupRect = null }
        }
    }
    key(s.owner) { PopupBubbles(s, palette, font, spec, animStyle, speed, measurer, popupStyle, popupBackdrop) }
}

@Composable
internal fun BoxScope.PopupBubbles(
    s: PopupState, palette: KeyPalette, font: FontFamily, spec: WavySpec, animStyle: String = "POP", speed: Float = 1f,
    measurer: TextMeasurer = rememberTextMeasurer(),
    popupStyle: String = "SHAPE",
    popupBackdrop: GraphicsLayer? = null
) {
    val skinPopup = LocalSkin.current?.popup
    val glass = skinPopup?.material == SkinMaterial.GLASS
    val neonPanel = skinPopup?.material == SkinMaterial.OUTLINE
    val neumorphPanel = skinPopup?.material == SkinMaterial.NEUMORPH
    val solidPanel = skinPopup?.material == SkinMaterial.SOLID
    val popupFill = skinPopup?.fill?.primary ?: if (glass) Color.White.copy(alpha = 0.25f) else palette.accentSoft
    val selFill = skinPopup?.pressedFill?.primary ?: palette.accent
    val baseText = skinPopup?.text ?: palette.onAccentSoft
    val selText = skinPopup?.pressedText ?: palette.onAccent
    val darkPopup = baseText.luminance() > 0.5f
    // The blurred app or keyboard underneath may have the opposite brightness.
    val baseFill = if (glass) popupFill.copy(alpha = max(popupFill.alpha, 0.82f)) else popupFill
    val useCustomShape = popupStyle == "SHAPE" && (
        spec.profile == ShapeProfile.SINE ||
            spec.profile == ShapeProfile.LOBES ||
            (spec.profile == ShapeProfile.FIXED && spec.preset in ExpressiveShapePreset.decorative)
    )
    // без волнистых форм всплывающая буква — скруглённый прямоугольник, как в M3
    val boxRadius = when {
        popupStyle == "BOX" -> 8f
        popupStyle == "PANEL" -> skinPopup?.radius ?: 14f
        popupStyle == "CIRCLE" -> null
        useCustomShape -> null
        skinPopup?.radius != null -> skinPopup.radius
        spec.profile == ShapeProfile.CIRCLE -> 16f
        // полукруг, стрелка и т.п. для буквы не годятся
        spec.profile == ShapeProfile.FIXED && spec.preset !in ExpressiveShapePreset.decorative -> 16f
        else -> null
    }
    val shapeSpec = if (popupStyle == "CIRCLE") WavySpec.Circle else spec
    // одна панель со всеми символами (Gboard, Liquid Glass, Неон, Неоморфизм, Nothing) вместо отдельной фигуры на каждый;
    // если выбрана выразительная форма кнопок в режиме SHAPE — показываем её на всплывающих фигурах
    val panel = popupStyle == "PANEL" || (popupStyle == "SHAPE" && !useCustomShape && (glass || neonPanel || neumorphPanel || solidPanel))
    val popupBorder = skinPopup?.border?.primary
    val popupBorderW = skinPopup?.borderWidth ?: 1.2f
    val popupGlow = skinPopup?.glow?.takeIf { it.alpha > 0.01f }
    val popupShadowCol = skinPopup?.shadowColor ?: if (darkPopup) Color(0xD912151B) else Color(0x99A5AEBE)
    val style = remember(font, glass, skinPopup?.fontWeight) {
        TextStyle(
            fontFamily = font,
            fontWeight = skinPopup?.fontWeight?.let { FontWeight(it) } ?: if (glass) FontWeight.Normal else FontWeight.ExtraBold,
            fontSize = 24.sp
        )
    }
    val items = if (s.expanded) s.variants else listOf(s.primary)
    val shortcutStyle = remember(style) { style.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold) }
    val layouts = remember(items, style, shortcutStyle) {
        items.map { token ->
            val text = popupDisplayLabel(token)
            val st = if (isShortcutToken(token)) shortcutStyle else style
            measurer.measure(AnnotatedString(text), style = st)
        }
    }
    val selPos by animateFloatAsState(
        if (s.expanded) s.selected.toFloat() else 0f,
        spring(dampingRatio = 0.7f, stiffness = 700f),
        label = "popupSel"
    )
    // появление: пружина, из точки, выезд снизу, проявление или сразу
    val appear = remember { Animatable(if (animStyle == "NONE") 1f else if (animStyle == "ZOOM") 0.1f else if (animStyle == "POP") 0.5f else 0f) }
    LaunchedEffect(Unit) {
        val k = speed * speed
        when (animStyle) {
            "NONE" -> Unit
            "ZOOM" -> appear.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 1300f * k))
            "SLIDE", "FADE" -> appear.animateTo(1f, spring(dampingRatio = 1f, stiffness = 1600f * k))
            else -> appear.animateTo(1f, spring(dampingRatio = 0.65f, stiffness = 1500f * k))
        }
    }
    val path = remember { Path() }
    val selPath = remember { Path() }
    val popupCache = remember { SkinKeyCache() }
    val selCache = remember { SkinKeyCache() }
    val backdrop = LocalBackdrop.current
    val studioBounds = LocalStudioBounds.current
    var popupBoxCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val densityObj = LocalDensity.current
    BoxWithConstraints(
        Modifier.matchParentSize()
            .then(if (studioBounds != null) Modifier.onGloballyPositioned { popupBoxCoords = it } else Modifier)
            .graphicsLayer {
            when (animStyle) {
                "SLIDE" -> {
                    translationY = (1f - appear.value) * 14.dp.toPx()
                    alpha = appear.value.coerceIn(0f, 1f)
                }
                "FADE" -> alpha = appear.value.coerceIn(0f, 1f)
            }
        }
    ) {
        val layerW = constraints.maxWidth.toFloat()
        val dens = densityObj.density
        val n = layouts.size
        val (rowLeft, slot) = popupRow(n, s.anchorX, layerW, dens)
        val fit = (slot / (50f * dens)).coerceAtMost(1f)
        val baseR = 22f * dens * fit
        val selR = 29f * dens * fit
        val margin = 4f * dens
        val width = if (n == 1) selR * 2f else n * slot
        val left = if (n == 1) (s.anchorX - width / 2f).coerceIn(margin, max(margin, layerW - width - margin)) else rowLeft
        val baseCy = max(s.anchorTop - 4f * dens - selR, selR + margin)
        val panelH = if (glass) min(selR * 2f, 54f * dens) else selR * 2f
        val panelTop = baseCy - panelH / 2f
        val panelRr = ((boxRadius ?: 14f) * dens).coerceAtMost(panelH / 2f)

        if (studioBounds != null) {
            val localRect = if (panel && n > 1) {
                Rect(left, panelTop, left + width, panelTop + panelH)
            } else {
                Rect(left, baseCy - selR - 4f * dens, left + width, baseCy + selR)
            }
            val bc = backdrop?.coords
            val pc = popupBoxCoords
            val relOffset = if (bc != null && pc != null) bc.safePositionOf(pc) ?: Offset.Zero else Offset.Zero
            val mappedRect = localRect.translate(relOffset)
            SideEffect {
                if (studioBounds.popupRect != mappedRect) studioBounds.popupRect = mappedRect
            }
        }

        // Реальное размытие клавиш под стеклянной панелью при удержании:
        // снимаем записанный слой клавиатуры после кадра и размываем вырезанную область (работает на всех Android/GPU)
        var blurredBmp by remember(s.owner, s.expanded) { mutableStateOf<ImageBitmap?>(null) }
        val overWinBlur = backdrop?.overWindowBlur == true
        LaunchedEffect(glass, panel, n, s.expanded, left, panelTop, width, panelH, popupBackdrop, overWinBlur) {
            if (!glass || !panel || n <= 1 || !s.expanded || popupBackdrop == null || width <= 2f || panelH <= 2f) {
                blurredBmp = null
                return@LaunchedEffect
            }
            withFrameNanos { }
            if (popupBackdrop.size.width <= 0 || popupBackdrop.size.height <= 0) withFrameNanos { }
            val full = runCatching { popupBackdrop.toImageBitmap() }.getOrNull() ?: return@LaunchedEffect
            val rect = Rect(left, panelTop, left + width, panelTop + panelH)
            val bgFill = if (overWinBlur) null else palette.background
            blurredBmp = withContext(Dispatchers.Default) {
                blurPopupRegion(full, rect, 14f, dens, bgFill)
            }
        }

        Canvas(Modifier.matchParentSize()) {
            val ring = 2.5.dp.toPx()
            val emph = { i: Int -> if (n == 1) 1f else (1f - abs(i - selPos)).coerceIn(0f, 1f) }
            val sc = if (animStyle == "SLIDE" || animStyle == "FADE") 1f else appear.value
            if (panel && n > 1) {
                val panelRect = Rect(left, panelTop, left + width, panelTop + panelH)
                path.reset()
                path.addRoundRect(RoundRect(panelRect, CornerRadius(panelRr, panelRr)))
                if (neumorphPanel) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val lightCol = if (darkPopup) Color(0x884A5366) else Color(0xE8FFFFFF)
                        drawIntoCanvas { cv ->
                            val nc = cv.nativeCanvas
                            val ap = path.asAndroidPath()
                            nc.save()
                            nc.clipOutPath(ap)
                            popupCache.paint.style = AndroidPaint.Style.FILL
                            popupCache.paint.shader = null
                            popupCache.paint.color = AndroidColor.BLACK
                            popupCache.paint.setShadowLayer(10.dp.toPx(), 4.dp.toPx(), 5.dp.toPx(), popupShadowCol.toArgb())
                            nc.drawPath(ap, popupCache.paint)
                            popupCache.paint.setShadowLayer(8.dp.toPx(), -3.dp.toPx(), -3.dp.toPx(), lightCol.toArgb())
                            nc.drawPath(ap, popupCache.paint)
                            popupCache.paint.clearShadowLayer()
                            nc.restore()
                        }
                    }
                    drawPath(path, baseFill)
                    clipPath(path) {
                        drawPath(
                            path,
                            Brush.linearGradient(
                                0f to (if (darkPopup) Color(0xFF5C667B).copy(alpha = 0.36f) else Color.White.copy(alpha = 0.85f)),
                                0.5f to Color.Transparent,
                                1f to (if (darkPopup) Color(0xFF0E1117).copy(alpha = 0.45f) else Color(0xFF9EA8B8).copy(alpha = 0.35f)),
                                start = panelRect.topLeft, end = panelRect.bottomRight
                            ),
                            style = Stroke(1.5.dp.toPx())
                        )
                    }
                } else if (neonPanel) {
                    if (popupGlow != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        drawIntoCanvas { cv ->
                            val nc = cv.nativeCanvas
                            val ap = path.asAndroidPath()
                            nc.save()
                            nc.clipOutPath(ap)
                            popupCache.paint.style = AndroidPaint.Style.FILL
                            popupCache.paint.shader = null
                            popupCache.paint.color = AndroidColor.BLACK
                            popupCache.paint.setShadowLayer(12.dp.toPx(), 0f, 0f, popupGlow.toArgb())
                            nc.drawPath(ap, popupCache.paint)
                            popupCache.paint.clearShadowLayer()
                            nc.restore()
                        }
                    }
                    drawPath(path, baseFill)
                    if (popupBorder != null && popupBorderW > 0.001f) drawPath(path, popupBorder, style = Stroke(popupBorderW.dp.toPx()))
                } else if (solidPanel) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        drawIntoCanvas { cv ->
                            val nc = cv.nativeCanvas
                            val ap = path.asAndroidPath()
                            nc.save()
                            nc.clipOutPath(ap)
                            popupCache.paint.style = AndroidPaint.Style.FILL
                            popupCache.paint.shader = null
                            popupCache.paint.color = AndroidColor.BLACK
                            popupCache.paint.setShadowLayer(
                                8.dp.toPx(), 0f, 3.dp.toPx(),
                                Color.Black.copy(alpha = if (darkPopup) 0.55f else 0.16f).toArgb()
                            )
                            nc.drawPath(ap, popupCache.paint)
                            popupCache.paint.clearShadowLayer()
                            nc.restore()
                        }
                    }
                    drawPath(path, baseFill)
                    if (popupBorder != null && popupBorderW > 0.001f) drawPath(path, popupBorder, style = Stroke(popupBorderW.dp.toPx()))
                } else if (!glass) {
                    drawPath(path, palette.background, style = Stroke(ring * 2f))
                    translate(top = 1.5.dp.toPx()) { drawPath(path, Color.Black.copy(alpha = 0.18f)) }
                    drawPath(path, baseFill)
                    if (popupBorder != null && popupBorderW > 0.001f) drawPath(path, popupBorder, style = Stroke(popupBorderW.dp.toPx()))
                } else {
                    // мягкая тень под стеклянной капсулой
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        drawIntoCanvas { cv ->
                            val nc = cv.nativeCanvas
                            val ap = path.asAndroidPath()
                            nc.save()
                            nc.clipOutPath(ap)
                            popupCache.paint.style = AndroidPaint.Style.FILL
                            popupCache.paint.shader = null
                            popupCache.paint.color = AndroidColor.BLACK
                            popupCache.paint.setShadowLayer(
                                10.dp.toPx(), 0f, 3.dp.toPx(),
                                Color.Black.copy(alpha = if (darkPopup) 0.36f else 0.12f).toArgb()
                            )
                            nc.drawPath(ap, popupCache.paint)
                            popupCache.paint.clearShadowLayer()
                            nc.restore()
                        }
                    }
                    blurredBmp?.let { bmp ->
                        clipPath(path) {
                            drawImage(
                                bmp,
                                dstOffset = IntOffset(left.roundToInt(), panelTop.roundToInt()),
                                dstSize = IntSize(width.roundToInt().coerceAtLeast(1), panelH.roundToInt().coerceAtLeast(1)),
                                filterQuality = FilterQuality.Medium
                            )
                        }
                    }
                    drawPath(path, baseFill)
                    drawGlassInnerTopShadow(popupCache, panelRect, panelRr, 0.55f, darkPopup, path)
                    drawGlassRim(popupCache, panelRect, 0.35f, darkPopup, path)
                }
                // выбранная ячейка — матовая капсула, плавно переезжающая за пальцем
                val inset = if (neonPanel || neumorphPanel || solidPanel) 4.dp.toPx() else 3.dp.toPx()
                val sx = left + slot * selPos
                val selRect = Rect(sx + inset, panelTop + inset, sx + slot - inset, panelTop + panelH - inset)
                val selRr = (panelRr - inset).coerceAtLeast(4.dp.toPx())
                selPath.reset()
                selPath.addRoundRect(RoundRect(selRect, CornerRadius(selRr, selRr)))
                drawPath(selPath, selFill)
                if (neonPanel && popupBorder != null) {
                    drawPath(selPath, popupBorder.copy(alpha = 0.9f), style = Stroke(1.dp.toPx()))
                } else if (glass) {
                    drawGlassInnerTopShadow(selCache, selRect, selRr, 0.55f, darkPopup, selPath)
                    drawGlassRim(selCache, selRect, 0.3f, darkPopup, selPath)
                }
                for (i in 0 until n) {
                    val e = emph(i)
                    val cx = left + slot * (i + 0.5f)
                    val lay = layouts[i]
                    val maxW = (slot - 6.dp.toPx()).coerceAtLeast(1f)
                    val scText = min((fit * 0.85f).coerceAtMost(1f), maxW / lay.size.width.coerceAtLeast(1).toFloat())
                    scale(scale = scText, pivot = Offset(cx, baseCy)) {
                        drawText(lay, color = lerp(baseText, selText, e), topLeft = Offset(cx - lay.size.width / 2f, baseCy - lay.size.height / 2f))
                    }
                }
                return@Canvas
            }
            for (i in (0 until n).sortedBy { emph(it) }) {
                val e = emph(i)
                val r = lerpF(baseR, selR, e) * sc
                val cx = if (n == 1) left + width / 2f else left + slot * (i + 0.5f)
                val cy = baseCy - e * 4.dp.toPx()
                val pillRect = Rect(cx - r * 0.78f, cy - r * 0.92f, cx + r * 0.78f, cy + r * 0.92f)
                val pillRr = min((boxRadius ?: 14f).dp.toPx(), pillRect.width / 2f)
                if (boxRadius != null) {
                    path.reset()
                    path.addRoundRect(RoundRect(pillRect, CornerRadius(pillRr, pillRr)))
                } else buildWavyPath(shapeSpec, cx, cy, r, path)
                if (neumorphPanel) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val lightCol = if (darkPopup) Color(0x884A5366) else Color(0xE8FFFFFF)
                        drawIntoCanvas { cv ->
                            val nc = cv.nativeCanvas
                            val ap = path.asAndroidPath()
                            nc.save()
                            nc.clipOutPath(ap)
                            popupCache.paint.style = AndroidPaint.Style.FILL
                            popupCache.paint.shader = null
                            popupCache.paint.color = AndroidColor.BLACK
                            popupCache.paint.setShadowLayer(8.dp.toPx(), 3.dp.toPx(), 4.dp.toPx(), popupShadowCol.toArgb())
                            nc.drawPath(ap, popupCache.paint)
                            popupCache.paint.setShadowLayer(7.dp.toPx(), -2.5.dp.toPx(), -2.5.dp.toPx(), lightCol.toArgb())
                            nc.drawPath(ap, popupCache.paint)
                            popupCache.paint.clearShadowLayer()
                            nc.restore()
                        }
                    }
                    drawPath(path, baseFill)
                    clipPath(path) {
                        drawPath(
                            path,
                            Brush.linearGradient(
                                0f to (if (darkPopup) Color(0xFF5C667B).copy(alpha = 0.36f) else Color.White.copy(alpha = 0.85f)),
                                0.5f to Color.Transparent,
                                1f to (if (darkPopup) Color(0xFF0E1117).copy(alpha = 0.45f) else Color(0xFF9EA8B8).copy(alpha = 0.35f)),
                                start = pillRect.topLeft, end = pillRect.bottomRight
                            ),
                            style = Stroke(1.4.dp.toPx())
                        )
                    }
                } else if (neonPanel) {
                    if (popupGlow != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        drawIntoCanvas { cv ->
                            val nc = cv.nativeCanvas
                            val ap = path.asAndroidPath()
                            nc.save()
                            nc.clipOutPath(ap)
                            popupCache.paint.style = AndroidPaint.Style.FILL
                            popupCache.paint.shader = null
                            popupCache.paint.color = AndroidColor.BLACK
                            popupCache.paint.setShadowLayer(12.dp.toPx(), 0f, 0f, popupGlow.toArgb())
                            nc.drawPath(ap, popupCache.paint)
                            popupCache.paint.clearShadowLayer()
                            nc.restore()
                        }
                    }
                    drawPath(path, lerp(baseFill, selFill, e))
                    if (popupBorder != null) drawPath(path, popupBorder, style = Stroke(popupBorderW.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                } else if (solidPanel) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        drawIntoCanvas { cv ->
                            val nc = cv.nativeCanvas
                            val ap = path.asAndroidPath()
                            nc.save()
                            nc.clipOutPath(ap)
                            popupCache.paint.style = AndroidPaint.Style.FILL
                            popupCache.paint.shader = null
                            popupCache.paint.color = AndroidColor.BLACK
                            popupCache.paint.setShadowLayer(
                                7.dp.toPx(), 0f, 2.5.dp.toPx(),
                                Color.Black.copy(alpha = if (darkPopup) 0.55f else 0.16f).toArgb()
                            )
                            nc.drawPath(ap, popupCache.paint)
                            popupCache.paint.clearShadowLayer()
                            nc.restore()
                        }
                    }
                    drawPath(path, baseFill)
                    if (popupBorder != null) drawPath(path, popupBorder, style = Stroke(popupBorderW.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                } else if (!glass) {
                    drawPath(path, palette.background, style = Stroke(ring * 2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    if (boxRadius != null) {
                        // мягкая тень под прямоугольной подсказкой
                        translate(top = 1.5.dp.toPx()) { drawPath(path, Color.Black.copy(alpha = 0.18f)) }
                    }
                    drawPath(path, lerp(baseFill, selFill, e))
                    if (popupBorder != null) drawPath(path, popupBorder, style = Stroke(popupBorderW.dp.toPx()))
                } else {
                    drawPath(path, lerp(baseFill, selFill, e))
                    drawGlassInnerTopShadow(popupCache, pillRect, pillRr, 0.55f, darkPopup, path)
                    drawGlassRim(popupCache, pillRect, 0.30f, darkPopup, path)
                }
                val lay = layouts[i]
                val maxW = (r * 1.45f).coerceAtLeast(1f)
                val scText = min(r / selR, maxW / lay.size.width.coerceAtLeast(1).toFloat())
                scale(scale = scText, pivot = Offset(cx, cy)) {
                    drawText(
                        lay,
                        color = if ((neumorphPanel || solidPanel) && n == 1) baseText else lerp(baseText, selText, e),
                        topLeft = Offset(cx - lay.size.width / 2f, cy - lay.size.height / 2f)
                    )
                }
            }
        }
    }
}

/** Режим пробела «свайп — язык, удержание — курсор»: сколько палец должен простоять, чтобы двигать курсор. */
private const val BOTH_HOLD_MS = 250L
private const val TRACKPAD_HOLD_MS = 250L
