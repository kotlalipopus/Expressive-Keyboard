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
// 2. НАСТРОЙКИ (ОДИН СЛУШАТЕЛЬ НА ВЕСЬ ПРОЦЕСС)
// ============================================================================

enum class HapticMode(val id: String, val title: String) {
    SYSTEM("SYSTEM", "Системный отклик"),
    CLICK("CLICK", "Клик"),
    TICK("TICK", "Тик"),
    HEAVY("HEAVY", "Сильный"),
    CUSTOM("CUSTOM", "Свой");

    companion object {
        fun fromId(id: String): HapticMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

internal val BOTTOM_OFFSET_RANGE = -48f..64f
internal const val BOTTOM_OFFSET_BASE_GAP_DP = 8f
private const val DEFAULT_BOTTOM_OFFSET_DP = -8f

@Immutable
data class KeyboardSettings(
    val themeMode: String = "SYSTEM",
    val keyHeightDp: Float = 54f,
    val headerHeightDp: Float = 48f,                // толщина верхней панели
    val cornerRadiusDp: Float = 16f,
    val cornerRadiusUser: Boolean = false,
    /** Своё скругление отдельных клавиш (dp); отрицательное — как у остальных клавиш. */
    val cornerSpaceDp: Float = -1f,
    val cornerBackspaceDp: Float = -1f,
    val cornerShiftDp: Float = -1f,
    val cornerEnterDp: Float = -1f,
    val keySpacingDp: Float = 5f,
    val rowSpacingDp: Float = 8f,
    val bottomOffsetDp: Float = DEFAULT_BOTTOM_OFFSET_DP,
    val shapePreset: String = ExpressiveShapePreset.COOKIE_12.id,
    val waveCount: Int = 12,
    val waveAmplitudePercent: Float = 6f,
    val showNumberRow: Boolean = false,
    val showKeyBorders: Boolean = false,
    val keyPreview: Boolean = true,
    val autoCapitalize: Boolean = true,
    val autoCorrect: Boolean = true,
    val doubleSpacePeriod: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val hapticMode: String = HapticMode.SYSTEM.id,
    val vibrationMs: Float = 16f,
    val vibrationAmplitude: Float = 135f,
    val vibrateOnRelease: Boolean = false,
    val strongSpecialKeys: Boolean = true,
    val soundEnabled: Boolean = false,
    val longPressMs: Float = 320f,
    val enterHoldSend: Boolean = true,
    val enterHoldMs: Float = 550f,
    val flickSensitivity: Float = 0.5f,
    val fontStyle: String = "ROUNDED",
    val fontStyleExplicit: Boolean = fontStyle != "ROUNDED",
    val fontStyleUser: Boolean = false,
    val customFontName: String = "",
    val customFontVersion: Long = 0L,
    val applyFontToApp: Boolean = true,
    // --- цвета ---
    val colorSource: String = "DYNAMIC",          // DYNAMIC (обои) | SEED (свой цвет)
    val seedColor: Int = 0xFF6750A4.toInt(),
    val colorBackground: Int = 0,                 // 0 = авто
    val colorKey: Int = 0,
    val colorKeyText: Int = 0,
    val colorFunc: Int = 0,
    val colorFuncText: Int = 0,
    val colorAccent: Int = 0,
    val colorAccentText: Int = 0,
    val keyOpacity: Float = 1f,
    /**
     * Подложка (плашка) под клавишами. Выключено — остаются только буквы и значки, фон видно насквозь:
     * так не видно прямоугольников и при размытии под клавиатурой.
     */
    val keyBackground: Boolean = true,
    /** Прозрачность фона клавиатуры: 0 — обычный фон, 1 — фона нет, видно только клавиши. */
    val bgTransparency: Float = 0f,
    // --- фон ---
    val bgImageVersion: Long = 0L,
    val bgIsVideo: Boolean = false,
    val bgDim: Float = 0.35f,
    val photoFrame: PhotoFrame = PhotoFrame(),
    val bgBlurDp: Float = 0f,
    val staticPhotoBlur: Boolean = false,
    val dynamicShadows: Boolean = false,
    // --- клавиши ---
    val keyLabelScale: Float = 1f,
    val fontWeight: Int = 700,
    val showHints: Boolean = true,
    val sidePaddingDp: Float = 6f,
    val oneHanded: String = "OFF",                // OFF | LEFT | RIGHT
    val oneHandedWidth: Float = 0.7f,
    /** Плавающая клавиатура: небольшое окно, которое можно перетащить в любое место экрана. */
    val floating: Boolean = false,
    /** Ширина плавающей клавиатуры — доля ширины экрана. */
    val floatWidth: Float = 0.8f,
    val floatKeyHeightDp: Float = 46f,
    /** Где стоит плавающая клавиатура: доли свободного места по горизонтали и снизу вверх. */
    val floatX: Float = 0.5f,
    val floatY: Float = 0.15f,
    /** Ширина клавиш (доля экрана, по центру) — для планшетов и широких экранов; 1 — во всю ширину. */
    val keyboardWidth: Float = 1f,
    /** Верхняя панель над клавиатурой: подсказки, микрофон и кнопка меню. */
    val showHeader: Boolean = true,
    /** Скруглять верхние углы клавиатуры даже при выключенной верхней панели. */
    val roundTopWithoutHeader: Boolean = true,
    /** Поля чисел и телефонов получают цифровую клавиатуру 4×4, как у системной. */
    val numberPad: Boolean = true,
    /** «Жидкое стекло» на любой теме: клавиши-линзы с объёмными бликами (Android 13+). */
    val liquidGlass: Boolean = false,
    /** Стеклянные клавиши при нажатии сливаются с соседними, как капли (Android 13+). */
    val glassMerge: Boolean = false,
    /** Бирманский: ေ и ြ набираются перед согласной, как на экране, а в поле попадают в порядке Unicode. */
    val myanmarVisual: Boolean = true,
    /** Сингальский: ෙ набирается перед согласной, как на машинке Wijesekara. */
    val sinhalaVisual: Boolean = true,
    val showSuggestions: Boolean = true,
    val emojiSuggestions: Boolean = true,
    val idleAiSuggestion: Boolean = false,
    val idleAiDelaySec: Float = 5f,
    val inlineCalculator: Boolean = true,
    val showMicButton: Boolean = true,
    /** Что делает правая кнопка верхней панели: VOICE (микрофон), EMOJI, CLIPBOARD, TRANSLATE, GIF, UNDO, HIDE. */
    val micAction: String = "VOICE",
    /** Окно удержания: SHAPE — волнистые фигуры, CIRCLE, BOX — скруглённые квадраты, PANEL — одна панель со всеми символами. */
    val popupStyle: String = "SHAPE",
    /** Свои символы при удержании (JSON: клавиша → символы), см. UserVariants. */
    val keyVariants: String = "",
    /** Пока есть подсказки слов, кнопки меню и микрофона прячутся — подсказкам вся ширина. */
    val suggestionsFullWidth: Boolean = false,
    val showEmojiKey: Boolean = true,
    val showGlobeKey: Boolean = true,
    val langKeyMode: String = "KEY",              // KEY | NUM | EMOJI | OFF
    val pressAnimation: Float = 1f,               // 0 = без анимации нажатия
    val panelAnimations: Boolean = true,
    val animOpen: String = "NONE",
    val openAnimation: Boolean = animOpen != "NONE",
    /** Когда работает энергосбережение: SYSTEM — вместе с системой, ALWAYS — всегда, NEVER — никогда. */
    val ecoWhen: String = "SYSTEM",
    /** Что выключает энергосбережение. */
    val ecoPress: Boolean = true,
    val ecoPanels: Boolean = true,
    val ecoBlur: Boolean = true,
    val ecoTrail: Boolean = true,
    val ecoPreview: Boolean = false,
    val ecoHaptics: Boolean = false,
    val ecoSound: Boolean = false,
    val ecoSuggestions: Boolean = false,
    /** Анимация нажатия: THEME — из темы, id готовой или своей (Animations.kt). */
    val animPress: String = "THEME",
    /** Скорость всех анимаций клавиатуры. */
    val pressAnimSpeed: Float = 1f,
    val panelAnimSpeed: Float = 1f,
    /** Появление подсказки над клавишей: POP | ZOOM | SLIDE | FADE | NONE */
    val animPopup: String = "POP",
    /** Переход между панелями: SCALE | SLIDE | FADE | NONE */
    val animPanel: String = "WAVE",
    /** Свои анимации нажатия (JSON-массив). */
    val customAnims: String = "",
    // --- ввод ---
    val spaceSwipe: String = "CURSOR",            // CURSOR | LANGUAGE | OFF
    val spaceSwipeVertical: String = "OFF",
    val spaceCursorSelect: Boolean = false,
    val spaceCursorAllDirections: Boolean = false,
    val holdCCopy: Boolean = false,
    val holdVPaste: Boolean = false,
    val holdXCut: Boolean = false,
    val holdASelectAll: Boolean = false,
    val holdZUndo: Boolean = false,
    val holdYRedo: Boolean = false,
    val customShortcuts: String = "",
    val spaceCursorSpeed: Float = 1f,
    val spaceVerticalSpeed: Float = 1f,
    /** Удержание кнопки языка: LANGUAGES | SYSTEM | EMOJI | CLIPBOARD | VOICE | SETTINGS | ONE_HANDED | OFF */
    val globeLongPress: String = "LANGUAGES",
    /** Панель редактирования над клавиатурой: курсор, выделение, копировать/вставить. */
    val editBar: Boolean = false,
    /** Удержание кнопки панели функций: PIN — закрепить панель над подсказками | EDIT_BAR — панель редактирования. */
    val toolsLongPress: String = "PIN",
    /** Размытие приложения под клавиатурой: THEME — как в оформлении | ON | OFF. По умолчанию выключено: оно греет телефон. */
    val windowBlur: String = "THEME",
    /** Сила размытия, dp. */
    val windowBlurDp: Float = 32f,
    val swipeDownHide: Boolean = true,            // свайп вниз по строке подсказок закрывает клавиатуру
    val enterWidth: Float = 1f,                   // множитель ширины клавиши ввода
    val numberRowScale: Float = 0.78f,            // высота ряда цифр относительно ряда букв
    val backspaceSwipe: Boolean = true,           // свайп влево по ⌫ удаляет слово
    val fastBackspaceRepeat: Boolean = true,      // ускорение удаления при долгом удержании ⌫
    val clipboardHistory: Boolean = true,
    val clipboardSize: Int = 50,
    /** Сколько хранить записи буфера: 1H | 1D | 7D | 30D | FOREVER. */
    val clipboardKeep: String = "FOREVER",
    val clipboardOfferPosition: String = "ABOVE",
    val clipboardSpaceAfterPaste: Boolean = true,
    val clipboardCompactOffer: String = "OFF",
    val clipboardPinnedTop: Boolean = true,
    val clipboardHideOnType: Boolean = false,
    val clipboardQuickPaste: Boolean = false,
    /** Масштаб плиток буфера обмена: 0.70..1.25. */
    val clipboardScale: Float = 1f,
    val classicSettingsUi: Boolean = false,
    val showKeyboardPreview: Boolean = false,
    /** Новые скриншоты сами попадают в буфер (нужен доступ к фото). */
    val clipScreenshots: Boolean = true,
    /** Пользователь закрыл подсказку про доступ к фото в буфере — больше не показываем. */
    val clipScreenshotsBannerDismissed: Boolean = false,
    val soundVolume: Float = 0.6f,
    val giphyKey: String = "",
    /** Свой ключ KLIPY (бесплатный, замена Tenor). */
    val klipyKey: String = "",
    /** Кто исправляет текст кнопкой ✨: AUTO | CLOUD | NANO | GEMINI | CLAUDE | OPENAI | GROQ | OPENROUTER | LANGUAGETOOL. */
    val aiProvider: String = "AUTO",
    /** Пользовательский URL общего Cloudflare Worker (пусто — адрес по умолчанию). */
    val cloudWorkerUrl: String = "",
    /** Опциональный голосовой ввод через Groq Whisper (whisper-large-v3-turbo). */
    val whisperVoice: Boolean = false,
    /** Язык голосового ввода: AUTO (как текущая раскладка) или id языка (ru, en, uk, de, ...). */
    val voiceLanguage: String = "AUTO",
    /** Стиль маскота Кумо: CLASSIC_BLUE | THEME_ADAPTIVE. */
    val kumoStyle: String = "CLASSIC_BLUE",
    /** Показывать плавающего перетаскиваемого Кумо поверх настроек. */
    val kumoVisible: Boolean = true,
    /** Предпочитаемая Pro-модель ИИ для поддержавших: auto | qwen/qwen4-35b-a3b | google/gemma-4-26b-a4b-it | openai/gpt-oss-120b. */
    val proAiModel: String = "auto",
    /** Ключи ИИ-сервисов (секреты: не попадают в экспорт настроек). */
    val anthropicKey: String = "",
    val geminiKey: String = "",
    val openaiKey: String = "",
    val groqKey: String = "",
    val openrouterKey: String = "",
    /** Свои модели ИИ (пусто — по умолчанию). */
    val geminiModel: String = "",
    val claudeModel: String = "",
    val openaiModel: String = "",
    val groqModel: String = "",
    val openrouterModel: String = "",
    /** Свои ИИ-сервисы (хранятся зашифрованными вместе с ключами, в экспорт не попадают). */
    val aiCustom: List<CustomAi> = emptyList(),
    // --- скорость и жесты ---
    val instantInput: Boolean = true,             // буква появляется в момент касания, а не при отпускании
    val glideTyping: Boolean = true,              // печать, не отрывая пальца
    val glideTrail: Boolean = true,
    val glideLanguage: String = "AUTO",           // язык автодополнения и свайпа: AUTO | hinglish | id языка
    val swipeUpHint: Boolean = true,              // свайп вверх по клавише вводит символ-подсказку
    val spaceLongPress: Boolean = true,           // удержание пробела включено
    /** Удержание пробела: PICKER | AI_FIX | VOICE | EMOJI | CLIPBOARD | TOOLBAR | SETTINGS | OFF */
    val spaceLongAction: String = "PICKER",
    /** Свой звук нажатия: версия файла (0 — системный звук). */
    val customSoundVersion: Long = 0L,
    /** Звук нажатия: SYSTEM | SOFT | BUBBLE | WOOD | MECHANICAL | GLASS | CUSTOM (см. KeySoundStyle). */
    val soundStyle: String = "SYSTEM",
    /** Свои звуки для отдельных клавиш/групп: JSON { "space": "WOOD", "enter": "file:...", "key:а": "GLASS" }. */
    val keySounds: String = "",
    val autoPair: Boolean = false,                // ( → () и курсор внутрь
    val incognito: Boolean = false,               // не учить слова и не запоминать буфер
    val autoIncognitoPrivate: Boolean = true,     // авто-инкогнито в приватных вкладках (Chrome, браузеры)
    val incognitoApps: String = "com.openai.chatgpt,com.anthropic.claude,ai.perplexity.app.android,org.mozilla.focus,com.duckduckgo.mobile.android,org.torproject.torbrowser",
    val oneTapOtp: Boolean = true,
    val userSnippets: String = "",
    val typingStatsEnabled: Boolean = true,
    // --- оформление из плагина ---
    val skinPlugin: String = "",
    /** Настройки тем: JSON { "id темы": { "id настройки": значение } }. */
    val skinOptions: String = "",
    // --- языки и подсказки ---
    val languages: String = "ru,en",              // включённые языки по порядку
    val autoCorrectStrength: String = "NORMAL",   // SAFE — только уверенные исправления | NORMAL — как Gboard
    val dictAutoDownload: Boolean = true,         // скачивать словарь языка при включении
    val punctuationKeys: Boolean = true,          // «,» и «.» по бокам пробела, как в Gboard
    val spaceLeftKey: String = "",                // своя клавиша слева от пробела на буквах: "" — нет
    val spaceRightKey: String = "",               // …и справа
    val systemSpellcheck: Boolean = true,         // спрашивать системную проверку правописания (Gboard, Samsung)
    val smartPunctuation: Boolean = true,         // «слово ,» → «слово,»
    /** Пробел сам ставится после запятой, «!», «?», «;» и «:» за словом. */
    val autoSpacePunct: Boolean = true,
    /** Два дефиса подряд превращаются в длинное тире: «--» → «—». */
    val dashMerge: Boolean = true,
    /** Исправлять и там, где приложение просит клавиатуру не исправлять (кроме паролей, почты и адресов). */
    val correctEverywhere: Boolean = true,
    /** Динамические зоны клавиш, как на iPhone: у границы клавиш срабатывает буква, вероятнее подходящая к слову. */
    val dynamicZones: Boolean = true,
    /** Голосовой ввод чистится ИИ (без «э-э», повторов и оговорок), если задан ключ ИИ. */
    val aiVoiceCleanup: Boolean = true,
    /** Кнопка панели функций в строке подсказок. Без неё и без подсказок панель функций видна всегда. */
    val toolsButton: Boolean = true,
    /** Панель функций закреплена отдельной строкой над подсказками (удержание кнопки панели функций). */
    val pinnedTools: Boolean = false,
    /** Что по удержанию буквы: VARIANTS — варианты буквы и символы (как раньше), SYMBOLS — символ с того же места на «?123», как в Gboard. */
    val holdMode: String = "VARIANTS",
    /** В альбомной ориентации клавиатура делится на две половины — по умолчанию выключено. */
    val landscapeSplit: Boolean = false,
    /** Размер клавиатуры в альбомной: 1 — как подобрано под экран. */
    val landscapeScale: Float = 1f,
    /** Свои раскладки языков: JSON { "код языка": [["клавиша", …], …] }. */
    val langLayouts: String = "",
    val translateTarget: String = "en",
    // --- панель инструментов ---
    val toolbarOrder: String = "",
    val toolbarHidden: String = "",
    /** Свои места клавиш: JSON «раскладка → порядок символьных клавиш». */
    val userLayouts: String = "",
    // --- эмодзи ---
    val emojiFontVersion: Long = 0L,
    /** SYSTEM, CUSTOM (свой шрифт) или встроенный набор: twemoji, noto, blob, openmoji. */
    val emojiStyle: String = "SYSTEM",
    val emojiHorizontal: Boolean = false,
    val emojiSizeDp: Float = 32f,
    /** Отступ между эмодзи в сетке (dp): меньше — больше эмодзи на экране. */
    val emojiSpacingDp: Float = 2f,
    /** После вставки эмодзи клавиатура сразу возвращается к буквам, как в Gboard. */
    val emojiReturnToKeyboard: Boolean = false,
    /** После пробела или апострофа на странице «?123» / «=\<» автоматически возвращаться к буквам. */
    val symbolsReturnToKeyboard: Boolean = false,
    /** После вставки символа из другого меню (плагины, символы кода) автоматически возвращаться к обычной клавиатуре. */
    val symbolMenuReturnToKeyboard: Boolean = false,
    // --- интерфейс ---
    val appLanguage: String = "SYSTEM",           // SYSTEM | ru | en
    val designStyle: String = "EXPRESSIVE",
    /** Сколько выразительных форм: FULL, ACCENTS или NONE (см. ShapeAmount). */
    val shapeAmount: String = ShapeAmount.FULL,
    /** Не хранится: клавиатура в альбомной ориентации — ниже клавиши и шапка. */
    val landscape: Boolean = false
) {
    val incognitoAppSet: Set<String>
        get() = incognitoApps.split(',', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    val toolbarOrderList: List<String> get() = toolbarOrder.split(',').filter { it.isNotBlank() }
    val toolbarHiddenSet: Set<String> get() = toolbarHidden.split(',').filter { it.isNotBlank() }.toSet()
    val userLayoutMap: Map<String, List<String>> by lazy { UserLayouts.parse(userLayouts) }

    val hasBackgroundImage: Boolean get() = bgImageVersion != 0L
    val hasBackgroundVideo: Boolean get() = hasBackgroundImage && bgIsVideo

    /**
     * Акцент, который выбрал сам пользователь: «Акцент» в цветах или «Свой цвет» палитры.
     * В него перекрашивается любая тема; 0 — пользователь ничего не выбирал, у темы свои цвета.
     */
    val userAccent: Int get() = when {
        colorAccent != 0 -> colorAccent
        colorSource == "SEED" -> seedColor
        else -> 0
    }

    /** Раздельная клавиатура активна в альбомной ориентации или на широком разложенном экране (>= 600 dp). */
    fun isSplitActive(configuration: android.content.res.Configuration, numberPad: Boolean = false): Boolean =
        landscapeSplit && !floating && !numberPad && oneHanded == "OFF" && (
            landscape ||
                configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
                configuration.screenWidthDp >= 600
            )

    /** В альбомной ориентации клавиатура занимает не больше ~55% высоты экрана. */
    fun forLandscape(screenHeightDp: Int): KeyboardSettings {
        val rows = if (showNumberRow) 4f + numberRowScale else 4f
        val row = min(rowSpacingDp, 5f)
        val bottom = min(bottomOffsetDp, 2f)
        val budget = screenHeightDp * 0.55f - 40f - 16f - bottom - row * (rows - 1f)
        return copy(
            keyHeightDp = ((budget / rows).coerceIn(30f, keyHeightDp) * landscapeScale)
                .coerceIn(24f, max(30f, (screenHeightDp * 0.85f - 56f - bottom - row * (rows - 1f)) / rows)),
            rowSpacingDp = row, bottomOffsetDp = bottom, landscape = true
        )
    }

    /** Настройки для клавиатуры с учётом энергосбережения; экран настроек показывает исходные значения. */
    fun forPower(systemSaver: Boolean): KeyboardSettings {
        val on = when (ecoWhen) {
            "ALWAYS" -> true
            "NEVER" -> false
            else -> systemSaver
        }
        if (!on) return this
        return copy(
            pressAnimation = if (ecoPress) 0f else pressAnimation,
            panelAnimations = panelAnimations && !ecoPanels,
            animOpen = if (ecoPanels) "NONE" else animOpen,
            openAnimation = openAnimation && !ecoPanels,
            windowBlur = if (ecoBlur) "OFF" else windowBlur,
            liquidGlass = liquidGlass && !ecoBlur,
            glassMerge = glassMerge && !ecoBlur,
            glideTrail = glideTrail && !ecoTrail,
            keyPreview = keyPreview && !ecoPreview,
            hapticsEnabled = hapticsEnabled && !ecoHaptics,
            soundEnabled = soundEnabled && !ecoSound,
            showSuggestions = showSuggestions && !ecoSuggestions
        )
    }

    /** Ключи API не попадают ни в логи, ни в отчёты об ошибках. */
    override fun toString(): String {
        fun mask(k: String) = if (k.isEmpty()) "" else "•••" + k.takeLast(3)
        return "KeyboardSettings(theme=$themeMode, skin=$skinPlugin, languages=$languages, ai=$aiProvider, " +
            "anthropicKey=${mask(anthropicKey)}, geminiKey=${mask(geminiKey)}, openaiKey=${mask(openaiKey)}, groqKey=${mask(groqKey)}, openrouterKey=${mask(openrouterKey)}, " +
            "giphyKey=${mask(giphyKey)}, klipyKey=${mask(klipyKey)})"
    }

    fun accentSpec(): WavySpec {
        val p = ExpressiveShapePreset.fromId(shapePreset)
        // у готовых форм и круга волн нет — не плодим отдельные кэшированные пути для каждого значения ползунков
        if (!p.tunable) return WavySpec.of(p)
        return WavySpec(p.profile, waveCount, waveAmplitudePercent / 100f, p)
    }
}

object KeyboardPrefs {
    const val PREFS_NAME = "expressive_keyboard_v7_prefs"
    const val CUSTOM_FONT_FILENAME = "custom_keyboard_font.ttf"

    private val state = mutableStateOf(KeyboardSettings())
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun ensureInit(context: Context) {
        if (listener != null) return
        val sp = prefs(context)
        SecretBox.migrate(sp)
        if (!sp.contains("float_key_height_dp") && sp.contains("key_height_dp")) {
            val previousHeight = runCatching { sp.getFloat("key_height_dp", 54f) }.getOrDefault(54f)
            sp.edit().putFloat("float_key_height_dp", (previousHeight * 0.86f).coerceIn(28f, 88f)).apply()
        }
        state.value = read(sp)
        I18n.apply(state.value.appLanguage)
        val l = SharedPreferences.OnSharedPreferenceChangeListener { p, _ ->
            // одна правка меняет десятки ключей (тема, сброс, импорт), а слушатель зовётся на каждый:
            // раньше все настройки перечитывались столько же раз подряд. Теперь — один раз, следующим сообщением
            if (!dirty) {
                dirty = true
                mainHandler.post { refresh(p) }
            }
        }
        listener = l
        sp.registerOnSharedPreferenceChangeListener(l)
    }

    @Volatile private var dirty = false
    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    private fun refresh(p: SharedPreferences) {
        if (!dirty) return
        dirty = false
        // значение не того типа (из старой копии) не должно оставлять настройки застывшими
        runCatching { read(p) }.onSuccess { if (it != state.value) state.value = it }
        I18n.apply(state.value.appLanguage)
    }

    fun current(context: Context): KeyboardSettings {
        ensureInit(context)
        // правку только что записали, а сообщение ещё не дошло — читаем сразу, чтобы не отдать старое
        if (dirty && android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) refresh(prefs(context))
        return state.value
    }

    @Composable
    fun observe(): State<KeyboardSettings> {
        ensureInit(LocalContext.current)
        return state
    }

    fun edit(context: Context, block: SharedPreferences.Editor.() -> Unit) {
        val e = prefs(context).edit()
        e.block()
        e.apply()
    }

    /**
     * Защищённая обёртка над SharedPreferences: при восстановлении бэкапов, миграции или
     * записи строкой из модов/плагинов никогда не роняет клавиатуру с ClassCastException.
     */
    private class SafePrefs(private val raw: SharedPreferences) {
        fun contains(key: String): Boolean = raw.contains(key)
        fun getString(key: String, def: String?): String? = try {
            raw.getString(key, def)
        } catch (_: ClassCastException) {
            raw.all[key]?.toString() ?: def
        }
        fun getBoolean(key: String, def: Boolean): Boolean = try {
            raw.getBoolean(key, def)
        } catch (_: ClassCastException) {
            when (val v = raw.all[key]) {
                is Boolean -> v
                is Number -> v.toInt() != 0
                is String -> v.equals("true", ignoreCase = true) || v == "1"
                else -> def
            }
        }
        fun getFloat(key: String, def: Float): Float = try {
            raw.getFloat(key, def)
        } catch (_: ClassCastException) {
            when (val v = raw.all[key]) {
                is Number -> v.toFloat()
                is String -> v.toFloatOrNull() ?: def
                else -> def
            }
        }
        fun getInt(key: String, def: Int): Int = try {
            raw.getInt(key, def)
        } catch (_: ClassCastException) {
            when (val v = raw.all[key]) {
                is Number -> v.toInt()
                is String -> v.toIntOrNull() ?: def
                else -> def
            }
        }
        fun getLong(key: String, def: Long): Long = try {
            raw.getLong(key, def)
        } catch (_: ClassCastException) {
            when (val v = raw.all[key]) {
                is Number -> v.toLong()
                is String -> v.toLongOrNull() ?: def
                else -> def
            }
        }
    }

    private fun read(rawPrefs: SharedPreferences): KeyboardSettings {
        val p = SafePrefs(rawPrefs)
        val font = p.getString("font_style", "ROUNDED")
        return KeyboardSettings(
            themeMode = p.getString("theme_mode", "SYSTEM") ?: "SYSTEM",
            // до 96 dp — для планшетов (на телефоне ползунок доходит до 68)
            keyHeightDp = p.getFloat("key_height_dp", 54f).coerceIn(32f, 116f),
            headerHeightDp = p.getFloat("header_height_dp", 48f).coerceIn(32f, 60f),
            cornerRadiusDp = p.getFloat("corner_radius_dp", 16f).coerceIn(0f, 30f),
            cornerRadiusUser = p.getBoolean("corner_radius_user", false),
            cornerSpaceDp = p.getFloat("corner_space_dp", -1f).let { if (it < 0f) -1f else it.coerceIn(0f, 40f) },
            cornerBackspaceDp = p.getFloat("corner_backspace_dp", -1f).let { if (it < 0f) -1f else it.coerceIn(0f, 40f) },
            cornerShiftDp = p.getFloat("corner_shift_dp", -1f).let { if (it < 0f) -1f else it.coerceIn(0f, 40f) },
            cornerEnterDp = p.getFloat("corner_enter_dp", -1f).let { if (it < 0f) -1f else it.coerceIn(0f, 40f) },
            keySpacingDp = p.getFloat("key_spacing_dp", 5f).coerceIn(2f, 8f),
            rowSpacingDp = p.getFloat("row_spacing_dp", 8f).coerceIn(2f, 12f),
            bottomOffsetDp = p.getFloat("bottom_offset_dp", DEFAULT_BOTTOM_OFFSET_DP).coerceIn(BOTTOM_OFFSET_RANGE),
            shapePreset = p.getString("accent_shape_preset", ExpressiveShapePreset.COOKIE_12.id)
                ?: ExpressiveShapePreset.COOKIE_12.id,
            waveCount = p.getInt("wave_count", 12).coerceIn(4, 18),
            waveAmplitudePercent = p.getFloat("wave_amplitude_percent", 6f).coerceIn(0f, 14f),
            showNumberRow = p.getBoolean("show_number_row", false),
            showKeyBorders = p.getBoolean("show_key_borders", false),
            keyPreview = p.getBoolean("key_preview", true),
            autoCapitalize = p.getBoolean("auto_capitalize", true),
            autoCorrect = p.getBoolean("auto_correct_enabled", true),
            doubleSpacePeriod = p.getBoolean("double_space_period", true),
            hapticsEnabled = p.getBoolean("haptics_enabled", true),
            hapticMode = HapticMode.fromId(p.getString("haptic_mode", null) ?: if (
                p.contains("vibration_ms") || p.contains("vibration_amplitude")
            ) HapticMode.CUSTOM.id else HapticMode.SYSTEM.id).id,
            vibrationMs = p.getFloat("vibration_ms", 16f).coerceIn(1f, 80f),
            vibrationAmplitude = p.getFloat("vibration_amplitude", 135f).coerceIn(1f, 255f),
            vibrateOnRelease = p.getBoolean("vibrate_on_release", false),
            strongSpecialKeys = p.getBoolean("strong_special_keys", true),
            soundEnabled = p.getBoolean("sound_enabled", false),
            longPressMs = p.getFloat("long_press_ms", 320f).coerceIn(180f, 700f),
            enterHoldSend = p.getBoolean("enter_hold_send", true),
            enterHoldMs = p.getFloat("enter_hold_ms", 550f).coerceIn(300f, 1500f),
            flickSensitivity = p.getFloat("flick_sensitivity", 0.5f).coerceIn(0f, 1f),
            fontStyle = if (font == null || font == "DEFAULT") "ROUNDED" else font,
            fontStyleExplicit = p.contains("font_style") && font != "DEFAULT",
            fontStyleUser = p.getBoolean("font_style_user", false),
            customFontName = p.getString("custom_font_name", "") ?: "",
            customFontVersion = p.getLong("custom_font_version", 0L),
            applyFontToApp = p.getBoolean("apply_font_to_app", true),
            colorSource = p.getString("color_source", "DYNAMIC") ?: "DYNAMIC",
            seedColor = p.getInt("seed_color", 0xFF6750A4.toInt()),
            colorBackground = p.getInt("color_background", 0),
            colorKey = p.getInt("color_key", 0),
            colorKeyText = p.getInt("color_key_text", 0),
            colorFunc = p.getInt("color_func", 0),
            colorFuncText = p.getInt("color_func_text", 0),
            colorAccent = p.getInt("color_accent", 0),
            colorAccentText = p.getInt("color_accent_text", 0),
            keyOpacity = p.getFloat("key_opacity", 1f).coerceIn(0.2f, 1f),
            keyBackground = p.getBoolean("key_background", true),
            bgTransparency = p.getFloat("bg_transparency", 0f).coerceIn(0f, 1f),
            bgImageVersion = p.getLong("bg_image_version", 0L),
            bgIsVideo = p.getBoolean("bg_is_video", false),
            bgDim = p.getFloat("bg_dim", 0.35f).coerceIn(0f, 0.9f),
            photoFrame = PhotoFrame(
                mode = PhotoFit.entries.firstOrNull { it.name == p.getString("photo_fit", "COVER") } ?: PhotoFit.COVER,
                zoom = p.getFloat("photo_zoom", 1f).coerceIn(0.5f, 3f),
                width = p.getFloat("photo_width", 1f).coerceIn(0.5f, 2f),
                height = p.getFloat("photo_height", 1f).coerceIn(0.5f, 2f),
                x = p.getFloat("photo_x", 0f).coerceIn(-1f, 1f),
                y = p.getFloat("photo_y", 0f).coerceIn(-1f, 1f)
            ),
            bgBlurDp = p.getFloat("bg_blur_dp", 0f).coerceIn(0f, 24f),
            staticPhotoBlur = p.getBoolean("static_photo_blur", false),
            dynamicShadows = p.getBoolean("dynamic_shadows", false),
            keyLabelScale = p.getFloat("key_label_scale", 1f).coerceIn(0.7f, 1.4f),
            fontWeight = p.getInt("font_weight", 700).coerceIn(300, 900),
            showHints = p.getBoolean("show_hints", true),
            sidePaddingDp = p.getFloat("side_padding_dp", 6f).coerceIn(0f, 32f),
            oneHanded = p.getString("one_handed", "OFF") ?: "OFF",
            oneHandedWidth = p.getFloat("one_handed_w", 0.7f).coerceIn(0.55f, 0.9f),
            floating = p.getBoolean("floating_keyboard", false),
            floatWidth = p.getFloat("float_width", 0.8f).coerceIn(0.5f, 1f),
            floatKeyHeightDp = p.getFloat("float_key_height_dp", 46f).coerceIn(28f, 88f),
            floatX = p.getFloat("float_x", 0.5f).coerceIn(0f, 1f),
            floatY = p.getFloat("float_y", 0.15f).coerceIn(0f, 1f),
            keyboardWidth = p.getFloat("keyboard_width", 1f).coerceIn(0.5f, 1f),
            showHeader = p.getBoolean("show_header", true),
            roundTopWithoutHeader = p.getBoolean("round_top_without_header", true),
            numberPad = p.getBoolean("number_pad", true),
            liquidGlass = p.getBoolean("liquid_glass", false),
            glassMerge = p.getBoolean("glass_merge", false),
            myanmarVisual = p.getBoolean("myanmar_visual", true),
            sinhalaVisual = p.getBoolean("sinhala_visual", true),
            showSuggestions = p.getBoolean("show_suggestions", true),
            emojiSuggestions = p.getBoolean("emoji_suggestions", true),
            idleAiSuggestion = p.getBoolean("idle_ai_suggestion", false),
            idleAiDelaySec = p.getFloat("idle_ai_delay_sec", 5f).takeIf { it.isFinite() }?.coerceIn(1f, 15f) ?: 5f,
            inlineCalculator = p.getBoolean("inline_calculator", true),
            showMicButton = p.getBoolean("show_mic_button", true),
            micAction = p.getString("mic_action", "VOICE") ?: "VOICE",
            popupStyle = p.getString("popup_style", "SHAPE") ?: "SHAPE",
            keyVariants = (p.getString(UserVariants.PREF, "") ?: "").also { UserVariants.update(it) },
            suggestionsFullWidth = p.getBoolean("suggestions_full_width", false),
            showEmojiKey = p.getBoolean("show_emoji_key", true),
            showGlobeKey = (p.getString("lang_key_mode", null) ?: if (p.getBoolean("show_globe_key", true)) "KEY" else "OFF") == "KEY",
            langKeyMode = p.getString("lang_key_mode", null) ?: if (p.getBoolean("show_globe_key", true)) "KEY" else "OFF",
            pressAnimation = p.getFloat("press_animation", 1f).coerceIn(0f, 2f),
            panelAnimations = p.getBoolean("panel_animations", true),
            animOpen = p.getString("anim_open", "NONE") ?: "NONE",
            openAnimation = (p.getString("anim_open", "NONE") ?: "NONE") != "NONE",
            ecoWhen = p.getString("eco_when", null) ?: if (p.getBoolean("eco_mode", true)) "SYSTEM" else "NEVER",
            ecoPress = p.getBoolean("eco_press", true),
            ecoPanels = p.getBoolean("eco_panels", true),
            ecoBlur = p.getBoolean("eco_blur", true),
            ecoTrail = p.getBoolean("eco_trail", true),
            ecoPreview = p.getBoolean("eco_preview", false),
            ecoHaptics = p.getBoolean("eco_haptics", false),
            ecoSound = p.getBoolean("eco_sound", false),
            ecoSuggestions = p.getBoolean("eco_suggestions", false),
            animPress = p.getString("anim_press", "THEME") ?: "THEME",
            pressAnimSpeed = p.getFloat("press_anim_speed", p.getFloat("anim_speed", 1f)).coerceIn(0.5f, 2f),
            panelAnimSpeed = p.getFloat("panel_anim_speed", p.getFloat("anim_speed", 1f)).coerceIn(0.5f, 2f),
            animPopup = p.getString("anim_popup", "POP") ?: "POP",
            animPanel = p.getString("anim_panel", "WAVE") ?: "WAVE",
            customAnims = p.getString("custom_anims", "") ?: "",
            spaceSwipe = p.getString("space_swipe", "CURSOR") ?: "CURSOR",
            spaceSwipeVertical = p.getString("space_swipe_vertical", "OFF") ?: "OFF",
            spaceCursorSelect = p.getBoolean("space_cursor_select", false),
            spaceCursorAllDirections = p.getBoolean("space_cursor_all_directions", false),
            holdCCopy = p.getBoolean("hold_c_copy", false),
            holdVPaste = p.getBoolean("hold_v_paste", false),
            holdXCut = p.getBoolean("hold_x_cut", false),
            holdASelectAll = p.getBoolean("hold_a_select_all", false),
            holdZUndo = p.getBoolean("hold_z_undo", false),
            holdYRedo = p.getBoolean("hold_y_redo", false),
            customShortcuts = p.getString("custom_shortcuts", "") ?: "",
            spaceCursorSpeed = p.getFloat("space_cursor_speed", 1f).coerceIn(0.25f, 4f),
            spaceVerticalSpeed = p.getFloat("space_vertical_speed", 1f).coerceIn(0.25f, 4f),
            globeLongPress = p.getString("globe_long_press", "LANGUAGES") ?: "LANGUAGES",
            editBar = p.getBoolean("edit_bar", false),
            toolsLongPress = p.getString("tools_long_press", "PIN") ?: "PIN",
            windowBlur = p.getString("window_blur", "THEME") ?: "THEME",
            windowBlurDp = p.getFloat("window_blur_dp", 32f).coerceIn(4f, 140f),
            backspaceSwipe = p.getBoolean("backspace_swipe", true),
            fastBackspaceRepeat = p.getBoolean("fast_backspace_repeat", true),
            swipeDownHide = p.getBoolean("swipe_down_hide", true),
            enterWidth = p.getFloat("enter_width", 1f).coerceIn(1f, 1.8f),
            numberRowScale = p.getFloat("number_row_scale", 0.78f).coerceIn(0.6f, 1.1f),
            clipboardHistory = p.getBoolean("clipboard_history", true),
            // 0 — без ограничения числа записей
            clipboardSize = p.getInt("clipboard_size", 50).let { if (it <= 0) Int.MAX_VALUE else it.coerceIn(5, 5000) },
            clipboardKeep = p.getString("clipboard_keep", "FOREVER") ?: "FOREVER",
            clipboardOfferPosition = p.getString("clipboard_offer_position", "ABOVE") ?: "ABOVE",
            clipboardSpaceAfterPaste = p.getBoolean("clipboard_space_after_paste", true),
            clipboardCompactOffer = p.getString("clipboard_compact_offer", "OFF") ?: "OFF",
            clipboardPinnedTop = p.getBoolean("clipboard_pinned_top", true),
            clipboardHideOnType = p.getBoolean("clipboard_hide_on_type", false),
            clipboardQuickPaste = p.getBoolean("clipboard_quick_paste", false),
            clipboardScale = p.getFloat("clipboard_scale", 1f).coerceIn(0.70f, 1.25f),
            classicSettingsUi = p.getBoolean("classic_settings_ui", false),
            showKeyboardPreview = p.getBoolean("show_keyboard_preview", false),
            clipScreenshots = p.getBoolean("clip_screenshots", true),
            clipScreenshotsBannerDismissed = p.getBoolean("clip_screenshots_banner_dismissed", false),
            soundVolume = p.getFloat("sound_volume", 0.6f).coerceIn(0.05f, 1f),
            giphyKey = SecretBox.decrypt(p.getString("giphy_key", "") ?: ""),
            klipyKey = SecretBox.decrypt(p.getString("klipy_key", "") ?: ""),
            anthropicKey = SecretBox.decrypt(p.getString("anthropic_key", "") ?: ""),
            aiProvider = p.getString("ai_provider", "AUTO") ?: "AUTO",
            cloudWorkerUrl = (p.getString(ExpressiveCloud.PREF_WORKER_URL, "") ?: "").trim(),
            whisperVoice = p.getBoolean("whisper_voice", false),
            voiceLanguage = p.getString("voice_language", "AUTO") ?: "AUTO",
            kumoStyle = p.getString("kumo_style", "CLASSIC_BLUE") ?: "CLASSIC_BLUE",
            kumoVisible = p.getBoolean("kumo_visible", true),
            proAiModel = (p.getString("pro_ai_model", "auto") ?: "auto").trim().ifEmpty { "auto" },
            geminiKey = SecretBox.decrypt(p.getString("gemini_key", "") ?: ""),
            openaiKey = SecretBox.decrypt(p.getString("openai_key", "") ?: ""),
            groqKey = SecretBox.decrypt(p.getString("groq_key", "") ?: ""),
            openrouterKey = SecretBox.decrypt(p.getString("openrouter_key", "") ?: ""),
            geminiModel = (p.getString("gemini_model", "") ?: "").trim(),
            claudeModel = (p.getString("anthropic_model", "") ?: "").trim(),
            openaiModel = (p.getString("openai_model", "") ?: "").trim(),
            groqModel = (p.getString("groq_model", "") ?: "").trim(),
            openrouterModel = (p.getString("openrouter_model", "") ?: "").trim(),
            aiCustom = CustomAi.parse(SecretBox.decrypt(p.getString("ai_custom", "") ?: "").ifEmpty { "[]" }),
            instantInput = p.getBoolean("instant_input", true),
            glideTyping = p.getBoolean("glide_typing", true),
            glideTrail = p.getBoolean("glide_trail", true),
            glideLanguage = (p.getString("glide_language", "AUTO") ?: "AUTO").trim().ifEmpty { "AUTO" },
            swipeUpHint = p.getBoolean("swipe_up_hint", true),
            spaceLongPress = p.getBoolean("space_long_press", true),
            spaceLongAction = if (!p.getBoolean("space_long_press", true)) "OFF" else p.getString("space_long_action", "PICKER") ?: "PICKER",
            customSoundVersion = p.getLong("custom_sound_version", 0L),
            // до выбора стилей свой файл включался сам, как только его загрузили
            soundStyle = p.getString("sound_style", null)
                ?: if (p.getLong("custom_sound_version", 0L) != 0L) "CUSTOM" else "SYSTEM",
            keySounds = p.getString("key_sounds", "") ?: "",
            autoPair = p.getBoolean("auto_pair", false),
            incognito = p.getBoolean("incognito", false),
            autoIncognitoPrivate = p.getBoolean("auto_incognito_private", true),
            incognitoApps = p.getString("incognito_apps", "com.openai.chatgpt,com.anthropic.claude,ai.perplexity.app.android,org.mozilla.focus,com.duckduckgo.mobile.android,org.torproject.torbrowser") ?: "",
            oneTapOtp = p.getBoolean("one_tap_otp", true),
            userSnippets = p.getString("user_snippets", "") ?: "",
            typingStatsEnabled = p.getBoolean("typing_stats_enabled", true),
            skinPlugin = p.getString("skin_plugin", "") ?: "",
            skinOptions = p.getString("skin_options", "") ?: "",
            languages = p.getString("languages", "ru,en")?.ifBlank { "ru,en" } ?: "ru,en",
            autoCorrectStrength = p.getString("auto_correct_strength", "NORMAL") ?: "NORMAL",
            dictAutoDownload = p.getBoolean("dict_auto_download", true),
            punctuationKeys = p.getBoolean("punctuation_keys", true),
            spaceLeftKey = p.getString("space_left_key", "") ?: "",
            spaceRightKey = p.getString("space_right_key", "") ?: "",
            systemSpellcheck = p.getBoolean("system_spellcheck", true),
            smartPunctuation = p.getBoolean("smart_punctuation", true),
            autoSpacePunct = p.getBoolean("auto_space_punct", true),
            dashMerge = p.getBoolean("dash_merge", true),
            correctEverywhere = p.getBoolean("correct_everywhere", true),
            dynamicZones = p.getBoolean("dynamic_zones", true),
            aiVoiceCleanup = p.getBoolean("ai_voice_cleanup", true),
            toolsButton = p.getBoolean("tools_button", true),
            pinnedTools = p.getBoolean("pinned_tools", false),
            holdMode = p.getString("hold_mode", "VARIANTS") ?: "VARIANTS",
            landscapeSplit = p.getBoolean("landscape_split", false),
            landscapeScale = p.getFloat("landscape_scale", 1f).coerceIn(0.7f, 1.8f),
            langLayouts = p.getString("lang_layouts", "") ?: "",
            translateTarget = p.getString("translate_target", "en") ?: "en",
            toolbarOrder = p.getString("toolbar_order", "") ?: "",
            toolbarHidden = p.getString("toolbar_hidden", "") ?: "",
            userLayouts = p.getString("user_layouts", "") ?: "",
            emojiFontVersion = p.getLong("emoji_font_version", 0L),
            emojiStyle = p.getString("emoji_style", null) ?: if (p.getLong("emoji_font_version", 0L) != 0L) "CUSTOM" else "SYSTEM",
            emojiHorizontal = p.getBoolean("emoji_horizontal", false),
            emojiSizeDp = p.getFloat("emoji_size_dp", 32f).takeIf { it.isFinite() }?.coerceIn(24f, 56f) ?: 32f,
            emojiSpacingDp = p.getFloat("emoji_spacing_dp", 2f).takeIf { it.isFinite() }?.coerceIn(0f, 10f) ?: 2f,
            emojiReturnToKeyboard = p.getBoolean("emoji_return_keyboard", false),
            symbolsReturnToKeyboard = p.getBoolean("symbols_return_keyboard", false),
            symbolMenuReturnToKeyboard = p.getBoolean("symbol_menu_return_keyboard", false),
            appLanguage = p.getString("app_language", null).let { if (it == "ru" || it == "en") it else "SYSTEM" },
            designStyle = p.getString("design_style", "EXPRESSIVE") ?: "EXPRESSIVE",
            shapeAmount = p.getString("shape_amount", ShapeAmount.FULL) ?: ShapeAmount.FULL
        )
    }

    const val EMOJI_FONT_FILENAME = "emoji_font.ttf"

    fun setEmojiFont(context: Context) = edit(context) {
        putLong("emoji_font_version", System.currentTimeMillis())
        putString("emoji_style", "CUSTOM")
    }

    fun resetEmojiFont(context: Context) {
        File(context.filesDir, EMOJI_FONT_FILENAME).delete()
        edit(context) {
            putLong("emoji_font_version", 0L)
            putString("emoji_style", "SYSTEM")
        }
    }

    /** Типы ключей настроек — плагин может менять любой из них блоком "settings". */
    val KEY_TYPES: Map<String, Char> = buildMap {
        listOf(
            "key_height_dp", "header_height_dp", "landscape_scale", "corner_radius_dp", "corner_space_dp", "corner_backspace_dp", "corner_shift_dp", "corner_enter_dp", "key_spacing_dp", "row_spacing_dp", "bottom_offset_dp", "emoji_size_dp", "emoji_spacing_dp", "clipboard_scale",
            "wave_amplitude_percent", "vibration_ms", "vibration_amplitude", "long_press_ms", "enter_hold_ms", "key_opacity", "bg_transparency", "bg_dim",
            "photo_zoom", "photo_width", "photo_height", "photo_x", "photo_y", "space_cursor_speed", "space_vertical_speed",
            "bg_blur_dp", "window_blur_dp", "key_label_scale", "side_padding_dp", "one_handed_w", "float_width", "float_key_height_dp", "float_x", "float_y", "keyboard_width", "flick_sensitivity", "enter_width", "number_row_scale", "press_animation", "sound_volume", "anim_speed", "press_anim_speed", "panel_anim_speed", "idle_ai_delay_sec"
        ).forEach { put(it, 'f') }
        listOf(
            "wave_count", "seed_color", "color_background", "color_key", "color_key_text", "color_func",
            "color_func_text", "color_accent", "color_accent_text", "font_weight", "clipboard_size"
        ).forEach { put(it, 'i') }
        listOf(
            "show_number_row", "show_key_borders", "key_preview", "key_background", "emoji_return_keyboard", "emoji_horizontal", "symbols_return_keyboard", "symbol_menu_return_keyboard", "auto_capitalize", "auto_correct_enabled",
            "double_space_period", "haptics_enabled", "vibrate_on_release", "strong_special_keys", "sound_enabled",
            "show_hints", "show_header", "round_top_without_header", "number_pad", "floating_keyboard", "liquid_glass", "glass_merge", "myanmar_visual", "sinhala_visual", "show_suggestions", "emoji_suggestions", "idle_ai_suggestion", "inline_calculator", "enter_hold_send", "show_mic_button", "suggestions_full_width", "show_emoji_key", "show_globe_key", "panel_animations", "open_animation",
            "backspace_swipe", "fast_backspace_repeat", "swipe_down_hide", "clipboard_history", "clipboard_space_after_paste", "clipboard_pinned_top", "clipboard_hide_on_type", "clipboard_quick_paste", "classic_settings_ui", "show_keyboard_preview", "instant_input", "glide_typing", "glide_trail", "swipe_up_hint",
            "space_long_press", "space_cursor_select", "space_cursor_all_directions", "hold_c_copy", "hold_v_paste", "hold_x_cut", "hold_a_select_all", "hold_z_undo", "hold_y_redo", "auto_pair", "incognito", "auto_incognito_private", "one_tap_otp", "typing_stats_enabled", "dict_auto_download", "punctuation_keys", "smart_punctuation", "static_photo_blur", "dynamic_shadows",
            "system_spellcheck", "edit_bar", "auto_space_punct", "eco_mode", "eco_press", "eco_panels", "eco_blur", "eco_trail", "eco_preview", "eco_haptics", "eco_sound", "eco_suggestions", "dash_merge", "clip_screenshots", "clip_screenshots_banner_dismissed", "correct_everywhere", "dynamic_zones", "ai_voice_cleanup", "whisper_voice", "kumo_visible", "tools_button", "pinned_tools", "landscape_split", "font_style_user", "apply_font_to_app", "corner_radius_user"
        ).forEach { put(it, 'b') }
        listOf(
            "theme_mode", "accent_shape_preset", "haptic_mode", "font_style", "color_source", "one_handed", "space_swipe", "space_swipe_vertical", "clipboard_offer_position", "clipboard_compact_offer", "photo_fit",
            "eco_when", "globe_long_press", "tools_long_press", "window_blur", "hold_mode", "ai_provider", "voice_language", "glide_language", "kumo_style", "pro_ai_model", "cloud_worker_url", "space_long_action", "languages", "auto_correct_strength", "translate_target", "gemini_model", "anthropic_model", "openai_model", "groq_model", "openrouter_model", "toolbar_order", "toolbar_hidden", "user_layouts",
            "space_left_key", "space_right_key", "mic_action", "popup_style", "key_variants", "sound_style", "key_sounds", "emoji_style", "lang_key_mode", "clipboard_keep", "app_language", "design_style", "shape_amount", "skin_plugin", "skin_options", "anim_press", "anim_popup", "anim_panel", "anim_open", "custom_anims", "lang_layouts", "custom_shortcuts", "incognito_apps", "user_snippets"
        ).forEach { put(it, 's') }
    }

    /** Применяет блок "settings" плагина; неизвестные ключи и неверные типы пропускаются. */
    fun applyPluginSettings(context: Context, values: Map<String, Any>): Int {
        var n = 0
        edit(context) {
            for ((k, v) in values) {
                val ok = when (KEY_TYPES[k]) {
                    'f' -> (v as? Number)?.let { putFloat(k, it.toFloat()) } != null
                    'i' -> when (v) {
                        is Number -> { putInt(k, v.toInt()); true }
                        is String -> PluginParser.parseColor(v)?.let { putInt(k, it) } != null
                        else -> false
                    }
                    'b' -> (v as? Boolean)?.let { putBoolean(k, it) } != null
                    's' -> (v as? String)?.takeIf { !(k == "font_style" && it == "CUSTOM") }?.let { putString(k, it) } != null
                    else -> false
                }
                if (ok) n++
            }
        }
        return n
    }

    const val BG_IMAGE_FILENAME = "keyboard_background.jpg"
    const val BG_VIDEO_FILENAME = "keyboard_background.video"

    fun setBackgroundImage(context: Context, video: Boolean) {
        edit(context) {
            putLong("bg_image_version", System.currentTimeMillis())
            putBoolean("bg_is_video", video)
        }
        File(context.filesDir, if (video) BG_IMAGE_FILENAME else BG_VIDEO_FILENAME).delete()
    }

    fun clearBackgroundImage(context: Context) {
        File(context.filesDir, BG_IMAGE_FILENAME).delete()
        File(context.filesDir, BG_VIDEO_FILENAME).delete()
        edit(context) {
            putLong("bg_image_version", 0L)
            remove("bg_is_video")
        }
    }

    fun resetColors(context: Context) = edit(context) {
        listOf(
            "color_background", "color_key", "color_key_text", "color_func",
            "color_func_text", "color_accent", "color_accent_text", "key_opacity", "key_background", "bg_transparency"
        ).forEach { remove(it) }
    }

    private val BACKUP_SKIP_PREFS = setOf(
        ExpressiveCloud.PREF_IS_SUPPORTER,
        ExpressiveCloud.PREF_SUPPORTER_NUM,
        ExpressiveCloud.PREF_SUPPORTER_NAME,
        ExpressiveCloud.PREF_SUPPORTER_TG,
        "cloud_support_offer_json",
        "onboarding_done",
        "recent_gifs_v1",
        "auto_update_check"
    )

    /** Метаданные локальных файлов (фон, свой шрифт, эмодзи-шрифт, звук) — сохраняются на устройстве и не перетираются при импорте. */
    private val BACKUP_LOCAL_FILE_PREFS = setOf(
        "bg_image_version",
        "bg_is_video",
        "custom_font_version",
        "custom_font_name",
        "emoji_font_version",
        "custom_sound_version"
    )

    /** Резервная копия: все настройки с типами, без словаря и файлов. */
    fun exportJson(context: Context): String {
        val root = JSONObject()
        root.put("format", "expressive-keyboard-settings")
        root.put("version", 1)
        val values = JSONObject()
        for ((k, v) in prefs(context).all) {
            // ключи API, статус Expressive+ и служебные ключи устройства в файл настроек не попадают
            if (k in SecretBox.SECRET_PREFS || k in BACKUP_SKIP_PREFS || k in BACKUP_LOCAL_FILE_PREFS) continue
            val item = JSONObject()
            when (v) {
                is Boolean -> item.put("t", "b").put("v", v)
                is Int -> item.put("t", "i").put("v", v)
                is Long -> item.put("t", "l").put("v", v)
                is Float -> item.put("t", "f").put("v", v.toDouble())
                is String -> item.put("t", "s").put("v", v)
                else -> continue
            }
            values.put(k, item)
        }
        root.put("values", values)
        return root.toString(2)
    }

    /** Возвращает число применённых значений; настройки, отсутствующие в файле, возвращаются к значениям по умолчанию. */
    fun importJson(context: Context, raw: String): Int {
        val root = JSONObject(raw)
        require(root.optString("format") == "expressive-keyboard-settings") { "Это не файл настроек клавиатуры" }
        val values = root.getJSONObject("values")
        val sp = prefs(context)
        val existingKeys = sp.all.keys.toList()
        val hasCustomFont = runCatching { File(context.filesDir, CUSTOM_FONT_FILENAME).isFile }.getOrDefault(false)
        val hasEmojiFont = runCatching { File(context.filesDir, EMOJI_FONT_FILENAME).isFile }.getOrDefault(false)
        val hasCustomSound = sp.getLong("custom_sound_version", 0L) != 0L &&
            runCatching { File(context.filesDir, HapticsEngine.SOUND_FILE).isFile }.getOrDefault(false)
        var n = 0
        edit(context) {
            // Сначала убираем настройки клавиатуры, которых нет в копии (иначе изменённые позже параметры не откатятся к дефолту),
            // строго сохраняя секреты, статус Supporter, онбординг, недавние GIF и локальные файлы устройства.
            for (existingKey in existingKeys) {
                if (existingKey in SecretBox.SECRET_PREFS || existingKey in BACKUP_SKIP_PREFS || existingKey in BACKUP_LOCAL_FILE_PREFS) continue
                if (!values.has(existingKey)) remove(existingKey)
            }
            val keys = values.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k in BACKUP_LOCAL_FILE_PREFS || k in SecretBox.SECRET_PREFS || k in BACKUP_SKIP_PREFS) continue
                val item = values.optJSONObject(k) ?: continue
                // тип берём из приложения, а не из файла: копия от другой версии могла хранить число иначе
                val type = KEY_TYPES[k]?.toString() ?: item.optString("t")
                when (type) {
                    "b" -> putBoolean(k, item.optBoolean("v"))
                    "i" -> putInt(k, item.optDouble("v").toInt())
                    "l" -> putLong(k, item.optLong("v"))
                    "f" -> putFloat(k, item.optDouble("v").toFloat())
                    "s" -> putString(k, item.optString("v"))
                    else -> continue
                }
                n++
            }
            if (values.optJSONObject("font_style")?.optString("v") == "CUSTOM" && !hasCustomFont) {
                putString("font_style", "ROUNDED")
            }
            // файлы шрифта эмодзи и звука из копии не переносятся — без локального файла не оставляем сломанный CUSTOM
            if (values.optJSONObject("emoji_style")?.optString("v") == "CUSTOM" && !hasEmojiFont) {
                putString("emoji_style", "SYSTEM")
            }
            if (values.optJSONObject("sound_style")?.optString("v") == "CUSTOM" && !hasCustomSound) {
                putString("sound_style", "SYSTEM")
            }
        }
        return n
    }

    fun applyPreset(context: Context, preset: ExpressiveShapePreset) = edit(context) {
        putString("accent_shape_preset", preset.id)
        putInt("wave_count", preset.defaultWaves)
        putFloat("wave_amplitude_percent", preset.defaultAmplitude)
    }

    fun saveCustomFont(context: Context, name: String) = edit(context) {
        putString("font_style", "CUSTOM")
        putBoolean("font_style_user", true)
        putString("custom_font_name", name)
        putLong("custom_font_version", System.currentTimeMillis())
    }

    fun resetCustomFont(context: Context) {
        File(context.filesDir, CUSTOM_FONT_FILENAME).delete()
        edit(context) {
            putString("font_style", "ROUNDED")
            putBoolean("font_style_user", false)
            putString("custom_font_name", "")
            putLong("custom_font_version", System.currentTimeMillis())
        }
    }

    fun resetAll(context: Context) {
        File(context.filesDir, CUSTOM_FONT_FILENAME).delete()
        File(context.filesDir, EMOJI_FONT_FILENAME).delete()
        File(context.filesDir, BG_IMAGE_FILENAME).delete()
        File(context.filesDir, BG_VIDEO_FILENAME).delete()
        edit(context) { clear() }
    }
}

data class CustomShortcut(val key: String, val value: String, val holdKey: String = "")

object CustomShortcuts {
    @Volatile private var cachedRaw: String? = null
    @Volatile private var cachedList: List<CustomShortcut> = emptyList()
    @Volatile private var cachedMap: Map<String, String> = emptyMap()
    @Volatile private var cachedHoldMap: Map<String, List<CustomShortcut>> = emptyMap()

