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
import android.graphics.RuntimeShader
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
import kotlinx.coroutines.flow.collectLatest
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
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// ============================================================================
// ВЕРХНЯЯ СТРОКА: ПОДСКАЗКИ, АВТОЗАПОЛНЕНИЕ, ПАНЕЛЬ ИНСТРУМЕНТОВ
// ============================================================================

/** Что сейчас в строке над клавиатурой. */
internal enum class HeaderMode { AI_STATUS, VOICE_LIGHT, OTP, TOOLS, CANDIDATES, INLINE, OFFER, CALCULATION, SUGGESTIONS }

internal fun shouldShowHeaderBar(
    state: KeyboardState,
    settings: KeyboardSettings,
    hasToolbarItems: Boolean,
    voice: VoiceInput? = null
): Boolean {
    val panel = state.panel
    if (panel == ActivePanel.AI_WRITE || panel == ActivePanel.AI_GENERATE) return false
    if (state.aiBusy || state.voiceCleaning) return true
    if (voice != null && voice.isInlineActive) return true
    if (panel != ActivePanel.KEYBOARD) return true
    val hasOtpOffer = settings.oneTapOtp && OtpDetector.active() != null
    if (hasOtpOffer) return true
    if (!settings.showHeader && !state.toolbarOpen) return false
    if (hasToolbarItems) return true
    val hasCandidates = state.candidates.isNotEmpty()
    val hasInline = state.inlineSuggestions.isNotEmpty()
    val effectiveIncognito = settings.incognito || state.autoIncognito
    val hasClipOffer = state.clipOffer != null && !effectiveIncognito &&
        (state.clipOfferSecret || (settings.clipboardHistory && !state.passwordField))
    val hasCalc = settings.inlineCalculator && state.calculation != null
    val hasSuggestions = settings.showSuggestions && state.suggestions.any { !it.isEmpty }
    return hasCandidates || hasInline || hasClipOffer || hasCalc || hasSuggestions
}

@Composable
internal fun HeaderBar(
    state: KeyboardState,
    actions: KeyboardActions,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    spec: WavySpec,
    voice: VoiceInput? = null
) {
    val panel = state.panel
    val hasToolbarItems = rememberHasToolbarItems(settings)
    val candidates = state.candidates
    val showCandidates = candidates.isNotEmpty() && panel == ActivePanel.KEYBOARD && !state.toolbarOpen
    // пароли и логины от службы автозаполнения — пока ничего не набрано; потом уступают подсказкам слов
    val inline = state.inlineSuggestions.takeIf {
        it.isNotEmpty() && panel == ActivePanel.KEYBOARD && !state.toolbarOpen && !showCandidates &&
            state.suggestions.none { c -> !c.isEmpty && !c.isUndo && c.isKeepExact && c.isPrimary }
    }
    val effectiveIncognito = settings.incognito || state.autoIncognito
    val otpOffer = if (panel == ActivePanel.KEYBOARD && settings.oneTapOtp && !state.toolbarOpen && !showCandidates) OtpDetector.active() else null
    val visibleOffer = state.clipOffer.takeIf {
        panel == ActivePanel.KEYBOARD && !effectiveIncognito &&
            (state.clipOfferSecret || settings.clipboardHistory && !state.passwordField)
    }
    val compactOffer = visibleOffer != null && state.clipOfferCollapsed &&
        !state.clipOfferSecret && settings.clipboardCompactOffer in setOf("LEFT", "RIGHT") && !state.toolbarOpen
    val showCalculation = panel == ActivePanel.KEYBOARD && !state.toolbarOpen &&
        settings.inlineCalculator && state.calculation != null
    val offer = visibleOffer.takeIf {
        !compactOffer &&
        (settings.clipboardOfferPosition == "SUGGESTIONS" || state.clipOfferSecret || it?.let(ClipImages::isImage) == true) &&
            inline == null && !state.toolbarOpen && !showCandidates && !showCalculation
    }
    if (visibleOffer != null && offer == null && !compactOffer && settings.clipboardOfferPosition != "SUGGESTIONS") {
        ClipOfferStrip(visibleOffer, actions, palette, font, secret = state.clipOfferSecret)
    }
    // пустое поле — меню функций вместо подсказок (только если есть видимые кнопки на панели)
    // в переводчике — подсказки для набираемого там слова
    val translating = panel == ActivePanel.TRANSLATE && settings.showSuggestions
    val tools = hasToolbarItems && !showCandidates && otpOffer == null && offer == null && inline == null &&
        (state.toolbarOpen || (!translating && (panel != ActivePanel.KEYBOARD || !settings.showSuggestions || (state.fieldEmpty && !state.toolsDismissed && !settings.pinnedTools))))
    val headerH = (if (settings.landscape) settings.headerHeightDp - 8f else settings.headerHeightDp).dp
    val button = (headerH - 6.dp).coerceAtLeast(32.dp)
    val gapV = if (settings.landscape) 4.dp else 8.dp
    // симметричный отступ: расстояние от боковых краёв клавиатуры до кнопок меню и микрофона
    // равно расстоянию от верхнего края и до первого ряда клавиш во всех темах
    val extraH = (gapV + (headerH - button) / 2 - settings.sidePaddingDp.dp).coerceAtLeast(0.dp)
    val skinButtons = LocalSkin.current?.buttons
    val btnFg = skinButtons?.let { it.text ?: palette.onFunc } ?: palette.onAccent
    val headerButton: @Composable (() -> Unit, (() -> Unit)?, @Composable BoxScope.() -> Unit) -> Unit = { onClick, onLong, content ->
        if (skinButtons != null) SkinButton(skinButtons, palette, button, onClick, onLong, spec = spec, showBorder = settings.showKeyBorders, content = content)
        else CookieButton(spec, palette.accent, button, onClick, onLong, outlineColor = palette.outline.takeIf { settings.showKeyBorders }, content = content)
    }
    val context = LocalContext.current
    val isolated = LocalKeyboardIsolated.current
    val studioBounds = LocalStudioBounds.current
    if (studioBounds != null) {
        DisposableEffect(studioBounds) {
            onDispose {
                studioBounds.leftButton.coords = null
                studioBounds.rightButton.coords = null
                studioBounds.chips.coords = null
            }
        }
    }
    val curDoneCount = state.aiDone + state.voiceCleanDone
    var aiDoneFlash by remember { mutableStateOf(false) }
    var seenDone by remember { mutableIntStateOf(curDoneCount) }
    LaunchedEffect(curDoneCount) {
        if (curDoneCount <= seenDone) return@LaunchedEffect
        seenDone = curDoneCount
        aiDoneFlash = true
        delay(1500L)
        aiDoneFlash = false
    }
    // Синхронное чтение прямо в композиции: НИ ОДНОГО пустого кадра между aiBusy/voiceCleaning=false и aiDoneFlash=true!
    // Капсула, волна и Кумо остаются на месте и плавно перетекают в «Готово» без перерождения!
    val aiDoneVisible = aiDoneFlash || curDoneCount > seenDone
    val inlineError = voice?.inlineError.orEmpty()
    LaunchedEffect(inlineError) {
        if (inlineError.isNotEmpty()) {
            delay(2200L)
            voice?.clearInlineError()
        }
    }
    val cloudQuotaOk = settings.aiProvider != "CLOUD" || ExpressiveCloud.hasTextQuota()
    val idleDelayMs = (settings.idleAiDelaySec.roundToInt().coerceIn(1, 15)) * 1000L
    LaunchedEffect(
        settings.idleAiSuggestion,
        settings.idleAiDelaySec,
        state.lastTypingAt,
        panel,
        state.passwordField,
        state.fieldEmpty,
        state.windowVisible,
        isolated
    ) {
        if (isolated || !settings.idleAiSuggestion || panel != ActivePanel.KEYBOARD ||
            state.passwordField || state.fieldEmpty || !state.windowVisible || state.lastTypingAt == 0L
        ) {
            state.idleAiVisible = false
            return@LaunchedEffect
        }
        state.idleAiVisible = false
        delay(idleDelayMs)
        if (settings.idleAiSuggestion && panel == ActivePanel.KEYBOARD &&
            !state.passwordField && !state.fieldEmpty && state.windowVisible
        ) {
            state.idleAiVisible = true
        }
    }
    val aiVoiceEnabled = settings.whisperVoice || (settings.aiVoiceCleanup && cloudQuotaOk)
    val voiceRecording = voice != null && voice.listening && panel == ActivePanel.KEYBOARD
    val voiceRecognizing = voice != null && (voice.recognizing || voice.processing) && panel == ActivePanel.KEYBOARD
    val voicePermissionPrompt = voice != null && voice.permissionPrompt && panel == ActivePanel.KEYBOARD
    val voiceNeedsFallback = voice != null && voice.needsFallback && panel == ActivePanel.KEYBOARD
    val voiceInlineActive = voiceRecording || voiceRecognizing || voicePermissionPrompt || voiceNeedsFallback || inlineError.isNotEmpty()
    val aiStatusActive = state.aiBusy || state.voiceCleaning || aiDoneVisible || (voice != null && voice.whisperMode && voice.processing)
    val showAiHeader = aiStatusActive || (voiceInlineActive && aiVoiceEnabled)
    val showLightVoiceHeader = !showAiHeader && voiceInlineActive
    // «подсказкам вся ширина»: пока в строке есть слова, кнопки меню и микрофона уходят
    // При замене одних слов другими меняется только SuggestionStrip.
    val hasWords by remember(state) { derivedStateOf { state.suggestions.any { !it.isEmpty } } }
    val sideHidden = settings.suggestionsFullWidth && panel == ActivePanel.KEYBOARD && !tools && !showAiHeader && !showLightVoiceHeader &&
        !showCandidates && inline == null && offer == null && hasWords
    val showLeftButton = (panel != ActivePanel.KEYBOARD || (settings.toolsButton && hasToolbarItems)) && !sideHidden
    val showRightButton = settings.showMicButton && !sideHidden
    if (studioBounds != null) {
        SideEffect {
            if (!showLeftButton) studioBounds.leftButton.coords = null
            if (!showRightButton) studioBounds.rightButton.coords = null
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().height(headerH).padding(horizontal = if (sideHidden) 0.dp else extraH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (sideHidden) 0.dp else 4.dp)
    ) {
        // кнопку панели функций можно убрать; «назад» в панелях остаётся всегда;
        // во время записи ИИ-голоса кнопка слева аккуратно превращается в нативную отмену
        if (showLeftButton) {
            val leftCancelsVoice = voiceInlineActive && aiVoiceEnabled && panel == ActivePanel.KEYBOARD
            Box(if (studioBounds != null) Modifier.onGloballyPositioned { studioBounds.leftButton.coords = it } else Modifier) {
                headerButton(
                    { if (leftCancelsVoice) actions.cancelVoice() else actions.headerMenu() },
                    if (leftCancelsVoice) null else {
                        {
                            // удержание на клавиатуре: по настройке — панель функций строкой над подсказками или панель редактирования
                            if (panel == ActivePanel.KEYBOARD && !isolated) {
                                when (settings.toolsLongPress) {
                                    "EDIT_BAR" -> KeyboardPrefs.edit(context) { putBoolean("edit_bar", !settings.editBar) }
                                    "AI_FIX" -> actions.aiFix()
                                    else -> KeyboardPrefs.edit(context) { putBoolean("pinned_tools", !settings.pinnedTools) }
                                }
                            }
                        }
                    }
                ) {
                    when {
                        leftCancelsVoice -> Icon(Icons.Rounded.Close, contentDescription = tr("Отмена"), tint = btnFg, modifier = Modifier.size(21.dp))
                        panel != ActivePanel.KEYBOARD -> SlotIcon("back", btnFg, 22.dp) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = btnFg, modifier = Modifier.size(22.dp)) }
                        else -> SlotIcon("menu", btnFg, 22.dp) { GlyphIcon(Glyph.GRID, btnFg, 22.dp) }
                    }
                }
            }
        }
        if (compactOffer && settings.clipboardCompactOffer == "LEFT") CompactClipOffer(actions, palette, button)
        val hideOnSwipe = settings.swipeDownHide && panel == ActivePanel.KEYBOARD
        val cActionsHide by rememberUpdatedState(actions)
        Box(
            Modifier.weight(1f).fillMaxHeight()
                .then(if (studioBounds != null) Modifier.onGloballyPositioned { studioBounds.chips.coords = it } else Modifier)
                .then(
                if (!hideOnSwipe) Modifier else Modifier.pointerInput(Unit) {
                    // свайп вниз закрывает клавиатуру; события не забираем — подсказки и их прокрутка работают как раньше
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val threshold = 28.dp.toPx()
                        var fired = false
                        while (!fired) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            val dy = ch.position.y - down.position.y
                            val dx = kotlin.math.abs(ch.position.x - down.position.x)
                            if (dy > threshold && dy > dx * 1.5f) {
                                fired = true
                                cActionsHide.hideKeyboard()
                            } else if (dx > threshold * 1.5f) break
                        }
                    }
                }
            ),
            contentAlignment = Alignment.Center
        ) {
            val mode = when {
                showAiHeader -> HeaderMode.AI_STATUS
                showLightVoiceHeader -> HeaderMode.VOICE_LIGHT
                otpOffer != null -> HeaderMode.OTP
                showCalculation -> HeaderMode.CALCULATION
                tools -> HeaderMode.TOOLS
                showCandidates -> HeaderMode.CANDIDATES
                inline != null -> HeaderMode.INLINE
                offer != null -> HeaderMode.OFFER
                else -> HeaderMode.SUGGESTIONS
            }
            val showIdleAi = settings.idleAiSuggestion && state.idleAiVisible && mode == HeaderMode.SUGGESTIONS && !isolated
            // каждое состояние рисует только своё: раньше уходящая строка на время перехода показывала то же,
            // что и новая, — две копии поверх друг друга мелькали
            val content: @Composable (HeaderMode) -> Unit = { m ->
                when (m) {
                    HeaderMode.AI_STATUS -> AiHeaderStatusPill(
                        recording = voiceRecording && aiVoiceEnabled,
                        rms = if (voiceRecording) voice?.rms ?: 0f else 0f,
                        partialText = if (voiceRecording && voice?.whisperMode != true) voice?.partial.orEmpty() else "",
                        busy = state.aiBusy,
                        voiceCleaning = state.voiceCleaning || voiceRecognizing,
                        done = aiDoneVisible && !voiceRecording && !voiceRecognizing && !state.aiBusy && !state.voiceCleaning && inlineError.isEmpty() && !voicePermissionPrompt && !voiceNeedsFallback,
                        errorMessage = inlineError,
                        permissionPrompt = voicePermissionPrompt,
                        needsFallback = voiceNeedsFallback,
                        doneSeq = state.aiDone + state.voiceCleanDone,
                        statusLabel = if (voiceRecognizing && !state.voiceCleaning && voice?.whisperMode != true) tr("Распознаю…") else state.aiStatusLabel,
                        kumoStyle = KumoStyle.resolve(settings.kumoStyle, ExpressiveCloud.isCachedSupporter(context)),
                        palette = palette,
                        font = font,
                        onStopRecording = { actions.toggleVoice() },
                        onCancelRecording = { actions.cancelVoice() },
                        onRequestMic = { actions.requestMicPermission() },
                        onOpenFallback = { actions.openVoiceFallback() }
                    )
                    HeaderMode.VOICE_LIGHT -> LightweightVoiceBar(
                        recording = voiceRecording,
                        recognizing = voiceRecognizing,
                        rms = if (voiceRecording) voice?.rms ?: 0f else 0f,
                        partialText = voice?.partial.orEmpty(),
                        permissionPrompt = voicePermissionPrompt,
                        needsFallback = voiceNeedsFallback,
                        errorMessage = inlineError,
                        palette = palette,
                        font = font,
                        onStop = { actions.toggleVoice() },
                        onCancel = { actions.cancelVoice() },
                        onRequestMic = { actions.requestMicPermission() },
                        onOpenFallback = { actions.openVoiceFallback() }
                    )
                    HeaderMode.TOOLS -> ToolbarPill(state, actions, settings, palette)
                    HeaderMode.CANDIDATES -> CandidateStrip(candidates, actions, palette, font)
                    HeaderMode.INLINE -> inline?.let { InlineSuggestionStrip(it) }
                    HeaderMode.OTP -> otpOffer?.let { OtpOfferStrip(it, actions, palette, font) }
                    HeaderMode.OFFER -> offer?.let { ClipOfferStrip(it, actions, palette, font, secret = state.clipOfferSecret) }
                    HeaderMode.CALCULATION -> state.calculation?.let {
                        SuggestionStrip(listOf(SuggestionChipModel.EMPTY, it, SuggestionChipModel.EMPTY), actions, palette, font)
                    }
                    HeaderMode.SUGGESTIONS -> SuggestionStrip(state.suggestions, actions, palette, font)
                }
            }
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    if (settings.panelAnimations && mode != HeaderMode.INLINE) {
                        AnimatedContent(
                            targetState = mode,
                            transitionSpec = {
                                // окно только появилось — без анимации; иначе живой выразительный переход
                                if (state.instantUi) EnterTransition.None togetherWith ExitTransition.None
                                else {
                                    val sp = settings.panelAnimSpeed.coerceIn(0.5f, 2f)
                                    when {
                                        targetState == HeaderMode.AI_STATUS -> {
                                            // Выразительный мягкий вылет капсулы ИИ со стороны микрофона
                                            (fadeIn(tween((220f / sp).roundToInt(), easing = FastOutSlowInEasing)) +
                                                scaleIn(
                                                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f * sp * sp),
                                                    initialScale = 0.86f,
                                                    transformOrigin = TransformOrigin(1f, 0.5f)
                                                ) +
                                                slideInHorizontally(spring(dampingRatio = 0.82f, stiffness = 380f * sp * sp)) { it / 10 }) togetherWith
                                                (fadeOut(tween((170f / sp).roundToInt(), easing = FastOutSlowInEasing)) +
                                                    scaleOut(tween((170f / sp).roundToInt(), easing = FastOutSlowInEasing), targetScale = 0.96f))
                                        }
                                        initialState == HeaderMode.AI_STATUS -> {
                                            // Бархатный возврат в подсказки / панель функций после «Готово» или «Не расслышано»
                                            (fadeIn(tween((340f / sp).roundToInt(), easing = FastOutSlowInEasing)) +
                                                scaleIn(spring(dampingRatio = 0.88f, stiffness = 300f * sp * sp), initialScale = 0.96f)) togetherWith
                                                (fadeOut(tween((300f / sp).roundToInt(), easing = FastOutSlowInEasing)) +
                                                    scaleOut(
                                                        animationSpec = tween((320f / sp).roundToInt(), easing = FastOutSlowInEasing),
                                                        targetScale = 0.92f,
                                                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                                                    ))
                                        }
                                        targetState == HeaderMode.VOICE_LIGHT || initialState == HeaderMode.VOICE_LIGHT -> {
                                            // Облегчённый голосовой ввод без ИИ — чистый и быстрый переход без лишних эффектов
                                            fadeIn(tween((120f / sp).roundToInt())) togetherWith fadeOut(tween((90f / sp).roundToInt()))
                                        }
                                        else -> {
                                            (fadeIn(tween((140f / sp).roundToInt())) +
                                                scaleIn(spring(dampingRatio = 0.78f, stiffness = 560f * sp * sp), initialScale = 0.95f)) togetherWith
                                                fadeOut(tween((85f / sp).roundToInt()))
                                        }
                                    }
                                }
                            },
                            label = "headerSwap"
                        ) { m -> content(m) }
                    } else content(mode)
                }
                AnimatedVisibility(
                    visible = showIdleAi,
                    enter = slideInHorizontally(spring(dampingRatio = 0.78f, stiffness = 420f)) { it } +
                        fadeIn(tween(180)) + expandHorizontally(expandFrom = Alignment.End),
                    exit = slideOutHorizontally(tween(160)) { it } +
                        fadeOut(tween(140)) + shrinkHorizontally(shrinkTowards = Alignment.End)
                ) {
                    Surface(
                        onClick = { actions.togglePanel(ActivePanel.AI_WRITE) },
                        shape = CircleShape,
                        color = palette.accent,
                        contentColor = palette.onAccent,
                        modifier = Modifier.padding(start = 6.dp).size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.AutoFixHigh, tr("ИИ и правка"), tint = palette.onAccent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        if (compactOffer && settings.clipboardCompactOffer == "RIGHT") CompactClipOffer(actions, palette, button)
        if (showRightButton) {
            // правая кнопка: микрофон или другое действие из настроек («Кнопка справа»)
            val act = settings.micAction
            val onMic: () -> Unit = if (voiceRecording) {
                { actions.toggleVoice() }
            } else when (act) {
                "AI_FIX" -> { { actions.aiFix() } }
                "EMOJI" -> { { actions.togglePanel(ActivePanel.EMOJI) } }
                "CLIPBOARD" -> {
                    {
                        if (settings.clipboardQuickPaste && panel != ActivePanel.CLIPBOARD) actions.quickPasteClipboard()
                        else actions.togglePanel(ActivePanel.CLIPBOARD)
                    }
                }
                "TRANSLATE" -> { { actions.togglePanel(ActivePanel.TRANSLATE) } }
                "GIF" -> { { actions.togglePanel(ActivePanel.GIF) } }
                "UNDO" -> { { actions.editKey("undo") } }
                "HIDE" -> { { actions.hideKeyboard() } }
                "LANG" -> { { actions.switchLanguage() } }
                else -> { { actions.togglePanel(ActivePanel.VOICE) } }
            }
            // у буфера в режиме быстрой вставки удержание открывает историю буфера;
            // у других действий (кроме самого микрофона) удержание — обычный голосовой ввод, чтобы он не потерялся
            val onMicLong: (() -> Unit)? = when {
                voiceRecording -> null
                act == "VOICE" -> null
                act == "CLIPBOARD" && settings.clipboardQuickPaste -> { { actions.togglePanel(ActivePanel.CLIPBOARD) } }
                else -> { { actions.togglePanel(ActivePanel.VOICE) } }
            }
            val micIcon = when {
                voiceRecording -> Icons.Rounded.Stop
                act == "AI_FIX" -> Icons.Rounded.AutoFixHigh
                act == "EMOJI" -> Icons.Rounded.EmojiEmotions
                act == "CLIPBOARD" -> Icons.Rounded.ContentPaste
                act == "TRANSLATE" -> Icons.Rounded.Translate
                act == "GIF" -> Icons.Rounded.Gif
                act == "UNDO" -> Icons.AutoMirrored.Rounded.Undo
                act == "HIDE" -> Icons.Rounded.KeyboardHide
                act == "LANG" -> Icons.Rounded.Language
                else -> Icons.Outlined.Mic
            }
            val micPulseScale by animateFloatAsState(
                targetValue = if (voiceRecording && aiVoiceEnabled) 1f + ((voice?.rms ?: 0f) / 10f).coerceIn(0f, 1f) * 0.08f else 1f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
                label = "micPulseScale"
            )
            val mic: @Composable BoxScope.() -> Unit = {
                val slot = when {
                    voiceRecording -> ""
                    act == "VOICE" -> "mic"
                    act == "AI_FIX" -> "ai_fix"
                    act == "LANG" -> "globe"
                    act == "EMOJI" -> "emoji"
                    act == "CLIPBOARD" -> "clipboard"
                    act == "TRANSLATE" -> "translate"
                    act == "GIF" -> "gif"
                    act == "UNDO" -> "undo"
                    act == "HIDE" -> "hide"
                    else -> "mic"
                }
                if (voiceRecording) {
                    Icon(micIcon, null, tint = btnFg, modifier = Modifier.size(22.dp))
                } else if (act == "AI_FIX") {
                    KumoGlyphIcon(tint = btnFg, eyeColor = palette.accent, modifier = Modifier.size(22.dp))
                } else {
                    SlotIcon(slot, btnFg, 22.dp) { Icon(micIcon, null, tint = btnFg, modifier = Modifier.size(22.dp)) }
                }
            }
            Box(
                Modifier
                    .then(if (studioBounds != null) Modifier.onGloballyPositioned { studioBounds.rightButton.coords = it } else Modifier)
                    .graphicsLayer {
                        scaleX = micPulseScale
                        scaleY = micPulseScale
                    }
            ) {
                if (skinButtons != null) SkinButton(skinButtons, palette, button, onMic, onMicLong, spec = spec, showBorder = settings.showKeyBorders, content = mic)
                else CookieButton(spec, palette.accent, button, onMic, onMicLong, outlineColor = palette.outline.takeIf { settings.showKeyBorders }, content = mic)
            }
        }
    }
}

