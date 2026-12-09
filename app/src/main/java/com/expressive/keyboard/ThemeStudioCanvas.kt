@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class
)

package com.expressive.keyboard

import android.view.inputmethod.EditorInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal data class StudioKeyHit(
    val index: Int,
    val type: KeyType,
    val label: String,
    val rowIndex: Int,
    val rect: Rect
)

internal fun defaultSelectorForKey(hit: StudioKeyHit): String = when (hit.type) {
    KeyType.SHIFT -> "shift"
    KeyType.BACKSPACE -> "backspace"
    KeyType.MODE_SYMBOLS, KeyType.SYMBOLS_PAGE -> "mode"
    KeyType.GLOBE -> "globe"
    KeyType.STICKERS -> "emoji"
    KeyType.SPACE -> "space"
    KeyType.ENTER -> "enter"
    KeyType.CHARACTER -> when {
        hit.label.length == 1 && hit.label[0].isDigit() -> "digit"
        hit.label.length == 1 && !hit.label[0].isLetterOrDigit() -> "punct"
        else -> "letter"
    }
    KeyType.SPACER -> "*"
}

private object StudioPopupOwner

private fun isCyrillicLanguage(lang: KeyboardLanguage): Boolean =
    lang.id.startsWith("ru") || lang.id.startsWith("uk") || lang.id.startsWith("be") || lang.id.startsWith("kk")

private fun sampleSuggestionsFor(lang: KeyboardLanguage): List<SuggestionChipModel> {
    val words = if (isCyrillicLanguage(lang)) listOf("как", "привет", "дела") else listOf("hello", "world", "great")
    return listOf(
        SuggestionChipModel(words[0], words[0], isPrimary = false),
        SuggestionChipModel(words[1], words[1], isPrimary = true),
        SuggestionChipModel(words[2], words[2], isPrimary = false)
    )
}

private fun studioMatchesSelector(selector: String, type: KeyType, rawLabel: String, rowIndex: Int): Boolean {
    if (type == KeyType.SPACER) return false
    return when {
        selector == "*" -> true
        selector == "letter" -> type == KeyType.CHARACTER
        selector == "digit" -> type == KeyType.CHARACTER && rawLabel.length == 1 && rawLabel[0].isDigit()
        selector == "punct" -> type == KeyType.CHARACTER && rawLabel.length == 1 && !rawLabel[0].isLetterOrDigit()
        selector == "func" -> type in setOf(
            KeyType.SHIFT, KeyType.BACKSPACE, KeyType.MODE_SYMBOLS,
            KeyType.SYMBOLS_PAGE, KeyType.GLOBE, KeyType.STICKERS
        )
        selector == "shift" -> type == KeyType.SHIFT
        selector == "backspace" -> type == KeyType.BACKSPACE
        selector == "mode" -> type == KeyType.MODE_SYMBOLS || type == KeyType.SYMBOLS_PAGE
        selector == "globe" -> type == KeyType.GLOBE
        selector == "emoji" -> type == KeyType.STICKERS
        selector == "space" -> type == KeyType.SPACE
        selector == "enter" || selector.startsWith("enter:") -> type == KeyType.ENTER
        selector.startsWith("row:") -> selector.removePrefix("row:").toIntOrNull() == rowIndex
        selector.startsWith("key:") -> type == KeyType.CHARACTER && rawLabel.equals(selector.removePrefix("key:"), ignoreCase = true)
        selector.startsWith("keys:") -> {
            if (type != KeyType.CHARACTER) false
            else selector.removePrefix("keys:").split(',').any { it.trim().equals(rawLabel, ignoreCase = true) }
        }
        else -> false
    }
}

private fun holderRectIn(root: LayoutCoordinates?, holder: CoordsHolder): Rect? {
    val r = root ?: return null
    val c = holder.coords ?: return null
    val pos = r.safePositionOf(c) ?: return null
    val sz = c.size
    if (sz.width <= 0 || sz.height <= 0) return null
    return Rect(pos, Size(sz.width.toFloat(), sz.height.toFloat()))
}

private fun dropLastCodePoint(s: String): String {
    if (s.isEmpty()) return s
    val lastIdx = s.length - 1
    return if (lastIdx > 0 && Character.isLowSurrogate(s[lastIdx]) && Character.isHighSurrogate(s[lastIdx - 1])) {
        s.substring(0, lastIdx - 1)
    } else {
        s.substring(0, lastIdx)
    }
}

private fun catmullRomSpline(controlPoints: List<Offset>, totalSamples: Int): List<Offset> {
    if (controlPoints.size < 2) return controlPoints
    val n = controlPoints.size
    val segments = n - 1
    val out = ArrayList<Offset>(totalSamples)
    for (i in 0 until totalSamples) {
        val u = i.toFloat() / (totalSamples - 1).coerceAtLeast(1) * segments
        val seg = u.toInt().coerceIn(0, segments - 1)
        val t = (u - seg).coerceIn(0f, 1f)
        val p0 = controlPoints[(seg - 1).coerceAtLeast(0)]
        val p1 = controlPoints[seg]
        val p2 = controlPoints[(seg + 1).coerceAtMost(n - 1)]
        val p3 = controlPoints[(seg + 2).coerceAtMost(n - 1)]
        val t2 = t * t
        val t3 = t2 * t
        val x = 0.5f * (
            (2f * p1.x) +
                (-p0.x + p2.x) * t +
                (2f * p0.x - 5f * p1.x + 4f * p2.x - p3.x) * t2 +
                (-p0.x + 3f * p1.x - 3f * p2.x + p3.x) * t3
            )
        val y = 0.5f * (
            (2f * p1.y) +
                (-p0.y + p2.y) * t +
                (2f * p0.y - 5f * p1.y + 4f * p2.y - p3.y) * t2 +
                (-p0.y + 3f * p1.y - 3f * p2.y + p3.y) * t3
            )
        out.add(Offset(x, y))
    }
    return out
}