    private fun ensure(raw: String) {
        if (raw == cachedRaw) return
        val list = parse(raw)
        val map = buildMap {
            for (item in list) {
                val k = item.key.trim().lowercase()
                if (k.isNotEmpty() && item.value.isNotEmpty()) put(k, item.value)
            }
        }
        val holdMap = LinkedHashMap<String, MutableList<CustomShortcut>>()
        for (item in list) {
            val h = item.holdKey.trim().lowercase()
            if (h.isNotEmpty() && item.value.isNotEmpty()) {
                holdMap.getOrPut(h) { mutableListOf() }.add(item)
            }
        }
        cachedList = list
        cachedMap = map
        cachedHoldMap = holdMap
        cachedRaw = raw
    }

    fun parse(raw: String): List<CustomShortcut> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val k = o.optString("k", "").trim()
                    val v = o.optString("v", "")
                    val h = o.optString("h", "").trim()
                    if ((k.isNotEmpty() || h.isNotEmpty()) && v.isNotEmpty()) {
                        add(CustomShortcut(k, v, h))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun serialize(items: List<CustomShortcut>): String {
        val arr = org.json.JSONArray()
        items.forEach { item ->
            val k = item.key.trim()
            val h = item.holdKey.trim()
            if ((k.isNotEmpty() || h.isNotEmpty()) && item.value.isNotEmpty()) {
                val obj = org.json.JSONObject().put("k", k).put("v", item.value)
                if (h.isNotEmpty()) obj.put("h", h)
                arr.put(obj)
            }
        }
        return arr.toString()
    }

    fun lookup(raw: String, wordLower: String): String? {
        if (raw.isBlank() || wordLower.isBlank()) return null
        ensure(raw)
        return cachedMap[wordLower]
    }

    fun forHoldKey(raw: String, keyLower: String): List<CustomShortcut> {
        if (raw.isBlank() || keyLower.isBlank()) return emptyList()
        ensure(raw)
        return cachedHoldMap[keyLower].orEmpty()
    }

    fun save(context: Context, items: List<CustomShortcut>) {
        KeyboardPrefs.edit(context) { putString("custom_shortcuts", serialize(items)) }
    }
}

data class UserSnippet(val title: String, val content: String)

object UserSnippets {
    fun parse(raw: String): List<UserSnippet> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val t = o.optString("t", "").trim()
                    val c = o.optString("c", "")
                    if (c.isNotEmpty()) add(UserSnippet(t.ifEmpty { c.replace('\n', ' ').take(24) }, c))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun serialize(items: List<UserSnippet>): String {
        val arr = org.json.JSONArray()
        items.forEach { item ->
            if (item.content.isNotEmpty()) {
                arr.put(org.json.JSONObject().put("t", item.title.trim()).put("c", item.content))
            }
        }
        return arr.toString()
    }