@Composable
private fun CompactClipOffer(actions: KeyboardActions, palette: KeyPalette, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(palette.accentSoft)
            .combinedClickable(onClick = { actions.pasteClipOffer() }, onLongClick = { actions.dismissClipOffer() }),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.ContentPaste, tr("Вставить из буфера"), tint = palette.onAccentSoft, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun SuggestionStrip(chips: List<SuggestionChipModel>, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val skin = LocalSkin.current
    if (skin?.plainChips == true) {
        val plainFg = skin.chips?.text ?: palette.onLetter
        PlainSuggestionStrip(
            chips, actions, plainFg, font,
            primaryFg = skin.chips?.pressedText ?: plainFg,
            showDivider = skin.chips?.borderWidth != 0f,
            textGlow = skin.chips?.textGlow?.takeIf { it.alpha > 0.01f }
        )
        return
    }
    val chipStyle = skin?.chips
    if (chipStyle?.material == SkinMaterial.NEUMORPH) {
        val plainFg = chipStyle.text ?: palette.onLetter
        Box(
            Modifier.fillMaxWidth().height(40.dp).chipBackground(chipStyle, palette.func, CircleShape).padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            PlainSuggestionStrip(
                chips, actions, plainFg, font,
                primaryFg = chipStyle.pressedText ?: palette.accent,
                showDivider = true
            )
        }
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until 3) {
            val chip = chips.getOrNull(i) ?: SuggestionChipModel.EMPTY
            val primary = i == 1
            val fg = chipStyle?.let { if (primary) it.pressedText ?: it.text else it.text } ?: if (primary) palette.onAccentSoft else palette.onFunc
            val interaction = remember { MutableInteractionSource() }
            val down by interaction.collectIsPressedAsState()
            val corner by animateDpAsState(if (down) 10.dp else 20.dp, spring(dampingRatio = 0.6f, stiffness = 800f), label = "chipCorner")
            val chipFill = chipStyle?.let { if (primary && it.pressedFill != null) it.copy(fill = it.pressedFill) else it }
            Box(
                modifier = Modifier
                    // длинное слово получает больше места, короткие соседи — меньше
                    .weight((if (primary) 1.15f else 1f) * chipWeight(chip))
                    .height(40.dp)
                    .chipBackground(chipFill, if (primary) palette.accentSoft else palette.func, RoundedCornerShape(corner))
                    .combinedClickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = !chip.isEmpty,
                        // долгое нажатие — забыть выученное слово
                        onLongClick = { if (!chip.isEmoji) actions.forgetSuggestion(chip.commitWord) }
                    ) { actions.pickSuggestion(chip) }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                FitText(
                    text = if (chip.isEmpty) "…" else chip.displayText,
                    color = if (chip.isEmpty) fg.copy(alpha = 0.5f) else fg,
                    font = font,
                    maxSize = if (chip.isEmoji) 21f else 15f,
                    weight = if (primary) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * Улучшение текста в стиле Material You: клавиши мягко притушены, в центре — тональная плашка
 * с морфящимся индикатором (как LoadingIndicator из Material 3 Expressive). Готово — индикатор
 * сменяется галочкой, плашка ненадолго задерживается и уходит.
 */
/**
 * Единая встроенная капсула ИИ и Whisper в верхней строке клавиатуры (4 состояния по макету):
 * 1) Запись аудио: во всю ширину шапки — живая волна голоса + компактная отмена + Kumo с нотой ♪ справа.
 * 2) Исправление/распознавание аудио: прижатая справа капсула — иконка волны со стрелками + «Исправляю аудио…» + Kumo.
 * 3) Исправление текста: прижатая справа капсула — иконка правки текста + «Исправляю текст…» + Kumo.
 * 4) Готово: компактная капсула справа — галочка ✓ + «Готово» + радующийся Kumo.
 * Автоматически подстраивает форму, материал, кромку, тени и палитру под любую тему
 * (Liquid Glass, Material 3/Monet, Nothing, Minecraft, Неон, Неоморфизм, Классика, One UI и авторские темы).
 */
private enum class AiPillKind { RECORDING, AUDIO_FIX, TEXT_FIX, DONE, ERROR, PERMISSION, FALLBACK }
private enum class AiPillSurfaceStyle { GLASS, MINECRAFT, NEON, NEUMORPH, NOTHING, EXPRESSIVE }

private fun speechVoiceNorm(rms: Float): Float {
    val norm = (rms / 10f).coerceIn(0f, 1f)
    if (norm <= 0.03f) return 0f
    val shifted = (norm - 0.03f) / 0.97f
    return (shifted * 0.62f + sqrt(shifted) * 0.38f).coerceIn(0f, 1f)
}

private fun detectAiPillStyle(skin: KeyboardSkin?): AiPillSurfaceStyle {
    if (skin == null) return AiPillSurfaceStyle.EXPRESSIVE
    val btnMat = skin.buttons?.material
    val chipMat = skin.chips?.material
    val keyStyle = skin.styles["letter"] ?: skin.styles["*"]
    val keyMat = keyStyle?.material
    return when {
        skin.usesGlass -> AiPillSurfaceStyle.GLASS
        btnMat == SkinMaterial.BEVEL || keyMat == SkinMaterial.BEVEL -> AiPillSurfaceStyle.MINECRAFT
        btnMat == SkinMaterial.OUTLINE || keyMat == SkinMaterial.OUTLINE || skin.chips?.textGlow != null -> AiPillSurfaceStyle.NEON
        chipMat == SkinMaterial.NEUMORPH || btnMat == SkinMaterial.NEUMORPH || keyMat == SkinMaterial.NEUMORPH -> AiPillSurfaceStyle.NEUMORPH
        skin.font.equals("nothing", ignoreCase = true) ||
            keyStyle?.borderStyle == BorderStyle.DOTS ||
            keyStyle?.labelEffect == LabelEffect.DOTS -> AiPillSurfaceStyle.NOTHING
        else -> AiPillSurfaceStyle.EXPRESSIVE
    }
}

/**
 * Облегчённая панель встроенного голосового ввода в шапке (когда ИИ выключен):
 * без Kumo, без свечения по краям и без лишних эффектов — только чистая запись,
 * минималистичный эквалайзер, живой текст и быстрая отмена.
 */
@Composable
internal fun LightweightVoiceBar(
    recording: Boolean,
    recognizing: Boolean,
    rms: Float,
    partialText: String,
    permissionPrompt: Boolean,
    needsFallback: Boolean,
    errorMessage: String,
    palette: KeyPalette,
    font: FontFamily?,
    onStop: () -> Unit,
    onCancel: () -> Unit,
    onRequestMic: () -> Unit,
    onOpenFallback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val surfaceStyle = detectAiPillStyle(skin)
    val square = surfaceStyle == AiPillSurfaceStyle.MINECRAFT
    val pillShape = if (square) RectangleShape else RoundedCornerShape(19.dp)
    val isDarkKb = palette.background.luminance() < 0.45f
    val errorColor = Color(0xFFE55353)
    val bgColor = when {
        errorMessage.isNotEmpty() -> if (isDarkKb) Color(0xFF341E22) else Color(0xFFFFEBEE)
        else -> palette.func
    }
    val fgColor = when {
        errorMessage.isNotEmpty() -> if (isDarkKb) Color(0xFFFFB8BE) else Color(0xFF9E2A32)
        else -> palette.onFunc
    }
    val barColor = if (recording) palette.accent else fgColor.copy(alpha = 0.65f)
    val borderColor = if (errorMessage.isNotEmpty()) errorColor.copy(alpha = 0.45f) else palette.outline.copy(alpha = 0.24f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(pillShape)
            .background(bgColor)
            .border(1.dp, borderColor, pillShape)
            .then(
                if (recording) Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onStop
                ) else Modifier
            )
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(if (square) RectangleShape else CircleShape)
                    .background(fgColor.copy(alpha = 0.11f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onCancel
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = tr("Отмена"),
                    tint = fgColor.copy(alpha = 0.85f),
                    modifier = Modifier.size(15.dp)
                )
            }
            when {
                permissionPrompt -> {
                    Text(
                        text = tr("Нужен доступ к микрофону"),
                        color = fgColor,
                        fontFamily = font,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .clip(if (square) RectangleShape else CircleShape)
                            .background(palette.accent)
                            .clickable(onClick = onRequestMic)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tr("Разрешить"),
                            color = palette.onAccent,
                            fontFamily = font,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
                needsFallback -> {
                    Text(
                        text = tr("Нет службы речи"),
                        color = fgColor,
                        fontFamily = font,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .clip(if (square) RectangleShape else CircleShape)
                            .background(palette.accent)
                            .clickable(onClick = onOpenFallback)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tr("Другой ввод"),
                            color = palette.onAccent,
                            fontFamily = font,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
                errorMessage.isNotEmpty() -> {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = fgColor, modifier = Modifier.size(16.dp))
                    Text(
                        text = errorMessage,
                        color = fgColor,
                        fontFamily = font,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                recognizing -> {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                    )
                    Text(
                        text = tr("Распознаю…"),
                        color = fgColor,
                        fontFamily = font,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                partialText.isNotBlank() -> {
                    SimpleVoiceBars(
                        rms = rms,
                        barCount = 5,
                        color = barColor,
                        square = square,
                        modifier = Modifier.width(24.dp).height(18.dp)
                    )
                    Text(
                        text = partialText,
                        color = fgColor,
                        fontFamily = font,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                else -> {
                    SimpleVoiceBars(
                        rms = rms,
                        barCount = 20,
                        color = barColor,
                        square = square,
                        modifier = Modifier.weight(1f).height(22.dp)
                    )
                    Text(
                        text = tr("Говорите…"),
                        color = fgColor.copy(alpha = 0.68f),
                        fontFamily = font,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                }
            }
        }
    }
}

/** Простые облегчённые полоски громкости для голосового ввода без ИИ-эффектов. */
@Composable
private fun SimpleVoiceBars(
    rms: Float,
    barCount: Int,
    color: Color,
    square: Boolean,
    modifier: Modifier = Modifier
) {
    val history = remember(barCount) { FloatArray(barCount) { 0.14f } }
    val smoothLevel by animateFloatAsState(
        targetValue = speechVoiceNorm(rms),
        animationSpec = tween(90, easing = FastOutSlowInEasing),
        label = "lightVoiceLvl"
    )
    LaunchedEffect(rms, barCount) {
        for (i in 0 until barCount - 1) history[i] = history[i + 1]
        history[barCount - 1] = speechVoiceNorm(rms)
    }
    Canvas(modifier = modifier) {
        val gap = if (barCount <= 6) 2.2.dp.toPx() else 3.dp.toPx()
        val barW = ((size.width - gap * (barCount - 1)) / barCount).coerceIn(2.dp.toPx(), 3.6.dp.toPx())
        val totalW = barCount * barW + (barCount - 1) * gap
        val startX = (size.width - totalW) / 2f
        val cy = size.height / 2f
        val minH = 3.5.dp.toPx()
        val maxH = size.height * 0.90f
        val r = if (square) 0f else barW / 2f
        for (i in 0 until barCount) {
            val pos = if (barCount <= 1) 0.5f else i.toFloat() / (barCount - 1)
            val env = 0.55f + 0.45f * sin(pos * PI.toFloat())
            val amp = max(0.14f, (history[i] * 0.62f + smoothLevel * 0.48f)) * env
            val h = (minH + (maxH - minH) * amp).coerceAtMost(maxH)
            drawRoundRect(
                color = color.copy(alpha = 0.55f + 0.45f * amp),
                topLeft = Offset(startX + i * (barW + gap), cy - h / 2f),
                size = Size(barW, h),
                cornerRadius = CornerRadius(r, r)
            )
        }
    }
}

internal enum class PixelWaveMode { OFF, RECORDING, THINKING, DONE, ERROR }

private const val PIXEL_KUMO_WAVE_AGSL = """
uniform float2 uResolution;
uniform float uTime;
uniform float uAmp;
uniform float uRain;
uniform float uGrow;
uniform float uFade;
uniform float uBand;
uniform float uInset;
uniform float uEdge;
uniform float uCorner;
uniform float uDot;
uniform float uQuiet;
uniform float uHalf;
uniform float uShape;
uniform float uPG;
uniform float uPx1;
uniform float uPw1;
uniform float uPa1;
uniform float uPx2;
uniform float uPw2;
uniform float uPa2;
uniform float uKumoX;
uniform float uKumoGlow;
uniform float4 uC0;
uniform float4 uC1;
uniform float4 uC2;
uniform float4 uC3;
uniform float4 uR0;
uniform float4 uR1;
uniform float4 uR2;
uniform float4 uR3;
uniform float4 uHot;

float sq(float v) { return v * v; }

float3 sampleGrad4(float x, float3 c0, float3 c1, float3 c2, float3 c3) {
    float3 c = c0;
    c = mix(c, c1, smoothstep(0.08, 0.36, x));
    c = mix(c, c2, smoothstep(0.36, 0.64, x));
    c = mix(c, c3, smoothstep(0.64, 0.92, x));
    return c;
}

half4 main(float2 fc) {
    float dp = uResolution.y / max(uBand, 1.0);
    float insetPx = uInset * dp;
    float span = max(uResolution.x - 2.0 * insetPx, 1.0);
    float x = clamp((fc.x - insetPx) / span, 0.0, 1.0);
    float d = (uResolution.y - fc.y) / dp;
    if (d < -1.0 || uFade <= 0.002 || uGrow <= 0.002) return half4(0.0);

    float t = uTime;
    float c1 = 0.50 + 0.30 * sin(t * 0.85);
    float c2 = 0.50 + 0.32 * sin(t * 1.35 + 2.1);
    float c3 = 0.50 + 0.34 * sin(t * 1.90 + 4.2);
    float s = 0.50 * exp(-sq((x - c1) / 0.24))
            + 0.32 * exp(-sq((x - c2) / 0.15))
            + 0.22 * exp(-sq((x - c3) / 0.10));
    float sc = clamp(s, 0.0, 1.0);

    float kumoCrest = uKumoGlow * exp(-sq((x - uKumoX) / 0.135));
    float pk = uPG * (0.55 + 0.45 * sc)
             + uPa1 * exp(-sq((x - uPx1) / max(uPw1, 0.02)))
             + uPa2 * exp(-sq((x - uPx2) / max(uPw2, 0.02)))
             + kumoCrest * 0.42;
    float live = uQuiet + uAmp * (0.30 + 0.70 * sc) + pk;

    float rain = 0.16 + 0.84 * exp(-sq((x - mix(0.46, uKumoX, 0.35)) / 0.30));
    float reach = mix(0.12, 0.88, uGrow);
    float reveal = mix(1.0, 1.0 - smoothstep(reach - 0.32, reach, abs(x - 0.50)), uRain);
    float k = clamp(mix(live, rain, uRain), 0.0, 1.0) * reveal;
    float H = uBand * 0.94 * k * uGrow;

    float v = clamp(1.0 - d / max(H, 0.05), 0.0, 1.0);
    float I = v * v * (1.5 - 0.5 * v);
    float core = exp(-d / 1.85);
    float kumoPool = kumoCrest * exp(-d / 6.2) * 0.30 * uGrow;
    float lvl = clamp(uQuiet + uAmp * 1.2 + uRain + pk * 0.78, 0.0, 1.0);
    float aSmooth = clamp(I * (0.46 + 0.50 * lvl) + core * 0.32 * k + kumoPool, 0.0, 1.0);

    float side = min(fc.x - insetPx, uResolution.x - insetPx - fc.x);
    float edgeA = smoothstep(0.0, max(uEdge * dp, 1.0), side);
    aSmooth = aSmooth * edgeA;
    if (aSmooth <= 0.003) return half4(0.0);

    // 45°-rotated halftone tail: smooth luminous core dissolves into crisp Gemini 4-point stars / circles / diamonds
    float cell = max(uDot * dp, 2.0);
    float2 g = float2(fc.x + fc.y, fc.x - fc.y) * 0.70710678 / cell;
    float2 gid = floor(g);
    float2 pl = fract(g) - 0.5;
    float twinkle = 0.90 + 0.10 * sin(t * 3.1 + gid.x * 1.7 + gid.y * 2.3);
    float ar = clamp(aSmooth * twinkle, 0.0, 0.80);
    float dist;
    float rad;
    if (uShape < 0.5) {
        dist = length(pl);
        rad = sqrt(ar / 3.14159);
    } else if (uShape < 1.5) {
        float2 sp = float2(pl.x + pl.y, pl.x - pl.y) * 0.70710678;
        dist = pow(pow(abs(sp.x) + 0.0001, 0.66667) + pow(abs(sp.y) + 0.0001, 0.66667), 1.5);
        rad = sqrt(ar / 1.1781);
    } else {
        dist = max(abs(pl.x), abs(pl.y));
        rad = 0.5 * sqrt(ar);
    }
    float aa = 0.72 / cell;
    float dots = (1.0 - smoothstep(rad - aa, rad + aa, dist)) * smoothstep(0.0, 0.04, aSmooth);
    float tail = (1.0 - smoothstep(0.06, 0.44, aSmooth)) * uHalf;
    float a = mix(aSmooth, dots, tail * 0.94);

    float cx = clamp(x + 0.055 * sin(t * 0.7), 0.0, 1.0);
    float3 base4 = sampleGrad4(cx, uC0.rgb, uC1.rgb, uC2.rgb, uC3.rgb);
    float3 rain4 = sampleGrad4(x, uR0.rgb, uR1.rgb, uR2.rgb, uR3.rgb);
    float3 blended = mix(base4, rain4, uRain);
    float hotK = clamp(core * 0.68 + I * I * 0.18 + kumoPool * 0.85, 0.0, 1.0);
    float3 col = mix(blended, mix(blended, uHot.rgb, 0.42), hotK);

    float hw = max(uResolution.x * 0.5 - insetPx, 1.0);
    float r = min(uCorner * dp, hw);
    float2 p = float2(fc.x - uResolution.x * 0.5, fc.y - uResolution.y);
    float2 q = float2(max(abs(p.x) - (hw - r), 0.0), max(p.y + r, 0.0));
    float clipA = clamp(0.5 - (length(q) - r), 0.0, 1.0);

    float alpha = clamp(a, 0.0, 1.0) * clipA * uFade;
    return half4(half3(col * alpha), half(alpha));
}
"""

private class PixelWavePulse(
    val kind: Int, // 0=swell, 1=sweep, 2=burst, 3=splash, 4=squeeze
    var t: Float,
    val len: Float,
    val power: Float,
    val dir: Float,
    val center: Float,
    val c1: Float,
    val c2: Float,
    val w1: Float,
    val w2: Float,
    val delay2: Float,
    val attack: Float
)

private class PixelWaveRuntime {
    var timeSec by mutableFloatStateOf(0f)
    var amp by mutableFloatStateOf(0f)
    var grow by mutableFloatStateOf(0f)
    var fade by mutableFloatStateOf(0f)
    var rain by mutableFloatStateOf(0f)
    var kumoGlow by mutableFloatStateOf(0f)
    var pG by mutableFloatStateOf(0f)
    var pX1 by mutableFloatStateOf(0.5f)
    var pW1 by mutableFloatStateOf(0.18f)
    var pA1 by mutableFloatStateOf(0f)
    var pX2 by mutableFloatStateOf(0.5f)
    var pW2 by mutableFloatStateOf(0.18f)
    var pA2 by mutableFloatStateOf(0f)
    var frameTick by mutableIntStateOf(0)

    var stage = 0 // 0=idle, 1=intro, 2=live, 3=outro
    var stageAge = 0f
    var pulse: PixelWavePulse? = null
    var pulseWait = 1.1f
    var lastKind = -1
    var prevVoice = 0f
    var voiceSurgeCooldown = 0f
    var doneBurstFired = false
}

private fun pwSmooth(v: Float): Float {
    val t = v.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun pwEaseOut(v: Float): Float {
    val t = 1f - v.coerceIn(0f, 1f)
    return 1f - t * t * t
}

private fun pwBell(v: Float): Float {
    val s = sin(PI.toFloat() * v.coerceIn(0f, 1f))
    return s * s
}

private fun pwBreath(u: Float, att: Float): Float {
    val x = u.coerceIn(0f, 1f)
    return if (x < att) pwSmooth(x / att) else 1f - pwSmooth((x - att) / (1f - att))
}

private fun pwGauss(v: Float): Float = exp((-v * v).toDouble()).toFloat()

@androidx.annotation.RequiresApi(33)
private object PixelKumoWaveApi33 {
    fun createShader(src: String): Any? = runCatching { RuntimeShader(src) }.getOrNull()

    fun draw(
        nativeCanvas: android.graphics.Canvas,
        paint: AndroidPaint,
        shaderAny: Any,
        width: Float,
        height: Float,
        rt: PixelWaveRuntime,
        fadeAlpha: Float,
        bandHeightDp: Float,
        insetDp: Float,
        edgeFadeDp: Float,
        cornerDp: Float,
        dotSizeDp: Float,
        dotShape: Float,
        anchorX: Float,
        waveColors: IntArray,
        bloomColors: IntArray,
        hotColor: Int
    ): Boolean = runCatching {
        val shader = shaderAny as? RuntimeShader ?: return false
        shader.setFloatUniform("uResolution", width, height)
        shader.setFloatUniform("uTime", rt.timeSec)
        shader.setFloatUniform("uAmp", rt.amp)
        shader.setFloatUniform("uRain", rt.rain)
        shader.setFloatUniform("uGrow", rt.grow)
        shader.setFloatUniform("uFade", fadeAlpha)
        shader.setFloatUniform("uBand", bandHeightDp)
        shader.setFloatUniform("uInset", insetDp)
        shader.setFloatUniform("uEdge", edgeFadeDp)
        shader.setFloatUniform("uCorner", cornerDp)
        shader.setFloatUniform("uDot", dotSizeDp)
        shader.setFloatUniform("uQuiet", 0.14f)
        shader.setFloatUniform("uHalf", 1f)
        shader.setFloatUniform("uShape", dotShape)
        shader.setFloatUniform("uPG", rt.pG)
        shader.setFloatUniform("uPx1", rt.pX1)
        shader.setFloatUniform("uPw1", rt.pW1)
        shader.setFloatUniform("uPa1", rt.pA1)
        shader.setFloatUniform("uPx2", rt.pX2)
        shader.setFloatUniform("uPw2", rt.pW2)
        shader.setFloatUniform("uPa2", rt.pA2)
        shader.setFloatUniform("uKumoX", anchorX)
        shader.setFloatUniform("uKumoGlow", rt.kumoGlow)
        KumoAgslApi33.setColor4(shader, "uC0", waveColors[0])
        KumoAgslApi33.setColor4(shader, "uC1", waveColors[1])
        KumoAgslApi33.setColor4(shader, "uC2", waveColors[2])
        KumoAgslApi33.setColor4(shader, "uC3", waveColors[3])
        KumoAgslApi33.setColor4(shader, "uR0", bloomColors[0])
        KumoAgslApi33.setColor4(shader, "uR1", bloomColors[1])
        KumoAgslApi33.setColor4(shader, "uR2", bloomColors[2])
        KumoAgslApi33.setColor4(shader, "uR3", bloomColors[3])
        KumoAgslApi33.setColor4(shader, "uHot", hotColor)
        paint.shader = shader
        nativeCanvas.drawRect(0f, 0f, width, height, paint)
        true
    }.getOrDefault(false)
}

/**
 * Полноширинная живая Pixel halftone-волна с 4-конечными звёздами Gemini (AGSL на Android 13+,
 * 5-слойная гауссова волна на Android 8–12) и светящимся гребнем под Кумо.
 */
@Composable
internal fun PixelKumoVoiceWave(
    mode: PixelWaveMode,
    rms: Float,
    kumoAnchorX: Float,
    kumoStyle: KumoStyle,
    palette: KeyPalette,
    bandHeightDp: Float = 44f,
    insetDp: Float = 6f,
    edgeFadeDp: Float = 22f,
    cornerDp: Float = 16f,
    modifier: Modifier = Modifier
) {
    val skin = LocalSkin.current
    val surfaceStyle = detectAiPillStyle(skin)
    val isDarkKb = palette.background.luminance() < 0.45f
    val neonGlow = skin?.buttons?.glow ?: skin?.buttons?.border?.primary ?: palette.accent
    val themeGlow = rememberKumoThemeGlowPalette(
        primary = if (surfaceStyle == AiPillSurfaceStyle.NEON) neonGlow else palette.accent,
        isDarkUi = isDarkKb
    )
    val rt = remember { PixelWaveRuntime() }
    val cMode by rememberUpdatedState(mode)
    val cRms by rememberUpdatedState(rms)
    val cAnchorX by rememberUpdatedState(kumoAnchorX)
    var lastVisualMode by remember { mutableStateOf(PixelWaveMode.RECORDING) }
    if (mode != PixelWaveMode.OFF) lastVisualMode = mode

    var keepRunning by remember { mutableStateOf(mode != PixelWaveMode.OFF) }
    LaunchedEffect(mode) {
        if (mode != PixelWaveMode.OFF) {
            keepRunning = true
            if (rt.stage == 0 || rt.stage == 3) {
                rt.stage = 1
                rt.stageAge = 0f
                rt.pulse = null
                rt.pulseWait = 0.75f
            }
            if (mode == PixelWaveMode.DONE) {
                rt.doneBurstFired = false
            }
        } else if (rt.stage == 1 || rt.stage == 2) {
            rt.stage = 3
            rt.stageAge = 0f
        }
    }

    LaunchedEffect(keepRunning) {
        if (!keepRunning) return@LaunchedEffect
        var lastNs = 0L
        val rng = Random(SystemClock.uptimeMillis().toInt())
        fun spawnPulse(forceKind: Int = -1, powerScale: Float = 1f, originX: Float? = null) {
            var kind = forceKind
            if (kind !in 0..4) {
                do { kind = rng.nextInt(5) } while (kind == rt.lastKind)
            }
            rt.lastKind = kind
            val dir = if (rng.nextBoolean()) 1f else -1f
            val len = (0.78f + rng.nextFloat() * 0.48f)
            rt.pulse = PixelWavePulse(
                kind = kind,
                t = 0f,
                len = len,
                power = (0.68f + rng.nextFloat() * 0.24f) * powerScale,
                dir = dir,
                center = originX ?: (0.30f + rng.nextFloat() * 0.42f),
                c1 = 0.12f + rng.nextFloat() * 0.30f,
                c2 = 0.56f + rng.nextFloat() * 0.30f,
                w1 = 0.08f + rng.nextFloat() * 0.07f,
                w2 = 0.08f + rng.nextFloat() * 0.07f,
                delay2 = 0.14f + rng.nextFloat() * 0.20f,
                attack = 0.28f + rng.nextFloat() * 0.16f
            )
            rt.pulseWait = 1.35f + rng.nextFloat() * 1.15f
        }

        while (keepRunning) {
            withFrameNanos { ns ->
                val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.06f)
                lastNs = ns
                rt.timeSec += dt
                rt.stageAge += dt
                rt.voiceSurgeCooldown = (rt.voiceSurgeCooldown - dt).coerceAtLeast(0f)

                val m = cMode
                val rawVoice = if (m == PixelWaveMode.RECORDING) speechVoiceNorm(cRms) else 0f
                val voiceDelta = rawVoice - rt.prevVoice
                rt.prevVoice = rawVoice

                val idleWave = (0.5f + 0.30f * sin(rt.timeSec * 1.95f) + 0.20f * sin(rt.timeSec * 3.15f + 1.2f)).coerceIn(0f, 1f)
                val targetAmp = when (m) {
                    PixelWaveMode.RECORDING -> (0.16f + idleWave * 0.14f + rawVoice * 0.86f).coerceIn(0.12f, 1f)
                    PixelWaveMode.THINKING -> (0.14f + idleWave * 0.16f).coerceIn(0.12f, 0.38f)
                    PixelWaveMode.DONE -> 0.44f
                    PixelWaveMode.ERROR -> 0.24f + idleWave * 0.12f
                    PixelWaveMode.OFF -> rt.amp * 0.85f
                }
                val rate = when {
                    m == PixelWaveMode.THINKING -> 4.2f
                    targetAmp > rt.amp -> 18f
                    else -> 5.0f
                }
                rt.amp += (targetAmp - rt.amp) * (1f - exp((-dt * rate).toDouble()).toFloat())

                val targetKumoGlow = when (m) {
                    PixelWaveMode.RECORDING -> (0.36f + rawVoice * 0.54f).coerceIn(0.32f, 0.90f)
                    PixelWaveMode.THINKING -> 0.36f + 0.12f * sin(rt.timeSec * 2.6f)
                    PixelWaveMode.DONE -> 0.78f
                    PixelWaveMode.ERROR -> 0.34f
                    PixelWaveMode.OFF -> 0f
                }
                rt.kumoGlow += (targetKumoGlow - rt.kumoGlow) * (1f - exp((-dt * 8f).toDouble()).toFloat())

                // Плавное интро / рабочий режим / выход
                when (rt.stage) {
                    1 -> {
                        rt.grow = pwEaseOut(rt.stageAge / 0.44f)
                        rt.rain = 1f - pwSmooth((rt.stageAge - 0.34f) / 0.38f)
                        rt.fade = pwEaseOut(rt.stageAge / 0.22f)
                        if (rt.stageAge >= 0.72f) {
                            rt.stage = 2
                            rt.stageAge = 0f
                            rt.grow = 1f
                            rt.rain = 0f
                            rt.fade = 1f
                        }
                    }
                    2 -> {
                        rt.grow = 1f
                        rt.rain = 0f
                        rt.fade = 1f
                    }
                    3 -> {
                        rt.rain = pwSmooth(rt.stageAge / 0.14f) * 0.65f
                        rt.grow = 1f - pwSmooth((rt.stageAge - 0.08f) / 0.36f)
                        rt.fade = 1f - pwSmooth((rt.stageAge - 0.18f) / 0.28f)
                        if (rt.stageAge >= 0.48f) {
                            rt.stage = 0
                            rt.fade = 0f
                            rt.grow = 0f
                            rt.pulse = null
                            keepRunning = false
                        }
                    }
                }

                // Живые импульсы: от реального голоса при записи, скользящая волна при обработке, всплеск от Кумо при «Готово»
                rt.pG = 0f
                rt.pA1 = 0f
                rt.pA2 = 0f
                if (m == PixelWaveMode.THINKING && rt.stage != 3) {
                    // Бесконечно гладкая синусоидальная «комета» без разворотов и провалов амплитуды
                    val orbit = 0.5f - 0.5f * cos(rt.timeSec * 1.45f)
                    val lagOrbit = 0.5f - 0.5f * cos(rt.timeSec * 1.45f - 0.58f)
                    val travel = (cAnchorX - 0.10f).coerceAtLeast(0.25f)
                    rt.pX1 = 0.08f + orbit * travel
                    rt.pW1 = 0.22f
                    rt.pA1 = 0.42f + 0.12f * abs(sin(rt.timeSec * 1.45f))
                    rt.pX2 = 0.08f + lagOrbit * travel
                    rt.pW2 = 0.16f
                    rt.pA2 = 0.24f + 0.06f * abs(sin(rt.timeSec * 1.45f - 0.58f))
                } else {
                    if (m == PixelWaveMode.DONE && !rt.doneBurstFired) {
                        rt.doneBurstFired = true
                        spawnPulse(forceKind = 2, powerScale = 1.25f, originX = cAnchorX)
                    } else if (m == PixelWaveMode.RECORDING && rt.stage == 2) {
                        if ((voiceDelta > 0.11f || rawVoice > 0.42f) && rt.voiceSurgeCooldown <= 0f) {
                            val kind = if (rawVoice > 0.62f) 2 else if (rng.nextBoolean()) 1 else 3
                            spawnPulse(
                                forceKind = kind,
                                powerScale = (0.72f + rawVoice * 0.55f).coerceIn(0.65f, 1.25f),
                                originX = if (kind == 2) (0.38f + rng.nextFloat() * 0.36f) else null
                            )
                            rt.voiceSurgeCooldown = 0.34f
                        } else if (rt.pulse == null) {
                            rt.pulseWait -= dt
                            if (rt.pulseWait <= 0f) {
                                spawnPulse(powerScale = 0.62f)
                            }
                        }
                    }

                    val p = rt.pulse
                    if (p != null) {
                        p.t += dt
                        val u = (p.t / p.len).coerceIn(0f, 1f)
                        when (p.kind) {
                            0 -> rt.pG = p.power * pwBreath(u, p.attack)
                            1 -> {
                                val e = pwSmooth(u)
                                rt.pX1 = if (p.dir > 0f) -0.18f + 1.36f * e else 1.18f - 1.36f * e
                                rt.pW1 = 0.20f
                                rt.pA1 = p.power * sin(PI.toFloat() * u)
                                rt.pX2 = rt.pX1 - p.dir * 0.22f
                                rt.pW2 = 0.13f
                                rt.pA2 = rt.pA1 * 0.52f
                            }
                            2 -> {
                                val e = pwEaseOut(u)
                                val ampB = p.power * 0.78f * (1f - u) * pwSmooth(u / 0.12f)
                                rt.pX1 = p.center - 0.48f * e
                                rt.pX2 = p.center + 0.48f * e
                                val w = 0.09f + 0.12f * e
                                rt.pW1 = w
                                rt.pW2 = w
                                rt.pA1 = ampB
                                rt.pA2 = ampB
                            }
                            3 -> {
                                val v1 = (if (p.dir > 0f) u else u - p.delay2) / 0.62f
                                val v2 = (if (p.dir > 0f) u - p.delay2 else u) / 0.62f
                                rt.pX1 = p.c1; rt.pW1 = p.w1 + 0.04f; rt.pA1 = p.power * pwBell(v1)
                                rt.pX2 = p.c2; rt.pW2 = p.w2 + 0.04f; rt.pA2 = p.power * 0.88f * pwBell(v2)
                            }
                            else -> {
                                val e = pwSmooth(u)
                                rt.pX1 = 0.06f + (p.center - 0.06f) * e
                                rt.pX2 = 0.94f + (p.center - 0.94f) * e
                                val w = 0.10f + 0.07f * e
                                rt.pW1 = w
                                rt.pW2 = w
                                val a = p.power * 0.66f * pwBreath(u, 0.70f)
                                rt.pA1 = a
                                rt.pA2 = a
                            }
                        }
                        if (p.t >= p.len) rt.pulse = null
                    }
                }
                rt.frameTick++
            }
        }
    }

    if (!keepRunning && rt.fade <= 0.005f) return

    // Плавный бархатный перелив палитры волны в изумрудный «Готово» (540 мс) или красный при ошибке
    val doneMix by animateFloatAsState(
        targetValue = if (lastVisualMode == PixelWaveMode.DONE) 1f else 0f,
        animationSpec = tween(durationMillis = 540, easing = FastOutSlowInEasing),
        label = "pixelWaveDoneMix"
    )
    val errorMix by animateFloatAsState(
        targetValue = if (lastVisualMode == PixelWaveMode.ERROR) 1f else 0f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "pixelWaveErrorMix"
    )
    val doneWavePalette = remember {
        intArrayOf(0xFF10B981.toInt(), 0xFF34D399.toInt(), 0xFF6EE7B7.toInt(), 0xFF10B981.toInt())
    }
    val doneBloomPalette = remember {
        intArrayOf(0xFF34D399.toInt(), 0xFF6EE7B7.toInt(), 0xFFA7F3D0.toInt(), 0xFF10B981.toInt())
    }
    val errWavePalette = remember {
        intArrayOf(0xFFE11D48.toInt(), 0xFFF43F5E.toInt(), 0xFFFB7185.toInt(), 0xFFFDA4AF.toInt())
    }
    val errBloomPalette = remember {
        intArrayOf(0xFFF43F5E.toInt(), 0xFFFB7185.toInt(), 0xFFFCA5A5.toInt(), 0xFFE11D48.toInt())
    }
    fun blendArgbFast(a: Int, b: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        if (f <= 0.001f) return a
        if (f >= 0.999f) return b
        val aa = (a ushr 24) and 0xFF; val ar = (a ushr 16) and 0xFF; val ag = (a ushr 8) and 0xFF; val ab = a and 0xFF
        val ba = (b ushr 24) and 0xFF; val br = (b ushr 16) and 0xFF; val bg = (b ushr 8) and 0xFF; val bb = b and 0xFF
        val oa = (aa + (ba - aa) * f).roundToInt().coerceIn(0, 255)
        val or = (ar + (br - ar) * f).roundToInt().coerceIn(0, 255)
        val og = (ag + (bg - ag) * f).roundToInt().coerceIn(0, 255)
        val ob = (ab + (bb - ab) * f).roundToInt().coerceIn(0, 255)
        return (oa shl 24) or (or shl 16) or (og shl 8) or ob
    }
    val waveColors = remember { IntArray(4) }
    val bloomColors = remember { IntArray(4) }
    for (i in 0 until 4) {
        val wDone = blendArgbFast(themeGlow[i], doneWavePalette[i], doneMix)
        waveColors[i] = blendArgbFast(wDone, errWavePalette[i], errorMix)
        val bDone = blendArgbFast(themeGlow[i], doneBloomPalette[i], doneMix)
        bloomColors[i] = blendArgbFast(bDone, errBloomPalette[i], errorMix)
    }
    val baseHot = if (isDarkKb) 0xFFF2FAFF.toInt() else 0xFFFFFFFF.toInt()
    val hotColor = blendArgbFast(blendArgbFast(baseHot, 0xFFE6FFF5.toInt(), doneMix), 0xFFFFE4E6.toInt(), errorMix)
    // Точная эстетика pixel-voice-wave.js: тонкое, воздушное круглое halftone-зерно 1.65 dp (ромбы только в Minecraft)
    val dotShape = when (surfaceStyle) {
        AiPillSurfaceStyle.MINECRAFT -> 2f
        else -> 0f
    }
    val dotSizeDp = when (surfaceStyle) {
        AiPillSurfaceStyle.MINECRAFT -> 2.4f
        else -> 1.65f
    }

    val shader: Any? = remember {
        if (Build.VERSION.SDK_INT >= 33) PixelKumoWaveApi33.createShader(PIXEL_KUMO_WAVE_AGSL) else null
    }
    val shaderPaint = remember { AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG) }

    Canvas(modifier = modifier) {
        // Читаем frameTick, чтобы Compose перерисовывал каждый кадр плавной волны
        val tick = rt.frameTick
        if (tick < 0 || rt.fade <= 0.004f || rt.grow <= 0.004f || size.width <= 1f || size.height <= 1f) return@Canvas

        val drawnAgsl = Build.VERSION.SDK_INT >= 33 && shader != null && PixelKumoWaveApi33.draw(
            nativeCanvas = drawContext.canvas.nativeCanvas,
            paint = shaderPaint,
            shaderAny = shader,
            width = size.width,
            height = size.height,
            rt = rt,
            fadeAlpha = rt.fade * (if (isDarkKb) 0.96f else 0.88f),
            bandHeightDp = bandHeightDp,
            insetDp = insetDp,
            edgeFadeDp = edgeFadeDp,
            cornerDp = if (surfaceStyle == AiPillSurfaceStyle.MINECRAFT) 0f else cornerDp,
            dotSizeDp = dotSizeDp,
            dotShape = dotShape,
            anchorX = cAnchorX,
            waveColors = waveColors,
            bloomColors = bloomColors,
            hotColor = hotColor
        )
        if (!drawnAgsl) {
            // Запасной путь для Android 8–12: 5 вложенных полупрозрачных гауссовых волн вдоль нижней кромки
            val dpPx = size.height / bandHeightDp.coerceAtLeast(1f)
            val insetPx = insetDp * dpPx
            val x0 = insetPx
            val x1 = (size.width - insetPx).coerceAtLeast(x0 + 1f)
            val span = x1 - x0
            val edgeY = size.height
            val gradBrush = Brush.horizontalGradient(
                colors = waveColors.map { Color(it).copy(alpha = 0.22f * rt.fade) },
                startX = x0,
                endX = x1
            )
            val steps = 32
            val c1 = 0.50f + 0.30f * sin(rt.timeSec * 0.85f)
            val c2 = 0.50f + 0.32f * sin(rt.timeSec * 1.35f + 2.1f)
            val c3 = 0.50f + 0.34f * sin(rt.timeSec * 1.90f + 4.2f)
            for (layer in 1..5) {
                val frac = layer / 5f
                val path = Path()
                path.moveTo(x0, edgeY)
                for (i in 0..steps) {
                    val x = i.toFloat() / steps
                    val sh = (0.50f * pwGauss((x - c1) / 0.24f) +
                        0.32f * pwGauss((x - c2) / 0.15f) +
                        0.22f * pwGauss((x - c3) / 0.10f)).coerceIn(0f, 1f)
                    val kumoCrest = rt.kumoGlow * pwGauss((x - cAnchorX) / 0.135f)
                    val pk = rt.pG * (0.55f + 0.45f * sh) +
                        rt.pA1 * pwGauss((x - rt.pX1) / max(rt.pW1, 0.02f)) +
                        rt.pA2 * pwGauss((x - rt.pX2) / max(rt.pW2, 0.02f)) +
                        kumoCrest * 0.42f
                    val edgeF = pwSmooth(min(x, 1f - x) * (span / max(edgeFadeDp * dpPx, 1f)))
                    val k = (0.14f + rt.amp * (0.30f + 0.70f * sh) + pk).coerceIn(0f, 1f) * edgeF
                    val hPx = size.height * 0.92f * k * rt.grow * frac
                    path.lineTo(x0 + x * span, edgeY - hPx)
                }
                path.lineTo(x1, edgeY)
                path.close()
                drawPath(path = path, brush = gradBrush)
            }
        }
    }
}

@Composable
internal fun AiHeaderStatusPill(
    recording: Boolean = false,
    rms: Float = 0f,
    partialText: String = "",
    busy: Boolean,
    voiceCleaning: Boolean,
    done: Boolean,
    errorMessage: String = "",
    permissionPrompt: Boolean = false,
    needsFallback: Boolean = false,
    doneSeq: Int,
    statusLabel: String,
    kumoStyle: KumoStyle,
    palette: KeyPalette,
    font: FontFamily?,
    onStopRecording: (() -> Unit)? = null,
    onCancelRecording: (() -> Unit)? = null,
    onRequestMic: (() -> Unit)? = null,
    onOpenFallback: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val liveKind: AiPillKind? = when {
        recording -> AiPillKind.RECORDING
        permissionPrompt -> AiPillKind.PERMISSION
        needsFallback -> AiPillKind.FALLBACK
        errorMessage.isNotEmpty() -> AiPillKind.ERROR
        voiceCleaning -> AiPillKind.AUDIO_FIX
        busy -> AiPillKind.TEXT_FIX
        done -> AiPillKind.DONE
        else -> null
    }
    // Замораживаем последнее активное состояние на время плавного выхода капсулы,
    // чтобы при исчезновении «Готово» или «Не расслышано» оно не перескакивало в «Исправляю текст…»!
    var latchedKind by remember { mutableStateOf(liveKind ?: AiPillKind.TEXT_FIX) }
    var latchedError by remember { mutableStateOf(errorMessage) }
    if (liveKind != null) {
        latchedKind = liveKind
        if (errorMessage.isNotEmpty()) latchedError = errorMessage
    }
    val kind = liveKind ?: latchedKind
    val displayError = if (errorMessage.isNotEmpty()) errorMessage else latchedError
    val skin = LocalSkin.current
    val surfaceStyle = detectAiPillStyle(skin)
    val isDarkKb = palette.background.luminance() < 0.45f
    val square = surfaceStyle == AiPillSurfaceStyle.MINECRAFT
    val dens = LocalDensity.current.density

    val inf = rememberInfiniteTransition(label = "aiPillAnim")
    val motionPhase by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart),
        label = "aiPillWavePhase"
    )

    val smoothVoice = remember { Animatable(0f) }
    LaunchedEffect(recording) {
        if (!recording) {
            smoothVoice.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 180f))
            return@LaunchedEffect
        }
        snapshotFlow { rms }
            .collectLatest { r ->
                smoothVoice.animateTo(speechVoiceNorm(r), spring(dampingRatio = 0.72f, stiffness = 210f))
            }
    }
    val voiceLvl = smoothVoice.value

    val doneRing = remember { Animatable(0f) }
    LaunchedEffect(kind, doneSeq) {
        if (kind == AiPillKind.DONE) {
            doneRing.snapTo(0f)
            doneRing.animateTo(1f, tween(740, easing = FastOutSlowInEasing))
        } else {
            doneRing.snapTo(0f)
        }
    }

    val errorColor = Color(0xFFF43F5E)
    val doneAccent = if (isDarkKb) Color(0xFF34D399) else Color(0xFF059669)
    val neonGlow: Color = skin?.buttons?.glow ?: skin?.buttons?.border?.primary ?: palette.accent
    val targetPillAccent = when {
        kind == AiPillKind.DONE -> doneAccent
        kind == AiPillKind.ERROR -> errorColor
        surfaceStyle == AiPillSurfaceStyle.NEON -> neonGlow
        else -> palette.accent
    }
    val chipStyle = skin?.chips
    val pillShape = if (square) RectangleShape else CircleShape
    val targetFgColor = when {
        kind == AiPillKind.ERROR -> if (isDarkKb) Color(0xFFFFC2C7) else Color(0xFF9F1239)
        surfaceStyle == AiPillSurfaceStyle.MINECRAFT -> Color.White
        surfaceStyle == AiPillSurfaceStyle.NEON -> skin?.chips?.text ?: skin?.buttons?.text ?: palette.onFunc
        else -> chipStyle?.text ?: palette.onFunc
    }
    val targetIconColor = when {
        kind == AiPillKind.DONE -> doneAccent
        kind == AiPillKind.ERROR -> errorColor
        else -> targetPillAccent
    }
    // Плавный бархатный перелив цвета иконки, текста и мягкого изумрудного сияния при «Готово»
    val fgColor by animateColorAsState(
        targetValue = targetFgColor,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "aiPillFgColor"
    )
    val iconColor by animateColorAsState(
        targetValue = targetIconColor,
        animationSpec = tween(durationMillis = 540, easing = FastOutSlowInEasing),
        label = "aiPillIconColor"
    )
    val doneGlaze by animateFloatAsState(
        targetValue = if (kind == AiPillKind.DONE) 1f else 0f,
        animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing),
        label = "aiPillDoneGlaze"
    )
    val textShadow = when (surfaceStyle) {
        AiPillSurfaceStyle.MINECRAFT -> Shadow(Color(0xCC000000), Offset(1.5f * dens, 1.5f * dens), 0f)
        AiPillSurfaceStyle.NEON -> Shadow(skin?.chips?.textGlow ?: neonGlow.copy(alpha = 0.5f), Offset.Zero, 8f)
        else -> Shadow(
            color = if (isDarkKb) Color(0x66000000) else Color(0x88FFFFFF),
            offset = Offset(0f, 0.8f * dens),
            blurRadius = 4f * dens
        )
    }

    val labelText = when (kind) {
        AiPillKind.DONE -> tr("Готово")
        AiPillKind.ERROR -> displayError
        AiPillKind.PERMISSION -> tr("Нужен микрофон")
        AiPillKind.FALLBACK -> tr("Нет службы речи")
        AiPillKind.AUDIO_FIX -> statusLabel.takeIf { it.isNotBlank() && it != tr("Готово") } ?: tr("Исправляю аудио…")
        AiPillKind.TEXT_FIX -> statusLabel.takeIf { it.isNotBlank() && it != tr("Готово") } ?: tr("Исправляю текст…")
        AiPillKind.RECORDING -> ""
    }
    val waveMode = when (kind) {
        AiPillKind.RECORDING -> PixelWaveMode.RECORDING
        AiPillKind.DONE -> PixelWaveMode.DONE
        AiPillKind.ERROR -> PixelWaveMode.ERROR
        else -> PixelWaveMode.THINKING
    }

    // Кумо красиво и пружинно выезжает справа с короткой задержкой сразу после раскрытия пиксельной волны
    var kumoEntered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(80L)
        kumoEntered = true
    }
    val kumoSlide by animateFloatAsState(
        targetValue = if (kumoEntered) 0f else 1f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "kumoSlideIn"
    )
    val kumoAppearScale by animateFloatAsState(
        targetValue = if (kumoEntered) 1f else 0.84f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "kumoAppearScale"
    )

    // Единая капсула ровно в размер панели функций / подсказок (44 dp, CircleShape) для ВСЕХ состояний:
    // без скрещивания старых рамок, без лишних слов и крестика внутри волны!
    val cCancel by rememberUpdatedState(onCancelRecording)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .chipBackground(chipStyle, palette.func, pillShape)
            .clip(pillShape)
            .then(
                if (kind == AiPillKind.RECORDING) {
                    Modifier
                        .then(
                            if (onStopRecording != null) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onStopRecording
                                )
                            } else Modifier
                        )
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var canceled = false
                                while (!canceled) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) break
                                    val dx = ch.position.x - down.position.x
                                    if (dx < -44.dp.toPx()) {
                                        canceled = true
                                        cCancel?.invoke()
                                    }
                                }
                            }
                        }
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        // Слой 0: мягкая Pixel halftone-волна — лёгкая и ненавязчивая при правке текста/аудио
        val isFixMode = kind == AiPillKind.AUDIO_FIX || kind == AiPillKind.TEXT_FIX
        val waveLayerAlpha by animateFloatAsState(
            targetValue = if (isFixMode) 0.46f else if (kind == AiPillKind.DONE) 0.55f else 1f,
            animationSpec = tween(320, easing = FastOutSlowInEasing),
            label = "waveLayerAlpha"
        )
        PixelKumoVoiceWave(
            mode = waveMode,
            rms = if (kind == AiPillKind.RECORDING) rms else 0f,
            kumoAnchorX = 0.90f,
            kumoStyle = KumoStyle.THEME_ADAPTIVE,
            palette = palette,
            bandHeightDp = 44f,
            insetDp = 0f,
            edgeFadeDp = 12f,
            cornerDp = if (square) 0f else 22f,
            modifier = Modifier.matchParentSize().graphicsLayer { alpha = waveLayerAlpha }
        )

        // Слой 0.5: лёгкий бархатный изумрудный отлив при завершении «Готово»
        if (doneGlaze > 0.005f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(doneAccent.copy(alpha = doneGlaze * (if (isDarkKb) 0.10f else 0.08f)))
            )
        }

        // Слой 1: содержимое поверх волны — чисто, единообразно и без вложенных рамок
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.CenterStart
            ) {
                AnimatedContent(
                    targetState = kind,
                    transitionSpec = {
                        // Непрерывный бархатный кроссфейд прямо на месте (без боковых рывков и «перерождения»!):
                        // «Запись» -> «Исправляю аудио/текст…» -> «Готово» перетекают друг в друга идеально плавно!
                        if (targetState == AiPillKind.DONE) {
                            (fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                                scaleIn(tween(420, easing = FastOutSlowInEasing), initialScale = 0.95f)) togetherWith
                                (fadeOut(tween(280, easing = FastOutSlowInEasing)) +
                                    scaleOut(tween(280, easing = FastOutSlowInEasing), targetScale = 0.98f))
                        } else {
                            (fadeIn(tween(320, easing = FastOutSlowInEasing)) +
                                scaleIn(tween(320, easing = FastOutSlowInEasing), initialScale = 0.96f)) togetherWith
                                (fadeOut(tween(220, easing = FastOutSlowInEasing)) +
                                    scaleOut(tween(220, easing = FastOutSlowInEasing), targetScale = 0.98f))
                        }
                    },
                    label = "aiUnifiedPillState"
                ) { targetKind ->
                    when (targetKind) {
                        AiPillKind.RECORDING -> {
                            // При диктовке — только чистая живая пиксельная волна во всю капсулу и Кумо справа!
                            Spacer(Modifier.fillMaxSize())
                        }

                        AiPillKind.PERMISSION, AiPillKind.FALLBACK -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = labelText,
                                    color = fgColor,
                                    fontFamily = font,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = TextStyle(shadow = textShadow),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(if (square) RectangleShape else CircleShape)
                                        .background(palette.accent)
                                        .clickable {
                                            if (targetKind == AiPillKind.PERMISSION) onRequestMic?.invoke()
                                            else onOpenFallback?.invoke()
                                        }
                                        .padding(horizontal = 11.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (targetKind == AiPillKind.PERMISSION) tr("Разрешить") else tr("Другой ввод"),
                                        color = palette.onAccent,
                                        fontFamily = font,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        else -> {
                            // Органичный статус прямо внутри единой капсулы (без второй рамки поверх волны)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                when (targetKind) {
                                    AiPillKind.AUDIO_FIX -> AudioFixIcon(
                                        color = iconColor,
                                        phase = motionPhase,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    AiPillKind.TEXT_FIX -> TextFixIcon(
                                        color = iconColor,
                                        phase = motionPhase,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    AiPillKind.DONE -> AnimatedCheckIcon(
                                        color = iconColor,
                                        seq = doneSeq,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    AiPillKind.ERROR -> Icon(
                                        Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = iconColor,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    else -> Unit
                                }
                                Text(
                                    text = labelText,
                                    color = fgColor,
                                    fontFamily = font,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = TextStyle(shadow = textShadow),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Плавные веса состояний Кумо — никаких резких перескоков между RECORDING / THINKING / DONE!
            val kumoRecWeight by animateFloatAsState(
                targetValue = if (kind == AiPillKind.RECORDING) 1f else 0f,
                animationSpec = tween(320, easing = FastOutSlowInEasing),
                label = "kumoRecW"
            )
            val kumoThinkWeight by animateFloatAsState(
                targetValue = if (kind == AiPillKind.AUDIO_FIX || kind == AiPillKind.TEXT_FIX) 1f else 0f,
                animationSpec = tween(320, easing = FastOutSlowInEasing),
                label = "kumoThinkW"
            )
            val kumoDoneWeight by animateFloatAsState(
                targetValue = if (kind == AiPillKind.DONE) 1f else 0f,
                animationSpec = tween(420, easing = FastOutSlowInEasing),
                label = "kumoDoneW"
            )

            // Минималистичный Кумо без обводки/гало и с лёгкой, спокойной анимацией
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .graphicsLayer {
                        translationX = kumoSlide * 12.dp.toPx()
                        scaleX = kumoAppearScale
                        scaleY = kumoAppearScale
                        alpha = (1f - kumoSlide * 0.85f).coerceIn(0f, 1f)
                    },
                contentAlignment = Alignment.Center
            ) {
                KumoMascotCharacter(
                    expression = when (kind) {
                        AiPillKind.RECORDING -> MascotExpression(MascotEmotion.HAPPY, 0.88f, MascotGaze.LEFT, MascotGesture.NONE)
                        AiPillKind.AUDIO_FIX -> MascotExpression(MascotEmotion.CURIOUS, 0.72f, MascotGaze.LEFT, MascotGesture.NONE)
                        AiPillKind.TEXT_FIX -> MascotExpression(MascotEmotion.FOCUSED, 0.74f, MascotGaze.LEFT, MascotGesture.NONE)
                        AiPillKind.DONE -> MascotExpression(MascotEmotion.HAPPY, 0.88f, MascotGaze.USER, MascotGesture.NONE, seq = doneSeq)
                        AiPillKind.PERMISSION, AiPillKind.FALLBACK -> MascotExpression(MascotEmotion.CURIOUS, 0.76f, MascotGaze.USER, MascotGesture.NONE)
                        AiPillKind.ERROR -> MascotExpression(MascotEmotion.CONFUSED, 0.70f, MascotGaze.USER, MascotGesture.SHAKE)
                    },
                    activity = when (kind) {
                        AiPillKind.RECORDING -> MascotActivity.LISTENING
                        AiPillKind.DONE -> MascotActivity.SUCCESS
                        AiPillKind.ERROR -> MascotActivity.ERROR
                        else -> MascotActivity.THINKING
                    },
                    size = 27.dp,
                    style = kumoStyle,
                    compact = false,
                    animateIdle = true,
                    calmMotion = true,
                    minimalist = true,
                    modifier = Modifier.graphicsLayer {
                        val bobWave = sin(motionPhase)
                        val tiltWave = sin(motionPhase)
                        val pop = sin(doneRing.value * PI.toFloat()) * kumoDoneWeight
                        val sc = 1f + voiceLvl * 0.08f * kumoRecWeight + pop * 0.06f
                        scaleX = sc
                        scaleY = sc
                        val bobAmp = if (kumoThinkWeight > 0.5f) 0.45f else 0.75f
                        translationY = bobWave * bobAmp.dp.toPx() * (1f - kumoDoneWeight * 0.7f) -
                            voiceLvl * 1.4.dp.toPx() * kumoRecWeight -
                            pop * 1.2.dp.toPx()
                        rotationZ = tiltWave * (
                            (1.6f + voiceLvl * 3.6f) * kumoRecWeight +
                                1.0f * kumoThinkWeight
                            )
                    }
                )
            }
        }
    }
}

/** Живая звуковая волна для ИИ-капсулы: мягкая световая лента + градиентные полоски спектра. */
@Composable
private fun AiVoiceWaveform(
    rms: Float,
    phase: Float,
    barColor: Color,
    accentColor: Color = barColor,
    squareBars: Boolean = false,
    barCount: Int = 24,
    showRibbon: Boolean = true,
    modifier: Modifier = Modifier
) {
    val levels = remember(barCount) { FloatArray(barCount) { 0.18f } }
    val smoothRms = remember { Animatable(0f) }
    LaunchedEffect(rms, barCount) {
        val target = speechVoiceNorm(rms)
        for (i in 0 until barCount - 1) {
            levels[i] = levels[i + 1]
        }
        levels[barCount - 1] = target
        smoothRms.animateTo(target, spring(dampingRatio = 0.74f, stiffness = 240f))
    }
    val energy = smoothRms.value
    Canvas(modifier = modifier) {
        val cy = size.height / 2f
        // Мягкая живая волна-лента на фоне спектра
        if (showRibbon && size.width > 40.dp.toPx()) {
            val steps = 36
            val ribbonH = size.height * (0.20f + 0.24f * energy)
            val upper = Path()
            val lower = Path()
            for (s in 0..steps) {
                val t = s.toFloat() / steps
                val x = t * size.width
                val env = sin(t * PI.toFloat())
                val yOff = sin(t * 7.5f - phase * 2f) * ribbonH * env +
                    cos(t * 13f + phase) * (ribbonH * 0.28f) * env
                if (s == 0) {
                    upper.moveTo(x, cy - abs(yOff) - 1.5.dp.toPx())
                    lower.moveTo(x, cy + abs(yOff) + 1.5.dp.toPx())
                } else {
                    upper.lineTo(x, cy - abs(yOff) - 1.5.dp.toPx())
                    lower.lineTo(x, cy + abs(yOff) + 1.5.dp.toPx())
                }
            }
            drawPath(
                path = upper,
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, accentColor.copy(alpha = 0.24f + energy * 0.22f), Color.Transparent)
                ),
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
            )
            drawPath(
                path = lower,
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, accentColor.copy(alpha = 0.18f + energy * 0.18f), Color.Transparent)
                ),
                style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        val gap = if (barCount <= 8) 2.2.dp.toPx() else 2.8.dp.toPx()
        val barW = ((size.width - gap * (barCount - 1)) / barCount).coerceIn(2.dp.toPx(), 3.8.dp.toPx())
        val totalW = barCount * barW + (barCount - 1) * gap
        val startX = (size.width - totalW) / 2f
        val maxH = size.height * 0.92f
        val minH = 4.dp.toPx()
        val capR = if (squareBars) 0f else barW / 2f

        for (i in 0 until barCount) {
            val normPos = i.toFloat() / (barCount - 1).coerceAtLeast(1)
            val envelope = 0.48f + 0.52f * sin(normPos * PI.toFloat())
            val idleWave = 0.18f + 0.16f * sin(phase * 2f + i * 0.55f).let { (it + 1f) * 0.5f }
            val voicePulse = (levels[i] * 0.62f + energy * 0.56f) *
                (0.68f + 0.32f * abs(sin(phase * 2f + i * 0.78f)))
            val amp = max(idleWave, voicePulse).coerceIn(0.16f, 1f) * envelope
            val h = (minH + (maxH - minH) * amp).coerceAtMost(maxH)
            val x = startX + i * (barW + gap)
            val col = lerp(barColor, accentColor, (amp * 0.72f).coerceIn(0f, 1f))
            drawRoundRect(
                color = col.copy(alpha = 0.72f + 0.28f * amp),
                topLeft = Offset(x, cy - h / 2f),
                size = Size(barW, h),
                cornerRadius = CornerRadius(capR, capR)
            )
        }
    }
}

/** Иконка «Исправляю аудио…»: 5 жидких волновых полосок с плавной бегущей синусоидой (без рывков). */
@Composable
private fun AudioFixIcon(
    color: Color,
    phase: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = (w * 0.115f).coerceAtLeast(1.6.dp.toPx())
        val envelopes = floatArrayOf(0.36f, 0.72f, 1.0f, 0.72f, 0.36f)
        val cy = h * 0.50f
        for (i in 0 until 5) {
            val x = w * (0.12f + i * 0.19f)
            // Строго целая 2x-гармоника — идеально гладкая непрерывная волна слева направо
            val wave = 0.5f + 0.5f * sin(phase * 2f - i * 0.85f)
            val bh = h * (0.20f + envelopes[i] * (0.34f + 0.34f * wave))
            drawLine(
                color = color.copy(alpha = 0.72f + 0.28f * wave),
                start = Offset(x, cy - bh / 2f),
                end = Offset(x, cy + bh / 2f),
                strokeWidth = sw,
                cap = StrokeCap.Round
            )
        }
    }
}

/** Живая иконка «Исправляю текст…»: мягко дышащие строки текста и плавно парящая искра-полировка. */
@Composable
private fun TextFixIcon(
    color: Color,
    phase: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = (w * 0.105f).coerceAtLeast(1.5.dp.toPx())
        val w1 = 0.5f + 0.5f * sin(phase)
        val w2 = 0.5f + 0.5f * sin(phase - 1.15f)
        val w3 = 0.5f + 0.5f * sin(phase - 2.30f)
        val line1End = w * (0.64f + 0.14f * w1)
        val line2End = w * (0.50f + 0.16f * w2)
        val line3End = w * (0.34f + 0.12f * w3)
        drawLine(color.copy(alpha = 0.72f + 0.24f * w1), Offset(w * 0.12f, h * 0.24f), Offset(line1End, h * 0.24f), sw, StrokeCap.Round)
        drawLine(color.copy(alpha = 0.68f + 0.24f * w2), Offset(w * 0.12f, h * 0.51f), Offset(line2End, h * 0.51f), sw, StrokeCap.Round)
        drawLine(color.copy(alpha = 0.64f + 0.22f * w3), Offset(w * 0.12f, h * 0.78f), Offset(line3End, h * 0.78f), sw, StrokeCap.Round)

        // Мягкая 4-лучевая искра ИИ, плавно дышащая у правого нижнего края текста
        val spPulse = 0.5f + 0.5f * sin(phase * 2f)
        val sx = w * 0.77f + cos(phase) * w * 0.03f
        val sy = h * 0.74f + sin(phase) * h * 0.03f
        val r = w * (0.15f + 0.055f * spPulse)
        val spark = Path().apply {
            moveTo(sx, sy - r)
            quadraticTo(sx, sy, sx + r, sy)
            quadraticTo(sx, sy, sx, sy + r)
            quadraticTo(sx, sy, sx - r, sy)
            quadraticTo(sx, sy, sx, sy - r)
            close()
        }
        drawPath(spark, color = color.copy(alpha = 0.76f + 0.24f * spPulse))
    }
}

/** Саморисующаяся пружинная галочка для состояния «Готово». */
@Composable
private fun AnimatedCheckIcon(
    color: Color,
    seq: Int,
    modifier: Modifier = Modifier
) {
    val progress = remember(seq) { Animatable(0f) }
    val scale = remember(seq) { Animatable(0.76f) }
    LaunchedEffect(seq) {
        launch { progress.animateTo(1f, tween(280, easing = FastOutSlowInEasing)) }
        launch { scale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 480f)) }
    }
    Canvas(
        modifier = modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
    ) {
        val p = progress.value.coerceIn(0f, 1f)
        val fullPath = Path().apply {
            moveTo(size.width * 0.16f, size.height * 0.53f)
            lineTo(size.width * 0.41f, size.height * 0.77f)
            lineTo(size.width * 0.84f, size.height * 0.26f)
        }
        val segment = Path()
        val measure = PathMeasure()
        measure.setPath(fullPath, false)
        measure.getSegment(0f, measure.length * p, segment, true)
        drawPath(
            path = segment,
            color = color,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
internal fun BoxScope.AiGlowOverlay(
    recording: Boolean = false,
    lightVoiceActive: Boolean = false,
    lightVoiceRecording: Boolean = false,
    lightVoiceRecognizing: Boolean = false,
    partialText: String = "",
    permissionPrompt: Boolean = false,
    needsFallback: Boolean = false,
    rms: Float = 0f,
    busy: Boolean,
    voiceCleaning: Boolean,
    done: Int,
    voiceDone: Int,
    errorMessage: String = "",
    statusLabel: String,
    kumoStyle: KumoStyle,
    palette: KeyPalette,
    font: FontFamily?,
    cornerDp: Dp = 24.dp,
    headerShown: Boolean = true,
    onStopRecording: (() -> Unit)? = null,
    onCancelRecording: (() -> Unit)? = null,
    onRequestMic: (() -> Unit)? = null,
    onOpenFallback: (() -> Unit)? = null
) {
    var doneShown by remember { mutableStateOf(false) }
    var voiceDoneShown by remember { mutableStateOf(false) }
    var seenDone by remember { mutableIntStateOf(done) }
    var seenVoiceDone by remember { mutableIntStateOf(voiceDone) }
    val sweepProgress = remember { Animatable(0f) }

    LaunchedEffect(done) {
        if (done <= seenDone) return@LaunchedEffect
        seenDone = done
        doneShown = true
        launch {
            sweepProgress.snapTo(0f)
            sweepProgress.animateTo(1f, tween(760, easing = FastOutSlowInEasing))
        }
        delay(1500)
        doneShown = false
    }
    LaunchedEffect(voiceDone) {
        if (voiceDone <= seenVoiceDone) return@LaunchedEffect
        seenVoiceDone = voiceDone
        voiceDoneShown = true
        launch {
            sweepProgress.snapTo(0f)
            sweepProgress.animateTo(1f, tween(760, easing = FastOutSlowInEasing))
        }
        delay(1500)
        voiceDoneShown = false
    }

    // Аура Kumo включается ТОЛЬКО в ИИ-режиме (в облегчённом голосовом режиме без ИИ аура полностью выключена!)
    val anyBusy = recording || busy || voiceCleaning
    val anyDone = (doneShown || voiceDoneShown || done > seenDone || voiceDone > seenVoiceDone) && !anyBusy
    val anyActive = anyBusy || anyDone || (!lightVoiceActive && (errorMessage.isNotEmpty() || permissionPrompt || needsFallback))
    val isDarkKb = palette.background.luminance() < 0.45f
    val skin = LocalSkin.current
    val surfaceStyle = detectAiPillStyle(skin)
    val liveGlowColor: Color? = when {
        anyDone -> if (isDarkKb) Color(0xFF34D399) else Color(0xFF10B981)
        !lightVoiceActive && errorMessage.isNotEmpty() -> Color(0xFFF43F5E)
        anyBusy -> if (surfaceStyle == AiPillSurfaceStyle.NEON) {
            skin?.buttons?.glow ?: skin?.buttons?.border?.primary ?: palette.accent
        } else palette.accent
        else -> null
    }
    var latchedGlowColor by remember { mutableStateOf(liveGlowColor ?: palette.accent) }
    if (liveGlowColor != null) latchedGlowColor = liveGlowColor
    val glowColor by animateColorAsState(
        targetValue = liveGlowColor ?: latchedGlowColor,
        animationSpec = tween(durationMillis = 540, easing = FastOutSlowInEasing),
        label = "aiTopGlowColor"
    )
    val topGlowColors = rememberKumoThemeGlowPalette(glowColor, isDarkKb)
    val glowLeft = Color(topGlowColors[1])
    val glowRight = Color(topGlowColors[3])

    // 1. Воздушное свечение ТОЛЬКО по верхнему краю и из верхних углов (без контуров и боковых рамок!),
    // мягко и ощутимо раздувающееся в такт голосу!
    val smoothAura = remember { Animatable(0f) }
    LaunchedEffect(anyBusy, anyDone) {
        val target = when {
            anyBusy -> 1f
            anyDone -> 0.78f
            else -> 0f
        }
        if (target > smoothAura.value) {
            smoothAura.animateTo(target, spring(dampingRatio = 0.88f, stiffness = 240f))
        } else {
            smoothAura.animateTo(target, tween(480, easing = FastOutSlowInEasing))
        }
    }
    val smoothVoice = remember { Animatable(0f) }
    LaunchedEffect(recording) {
        if (!recording) {
            smoothVoice.animateTo(0f, spring(dampingRatio = 0.95f, stiffness = 65f))
            return@LaunchedEffect
        }
        snapshotFlow { rms }
            .collectLatest { r ->
                smoothVoice.animateTo(
                    speechVoiceNorm(r),
                    spring(dampingRatio = 0.94f, stiffness = 75f)
                )
            }
    }
    val topGlowAlpha = smoothAura.value
    if (topGlowAlpha > 0.006f) {
        val voiceBoost = smoothVoice.value
        val fixSoftFactor = if (!recording && (busy || voiceCleaning || anyDone)) 0.48f else 1f
        val baseMul = ((if (isDarkKb) 0.18f else 0.14f) * fixSoftFactor) + voiceBoost * (if (isDarkKb) 0.16f else 0.12f)
        val effectiveA = (topGlowAlpha * baseMul).coerceIn(0f, 0.40f)
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas
            val topBandH = (26.dp.toPx() + voiceBoost * 28.dp.toPx()).coerceAtMost(h * 0.42f)
            // Мягкая верхняя полоса свечения без жёсткого контура — плавно растёт от голоса
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to glowColor.copy(alpha = effectiveA * 0.92f),
                        0.48f to glowColor.copy(alpha = effectiveA * 0.34f),
                        1.0f to Color.Transparent
                    ),
                    startY = 0f,
                    endY = topBandH
                ),
                size = Size(w, topBandH)
            )
            // Мягкие светящиеся верхние углы (левый и правый) — плавно расширяются на речи
            val cornerR = (w * (0.30f + voiceBoost * 0.18f)).coerceAtMost(w * 0.52f)
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to glowLeft.copy(alpha = effectiveA * 1.12f),
                        0.50f to glowLeft.copy(alpha = effectiveA * 0.34f),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(0f, 0f),
                    radius = cornerR
                ),
                radius = cornerR,
                center = Offset(0f, 0f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to glowRight.copy(alpha = effectiveA * 1.12f),
                        0.50f to glowRight.copy(alpha = effectiveA * 0.34f),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(w, 0f),
                    radius = cornerR
                ),
                radius = cornerR,
                center = Offset(w, 0f)
            )
        }
    }

    // 2. Тонкий завершающий световой блик при успешной правке — мягко проходит по верху и гаснет
    val sp = sweepProgress.value
    if (anyDone && sp > 0.01f && sp < 0.99f) {
        val alpha = sin(sp * PI.toFloat()).coerceIn(0f, 1f) * 0.07f
        Canvas(Modifier.matchParentSize()) {
            val cx = size.width * (-0.2f + 1.4f * sp)
            val band = size.width * 0.35f
            val hBand = 48.dp.toPx().coerceAtMost(size.height * 0.35f)
            drawRect(
                Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, glowColor.copy(alpha = alpha), Color.Transparent),
                    startX = cx - band,
                    endX = cx + band
                ),
                size = Size(size.width, hBand)
            )
        }
    }

    // 3. Если верхняя строка отключена в настройках — показываем ту же единую капсулу сверху
    if (!headerShown) {
        AnimatedVisibility(
            visible = anyActive || lightVoiceActive,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, start = 16.dp, end = 16.dp),
            enter = fadeIn(tween(160)) + slideInVertically(spring(0.74f, 440f)) { -it / 2 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 2 }
        ) {
            if (lightVoiceActive && !anyActive) {
                LightweightVoiceBar(
                    recording = lightVoiceRecording,
                    recognizing = lightVoiceRecognizing,
                    rms = if (lightVoiceRecording) rms else 0f,
                    partialText = partialText,
                    permissionPrompt = permissionPrompt,
                    needsFallback = needsFallback,
                    errorMessage = errorMessage,
                    palette = palette,
                    font = font,
                    onStop = { onStopRecording?.invoke() },
                    onCancel = { onCancelRecording?.invoke() },
                    onRequestMic = { onRequestMic?.invoke() },
                    onOpenFallback = { onOpenFallback?.invoke() }
                )
            } else {
                AiHeaderStatusPill(
                    recording = recording,
                    rms = rms,
                    partialText = partialText,
                    busy = busy,
                    voiceCleaning = voiceCleaning,
                    done = anyDone,
                    errorMessage = errorMessage,
                    permissionPrompt = permissionPrompt,
                    needsFallback = needsFallback,
                    doneSeq = done + voiceDone,
                    statusLabel = statusLabel,
                    kumoStyle = kumoStyle,
                    palette = palette,
                    font = font,
                    onStopRecording = onStopRecording,
                    onCancelRecording = onCancelRecording,
                    onRequestMic = onRequestMic,
                    onOpenFallback = onOpenFallback
                )
            }
        }
    }
}

