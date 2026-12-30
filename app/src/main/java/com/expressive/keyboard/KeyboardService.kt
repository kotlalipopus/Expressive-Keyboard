@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class
)

package com.expressive.keyboard

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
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
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InlineSuggestionsRequest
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
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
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
import kotlinx.coroutines.ensureActive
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
// 10. СОСТОЯНИЕ, ГОЛОС И СЕРВИС КЛАВИАТУРЫ
// ============================================================================

private val OFFER_BREAKERS = setOf(KeyType.CHARACTER, KeyType.SPACE, KeyType.BACKSPACE, KeyType.ENTER)

private val PAIRS = mapOf('(' to ')', '[' to ']', '{' to '}', '«' to '»')

/** Поле ввода не удалось определить — сохраняем страницу символов при ближайшем перезапуске окна. */
private const val KEEP_PAGE_ANY_FIELD = "*"

internal data class FieldFlags(
    val isPassword: Boolean = false,
    val isUri: Boolean = false,
    val suggestions: Boolean = true,
    val autoCorrect: Boolean = true,
    val autoCap: Boolean = false,
    val directTyping: Boolean = false
)

/** Подсказка «↶ …»: вернуть только что стёртый кусок текста. */
private const val RESTORE_DELETED = "\u0000restore"

class ComposeKeyboardService : InputMethodService(),
    LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner, KeyboardActions, ScriptBridge {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)
    // ошибка в фоновой задаче (подсказки, буфер, GIF) пишется в журнал, а не роняет клавиатуру
    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            kotlinx.coroutines.CoroutineExceptionHandler { _, e -> android.util.Log.e("ExpressiveKeyboard", "background task failed", e) }
    )

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private val kb = KeyboardState()
    /**
     * Поле, где язык сменили со страницы символов. Смена языка переключает подтип ввода, и система может заново
     * открыть окно ввода в том же поле — тогда страницу символов надо вернуть, иначе выбрасывает на буквы.
     */
    private var keepSymbolsPageFor: String? = null
    /** Введён ли хотя бы один символ/цифра на текущей странице ?123 — нужен для автовозврата к буквам по пробелу/отправке. */
    private var typedOnSymbolsPage = false
    /** Защита от ложных перезапусков клавиатуры при перескоке фокуса OTP-кодов и повторных тапах в Telegram. */
    private var lastWindowHiddenAt: Long = 0L
    private var lastInputFieldKey: String = ""
    private var lastInputPackage: String = ""
    private var lastInputType: Int = 0
    private var pendingHideResetJob: Job? = null
    private var pendingShowEnsureJob: Job? = null
    /** Действия для интерфейса: сбой одного нажатия сбрасывает набор, а не роняет клавиатуру. */
    private val safeActions: KeyboardActions = SafeActions(this) { recoverInputState() }
    private lateinit var voice: VoiceInput
    private var clipboardManager: ClipboardManager? = null
    /** Время копирования последней записи буфера, которую уже видели. */
    private var lastClipStamp = -1L
    private var dismissedUntimedClipText: String? = null
    private val removedClipsInSession = HashSet<String>()
    private var clipClearedInSession = false
    private var clipOfferAt = 0L
    /** Слово, на которое нажали: его варианты в строке подсказок, выбор заменяет слово целиком. */
    private data class TapWord(val start: Int, val end: Int, val word: String)
    private var tapWord: TapWord? = null
    private var inputView: View? = null
    private var composeView: ComposeView? = null
    private var navColor: Int? = null
    /** Размытие под окном клавиатуры (px) и дымка поверх него — «Жидкое стекло». */
    private var blurRadius = 0
    private var blurTint = AndroidColor.TRANSPARENT
    private var blurCornerDp = 28f
    private var navLight = false
    /** Что уже поставлено окну: фон и размытие меняем только при изменении — иначе окно перекладывается
     *  при каждом показе, и приложение под клавиатурой дёргается и прокручивается. */
    private var appliedBg: Any? = null
    private var appliedWindow: Window? = null
    private var appliedEco: Boolean? = null
    /** Фон окна, который мы поставили для размытия: если система или прошивка его подменили, ставим заново. */
    private var blurDrawable: android.graphics.drawable.Drawable? = null
    private var overflowStreak = 0
    /** Пауза между проверками размытия: пока всё в порядке, растёт — не нужно будить главный поток каждые 1.5 с. */
    private var blurWatchDelay = 1500L
    private val blurWatch = object : Runnable {
        override fun run() {
            val v = inputView ?: return
            if (!v.isAttachedToWindow) return
            if (isInputViewShown) {
                fitBlurToKeyboard()
                restoreBlurIfLost()
            }
            v.postDelayed(this, blurWatchDelay)
            blurWatchDelay = (blurWatchDelay + 1500L).coerceAtMost(6000L)
        }
    }

    /** Режим энергосбережения системы: анимации нажатий отключаются. */
    private val powerReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = PowerState.update(this@ComposeKeyboardService)
    }

    // --- отслеживание текста (без синхронных IPC-запросов к полю ввода) ---
    // Пока меняется только само слово, текст слева от него тот же. Снимок живёт
    // не дольше одной композиции и сбрасывается также при перемещении её начала.
    private var composingContext: PredictionContext? = null
    // Только для подтверждённого начала поля или только что вставленного пробела.
    // Любая другая правка или смена позиции сбрасывает снимок.
    private var contextAtCursor: PredictionContext? = null
    private var composing = ""
        set(value) {
            if (value.isEmpty() || field.isEmpty()) composingContext = null
            if (value.isEmpty()) typedCorrection = null
            else if (value != field) typedCorrection?.invalidate()
            field = value
        }
    private var composingStart = -1
        set(value) {
            if (field != value) composingContext = null
            field = value
        }
    private var expSelStart = -1
    private var expSelEnd = -1
    private var lastCommittedWord = ""
    private var lastTypedChar: Char? = null
    private var undo: UndoAutoCorrectState? = null
    private var autoSpace = false
    private var lastActionWasSpace = false
    private var charBeforeSpace: Char? = null
    private var charBeforeAutoSpace: Char? = null
    /** Пробел поставили сами после запятой/«!»/«?» — его убирает следующий «/», «@» или скобка. */
    private var punctSpace = false
    private var lastSpaceTime = 0L
    private var lastShiftTime = 0L
    private var lastDeleteAt = 0L
    private var flags = FieldFlags()
    private var predictionJob: Job? = null
    private var calcJob: Job? = null
    private var fieldEmptyJob: Job? = null
    private var inspectCursorJob: Job? = null
    private var startAutoCapJob: Job? = null
    private var editorClearJob: Job? = null
    // Медленное приложение не должно задерживать касания или занимать весь пул IO.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val contextReader = Dispatchers.IO.limitedParallelism(1)
    private var limitedCpu = false
    /** Задержка перерисовки — пока не используется, поле оставлено для будущей настройки. */
    private var previewAfter = 0L
    /** Якорь и текущий конец выделения при перетаскивании курсора с пробела (для WhatsApp и др.). */
    private var spaceSelAnchor = -1
    private var spaceSelFocus = -1
    private var spaceSelMinOffset = 0
    private var spaceSelMaxOffset = -1
    private var cursorIdlePredJob: Job? = null
    private var typedCorrection: TypedCorrection? = null
    /** Монотонный счётчик правок пользователя: защищает от поздней вставки свайпа поверх новых нажатий. */
    private var editRevision = 0
    /** В текущем «слове» до курсора есть не-буквы (например «:date») — только тогда автозамене нужно читать поле. */
    private var tokenHasSymbol = true
    /** Shift включила сама клавиатура (начало предложения), а не пользователь. */
    private var autoShift = false
    /** Слово начато с заглавной вручную (имя, название) или после @ # / — его не исправляем. */
    private var noCorrectWord = false
    /** Последнее слово вставлено свайпом: следующая буква начнёт новое слово, ⌫ удалит его целиком. */
    private var glideWord = false
    private val glides = GlideQueue(serviceScope)
    /** Регистр до последней буквы — чтобы вернуть его, если касание превратилось в свайп. */
    private var shiftBeforeKey = ShiftState.OFF
    /** Нажатые клавиши текущего слова для корейского (слоги) и вьетнамского (Telex): composing = compose(raw). */
    private var rawComposing = ""
    /** Точка касания последней клавиши и касания по буквам текущего слова (для автоисправления). */
    private var pendingTouch: KeyTouch? = null
    private val calibration = mutableMapOf<String, TouchCalibration>()

    private fun touchProfile(): TouchCalibration? {
        val lang = kb.language
        if (!lang.autoCorrect || lang.composer != Composer.NONE) return null
        if (settings.incognito || !flags.autoCorrect || !settings.autoCorrect || flags.isPassword ||
            flags.isUri || !flags.suggestions || panelInput != null) return null
        val options = currentInputEditorInfo?.imeOptions ?: return null
        if (options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return null
        return calibration.getOrPut(lang.id + "/" + lang.rows.hashCode()) { TouchCalibration() }
    }

    private val wordTouches = ArrayList<KeyTouch?>()
    private var touchesFor = ""
    /** Варианты для текущего набора пиньинем/ромадзи и для какого набора они посчитаны. */
    private var cjk: List<CjkCandidate> = emptyList()
    private var cjkFor = ""
    /** Фраза, собираемая по частям из одного набора: запомнится целиком, когда набор кончится. */
    private var cjkPhraseRaw = ""
    private val cjkPhrase = StringBuilder()
    private var cjkPieces = 0

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { syncClipboard() }
    private var clipboardPanelRetryJob: Job? = null

    /**
     * forPower() копирует объект настроек при включённом энергосбережении, а settings читается на каждое нажатие
     * и на каждую перерисовку. Держим последний результат: исходный объект меняется только при правке настроек.
     */
    private var settingsBase: KeyboardSettings? = null
    private var settingsSaver: Boolean? = null
    @Volatile private var settingsCached: KeyboardSettings? = null

    private val settings: KeyboardSettings get() {
        val base = KeyboardPrefs.current(this)
        val saver = PowerState.saver
        val cached = settingsCached
        if (cached != null && base === settingsBase && saver == settingsSaver) return cached
        return base.forPower(saver).also {
            settingsBase = base
            settingsSaver = saver
            settingsCached = it
        }
    }

    /** Строка, в которую сейчас печатает клавиатура вместо поля: переводчик или поиск эмодзи. */
    private var panelInput: String?
        get() = when (kb.panel) {
            ActivePanel.TRANSLATE -> kb.translatorInput
            ActivePanel.EMOJI_SEARCH -> kb.emojiQuery
            ActivePanel.GIF_SEARCH -> kb.gifQuery
            ActivePanel.AI_PROMPT -> kb.aiPrompt
            ActivePanel.AI_GENERATE -> if (kb.aiGenerateEditing) kb.aiGeneratePrompt else null
            ActivePanel.SCRIPT_INPUT -> ScriptHost.promptText
            else -> null
        }
        set(v) {
            when (kb.panel) {
                ActivePanel.TRANSLATE -> {
                    val text = v.orEmpty()
                    kb.translatorInput = text
                    kb.translatorCursor = kb.translatorCursor.coerceIn(0, text.length)
                }
                ActivePanel.EMOJI_SEARCH -> kb.emojiQuery = v.orEmpty()
                ActivePanel.GIF_SEARCH -> kb.gifQuery = v.orEmpty()
                ActivePanel.AI_PROMPT -> kb.aiPrompt = v.orEmpty()
                ActivePanel.AI_GENERATE -> if (kb.aiGenerateEditing) kb.aiGeneratePrompt = v.orEmpty()
                ActivePanel.SCRIPT_INPUT -> ScriptHost.promptChanged(v.orEmpty())
                else -> Unit
            }
            // в переводчике — подсказки и исправления для набираемого слова, как в обычном поле
            if (kb.panel == ActivePanel.TRANSLATE) schedulePanelPredictions()
        }

    private class PanelWord(val text: String, val start: Int, val end: Int, val prev: String)
    private class PanelFix(val start: Int, val end: Int, val word: String, val fix: String)
    private class PanelUndo(val after: String, val before: String, val cursor: Int)

    /** Курсор переводчика, всегда в границах текста. */
    private fun translatorCursor(): Int = kb.translatorCursor.coerceIn(0, kb.translatorInput.length)

    private fun isPanelWordChar(ch: Char) = isWordLetter(ch) || ch == '\'' || ch == '’' || ch == '-'

    /** Слово под курсором: тап внутри слова редактирует его целиком, а не только часть после курсора. */
    private fun panelWordAt(text: String, cursor: Int): PanelWord? {
        var probe = cursor.coerceIn(0, text.length)
        if (probe >= text.length || !isPanelWordChar(text[probe])) {
            if (probe > 0 && isPanelWordChar(text[probe - 1])) probe-- else return null
        }
        var start = probe
        while (start > 0 && isPanelWordChar(text[start - 1])) start--
        var end = probe + 1
        while (end < text.length && isPanelWordChar(text[end])) end++
        val word = text.substring(start, end)
        val prev = Regex("([\\p{L}\\p{M}'’-]+)\\s+$").find(text.substring(0, start))
            ?.groupValues?.get(1).orEmpty()
        return PanelWord(word, start, end, prev)
    }

    /** Вставить текст в позицию курсора переводчика. */
    private fun translatorInsert(text: String) {
        val t = kb.translatorInput
        val c = translatorCursor()
        panelUndo = null
        kb.translatorCursor = c + text.length
        panelInput = t.substring(0, c) + text + t.substring(c)
    }

    /** Заменить кусок текста переводчика (например, слово выбранной подсказкой). */
    private fun translatorReplace(start: Int, end: Int, text: String) {
        val t = kb.translatorInput
        val s = start.coerceIn(0, t.length)
        val e = end.coerceIn(s, t.length)
        panelUndo = null
        kb.translatorCursor = s + text.length
        panelInput = t.substring(0, s) + text + t.substring(e)
    }

    /** Исправление слова под курсором: (границы, слово, исправление), считается заранее. */
    private var panelCorrection: PanelFix? = null
    /** Пробел в переводчике исправил слово: (текст после, текст до, курсор) — ⌫ возвращает как было. */
    private var panelUndo: PanelUndo? = null

    private fun predictionLang(layoutLang: KeyboardLanguage = kb.language): KeyboardLanguage =
        Languages.resolvePredictionLanguage(Languages.withUser(layoutLang), settings.glideLanguage)

    private fun schedulePanelPredictions() {
        predictionJob?.cancel()
        panelCorrection = null
        if (!settings.showSuggestions) return
        val text = kb.translatorInput
        val cursor = translatorCursor()
        val at = panelWordAt(text, cursor)
        val word = at?.text.orEmpty()
        val prev = at?.prev ?: Regex("([\\p{L}\\p{M}'’-]+)\\s+$")
            .find(text.substring(0, cursor))?.groupValues?.get(1).orEmpty()
        val lang = predictionLang()
        val s = settings
        predictionJob = serviceScope.launch {
            val snap = withContext(Dispatchers.Default) {
                val me = coroutineContext[Job]
                WordPredictorEngine.predict(word, prev, null, lang, false, s.autoCorrectStrength, s.autoCorrect, null, null) { me?.isActive == false }
            } ?: return@launch
            // курсор мог уйти на другое слово, пока считали, — подсказки для старого уже не нужны
            if (kb.translatorInput != text || kb.translatorCursor != cursor || kb.panel != ActivePanel.TRANSLATE) return@launch
            kb.suggestions = snap.chips
            if (at != null && word.isNotEmpty()) {
                panelCorrection = snap.autoCorrection?.takeIf { it != word && s.autoCorrect }
                    ?.let { PanelFix(at.start, at.end, word, it) }
            }
        }
    }

    private fun maybeReturnFromSymbols() {
        if (kb.symbolsPage != 0 && settings.symbolsReturnToKeyboard && typedOnSymbolsPage) {
            kb.symbolsPage = 0
            typedOnSymbolsPage = false
        }
    }

    /** Пробел в переводчике: в конце текста слово с ошибкой исправляется, ⌫ сразу после — отменяет. */
    private fun panelSpace(t: String) {
        // поиск эмодзи, GIF и поле мода по-прежнему дописывают в конец
        if (kb.panel != ActivePanel.TRANSLATE) {
            panelInput = "$t "
            maybeReturnFromSymbols()
            return
        }
        val c = translatorCursor()
        val fix = panelCorrection?.takeIf { c == t.length && it.end == c && it.word.isNotEmpty() }
        if (fix != null) {
            val next = t.substring(0, fix.start) + fix.fix + " " + t.substring(fix.end)
            panelUndo = PanelUndo(next, t, t.length)
            kb.translatorCursor = fix.start + fix.fix.length + 1
            panelInput = next
        } else translatorInsert(" ")
        maybeReturnFromSymbols()
    }

    private fun dataPrefs() = getSharedPreferences(WordPredictorEngine.DATA_PREFS, Context.MODE_PRIVATE)

    override fun onCreate() {
        super.onCreate()
        window?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        CrashLog.install(this)
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        KeyboardPrefs.ensureInit(this)
        WordPredictorEngine.ensureInitialized(this)
        val am = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val memory = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        limitedCpu = am.isLowRamDevice || memory.totalMem < 4_500_000_000L ||
            Runtime.getRuntime().availableProcessors() <= 4
        NeuralSwipeDecoder.ensureLoaded(this)
        if (!limitedCpu) NeuralLM.ensureLoaded(this)
        EmojiCatalog.warmUp(this)
        EmojiRecents.load(this)
        IconStore.ensureLoaded(this)
        ScriptHost.bridge = this
        PluginRepository.ensureLoaded(this)
        // язык, на котором закончили в прошлый раз
        val enabled = Languages.enabled(settings)
        kb.language = dataPrefs().getString("last_language", null)?.let { id -> enabled.firstOrNull { it.id == id } } ?: enabled.first()
        WordPredictorEngine.onDictionaryLoaded = {
            prepareGlide()
            typedCorrection?.invalidate()
            if (!glideWord) schedulePredictions()
        }
        // ответ системной проверки пришёл, пока слово ещё набирается, — обновить подсказки
        SystemSpell.onResult = { w -> if (composing == w || (composing.isEmpty() && tapWord?.word == w)) schedulePredictions() }
        WordPredictorEngine.prepare(this, predictionLang())
        Cjk.prepare(this, kb.language)
        runCatching {
            val dp = dataPrefs()
            lastClipStamp = dp.getLong("last_clip_stamp", -1L)
            // Older versions could store dismissed plaintext here, even a marked secret.
            // Remove the obsolete key without reading it; keep the existing timestamp marker.
            if (dp.contains("dismissed_clip_text")) dp.edit().remove("dismissed_clip_text").apply()
            val arr = JSONArray(dp.getString("pinned_clips", "[]"))
            for (i in 0 until arr.length()) kb.pinnedClips += arr.getString(i)
        }
        // история буфера переживает закрытие клавиатуры системой. Диск и JSON-разбор уводим в фон:
        // на длинной истории это заметная пауза перед первым кадром
        val bootSettings = settings
        val pinned = kb.pinnedClips.toList()
        if (bootSettings.clipboardHistory && !bootSettings.incognito) {
            serviceScope.launch(Dispatchers.IO) {
                val loaded = ClipStore.load(this@ComposeKeyboardService, bootSettings).take(bootSettings.clipboardSize)
                val keep = withContext(Dispatchers.Main.immediate) {
                    if (!clipClearedInSession) {
                        // скопированное уже после запуска остаётся сверху и не дублируется; удалённое пользователем не возвращаем
                        val fresh = kb.clipboard.filter { it !in loaded }
                        val older = loaded.filter { it !in fresh && it !in removedClipsInSession }
                        kb.clipboard.clear()
                        kb.clipboard.addAll(fresh + older)
                    }
                    kb.pinnedClips + kb.clipboard
                }
                ClipImages.cleanup(this@ComposeKeyboardService, keep)
            }
        } else {
            serviceScope.launch(Dispatchers.IO) {
                ClipImages.cleanup(this@ComposeKeyboardService, pinned)
            }
        }
        voice = VoiceInput(this, onResult = ::commitVoice, onNoEngine = ::launchVoiceWindow)
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(clipListener)
        syncClipboard()
        // На Android 10+ фокус окна IME может прийти чуть позже onWindowShown — повторно проверяем буфер
        inputView?.postDelayed({ syncClipboard() }, 200L)
        PowerState.update(this)
        runCatching { registerReceiver(powerReceiver, android.content.IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)) }
        Subtypes.register(this, enabled)
        // события модов о смене панели (включая встроенный голосовой ввод) и Shift
        serviceScope.launch {
            var lastPanel = kb.panel
            var lastPanelName = kb.panel.name.lowercase()
            androidx.compose.runtime.snapshotFlow {
                val p = kb.panel
                val inlineVoice = p == ActivePanel.KEYBOARD && voice.isInlineActive
                p to inlineVoice
            }.collect { (p, inlineVoice) ->
                if (lastPanel == ActivePanel.SCRIPT_INPUT && p != ActivePanel.SCRIPT_INPUT) ScriptHost.promptClosed()
                lastPanel = p
                val voiceNow = p == ActivePanel.VOICE || inlineVoice
                ScriptHost.voiceBusy = voiceNow
                val panelName = if (voiceNow) "voice" else p.name.lowercase()
                if (panelName != lastPanelName) {
                    lastPanelName = panelName
                    if (ScriptHost.has("panel")) ScriptHost.emit("panel", panelName)
                }
            }
        }
        serviceScope.launch {
            androidx.compose.runtime.snapshotFlow { kb.shift }.collect { s ->
                if (ScriptHost.has("shift")) ScriptHost.emit("shift", scriptShift())
            }
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        invalidatePredictions()
        pendingTouch = null
        super.onConfigurationChanged(newConfig)
        if (isInputViewShown) schedulePredictions()
        if (ScriptHost.has("device")) ScriptHost.emit("device", ScriptHost.device())
    }

    /** Новый скриншот: в историю буфера и, если он свежий, — предложение вставить над клавиатурой. */
    private fun onScreenshot(uri: Uri, mime: String, at: Long) {
        val s = settings
        if (!s.clipboardHistory || !s.clipScreenshots || s.incognito) return
        serviceScope.launch {
            val entry = ClipImages.save(this@ComposeKeyboardService, uri, mime, at) ?: return@launch
            if (kb.clipboard.contains(entry) || kb.pinnedClips.contains(entry)) return@launch
            addClip(entry, at)
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /** Границы плавающей клавиатуры в окне; null — клавиатура обычная, внизу экрана. */
    private var floatRect: android.graphics.Rect? = null
    private var modKeyboardRect: android.graphics.Rect? = null
    private var modCardRect: android.graphics.Rect? = null

    /**
     * Плавающая клавиатура: приложение не сжимается и не сдвигается (клавиатура для него «нулевой высоты»),
     * а касания ловятся только на самой карточке — мимо неё они уходят приложению.
     */
    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        val h = window?.window?.decorView?.height ?: return
        if (h <= 0) return
        val modScreen = ScriptHost.modScreen
        if (modScreen != null && !modScreen.floating) {
            outInsets.contentTopInsets = h
            outInsets.visibleTopInsets = h
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_FRAME
            return
        }
        if (modScreen?.floating == true && modKeyboardRect != null) {
            val keyboard = requireNotNull(modKeyboardRect)
            outInsets.contentTopInsets = keyboard.top
            outInsets.visibleTopInsets = keyboard.top
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(keyboard)
            modCardRect?.let { outInsets.touchableRegion.union(it) }
            return
        }
        val r = floatRect ?: return
        outInsets.contentTopInsets = h
        outInsets.visibleTopInsets = h
        outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(r)
    }

    /** Поверхность против мигания размытия (см. BlurGuard); есть только на Android 16+. */
    private var blurGuard: View? = null

    override fun onCreateInputView(): View {
        // Android пересоздаёт окно клавиатуры (поворот, смена темы): старая разметка живёт до уничтожения сервиса,
        // и её клавиши путаются с новыми — освобождаем её явно
        composeView?.disposeComposition()
        window?.window?.decorView?.let { d ->
            d.setViewTreeLifecycleOwner(this)
            d.setViewTreeViewModelStoreOwner(this)
            d.setViewTreeSavedStateRegistryOwner(this)
        }
        val view = ComposeView(this).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setViewTreeLifecycleOwner(this@ComposeKeyboardService)
            setViewTreeViewModelStoreOwner(this@ComposeKeyboardService)
            setViewTreeSavedStateRegistryOwner(this@ComposeKeyboardService)
            // при арабском/иврите в системе окно получало направление справа налево, и Compose зеркалил ряды
            // (p o i … q). Раскладки сами задают порядок клавиш, текст в подсказках всё равно идёт по bidi
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setContent {
              CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                KeyboardRoot(kb, safeActions, voice, onBackground = { bg, transparent ->
                    navColor = if (transparent) AndroidColor.TRANSPARENT else bg.toArgb()
                    navLight = bg.luminance() > 0.5f
                    applyWindowColors()
                }, onWindowBlur = { radius, tint, corner ->
                    blurRadius = radius
                    blurTint = tint.toArgb()
                    blurCornerDp = corner
                    applyWindowColors()
                }, onFloatBounds = { r ->
                    if (r != floatRect) {
                        floatRect = r
                        // окно пересчитает, где ловить касания, при следующем проходе отрисовки
                        inputView?.invalidate()
                    }
                }, onModBounds = { keyboard, card ->
                    if (modKeyboardRect != keyboard || modCardRect != card) {
                        modKeyboardRect = keyboard
                        modCardRect = card
                        inputView?.requestLayout()
                    }
                })
              }
            }
        }
        composeView = view
        // под клавиатурой — невидимая поверхность в 1 px (см. BlurGuard), сама клавиатура поверх.
        // Только на Android 16+ и только пока включено размытие: лишняя поверхность в окне клавиатуры
        // не нужна там, где нет мигания, которое она лечит
        blurGuard = null
        val root = android.widget.FrameLayout(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            if (Build.VERSION.SDK_INT >= 36 && !SamsungBlur.available) {
                val g = BlurGuard(this@ComposeKeyboardService).apply { visibility = View.GONE }
                blurGuard = g
                addView(g, android.widget.FrameLayout.LayoutParams(1, 1, android.view.Gravity.BOTTOM or android.view.Gravity.START))
            }
            addView(view, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        inputView = root
        applyWindowColors()
        return root
    }

    private fun isInputViewActuallyShown(): Boolean =
        isInputViewShown && window?.window?.decorView?.visibility == View.VISIBLE

    private fun moveLifecycle(target: Lifecycle.State) {
        if (lifecycleRegistry.currentState == Lifecycle.State.DESTROYED) return
        lifecycleRegistry.currentState = target
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        inputGeneration++
        super.onStartInput(attribute, restarting)
        composing = ""
        composingStart = -1
        undo = null
        predictionJob?.cancel()
        editorClearJob?.cancel()
        resetGlidePreviewState()
        glides.cancel()
        contextAtCursor = null
        composingContext = null
        // приложение снова в фокусе после окна распознавания — вставить сказанное (чуть позже: поле должно ожить)
        if (VoiceBridge.hasPending) serviceScope.launch {
            delay(150)
            commitPendingVoice()
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        pendingHideResetJob?.cancel()
        pendingHideResetJob = null
        pendingShowEnsureJob?.cancel()
        pendingShowEnsureJob = null
        typingStats = null
        if (!settings.floating) floatRect = null
        if (ScriptHost.modScreen == null) {
            modKeyboardRect = null
            modCardRect = null
        }
        inputView?.let { if (it.visibility != View.VISIBLE) it.visibility = View.VISIBLE }
        composeView?.let { if (it.visibility != View.VISIBLE) it.visibility = View.VISIBLE }
        moveLifecycle(Lifecycle.State.RESUMED)
        // Запасная страховка: если Android/One UI пропустил onWindowShown() или перезапустил окно без смены флага,
        // клавиатура не останется невидимой (windowVisible = false при open_animation).
        pendingShowEnsureJob = serviceScope.launch {
            delay(80L)
            if (!kb.windowVisible && isInputViewActuallyShown()) {
                kb.instantUi = false
                kb.windowVisible = true
                kb.openGeneration++
                moveLifecycle(Lifecycle.State.RESUMED)
                applyWindowColors()
            }
        }
        if (settings.whisperVoice || settings.aiVoiceCleanup) {
            serviceScope.launch { ExpressiveCloud.prewarm(this@ComposeKeyboardService) }
        }

        val now = SystemClock.uptimeMillis()
        val curKey = fieldKey(info)
        val curPkg = info?.packageName.orEmpty()
        val curType = info?.inputType ?: 0
        val wasRecentlyVisible = kb.windowVisible || (lastWindowHiddenAt > 0L && now - lastWindowHiddenAt < 650L)

        // 1) Повторное нажатие на то же самое поле (например, в чате Telegram) при уже открытой клавиатуре:
        //    НЕ перезапускаем состояние, панели, подтип и анимацию — только синхронизируем курсор!
        val isSameActiveField = restarting && kb.windowVisible &&
            curKey == lastInputFieldKey && curType == lastInputType && !PrivateData.wipeClipboard
        if (isSameActiveField) {
            expSelStart = info?.initialSelStart ?: expSelStart
            expSelEnd = info?.initialSelEnd ?: expSelEnd
            // Some editors (including chat composers) restart the same field after clearing it.
            if (info?.initialSelStart == 0 && info.initialSelEnd == 0 && !kb.fieldEmpty) {
                checkEditorWasCleared()
            }
            return
        }

        // 2) Быстрый перескок фокуса между ячейками в том же приложении (OTP / SMS-коды из 4–6 полей для цифр):
        //    сохраняем текущую страницу и панели, не дёргаем switchInputMethod и не перезагружаем словари!
        val isRapidSameAppHop = wasRecentlyVisible &&
            curPkg.isNotEmpty() && curPkg == lastInputPackage && curType == lastInputType

        lastInputFieldKey = curKey
        lastInputPackage = curPkg
        lastInputType = curType

        // разрешение могли выдать, пока клавиатура была скрыта (например, из настроек) — обновляем панель
        voice.refreshPermission()
        if (!isRapidSameAppHop) WordPredictorEngine.loadPersonalDictionary(this)
        if (PrivateData.wipeClipboard) {
            PrivateData.wipeClipboard = false
            kb.clipboard.clear()
            kb.pinnedClips.clear()
            kb.clipOffer = null
            ClipStore.clear(this)
        }
        resetForInput(info, restarting = restarting || isRapidSameAppHop)
        if (!isRapidSameAppHop) {
            syncClipboard()
            applyWindowColors()
            // Не вызываем switchInputMethod() автоматически при открытии поля в onStartInputView:
            // на Samsung One UI / HyperOS это может оборвать анимацию показа и оставить окно скрытым.
            // Подтип синхронизируется при явном переключении языка в setLanguage().
            ClipStore.scanScreenshots(this, settings, ::onScreenshot)
        }
    }

    // ------------------------------------------------------------------ автозаполнение (Android 11+)

    /** Просим у службы автозаполнения (Google Пароли и др.) подсказки для поля — как Gboard. */
    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? = runCatching {
        val d = resources.displayMetrics.density
        val p = KeyboardGeometry.palette
        val chipColor = (p?.func ?: androidx.compose.ui.graphics.Color(0xFF3A3F4B)).toArgb()
        val textColor = (p?.onFunc ?: androidx.compose.ui.graphics.Color.White).toArgb()
        val chip = androidx.autofill.inline.common.ViewStyle.Builder()
            .setBackground(android.graphics.drawable.Icon.createWithResource(this, R.drawable.inline_chip).setTint(chipColor))
            .setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            .build()
        val style = androidx.autofill.inline.v1.InlineSuggestionUi.newStyleBuilder()
            .setSingleIconChipStyle(chip)
            .setChipStyle(chip)
            .setTitleStyle(androidx.autofill.inline.common.TextViewStyle.Builder().setTextColor(textColor).setTextSize(14f).build())
            .setSubtitleStyle(
                androidx.autofill.inline.common.TextViewStyle.Builder()
                    .setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(textColor, 170)).setTextSize(12f).build()
            )
            .setStartIconStyle(androidx.autofill.inline.common.ImageViewStyle.Builder().setLayoutMargin(0, 0, (6 * d).toInt(), 0).build())
            .build()
        val styles = androidx.autofill.inline.UiVersions.newStylesBuilder().addStyle(style).build()
        val spec = android.widget.inline.InlinePresentationSpec.Builder(
            // не шире места между кнопками меню и микрофона: широкая подсказка там бы не поместилась
            android.util.Size((64 * d).toInt(), (34 * d).toInt()),
            android.util.Size((200 * d).toInt(), (38 * d).toInt())
        ).setStyle(styles).build()
        InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(6).build()
    }.getOrNull()

    /** Подсказки пришли: раздуваем их в View и показываем в строке подсказок. */
    @RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        val list = response.inlineSuggestions
        if (list.isEmpty()) {
            kb.inlineSuggestions = emptyList()
        kb.idleAiVisible = false
        kb.autoIncognito = false
        sessionAutoIncognito = false
        kb.spaceTrackpadActive = false
        kb.spaceTrackpadSelecting = false
        kb.spaceCursorMoving = false
        spaceSelAnchor = -1
        spaceSelFocus = -1
        spaceSelMaxOffset = -1
        cursorIdlePredJob?.cancel()
        TypingSummaryStore.flush(this)
            return true
        }
        val views = arrayOfNulls<View>(list.size)
        var left = list.size
        val size = android.util.Size(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        list.forEachIndexed { i, s ->
            runCatching {
                s.inflate(this, size, mainExecutor) { v ->
                    views[i] = v
                    if (--left == 0) kb.inlineSuggestions = views.filterNotNull()
                }
            }.onFailure { if (--left == 0) kb.inlineSuggestions = views.filterNotNull() }
        }
        return true
    }

    override fun onFinishInput() {
        inputGeneration++
        predictionJob?.cancel()
        typedCorrection = null
        undo = null
        super.onFinishInput()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        ScriptHost.closeModScreen()
        deletedText = null
        redoDeletedText = null
        invalidatePredictions()
        inputGeneration++
        kb.inlineSuggestions = emptyList()
        kb.idleAiVisible = false
        kb.autoIncognito = false
        sessionAutoIncognito = false
        kb.spaceTrackpadActive = false
        kb.spaceTrackpadSelecting = false
        kb.spaceCursorMoving = false
        spaceSelAnchor = -1
        spaceSelFocus = -1
        spaceSelMaxOffset = -1
        cursorIdlePredJob?.cancel()
        TypingSummaryStore.flush(this)
        composing = ""
        composingStart = -1
        rawComposing = ""
        undo = null
        autoSpace = false
        // «Отменить» правку ИИ относится только к этому полю и этому показу клавиатуры
        clearAiUndo()
        if (voice.listening || kb.panel == ActivePanel.VOICE || whisperRecorder.isRecording) stopAllVoice()
        WordPredictorEngine.flush()
        ScriptHost.emit("finish")
    }

    private fun prepareGlide() {
        val lang = predictionLang()
        if (!kb.windowVisible || !kb.glideAllowed || !settings.glideTyping || lang.composer != Composer.NONE) return
        serviceScope.launch(Dispatchers.Default) { NeuralSwipeDecoder.prepare(lang) }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        pendingHideResetJob?.cancel()
        pendingHideResetJob = null
        pendingShowEnsureJob?.cancel()
        pendingShowEnsureJob = null
        val now = SystemClock.uptimeMillis()
        val wasVisible = kb.windowVisible
        val hiddenDurationMs = if (lastWindowHiddenAt > 0L) now - lastWindowHiddenAt else Long.MAX_VALUE
        // Если окно уже было видимо или мигнуло < 650 мс (OTP-ячейки / повторный тап в Telegram),
        // НЕ запускаем анимацию открытия заново — клавиатура остаётся идеально стабильной!
        val isTransientRefocus = wasVisible || hiddenDurationMs < 650L
        kb.instantUi = false
        kb.windowVisible = true
        if (!limitedCpu && !NeuralLM.isReady()) NeuralLM.ensureLoaded(this)
        prepareGlide()
        if (!isTransientRefocus) {
            kb.openGeneration++
        }
        moveLifecycle(Lifecycle.State.RESUMED)
        if (settings.oneTapOtp && OtpDetector.active() == null) {
            MediaListenerService.scanRecent(this)
        }
        syncClipboard()
        // На Android 10+ фокус окна IME может прийти чуть позже onWindowShown — повторно проверяем буфер
        inputView?.postDelayed({ syncClipboard() }, 200L)
        if (settings.oneTapOtp) {
            inputView?.postDelayed({
                if (isInputViewActuallyShown() && settings.oneTapOtp && OtpDetector.active() == null) {
                    MediaListenerService.scanRecent(this)
                    syncClipboard()
                }
            }, 450L)
        }
        if (!isTransientRefocus) {
            voice.refreshPermission()
            if (kb.clipOffer?.let { isTemporaryClipOffer(it) } == true &&
                System.currentTimeMillis() - clipOfferAt > CLIP_OFFER_MS
            ) clearClipOffer()
            expireClips()
            applyWindowColors()
            // система иногда молча сбрасывает размытие окна (после чужого окна поверх, мастера настройки, смены темы):
            // фон-дымка остаётся, а размытия нет — клавиатура выглядела просто полупрозрачной. Радиус ставим заново при
            // каждом показе: это дёшево и не мигает, фон окна не трогаем
            overflowStreak = 0
            if (Build.VERSION.SDK_INT >= 31 && blurRadius > 0) {
                val clamped = blurRadius.coerceIn(1, 150)
                if (SamsungBlur.available && SamsungBlur.isSystemAllowed(this)) {
                    SamsungBlur.apply(inputView, clamped, blurTint, blurCornerDp * resources.displayMetrics.density)
                } else if (blurDrawable != null) {
                    runCatching { window?.window?.setBackgroundBlurRadius(clamped) }
                }
            }
            // высоту окна сравниваем с клавиатурой один раз, когда окно уже показалось: раньше это делалось при каждой
            // перекладке, и посреди анимации ответ на миг менялся — размытие выключалось и включалось, вся клавиатура
            // перерисовывалась и «прыгала»
            inputView?.postDelayed({ fitBlurToKeyboard() }, 450L)
            // проверка раз в полторы секунды, пока клавиатура на экране: размытие и подложка не должны пропадать
            // «в случайный момент», а высота окна могла измениться уже после первой проверки
            inputView?.let { it.removeCallbacks(blurWatch); blurWatchDelay = 1500L; it.postDelayed(blurWatch, 1500L) }
            ScriptHost.setVisible(true)
            ScriptHost.emit("show")
        }
    }

    /** Записи старше срока из настройки «Хранить» уходят из истории (закреплённые остаются). */
    private fun expireClips() {
        val old = ClipStore.expired(kb.clipboard, settings).filter { it !in kb.pinnedClips }
        if (old.isEmpty()) return
        kb.clipboard.removeAll(old.toSet())
        old.forEach {
            ClipStore.forget(it)
            if (it != kb.clipOffer) ClipImages.delete(it)
        }
        ClipStore.save(this, kb.clipboard)
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        lastWindowHiddenAt = SystemClock.uptimeMillis()
        deletedText = null
        toolsAfterPanel = false
        invalidatePredictions()
        inputView?.removeCallbacks(blurWatch)
        stopAllVoice()
        WordPredictorEngine.flush()
        // Откладываем сброс UI на 180 мс: если система на мгновение переключила фокус
        // между ячейками OTP-кода или переоткрыла поле в Telegram — клавиатура вообще не моргнёт!
        pendingHideResetJob?.cancel()
        pendingShowEnsureJob?.cancel()
        pendingShowEnsureJob = null
        pendingHideResetJob = serviceScope.launch {
            delay(180L)
            if (isInputViewActuallyShown()) return@launch
            kb.instantUi = true
            kb.windowVisible = false
            kb.panel = ActivePanel.KEYBOARD
            kb.toolbarOpen = false
            moveLifecycle(Lifecycle.State.CREATED)
            ScriptHost.emit("hide")
            ScriptHost.setVisible(false)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val hidden = !isInputViewShown
        val critical = level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        val low = level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        val background = level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        val uiHidden = level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        if (uiHidden || low) {
            ThemeAssets.clearCache()
            NeuralLM.trimMemory(aggressive = critical || (hidden && (background || low)))
        }
        if (critical || (hidden && background)) {
            NeuralSwipeDecoder.trimMemory()
            WordPredictorEngine.trimMemory()
        }
    }

    override fun onConfigureWindow(win: Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        super.onConfigureWindow(win, isFullscreen, isCandidatesOnly)
        if (!isFullscreen && !settings.floating && ScriptHost.modScreen == null) {
            val attrs = win.attributes
            if (attrs.width != android.view.ViewGroup.LayoutParams.MATCH_PARENT ||
                attrs.height != android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            ) {
                win.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            if (attrs.gravity != android.view.Gravity.BOTTOM) {
                win.setGravity(android.view.Gravity.BOTTOM)
            }
        }
        applyWindowColors()
    }

    override fun onDestroy() {
        if (ScriptHost.bridge === this) ScriptHost.bridge = null
        WordPredictorEngine.onDictionaryLoaded = null
        SystemSpell.onResult = null
        SystemSpell.close()
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        ClipStore.stop(this)
        runCatching { unregisterReceiver(powerReceiver) }
        predictionJob?.cancel()
        whisperRecorder.stopAndDiscard()
        voice.release()
        WordPredictorEngine.flush()
        serviceScope.cancel()
        super.onDestroy()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
    }

    private fun applyWindowColors() {
        val w = window?.window ?: return
        runCatching {
            val blur = Build.VERSION.SDK_INT >= 31 && blurRadius > 0
            blurGuard?.let { g -> (if (blur) View.VISIBLE else View.GONE).let { v -> if (g.visibility != v) g.visibility = v } }
            val bg = if (blur) Triple(blurRadius, blurTint, blurCornerDp) else 0
            if (w !== appliedWindow) {
                // один раз на окно: повторный вызов заново раздаёт отступы окна, и клавиатура на кадр сдвигалась
                WindowCompat.setDecorFitsSystemWindows(w, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) w.isNavigationBarContrastEnforced = false
                // в альбомной ориентации окно заходит и под вырез камеры — по бокам не видно приложения под клавиатурой
                if (Build.VERSION.SDK_INT >= 30) w.attributes = w.attributes.apply {
                    layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else if (Build.VERSION.SDK_INT >= 28) w.attributes = w.attributes.apply {
                    layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            if (bg != appliedBg || w !== appliedWindow) {
                appliedWindow = w
                appliedBg = bg
                if (blur) {
                    w.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
                    w.setDimAmount(0f)
                    if (!settings.floating && ScriptHost.modScreen == null) {
                        w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
                        w.setGravity(android.view.Gravity.BOTTOM)
                    }
                    // Слишком большой радиус (>150px) на HyperOS/Samsung/Vivo система может молча игнорировать
                    val clampedRadius = blurRadius.coerceIn(1, 150)
                    val r = blurCornerDp * resources.displayMetrics.density
                    val samsungApplied = SamsungBlur.isSystemAllowed(this) &&
                        SamsungBlur.apply(inputView, clampedRadius, blurTint, r)
                    if (samsungApplied) {
                        // На Samsung One UI размытие и дымка рисуются прямо на inputView через SemBlurInfo
                        blurDrawable = null
                        w.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
                        w.setBackgroundBlurRadius(0)
                    } else {
                        SamsungBlur.clear(inputView)
                        // размытие повторяет форму фона окна: скруглённый сверху прямоугольник с дымкой
                        val shape = android.graphics.drawable.GradientDrawable().apply {
                            setColor(blurTint)
                            // одинаковый радиус у всех углов: только тогда контур фона — скруглённый прямоугольник,
                            // и система скругляет по нему размытие (иначе оно торчит за углами клавиатуры)
                            cornerRadius = r
                        }
                        blurDrawable = shape
                        w.setBackgroundDrawable(shape)
                        w.setBackgroundBlurRadius(clampedRadius)
                        if (!w.decorView.isAttachedToWindow) {
                            w.decorView.post {
                                if (blurRadius > 0 && blurDrawable === shape) {
                                    runCatching { w.setBackgroundBlurRadius(blurRadius.coerceIn(1, 150)) }
                                }
                            }
                        }
                    }
                } else {
                    SamsungBlur.clear(inputView)
                    blurDrawable = null
                    w.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
                    if (Build.VERSION.SDK_INT >= 31) w.setBackgroundBlurRadius(0)
                }
            }
            // частоту экрана клавиатура не трогает: ограничение до 60 Гц переводило в 60 Гц весь экран
            // (на телефонах 90/120 Гц всё начинало «лагать»), а переключение частоты давало мелькание
            if (appliedEco != false) {
                appliedEco = false
                if (w.attributes.preferredRefreshRate != 0f) w.attributes = w.attributes.apply { preferredRefreshRate = 0f }
            }
            navColor?.let {
                @Suppress("DEPRECATION")
                if (w.navigationBarColor != it) w.navigationBarColor = it
            }
            val insets = WindowInsetsControllerCompat(w, w.decorView)
            if (insets.isAppearanceLightNavigationBars != navLight) insets.isAppearanceLightNavigationBars = navLight
        }
    }

    /**
     * Размытие делает система по границам окна. На части прошивок окно клавиатуры выше самой клавиатуры —
     * тогда размытие легло бы на весь экран; в этом случае отключаем его и рисуем обычный фон темы.
     */
    private fun restoreBlurIfLost() {
        if (Build.VERSION.SDK_INT < 31 || blurRadius <= 0) return
        val w = window?.window ?: return
        // фон окна подменили (смена окна, конфигурации, прошивка) — размытие осталось бы без подложки и дымки:
        // клавиатура выглядела бы просто прозрачной. Ставим всё заново. Сам объект система может оборачивать,
        // поэтому сравниваем не его, а наличие: фона нет или он стал пустым цветом
        val bg = w.decorView.background
        if (blurDrawable != null && (bg == null || bg is ColorDrawable)) {
            appliedBg = null
            // что-то изменилось — проверяем чаще, пока фон снова не устоится
            blurWatchDelay = 1500L
            applyWindowColors()
        }
    }

    private fun fitBlurToKeyboard() {
        if (Build.VERSION.SDK_INT < 31) return
        if (SamsungBlur.available && SamsungBlur.isSystemAllowed(this)) {
            overflowStreak = 0
            if (WindowBlur.overflow) WindowBlur.overflow = false
            return
        }
        val w = window?.window ?: return
        val decor = w.decorView
        val v = inputView ?: return
        if (!v.isAttachedToWindow || v.height == 0 || decor.height == 0 || !isInputViewShown) return
        val d = resources.displayMetrics.density
        // снизу окно может быть выше клавиатуры на полосу навигации, которую с Android 13 рисует сама система
        // в окне клавиатуры: размытие под ней только продолжает фон вниз. Раньше из-за этого размытие
        // выключалось у многих (жестовая навигация, Android 13+). Выключаем, только если окно намного выше.
        val overflow = decor.height - v.height > (96 * d).toInt() || decor.width - v.width > (4 * d).toInt()
        if (overflow && !settings.floating && ScriptHost.modScreen == null && overflowStreak == 0) {
            // Пробуем вернуть окну высоту по содержимому (например, после выхода из плавающего режима)
            runCatching {
                w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
                w.setGravity(android.view.Gravity.BOTTOM)
            }
        }
        // выключаем размытие только если окно высокое несколько проверок подряд: на миг оно бывает выше при анимации
        overflowStreak = if (overflow) overflowStreak + 1 else 0
        val off = overflowStreak >= 3
        if (off != WindowBlur.overflow) {
            WindowBlur.overflow = off
            // окно изменилось — ближайшие проверки делаем чаще
            blurWatchDelay = 1500L
        }
    }

    // ------------------------------------------------------------------ поле ввода

    private var sessionAutoIncognito = false
    private val isIncognito: Boolean get() = settings.incognito || sessionAutoIncognito

    private fun computeFlags(info: EditorInfo?): FieldFlags {
        if (info == null) return FieldFlags()
        val type = info.inputType
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        val text = cls == InputType.TYPE_CLASS_TEXT || cls == InputType.TYPE_NULL
        val password = (cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        val emailLike = cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
        val isUri = cls == InputType.TYPE_CLASS_TEXT && variation == InputType.TYPE_TEXT_VARIATION_URI
        val noSuggest = (type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        val capFlags = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_CAP_WORDS or
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        // Minecraft's chat can retain the previous composing text when it is replaced.
        // Commit each key separately there so the editor never receives the prefix twice.
        val directTyping = info.packageName == "com.mojang.minecraftpe"
        // В адресной строке браузера (URI / Omnibox) показываем подсказки для поисковых запросов,
        // но автоисправление держим выключенным, чтобы случайно не портить URL.
        val suggestions = text && !password && !emailLike && !directTyping
        return FieldFlags(
            isPassword = password,
            isUri = isUri,
            suggestions = suggestions,
            // многие приложения ставят «без подсказок» в обычные поля сообщений — из-за этого исправления
            // работали лишь в части приложений; по настройке исправляем везде, кроме паролей, почты и адресов
            autoCorrect = suggestions && !isUri && (!noSuggest || settings.correctEverywhere),
            autoCap = text && !password && !emailLike && !isUri && (type and capFlags) != 0,
            directTyping = directTyping
        )
    }

    /** Поле ввода, чтобы отличить перезапуск окна в том же поле от перехода в новое. */
    private fun fieldKey(info: EditorInfo?): String =
        (info?.packageName ?: "") + "/" + (info?.fieldId ?: -1)

    private fun resetForInput(info: EditorInfo?, restarting: Boolean) {
        invalidatePredictions()
        deletedText = null
        redoDeletedText = null
        pendingTouch = null
        wordTouches.clear()
        touchesFor = ""
        inputGeneration++
        flags = computeFlags(info)
        kb.passwordField = flags.isPassword
        val noLearn = settings.autoIncognitoPrivate && ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        val pkg = info?.packageName.orEmpty().lowercase()
        val appMatch = pkg.isNotEmpty() && settings.incognitoAppSet.any { pkg == it || pkg.contains(it) }
        sessionAutoIncognito = noLearn || appMatch
        kb.autoIncognito = sessionAutoIncognito
        // в поле пароля и в инкогнито моды не видят ни набираемого текста, ни буфера
        ScriptHost.privateMode = flags.isPassword || isIncognito
        val inputType0 = info?.inputType ?: 0
        val cls0 = inputType0 and InputType.TYPE_MASK_CLASS
        val var0 = inputType0 and InputType.TYPE_MASK_VARIATION
        val emailLike = cls0 == InputType.TYPE_CLASS_TEXT && (var0 == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            var0 == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
        kb.glideAllowed = flags.suggestions || (!flags.isPassword && !flags.directTyping && !emailLike &&
            (cls0 == InputType.TYPE_CLASS_TEXT || cls0 == InputType.TYPE_NULL))
        glideWord = false
        tokenHasSymbol = true
        composing = ""
        composingStart = -1
        rawComposing = ""
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        lastTypedChar = null
        // язык могли выключить в настройках
        val enabled = Languages.enabled(settings)
        if (enabled.none { it == kb.language }) kb.language = enabled.first()
        WordPredictorEngine.prepare(this, predictionLang())
        expSelStart = info?.initialSelStart ?: -1
        expSelEnd = info?.initialSelEnd ?: -1
        val imeOptions = info?.imeOptions ?: 0
        kb.enterAction = if ((imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) ENTER_NEWLINE
        else imeOptions and EditorInfo.IME_MASK_ACTION
        if (!restarting) {
            toolsAfterPanel = false
            kb.panel = ActivePanel.KEYBOARD
            kb.toolbarOpen = false
            kb.toolsDismissed = false
            kb.translatorInput = ""
            kb.translatorCursor = 0
            kb.translatorResult = ""
            kb.translatorLoading = false
        }
        val cls = (info?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
        val numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME
        // смена языка переподключает подтип ввода, и окно может перезапуститься в том же поле: страница
        // символов остаётся («?123» не превращается в буквы); при restarting — тот же сеанс ввода
        val keepPage = keepSymbolsPageFor?.let { it == KEEP_PAGE_ANY_FIELD || it == fieldKey(info) } == true
        keepSymbolsPageFor = null
        kb.symbolsPage = when {
            numeric -> 1
            restarting || keepPage -> kb.symbolsPage
            else -> 0
        }
        if (kb.symbolsPage == 0 || (!restarting && !keepPage)) typedOnSymbolsPage = false
        kb.numberPad = settings.numberPad && (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE)
        kb.phoneField = cls == InputType.TYPE_CLASS_PHONE
        tapWord = null
        kb.selectMode = false
        kb.idleAiVisible = false
        kb.lastTypingAt = SystemClock.uptimeMillis()
        kb.spaceTrackpadActive = false
        kb.spaceTrackpadSelecting = false
        kb.spaceCursorMoving = false
        spaceSelAnchor = -1
        spaceSelFocus = -1
        spaceSelMaxOffset = -1
        cursorIdlePredJob?.cancel()
        kb.shift = if (autoCapAllowed() && startsSentence(info)) ShiftState.SINGLE else ShiftState.OFF
        autoShift = kb.shift == ShiftState.SINGLE
        noCorrectWord = false
        schedulePredictions()
        if (ScriptHost.has("start")) ScriptHost.emit("start", scriptField())
        ScriptHost.appChanged(info?.packageName.orEmpty())
    }

    /**
     * Курсор стоит в начале предложения. На Android 11+ читаем initialTextBeforeCursor без единого IPC;
     * если приложение его не передало — берём быструю подсказку из EditorInfo, а текст проверяем в фоне,
     * чтобы не вешать главный поток при открытии клавиатуры в Chrome/Telegram.
     */
    private fun startsSentence(info: EditorInfo?): Boolean {
        startAutoCapJob?.cancel()
        val initialBefore = if (Build.VERSION.SDK_INT >= 30) {
            runCatching { info?.getInitialTextBeforeCursor(64, 0) }.getOrNull()
        } else null
        if (initialBefore != null) {
            if (initialBefore.isEmpty() && expSelStart == 0 && expSelEnd == 0 && flags.suggestions && !flags.isUri) {
                contextAtCursor = PredictionContext.START
            }
            return capsAfter(initialBefore)
        }
        val hint = (info?.initialCapsMode ?: 0) != 0 || (info?.initialSelStart ?: -1) == 0
        val ic = currentInputConnection
        if (ic != null) {
            val gen = inputGeneration
            val rev = editRevision
            startAutoCapJob = serviceScope.launch {
                val before = withContext(contextReader) {
                    runCatching { ic.getTextBeforeCursor(64, 0) }.getOrNull()
                } ?: return@launch
                if (gen != inputGeneration || rev != editRevision || composing.isNotEmpty()) return@launch
                if (before.isEmpty() && expSelStart == 0 && expSelEnd == 0 && flags.suggestions && !flags.isUri) {
                    contextAtCursor = PredictionContext.START
                }
                if (autoCapAllowed() && kb.shift != ShiftState.CAPS_LOCK) {
                    val cap = capsAfter(before)
                    if (cap != (kb.shift == ShiftState.SINGLE)) {
                        kb.shift = if (cap) ShiftState.SINGLE else ShiftState.OFF
                        autoShift = cap
                    }
                }
            }
        }
        return hint
    }

    private fun capsAfter(before: CharSequence): Boolean {
        val trimmed = before.trimEnd()
        if (trimmed.isEmpty()) return true
        if (before.lastOrNull() == '\n') return true
        // заглавная — только после знака конца предложения и пробела
        return trimmed.length < before.length && trimmed.last() in ".!?…"
    }

    /** У письменностей без заглавных Shift включает второй ряд букв — его нельзя включать автоматически. */
    private fun autoCapAllowed() = flags.autoCap && settings.autoCapitalize && kb.language.hasCase &&
        kb.language.composer != Composer.BANGLA_PHONETIC

    private fun requestAutoCap() {
        if (autoCapAllowed() && kb.shift == ShiftState.OFF) {
            kb.shift = ShiftState.SINGLE
            autoShift = true
        }
    }

    /** Поле в нашем же приложении: обработка сдвигов курсора отложена до конца текущей правки. */
    private val selectionHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var deferredSelection = false
    private var inputGeneration = 0

    private fun resumeEditor(write: PendingEditorWrite<InputConnection>): InputConnection? =
        write.resolve(inputGeneration, currentInputConnection)

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        // поле в этом же приложении (проверка клавиатуры в настройках): система зовёт onUpdateSelection прямо изнутри
        // setComposingText — раньше, чем клавиатура запомнила, что набрала. Сдвиг курсора выглядел чужим, слово
        // «отпускалось», и следующая буква вставляла его заново: «ПрПривПривет». Разбираем такие сдвиги после правки
        if (!deferredSelection && currentInputEditorInfo?.packageName == packageName) {
            val generation = inputGeneration
            selectionHandler.post {
                if (generation != inputGeneration) return@post
                deferredSelection = true
                try {
                    onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
                } finally {
                    deferredSelection = false
                }
            }
            return
        }
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (ScriptHost.has("selection")) ScriptHost.emit("selection", mapOf("start" to newSelStart, "end" to newSelEnd))
        // в поле появился текст — панель функций уступает подсказкам сразу, без ожидания предсказаний
        if (newSelStart > 0 || newSelEnd > 0 || candidatesEnd > 0) {
            editorClearJob?.cancel()
            if (kb.fieldEmpty) kb.fieldEmpty = false
        } else if (!kb.fieldEmpty && deletedText == null && EditorClearProbe.isUnexpectedReset(
            oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd, expSelStart, expSelEnd
        )) {
            // Check before filtering delayed selection callbacks; 0/0 alone does not mean empty.
            checkEditorWasCleared()
        }
        if (expSelStart < 0 || expSelEnd < 0) {
            if (composing.isNotEmpty()) {
                composingStart = if (candidatesStart >= 0) candidatesStart else newSelStart
                expect(composingStart + composing.length)
            } else {
                expSelStart = newSelStart
                expSelEnd = newSelEnd
                if (newSelStart == newSelEnd && newSelStart >= 0 && !kb.spaceTrackpadActive && !kb.spaceCursorMoving) {
                    inspectCursor(newSelStart)
                    schedulePredictions()
                }
            }
            return
        }
        val lostComposition = typedCorrection?.lostRegion(
            candidatesStart, candidatesEnd, composingStart, expSelStart,
            oldSelStart == newSelStart && newSelStart == expSelStart && newSelEnd == expSelEnd
        ) == true
        if (!lostComposition && isBelatedUpdate(oldSelStart, newSelStart, oldSelEnd, newSelEnd)) return
        // приложение сдвинуло текст по-своему (что-то вставило перед словом, пересчитало позиции), но набираемое
        // слово цело и курсор сразу за ним — это всё ещё наш набор. Раньше слово тут обрывалось: подсказки и
        // исправления в таких приложениях почти не работали
        if (composing.isNotEmpty() && candidatesStart >= 0 && candidatesEnd - candidatesStart == composing.length &&
            newSelStart == newSelEnd && newSelStart == candidatesEnd
        ) {
            if (composingStart != candidatesStart) {
                lastCommittedWord = ""
                typedCorrection?.invalidate()
            }
            composingStart = candidatesStart
            expect(candidatesEnd)
            return
        }
        // курсор переместил пользователь или само приложение
        resetGlidePreviewState()
        glides.cancel()
        contextAtCursor = null
        deletedText = null
        tokenHasSymbol = true
        if (spaceSelAnchor >= 0 && (newSelStart != kotlin.math.min(spaceSelAnchor, spaceSelFocus) || newSelEnd != kotlin.math.max(spaceSelAnchor, spaceSelFocus))) {
            spaceSelAnchor = -1
            spaceSelFocus = -1
            spaceSelMaxOffset = -1
        }
        expSelStart = newSelStart
        expSelEnd = newSelEnd
        if (composing.isNotEmpty()) {
            currentInputConnection?.finishComposingText()
            composing = ""
            composingStart = -1
        }
        lastCommittedWord = ""
        lastTypedChar = null
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        glideWord = false
        tapWord = null
        if (!kb.spaceTrackpadActive && !kb.spaceCursorMoving) {
            if (newSelStart == newSelEnd && newSelStart >= 0) inspectCursor(newSelStart)
            schedulePredictions()
        }
    }

    /** Курсор переставили: Shift по месту в предложении и слово под курсором для исправления (в фоне, без блокировки UI). */
    private fun inspectCursor(pos: Int) {
        inspectCursorJob?.cancel()
        val ic = currentInputConnection ?: return
        val gen = inputGeneration
        val rev = editRevision
        val needTapWord = flags.suggestions && !flags.isPassword && kb.language.composer == Composer.NONE
        inspectCursorJob = serviceScope.launch {
            val pair = withContext(contextReader) {
                val before = runCatching { ic.getTextBeforeCursor(48, 0) }.getOrNull() ?: return@withContext null
                val after = if (needTapWord) runCatching { ic.getTextAfterCursor(48, 0) }.getOrNull() else null
                before to after
            } ?: return@launch
            if (gen != inputGeneration || rev != editRevision || expSelStart != pos || expSelEnd != pos) return@launch
            val (before, after) = pair
            if (autoCapAllowed() && kb.shift != ShiftState.CAPS_LOCK) {
                val cap = capsAfter(before)
                if (cap != (kb.shift == ShiftState.SINGLE)) {
                    kb.shift = if (cap) ShiftState.SINGLE else ShiftState.OFF
                    autoShift = cap
                }
            }
            if (!needTapWord || after == null) return@launch
            var l = before.length
            while (l > 0 && (isWordLetter(before[l - 1]) || before[l - 1] in "'’")) l--
            var r = 0
            while (r < after.length && (isWordLetter(after[r]) || after[r] in "'’")) r++
            // слово должно уместиться в прочитанный кусок целиком
            if ((l == 0 && before.length == 48) || r == 48) return@launch
            val word = (before.substring(l) + after.substring(0, r)).trim('\'', '’')
            if (word.length < 2 || word.any { it.isDigit() }) return@launch
            val left = before.substring(l).takeWhile { it in "'’" }.length
            val start = pos - (before.length - l) + left
            val tw = TapWord(start, start + word.length, word)
            tapWord = tw
            if (!flags.isUri && composing.isEmpty()) scheduleTapWord(tw)
        }
    }

    private fun isBelatedUpdate(oldStart: Int, newStart: Int, oldEnd: Int, newEnd: Int): Boolean {
        if (expSelStart == newStart && expSelEnd == newEnd) return true
        if (expSelStart == oldStart && expSelEnd == oldEnd && (oldStart != newStart || oldEnd != newEnd)) return false
        return newStart == newEnd &&
            (newStart - oldStart).toLong() * (expSelStart - newStart) >= 0 &&
            (newEnd - oldEnd).toLong() * (expSelEnd - newEnd) >= 0
    }

    private fun expect(pos: Int) {
        contextAtCursor = null
        expSelStart = pos
        expSelEnd = pos
    }

    private fun expectUnknown() {
        expect(-1)
    }

    private fun selectionStart(): Int = if (expSelStart < 0) -1 else min(expSelStart, expSelEnd)

    private fun icSetComposing(ic: InputConnection, word: String) {
        tapWord = null
        val context = contextAtCursor
        if (composing.isEmpty() || composingStart < 0) composingStart = selectionStart()
        composing = word
        if (context != null && word.isNotEmpty()) composingContext = context
        lastTypedChar = word.lastOrNull()
        if (composingStart >= 0) expect(composingStart + word.length) else expectUnknown()
        if (!ic.setComposingText(word, 1)) typedCorrection = null
    }

    private fun icCommit(ic: InputConnection, text: String): Boolean {
        tapWord = null
        val base = if (composing.isNotEmpty()) composingStart else selectionStart()
        composing = ""
        composingStart = -1
        if (text.isNotEmpty()) lastTypedChar = text.last()
        if (base >= 0) expect(base + text.length) else expectUnknown()
        // очень длинный текст (из буфера) уходит в приложение частями: один вызов упирается в лимит системы
        if (text.length <= 50_000) return ic.commitText(text, 1)
        for (chunk in text.chunked(50_000)) if (!ic.commitText(chunk, 1)) return false
        return true
    }

    private fun icDeleteBefore(ic: InputConnection, count: Int) {
        tapWord = null
        ic.deleteSurroundingText(count, 0)
        if (expSelStart >= 0 && expSelStart == expSelEnd) expect(max(0, expSelStart - count)) else expectUnknown()
        lastTypedChar = null
    }

    private fun correctionRequest(word: String, lang: KeyboardLanguage, touches: List<KeyTouch?>?): TypedCorrection.Request? {
        val s = settings
        val typed = typedCorrection ?: return null
        val adjusted = touchProfile()?.adjust(touches, word) ?: touches
        return typed.request(inputGeneration, s.autoCorrect && !noCorrectWord, flags,
            word, lang, s.autoCorrectStrength, lastCommittedWord, composingContext, adjusted)
    }

    private fun resolveCorrection(word: String): String? {
        val typed = typedCorrection ?: return null
        val lang = predictionLang()
        val request = correctionRequest(word, lang, touchesOf(word)) ?: return null
        if (word == "i" && lang.baseId == "en") return "I"
        val own = runCatching { typed.resolve(request) }.getOrNull() ?: return null
        // Запрос уходит уже при касании пробела. При отпускании используем готовый
        // ответ, не блокируя ввод в ожидании другого процесса.
        var c = if (systemSpellAllowed()) {
            WordPredictorEngine.mergeSystem(word, own, SystemSpell.cached(lang, word), lang, request.strength)
        } else own.text
        // мод может отменить исправление (false) или предложить своё (строка)
        if (!settings.incognito && ScriptHost.has("autocorrect") && !flags.isPassword) {
            for (r in ScriptHost.emit("autocorrect", mapOf("word" to word, "correction" to c))) {
                if (r == false) return null
                if (r is String && r.isNotEmpty()) c = r
            }
        }
        return if (c != null && c != word) c else null
    }

    /** Системная проверка правописания: не для паролей, инкогнито и письменностей без пробелов или со сборкой слогов. */
    private fun systemSpellAllowed(): Boolean {
        val s = settings
        return s.systemSpellcheck && !s.incognito && flags.suggestions && !flags.isPassword &&
            kb.language.autoCorrect && kb.language.composer == Composer.NONE
    }

    /** Касания по буквам слова — только если они точно относятся к нему (слово набрано по буквам). */
    private fun touchesOf(word: String): List<KeyTouch?>? =
        if (word.isNotEmpty() && touchesFor == word && wordTouches.size == word.length) wordTouches.toList() else null

    private fun trackTouch(before: String, after: String, touch: KeyTouch?) {
        if (touchesFor != before || wordTouches.size != before.length) {
            wordTouches.clear()
            repeat(before.length) { wordTouches.add(null) }
        }
        repeat(after.length - before.length) { wordTouches.add(touch) }
        touchesFor = after
    }

    private fun trimTouches(before: String, after: String) {
        if (touchesFor != before) return
        while (wordTouches.size > after.length) wordTouches.removeAt(wordTouches.lastIndex)
        touchesFor = after
    }

    private fun noteTypingActivity() {
        editRevision++
        kb.lastTypingAt = SystemClock.uptimeMillis()
        if (kb.idleAiVisible) kb.idleAiVisible = false
    }

    private fun invalidatePredictions() {
        predictionJob?.cancel()
        cursorIdlePredJob?.cancel()
        calcJob?.cancel()
        fieldEmptyJob?.cancel()
        inspectCursorJob?.cancel()
        startAutoCapJob?.cancel()
        editorClearJob?.cancel()
        resetGlidePreviewState()
        glides.cancel()
        noteTypingActivity()
        composingContext = null
        contextAtCursor = null
        DynamicZones.disable()
        typedCorrection?.invalidate()
        kb.suggestions = SuggestionChipModel.EMPTY_ROW
        kb.candidates = emptyList()
        cjk = emptyList()
        cjkFor = ""
        kb.calculation = null
    }

    private fun editorCalculation(): String? {
        if (!settings.inlineCalculator || !flags.suggestions || kb.panel != ActivePanel.KEYBOARD) return null
        if (expSelStart >= 0 && expSelStart != expSelEnd) return null
        val before = runCatching { currentInputConnection?.getTextBeforeCursor(Calc.EDITOR_LOOKBACK, 0) }.getOrNull() ?: return null
        return Calc.resultAfterEquals(before)
    }

    private fun scheduleEditorCalculation() {
        calcJob?.cancel()
        if (lastTypedChar != '=' || !settings.inlineCalculator || !flags.suggestions || kb.panel != ActivePanel.KEYBOARD ||
            (expSelStart >= 0 && expSelStart != expSelEnd)
        ) {
            kb.calculation = null
            return
        }
        val ic = currentInputConnection
        if (ic == null) {
            kb.calculation = null
            return
        }
        val gen = inputGeneration
        val rev = editRevision
        calcJob = serviceScope.launch {
            val before = withContext(contextReader) {
                runCatching { ic.getTextBeforeCursor(Calc.EDITOR_LOOKBACK, 0) }.getOrNull()
            }
            if (gen != inputGeneration || rev != editRevision || lastTypedChar != '=') return@launch
            kb.calculation = before?.let { Calc.resultAfterEquals(it) }?.let {
                SuggestionChipModel(it, it, isPrimary = true, isKeepExact = true, isCalculation = true)
            }
        }
    }

    private fun schedulePredictions(editorAlreadyEmpty: Boolean = false) {
        scheduleEditorCalculation()
        if (kb.panel == ActivePanel.TRANSLATE) {
            schedulePanelPredictions()
            return
        }
        // в поле мода подсказки для текста приложения были бы не к месту
        if (kb.panel == ActivePanel.SCRIPT_INPUT) {
            predictionJob?.cancel()
            if (scriptPickRow == null || kb.suggestions !== scriptPickRow) kb.suggestions = SuggestionChipModel.EMPTY_ROW
            return
        }
        predictionJob?.cancel()
        deletedText?.let { d ->
            val shown = d.trim().replace(Regex("\\s+"), " ").let { if (it.length > 18) "…" + it.takeLast(17) else it }
            kb.suggestions = listOf(
                SuggestionChipModel.EMPTY,
                SuggestionChipModel("↶ $shown", RESTORE_DELETED, isPrimary = true),
                SuggestionChipModel.EMPTY
            )
            return
        }
        val comp = kb.language.composer
        if (Cjk.isCjk(comp) && flags.suggestions && composing.isNotEmpty() && rawComposing.isNotEmpty()) {
            val raw = rawComposing
            val lang = predictionLang()
            kb.suggestions = SuggestionChipModel.EMPTY_ROW
            predictionJob = serviceScope.launch {
                val list = withContext(Dispatchers.Default) { Cjk.candidates(lang, raw) }
                cjk = list
                cjkFor = raw
                kb.candidates = list.map { it.text }
            }
            return
        }
        if (kb.candidates.isNotEmpty()) kb.candidates = emptyList()
        updateZones()
        if (!flags.suggestions) {
            kb.suggestions = SuggestionChipModel.EMPTY_ROW
            typedCorrection?.invalidate()
            return
        }
        val tw = tapWord
        val uri = flags.isUri
        if (!editorAlreadyEmpty) updateFieldEmpty()
        if (!uri && tw != null && composing.isEmpty()) {
            scheduleTapWord(tw)
            return
        }
        val word = composing
        val prev = lastCommittedWord
        val u = undo
        val lang = predictionLang()
        val capNext = kb.shift != ShiftState.OFF && lang.hasCase
        val s = settings
        val correct = s.autoCorrect && flags.autoCorrect && !(noCorrectWord && word.isNotEmpty())
        fun requestSpell() = if (word.isNotEmpty() && systemSpellAllowed()) {
            // в чужой процесс — только когда пальцы остановились; к пробелу запрос уходит сразу (flush)
            SystemSpell.request(this, lang, word, debounceMs = 90L)
            SystemSpell.cached(lang, word)
        } else null
        val spell = if (uri) null else requestSpell()
        val initialTouches = touchesOf(word)
        val typed = typedCorrection
        val request = correctionRequest(word, lang, initialTouches)
        predictionJob = serviceScope.launch {
            if (typed != null && request != null && typed.cached(request) == null) {
                val result = withContext(Dispatchers.Default) { runCatching { request.calculate() }.getOrNull() }
                if (result != null && typed === typedCorrection) typed.remember(request, result)
            }
            // Запрос контекста к приложению и выполнение модов не нужны для промежуточных нажатий.
            // The space decision is ready before the delay. Coalesce obsolete
            // intermediate completions during rapid typing on small devices.
            delay(if (limitedCpu) 105L else 24L)
            val context = predictionContext(word, prev)
            if (uri) {
                if (context.isUrl) {
                    kb.fieldEmpty = false
                    kb.suggestions = SuggestionChipModel.EMPTY_ROW
                    typedCorrection?.invalidate()
                    return@launch
                }
                if (tw != null && word.isEmpty()) {
                    scheduleTapWord(tw)
                    return@launch
                }
            }
            val sys = if (uri) requestSpell() else spell
            val touches = initialTouches ?: touchesOf(word)
            val shortcutKey = word.lowercase()
            val customShortcut = if (word.isNotEmpty() && !flags.isPassword) CustomShortcuts.lookup(s.customShortcuts, shortcutKey) else null
            val shortcut = if (word.isNotEmpty() && customShortcut == null) PluginRepository.shortcuts[shortcutKey] else null
            val personalShortcut = if (word.isNotEmpty() && customShortcut == null && shortcut == null) WordPredictorEngine.personalShortcuts[shortcutKey] else null
            val extra = if (ScriptHost.has("suggest")) ScriptHost.suggestions(word, prev) else emptyList()
            val cached = if (limitedCpu && request != null && request.previous == prev &&
                request.previous2 == context.previous2 && typed === typedCorrection) typed?.cached(request) else null
            val snap = withContext(Dispatchers.Default) {
                val me = coroutineContext[Job]
                WordPredictorEngine.predict(word, prev, u, lang, capNext, s.autoCorrectStrength, correct, touches, sys,
                    previous2 = context.previous2, contextBefore = context.line, cachedCorrection = cached,
                    cancelled = { me?.isActive == false })
            } ?: return@launch
            val chips = snap.chips.toMutableList()
            if (extra.isNotEmpty()) {
                chips[0] = SuggestionChipModel(extra[0], extra[0], isKeepExact = true)
                extra.getOrNull(1)?.let { chips[2] = SuggestionChipModel(it, it, isKeepExact = true) }
            }
            if (customShortcut != null) {
                chips[1] = SuggestionChipModel("→ " + customShortcut.replace('\n', ' ').take(24), customShortcut, isPrimary = true, isKeepExact = true)
            } else if (shortcut != null) {
                // сокращение плагина показываем главной подсказкой
                val expanded = PluginTemplates.expand(shortcut, clipboard = firstTextClip())
                chips[1] = SuggestionChipModel("→ " + expanded.replace('\n', ' ').take(24), expanded, isPrimary = true, isKeepExact = true)
            } else if (personalShortcut != null) {
                // сокращение из личного словаря Android
                chips[1] = SuggestionChipModel("→ " + personalShortcut.take(24), personalShortcut, isPrimary = true, isKeepExact = true)
            } else if (s.emojiSuggestions && extra.isEmpty()) {
                // подсказка эмодзи по текущему слову (или только что введённому перед пробелом) — как на iPhone
                val emojiQuery = when {
                    word.isNotEmpty() -> word
                    lastActionWasSpace && prev.isNotEmpty() -> prev
                    else -> ""
                }
                if (emojiQuery.isNotEmpty()) {
                    EmojiCatalog.suggestForWord(emojiQuery)?.let { em ->
                        chips[2] = SuggestionChipModel(em, em, isEmoji = true)
                    }
                }
            }
            // Полный прогноз с NeuralLM не меняет решение по пробелу.
            kb.suggestions = chips
        }
    }

    /** Динамические зоны клавиш — по набираемому слову; в паролях, почте и без словаря их нет. */
    private fun updateZones() {
        val lang = kb.language
        val split = settings.isSplitActive(resources.configuration, kb.numberPad)
        val ok = settings.dynamicZones && flags.suggestions && !flags.isPassword && lang.composer == Composer.NONE &&
            !split && kb.symbolsPage == 0 && panelInput == null && (composing.isEmpty() || composing.all { isWordLetter(it) })
        if (!ok) {
            DynamicZones.disable()
            return
        }
        val layout = predictionLang()
        if (WordPredictorEngine.hasDictionary(layout)) DynamicZones.update(layout, composing)
        else DynamicZones.disable()
    }

    /** Пусто ли поле: запрос к полю — только когда курсор в самом начале, и не на главном потоке. */
    private fun updateFieldEmpty() {
        fieldEmptyJob?.cancel()
        if (composing.isNotEmpty() || rawComposing.isNotEmpty() || flags.isPassword) {
            if (kb.fieldEmpty) kb.fieldEmpty = false
            if (kb.toolsDismissed) kb.toolsDismissed = false
            return
        }
        val pos = selectionStart()
        if (pos > 0) {
            if (kb.fieldEmpty) kb.fieldEmpty = false
            if (kb.toolsDismissed) kb.toolsDismissed = false
            return
        }
        // позиция неизвестна — не спрашиваем поле на каждой букве, оставляем как было
        if (pos < 0) return
        val ic = currentInputConnection
        if (ic == null) {
            if (kb.fieldEmpty) kb.fieldEmpty = false
            if (kb.toolsDismissed) kb.toolsDismissed = false
            return
        }
        val gen = inputGeneration
        val rev = editRevision
        fieldEmptyJob = serviceScope.launch {
            val empty = withContext(contextReader) {
                runCatching {
                    ic.getTextBeforeCursor(1, 0).isNullOrEmpty() && ic.getTextAfterCursor(1, 0).isNullOrEmpty()
                }.getOrDefault(false)
            }
            if (gen != inputGeneration || rev != editRevision) return@launch
            if (kb.fieldEmpty != empty) kb.fieldEmpty = empty
            if (!empty && kb.toolsDismissed) kb.toolsDismissed = false
        }
    }

    /** Варианты для слова, на которое нажали: только если оно с ошибкой или незнакомо. */
    private fun scheduleTapWord(tw: TapWord) {
        val lang = predictionLang()
        val s = settings
        val sys = if (systemSpellAllowed()) {
            SystemSpell.request(this, lang, tw.word)
            SystemSpell.cached(lang, tw.word)
        } else null
        // строку подсказок не очищаем заранее: пустая строка на миг, а потом варианты — мелькание
        predictionJob = serviceScope.launch {
            val snap = withContext(Dispatchers.Default) {
                val me = coroutineContext[Job]
                WordPredictorEngine.predict(tw.word, "", null, lang, false, s.autoCorrectStrength, true, null, sys, true) { me?.isActive == false }
            } ?: return@launch
            if (tapWord != tw) return@launch
            val useful = !(snap.known && snap.autoCorrection == null) && snap.chips.any { !it.isEmpty && it.commitWord != tw.word }
            kb.suggestions = if (useful) snap.chips else SuggestionChipModel.EMPTY_ROW
        }
    }

    /** Заменить слово под курсором выбранным вариантом. */
    private fun replaceTapWord(ic: InputConnection, tw: TapWord, chip: SuggestionChipModel) {
        val word = chip.commitWord
        if (chip.isKeepExact && word == tw.word) {
            WordPredictorEngine.rejectCorrection(predictionLang(), word)
            learn("", word, WordPredictorEngine.LEARNED_TYPO)
        } else {
            ic.beginBatchEdit()
            ic.setComposingRegion(tw.start, tw.end)
            ic.commitText(word, 1)
            ic.endBatchEdit()
            expect(tw.start + word.length)
            learn("", word)
        }
        tapWord = null
        // дальше — подсказки следующего слова, а не пустая строка до первой буквы
        lastCommittedWord = word
        schedulePredictions()
    }

    /** Считываем поле только один раз за непрерывный набор слова. */
    private suspend fun predictionContext(word: String, previous: String): PredictionContext {
        if (flags.isPassword || !flags.suggestions) return PredictionContext.EMPTY
        val uri = flags.isUri
        if (!uri) {
            if (word.isNotEmpty()) composingContext?.let { return it }
            else contextAtCursor?.let { return it }
            if (word.isEmpty() && previous.isEmpty()) return PredictionContext.EMPTY
        }
        val ic = currentInputConnection
        val start = composingStart
        val context = withContext(contextReader) {
            PredictionContext.read(word, previous, uri) { ic?.getTextBeforeCursor(it, 0) }
        }
        // withContext отбрасывает результат при отмене задания (новая буква, другое поле).
        if (context.matchesComposition && start >= 0 && start == composingStart &&
            composing == word && lastCommittedWord == previous && !flags.isUri
        ) composingContext = context
        return context
    }

    private fun learn(previous: String, word: String, boost: Int = 1, previous2: String = composingContext?.previous2.orEmpty()) {
        // латиница пиньиня/ромадзи — не слова языка
        if (Cjk.isCjk(kb.language.composer)) return
        if (!flags.isPassword && !flags.isUri && flags.suggestions && !settings.incognito) {
            WordPredictorEngine.learn(predictionLang(), previous, word, boost, previous2)
        }
        if (ScriptHost.has("word") && !flags.isPassword && !settings.incognito) ScriptHost.emit("word", mapOf("word" to word, "previous" to previous))
    }

    // ------------------------------------------------------------------ корейский и Telex

    private fun composeRaw(c: Composer, raw: String): String = when (c) {
        Composer.HANGUL -> Hangul.compose(raw)
        Composer.TELEX -> Telex.compose(raw)
        Composer.KANA -> Cjk.display(Composer.KANA, raw)
        Composer.ETHIOPIC -> Ethiopic.compose(raw)
        Composer.BANGLA_PHONETIC -> BanglaPhonetic.compose(raw)
        Composer.PINYIN, Composer.NONE -> raw
    }

    /** Буквы, огласовки и персидский полупробел продолжают слово. */
    private fun isWordLetter(ch: Char): Boolean {
        if (ch.isLetter() || (ch == Languages.ZERO_WIDTH_NON_JOINER && kb.language.id == "fa")) return true
        val t = Character.getType(ch)
        return t == Character.NON_SPACING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt()
    }

    // ------------------------------------------------------------------ набор текста

    private fun typeCharacter(text: String, touch: KeyTouch? = null, typingShift: ShiftState = kb.shift) {
        if (!isIncognito && settings.typingStatsEnabled && !flags.isPassword && panelInput == null) {
            TypingSummaryStore.onTextTyped(text.length, wordCompleted = false)
        }
        val ic = currentInputConnection ?: return
        // может понадобиться стереть поставленный сам пробел — тогда стирание и ввод одним действием,
        // иначе пробел в поле на кадр пропадал и появлялся
        val batch = punctSpace
        if (batch) ic.beginBatchEdit()
        try {
            typeCharacterIn(ic, text, touch, typingShift)
        } finally {
            if (batch) ic.endBatchEdit()
        }
    }

    private fun typeCharacterIn(ic: InputConnection, text: String, touch: KeyTouch?, typingShift: ShiftState) {
        val afterSpace = lastActionWasSpace
        lastActionWasSpace = false
        val ch = text.singleOrNull()
        val comp = kb.language.composer
        val compoundLetter = ch == null && text.isNotEmpty() && comp == Composer.NONE && text.all(::isWordLetter)
        // «http:» + «/» или «слово,» + «@»: поставленный сам пробел здесь лишний
        if (punctSpace) {
            punctSpace = false
            if (autoSpace && composing.isEmpty() && ch != null && ch in "/\\@)]}") {
                icDeleteBefore(ic, 1)
                autoSpace = false
            }
        }
        if (!compoundLetter && (ch == null || (!isWordLetter(ch) && !ch.isWhitespace()))) tokenHasSymbol = true
        if (ch != null && ch.isWhitespace()) tokenHasSymbol = false
        // буква сразу после слова из свайпа начинает новое слово
        if (glideWord && composing.isNotEmpty() && (compoundLetter || ch?.isLetter() == true)) {
            learn(lastCommittedWord, composing)
            lastCommittedWord = composing
            icCommit(ic, "$composing ")
        }
        glideWord = false
        if (ch != null && settings.autoPair && tryAutoPair(ic, ch)) return
        // «--» → «—» (не в паролях, адресах и почте: там два дефиса — это два дефиса)
        if (ch == '-' && flags.suggestions && !flags.isUri && settings.dashMerge && mergeDash(ic)) return
        if (flags.directTyping || (!flags.suggestions && (comp == Composer.NONE || Cjk.isCjk(comp)))) {
            icCommit(ic, composing + text)
            undo = null
            autoSpace = false
            return
        }
        if (Cjk.isCjk(comp)) {
            typeCjk(ic, comp, text, ch)
            return
        }
        val phoneticSign = comp == Composer.BANGLA_PHONETIC && ch != null && ch in "^`"
        if (compoundLetter || phoneticSign || (ch != null && (isWordLetter(ch) || ((ch == '\'' || ch == '’' || ch == '-') && composing.isNotEmpty())))) {
            undo = null
            autoSpace = false
            if (comp != Composer.NONE) {
                // слово собирается из нажатых клавиш: ㅎㅏㄴ → 한, tieengs → tiếng
                if (composeRaw(comp, rawComposing) != composing) rawComposing = composing
                rawComposing += text
                icSetComposing(ic, composeRaw(comp, rawComposing))
            } else {
                val before = composing
                if (before.isEmpty()) {
                    typedCorrection = TypedCorrection(inputGeneration)
                    noCorrectWord = typingShift == ShiftState.CAPS_LOCK || (typingShift == ShiftState.SINGLE && !autoShift) ||
                        lastTypedChar?.let { it.isLetterOrDigit() || it in "@#/_\\" } == true
                }
                icSetComposing(ic, before + text)
                trackTouch(before, composing, touch)
            }
            schedulePredictions()
            return
        }
        if (ch != null && ch in ".,!?:;،؟؛") {
            // после слова (не после цифры: «1,5», «12:30») за запятой, «!», «?», «;» и «:» сразу встаёт пробел
            var afterWord = composing.isNotEmpty() || (afterSpace && charBeforeSpace?.let { isWordLetter(it) } == true) ||
                (autoSpace && charBeforeAutoSpace?.let { isWordLetter(it) } == true) || lastTypedChar?.let { isWordLetter(it) } == true
            // курсор поставили после слова, набранного раньше: что перед ним — спрашиваем у поля (один символ)
            if (!afterWord && !afterSpace && !autoSpace && !flags.isUri && settings.autoSpacePunct && ch in ",!?;:،؟؛" && composing.isEmpty()) {
                afterWord = runCatching { ic.getTextBeforeCursor(1, 0)?.lastOrNull() }.getOrNull()?.let { isWordLetter(it) } == true
            }
            val spaceAfter = !flags.isUri && settings.autoSpacePunct && ch in ",!?;:،؟؛" && afterWord
            // «слово ,» → «слово, »: пробел после слова переезжает за знак, как в Gboard
            if (!flags.isUri && settings.smartPunctuation && afterSpace && !autoSpace && composing.isEmpty() && charBeforeSpace?.isLetterOrDigit() == true) {
                ic.beginBatchEdit()
                icDeleteBefore(ic, 1)
                icCommit(ic, "$text ")
                ic.endBatchEdit()
                tokenHasSymbol = true
                undo = null
                markPunctSpace(ch)
                schedulePredictions()
                return
            }
            commitWithBoundary(ic, if (spaceAfter) "$text " else text)
            if (spaceAfter) markPunctSpace(ch)
            schedulePredictions()
            return
        }
        val word = composing
        if (word.isNotEmpty()) {
            learn(lastCommittedWord, word)
            lastCommittedWord = word
        }
        icCommit(ic, word + text)
        undo = null
        autoSpace = false
        schedulePredictions()
    }

    /** Второй дефис подряд: пара «--» становится длинным тире «—». */
    private fun mergeDash(ic: InputConnection): Boolean {
        if (composing.isNotEmpty()) {
            // «слово-» набирается как одно слово — дефис в конце его и есть первый из пары
            if (!composing.endsWith('-') || kb.language.composer != Composer.NONE) return false
            val word = composing.dropLast(1)
            ic.beginBatchEdit()
            if (word.isNotEmpty()) {
                learn(lastCommittedWord, word)
                lastCommittedWord = word
            }
            icCommit(ic, "$word—")
            ic.endBatchEdit()
        } else {
            if (lastTypedChar != '-') return false
            if (runCatching { ic.getTextBeforeCursor(1, 0) }.getOrNull()?.toString() != "-") return false
            ic.beginBatchEdit()
            icDeleteBefore(ic, 1)
            icCommit(ic, "—")
            ic.endBatchEdit()
        }
        undo = null
        autoSpace = false
        tokenHasSymbol = true
        schedulePredictions()
        return true
    }

    /** Пиньинь и ромадзи: латинские буквы копятся в набираемом, остальное сначала вставляет лучший вариант. */
    private fun typeCjk(ic: InputConnection, comp: Composer, text: String, ch: Char?) {
        undo = null
        autoSpace = false
        val latin = ch != null && (ch in 'a'..'z' || ch in 'A'..'Z')
        val joiner = composing.isNotEmpty() && ((ch == '\'' && comp == Composer.PINYIN) || (ch == '-' && comp == Composer.KANA))
        if (latin || joiner) {
            if (composing.isEmpty()) {
                rawComposing = ""
                cjkPieces = 0
                cjkPhrase.clear()
            }
            rawComposing += if (comp == Composer.KANA) ch!! else ch!!.lowercaseChar()
            icSetComposing(ic, Cjk.display(comp, rawComposing))
            schedulePredictions()
            return
        }
        ic.beginBatchEdit()
        if (composing.isNotEmpty() && rawComposing.isNotEmpty()) commitCjk(ic, 0, all = true)
        icCommit(ic, Cjk.punctuation(comp, text))
        ic.endBatchEdit()
        schedulePredictions()
    }

    /** Вставляет вариант; если он покрыл только начало набранного, остаток продолжает набираться. */
    private fun commitCjk(ic: InputConnection, index: Int, all: Boolean = false) {
        val raw = rawComposing
        val list = if (cjkFor == raw && cjk.isNotEmpty()) cjk else Cjk.candidates(kb.language, raw)
        val c = list.getOrNull(index) ?: CjkCandidate(raw, raw.length)
        var text = c.text
        var rest = raw.drop(c.consumed).trimStart('\'')
        // перед знаком препинания вставляется всё набранное: лучший вариант и остаток как есть
        if (all && rest.isNotEmpty()) {
            text += Cjk.display(kb.language.composer, rest)
            rest = ""
        }
        ic.beginBatchEdit()
        icCommit(ic, text)
        rawComposing = rest
        if (rest.isNotEmpty()) icSetComposing(ic, Cjk.display(kb.language.composer, rest))
        ic.endBatchEdit()
        cjk = emptyList()
        cjkFor = ""
        // запомнить выбор: и кусок, и всю фразу, если её собирали по частям
        if (!flags.isPassword && !settings.incognito) {
            val lang = kb.language
            val usedRaw = raw.substring(0, minOf(raw.length, raw.length - rest.length))
            if (c.text != raw) CjkUser.learn(lang, usedRaw.trimEnd('\''), c.text)
            if (cjkPieces == 0) cjkPhraseRaw = raw
            cjkPhrase.append(c.text)
            cjkPieces++
            if (rest.isEmpty()) {
                if (cjkPieces > 1) CjkUser.learn(lang, cjkPhraseRaw, cjkPhrase.toString())
                cjkPhrase.clear()
                cjkPieces = 0
            }
        }
    }

    override fun pickCandidate(index: Int) {
        glides.cancel()
        noteTypingActivity()
        val ic = currentInputConnection ?: return
        if (composing.isEmpty() || rawComposing.isEmpty()) return
        HapticsEngine.keyPress(this, inputView, settings, false)
        commitCjk(ic, index)
        schedulePredictions()
    }

    /** «(» вставляет «()» и ставит курсор внутрь; закрывающая скобка перед такой же просто перешагивает её. */
    private fun tryAutoPair(ic: InputConnection, ch: Char): Boolean {
        val rtl = kb.language.rtl
        val close = PAIRS[ch]
        if (close != null) {
            if (Cjk.isCjk(kb.language.composer) && composing.isNotEmpty() && rawComposing.isNotEmpty()) {
                commitCjk(ic, 0, all = true)
            }
            val word = composing
            if (word.isNotEmpty()) {
                learn(lastCommittedWord, word)
                lastCommittedWord = word
            }
            icCommit(ic, "$word$ch$close")
            val pos = if (expSelStart > 0) expSelStart else runCatching {
                ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.let { it.startOffset + it.selectionEnd }
            }.getOrNull() ?: -1
            if (pos > 0) {
                ic.setSelection(pos - 1, pos - 1)
                expect(pos - 1)
            } else {
                // В RTL стрелка вправо двигает курсор логически назад (внутрь пары скобок)
                sendDownUpKeyEvents(if (rtl) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
                expectUnknown()
            }
            undo = null
            autoSpace = false
            schedulePredictions()
            return true
        }
        if (ch in PAIRS.values && composing.isEmpty() && ic.getTextAfterCursor(1, 0)?.toString() == ch.toString()) {
            val pos = if (expSelStart >= 0) expSelStart else runCatching {
                ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.let { it.startOffset + it.selectionEnd }
            }.getOrNull() ?: -1
            if (pos >= 0) {
                ic.setSelection(pos + 1, pos + 1)
                expect(pos + 1)
            } else {
                sendDownUpKeyEvents(if (rtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
                expectUnknown()
            }
            lastTypedChar = ch
            schedulePredictions()
            return true
        }
        return false
    }

    /** Пробел за знаком уже стоит: следующий пробел не удвоит его, «!» и «?» начинают предложение. */
    private fun markPunctSpace(ch: Char) {
        autoSpace = true
        punctSpace = true
        charBeforeAutoSpace = ch
        lastActionWasSpace = false
        if (ch in ".!?؟") requestAutoCap()
    }

    private fun commitWithBoundary(ic: InputConnection, suffix: String) {
        if (suffix.isNotBlank()) tokenHasSymbol = true
        val word = composing
        if (word.isEmpty()) {
            if (autoSpace && suffix.firstOrNull()?.let { it in ".,!?:;" } == true) {
                ic.beginBatchEdit()
                icDeleteBefore(ic, 1)
                icCommit(ic, suffix.trimEnd() + " ")
                ic.endBatchEdit()
            } else {
                icCommit(ic, suffix)
                autoSpace = false
            }
            undo = null
            if (suffix.firstOrNull()?.let { it in ".!?" } == true && autoSpace) requestAutoCap()
            return
        }
        val correction = resolveCorrection(word)
        val observe = suffix == " " && typedCorrection != null && !noCorrectWord && correction == null
        val context = composingContext
        val previous2 = context?.previous2.orEmpty()
        val committed = (correction ?: word) + suffix
        val accepted = icCommit(ic, committed)
        if (!accepted) {
            undo = null
            lastCommittedWord = ""
            autoSpace = false
            return
        }
        if (observe) touchProfile()?.let { profile ->
            if (WordPredictorEngine.commonWord(predictionLang(), word)) touchesOf(word)?.let { profile.observe(it, word) }
        }
        if (suffix == " " && expSelStart >= 0 && flags.suggestions && !flags.isUri) {
            contextAtCursor = (context ?: PredictionContext.START).afterSpace(correction ?: word)
        }
        if (correction != null) {
            undo = UndoAutoCorrectState(word, committed)
            // исправленное слово тоже учится — растут частота и пары слов, как в Gboard
            if (' ' !in correction) learn(lastCommittedWord, correction, previous2 = previous2)
            lastCommittedWord = correction.substringAfterLast(' ')
        } else {
            undo = null
            learn(lastCommittedWord, word, previous2 = previous2)
            lastCommittedWord = word
        }
        autoSpace = false
    }

    /** Автозамена сокращений из плагинов по пробелу. IPC к полю — только если есть сокращения с символами. */
    private fun tryExpandShortcut(ic: InputConnection): Boolean {
        val map = PluginRepository.shortcuts
        if (map.isEmpty() || flags.isPassword) return false
        var token: String? = composing.takeIf { it.isNotEmpty() && map.containsKey(it.lowercase()) }
        if (token == null && PluginRepository.hasSymbolShortcuts && tokenHasSymbol) {
            val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
            token = Regex("\\S+$").find(before)?.value?.takeIf { map.containsKey(it.lowercase()) }
        }
        val t = token ?: return false
        val template = map[t.lowercase()] ?: return false
        val text = PluginTemplates.expand(template, clipboard = firstTextClip())
        ic.beginBatchEdit()
        if (composing.isNotEmpty()) {
            ic.finishComposingText()
            composing = ""
            composingStart = -1
        }
        ic.deleteSurroundingText(t.length, 0)
        ic.commitText("$text ", 1)
        ic.endBatchEdit()
        expectUnknown()
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        lastTypedChar = ' '
        schedulePredictions()
        return true
    }

    private fun typeSpace() {
        if (!isIncognito && settings.typingStatsEnabled && !flags.isPassword && panelInput == null) {
            TypingSummaryStore.onTextTyped(1, wordCompleted = composing.isNotEmpty() || !lastActionWasSpace)
        }
        val ic = currentInputConnection ?: return
        glideWord = false
        if (ScriptHost.has("space") && ScriptHost.cancelled("space")) return
        if (kb.numberPad) {
            icCommit(ic, " ")
            return
        }
        if (Cjk.isCjk(kb.language.composer) && composing.isNotEmpty() && rawComposing.isNotEmpty()) {
            commitCjk(ic, 0)
            schedulePredictions()
            return
        }
        if (tryExpandShortcut(ic)) {
            tokenHasSymbol = false
            return
        }
        tokenHasSymbol = false
        val now = SystemClock.uptimeMillis()
        if (composing.isEmpty() && lastActionWasSpace && settings.doubleSpacePeriod && !flags.isUri &&
            now - lastSpaceTime < 450L && charBeforeSpace?.isLetterOrDigit() == true && !autoSpace
        ) {
            ic.beginBatchEdit()
            icDeleteBefore(ic, 1)
            icCommit(ic, ". ")
            ic.endBatchEdit()
            undo = null
            lastActionWasSpace = false
            requestAutoCap()
            schedulePredictions()
            return
        }
        val prevChar = if (autoSpace && composing.isEmpty()) charBeforeAutoSpace else composing.lastOrNull() ?: lastTypedChar
        if (composing.isNotEmpty()) {
            commitWithBoundary(ic, " ")
        } else if (autoSpace) {
            autoSpace = false // пробел после подсказки уже стоит
        } else {
            icCommit(ic, " ")
            undo = null
        }
        charBeforeSpace = prevChar
        if (prevChar != null && prevChar in ".!?") requestAutoCap()
        lastActionWasSpace = true
        lastSpaceTime = now
        maybeReturnFromSymbols()
        schedulePredictions()
    }

    /**
     * Есть ли что стирать автоповтором ⌫. Без этого пустое поле продолжало вибрировать каждые
     * 28–95 мс, пока палец на клавише. Учитываем панель, переводчик и само поле ввода.
     */
    override fun canDeleteBackward(): Boolean {
        panelInput?.let {
            if (kb.panel != ActivePanel.TRANSLATE) return it.isNotEmpty() || panelUndo != null
            if (translatorCursor() > 0 || panelUndo != null) return true
            // поле переводчика пустое (например, после отправки) — deleteBackward() стирает текст приложения,
            // поэтому решаем по самому полю ввода ниже
        }
        val ic = currentInputConnection ?: return false
        // TYPE_NULL (терминалы, игры) не сообщает ни текст, ни курсор: стираем только через KEYCODE_DEL,
        // и запрещать повтор нельзя — иначе в Termux ⌫ перестал бы работать
        val nullType = (currentInputEditorInfo?.inputType ?: 0) and InputType.TYPE_MASK_CLASS == InputType.TYPE_NULL
        return canDeleteInEditor(composing.isNotEmpty(), undo != null, flags.directTyping || nullType, expSelStart, expSelEnd) {
            // поле может не ответить или бросить исключение — тогда ведём себя как раньше
            runCatching { !ic.getTextBeforeCursor(1, 0).isNullOrEmpty() || !ic.getSelectedText(0).isNullOrEmpty() }
                .getOrDefault(true)
        }
    }

    override fun deleteBackward() {
        deletedText = null
        clearAiUndo()
        noteTypingActivity()
        panelInput?.let { t ->
            val u = panelUndo
            panelUndo = null
            if (u != null && u.after == t) {
                kb.translatorCursor = u.cursor.coerceIn(0, u.before.length)
                panelInput = u.before
                return
            } else if (kb.panel == ActivePanel.TRANSLATE) {
                val c = translatorCursor()
                if (c > 0) {
                    kb.translatorCursor = c - 1
                    panelInput = t.removeRange(c - 1, c)
                    return
                }
                // Если поле переводчика уже пустое (например, после отправки перевода) — стираем текст в самом чате/поле ввода
            } else {
                if (t.isNotEmpty()) panelInput = t.dropLast(1)
                return
            }
        }
        val ic = currentInputConnection ?: return
        if (ScriptHost.has("backspace") && ScriptHost.cancelled("backspace")) return
        lastActionWasSpace = false
        if (glideWord && composing.isNotEmpty()) {
            // слово из свайпа стирается целиком, как в Gboard
            glideWord = false
            icCommit(ic, "")
            schedulePredictions()
            return
        }
        glideWord = false
        if (composing.isNotEmpty()) {
            val comp = kb.language.composer
            if (comp != Composer.NONE && rawComposing.isNotEmpty() && composeRaw(comp, rawComposing) == composing) {
                // стираем последнюю нажатую клавишу: 한 → 하
                rawComposing = rawComposing.dropLast(1)
                val c = composeRaw(comp, rawComposing)
                if (c.isEmpty()) icCommit(ic, "") else icSetComposing(ic, c)
                schedulePredictions()
                return
            }
            val before = composing
            val trimmed = if (composing.length >= 2 && composing.last().isLowSurrogate()) composing.dropLast(2) else composing.dropLast(1)
            if (trimmed.isEmpty()) icCommit(ic, "") else icSetComposing(ic, trimmed)
            trimTouches(before, trimmed)
            schedulePredictions()
            return
        }
        val u = undo
        if (u != null) {
            ic.beginBatchEdit()
            icDeleteBefore(ic, u.committedText.length)
            icSetComposing(ic, u.originalWord)
            ic.endBatchEdit()
            undo = null
            // отменённое исправление какое-то время не повторяется; навсегда слово не запоминается — ⌫ часто жмут
            // не ради отмены, и одной случайной отмены хватало, чтобы опечатка («привит») больше не исправлялась
            if (!settings.incognito) WordPredictorEngine.rejectCorrection(predictionLang(), u.originalWord)
            schedulePredictions()
            return
        }
        // при удержании ⌫ (повтор каждые ~55 мс) поле не читаем: лишний запрос к приложению на каждый символ
        val now = SystemClock.uptimeMillis()
        val repeating = now - lastDeleteAt < 250L
        lastDeleteAt = now
        if (!repeating && resumeWordAfterDelete(ic)) return
        autoSpace = false
        tokenHasSymbol = true
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        if (expSelStart >= 0) {
            if (expSelStart != expSelEnd) expect(min(expSelStart, expSelEnd)) else expect(max(0, expSelStart - 1))
        }
        lastTypedChar = null
        if (expSelStart == 0) requestAutoCap()
        schedulePredictions()
    }

    /**
     * «привет,» + ⌫ → «привет» снова набирается: подсказки дополняют это слово, а выбранная подсказка
     * заменяет его целиком. Раньше подсказка приклеивалась к нему: «прив» + «привет» → «привпривет».
     */
    private fun resumeWordAfterDelete(ic: InputConnection): Boolean {
        if (!flags.suggestions || kb.language.composer != Composer.NONE) return false
        val pos = expSelStart
        if (pos < 2 || expSelEnd != pos) return false
        val before = ic.getTextBeforeCursor(48, 0)?.toString() ?: return false
        val last = before.lastOrNull() ?: return false
        if (last.isSurrogate() || isWordLetter(last) || last.isDigit()) return false
        val rest = before.dropLast(1)
        val word = Regex("[\\p{L}\\p{M}]+(?:['’-][\\p{L}\\p{M}]+)*$").find(rest)?.value ?: return false
        // слово целиком: перед ним начало текста или не-буква
        if (rest.length > word.length && isWordLetter(rest[rest.length - word.length - 1])) return false
        val end = pos - 1
        ic.beginBatchEdit()
        ic.deleteSurroundingText(1, 0)
        ic.setComposingRegion(end - word.length, end)
        ic.endBatchEdit()
        composing = word
        composingStart = end - word.length
        rawComposing = ""
        expect(end)
        lastTypedChar = word.last()
        lastCommittedWord = Regex("([\\p{L}\\p{M}'’-]+)\\s+$").find(rest.dropLast(word.length))?.groupValues?.get(1).orEmpty()
        undo = null
        autoSpace = false
        tokenHasSymbol = false
        schedulePredictions()
        return true
    }

    /** The message is gone (or Send has been dispatched); keep no typing state from it. */
    private fun clearMessageTypingContext() {
        invalidatePredictions()
        composing = ""
        composingStart = -1
        rawComposing = ""
        wordTouches.clear()
        touchesFor = ""
        deletedText = null
        redoDeletedText = null
        tapWord = null
        lastCommittedWord = ""
        lastTypedChar = null
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        noCorrectWord = false
        glideWord = false
        tokenHasSymbol = true
    }

    private fun checkEditorWasCleared() {
        if (kb.panel != ActivePanel.KEYBOARD || flags.isPassword || !flags.suggestions) return
        val ic = currentInputConnection ?: return
        val probe = EditorClearProbe(inputGeneration, editRevision)
        editorClearJob?.cancel()
        editorClearJob = serviceScope.launch {
            val around = withContext(contextReader) {
                runCatching { ic.getTextBeforeCursor(1, 0) to ic.getTextAfterCursor(1, 0) }.getOrNull()
            } ?: return@launch
            if (kb.panel != ActivePanel.KEYBOARD || flags.isPassword || !flags.suggestions ||
                !probe.confirmsEmpty(inputGeneration, editRevision, around.first, around.second)
            ) return@launch
            editorClearJob = null
            clearMessageTypingContext()
            expect(0)
            kb.fieldEmpty = true
            requestAutoCap()
            // Keep normal sentence starters, but recompute them from the now-empty editor.
            schedulePredictions(editorAlreadyEmpty = true)
        }
    }

    private fun onSendDispatched() {
        clearMessageTypingContext()
        expectUnknown()
        requestAutoCap()
        // performEditorAction's return means accepted by the connection, not necessarily sent/cleared.
        checkEditorWasCleared()
    }

    private fun performEnter() {
        val ic = currentInputConnection ?: return
        if (ScriptHost.has("enter") && ScriptHost.cancelled("enter")) return
        glideWord = false
        if (Cjk.isCjk(kb.language.composer) && composing.isNotEmpty() && rawComposing.isNotEmpty()) {
            // Enter во время набора вставляет набранное как есть: латиницу пиньиня или кану
            icCommit(ic, Cjk.display(kb.language.composer, rawComposing))
            rawComposing = ""
            schedulePredictions()
            return
        }
        if (composing.isNotEmpty()) {
            // Enter тоже исправляет последнее слово — как пробел: в чатах сообщение уходит по Enter без пробела в конце
            val fix = runCatching { resolveCorrection(composing) }.getOrNull()
            if (fix != null) {
                learn(lastCommittedWord, fix)
                icCommit(ic, fix)
            } else {
                learn(lastCommittedWord, composing)
                ic.finishComposingText()
                composing = ""
                composingStart = -1
            }
        }
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        val info = currentInputEditorInfo
        val inputType = info?.inputType ?: 0
        val imeOptions = info?.imeOptions ?: 0
        val action = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        // Ignore empty actionLabel or actionId == 0 so apps that leave actionLabel blank don't override IME_ACTION_SEARCH/GO.
        val customAction = info?.takeIf { !it.actionLabel.isNullOrEmpty() && it.actionId != 0 }?.actionId
        val effectiveAction = customAction ?: action
        val actionable = !noEnterAction &&
            effectiveAction != EditorInfo.IME_ACTION_NONE &&
            effectiveAction != EditorInfo.IME_ACTION_UNSPECIFIED
        val multiline = (inputType and (InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE)) != 0
        when {
            actionable -> {
                if (ic.performEditorAction(effectiveAction)) {
                    if (action == EditorInfo.IME_ACTION_SEND) {
                        maybeReturnFromSymbols()
                        onSendDispatched()
                        return
                    }
                } else {
                    if (multiline) icCommit(ic, "\n") else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                }
                expectUnknown()
            }
            multiline -> icCommit(ic, "\n")
            else -> {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                expectUnknown()
            }
        }
        lastTypedChar = '\n'
        tokenHasSymbol = false
        maybeReturnFromSymbols()
        requestAutoCap()
        schedulePredictions()
    }

    override fun holdEnter() {
        if (kb.panel != ActivePanel.KEYBOARD || !settings.enterHoldSend) return
        val info = currentInputEditorInfo ?: return
        if ((info.imeOptions and EditorInfo.IME_MASK_ACTION) != EditorInfo.IME_ACTION_SEND) return
        val connection = currentInputConnection ?: return
        if (ScriptHost.has("enter") && ScriptHost.cancelled("enter")) return
        // A multiline editor can advertise Send while reserving a short Enter for a newline.
        // Finish the old composing span without changing its text, just as on short Send.
        val wasComposing = composing.isNotEmpty()
        if (wasComposing) {
            connection.finishComposingText()
            composing = ""
            composingStart = -1
            rawComposing = ""
        }
        if (connection.performEditorAction(EditorInfo.IME_ACTION_SEND)) {
            maybeReturnFromSymbols()
            onSendDispatched()
        } else if (wasComposing) schedulePredictions()
    }

    private fun toggleShift() {
        autoShift = false
        // Как в Gboard: если выделен текст с буквами — Shift циклически меняет регистр (слово → Слово → СЛОВО → слово)
        val ic = if (panelInput == null) currentInputConnection else null
        val selected = if (ic != null && (expSelStart < 0 || expSelStart != expSelEnd)) {
            runCatching { ic.getSelectedText(0)?.toString() }.getOrNull()
        } else null
        if (ic != null && !selected.isNullOrEmpty() && selected.any { it.isLetter() }) {
            val loc = Locale.forLanguageTag(kb.language.locale)
            val hasUpper = selected.any { it.isUpperCase() }
            val hasLower = selected.any { it.isLowerCase() }
            val firstLetter = selected.firstOrNull { it.isLetter() }
            val isTitle = firstLetter?.isUpperCase() == true &&
                selected.drop(selected.indexOfFirst { it.isLetter() } + 1).none { it.isUpperCase() }
            val transformed = when {
                !hasUpper -> {
                    val idx = selected.indexOfFirst { it.isLetter() }
                    selected.substring(0, idx) + selected[idx].titlecase(loc) + selected.substring(idx + 1).lowercase(loc)
                }
                isTitle && hasLower -> selected.uppercase(loc)
                else -> selected.lowercase(loc)
            }
            if (transformed != selected) {
                val selStart = runCatching {
                    val ex = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                    if (ex != null && ex.selectionStart >= 0 && ex.selectionEnd >= 0) min(ex.selectionStart, ex.selectionEnd) else -1
                }.getOrDefault(-1)
                ic.beginBatchEdit()
                ic.finishComposingText()
                ic.commitText(transformed, 1)
                if (selStart >= 0) ic.setSelection(selStart, selStart + transformed.length)
                ic.endBatchEdit()
                expectUnknown()
                kb.shift = when {
                    transformed.all { !it.isLetter() || it.isUpperCase() } -> ShiftState.CAPS_LOCK
                    transformed.any { it.isUpperCase() } -> ShiftState.SINGLE
                    else -> ShiftState.OFF
                }
                schedulePredictions()
                return
            }
        }
        val now = SystemClock.uptimeMillis()
        kb.shift = when {
            kb.shift == ShiftState.CAPS_LOCK -> ShiftState.OFF
            now - lastShiftTime < 300L -> ShiftState.CAPS_LOCK
            kb.shift == ShiftState.SINGLE -> ShiftState.OFF
            else -> ShiftState.SINGLE
        }
        lastShiftTime = now
        schedulePredictions()
    }

    /** Следующий включённый язык (или предыдущий при direction < 0). */
    private fun toggleLanguage(direction: Int = 1) {
        val list = Languages.enabled(settings)
        if (list.size < 2) return
        // текущий язык мог остаться от прежнего набора — тогда начинаем с первого, а не прыгаем наугад
        val i = list.indexOf(kb.language).let { if (it < 0) 0 else it }
        setLanguage(list[(i + (if (direction < 0) -1 else 1)).mod(list.size)])
    }

    /**
     * Системная кнопка «Сменить язык» (в панели навигации, в шторке, Ctrl+Пробел) переключает подтип ввода.
     * Подтипов у клавиатуры два, а языков может быть больше, — поэтому листаем свои языки по кругу.
     */
    override fun onCurrentInputMethodSubtypeChanged(newSubtype: android.view.inputmethod.InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        runCatching {
            // ответ на собственное переключение подтипа при смене языка
            if (Subtypes.isOwnSwitch(newSubtype)) return
            Subtypes.noteCurrent(newSubtype)
            // Когда клавиатура скрыта, системный дефолтный подтип не должен сбивать выбранный язык пользователя
            if (!isInputViewShown) return
            val enabled = Languages.enabled(settings)
            val lang = Subtypes.languageOf(newSubtype, enabled, kb.language)
            if (lang != null) {
                if (lang != kb.language) {
                    HapticsEngine.tick(this, inputView, settings)
                    setLanguage(lang, syncSubtype = false)
                }
                return
            }
            if (enabled.size < 2) return
            HapticsEngine.tick(this, inputView, settings)
            toggleLanguage()
        }
    }

    private fun setLanguage(lang: KeyboardLanguage, syncSubtype: Boolean = true) {
        if (kb.language != lang) glides.cancel()
        currentInputConnection?.let { ic ->
            if (composing.isNotEmpty()) {
                learn(lastCommittedWord, composing)
                lastCommittedWord = composing
                ic.finishComposingText()
                composing = ""
                composingStart = -1
            }
        }
        rawComposing = ""
        undo = null
        if (kb.language == lang) return
        // смена языка на странице символов не должна уводить на буквы: подтип ввода перезапускает окно
        if (isInputViewShown && kb.symbolsPage != 0) {
            keepSymbolsPageFor = currentInputEditorInfo?.let(::fieldKey) ?: KEEP_PAGE_ANY_FIELD
        }
        kb.language = lang
        if (!lang.hasCase && kb.shift == ShiftState.SINGLE) kb.shift = ShiftState.OFF
        val predLang = predictionLang(lang)
        WordPredictorEngine.prepare(this, predLang)
        prepareGlide()
        Cjk.prepare(this, lang)
        // проверка правописания в приложении следует за подтипом — переключаем его вместе с языком
        if (syncSubtype && !Subtypes.switchTo(this, lang)) {
            val enabled = Languages.enabled(settings)
            serviceScope.launch(Dispatchers.Main) {
                Subtypes.register(this@ComposeKeyboardService, enabled)
                delay(150L)
                if (kb.language == lang) Subtypes.switchTo(this@ComposeKeyboardService, lang)
            }
        }
        dataPrefs().edit().putString("last_language", lang.id).apply()
        schedulePredictions()
        ScriptHost.emit("language", lang.id)
    }

    // ------------------------------------------------------------------ KeyboardActions

    private var typingStats: TypingStats? = null
    private var hapticsCacheSettings: KeyboardSettings? = null
    private var hapticsCacheDark: Boolean = false
    private var hapticsCachePlugins: List<KeyboardPlugin>? = null
    private var hapticsCacheOverride: KeyboardSkin? = null
    private var hapticsCacheResult: KeyboardSettings? = null
    private var skinCacheSettings: KeyboardSettings? = null
    private var skinCacheDark: Boolean? = null
    private var skinCachePlugins: Any? = null
    private var skinCacheOverride: KeyboardSkin? = null
    private var skinCacheValue: KeyboardSkin? = null
    private var skinCachePlugin: KeyboardPlugin? = null
    private val skinKeySoundCache = HashMap<String, String?>(64)

    private fun isDarkMode(s: KeyboardSettings): Boolean = when (s.themeMode) {
        "DARK", "AMOLED" -> true
        "LIGHT" -> false
        else -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    private fun resolvedSkinCached(s: KeyboardSettings, dark: Boolean): Pair<KeyboardSkin?, KeyboardPlugin?> {
        val active = PluginRepository.active
        val override = ScriptHost.skinOverride
        if (s === skinCacheSettings && dark == skinCacheDark && active === skinCachePlugins && override === skinCacheOverride) {
            return skinCacheValue to skinCachePlugin
        }
        val skin = PluginRepository.resolvedSkin(s, dark)
        val plugin = PluginRepository.skinPlugin(s)
        skinCacheSettings = s
        skinCacheDark = dark
        skinCachePlugins = active
        skinCacheOverride = override
        skinCacheValue = skin
        skinCachePlugin = plugin
        skinKeySoundCache.clear()
        return skin to plugin
    }

    private fun hapticsSettings(s: KeyboardSettings = settings): KeyboardSettings {
        if (s.soundStyle != "SYSTEM" && s.hapticMode != "SYSTEM") return s
        val dark = isDarkMode(s)
        val active = PluginRepository.active
        val override = ScriptHost.skinOverride
        val cached = hapticsCacheResult
        if (cached != null && s === hapticsCacheSettings && dark == hapticsCacheDark &&
            active === hapticsCachePlugins && override === hapticsCacheOverride
        ) return cached
        val (skin, _) = resolvedSkinCached(s, dark)
        val themeSound = skin?.soundStyle?.takeIf { s.soundStyle == "SYSTEM" }
        val themeHaptic = skin?.hapticMode?.takeIf { s.hapticMode == "SYSTEM" }
        val eff = if (themeSound != null || themeHaptic != null) {
            s.copy(
                soundStyle = themeSound ?: s.soundStyle,
                hapticMode = themeHaptic ?: s.hapticMode
            )
        } else s
        hapticsCacheSettings = s
        hapticsCacheDark = dark
        hapticsCachePlugins = active
        hapticsCacheOverride = override
        hapticsCacheResult = eff
        return eff
    }

    override fun keyDown(key: KeyModel) {
        if (composing.isNotEmpty() && systemSpellAllowed() &&
            (key.type == KeyType.SPACE || key.type == KeyType.ENTER ||
                (key.type == KeyType.CHARACTER && key.label.singleOrNull()?.let { it in ".,!?:;،؟؛" } == true))
        ) SystemSpell.flush(kb.language, composing)
        val special = key.type == KeyType.SPACE || key.type == KeyType.ENTER ||
            key.type == KeyType.BACKSPACE || key.type == KeyType.SHIFT
        val effSettings = hapticsSettings()
        val userKeySound = HapticsEngine.resolveUserKeySound(effSettings, key.type, key.label)
        var soundOverride = userKeySound
        var soundFile: java.io.File? = null
        var soundFileProvider: (() -> java.io.File?)? = null
        if (soundOverride == null && effSettings.soundEnabled) {
            val baseSettings = settings
            val dark = isDarkMode(baseSettings)
            val (skin, plugin) = resolvedSkinCached(baseSettings, dark)
            val themeKeySound = if (skin != null) {
                val cacheKey = "${key.type.ordinal}:${key.label}"
                if (skinKeySoundCache.containsKey(cacheKey)) {
                    skinKeySoundCache[cacheKey]
                } else {
                    skin.styleFor(key.type, key.label)?.sound.also { skinKeySoundCache[cacheKey] = it }
                }
            } else null
            if (!themeKeySound.isNullOrBlank()) {
                if (themeKeySound.startsWith("asset:")) {
                    if (plugin != null) {
                        val assetPath = themeKeySound.removePrefix("asset:")
                        val cachedFile = ThemeAssets.cachedSoundFile(plugin.id, plugin.files, assetPath)
                        if (cachedFile != null) {
                            soundFile = cachedFile
                        } else {
                            val appCtx = applicationContext
                            soundFileProvider = { ThemeAssets.decodeSoundFile(appCtx, plugin.id, plugin.files, assetPath) }
                        }
                    }
                } else {
                    soundOverride = themeKeySound
                }
            }
        }
        HapticsEngine.keyPress(
            this,
            inputView,
            effSettings,
            special,
            keySoundOverride = soundOverride,
            keySoundFile = soundFile,
            keySoundFileProvider = soundFileProvider
        )
        if (ScriptHost.has("press") && !flags.isPassword) {
            ScriptHost.emit("press", mapOf("label" to KeyboardGeometry.nameOf(key), "type" to key.type.name.lowercase()))
        }
        if (ScriptHost.has("typing") && !ScriptHost.privateMode) {
            val stats = typingStats ?: TypingStats().also { typingStats = it }
            val kind = when (key.type) {
                KeyType.SPACE -> "space"
                KeyType.BACKSPACE -> "backspace"
                KeyType.ENTER -> "enter"
                KeyType.SHIFT -> "shift"
                KeyType.CHARACTER -> "letter"
                else -> "other"
            }
            ScriptHost.emit("typing", stats.press(kind, SystemClock.uptimeMillis()))
        } else {
            typingStats = null
        }
    }

    override fun keyUp() = HapticsEngine.release(this, inputView, hapticsSettings())

    override fun keyTick() = HapticsEngine.tick(this, inputView, hapticsSettings())

    override fun commitKey(key: KeyModel, text: String) {
        // Пробел или буква могут догнать ещё не распознанное слово. Сохраняем
        // порядок, в том числе если следом уже начался следующий росчерк.
        if (glides.pending && panelInput == null && key.action == null &&
            (key.type == KeyType.CHARACTER || key.type == KeyType.SPACE) && !flags.isPassword) {
            val editor = PendingEditorWrite(inputGeneration, currentInputConnection ?: return)
            val lang = kb.language
            val panel = kb.panel
            val touch = pendingTouch
            val singleShift = kb.shift == ShiftState.SINGLE
            pendingTouch = null
            glides.enqueue {
                if (panelInput != null || panel != kb.panel || lang != kb.language ||
                    flags.isPassword || resumeEditor(editor) == null) return@enqueue
                // Автоматический Shift мог быть погашен предыдущим словом.
                val typed = if (singleShift && key.type == KeyType.CHARACTER && kb.shift == ShiftState.OFF &&
                    text.singleOrNull()?.isUpperCase() == true) text.lowercase() else text
                performKey(key, typed, queued = true, touch = touch)
            }
            return
        }
        performKey(key, text, queued = false, touch = pendingTouch)
    }

    private fun performKey(key: KeyModel, text: String, queued: Boolean, touch: KeyTouch?) {
        editorClearJob?.cancel()
        deletedText = null
        redoDeletedText = null
        clearAiUndo()
        // ошибка в обработке одного нажатия (поле ввода, словарь, мод) не должна ронять всю клавиатуру
        try {
            commitKeySafe(key, text, queued, touch)
        } catch (e: RuntimeException) {
            android.util.Log.e("ExpressiveKeyboard", "key ${key.type} failed", e)
            recoverInputState()
        }
    }

    /** После сбоя — забыть, что набиралось: следующее нажатие начнётся с чистого состояния. */
    private fun recoverInputState() {
        runCatching { currentInputConnection?.finishComposingText() }
        composing = ""
        composingStart = -1
        rawComposing = ""
        undo = null
        autoSpace = false
        tapWord = null
        expectUnknown()
        runCatching { schedulePredictions() }
    }

    private fun commitKeySafe(key: KeyModel, text: String, queued: Boolean, touch: KeyTouch?) {
        if (!queued && key.type != KeyType.SPACER) {
            resetGlidePreviewState()
            glides.cancel()
            noteTypingActivity()
        } else if (key.type != KeyType.SPACER) {
            kb.lastTypingAt = SystemClock.uptimeMillis()
            if (kb.idleAiVisible) kb.idleAiVisible = false
        }
        // любое нажатие меняет текст — слово под курсором и его границы больше не верны
        tapWord = null
        if (toolsAfterPanel && kb.panel == ActivePanel.KEYBOARD &&
            (key.type == KeyType.CHARACTER || key.type == KeyType.SPACE)
        ) {
            toolsAfterPanel = false
            kb.toolbarOpen = false
        }
        if (kb.fieldEmpty && panelInput == null && (key.type == KeyType.CHARACTER || key.type == KeyType.SPACE)) kb.fieldEmpty = false
        if (key.type in OFFER_BREAKERS && panelInput == null && kb.clipOffer != null) {
            if (settings.clipboardHideOnType) {
                clearClipOffer()
            } else if (key.type == KeyType.CHARACTER && text.any { it.isLetterOrDigit() } &&
                settings.clipboardCompactOffer != "OFF" && !kb.clipOfferSecret
            ) {
                kb.clipOfferCollapsed = true
            } else if (kb.clipOffer?.let { isTemporaryClipOffer(it) } == true) {
                clearClipOffer()
            }
        }
        when (key.type) {
            KeyType.CHARACTER -> {
                // клавиша-команда из раскладки плагина
                key.action?.let { if (ScriptHost.runCommand(it)) return }
                val typingShift = kb.shift
                shiftBeforeKey = typingShift
                val pi = panelInput
                val typed = if (pi == null && ScriptHost.has("key") && !flags.isPassword) {
                    ScriptHost.filterKey(text) ?: return
                } else text
                if (typingShift == ShiftState.SINGLE && typed.any { isWordLetter(it) || it.isDigit() }) kb.shift = ShiftState.OFF
                if (pi != null) {
                    if (kb.panel == ActivePanel.TRANSLATE) {
                        val c = translatorCursor()
                        when {
                            kb.language.id == "my" -> {
                                val e = MyanmarInput.edit(pi.substring(0, c), text, settings.myanmarVisual, myanmarPending)
                                myanmarPending = e.pending
                                translatorReplace(c - e.delete, c, e.insert)
                            }
                            kb.language.id == "si" -> {
                                val e = SinhalaInput.edit(pi.substring(0, c), text, settings.sinhalaVisual, sinhalaPending)
                                sinhalaPending = e.pending
                                translatorReplace(c - e.delete, c, e.insert)
                            }
                            text == "-" && c > 0 && pi[c - 1] == '-' && settings.dashMerge -> translatorReplace(c - 1, c, "—")
                            else -> translatorInsert(text)
                        }
                    } else panelInput = if (kb.language.id == "my") {
                        val e = MyanmarInput.edit(pi, text, settings.myanmarVisual, myanmarPending)
                        myanmarPending = e.pending
                        pi.dropLast(e.delete) + e.insert
                    } else if (kb.language.id == "si") {
                        val e = SinhalaInput.edit(pi, text, settings.sinhalaVisual, sinhalaPending)
                        sinhalaPending = e.pending
                        pi.dropLast(e.delete) + e.insert
                    } else if (text == "-" && pi.endsWith('-') && settings.dashMerge) pi.dropLast(1) + "—" else pi + text
                } else {
                    if (typed.isNotEmpty() && (kb.language.id != "my" || !typeMyanmar(typed)) && (kb.language.id != "si" || !typeSinhala(typed, touch))) {
                        typeCharacter(typed, touch, typingShift)
                    }
                }
                if (!queued) pendingTouch = null
                if (kb.symbolsPage != 0 && text.isNotEmpty()) {
                    typedOnSymbolsPage = true
                    if (settings.symbolsReturnToKeyboard && (text == "'" || text == "’")) {
                        kb.symbolsPage = 0
                        typedOnSymbolsPage = false
                    }
                }
            }
            KeyType.SHIFT -> toggleShift()
            KeyType.BACKSPACE -> if (text == DELETE_WORD) deleteWord() else deleteBackward()
            KeyType.MODE_SYMBOLS -> {
                kb.symbolsPage = if (kb.symbolsPage == 0) 1 else 0
                typedOnSymbolsPage = false
                if (kb.shift == ShiftState.SINGLE && kb.symbolsPage != 0) kb.shift = ShiftState.OFF
            }
            KeyType.SYMBOLS_PAGE -> kb.symbolsPage = if (kb.symbolsPage == 1) 2 else 1
            // нажатие — следующий язык, удержание — выбор из списка (text = код языка)
            KeyType.GLOBE -> {
                // на странице символов смена языка возвращает к буквам нового языка
                if (kb.symbolsPage != 0) {
                    kb.symbolsPage = 0
                    typedOnSymbolsPage = false
                }
                val enabled = Languages.enabled(settings)
                if (enabled.size < 2) {
                    Toast.makeText(this, tr("Включите второй язык в настройках"), Toast.LENGTH_SHORT).show()
                } else {
                    val chosen = if (text != "globe") enabled.firstOrNull { it.label == text } else null
                    if (chosen != null) setLanguage(chosen) else toggleLanguage()
                }
            }
            KeyType.STICKERS -> switchPanel(ActivePanel.EMOJI, sound = false)
            KeyType.SPACE -> panelInput?.let { panelSpace(it) } ?: typeSpace()
            KeyType.ENTER -> when {
                kb.panel == ActivePanel.EMOJI_SEARCH -> kb.panel = ActivePanel.EMOJI
                kb.panel == ActivePanel.GIF_SEARCH -> kb.panel = ActivePanel.GIF
                kb.panel == ActivePanel.TRANSLATE && !kb.translatorLoading && kb.translatorResult.isNotBlank() -> insertTranslation(sound = false)
                kb.panel == ActivePanel.AI_PROMPT -> triggerAiTool("send", sound = false)
                kb.panel == ActivePanel.AI_GENERATE && kb.aiGenerateEditing -> triggerAiTool("generate", sound = false)
                kb.panel == ActivePanel.SCRIPT_INPUT -> scriptPromptDone(true)
                else -> performEnter()
            }
            KeyType.SPACER -> Unit
        }
    }

    /** Сколько букв ေ и ြ ждут следующую согласную. */
    private var myanmarPending = 0

    /** true — буква уже вставлена с перестановкой; false — вставлять как обычно. */
    private fun typeMyanmar(text: String): Boolean {
        val ic = currentInputConnection ?: return false
        val before = ic.getTextBeforeCursor(16, 0)?.toString().orEmpty()
        val e = MyanmarInput.edit(before, text, settings.myanmarVisual, myanmarPending)
        myanmarPending = e.pending
        if (e.delete == 0) return false
        ic.beginBatchEdit()
        finishComposing(ic)
        icDeleteBefore(ic, e.delete)
        icCommit(ic, e.insert)
        ic.endBatchEdit()
        schedulePredictions()
        return true
    }

    /** Сколько знаков ෙ ждут следующую согласную в сингальском. */
    private var sinhalaPending = 0

    private fun typeSinhala(text: String, touch: KeyTouch?): Boolean {
        val ic = currentInputConnection ?: return false
        if (!ic.getSelectedText(0).isNullOrEmpty()) {
            sinhalaPending = 0
            return false
        }
        val before = if (composing.isNotEmpty()) composing else ic.getTextBeforeCursor(8, 0)?.toString().orEmpty()
        val e = SinhalaInput.edit(before, text, settings.sinhalaVisual, sinhalaPending)
        sinhalaPending = e.pending
        if (e.delete == 0) return false
        val word = composing
        if (word.isNotEmpty() && flags.suggestions && !flags.directTyping) {
            icSetComposing(ic, word.dropLast(e.delete) + e.insert)
            trackTouch(word, composing, touch)
        } else {
            ic.beginBatchEdit()
            finishComposing(ic)
            icDeleteBefore(ic, e.delete)
            icCommit(ic, e.insert)
            ic.endBatchEdit()
        }
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        schedulePredictions()
        return true
    }

    override fun keyTouch(fx: Float, fy: Float) {
        pendingTouch = KeyTouch(fx, fy)
    }

    override fun swipeSpace(direction: Int) {
        if (kb.panel == ActivePanel.TRANSLATE) {
            spaceCursor(direction)
            return
        }
        val effectiveSwipe = settings.spaceSwipe
        when (effectiveSwipe) {
            "LANGUAGE", "BOTH" -> {
                HapticsEngine.tick(this, inputView, hapticsSettings())
                toggleLanguage(direction)
            }
            "CURSOR" -> if (panelInput == null) moveCursor(direction)
        }
    }

    private var lastCursorTickAt = 0L

    override fun spaceCursor(direction: Int, select: Boolean) {
        if (direction == 0) return
        if (kb.panel == ActivePanel.TRANSLATE) {
            val text = kb.translatorInput
            var cursor = translatorCursor()
            val boundaries = android.icu.text.BreakIterator.getCharacterInstance().apply { setText(text) }
            var moved = false
            repeat(abs(direction)) {
                val next = if (direction > 0) boundaries.following(cursor) else boundaries.preceding(cursor)
                if (next != android.icu.text.BreakIterator.DONE) {
                    cursor = next
                    moved = true
                }
            }
            if (moved) {
                setTranslatorCursor(cursor)
                val now = SystemClock.uptimeMillis()
                if (now - lastCursorTickAt >= 32L) {
                    lastCursorTickAt = now
                    keyTick()
                }
            }
        } else if (panelInput == null) moveCursor(direction, select = select)
    }

    override fun spaceCursorVertical(direction: Int, select: Boolean) {
        if (direction == 0 || kb.panel == ActivePanel.TRANSLATE || panelInput != null) return
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        expectUnknown()
        spaceSelAnchor = -1
        spaceSelFocus = -1
        spaceSelMaxOffset = -1
        val keyCode = if (direction > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
        val count = abs(direction).coerceAtMost(12)
        if (select) {
            sendShiftDpad(ic, keyCode, count)
        } else {
            repeat(count) { sendDownUpKeyEvents(keyCode) }
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastCursorTickAt >= 32L) {
            lastCursorTickAt = now
            HapticsEngine.tick(this, inputView, settings)
        }
        scheduleCursorSettledPredictions()
    }

    override fun spaceCursorEnd() {
        spaceSelAnchor = -1
        spaceSelFocus = -1
        spaceSelMaxOffset = -1
        cursorIdlePredJob?.cancel()
        if (panelInput == null && expSelStart >= 0 && expSelStart == expSelEnd) {
            inspectCursor(expSelStart)
        }
        schedulePredictions()
    }

    private fun scheduleCursorSettledPredictions() {
        cursorIdlePredJob?.cancel()
        cursorIdlePredJob = serviceScope.launch {
            delay(140L)
            if (!kb.spaceTrackpadActive && !kb.spaceCursorMoving) {
                if (panelInput == null && expSelStart >= 0 && expSelStart == expSelEnd) {
                    inspectCursor(expSelStart)
                }
                schedulePredictions()
            }
        }
    }

    override fun swipeSpaceVertical(direction: Int) {
        HapticsEngine.tick(this, inputView, hapticsSettings())
        toggleLanguage(direction)
    }

    private fun finishComposing(ic: InputConnection) {
        if (composing.isEmpty()) return
        learn(lastCommittedWord, composing)
        ic.finishComposingText()
        composing = ""
        composingStart = -1
    }

    private fun sendShiftDpad(ic: InputConnection, keyCode: Int, count: Int) {
        val tDown = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(tDown, tDown, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON))
        val meta = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        repeat(count) { sendChord(ic, keyCode, meta) }
        val tUp = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(tDown, tUp, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0, 0))
    }

    private fun moveSelectionHorizontal(ic: InputConnection, steps: Int): Boolean {
        if (spaceSelAnchor < 0 || spaceSelFocus < 0 || spaceSelMaxOffset < 0) {
            val et = runCatching { ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) }.getOrNull()
                ?: return false
            val text = et.text ?: return false
            if (et.selectionStart < 0 || et.selectionEnd < 0) return false
            val baseOffset = et.startOffset.coerceAtLeast(0)
            spaceSelMinOffset = baseOffset
            spaceSelMaxOffset = baseOffset + text.length
            spaceSelAnchor = (baseOffset + et.selectionStart).coerceIn(spaceSelMinOffset, spaceSelMaxOffset)
            spaceSelFocus = (baseOffset + et.selectionEnd).coerceIn(spaceSelMinOffset, spaceSelMaxOffset)
        }
        val nextFocus = (spaceSelFocus + steps).coerceIn(spaceSelMinOffset, spaceSelMaxOffset)
        val selA = min(spaceSelAnchor, nextFocus)
        val selB = max(spaceSelAnchor, nextFocus)
        val ok = runCatching { ic.setSelection(selA, selB) }.getOrDefault(false)
        if (ok) {
            spaceSelFocus = nextFocus
            expSelStart = selA
            expSelEnd = selB
            return true
        }
        spaceSelAnchor = -1
        spaceSelFocus = -1
        spaceSelMaxOffset = -1
        return false
    }

    private fun moveCursor(steps: Int, select: Boolean = false) {
        if (steps == 0) return
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        expectUnknown()
        if (select) {
            if (!moveSelectionHorizontal(ic, steps)) {
                val keyCode = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
                sendShiftDpad(ic, keyCode, abs(steps).coerceAtMost(24))
            }
        } else {
            spaceSelAnchor = -1
            spaceSelFocus = -1
            spaceSelMaxOffset = -1
            // DPAD key events show, blink, and auto-scroll the cursor reliably in WhatsApp and handle emojis natively without Binder IPC per step.
            val keyCode = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
            repeat(abs(steps).coerceAtMost(24)) { sendDownUpKeyEvents(keyCode) }
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastCursorTickAt >= 32L) {
            lastCursorTickAt = now
            HapticsEngine.tick(this, inputView, settings)
        }
        scheduleCursorSettledPredictions()
    }

    private fun deleteWord() {
        if (kb.panel == ActivePanel.TRANSLATE) {
            val t = kb.translatorInput
            val c = translatorCursor()
            if (c > 0) {
                val n = Regex("(\\S+\\s*|\\s+)$").find(t.substring(0, c))?.value?.length ?: 1
                kb.translatorCursor = (c - n).coerceAtLeast(0)
                panelInput = t.removeRange(c - n, c)
            }
            return
        }
        panelInput?.let { t ->
            if (t.isNotEmpty()) panelInput = t.trimEnd().substringBeforeLast(' ', "").let { if (it.isEmpty()) "" else "$it " }
            return
        }
        val ic = currentInputConnection ?: return
        lastActionWasSpace = false
        undo = null
        autoSpace = false
        if (composing.isNotEmpty()) {
            icCommit(ic, "")
            rawComposing = ""
            schedulePredictions()
            return
        }
        if (!ic.getSelectedText(0).isNullOrEmpty()) {
            ic.commitText("", 1)
            expectUnknown()
            schedulePredictions()
            return
        }
        val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        if (before.isEmpty()) return
        val n = Regex("(\\S+\\s*|\\s+)$").find(before)?.value?.length ?: 1
        icDeleteBefore(ic, n)
        if (expSelStart == 0 || before.length == n) requestAutoCap()
        schedulePredictions()
    }

    // ------------------------------------------------------------------ выделение свайпом по ⌫

    /** Где стоял курсор, когда начался свайп по ⌫ (-1 — свайпа нет), и текст перед ним. */
    private var swipeAnchor = -1
    private var swipeBefore = ""
    /** Только что стёртый кусок (свайп по ⌫, выделение): в подсказках — «↶ …», как в Gboard. */
    private var deletedText: String? = null
    /** Только что возвращённый кнопкой «Отменить» кусок — кнопка «Повторить» может снова убрать его. */
    private var redoDeletedText: String? = null
    private var swipeLength = 0
    private var swipeWords = 0
    /** Выделение было ещё до свайпа — стираем его целиком, слова не считаем. */
    private var swipeHadSelection = false

    override fun backspaceSelect(words: Int) {
        swipeWords = words
        if (panelInput != null) return
        val ic = currentInputConnection ?: return
        if (swipeAnchor < 0) {
            finishComposing(ic)
            rawComposing = ""
            undo = null
            autoSpace = false
            lastActionWasSpace = false
            swipeHadSelection = !runCatching { ic.getSelectedText(0) }.getOrNull().isNullOrEmpty()
            if (swipeHadSelection) {
                swipeAnchor = 0
                return
            }
            val known = if (expSelStart >= 0 && expSelStart == expSelEnd) expSelStart else -1
            swipeAnchor = if (known >= 0) known else runCatching {
                ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.let { it.startOffset + it.selectionEnd }
            }.getOrNull() ?: -1
            if (swipeAnchor < 0) return
            swipeBefore = runCatching { ic.getTextBeforeCursor(2000, 0)?.toString() }.getOrNull().orEmpty()
            swipeLength = 0
        }
        if (swipeHadSelection) return
        // границы слов — как у стирания слова: слово вместе с пробелами после него
        var len = 0
        repeat(words) {
            val rest = swipeBefore.substring(0, swipeBefore.length - len)
            if (rest.isEmpty()) return@repeat
            len += Regex("(\\S+\\s*|\\s+)$").find(rest)?.value?.length ?: 1
        }
        if (len == swipeLength) return
        swipeLength = len
        val start = (swipeAnchor - len).coerceAtLeast(0)
        ic.setSelection(start, swipeAnchor)
        contextAtCursor = null
        expSelStart = start
        expSelEnd = swipeAnchor
    }

    override fun backspaceSelectDone(delete: Boolean) {
        val anchor = swipeAnchor
        val len = swipeLength
        val hadSelection = swipeHadSelection
        val before = swipeBefore
        swipeAnchor = -1
        swipeBefore = ""
        swipeLength = 0
        swipeHadSelection = false
        panelInput?.let {
            if (delete) repeat(swipeWords) { deleteWord() }
            return
        }
        val ic = currentInputConnection ?: return
        if (hadSelection) {
            if (delete) {
                deletedText = runCatching { ic.getSelectedText(0)?.toString() }.getOrNull()?.takeIf { it.isNotEmpty() }
                ic.commitText("", 1)
                expectUnknown()
                schedulePredictions()
            }
            return
        }
        if (anchor < 0) {
            // поле не сказало, где курсор: стираем по словам, как раньше
            if (delete) repeat(swipeWords) { deleteWord() }
            return
        }
        if (delete && len > 0) deletedText = before.takeLast(len).takeIf { it.isNotBlank() }
        ic.beginBatchEdit()
        ic.setSelection(anchor, anchor)
        if (delete && len > 0) ic.deleteSurroundingText(len, 0)
        ic.endBatchEdit()
        expect(if (delete) anchor - len else anchor)
        if (delete && len > 0) {
            HapticsEngine.tick(this, inputView, settings)
            if (anchor - len == 0) requestAutoCap()
        }
        schedulePredictions()
    }

    override fun pickSuggestion(chip: SuggestionChipModel) {
        if (chip.isEmpty) return
        glides.cancel()
        noteTypingActivity()
        if (!isIncognito && settings.typingStatsEnabled && !flags.isPassword && panelInput == null && !chip.isUndo && !chip.isEmoji) {
            TypingSummaryStore.onTextTyped(chip.commitWord.length, wordCompleted = true)
        }
        if (chip.isCalculation) {
            val result = editorCalculation()
            if (result == chip.commitWord) {
                HapticsEngine.keyPress(this, inputView, settings, false)
                commitText(result)
            }
            return
        }
        if (chip.commitWord == RESTORE_DELETED) {
            val d = deletedText
            deletedText = null
            val ic = currentInputConnection
            if (d != null && ic != null) {
                HapticsEngine.keyPress(this, inputView, settings, false)
                ic.commitText(d, 1)
                expectUnknown()
            }
            schedulePredictions()
            return
        }
        deletedText = null
        // подсказки, которые показал мод со своим обработчиком: выбор достаётся ему
        val pick = scriptPick
        if (pick != null && kb.suggestions === scriptPickRow) {
            HapticsEngine.keyPress(this, inputView, settings, false)
            pick(chip.commitWord, kb.suggestions.indexOf(chip).let { listOf(1, 0, 2).getOrElse(it) { it } })
            return
        }
        if (ScriptHost.has("pick") && !flags.isPassword && ScriptHost.cancelled("pick", mapOf("word" to chip.commitWord))) return
        HapticsEngine.keyPress(this, inputView, settings, false)
        // подсказка в переводчике заменяет слово под курсором (не только последнее)
        if (kb.panel == ActivePanel.TRANSLATE) {
            val t = kb.translatorInput
            val at = panelWordAt(t, translatorCursor())
            panelUndo = null
            if (at == null) {
                translatorInsert(chip.commitWord + " ")
            } else {
                val rest = t.substring(at.end)
                val nextChar = rest.firstOrNull()
                // после слова: пробел только если дальше идёт новое слово, а не знак препинания
                val sep = when {
                    nextChar == null -> " "
                    nextChar.isWhitespace() -> ""
                    nextChar in ".,!?;:…)]}\"'»" -> ""
                    else -> " "
                }
                val word = chip.commitWord
                val next = t.substring(0, at.start) + word + sep + rest
                // курсор встаёт после слова (и пробела), чтобы можно было печатать дальше
                val advance = when {
                    sep.isNotEmpty() -> sep.length
                    nextChar != null && nextChar.isWhitespace() -> 1
                    else -> 0
                }
                kb.translatorCursor = at.start + word.length + advance
                panelInput = next
            }
            return
        }
        val ic = currentInputConnection ?: return
        glideWord = false
        val tw = tapWord
        if (tw != null && composing.isEmpty() && !chip.isUndo) {
            replaceTapWord(ic, tw, chip)
            return
        }
        if (chip.isEmoji) {
            EmojiRecents.add(this, chip.commitWord)
            val glue = composing.isEmpty() && ic.getTextBeforeCursor(1, 0)?.lastOrNull()?.let { isWordLetter(it) || it.isDigit() } == true
            icCommit(ic, (if (glue) " " else "") + chip.commitWord + " ")
            undo = null
            autoSpace = true
            lastActionWasSpace = false
            if (kb.shift == ShiftState.SINGLE) kb.shift = ShiftState.OFF
            schedulePredictions()
            return
        }
        val u = undo
        if (chip.isUndo && u != null) {
            ic.beginBatchEdit()
            icDeleteBefore(ic, u.committedText.length)
            icCommit(ic, u.originalWord + " ")
            ic.endBatchEdit()
            if (!settings.incognito) WordPredictorEngine.rejectCorrection(predictionLang(), u.originalWord)
            learn("", u.originalWord, WordPredictorEngine.LEARNED_TYPO)
            lastCommittedWord = u.originalWord
        } else {
            var word = chip.commitWord
            // «оставить как есть» — это слово больше не исправлять
            if (chip.isKeepExact && composing.isNotEmpty() && word == composing) WordPredictorEngine.rejectCorrection(predictionLang(), word)
            if (composing.isEmpty() && kb.shift != ShiftState.OFF) word = word.replaceFirstChar { it.uppercase() }
            // курсор стоит вплотную к слову (его переставили) — следующее слово не должно к нему приклеиться
            val glue = composing.isEmpty() && ic.getTextBeforeCursor(1, 0)?.lastOrNull()?.let { isWordLetter(it) || it.isDigit() } == true
            icCommit(ic, (if (glue) " " else "") + "$word ")
            charBeforeAutoSpace = word.lastOrNull()
            // выбранная подсказка — сигнал сильнее, чем просто набранное слово
            learn(lastCommittedWord, word, if (chip.isKeepExact) WordPredictorEngine.LEARNED_TYPO else 2)
            lastCommittedWord = word
        }
        undo = null
        autoSpace = true
        lastActionWasSpace = false
        if (kb.shift == ShiftState.SINGLE) kb.shift = ShiftState.OFF
        schedulePredictions()
    }

    override fun commitText(text: String) {
        commitEditorText(text)
    }

    private fun commitEditorText(text: String): Boolean {
        glides.cancel()
        noteTypingActivity()
        deletedText = null
        val ic = currentInputConnection ?: return false
        // набор пиньинем/ромадзи сначала превращается в иероглифы/кану, а не уходит латиницей
        if (Cjk.isCjk(kb.language.composer) && composing.isNotEmpty() && rawComposing.isNotEmpty()) commitCjk(ic, 0, all = true)
        val word = composing
        if (word.isNotEmpty()) learn(lastCommittedWord, word)
        val committed = icCommit(ic, word + text)
        lastCommittedWord = ""
        tokenHasSymbol = true
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        schedulePredictions()
        return committed
    }

    override fun commitEmoji(emoji: String) {
        deletedText = null
        if (settings.clipboardHideOnType && kb.clipOffer != null) clearClipOffer()
        HapticsEngine.keyPress(this, inputView, settings, false)
        EmojiRecents.add(this, emoji)
        commitText(emoji)
        // как в Gboard: выбрали эмодзи — сразу вернулись к буквам, не закрывая панель вручную
        if (settings.emojiReturnToKeyboard && (kb.panel == ActivePanel.EMOJI || kb.panel == ActivePanel.EMOJI_SEARCH)) {
            kb.panel = ActivePanel.KEYBOARD
            kb.emojiQuery = ""
            kb.toolbarOpen = false
        }
    }

    private var toolsAfterPanel = false

    private fun showToolsAfterPanel() {
        toolsAfterPanel = true
        kb.toolbarOpen = true
        kb.toolsDismissed = false
    }

    override fun headerMenu() = triggerHeaderMenu(sound = true)

    private fun triggerHeaderMenu(sound: Boolean) {
        if (sound) HapticsEngine.keyPress(this, inputView, settings, false)
        if (whisperRecorder.isRecording || voice.isInlineActive) {
            stopAllVoice()
            return
        }
        if (kb.panel != ActivePanel.KEYBOARD) {
            if (voice.listening || kb.panel == ActivePanel.VOICE || whisperRecorder.isRecording) stopAllVoice()
            val wasTranslate = kb.panel == ActivePanel.TRANSLATE
            kb.panel = ActivePanel.KEYBOARD
            showToolsAfterPanel()
            if (wasTranslate) schedulePredictions()
            return
        }
        toolsAfterPanel = false
        if (settings.pinnedTools) {
            // панель функций закреплена над подсказками: повторное нажатие убирает её,
            // а не открывает вторую такую же строку ниже
            KeyboardPrefs.edit(this) { putBoolean("pinned_tools", false) }
            kb.toolbarOpen = false
            if (kb.fieldEmpty) kb.toolsDismissed = true
        } else if (kb.toolbarOpen || (kb.fieldEmpty && !kb.toolsDismissed)) {
            // панель открыта сама (поле пустое) или вручную — убираем, на пустом поле остаются подсказки
            kb.toolbarOpen = false
            if (kb.fieldEmpty) kb.toolsDismissed = true
        } else kb.toolbarOpen = true
    }

    override fun togglePanel(panel: ActivePanel) = switchPanel(panel, sound = true)

    private fun switchPanel(panel: ActivePanel, sound: Boolean = true) {
        if (sound) HapticsEngine.keyPress(this, inputView, settings, false)
        if (panel == ActivePanel.VOICE) {
            // Весь голосовой ввод (и Whisper, и системный без ИИ) живёт прямо в верхней строке —
            // старая полноэкранная панель голоса больше не перекрывает клавиатуру.
            if (voice.processing) return
            when {
                whisperRecorder.isRecording -> finishWhisperRecording()
                voice.listening -> voice.finishListening()
                voice.isInlineActive -> stopAllVoice()
                else -> {
                    if (kb.panel != ActivePanel.KEYBOARD) kb.panel = ActivePanel.KEYBOARD
                    kb.toolbarOpen = false
                    toolsAfterPanel = false
                    if (shouldUseWhisper()) startWhisperRecording()
                    else voice.start(resolvedVoiceLanguage())
                }
            }
            return
        }
        if ((voice.isInlineActive || whisperRecorder.isRecording) && !voice.processing) {
            stopAllVoice()
        }
        val old = kb.panel
        val next = if (old == panel) ActivePanel.KEYBOARD else panel
        clipboardPanelRetryJob?.cancel()
        if (old == ActivePanel.VOICE && next != ActivePanel.VOICE) {
            if (panel == ActivePanel.VOICE && whisperRecorder.isRecording) {
                finishWhisperRecording()
            } else if (!voice.processing) {
                stopAllVoice()
            }
        }
        if (next == ActivePanel.CLIPBOARD) syncClipboard()
        if (next == ActivePanel.EMOJI || next == ActivePanel.EMOJI_SEARCH) EmojiCatalog.warmUp(this, now = true)
        if (next == ActivePanel.EMOJI_SEARCH) {
            kb.emojiQuery = ""
            kb.symbolsPage = 0
        }
        if (next == ActivePanel.GIF_SEARCH) {
            kb.gifQuery = ""
            kb.symbolsPage = 0
        }
        if (next == ActivePanel.AI_PROMPT) {
            kb.aiPrompt = ""
            kb.symbolsPage = 0
        }
        if (next == ActivePanel.AI_GENERATE) {
            kb.aiGeneratePrompt = ""
            kb.aiGenerateEditing = true
            kb.aiSuggestions = emptyList()
            kb.aiSelectedSuggestion = 0
            kb.aiError = ""
            kb.symbolsPage = 0
        }
        if (next == ActivePanel.AI_WRITE && old != ActivePanel.AI_PROMPT && old != ActivePanel.AI_GENERATE) {
            kb.aiSuggestions = emptyList()
            kb.aiSelectedSuggestion = 0
            kb.aiError = ""
            kb.aiActiveTool = AiTask.PROOFREAD.id
            val previewTarget = currentInputConnection?.let { runCatching { takeTarget(it, "selection_or_text") }.getOrNull() }
            kb.aiSourcePreview = previewTarget?.text.orEmpty()
            aiPendingTarget = previewTarget
            aiPendingTask = AiTask.PROOFREAD
            aiPendingInstruction = ""
        }
        if (next == ActivePanel.KEYBOARD) {
            kb.aiSuggestions = emptyList()
            kb.aiSelectedSuggestion = 0
            kb.aiError = ""
            kb.aiSourcePreview = ""
            aiPendingTarget = null
        }
        if (next == ActivePanel.TRANSLATE) {
            currentInputConnection?.let { finishComposing(it) }
        }
        kb.panel = next
        if (next == ActivePanel.CLIPBOARD && !settings.incognito && !flags.isPassword) {
            val generation = inputGeneration
            clipboardPanelRetryJob = serviceScope.launch {
                delay(200L)
                if (generation == inputGeneration && kb.windowVisible && kb.panel == ActivePanel.CLIPBOARD &&
                    !settings.incognito && !flags.isPassword
                ) {
                    syncClipboard(allowSecretOffer = false)
                }
            }
        }
        if (next == ActivePanel.KEYBOARD && old != ActivePanel.KEYBOARD) showToolsAfterPanel()
        else if (next != ActivePanel.KEYBOARD && toolsAfterPanel) {
            toolsAfterPanel = false
            kb.toolbarOpen = false
        }
        if (next == ActivePanel.VOICE) {
            if (shouldUseWhisper()) {
                startWhisperRecording()
            } else {
                voice.start(resolvedVoiceLanguage())
            }
        }
        // подсказки переводчика или обычного поля — по тому, куда теперь печатаем
        if (next == ActivePanel.TRANSLATE || old == ActivePanel.TRANSLATE) schedulePredictions()
        if (next == ActivePanel.AI_WRITE && old != ActivePanel.AI_PROMPT && old != ActivePanel.AI_GENERATE && kb.aiSourcePreview.isNotBlank()) {
            aiRun(AiTask.PROOFREAD, "", sound = false)
        }
    }

    private fun resolvedVoiceLanguage(): KeyboardLanguage {
        val pref = settings.voiceLanguage
        if (pref.isBlank() || pref == "AUTO") return kb.language
        return Languages.all.firstOrNull { it.id == pref } ?: kb.language
    }

    private val whisperRecorder by lazy { WhisperRecorder(this) }
    private var whisperMeterJob: Job? = null
    private var whisperTranscribeJob: Job? = null
    private var whisperErrorJob: Job? = null
    private var whisperFallbackUntilMs: Long = 0L

    private fun shouldUseWhisper(): Boolean =
        settings.whisperVoice && SystemClock.uptimeMillis() >= whisperFallbackUntilMs

    private fun stopAllVoice() {
        whisperMeterJob?.cancel()
        whisperMeterJob = null
        whisperTranscribeJob?.cancel()
        whisperTranscribeJob = null
        whisperErrorJob?.cancel()
        whisperErrorJob = null
        whisperRecorder.stopAndDiscard()
        if (kb.voiceCleaning && (voice.whisperMode || voice.processing)) kb.voiceCleaning = false
        voice.stop()
    }

    private fun startWhisperRecording() {
        whisperMeterJob?.cancel()
        whisperTranscribeJob?.cancel()
        whisperErrorJob?.cancel()
        voice.refreshPermission()
        if (!voice.permissionGranted) {
            voice.requestInlinePermission()
            return
        }
        whisperRecorder.start().onSuccess {
            serviceScope.launch { ExpressiveCloud.prewarm(this@ComposeKeyboardService) }
            voice.setExternalState(
                isListening = true,
                statusText = tr("Говорите…"),
                whisper = true,
                isProcessing = false,
                elapsed = 0
            )
            whisperMeterJob = serviceScope.launch {
                var smooth = 0f
                var noiseFloor = 380f
                var elapsedMs = 0L
                var spokenMs = 0L
                var hasSpoken = false
                var silentMs = 0L
                var autoFinish = false
                var autoCancel = false
                while (whisperRecorder.isRecording) {
                    val amp = whisperRecorder.maxAmplitude()
                    val target = if (amp <= 0) 0f else ((kotlin.math.ln(1f + amp / 350f) / kotlin.math.ln(1f + 32767f / 350f)) * 10f).coerceIn(0f, 10f)
                    smooth = smooth * 0.55f + target * 0.45f
                    voice.updateExternalMeter(smooth, whisperRecorder.elapsedSeconds())
                    if (elapsedMs in 130L..520L && !hasSpoken && amp > 0) {
                        noiseFloor = (noiseFloor * 0.7f + amp.toFloat() * 0.3f).coerceIn(220f, 1800f)
                    }
                    val speechThresh = maxOf(750f, noiseFloor * 2.3f)
                    val silenceThresh = maxOf(500f, noiseFloor * 1.55f)
                    if (amp >= speechThresh) {
                        spokenMs += 65L
                        if (spokenMs >= 195L) hasSpoken = true
                        silentMs = 0L
                    } else if (hasSpoken) {
                        if (amp < silenceThresh) {
                            silentMs += 65L
                            if (silentMs >= 1500L) {
                                autoFinish = true
                                break
                            }
                        } else {
                            silentMs = 0L
                        }
                    } else if (elapsedMs >= 7000L) {
                        autoCancel = true
                        break
                    }
                    delay(65L)
                    elapsedMs += 65L
                }
                if (autoFinish && whisperRecorder.isRecording) {
                    finishWhisperRecording()
                } else if (autoCancel && whisperRecorder.isRecording) {
                    stopAllVoice()
                }
            }
        }.onFailure {
            val msg = it.message ?: tr("Не удалось начать запись")
            voice.showInlineError(msg)
            whisperErrorJob = serviceScope.launch {
                delay(2200L)
                voice.clearInlineError()
            }
        }
    }

    private fun finishWhisperRecording() {
        if (voice.processing) return
        whisperMeterJob?.cancel()
        whisperMeterJob = null
        val lang = resolvedVoiceLanguage().id.substringBefore('-')
        val cleanAfter = settings.aiVoiceCleanup
        val ic = currentInputConnection
        val editorWrite = ic?.let { PendingEditorWrite(inputGeneration, it) }
        val statusLabel = if (cleanAfter) tr("Исправляю аудио…") else tr("Распознаю аудио…")
        voice.setExternalState(
            isListening = false,
            statusText = statusLabel,
            whisper = true,
            isProcessing = true,
            elapsed = voice.elapsedSec
        )
        kb.voiceCleaning = true
        kb.aiStatusLabel = statusLabel
        whisperTranscribeJob?.cancel()
        whisperTranscribeJob = serviceScope.launch {
            var rawCommitted: String? = null
            val r = whisperRecorder.stopAndTranscribe(lang, cleanAfter) { raw ->
                // Сырой текст появляется в поле сразу после распознавания, а чистая версия подменит его чуть позже
                if (editorWrite == null || resumeEditor(editorWrite) != null) {
                    rawCommitted = commitVoice(raw, alreadyCleaned = true)
                }
            }
            r.fold(
                onSuccess = { text ->
                    val targetIc = editorWrite?.let { resumeEditor(it) } ?: currentInputConnection
                    val committedRaw = rawCommitted
                    val hasCommit = if (committedRaw != null) {
                        replaceCommittedVoice(committedRaw, text, editorWrite)
                        true
                    } else {
                        text.isNotBlank() && targetIc != null
                    }
                    if (committedRaw == null && hasCommit) {
                        commitVoice(text, alreadyCleaned = cleanAfter)
                    }
                    // Атомарно переходим из обработки в «Готово» в одном кадре — без мигания и пересборки капсулы!
                    androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                        if (hasCommit) {
                            kb.aiStatusLabel = tr("Готово")
                            kb.voiceCleanDone++
                        }
                        kb.voiceCleaning = false
                        voice.setExternalState(false, tr("Нажмите на микрофон и говорите"), whisper = false, isProcessing = false)
                        if (kb.panel == ActivePanel.VOICE) kb.panel = ActivePanel.KEYBOARD
                    }
                },
                onFailure = { err ->
                    val rawMsg = err.message?.takeIf { it.isNotBlank() } ?: tr("Ошибка Whisper")
                    val tooShort = rawMsg == tr("Запись слишком короткая") || rawMsg.contains("too short", ignoreCase = true)
                    if (tooShort) {
                        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                            kb.voiceCleaning = false
                            if (kb.panel == ActivePanel.VOICE) {
                                voice.setExternalState(false, rawMsg, whisper = true, isProcessing = false)
                            } else {
                                voice.showInlineError(rawMsg)
                            }
                        }
                        if (kb.panel != ActivePanel.VOICE) {
                            whisperErrorJob?.cancel()
                            whisperErrorJob = serviceScope.launch {
                                delay(2000L)
                                voice.clearInlineError()
                            }
                        }
                    } else {
                        // Whisper недоступен или исчерпан лимит — на 10 мин переключаемся на обычный голосовой ввод и сообщаем пользователю
                        whisperFallbackUntilMs = SystemClock.uptimeMillis() + 10 * 60_000L
                        val notice = tr("Whisper недоступен — обычный голос")
                        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                            kb.voiceCleaning = false
                            if (kb.panel == ActivePanel.VOICE) {
                                voice.setExternalState(false, notice, whisper = false, isProcessing = false)
                            } else {
                                voice.showInlineError(notice)
                            }
                        }
                        runCatching {
                            android.widget.Toast.makeText(
                                this@ComposeKeyboardService,
                                tr("Whisper недоступен — переключено на обычный голос"),
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                        whisperErrorJob?.cancel()
                        whisperErrorJob = serviceScope.launch {
                            delay(1400L)
                            voice.clearInlineError()
                            if (kb.windowVisible && !voice.listening && !voice.processing) {
                                voice.start(resolvedVoiceLanguage())
                            }
                        }
                    }
                }
            )
        }
    }

    override fun toggleVoice() {
        HapticsEngine.keyPress(this, inputView, settings, true)
        if (shouldUseWhisper()) {
            if (voice.processing) return
            if (whisperRecorder.isRecording) finishWhisperRecording() else startWhisperRecording()
            return
        }
        if (voice.listening) voice.finishListening()
        else if (voice.isInlineActive) stopAllVoice()
        else voice.start(resolvedVoiceLanguage())
    }

    override fun cancelVoice() {
        HapticsEngine.keyPress(this, inputView, settings, false)
        stopAllVoice()
        if (kb.panel == ActivePanel.VOICE) kb.panel = ActivePanel.KEYBOARD
    }

    override fun openSettings() {
        runCatching {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun requestMicPermission() {
        MicPermissionPrompt.pending = true
        runCatching {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Распознавание через окно другого приложения; текст вставится, когда поле снова получит фокус. */
    private fun launchVoiceWindow(): Boolean {
        if (!VoiceBridge.available(this)) return false
        if (!VoiceBridge.launch(this, kb.language.locale)) return false
        kb.panel = ActivePanel.KEYBOARD
        return true
    }

    /** Текст из окна распознавания, если он пришёл, пока поле было без фокуса. */
    private fun commitPendingVoice() {
        val text = VoiceBridge.take() ?: return
        runCatching { commitVoice(text) }
    }

    /**
     * Распознанная фраза: в начале предложения — с заглавной (сервис часто отдаёт всё строчными),
     * вплотную к слову — через пробел, чтобы не склеилась с ним.
     */
    private fun commitVoice(text: String, alreadyCleaned: Boolean = false): String? {
        val ic = currentInputConnection ?: return null
        finishComposing(ic)
        var t = text.trim()
        if (t.isEmpty()) return null
        // мод может заменить распознанное (строка) или не вставлять его (false)
        if (ScriptHost.has("voice")) for (r in ScriptHost.emit("voice", mapOf("text" to t))) {
            if (r == false) return null
            if (r is String) t = r.trim()
        }
        if (t.isEmpty()) return null
        if (kb.shift != ShiftState.OFF && kb.language.hasCase) t = t.replaceFirstChar { it.uppercase() }
        val before = runCatching { ic.getTextBeforeCursor(1, 0) }.getOrNull()?.lastOrNull()
        if (before != null && !before.isWhitespace() && before !in "([{«\"'„“") t = " $t"
        commitText("$t ")
        if (kb.shift == ShiftState.SINGLE) kb.shift = ShiftState.OFF
        if (!alreadyCleaned) cleanVoice("$t ")
        return "$t "
    }

    /** Подменяет уже вставленный сырой текст диктовки очищенным, если он всё ещё стоит прямо перед курсором. */
    private fun replaceCommittedVoice(
        committed: String,
        clean: String,
        editorWrite: PendingEditorWrite<InputConnection>?
    ): Boolean {
        val c = clean.trim()
        if (c.isEmpty()) return false
        val ic = (editorWrite?.let { resumeEditor(it) } ?: currentInputConnection) ?: return false
        val lead = committed.takeWhile { it == ' ' }
        val out = lead + c + " "
        if (out == committed) return false
        val b = runCatching { ic.getTextBeforeCursor(committed.length, 0)?.toString() }.getOrNull()
        if (b != committed || composing.isNotEmpty()) return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(committed.length, 0)
        ic.commitText(out, 1)
        ic.endBatchEdit()
        expectUnknown()
        return true
    }

    /**
     * Чистая диктовка: фраза сразу в поле, а ИИ в фоне убирает «э-э», повторы и оговорки и
     * расставляет знаки. Заменяем, только если фраза всё ещё стоит прямо перед курсором (её не успели изменить).
     */
    private fun cleanVoice(committed: String) {
        val s = settings
        val words = committed.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.size
        if (!s.aiVoiceCleanup || flags.isPassword || words < 2) return
        val keys = AiKeys.of(s)
        val langId = kb.language.id.substringBefore('-')
        // Если облачные лимиты уже исчерпаны — не показываем Кумо, «Исправляю аудио…» и «Готово»
        val cloudQuotaOk = s.aiProvider != "CLOUD" || ExpressiveCloud.hasTextQuota()
        val useCloud = AiFix.hasLlm(keys) && cloudQuotaOk
        val editorWrite = PendingEditorWrite(inputGeneration, currentInputConnection ?: return)
        if (!useCloud) {
            // Тихая локальная пунктуация без анимаций ИИ и Кумо
            val clean = runCatching { LocalSpeechClean.clean(committed, langId).takeIf { it.isNotEmpty() } }.getOrNull() ?: return
            val ic = resumeEditor(editorWrite) ?: return
            val lead = committed.takeWhile { it == ' ' }
            val out = lead + clean + " "
            val b = runCatching { ic.getTextBeforeCursor(committed.length, 0)?.toString() }.getOrNull()
            if (out != committed && b == committed && composing.isEmpty()) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(committed.length, 0)
                ic.commitText(out, 1)
                ic.endBatchEdit()
                expectUnknown()
            }
            return
        }
        serviceScope.launch {
            kb.voiceCleaning = true
            kb.aiStatusLabel = tr("Исправляю аудио…")
            var usedCloudSuccess = false
            val clean = try {
                val cloudText = AiFix.run(this@ComposeKeyboardService, committed.trim(), keys, langId, AiTask.DICTATION)
                    .getOrNull()?.first?.trim()?.takeIf { it.isNotEmpty() }
                if (cloudText != null) {
                    usedCloudSuccess = true
                    cloudText
                } else {
                    LocalSpeechClean.clean(committed, langId).takeIf { it.isNotEmpty() }
                }
            } catch (_: Throwable) {
                null
            }
            if (clean == null) {
                kb.voiceCleaning = false
                return@launch
            }
            val ic = resumeEditor(editorWrite)
            val lead = committed.takeWhile { it == ' ' }
            val out = lead + clean + " "
            val b = if (ic != null) runCatching { ic.getTextBeforeCursor(committed.length, 0)?.toString() }.getOrNull() else null
            val applied = ic != null && out != committed && b == committed && composing.isEmpty()
            if (applied && ic != null) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(committed.length, 0)
                ic.commitText(out, 1)
                ic.endBatchEdit()
                expectUnknown()
            }
            // Атомарный переход voiceCleaning -> «Готово» только если реально сработал облачный ИИ
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                if (applied && usedCloudSuccess) {
                    kb.aiStatusLabel = tr("Готово")
                    kb.voiceCleanDone++
                }
                kb.voiceCleaning = false
            }
        }
    }

    override fun openVoiceFallback() {
        if (launchVoiceWindow()) return
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        // клавиатура с голосовым режимом (Google voice typing, Gboard и т. п.): переключаемся прямо в него
        val voiceIme = runCatching {
            imm.enabledInputMethodList.filter { it.packageName != packageName }.firstNotNullOfOrNull { ime ->
                imm.getEnabledInputMethodSubtypeList(ime, true).firstOrNull { it.mode == "voice" }?.let { ime to it }
            }
        }.getOrNull()
        if (voiceIme != null && Build.VERSION.SDK_INT >= 28) {
            runCatching { switchInputMethod(voiceIme.first.id, voiceIme.second) }.onSuccess { return }
        }
        // распознавать нечем совсем — предложить установить распознавание речи Google
        val store = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=com.google.android.tts"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { startActivity(store) }.isSuccess) {
            Toast.makeText(this, tr("Установите «Распознавание и синтез речи Google»"), Toast.LENGTH_LONG).show()
            return
        }
        imm.showInputMethodPicker()
    }

    override fun hideKeyboard() {
        HapticsEngine.tick(this, inputView, hapticsSettings())
        requestHideSelf(0)
    }

    override fun clearClipboard() {
        HapticsEngine.tick(this, inputView, hapticsSettings())
        clipClearedInSession = true
        val keep = kb.pinnedClips.toSet()
        kb.clipboard.filter { it !in keep }.forEach {
            removedClipsInSession += it
            ClipImages.delete(it)
            ClipStore.forget(it)
        }
        kb.clipboard.retainAll(keep)
        if (kb.clipOffer?.let { it !in keep } == true) clearClipOffer()
        markCurrentSystemClipDismissed()
        ClipStore.save(this, kb.clipboard, immediate = true)
    }

    override fun removeClip(text: String) {
        HapticsEngine.tick(this, inputView, settings)
        removedClipsInSession += text
        kb.clipboard.remove(text)
        if (kb.pinnedClips.remove(text)) savePinned()
        if (kb.clipOffer == text) clearClipOffer()
        // Timed images are already tracked by syncClipboard; an image tile must not dismiss text.
        if (!ClipImages.isImage(text)) markCurrentSystemClipDismissed(removedText = text)
        ClipImages.delete(text)
        ClipStore.forget(text)
        ClipStore.save(this, kb.clipboard, immediate = true)
    }

    private fun markCurrentSystemClipDismissed(removedText: String? = null) {
        if (flags.isPassword || settings.incognito) {
            dismissedUntimedClipText = null
            return
        }
        runCatching {
            val clip = clipboardManager?.primaryClip ?: return
            if (clip.itemCount == 0) return
            val desc = clip.description ?: return
            val sensitive = desc.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
            val dismissal = clipboardDismissal(desc.timestamp, sensitive, removedText, lastClipStamp) {
                val item = clip.getItemAt(0)
                if (removedText != null && item.uri != null && desc.hasMimeType("image/*")) null
                else item.coerceToText(this)?.toString()
            }
            if (sensitive && removedText == null) dismissedUntimedClipText = null
            dismissal.inMemoryText?.let { dismissedUntimedClipText = it }
            dismissal.seenTimestamp?.let { lastClipStamp = it }
            dismissal.persistedTimestamp?.let { dataPrefs().edit().putLong("last_clip_stamp", it).apply() }
        }
    }

    /** Вставленная запись поднимается наверх — последние использованные всегда под рукой. */
    private fun bumpClip(entry: String) {
        ClipStore.touch(entry)
        val p = kb.pinnedClips.indexOf(entry)
        if (p > 0) {
            kb.pinnedClips.removeAt(p)
            kb.pinnedClips.add(0, entry)
            savePinned()
        }
        val i = kb.clipboard.indexOf(entry)
        if (i > 0) {
            kb.clipboard.removeAt(i)
            kb.clipboard.add(0, entry)
        }
        if (i >= 0 && !settings.incognito) ClipStore.save(this, kb.clipboard)
    }

    override fun commitClip(entry: String) {
        HapticsEngine.keyPress(this, inputView, hapticsSettings(), false)
        bumpClip(entry)
        if (!ClipImages.isImage(entry)) {
            if (commitPastedText(entry) && kb.clipOffer == entry) clearClipOffer()
            return
        }
        val info = currentInputEditorInfo ?: return
        val ic = currentInputConnection ?: return
        val mime = ClipImages.mime(entry)
        val accepts = EditorInfoCompat.getContentMimeTypes(info).any { ClipDescription.compareMimeTypes(mime, it) }
        if (!accepts) {
            Toast.makeText(this, tr("Это поле не принимает картинки"), Toast.LENGTH_SHORT).show()
            return
        }
        val ok = runCatching {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", ClipImages.file(entry))
            val content = InputContentInfoCompat(uri, ClipDescription("image", arrayOf(mime)), null)
            InputConnectionCompat.commitContent(ic, info, content, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
        }.getOrDefault(false)
        if (ok) {
            if (kb.clipOffer == entry) clearClipOffer()
        } else Toast.makeText(this, tr("Не удалось вставить картинку"), Toast.LENGTH_SHORT).show()
    }

    override fun pasteClipOffer() {
        val entry = kb.clipOffer ?: return
        // пароль вставляется как есть: ни в историю, ни в «недавние»
        if (kb.clipOfferSecret) {
            HapticsEngine.keyPress(this, inputView, hapticsSettings(), false)
            if (commitEditorText(entry)) clearClipOffer()
        } else if (settings.clipboardHistory && !flags.isPassword && !settings.incognito) commitClip(entry)
    }

    override fun quickPasteClipboard() {
        syncClipboard()
        // На Android 10+ фокус окна IME может прийти чуть позже onWindowShown — повторно проверяем буфер
        inputView?.postDelayed({ syncClipboard() }, 200L)
        val pinned = kb.pinnedClips.toSet()
        // Последняя незакреплённая запись, либо самая свежая запись, если все закреплены
        val entry = kb.clipboard.firstOrNull { it !in pinned }
            ?: kb.clipboard.firstOrNull()
            ?: kb.pinnedClips.firstOrNull()
        if (entry != null) {
            HapticsEngine.keyPress(this, inputView, settings, false)
            commitClip(entry)
            return
        }
        val ic = currentInputConnection
        if (ic != null) {
            HapticsEngine.keyPress(this, inputView, settings, false)
            pasteFromEditorToolbar(ic)
        } else {
            Toast.makeText(this, tr("Буфер обмена пуст"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun commitPastedText(text: String): Boolean {
        if (text.isEmpty()) return false
        val suffix = if (settings.clipboardSpaceAfterPaste && flags.suggestions && !flags.isUri && !text.last().isWhitespace()) " " else ""
        return commitEditorText(text + suffix)
    }

    private fun pasteFromEditorToolbar(ic: InputConnection) {
        val text = runCatching {
            val clip = clipboardManager?.primaryClip ?: return@runCatching null
            if (clip.itemCount != 1 || clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) {
                return@runCatching null
            }
            val item = clip.getItemAt(0)
            if (item.htmlText != null || item.uri != null || item.intent != null || item.text is android.text.Spanned) {
                return@runCatching null
            }
            item.text?.toString()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
        val pasted = if (text == null || !flags.suggestions) {
            finishComposing(ic)
            undo = null
            lastCommittedWord = ""
            contextAtCursor = null
            ic.performContextMenuAction(android.R.id.paste)
        } else {
            commitPastedText(text)
        }
        if (pasted && text != null && text.trim() == kb.clipOffer) clearClipOffer()
    }

    override fun spaceHold() {
        if (kb.panel == ActivePanel.TRANSLATE) return
        when (settings.spaceLongAction) {
            "AI_FIX" -> performAiFix(sound = false)
            "LANGUAGE" -> toggleLanguage()
            "VOICE" -> switchPanel(ActivePanel.VOICE, sound = false)
            "EMOJI" -> switchPanel(ActivePanel.EMOJI, sound = false)
            "CLIPBOARD" -> switchPanel(ActivePanel.CLIPBOARD, sound = false)
            "TOOLBAR" -> triggerHeaderMenu(sound = false)
            "SETTINGS" -> openSettings()
            "OFF" -> Unit
            else -> switchKeyboard()
        }
    }

    /** Что ИИ вставил последним и что было до этого: (вставленный текст перед курсором, прежний текст). */
    private var aiBackup: Pair<String, String>? = null
    private var aiPendingTarget: TextTarget? = null
    private var aiPendingTask: AiTask = AiTask.PROOFREAD
    private var aiPendingInstruction: String = ""

    /** Пользователь продолжил печатать или закрыл клавиатуру — отменять правку ИИ уже нечего. */
    private fun clearAiUndo() {
        if (kb.aiReplyChoices.isNotEmpty()) kb.aiReplyChoices = emptyList()
        if (aiBackup == null && !kb.aiCanUndo) return
        aiBackup = null
        kb.aiCanUndo = false
    }

    override fun aiTool(id: String) = triggerAiTool(id, sound = true)

    private fun triggerAiTool(id: String, sound: Boolean = true) {
        when {
            id == "close" -> {
                switchPanel(ActivePanel.KEYBOARD, sound = sound)
                return
            }
            id == "prev_variant" -> {
                val n = kb.aiSuggestions.size
                if (n > 1) kb.aiSelectedSuggestion = (kb.aiSelectedSuggestion - 1 + n) % n
                return
            }
            id == "next_variant" -> {
                val n = kb.aiSuggestions.size
                if (n > 1) kb.aiSelectedSuggestion = (kb.aiSelectedSuggestion + 1) % n
                return
            }
            id.startsWith("select_variant:") -> {
                val idx = id.removePrefix("select_variant:").toIntOrNull() ?: return
                if (idx in kb.aiSuggestions.indices) kb.aiSelectedSuggestion = idx
                return
            }
            id == "more" -> {
                aiRun(aiPendingTask, aiPendingInstruction, appendVariant = true, sound = sound)
                return
            }
            id == "apply" -> {
                val chosen = kb.aiSuggestions.getOrNull(kb.aiSelectedSuggestion)?.trim().orEmpty()
                if (chosen.isEmpty()) return
                val ic = currentInputConnection ?: return
                val t = aiPendingTarget
                if (sound) HapticsEngine.keyPress(this, inputView, settings, false)
                when {
                    aiPendingTask == AiTask.CONTINUE || t == null -> {
                        finishComposing(ic)
                        val before = runCatching { ic.getTextBeforeCursor(1, 0)?.toString() }.getOrNull().orEmpty()
                        var out = chosen
                        if (before.isNotEmpty() && !before.last().isWhitespace() && out.firstOrNull()?.let { it.isLetterOrDigit() } == true) {
                            out = " $out"
                        }
                        if (out.isNotBlank()) {
                            ic.commitText(out, 1)
                            expectUnknown()
                            aiBackup = out to ""
                            kb.aiCanUndo = true
                            schedulePredictions()
                        }
                    }
                    !targetStillValid(ic, t) -> {
                        Toast.makeText(this, tr("Текст изменился — нажмите ещё раз"), Toast.LENGTH_SHORT).show()
                        return
                    }
                    else -> {
                        replaceTarget(ic, t, chosen)
                        aiBackup = if (t.selection) chosen to t.text
                        else if (t.afterText.isEmpty()) (chosen + t.trailing) to (t.beforeText) else null
                        kb.aiCanUndo = aiBackup != null
                    }
                }
                switchPanel(ActivePanel.KEYBOARD, sound = false)
                return
            }
            id == "reply_close" -> {
                kb.aiReplyChoices = emptyList()
                return
            }
            id.startsWith("reply:") -> {
                val idx = id.removePrefix("reply:").toIntOrNull() ?: return
                val reply = kb.aiReplyChoices.getOrNull(idx)?.trim().orEmpty()
                kb.aiReplyChoices = emptyList()
                if (reply.isEmpty()) return
                val ic = currentInputConnection ?: return
                if (sound) HapticsEngine.keyPress(this, inputView, settings, false)
                finishComposing(ic)
                ic.commitText(reply, 1)
                expectUnknown()
                aiBackup = reply to ""
                kb.aiCanUndo = true
                schedulePredictions()
                return
            }
            id == "prompt" -> {
                switchPanel(ActivePanel.AI_PROMPT, sound = sound)
                return
            }
            id == "edit_screen" -> {
                switchPanel(ActivePanel.AI_GENERATE, sound = sound)
                return
            }
            id == "generate_edit" -> {
                kb.aiGenerateEditing = true
                return
            }
            id.startsWith("generate_type:") -> {
                val tId = id.removePrefix("generate_type:")
                kb.aiGenerateType = tId
                return
            }
            id == "generate" -> {
                val prompt = kb.aiGeneratePrompt.trim()
                val task = AiTask.from(kb.aiGenerateType)
                if (prompt.isEmpty() && kb.aiSourcePreview.isBlank()) {
                    Toast.makeText(this, tr("Введите запрос для генерации"), Toast.LENGTH_SHORT).show()
                    return
                }
                kb.aiGenerateEditing = false
                if (prompt.isBlank()) {
                    aiRun(task, "", sound = sound)
                } else {
                    val styleGuide = AiFix.generateStyleGuide(task)
                    val hasExistingText = kb.aiSourcePreview.isNotBlank()
                    val inst = if (hasExistingText) {
                        val taskHint = if (task != AiTask.CUSTOM && task != AiTask.PROOFREAD) "${task.prompt} " else ""
                        "$taskHint$prompt".trim()
                    } else {
                        listOf(prompt, styleGuide).filter { it.isNotBlank() }.joinToString(" ")
                    }
                    aiRun(AiTask.CUSTOM, inst, sound = sound)
                }
                return
            }
            id == "use_original" -> {
                switchPanel(ActivePanel.KEYBOARD, sound = sound)
                return
            }
            id == "undo" -> {
                val (inserted, original) = aiBackup ?: return
                val ic = currentInputConnection ?: return
                if (sound) HapticsEngine.keyPress(this, inputView, settings, false)
                val b = runCatching { ic.getTextBeforeCursor(inserted.length, 0)?.toString() }.getOrNull()
                if (b != inserted) {
                    Toast.makeText(this, tr("Текст изменился — нажмите ещё раз"), Toast.LENGTH_SHORT).show()
                } else {
                    finishComposing(ic)
                    ic.beginBatchEdit()
                    ic.deleteSurroundingText(inserted.length, 0)
                    ic.commitText(original, 1)
                    ic.endBatchEdit()
                    expectUnknown()
                    schedulePredictions()
                }
                aiBackup = null
                kb.aiCanUndo = false
                return
            }
            id == "send" -> {
                val instruction = kb.aiPrompt.trim()
                if (instruction.isEmpty()) return
                kb.panel = ActivePanel.AI_WRITE
                aiRun(AiTask.CUSTOM, instruction, sound = sound)
            }
            else -> aiRun(AiTask.from(id), "", sound = sound)
        }
    }

    private fun aiRun(task: AiTask, instruction: String, appendVariant: Boolean = false, sound: Boolean = true) {
        if (kb.aiBusy) return
        val ic = currentInputConnection ?: return
        if (flags.isPassword) return
        val editorWrite = PendingEditorWrite(inputGeneration, ic)
        if (sound) HapticsEngine.keyPress(this, inputView, settings, false)
        kb.aiReplyChoices = emptyList()
        kb.aiError = ""
        kb.aiActiveTool = task.id
        aiPendingTask = task
        aiPendingInstruction = instruction
        val t = runCatching {
            if (task == AiTask.CONTINUE) {
                finishComposing(ic)
                val b = ic.getTextBeforeCursor(4000, 0)?.toString().orEmpty()
                if (b.isBlank()) null else TextTarget(b, false, "", "", "")
            } else takeTarget(ic, "selection_or_text")
        }.getOrNull()
        aiPendingTarget = t
        val sourceText = when {
            t != null && t.text.isNotBlank() -> t.text
            task == AiTask.SMART_REPLY -> {
                val clip = runCatching {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty().trim()
                }.getOrNull().orEmpty()
                clip.ifBlank { kb.clipboard.firstOrNull { it.isNotBlank() && !it.startsWith("img:") }.orEmpty().trim() }
            }
            else -> ""
        }
        kb.aiSourcePreview = sourceText
        if (sourceText.isBlank() && task != AiTask.CUSTOM) {
            val msg = if (task == AiTask.SMART_REPLY) tr("Скопируйте входящее сообщение или введите его в поле") else tr("Нет текста для исправления")
            kb.aiError = msg
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            return
        }
        val s = settings
        val keys = AiKeys.of(s)
        kb.aiBusy = true
        kb.aiTask = task.id
        kb.aiStatusLabel = when (task) {
            AiTask.PROOFREAD -> tr("Исправляю текст…")
            AiTask.REPHRASE -> tr("Перефразирую…")
            AiTask.SMART_REPLY -> tr("Подбираю ответы…")
            AiTask.TRANSLATE -> tr("Перевожу…")
            AiTask.STRUCTURE -> tr("Структурирую…")
            AiTask.DICTATION -> tr("Исправляю аудио…")
            else -> tr("Исправляю текст…")
        }
        val existingVariants = if (appendVariant) kb.aiSuggestions.toList() else emptyList()
        val started = SystemClock.uptimeMillis()
        serviceScope.launch {
            val r = try {
                AiFix.run(
                    this@ComposeKeyboardService,
                    sourceText,
                    keys,
                    kb.language.id.substringBefore('-'),
                    task,
                    instruction,
                    avoidVariants = existingVariants
                ).also {
                    if (it.isSuccess) delay(MIN_AI_ANIM_MS - (SystemClock.uptimeMillis() - started))
                }
            } catch (e: Throwable) {
                kb.aiBusy = false
                kb.aiTask = ""
                throw e
            }
            val c = resumeEditor(editorWrite)
            if (c == null) {
                kb.aiBusy = false
                kb.aiTask = ""
                return@launch
            }
            var succeeded = false
            r.onSuccess { (out0, _) ->
                val multi = task == AiTask.SMART_REPLY || task == AiTask.REPHRASE || "|||" in out0
                val parsed = if (multi) {
                    val rawParts = if ("|||" in out0) out0.split("|||") else out0.lines()
                    rawParts
                        .map {
                            it.trim()
                                .replaceFirst(Regex("^\\d+[.)]\\s*"), "")
                                .removePrefix("-").removePrefix("•").removePrefix("*")
                                .trim().trim('"', '«', '»')
                        }
                        .filter { it.isNotBlank() && !it.endsWith(':') }
                        .distinct()
                        .take(4)
                } else {
                    listOf(out0.trim()).filter { it.isNotBlank() }
                }
                if (parsed.isEmpty()) {
                    kb.aiError = tr("Не удалось обработать текст")
                } else if (kb.panel == ActivePanel.AI_WRITE || kb.panel == ActivePanel.AI_GENERATE) {
                    if (appendVariant) {
                        val merged = (kb.aiSuggestions + parsed).distinct()
                        kb.aiSuggestions = merged
                        kb.aiSelectedSuggestion = (merged.size - 1).coerceAtLeast(0)
                    } else {
                        kb.aiSuggestions = parsed
                        kb.aiSelectedSuggestion = 0
                    }
                    succeeded = true
                } else {
                    // Fallback если панель уже закрыли или в режиме AI_PROMPT
                    val first = parsed.first()
                    if (task == AiTask.CONTINUE || t == null) {
                        finishComposing(c)
                        c.commitText(first, 1)
                        expectUnknown()
                        aiBackup = first to ""
                        kb.aiCanUndo = true
                        succeeded = true
                        schedulePredictions()
                    } else if (targetStillValid(c, t)) {
                        replaceTarget(c, t, first)
                        aiBackup = if (t.selection) first to t.text
                        else if (t.afterText.isEmpty()) (first + t.trailing) to (t.beforeText) else null
                        kb.aiCanUndo = aiBackup != null
                        succeeded = true
                    }
                }
            }.onFailure { e ->
                val msg = e.message ?: tr("Не удалось обработать текст")
                kb.aiError = msg
                Toast.makeText(this@ComposeKeyboardService, msg, Toast.LENGTH_LONG).show()
            }
            // Атомарно снимаем aiBusy и поднимаем aiDone в одном кадре — без исчезновения и «перерождения» Кумо и волны!
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                if (succeeded) {
                    kb.aiStatusLabel = tr("Готово")
                    kb.aiDone++
                }
                kb.aiBusy = false
                kb.aiTask = ""
            }
        }
    }

    override fun aiFix() = performAiFix(sound = true)

    private fun performAiFix(sound: Boolean) {
        if (kb.aiBusy) return
        val ic = currentInputConnection ?: return
        if (flags.isPassword) return
        val editorWrite = PendingEditorWrite(inputGeneration, ic)
        if (sound) HapticsEngine.keyPress(this, inputView, settings, false)
        val t = runCatching { takeTarget(ic, "selection_or_text") }.getOrNull()
        if (t == null || t.text.isBlank()) {
            Toast.makeText(this, tr("Нет текста для исправления"), Toast.LENGTH_SHORT).show()
            return
        }
        val s = settings
        val keys = AiKeys.of(s)
        kb.aiStatusLabel = tr("Исправляю текст…")
        kb.aiBusy = true
        val started = SystemClock.uptimeMillis()
        serviceScope.launch {
            val r = try {
                AiFix.fix(this@ComposeKeyboardService, t.text, keys, kb.language.id.substringBefore('-')).also {
                    // быстрый ответ — дать анимации «зарядиться», чтобы она не мелькнула и не пропала
                    if (it.isSuccess) delay(MIN_AI_ANIM_MS - (SystemClock.uptimeMillis() - started))
                }
            } catch (e: Throwable) {
                kb.aiBusy = false
                throw e
            }
            val c = resumeEditor(editorWrite)
            if (c == null) {
                kb.aiBusy = false
                return@launch
            }
            var succeeded = false
            r.onSuccess { (out, _) ->
                when {
                    out == t.text -> Toast.makeText(this@ComposeKeyboardService, tr("Ошибок не найдено"), Toast.LENGTH_SHORT).show()
                    // пока ждали ответ, текст поменяли — не затираем то, что пользователь успел набрать
                    !targetStillValid(c, t) -> Toast.makeText(this@ComposeKeyboardService, tr("Текст изменился — нажмите ещё раз"), Toast.LENGTH_SHORT).show()
                    else -> {
                        replaceTarget(c, t, out)
                        succeeded = true
                    }
                }
            }.onFailure { e ->
                Toast.makeText(this@ComposeKeyboardService, e.message ?: tr("Не удалось исправить текст"), Toast.LENGTH_SHORT).show()
            }
            // Атомарно переходим из «Исправляю текст…» прямо в «Готово» в одном кадре!
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                if (succeeded) {
                    kb.aiStatusLabel = tr("Готово")
                    kb.aiDone++
                }
                kb.aiBusy = false
            }
        }
    }

    override fun editKey(id: String) {
        val ic = currentInputConnection ?: return
        HapticsEngine.tick(this, inputView, settings)
        if (id == "select") {
            kb.selectMode = !kb.selectMode
            return
        }
        if (id == "backspace") {
            deleteBackward()
            return
        }
        val arrow = when (id) {
            "left" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "home" -> KeyEvent.KEYCODE_MOVE_HOME
            "end" -> KeyEvent.KEYCODE_MOVE_END
            else -> null
        }
        runCatching {
            if (arrow != null && kb.selectMode) {
                // стрелка с Shift — выделение растёт или сжимается
                finishComposing(ic)
                val handled = when (arrow) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> moveSelectionHorizontal(ic, -1)
                    KeyEvent.KEYCODE_DPAD_RIGHT -> moveSelectionHorizontal(ic, 1)
                    else -> {
                        spaceSelAnchor = -1
                        spaceSelFocus = -1
                        false
                    }
                }
                if (!handled) sendShiftDpad(ic, arrow, 1)
                expectUnknown()
                undo = null
                autoSpace = false
                lastCommittedWord = ""
                schedulePredictions()
            } else {
                pluginKey(ic, id)
                // скопировали или вставили — выделение больше не нужно
                if (id == "copy" || id == "paste" || id == "cut") kb.selectMode = false
            }
        }
    }

    override fun globeHold() {
        when (settings.globeLongPress) {
            "SYSTEM" -> (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
            "AI_FIX" -> performAiFix(sound = false)
            "EMOJI" -> switchPanel(ActivePanel.EMOJI, sound = false)
            "CLIPBOARD" -> switchPanel(ActivePanel.CLIPBOARD, sound = false)
            "VOICE" -> switchPanel(ActivePanel.VOICE, sound = false)
            "SETTINGS" -> openSettings()
            "ONE_HANDED" -> KeyboardPrefs.edit(this) { putString("one_handed", if (settings.oneHanded == "OFF") "RIGHT" else "OFF") }
        }
    }

    /** Кнопка «смена языка» справа вверху: листает включённые языки по кругу. */
    override fun switchLanguage() {
        HapticsEngine.tick(this, inputView, hapticsSettings())
        if (Languages.enabled(settings).size < 2) {
            Toast.makeText(this, tr("Включите второй язык в настройках"), Toast.LENGTH_SHORT).show()
            return
        }
        // на странице символов смена языка возвращает к буквам нового языка, как кнопка глобуса
        if (kb.symbolsPage != 0) kb.symbolsPage = 0
        toggleLanguage()
    }

    override fun dismissClipOffer() {
        HapticsEngine.tick(this, inputView, settings)
        clearClipOffer()
    }

    private fun isTemporaryClipOffer(entry: String): Boolean = kb.clipOfferSecret || ClipImages.isImage(entry)

    private fun clearClipOffer() {
        kb.clipOffer = null
        kb.clipOfferSecret = false
        kb.clipOfferCollapsed = false
    }

    /** Первая текстовая запись буфера — для шаблонов {clipboard}. */
    private fun firstTextClip(): String = kb.clipboard.firstOrNull { !ClipImages.isImage(it) }.orEmpty()

    private fun addClip(entry: String, stamp: Long) {
        val s = settings
        ClipStore.touch(entry, if (stamp > 0) stamp else System.currentTimeMillis())
        if (kb.clipboard.firstOrNull() != entry) {
            kb.clipboard.remove(entry)
            kb.clipboard.add(0, entry)
            while (kb.clipboard.size > s.clipboardSize) {
                val gone = kb.clipboard.removeAt(kb.clipboard.lastIndex)
                ClipStore.forget(gone)
                if (gone !in kb.pinnedClips && gone != kb.clipOffer) ClipImages.delete(gone)
            }
        }
        ClipStore.save(this, kb.clipboard)
        // скопировали только что — предложить вставить (как в Gboard)
        val now = System.currentTimeMillis()
        if (!flags.isPassword && (!ClipImages.isImage(entry) || stamp > 0 && now - stamp in 0..CLIP_OFFER_MS)) {
            kb.clipOffer = entry
            kb.clipOfferSecret = false
            kb.clipOfferCollapsed = false
            clipOfferAt = stamp
        }
    }

    override fun togglePinClip(text: String) {
        HapticsEngine.tick(this, inputView, settings)
        if (!kb.pinnedClips.remove(text)) kb.pinnedClips.add(0, text)
        savePinned()
    }

    private fun savePinned() {
        val arr = JSONArray()
        kb.pinnedClips.forEach { arr.put(it) }
        dataPrefs().edit().putString("pinned_clips", arr.toString()).apply()
    }

    override fun forgetSuggestion(word: String) {
        if (word.isBlank()) return
        HapticsEngine.tick(this, inputView, settings)
        WordPredictorEngine.forget(predictionLang(), word)
        if (Cjk.isCjk(kb.language.composer)) CjkUser.forget(kb.language, word)
        Toast.makeText(this, tr("«{0}» удалено из выученных слов", word), Toast.LENGTH_SHORT).show()
        schedulePredictions()
    }

    override fun runScriptButton(pluginId: String, id: String) {
        HapticsEngine.keyPress(this, inputView, settings, false)
        ScriptHost.runButton(pluginId, id)
    }

    override fun insertTranslation() = insertTranslation(sound = true)

    private fun insertTranslation(sound: Boolean) {
        val result = kb.translatorResult
        if (kb.translatorLoading || result.isBlank()) return
        if (sound) HapticsEngine.keyPress(this, inputView, hapticsSettings(), false)
        kb.translatorInput = ""
        kb.translatorCursor = 0
        kb.translatorResult = ""
        kb.translatorLoading = false
        panelUndo = null
        panelCorrection = null
        commitText("$result ")
        schedulePredictions()
    }

    override fun setTranslatorCursor(pos: Int) {
        if (kb.panel != ActivePanel.TRANSLATE) return
        val cursor = pos.coerceIn(0, kb.translatorInput.length)
        if (cursor == kb.translatorCursor) return
        panelUndo = null
        kb.translatorCursor = cursor
        schedulePanelPredictions()
    }

    private fun syncClipboard(allowSecretOffer: Boolean = true) {
        val s = settings
        if (isIncognito) return
        // пароль из менеджера паролей: в историю и к модам не попадает, но один раз предлагается вставить
        // (скрытым, как в Gboard) — в том числе в поле пароля
        if (allowSecretOffer && offerSecretClip()) return
        if (!s.clipboardHistory && !s.oneTapOtp) {
            if (kb.clipboard.isNotEmpty()) {
                kb.clipboard.clear()
                ClipStore.clear(this)
            }
            return
        }
        // поле пароля: скопированное не попадает ни в историю, ни к модам
        if (!s.clipboardHistory && kb.clipboard.isNotEmpty()) {
            kb.clipboard.clear()
            ClipStore.clear(this)
        }
        runCatching {
            val clip = clipboardManager?.primaryClip ?: return
            if (clip.itemCount == 0) return
            val desc = clip.description
            // пароли, помеченные системой как чувствительные, в историю не попадают
            // (менеджеры паролей ставят этот флаг и на старых Android — проверяем всегда)
            if (desc?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
            val stamp = if (Build.VERSION.SDK_INT >= 26) desc?.timestamp ?: 0L else 0L
            val item = clip.getItemAt(0)
            val clipText = item.coerceToText(this)?.toString()?.trim()
            if (s.oneTapOtp && !clipText.isNullOrEmpty() && (stamp == 0L || System.currentTimeMillis() - stamp in 0L..120_000L)) {
                val clipKey = if (stamp > 0L) "clip:$stamp" else "clip:${clipText.hashCode()}"
                if (OtpDetector.checkText(clipText, "Clipboard", allowBareCode = true, dedupKey = clipKey)) {
                    lastClipStamp = stamp
                    if (stamp != 0L) dataPrefs().edit().putLong("last_clip_stamp", stamp).apply()
                    return
                }
            }
            if (flags.isPassword || !s.clipboardHistory) return
            // эту запись уже обработали (stamp 0 — старые Android: сравниваем по содержимому ниже)
            if (stamp != 0L && stamp == lastClipStamp) return
            val uri = item.uri
            val imageMime = desc?.let { d -> (0 until d.mimeTypeCount).map { d.getMimeType(it) }.firstOrNull { it.startsWith("image/") } }
            if (uri != null && imageMime != null) {
                lastClipStamp = stamp
                if (stamp != 0L) dataPrefs().edit().putLong("last_clip_stamp", stamp).apply()
                serviceScope.launch {
                    val entry = ClipImages.save(this@ComposeKeyboardService, uri, imageMime, if (stamp > 0) stamp else System.currentTimeMillis())
                    if (entry != null) addClip(entry, stamp)
                }
                return
            }
            val text = clipText
            // пока клавиатура скрыта, система может отдать пустую запись — перечитаем, когда она появится
            if (text.isNullOrEmpty()) return
            if (stamp == 0L && (kb.clipboard.firstOrNull() == text || dismissedUntimedClipText == text)) return
            lastClipStamp = stamp
            removedClipsInSession.remove(text)
            dismissedUntimedClipText = null
            dataPrefs().edit()
                .putLong("last_clip_stamp", stamp)
                .apply()
            addClip(text, stamp)
            val entry = text
            if (!ScriptHost.privateMode) ScriptHost.emit("clipboard", entry)
        }
    }

    /** true — в буфере пароль (флаг IS_SENSITIVE); свежий предлагается вставить, нигде не сохраняясь. */
    private fun offerSecretClip(): Boolean = runCatching {
        val clip = clipboardManager?.primaryClip ?: return false
        val desc = clip.description ?: return false
        if (desc.extras?.getBoolean("android.content.extra.IS_SENSITIVE") != true) return false
        val stamp = if (Build.VERSION.SDK_INT >= 26) desc.timestamp else 0L
        val text = clip.getItemAt(0).coerceToText(this)?.toString()?.trim()
        val now = System.currentTimeMillis()
        if (settings.oneTapOtp && !text.isNullOrEmpty() && (stamp == 0L || now - stamp in 0L..120_000L)) {
            val clipKey = if (stamp > 0L) "clip:$stamp" else "clip:${text.hashCode()}"
            if (OtpDetector.checkText(text, "Clipboard", allowBareCode = true, dedupKey = clipKey)) {
                lastClipStamp = stamp
                clearClipOffer()
                return true
            }
        }
        if (stamp != 0L && stamp == lastClipStamp) return true
        lastClipStamp = stamp
        if (!text.isNullOrEmpty() && stamp > 0 && now - stamp in 0..CLIP_OFFER_MS) {
            kb.clipOffer = text
            kb.clipOfferSecret = true
            kb.clipOfferCollapsed = false
            clipOfferAt = stamp
        }
        true
    }.getOrDefault(false)

    override fun commitSymbol(text: String) {
        HapticsEngine.keyPress(this, inputView, settings, false)
        commitText(text)
        if (settings.symbolMenuReturnToKeyboard && kb.panel == ActivePanel.PLUGINS) {
            kb.panel = ActivePanel.KEYBOARD
            kb.toolbarOpen = false
        }
    }

    override fun commitOtp(code: String) {
        if (code.isBlank()) return
        HapticsEngine.keyPress(this, inputView, settings, false)
        OtpDetector.clear()
        commitEditorText(code)
    }

    override fun dismissOtp() {
        OtpDetector.clear()
    }

    // ------------------------------------------------------------------ мгновенный ввод и свайп

    override fun replaceLast(old: String, new: String) {
        glides.cancel()
        noteTypingActivity()
        panelInput?.let { t ->
            if (kb.panel == ActivePanel.TRANSLATE) {
                val c = translatorCursor()
                if (c >= old.length && t.substring(c - old.length, c) == old) {
                    translatorReplace(c - old.length, c, new)
                }
                if (new.isEmpty()) kb.shift = shiftBeforeKey
                return
            }
            if (t.endsWith(old)) panelInput = t.dropLast(old.length) + new
            if (new.isEmpty()) kb.shift = shiftBeforeKey
            return
        }
        val ic = currentInputConnection ?: return
        // Быстрый путь: если текущая композиция уже оканчивается на old, не ждём асинхронный IPC редактора.
        val matchesComposing = composing.isNotEmpty() && composing.endsWith(old)
        if (old.isEmpty() || (!matchesComposing && ic.getTextBeforeCursor(old.length, 0)?.toString() != old)) return
        ic.beginBatchEdit()
        if (matchesComposing) {
            val prevComp = composing
            val rest = composing.dropLast(old.length)
            if (rest.isEmpty()) icCommit(ic, "") else icSetComposing(ic, rest)
            trimTouches(prevComp, rest)
        } else {
            icDeleteBefore(ic, old.length)
        }
        if (new.isNotEmpty()) typeCharacter(new)
        ic.endBatchEdit()
        if (new.isEmpty()) {
            kb.shift = shiftBeforeKey
            schedulePredictions()
        }
    }

    override fun glidePending() = glides.pending

    override fun acceptsShortGlide(pair: String) =
        panelInput == null && flags.suggestions && !flags.isPassword && !flags.isUri &&
            WordPredictorEngine.frequentPair(predictionLang(), pair)

    private class GlidePreparation {
        @Volatile var start: GlideEndpoints.Start? = null
    }

    private var preparation: GlidePreparation? = null
    private var glidePreviewJob: Job? = null
    /** Слово, которое прямо сейчас показывается в поле как живой предпросмотр во время свайпа. */
    private var glidePreviewText: String? = null
    private var glidePreviewAddedSpace: Boolean = false
    private var glidePreviewTapConsumed: Boolean = false
    private var glidePreviewShift: ShiftState = ShiftState.OFF

    private fun resetGlidePreviewState() {
        glidePreviewJob?.cancel()
        glidePreviewJob = null
        glidePreviewText = null
        glidePreviewAddedSpace = false
        glidePreviewTapConsumed = false
    }

    override fun glideStarted(first: Offset, keys: Map<Char, Offset>, width: Float) {
        resetGlidePreviewState()
        // The first tap no longer needs a competing full prediction.
        predictionJob?.cancel()
        previewAfter = SystemClock.uptimeMillis() + if (limitedCpu) 90L else 0L
        preparation = null
        if (glides.pending || settings.incognito || flags.isPassword || flags.isUri ||
            !flags.suggestions || panelInput != null) return
        val lang = predictionLang()
        val context = (composingContext ?: contextAtCursor)?.line.orEmpty()
        // На отпускании проверяем фактический контекст заново и не ждём ONNX.
        val current = GlidePreparation()
        preparation = current
        serviceScope.launch(Dispatchers.Default) {
            val lexicon = WordPredictorEngine.glideLexicon(lang)
            current.start = (lexicon as? VersionedGlideLexicon)?.endpoints?.prepare(first, keys, width)
            if (context.isNotBlank()) NeuralLM.contextScorer(context, lang)
        }
    }

    override fun glideMoved(path: List<Offset>, keys: Map<Char, Offset>, keyWidth: Float, tapLetter: String?) {
        if (glides.pending || flags.isPassword || flags.isUri || !flags.suggestions) return
        if (path.size < 3 || keys.isEmpty() || keyWidth <= 0f) return
        val now = SystemClock.uptimeMillis()
        if (now < previewAfter || glidePreviewJob?.isActive == true) return
        previewAfter = now + if (limitedCpu) 160L else 115L
        val lang = kb.language
        val predLang = predictionLang(lang)
        val panel = kb.panel
        val generation = inputGeneration
        val rev = editRevision
        val ahead = preparation
        val ic = if (panelInput != null) null else currentInputConnection
        val editorWrite = ic?.let { PendingEditorWrite(generation, it) }
        glidePreviewJob?.cancel()
        glidePreviewJob = serviceScope.launch {
            val decoded = withContext(Dispatchers.Default) {
                val lexicon = WordPredictorEngine.glideLexicon(predLang)
                val job = coroutineContext[Job]!!
                GlideDecoder.decodeScored(
                    path = path,
                    keys = keys,
                    keyW = keyWidth,
                    lexicon = lexicon,
                    limit = 1,
                    start = ahead?.start,
                    checkActive = job::ensureActive
                ).first.map { it.first }
            }
            if (decoded.isEmpty()) return@launch
            if (generation != inputGeneration || rev != editRevision || kb.language != lang || kb.panel != panel) return@launch
            val shift = if (glidePreviewText != null) glidePreviewShift else if (tapLetter != null) shiftBeforeKey else kb.shift
            val best = when (shift) {
                ShiftState.CAPS_LOCK -> decoded.first().uppercase()
                ShiftState.SINGLE -> decoded.first().replaceFirstChar { it.uppercase() }
                ShiftState.OFF -> decoded.first()
            }
            // Во время свайпа показываем строго одно текущее слово, которое постепенно дописывается/уточняется
            kb.suggestions = listOf(
                SuggestionChipModel.EMPTY,
                SuggestionChipModel(best, best, isPrimary = true),
                SuggestionChipModel.EMPTY
            )
            val liveIc = editorWrite?.let { resumeEditor(it) } ?: return@launch
            if (panelInput != null || flags.isPassword) return@launch
            if (glidePreviewText == null) {
                glidePreviewShift = shift
                val removeTap = tapLetter != null && (
                    (composing.isNotEmpty() && composing.endsWith(tapLetter)) ||
                        (composing.isEmpty() && (lastTypedChar?.toString() == tapLetter.takeLast(1) ||
                            runCatching { liveIc.getTextBeforeCursor(tapLetter.length, 0)?.toString() }.getOrNull() == tapLetter)))
                val keepComposing = if (removeTap && composing.isNotEmpty()) composing.dropLast(tapLetter!!.length) else composing
                val beforeWord: Char? = if (keepComposing.isNotEmpty()) ' '
                else {
                    val drop = if (removeTap) tapLetter!!.length else composing.length
                    val t = runCatching { liveIc.getTextBeforeCursor(drop + 1, 0)?.toString() }.getOrNull().orEmpty()
                    t.dropLast(min(drop, t.length)).lastOrNull()
                }
                val separator = beforeWord != null && !beforeWord.isWhitespace() && beforeWord !in "([{«\"'„“/@#"
                liveIc.beginBatchEdit()
                try {
                    if (removeTap && composing.isEmpty()) icDeleteBefore(liveIc, tapLetter!!.length)
                    if (keepComposing.isNotEmpty()) {
                        learn(lastCommittedWord, keepComposing)
                        lastCommittedWord = keepComposing
                        icCommit(liveIc, "$keepComposing ")
                        glidePreviewAddedSpace = false
                    } else if (separator) {
                        icCommit(liveIc, " ")
                        glidePreviewAddedSpace = true
                    } else {
                        glidePreviewAddedSpace = false
                    }
                    glidePreviewTapConsumed = removeTap
                    icSetComposing(liveIc, best)
                } finally {
                    liveIc.endBatchEdit()
                }
                glidePreviewText = best
            } else if (glidePreviewText != best) {
                icSetComposing(liveIc, best)
                glidePreviewText = best
            }
        }
    }

    override fun glideCanceled(tapLetter: String?) {
        glidePreviewJob?.cancel()
        glidePreviewJob = null
        val prev = glidePreviewText ?: return
        val addedSpace = glidePreviewAddedSpace
        val consumedTap = glidePreviewTapConsumed
        glidePreviewText = null
        glidePreviewAddedSpace = false
        glidePreviewTapConsumed = false
        val ic = currentInputConnection ?: return
        if (panelInput != null) return
        ic.beginBatchEdit()
        try {
            if (composing == prev) {
                icSetComposing(ic, "")
            }
            if (addedSpace) {
                icDeleteBefore(ic, 1)
            }
            if (consumedTap && !tapLetter.isNullOrEmpty()) {
                icSetComposing(ic, tapLetter)
            }
        } finally {
            ic.endBatchEdit()
        }
        schedulePredictions()
    }

    override fun commitGlide(path: List<Offset>, keys: Map<Char, Offset>, keyWidth: Float, tapLetter: String?, timesMs: List<Double>?) {
        glidePreviewJob?.cancel()
        glidePreviewJob = null
        noteTypingActivity()
        val hadPreview = glidePreviewText != null
        val previewShift = glidePreviewShift
        if (settings.clipboardHideOnType && kb.clipOffer != null) clearClipOffer()
        val lang = kb.language
        val predLang = predictionLang(lang)
        val panel = kb.panel
        val generation = inputGeneration
        val rev = editRevision
        val ic = if (panelInput != null) null else currentInputConnection ?: return
        val ahead = preparation
        preparation = null
        val editorWrite = ic?.let { PendingEditorWrite(generation, it) }
        fun current() = generation == inputGeneration && rev == editRevision && kb.language == lang &&
            panel == kb.panel && (panelInput == null) == (editorWrite != null) &&
            (editorWrite == null || (!flags.isPassword && resumeEditor(editorWrite) != null))

        glides.enqueue {
            if (!current()) return@enqueue
            val shift = if (hadPreview) previewShift else if (tapLetter != null) shiftBeforeKey else kb.shift
            // Мгновенный ввод уже вставил первую букву (или её уже заменил живой предпросмотр).
            val activePreview = glidePreviewText
            val left = if (activePreview != null) "" else composing.removeSuffix(tapLetter.orEmpty())
            val fallback = if (ic != null) left.ifEmpty { lastCommittedWord } else ""
            val cached = if (activePreview == null && left.isEmpty() && composing == tapLetter.orEmpty()) {
                composingContext ?: contextAtCursor
            } else null
            val stripLen = activePreview?.length ?: tapLetter?.length ?: 0
            val ctxObj = if (ic == null) null else cached ?: withContext(contextReader) {
                PredictionContext.read(activePreview ?: tapLetter.orEmpty(), fallback) { ic.getTextBeforeCursor(it, 0) }
            }
            val ctxBefore = if (settings.incognito || flags.isUri || !flags.suggestions) "" else ctxObj?.line.orEmpty()
            val prev = ctxObj?.lastWord.orEmpty().ifEmpty { fallback }
            val prev2 = ctxObj?.penultimateWord.orEmpty().ifEmpty { ctxObj?.previous2.orEmpty() }
            val words = withContext(Dispatchers.Default) {
                val lexicon = WordPredictorEngine.glideLexicon(predLang)
                val baseCtx = WordPredictorEngine.glideContext(predLang, prev, prev2)
                val neuralCtx = if (ctxBefore.isNotBlank()) NeuralLM.contextScorer(ctxBefore, predLang, cachedOnly = true) else null
                val combinedCtx: ((String) -> Float)? = when {
                    neuralCtx != null -> { w -> baseCtx(w) + neuralCtx(w) * 0.65f }
                    prev.isBlank() -> null
                    else -> baseCtx
                }
                HybridSwipeDecoder.decodeConcurrent(path, timesMs, keys, keyWidth, lexicon, predLang.id, ahead?.start, combinedCtx)
            }
            if (!current()) return@enqueue
            if (words.isEmpty()) {
                if (activePreview != null) {
                    // Предпросмотр уже вставил лучшее геометрическое слово — оставляем его и закрываем состояние
                    glidePreviewText = null
                    glidePreviewAddedSpace = false
                    glidePreviewTapConsumed = false
                    glideWord = true
                    if (kb.shift == ShiftState.SINGLE) kb.shift = ShiftState.OFF
                    return@enqueue
                }
                // слово не распозналось — остаётся буква, с которой начали, ничего не теряется
                HapticsEngine.tick(this@ComposeKeyboardService, inputView, settings)
                return@enqueue
            }
            insertGlideWords(words.map { w ->
                when (shift) {
                    ShiftState.CAPS_LOCK -> w.uppercase()
                    ShiftState.SINGLE -> w.replaceFirstChar { it.uppercase() }
                    ShiftState.OFF -> w
                }
            }, tapLetter, ctxObj)
        }
    }

    private fun insertGlideWords(words: List<String>, tapLetter: String?, context: PredictionContext?) {
        var best = words.first()
        if (!isIncognito && settings.typingStatsEnabled && !flags.isPassword && panelInput == null) {
            TypingSummaryStore.onTextTyped(best.length, wordCompleted = true)
        }
        if (ScriptHost.has("glide")) for (r in ScriptHost.emit("glide", mapOf("word" to best, "alternatives" to words))) {
            if (r == false) return
            if (r is String && r.isNotBlank()) best = r
        }
        panelInput?.let { t0 ->
            if (kb.panel == ActivePanel.TRANSLATE) {
                val c = translatorCursor()
                // буква, вставленная касанием в начале свайпа, была прямо перед курсором
                val remove = tapLetter != null && c >= tapLetter.length &&
                    t0.substring(c - tapLetter.length, c) == tapLetter
                val start = if (remove) c - tapLetter.length else c
                val before = t0.getOrNull(start - 1)
                val after = t0.getOrNull(c)
                val glue = if (before != null && !before.isWhitespace()) " " else ""
                val tail = if (after != null && isPanelWordChar(after)) " " else ""
                val insert = glue + best + tail
                kb.translatorCursor = start + insert.length
                panelInput = t0.substring(0, start) + insert + t0.substring(c)
                return
            }
            val t = if (tapLetter != null && t0.endsWith(tapLetter)) t0.dropLast(tapLetter.length) else t0
            panelInput = if (t.isEmpty() || t.endsWith(' ')) t + best else "$t $best"
            return
        }
        val ic = currentInputConnection ?: return
        val activePreview = glidePreviewText
        glidePreviewText = null
        glidePreviewAddedSpace = false
        glidePreviewTapConsumed = false
        if (activePreview != null && composing == activePreview) {
            // Живой предпросмотр уже отделил предыдущее слово и вставил пробел — просто подменяем на финальное слово
            if (best != activePreview) icSetComposing(ic, best)
        } else {
            // что стоит перед словом — читаем ДО правок: посреди своей же правки многие приложения отдают старый текст
            // (ещё с буквой, снятой ниже), и перед словом вставлялся второй пробел
            val removeTap = tapLetter != null && (
                (composing.isNotEmpty() && composing.endsWith(tapLetter)) ||
                    (composing.isEmpty() && (lastTypedChar?.toString() == tapLetter.takeLast(1) ||
                        runCatching { ic.getTextBeforeCursor(tapLetter.length, 0)?.toString() }.getOrNull() == tapLetter)))
            val keepComposing = if (removeTap && composing.isNotEmpty()) composing.dropLast(tapLetter!!.length) else composing
            // The generation, editor and revision have just been checked. The
            // snapshot ends immediately before the initial tap, including any space.
            val beforeWord: Char? = if (keepComposing.isNotEmpty()) ' '
            else if (removeTap && tapLetter == composing && context?.matchesComposition == true) {
                context.characterBeforeWord
            } else {
                val drop = if (removeTap) tapLetter!!.length else composing.length
                val t = runCatching { ic.getTextBeforeCursor(drop + 1, 0)?.toString() }.getOrNull().orEmpty()
                t.dropLast(min(drop, t.length)).lastOrNull()
            }
            val separator = beforeWord != null && !beforeWord.isWhitespace() && beforeWord !in "([{«\"'„“/@#"
            ic.beginBatchEdit()
            try {
                // setComposingText replaces the entire live composition. Avoid
                // an intermediate empty edit and its selection notification.
                if (removeTap && composing.isEmpty()) icDeleteBefore(ic, tapLetter!!.length)
                if (keepComposing.isNotEmpty()) {
                    learn(lastCommittedWord, keepComposing)
                    lastCommittedWord = keepComposing
                    icCommit(ic, "$keepComposing ")
                } else if (separator) {
                    icCommit(ic, " ")
                }
                icSetComposing(ic, best)
            } finally {
                ic.endBatchEdit()
            }
        }
        glideWord = true
        composingContext = null
        contextAtCursor = null
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        tokenHasSymbol = false
        if (kb.shift == ShiftState.SINGLE) kb.shift = ShiftState.OFF
        // остальные варианты — в подсказки; выбор подсказки заменит слово
        predictionJob?.cancel()
        typedCorrection = null
        kb.suggestions = listOf(
            SuggestionChipModel.EMPTY,
            SuggestionChipModel(best, best, isPrimary = true),
            SuggestionChipModel.EMPTY
        )
    }

    override fun switchKeyboard() {
        HapticsEngine.tick(this, inputView, settings)
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
    }

    // ------------------------------------------------------------------ плагины

    private class TextTarget(val text: String, val selection: Boolean, val beforeText: String, val afterText: String, val trailing: String)

    private fun takeTarget(ic: InputConnection, scope: String): TextTarget? {
        finishComposing(ic)
        val sel = ic.getSelectedText(0)?.toString().orEmpty()
        if (scope != "text" && scope != "word" && sel.isNotEmpty()) return TextTarget(sel, true, "", "", "")
        if (scope == "selection") return null
        if (scope == "text" || scope == "selection_or_text") {
            val b = ic.getTextBeforeCursor(20000, 0)?.toString().orEmpty()
            val a = ic.getTextAfterCursor(20000, 0)?.toString().orEmpty()
            return if (b.isEmpty() && a.isEmpty()) null else TextTarget(b + a, false, b, a, "")
        }
        val before = ic.getTextBeforeCursor(128, 0)?.toString().orEmpty()
        val m = Regex("(\\S+)(\\s*)$").find(before) ?: return null
        return TextTarget(m.groupValues[1], false, m.value, "", m.groupValues[2])
    }

    private fun targetStillValid(ic: InputConnection, t: TextTarget): Boolean = runCatching {
        if (t.selection) return ic.getSelectedText(0)?.toString() == t.text
        val b = ic.getTextBeforeCursor(t.beforeText.length, 0)?.toString().orEmpty()
        val a = if (t.afterText.isEmpty()) "" else ic.getTextAfterCursor(t.afterText.length, 0)?.toString().orEmpty()
        b == t.beforeText && a == t.afterText
    }.getOrDefault(false)

    private fun replaceTarget(ic: InputConnection, t: TextTarget, out: String) {
        ic.beginBatchEdit()
        if (t.selection) {
            ic.commitText(out, 1)
        } else {
            ic.deleteSurroundingText(t.beforeText.length, t.afterText.length)
            ic.commitText(out + t.trailing, 1)
        }
        ic.endBatchEdit()
        expectUnknown()
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        schedulePredictions()
    }

    private fun sendChord(ic: InputConnection, code: Int, meta: Int) {
        val t = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
    }

    private fun performUndo(ic: InputConnection) {
        if (aiBackup != null) {
            aiTool("undo")
            return
        }
        val d = deletedText
        if (d != null) {
            deletedText = null
            redoDeletedText = d
            ic.commitText(d, 1)
            expectUnknown()
            schedulePredictions()
            return
        }
        val u = undo
        if (u != null) {
            ic.beginBatchEdit()
            icDeleteBefore(ic, u.committedText.length)
            icSetComposing(ic, u.originalWord)
            ic.endBatchEdit()
            undo = null
            if (!settings.incognito) WordPredictorEngine.rejectCorrection(predictionLang(), u.originalWord)
            schedulePredictions()
            return
        }
        val ctrl = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        val snapBefore = runCatching { ic.getTextBeforeCursor(64, 0)?.toString() }.getOrNull()
        val snapAfter = runCatching { ic.getTextAfterCursor(64, 0)?.toString() }.getOrNull()
        sendChord(ic, KeyEvent.KEYCODE_Z, ctrl)
        expectUnknown()
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        schedulePredictions()
        // Если приложение проигнорировало Ctrl+Z, пробуем стандартное контекстное действие Android Undo
        val gen = inputGeneration
        serviceScope.launch {
            delay(60L)
            if (gen != inputGeneration) return@launch
            val c = currentInputConnection ?: return@launch
            val curBefore = runCatching { c.getTextBeforeCursor(64, 0)?.toString() }.getOrNull()
            val curAfter = runCatching { c.getTextAfterCursor(64, 0)?.toString() }.getOrNull()
            if (curBefore == snapBefore && curAfter == snapAfter) {
                runCatching { c.performContextMenuAction(android.R.id.undo) }
                expectUnknown()
                schedulePredictions()
            }
        }
    }

    private fun performRedo(ic: InputConnection) {
        val rd = redoDeletedText
        if (rd != null) {
            val b = runCatching { ic.getTextBeforeCursor(rd.length, 0)?.toString() }.getOrNull()
            redoDeletedText = null
            if (b == rd) {
                deletedText = rd
                icDeleteBefore(ic, rd.length)
                expectUnknown()
                schedulePredictions()
                return
            }
        }
        val ctrl = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        val snapBefore = runCatching { ic.getTextBeforeCursor(64, 0)?.toString() }.getOrNull()
        val snapAfter = runCatching { ic.getTextAfterCursor(64, 0)?.toString() }.getOrNull()
        sendChord(ic, KeyEvent.KEYCODE_Z, ctrl or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
        expectUnknown()
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        schedulePredictions()
        val gen = inputGeneration
        serviceScope.launch {
            delay(60L)
            if (gen != inputGeneration) return@launch
            val c = currentInputConnection ?: return@launch
            val curBefore = runCatching { c.getTextBeforeCursor(64, 0)?.toString() }.getOrNull()
            val curAfter = runCatching { c.getTextAfterCursor(64, 0)?.toString() }.getOrNull()
            if (curBefore == snapBefore && curAfter == snapAfter) {
                runCatching { c.performContextMenuAction(android.R.id.redo) }
                expectUnknown()
                schedulePredictions()
            }
        }
    }

    private fun pluginKey(ic: InputConnection, key: String) {
        if (key == "enter") return performEnter()
        if (key == "delete_word") return deleteWord()
        finishComposing(ic)
        when (key) {
            "tab" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB)
            "left" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
            "right" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
            "up" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP)
            "down" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN)
            "home" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_HOME)
            "end" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_END)
            "escape" -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ESCAPE)
            "select_all" -> ic.performContextMenuAction(android.R.id.selectAll)
            "copy" -> ic.performContextMenuAction(android.R.id.copy)
            "cut" -> ic.performContextMenuAction(android.R.id.cut)
            "paste" -> pasteFromEditorToolbar(ic)
            "undo" -> {
                performUndo(ic)
                return
            }
            "redo" -> {
                performRedo(ic)
                return
            }
        }
        expectUnknown()
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        lastCommittedWord = ""
        schedulePredictions()
    }

    override fun runPluginAction(pluginId: String, index: Int) {
        val plugin = PluginRepository.active.firstOrNull { it.id == pluginId } ?: return
        val a = plugin.actions.getOrNull(index) ?: return
        HapticsEngine.keyPress(this, inputView, settings, false)
        val ic = currentInputConnection ?: return
        val clip = firstTextClip()
        runCatching {
            when (a.type) {
                PluginActionType.INSERT -> {
                    val sel = ic.getSelectedText(0)?.toString().orEmpty()
                    commitText(PluginTemplates.expand(a.text, sel, clip))
                    kb.pluginStatus = "✓ ${tr(a.title)}"
                }
                PluginActionType.TRANSFORM -> {
                    val t = takeTarget(ic, a.scope)
                    if (t == null) {
                        kb.pluginStatus = tr("Нет текста для «{0}»", tr(a.title))
                    } else {
                        replaceTarget(ic, t, PluginTransforms.apply(a, t.text))
                        kb.pluginStatus = "✓ ${tr(a.title)}"
                    }
                }
                PluginActionType.KEY -> {
                    pluginKey(ic, a.key)
                    kb.pluginStatus = "✓ ${tr(a.title)}"
                }
                PluginActionType.HTTP -> {
                    val editorWrite = PendingEditorWrite(inputGeneration, ic)
                    val t = takeTarget(ic, a.scope)
                    kb.pluginStatus = "⏳ ${tr(a.title)}…"
                    serviceScope.launch {
                        val r = PluginHttp.run(a, t?.text.orEmpty(), clip)
                        val ic2 = resumeEditor(editorWrite) ?: return@launch
                        r.onSuccess { out ->
                            if (a.output == "replace" && t != null && targetStillValid(ic2, t)) replaceTarget(ic2, t, out)
                            else commitText(out)
                            kb.pluginStatus = "✓ ${tr(a.title)}"
                        }.onFailure { kb.pluginStatus = "✕ ${tr(a.title)}: ${it.message ?: tr("ошибка сети")}" }
                    }
                }
            }
        }.onFailure { kb.pluginStatus = "✕ ${tr(a.title)}: ${it.message ?: tr("ошибка")}" }
    }

    // ------------------------------------------------------------------ ScriptBridge: что могут скрипты модов

    override fun scriptCommit(text: String) = commitText(text)

    override fun scriptDelete(before: Int, after: Int) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.deleteSurroundingText(before, after)
        expectUnknown()
        undo = null
        autoSpace = false
        lastActionWasSpace = false
        schedulePredictions()
    }

    override fun scriptTextBefore(n: Int): String = currentInputConnection?.getTextBeforeCursor(n, 0)?.toString().orEmpty()

    override fun scriptTextAfter(n: Int): String = currentInputConnection?.getTextAfterCursor(n, 0)?.toString().orEmpty()

    override fun scriptSelected(): String = currentInputConnection?.getSelectedText(0)?.toString().orEmpty()

    override fun scriptSetSelection(start: Int, end: Int) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.setSelection(max(0, start), max(0, end))
        expectUnknown()
        schedulePredictions()
    }

    override fun scriptKey(name: String) {
        val ic = currentInputConnection ?: return
        when (name) {
            "space" -> typeSpace()
            "backspace", "delete" -> deleteBackward()
            "shift" -> toggleShift()
            "language", "globe" -> toggleLanguage()
            else -> pluginKey(ic, name)
        }
    }

    override fun scriptLanguage(): String = kb.language.id

    override fun scriptSetLanguage(id: String): Boolean {
        val lang = Languages.byId(id) ?: return false
        setLanguage(lang)
        return true
    }

    override fun scriptShift(): String = when (kb.shift) {
        ShiftState.OFF -> "off"
        ShiftState.SINGLE -> "single"
        ShiftState.CAPS_LOCK -> "caps"
    }

    override fun scriptSetShift(state: String) {
        kb.shift = when (state.lowercase()) {
            "single", "on" -> ShiftState.SINGLE
            "caps", "lock" -> ShiftState.CAPS_LOCK
            else -> ShiftState.OFF
        }
    }

    override fun scriptField(): Map<String, Any?> {
        val info = currentInputEditorInfo
        val type = info?.inputType ?: 0
        return mapOf(
            "package" to (info?.packageName ?: ""),
            "inputType" to type,
            "password" to flags.isPassword,
            "multiLine" to ((type and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0),
            "action" to when (kb.enterAction) {
                EditorInfo.IME_ACTION_SEARCH -> "search"
                EditorInfo.IME_ACTION_SEND -> "send"
                EditorInfo.IME_ACTION_GO -> "go"
                EditorInfo.IME_ACTION_DONE -> "done"
                EditorInfo.IME_ACTION_NEXT -> "next"
                else -> "enter"
            },
            "hint" to (info?.hintText?.toString() ?: "")
        )
    }

    override fun scriptOpenPanel(id: String) {
        if (id.startsWith("plugin:")) {
            // "plugin:<id плагина>/<id панели>" — сразу нужная вкладка
            val spec = id.removePrefix("plugin:")
            kb.pluginTab = if ('/' in spec) "${spec.substringBefore('/')}#p:${spec.substringAfter('/')}" else "$spec#a"
            if (kb.panel != ActivePanel.PLUGINS) togglePanel(ActivePanel.PLUGINS)
            return
        }
        val panel = when (id.lowercase()) {
            "emoji" -> ActivePanel.EMOJI
            "clipboard" -> ActivePanel.CLIPBOARD
            "translate", "translator" -> ActivePanel.TRANSLATE
            "gif" -> ActivePanel.GIF
            "voice" -> ActivePanel.VOICE
            "plugins" -> ActivePanel.PLUGINS
            else -> ActivePanel.KEYBOARD
        }
        if (panel == ActivePanel.KEYBOARD) {
            if (voice.listening || kb.panel == ActivePanel.VOICE || whisperRecorder.isRecording) stopAllVoice()
            kb.panel = ActivePanel.KEYBOARD
            kb.toolbarOpen = false
        } else if (kb.panel != panel) togglePanel(panel)
    }

    override fun scriptStatus(text: String) {
        kb.pluginStatus = text
    }

    override fun scriptVibrate(ms: Int) {
        HapticsEngine.vibrateMs(this, ms)
    }

    override fun scriptClipboard(): List<String> = (kb.pinnedClips + kb.clipboard).distinct().filter { !ClipImages.isImage(it) }

    override fun scriptCopy(text: String) {
        runCatching { clipboardManager?.setPrimaryClip(android.content.ClipData.newPlainText("plugin", text)) }
    }

    /** Подсказки, которые мод показал со своим обработчиком выбора, и сама эта строка подсказок. */
    private var scriptPick: ((String, Int) -> Unit)? = null
    private var scriptPickRow: List<SuggestionChipModel>? = null

    override fun scriptSuggestions(words: List<String>, pick: ((String, Int) -> Unit)?) {
        val w = words.filter { it.isNotBlank() }
        val row = listOf(
            w.getOrNull(1)?.let { SuggestionChipModel(it, it, isKeepExact = true) } ?: SuggestionChipModel.EMPTY,
            w.getOrNull(0)?.let { SuggestionChipModel(it, it, isPrimary = true, isKeepExact = true) } ?: SuggestionChipModel.EMPTY.copy(isPrimary = true),
            w.getOrNull(2)?.let { SuggestionChipModel(it, it, isKeepExact = true) } ?: SuggestionChipModel.EMPTY
        )
        kb.suggestions = row
        scriptPick = pick
        scriptPickRow = if (pick != null) row else null
    }

    override fun scriptHide() = requestHideSelf(0)

    /** Своё «набираемое» слово мода (подчёркнутое, как у обычного набора): так моды делают свои способы ввода. */
    override fun scriptSetComposing(text: String) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.setComposingText(text, 1)
        expectUnknown()
    }

    override fun scriptFinishComposing() {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.finishComposingText()
        expectUnknown()
        schedulePredictions()
    }

    override fun scriptCursor(): List<Int> {
        val ic = currentInputConnection ?: return emptyList()
        val et = runCatching { ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) }.getOrNull() ?: return emptyList()
        return listOf(et.startOffset + et.selectionStart, et.startOffset + et.selectionEnd)
    }

    override fun scriptAllText(): String {
        val ic = currentInputConnection ?: return ""
        val et = runCatching {
            ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest().apply { hintMaxChars = 100_000 }, 0)
        }.getOrNull()
        et?.text?.let { return it.toString() }
        return scriptTextBefore(50_000) + scriptSelected() + scriptTextAfter(50_000)
    }

    override fun scriptReplaceSelection(text: String) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.commitText(text, 1)
        expectUnknown()
        schedulePredictions()
    }

    override fun scriptReplaceAll(text: String) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        ic.beginBatchEdit()
        ic.performContextMenuAction(android.R.id.selectAll)
        ic.commitText(text, 1)
        ic.endBatchEdit()
        expectUnknown()
        schedulePredictions()
    }

    /** Настоящее нажатие клавиши (с Ctrl, Alt, Shift, Meta): Ctrl+Z, Ctrl+B, F5, стрелки — что поймёт приложение. */
    override fun scriptSendKey(code: Int, meta: Int) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
        expectUnknown()
    }

    override fun scriptEditorAction(name: String) {
        val ic = currentInputConnection ?: return
        finishComposing(ic)
        val action = when (name.lowercase()) {
            "search" -> EditorInfo.IME_ACTION_SEARCH
            "send" -> EditorInfo.IME_ACTION_SEND
            "go" -> EditorInfo.IME_ACTION_GO
            "next" -> EditorInfo.IME_ACTION_NEXT
            "previous" -> EditorInfo.IME_ACTION_PREVIOUS
            else -> EditorInfo.IME_ACTION_DONE
        }
        ic.performEditorAction(action)
    }

    /** Картинка от мода — как картинка из буфера: файлом в папке буфера и через commitContent. */
    override fun scriptCommitImage(bytes: ByteArray, mime: String): Boolean {
        val info = currentInputEditorInfo ?: return false
        val ic = currentInputConnection ?: return false
        if (EditorInfoCompat.getContentMimeTypes(info).none { ClipDescription.compareMimeTypes(mime, it) }) return false
        return runCatching {
            val dir = java.io.File(filesDir, "clips").apply { mkdirs() }
            dir.listFiles { f -> f.name.startsWith("mod_") && System.currentTimeMillis() - f.lastModified() > 3_600_000L }?.forEach { it.delete() }
            val ext = mime.substringAfter('/').substringBefore('+').ifEmpty { "png" }
            val f = java.io.File(dir, "mod_${System.currentTimeMillis()}.$ext")
            f.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
            val content = InputContentInfoCompat(uri, ClipDescription("image", arrayOf(mime)), null)
            InputConnectionCompat.commitContent(ic, info, content, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
        }.getOrDefault(false)
    }

    /** Куда вернуться, когда поле ввода мода закроется: на панель мода или к клавиатуре. */
    private var promptBack = ActivePanel.KEYBOARD

    /** Поле ввода мода: клавиатура печатает в него, пока оно открыто. */
    override fun scriptPrompt(open: Boolean) {
        if (open) {
            if (voice.listening || kb.panel == ActivePanel.VOICE || whisperRecorder.isRecording) stopAllVoice()
            if (kb.panel != ActivePanel.SCRIPT_INPUT) promptBack = kb.panel
            kb.symbolsPage = 0
            kb.panel = ActivePanel.SCRIPT_INPUT
            kb.toolbarOpen = false
            schedulePredictions()
        } else if (kb.panel == ActivePanel.SCRIPT_INPUT) {
            kb.panel = promptBack
        }
    }

    override fun scriptPromptDone(submit: Boolean) {
        // обработчик мог сразу открыть следующее поле (диалог в несколько шагов) — тогда остаёмся в нём
        val reopened = if (submit) ScriptHost.promptSubmit() else ScriptHost.promptClosed()
        if (!reopened && kb.panel == ActivePanel.SCRIPT_INPUT) kb.panel = promptBack
    }

    override fun commitGif(gif: TenorGifResult) {
        HapticsEngine.keyPress(this, inputView, settings, false)
        if (!settings.incognito) GifRecents.record(this, gif)
        val info = currentInputEditorInfo ?: return
        val ic = currentInputConnection ?: return
        val supports = EditorInfoCompat.getContentMimeTypes(info).any {
            ClipDescription.compareMimeTypes(it, "image/gif") || ClipDescription.compareMimeTypes(it, "image/*")
        }
        if (!supports) {
            commitText("${gif.fullGifUrl} ")
            Toast.makeText(this, tr("Поле не принимает GIF — вставлена ссылка"), Toast.LENGTH_SHORT).show()
            return
        }
        val editorWrite = PendingEditorWrite(inputGeneration, ic)
        serviceScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(cacheDir, "gifs").apply { mkdirs() }
                    val file = File(dir, "gif_${gif.id}.gif")
                    if (!file.exists() || file.length() == 0L) {
                        URL(gif.fullGifUrl).openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
                    }
                    val uri = FileProvider.getUriForFile(this@ComposeKeyboardService, "$packageName.fileprovider", file)
                    val content = InputContentInfoCompat(uri, ClipDescription(gif.title, arrayOf("image/gif")), Uri.parse(gif.fullGifUrl))
                    uri to content
                }.getOrNull()
            }
            val editor = resumeEditor(editorWrite) ?: return@launch
            val committed = ok != null && InputConnectionCompat.commitContent(
                editor, info, ok.second, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null
            )
            if (!committed) commitText("${gif.fullGifUrl} ")
        }
    }
}

/**
 * Невидимая поверхность в 1 px под окном клавиатуры. Когда клавиатура размывает приложение и при этом всё время
 * перерисовывается (анимированные моды), система (замечено на Android 17, Pixel) «запекает» картинку приложения
 * вместе с размытием в кэш и при вводе на кадр показывает этот старый кэш: набранный текст исчезает и появляется.
 * Так система делает, только если между приложением и размывающим окном нет других слоёв — этот слой и есть
 * «другой»: кэш строится обычным образом, без размытия, и мигание пропадает.
 */
private class BlurGuard(context: Context) : android.view.SurfaceView(context), android.view.SurfaceHolder.Callback {
    init {
        holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        holder.addCallback(this)
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun paint(h: android.view.SurfaceHolder) {
        val c = runCatching { h.lockCanvas() }.getOrNull() ?: return
        try {
            // почти прозрачный пиксель: слой с пустым буфером система может не учитывать
            c.drawColor(AndroidColor.argb(1, 0, 0, 0), android.graphics.PorterDuff.Mode.SRC)
        } finally {
            runCatching { h.unlockCanvasAndPost(c) }
        }
    }

    override fun surfaceCreated(holder: android.view.SurfaceHolder) = paint(holder)
    override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) = paint(holder)
    override fun surfaceDestroyed(holder: android.view.SurfaceHolder) = Unit
}