    fun save(context: Context, items: List<UserSnippet>) {
        KeyboardPrefs.edit(context) { putString("user_snippets", serialize(items)) }
    }
}

data class OtpOffer(val code: String, val source: String, val expiresAtMs: Long)

/**
 * In-memory only OTP extractor for notifications (Messages, WhatsApp, Email) and clipboard.
 * Never persists OTP text or codes to disk.
 */
object OtpDetector {
    private const val TTL_MS = 120_000L
    private val contextKeywords = Regex(
        "(?i)(?:^|[^\\p{L}\\p{N}])(otp|codes?|passcodes?|pins?|[mt]pin|epin|verif\\p{L}*|confirm\\p{L}*|security|log ?in|sign[- ]?in|signin|2fa|mfa|totp|auth\\p{L}*|one[- ]?time|onetime|secret|single[- ]?use|valid for|don'?t share|do not share|never share|код\\p{L}*|парол\\p{L}*|подтвержд\\p{L}*|вход\\p{L}*|пин\\p{L}*)(?=[^\\p{L}\\p{N}]|$)"
    )
    private val otpNumberRegex = Regex("(?<![+\\d/]|\\d[:.,])(\\d{3}[-\\s]?\\d{3}|\\d{4,8})(?![\\d/]|[:.,]\\d)")
    private val bareOtpRegex = Regex("^(?:[A-Za-z]-)?(\\d{3}[-\\s]?\\d{3}|\\d{4,8})$")
    @Volatile private var dismissedKey: String? = null
    @Volatile private var dismissedAtMs: Long = 0L