/** Индикатор загрузки M3 Expressive: фигура, которая вращается и перетекает между формами MaterialShapes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MorphIndicator(color: Color, modifier: Modifier) {
    LoadingIndicator(modifier = modifier, color = color)
}

/** Пароли и логины от службы автозаполнения: система сама рисует чипы, мы их только расставляем. */
@Composable
internal fun InlineSuggestionStrip(views: List<android.view.View>) {
    // подсказки автозаполнения рисует система на отдельной поверхности поверх окна: обрезка Compose на неё
    // не действует, и при прокрутке они наезжали на кнопки меню и микрофона. Поэтому без прокрутки:
    // показываем только те, что целиком помещаются, остальные уводим за пределы экрана
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    androidx.compose.ui.layout.Layout(
        content = {
            for (v in views) {
                key(v) {
                    androidx.compose.ui.viewinterop.AndroidView(
                        factory = { (v.parent as? android.view.ViewGroup)?.removeView(v); v },
                        modifier = Modifier.wrapContentSize()
                    )
                }
            }
        },
        modifier = Modifier.fillMaxWidth().height(40.dp).clipToBounds()
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            var x = 0
            var hidden = false
            for (p in placeables) {
                val y = (constraints.maxHeight - p.height) / 2
                if (!hidden && x + p.width <= constraints.maxWidth) {
                    p.place(x, y)
                    x += p.width + gap
                } else {
                    hidden = true
                    p.place(OFFSCREEN_PX, y)
                }
            }
        }
    }
}