@Composable
internal fun ThemeStudioCanvas(
    skin: KeyboardSkin?,
    settings: KeyboardSettings,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    clipShape: Shape = RoundedCornerShape(20.dp),
    onKeyTapped: ((StudioKeyHit?) -> Unit)? = null
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val density = LocalDensity.current
    val cs = MaterialTheme.colorScheme

    val json = ThemeStudio.json
    val editDark = ThemeStudio.editDark
    val previewMode = ThemeStudio.previewMode
    val canvasMode = ThemeStudio.canvasMode
    val selectedTarget = ThemeStudio.selectedTarget
    val selectedOrbIndex = ThemeStudio.selectedOrbIndex
    val editableOrbs = remember(json, editDark) { ThemeStudio.orbs(editDark) }
    val filesMap = remember(json) { ThemeStudio.filesMap() }
    val pluginId = remember(json) { ThemeStudio.pluginId() }
    val imageAsset = skin?.image?.asset
    val imageAssetHash = remember(imageAsset, filesMap) { imageAsset?.let { filesMap[it]?.hashCode() } ?: 0 }
    val fontAsset = skin?.customFont
    val fontAssetHash = remember(fontAsset, filesMap) { fontAsset?.let { filesMap[it]?.hashCode() } ?: 0 }

    val themeImage by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = imageAsset,
        key2 = imageAssetHash,
        key3 = pluginId
    ) {
        val asset = imageAsset
        value = if (asset.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            ThemeAssets.decodeImage(context, pluginId, filesMap, asset, maxSide = 1280)
        }
    }

    val themeFont by produceState<FontFamily?>(
        initialValue = null,
        key1 = fontAsset,
        key2 = fontAssetHash,
        key3 = pluginId
    ) {
        val asset = fontAsset
        value = if (asset.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            ThemeAssets.decodeFont(context, pluginId, filesMap, asset)
        }
    }

    val enabledLanguages = remember(settings.languages, Languages.extra) {
        Languages.enabled(settings).ifEmpty { listOf(KeyboardLanguage.RU) }
    }
    val previewLanguages = remember(enabledLanguages) {
        if (enabledLanguages.size >= 2) enabledLanguages
        else {
            val extra = if (enabledLanguages.first().id == KeyboardLanguage.EN.id) KeyboardLanguage.RU else KeyboardLanguage.EN
            enabledLanguages + extra
        }
    }

    var typedPreview by remember { mutableStateOf("") }

    val studioState = remember {
        val firstLang = previewLanguages.first()
        KeyboardState().apply {
            instantUi = false
            language = firstLang
            fieldEmpty = false
            toolsDismissed = true
            suggestions = sampleSuggestionsFor(firstLang)
            clipboard.addAll(
                listOf(
                    tr("Привет! Как дела?"),
                    tr("Expressive Keyboard — студия тем"),
                    "material.io/design"
                )
            )
            pinnedClips.add(tr("Expressive Keyboard — студия тем"))
        }
    }
    LaunchedEffect(previewLanguages) {
        if (previewLanguages.none { it.id == studioState.language.id }) {
            val next = previewLanguages.first()
            studioState.language = next
            studioState.suggestions = sampleSuggestionsFor(next)
        }
    }
    val studioBounds = remember { StudioBoundsRegistry() }
    val popupController = remember { PopupController() }
    val glideController = remember { GlideController() }

    val voice = remember(context) {
        VoiceInput(context, onResult = { text ->
            val sep = if (typedPreview.isNotEmpty() && !typedPreview.endsWith(" ") && !typedPreview.endsWith("\n")) " " else ""
            typedPreview = (typedPreview + sep + text).takeLast(160)
        })
    }
    DisposableEffect(voice) {
        onDispose { voice.release() }
    }
    LaunchedEffect(context) {
        EmojiCatalog.warmUp(context, now = true)
    }

    val currentSettingsRef = rememberUpdatedState(settings)
    val currentSkinRef = rememberUpdatedState(skin)
    val currentLangsRef = rememberUpdatedState(previewLanguages)
    val currentViewRef = rememberUpdatedState(hostView)

    val studioActions = remember(studioState, voice, context) {
        val impl = object : KeyboardActions {
            private fun feedbackSettings(): KeyboardSettings {
                val base = currentSettingsRef.value
                val sk = currentSkinRef.value
                val themeSound = sk?.soundStyle?.takeIf { it.isNotBlank() }
                val themeHaptic = sk?.hapticMode?.takeIf { it.isNotBlank() }
                return base.copy(
                    soundEnabled = base.soundEnabled || themeSound != null,
                    soundVolume = max(base.soundVolume, 0.7f),
                    soundStyle = themeSound ?: base.soundStyle,
                    hapticsEnabled = base.hapticsEnabled || themeHaptic != null,
                    hapticMode = themeHaptic ?: base.hapticMode
                )
            }

            private fun appendText(text: String) {
                when (studioState.panel) {
                    ActivePanel.EMOJI_SEARCH -> studioState.emojiQuery = (studioState.emojiQuery + text).take(60)
                    ActivePanel.GIF_SEARCH -> studioState.gifQuery = (studioState.gifQuery + text).take(60)
                    ActivePanel.TRANSLATE -> {
                        val pos = studioState.translatorCursor.coerceIn(0, studioState.translatorInput.length)
                        val cur = studioState.translatorInput
                        studioState.translatorInput = cur.substring(0, pos) + text + cur.substring(pos)
                        studioState.translatorCursor = pos + text.length
                    }
                    else -> {
                        typedPreview = (typedPreview + text).takeLast(160)
                    }
                }
            }

            private fun deleteOne() {
                when (studioState.panel) {
                    ActivePanel.EMOJI_SEARCH -> studioState.emojiQuery = dropLastCodePoint(studioState.emojiQuery)
                    ActivePanel.GIF_SEARCH -> studioState.gifQuery = dropLastCodePoint(studioState.gifQuery)
                    ActivePanel.TRANSLATE -> {
                        val pos = studioState.translatorCursor.coerceIn(0, studioState.translatorInput.length)
                        if (pos > 0) {
                            val before = dropLastCodePoint(studioState.translatorInput.substring(0, pos))
                            studioState.translatorInput = before + studioState.translatorInput.substring(pos)
                            studioState.translatorCursor = before.length
                        }
                    }
                    else -> typedPreview = dropLastCodePoint(typedPreview)
                }
            }

            private fun selectLanguage(lang: KeyboardLanguage) {
                if (studioState.symbolsPage != 0) studioState.symbolsPage = 0
                if (studioState.panel != ActivePanel.KEYBOARD) studioState.panel = ActivePanel.KEYBOARD
                studioState.language = lang
                studioState.suggestions = sampleSuggestionsFor(lang)
            }

            private fun cycleLanguage(delta: Int) {
                val langs = currentLangsRef.value
                if (langs.isEmpty()) return
                val curIdx = langs.indexOfFirst { it.id == studioState.language.id }.coerceAtLeast(0)
                val next = langs[((curIdx + delta) % langs.size + langs.size) % langs.size]
                selectLanguage(next)
            }

            override fun keyDown(key: KeyModel) {
                val special = key.type != KeyType.CHARACTER
                val sk = currentSkinRef.value
                val keySound = sk?.styleFor(key.type, key.label)?.sound
                var soundOverride: String? = null
                var soundFile: java.io.File? = null
                if (!keySound.isNullOrBlank()) {
                    if (keySound.startsWith("asset:")) {
                        soundFile = ThemeAssets.decodeSoundFile(
                            context,
                            ThemeStudio.pluginId(),
                            ThemeStudio.filesMap(),
                            keySound.removePrefix("asset:")
                        )
                    } else {
                        soundOverride = keySound
                    }
                }
                val fb = feedbackSettings().let {
                    if (!keySound.isNullOrBlank()) it.copy(soundEnabled = true) else it
                }
                HapticsEngine.keyPress(
                    context,
                    currentViewRef.value,
                    fb,
                    special,
                    keySoundOverride = soundOverride,
                    keySoundFile = soundFile
                )
            }

            override fun keyUp() {
                HapticsEngine.release(context, currentViewRef.value, feedbackSettings())
            }

            override fun keyTick() {
                HapticsEngine.tick(context, currentViewRef.value, feedbackSettings())
            }

            override fun commitKey(key: KeyModel, text: String) {
                when (key.type) {
                    KeyType.SHIFT -> {
                        studioState.shift = when (studioState.shift) {
                            ShiftState.OFF -> ShiftState.SINGLE
                            ShiftState.SINGLE -> ShiftState.CAPS_LOCK
                            ShiftState.CAPS_LOCK -> ShiftState.OFF
                        }
                    }
                    KeyType.MODE_SYMBOLS -> {
                        studioState.symbolsPage = if (studioState.symbolsPage == 0) 1 else 0
                        if (studioState.panel != ActivePanel.KEYBOARD) studioState.panel = ActivePanel.KEYBOARD
                    }
                    KeyType.SYMBOLS_PAGE -> {
                        studioState.symbolsPage = if (studioState.symbolsPage == 1) 2 else 1
                    }
                    KeyType.BACKSPACE -> deleteOne()
                    KeyType.SPACE -> {
                        appendText(" ")
                        if (studioState.shift == ShiftState.SINGLE) studioState.shift = ShiftState.OFF
                    }
                    KeyType.ENTER -> {
                        if (studioState.panel == ActivePanel.EMOJI_SEARCH) {
                            studioState.panel = ActivePanel.EMOJI
                        } else if (studioState.panel == ActivePanel.GIF_SEARCH) {
                            studioState.panel = ActivePanel.GIF
                        } else {
                            appendText("\n")
                        }
                        if (studioState.shift == ShiftState.SINGLE) studioState.shift = ShiftState.OFF
                    }
                    KeyType.GLOBE -> {
                        val langs = currentLangsRef.value
                        val chosen = if (text != "globe") langs.firstOrNull { it.label == text } else null
                        if (chosen != null) selectLanguage(chosen) else cycleLanguage(1)
                    }
                    KeyType.STICKERS -> {
                        togglePanel(ActivePanel.EMOJI)
                    }
                    KeyType.CHARACTER -> {
                        if (text.isNotEmpty()) appendText(text)
                        if (studioState.shift == ShiftState.SINGLE) studioState.shift = ShiftState.OFF
                    }
                    KeyType.SPACER -> Unit
                }
            }

            override fun swipeSpace(direction: Int) = cycleLanguage(if (direction >= 0) 1 else -1)
            override fun swipeSpaceVertical(direction: Int) = cycleLanguage(if (direction >= 0) 1 else -1)
            override fun switchLanguage() = cycleLanguage(1)
            override fun globeHold() = cycleLanguage(1)
            override fun spaceHold() = cycleLanguage(1)

            override fun pickSuggestion(chip: SuggestionChipModel) {
                if (chip.isEmpty) return
                val word = chip.commitWord
                if (typedPreview.isNotEmpty() && !typedPreview.endsWith(" ") && !typedPreview.endsWith("\n")) {
                    val lastSpace = max(typedPreview.lastIndexOf(' '), typedPreview.lastIndexOf('\n'))
                    val prefix = if (lastSpace >= 0) typedPreview.substring(0, lastSpace + 1) else ""
                    typedPreview = (prefix + word + " ").takeLast(160)
                } else {
                    typedPreview = (typedPreview + word + " ").takeLast(160)
                }
            }

            override fun commitText(text: String) {
                if (text.isNotEmpty()) appendText(text)
            }

            override fun commitEmoji(emoji: String) {
                if (emoji.isNotEmpty()) appendText(emoji)
            }

            override fun deleteBackward() = deleteOne()
            override fun commitGif(gif: TenorGifResult) = Unit

            override fun headerMenu() {
                if (studioState.panel != ActivePanel.KEYBOARD) {
                    studioState.panel = ActivePanel.KEYBOARD
                    studioState.toolbarOpen = false
                } else {
                    studioState.toolbarOpen = !studioState.toolbarOpen
                }
            }

            override fun togglePanel(panel: ActivePanel) {
                if (studioState.panel == panel) {
                    studioState.panel = ActivePanel.KEYBOARD
                } else {
                    studioState.panel = panel
                    studioState.toolbarOpen = false
                }
            }

            override fun toggleVoice() {
                if (voice.listening) voice.stop() else voice.start(studioState.language, studioState.rambler)
            }

            override fun openSettings() = Unit
            override fun openVoiceFallback() = Unit
            override fun hideKeyboard() = Unit

            override fun clearClipboard() {
                studioState.clipboard.removeAll { it !in studioState.pinnedClips }
            }

            override fun insertTranslation() {
                val res = studioState.translatorResult.ifBlank { studioState.translatorInput }
                if (res.isNotBlank()) {
                    typedPreview = (typedPreview + res).takeLast(160)
                    studioState.translatorInput = ""
                    studioState.translatorCursor = 0
                }
            }

            override fun setTranslatorCursor(pos: Int) {
                studioState.translatorCursor = pos.coerceIn(0, studioState.translatorInput.length)
            }

            override fun commitSymbol(text: String) {
                if (text.isNotEmpty()) appendText(text)
            }

            override fun runPluginAction(pluginId: String, index: Int) = Unit

            override fun replaceLast(old: String, new: String) {
                if (old.isNotEmpty() && typedPreview.endsWith(old)) {
                    typedPreview = (typedPreview.dropLast(old.length) + new).takeLast(160)
                } else if (new.isNotEmpty()) {
                    appendText(new)
                }
            }

            override fun commitGlide(path: List<Offset>, keys: Map<Char, Offset>, keyWidth: Float, tapLetter: String?, timesMs: List<Double>?) {
                if (path.size < 2 || keys.isEmpty()) return
                val sampled = GlideDecoder.resample(path, 10)
                val chars = StringBuilder()
                var lastCh: Char? = null
                for (pt in sampled) {
                    var bestCh: Char? = null
                    var bestD = Float.MAX_VALUE
                    for ((ch, pos) in keys) {
                        val d = (pos - pt).getDistance()
                        if (d < bestD) {
                            bestD = d
                            bestCh = ch
                        }
                    }
                    if (bestCh != null && bestCh != lastCh && bestD <= keyWidth * 1.15f) {
                        chars.append(bestCh)
                        lastCh = bestCh
                    }
                }
                val word = chars.toString()
                if (word.isNotEmpty()) {
                    if (!tapLetter.isNullOrEmpty() && typedPreview.endsWith(tapLetter)) {
                        typedPreview = typedPreview.dropLast(tapLetter.length)
                    }
                    val sep = if (typedPreview.isNotEmpty() && !typedPreview.endsWith(" ") && !typedPreview.endsWith("\n")) " " else ""
                    val formatted = if (studioState.shift != ShiftState.OFF) word.replaceFirstChar { it.uppercase() } else word
                    typedPreview = (typedPreview + sep + formatted + " ").takeLast(160)
                    if (studioState.shift == ShiftState.SINGLE) studioState.shift = ShiftState.OFF
                }
            }

            override fun switchKeyboard() = cycleLanguage(1)
            override fun runScriptButton(pluginId: String, id: String) = Unit

            override fun removeClip(text: String) {
                studioState.clipboard.remove(text)
                studioState.pinnedClips.remove(text)
            }

            override fun togglePinClip(text: String) {
                if (text in studioState.pinnedClips) studioState.pinnedClips.remove(text)
                else studioState.pinnedClips.add(text)
            }

            override fun forgetSuggestion(word: String) = Unit

            override fun commitClip(entry: String) {
                if (entry.isNotEmpty()) {
                    appendText(entry)
                    studioState.panel = ActivePanel.KEYBOARD
                }
            }

            override fun quickPasteClipboard() {
                studioState.clipboard.firstOrNull()?.let { commitClip(it) }
            }

            override fun backspaceSelectDone(delete: Boolean) {
                if (delete) {
                    val trimmed = typedPreview.trimEnd()
                    val cut = max(trimmed.lastIndexOf(' '), trimmed.lastIndexOf('\n'))
                    typedPreview = if (cut >= 0) trimmed.substring(0, cut + 1) else ""
                }
            }
        }
        SafeActions(impl) {}
    }

    // Sync selected enter:* selector -> live Enter key icon and style
    LaunchedEffect(selectedTarget) {
        val sel = (selectedTarget as? StudioTarget.KeyGroup)?.selector?.lowercase()
        studioState.enterAction = when (sel) {
            "enter:search" -> EditorInfo.IME_ACTION_SEARCH
            "enter:send" -> EditorInfo.IME_ACTION_SEND
            "enter:done" -> EditorInfo.IME_ACTION_DONE
            "enter:go" -> EditorInfo.IME_ACTION_GO
            "enter:next" -> EditorInfo.IME_ACTION_NEXT
            "enter:previous" -> EditorInfo.IME_ACTION_PREVIOUS
            "enter:newline" -> ENTER_NEWLINE
            else -> EditorInfo.IME_ACTION_UNSPECIFIED
        }
    }

    // Track last measured root size so POPUP / TRAIL re-anchor cleanly on expand/collapse
    var measuredRootSize by remember { mutableStateOf(IntSize.Zero) }

    // Sync ThemeStudio.previewMode -> real KeyboardState / PopupController / GlideController
    LaunchedEffect(previewMode, canvasMode) {
        when (previewMode) {
            StudioPreviewMode.NORMAL -> {
                studioState.panel = ActivePanel.KEYBOARD
                studioState.shift = ShiftState.OFF
                studioState.symbolsPage = 0
                studioState.toolbarOpen = false
                popupController.clear()
                glideController.trail.clear()
            }
            StudioPreviewMode.SHIFT -> {
                studioState.panel = ActivePanel.KEYBOARD
                studioState.shift = ShiftState.SINGLE
                studioState.symbolsPage = 0
                studioState.toolbarOpen = false
                popupController.clear()
                glideController.trail.clear()
            }
            StudioPreviewMode.SYMBOLS -> {
                studioState.panel = ActivePanel.KEYBOARD
                studioState.shift = ShiftState.OFF
                studioState.symbolsPage = 1
                studioState.toolbarOpen = false
                popupController.clear()
                glideController.trail.clear()
            }
            StudioPreviewMode.PANEL -> {
                studioState.panel = ActivePanel.EMOJI
                studioState.toolbarOpen = false
                popupController.clear()
                glideController.trail.clear()
            }
            StudioPreviewMode.POPUP -> {
                studioState.panel = ActivePanel.KEYBOARD
                studioState.shift = ShiftState.OFF
                studioState.symbolsPage = 0
                studioState.toolbarOpen = false
                glideController.trail.clear()
            }
            StudioPreviewMode.TRAIL -> {
                studioState.panel = ActivePanel.KEYBOARD
                studioState.shift = ShiftState.OFF
                studioState.symbolsPage = 0
                studioState.toolbarOpen = false
                popupController.clear()
            }
        }
    }

    // Populate real PopupLayer / GlideTrailLayer from actual measured key coordinates
    LaunchedEffect(previewMode, studioState.language, studioBounds.keys.size, measuredRootSize, expanded) {
        if (previewMode != StudioPreviewMode.POPUP && previewMode != StudioPreviewMode.TRAIL) return@LaunchedEffect

        var layerCoords = studioBounds.layer.coords
        var attempts = 0
        while ((layerCoords == null || !layerCoords.isAttached || studioBounds.keys.isEmpty()) && attempts < 8) {
            withFrameNanos { }
            layerCoords = studioBounds.layer.coords
            attempts++
        }
        // One extra frame so newly laid-out keys finish onGloballyPositioned
        withFrameNanos { }
        layerCoords = studioBounds.layer.coords ?: return@LaunchedEffect
        if (!layerCoords.isAttached) return@LaunchedEffect

        if (previewMode == StudioPreviewMode.POPUP) {
            val charKeys = studioBounds.keys.filter { it.key.type == KeyType.CHARACTER && it.holder.coords?.isAttached == true }
            if (charKeys.isEmpty()) return@LaunchedEffect
            val row1Keys = charKeys.filter { it.rowIndex == 1 }.ifEmpty { charKeys }
            val preferred = row1Keys.firstOrNull { it.label.equals("е", true) || it.label.equals("e", true) }
                ?: row1Keys[row1Keys.size / 2]
            val kc = preferred.holder.coords ?: return@LaunchedEffect
            val pos = layerCoords.safePositionOf(kc) ?: return@LaunchedEffect
            val anchorX = pos.x + kc.size.width / 2f
            val anchorTop = pos.y
            val variants = if (isCyrillicLanguage(studioState.language)) {
                listOf("е", "ё", "э", "є")
            } else {
                listOf("e", "é", "è", "ê")
            }
            popupController.show(
                PopupState(
                    owner = StudioPopupOwner,
                    anchorX = anchorX,
                    anchorTop = anchorTop,
                    primary = variants[0],
                    variants = variants,
                    selected = 1,
                    expanded = true
                )
            )
        } else if (previewMode == StudioPreviewMode.TRAIL) {
            val centersByRow = studioBounds.keys
                .filter { it.key.type == KeyType.CHARACTER }
                .mapNotNull { coord ->
                    val kc = coord.holder.coords ?: return@mapNotNull null
                    val pos = layerCoords.safePositionOf(kc) ?: return@mapNotNull null
                    val center = Offset(pos.x + kc.size.width / 2f, pos.y + kc.size.height / 2f)
                    Triple(coord.rowIndex, center.x, center)
                }
                .groupBy { it.first }
                .toSortedMap()

            val orderedRows = centersByRow.values.map { list -> list.sortedBy { it.second }.map { it.third } }
                .filter { it.size >= 3 }

            val controlPoints = when {
                orderedRows.size >= 3 -> {
                    val r0 = orderedRows[0]
                    val r1 = orderedRows[1]
                    val r2 = orderedRows[2]
                    listOf(
                        r0[(r0.size * 0.15f).toInt().coerceIn(0, r0.lastIndex)],
                        r0[(r0.size * 0.48f).toInt().coerceIn(0, r0.lastIndex)],
                        r2[(r2.size * 0.35f).toInt().coerceIn(0, r2.lastIndex)],
                        r1[(r1.size * 0.68f).toInt().coerceIn(0, r1.lastIndex)],
                        r0[(r0.size * 0.84f).toInt().coerceIn(0, r0.lastIndex)]
                    )
                }
                orderedRows.size == 2 -> {
                    val r0 = orderedRows[0]
                    val r1 = orderedRows[1]
                    listOf(
                        r0.first(),
                        r0[r0.size / 2],
                        r1[r1.size / 2],
                        r0.last()
                    )
                }
                orderedRows.size == 1 -> orderedRows[0].take(5)
                else -> emptyList()
            }

            glideController.trail.clear()
            if (controlPoints.size >= 2) {
                glideController.trail.addAll(catmullRomSpline(controlPoints, 36))
            }
        }
    }

    val measurer = rememberTextMeasurer(cacheSize = 32)
    val selectionAccent = cs.primary

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Sleek optional live-typed strip ONLY in TEST mode when text is non-empty
        AnimatedVisibility(
            visible = canvasMode == StudioCanvasMode.TEST && typedPreview.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = cs.surfaceContainerHigh,
                tonalElevation = 1.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Keyboard,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = typedPreview.replace('\n', '↵'),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(
                        onClick = { typedPreview = "" },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = tr("Очистить"),
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .clip(clipShape)
        ) {
            val baseKeyH = if (expanded) settings.keyHeightDp.coerceIn(46f, 58f) else 38f
            val baseHeaderH = if (expanded) settings.headerHeightDp.coerceIn(42f, 52f) else 38f
            val baseKeySpace = if (expanded) settings.keySpacingDp else settings.keySpacingDp.coerceAtMost(4f)
            val baseRowSpace = if (expanded) settings.rowSpacingDp else settings.rowSpacingDp.coerceAtMost(5.5f)

            val fitScale = remember(
                constraints.hasBoundedHeight,
                constraints.maxHeight,
                baseKeyH,
                baseHeaderH,
                baseRowSpace,
                settings.showNumberRow,
                settings.numberRowScale,
                studioState.language,
                density
            ) {
                if (!constraints.hasBoundedHeight || constraints.maxHeight <= 0 || constraints.maxHeight == Int.MAX_VALUE) {
                    1f
                } else {
                    val availDp = with(density) { constraints.maxHeight.toDp().value }
                    val letters = studioState.language.rows.size + 1
                    val rowWeight = letters + if (settings.showNumberRow) settings.numberRowScale else 0f
                    val rowGaps = letters - if (settings.showNumberRow) 0 else 1
                    val bodyH = baseKeyH * rowWeight + baseRowSpace * rowGaps
                    val neededDp = baseHeaderH + bodyH + 22f
                    if (availDp < neededDp) (availDp / neededDp).coerceIn(0.55f, 1f) else 1f
                }
            }

            val embeddedSettings = remember(settings, previewLanguages, editDark, expanded, fitScale) {
                settings.copy(
                    themeMode = if (editDark) "DARK" else "LIGHT",
                    languages = previewLanguages.joinToString(",") { it.id },
                    spaceSwipe = "LANGUAGE",
                    spaceSwipeVertical = "LANGUAGE",
                    keyHeightDp = baseKeyH * fitScale,
                    headerHeightDp = (baseHeaderH * fitScale).coerceAtLeast(32f),
                    keySpacingDp = baseKeySpace * fitScale,
                    rowSpacingDp = baseRowSpace * fitScale,
                    showHeader = true,
                    showSuggestions = true,
                    showKeyBorders = false,
                    keyBackground = true,
                    keyOpacity = 1f,
                    colorBackground = 0,
                    colorKey = 0,
                    colorKeyText = 0,
                    colorFunc = 0,
                    colorFuncText = 0,
                    colorAccent = 0,
                    colorAccentText = 0,
                    animPress = "THEME",
                    pressAnimation = 1f,
                    glideTyping = true,
                    glideTrail = true,
                    keyPreview = true,
                    floating = false,
                    oneHanded = "OFF",
                    keyboardWidth = 1f,
                    editBar = false,
                    pinnedTools = false,
                    incognito = false,
                    suggestionsFullWidth = false
                )
            }

            KeyboardRoot(
                state = studioState,
                actions = studioActions,
                voice = voice,
                embedded = true,
                settingsOverride = embeddedSettings,
                skinOverride = skin,
                themeImageOverride = themeImage,
                themeFontOverride = themeFont,
                darkModeOverride = editDark,
                popupController = popupController,
                glideController = glideController,
                studioBounds = studioBounds
            ) { backdropCoords, rootSize ->
                SideEffect {
                    if (rootSize != IntSize.Zero && measuredRootSize != rootSize) {
                        measuredRootSize = rootSize
                    }
                }

                when (canvasMode) {
                    StudioCanvasMode.SELECT -> {
                        StudioSelectOverlay(
                            backdropCoords = backdropCoords,
                            studioBounds = studioBounds,
                            studioState = studioState,
                            selectedTarget = selectedTarget,
                            selectionAccent = selectionAccent,
                            onKeyTapped = onKeyTapped
                        )
                    }

                    StudioCanvasMode.DRAG_ORBS -> {
                        StudioOrbsOverlay(
                            rootSize = rootSize,
                            editableOrbs = editableOrbs,
                            selectedOrbIndex = selectedOrbIndex,
                            selectionAccent = selectionAccent,
                            measurer = measurer
                        )
                    }

                    StudioCanvasMode.TEST -> {
                        // Zero blocking overlay: touches go directly to real KeyViews, HeaderBar, PopupLayer, Panels, and GlideTyping
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.StudioSelectOverlay(
    backdropCoords: LayoutCoordinates?,
    studioBounds: StudioBoundsRegistry,
    studioState: KeyboardState,
    selectedTarget: StudioTarget,
    selectionAccent: Color,
    onKeyTapped: ((StudioKeyHit?) -> Unit)?
) {
    val cBackdrop by rememberUpdatedState(backdropCoords)
    val cOnKeyTapped by rememberUpdatedState(onKeyTapped)
    // Анимация пунктира изолирована внутри оверлея и читается только в draw-фазе Canvas —
    // KeyboardRoot и ThemeStudioCanvas не перекомпозируются на каждый кадр!
    val pulseTransition = rememberInfiniteTransition(label = "studioSel")
    val selectionPhaseState = pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dashPhase"
    )

    Canvas(
        modifier = Modifier
            .matchParentSize()
            .pointerInput(studioBounds) {
                detectTapGestures { pos ->
                    val root = cBackdrop
                    val popupRect = studioBounds.popupRect
                    val panelRect = if (studioState.panel != ActivePanel.KEYBOARD) {
                        holderRectIn(root, studioBounds.panel)
                    } else null
                    val leftBtnRect = holderRectIn(root, studioBounds.leftButton)
                    val rightBtnRect = holderRectIn(root, studioBounds.rightButton)
                    val chipsRect = holderRectIn(root, studioBounds.chips)

                    val keyHit = if (studioState.panel == ActivePanel.KEYBOARD) {
                        studioBounds.keys.mapIndexedNotNull { idx, coord ->
                            val r = holderRectIn(root, coord.holder) ?: return@mapIndexedNotNull null
                            if (r.contains(pos)) {
                                StudioKeyHit(idx, coord.key.type, coord.label, coord.rowIndex, r)
                            } else null
                        }.firstOrNull()
                    } else null

                    when {
                        popupRect != null && popupRect.contains(pos) -> {
                            cOnKeyTapped?.invoke(null)
                            ThemeStudio.selectedTarget = StudioTarget.Popup
                            ThemeStudio.activeTab = StudioTab.INSPECTOR
                        }
                        panelRect != null && panelRect.contains(pos) -> {
                            cOnKeyTapped?.invoke(null)
                            ThemeStudio.selectedTarget = StudioTarget.Panel
                            ThemeStudio.activeTab = StudioTab.INSPECTOR
                        }
                        (leftBtnRect != null && leftBtnRect.contains(pos)) ||
                            (rightBtnRect != null && rightBtnRect.contains(pos)) -> {
                            cOnKeyTapped?.invoke(null)
                            ThemeStudio.selectedTarget = StudioTarget.Buttons
                            ThemeStudio.activeTab = StudioTab.INSPECTOR
                        }
                        chipsRect != null && chipsRect.contains(pos) -> {
                            cOnKeyTapped?.invoke(null)
                            ThemeStudio.selectedTarget = StudioTarget.Chips
                            ThemeStudio.activeTab = StudioTab.INSPECTOR
                        }
                        keyHit != null -> {
                            cOnKeyTapped?.invoke(keyHit)
                            ThemeStudio.selectedTarget = StudioTarget.KeyGroup(defaultSelectorForKey(keyHit))
                            ThemeStudio.activeTab = StudioTab.INSPECTOR
                        }
                        else -> {
                            cOnKeyTapped?.invoke(null)
                            ThemeStudio.selectedTarget = StudioTarget.Background
                            ThemeStudio.activeTab = StudioTab.MEDIA
                        }
                    }
                }
            }
    ) {
        val dashLen = 5.dp.toPx()
        val dashGap = 4.dp.toPx()
        val phase = selectionPhaseState.value * (dashLen + dashGap)
        val selStroke = Stroke(
            width = 1.8.dp.toPx(),
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashLen, dashGap), phase)
        )

        fun highlightRect(r: Rect, radius: Float = 9.dp.toPx()) {
            val cr = CornerRadius(radius, radius)
            drawRoundRect(
                color = selectionAccent.copy(alpha = 0.14f),
                topLeft = r.topLeft,
                size = r.size,
                cornerRadius = cr
            )
            drawRoundRect(
                color = selectionAccent.copy(alpha = 0.34f),
                topLeft = r.topLeft,
                size = r.size,
                cornerRadius = cr,
                style = Stroke(width = 3.2.dp.toPx())
            )
            drawRoundRect(
                color = selectionAccent,
                topLeft = r.topLeft,
                size = r.size,
                cornerRadius = cr,
                style = selStroke
            )
        }

        val root = backdropCoords
        when (selectedTarget) {
            StudioTarget.Background -> highlightRect(
                Rect(3.dp.toPx(), 3.dp.toPx(), size.width - 3.dp.toPx(), size.height - 3.dp.toPx()),
                16.dp.toPx()
            )
            StudioTarget.Buttons -> {
                holderRectIn(root, studioBounds.leftButton)?.let {
                    highlightRect(it.inflate(2.dp.toPx()), min(it.width, it.height) / 2f)
                }
                holderRectIn(root, studioBounds.rightButton)?.let {
                    highlightRect(it.inflate(2.dp.toPx()), min(it.width, it.height) / 2f)
                }
            }
            StudioTarget.Chips -> {
                holderRectIn(root, studioBounds.chips)?.let {
                    highlightRect(it.inflate(2.dp.toPx()), it.height / 2f)
                }
            }
            StudioTarget.Popup -> {
                studioBounds.popupRect?.let {
                    highlightRect(it.inflate(2.dp.toPx()), 14.dp.toPx())
                }
            }
            StudioTarget.Panel -> {
                holderRectIn(root, studioBounds.panel)?.let {
                    highlightRect(it.inflate(1.dp.toPx()), 18.dp.toPx())
                }
            }
            is StudioTarget.KeyGroup -> {
                if (studioState.panel == ActivePanel.KEYBOARD) {
                    val sel = selectedTarget.selector
                    for (coord in studioBounds.keys) {
                        if (studioMatchesSelector(sel, coord.key.type, coord.label, coord.rowIndex)) {
                            holderRectIn(root, coord.holder)?.let { rect ->
                                highlightRect(rect, 8.dp.toPx())
                            }
                        }
                    }
                }
            }
            StudioTarget.Orbs, StudioTarget.Trail -> Unit
        }
    }
}

@Composable
private fun BoxScope.StudioOrbsOverlay(
    rootSize: IntSize,
    editableOrbs: List<EditableOrb>,
    selectedOrbIndex: Int,
    selectionAccent: Color,
    measurer: androidx.compose.ui.text.TextMeasurer
) {
    val currentOrbs by rememberUpdatedState(editableOrbs)
    val currentSize by rememberUpdatedState(rootSize)

    Canvas(
        modifier = Modifier
            .matchParentSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val w = currentSize.width.toFloat().coerceAtLeast(1f)
                    val h = currentSize.height.toFloat().coerceAtLeast(1f)
                    val orbs = currentOrbs
                    if (orbs.isEmpty()) return@awaitEachGesture

                    var bestIdx = -1
                    var bestDist = Float.MAX_VALUE
                    orbs.forEachIndexed { idx, orb ->
                        val d = hypot(orb.x * w - down.position.x, orb.y * h - down.position.y)
                        if (d < bestDist) {
                            bestDist = d
                            bestIdx = idx
                        }
                    }
                    if (bestIdx < 0 || bestDist > 56.dp.toPx()) return@awaitEachGesture

                    ThemeStudio.selectedOrbIndex = bestIdx
                    ThemeStudio.selectedTarget = StudioTarget.Orbs

                    var dragX = orbs[bestIdx].x
                    var dragY = orbs[bestIdx].y
                    var lastPos = down.position
                    var moved = false
                    var checkpointRecorded = false
                    val slop = viewConfiguration.touchSlop * 0.35f

                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) {
                            ch.consume()
                            break
                        }
                        val delta = ch.position - lastPos
                        lastPos = ch.position
                        if (!moved && (ch.position - down.position).getDistance() > slop) {
                            moved = true
                        }
                        if (moved && (delta.x != 0f || delta.y != 0f)) {
                            ch.consume()
                            if (!checkpointRecorded) {
                                checkpointRecorded = true
                                ThemeStudio.recordCheckpoint()
                            }
                            val cw = currentSize.width.toFloat().coerceAtLeast(1f)
                            val chH = currentSize.height.toFloat().coerceAtLeast(1f)
                            dragX = (dragX + delta.x / cw).coerceIn(-0.25f, 1.25f)
                            dragY = (dragY + delta.y / chH).coerceIn(-0.25f, 1.25f)
                            ThemeStudio.updateOrb(bestIdx, x = dragX, y = dragY, recordUndo = false)
                        }
                    }
                }
            }
    ) {
        val maxDim = max(size.width, size.height)
        editableOrbs.forEachIndexed { idx, orb ->
            val cx = orb.x * size.width
            val cy = orb.y * size.height
            val center = Offset(cx, cy)
            val isSel = idx == selectedOrbIndex
            val orbColor = ThemeStudio.resolveDisplayColor(orb.color)?.let { Color(it) } ?: selectionAccent
            val handleR = if (isSel) 15.dp.toPx() else 12.dp.toPx()
            val ringColor = if (isSel) selectionAccent else Color.White.copy(alpha = 0.92f)

            // Accurate orb.r * max(w, h) radius ring matching drawSkinBackground 1:1
            if (isSel) {
                val trueRadius = (orb.r * maxDim).coerceAtLeast(handleR * 1.25f)
                drawCircle(
                    color = selectionAccent.copy(alpha = 0.50f),
                    radius = trueRadius,
                    center = center,
                    style = Stroke(
                        width = 1.4.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                    )
                )
            }

            // Contrast shadow ring
            drawCircle(Color.Black.copy(alpha = 0.45f), handleR + 1.5.dp.toPx(), center)
            // Orb swatch fill
            drawCircle(orbColor.copy(alpha = 0.88f), handleR - 2.dp.toPx(), center)
            // Crisp handle ring
            drawCircle(
                color = ringColor,
                radius = handleR,
                center = center,
                style = Stroke(if (isSel) 2.5.dp.toPx() else 1.8.dp.toPx())
            )

            // Crosshair lines
            val cross = handleR * 0.55f
            val crossCol = if (orbColor.copy(alpha = 1f).luminance() > 0.5f) Color(0xFF1A1C22) else Color.White
            drawLine(crossCol, Offset(cx - cross, cy), Offset(cx + cross, cy), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
            drawLine(crossCol, Offset(cx, cy - cross), Offset(cx, cy + cross), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)

            // Number label beside handle
            val badge = measurer.measure(
                AnnotatedString("${idx + 1}"),
                TextStyle(
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            val badgePos = Offset(cx + handleR + 2.dp.toPx(), cy - handleR - 2.dp.toPx())
            drawCircle(
                color = if (isSel) selectionAccent else Color.Black.copy(alpha = 0.68f),
                radius = 7.dp.toPx(),
                center = Offset(badgePos.x + badge.size.width / 2f, badgePos.y + badge.size.height / 2f)
            )
            drawText(badge, topLeft = badgePos)
        }
    }

    if (editableOrbs.isEmpty()) {
        Surface(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(12.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
        ) {
            Text(
                tr("Нет орбов — добавьте во вкладке «Фон»"),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