    var current by androidx.compose.runtime.mutableStateOf<OtpOffer?>(null)
        private set

    private fun updateOffer(offer: OtpOffer?) {
        val mainLooper = runCatching { android.os.Looper.getMainLooper() }.getOrNull()
        if (mainLooper == null || runCatching { android.os.Looper.myLooper() }.getOrNull() == mainLooper) {
            current = offer
        } else {
            android.os.Handler(mainLooper).post { current = offer }
        }
    }

    fun active(): OtpOffer? {
        val o = current ?: return null
        if (System.currentTimeMillis() > o.expiresAtMs) {
            updateOffer(null)
            return null
        }
        return o
    }

    fun clear(remember: Boolean = true) {
        val cur = current
        if (remember && cur != null) {
            dismissedKey = cur.code
            dismissedAtMs = System.currentTimeMillis()
        }
        updateOffer(null)
    }

    fun extract(text: String, allowBareCode: Boolean = false): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 8000) return null
        if (allowBareCode) {
            bareOtpRegex.matchEntire(trimmed)?.let { m ->
                val raw = m.groupValues[1].replace("-", "").replace(" ", "")
                if (raw.length in 4..8 && raw.all(Char::isDigit)) return raw
            }
        }
        val kwMatch = contextKeywords.find(trimmed) ?: return null
        val matches = otpNumberRegex.findAll(trimmed).toList()
        if (matches.isEmpty()) return null
        val best = matches.minByOrNull { m ->
            val dist = kotlin.math.abs(m.range.first - kwMatch.range.first)
            // Slightly prefer matches that appear right after the keyword
            if (m.range.first >= kwMatch.range.first) dist else dist + 12
        }
        val raw = best?.groupValues?.getOrNull(1).orEmpty().replace("-", "").replace(" ", "")
        return raw.takeIf { it.length in 4..8 && it.all(Char::isDigit) }
    }