/** Куда уводить подсказки, которые не поместились: за любой экран. */
private const val OFFSCREEN_PX = 100_000

/** Панель редактирования: курсор, выделение, копировать, вставить, отменить/повторить. Стрелки повторяются при удержании. */
@Composable
internal fun EditBar(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette) {
    val tint = LocalSkin.current?.buttons?.text ?: palette.onFunc
    BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp)) {
        val btnW = maxOf(36.dp, maxWidth / 14)
        Row(
            Modifier.fillMaxWidth().height(40.dp).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EditButton(Icons.Rounded.FirstPage, "home", tint, palette, actions, Modifier.width(btnW))
            EditButton(Icons.Rounded.SelectAll, "select_all", tint, palette, actions, Modifier.width(btnW))
            EditButton(Icons.Rounded.KeyboardArrowUp, "up", tint, palette, actions, Modifier.width(btnW), repeat = true)
            EditButton(Icons.Rounded.KeyboardArrowLeft, "left", tint, palette, actions, Modifier.width(btnW), repeat = true)
            EditButton(Icons.Rounded.TextFields, "select", tint, palette, actions, Modifier.width(btnW), selected = state.selectMode)
            EditButton(Icons.Rounded.KeyboardArrowRight, "right", tint, palette, actions, Modifier.width(btnW), repeat = true)
            EditButton(Icons.Rounded.KeyboardArrowDown, "down", tint, palette, actions, Modifier.width(btnW), repeat = true)
            EditButton(Icons.Rounded.ContentCut, "cut", tint, palette, actions, Modifier.width(btnW))
            EditButton(Icons.Rounded.ContentCopy, "copy", tint, palette, actions, Modifier.width(btnW))
            EditButton(Icons.Rounded.ContentPaste, "paste", tint, palette, actions, Modifier.width(btnW))
            EditButton(Icons.AutoMirrored.Rounded.Undo, "undo", tint, palette, actions, Modifier.width(btnW))
            EditButton(Icons.AutoMirrored.Rounded.Redo, "redo", tint, palette, actions, Modifier.width(btnW))
            EditButton(Icons.AutoMirrored.Rounded.Backspace, "backspace", tint, palette, actions, Modifier.width(btnW), repeat = true)
            EditButton(Icons.Rounded.LastPage, "end", tint, palette, actions, Modifier.width(btnW))
        }
    }
}

@Composable
private fun EditButton(
    icon: ImageVector,
    id: String,
    tint: Color,
    palette: KeyPalette,
    actions: KeyboardActions,
    modifier: Modifier,
    repeat: Boolean = false,
    selected: Boolean = false
) {
    val cActions by rememberUpdatedState(actions)
    var down by remember { mutableStateOf(false) }
    Box(
        modifier.height(40.dp)
            .pointerInput(id, repeat) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    down = true
                    cActions.editKey(id)
                    try {
                        if (repeat) {
                            // удержание стрелки — курсор едет дальше, всё быстрее
                            var delayMs = 380L
                            while (true) {
                                val up = withTimeoutOrNull(delayMs) { waitForUpOrCancellation() }
                                if (up != null) break
                                if (currentEvent.changes.none { it.pressed }) break
                                cActions.editKey(id)
                                delayMs = 60L
                            }
                        } else waitForUpOrCancellation()
                    } finally {
                        down = false
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape)
                .background(if (selected) palette.accent else if (down) tint.copy(alpha = 0.14f) else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = if (selected) palette.onAccent else tint, modifier = Modifier.size(21.dp))
        }
    }
}

/** Только что скопированное: нажатие вставляет, ✕ убирает. Как в Gboard. */
@Composable
internal fun ClipOfferStrip(entry: String, actions: KeyboardActions, palette: KeyPalette, font: FontFamily, secret: Boolean = false) {
    val image = !secret && ClipImages.isImage(entry)
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(19.dp)).background(palette.accentSoft)
                .clickable { actions.pasteClipOffer() }.padding(start = 6.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (image) {
                ClipThumb(entry, Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)), palette.func, maxPx = 96)
            } else {
                Box(Modifier.size(28.dp).clip(CircleShape).background(palette.accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ContentPaste, null, tint = palette.onAccent, modifier = Modifier.size(16.dp))
                }
            }
            Text(
                if (image) tr("Вставить картинку") else if (secret) tr("Вставить пароль") + "  ••••••••" else entry.replace('\n', ' '),
                color = palette.onAccentSoft, fontFamily = font, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier.size(34.dp).clip(CircleShape).clickable { actions.dismissClipOffer() },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Close, tr("Скрыть"), tint = palette.onFunc.copy(alpha = 0.7f), modifier = Modifier.size(18.dp)) }
    }
}