    fun checkText(text: String, source: String, allowBareCode: Boolean = false, dedupKey: String? = null): Boolean {
        val code = extract(text, allowBareCode = allowBareCode) ?: return false
        val now = System.currentTimeMillis()
        val key = dedupKey ?: code
        if ((dismissedKey == code || dismissedKey == key) && now - dismissedAtMs < TTL_MS) return false
        dismissedKey = null
        updateOffer(OtpOffer(code, source, now + TTL_MS))
        return true
    }
}

data class DailyTypingStat(val date: String, val words: Long, val chars: Long, val activeMs: Long, val peakWpm: Int) {
    val avgWpm: Int
        get() = if (activeMs >= 2000L && chars >= 5L) {
            ((chars / 5.0) / (activeMs / 60_000.0)).toInt().coerceIn(0, 240)
        } else 0
}

data class TypingStatsSummary(
    val totalWords: Long,
    val totalChars: Long,
    val totalActiveMs: Long,
    val avgWpm: Int,
    val peakWpm: Int,
    val peakDay: String,
    val lastWpm: Int,
    val todayWords: Long,
    val recentDays: List<DailyTypingStat>
)

/**
 * Privacy-safe, zero-battery typing statistics tracker.
 * Accumulates purely numeric counters in RAM during typing and flushes once when keyboard closes.
 * Never records what was typed.
 */