@Composable
internal fun OtpOfferStrip(otp: OtpOffer, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(19.dp)).background(palette.accent)
                .clickable { actions.commitOtp(otp.code) }.padding(start = 8.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.Password, null, tint = palette.onAccent, modifier = Modifier.size(18.dp))
            Text(
                tr("Код: {0}", otp.code),
                color = palette.onAccent,
                fontFamily = font,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                tr("Вставить"),
                color = palette.onAccent.copy(alpha = 0.85f),
                fontFamily = font,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier.size(34.dp).clip(CircleShape).clickable { actions.dismissOtp() },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Close, tr("Скрыть"), tint = palette.onFunc.copy(alpha = 0.7f), modifier = Modifier.size(18.dp)) }
    }
}

/** Подсказки как в Gboard и iOS: три слова через тонкие разделители, главное — жирное по центру. */
@Composable
internal fun PlainSuggestionStrip(
    chips: List<SuggestionChipModel>,
    actions: KeyboardActions,
    fg: Color,
    font: FontFamily,
    primaryFg: Color = fg,
    showDivider: Boolean = true,
    textGlow: Color? = null
) {
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until 3) {
            val chip = chips.getOrNull(i) ?: SuggestionChipModel.EMPTY
            val primary = i == 1
            if (i > 0 && showDivider) Box(Modifier.width(1.dp).height(20.dp).background(fg.copy(alpha = 0.18f)))
            val interaction = remember { MutableInteractionSource() }
            val down by interaction.collectIsPressedAsState()
            Box(
                modifier = Modifier
                    .weight(chipWeight(chip))
                    .fillMaxHeight()
                    .padding(vertical = 2.dp)
                    .clip(CircleShape)
                    .background(if (down) fg.copy(alpha = 0.1f) else Color.Transparent)
                    .combinedClickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = !chip.isEmpty,
                        onLongClick = { if (!chip.isEmoji) actions.forgetSuggestion(chip.commitWord) }
                    ) { actions.pickSuggestion(chip) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                if (!chip.isEmpty) {
                    FitText(
                        text = chip.displayText,
                        color = if (primary) primaryFg else fg.copy(alpha = if (textGlow != null) 0.94f else 0.82f),
                        font = font,
                        maxSize = if (chip.isEmoji) 22f else 16f,
                        weight = if (primary) FontWeight.SemiBold else FontWeight.Normal,
                        shadow = textGlow?.let { Shadow(it, Offset.Zero, 14f) }
                    )
                }
            }
        }
    }
}

/** Варианты китайского и японского ввода: прокручиваемая лента, первый вариант — главный (его вставит пробел). */
@Composable
internal fun CandidateStrip(candidates: List<String>, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val listState = rememberLazyListState()
    val plain = LocalSkin.current?.plainChips == true
    LaunchedEffect(candidates) { listState.scrollToItem(0) }
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth().height(40.dp).clip(CircleShape).background(if (plain) Color.Transparent else palette.func),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(horizontal = 4.dp)
    ) {
        itemsIndexed(candidates) { i, c ->
            val first = i == 0
            Box(
                Modifier.height(34.dp).clip(RoundedCornerShape(17.dp))
                    .background(if (first) palette.accentSoft else Color.Transparent)
                    .combinedClickable(onLongClick = { actions.forgetSuggestion(c) }) { actions.pickCandidate(i) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    c, color = if (first) palette.onAccentSoft else palette.onFunc, fontFamily = font,
                    fontSize = 18.sp, fontWeight = if (first) FontWeight.ExtraBold else FontWeight.SemiBold, maxLines = 1
                )
            }
        }
    }
}

/** Кнопка панели инструментов: встроенная, закреплённое действие плагина или кнопка скрипта. */
@Immutable
data class ToolDef(val id: String, val title: String, val slot: String?, val icon: ImageVector?, val spec: String?)

object Toolbar {
    /** Все кнопки в порядке по умолчанию. Читает состояние плагинов — вызывать из композиции или главного потока. */
    fun catalog(): List<ToolDef> = buildList {
        add(ToolDef("plugins", tr("Плагины"), "plugins", Icons.Rounded.Extension, null))
        for (p in PluginRepository.active) {
            p.actions.forEachIndexed { i, a ->
                if (a.pinned) add(ToolDef("pin:${p.id}#$i", tr(a.title), if (a.icon == "@layout_swap") "layout_swap" else null, null, a.icon))
            }
        }
        for (b in ScriptHost.buttons) if (b.toolbar) add(ToolDef("btn:${b.pluginId}:${b.id}", tr(b.title), null, null, b.icon))
        add(ToolDef("kumo_fix", tr("Кумо: Исправить текст"), "kumo_fix", Icons.Rounded.AutoFixHigh, null))
        add(ToolDef("translate", tr("Переводчик"), "translate", Icons.Rounded.Translate, null))
        add(ToolDef("ai_fix", tr("Исправить текст"), "ai_fix", Icons.Rounded.AutoFixHigh, null))
        add(ToolDef("gif", "GIF", "gif", Icons.Rounded.GifBox, null))
        add(ToolDef("clipboard", tr("Буфер обмена"), "clipboard", Icons.Rounded.ContentPaste, null))
        add(ToolDef("snippets", tr("Сниппеты"), "snippets", Icons.Rounded.Bookmarks, null))
        add(ToolDef("undo", tr("Отменить"), "undo", Icons.AutoMirrored.Rounded.Undo, null))
        add(ToolDef("redo", tr("Повторить действие"), "redo", Icons.AutoMirrored.Rounded.Redo, null))
        add(ToolDef("emoji", tr("Эмодзи"), "emoji", Icons.Rounded.EmojiEmotions, null))
        add(ToolDef("lang", tr("Язык"), "globe", Icons.Rounded.Language, null))
        add(ToolDef("one_handed", tr("Одна рука"), "one_handed", Icons.Rounded.SwapHoriz, null))
        add(ToolDef("floating", tr("Плавающая клавиатура"), "floating", Icons.Rounded.PictureInPictureAlt, null))
        add(ToolDef("incognito", tr("Инкогнито"), "incognito", Icons.Rounded.VisibilityOff, null))
        add(ToolDef("settings", tr("Настройки"), "settings", Icons.Rounded.Settings, null))
        add(ToolDef("hide", tr("Скрыть клавиатуру"), "hide", Icons.Rounded.KeyboardHide, null))
    }