object TypingSummaryStore {
    private const val PREFS = "typing_stats"
    private const val MAX_DAYS = 30
    private val dayFmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)

    private var sessionChars = 0L
    private var sessionWords = 0L
    private var sessionActiveMs = 0L
    private var sessionPeakWpm = 0
    private var lastKeyMs = 0L
    private var burstChars = 0L
    private var burstMs = 0L

    fun onTextTyped(chars: Int, wordCompleted: Boolean) {
        val now = android.os.SystemClock.uptimeMillis()
        if (lastKeyMs > 0L) {
            val delta = now - lastKeyMs
            if (delta in 1L..3000L) {
                sessionActiveMs += delta
                burstMs += delta
            } else if (delta > 3000L) {
                burstChars = 0L
                burstMs = 0L
            }
        }
        lastKeyMs = now
        if (chars > 0) {
            sessionChars += chars
            burstChars += chars
        }
        if (wordCompleted) sessionWords++
        if (burstChars >= 15L && burstMs >= 2000L) {
            val wpm = ((burstChars / 5.0) / (burstMs / 60_000.0)).toInt().coerceIn(5, 220)
            if (wpm > sessionPeakWpm) sessionPeakWpm = wpm
            if (burstMs >= 8000L) {
                burstChars = 0L
                burstMs = 0L
            }
        }
    }

    fun flush(context: Context) {
        val sc = sessionChars
        val sw = sessionWords
        val sm = sessionActiveMs
        val spPeak = sessionPeakWpm
        sessionChars = 0L
        sessionWords = 0L
        sessionActiveMs = 0L
        sessionPeakWpm = 0
        lastKeyMs = 0L
        burstChars = 0L
        burstMs = 0L
        if (sc == 0L && sw == 0L) return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val totalWords = prefs.getLong("total_words", 0L) + sw
        val totalChars = prefs.getLong("total_chars", 0L) + sc
        val totalActiveMs = prefs.getLong("total_active_ms", 0L) + sm
        val sessionAvg = if (sm >= 2000L && sc >= 10L) {
            ((sc / 5.0) / (sm / 60_000.0)).toInt().coerceIn(1, 220)
        } else prefs.getInt("last_wpm", 0)
        val sessionBest = maxOf(spPeak, sessionAvg)
        val today = synchronized(dayFmt) { dayFmt.format(java.util.Date()) }
        var peakWpm = prefs.getInt("peak_wpm", 0)
        var peakDay = prefs.getString("peak_day", "") ?: ""
        if (sessionBest > peakWpm) {
            peakWpm = sessionBest
            peakDay = today
        }

        val dailyObj = runCatching { org.json.JSONObject(prefs.getString("daily_json", "{}") ?: "{}") }
            .getOrDefault(org.json.JSONObject())
        val cur = dailyObj.optJSONObject(today) ?: org.json.JSONObject()
        val dw = cur.optLong("w", 0L) + sw
        val dc = cur.optLong("c", 0L) + sc
        val dm = cur.optLong("ms", 0L) + sm
        val dp = maxOf(cur.optInt("p", 0), sessionBest)
        dailyObj.put(today, org.json.JSONObject().put("w", dw).put("c", dc).put("ms", dm).put("p", dp))

        val keys = dailyObj.keys().asSequence().toList().sortedDescending()
        if (keys.size > MAX_DAYS) {
            keys.drop(MAX_DAYS).forEach { dailyObj.remove(it) }
        }

        prefs.edit()
            .putLong("total_words", totalWords)
            .putLong("total_chars", totalChars)
            .putLong("total_active_ms", totalActiveMs)
            .putInt("peak_wpm", peakWpm)
            .putString("peak_day", peakDay)
            .putInt("last_wpm", sessionAvg)
            .putString("daily_json", dailyObj.toString())
            .apply()
    }

    fun read(context: Context): TypingStatsSummary {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val totalWords = prefs.getLong("total_words", 0L)
        val totalChars = prefs.getLong("total_chars", 0L)
        val totalActiveMs = prefs.getLong("total_active_ms", 0L)
        val avgWpm = if (totalActiveMs >= 2000L && totalChars >= 5L) {
            ((totalChars / 5.0) / (totalActiveMs / 60_000.0)).toInt().coerceIn(0, 240)
        } else 0
        val peakWpm = prefs.getInt("peak_wpm", 0)
        val peakDay = prefs.getString("peak_day", "") ?: ""
        val lastWpm = prefs.getInt("last_wpm", 0)
        val dailyObj = runCatching { org.json.JSONObject(prefs.getString("daily_json", "{}") ?: "{}") }
            .getOrDefault(org.json.JSONObject())
        val today = synchronized(dayFmt) { dayFmt.format(java.util.Date()) }
        val days = dailyObj.keys().asSequence().toList().sortedDescending().mapNotNull { d ->
            val o = dailyObj.optJSONObject(d) ?: return@mapNotNull null
            DailyTypingStat(d, o.optLong("w", 0L), o.optLong("c", 0L), o.optLong("ms", 0L), o.optInt("p", 0))
        }
        val todayWords = days.firstOrNull { it.date == today }?.words ?: 0L
        return TypingStatsSummary(totalWords, totalChars, totalActiveMs, avgWpm, peakWpm, peakDay, lastWpm, todayWords, days.take(7))
    }

    fun reset(context: Context) {
        sessionChars = 0L
        sessionWords = 0L
        sessionActiveMs = 0L
        sessionPeakWpm = 0
        lastKeyMs = 0L
        burstChars = 0L
        burstMs = 0L
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