    /** Сохранённый порядок; новые кнопки встают рядом со своими соседями по умолчанию. */
    fun arrange(available: List<String>, order: List<String>, hidden: Set<String>, includeHidden: Boolean = false): List<String> {
        val result = ArrayList<String>()
        for (id in order) if (id in available && id !in result) result += id
        available.forEachIndexed { i, id ->
            if (id in result) return@forEachIndexed
            val prev = available.subList(0, i).lastOrNull { it in result }
            result.add(if (prev == null) 0 else result.indexOf(prev) + 1, id)
        }
        return if (includeHidden) result else result.filter { it !in hidden }
    }

    fun visibleIds(settings: KeyboardSettings): List<String> {
        val available = catalog().map { it.id }
        val hidden = settings.toolbarHiddenSet
        val toolbarLayout = PluginRepository.toolbarArranger?.toolbarLayout
        return toolbarLayout?.arrange(available, settings.toolbarOrderList, hidden)
            ?: arrange(available, settings.toolbarOrderList, hidden)
    }

    fun hasVisibleItems(settings: KeyboardSettings): Boolean = visibleIds(settings).isNotEmpty()

    /** Видимые кнопки в новом порядке; скрытые остаются на своих местах в конце списка. */
    fun save(context: Context, visible: List<String>, hidden: Set<String>) {
        val all = visible + catalog().map { it.id }.filter { it in hidden && it !in visible }
        KeyboardPrefs.edit(context) { putString("toolbar_order", all.joinToString(",")) }
    }

    fun setHidden(context: Context, hidden: Set<String>) =
        KeyboardPrefs.edit(context) { putString("toolbar_hidden", hidden.joinToString(",")) }
}

/** Кэширует каталог кнопок панели функций на время неизменности плагинов и модов. */
@Composable
internal fun rememberToolbarCatalog(): List<ToolDef> {
    val active = PluginRepository.active
    val scriptButtons = ScriptHost.buttons
    return remember(active, scriptButtons) { Toolbar.catalog() }
}

/** Кэширует проверку наличия видимых кнопок панели функций (убирает повторные аллокации при рекомпозиции). */
@Composable
internal fun rememberHasToolbarItems(settings: KeyboardSettings): Boolean {
    val active = PluginRepository.active
    val scriptButtons = ScriptHost.buttons
    val arranger = PluginRepository.toolbarArranger
    return remember(settings.toolbarOrder, settings.toolbarHidden, active, scriptButtons, arranger) {
        Toolbar.hasVisibleItems(settings)
    }
}

/** Долгое нажатие на кнопку и перетаскивание меняет порядок; порядок также настраивается в настройках. */
@Composable
internal fun ToolbarPill(state: KeyboardState, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette) {
    val context = LocalContext.current
    val isolated = LocalKeyboardIsolated.current
    val chipStyle = LocalSkin.current?.chips
    val fg = chipStyle?.text ?: palette.onFunc
    val catalog = rememberToolbarCatalog()
    val byId = remember(catalog) { catalog.associateBy { it.id } }
    val toolbarLayout = PluginRepository.toolbarArranger?.toolbarLayout
    val ids = remember(catalog, settings.toolbarOrder, settings.toolbarHidden, toolbarLayout) {
        val available = catalog.map { it.id }
        val hidden = settings.toolbarHiddenSet
        toolbarLayout?.arrange(available, settings.toolbarOrderList, hidden)
            ?: Toolbar.arrange(available, settings.toolbarOrderList, hidden)
    }
    var order by remember(ids) { mutableStateOf(ids) }
    var dragging by remember(ids, toolbarLayout) { mutableStateOf<String?>(null) }
    var dragDx by remember(ids, toolbarLayout) { mutableFloatStateOf(0f) }
    var dragMoved by remember(ids, toolbarLayout) { mutableStateOf(false) }
    // отпускание после долгого нажатия/перетаскивания не считается нажатием
    var dragEndedAt by remember { mutableLongStateOf(0L) }
    val hidden = settings.toolbarHiddenSet

    fun longClickClipboard() {
        if (settings.clipboardQuickPaste) actions.togglePanel(ActivePanel.CLIPBOARD)
        else actions.quickPasteClipboard()
    }

    fun click(id: String) {
        if (dragging != null || SystemClock.uptimeMillis() - dragEndedAt < 400L) return
        when {
            id == "plugins" -> actions.togglePanel(ActivePanel.PLUGINS)
            id == "kumo_fix" -> actions.aiFix()
            id == "translate" -> actions.togglePanel(ActivePanel.TRANSLATE)
            id == "ai_fix" -> actions.togglePanel(ActivePanel.AI_WRITE)
            id == "gif" -> actions.togglePanel(ActivePanel.GIF)
            id == "clipboard" -> {
                if (settings.clipboardQuickPaste && state.panel != ActivePanel.CLIPBOARD) actions.quickPasteClipboard()
                else actions.togglePanel(ActivePanel.CLIPBOARD)
            }
            id == "snippets" -> actions.togglePanel(ActivePanel.SNIPPETS)
            id == "undo" -> actions.editKey("undo")
            id == "redo" -> actions.editKey("redo")
            id == "emoji" -> actions.togglePanel(ActivePanel.EMOJI)
            id == "lang" -> actions.switchLanguage()
            id == "one_handed" -> if (!isolated) {
                actions.keyTick()
                KeyboardPrefs.edit(context) { putString("one_handed", if (settings.oneHanded == "OFF") "RIGHT" else "OFF") }
            }
            id == "floating" -> if (!isolated) {
                actions.keyTick()
                KeyboardPrefs.edit(context) { putBoolean("floating_keyboard", !settings.floating) }
            }
            id == "incognito" -> if (!isolated) {
                actions.keyTick()
                KeyboardPrefs.edit(context) { putBoolean("incognito", !settings.incognito) }
                Toast.makeText(context, tr(if (settings.incognito) "Инкогнито выключено" else "Инкогнито: слова и буфер не запоминаются"), Toast.LENGTH_SHORT).show()
            }
            id == "settings" -> actions.openSettings()
            id == "hide" -> actions.hideKeyboard()
            id.startsWith("pin:") -> {
                val rest = id.removePrefix("pin:")
                actions.runPluginAction(rest.substringBeforeLast('#'), rest.substringAfterLast('#').toIntOrNull() ?: return)
            }
            id.startsWith("btn:") -> {
                val rest = id.removePrefix("btn:")
                actions.runScriptButton(rest.substringBefore(':'), rest.substringAfter(':'))
            }
        }
    }

    val scrollState = rememberScrollState()
    // жест — на всём ряду: координаты ряда не меняются, когда кнопки меняются местами
    BoxWithConstraints(Modifier.fillMaxWidth().height(44.dp).chipBackground(chipStyle, palette.func, CircleShape)) {
    val minWidth = maxWidth
    val count = order.size.coerceAtLeast(1)
    // Симметричная посадка при любом числе кнопок: подбираем точное целое число видимых слотов,
    // чтобы крайняя правая видимая кнопка стояла ровно так же, как крайняя левая, без половинного обрезания
    val padH = 6.dp
    val innerW = (maxWidth - padH * 2).coerceAtLeast(120.dp)
    val maxSlots = (innerW / 38.dp).toInt().coerceIn(4, 7)
    val visibleSlots = minOf(count, maxSlots)
    val scrollable = count > visibleSlots
    val gapDp = if (scrollable || count >= 6) 0.dp else 2.dp
    val avail = (innerW - gapDp * (visibleSlots - 1)).coerceAtLeast(0.dp)
    val btnW = (avail / visibleSlots).coerceIn(30.dp, 42.dp)
    val iconSize = if (btnW < 35.dp) 18.dp else 20.dp
    val step = with(LocalDensity.current) { (btnW + gapDp).toPx() }
    val gapPx = with(LocalDensity.current) { gapDp.toPx() }
    val cSettings by rememberUpdatedState(settings)
    Row(
        // кнопок мало — они стоят по центру; много — ряд прокручивается с мягким затуханием у краёв
        modifier = Modifier
            .fillMaxHeight()
            .then(
                if (scrollable) Modifier
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        val fadeW = 14.dp.toPx().coerceAtMost(size.width * 0.14f)
                        if (scrollState.canScrollBackward && fadeW > 1f) {
                            drawRect(
                                brush = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, fadeW),
                                size = Size(fadeW, size.height),
                                blendMode = BlendMode.DstIn
                            )
                        }
                        if (scrollState.canScrollForward && fadeW > 1f) {
                            drawRect(
                                brush = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - fadeW, size.width),
                                topLeft = Offset(size.width - fadeW, 0f),
                                size = Size(fadeW, size.height),
                                blendMode = BlendMode.DstIn
                            )
                        }
                    }
                else Modifier
            )
            .horizontalScroll(scrollState)
            .widthIn(min = minWidth)
            .padding(horizontal = padH)
            .pointerInput(ids, toolbarLayout, step) {
                if (toolbarLayout != null) return@pointerInput
                detectDragGesturesAfterLongPress(
                    onDragStart = start@{ at ->
                        val used = order.size * step - gapPx
                        val offset = max(0f, (size.width - used) / 2f)
                        val i = ((at.x - offset) / step).toInt()
                        dragging = order.getOrNull(i) ?: return@start
                        dragDx = 0f
                        dragMoved = false
                        actions.keyTick()
                    },
                    onDrag = drag@{ change, amount ->
                        val id = dragging ?: return@drag
                        change.consume()
                        dragDx += amount.x
                        if (abs(dragDx) > 4f) dragMoved = true
                        val cur = order.indexOf(id)
                        if (dragDx > step / 2f && cur in 0 until order.lastIndex) {
                            order = order.toMutableList().also { java.util.Collections.swap(it, cur, cur + 1) }
                            dragDx -= step
                            dragMoved = true
                            actions.keyTick()
                        } else if (dragDx < -step / 2f && cur > 0) {
                            order = order.toMutableList().also { java.util.Collections.swap(it, cur, cur - 1) }
                            dragDx += step
                            dragMoved = true
                            actions.keyTick()
                        }
                    },
                    onDragEnd = {
                        val dragged = dragging
                        val moved = dragMoved
                        dragging = null
                        dragDx = 0f
                        dragMoved = false
                        dragEndedAt = SystemClock.uptimeMillis()
                        if (dragged != null) {
                            if (moved) {
                                if (!isolated) Toolbar.save(context, order, hidden)
                            } else if (dragged == "clipboard") {
                                if (cSettings.clipboardQuickPaste) actions.togglePanel(ActivePanel.CLIPBOARD)
                                else actions.quickPasteClipboard()
                            }
                        }
                    },
                    onDragCancel = {
                        dragging = null
                        dragDx = 0f
                        dragMoved = false
                        dragEndedAt = SystemClock.uptimeMillis()
                    }
                )
            },
        horizontalArrangement = Arrangement.spacedBy(gapDp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (id in order) {
            val def = byId[id] ?: continue
            key(id) {
                val selected = when (id) {
                    "plugins" -> state.panel == ActivePanel.PLUGINS
                    "kumo_fix" -> state.aiBusy
                    "translate" -> state.panel == ActivePanel.TRANSLATE
                    "ai_fix" -> state.panel == ActivePanel.AI_WRITE || state.panel == ActivePanel.AI_PROMPT
                    "gif" -> state.panel == ActivePanel.GIF || state.panel == ActivePanel.GIF_SEARCH
                    "clipboard" -> state.panel == ActivePanel.CLIPBOARD
                    "snippets" -> state.panel == ActivePanel.SNIPPETS
                    "emoji" -> state.panel == ActivePanel.EMOJI || state.panel == ActivePanel.EMOJI_SEARCH
                    "one_handed" -> settings.oneHanded != "OFF"
                    "floating" -> settings.floating
                    "incognito" -> settings.incognito
                    else -> false
                }
                val isDrag = dragging == id
                Box(
                    Modifier
                        .zIndex(if (isDrag) 1f else 0f)
                        .graphicsLayer {
                            if (isDrag) {
                                translationX = dragDx
                                scaleX = 1.18f
                                scaleY = 1.18f
                            }
                        }
                ) {
                    ToolButton(
                        def, selected || isDrag, palette, fg, btnW, iconSize,
                        onLongClick = if (toolbarLayout != null && id == "clipboard") ({ longClickClipboard() }) else null
                    ) { click(id) }
                }
            }
        }
    }
    }
}

@Composable
internal fun ToolButton(
    def: ToolDef,
    selected: Boolean,
    palette: KeyPalette,
    tint: Color,
    width: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val color by animateColorAsState(if (selected) palette.onAccent else tint, tween(160), label = "toolFg")
    val eyeColor = if (selected) palette.accent else palette.func
    Box(
        modifier = Modifier
            .toolHighlight(selected, palette.accent, width)
            .let {
                if (onLongClick != null) it.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                else it.clickable(onClick = onClick)
            },
        contentAlignment = Alignment.Center
    ) {
        val slot = def.slot
        when {
            def.id == "kumo_fix" -> KumoGlyphIcon(tint = color, eyeColor = eyeColor, modifier = Modifier.size(iconSize + 2.dp))
            slot != null && def.icon != null -> SlotIcon(slot, color, iconSize) { Icon(def.icon, def.title, tint = color, modifier = Modifier.size(iconSize)) }
            def.spec != null -> SpecIcon(def.spec, color, iconSize)
            def.icon != null -> Icon(def.icon, def.title, tint = color, modifier = Modifier.size(iconSize))
        }
    }
}

@Composable
internal fun ToolIcon(icon: ImageVector, selected: Boolean, palette: KeyPalette, tint: Color = palette.onFunc, onClick: () -> Unit) {
    val color by animateColorAsState(if (selected) palette.onAccent else tint, tween(160), label = "toolFg")
    Box(
        modifier = Modifier.toolHighlight(selected, palette.accent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
    }
}

/**
 * Кнопка панели в «таблетке» 44 dp: подсветка выбранной — тоже таблетка с отступом 4 dp, то есть повторяет
 * скругление панели и у краёв не торчит квадратом. Появляется пружинкой из центра, а не скачком.
 */
@Composable
private fun Modifier.toolHighlight(selected: Boolean, accent: Color, width: Dp = 40.dp): Modifier {
    val t by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 700f), label = "toolSel")
    return this
        .size(width = width, height = 36.dp)
        .clip(CircleShape)
        .drawBehind {
            if (t > 0.01f) {
                val s = 0.6f + 0.4f * t
                val w = size.width * s
                val h = size.height * s
                drawRoundRect(
                    accent.copy(alpha = accent.alpha * t.coerceIn(0f, 1f)),
                    topLeft = Offset((size.width - w) / 2f, (size.height - h) / 2f),
                    size = Size(w, h), cornerRadius = CornerRadius(h / 2f)
                )
            }
        }
}

@Composable
internal fun ToolText(text: String, tint: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(width = 40.dp, height = 36.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = tint, fontSize = if (text.length > 2) 11.sp else 17.sp, maxLines = 1, fontWeight = FontWeight.Bold)
    }
}

/** Доля ширины подсказки: длинное слово (до 1,8×) теснит короткие, чтобы не обрезаться. */
private fun chipWeight(chip: SuggestionChipModel): Float =
    if (chip.isEmpty) 0.8f else (chip.displayText.length / 7f).coerceIn(1f, 1.8f)

/**
 * Подсказка целиком: если слово не влезает, шрифт плавно уменьшается (до 10 sp), и только потом — «…».
 * Раньше длинные подсказки просто обрезались.
 */
@Composable
private fun FitText(text: String, color: Color, font: FontFamily, maxSize: Float, weight: FontWeight, shadow: Shadow? = null) {
    androidx.compose.foundation.text.BasicText(
        text = text,
        style = androidx.compose.ui.text.TextStyle(color = color, fontFamily = font, fontWeight = weight, fontSize = maxSize.sp, shadow = shadow),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = if (text.length >= 11) {
            androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = maxSize.sp, stepSize = 1.sp)
        } else null
    )
}
